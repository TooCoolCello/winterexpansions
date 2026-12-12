package com.winterexpansions.perf.mixin;

import com.winterexpansions.perf.PerfMod;
import com.winterexpansions.snow.SnowUpdater;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Times our snow where the game itself calls it: the overworld's tick, and each chunk's catch-up on load. */
@Mixin(value = SnowUpdater.class, remap = false)
public abstract class SnowUpdaterTimerMixin {
    @Unique private static long winterexpansions_perf$tickStart, winterexpansions_perf$loadStart;

    @Inject(method = "tick", at = @At("HEAD"))
    private static void winterexpansions_perf$tickHead(ServerLevel level, CallbackInfo ci) {
        winterexpansions_perf$tickStart = System.nanoTime();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private static void winterexpansions_perf$tickReturn(ServerLevel level, CallbackInfo ci) {
        if (PerfMod.recording && level.dimension() == Level.OVERWORLD) PerfMod.oursTick.add(System.nanoTime() - winterexpansions_perf$tickStart);
    }

    @Inject(method = "onChunkLoad", at = @At("HEAD"))
    private static void winterexpansions_perf$loadHead(ServerLevel level, LevelChunk chunk, CallbackInfo ci) {
        winterexpansions_perf$loadStart = System.nanoTime();
    }

    @Inject(method = "onChunkLoad", at = @At("RETURN"))
    private static void winterexpansions_perf$loadReturn(ServerLevel level, LevelChunk chunk, CallbackInfo ci) {
        if (PerfMod.recordingLoads && level.dimension() == Level.OVERWORLD) PerfMod.oursLoad.add(System.nanoTime() - winterexpansions_perf$loadStart);
    }
}
