# STATE (2026-11-29)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Item 1 (snow everywhere) on NeoForge, then ice (D4), then compat, then exact LoD snow (D5).

## Build
OK: build (7s, 0 warnings). Full log: .claude/logs/gradle-last.log

## Done this session
- Repo from the Minecraft Mods Template; Heartwrought's Stonecutter + Architectury build, one node `1.21.1` (D1).
- `core/`: `SnowMath`, `IceMath` + `PoissonSnowCheck` (7) and `FreezeOrderCheck` (5), all green (D2).
- Plan written as D3-D6 in `DECISIONS.md`.

## Next up
1. Verify vanilla 1.21.1 `ServerLevel.tickChunk` / `tickPrecipitation` (rate 1/16 per chunk, snow and freeze parts) with `minecraft-dev`.
2. Add Serene Seasons + GlitchCore as compile/dev-runtime deps (Modrinth Maven); compat class `compat/SereneSeasonsCompat`.
3. Weather log (SavedData per dimension), chunk mark (NeoForge attachment), config (Gson), snow updater + catch-up on load.
4. Dev-only perf test mod (file-driven, no input) that times ours against vanilla + Serene Seasons melt + SRM in one run.

## Traps & decisions
- gb cds to `$CLAUDE_PROJECT_DIR`: from a session rooted elsewhere run `CLAUDE_PROJECT_DIR=<repo> bash .claude/bin/gb`.
- `SeasonHooks` is in Serene Seasons' internal package `sereneseasons.season`: touch it only from the compat class.
- Packperf is shared with a perf session: never launch there or touch its `instance\` while a Minecraft JVM runs.
- Keep Stonecutter's active version `1.21.1` when committing.

## Open questions for Carson
- Eyes & Hands: port its ModDevGradle wiring to Architectury Loom now, or test item 1 with a file-driven test mod first?
