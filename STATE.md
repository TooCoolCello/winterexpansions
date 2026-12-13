# STATE (2026-12-12)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Option 4 (known issues) done: D30 light, D31 year carry, D32 perf. Carson does option 1 (in-game look) next.

## Build
OK: build (6s, 0 warnings). Gate green: test, NeoForge, Fabric, SRM GameTests. Pushed `9660fff`.

## Done this session
- D30 lit water stays open, no snow gain at block light >= 10 (`SnowUpdater.lit`).
- D31 last year's leftover snow melts next year (`SnowMath.layers` start, `SnowUpdater.carry`, `WeatherLog.newYear`).
- D32 perf: temps via `BiomeAccessor` invoker (no Biome cache), SS adjustments once per chunk, no draws at cap/0;
  `SnowUpdater.srm` skips spots whose chunks 2 blocks out are unloaded (was a 108 ms sync chunk load).
  Perf run ours 380/351 -> 240/215 us a tick (vanilla 94/85).
- Dev tool `gb :neoforge:1.21.1:runServerPerf -PperfSplit`: split timers + slow-tick stack in run-perf `logs/latest.log`
  (`neoforge/src/perf/.../mixin/SnowUpdaterSplitMixin`, `PerfMixinPlugin`).

## Next up
1. Carson: in-game look (option 1). Jump seasons slowly enough: leftover snow now melts the next spring (D31).
2. Maybe option 5 (more winter features): art proposal to Carson first (`docs/ART.md`).

## Traps & decisions
- Gate: `gb test`, `gb :neoforge:1.21.1:runGameTestServer`, `gb :fabric:1.21.1:runGameTestServer`,
  `gb :neoforge:1.21.1:runGameTestServerSrm`, `gb build`.
- Every snow speedup must be bit-identical: server and LoD clients compute the same layers.
- Anything through the level from SnowUpdater can load chunks: SRM `setChanged` reads 2 blocks out (D32).
- JFR never samples our code on this rig; use `-PperfSplit`. Its numbers are inflated: final numbers without it.
- SRM overrides `stepOn` on snow layers without super: hook callers (Entity.move), not `Block.stepOn`.
- DECISIONS.md is cp1252 + LF, headings `### Dnn — ...`; KNOWN_ISSUES.md bullets `·`: edit as bytes.
- `tools/.venv` is missing: use system `python`. JDK 21: `/c/Program Files/Eclipse Adoptium/jdk-21.0.13.10002-hotspot/bin`.
- `.architectury-transformer/` is untracked and not ours: leave it.
- gb's busy check does not see the LoD client: `game_stop` before any gb run.
- Eyes `game_launch` freezes daylight (and the SS season). Never `/time set` in seasons runs.
- Packperf is shared: never launch there or touch its `instance\` while a Minecraft JVM runs.
- Keep Stonecutter's active version `1.21.1` when committing.

## Open questions for Carson
- More saving wanted? `chunkIntervalTicks` 100 -> 200 halves our cost; snow then changes every 10 s, not 5 s.
