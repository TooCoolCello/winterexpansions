package com.winterexpansions.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.winterexpansions.WinterExpansions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Serene Seasons' random snow melt is off while this mod melts snow (D3, {@code replaceSereneSeasonsMelt}). Its only
 * setBlockAndUpdate in meltInChunk is the snow removal; the ice melt beside it goes through IceBlock.melt and stays.
 */
@Pseudo
@Mixin(targets = "sereneseasons.season.RandomUpdateHandler")
abstract class SereneMeltMixin {
    @WrapOperation(method = "meltInChunk", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private static boolean winterexpansions$noSereneMelt(ServerLevel level, BlockPos pos, BlockState state, Operation<Boolean> original) {
        return !WinterExpansions.config().replaceSereneSeasonsMelt && original.call(level, pos, state);
    }
}
