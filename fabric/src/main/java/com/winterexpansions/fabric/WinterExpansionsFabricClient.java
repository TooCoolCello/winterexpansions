package com.winterexpansions.fabric;

import com.winterexpansions.compat.DistantHorizonsCompat;
import com.winterexpansions.compat.VoxyCompat;
import com.winterexpansions.ice.LakeIceBlock;
import com.winterexpansions.ice.SlabIceBlock;
import com.winterexpansions.snow.SnowSync;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.renderer.RenderType;

public final class WinterExpansionsFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        BlockRenderLayerMap.INSTANCE.putBlocks(RenderType.translucent(), LakeIceBlock.thin, LakeIceBlock.medium,
            SlabIceBlock.thin, SlabIceBlock.medium); // NeoForge reads render_type
        ClientPlayNetworking.registerGlobalReceiver(SnowSync.TYPE, (sync, context) -> SnowSync.client = sync); // D16
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            VoxyCompat.clientTick(); // D19
            DistantHorizonsCompat.clientTick(); // D21
        });
    }
}
