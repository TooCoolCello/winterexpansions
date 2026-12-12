package com.winterexpansions.neoforge;

import com.winterexpansions.WinterExpansions;
import com.winterexpansions.compat.SereneSeasonsCompat;
import com.winterexpansions.core.SnowConfig;
import com.winterexpansions.snow.SnowMark;
import com.winterexpansions.snow.SnowUpdater;
import com.winterexpansions.snow.WeatherLog;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The snow updater on a real chunk (D9, D10): logged snow lands, dug spots stay dug, spring melt takes it all. */
@GameTestHolder(WinterExpansions.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SnowGameTests {
    private static final int MID_WINTER = 4, MID_SPRING = 7; // snow-year indices (0 = EARLY_AUTUMN)

    @GameTest(template = "empty", skyAccess = true) // no barrier roof: the snow must reach the ground
    public static void snowLandsStaysDugAndMelts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SnowConfig cfg = WinterExpansions.config();
        BlockPos open = new BlockPos(1, 1, 1), tree = new BlockPos(3, 1, 1), leaves = new BlockPos(3, 4, 1);
        helper.setBlock(open, Blocks.GRASS_BLOCK);
        helper.setBlock(tree, Blocks.STONE);
        helper.setBlock(leaves, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
        LevelChunk chunk = level.getChunkAt(helper.absolutePos(open));
        helper.assertTrue(chunk == level.getChunkAt(helper.absolutePos(tree)), "test columns must share a chunk");

        WeatherLog log = WeatherLog.of(level);
        SnowMark.Totals saved = log.now().copy();
        try {
            // a whole mid-winter of heavy snow, as a chunk unloaded all winter would find it on load
            clear(log.now());
            log.now().snow()[MID_WINTER] = 200; // lambda >= 35 even under trees at the lowest drift: always the cap
            WinterExpansions.marks().set(chunk, new SnowMark(log.year(), SnowMark.EMPTY));
            SnowUpdater.update(level, chunk, true);
            assertLayers(helper, open.above(), cfg.maxLayers, "open ground after winter");
            helper.assertBlockProperty(open, BlockStateProperties.SNOWY, true);
            assertLayers(helper, tree.above(), cfg.maxLayers, "ground under leaves after winter");
            assertLayers(helper, leaves.above(), cfg.canopyMaxLayers, "top of the leaves after winter");

            // a player digs a spot; more snow on full piles adds nothing there
            helper.setBlock(open.above(), Blocks.AIR);
            log.now().snow()[MID_WINTER] = 201;
            SnowUpdater.update(level, chunk, true);
            helper.assertBlockPresent(Blocks.AIR, open.above());

            // a heavy mid-spring melt takes every layer
            log.now().melt()[MID_SPRING] = 200;
            SnowUpdater.update(level, chunk, true);
            helper.assertBlockPresent(Blocks.AIR, tree.above());
            helper.assertBlockPresent(Blocks.AIR, leaves.above());
            helper.assertBlockPresent(Blocks.AIR, open.above());
        } finally {
            System.arraycopy(saved.snow(), 0, log.now().snow(), 0, 12);
            System.arraycopy(saved.melt(), 0, log.now().melt(), 0, 12);
            WinterExpansions.marks().set(chunk, new SnowMark(log.year(), log.now().copy()));
        }
        helper.succeed();
    }

    /** The one-lookup cold check gives Serene Seasons' own answer in every biome, sub-season and height band. */
    @GameTest(template = "empty")
    public static void coldMatchesSereneSeasons(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        boolean[] all = new boolean[12], cold = new boolean[12];
        Arrays.fill(all, true);
        int checked = 0;
        for (Holder<Biome> biome : level.registryAccess().registryOrThrow(Registries.BIOME).holders().toList()) {
            for (BlockPos pos : new BlockPos[] {new BlockPos(5, 64, -7), new BlockPos(-300, 100, 41), new BlockPos(77, 200, 1200)}) {
                SereneSeasonsCompat.cold(biome, pos, 0.15F, all, cold);
                for (int i = 0; i < 12; i++) {
                    boolean expected = SereneSeasonsCompat.temperature(level, SereneSeasonsCompat.subSeasonAtSnowYearIndex(i), biome, pos) < 0.15F;
                    if (cold[i] != expected)
                        helper.fail(biome.getRegisteredName() + " at " + pos.toShortString() + ", sub-season " + i + ": cold " + cold[i] + ", Serene Seasons " + expected);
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
    }

    private static void assertLayers(GameTestHelper helper, BlockPos pos, int layers, String where) {
        BlockState state = helper.getBlockState(pos);
        if (!state.is(Blocks.SNOW) || state.getValue(SnowLayerBlock.LAYERS) != layers)
            helper.fail(where + ": expected " + layers + " snow layers, found " + state, pos);
    }
}
