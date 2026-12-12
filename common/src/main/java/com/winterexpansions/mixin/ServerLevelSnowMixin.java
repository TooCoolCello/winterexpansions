package com.winterexpansions.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.winterexpansions.WinterExpansions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Vanilla's precipitation snow and freezing are off while this mod places snow and lake ice (D3, D14,
 * {@code replaceVanillaSnow}, {@code replaceVanillaFreeze}). Only the two calls in tickPrecipitation are wrapped:
 * cauldron filling runs as before, and Serene Seasons' own Biome hooks still answer every other caller.
 */
@Mixin(ServerLevel.class)
abstract class ServerLevelSnowMixin {
    @WrapOperation(method = "tickPrecipitation", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/biome/Biome;shouldSnow(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean winterexpansions$noVanillaSnow(Biome biome, LevelReader level, BlockPos pos, Operation<Boolean> original) {
        return !WinterExpansions.config().replaceVanillaSnow && original.call(biome, level, pos);
    }

    @WrapOperation(method = "tickPrecipitation", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/biome/Biome;shouldFreeze(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean winterexpansions$noVanillaFreeze(Biome biome, LevelReader level, BlockPos pos, Operation<Boolean> original) {
        return !WinterExpansions.config().replaceVanillaFreeze && original.call(biome, level, pos);
    }
}
