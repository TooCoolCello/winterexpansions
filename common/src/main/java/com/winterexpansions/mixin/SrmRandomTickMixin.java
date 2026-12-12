package com.winterexpansions.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.winterexpansions.WinterExpansions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Snow Real Magic's random tick on snow (D26): its snowfall growth is off with {@code replaceVanillaSnow} and its
 * temperature melt with {@code replaceSereneSeasonsMelt}, so this mod's updater owns the depth. Its melt by block light
 * (torches) stays. Targets carry no Minecraft names, so they need no remapping on Fabric.
 */
@Pseudo
@Mixin(targets = "snownee.snow.Hooks")
abstract class SrmRandomTickMixin {
    @WrapOperation(method = "randomTick*", require = 0, at = @At(value = "INVOKE",
        target = "Lsnownee/snow/util/CommonProxy;shouldMeltByTemperature"))
    private static boolean winterexpansions$noSrmTemperatureMelt(Level level, BlockPos pos, Holder<Biome> biome, int layers,
                                                                  Operation<Boolean> original) {
        return !WinterExpansions.config().replaceSereneSeasonsMelt && original.call(level, pos, biome, layers);
    }

    @WrapOperation(method = "randomTick*", require = 0, at = @At(value = "INVOKE",
        target = "Lsnownee/snow/util/CommonProxy;snowAccumulationNow"))
    private static boolean winterexpansions$noSrmAccumulation(Level level, Operation<Boolean> original) {
        return !WinterExpansions.config().replaceVanillaSnow && original.call(level);
    }
}
