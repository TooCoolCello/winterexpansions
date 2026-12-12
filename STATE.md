# STATE (2026-12-12)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Far-LoD snow (D5): Voxy (D20) and Distant Horizons (D21-D23) done. DH radius cap waits on Carson (below).

## Build
OK: `gb test :neoforge:1.21.1:runGameTestServer` (25s, 0 warnings). `gb build` OK. Pushed `d4bd847`.

## Done this session
- D21 (`common/.../compat/DistantHorizonsCompat.java`, new `compat/FarPass.java` shared with `VoxyCompat`): DH far
  snow via DH internals, save listener for new sections, stale check on block/biome pairs.
- Rig: `-Plod=dh` (`tools/lodclient.py`, `neoforge/build.gradle.kts`), `LOD=dh bash tools/qa/lodcheck.sh` (passes only
  on sections written). PASS: 63.3 M columns, 16,320 sections in 381 s. Shot:
  `neoforge/versions/1.21.1/run-lod/eyes/shots/dh_far_snow.png`.
- D22: DH full pass 381 s to 82.6 s (layout stops over the highest solid block; writes overlap reads, 4 queued).
  JFR on the live game: `jcmd <pid> JFR.start settings=profile duration=150s filename=...` (JDK 25 bin).
- Cost, measured in one run (vsync off, superflat): FPS 236 idle, 235 during a pass. Game CPU 1.8 cores idle,
  4.35 during the 31 s winter pass. After the join pass, one "new data" pass re-read all 12,490 sections
  (27.6 s, 0 changed): our own writes fed back through DH's save listener.
- D23: the listener skips one save per section our write has queued (`ours` in `DistantHorizonsCompat`). Rig: join
  pass wrote 7,776 sections, no new-data pass after it.

## Next up
1. If Carson wants it: a radius cap or more speed in `DistantHorizonsCompat.Pass` (left: DH reads, `LodColumn`).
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
- DH pass: 0 FPS cost, about 2.5 cores while it runs, re-read fixed (D23). Good enough, or cap the radius?
