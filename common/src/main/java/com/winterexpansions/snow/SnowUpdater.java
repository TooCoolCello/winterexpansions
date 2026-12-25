package com.winterexpansions.snow;

import com.winterexpansions.WinterExpansions;
import com.winterexpansions.compat.SereneSeasonsCompat;
import com.winterexpansions.compat.SnowRealMagicCompat;
import com.winterexpansions.core.IceMath;
import com.winterexpansions.core.SnowConfig;
import com.winterexpansions.core.SnowMath;
import com.winterexpansions.ice.LakeIce;
import com.winterexpansions.ice.LakeIceBlock;
import com.winterexpansions.ice.SlabIceBlock;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet;
import it.unimi.dsi.fastutil.shorts.ShortSet;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Brings each chunk's snow up to date with the {@link WeatherLog} (D3): once when it loads (catch-up, before it is
 * sent to anyone), then in rotation while it stays loaded, a few chunks per tick under {@code tickBudgetMicros}.
 * An update adds or removes only the difference between the chunk's {@link SnowMark} and the log now, so dug paths
 * stay dug and snow that survived a summer is never deleted at a year rollover.
 *
 * <p>Each column has two possible snow spots: the ground (top of MOTION_BLOCKING_NO_LEAVES) and, under trees, the
 * top of the leaves (MOTION_BLOCKING). Ground under leaves gets {@code underTreeFactor} of the open-ground snowfall.
 */
public final class SnowUpdater {
    private static final float SNOW_TEMPERATURE = 0.15F; // vanilla Biome.coldEnoughToSnow and Serene Seasons both use it
    private static final Map<ResourceKey<Level>, Rotation> ROTATIONS = new HashMap<>();

    private SnowUpdater() {}

    /**
     * Loaded chunks of one dimension, oldest update first. Each entry carries the time it was queued: an entry whose
     * time no longer matches {@code lastUpdate} is stale (the chunk unloaded, or reloaded and was queued again) and is
     * dropped, so every loaded chunk has exactly one live entry and the queue stays in time order.
     */
    private static final class Rotation {
        final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        final LongArrayFIFOQueue queuedAt = new LongArrayFIFOQueue();
        final Long2LongOpenHashMap lastUpdate = new Long2LongOpenHashMap(); // loaded chunks only
        // Snow Real Magic spots found while a chunk loaded: covering a plant or fence goes through the level, which a
        // loading chunk must not touch (deadlock), so it waits for the next tick (D26).
        final ArrayDeque<SrmSpot> srm = new ArrayDeque<>();

        void enqueue(long pos, long time) {
            lastUpdate.put(pos, time);
            queue.enqueue(pos);
            queuedAt.enqueue(time);
        }
    }

    private record SrmSpot(long pos, int delta, int cap) {}

    private static Rotation rotation(ServerLevel level) {
        return ROTATIONS.computeIfAbsent(level.dimension(), k -> new Rotation());
    }

    /** A chunk reached FULL. Its snow is written into its sections directly: it has not been sent yet. */
    public static void onChunkLoad(ServerLevel level, LevelChunk chunk) {
        if (!SereneSeasonsCompat.hasSeasons(level)) return;
        update(level, chunk, false);
        rotation(level).enqueue(chunk.getPos().toLong(), level.getGameTime());
    }

    public static void onChunkUnload(ServerLevel level, LevelChunk chunk) {
        Rotation r = ROTATIONS.get(level.dimension());
        if (r != null) r.lastUpdate.remove(chunk.getPos().toLong()); // its queue entry goes stale
    }

    public static void onLevelUnload(ServerLevel level) {
        ROTATIONS.remove(level.dimension());
    }

