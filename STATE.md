# STATE (2026-12-12)

<!-- Overwritten by the handoff skill at the end of every session. Under 40 lines: facts and file paths, no history. -->

## Goal now
Snow realism: all picks done (smooth blanket D27, snow line D28, packed paths D29). Waiting on Carson for what's next.

## Build
OK: build (6s, 0 warnings). Gate green: test, NeoForge, Fabric, SRM GameTests. Pushed `4b99ef5`.

## Done this session
- D24 Fabric server half + GameTests on both loaders (`fabric/`); D25 lake ice cost A/B (`neoforge/src/perf/`).
- D26 SRM: our depth in SRM's snowy blocks (`compat/SnowRealMagicCompat`, `mixin/Srm*`), gate `runGameTestServerSrm`.
- D27 smooth blanket (`core/SnowMath.blanketUnit`, lattice 8; +0.2 us/column).
- D28 snow line: `SnowMath.groundCap` (valleyLayers 2 to y 72, maxLayers 8 from y 168), `meltShare` by warmth.
- D29 packed paths: `mixin/SnowTrampleMixin` -> `SnowUpdater.trample`, config `packChance` 0.2. Server only.

## Next up
1. If Carson wants paths on far LoDs: sync packed columns per chunk; start in `snow/SnowSync.java`, `snow/LodColumn.java`.
2. Else Carson picks the next item.

## Traps & decisions
- Gate: `gb test`, `gb :neoforge:1.21.1:runGameTestServer`, `gb :fabric:1.21.1:runGameTestServer`,
  `gb :neoforge:1.21.1:runGameTestServerSrm`, `gb build`.
- SRM overrides `stepOn` on snow layers without super: hook callers (Entity.move), not `Block.stepOn`.
- Smooth blanket = one draw over ~8 blocks: GameTest checks over a small patch must not expect variety (D29 note).
- DECISIONS.md is cp1252 + LF, headings `### Dnn — ...`; KNOWN_ISSUES.md bullets are UTF-8 `·`: edit as bytes.
- `tools/.venv` is missing: use system `python`. JDK 21: `/c/Program Files/Eclipse Adoptium/jdk-21.0.13.10002-hotspot/bin`.
- `.architectury-transformer/` is untracked and not ours: leave it.
- DH 3.4.1 decompiled: `%APPDATA%/minecraft-dev-mcp/decompiled-mods/distanthorizons/3.4.1/`. Voxy: reflection only.
- gb's busy check does not see the LoD client: `game_stop` before any gb run.
- Eyes `game_launch` freezes daylight (and the SS season). Never `/time set` in seasons runs.
- Packperf is shared: never launch there or touch its `instance\` while a Minecraft JVM runs.
- Keep Stonecutter's active version `1.21.1` when committing.

## Open questions for Carson
- Packed paths on far LoDs (needs syncing packed columns), or server-only as now?
- Saved configs keep old `maxLayers` 4: reset to the new default 8 for peaks?
