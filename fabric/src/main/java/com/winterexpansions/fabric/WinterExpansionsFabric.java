package com.winterexpansions.fabric;

import com.winterexpansions.WinterExpansions;
import com.winterexpansions.core.IceMath;
import com.winterexpansions.ice.LakeIceBlock;
import com.winterexpansions.ice.SlabIceBlock;
import com.winterexpansions.snow.ChunkMarks;
import com.winterexpansions.snow.SnowMark;
import com.winterexpansions.snow.SnowSync;
import com.winterexpansions.snow.SnowUpdater;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;

public final class WinterExpansionsFabric implements ModInitializer {
    /** Each chunk's snow mark, saved with the chunk (NeoForge's twin: a data attachment of the same id). */
    private static final AttachmentType<SnowMark> SNOW_MARK =
            AttachmentRegistry.createPersistent(ResourceLocation.fromNamespaceAndPath(WinterExpansions.MOD_ID, "snow_mark"), SnowMark.CODEC);

    @Override
    public void onInitialize() {
        WinterExpansions.init(FabricLoader.getInstance().getConfigDir(), new ChunkMarks() {
            @Override
            public SnowMark get(LevelChunk chunk) {
                return chunk.getAttached(SNOW_MARK);
            }

            @Override
            public void set(LevelChunk chunk, SnowMark mark) {
                chunk.setAttached(SNOW_MARK, mark); // marks the chunk unsaved
            }
        });
        LakeIceBlock.thin = block("thin_ice", new LakeIceBlock(IceMath.THIN, LakeIceBlock.iceProperties()));
        LakeIceBlock.medium = block("medium_ice", new LakeIceBlock(IceMath.MEDIUM, LakeIceBlock.iceProperties()));
        SlabIceBlock.thin = block("thin_slab_ice", new SlabIceBlock(IceMath.THIN, SlabIceBlock.iceProperties()));
        SlabIceBlock.medium = block("medium_slab_ice", new SlabIceBlock(IceMath.MEDIUM, SlabIceBlock.iceProperties()));
        PayloadTypeRegistry.playS2C().register(SnowSync.TYPE, SnowSync.CODEC);
        ServerTickEvents.END_WORLD_TICK.register(SnowUpdater::tick);
        ServerChunkEvents.CHUNK_LOAD.register(SnowUpdater::onChunkLoad);
        ServerChunkEvents.CHUNK_UNLOAD.register(SnowUpdater::onChunkUnload);
        ServerWorldEvents.UNLOAD.register((server, level) -> SnowUpdater.onLevelUnload(level));
    }

    private static <T extends Block> T block(String name, T block) {
        return Registry.register(BuiltInRegistries.BLOCK, ResourceLocation.fromNamespaceAndPath(WinterExpansions.MOD_ID, name), block);
    }
}
