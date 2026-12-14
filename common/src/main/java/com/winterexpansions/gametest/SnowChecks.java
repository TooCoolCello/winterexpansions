package com.winterexpansions.gametest;

import com.winterexpansions.WinterExpansions;
import com.winterexpansions.compat.SereneSeasonsCompat;
import com.winterexpansions.compat.SnowRealMagicCompat;
import com.winterexpansions.core.IceMath;
import com.winterexpansions.core.SnowConfig;
import com.winterexpansions.ice.LakeIce;
import com.winterexpansions.ice.LakeIceBlock;
import com.winterexpansions.ice.SlabIceBlock;
import com.winterexpansions.snow.LodColumn;
import com.winterexpansions.snow.SnowMark;
import com.winterexpansions.snow.SnowSync;
import com.winterexpansions.snow.SnowUpdater;
import com.winterexpansions.snow.WeatherLog;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * The GameTest bodies, shared by both loaders (D24): each loader's {@code SnowGameTests} holds the {@code @GameTest}
 * annotations, whose structure names the two loaders spell differently, and calls these. The snow updater on a real chunk
 * (D9, D10): logged snow lands, dug spots stay dug, spring melt takes it all.
 */
public final class SnowChecks {
    private SnowChecks() {}

    private static final int EARLY_WINTER = 3, MID_WINTER = 4, LATE_WINTER = 5, EARLY_SPRING = 6, MID_SPRING = 7; // snow-year indices (0 = EARLY_AUTUMN)

    public static void snowLandsStaysDugAndMelts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SnowConfig cfg = WinterExpansions.config();
        BlockPos open = new BlockPos(1, 1, 1), tree = new BlockPos(3, 1, 1), leaves = new BlockPos(3, 4, 1);
        helper.setBlock(open, Blocks.GRASS_BLOCK);
        helper.setBlock(tree, Blocks.STONE);
        helper.setBlock(leaves, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
        Set<LevelChunk> chunks = Set.copyOf(List.of(level.getChunkAt(helper.absolutePos(open)), level.getChunkAt(helper.absolutePos(tree))));

        WeatherLog log = WeatherLog.of(level);
        SnowMark.Totals saved = log.now().copy();
        try {
            // a whole mid-winter of heavy snow, as a chunk unloaded all winter would find it on load
            clear(log.now());
            log.now().snow()[MID_WINTER] = 200; // lambda >= 35 even under trees at the lowest drift: always the cap
            for (LevelChunk c : chunks) WinterExpansions.marks().set(c, new SnowMark(log.year(), SnowMark.EMPTY));
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
            assertLayers(helper, open.above(), cap(helper, open.above()), "open ground after winter");
            helper.assertBlockProperty(open, BlockStateProperties.SNOWY, true);
            assertLayers(helper, tree.above(), cap(helper, tree.above()), "ground under leaves after winter");
            assertLayers(helper, leaves.above(), cfg.canopyMaxLayers, "top of the leaves after winter");

            // a player digs a spot; more snow on full piles adds nothing there
            helper.setBlock(open.above(), Blocks.AIR);
            log.now().snow()[MID_WINTER] = 201;
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
            helper.assertBlockPresent(Blocks.AIR, open.above());

            // a heavy mid-spring melt takes every layer
            log.now().melt()[MID_SPRING] = 200;
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
            helper.assertBlockPresent(Blocks.AIR, tree.above());
            helper.assertBlockPresent(Blocks.AIR, leaves.above());
            helper.assertBlockPresent(Blocks.AIR, open.above());
        } finally {
            restore(log, saved, chunks);
        }
        helper.succeed();
    }

