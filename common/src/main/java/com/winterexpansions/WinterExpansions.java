package com.winterexpansions;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.winterexpansions.core.SnowConfig;
import com.winterexpansions.snow.ChunkMarks;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Loader-independent entry point: each loader's mod class calls {@link #init} once. */
public final class WinterExpansions {
    public static final String MOD_ID = "winterexpansions";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().setLenient().create();

    private static SnowConfig config = new SnowConfig();
    private static ChunkMarks marks;

    private WinterExpansions() {}

    /**
     * @param configDir the loader's config folder
     * @param chunkMarks where this loader keeps each chunk's snow mark (D3)
     */
    public static void init(Path configDir, ChunkMarks chunkMarks) {
        LOG.info("Winter Expansions loading");
        marks = chunkMarks;
        config = loadConfig(configDir.resolve(MOD_ID + ".json"));
    }

    public static SnowConfig config() {
        return config;
    }

    public static ChunkMarks marks() {
        return marks;
    }

    /** D6: one Gson file, comments allowed. A missing file is written with the defaults; a broken one is reported and the defaults used. */
    static SnowConfig loadConfig(Path file) {
        SnowConfig loaded = null;
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file)) {
                loaded = GSON.fromJson(r, SnowConfig.class);
            } catch (Exception e) {
                LOG.error("Could not read {}; using the defaults", file, e);
                return new SnowConfig();
            }
        }
        if (loaded != null) return loaded.sanitized(); // never rewritten: it may hold the owner's comments
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(new SnowConfig())); // every key, see CONFIG_REFERENCE.md
        } catch (IOException e) {
            LOG.warn("Could not write {}", file, e);
        }
        return new SnowConfig();
    }
}
