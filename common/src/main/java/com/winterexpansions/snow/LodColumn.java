package com.winterexpansions.snow;

import com.winterexpansions.compat.SereneSeasonsCompat;
import com.winterexpansions.compat.SnowRealMagicCompat;
import com.winterexpansions.core.IceMath;
import com.winterexpansions.ice.LakeIce;
import com.winterexpansions.ice.LakeIceBlock;
import com.winterexpansions.ice.SlabIceBlock;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

/**
 * One column of a far LoD brought to the snow and ice {@link SnowSync} gives (D5, D16, D19): what the server gives its
 * chunk if it loaded now for the first time. Block states in, block states out, so each LoD mod's adapter only moves
 * its own voxels in and out.
 *
 * <p>The LoD's copy holds the snow and ice of whenever it last saw the chunk. They come off first (snow layers above the
 * ground, this mod's ice stages, vanilla ice on water shallow enough to be lake ice), then the column gets them again
 * from the sync, with the server's own rules: the heightmap predicates, {@link SnowUpdater#canHoldSnow}, snowy grass.
 */
public final class LodColumn {
    private static final Predicate<BlockState> GROUND = Heightmap.Types.MOTION_BLOCKING_NO_LEAVES.isOpaque(),
        TOP = Heightmap.Types.MOTION_BLOCKING.isOpaque(), FLOOR = Heightmap.Types.OCEAN_FLOOR.isOpaque();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState(), WATER = Blocks.WATER.defaultBlockState();

    private LodColumn() {}

    /** The column's ground is its highest block that passes this. Snow does not; ice and water do. */
    public static boolean ground(BlockState state) {
        return GROUND.test(state);
    }

    /**
     * Rewrites the snow and ice of one column in place.
     *
     * @param col the column's blocks from {@code minY} up, deep enough to hold its ground and the water under it
     *            ({@link LakeIce#maxDepth} blocks); below the array counts as deep water
     * @param biome the biome at a height; null skips the column
     * @param temps scratch, 12 long
     */
    public static void update(SnowSync sync, int x, int z, BlockState[] col, int minY, IntFunction<@Nullable Holder<Biome>> biome,
                              double[] temps) {
        int n = col.length, g = n - 1;
        while (g >= 0 && !GROUND.test(col[g])) g--;
        if (g < 0) return;
        Holder<Biome> b = biome.apply(minY + g);
        if (b == null || !b.value().hasPrecipitation()) return; // the server leaves these columns alone too
        int maxDepth = LakeIce.maxDepth(sync.cfg());

        // ponytail: an SRM-covered plant above the ground has no block entity here, so it goes to air; its snow comes
        // back as vanilla snow. A covered fence or slab is the ground and keeps its LoD copy, stale when it thaws.
        for (int i = g + 1; i < n; i++)
            if (col[i].is(Blocks.SNOW) || SnowRealMagicCompat.snowy(col[i]) || col[i].getBlock() instanceof SlabIceBlock) col[i] = AIR;
        if (col[g].getBlock() instanceof LakeIceBlock || col[g].is(Blocks.ICE) && waterUnder(col, g, maxDepth) < maxDepth)
            col[g] = WATER;
        int t = n - 1;
        while (t > g && !TOP.test(col[t])) t--;

        SereneSeasonsCompat.temperatures(b, new BlockPos(x, minY + g + 1, z), temps);
        boolean water = col[g].is(Blocks.WATER) && col[g].getFluidState().isSource();
        int stage = water ? sync.ice(x, z, depth(col, g, maxDepth), temps) : IceMath.NONE;
        if (stage != IceMath.NONE) col[g] = LakeIce.block(stage);
        if (LakeIce.slabWater(col[g]) && g + 1 < n && col[g + 1].isAir()) col[g + 1] = SlabIceBlock.of(sync.ice(x, z, 1, temps)); // D33

        snow(col, g, sync.ground(x, z, temps, t > g, sync.groundCap(x, z, minY + g + 1, water, stage)));
        if (t > g) snow(col, t, sync.canopy(x, z, temps));
        if (col[g].hasProperty(BlockStateProperties.SNOWY))
            col[g] = col[g].setValue(BlockStateProperties.SNOWY, g + 1 < n && col[g + 1].is(BlockTags.SNOW));
    }

    /** LakeIce.depth's count under vanilla ice: the ice block plus the water sources under it, up to max. */
    private static int waterUnder(BlockState[] col, int g, int max) {
        int d = 1;
        while (d < max && (g - d < 0 || col[g - d].getFluidState().isSourceOfType(Fluids.WATER))) d++;
        return d;
    }

    /** LakeIce.depth for open water: surface height above the column's OCEAN_FLOOR block, at most max. */
    private static int depth(BlockState[] col, int g, int max) {
        int f = col.length - 1;
        while (f >= 0 && !FLOOR.test(col[f])) {
            if (f < g && g - f >= max) return max;
            f--;
        }
        return f < 0 ? max : Math.min(max, g - f); // a floor above the water (leaves over it) gives no ice, as on the server
    }

    /**
     * Vanilla snow with the column's layers on {@code below}. With Snow Real Magic the server also covers plants, fences,
     * walls, bottom slabs and stairs (D26); far away vanilla snow stands in for SRM's snowy blocks: over the plant, on
     * top of the fence.
     */
    private static void snow(BlockState[] col, int below, int layers) {
        if (layers <= 0 || below + 1 >= col.length) return;
        BlockState ground = col[below], above = col[below + 1];
        if (above.getBlock() instanceof SlabIceBlock) { // D34
            col[below + 1] = SlabIceBlock.withSnow(above, layers);
            return;
        }
        boolean holds = SnowUpdater.canHoldSnow(ground, EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        if (above.isAir() ? !holds && !SnowRealMagicCompat.coverable(ground) && !SnowRealMagicCompat.snowy(ground)
                          : !holds || !SnowRealMagicCompat.coverable(above)) return;
        col[below + 1] = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, layers);
    }
}
