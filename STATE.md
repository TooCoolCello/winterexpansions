# STATE (2026-12-12)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Far-LoD snow (D5): Voxy (D20) and Distant Horizons (D21) done. DH full-pass cost waits on Carson (below).

## Build
OK: :neoforge:1.21.1:runGameTestServer (16s, 0 warnings). `gb build` OK. Pushed `0cc3a7b`.

## Done this session
- D21 (`common/.../compat/DistantHorizonsCompat.java`, new `compat/FarPass.java` shared with `VoxyCompat`): DH far
  snow via DH internals, save listener for new sections, stale check on block/biome pairs.
- Rig: `-Plod=dh` (`tools/lodclient.py`, `neoforge/build.gradle.kts`), `LOD=dh bash tools/qa/lodcheck.sh` (passes only
  on sections written). PASS: 63.3 M columns, 16,320 sections in 381 s. Shot:
  `neoforge/versions/1.21.1/run-lod/eyes/shots/dh_far_snow.png`.

## Next up
1. DH pass cost, once Carson picks: start in `DistantHorizonsCompat.Pass` (`section()`, `column()`) and `snow/LodColumn`.
2. Later: Fabric server half (weather log, sync send, snow updates), SRM compat, ice cost in `neoforge/src/perf/`.

## Traps & decisions
- DH id maps read from disk have an empty lookup (`FullDataPointIdMap.deserialize` fills only the list): never trust
  `mergeAndReturnRemappedEntityIds` / `addIfNotPresentAndGetId` to find existing pairs.
- DH 3.4.1 decompiled: `%APPDATA%/minecraft-dev-mcp/decompiled-mods/distanthorizons/3.4.1/`.
- Voxy is all rights reserved: reflection only; jar only in `run-lod/mods` (gitignored). DH is LGPL: compileOnly.
- `lod_test` now holds DH data (113 MB sqlite) and is in early winter with thin snow.
- The LoD client log is `neoforge/versions/1.21.1/run-lod/logs/latest.log`. Grep it with `-a`.
- gb's busy check does not see the LoD client: `game_stop` before any gb run.
- Eyes `game_launch` freezes daylight (and the SS season). Never `/time set` in seasons runs.
- Gate is `gb test` + `gb :neoforge:1.21.1:runGameTestServer`. Fabric's GameTest server fails (GlitchCore, typetools).
- Packperf is shared: never launch there or touch its `instance\` while a Minecraft JVM runs.
- Keep Stonecutter's active version `1.21.1` when committing.

## Open questions for Carson
- DH full pass is 381 s (Voxy 13.5 s); during snowfall one background thread stays busy and the horizon lags minutes.
  A: keep as is. B: cap our pass at a radius (e.g. 128 chunks), beyond it keeps the last pass. C: profile and speed up
  `LodColumn` first, then decide.
