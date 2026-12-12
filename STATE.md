# STATE (2026-12-12)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Far-LoD snow (D5): Voxy done (D20); Distant Horizons waits on Carson's A/B (below).

## Build
OK: :neoforge:1.21.1:runGameTestServer (All 5 required tests passed). `gb build` OK. Pushed `6251f40`.

## Done this session
- D20 (`common/.../compat/VoxyCompat.java`, `snow/SnowSync.java`): passes on sync change or a move, empty stacks
  skipped 16 passes, buffers reused, writes merged with newer Voxy data, sync tagged by dimension, `farSnow` config.
- Fabric client wiring: `fabric/.../WinterExpansionsFabric.java`, new `WinterExpansionsFabricClient.java`.
- `tools/qa/lodcheck.sh`: scripted rig check. PASS: 428,800 columns, 1,675 sections in 2.5 s (was 13.8 s).

## Next up
1. Distant Horizons adapter, once Carson picks A or B: new `common/.../compat/DistantHorizonsCompat.java` feeding
   `snow/LodColumn`. DH 3.4.1 decompiled: `%APPDATA%/minecraft-dev-mcp/decompiled-mods/distanthorizons/3.4.1/mojmap`.
   - A (public API only): `DhApiChunkProcessingEvent.setBlockOverride` at LoD build time; stale until DH rebuilds.
   - B (like Voxy): read `DhApi.Delayed.terrainRepo.getAllTerrainDataAtChunkPos`, write through internal
     `LodDataBuilder.createFromApiChunkData` + `IDhLevel.updateDataSourcesAsync` (reflection).
2. Later: Fabric server half (weather log, sync send, snow updates), SRM compat, ice cost in `neoforge/src/perf/`.

## Traps & decisions
- D5 says DH via "public API". DH's public API cannot rewrite stored LoD data (`overwriteChunkDataAsync` needs a real
  MC chunk). That's why the A/B question is open.
- Voxy is all rights reserved: reflection only; jar only in `run-lod/mods` (gitignored). DH is LGPL-3.0: compiling
  against it is allowed.
- `lodcheck.sh` starts a new snow year: it leaves `lod_test` in snowless early autumn. Snowing on a saturated save
  changes 0 columns, correctly.
- The LoD client log is `neoforge/versions/1.21.1/run-lod/logs/latest.log`. Grep it with `-a`.
- gb's busy check does not see the LoD client: `game_stop` before any gb run.
- Coarse Voxy levels rebuild only from changed level-0 sections. A forced rebuild needs a private method (KNOWN_ISSUES).
- Eyes `game_launch` freezes daylight (and the SS season). Never `/time set` in seasons runs.
- Gate is `gb test` + `gb :neoforge:1.21.1:runGameTestServer`. Fabric's GameTest server fails (GlitchCore, typetools).
- Packperf is shared: never launch there or touch its `instance\` while a Minecraft JVM runs.
- Keep Stonecutter's active version `1.21.1` when committing.

## Open questions for Carson
- DH: A (public build-time hook, stale until rebuild) or B (Voxy-style live rewrite via DH internals)?
