# STATE (2026-12-11)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Exact far-LoD snow (D5): the Voxy adapter. Blocked on Carson's A/B about Voxy's coarse levels (below).

## Build
OK: :neoforge:1.21.1:runGameTestServer (19s, 0 warnings). `gb test` OK. 5/5 GameTests.

## Done this session
- Snow on ice (D15), sync + client column maths (`common/.../snow/SnowSync.java`, D16), both pushed.
- LoD test client (D17, `4ef6305`): `neoforge/build.gradle.kts` `lodClientMods`, `tools/lodclient.py`, bridge flag
  `-Deyesandhands.production=true` (`eyesandhands/.../EyesAndHands.java`). How to run: `docs/DEVELOPMENT.md` "Far LoD client".
- Evidence: `neoforge/versions/1.21.1/run-lod/eyes/shots/voxy_mip_evidence.png`.

## Next up
1. On Carson's answer: if B, in the adapter set Voxy `Mapper.StateEntry.opacity` = 15 for snow-layer states (reflection,
   final field; Voxy does the same for leaves); record in DECISIONS (D18) before code.
2. The adapter (NeoForge client, reflection only): new class in `neoforge/src/main/java/com/winterexpansions/neoforge/`;
   design notes in DECISIONS D16/D17; write path `VoxelizedSection` + `WorldVoxilizedSectionMipper.mipSection` +
   `WorldUpdater.insertUpdate`. Cost check (powercfg first). Then Distant Horizons.
3. Later: SRM compat, Fabric wiring incl. ice blocks, ice cost in the perf run (`neoforge/src/perf/`).

## Traps & decisions
- Voxy is all rights reserved: runtime reflection only; jar only in `run-lod/mods` (gitignored). Decompiled copy:
  `%APPDATA%/minecraft-dev-mcp/decompiled-mods/voxy/0.2.16-beta/mojmap`.
- Roxy/FFAPI cannot run in a Loom dev client (D17); use `tools/lodclient.py` via Eyes CLI with `EYES_GAME_DIR`/`EYES_LAUNCH`.
- Voxy picks LoD by screen size: judge far snow at normal FOV, not a narrow `fov`.
- Our updater clears command-placed snow out of season near the player: tp away right after building a test.
- `lodclient.py` uses `shutil.which("bash")`: plain `bash` from Python finds WSL's.
- gb's busy check does not see the LoD client: stop it (`game_stop`) before any gb run.
- JDK: `gradle/gradle-daemon-jvm.properties` pins 21 (shell JAVA_HOME is 17).
- Eyes `game_restart` fails (no JAVA_HOME): `game_stop`, `gb build`, `game_launch fresh:false`.
- Eyes `game_launch` sets noon + doDaylightCycle off (freezes SS season). Never `/time set` in seasons runs.
- Gate is `gb test` + `gb :neoforge:1.21.1:runGameTestServer`; Fabric's GameTest server fails (GlitchCore, typetools).
- Packperf is shared: never launch there or touch its `instance\` while a Minecraft JVM runs (`lodclient.py` only reads its launch log).
- Keep Stonecutter's active version `1.21.1` when committing.

## Open questions for Carson
- Voxy far levels drop thin snow (grass wins the mip). A: leave it (exact up close, patchy grass far). B: make Voxy treat
  snow layers like leaves (opacity 15), so any snow shows white at every distance.
