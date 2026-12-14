package com.winterexpansions.ice;

import com.winterexpansions.core.IceMath;
import com.winterexpansions.core.SnowConfig;
import com.winterexpansions.core.SnowMath;
import com.winterexpansions.snow.SnowMark;
import com.winterexpansions.snow.SnowUpdater;
import com.winterexpansions.snow.WeatherLog;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.shorts.ShortSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

/**
 * Staged lake ice for one column (D4, D14), run by the snow updater before the column's snow. Like snow it changes
 * only by the difference between the chunk's mark and now: the stage the frost depth gave at the mark against the
 * stage it gives now. Equal stages leave the column alone, so a hole a player broke stays open until the ice would
 * have grown a stage anyway.
 */
public final class LakeIce {
    private static final double FREEZE_TEMPERATURE = 0.15; // vanilla Biome.shouldFreeze: below 0.15, like snow
    private static final double TICKS_PER_DAY = 24000;
    private static final int JITTER_STREAM = 0x1CE;

    private LakeIce() {}

    /** Water deeper than this never freezes, so depth scans stop here. */
    public static int maxDepth(SnowConfig cfg) {
        return (int) Math.ceil(cfg.iceDeepCap + cfg.iceEdgeJitter) + 1;
    }

    /** Lake ice this mod placed: either of its own stages, or vanilla ice the column's bit says it froze. */
    public static boolean ours(BlockState state, boolean iced) {
        return state.getBlock() instanceof LakeIceBlock || iced && state.is(Blocks.ICE);
    }

    private static boolean openWater(BlockState state) {
        return state.is(Blocks.WATER) && state.getFluidState().isSource();
    }

    /**
     * A bottom slab holding a water source: its top half is lake water (Terrain Slabs rounds lake edges with these).
     * Its ice is a {@link SlabIceBlock} in the cell above (D33).
     */
    public static boolean slabWater(BlockState state) {
        return state.getBlock() instanceof SlabBlock && state.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.BOTTOM
            && state.getFluidState().isSourceOfType(Fluids.WATER);
    }

    /**
     * Water depth under the column top at {@code pos} (the surface block, water or ice), capped at {@code max};
     * 0 when the top is neither open water nor our ice. Thin ice is see-through for OCEAN_FLOOR, thicker ice is not,
     * so under that the water is counted block by block.
     */
    public static int depth(LevelChunk chunk, BlockPos.MutableBlockPos pos, BlockState top, boolean iced, int max) {
        int y = pos.getY();
        if (slabWater(top)) { // half a block of water: freezes like the shallowest; snow on the slab keeps it open
            BlockState above = chunk.getBlockState(pos.setY(y + 1));
            pos.setY(y);
            return above.isAir() || above.getBlock() instanceof SlabIceBlock ? 1 : 0;
        }
        if (openWater(top) || top.getBlock() == LakeIceBlock.thin)
            return Math.min(max, y - chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, pos.getX() & 15, pos.getZ() & 15));
        if (!ours(top, iced)) return 0;
        int d = 1;
        while (d < max && chunk.getBlockState(pos.setY(y - d)).getFluidState().isSourceOfType(Fluids.WATER)) d++;
        pos.setY(y);
        return d;
    }

    /** Frost depth at the end of {@code totals} of year {@code year}, starting from what the year before left. */
    public static double frost(WeatherLog log, int year, SnowMark.Totals totals, double[] temps, SnowConfig cfg) {
        return frost(log.totals(year - 1), totals, temps, cfg);
    }

    /** @param before the year before's totals; null when the log has none */
    public static double frost(@Nullable SnowMark.Totals before, SnowMark.Totals totals, double[] temps, SnowConfig cfg) {
        double freeze = cfg.iceFreezeRate / TICKS_PER_DAY, thaw = cfg.iceThawRate / TICKS_PER_DAY;
        double start = before == null ? 0
            : IceMath.frostDepth(0, temps, before.ticks(), 12, FREEZE_TEMPERATURE, freeze, thaw, cfg.iceDeepCap);
        return IceMath.frostDepth(start, temps, totals.ticks(), 12, FREEZE_TEMPERATURE, freeze, thaw, cfg.iceDeepCap);
    }

    public static int stage(long salt, int x, int z, int depth, double frost, SnowConfig cfg) {
        double u = SnowMath.unit(SnowMath.columnHash(salt, x, z, 0, JITTER_STREAM)); // the same every year
        return IceMath.stage(depth, frost, u, cfg.iceEdgeJitter, cfg.iceStageWidth);
    }

    /**
     * Moves the column at {@code pos} (its top) from stage {@code from} to {@code to}. Our ice follows both ways;
     * open water freezes only on the way up. Snow above follows the ice: none on water or vanilla ice, one layer at
     * most on thin ice.
     *
     * @return whether a block changed
     */
    public static boolean apply(LevelChunk chunk, BlockPos.MutableBlockPos pos, BlockState top, int from, int to,
                                long[] iced, int lx, int lz, Int2ObjectOpenHashMap<ShortSet> changes) {
        if (from == to) return false;
        if (slabWater(top)) { // the ice is above the slab; the iced bit is not needed, SlabIceBlock is only ever ours
            int y = pos.getY();
            BlockState above = chunk.getBlockState(pos.setY(y + 1)), next = SlabIceBlock.of(to);
            if (above.getBlock() instanceof SlabIceBlock && next.getBlock() instanceof SlabIceBlock) // its snow stays (D34)
                next = SlabIceBlock.withSnow(next, above.getValue(SlabIceBlock.SNOW));
            boolean change = next != above && (above.getBlock() instanceof SlabIceBlock || above.isAir() && to > from);
            if (change) SnowUpdater.set(chunk, pos, next, changes);
            pos.setY(y);
            return change;
        }
        boolean bit = SnowMark.isIced(iced, lx, lz);
        if (!ours(top, bit) && !(openWater(top) && to > from && to > IceMath.NONE)) {
            if (bit) SnowMark.setIced(iced, lx, lz, false); // a player replaced it: no longer ours
            return false;
        }
        BlockState next = block(to);
        if (next == top) return false;
        SnowUpdater.set(chunk, pos, next, changes);
        SnowMark.setIced(iced, lx, lz, to != IceMath.NONE);
        int y = pos.getY();
        BlockState above = chunk.getBlockState(pos.setY(y + 1));
        if (above.is(Blocks.SNOW)) {
            int keep = to == IceMath.THIN ? 1 : to == IceMath.NONE ? 0 : 8;
            if (above.getValue(SnowLayerBlock.LAYERS) > keep)
                SnowUpdater.set(chunk, pos, keep == 0 ? Blocks.AIR.defaultBlockState() : above.setValue(SnowLayerBlock.LAYERS, keep), changes);
        }
        pos.setY(y);
        return true;
    }

    /** The block of a lake ice stage; water for none. */
    public static BlockState block(int stage) {
        return switch (stage) {
            case IceMath.THIN -> LakeIceBlock.thin.defaultBlockState();
            case IceMath.MEDIUM -> LakeIceBlock.medium.defaultBlockState();
            case IceMath.SOLID -> Blocks.ICE.defaultBlockState();
            default -> Blocks.WATER.defaultBlockState();
        };
    }
}
