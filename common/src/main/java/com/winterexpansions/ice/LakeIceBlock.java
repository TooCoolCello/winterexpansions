package com.winterexpansions.ice;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.winterexpansions.core.IceMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The two lake ice stages below vanilla ice (D4), both with the vanilla ice texture and always holding a water source
 * under them. Thin: a 2 px sheet at the top of the water block; anything living that steps or lands on it breaks it,
 * and boats break it by sailing in. Medium: a top slab; it cracks under whoever stands on it and breaks on a landing
 * from a jump. Only the ice updater places them, so they have no item and drop nothing.
 */
public final class LakeIceBlock extends HalfTransparentBlock {
    public static final MapCodec<LakeIceBlock> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
        Codec.INT.fieldOf("stage").forGetter(b -> b.stage), propertiesCodec()).apply(i, LakeIceBlock::new));
    /** Set by the loader as it registers them. */
    public static LakeIceBlock thin, medium;

    private static final VoxelShape THIN_SHAPE = Block.box(0, 14, 0, 16, 16, 16), MEDIUM_SHAPE = Block.box(0, 8, 0, 16, 16, 16);
    /** A jump from flat ground lands with about 1.25 blocks of fall; stepping off a 1-block ledge with 1. */
    private static final float BREAKING_FALL = 1.1F;
    private final int stage;

    public LakeIceBlock(int stage, Properties properties) {
        super(properties);
        this.stage = stage;
    }

    public static Properties iceProperties() {
        return Properties.of().mapColor(MapColor.ICE).friction(0.98F).strength(0.5F).sound(SoundType.GLASS).noOcclusion()
            .noLootTable().isValidSpawn((s, l, p, e) -> false).isRedstoneConductor((s, l, p) -> false);
    }

    @Override
    protected MapCodec<LakeIceBlock> codec() {
        return CODEC;
    }

    /** {@link IceMath#THIN} or {@link IceMath#MEDIUM}. */
    public int stage() {
        return stage;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return stage == IceMath.THIN ? THIN_SHAPE : MEDIUM_SHAPE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        // A boat passes into thin ice (and breaks it in entityInside) instead of stopping at its edge.
        if (stage == IceMath.THIN && context instanceof EntityCollisionContext e && e.getEntity() instanceof Boat) return Shapes.empty();
        return getShape(state, level, pos, context);
    }

    /**
     * Pathing asks this before it sees the water: medium ice is ground to walk on, thin ice stays water (a mob that
     * paths across swims, after breaking through).
     */
    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return (type != PathComputationType.LAND || stage == IceMath.THIN) && super.isPathfindable(state, type);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return Fluids.WATER.getSource(false);
    }

    @Override
    protected boolean skipRendering(BlockState state, BlockState adjacent, Direction side) {
        // Faces against ice at least as thick are hidden; a thicker stage keeps its side against thinner ice.
        return adjacent.is(Blocks.ICE) || adjacent.getBlock() instanceof LakeIceBlock other && other.stage >= stage
            || super.skipRendering(state, adjacent, side);
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (!level.isClientSide && entity instanceof LivingEntity) {
            if (stage == IceMath.THIN) level.destroyBlock(pos, false);
            else crack((ServerLevel) level, pos);
        }
        super.stepOn(level, pos, state, entity);
    }

    @Override
    public void fallOn(Level level, BlockState state, BlockPos pos, Entity entity, float fallDistance) {
        if (!level.isClientSide && entity instanceof LivingEntity && (stage == IceMath.THIN || fallDistance > BREAKING_FALL))
            level.destroyBlock(pos, false);
        super.fallOn(level, state, pos, entity, fallDistance);
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (!level.isClientSide && stage == IceMath.THIN && entity instanceof Boat) level.destroyBlock(pos, false);
    }

    /** Vanilla's break cracks while something stands on it; a scheduled check takes them away once it is clear. */
    private void crack(ServerLevel level, BlockPos pos) {
        if (level.getBlockTicks().hasScheduledTick(pos, this)) return; // already showing
        level.destroyBlockProgress(crackId(pos), pos, 5);
        level.scheduleTick(pos, this, 10);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getEntitiesOfClass(LivingEntity.class, new AABB(pos.above()).setMaxY(pos.getY() + 1.2)).isEmpty())
            level.destroyBlockProgress(crackId(pos), pos, -1);
        else level.scheduleTick(pos, this, 10);
    }

    /** Breaker ids are entity ids (never negative): a negative id per spot cannot clash with one. */
    private static int crackId(BlockPos pos) {
        return Long.hashCode(pos.asLong()) | Integer.MIN_VALUE;
    }
}
