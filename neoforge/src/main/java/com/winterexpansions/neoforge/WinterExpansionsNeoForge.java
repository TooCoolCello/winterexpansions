package com.winterexpansions.neoforge;

import com.winterexpansions.WinterExpansions;
import com.winterexpansions.compat.DistantHorizonsCompat;
import com.winterexpansions.compat.VoxyCompat;
import com.winterexpansions.core.IceMath;
import com.winterexpansions.ice.LakeIceBlock;
import com.winterexpansions.ice.SlabIceBlock;
import com.winterexpansions.snow.ChunkMarks;
import com.winterexpansions.snow.SnowMark;
import com.winterexpansions.snow.SnowSync;
import com.winterexpansions.snow.SnowUpdater;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

@Mod(WinterExpansions.MOD_ID)
public final class WinterExpansionsNeoForge {
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
        DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, WinterExpansions.MOD_ID);
    /** Each chunk's snow mark (D3), saved with the chunk. The default is never used: absent means "not marked yet". */
    private static final Supplier<AttachmentType<SnowMark>> SNOW_MARK = ATTACHMENTS.register("snow_mark",
        () -> AttachmentType.builder(() -> new SnowMark(0, SnowMark.EMPTY)).serialize(SnowMark.CODEC).build());
    /** The lake ice stages under vanilla ice (D4). No items: only the ice updater places them. */
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(WinterExpansions.MOD_ID);

    static {
        BLOCKS.register("thin_ice", () -> LakeIceBlock.thin = new LakeIceBlock(IceMath.THIN, LakeIceBlock.iceProperties()));
        BLOCKS.register("medium_ice", () -> LakeIceBlock.medium = new LakeIceBlock(IceMath.MEDIUM, LakeIceBlock.iceProperties()));
        BLOCKS.register("thin_slab_ice", () -> SlabIceBlock.thin = new SlabIceBlock(IceMath.THIN, SlabIceBlock.iceProperties()));
        BLOCKS.register("medium_slab_ice", () -> SlabIceBlock.medium = new SlabIceBlock(IceMath.MEDIUM, SlabIceBlock.iceProperties()));
    }

    public WinterExpansionsNeoForge(IEventBus modBus) {
        ATTACHMENTS.register(modBus);
        BLOCKS.register(modBus);
        modBus.addListener((RegisterPayloadHandlersEvent e) -> // D16: the client keeps the last sync for its far LoDs
            e.registrar("1").playToClient(SnowSync.TYPE, SnowSync.CODEC, (sync, context) -> SnowSync.client = sync));
        WinterExpansions.init(FMLPaths.CONFIGDIR.get(), new ChunkMarks() {
            @Override
            public SnowMark get(LevelChunk chunk) {
                return chunk.getExistingDataOrNull(SNOW_MARK);
            }

            @Override
            public void set(LevelChunk chunk, SnowMark mark) {
                chunk.setData(SNOW_MARK, mark);
            }
        });
        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post e) -> {
            if (e.getLevel() instanceof ServerLevel level) SnowUpdater.tick(level);
        });
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Load e) -> {
            if (e.getLevel() instanceof ServerLevel level && e.getChunk() instanceof LevelChunk chunk) SnowUpdater.onChunkLoad(level, chunk);
        });
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerLevel level && e.getChunk() instanceof LevelChunk chunk) SnowUpdater.onChunkUnload(level, chunk);
        });
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerLevel level) SnowUpdater.onLevelUnload(level);
        });
        if (FMLEnvironment.dist.isClient()) // D19: far snow in Voxy, when it is here
            NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
                VoxyCompat.clientTick();
                DistantHorizonsCompat.clientTick(); // D21
            });
    }
}
