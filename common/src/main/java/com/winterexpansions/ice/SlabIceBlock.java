package com.winterexpansions.ice;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.winterexpansions.core.IceMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Lake ice over the water in a waterlogged bottom slab (D33), as Terrain Slabs puts round lake edges. The slab keeps its
 * cell, so this ice stands in the air cell above it and reaches down into the slab's top half: its top is flush with
 * the lake ice beside it. It is not solid to the heightmaps (forceSolidOff), so the slab stays the column's surface.
 * Thin is a sheet with no collision (one steps through onto the slab); medium fills the slab's top half and is walked
 * on. Steps and landings count on the slab below (vanilla's on-position is 0.2 under the feet), so it never cracks or
 * breaks under a player. It goes when the slab under it is no longer a waterlogged bottom slab.
 * <p>
 * Snow on it is its {@link #SNOW} layers (D34), drawn in its own cell on the ice top with vanilla's snow models: the
 * same layers as on lake ice, at most 1 on thin ice. It goes with the ice.
 */
public final class SlabIceBlock extends HalfTransparentBlock {
    public static final MapCodec<SlabIceBlock> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
        Codec.INT.fieldOf("stage").forGetter(b -> b.stage), propertiesCodec()).apply(i, SlabIceBlock::new));
    /** Set by the loader as it registers them. */
    public static SlabIceBlock thin, medium;
    /** Snow layers on the ice, 0 for none. */
    public static final IntegerProperty SNOW = IntegerProperty.create("snow", 0, 8);

    private static final VoxelShape THIN_SHAPE = Block.box(0, -2, 0, 16, 0, 16), MEDIUM_SHAPE = Block.box(0, -8, 0, 16, 0, 16);
    private final int stage;
    /** By snow layers: the ice and the snow on it, as SnowLayerBlock shapes its layers (collision one layer lower). */
    private final VoxelShape[] shapes = new VoxelShape[9], collisions = new VoxelShape[9];

    public SlabIceBlock(int stage, Properties properties) {
        super(properties);
        this.stage = stage;
        registerDefaultState(stateDefinition.any().setValue(SNOW, 0));
        for (int i = 0; i <= 8; i++) {
            shapes[i] = Shapes.or(stage == IceMath.THIN ? THIN_SHAPE : MEDIUM_SHAPE, Block.box(0, 0, 0, 16, 2 * i, 16));
            collisions[i] = Shapes.or(stage == IceMath.THIN ? Shapes.empty() : MEDIUM_SHAPE, Block.box(0, 0, 0, 16, 2 * Math.max(0, i - 1), 16));
        }
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(SNOW);
    }

    public static Properties iceProperties() {
        return LakeIceBlock.iceProperties().forceSolidOff().replaceable();
    }

    @Override
    protected MapCodec<SlabIceBlock> codec() {
        return CODEC;
    }

    /** The block for a lake ice stage over slab water: air for none, medium for solid (the slab's half is all there is). */
    public static BlockState of(int stage) {
        return (stage == IceMath.NONE ? Blocks.AIR : stage == IceMath.THIN ? thin : medium).defaultBlockState();
    }

    /** {@code state} with {@code layers} of snow, at most 1 on thin ice (as on thin lake ice). */
    public static BlockState withSnow(BlockState state, int layers) {
        return state.setValue(SNOW, Math.max(0, Math.min(layers, state.getBlock() == thin ? 1 : 8)));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes[state.getValue(SNOW)];
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return collisions[state.getValue(SNOW)];
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return LakeIce.slabWater(level.getBlockState(pos.below()));
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level,
                                     BlockPos pos, BlockPos neighborPos) {
        return direction == Direction.DOWN && !LakeIce.slabWater(neighbor) ? Blocks.AIR.defaultBlockState()
            : super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }
}
