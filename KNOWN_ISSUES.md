# Known issues and limitations

An honest list of what is missing, approximate or only partly verified. Severity: **(!)** affects play, (·) cosmetic
or minor. Newest section at the top. An entry is removed when it is fixed (the fix goes in `DECISIONS.md` and
`CHANGELOG.md`).

Each entry: the symptom in bold, the D number, what is known (numbers, when it happens), and what was not checked.

## Far LoDs (DECISIONS D5, D16)

- (·) **Far LoD snow can differ from the real chunk** (D16): the client computes this year's snow only (no snow carried over
  from an older year, D9), and uses its own Serene Seasons config for temperatures (not synced; a server with changed season
  temperatures gives other numbers).
- (·) **Far LoDs show no packed paths or dug spots** (D29): they show the snow the weather gives, as a chunk loading
  for the first time would. Paths show once the chunk is within view distance.

## Lake ice (DECISIONS D4, D14)

- (·) **Snow of 2 or more layers on medium ice stops it breaking on a landing** (D14): the fall ends on the snow, not the ice.
- (·) **Ice columns are updated on every rotation pass** (D14): water columns within the freezing depth compute frost each
  pass because the logged ticks change every tick. Measured (D25): about 2 us more per chunk update where 3.5% of
  columns are freezable water (25 vs 23 us), 20 us more per catch-up where 22% are (116 vs 96 us).
- (·) **Mobs may keep an old path over ice that just changed** (D14): ice is written straight into the chunk, so the path
  finder's cached path types are not cleared.
- (·) **Far LoDs show snow and ice where light keeps it away** (D30): far columns are worked out on the client
  from the weather alone, without light.
- (·) **A thawed lit hole stays open after the light goes** (D30): the ice comes back only at the next change of
  stage, as with a broken hole (D14).

## Snow everywhere (DECISIONS D8–D12)

- (·) **Snow Real Magic: plants and fences in a loading chunk get their snow a tick late** (D26): the catch-up cannot
  touch SRM's blocks while the chunk loads, so they are covered on the next server tick, after the chunk was sent.
- (·) **Snow Real Magic: a newer SRM can lose our hook without a word** (D26): the SRM mixins have `require = 0`, so an
  SRM that renames `WorldTickHandler.tick` or `Hooks.randomTick` runs its own snow again beside ours. `runGameTestServerSrm`
  fails on it; run it after every SRM update.
- (·) **Snow Real Magic: far LoDs show covered blocks roughly** (D26): a covered plant shows as plain snow over the
  ground, and a covered fence or slab keeps the snowy look the LoD last saw after it thaws, until the LoD reloads it.
- (·) **Snow kept across a year boundary is never melted by the next year's melt** (D9): a chunk's delta for the new year
  starts from 0, so leftover snow (after a summer that did not melt it, or after an odd season jump) stays until dug. Seen
  only after `/season set` jumps; a normal year melts to 0 by summer.
- (·) **Rare single layers in spring** (D8): after early and mid spring about 1 open column in 1000 still holds one layer
  (4/7651 and 8/7658 in the test world; the maths expects about 5). Late spring and summer melt them. Since D27 they lie in small patches, not single columns.
- (·) **Our snow costs more server time than what it replaces** (D12): in the perf run, 132-167 microseconds per tick
  over 441 chunks against 60-106 for vanilla snow plus Serene Seasons' melt, with bursts up to the 500 microsecond budget.
  After D13 (one temperature lookup per column) it is about 1.9x vanilla snow in winter and about even with vanilla snow
  plus Serene Seasons' melt in spring (same-run ratios; that run's machine was busy). Still open: the cold mask per biome
  and height, and `chunkIntervalTicks` (100; 200 halves the rotation cost, snow then changes every 10 s instead of 5 s).
- (·) **Under-tree thinning and reload stability have no automatic test** (D10): `SnowChecks` (run on both loaders, D24) covers snow landing,
  the canopy layer, dug spots staying dug and spring melt on one chunk; thinner snow under trees and identical columns
  after a reload were checked with a region-file dump and Eyes & Hands screenshots only.
- (·) **Voxy far snow is late and coarse** (D18, D19, D20): it catches up a minute or more after the sync changes, not
  live. Far levels show where snow lies, not its depth. Far levels Voxy built before our snow mark stay until a section
  under them changes (Voxy rebuilds a coarse level only when the level below it changes; a forced rebuild would need its
  private per-level insert). Worldgen snow can differ by a layer from the server's. Natural vanilla ice on shallow water
  follows the lake-ice rules far away (it may show as water in a thaw). A chunk Voxy takes in between our re-read and our
  write loses to the far snow until the next pass.
- (�) **Distant Horizons far snow is slow at DH's default distance** (D21, D22): a full pass covers about 63 M columns and
  takes about 80 s on one background thread (and DH's own pool for the writes), so during snowfall the horizon lags by a
  minute or two and the thread is busy for most of each minute. Measured cost: no FPS lost, about 2.5 cores while a pass
  runs (D23).
  It uses DH internals: a DH update that changes them turns far snow on DH off (one log line). Same lateness and race
  limits as Voxy above.