    /**
     * Lake ice (D14): a cold winter freezes a row of ponds 1 to 7 blocks deep from the shallow end (1 deep: solid
     * ice, 7 deep: open), every column at the stage its frost depth gives, and leaves player-placed ice alone; an
     * early spring thaws all of it.
     */
    public static void lakeIceFreezesShallowFirstAndThaws(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SnowConfig cfg = WinterExpansions.config();
        int top = 8; // pond surface; columns x = 1..7 are x deep, x = 9 is player ice on water
        for (int x = 0; x <= 10; x++)
            for (int z = 0; z <= 2; z++)
                for (int y = 0; y <= top; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
        for (int d = 1; d <= 7; d++)
            for (int y = top - d + 1; y <= top; y++) helper.setBlock(new BlockPos(d, y, 1), Blocks.WATER);
        BlockPos placed = new BlockPos(9, top, 1);
        helper.setBlock(placed.below(), Blocks.WATER);
        helper.setBlock(placed, Blocks.ICE);
        Set<LevelChunk> chunks = new HashSet<>();
        for (int x = 0; x <= 10; x++) chunks.add(level.getChunkAt(helper.absolutePos(new BlockPos(x, top, 1))));

        WeatherLog log = WeatherLog.of(level);
        SnowMark.Totals saved = log.now().copy();
        try {
            clear(log.now());
            // a mark from after the log: treated as a fresh chunk, so no ice counts as there already
            for (LevelChunk c : chunks) WinterExpansions.marks().set(c, new SnowMark(log.year() + 1, SnowMark.EMPTY));
            for (int i = EARLY_WINTER; i < EARLY_SPRING; i++) log.now().ticks()[i] = 8 * 24000;
            log.now().snow()[MID_WINTER] = 200; // always the cap where snow can lie
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
            double[] temps = new double[12];
            for (int d = 1; d <= 7; d++) {
                BlockPos p = helper.absolutePos(new BlockPos(d, top, 1));
                SereneSeasonsCompat.temperatures(level.getNoiseBiome(p.getX() >> 2, (p.getY() + 1) >> 2, p.getZ() >> 2), p.above(), temps);
                int want = LakeIce.stage(SnowUpdater.salt(level), p.getX(), p.getZ(), d,
                    LakeIce.frost(log, log.year(), log.now(), temps, cfg), cfg);
                if (d == 1 && want != IceMath.SOLID || d == 7 && want != IceMath.NONE)
                    helper.fail("winter here is not cold enough for this test: " + d + " deep gives stage " + want, p);
                assertIce(helper, level, new BlockPos(d, top, 1), want);
            }
            helper.assertBlockPresent(Blocks.ICE, placed);
            assertLayers(helper, new BlockPos(1, top + 1, 1), cap(helper, new BlockPos(1, top + 1, 1)), "snow on solid lake ice (D15)");
            assertLayers(helper, placed.above(), cap(helper, placed.above()), "snow on placed ice (D15)");
            BlockPos onIce = helper.absolutePos(placed.above()); // vanilla's own rule agrees: a neighbour update keeps it
            helper.assertTrue(level.getBlockState(onIce).canSurvive(level, onIce), "snow on ice must survive (SnowOnIceMixin)");

            log.now().ticks()[EARLY_SPRING] = 8 * 24000;
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
            for (int d = 1; d <= 7; d++) assertIce(helper, level, new BlockPos(d, top, 1), IceMath.NONE);
            helper.assertBlockPresent(Blocks.AIR, new BlockPos(1, top + 1, 1)); // thawed: its snow goes with the ice
            helper.assertBlockPresent(Blocks.ICE, placed);
        } finally {
            restore(log, saved, chunks);
        }
        helper.succeed();
    }

    /**
     * Terrain Slabs lake edges (D33): the water in a waterlogged bottom slab freezes like 1-deep water, as slab ice in
     * the cell above reaching down into the slab. The slab stays and stays the column's surface; snow lies on the ice as its layers (D34); a dry
     * slab gets no ice; ice whose slab goes goes with it; a far LoD shows the same; an early spring thaws it.
     */
    public static void slabWaterFreezesAndThaws(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SnowConfig cfg = WinterExpansions.config();
        int top = 8; // slab height; x = 2..4 waterlogged slabs, x = 6 a dry slab, set into stone
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState(), wet = slab.setValue(BlockStateProperties.WATERLOGGED, true);
        for (int x = 0; x <= 7; x++)
            for (int z = 0; z <= 2; z++)
                for (int y = 0; y <= top + 2; y++)
                    helper.setBlock(new BlockPos(x, y, z), y <= top ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState()); // stone round the slabs: no water spills
        for (int x = 2; x <= 4; x++) helper.setBlock(new BlockPos(x, top, 1), wet);
        helper.setBlock(new BlockPos(6, top, 1), slab);
        Set<LevelChunk> chunks = new HashSet<>();
        for (int x = 0; x <= 7; x++) chunks.add(level.getChunkAt(helper.absolutePos(new BlockPos(x, top, 1))));

        WeatherLog log = WeatherLog.of(level);
        SnowMark.Totals saved = log.now().copy();
        try {
            clear(log.now());
            for (LevelChunk c : chunks) WinterExpansions.marks().set(c, new SnowMark(log.year() + 1, SnowMark.EMPTY)); // fresh
            for (int i = EARLY_WINTER; i < EARLY_SPRING; i++) log.now().ticks()[i] = 8 * 24000;
            log.now().snow()[MID_WINTER] = 200;
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
            double[] temps = new double[12];
            SnowSync sync = SnowSync.of(level);
            for (int x = 2; x <= 4; x++) {
                BlockPos p = helper.absolutePos(new BlockPos(x, top, 1));
                SereneSeasonsCompat.temperatures(level.getNoiseBiome(p.getX() >> 2, (p.getY() + 1) >> 2, p.getZ() >> 2), p.above(), temps);
                int want = LakeIce.stage(SnowUpdater.salt(level), p.getX(), p.getZ(), 1, LakeIce.frost(log, log.year(), log.now(), temps, cfg), cfg);
                if (want == IceMath.NONE) helper.fail("winter here is not cold enough for this test", p);
                helper.assertBlockState(new BlockPos(x, top, 1), s -> s == wet, () -> "the slab must stay as it was");
                helper.assertBlockPresent(SlabIceBlock.of(want).getBlock(), new BlockPos(x, top + 1, 1));
                int snow = helper.getBlockState(new BlockPos(x, top + 1, 1)).getValue(SlabIceBlock.SNOW); // D34
                helper.assertTrue(snow > 0 && (want != IceMath.THIN || snow == 1), "snow on the slab ice: " + snow + " layers");
                helper.assertTrue(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ()) == p.getY() + 1,
                    "the slab must stay the column's surface");
                // A far LoD (D19) gives the same, from the server's column and from one that lost its ice.
                BlockPos base = helper.absolutePos(new BlockPos(x, 0, 1));
                BlockState[] server = new BlockState[top + 3];
                for (int y = 0; y < server.length; y++) server[y] = level.getBlockState(base.above(y));
                BlockState[] bare = server.clone();
                bare[top + 1] = Blocks.AIR.defaultBlockState();
                for (BlockState[] col : new BlockState[][] {server.clone(), bare}) {
                    LodColumn.update(sync, base.getX(), base.getZ(), col, base.getY(),
                        y -> level.getNoiseBiome(base.getX() >> 2, y >> 2, base.getZ() >> 2), temps);
                    helper.assertTrue(Arrays.equals(col, server), "LoD column differs from the server's: " + Arrays.toString(col));
                }
            }
            helper.assertBlockPresent(Blocks.AIR, new BlockPos(6, top + 1, 1)); // a dry slab: no water, no ice
            helper.setBlock(new BlockPos(4, top, 1), Blocks.STONE);
            helper.assertBlockPresent(Blocks.AIR, new BlockPos(4, top + 1, 1)); // the slab went: its ice goes too

            log.now().ticks()[EARLY_SPRING] = 8 * 24000;
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
            for (int x = 2; x <= 3; x++) {
                helper.assertBlockPresent(Blocks.AIR, new BlockPos(x, top + 1, 1));
                helper.assertBlockState(new BlockPos(x, top, 1), s -> s == wet, () -> "the slab must stay as it was");
            }
        } finally {
            restore(log, saved, chunks);
        }
        helper.succeed();
    }

