# STATE (2026-12-13)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Faster snow (D35) done; Terrain Slabs support done (D33, D34).

## Build
OK: runGameTestServer (20s, 0 warnings): 10 of 10 on NeoForge and Fabric; `gb test` OK. Pushed `afce1ac`.

## Done this session
- D35 `SnowConfig.rateScale` default 0.1 -> 0.3 (CONFIG_REFERENCE.md regenerated). Old config files keep their value:
  AIFIX client `config/winterexpansions.json` set to 0.3 by hand; the server's file is not (pterodactyl MCP TLS error).
- Mountain "rain sound, no rain": Pretty Rain clamps particles to its `cloudHeight` 191; sound has no clamp. Not ours.
  AIFIX `config/prettyrain-client.toml` `spawnAboveClouds = true` (Cirrus top layer y 320 > Pretty Rain's max 256).
- D33 `ice/SlabIceBlock` (`thin_slab_ice`, `medium_slab_ice`): ice in the cell above a waterlogged bottom slab, drawn
  below its cell (flush with lake ice), `forceSolidOff` + `replaceable`, goes when its slab goes.
- D34 `SlabIceBlock.SNOW` 0..8: snow on rim ice, multipart blockstate with vanilla snow models; moved by
  `SnowUpdater.apply`, kept by `LakeIce.apply`, mirrored in `LodColumn.snow`. `canHoldSnow` is false on open slab water.
- `lightKeepsSnowAndIceAway` resets its spots at tick 10 (another test's winter on a shared chunk made it flaky).
- Eyes & Hands: `neoforge/versions/1.21.1/run-eyes/eyes/shots/slab_ice_snow_rim.png` (snow 0..8 on rim ice).

## Next up
1. Carson: in-game look with Terrain Slabs installed (not in the dev runs). Jump seasons slowly (D31).
2. Maybe option 5 (more winter features): art proposal to Carson first (`docs/ART.md`).

## Traps & decisions
- Gate: `gb test`, `gb :neoforge:1.21.1:runGameTestServer`, `gb :fabric:1.21.1:runGameTestServer`,
  `gb :neoforge:1.21.1:runGameTestServerSrm`, `gb build`.
- Slab ice is not in MOTION_BLOCKING: groundY is its cell, the slab is the surface. Keep `forceSolidOff`.
- Rim snow is not `Blocks.SNOW`: packed paths (D29) and SRM skip it on purpose (`SnowUpdater` srmSpot guard).
- GameTests share chunks and the WeatherLog: a test that waits ticks must reset its own spots first.
- Every snow speedup must be bit-identical: server and LoD clients compute the same layers.
- Anything through the level from SnowUpdater can load chunks: SRM `setChanged` reads 2 blocks out (D32).
- JFR never samples our code on this rig; use `-PperfSplit`. Its numbers are inflated: final numbers without it.
- SRM overrides `stepOn` on snow layers without super: hook callers (Entity.move), not `Block.stepOn`.
- DECISIONS.md is cp1252 + LF, headings `### Dnn — ...`; KNOWN_ISSUES.md bullets `·`: edit as bytes.
- `tools/.venv` is missing: use system `python`. JDK 21: `/c/Program Files/Eclipse Adoptium/jdk-21.0.13.10002-hotspot/bin`.
- `.architectury-transformer/` is untracked and not ours: leave it.
- gb's busy check does not see the LoD client: `game_stop` before any gb run.
- Eyes `game_launch` freezes daylight (and the SS season). Never `/time set` in seasons runs.
- Keep Stonecutter's active version `1.21.1` when committing.

## Open questions for Carson
- Server `config/winterexpansions.json` still says `rateScale` 0.1: set it to 0.3 (pterodactyl MCP failed: TLS cert).
- More saving wanted? `chunkIntervalTicks` 100 -> 200 halves our cost; snow then changes every 10 s, not 5 s.
