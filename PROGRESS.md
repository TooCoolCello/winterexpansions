# Progress

What each pass did, newest at the bottom. One line per item, with its D number and the proof (a test name, a sheet's
path). What waits on the user is listed at the end of the pass that raised it, and removed when the user answers.
Read by grep or from the bottom, never whole.

## Phase 1 — Skeleton
- Project made from the Minecraft Mods Template with Heartwrought's Stonecutter + Architectury build; first `compileJava`
  green on NeoForge and Fabric. (D1)
- Snow and ice maths in `:core` with two checks: `PoissonSnowCheck` 7/7, `FreezeOrderCheck` 5/5. (D2)
- Template steps skipped for now: texlint families (no textures: vanilla ice), mcshot (no placed models).

- Vanilla 1.21.1 rate checked by javap: `tickChunk` rolls `nextInt(48) == 0` randomTickSpeed times per chunk, so 1/4096 per
  column per snowing tick at the default 3; `SnowMath.ticksPerLayer(randomTickSpeed)` follows the gamerule. (D3)
- Serene Seasons 10.1.0.9 + GlitchCore 2.1.0.2 from Modrinth Maven (common compiles against the Fabric build);
  `compat/SereneSeasonsCompat` is the only class that touches them; required in both mod metadata files. (D3)

- Eyes & Hands ported to Architectury Loom (NeoForge only): `eyes` source set, `clientEyes` run with its own mod list,
  `verifyNoEyes` on `check`. Proof: `game_launch` ready in `eyes_test`, mod list holds eyesandhands + Serene Seasons +
  winterexpansions, 0 ERROR lines, `command` and `screenshot` answered, `game_stop` clean. (D7)
- gb's busy check matched `fml.modFolders`, which Loom never puts on the command line: now the launch.cfg path. (D7)
