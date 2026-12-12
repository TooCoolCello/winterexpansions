# STATE (2026-12-11)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Item 1 (snow everywhere) done on NeoForge. Next: ice (D4), then compat, then exact LoD snow (D5).

## Build
OK: :neoforge:1.21.1:runGameTestServer (20s, 0 warnings). Full log: .claude/logs/gradle-last.log

## Done this session
- In-order snow layers, user-approved (`core/SnowMath.layers`, D8). Config + generated `CONFIG_REFERENCE.md` (D6).
- Weather log, chunk marks, updater: catch-up on load + timed rotation + section sends (`common/.../snow/`, D9, D10).
- Mixins: vanilla snow off, SS pile melt off, grass lives under snow (`common/.../mixin/`, D10, D11).
- Perf run `gb :neoforge:1.21.1:runServerPerf` (`neoforge/src/perf/`, D12); numbers in `PROGRESS.md`.
- First GameTest `SnowGameTests` (`neoforge/.../SnowGameTests.java`, template `data/winterexpansions/structure/empty.nbt`).
- Proof (dump numbers, screenshot paths): `PROGRESS.md` "Phase 2".

## Next up
1. Ice (D4): start from `core/.../IceMath.java` and D4 in `DECISIONS.md`; the updater pattern is `snow/SnowUpdater.java`.
2. Later, compat: SRM's `WorldTickHandler.tick` replacement, Fabric wiring (`fabric/.../WinterExpansionsFabric.java`).

## Traps & decisions
- JDK: `gradle/gradle-daemon-jvm.properties` pins 21 (shell JAVA_HOME is 17).
- Eyes `game_restart` fails (no JAVA_HOME in its shell): `game_stop`, `gb build`, `game_launch fresh:false`.
- Eyes `game_launch` sets noon + doDaylightCycle off: moves then freezes the SS season. Never `/time set` in seasons runs.
- Season sprint recipe and run-eyes config edits: `docs/DEVELOPMENT.md` (edit configs only with the game stopped).
- Perf run: check `powercfg /getactivescheme` first; Kiwi/SRM threads keep the JVM alive, harness exits 5 s after stop.
- GameTest server with zero tests hangs after "No test functions were given!": keep at least one test.
- Snow cost after D13: ~1.9x vanilla snow in winter, ~1.0x vanilla snow + SS melt in spring (KNOWN_ISSUES, PROGRESS 2b).
- Gate is `gb test` + `gb :neoforge:1.21.1:runGameTestServer`; Fabric's GameTest server fails (GlitchCore, typetools).
- gb cds to `$CLAUDE_PROJECT_DIR`: from a session rooted elsewhere run `CLAUDE_PROJECT_DIR=<repo> bash .claude/bin/gb`.
- `SeasonHooks` (`sereneseasons.season`) only from `compat/SereneSeasonsCompat`.
- Packperf is shared: never launch there or touch its `instance\` while a Minecraft JVM runs.
- Keep Stonecutter's active version `1.21.1` when committing.
- D5 check when it starts: does Voxy bake one cube per block (thin snow as full cubes)? Roxy classes take no mixins.

## Open questions for Carson
(none)
