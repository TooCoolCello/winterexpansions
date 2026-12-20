import java.net.ServerSocket
import java.util.zip.ZipFile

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
base.archivesName = "${prop("mod_id")}-neoforge"

architectury {
    platformSetupLoomIde()
    neoForge()
}

java.toolchain.languageVersion = JavaLanguageVersion.of(prop("java_version"))

// Dev: common's named classes + core on the classpath. Release: common's transformed jar + core inside our jar.
val commonDev = configurations.create("commonDev") { isCanBeConsumed = false }
val bundle = configurations.create("bundle") { isCanBeConsumed = false }
configurations {
    compileClasspath { extendsFrom(commonDev) }
    runtimeClasspath { extendsFrom(commonDev) }
    "developmentNeoForge" { extendsFrom(commonDev) }
}

repositories {
    maven("https://maven.neoforged.net/releases/")
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven") }
        filter { includeGroup("maven.modrinth") }
    }
}

dependencies {
    minecraft("com.mojang:minecraft:${prop("minecraft_version")}")
    if (obfuscated) "mappings"(loom.officialMojangMappings()) // string: 26.x nodes have no mappings configuration
    "neoForge"("net.neoforged:neoforge:${prop("neoforge_version")}")
    // Serene Seasons + GlitchCore: compiled against, and loaded in dev runs; players install them themselves.
    "modImplementation"("maven.modrinth:serene-seasons:${prop("serene_seasons_neoforge")}")
    "modImplementation"("maven.modrinth:glitchcore:${prop("glitchcore_neoforge")}")

    commonDev(project(common.path, if (obfuscated) "namedElements" else "runtimeElements")) { isTransitive = false }
    commonDev(project(":core"))
    bundle(project(common.path, "transformProductionNeoForge")) { isTransitive = false }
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
            // NeoForge's own gameTestServer template (launch.cfg section) sets neoforge.gameTestServer=true.
            environment("gameTestServer")
            forgeTemplate("gameTestServer")
            runDir("run-gametest")
            property("neoforge.enabledGameTestNamespaces", prop("mod_id"))
        }
    }
}

// ---- Eyes & Hands (dev bridge, eyesandhands/ at the root; NeoForge only) ----------------------------------------------
// Its own source set, compiled against this project's classpath. Loaded by runClientEyes alone: a run's own `mods` list
// replaces Loom's global one, so runClient and runGameTestServer never see it. Never in the jar (verifyNoEyes).
// runClientEyes is started and stopped by eyesandhands/mcp/eyes_mcp.py (game_launch), not by hand.
// -PeyesWorld=<save>: another world than eyes_test; -PeyesForeground: a normal focused window.
val eyes: SourceSet = sourceSets.create("eyes") {
    java.srcDir(rootProject.file("eyesandhands/src/main/java"))
    resources.srcDir(rootProject.file("eyesandhands/src/main/resources"))
    compileClasspath += sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().output + sourceSets.main.get().runtimeClasspath
}
loom {
    runs {
        create("clientEyes") {
            client()
            runDir("run-eyes")
            source(eyes)
            programArgs("--username", "Eyes", "--width", "1920", "--height", "1080")
            property("eyesandhands.enabled", "true")
            property("eyesandhands.world", findProperty("eyesWorld")?.toString() ?: "eyes_test")
            if (!hasProperty("eyesForeground")) property("eyesandhands.background", "true")
            mods.create("main") { sourceSet(sourceSets.main.get()) }
            mods.create("eyesandhands") { sourceSet(eyes) }
        }
    }
}

// ---- LoD client (dev only, D17; NeoForge only) ------------------------------------------------------------------------
// Voxy runs on NeoForge through Roxy, which needs Sodium and Forgified Fabric API, and FFAPI mixes into Minecraft by its
// production lambda names: it cannot run in a Loom dev client. lodClientMods fills run-lod/mods with this mod's jar, the
// Eyes & Hands bridge as a jar, Serene Seasons, GlitchCore and the LoD mods from Modrinth Maven; tools/lodclient.py starts
// a production NeoForge client on that folder. Voxy is all rights reserved: never in the repo, the jar or a dependency.
// -Plod=dh puts Distant Horizons there instead of Voxy (D21): the two LoD mods never load together.
val lodMods = configurations.create("lodMods") { isCanBeConsumed = false; isTransitive = false }
dependencies {
    lodMods("maven.modrinth:serene-seasons:${prop("serene_seasons_neoforge")}")
    lodMods("maven.modrinth:glitchcore:${prop("glitchcore_neoforge")}")
    if (findProperty("lod") == "dh") lodMods("maven.modrinth:distanthorizons:${prop("distant_horizons")}")
    else for (id in listOf("sodium_neoforge", "ffapi_neoforge", "roxy_neoforge", "voxy_fabric")) lodMods("maven.modrinth:${prop(id)}")
}
val eyesJar = tasks.register<Jar>("eyesJar") {
    from(eyes.output)
    archiveBaseName.set("eyesandhands")
    destinationDirectory.set(layout.buildDirectory.dir("lodlibs"))
}
tasks.register<Sync>("lodClientMods") {
    from(lodMods, tasks.jar, eyesJar)
    into(file("run-lod/mods"))
}

