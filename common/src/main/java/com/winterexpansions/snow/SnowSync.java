package com.winterexpansions.snow;

import com.google.gson.Gson;
import com.winterexpansions.WinterExpansions;
import com.winterexpansions.core.IceMath;
import com.winterexpansions.core.SnowConfig;
import com.winterexpansions.ice.LakeIce;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * What a client needs to work out the snow and ice of chunks it only sees as far LoDs (D5, D16): the column hash salt,
 * the dimension's weather log for this year and the last, and the server's config, tagged with the dimension (a sync
 * for the old dimension must not paint the new one while the new sync is on its way). With these the client computes, per
 * column, what the server gives a chunk that loads now for the first time: this year's snow, with what last year left
 * (D31; snow left from older years is not followed), and the ice stage. Sent to each player on joining or changing dimension, and to everyone in a
 * dimension once a minute.
 *
 * <p>Temperatures come from the client's own Serene Seasons (its season config is not synced; KNOWN_ISSUES).
 */
public record SnowSync(ResourceLocation dimension, long salt, int year, SnowMark.Totals now, @Nullable SnowMark.Totals last, SnowConfig cfg)
    implements CustomPacketPayload {
    public static final Type<SnowSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(WinterExpansions.MOD_ID, "snow_sync"));
    public static final StreamCodec<FriendlyByteBuf, SnowSync> CODEC = CustomPacketPayload.codec(SnowSync::write, SnowSync::read);
    private static final Gson GSON = new Gson();
    private static final int PERIOD_TICKS = 1200;
    /** Frost moves about a quarter block a day (SnowConfig#iceFreezeRate): a quarter day of ticks can move an ice edge. */
    private static final double ICE_TICKS = 6000;
    /** Server thread only: the dimension each player last got a sync for. */
    private static final Map<ServerPlayer, ServerLevel> SENT = new WeakHashMap<>();

    /** The last sync the client received; null until the first, or with no Winter Expansions server. */
    public static volatile @Nullable SnowSync client;

    public static SnowSync of(ServerLevel level) {
        WeatherLog log = WeatherLog.of(level);
        SnowMark.Totals last = log.totals(log.year - 1);
        return new SnowSync(level.dimension().location(), SnowUpdater.salt(level), log.year, log.now.copy(), last == null ? null : last.copy(),
            WinterExpansions.config());
    }

    /** Each tick of a dimension with seasons: new arrivals get a sync at once, everyone once a minute. */
    static void sendDue(ServerLevel level) {
        boolean everyone = level.getGameTime() % PERIOD_TICKS == 0;
        SnowSync sync = null;
        for (ServerPlayer p : level.players()) {
            if (!everyone && SENT.get(p) == level) continue;
            if (sync == null) sync = of(level);
            p.connection.send(new ClientboundCustomPayloadPacket(sync));
            SENT.put(p, level);
        }
    }

    /**
     * Whether far snow or ice worked out from this sync may differ from {@code before}'s: another dimension, world or
     * year, new snowfall or melt, or a quarter day for the ice. The server's config is not compared (it rarely changes
     * mid-game; the next snowfall picks a change up).
     */
    public boolean changedSince(@Nullable SnowSync before) {
        return before == null || !dimension.equals(before.dimension) || salt != before.salt || year != before.year
            || !now.sameSnow(before.now) || ticks(now) - ticks(before.now) >= ICE_TICKS;
    }

    private static double ticks(SnowMark.Totals t) {
        double sum = 0;
        for (double d : t.ticks()) sum += d;
        return sum;
    }

    @Override
    public Type<SnowSync> type() {
        return TYPE;
    }

    /**
     * The lake ice stage of a column whose surface water is {@code depth} deep (as {@link LakeIce#depth} counts it;
     * 0 for no water), with {@code temps} filled by SereneSeasonsCompat.temperatures at the block above the surface.
     */
    public int ice(int x, int z, int depth, double[] temps) {
        if (depth <= 0 || depth >= LakeIce.maxDepth(cfg)) return IceMath.NONE; // deeper never freezes
        return LakeIce.stage(salt, x, z, depth, LakeIce.frost(last, now, temps, cfg), cfg);
    }

    /** The most snow layers the ground at {@code y} can take: the snow line's (D28), none on open water, one on thin ice. */
    public int groundCap(int x, int z, int y, boolean water, int iceStage) {
        int cap = SnowUpdater.groundCap(salt, x, z, y, cfg);
        if (!water) return cap;
        return iceStage == IceMath.NONE ? 0 : iceStage == IceMath.THIN ? Math.min(1, cap) : cap;
    }

    /** Snow layers on the ground of a column; {@code underLeaves} when leaves are above it. */
    public int ground(int x, int z, double[] temps, boolean underLeaves, int cap) {
        double factor = SnowUpdater.drift(salt, x, z, cfg) * (underLeaves ? cfg.underTreeFactor : 1);
        return layers(x, z, temps, factor, cap);
    }

    /** Snow layers on top of the leaves over a column. */
    public int canopy(int x, int z, double[] temps) {
        return cfg.canopyMaxLayers <= 0 ? 0 : layers(x, z, temps, SnowUpdater.drift(salt, x, z, cfg), cfg.canopyMaxLayers);
    }

    private int layers(int x, int z, double[] temps, double factor, int cap) {
        if (cap <= 0) return 0;
        // ponytail: two small arrays per call; reuse scratch per worker if a LoD pass ever profiles hot here
        double[] snow = new double[12], melt = new double[12];
        int start = SnowUpdater.carry(salt, x, z, year, temps, last, factor, cap, snow, melt);
        return SnowUpdater.layers(salt, x, z, year, temps, now, factor, cap, snow, melt, start);
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeResourceLocation(dimension);
        buf.writeLong(salt);
        buf.writeVarInt(year);
        writeTotals(buf, now);
        buf.writeBoolean(last != null);
        if (last != null) writeTotals(buf, last);
        buf.writeUtf(GSON.toJson(cfg));
    }

    private static SnowSync read(FriendlyByteBuf buf) {
        ResourceLocation dimension = buf.readResourceLocation();
        long salt = buf.readLong();
        int year = buf.readVarInt();
        SnowMark.Totals now = readTotals(buf);
        SnowMark.Totals last = buf.readBoolean() ? readTotals(buf) : null;
        return new SnowSync(dimension, salt, year, now, last, GSON.fromJson(buf.readUtf(), SnowConfig.class).sanitized());
    }

    private static void writeTotals(FriendlyByteBuf buf, SnowMark.Totals t) {
        for (double[] a : new double[][] {t.snow(), t.melt(), t.ticks()})
            for (double d : a) buf.writeDouble(d);
    }

    private static SnowMark.Totals readTotals(FriendlyByteBuf buf) {
        SnowMark.Totals t = new SnowMark.Totals();
        for (double[] a : new double[][] {t.snow(), t.melt(), t.ticks()})
            for (int i = 0; i < a.length; i++) a[i] = buf.readDouble();
        return t;
    }
}
