package com.winterexpansions.perf.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.winterexpansions.core.SnowConfig;
import com.winterexpansions.perf.PerfMod;
import com.winterexpansions.snow.SnowMark;
import com.winterexpansions.snow.SnowUpdater;
import com.winterexpansions.snow.WeatherLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where a chunk update's time goes (scenario {@code split}): each call below is timed and summed by name. The clock
 * reads add about 20-40 ns a call, so the cheap, frequent calls read high; compare buckets, not the sum with "ours".
 */
@Mixin(value = SnowUpdater.class, remap = false)
public abstract class SnowUpdaterSplitMixin {
    @Unique private static long winterexpansions_perf$start;

    @Inject(method = "update", at = @At("HEAD"))
    private static void winterexpansions_perf$head(ServerLevel level, LevelChunk chunk, boolean live, CallbackInfo ci) {
        winterexpansions_perf$start = System.nanoTime();
    }

    @Inject(method = "update", at = @At("RETURN"))
    private static void winterexpansions_perf$ret(ServerLevel level, LevelChunk chunk, boolean live, CallbackInfo ci) {
        PerfMod.split("update (whole)", winterexpansions_perf$start);
    }

    @Unique private static long winterexpansions_perf$tickStart, winterexpansions_perf$coverStart;

    @Inject(method = "tick", at = @At("HEAD"))
    private static void winterexpansions_perf$tickHead(CallbackInfo ci) {
        winterexpansions_perf$tickStart = System.nanoTime();
        PerfMod.slowHead();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private static void winterexpansions_perf$tickRet(CallbackInfo ci) {
        PerfMod.slowReturn();
        PerfMod.split("tick (whole, every dimension)", winterexpansions_perf$tickStart);
    }

    @Inject(method = "coverLoaded", at = @At("HEAD"))
    private static void winterexpansions_perf$coverHead(CallbackInfo ci) {
        winterexpansions_perf$coverStart = System.nanoTime();
    }

    @Inject(method = "coverLoaded", at = @At("RETURN"))
    private static void winterexpansions_perf$coverRet(CallbackInfo ci) {
        PerfMod.split("tick: coverLoaded (SRM spots)", winterexpansions_perf$coverStart);
    }

    // The tick's own steps, outside the chunk updates.
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lcom/winterexpansions/snow/WeatherLog;tick(Lnet/minecraft/server/level/ServerLevel;)V"))
    private static void winterexpansions_perf$logTick(WeatherLog log, ServerLevel level, Operation<Void> op) {
        long t = System.nanoTime();
        op.call(log, level);
        PerfMod.split("tick: WeatherLog.tick", t);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lcom/winterexpansions/snow/SnowSync;sendDue(Lnet/minecraft/server/level/ServerLevel;)V"))
    private static void winterexpansions_perf$sendDue(ServerLevel level, Operation<Void> op) {
        long t = System.nanoTime();
        op.call(level);
        PerfMod.split("tick: SnowSync.sendDue", t);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lcom/winterexpansions/snow/WeatherLog;of(Lnet/minecraft/server/level/ServerLevel;)Lcom/winterexpansions/snow/WeatherLog;"))
    private static WeatherLog winterexpansions_perf$logOf(ServerLevel level, Operation<WeatherLog> op) {
        long t = System.nanoTime();
        WeatherLog r = op.call(level);
        PerfMod.split("tick: WeatherLog.of", t);
        return r;
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE",
        target = "Lcom/winterexpansions/compat/SereneSeasonsCompat;temperatures(Lnet/minecraft/core/Holder;Z[FLnet/minecraft/core/BlockPos;[D)V"))
    private static void winterexpansions_perf$temps(Holder<Biome> biome, boolean seasonal, float[] adjust, BlockPos pos, double[] out,
                                                    Operation<Void> op) {
        long t = System.nanoTime();
        op.call(biome, seasonal, adjust, pos, out);
        PerfMod.split("temperatures", t);
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE",
        target = "Lcom/winterexpansions/snow/SnowUpdater;layerDelta(JIII[DLcom/winterexpansions/snow/SnowMark$Totals;Lcom/winterexpansions/snow/SnowMark$Totals;Lcom/winterexpansions/snow/SnowMark$Totals;ZDI[D[D)I"))
    private static int winterexpansions_perf$delta(long salt, int x, int z, int year, double[] temps, SnowMark.Totals last,
                                                   SnowMark.Totals from, SnowMark.Totals to, boolean bare, double factor, int cap,
                                                   double[] snow, double[] melt, Operation<Integer> op) {
        long t = System.nanoTime();
        int r = op.call(salt, x, z, year, temps, last, from, to, bare, factor, cap, snow, melt);
        PerfMod.split("layerDelta (snow walk)", t);
        return r;
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE",
        target = "Lcom/winterexpansions/snow/SnowUpdater;lit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)Z"))
    private static boolean winterexpansions_perf$lit(ServerLevel level, BlockPos pos, Operation<Boolean> op) {
        long t = System.nanoTime();
        boolean r = op.call(level, pos);
        PerfMod.split("lit (block light)", t);
        return r;
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE",
        target = "Lcom/winterexpansions/ice/LakeIce;frost(Lcom/winterexpansions/snow/WeatherLog;ILcom/winterexpansions/snow/SnowMark$Totals;[DLcom/winterexpansions/core/SnowConfig;)D"))
    private static double winterexpansions_perf$frost(WeatherLog log, int year, SnowMark.Totals totals, double[] temps, SnowConfig cfg,
                                                      Operation<Double> op) {
        long t = System.nanoTime();
        double r = op.call(log, year, totals, temps, cfg);
        PerfMod.split("ice frost", t);
        return r;
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE",
        target = "Lcom/winterexpansions/snow/SnowUpdater;groundCap(JIIILcom/winterexpansions/core/SnowConfig;)I"))
    private static int winterexpansions_perf$cap(long salt, int x, int z, int y, SnowConfig cfg, Operation<Integer> op) {
        long t = System.nanoTime();
        int r = op.call(salt, x, z, y, cfg);
        PerfMod.split("groundCap", t);
        return r;
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE",
        target = "Lcom/winterexpansions/snow/SnowUpdater;drift(JIILcom/winterexpansions/core/SnowConfig;)D"))
    private static double winterexpansions_perf$drift(long salt, int x, int z, SnowConfig cfg, Operation<Double> op) {
        long t = System.nanoTime();
        double r = op.call(salt, x, z, cfg);
        PerfMod.split("drift", t);
        return r;
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/chunk/LevelChunk;getNoiseBiome(III)Lnet/minecraft/core/Holder;"))
    private static Holder<Biome> winterexpansions_perf$biome(LevelChunk chunk, int x, int y, int z, Operation<Holder<Biome>> op) {
        long t = System.nanoTime();
        Holder<Biome> r = op.call(chunk, x, y, z);
        PerfMod.split("getNoiseBiome", t);
        return r;
    }
}
