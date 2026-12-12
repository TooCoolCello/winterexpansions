package com.winterexpansions.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Biome.getTemperature (private in vanilla, public on NeoForge through its access transformer). */
@Mixin(Biome.class)
public interface BiomeAccessor {
    @Invoker("getTemperature")
    float winterexpansions$getTemperature(BlockPos pos);
}
