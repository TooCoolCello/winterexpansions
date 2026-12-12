package com.winterexpansions.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import snownee.snow.Hooks;
import snownee.snow.SnowCommonConfig;
import snownee.snow.block.entity.SnowBlockEntity;

/**
 * Snow Real Magic (optional, D26). SRM's own weather snow and its temperature melt are off while this mod runs the snow
 * ({@code SrmWorldTickMixin}, {@code SrmRandomTickMixin}); instead this mod's depth goes into SRM's snowy blocks: plants,
 * fences, walls, bottom slabs and stairs get covered with the layers the column has, and give their block back when it
 * melts. SRM's light melt (torches) stays. Every SRM type stays in the nested class, which loads only with SRM present.
 */
public final class SnowRealMagicCompat {
    public static final boolean PRESENT = present();

    private SnowRealMagicCompat() {}

    private static boolean present() {
        try {
            Class.forName("snownee.snow.Hooks", false, SnowRealMagicCompat.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /** SRM would hold snow inside this block (a plant, a fence, a bottom slab). Reads the state only: far LoDs ask too. */
    public static boolean coverable(BlockState state) {
        return PRESENT && Srm.coverable(state);
    }

    /** A block SRM made snowy (vanilla snow is not one). */
    public static boolean snowy(BlockState state) {
        return PRESENT && Srm.snowy(state);
    }

    /**
     * Where a column's ground snow goes with SRM, from the ground block (top of MOTION_BLOCKING_NO_LEAVES) and the block
     * above it: 1 into the block above (a plant on ground that holds snow, or SRM snow already there), 0 into the ground
     * block itself (a fence, a wall, a bottom slab, with air above), -1 not SRM's (vanilla snow on air, or nothing).
     */
    public static int spot(BlockState ground, BlockState above, boolean groundHolds) {
        if (!PRESENT) return -1;
        if (Srm.snowy(above) || groundHolds && Srm.coverable(above)) return 1;
        if (above.isAir() && (Srm.snowy(ground) || !groundHolds && Srm.coverable(ground))) return 0;
        return -1;
    }

    /**
     * Moves one SRM spot by {@code delta} layers, never above {@code cap} from snowfall (as SnowUpdater.apply does):
     * covers a block, changes its layers, or gives the block back at 0. Live chunks only: it goes through the level.
     *
     * @return the layers the spot holds now, or -1 if nothing changed
     */
    public static int apply(ServerLevel level, BlockPos pos, int delta, int cap) {
        return Srm.apply(level, pos, delta, cap);
    }

    private static final class Srm {
        // To clients (sent by hand beyond simulation distance, like all live snow), with no shape updates: a covered
        // double plant's other half must not pop.
        private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        private static final TagKey<Block> NOT_CONTAINABLES =
            TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("snowrealmagic", "not_containables"));

        /** Hooks.getSnowBlockFor's own checks, without the level. */
        static boolean coverable(BlockState state) {
            return !state.isAir() && !state.hasBlockEntity() && state.getFluidState().isEmpty() && !state.is(NOT_CONTAINABLES)
                && SnowCommonConfig.canPlaceSnowInBlock() && Hooks.canContainState(state);
        }

        // Every block in SRM's namespace is a snowy variant (its covered plants, fences, walls, gates, slabs, stairs). Read
        // from the state, not through SnowVariant: on Fabric that interface extends Fabric API types common cannot see.
        static boolean snowy(BlockState state) {
            return !state.is(Blocks.SNOW) && "snowrealmagic".equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace());
        }

        static int apply(ServerLevel level, BlockPos pos, int delta, int cap) {
            if (delta == 0) return -1;
            BlockState state = level.getBlockState(pos);
            if (snowy(state)) {
                // srm$layers is the "layers" property (LAYERS on snowy plants, OPTIONAL_LAYERS 0..8 on fences, walls,
                // gates). Slabs and stairs have none: covered or not, so they hold 1.
                IntegerProperty prop = layers(state);
                int now = prop == null ? 1 : state.getValue(prop);
                int max = prop == null ? 1 : 8;
                int layers = delta > 0 ? Math.min(Math.min(now + delta, Math.max(now, cap)), max) : Math.max(0, now + delta);
                if (layers == now) return -1;
                BlockState next = layers > 0 ? state.setValue(prop, layers)
                    : level.getBlockEntity(pos) instanceof SnowBlockEntity be ? contained(be) : Blocks.AIR.defaultBlockState();
                level.setBlock(pos, next, FLAGS);
                return layers;
            }
            int layers = Math.min(delta, cap);
            return layers > 0 && coverable(state) && Hooks.convert(level, pos, state, layers, FLAGS, true) ? layers : -1;
        }

        // SnowBlockEntity.getContainedState through a handle: a plain call needs RenderDataBlockEntity (Fabric API) to compile.
        private static final MethodHandle CONTAINED = containedHandle();

        private static MethodHandle containedHandle() {
            try {
                return MethodHandles.publicLookup().findVirtual(SnowBlockEntity.class, "getContainedState", MethodType.methodType(BlockState.class));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Snow Real Magic changed SnowBlockEntity.getContainedState", e);
            }
        }

        private static BlockState contained(SnowBlockEntity be) {
            try {
                return (BlockState) CONTAINED.invoke(be);
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        }

        private static IntegerProperty layers(BlockState state) {
            Property<?> p = state.getBlock().getStateDefinition().getProperty("layers");
            return p instanceof IntegerProperty ip ? ip : null;
        }
    }
}