// ---- Perf run (dev only, neoforge/src/perf; NeoForge only) ------------------------------------------------------------
// runServerPerf: a dedicated server with no players that times our snow against vanilla precipitation, Serene Seasons'
// melt and Snow Real Magic in one run, driven by neoforge/src/perf/scenario.json. It writes run-perf/perf-results.txt
// and halts itself; nothing reads the keyboard or mouse. SRM and Kiwi go into run-perf/mods only, so no other run
// loads them. The world starts fresh every run. Check the power plan first (docs/DEVELOPMENT.md).
val perf: SourceSet = sourceSets.create("perf") { // Stonecutter already points src/perf at neoforge/src/perf
    compileClasspath += sourceSets.main.get().compileClasspath + sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output + sourceSets.main.get().runtimeClasspath
}
val perfMods = configurations.create("perfMods") { isCanBeConsumed = false; isTransitive = false }
dependencies {
    perfMods("maven.modrinth:snow-real-magic:${prop("snow_real_magic_neoforge")}")
    perfMods("maven.modrinth:kiwi:${prop("kiwi_neoforge")}")
}
loom {
    runs {
        create("serverPerf") {
            server()
            runDir("run-perf")
            source(perf)
            programArgs("--nogui")
            property("winterexpansions.perf.scenario", rootProject.file("neoforge/src/perf/scenario.json").absolutePath)
            // -PperfSplit: also time the calls inside each chunk update (SnowUpdaterSplitMixin; slows what it times)
            if (providers.gradleProperty("perfSplit").isPresent) property("winterexpansions.perf.split", "true")
            mods.create("main") { sourceSet(sourceSets.main.get()) }
            mods.create("winterexpansions_perf") { sourceSet(perf) }
        }
    }
}
val copyPerfMods = tasks.register<Sync>("copyPerfMods") {
    from(perfMods)
    into(file("run-perf/mods"))
}
tasks.matching { it.name == "runServerPerf" }.configureEach { dependsOn(copyPerfMods) }

// runGameTestServerSrm: the GameTests again with Snow Real Magic and Kiwi in run-gametest-srm/mods (D26), so
// srmCoversPlantsAndFences runs its SRM half. countInjections fails the run when an SRM injection point matches
// nothing (the Srm* mixins have require = 0, so a normal game with another SRM version only loses the hook).
loom {
    runs {
        create("gameTestServerSrm") {
            server()
            environment("gameTestServer")
            forgeTemplate("gameTestServer")
            runDir("run-gametest-srm")
            property("neoforge.enabledGameTestNamespaces", prop("mod_id"))
            property("mixin.debug.countInjections", "true")
            property("winterexpansions.test.srm", "true")
        }
    }
}
val copySrmMods = tasks.register<Sync>("copySrmMods") {
    from(perfMods)
    into(file("run-gametest-srm/mods"))
}
tasks.matching { it.name == "runGameTestServerSrm" }.configureEach { dependsOn(copySrmMods) }

// The release jar holds nothing of the dev tools: no class of the dev bridge or the perf run, no mention in the metadata.
val verifyNoEyes = tasks.register("verifyNoEyes") {
    val jarFile = tasks.named<AbstractArchiveTask>("remapJar").flatMap { it.archiveFile }
    inputs.file(jarFile)
    doLast {
        val devOnly = listOf("eyesandhands", "winterexpansions_perf", "winterexpansions/perf")
        ZipFile(jarFile.get().asFile).use { zip ->
            val bad = zip.entries().asSequence().map { it.name }.filter { n -> devOnly.any { it in n.lowercase() } }.toMutableList()
            zip.getEntry("META-INF/neoforge.mods.toml")?.let { e ->
                val toml = zip.getInputStream(e).readBytes().decodeToString()
                devOnly.filter { it in toml }.forEach { bad += "META-INF/neoforge.mods.toml names $it" }
            }
            if (bad.isNotEmpty()) throw GradleException("The release jar must not hold the dev tools: $bad")
        }
    }
}
tasks.named("check") { dependsOn(verifyNoEyes) }

// Loom only sets a run task's workingDir when it executes, so read the run dir from its run config.
fun runDirOf(task: Task) = file(loom.runs.getByName(task.name.removePrefix("run").replaceFirstChar { it.lowercase() }).runDir)

// Servers: EULA accepted (NeoForge checks it even for GameTests), a free port per run (-Pport=<n> pins it);
// the GameTest world starts fresh every run.
tasks.withType<JavaExec>().matching { it.name in setOf("runServer", "runGameTestServer", "runGameTestServerSrm", "runServerPerf") }.configureEach {
    doFirst {
        val workingDir = runDirOf(this)
        workingDir.mkdirs()
        workingDir.resolve("eula.txt").writeText("eula=true\n")
        val port = providers.gradleProperty("port").orNull ?: ServerSocket(0).use { it.localPort }.toString()
        val props = workingDir.resolve("server.properties")
        val kept = if (props.exists()) props.readLines().filterNot { it.startsWith("server-port=") } else emptyList()
        // the perf run's terrain is the same every run (a fixed seed), so runs compare
        val seed = if (name == "runServerPerf") listOf("level-seed=winterexpansions-perf") else emptyList()
        props.writeText((kept.filterNot { it.startsWith("level-seed=") && seed.isNotEmpty() } + seed + "server-port=$port")
            .joinToString("\n", postfix = "\n"))
        logger.lifecycle("$name: server-port=$port")
        if (name.startsWith("runGameTestServer") || name == "runServerPerf") workingDir.resolve("world").deleteRecursively()
    }
}
