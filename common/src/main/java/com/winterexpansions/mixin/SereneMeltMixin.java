package com.winterexpansions.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.winterexpansions.WinterExpansions;
import com.winterexpansions.snow.SnowMark;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Serene Seasons' random snow melt is off while this mod melts snow (D3, {@code replaceSereneSeasonsMelt}). Its only
 * setBlockAndUpdate in meltInChunk is the snow removal. Its ice melt (IceBlock.melt) stays for ice this mod did not
 * freeze; lake ice this mod froze thaws with the frost depth (D14).
 */
@Pseudo
@Mixin(targets = "sereneseasons.season.RandomUpdateHandler")
abstract class SereneMeltMixin {
    @WrapOperation(method = "meltInChunk", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private static boolean winterexpansions$noSereneMelt(ServerLevel level, BlockPos pos, BlockState state, Operation<Boolean> original) {
        return !WinterExpansions.config().replaceSereneSeasonsMelt && original.call(level, pos, state);
    }

    @WrapOperation(method = "meltInChunk", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/IceBlock;melt(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V"))
    private static void winterexpansions$noSereneIceMelt(IceBlock ice, BlockState state, Level level, BlockPos pos, Operation<Void> original) {
        if (WinterExpansions.config().replaceSereneSeasonsMelt) {
            SnowMark mark = WinterExpansions.marks().get(level.getChunkAt(pos));
            if (mark != null && SnowMark.isIced(mark.iced(), pos.getX() & 15, pos.getZ() & 15)) return;
        }
        original.call(ice, state, level, pos);
    }
}
