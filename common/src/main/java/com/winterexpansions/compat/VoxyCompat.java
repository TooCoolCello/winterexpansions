package com.winterexpansions.compat;

import com.winterexpansions.WinterExpansions;
import com.winterexpansions.ice.LakeIce;
import com.winterexpansions.snow.LodColumn;
import com.winterexpansions.snow.SnowSync;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Far snow and ice in Voxy (D5, D16 to D19), client only. Voxy is all rights reserved: this class is never compiled
 * against it and copies none of it; it finds Voxy's public classes at run time and does nothing when they are absent.
 *
 * <p>Each client tick: on a Voxy world not seen yet, mark snow layers as light-blocking in its block table (D18). When
 * a sync for this dimension could change the far snow ({@link SnowSync#changedSince}), or the player has gone a
 * quarter of Voxy's distance, and a minute has passed since the last (D20), a worker thread walks Voxy's stored
 * level-0 sections around the player, nearest first, out to Voxy's render distance, skipping the chunks the client
 * has loaded (Voxy ingests those itself) and stacks it found empty lately. Each 32x32 column stack is read top down
 * until every column's ground and the water under it are in hand, run through {@link LodColumn}, and each 16-block
 * section that changed is read again and gets only the voxels that changed, where Voxy still holds what was read, then
 * goes back through Voxy's own write path (mip, then insertUpdate), which rebuilds its coarser levels and meshes.
 */
public final class VoxyCompat {
    private static final long MIN_GAP_MILLIS = 60_000; // the sync's period: at most one pass per sync (D20)
    private static final int RECHECK_PASSES = 16; // a stack found empty is read again after this many passes (D20)
    // Voxy's voxel id: block id 20 bits at 27 (0 is air), biome 9 at 47, light 8 at 56 (sky | block << 4)
    private static final long BLOCK = 0xFFFFFL << 27, BIOME = 0x1FFL << 47, LIGHT = 0xFFL << 56;
    private static final long SKY = 15L << 56; // what Voxy reads where it stored nothing

    private static boolean failed; // Voxy absent or changed: off for the session
    private static @Nullable Api api;
    private static @Nullable Object marked; // the engine whose snow is marked (D18)
    private static long lastPass;
    private static @Nullable SnowSync lastSync; // the sync the last pass used
    private static int lastX, lastZ, passes;
    private static Long2IntOpenHashMap empty = new Long2IntOpenHashMap(); // this engine's empty stacks: stack -> the pass that found it
    private static @Nullable Thread worker;

    private VoxyCompat() {}

    /** Reflective handles on Voxy's classes, all looked up once. */
    private record Api(Method ofEngine, Method getMapper, Method isLive, Method acquireIfExists, Method acquireRef, Method releaseRef,
                       Method copyDataTo, Method release, Method stateOf, Method idOf, Method stateEntries, Method biomeEntries,
                       Field entryState, Field entryOpacity, Field biomeId, Field biomeName, Constructor<?> newSection, Field nonAir,
                       Method setPosition,
                       Method mip, Method insertUpdate, @Nullable Field config, @Nullable Field distance) {
        static Api find(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> id = cls(loader, "commonImpl.WorldIdentifier"), engine = cls(loader, "common.world.WorldEngine"),
                section = cls(loader, "common.world.WorldSection"), mapper = cls(loader, "common.world.other.Mapper"),
                state = cls(loader, "common.world.other.Mapper$StateEntry"), biome = cls(loader, "common.world.other.Mapper$BiomeEntry"),
                vs = cls(loader, "common.voxelization.VoxelizedSection"),
                mipper = cls(loader, "common.voxelization.WorldVoxilizedSectionMipper"), updater = cls(loader, "common.world.WorldUpdater");
            Field opacity = state.getField("opacity");
            opacity.setAccessible(true); // final: D18 writes it
            Field config = null, distance = null;
            try {
                Class<?> cfg = cls(loader, "client.config.VoxyConfig");
                config = cfg.getField("CONFIG");
                distance = cfg.getField("sectionRenderDistance");
            } catch (ReflectiveOperationException e) {
                WinterExpansions.LOG.info("Voxy's render distance not found, far snow goes out 4096 blocks");
            }
            return new Api(id.getMethod("ofEngineNullable", net.minecraft.world.level.Level.class), engine.getMethod("getMapper"),
                engine.getMethod("isLive"), engine.getMethod("acquireIfExists", int.class, int.class, int.class, int.class),
                engine.getMethod("acquireRef"), engine.getMethod("releaseRef"), section.getMethod("copyDataTo", long[].class),
                section.getMethod("release"), mapper.getMethod("getBlockStateFromBlockId", int.class),
                mapper.getMethod("getIdForBlockState", BlockState.class), mapper.getMethod("getStateEntries"),
                mapper.getMethod("getBiomeEntries"), state.getField("state"), opacity, biome.getField("id"), biome.getField("biome"),
                vs.getConstructor(long[].class), vs.getField("lvl0NonAirCount"), vs.getMethod("setPosition", int.class, int.class, int.class),
                mipper.getMethod("mipSection", vs, mapper), updater.getMethod("insertUpdate", engine, vs), config, distance);
        }

        private static Class<?> cls(ClassLoader loader, String name) throws ClassNotFoundException {
            return Class.forName("me.cortex.voxy." + name, false, loader);
        }
    }

    /** Each client tick, from the loader. */
    public static void clientTick() {
        if (failed || !WinterExpansions.config().farSnow) return;
        ClientLevel level = Minecraft.getInstance().level;
        var player = Minecraft.getInstance().player;
        if (level == null || player == null) return;
        try {
            if (api == null && (api = find(level)) == null) {
                failed = true;
                return;
            }
            Object engine = api.ofEngine.invoke(null, level);
            if (engine == null || !(boolean) api.isLive.invoke(engine)) return;
            if (engine != marked) {
                markSnow(api, api.getMapper.invoke(engine));
                marked = engine;
                lastPass = 0; // a new world: a pass as soon as its sync is in
                lastSync = null;
                empty = new Long2IntOpenHashMap(); // a pass still on the old engine keeps the old map
            }
            SnowSync sync = SnowSync.client;
            if (sync == null || !sync.dimension().equals(level.dimension().location()) || worker != null && worker.isAlive()) return;
            long now = System.currentTimeMillis();
            int moved = Math.max(Math.abs(player.getBlockX() - lastX), Math.abs(player.getBlockZ() - lastZ));
            if (now - lastPass < MIN_GAP_MILLIS || !sync.changedSince(lastSync) && moved < distance(api) * 64) return;
            lastPass = now;
            lastSync = sync;
            lastX = player.getBlockX();
            lastZ = player.getBlockZ();
            Pass pass = new Pass(api, engine, level, sync, empty, ++passes);
            worker = Thread.ofPlatform().name("winterexpansions-voxy").daemon().priority(Thread.MIN_PRIORITY).start(pass::run);
        } catch (Throwable e) {
            WinterExpansions.LOG.warn("Voxy far snow is off for this session", e);
            failed = true;
        }
    }

    private static @Nullable Api find(ClientLevel level) {
        // Voxy's classes may live in another loader (Roxy on NeoForge); its mixin interface on Level leads to it.
        for (ClassLoader loader : new ClassLoader[] {VoxyCompat.class.getClassLoader(), Thread.currentThread().getContextClassLoader(),
            voxyLoader(level.getClass())}) {
            if (loader == null) continue;
            try {
                return Api.find(loader);
            } catch (ClassNotFoundException | NoClassDefFoundError e) {
                // not this loader
            } catch (ReflectiveOperationException | RuntimeException e) {
                WinterExpansions.LOG.warn("Voxy is here but not as expected; far snow is off", e);
                return null;
            }
        }
        return null;
    }

    /** Voxy's render distance, in its units of 256 blocks. */
    private static float distance(Api api) throws ReflectiveOperationException {
        return api.distance == null || api.config == null ? 16 : api.distance.getFloat(api.config.get(null));
    }

    private static @Nullable ClassLoader voxyLoader(Class<?> c) {
        for (; c != null; c = c.getSuperclass())
            for (Class<?> i : c.getInterfaces())
                if (i.getName().startsWith("me.cortex.voxy.")) return i.getClassLoader();
        return null;
    }

    /**
     * D18: snow layers 1 to 7 block all light in Voxy's table, as its leaves do, so its coarser levels keep them. All 8
     * states are registered first so none is added later unmarked.
     */
    private static void markSnow(Api api, Object mapper) throws ReflectiveOperationException {
        for (int layers = 1; layers <= 8; layers++)
            api.idOf.invoke(mapper, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, layers));
        for (Object entry : (Object[]) api.stateEntries.invoke(mapper))
            if (((BlockState) api.entryState.get(entry)).is(Blocks.SNOW)) api.entryOpacity.setInt(entry, 15);
    }

    /** One walk over the stored sections around the player. Runs on the worker; reads the client only through copies. */
    private static final class Pass {
        private final Api api;
        private final Object engine, mapper;
        private final ClientLevel level;
        private final SnowSync sync;
        private final Registry<Biome> biomes;
        private final Long2IntOpenHashMap empty;
        private final int pass, px, pz, skipChunks, radius, minY, maxY, maxDepth, top, count;
        private final long[][] data; // per section of a stack, top first: reused by every stack
        private final boolean[] present; // whether Voxy stored that section
        private final long[] fresh = new long[32768];
        private final int[] ground = new int[1024];
        // the voxels one stack changes: section index << 15 | voxel index, the id read, the id to write
        private int[] at = new int[256];
        private long[] olds = new long[256], news = new long[256];
        private int changes;
        private BlockState[] states = new BlockState[0];
        @SuppressWarnings("unchecked")
        private @Nullable Holder<Biome>[] biomeHolders = new Holder[0];
        private final Map<BlockState, Integer> blockIds = new IdentityHashMap<>();
        private int stacks, known, columns, written, stale;

        Pass(Api api, Object engine, ClientLevel level, SnowSync sync, Long2IntOpenHashMap empty, int pass)
            throws ReflectiveOperationException {
            this.api = api;
            this.engine = engine;
            this.mapper = api.getMapper.invoke(engine);
            this.level = level;
            this.sync = sync;
            this.empty = empty;
            this.pass = pass;
            this.biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
            var player = Minecraft.getInstance().player;
            this.px = player == null ? 0 : player.getBlockX();
            this.pz = player == null ? 0 : player.getBlockZ();
            this.skipChunks = Minecraft.getInstance().options.getEffectiveRenderDistance() + 1;
            this.radius = Math.max(1, (int) (distance(api) * 8)); // in level-0 sections (32 blocks): Voxy counts 256 blocks a unit
            this.minY = level.getMinBuildHeight();
            this.maxY = level.getMaxBuildHeight();
            this.maxDepth = LakeIce.maxDepth(sync.cfg());
            this.top = (maxY - 1) >> 5;
            this.count = top - (minY >> 5) + 1;
            this.data = new long[count][32768];
            this.present = new boolean[count];
        }

        void run() {
            long start = System.nanoTime();
            try {
                api.acquireRef.invoke(engine);
                try {
                    int cx = px >> 5, cz = pz >> 5;
                    for (int r = 0; r <= radius; r++)
                        for (int dx = -r; dx <= r; dx++)
                            for (int dz = -r; dz <= r; dz++) {
                                if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                                if (Minecraft.getInstance().level != level || !(boolean) api.isLive.invoke(engine)) return;
                                stack(cx + dx, cz + dz);
                            }
                } finally {
                    api.releaseRef.invoke(engine);
                }
            } catch (Throwable e) {
                WinterExpansions.LOG.warn("Voxy far snow pass stopped", e);
            } finally {
                WinterExpansions.LOG.info("Voxy far snow: {} section stacks ({} known empty), {} columns changed, {} sections written"
                    + " ({} voxels left to newer data) in {} ms", stacks, known, columns, written, stale, (System.nanoTime() - start) / 1_000_000);
            }
        }

        /** One 32x32 column stack of level-0 sections at section x, z. */
        private void stack(int sx, int sz) throws ReflectiveOperationException {
            long key = ChunkPos.asLong(sx, sz);
            int pcx = px >> 4, pcz = pz >> 4; // the client's own chunks: Voxy ingests those
            int ddx = Math.max(0, Math.max(sx * 2 - pcx, pcx - (sx * 2 + 1))), ddz = Math.max(0, Math.max(sz * 2 - pcz, pcz - (sz * 2 + 1)));
            if (Math.max(ddx, ddz) <= skipChunks) {
                empty.remove(key); // Voxy may be storing it now
                return;
            }
            if (empty.containsKey(key) && pass - empty.get(key) < RECHECK_PASSES) {
                known++;
                return;
            }
            Arrays.fill(ground, Integer.MIN_VALUE); // per column (z << 5 | x): the ground's block y, MIN_VALUE until found
            int found = 0, need = Integer.MIN_VALUE, loaded = 0;
            for (int i = 0; i < count; i++) {
                int sy = top - i;
                if (found == 1024 && (sy << 5) + 31 < need) break; // every ground and the water under it is in
                loaded = i + 1;
                long[] d = data[i];
                if (!(present[i] = read(sx, sy, sz, d))) continue;
                for (int c = 0; c < 1024; c++) {
                    if (ground[c] != Integer.MIN_VALUE) continue;
                    for (int y = 31; y >= 0; y--)
                        if (LodColumn.ground(state(d[y << 10 | c]))) {
                            ground[c] = (sy << 5) + y;
                            found++;
                            break;
                        }
                }
                if (found == 1024 && need == Integer.MIN_VALUE) {
                    need = Integer.MAX_VALUE;
                    for (int g : ground) need = Math.min(need, g - maxDepth - 1);
                }
            }
            stacks++;
            if (found == 0) {
                empty.put(key, pass);
                return;
            }
            empty.remove(key);

            int lowY = (top - loaded + 1) << 5, height = loaded << 5;
            BlockState[] col = new BlockState[height], before = new BlockState[height];
            long[] ids = new long[height];
            double[] temps = new double[12];
            changes = 0;
            for (int c = 0; c < 1024; c++) {
                if (ground[c] == Integer.MIN_VALUE) continue;
                for (int y = 0; y < height; y++) {
                    int i = loaded - 1 - (y >> 5);
                    ids[y] = present[i] ? data[i][(y & 31) << 10 | c] : SKY;
                    col[y] = before[y] = state(ids[y]);
                }
                int x = (sx << 5) + (c & 31), z = (sz << 5) + (c >> 5);
                LodColumn.update(sync, x, z, col, lowY, y -> biome(ids[y - lowY]), temps);
                long groundBiome = ids[ground[c] - lowY] & BIOME;
                boolean changed = false;
                for (int y = 0; y < height; y++) {
                    if (col[y] == before[y]) continue;
                    long old = ids[y];
                    long id = col[y].isAir() ? old & LIGHT
                        : old & LIGHT | (long) blockId(col[y]) << 27 | ((old & BLOCK) == 0 ? groundBiome : old & BIOME);
                    change((loaded - 1 - (y >> 5)) << 15 | (y & 31) << 10 | c, old, id);
                    changed = true;
                }
                if (changed) columns++;
            }
            if (changes == 0) return;

            // D20: each changed section is read again right before the write, and gets only this pass's voxels, and only
            // where Voxy still holds what was read: a chunk it took in meanwhile wins over far snow worked out from older data.
            // ponytail: Voxy itself writes without a lock, so a chunk landing between this read and insertUpdate still loses;
            // the next pass mends it
            boolean[] dirty = new boolean[8];
            for (int i = 0; i < loaded; i++) {
                boolean any = false;
                for (int k = 0; k < changes && !any; k++) any = at[k] >> 15 == i;
                if (!any) continue;
                if (!read(sx, top - i, sz, fresh)) Arrays.fill(fresh, SKY);
                Arrays.fill(dirty, false);
                for (int k = 0; k < changes; k++) {
                    if (at[k] >> 15 != i) continue;
                    int v = at[k] & 32767;
                    if (fresh[v] != olds[k]) {
                        stale++;
                        continue;
                    }
                    fresh[v] = news[k];
                    dirty[v >> 14 << 2 | (v >> 9 & 1) << 1 | (v >> 4 & 1)] = true; // y half, z half, x half
                }
                for (int sub = 0; sub < 8; sub++)
                    if (dirty[sub]) write(fresh, sx, top - i, sz, sub);
            }
        }

        /** Copies Voxy's level-0 section into {@code into}; false, with {@code into} untouched, when Voxy stored none. */
        private boolean read(int sx, int sy, int sz, long[] into) throws ReflectiveOperationException {
            Object section = api.acquireIfExists.invoke(engine, 0, sx, sy, sz);
            if (section == null) return false;
            try {
                api.copyDataTo.invoke(section, (Object) into);
            } finally {
                api.release.invoke(section);
            }
            return true;
        }

        private void change(int where, long old, long id) {
            if (changes == at.length) {
                at = Arrays.copyOf(at, changes * 2);
                olds = Arrays.copyOf(olds, changes * 2);
                news = Arrays.copyOf(news, changes * 2);
            }
            at[changes] = where;
            olds[changes] = old;
            news[changes++] = id;
        }

        /** One 16-block section back through Voxy's own write path, as its importers do. */
        private void write(long[] d, int sx, int sy, int sz, int sub) throws ReflectiveOperationException {
            int ox = (sub & 1) << 4, oz = (sub >> 1 & 1) << 4, oy = (sub >> 2) << 4, nonAir = 0;
            long[] out = new long[4681]; // level 0 (16^3, y << 8 | z << 4 | x), then Voxy's mips
            for (int y = 0; y < 16; y++)
                for (int z = 0; z < 16; z++)
                    for (int x = 0; x < 16; x++) {
                        long id = d[(oy + y) << 10 | (oz + z) << 5 | ox + x];
                        out[y << 8 | z << 4 | x] = id;
                        if ((id & BLOCK) != 0) nonAir++;
                    }
            Object section = api.newSection.newInstance((Object) out);
            api.nonAir.setInt(section, nonAir);
            api.mip.invoke(null, section, mapper);
            api.setPosition.invoke(section, sx * 2 + (sub & 1), sy * 2 + (sub >> 2), sz * 2 + (sub >> 1 & 1));
            api.insertUpdate.invoke(null, engine, section);
            written++;
        }

        private BlockState state(long id) throws ReflectiveOperationException {
            int block = (int) ((id & BLOCK) >>> 27);
            if (block >= states.length) states = Arrays.copyOf(states, Math.max(block + 1, states.length * 2));
            BlockState s = states[block];
            if (s == null) states[block] = s = (BlockState) api.stateOf.invoke(mapper, block);
            return s;
        }

        private int blockId(BlockState state) {
            return blockIds.computeIfAbsent(state, s -> {
                try {
                    return (Integer) api.idOf.invoke(mapper, s);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            });
        }

        private @Nullable Holder<Biome> biome(long id) {
            int b = (int) ((id & BIOME) >>> 47);
            if (b >= biomeHolders.length) {
                try {
                    Object[] entries = (Object[]) api.biomeEntries.invoke(mapper);
                    biomeHolders = Arrays.copyOf(biomeHolders, Math.max(b + 1, entries.length));
                    for (Object e : entries) {
                        int i = api.biomeId.getInt(e);
                        if (i >= biomeHolders.length) biomeHolders = Arrays.copyOf(biomeHolders, i + 1);
                        ResourceLocation name = ResourceLocation.tryParse((String) api.biomeName.get(e));
                        biomeHolders[i] = name == null ? null : biomes.getHolder(ResourceKey.create(Registries.BIOME, name)).orElse(null);
                    }
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
            return biomeHolders[b];
        }
    }
}
