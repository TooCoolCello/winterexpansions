package com.winterexpansions.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Biome.getHeightAdjustedTemperature (private): what Biome.getTemperature works out, without its 1024-entry per-thread
 * cache, which a sweep over whole chunks only churns (D32).
 */
@Mixin(Biome.class)
public interface BiomeAccessor {
    @Invoker("getHeightAdjustedTemperature")
    float winterexpansions$heightAdjustedTemperature(BlockPos pos);
}
