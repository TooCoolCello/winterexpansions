package com.winterexpansions.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** CONFIG_REFERENCE.md is generated from SnowConfig: a stale copy fails the build (and is rewritten, to commit). */
class ConfigReferenceCheck {
    @Test
    void referenceMatchesConfig() throws IOException, IllegalAccessException {
        SnowConfig defaults = new SnowConfig();
        StringBuilder md = new StringBuilder("""
            # Config reference

            Generated from `core/.../SnowConfig.java` by `ConfigReferenceCheck`: do not edit by hand.
            File: `config/winterexpansions.json` (comments allowed). Read when the server starts.

            | Key | Default | What it does |
            |---|---|---|
            """);
        for (Field f : SnowConfig.class.getFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            SnowConfig.Doc doc = f.getAnnotation(SnowConfig.Doc.class);
            assertNotNull(doc, f.getName() + " needs a @Doc line");
            md.append("| `").append(f.getName()).append("` | `").append(f.get(defaults)).append("` | ")
                .append(doc.value()).append(" |\n");
        }
        Path file = Path.of(System.getProperty("winterexpansions.root", "..")).resolve("CONFIG_REFERENCE.md");
        String want = md.toString();
        String have = Files.exists(file) ? Files.readString(file).replace("\r\n", "\n") : "";
        if (!want.equals(have)) {
            Files.writeString(file, want);
            fail("CONFIG_REFERENCE.md was stale; rewritten from SnowConfig. Commit it.");
        }
    }
}
