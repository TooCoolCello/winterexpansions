package com.winterexpansions.mixin;

import com.winterexpansions.WinterExpansions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Snow Real Magic's weather snow is off while this mod places snow (D26, {@code replaceVanillaSnow}). SRM's
 * tickPrecipitation wrapper runs vanilla only when WorldTickHandler.tick returns false; returning false here hands the
 * tick back to vanilla, where ServerLevelSnowMixin already turns snow and freezing off.
 */
@Pseudo
@Mixin(targets = "snownee.snow.WorldTickHandler")
abstract class SrmWorldTickMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 0)
    private static void winterexpansions$noSrmSnow(CallbackInfoReturnable<Boolean> cir) {
        if (WinterExpansions.config().replaceVanillaSnow) cir.setReturnValue(false);
    }
}
