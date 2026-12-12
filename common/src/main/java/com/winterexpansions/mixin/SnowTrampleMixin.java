package com.winterexpansions.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.winterexpansions.snow.SnowUpdater;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Packed paths (D29): footsteps on snow. Wraps Entity.move's one Block.stepOn call rather than Block.stepOn itself,
 * because Snow Real Magic overrides stepOn on snow layers without calling super.
 */
@Mixin(Entity.class)
abstract class SnowTrampleMixin {
    @WrapOperation(method = "move", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/world/level/block/Block;stepOn(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/Entity;)V"))
    private void winterexpansions$trample(Block block, Level level, BlockPos pos, BlockState state, Entity entity, Operation<Void> original) {
        original.call(block, level, pos, state, entity);
        SnowUpdater.trample(level, pos, state, entity);
    }
}