    /**
     * Light (D30), vanilla's rule: no snow and no lake ice in block light 10 or more. A cold winter freezes dark water
     * and leaves water by a glowstone open, and snow lands in the dark but not by the light; then a glowstone set by
     * the frozen pond thaws it. Two phases: the light engine needs a few ticks to light a placed block.
     */
    public static void lightKeepsSnowAndIceAway(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SnowConfig cfg = WinterExpansions.config();
        for (int x = 0; x <= 10; x++)
            for (int z = 0; z <= 2; z++)
                for (int y = 0; y <= 2; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
        BlockPos litWater = new BlockPos(2, 2, 1), darkWater = new BlockPos(9, 2, 1);
        BlockPos litSnow = new BlockPos(3, 3, 1), darkSnow = new BlockPos(7, 3, 1);
        helper.setBlock(litWater, Blocks.WATER);
        helper.setBlock(darkWater, Blocks.WATER);
        helper.setBlock(litWater.west(), Blocks.GLOWSTONE);
        Set<LevelChunk> chunks = new HashSet<>();
        for (int x = 0; x <= 10; x++) chunks.add(level.getChunkAt(helper.absolutePos(new BlockPos(x, 2, 1))));
        WeatherLog log = WeatherLog.of(level);
        SnowMark.Totals winter = new SnowMark.Totals(new double[12], new double[12], new double[12]);
        for (int i = EARLY_WINTER; i < EARLY_SPRING; i++) winter.ticks()[i] = 8 * 24000;
        winter.snow()[MID_WINTER] = 200;
        Map<LevelChunk, long[]> iced = new HashMap<>();

        helper.runAtTickTime(10, () -> {
            SnowMark.Totals saved = log.now().copy();
            try {
                helper.assertTrue(level.getBrightness(LightLayer.BLOCK, helper.absolutePos(litSnow)) >= 10,
                    "the glowstone is not lit yet");
                // Another test's winter on a shared chunk may have reached these spots before the light did: start clean.
                for (BlockPos w : List.of(litWater, darkWater)) helper.setBlock(w, Blocks.WATER);
                for (BlockPos s : List.of(litSnow, darkSnow)) helper.setBlock(s, Blocks.AIR);
                setNow(log, winter);
                for (LevelChunk c : chunks) WinterExpansions.marks().set(c, new SnowMark(log.year() + 1, SnowMark.EMPTY)); // fresh
                for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
                double[] temps = new double[12];
                BlockPos p = helper.absolutePos(darkWater);
                SereneSeasonsCompat.temperatures(level.getNoiseBiome(p.getX() >> 2, (p.getY() + 1) >> 2, p.getZ() >> 2), p.above(), temps);
                int want = LakeIce.stage(SnowUpdater.salt(level), p.getX(), p.getZ(), 1, LakeIce.frost(log, log.year(), log.now(), temps, cfg), cfg);
                if (want == IceMath.NONE) helper.fail("winter here is not cold enough for this test", darkWater);
                assertIce(helper, level, darkWater, want);
                assertIce(helper, level, litWater, IceMath.NONE);
                assertLayers(helper, darkSnow, cap(helper, darkSnow), "snow in the dark");
                helper.assertBlockPresent(Blocks.AIR, litSnow);
                for (LevelChunk c : chunks) iced.put(c, WinterExpansions.marks().get(c).iced());
            } finally {
                restore(log, saved, chunks);
            }
            helper.setBlock(darkWater.east(), Blocks.GLOWSTONE);
        });
        helper.runAtTickTime(20, () -> {
            SnowMark.Totals saved = log.now().copy();
            try {
                setNow(log, winter); // the same winter as the mark: only the light changed
                for (LevelChunk c : chunks) WinterExpansions.marks().set(c, new SnowMark(log.year(), winter.copy(), iced.get(c)));
                for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
                assertIce(helper, level, darkWater, IceMath.NONE);
            } finally {
                restore(log, saved, chunks);
            }
            helper.succeed();
        });
    }

    /**
     * Year carry (D31): snow left when a year ends without its summer (a season set back to autumn) lies in a chunk
     * loading for the first time the next year, and on its far LoD; the next spring's melt takes it. Moves the shared log
     * on a year, so it runs in a batch of its own; the year it ended is cleared after, so later fresh chunks carry nothing.
     */
    public static void snowLeftLastYearMeltsNextSpring(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos open = new BlockPos(1, 1, 1), snow = open.above();
        helper.setBlock(open, Blocks.GRASS_BLOCK);
        Set<LevelChunk> chunks = Set.of(level.getChunkAt(helper.absolutePos(open)));
        WeatherLog log = WeatherLog.of(level);
        SnowMark.Totals saved = log.now().copy();
        try {
            clear(log.now());
            log.now().snow()[MID_WINTER] = 200; // a heavy winter, then no spring or summer
            log.newYear();
            for (LevelChunk c : chunks) WinterExpansions.marks().set(c, new SnowMark(log.year() + 1, SnowMark.EMPTY)); // fresh
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
            int cap = cap(helper, snow);
            assertLayers(helper, snow, cap, "last year's snow in a chunk loading this year");
            BlockPos a = helper.absolutePos(snow);
            double[] temps = new double[12];
            SereneSeasonsCompat.temperatures(level.getNoiseBiome(a.getX() >> 2, a.getY() >> 2, a.getZ() >> 2), a, temps);
            int lod = SnowSync.of(level).ground(a.getX(), a.getZ(), temps, false, cap);
            if (lod != cap) helper.fail("far LoD gives " + lod + " layers of last year's snow, want " + cap, snow);

            log.now().melt()[MID_SPRING] = 200;
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
            helper.assertBlockPresent(Blocks.AIR, snow);
        } finally {
            SnowMark.Totals ended = log.totals(log.year() - 1);
            if (ended != null) clear(ended);
            restore(log, saved, chunks);
        }
        helper.succeed();
    }

    private static void setNow(WeatherLog log, SnowMark.Totals t) {
        System.arraycopy(t.snow(), 0, log.now().snow(), 0, 12);
        System.arraycopy(t.melt(), 0, log.now().melt(), 0, 12);
        System.arraycopy(t.ticks(), 0, log.now().ticks(), 0, 12);
    }

    /** Thin lake ice gives way under anything living that lands on it, leaving its water. */
    public static void thinIceBreaksUnderAMob(GameTestHelper helper) {
        BlockPos ice = new BlockPos(2, 2, 1);
        for (int x = 1; x <= 3; x++)
            for (int z = 0; z <= 2; z++)
                for (int y = 1; y <= 2; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
        helper.setBlock(ice, LakeIceBlock.thin);
        helper.spawn(EntityType.ZOMBIE, ice.above(2));
        helper.succeedWhen(() -> helper.assertBlockPresent(Blocks.WATER, ice));
    }

    /**
     * Packed paths (D29): a mob shuffling on deep snow presses the column under it down to 1 layer (through Entity.move's
     * stepOn, as in play); the columns around it keep their snow.
     */
    public static void footstepsPackSnow(GameTestHelper helper) {
        BlockPos path = new BlockPos(2, 2, 1);
        BlockState deep = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 6);
        for (int x = 1; x <= 3; x++)
            for (int z = 0; z <= 2; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                helper.setBlock(new BlockPos(x, 2, z), deep);
            }
        Zombie mob = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(2.5, 3, 1.5));
        double[] step = {0.05};
        helper.onEachTick(() -> mob.move(MoverType.SELF, new Vec3(step[0] = -step[0], -0.1, 0)));
        helper.succeedWhen(() -> {
            helper.assertBlockProperty(path, SnowLayerBlock.LAYERS, 1);
            helper.assertBlockProperty(path.east(), SnowLayerBlock.LAYERS, 6);
            helper.assertBlockProperty(path.south(), SnowLayerBlock.LAYERS, 6);
        });
    }

