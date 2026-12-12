package com.winterexpansions.snow;

import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

/** Where a loader stores each chunk's {@link SnowMark}, saved with the chunk (NeoForge: a data attachment). */
public interface ChunkMarks {
    @Nullable
    SnowMark get(LevelChunk chunk);

    void set(LevelChunk chunk, SnowMark mark);
}
