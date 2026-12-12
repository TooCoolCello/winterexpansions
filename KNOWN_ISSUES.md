# Known issues and limitations

An honest list of what is missing, approximate or only partly verified. Severity: **(!)** affects play, (·) cosmetic
or minor. Newest section at the top. An entry is removed when it is fixed (the fix goes in `DECISIONS.md` and
`CHANGELOG.md`).

Each entry: the symptom in bold, the D number, what is known (numbers, when it happens), and what was not checked.

## Far LoDs (DECISIONS D5, D16)

- (·) **Far LoD snow can differ from the real chunk** (D16): the client computes this year's snow only (no snow carried over
  from an older year, D9), and uses its own Serene Seasons config for temperatures (not synced; a server with changed season
  temperatures gives other numbers).

## Lake ice (DECISIONS D4, D14)

- (!) **Fabric has no lake ice** (D14): the two ice blocks are registered on NeoForge only.
- (·) **Snow of 2 or more layers on medium ice stops it breaking on a landing** (D14): the fall ends on the snow, not the ice.
- (·) **Ice columns are updated on every rotation pass** (D14): water columns within the freezing depth compute frost each
  pass because the logged ticks change every tick. Not measured in the perf run yet.
- (·) **Mobs may keep an old path over ice that just changed** (D14): ice is written straight into the chunk, so the path
  finder's cached path types are not cleared.
- (·) **Lake ice ignores light** (D14): vanilla only freezes water in block light below 10; ours freezes lit water too.

## Snow everywhere (DECISIONS D8–D12)

- (!) **Fabric does nothing yet** (D10): the Fabric entry point loads the config only; no chunk marks, events or mixins are
  wired. NeoForge is the only loader with snow.
- (!) **Snow Real Magic still runs its own snow** (D3): with SRM installed, both mods add snow. Replacing SRM's tick waits for
  the compat pass. The perf run times both side by side.
- (·) **Snow kept across a year boundary is never melted by the next year's melt** (D9): a chunk's delta for the new year
  starts from 0, so leftover snow (after a summer that did not melt it, or after an odd season jump) stays until dug. Seen
  only after `/season set` jumps; a normal year melts to 0 by summer.
- (·) **Rare single layers in spring** (D8): after early and mid spring about 1 open column in 1000 still holds one layer
  (4/7651 and 8/7658 in the test world; the maths expects about 5). Late spring and summer melt them.
- (·) **Our snow costs more server time than what it replaces** (D12): in the perf run, 132-167 microseconds per tick
  over 441 chunks against 60-106 for vanilla snow plus Serene Seasons' melt, with bursts up to the 500 microsecond budget.
  After D13 (one temperature lookup per column) it is about 1.9x vanilla snow in winter and about even with vanilla snow
  plus Serene Seasons' melt in spring (same-run ratios; that run's machine was busy). Still open: the cold mask per biome
  and height, and `chunkIntervalTicks` (100; 200 halves the rotation cost, snow then changes every 10 s instead of 5 s).
- (·) **Under-tree thinning and reload stability have no automatic test** (D10): `SnowGameTests` covers snow landing,
  the canopy layer, dug spots staying dug and spring melt on one chunk; thinner snow under trees and identical columns
  after a reload were checked with a region-file dump and Eyes & Hands screenshots only.
- (·) **Voxy far snow is late and coarse** (D18, D19, D20): it catches up a minute or more after the sync changes, not
  live. Far levels show where snow lies, not its depth. Far levels Voxy built before our snow mark stay until a section
  under them changes (Voxy rebuilds a coarse level only when the level below it changes; a forced rebuild would need its
  private per-level insert). Worldgen snow can differ by a layer from the server's. Natural vanilla ice on shallow water
  follows the lake-ice rules far away (it may show as water in a thaw). A chunk Voxy takes in between our re-read and our
  write loses to the far snow until the next pass. On Fabric only the client half is wired (blocks, sync, Voxy tick): the
  server side is not, so a Fabric server sends no sync yet.
- (�) **Distant Horizons far snow is slow at DH's default distance** (D21, D22): a full pass covers about 63 M columns and
  takes about 80 s on one background thread (and DH's own pool for the writes), so during snowfall the horizon lags by a
  minute or two and the thread is busy for most of each minute. Measured cost: no FPS lost, about 2.5 cores while a pass
  runs (D23).
  It uses DH internals: a DH update that changes them turns far snow on DH off (one log line). Same lateness and race
  limits as Voxy above.
