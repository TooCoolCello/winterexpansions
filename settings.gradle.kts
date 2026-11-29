pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://maven.fabricmc.net/")
        maven("https://maven.architectury.dev/")
        maven("https://maven.neoforged.net/releases/")
        maven("https://maven.kikugie.dev/releases")
    }
    plugins {
        id("dev.architectury.loom") version providers.gradleProperty("loom_version").get()
        id("architectury-plugin") version providers.gradleProperty("architectury_plugin_version").get()
    }
}

plugins {
    id("dev.kikugie.stonecutter") version providers.gradleProperty("stonecutter_version").get()
}

rootProject.name = "winterexpansions"

// Plain Java, zero Minecraft (the snow and ice maths): deliberately outside the Stonecutter tree.
include("core")

stonecutter {
    kotlinController = true
    centralScript = "build.gradle.kts"
    create(rootProject) {
        // Root-branch nodes (":1.21.1") have no build script; they only carry versions/<mc>/gradle.properties.
        // A new Minecraft version = one more entry here plus versions/<mc>/gradle.properties (D1).
        versions("1.21.1")
        branch("common")
        branch("fabric")
        branch("neoforge")
    }
}

// Architectury Loom reads `loom.platform` from the node itself (parent lookup is deprecated in Gradle 9).
gradle.beforeProject {
    val branch = parent?.name
    if (branch == "fabric" || branch == "neoforge") extensions.extraProperties["loom.platform"] = branch
    // 26.x is unobfuscated: Loom's no-remap mode (same switch the dev.architectury.loom-no-remap plugin sets).
    if (branch in setOf("common", "fabric", "neoforge") && name.substringBefore('.').toInt() >= 26)
        extensions.extraProperties["fabric.loom.disableObfuscation"] = "true"
}