    /** End of each server tick of a dimension: log the weather, then update loaded chunks oldest first. */
    public static void tick(ServerLevel level) {
        if (!SereneSeasonsCompat.hasSeasons(level)) return;
        WeatherLog.of(level).tick(level);
        SnowSync.sendDue(level);
        SnowConfig cfg = WinterExpansions.config();
        Rotation r = rotation(level);
        long now = level.getGameTime();
        long deadline = System.nanoTime() + cfg.tickBudgetMicros * 1000L;
        if (!r.srm.isEmpty()) coverLoaded(level, r, deadline);
        int left = r.queue.size(); // each chunk at most once per tick
        while (left-- > 0 && System.nanoTime() < deadline) {
            long pos = r.queue.firstLong(), queuedAt = r.queuedAt.firstLong();
            boolean live = r.lastUpdate.containsKey(pos) && r.lastUpdate.get(pos) == queuedAt;
            if (live && now - queuedAt < cfg.chunkIntervalTicks) break; // in time order: everything after is newer
            r.queue.dequeueLong();
            r.queuedAt.dequeueLong();
            if (!live) continue;
            LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(pos), ChunkPos.getZ(pos));
            if (chunk == null) { // below FULL for now (its players left) but still in memory: it may come back without a
                r.enqueue(pos, now); // new Load event, so it stays in the rotation until its Unload event
                continue;
            }
            update(level, chunk, true);
            r.enqueue(pos, now);
        }
    }

    /**
     * Snow Real Magic spots queued by chunk loads, oldest first, under the tick budget. Players may see a loaded chunk's
     * plants and fences get their snow a tick or a few after the chunk appears.
     */
    private static void coverLoaded(ServerLevel level, Rotation r, long deadline) {
        Map<LevelChunk, Int2ObjectOpenHashMap<ShortSet>> touched = new HashMap<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (!r.srm.isEmpty() && System.nanoTime() < deadline) {
            SrmSpot s = r.srm.poll();
            pos.set(s.pos());
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            // ponytail: unloaded again before its turn; the mark has moved on, so this spot waits for its next change
            if (chunk == null) continue;
            srm(level, chunk, pos, s.delta(), s.cap(), touched.computeIfAbsent(chunk, k -> new Int2ObjectOpenHashMap<>()));
        }
        touched.forEach((chunk, changes) -> { if (!changes.isEmpty()) send(level, chunk, changes); });
    }

    /** Salt for the column hashes: a one-way hash of the seed, never the seed itself (D5 sends it to clients). */
    public static long salt(ServerLevel level) {
        return SnowMath.mix(level.getSeed() ^ 0x57494E544552L);
    }

    /**
     * Applies the snow difference between the chunk's mark and the log now.
     *
     * <p>Both ways write straight into the chunk and read nothing outside it (reading the level while a chunk loads can
     * deadlock chunk loading). A live chunk's changes are then sent to the players watching it as section updates: the
     * level's own path (ChunkHolder.blockChanged) only sends changes in ticking chunks, so the visible chunks beyond
     * simulation distance would keep their old snow.
     *
     * @param live true for a chunk players may already have; false while it is still loading (not sent yet)
     */
    public static void update(ServerLevel level, LevelChunk chunk, boolean live) {
        WeatherLog log = WeatherLog.of(level);
        ChunkMarks marks = WinterExpansions.marks();
        SnowMark mark = marks.get(chunk);
        // A chunk without a mark (new, or from before this mod) starts from the beginning of the current year, so it
        // matches its neighbours instead of showing a bare patch. Its lakes start open (no ice stage at the mark): the
        // frost carried over from last year would otherwise count as ice already there.
        boolean fresh = mark == null || mark.year() > log.year; // later than the log: the log was reset, start over
        if (fresh) mark = new SnowMark(log.year, SnowMark.EMPTY);

        SnowConfig cfg = WinterExpansions.config();
        long salt = salt(level);
        long[] iced = mark.iced().clone();
        int maxDepth = LakeIce.maxDepth(cfg);
        double[] temps = new double[12];
        double[] snowScratch = new double[12], meltScratch = new double[12];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        Int2ObjectOpenHashMap<ShortSet> changes = live ? new Int2ObjectOpenHashMap<>() : null;
        boolean changed = false;
        // Years whose snow totals moved since the mark, decided once here rather than per column.
        SnowMark.Totals[] from = new SnowMark.Totals[log.year - mark.year() + 1], to = new SnowMark.Totals[from.length];
        boolean snowMoved = false;
        for (int y = mark.year(); y <= log.year; y++) {
            SnowMark.Totals t = log.totals(y); // null: a year from before the log existed
            SnowMark.Totals f = y == mark.year() ? mark.totals() : SnowMark.EMPTY;
            // a fresh chunk still takes the snow left from last year (D31), even before this year logged any
            if (t == null || f.sameSnow(t) && !(fresh && log.totals(y - 1) != null)) continue;
            from[y - mark.year()] = f;
            to[y - mark.year()] = t;
            snowMoved = true;
        }
        long biomeCell = Long.MAX_VALUE; // columns in one 4x4x4 biome cell share the lookup
        Holder<Biome> biome = null;
        boolean seasonal = false; // the biome's, looked up with it
        float[] adjust = SereneSeasonsCompat.adjustments(); // once per chunk, not per column (D32)

        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int x = minX + lx, z = minZ + lz;
                int groundY = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, lx, lz) + 1;
                int topY = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, lx, lz) + 1;
                pos.set(x, groundY, z);
                long cell = BlockPos.asLong(x >> 2, groundY >> 2, z >> 2);
                if (cell != biomeCell) {
                    biomeCell = cell;
                    biome = chunk.getNoiseBiome(x >> 2, groundY >> 2, z >> 2);
                    seasonal = SereneSeasonsCompat.seasonal(biome);
                }
                if (!biome.value().hasPrecipitation()) continue;
                boolean looked = false; // temps filled for this column

                // Ice first: the snow below then lands on (or stays off) the ice as it is now.
                BlockState surface = chunk.getBlockState(pos.set(x, groundY - 1, z));
                int depth = LakeIce.depth(chunk, pos, surface, SnowMark.isIced(iced, lx, lz), maxDepth);
                int groundCap = groundCap(salt, x, z, groundY, cfg);
                if (depth > 0 && depth < maxDepth) { // deeper never freezes: stage NONE at both ends
                    SereneSeasonsCompat.temperatures(biome, seasonal, adjust, pos.set(x, groundY, z), temps);
                    looked = true;
                    int was = fresh ? IceMath.NONE
                        : LakeIce.stage(salt, x, z, depth, LakeIce.frost(log, mark.year(), mark.totals(), temps, cfg), cfg);
                    int now = LakeIce.stage(salt, x, z, depth, LakeIce.frost(log, log.year, log.now, temps, cfg), cfg);
                    // Lit water: open water stays open and lit ice thaws ('was' stays, so the step is a thaw) (D30).
                    if (now != IceMath.NONE && lit(level, pos.set(x, groundY - 1, z))) now = IceMath.NONE;
                    changed |= LakeIce.apply(chunk, pos.set(x, groundY - 1, z), surface, was, now, iced, lx, lz, changes);
                    if (now == IceMath.THIN && chunk.getBlockState(pos).getBlock() == LakeIceBlock.thin) groundCap = Math.min(1, groundCap);
                }
                if (!snowMoved) continue;
                if (!looked) SereneSeasonsCompat.temperatures(biome, seasonal, adjust, pos.set(x, groundY, z), temps);

                double drift = drift(salt, x, z, cfg);
                boolean canopy = topY > groundY;
                int groundDelta = 0, canopyDelta = 0;
                for (int k = 0; k < from.length; k++) {
                    if (to[k] == null) continue; // unchanged since the mark
                    int y = mark.year() + k;
                    SnowMark.Totals last = log.totals(y - 1);
                    boolean bare = fresh && k == 0;
                    groundDelta += layerDelta(salt, x, z, y, temps, last, from[k], to[k], bare,
                        drift * (canopy ? cfg.underTreeFactor : 1), groundCap, snowScratch, meltScratch);
                    if (canopy && cfg.canopyMaxLayers > 0)
                        canopyDelta += layerDelta(salt, x, z, y, temps, last, from[k], to[k], bare, drift, cfg.canopyMaxLayers,
                            snowScratch, meltScratch);
                }
                // No new snow in block light (D30); melt still runs, so lit snow goes in the next thaw.
                if (groundDelta > 0 && lit(level, pos.set(x, groundY, z))) groundDelta = 0;
                if (canopyDelta > 0 && lit(level, pos.set(x, topY, z))) canopyDelta = 0;
                // With Snow Real Magic, a plant, fence, wall, bottom slab or stair at the ground gets SRM's snowy block.
                int srmSpot = groundDelta == 0 || !SnowRealMagicCompat.PRESENT
                    || chunk.getBlockState(pos.set(x, groundY, z)).getBlock() instanceof SlabIceBlock ? -1 : SnowRealMagicCompat.spot(
                    chunk.getBlockState(pos.set(x, groundY - 1, z)), chunk.getBlockState(pos.set(x, groundY, z)), canHoldSnow(chunk, pos));
                if (srmSpot < 0) changed |= apply(chunk, pos.set(x, groundY, z), groundDelta, groundCap, changes);
                else if (live) changed |= srm(level, chunk, pos.set(x, groundY - 1 + srmSpot, z), groundDelta, groundCap, changes);
                else rotation(level).srm.add(new SrmSpot(BlockPos.asLong(x, groundY - 1 + srmSpot, z), groundDelta, groundCap));
                if (canopy) changed |= apply(chunk, pos.set(x, topY, z), canopyDelta, cfg.canopyMaxLayers, changes);
            }
        }
        marks.set(chunk, new SnowMark(log.year, log.now.copy(), iced));
        chunk.setUnsaved(true); // the mark changed even where no block did
        if (changed && live) send(level, chunk, changes);
    }

    private static void send(ServerLevel level, LevelChunk chunk, Int2ObjectOpenHashMap<ShortSet> changes) {
        List<ServerPlayer> players = level.getChunkSource().chunkMap.getPlayers(chunk.getPos(), false);
        if (players.isEmpty()) return;
        for (var e : changes.int2ObjectEntrySet()) {
            int index = e.getIntKey();
            var packet = new ClientboundSectionBlocksUpdatePacket(
                SectionPos.of(chunk.getPos(), chunk.getSectionYFromSectionIndex(index)), e.getValue(), chunk.getSection(index));
            for (ServerPlayer p : players) p.connection.send(packet);
        }
        if (chunk.getBlockEntities().isEmpty()) return;
        // Block entities ride along: Snow Real Magic keeps the covered block in one (the level sends those only in
        // ticking chunks too).
        for (var e : changes.int2ObjectEntrySet()) {
            SectionPos section = SectionPos.of(chunk.getPos(), chunk.getSectionYFromSectionIndex(e.getIntKey()));
            for (short packed : e.getValue()) {
                BlockEntity be = chunk.getBlockEntity(section.relativeToBlockPos(packed));
                Packet<?> packet = be == null ? null : be.getUpdatePacket();
                if (packet != null) for (ServerPlayer p : players) p.connection.send(packet);
            }
        }
    }

    /** Layers at {@code to} minus layers at {@code from} for one column and one year. Scratch arrays are reused. */
    /**
     * Vanilla's rule for snow and ice forming (Biome.shouldSnow, shouldFreeze): block light below 10 (D30). Reads only
     * the light engine's own section data, never the chunk source, so it is safe while a chunk loads.
     */
    private static boolean lit(ServerLevel level, BlockPos pos) {
        return level.getBrightness(LightLayer.BLOCK, pos) >= 10;
    }

    /**
     * @param last the totals of the year before {@code year}, for the snow it left (D31); null if the log never saw it
     * @param bare the column's blocks hold none of that snow yet (a fresh chunk's first year): the from side is 0
     */
    private static int layerDelta(long salt, int x, int z, int year, double[] temps, SnowMark.Totals last, SnowMark.Totals from,
                                  SnowMark.Totals to, boolean bare, double snowFactor, int cap, double[] snow, double[] melt) {
        int start = carry(salt, x, z, year, temps, last, snowFactor, cap, snow, melt);
        int was = bare ? 0 : layers(salt, x, z, year, temps, from, snowFactor, cap, snow, melt, start);
        return layers(salt, x, z, year, temps, to, snowFactor, cap, snow, melt, start) - was;
    }

    /**
     * Layers one column holds in one year at {@code totals}: snow in its cold sub-seasons, melt in its warm ones, the
     * melt slower the nearer the column is to snowing (D28). The server takes differences of this; LoD clients (D5,
     * D16) use it directly.
     *
     * @param temps the column's temperature in each snow-year sub-season (SereneSeasonsCompat.temperatures)
     * @param snow scratch, 12 long
     * @param melt scratch, 12 long
     * @param start layers lying when the year begins ({@link #carry})
     */
    public static int layers(long salt, int x, int z, int year, double[] temps, SnowMark.Totals totals, double snowFactor,
                             int cap, double[] snow, double[] melt, int start) {
        rates(temps, totals, snowFactor, snow, melt);
        return SnowMath.layers(salt, x, z, year, snow, melt, cap, start);
    }

    /** Melt this large in one sub-season takes any cap (at most 8 layers) but once in about 10^10 columns. */
    private static final double CLEARING_MELT = 40;

    /**
     * Snow a column still held at the end of the year before {@code year} (D31), which this year's melt can then take:
     * after a summer cut short (a season set back to winter) snow would otherwise lie forever. Walks that one year from
     * nothing (older years are not followed: the LoD client knows only the last). Most years end with a summer melt
     * far larger than any cap after the last snow, so that case returns 0 without walking.
     *
     * @param last the totals of the year before; null if the log never saw it
     */
    public static int carry(long salt, int x, int z, int year, double[] temps, SnowMark.Totals last, double snowFactor,
                            int cap, double[] snow, double[] melt) {
        if (last == null) return 0;
        rates(temps, last, snowFactor, snow, melt);
        for (int i = 11; i >= 0; i--) {
            if (snow[i] > 0) return SnowMath.layers(salt, x, z, year - 1, snow, melt, cap, 0);
            if (melt[i] >= CLEARING_MELT) return 0;
        }
        return 0; // no snow all year
    }

    private static void rates(double[] temps, SnowMark.Totals totals, double snowFactor, double[] snow, double[] melt) {
        for (int i = 0; i < 12; i++) {
            boolean cold = cold(temps[i]);
            snow[i] = cold ? totals.snow()[i] * snowFactor : 0;
            melt[i] = cold ? 0 : totals.melt()[i] * SnowMath.meltShare(temps[i] - SNOW_TEMPERATURE);
        }
    }

    /**
     * Packed paths (D29): a walking player or mob presses the snow under it down 1 layer now and then, to 1. Fresh snow
     * builds on top again through the usual update, which adds only new snowfall. Entity.move calls this with stepOn's block
     * under the feet: the snow itself from 3 layers up, the ground under 2 layers.
     */
    public static void trample(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (level.isClientSide || !(entity instanceof LivingEntity) || entity.getX() == entity.xo && entity.getZ() == entity.zo) return;
        if (!state.is(Blocks.SNOW)) state = level.getBlockState(pos = pos.above());
        if (!state.is(Blocks.SNOW)) return;
        int layers = state.getValue(SnowLayerBlock.LAYERS);
        if (layers > 1 && level.random.nextDouble() < WinterExpansions.config().packChance)
            level.setBlock(pos, state.setValue(SnowLayerBlock.LAYERS, layers - 1), Block.UPDATE_ALL);
    }

    /** Most layers open ground holds at height {@code y}: the snow line (D28), the same every year. */
    public static int groundCap(long salt, int x, int z, int y, SnowConfig cfg) {
        return SnowMath.groundCap(y, SnowMath.blanketUnit(salt, x, z, 0, SnowMath.CAP_STREAM, SnowMath.BLANKET), cfg.valleyLayers, cfg.maxLayers);
    }

    /** A column's drift: its snowfall multiplier from the drift noise (D8: noise only, no wind). */
    public static double drift(long salt, int x, int z, SnowConfig cfg) {
        return 1 + cfg.driftStrength * (2 * SnowMath.driftNoise(salt, x, z, cfg.driftWavelength) - 1);
    }

    /** Below this a sub-season snows on a column instead of melting it. */
    public static boolean cold(double temperature) {
        return temperature < SNOW_TEMPERATURE;
    }

    /**
     * Adds or removes {@code delta} layers at one spot. Only air or existing snow changes: dug and built spots stay.
     * Snowfall never takes a spot above {@code cap} (snow kept from an earlier year plus this year's would otherwise
     * stack up to full blocks in biomes that never thaw); deeper snow a player made stays as it is.
     */
    private static boolean apply(LevelChunk chunk, BlockPos pos, int delta, int cap, Int2ObjectOpenHashMap<ShortSet> changes) {
        if (delta == 0) return false;
        BlockState state = chunk.getBlockState(pos);
        BlockState next;
        boolean slabIce = state.getBlock() instanceof SlabIceBlock; // snow on slab ice is its layers (D34)
        if (state.is(Blocks.SNOW) || slabIce) {
            int now = state.getValue(slabIce ? SlabIceBlock.SNOW : SnowLayerBlock.LAYERS);
            int layers = delta > 0 ? Math.min(now + delta, Math.max(now, cap)) : now + delta;
            next = slabIce ? SlabIceBlock.withSnow(state, layers)
                : layers <= 0 ? Blocks.AIR.defaultBlockState() : state.setValue(SnowLayerBlock.LAYERS, layers);
            if (next == state) return false;
        } else if (state.isAir() && delta > 0 && cap > 0 && canHoldSnow(chunk, pos)) {
            next = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, Math.min(delta, cap));
        } else {
            return false;
        }
        set(chunk, pos, next, changes);
        // Grass, podzol and mycelium show snowy sides under snow; vanilla sets that through a neighbour update.
        BlockPos below = pos.below();
        BlockState ground = chunk.getBlockState(below);
        if (ground.hasProperty(BlockStateProperties.SNOWY)) {
            boolean snowy = next.is(BlockTags.SNOW);
            if (ground.getValue(BlockStateProperties.SNOWY) != snowy)
                set(chunk, below, ground.setValue(BlockStateProperties.SNOWY, snowy), changes);
        }
        return true;
    }

    /** One Snow Real Magic spot through the level (live chunks only), with the snowy grass below it. */
    private static boolean srm(ServerLevel level, LevelChunk chunk, BlockPos pos, int delta, int cap,
                               Int2ObjectOpenHashMap<ShortSet> changes) {
        // SRM's block entity calls setChanged, whose comparator check reads up to two blocks out on each side through the
        // level: a chunk there that is not loaded would be loaded from disk on the server thread, a 100 ms stall (D32).
        // ponytail: such a spot (at the edge of the loaded area) loses this change and lags by it until the thaw takes it to
        // 0; queue it until the neighbour loads if players ever notice
        if (!surroundingsLoaded(level, pos)) return false;
        int layers = SnowRealMagicCompat.apply(level, pos, delta, cap);
        if (layers < 0) return false;
        record(chunk, pos, changes);
        BlockPos below = pos.below();
        BlockState ground = chunk.getBlockState(below);
        if (ground.hasProperty(BlockStateProperties.SNOWY) && ground.getValue(BlockStateProperties.SNOWY) != layers > 0)
            set(chunk, below, ground.setValue(BlockStateProperties.SNOWY, layers > 0), changes);
        return true;
    }

    /** Every chunk within two blocks of {@code pos} is loaded, so reading there cannot load one on the server thread. */
    private static boolean surroundingsLoaded(Level level, BlockPos pos) {
        for (int dx = -2; dx <= 2; dx += 4)
            for (int dz = -2; dz <= 2; dz += 4)
                if (level.getChunkSource().getChunkNow((pos.getX() + dx) >> 4, (pos.getZ() + dz) >> 4) == null) return false;
        return true;
    }

    private static boolean atLoadEdge; // server thread only

    /**
     * True while {@link #set} writes into a chunk that is still loading, or beside one that is not loaded: nothing hooked
     * into the chunk's block changes may read the blocks around it through the level (D36).
     */
    public static boolean atLoadEdge() {
        return atLoadEdge;
    }

    /** @param changes where a live chunk's changes are collected for its players; null while the chunk loads */
    public static void set(LevelChunk chunk, BlockPos pos, BlockState state, Int2ObjectOpenHashMap<ShortSet> changes) {
        boolean outer = atLoadEdge;
        atLoadEdge = changes == null || !surroundingsLoaded(chunk.getLevel(), pos);
        try {
            chunk.setBlockState(pos, state, false);
        } finally {
            atLoadEdge = outer;
        }
        record(chunk, pos, changes);
    }

    private static void record(LevelChunk chunk, BlockPos pos, Int2ObjectOpenHashMap<ShortSet> changes) {
        if (changes != null)
            changes.computeIfAbsent(chunk.getSectionIndex(pos.getY()), k -> new ShortOpenHashSet()).add(SectionPos.sectionRelativePos(pos));
    }

    /** SnowLayerBlock.canSurvive with SnowOnIceMixin, reading the chunk only (the column below is always in the same chunk). */
    static boolean canHoldSnow(LevelChunk chunk, BlockPos pos) {
        BlockPos below = pos.below();
        return canHoldSnow(chunk.getBlockState(below), chunk, below);
    }

    /** Whether snow can lie on {@code ground}, the block at {@code pos}. */
    public static boolean canHoldSnow(BlockState ground, BlockGetter level, BlockPos pos) {
        if (ground.is(BlockTags.SNOW_LAYER_CANNOT_SURVIVE_ON) && !ground.is(Blocks.ICE)) return false;
        if (LakeIce.slabWater(ground)) return false; // open slab water (Terrain Slabs lists slabs): its snow waits for the ice (D34)
        if (ground.is(BlockTags.SNOW_LAYER_CAN_SURVIVE_ON)) return true;
        return Block.isFaceFull(ground.getCollisionShape(level, pos), Direction.UP)
            || ground.is(Blocks.SNOW) && ground.getValue(SnowLayerBlock.LAYERS) == 8;
    }
}
