package com.winterexpansions.compat;

import com.winterexpansions.WinterExpansions;
import com.winterexpansions.ice.LakeIce;
import com.winterexpansions.snow.LodColumn;
import com.winterexpansions.snow.SnowSync;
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
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Far snow and ice in Voxy (D5, D16 to D19), client only. Voxy is all rights reserved: this class is never compiled
 * against it and copies none of it; it finds Voxy's public classes at run time and does nothing when they are absent.
 *
 * <p>Each client tick: on a Voxy world not seen yet, mark snow layers as light-blocking in its block table (D18). Every
 * {@link #PASS_MILLIS} a worker thread walks Voxy's stored level-0 sections around the player, nearest first, out to
 * Voxy's render distance, skipping the chunks the client has loaded (Voxy ingests those itself). Each 32x32 column
 * stack is read top down until every column's ground and the water under it are in hand, run through
 * {@link LodColumn}, and each 16-block section that changed goes back through Voxy's own write path (mip, then
 * insertUpdate), which rebuilds its coarser levels and meshes.
 */
public final class VoxyCompat {
    private static final long PASS_MILLIS = 5 * 60_000; // ponytail: fixed pace; tie it to sync changes if passes cost too much
    // Voxy's voxel id: block id 20 bits at 27 (0 is air), biome 9 at 47, light 8 at 56 (sky | block << 4)
    private static final long BLOCK = 0xFFFFFL << 27, BIOME = 0x1FFL << 47, LIGHT = 0xFFL << 56;
    private static final long SKY = 15L << 56; // what Voxy reads where it stored nothing

    private static boolean failed; // Voxy absent or changed: off for the session
    private static @Nullable Api api;
    private static @Nullable Object marked; // the engine whose snow is marked (D18)
    private static long lastPass;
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
        if (failed) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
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
                lastPass = 0; // a new world: a pass as soon as the sync is in
            }
            SnowSync sync = SnowSync.client;
            long now = System.currentTimeMillis();
            if (sync == null || worker != null && worker.isAlive() || now - lastPass < PASS_MILLIS) return;
            lastPass = now;
            Pass pass = new Pass(api, engine, level, sync);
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
        private final int px, pz, skipChunks, radius, minY, maxY, maxDepth;
        private BlockState[] states = new BlockState[0];
        @SuppressWarnings("unchecked")
        private @Nullable Holder<Biome>[] biomeHolders = new Holder[0];
        private final Map<BlockState, Integer> blockIds = new IdentityHashMap<>();
        private int stacks, columns, written;

        Pass(Api api, Object engine, ClientLevel level, SnowSync sync) throws ReflectiveOperationException {
            this.api = api;
            this.engine = engine;
            this.mapper = api.getMapper.invoke(engine);
            this.level = level;
            this.sync = sync;
            this.biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
            var player = Minecraft.getInstance().player;
            this.px = player == null ? 0 : player.getBlockX();
            this.pz = player == null ? 0 : player.getBlockZ();
            this.skipChunks = Minecraft.getInstance().options.getEffectiveRenderDistance() + 1;
            float distance = api.distance == null || api.config == null ? 16 : api.distance.getFloat(api.config.get(null));
            this.radius = Math.max(1, (int) (distance * 8)); // in level-0 sections (32 blocks): Voxy counts 256 blocks a unit
            this.minY = level.getMinBuildHeight();
            this.maxY = level.getMaxBuildHeight();
            this.maxDepth = LakeIce.maxDepth(sync.cfg());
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
                WinterExpansions.LOG.info("Voxy far snow: {} section stacks, {} columns changed, {} sections written in {} ms",
                    stacks, columns, written, (System.nanoTime() - start) / 1_000_000);
            }
        }

        /** One 32x32 column stack of level-0 sections at section x, z. */
        private void stack(int sx, int sz) throws ReflectiveOperationException {
            int pcx = px >> 4, pcz = pz >> 4; // the client's own chunks: Voxy ingests those
            int ddx = Math.max(0, Math.max(sx * 2 - pcx, pcx - (sx * 2 + 1))), ddz = Math.max(0, Math.max(sz * 2 - pcz, pcz - (sz * 2 + 1)));
            if (Math.max(ddx, ddz) <= skipChunks) return;
            int top = (maxY - 1) >> 5, count = top - (minY >> 5) + 1;
            long[][] data = new long[count][]; // index 0 = the top section; null = nothing stored there
            int[] ground = new int[1024]; // per column (z << 5 | x): the ground's block y, MIN_VALUE until found
            Arrays.fill(ground, Integer.MIN_VALUE);
            int found = 0, need = Integer.MIN_VALUE, loaded = 0;
            for (int i = 0; i < count; i++) {
                int sy = top - i;
                if (found == 1024 && (sy << 5) + 31 < need) break; // every ground and the water under it is in
                loaded = i + 1;
                Object section = api.acquireIfExists.invoke(engine, 0, sx, sy, sz);
                if (section == null) continue;
                long[] d = new long[32768];
                try {
                    api.copyDataTo.invoke(section, (Object) d);
                } finally {
                    api.release.invoke(section);
                }
                data[i] = d;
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
            if (found == 0) return;

            int lowY = (top - loaded + 1) << 5, height = loaded << 5;
            BlockState[] col = new BlockState[height], before = new BlockState[height];
            long[] ids = new long[height];
            double[] temps = new double[12];
            boolean[] dirty = new boolean[count * 8]; // per 16-block section: section index * 8 + (y half, z half, x half)
            for (int c = 0; c < 1024; c++) {
                if (ground[c] == Integer.MIN_VALUE) continue;
                for (int y = 0; y < height; y++) {
                    long[] d = data[loaded - 1 - (y >> 5)];
                    ids[y] = d == null ? SKY : d[(y & 31) << 10 | c];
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
                    int i = loaded - 1 - (y >> 5);
                    if (data[i] == null) Arrays.fill(data[i] = new long[32768], SKY);
                    data[i][(y & 31) << 10 | c] = id;
                    dirty[i * 8 + ((y & 31) >> 4 << 2 | c >> 9 << 1 | (c & 31) >> 4)] = true;
                    changed = true;
                }
                if (changed) columns++;
            }
            for (int bit = 0; bit < dirty.length; bit++)
                if (dirty[bit]) write(data[bit >> 3], sx, top - (bit >> 3), sz, bit & 7);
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
