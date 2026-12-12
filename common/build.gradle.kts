plugins {
    id("dev.architectury.loom")
    id("architectury-plugin")
}

// Per-version values come from the root-branch node (versions/<mc>/gradle.properties).
val node = rootProject.project(stonecutter.current.project)
fun prop(key: String) = node.property(key).toString()
// 26.x ships unobfuscated (mojmap at runtime): no mappings, no intermediary remap. Set in settings.gradle.kts.
val obfuscated = findProperty("fabric.loom.disableObfuscation") != "true"

// No custom group: every node is named after its MC version, so the default per-branch group keeps their coordinates distinct.
version = "${prop("mod_version")}+${prop("minecraft_version")}"
base.archivesName = "${prop("mod_id")}-common"

architectury {
    injectInjectables = false // no @ExpectPlatform: a ServiceLoader seam (platform/Platform) replaces it
    common("fabric", "neoforge")
}

java.toolchain.languageVersion = JavaLanguageVersion.of(prop("java_version"))

repositories {
    // Modrinth Maven: maven.modrinth:<slug>:<version id>. Only that group comes from it.
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven") }
        filter { includeGroup("maven.modrinth") }
    }
}

dependencies {
    minecraft("com.mojang:minecraft:${prop("minecraft_version")}")
    if (obfuscated) "mappings"(loom.officialMojangMappings()) // string: 26.x nodes have no mappings configuration
    implementation(project(":core"))
    // Compile-only, for the Mixin/ASM API used by common mixins (Architectury template practice); never shipped.
    // Common code must not import net.fabricmc.* from it.
    (if (obfuscated) "modCompileOnly" else "compileOnly")("net.fabricmc:fabric-loader:${prop("fabric_loader_version")}")
    // Serene Seasons (required at runtime, D3): its API is the same on both loaders, so common compiles against the
    // Fabric build. Touched only from compat/SereneSeasonsCompat.
    (if (obfuscated) "modCompileOnly" else "compileOnly")("maven.modrinth:serene-seasons:${prop("serene_seasons_fabric")}")
    (if (obfuscated) "modCompileOnly" else "compileOnly")("maven.modrinth:glitchcore:${prop("glitchcore_fabric")}")
    // Serene Seasons' ModConfig extends night-config types (GlitchCore jar-in-jars 3.6.7 on Fabric; NeoForge ships it).
    compileOnly("com.electronwill.night-config:core:3.6.7")
    // Distant Horizons (optional, client, D21): LGPL-3.0, so common compiles against it; touched only from
    // compat/DistantHorizonsCompat, and only its loader-neutral core and API classes (no Minecraft types in what it calls).
    compileOnly("maven.modrinth:distanthorizons:${prop("distant_horizons")}")
    // Snow Real Magic (optional, D26) and Kiwi, its library: the Fabric build, like Serene Seasons (the NeoForge
    // SnowVariant extends a NeoForge interface). Touched only from compat/SnowRealMagicCompat and the @Pseudo Srm* mixins.
    (if (obfuscated) "modCompileOnly" else "compileOnly")("maven.modrinth:snow-real-magic:${prop("snow_real_magic_fabric")}")
    (if (obfuscated) "modCompileOnly" else "compileOnly")("maven.modrinth:kiwi:${prop("kiwi_fabric")}")
}

// The Architectury transformer recomputes stack frames, so it must load core's classes. It uses this configuration when
// it exists (else compileClasspath, where core is a classes directory it does not read): give it compileClasspath plus
// core's jar.
val transformerClasspath: Configuration = configurations.create("architecturyTransformerClasspath") {
    isCanBeConsumed = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
    }
}
dependencies {
    transformerClasspath(project(":core"))
    transformerClasspath(files(configurations.compileClasspath))
}
