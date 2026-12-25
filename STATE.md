# STATE (2026-12-24)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Release prep for 0.1.0: README, metadata, LICENSE and icon are in; the Modrinth page needs Carson's yes.

## Build
OK: :neoforge:1.21.1:runGameTestServerSrm (18s, 0 warnings). `gb test` and both loaders' GameTests green too (10 of 10 each).

## Done this session
- Sable world freeze fixed: snow written while a chunk loads, or beside a chunk that is not loaded, no longer reaches
  Sable's physics hook (`mixin/SableBlockChangeMixin`, `snow/SnowUpdater.atLoadEdge`, D36). Checked by scripted winter
  flights in Carson's pack, which hung before. The same source is in the jar installed there.

## Next up
1. Modrinth page and 0.1.0 upload: only with Carson's yes (README.md is the description source; rebuild the jar first).
2. Carson: play test in AIFIX, Terrain Slabs in-game look.

## Traps & decisions
- Gate: `gb test`, `gb :neoforge:1.21.1:runGameTestServer`, `gb :fabric:1.21.1:runGameTestServer`,
  `gb :neoforge:1.21.1:runGameTestServerSrm`, `gb build`.
- No GameTest covers D36 (Sable is not on the test class path): after a change to `SnowUpdater.set` or a Sable update,
  fly over new terrain in winter with Sable installed.
- Uncommitted in the work tree, Carson's own: `tools/icon/icon.py` (ice stages icon) and `assets_in/`. Leave them.
- The GitHub repo is public now: no private notes in commits, docs or STATE.md.
- Test code (fabric-gametest entrypoint, `common/gametest`) ships in the jar: harmless, common practice; strip only if asked.
- Slab ice (D33) works on any waterlogged bottom slab; no Terrain Slabs mod id is checked (id unverified).
- Every snow speedup must be bit-identical: server and LoD clients compute the same layers.
- Anything through the level from SnowUpdater can load chunks, other mods' block change hooks too (D32, D36).
- DECISIONS.md is cp1252 + LF, headings `### Dnn — ...`; KNOWN_ISSUES.md bullets `·` (UTF-8): edit as bytes.
- `tools/.venv` is missing: use system `python`, or pixelgen's venv for PIL.
- `.architectury-transformer/` is untracked and not ours: leave it.
- gb's busy check does not see the LoD client: `game_stop` before any gb run.
- Keep Stonecutter's active version `1.21.1` when committing.

## Open questions for Carson
- The icon in the jar is the snow-capped ice block: keep it, or use the ice stages row from the uncommitted `icon.py`?
