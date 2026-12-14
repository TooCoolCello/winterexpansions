# STATE (2026-12-13)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Terrain Slabs support done (D33): water in waterlogged bottom slabs freezes with the lake. Waiting on Carson's A/B.

## Build
OK: build (6s, 0 warnings). Gate green: test, NeoForge, Fabric, SRM GameTests (10 of 10 each). Pushed `77c7cc9`.

## Done this session
- D33 `ice/SlabIceBlock` (`thin_slab_ice`, `medium_slab_ice`): ice in the cell above a waterlogged bottom slab, shape
  and model below its cell (flush with lake ice), `forceSolidOff` + `replaceable`, goes when its slab goes.
- `LakeIce.slabWater`, depth 1 for slab water (0 when snow lies on it), own branch in `LakeIce.apply` (no iced bit).
- `LodColumn` strips and re-adds slab ice. GameTest `slabWaterFreezesAndThaws` (both loaders).
- Eyes & Hands look: `neoforge/versions/1.21.1/run-eyes/eyes/shots/slab_ice_rim.png` (flush, no seam).

## Next up
1. Carson's answer on rim snow (below); B means snow on slab ice: `SnowUpdater.apply` + `canHoldSnow`, `LodColumn.snow`.
2. Carson: in-game look with Terrain Slabs installed (not in the dev runs). Jump seasons slowly (D31).
3. Maybe option 5 (more winter features): art proposal to Carson first (`docs/ART.md`).

## Traps & decisions
- Gate: `gb test`, `gb :neoforge:1.21.1:runGameTestServer`, `gb :fabric:1.21.1:runGameTestServer`,
  `gb :neoforge:1.21.1:runGameTestServerSrm`, `gb build`.
- Slab ice is not in MOTION_BLOCKING: groundY is its cell, the slab is the surface. Keep `forceSolidOff`.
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
- Rim snow: A) the frozen slab rim stays bare ice (now), or B) snow lies on it like on solid lake ice?
- More saving wanted? `chunkIntervalTicks` 100 -> 200 halves our cost; snow then changes every 10 s, not 5 s.
