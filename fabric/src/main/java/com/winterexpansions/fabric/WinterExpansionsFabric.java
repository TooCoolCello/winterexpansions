package com.winterexpansions.fabric;

import com.winterexpansions.WinterExpansions;
import com.winterexpansions.core.IceMath;
import com.winterexpansions.ice.LakeIceBlock;
import com.winterexpansions.snow.SnowSync;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

public final class WinterExpansionsFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        // ponytail: Fabric's server side is not wired yet (no chunk marks, events or mixins): snow stays vanilla there until
        // it is. The blocks and the sync payload are, so the registries and the network match NeoForge's.
        WinterExpansions.init(FabricLoader.getInstance().getConfigDir(), null);
        LakeIceBlock.thin = block("thin_ice", new LakeIceBlock(IceMath.THIN, LakeIceBlock.iceProperties()));
        LakeIceBlock.medium = block("medium_ice", new LakeIceBlock(IceMath.MEDIUM, LakeIceBlock.iceProperties()));
        PayloadTypeRegistry.playS2C().register(SnowSync.TYPE, SnowSync.CODEC);
    }

    private static LakeIceBlock block(String name, LakeIceBlock block) {
        return Registry.register(BuiltInRegistries.BLOCK, ResourceLocation.fromNamespaceAndPath(WinterExpansions.MOD_ID, name), block);
    }
}
