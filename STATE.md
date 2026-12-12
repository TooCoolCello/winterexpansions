# STATE (2026-12-11)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Snow (D8-D13) and lake ice (D14) done on NeoForge. Next: compat, then exact LoD snow (D5).

## Build
OK: :neoforge:1.21.1:runGameTestServer (17s, 0 warnings). `gb test` OK. 4/4 GameTests.

## Done this session
- Lake ice: `common/.../ice/LakeIce.java` (column logic), `ice/LakeIceBlock.java` (thin 2 px, medium 8 px), run from
  `snow/SnowUpdater.java`; iced bits in `SnowMark`; vanilla freeze off + SS ice melt skipped on our columns (mixins), D14.
- Assets `common/src/main/resources/assets/winterexpansions/` (vanilla ice texture), registered in `WinterExpansionsNeoForge`.
- GameTests `lakeicefreezesshallowfirstandthaws`, `thinicebreaksunderamob`; template `structure/pond.nbt` (12x10x3).
- Eyes & Hands render: `neoforge/versions/1.21.1/run-eyes/eyes/shots/ice_stages_low.png`.

## Next up
1. Compat: SRM's `WorldTickHandler.tick` replacement; Fabric wiring incl. ice blocks (`fabric/.../WinterExpansionsFabric.java`).
2. Ice cost in the perf run (`neoforge/src/perf/`); KNOWN_ISSUES "Lake ice".
3. Then D5 (exact LoD snow).

## Traps & decisions
- JDK: `gradle/gradle-daemon-jvm.properties` pins 21 (shell JAVA_HOME is 17).
- Eyes `game_restart` fails (no JAVA_HOME in its shell): `game_stop`, `gb build`, `game_launch fresh:false`.
- Eyes `game_launch` sets noon + doDaylightCycle off: moves then freezes the SS season. Never `/time set` in seasons runs.
- Eyes test world is in a warm season: placed vanilla ice melts (SS); our thin/medium ice is not SS-melted.
- Season sprint recipe and run-eyes config edits: `docs/DEVELOPMENT.md` (edit configs only with the game stopped).
- Perf run: check `powercfg /getactivescheme` first; Kiwi/SRM threads keep the JVM alive, harness exits 5 s after stop.
- GameTest server with zero tests hangs after "No test functions were given!": keep at least one test.
- Gate is `gb test` + `gb :neoforge:1.21.1:runGameTestServer`; Fabric's GameTest server fails (GlitchCore, typetools).
- `LakeIceBlock.thin/medium` are null on Fabric until it registers them.
- gb cds to `$CLAUDE_PROJECT_DIR`: from a session rooted elsewhere run `CLAUDE_PROJECT_DIR=<repo> bash .claude/bin/gb`.
- `SeasonHooks` (`sereneseasons.season`) only from `compat/SereneSeasonsCompat`.
- Packperf is shared: never launch there or touch its `instance\` while a Minecraft JVM runs.
- Keep Stonecutter's active version `1.21.1` when committing.
- D5 check when it starts: does Voxy bake one cube per block (thin snow as full cubes)? Roxy classes take no mixins.

## Open questions for Carson
- Solid lake ice is bare (snow cannot stand on vanilla ice). Keep bare (A) or let snow lie on it (B)?