    /**
     * Far LoDs (D5, D16): a client given the sync payload (through its codec) works out exactly the snow and ice the
     * server gives a chunk loading for the first time, column by column: open ground, ground under leaves, the top of
     * the leaves, and ponds 1 to 4 deep.
     */
    public static void clientSyncPredictsNewChunks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int floor = 4, leaves = 7; // stone up to the floor; grass at x 5..7 and 11; leaves over x 8..10; ponds at z 1, x 1..4
        for (int x = 0; x <= 11; x++)
            for (int z = 0; z <= 2; z++)
                for (int y = 0; y <= 9; y++) {
                    BlockState b = y < floor ? Blocks.STONE.defaultBlockState()
                        : y == floor ? (x >= 5 && x <= 7 || x == 11 ? Blocks.GRASS_BLOCK : Blocks.STONE).defaultBlockState()
                        : y == leaves && x >= 8 && x <= 10 ? Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true)
                        : Blocks.AIR.defaultBlockState();
                    if (z == 1 && x >= 1 && x <= 4 && y <= floor && y > floor - x) b = Blocks.WATER.defaultBlockState();
                    helper.setBlock(new BlockPos(x, y, z), b);
                }
        Set<LevelChunk> chunks = new HashSet<>();
        for (int x = 0; x <= 11; x++)
            for (int z = 0; z <= 2; z++) chunks.add(level.getChunkAt(helper.absolutePos(new BlockPos(x, floor, z)))); // may cross a chunk edge

        WeatherLog log = WeatherLog.of(level);
        SnowMark.Totals saved = log.now().copy();
        try {
            clear(log.now());
            for (LevelChunk c : chunks) WinterExpansions.marks().set(c, new SnowMark(log.year() + 1, SnowMark.EMPTY)); // fresh
            log.now().ticks()[EARLY_WINTER] = log.now().ticks()[MID_WINTER] = 24000;
            // Deep snow and no melt: the blanket is smooth over 8 blocks (D27), so one draw covers this whole patch, and
            // spring melt could clear all of it. Open ground fills its 2 low-ground layers (D28); under the leaves gets
            // a share. Mid-winter melt is cold and melts nothing; it is there to cross the codec (the D20 check below).
            log.now().snow()[MID_WINTER] = 6;
            log.now().snow()[LATE_WINTER] = 0.5;
            log.now().melt()[MID_WINTER] = 1.5;
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);

            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            SnowSync.CODEC.encode(buf, SnowSync.of(level));
            SnowSync sync = SnowSync.CODEC.decode(buf);
            helper.assertTrue(sync.dimension().equals(level.dimension().location()), "the sync carries its dimension");
            helper.assertFalse(sync.changedSince(SnowSync.of(level)), "a sync of the same weather changes nothing (D20)");
            helper.assertTrue(sync.changedSince(null), "the first sync always counts as a change");
            log.now().snow()[MID_WINTER] += 0.5;
            helper.assertTrue(SnowSync.of(level).changedSince(sync), "new snowfall counts as a change");
            log.now().snow()[MID_WINTER] -= 0.5;
            double[] temps = new double[12];
            Set<Integer> seen = new HashSet<>();
            for (int x = 0; x <= 11; x++)
                for (int z = 0; z <= 2; z++) {
                    BlockPos ground = helper.absolutePos(new BlockPos(x, floor + 1, z));
                    Holder<Biome> biome = level.getNoiseBiome(ground.getX() >> 2, ground.getY() >> 2, ground.getZ() >> 2);
                    helper.assertTrue(biome.value().hasPrecipitation(), "the test biome must have precipitation");
                    SereneSeasonsCompat.temperatures(biome, ground, temps);
                    boolean water = z == 1 && x >= 1 && x <= 4, under = x >= 8 && x <= 10;
                    int stage = sync.ice(ground.getX(), ground.getZ(), water ? x : 0, temps);
                    if (water) assertIce(helper, level, new BlockPos(x, floor, z), stage);
                    int layers = sync.ground(ground.getX(), ground.getZ(), temps, under, sync.groundCap(ground.getX(), ground.getZ(), ground.getY(), water, stage));
                    assertSnow(helper, new BlockPos(x, floor + 1, z), layers, "ground");
                    seen.add(layers);
                    if (under) assertSnow(helper, new BlockPos(x, leaves + 1, z), sync.canopy(ground.getX(), ground.getZ(), temps), "leaves");
                }
            helper.assertTrue(seen.stream().anyMatch(n -> n > 0), "no snow anywhere, nothing proven: " + seen);
            for (int x = 0; x <= 11; x++)
                for (int z = 0; z <= 2; z++) lodColumnMatches(helper, sync, x, z, floor, leaves);
        } finally {
            restore(log, saved, chunks);
        }
        helper.succeed();
    }

    /**
     * D19: the column read back as a far LoD sees it comes out of LodColumn as the server has it, both as it is and with
     * stale snow and ice from an older look (8 layers on the ground and the leaves, medium ice, snowy grass) put in.
     */
    private static void lodColumnMatches(GameTestHelper helper, SnowSync sync, int x, int z, int floor, int leaves) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(x, 0, z));
        BlockState[] server = new BlockState[10];
        for (int y = 0; y < server.length; y++) server[y] = level.getBlockState(base.above(y));
        BlockState[] stale = server.clone();
        BlockState eight = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 8);
        if (stale[floor + 1].isAir() || stale[floor + 1].is(Blocks.SNOW)) stale[floor + 1] = eight;
        if (stale[floor].getFluidState().isSource()) stale[floor] = LakeIceBlock.medium.defaultBlockState();
        if (stale[floor].hasProperty(BlockStateProperties.SNOWY)) stale[floor] = stale[floor].setValue(BlockStateProperties.SNOWY, true);
        if (stale[leaves].is(Blocks.OAK_LEAVES)) stale[leaves + 1] = eight;
        double[] temps = new double[12];
        for (BlockState[] col : new BlockState[][] {server.clone(), stale}) {
            LodColumn.update(sync, base.getX(), base.getZ(), col, base.getY(),
                y -> level.getNoiseBiome(base.getX() >> 2, y >> 2, base.getZ() >> 2), temps);
            for (int y = 0; y < col.length; y++)
                if (col[y] != server[y])
                    helper.fail("LoD column gives " + col[y] + ", server has " + server[y] + (col == stale ? " (from stale)" : ""),
                        new BlockPos(x, y, z));
        }
    }

    private static void assertSnow(GameTestHelper helper, BlockPos pos, int layers, String where) {
        BlockState state = helper.getBlockState(pos);
        int found = state.is(Blocks.SNOW) ? state.getValue(SnowLayerBlock.LAYERS) : 0;
        if (found != layers || layers == 0 && !state.isAir())
            helper.fail("client predicts " + layers + " snow layers on the " + where + ", server has " + state, pos);
    }

    private static void assertIce(GameTestHelper helper, ServerLevel level, BlockPos rel, int stage) {
        Block want = switch (stage) {
            case IceMath.THIN -> LakeIceBlock.thin;
            case IceMath.MEDIUM -> LakeIceBlock.medium;
            case IceMath.SOLID -> Blocks.ICE;
            default -> Blocks.WATER;
        };
        helper.assertBlockPresent(want, rel);
        BlockPos p = helper.absolutePos(rel);
        SnowMark mark = WinterExpansions.marks().get(level.getChunkAt(p));
        if (SnowMark.isIced(mark.iced(), p.getX() & 15, p.getZ() & 15) != (stage != IceMath.NONE))
            helper.fail("iced bit wrong for stage " + stage, rel);
    }

    private static void restore(WeatherLog log, SnowMark.Totals saved, Set<LevelChunk> chunks) {
        setNow(log, saved);
        for (LevelChunk c : chunks) WinterExpansions.marks().set(c, new SnowMark(log.year(), log.now().copy()));
    }

    /**
     * Snow Real Magic (D26). Without it a short grass plant, a fence and a bottom slab keep no snow. With it a winter
     * covers all three with SRM's snowy blocks at the column's depth, a far LoD shows vanilla snow with the same layers
     * there (over the plant, on top of the fence and the slab), a spring melt gives the blocks back, and a chunk caught
     * up while loading gets its cover on the next server tick. That SRM's own snow is off is checked by the SRM run
     * itself: mixin.debug.countInjections fails it when an SRM injection point matches nothing.
     */
    public static void srmCoversPlantsAndFences(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos plant = new BlockPos(0, 2, 1), fence = new BlockPos(2, 2, 1), slab = new BlockPos(4, 2, 1); // template is 5 wide
        BlockState[] raw = {Blocks.SHORT_GRASS.defaultBlockState(), Blocks.OAK_FENCE.defaultBlockState(), Blocks.OAK_SLAB.defaultBlockState()};
        BlockPos[] spots = {plant, fence, slab};
        helper.setBlock(plant.below(), Blocks.GRASS_BLOCK);
        helper.setBlock(fence.below(), Blocks.STONE);
        helper.setBlock(slab.below(), Blocks.STONE);
        for (int i = 0; i < 3; i++) helper.setBlock(spots[i], raw[i]);
        Set<LevelChunk> chunks = new HashSet<>();
        for (BlockPos p : spots) chunks.add(level.getChunkAt(helper.absolutePos(p)));

        WeatherLog log = WeatherLog.of(level);
        SnowMark.Totals saved = log.now().copy();
        boolean done = false;
        try {
            clear(log.now());
            log.now().snow()[MID_WINTER] = 200; // always the cap
            for (LevelChunk c : chunks) WinterExpansions.marks().set(c, new SnowMark(log.year(), SnowMark.EMPTY));
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
            // the SRM run sets this, so a missing SRM there fails instead of passing on the half below
            helper.assertTrue(SnowRealMagicCompat.PRESENT || !Boolean.getBoolean("winterexpansions.test.srm"), "Snow Real Magic is not loaded");
            if (!SnowRealMagicCompat.PRESENT) {
                for (int i = 0; i < 3; i++) {
                    helper.assertTrue(helper.getBlockState(spots[i]) == raw[i], "untouched without Snow Real Magic: " + spots[i]);
                    helper.assertBlockPresent(Blocks.AIR, spots[i].above());
                }
                done = true;
                helper.succeed();
                return;
            }
            for (BlockPos p : spots) assertSrm(helper, p, cap(helper, p == plant ? p : p.above()));
            helper.assertBlockProperty(plant.below(), BlockStateProperties.SNOWY, true);

            SnowSync sync = SnowSync.of(level);
            double[] temps = new double[12];
            for (BlockPos p : spots) {
                BlockPos base = helper.absolutePos(new BlockPos(p.getX(), 0, p.getZ()));
                BlockState[] col = new BlockState[6];
                for (int y = 0; y < col.length; y++) col[y] = level.getBlockState(base.above(y));
                LodColumn.update(sync, base.getX(), base.getZ(), col, base.getY(),
                    y -> level.getNoiseBiome(base.getX() >> 2, y >> 2, base.getZ() >> 2), temps);
                int at = p == plant ? p.getY() : p.getY() + 1, layers = cap(helper, p.atY(at));
                if (!col[at].is(Blocks.SNOW) || col[at].getValue(SnowLayerBlock.LAYERS) != layers)
                    helper.fail("far LoD gives " + col[at] + ", want " + layers + " vanilla snow layers", p.atY(at));
            }

            log.now().melt()[MID_SPRING] = 200;
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, true);
            for (int i = 0; i < 3; i++) helper.assertBlockPresent(raw[i].getBlock(), spots[i]);
            helper.assertBlockProperty(plant.below(), BlockStateProperties.SNOWY, false);

            // a chunk loading: no level access, the cover waits for the next tick
            clear(log.now());
            log.now().snow()[MID_WINTER] = 200;
            for (LevelChunk c : chunks) WinterExpansions.marks().set(c, new SnowMark(log.year(), SnowMark.EMPTY));
            for (LevelChunk c : chunks) SnowUpdater.update(level, c, false);
            helper.assertBlockPresent(Blocks.SHORT_GRASS, plant);
        } finally {
            if (!done) restore(log, saved, chunks);
        }
        helper.succeedWhen(() -> {
            for (BlockPos p : spots) assertSrm(helper, p, cap(helper, p == plant ? p : p.above()));
        });
    }

    private static void assertSrm(GameTestHelper helper, BlockPos pos, int layers) {
        BlockState state = helper.getBlockState(pos);
        var prop = state.getBlock().getStateDefinition().getProperty("layers");
        int found = !SnowRealMagicCompat.snowy(state) ? -1 : prop == null ? layers : (Integer) state.getValue(prop);
        if (found != layers) helper.fail("expected Snow Real Magic snow with " + layers + " layers, found " + state, pos);
    }

    /** The one-lookup temperatures are Serene Seasons' own, in every biome, sub-season and height band. */
    public static void temperaturesMatchSereneSeasons(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        double[] temps = new double[12];
        int checked = 0;
        for (Holder<Biome> biome : level.registryAccess().registryOrThrow(Registries.BIOME).holders().toList()) {
            for (BlockPos pos : new BlockPos[] {new BlockPos(5, 64, -7), new BlockPos(-300, 100, 41), new BlockPos(77, 200, 1200)}) {
                SereneSeasonsCompat.temperatures(biome, pos, temps);
                for (int i = 0; i < 12; i++) {
                    float expected = SereneSeasonsCompat.temperature(level, SereneSeasonsCompat.subSeasonAtSnowYearIndex(i), biome, pos);
                    if (temps[i] != expected)
                        helper.fail(biome.getRegisteredName() + " at " + pos.toShortString() + ", sub-season " + i + ": " + temps[i] + ", Serene Seasons " + expected);
                    checked++;
                }
            }
        }
        helper.assertTrue(checked > 12 * 3 * 50, "too few biomes checked: " + checked / 36);
        helper.succeed();
    }

    private static void clear(SnowMark.Totals t) {
        Arrays.fill(t.snow(), 0);
        Arrays.fill(t.melt(), 0);
        Arrays.fill(t.ticks(), 0);
    }

    /** The snow line's most layers for snow at {@code pos} (D28). */
    private static int cap(GameTestHelper helper, BlockPos pos) {
        BlockPos a = helper.absolutePos(pos);
        return SnowUpdater.groundCap(SnowUpdater.salt(helper.getLevel()), a.getX(), a.getZ(), a.getY(), WinterExpansions.config());
    }

    private static void assertLayers(GameTestHelper helper, BlockPos pos, int layers, String where) {
        BlockState state = helper.getBlockState(pos);
        if (!state.is(Blocks.SNOW) || state.getValue(SnowLayerBlock.LAYERS) != layers)
            helper.fail(where + ": expected " + layers + " snow layers, found " + state, pos);
    }
}
