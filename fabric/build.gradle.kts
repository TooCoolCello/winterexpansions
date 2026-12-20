import java.net.ServerSocket

plugins {
    id("dev.architectury.loom")
    id("architectury-plugin")
}

// Per-version values come from the root-branch node (versions/<mc>/gradle.properties).
val node = rootProject.project(stonecutter.current.project)
fun prop(key: String) = node.property(key).toString()
// 26.x ships unobfuscated (mojmap at runtime): no mappings, no intermediary remap. Set in settings.gradle.kts.
val obfuscated = findProperty("fabric.loom.disableObfuscation") != "true"
val common = project(":common:${stonecutter.current.project}")

// No custom group: every node is named after its MC version, so the default per-branch group keeps their coordinates distinct.
version = "${prop("mod_version")}+${prop("minecraft_version")}"
base.archivesName = "${prop("mod_id")}-fabric"

architectury {
    platformSetupLoomIde()
    fabric()
}

java.toolchain.languageVersion = JavaLanguageVersion.of(prop("java_version"))

// Dev: common's named classes + core on the classpath. Release: common's transformed jar + core inside our jar.
val commonDev = configurations.create("commonDev") { isCanBeConsumed = false }
val bundle = configurations.create("bundle") { isCanBeConsumed = false }
configurations {
    compileClasspath { extendsFrom(commonDev) }
    runtimeClasspath { extendsFrom(commonDev) }
    "developmentFabric" { extendsFrom(commonDev) }
}

// No-remap nodes have no mod* configurations: mods are plain dependencies there.
val modImpl = if (obfuscated) "modImplementation" else "implementation"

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
    modImpl("net.fabricmc:fabric-loader:${prop("fabric_loader_version")}")
    modImpl("net.fabricmc.fabric-api:fabric-api:${prop("fabric_api_version")}")
    // Serene Seasons + GlitchCore: compiled against, and loaded in dev runs; players install them themselves.
    modImpl("maven.modrinth:serene-seasons:${prop("serene_seasons_fabric")}")
    modImpl("maven.modrinth:glitchcore:${prop("glitchcore_fabric")}")
    // GlitchCore's nested jars (META-INF/jars), which dev runs do not load from a remapped mod dependency.
    runtimeOnly("net.jodah:typetools:0.6.3")
    runtimeOnly("com.electronwill.night-config:core:3.6.7")
    runtimeOnly("com.electronwill.night-config:toml:3.6.7")

    commonDev(project(common.path, if (obfuscated) "namedElements" else "runtimeElements")) { isTransitive = false }
    commonDev(project(":core"))
    bundle(project(common.path, "transformProductionFabric")) { isTransitive = false }
    bundle(project(":core"))
}

// ponytail: plain Jar merge instead of the Shadow plugin; nothing to relocate yet. On obfuscated nodes remapJar takes this jar as input; on 26.x it is the release jar.
tasks.jar {
    dependsOn(bundle)
    from(provider { bundle.map { zipTree(it) } }) {
        exclude("META-INF/MANIFEST.MF", "architectury.common.json")
    }
    from(rootProject.file("LICENSE"))
    duplicatesStrategy = DuplicatesStrategy.FAIL
}

tasks.processResources {
    val keys = listOf("mod_id", "mod_name", "mod_version", "mod_license", "minecraft_version", "java_version",
        "fabric_loader_version", "fabric_api_version", "neoforge_version", "serene_seasons_version")
    val props = keys.associateWith { prop(it) }
    inputs.properties(props)
    filesMatching(listOf("fabric.mod.json", "META-INF/neoforge.mods.toml")) { expand(props) }
}

// runGameTestServer: every winterexpansions GameTest, exit code = failed required tests.
loom {
    runs {
        create("gameTestServer") {
            server()
            runDir("run-gametest")
            vmArg("-Dfabric-api.gametest")
        }
    }
}

// Loom only sets a run task's workingDir when it executes, so read the run dir from its run config.
fun runDirOf(task: Task) = file(loom.runs.getByName(task.name.removePrefix("run").replaceFirstChar { it.lowercase() }).runDir)

// Servers: EULA accepted, a free port per run (-Pport=<n> pins it); the GameTest world starts fresh every run.
tasks.withType<JavaExec>().matching { it.name in setOf("runServer", "runGameTestServer") }.configureEach {
    doFirst {
        val workingDir = runDirOf(this)
        workingDir.mkdirs()
        workingDir.resolve("eula.txt").writeText("eula=true\n")
        val port = providers.gradleProperty("port").orNull ?: ServerSocket(0).use { it.localPort }.toString()
        val props = workingDir.resolve("server.properties")
        val kept = if (props.exists()) props.readLines().filterNot { it.startsWith("server-port=") } else emptyList()
        props.writeText((kept + "server-port=$port").joinToString("\n", postfix = "\n"))
        logger.lifecycle("$name: server-port=$port")
        if (name == "runGameTestServer") workingDir.resolve("world").deleteRecursively()
    }
}
