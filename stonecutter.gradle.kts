plugins {
    id("dev.kikugie.stonecutter")
    // Loaded once here so every node shares one plugin classloader.
    id("dev.architectury.loom") apply false
    id("architectury-plugin") apply false
}

stonecutter active "1.21.1" /* [SC] DO NOT EDIT */
