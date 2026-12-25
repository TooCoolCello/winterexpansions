package com.winterexpansions.mixin;

import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.winterexpansions.snow.SnowUpdater;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sable tells its physics about every block change and reads the blocks up to two away through the level. For snow placed
 * while a chunk loads, that loads the chunk next door, which gets its snow and loads the next one, until the server
 * hangs; at the edge of the loaded area it stalls a tick (D36). Physics has no use for those changes: it takes in only
 * chunks that tick blocks (all their neighbours are loaded), each section whole. A ship's own chunks (Sable's plots)
 * keep the call.
 */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.SableCommonEvents", remap = false)
abstract class SableBlockChangeMixin {
    @Inject(method = "handleBlockChange", at = @At(value = "INVOKE",
        target = "Ldev/ryanhcode/sable/sublevel/plot/PlotChunkHolder;handleBlockChange"))
    private static void winterexpansions$plot(CallbackInfo ci, @Share("plot") LocalBooleanRef plot) {
        plot.set(true);
    }

    @Inject(method = "handleBlockChange", cancellable = true, at = @At(value = "INVOKE",
        target = "Ldev/ryanhcode/sable/api/sublevel/ServerSubLevelContainer;physicsSystem"))
    private static void winterexpansions$noPhysicsAtLoadEdge(CallbackInfo ci, @Share("plot") LocalBooleanRef plot) {
        if (SnowUpdater.atLoadEdge() && !plot.get()) ci.cancel();
    }
}
