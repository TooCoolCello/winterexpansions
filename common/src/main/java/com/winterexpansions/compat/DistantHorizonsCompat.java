package com.winterexpansions.compat;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.config.EDhApiWorldCompressionMode;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGenerationStep;
import com.seibel.distanthorizons.core.api.internal.SharedApi;
import com.seibel.distanthorizons.core.dataObjects.fullData.FullDataPointIdMap;
import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.file.fullDatafile.IDataSourceUpdateListenerFunc;
import com.seibel.distanthorizons.core.file.fullDatafile.V2.FullDataSourceProviderV2;
import com.seibel.distanthorizons.core.level.IDhLevel;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import com.seibel.distanthorizons.core.util.FullDataPointUtil;
import com.seibel.distanthorizons.core.util.objects.DataCorruptedException;
import com.seibel.distanthorizons.core.wrapperInterfaces.block.IBlockStateWrapper;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.IBiomeWrapper;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper;
import com.seibel.distanthorizons.core.world.AbstractDhWorld;
import com.winterexpansions.WinterExpansions;
import com.winterexpansions.ice.LakeIce;
import com.winterexpansions.snow.LodColumn;
import com.winterexpansions.snow.SnowSync;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Far snow and ice in Distant Horizons (D5, D21), client only. DH is LGPL-3.0: common compiles against it (compileOnly,
 * never shipped) and touches only its loader-neutral core and API classes. Its public API cannot rewrite stored LoDs, so
 * this goes through DH's internal data provider and update path; when they change, the pass logs once and stays off.
 *
 * <p>Same rhythm as {@link VoxyCompat} ({@link FarPass}): a worker walks DH's stored detail-6 sections (64x64 columns)
 * around the player, nearest first, out to DH's render distance, skipping the chunks the client has loaded (DH ingests
 * those itself). Each column runs through {@link LodColumn}; the columns that changed go back, if DH still holds what was
 * read, as one partial section through DH's own update path, which merges them, bakes the sky light, saves, rebuilds the
 * coarser levels and redraws. DH keeps generating LoDs long after a join, without our snow: a listener on its saves
 * collects the detail-6 sections it stores, and every {@link #NEW_DATA_GAP_MILLIS} a short pass gives just those the
 * last pass's snow. No empty-section memory (unlike Voxy): an empty read costs DH next to nothing, and the listener
 * catches sections that fill.
 */
public final class DistantHorizonsCompat {
    private static final long NEW_DATA_GAP_MILLIS = 10_000; // batches DH's new sections into one short pass
    private static final int IN_FLIGHT = 4; // our writes queued on DH's chunk-to-LoD pool at once; its own chunks share it
    private static final boolean PRESENT = present();

    private static boolean failed; // DH changed: off for the session
    private static final FarPass due = new FarPass("winterexpansions-dh");
    private static @Nullable Object world; // the DH world of the last tick
    private static @Nullable Object listened; // the DH data provider the listener is on
    private static final Set<Long> stored = ConcurrentHashMap.newKeySet(); // detail-6 sections DH saved since the last pass
    private static final Set<Long> ours = ConcurrentHashMap.newKeySet(); // detail-6 sections our own write is updating now
    private static long lastNewData;

    private DistantHorizonsCompat() {}

    private static boolean present() {
        try {
            Class.forName("com.seibel.distanthorizons.core.api.internal.SharedApi", false, DistantHorizonsCompat.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /** Each client tick, from the loader. */
    public static void clientTick() {
        if (!PRESENT || failed || !WinterExpansions.config().farSnow) return;
        ClientLevel level = Minecraft.getInstance().level;
        Player player = Minecraft.getInstance().player;
        if (level == null || player == null) return;
        try {
            Dh.tick(level, player);
        } catch (Throwable e) {
            WinterExpansions.LOG.warn("Distant Horizons far snow is off for this session", e);
            failed = true;
        }
    }

    /** Everything that names a DH type, so none loads while DH is absent. */
    private static final class Dh {
        static void tick(ClientLevel level, Player player) {
            AbstractDhWorld w = SharedApi.getAbstractDhWorld();
            if (w == null || DhApi.Delayed.configs == null || DhApi.Delayed.wrapperFactory == null) return;
            if (w != world) {
                world = w;
                due.reset();
            }
            String dim = level.dimension().location().toString();
            IDhLevel dh = null;
            for (IDhLevel l : w.getAllLoadedLevels()) if (dim.equals(l.getLevelWrapper().getDimensionName())) dh = l;
            if (dh == null) return;
            FullDataSourceProviderV2 provider = dh.getFullDataProvider();
            if (provider != listened) {
                if (listened != null) ((FullDataSourceProviderV2) listened).removeDataSourceUpdateListener(LISTENER);
                provider.addDataSourceUpdateListener(LISTENER);
                listened = provider;
                stored.clear();
            }
            int radius = DhApi.Delayed.configs.graphics().chunkRenderDistance().getValue(); // chunks
            SnowSync sync = due.due(level, player, radius * 4);
            if (sync != null) {
                stored.clear(); // the whole walk covers them; saves from here on come back
                due.start(new Pass(w, dh, level, player, sync, radius, null)::run);
                return;
            }
            sync = due.idle();
            long now = System.currentTimeMillis();
            if (sync == null || stored.isEmpty() || now - lastNewData < NEW_DATA_GAP_MILLIS
                || !sync.dimension().equals(level.dimension().location())) return;
            lastNewData = now;
            List<Long> only = new ArrayList<>(stored);
            stored.removeAll(only);
            due.start(new Pass(w, dh, level, player, sync, radius, only)::run);
        }

        // On DH's update thread, under its section lock: only note the section. Our own writes come back here too: each
        // skips its one save, so a join does not re-read every section it just wrote (D23).
        // ponytail: when DH saves its own data in that section while our write is queued, whichever save comes first is
        // skipped and the other still counts; if ours changed nothing and saved nothing, DH's is lost until the next pass
        private static final IDataSourceUpdateListenerFunc<FullDataSourceV2> LISTENER = src -> {
            long pos = src.getPos();
            if (DhSectionPos.getDetailLevel(pos) == 6 && !ours.remove(pos)) stored.add(pos);
        };
    }

    /** One walk over the stored sections around the player, or over DH's newly saved ones. Runs on the worker; reads the client only through copies. */
    private static final class Pass {
        private final AbstractDhWorld world;
        private final IDhLevel dh;
        private final FullDataSourceProviderV2 provider;
        private final ILevelWrapper wrapper;
        private final ClientLevel level;
        private final SnowSync sync;
        private final @Nullable List<Long> only; // DH's newly saved sections; null: the whole walk
        private final int px, pz, skipChunks, radius, minY, height, maxDepth;
        private final Map<BlockState, IBlockStateWrapper> wrappers = new IdentityHashMap<>();
        private final Map<BlockState, Int2IntOpenHashMap> newIds = new IdentityHashMap<>();
        private final double[] temps = new double[12];
        // per section, by DH id: the block state and biome, null until looked up
        private BlockState[] states = new BlockState[0];
        private @Nullable Holder<Biome>[] biomes;
        private int sections, columns, written, stale;
        private long writeNanos;
        /** DH's writes still running, oldest first: they run on DH's own pool while this pass reads on. */
        private final ArrayDeque<CompletableFuture<Void>> writing = new ArrayDeque<>();

        @SuppressWarnings("unchecked")
        Pass(AbstractDhWorld world, IDhLevel dh, ClientLevel level, Player player, SnowSync sync, int radiusChunks,
             @Nullable List<Long> only) {
            this.world = world;
            this.dh = dh;
            this.provider = dh.getFullDataProvider();
            this.wrapper = dh.getLevelWrapper();
            this.level = level;
            this.sync = sync;
            this.only = only;
            this.px = player.getBlockX();
            this.pz = player.getBlockZ();
            this.skipChunks = Minecraft.getInstance().options.getEffectiveRenderDistance() + 1;
            this.radius = Math.max(1, (radiusChunks + 3) >> 2); // in detail-6 sections, 4 chunks wide
            this.minY = wrapper.getMinHeight();
            this.height = wrapper.getMaxHeight() - minY;
            this.maxDepth = LakeIce.maxDepth(sync.cfg());
            this.biomes = new Holder[0];
        }

        void run() {
            long start = System.nanoTime();
            try {
                if (only != null) {
                    for (long pos : only) {
                        if (Minecraft.getInstance().level != level || SharedApi.getAbstractDhWorld() != world) return;
                        if (!section(DhSectionPos.getX(pos), DhSectionPos.getZ(pos))) return;
                    }
                    return;
                }
                int cx = px >> 6, cz = pz >> 6;
                for (int r = 0; r <= radius; r++)
                    for (int dx = -r; dx <= r; dx++)
                        for (int dz = -r; dz <= r; dz++) {
                            if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                            if (Minecraft.getInstance().level != level || SharedApi.getAbstractDhWorld() != world) return;
                            if (!section(cx + dx, cz + dz)) return;
                        }
            } catch (Throwable e) {
                WinterExpansions.LOG.warn("Distant Horizons far snow pass stopped", e);
            } finally {
                while (!writing.isEmpty()) waitOldest();
                WinterExpansions.LOG.info("Distant Horizons far snow{}: {} sections, {} columns changed, {} sections written"
                    + " ({} columns left to newer data) in {} ms, {} ms of it waiting on DH's writes", only == null ? "" : " (new data)", sections,
                    columns, written, stale, (System.nanoTime() - start) / 1_000_000, writeNanos / 1_000_000);
            }
        }

        /** One detail-6 section at section x, z; false once DH has shut down. */
        private boolean section(int sx, int sz) throws DataCorruptedException {
            int pcx = px >> 4, pcz = pz >> 4; // the client's own chunks: DH ingests those
            int ddx = Math.max(0, Math.max(sx * 4 - pcx, pcx - (sx * 4 + 3))), ddz = Math.max(0, Math.max(sz * 4 - pcz, pcz - (sz * 4 + 3)));
            if (Math.max(ddx, ddz) <= skipChunks) return true;
            long pos = DhSectionPos.encode((byte) 6, sx, sz);
            // the columns this section changes: index (z << 6 | x), the column read, the column to write
            List<Integer> at = new ArrayList<>();
            List<LongArrayList> olds = new ArrayList<>(), news = new ArrayList<>();
            try (FullDataSourceV2 src = provider.get(pos)) {
                if (src == null) return false;
                sections++;
                if (src.isEmpty) return true;
                states = new BlockState[src.mapping.size()];
                biomes = new Holder[states.length];
                newIds.clear();
                for (int z = 0; z < 64; z++)
                    for (int x = 0; x < 64; x++) {
                        LongArrayList col = src.tryGetColumnAtRelPos(x, z);
                        if (col == null || col.isEmpty()) continue;
                        LongArrayList out = column(src, col, (sx << 6) + x, (sz << 6) + z);
                        if (out == null) continue;
                        at.add(z << 6 | x);
                        olds.add(new LongArrayList(col));
                        news.add(out);
                    }
                columns += at.size();
                if (at.isEmpty()) return true;

                // D20: each column goes back only where DH still holds what was read: a chunk it took in meanwhile wins.
                // ponytail: DH merges under its own lock after this check, so a chunk landing in between still loses;
                // the next pass mends it
                FullDataSourceV2 in = FullDataSourceV2.createEmpty(pos);
                boolean sent = false;
                try (FullDataSourceV2 fresh = provider.get(pos)) {
                    if (fresh == null) return false;
                    in.mapping.addAll(src.mapping); // the same ids as src
                    int set = 0;
                    for (int k = 0; k < at.size(); k++) {
                        int i = at.get(k), x = i & 63, z = i >> 6;
                        if (!same(fresh.tryGetColumnAtRelPos(x, z), fresh.mapping, olds.get(k), src.mapping)) {
                            stale++;
                            continue;
                        }
                        int index = FullDataSourceV2.relativePosToIndex(x, z);
                        in.setSingleColumn(news.get(k), x, z, EDhApiWorldGenerationStep.fromValue(src.columnGenerationSteps.getByte(index)),
                            compression(src.columnWorldCompressionMode.getByte(index)));
                        set++;
                    }
                    if (set == 0) return true;
                    in.isEmpty = false;
                    in.applyToParent = true; // DH rebuilds the coarser levels from it
                    while (writing.size() >= IN_FLIGHT) waitOldest();
                    ours.add(pos);
                    writing.add(dh.updateDataSourcesAsync(in).whenComplete((r, e) -> { // DH saves and calls the listener before this
                        ours.remove(pos);
                        in.close(); // as DH closes its own
                    }));
                    sent = true;
                    written++;
                } finally {
                    if (!sent) in.close();
                }
            }
            return true;
        }

        private void waitOldest() {
            long w = System.nanoTime();
            writing.poll().join();
            writeNanos += System.nanoTime() - w;
        }

        /**
         * One column, top down as DH keeps it, through {@link LodColumn}: the new column, or null when nothing changed. The
         * part from the ground's water bottom up to one block over the highest block that is not air is laid out a block at a
         * time; DH points under and over it (DH stores the sky as air points, a few hundred blocks) are kept as they are.
         */
        private @Nullable LongArrayList column(FullDataSourceV2 src, LongArrayList col, int x, int z) throws DataCorruptedException {
            int n = col.size(), g = -1;
            for (int p = 0; p < n && g < 0; p++) if (LodColumn.ground(state(src, FullDataPointUtil.getId(col.getLong(p))))) g = p;
            if (g < 0) return null;
            long groundPoint = col.getLong(g);
            int top = FullDataPointUtil.getBottomY(col.getLong(0)) + FullDataPointUtil.getHeight(col.getLong(0)); // relative, exclusive
            int solid = 0; // the highest point that is not air; the ground at the latest
            while (state(src, FullDataPointUtil.getId(col.getLong(solid))).isAir()) solid++;
            int solidTop = FullDataPointUtil.getBottomY(col.getLong(solid)) + FullDataPointUtil.getHeight(col.getLong(solid));
            // one more on top: the air a top block's snow goes into (stored air over it, or unstored above the column)
            int hi = solidTop < top ? solidTop + 1 : top + (top < height ? 1 : 0);
            int lo = Math.max(FullDataPointUtil.getBottomY(col.getLong(n - 1)), // the column's own bottom: nothing is laid out under it
                FullDataPointUtil.getBottomY(groundPoint) + FullDataPointUtil.getHeight(groundPoint) - 1 - maxDepth - 1);
            int len = hi - lo;
            BlockState[] blocks = new BlockState[len];
            long[] from = new long[len]; // the DH point each block comes from; the ground's, with sky light only, above the column
            Arrays.fill(from, FullDataPointUtil.setSkyLight(FullDataPointUtil.setBlockLight(groundPoint, (byte) 0), 15));
            Arrays.fill(blocks, Blocks.AIR.defaultBlockState());
            for (int p = 0; p < n; p++) {
                long d = col.getLong(p);
                int b = FullDataPointUtil.getBottomY(d), t = b + FullDataPointUtil.getHeight(d);
                if (t <= lo) break;
                BlockState s = state(src, FullDataPointUtil.getId(d));
                for (int y = Math.max(b, lo), e = Math.min(t, hi); y < e; y++) {
                    blocks[y - lo] = s;
                    from[y - lo] = d;
                }
            }
            BlockState[] before = blocks.clone();
            LodColumn.update(sync, x, z, blocks, minY + lo, y -> biome(src, FullDataPointUtil.getId(from[y - minY - lo])), temps);
            boolean changed = false;
            for (int y = 0; y < len && !changed; y++) changed = blocks[y] != before[y];
            if (!changed) return null;

            LongArrayList out = new LongArrayList(n + 2);
            for (int p = 0; p < n; p++) { // what lies over the laid-out part
                long d = col.getLong(p);
                int b = FullDataPointUtil.getBottomY(d), t = b + FullDataPointUtil.getHeight(d);
                if (t <= hi) break;
                int nb = Math.max(b, hi);
                add(out, FullDataPointUtil.setHeight(FullDataPointUtil.setBottomY(d, nb), t - nb));
            }
            for (int y = len - 1; y >= 0; y--) {
                long d = from[y];
                if (lo + y >= top && blocks[y].isAir()) continue; // the air above the column stays unstored
                int id = blocks[y] == before[y] ? FullDataPointUtil.getId(d) : newId(src, FullDataPointUtil.getId(d), blocks[y]);
                add(out, FullDataPointUtil.encode(id, 1, lo + y, (byte) FullDataPointUtil.getBlockLight(d), (byte) FullDataPointUtil.getSkyLight(d)));
            }
            for (int p = 0; p < n; p++) { // what lies under the laid-out part
                long d = col.getLong(p);
                int b = FullDataPointUtil.getBottomY(d);
                if (b >= lo) continue;
                add(out, FullDataPointUtil.setHeight(d, Math.min(lo, b + FullDataPointUtil.getHeight(d)) - b));
            }
            return out;
        }

        /** The id of block s on the biome of id from, kept per section: DH's own lookup builds and hashes the pair each time. */
        private int newId(FullDataSourceV2 src, int from, BlockState s) {
            Int2IntOpenHashMap ids = newIds.computeIfAbsent(s, k -> {
                Int2IntOpenHashMap m = new Int2IntOpenHashMap();
                m.defaultReturnValue(-1);
                return m;
            });
            int id = ids.get(from);
            if (id < 0) ids.put(from, id = src.mapping.addIfNotPresentAndGetId(src.mapping.getBiomeWrapper(from), wrap(s)));
            return id;
        }

        /** Appends a point under the last one, merged into it when they hold the same id and light, as DH stores them. */
        private static void add(LongArrayList out, long d) {
            int last = out.size() - 1;
            if (last >= 0) {
                long above = out.getLong(last);
                if (FullDataPointUtil.setBottomY(FullDataPointUtil.setHeight(above, 0), 0) == FullDataPointUtil.setBottomY(FullDataPointUtil.setHeight(d, 0), 0)) {
                    out.set(last, FullDataPointUtil.setBottomY(FullDataPointUtil.setHeight(above,
                        FullDataPointUtil.getHeight(above) + FullDataPointUtil.getHeight(d)), FullDataPointUtil.getBottomY(d)));
                    return;
                }
            }
            out.add(d);
        }

        /**
         * Whether DH still holds the column read: the same points, block and biome. Ids are compared through each map's
         * pairs, not remapped: a map DH reads from disk has an empty lookup, so its merge would hand out new ids for all.
         */
        private static boolean same(@Nullable LongArrayList now, FullDataPointIdMap nowMap, LongArrayList read, FullDataPointIdMap readMap) {
            if (now == null || now.size() != read.size()) return false;
            for (int i = 0; i < read.size(); i++) {
                long a = now.getLong(i), b = read.getLong(i);
                if (FullDataPointUtil.setId(a, 0) != FullDataPointUtil.setId(b, 0)) return false;
                int ia = FullDataPointUtil.getId(a), ib = FullDataPointUtil.getId(b);
                if (!nowMap.getBlockStateWrapper(ia).equals(readMap.getBlockStateWrapper(ib))
                    || !nowMap.getBiomeWrapper(ia).equals(readMap.getBiomeWrapper(ib))) return false;
            }
            return true;
        }

        private static EDhApiWorldCompressionMode compression(byte value) {
            for (EDhApiWorldCompressionMode m : EDhApiWorldCompressionMode.values()) if (m.value == value) return m;
            return EDhApiWorldCompressionMode.MERGE_SAME_BLOCKS; // what DH's own API import uses
        }

        private BlockState state(FullDataSourceV2 src, int id) {
            BlockState s = states[id];
            if (s == null)
                states[id] = s = src.mapping.getBlockStateWrapper(id).getWrappedMcObject() instanceof BlockState b ? b : Blocks.AIR.defaultBlockState();
            return s;
        }

        @SuppressWarnings("unchecked")
        private @Nullable Holder<Biome> biome(FullDataSourceV2 src, int id) {
            if (biomes[id] == null) {
                IBiomeWrapper w = src.mapping.getBiomeWrapper(id);
                biomes[id] = w != null && w.getWrappedMcObject() instanceof Holder<?> h ? (Holder<Biome>) h : null;
            }
            return biomes[id];
        }

        private IBlockStateWrapper wrap(BlockState state) {
            return wrappers.computeIfAbsent(state, s -> (IBlockStateWrapper) DhApi.Delayed.wrapperFactory.getBlockStateWrapper(new Object[] {s}, wrapper));
        }
    }
}
