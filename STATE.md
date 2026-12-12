# STATE (2026-12-11)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Far-LoD snow (D5): Voxy done on NeoForge; next is Distant Horizons.

## Build
OK: :neoforge:1.21.1:runGameTestServer (19s, 0 warnings). `gb test` OK, `gb build` OK. Pushed `f3f8577`.

## Done this session
- Voxy opacity mark for snow (D18) and the Voxy adapter (D19): `common/.../snow/LodColumn.java`,
  `common/.../compat/VoxyCompat.java`, client tick wired in `neoforge/.../WinterExpansionsNeoForge.java`.
- GameTest `clientsyncpredictsnewchunks` checks LodColumn against the server on real and stale columns.
- Fixed two chunk-edge GameTest flakes (`SnowGameTests.java`).
- Evidence: `neoforge/versions/1.21.1/run-lod/eyes/shots/voxy_far_snow.png`. One pass: 428,800 columns, 13.8 s on a
  low-priority thread.

## Next up
1. Distant Horizons adapter: a new `common/.../compat/DistantHorizonsCompat.java` feeding `LodColumn` (DH has a public
   API; check its licence and API in `minecraft-dev` first).
2. Optional Voxy cost cut: most of the 13.7 s goes to empty stacks (`VoxyCompat.Pass.run`, `PASS_MILLIS`).
3. Later: SRM compat, Fabric wiring (sync payload, ice blocks, `VoxyCompat.clientTick`), ice cost in the perf run
   (`neoforge/src/perf/`).

## Traps & decisions
- Voxy is all rights reserved: reflection only; its jar only in `run-lod/mods` (gitignored). Decompiled copy:
  `%APPDATA%/minecraft-dev-mcp/decompiled-mods/voxy/0.2.16-beta/mojmap`.
- LoD rig: Eyes CLI `e` from `$TEMP/eyes.sh` (EYES_GAME_DIR/EYES_LAUNCH, see `docs/DEVELOPMENT.md` "Far LoD client").
  The stored Voxy area of `lod_test` lies north of spawn: camera `tp @s 0 200 0 180 20`.
- Fast snow for a test: `season set early_winter`, `weather rain`, `gamerule randomTickSpeed 1000`. The pass runs at
  world join, then every 5 min.
- gb's busy check does not see the LoD client: `game_stop` before any gb run.
- Voxy picks LoD by screen size: judge at normal FOV.
- Eyes `game_launch` freezes daylight (and SS season). Never `/time set` in seasons runs.
- `tools/.venv` does not exist; for PIL use `~/ClaudeProjects/texlint/.venv/Scripts/python.exe`.
- Gate is `gb test` + `gb :neoforge:1.21.1:runGameTestServer`; Fabric's GameTest server fails (GlitchCore, typetools).
- Packperf is shared: never launch there or touch its `instance\` while a Minecraft JVM runs.
- Keep Stonecutter's active version `1.21.1` when committing.

## Open questions for Carson
- None.
