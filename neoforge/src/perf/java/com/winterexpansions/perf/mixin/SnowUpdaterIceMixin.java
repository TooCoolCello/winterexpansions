package com.winterexpansions.perf.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.winterexpansions.perf.PerfMod;
import com.winterexpansions.snow.SnowUpdater;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lake ice A/B inside one run (scenario {@code iceAB}): chunks with an odd x + z get depth 0 for every column, so they skip the ice step (its
 * depth scan, frost, stage and writes) and do snow only. Each chunk update is timed into its half's list.
 */
@Mixin(value = SnowUpdater.class, remap = false)
public abstract class SnowUpdaterIceMixin {
    @Unique private static long winterexpansions_perf$updateStart;

    @Unique
    private static boolean winterexpansions_perf$noIce(LevelChunk chunk) {
        return PerfMod.iceAB && ((chunk.getPos().x + chunk.getPos().z) & 1) != 0;
    }

    @Inject(method = "update", at = @At("HEAD"))
    private static void winterexpansions_perf$updateHead(ServerLevel level, LevelChunk chunk, boolean live, CallbackInfo ci) {
        winterexpansions_perf$updateStart = System.nanoTime();
    }

    @Inject(method = "update", at = @At("RETURN"))
    private static void winterexpansions_perf$updateReturn(ServerLevel level, LevelChunk chunk, boolean live, CallbackInfo ci) {
        if (!PerfMod.iceAB || !(PerfMod.recording || PerfMod.recordingLoads) || level.dimension() != Level.OVERWORLD) return;
        (winterexpansions_perf$noIce(chunk) ? PerfMod.updateNoIce : PerfMod.updateIce).add(System.nanoTime() - winterexpansions_perf$updateStart);
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE",
        target = "Lcom/winterexpansions/ice/LakeIce;depth(Lnet/minecraft/world/level/chunk/LevelChunk;Lnet/minecraft/core/BlockPos$MutableBlockPos;Lnet/minecraft/world/level/block/state/BlockState;ZI)I"))
    private static int winterexpansions_perf$depth(LevelChunk chunk, BlockPos.MutableBlockPos pos, BlockState top, boolean iced, int max,
                                                   Operation<Integer> original) {
        if (winterexpansions_perf$noIce(chunk)) return 0;
        int d = original.call(chunk, pos, top, iced, max);
        if (PerfMod.recording || PerfMod.recordingLoads) {
            PerfMod.columns++;
            if (d > 0 && d < max) PerfMod.iceColumns++;
        }
        return d;
    }
}
