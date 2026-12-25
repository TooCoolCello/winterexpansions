# Decisions

Each entry: the decision, then why. Newest decisions are appended at the end; an entry is never rewritten. A later
decision that changes an earlier one says so ("replaces D12") and the old entry stays.

How to write one:

- Heading `### Dn â€” <the decision in one line>`. The next number is the last heading + 1.
- Body: what was chosen, what was tried and dropped, why, and the files or classes it lives in. Numbers measured in
  this session, with how they were measured. Under 15 lines where possible.
- A plan that is not built yet is marked `(PLAN ONLY)` in the heading and ends with what waits on the user.
- A decision the user made is marked `(the user, YYYY-MM-DD)`.
- This file gets large. Read it by grep (`### D41`), never whole.

### D1 â€” Toolchain: Stonecutter 0.9.8 + Architectury Loom 1.17, NeoForge 21.1.263 + Fabric, Minecraft 1.21.1, Java 21, Gradle 9.8.2 (the user, 2026-11-29)
The user wants every Minecraft version and every LoD mod in the end, so the build is multi-version from day one: Stonecutter
nodes per Minecraft version (only `1.21.1` now; a new version = one `versions(...)` entry plus `versions/<mc>/gradle.properties`),
Architectury Loom with `common` / `fabric` / `neoforge` branches. The build scripts are Heartwrought's (its Phase 1.5 had them green
on 1.21.1 and 26.3), cut to one node: no access widener, no resource overlay, no smoke client yet. No Architectury API runtime
library: a ServiceLoader seam replaces `@ExpectPlatform` when the first loader-specific call comes. NeoForge 21.1.263 = ForeverCraft's
build. Official Mojang mappings. Every loader or Minecraft API is checked against the decompiled sources (`minecraft-dev`), not memory.

### D2 â€” Pure-Java maths core (`:core`, outside the Stonecutter tree)
`com.winterexpansions.core` has no Minecraft imports: `SnowMath` (column hash, inverse Poisson, drift noise) and `IceMath` (frost
depth, ice stage). The server, every client and every LoD adapter call the same code on the same inputs, which is what makes far
LoDs exact (D5). Checks: `core/src/test/.../PoissonSnowCheck` (deterministic, monotonic buildup and melt, mean = vanilla's
1/4096 rate, cap, a new pattern each year, smooth drift noise) and `FreezeOrderCheck` (shore first, middle thaws first, past the
cap never freezes, stages nest one step at a time). Run with `gb :core:test`.

### D3 â€” Snow: closed-form depth per column, applied as a delta (PLAN, building)
Per dimension the server logs rain ticks and elapsed ticks per sub-season of the current "snow year" (starts at EARLY_AUTUMN, so a
year holds one accumulation and its melt). Per column: lambdaSnow = rain ticks in sub-seasons where Serene Seasons' temperature
(`SeasonHooks.getBiomeTemperatureInSeason`, altitude included) is below 0.15, / 4096 x `rateScale` x drift noise x (`underTreeFactor`
when MOTION_BLOCKING is above MOTION_BLOCKING_NO_LEAVES); lambdaMelt from the warm sub-seasons at Serene Seasons' own
`melt_percent` x `melt_rolls` / 256 per tick x `meltScale`. Layers = `SnowMath.layers`. Each chunk stores the (year, log position)
it was last brought to; an update ADDS or REMOVES only the difference since then, so dug paths stay dug and a year rollover never
deletes snow that survived summer. Catch-up runs on chunk load, written into the sections before the chunk is sent; loaded chunks
update in rotation under a per-tick time budget. Replaces (each a toggle): vanilla `tickPrecipitation` snow and freezing (cauldron
filling stays), Serene Seasons `RandomUpdateHandler.meltInChunk`, SRM `WorldTickHandler.tick`. Serene Seasons is required (the user).
Defaults (the user left them to me): `rateScale` 0.1 and `maxLayers` 4, so snow builds over the whole winter instead of capping in
the first rainy day (at vanilla's rate one rainy sub-season gives lambda 10-40).

### D4 â€” Lake ice from one frost depth per column (PLAN)
Water depth = surface minus OCEAN_FLOOR. Frost depth D rises with cold time and falls with warm time (`IceMath.frostDepth`), capped
at `deepCap`; stage from how far the water is below D (`IceMath.stage`): thin sheet (2 px, waterlogged, y 14-16, holds 1 snow layer,
breaks when stood on), medium (waterlogged top slab, vanilla break cracks via destroyBlockProgress, breaks on a jump landing),
vanilla ice. All vanilla ice texture, no new art (the user). A 256-bit per-chunk set marks columns we froze: player and worldgen ice
are never staged or thawed. Boats break thin ice (Boat tick mixin); mobs path around it (one common WalkNodeEvaluator mixin).

### D5 â€” Far LoDs show the exact snow (PLAN ONLY; being built: D16) (the user, 2026-11-29: exact, not a tint)
Because depth is a pure function (D2, D3), a client can compute any column's snow without the chunk. Needed: (1) a small
server-to-client sync of the salt (a one-way hash of the seed, never the seed), the weather log and the numbers the maths uses;
(2) one adapter per LoD mod, inside this mod as an optional compat class, that rewrites the surface of its stored LoD data in the
background (snow layer voxels on the top surface, ice stages on water) through that mod's own update path, so its coarser levels and
meshes rebuild; (3) a pass after each sub-season change and every few minutes of snowfall, time-sliced on a worker thread. LoD data
holds the surface, leaves, water and biome per column, so under-tree snow, drifts and ice order come out the same as on the server.
Not live, close: the user agreed. First Voxy (Roxy on NeoForge: Roxy-loaded classes can't take mixins, so wrap call sites or reflect),
then Distant Horizons (public API). Waits on: a read of Voxy's storage and update API and its licence before any code.

### D6 â€” Config: one Gson file, no config library
`config/winterexpansions.json`, comments allowed (lenient Gson). Works the same on both loaders and needs no Forge Config API Port on
Fabric. `CONFIG_REFERENCE.md` will be generated by a test from the config class.

### D7 â€” Eyes & Hands on Architectury Loom (the user, 2026-11-29: port it now)
The casino's bridge copied to `eyesandhands/` unchanged (it is NeoForge code, so NeoForge only). Instead of MDG's `loadedMods`, an
`eyes` source set in `:neoforge` and a `clientEyes` run whose own Loom `mods` list (main + eyesandhands) replaces the global one, so
no other run loads it. `verifyNoEyes` reads `remapJar`. Loom puts no `fml.modFolders` on the command line, so gb and `EYES_BUSY`
match `winterexpansions/.gradle/loom-cache` (every run's launch.cfg path) instead. Not wired: the multiplayer server run and the
bridge's own unit tests (they live in the casino repo). Fabric gets none until a Fabric-side look is needed.

### D8 â€” Snow layers walk the sub-seasons in order (the user, 2026-12-11: replaces D3's formula)
D3 summed all snow and all melt of a year and subtracted once, so the early-autumn melt cancelled the winter snow that fell after
it. `SnowMath.layers` now adds each sub-season's snow (capped) and takes its melt (floored at 0) in snow-year order, with its own
hash streams per sub-season (snow 16+2i, melt 17+2i), so melt can never run ahead of snow. Checks: `meltNeverRunsAheadOfSnow`,
`snowAfterAMeltBuildsAgain`. The rest of D3 stands.

### D9 â€” Weather log, chunk marks and the year rollover
`WeatherLog` (SavedData `winterexpansions_weather`, per dimension) adds, every tick, `rateScale / ticksPerLayer` to the current
sub-season's snow total while it rains and `meltScale x meltChance/100 x meltRolls/256` to its melt total; finished years are kept
by number. Each chunk carries a `SnowMark` (year + the totals it was brought to; a NeoForge attachment, codec-saved). A new year
starts only when the snow-year index goes from 6..11 back to 0..5: `/time set`, and Eyes & Hands' launch, move the Serene Seasons
clock, and a jump to early autumn must not start a year. A chunk with no mark starts from the current year's start, so new chunks
match their neighbours. Snow kept across a year boundary is never melted by the next year's melt (KNOWN_ISSUES).

### D10 â€” The snow updater: catch-up on load, a timed rotation, its own sends
`SnowUpdater` brings a chunk from its mark to the log in two places: on `ChunkEvent.Load` (written into the sections before the
chunk is sent; reads only the chunk, since reading the level there can deadlock chunk loading) and in a rotation of loaded chunks,
oldest first, each at most every `chunkIntervalTicks`, under `tickBudgetMicros` per tick. Stale queue entries are dropped; a chunk
`getChunkNow` cannot see for now (below FULL, still in memory) stays queued until its Unload event, since it may come back
without a new Load. Changes in live chunks go out as `ClientboundSectionBlocksUpdatePacket` to every player watching it:
`ChunkHolder.blockChanged` only sends changes in ticking chunks, which left a green ring at the edge of view distance. Snowfall
never grows a pile past `max(its height now, the cap)`, so cold biomes do not stack to 8 layers over the years. Ground is
`MOTION_BLOCKING_NO_LEAVES`; under leaves it gets `underTreeFactor`, and the canopy top holds at most `canopyMaxLayers`.
Serene Seasons' temperature is asked only for sub-seasons with snow or melt logged in the range (exact: the others add 0);
this halved the catch-up cost in the perf run (D12).

### D11 â€” Grass survives under snow
Vanilla `SpreadingSnowyDirtBlock.canBeGrass` turns grass to dirt under more than one snow layer, which left bare dirt every spring.
`GrassUnderSnowMixin` keeps grass alive under any snow pile below 8 layers. Proof: grass stayed green after a 4-layer winter melted.

### D12 â€” The perf run: a playerless dev server, every system called at its real rate
`runServerPerf` (the `perf` source set of `:neoforge`, dev only) starts a fresh fixed-seed world, force-loads a square, and reads
`neoforge/src/perf/scenario.json`. With no player near, the game runs neither vanilla precipitation nor Serene Seasons' melt, so
the harness calls each once per tick over every chunk at its real rate (vanilla: randomTickSpeed rolls of 1 in 48; Serene
Seasons: `meltInChunk` x rolls) and times it; Snow Real Magic is timed through the same `tickPrecipitation` (its wrapper on) and
vanilla with SRM's `forceVanillaIceSnowLogic` on and our snow switch off. The three run in a rotating order inside each tick, so
A and B share the same ticks. Ours runs as in play and is timed by a perf-only mixin on `SnowUpdater.tick` and `onChunkLoad`;
per season a fresh far square is loaded to time the catch-up. SRM and Kiwi go only into `run-perf/mods`. Results:
`run-perf/perf-results.txt`; the server halts itself. `verifyNoEyes` now also fails on any perf class or mod id in the jar.
Limit: the systems share one world, so each sees the others' snow; fine for timing, not for comparing looks.

### D13 â€” One temperature lookup per column, Serene Seasons' formula mirrored
A JFR profile of the perf run (1 ms sampling, 171 samples in `SnowUpdater.update`) put 56% of the updater in temperature
lookups: up to 12 Serene Seasons calls per column, each one a vanilla `Biome.getTemperature` whose per-thread cache churns
on our unique positions, plus SS's tag and dimension checks. `getNoiseBiome` took 18% and `Totals.sameAs` 13% (compared per
column and year); the snow maths itself about 5%. Now `SereneSeasonsCompat.cold` reads the vanilla temperature once (through
the `BiomeAccessor` invoker: private in vanilla, public only on NeoForge) and adds each sub-season's `biomeTempAdjustment`
the way `SeasonHooks.getBiomeTemperatureInSeason` (10.1.0.9) does; the GameTest `coldmatchessereneseasons` checks it against
SS's own answer for every biome, every sub-season and three heights, so a formula change on SS's side fails the gate. The
years that moved are decided once per update, and columns in one 4x4x4 biome cell share the biome lookup.
Not done: caching the cold mask per biome and height (vanilla's temperature has no x/z term at y 80 and below unless the biome
is frozen), which would mirror more vanilla internals for the rest of the temperature cost.

### D14 â€” Lake ice built (D4 as real code met it)
Per column, in the same pass as the snow (`SnowUpdater`, catch-up and rotation): water depth, frost depth for the chunk's
mark and for now (`LakeIce.frost`: last year's frost carried into this year, then `IceMath.frostDepth` over the 12
sub-seasons' logged ticks), stage for each, and only the difference is written (`LakeIce.apply`), like snow (D10).
- Depth: open water and thin ice read surface minus OCEAN_FLOOR (thin ice is not solid, so the heightmap goes through it);
  under medium and vanilla ice, which block OCEAN_FLOOR, the column is counted down through water sources. Columns deeper
  than `iceDeepCap + iceEdgeJitter` are skipped without a temperature lookup.
- A fresh chunk (no mark, or a mark from a later year) takes its old stage as none, so frost carried over from last year
  never counts as ice that was already there.
- Ours: a column whose bit is set (vanilla ICE we placed), or any thin or medium ice block (they have no item and drop
  nothing). Player and worldgen ice is never touched; open water only freezes forward (to > from).
- Thin and medium ice: one block each (`LakeIceBlock`, stage 2 or 8 px tall at the top of the block), the vanilla ice
  texture, translucent, always holding a water source (`getFluidState`), so water renders under them and a broken block
  leaves water. Thin ice holds 1 snow layer, medium the normal cap; vanilla ice none (changed by D15).
- Breaking, without the two D4 mixins: a living entity stepping on thin ice breaks it; medium ice shows vanilla break cracks
  while stood on (`destroyBlockProgress`, cleared by a scheduled tick) and breaks on a landing over 1.1 blocks of fall. Boats:
  thin ice has no collision for a boat (`EntityCollisionContext`) and breaks in `entityInside`, instead of a Boat tick mixin.
  Pathing: medium ice reports not pathfindable for LAND, which `WalkNodeEvaluator` reads before the fluid, so it is walkable
  ground; thin ice stays WATER to the path finder (mobs that avoid water avoid it; one that walks in breaks it), instead of a
  WalkNodeEvaluator mixin.
- Vanilla freezing is off (`replaceVanillaFreeze`, a wrap on `Biome.shouldFreeze` in `tickPrecipitation`). Serene Seasons'
  ice melt skips columns with our bit (a wrap on `IceBlock.melt` in `meltInChunk`) and still melts player and worldgen ice.
  Vanilla's freezing needs block light below 10; ours reads no light (chunks load without it).
- Proof: GameTests `lakeicefreezesshallowfirstandthaws` (a 1-7 deep row: stages match `LakeIce.stage`, 1 deep solid, 7 deep
  open, bits set, placed ice kept; spring thaws all to water) and `thinicebreaksunderamob`; Eyes & Hands render of the three
  stages over water.

### D15 â€” Snow lies on ice (the user, 2026-12-11: B, frozen lakes stay white)
Vanilla lists ice in `snow_layer_cannot_survive_on`, so solid lake ice was a bare patch in the snow. `SnowOnIceMixin` wraps
only the first tag check in `SnowLayerBlock.canSurvive` to let `Blocks.ICE` through, on both sides (the client keeps what the
server keeps); packed ice, blue ice and barriers keep vanilla's rule. It applies to every ice block, player ice included: a
rule the client must reach without the server's iced bits. `SnowUpdater.canHoldSnow` mirrors it. When lake ice thaws to water,
`LakeIce.apply` removes the snow above it; at the medium stage it keeps the normal cap. Proof: `lakeicefreezesshallowfirstandthaws`
now checks the cap on solid lake ice and placed ice, `canSurvive` true on ice, and no snow left once the ice thawed.

### D16 â€” LoD snow, part 1: the sync and the client's column maths (D5 as real code met it)
D5 part (1). `SnowSync` is a play-to-client payload (`winterexpansions:snow_sync`, protocol "1"): the salt, the snow year, this
year's totals, last year's totals (only for the frost start of the ice) and the server's config as JSON. The server sends it to
each player the tick they arrive in a dimension with seasons (join, respawn, dimension change) and to everyone once a minute
(about 1 KB). The client keeps the last one. Its methods `ice`, `groundCap`, `ground` and `canopy` give, per column, what the
server gives a chunk that loads now for the first time, through the same `SnowUpdater.layers`, `drift`, `cold` and
`LakeIce.stage`/`frost` the server runs. So a far LoD shows this year's snow only: a real chunk may also hold snow carried
over from an older year (D9, KNOWN_ISSUES), close enough per D5. Temperatures come from the client's own Serene Seasons.
What reading LSS and Voxy found (before any adapter code): Lod Server Support resends a chunk to clients only when its region
file changed, and serves cached frames otherwise, so the seasonal snow in unloaded chunks cannot travel through it; the
client-side plan of D5 holds. Voxy (all rights reserved) is used only through its public classes, looked up at run time, never
compiled against, copied or shipped: its write path (`VoxelizedSection`, `WorldVoxilizedSectionMipper.mipSection`,
`WorldUpdater.insertUpdate`) rebuilds the coarser levels, as D5 needs. Proof: GameTest `clientsyncpredictsnewchunks` sends the
payload through its codec and checks the client's numbers against the server's blocks on 36 columns (open ground, under
leaves, the leaves, ponds 1 to 4 deep) under moderate snow, at least 3 different layer counts.

### D17 â€” A production NeoForge client for the far LoD checks (dev only)
Voxy runs on NeoForge through Roxy, which needs Sodium and Forgified Fabric API. FFAPI mixes into Minecraft by its
production lambda names and local variables, so it cannot run in a Loom dev client (tried: missing `lambda$static$0`, then
with `-Dmixin.env.ignoreRequired=true` a `VerifyError` in `ModelBakery`). So the LoD checks use a production client:
`gb :neoforge:1.21.1:lodClientMods` fills `neoforge/versions/1.21.1/run-lod/mods` (gitignored) with this mod's jar, the
Eyes & Hands bridge as a jar, Serene Seasons, GlitchCore and Sodium, FFAPI, Roxy and Voxy from Modrinth Maven (ids in
`versions/1.21.1/gradle.properties`, a configuration of their own, never a dependency of the mod). `tools/lodclient.py`
starts NeoForge 21.1.263 from ATLauncher's libraries with the arguments of a real ATLauncher launch (the packperf rig's copy,
read only; the shared packperf instance is never touched), its own game dir, 6 GB, an offline player and the Eyes & Hands
properties; Eyes & Hands starts it through `EYES_LAUNCH`. The bridge refuses a production game unless the JVM also has
`-Deyesandhands.production=true`; the release jar still cannot name it (`verifyNoEyes`).
What the rig showed at once (before any adapter code): Voxy builds its coarser levels by keeping, of each 2x2x2, the voxel
with the highest light-block value (ties to the top). Snow layers 1 to 7 block no light (0), grass blocks 15, so where thin
snow shares a coarse voxel with the ground under it, the ground wins: from about 1 km a flat field of 1 to 7 layers shows
grass where the snow sits at an odd height, and farther out at every height. 8 layers and snow blocks stay. Voxy gives leaves
15 for the same reason. Brought to the user before changing D5 (screenshots: run-lod, `voxy_mip_evidence.png`).

### D18 â€” Voxy keeps thin snow in its far levels (the user, 2026-12-11: B; amends D5)
Answer to D17's finding. On each Voxy world it meets, the client marks snow layers 1 to 7 as blocking all light (15) in
Voxy's own block table (`Mapper.StateEntry.opacity`, set by reflection; Voxy does the same for leaves), after registering
all 8 snow states so none is added later unmarked. Voxy reads that value only to build its coarser levels, so a far voxel
holding any snow shows snow (ties go to the top, so snow on grass or leaves wins), at every distance. D5 changes for far
levels: they show where snow lies, white, not its exact depth (a level-4 voxel is 16 blocks wide anyway); level 0 stays
exact. It also fixes Voxy's own ingest of loaded chunks. Coarse levels built before the mark stay until their area changes.

### D19 â€” LoD snow, part 2: the Voxy adapter (D5, D16, D18)
`snow/LodColumn` turns one far column (block states, bottom up) into what the server would give that chunk if it loaded
now: it strips the snow above the ground, this mod's ice stages and vanilla ice on water shallow enough to be lake ice,
then puts them back from the sync with the server's own rules (heightmap predicates, `SnowUpdater.canHoldSnow`, snowy
grass). Block states in and out, so every LoD mod gets a thin adapter. The GameTest `clientsyncpredictsnewchunks` runs it
on the server's columns and on stale copies (8 layers, medium ice, snowy grass) and wants the server's states back.

`compat/VoxyCompat` (client, reflection only: Voxy is all rights reserved and is never on the compile path) marks snow
(D18) on each Voxy world it meets, then every 5 minutes walks Voxy's stored level-0 sections on a low-priority worker,
nearest first, out to Voxy's render distance, skipping the chunks the client has loaded (Voxy ingests those itself). A
32x32 column stack is read top down until every column's ground and the water under it are in; changed 16-block
sections go back through Voxy's own write path (mip, then `WorldUpdater.insertUpdate`), the one its importers use, so its
coarser levels and meshes follow. New voxels keep the old voxel's light and take the ground's biome. Where Voxy stored
nothing it reads air with sky light 15; so do we.

Cost, measured in the LoD rig (D17, power plan normal): 13.7 s of one low-priority thread per pass at Voxy's default
distance (65,853 stacks visited, 419 of them stored: 428,800 columns, 1,675 sections written). Most of it is asking for
stacks Voxy never stored. The pace is fixed (`PASS_MILLIS`); tie it to sync changes or remember empty stacks if it shows.
Wired on NeoForge only; Fabric waits with the rest of the Fabric LoD wiring.

### D20 â€” Voxy far snow: passes on change, empty stacks remembered, merged writes; sync tagged by dimension; Fabric client
Supersedes D19's fixed 5-minute pace and its full rewrite of each section. Five changes, all measured in the LoD rig (D17).

When: a pass starts on the client tick when the sync (`SnowSync.changedSince`) differs from the last pass's (another
dimension, salt or year; other snow totals; or a quarter day of ticks more, for frost), or when the player has moved a
quarter of Voxy's radius, and never sooner than 60 s after the last one or while one runs. A sync from another dimension
than the player's level starts nothing: the sync now carries its dimension (first field of the payload).

Cost: each engine keeps the stacks it found empty with the pass number; they are skipped for 16 passes, and dropped
from the set when the client loads them. Section buffers are kept between stacks. LoD rig, Bitsum Highest Performance
plan: the first pass after a join 13.5 s (65,853 stacks), each later one 2.2-2.4 s (460 read, 65,393 skipped).

Race: Voxy's importer can write a section between our read and our write, and `insertUpdate` writes the whole section.
A pass now records only the voxels it changes (where, old, new), reads each changed section again just before the
write and puts a voxel back only where the fresh copy still holds our old value; others are counted as left to newer
data. A chunk landing between that re-read and Voxy's write still loses to us until the next pass: rare, and it heals.

Not done: rebuilding Voxy's coarse levels for the whole world once. `insertUpdate` climbs to a coarser level only when
the finer one changed, so a re-insert of unchanged data stops at level 0; a forced rebuild needs a private method.
Coarse levels therefore follow only the sections a pass changes (as before), which is every snowy one.

Switch: `farSnow` (client config, default on). Fabric: thin and medium ice registered, the sync payload type
registered, and a client entrypoint (translucent layer for both ice blocks, the sync receiver, `VoxyCompat.clientTick`).
The Fabric server half (logging weather, sending the sync, snow updates) is not wired yet.

Check: `tools/qa/lodcheck.sh` starts the rig on `lod_test`, starts a new snow year (late summer, then early autumn: the
year's totals go to zero) and passes when a far snow pass changes columns. Snowing instead proved nothing once the
save's far snow was at full depth: ten passes changed 0 columns, correctly. First green run: the pass after the new year
changed 428,800 columns and wrote 1,675 sections in 2.5 s (D19's full pass: 13.8 s for the same work).

### D21 — Distant Horizons far snow: DH's stored data rewritten through its internals (the user, 2026-12-12: B; D5, D20)
The user chose B over DH's public API: DH's API can only overwrite whole chunks, not read them, so far snow needs DH's
internal classes. `compat/DistantHorizonsCompat` (client) compiles against DH 3.4.1 (LGPL-3.0: compileOnly, never
bundled). If any DH class or method is missing or throws, far snow on DH is off for the session with one log line.

What: the same passes as Voxy (D20): when the sync changes or the player moves a quarter of DH's radius, at least 60 s
apart, on one background thread (`compat/FarPass`, now shared with `VoxyCompat`). A pass walks DH's detail-6 sections
(64x64 columns, full block resolution) in a spiral from the player outwards, skips the client's own chunks (DH takes
those in itself), runs each column through `LodColumn` and writes the changed columns back with
`IDhLevel.updateDataSourcesAsync` (`applyToParent`: DH rebuilds its coarser levels from it).

No empty memory here: DH generates far land over minutes after a join, so a section empty now is filled soon. Instead a
listener on DH's provider (`addDataSourceUpdateListener`) collects the detail-6 sections DH saves; while no pass runs and
the sync is unchanged, they get a pass of their own at most every 10 s. Our own writes come back through the listener
too: one extra pass that changes nothing.

Race (as D20): each changed section is read again just before the write; a column goes back only where DH still holds
the column read, compared point by point on height, light, block and biome. Ids are compared through each map's pairs,
not remapped: DH's id map read from disk has an empty lookup, so its merge gives every pair a new id (the first rig run
counted all 63 M columns stale for this).

Measured, LoD rig (`-Plod=dh`, superflat, DH defaults, Bitsum Highest Performance): DH's default radius is 16,577
detail-6 sections, about 63 M columns. A full pass took 381 s on one low-priority thread and wrote 16,320 sections;
Voxy's full pass is 13.5 s. Hot spots: `LodColumn.update`, DH's zstd reads, DH's id lookup (now cached per section).
The spiral means near far land is done first and the horizon last.

Rig: `-Plod=dh` on `lodclient.py` and `LOD=dh` on `lodcheck.sh` put DH in `run-lod/mods` instead of Voxy and its helpers.
`lodcheck.sh` now passes only on a pass that writes sections (it passed on changed columns before, with 0 written).

### D22 — Distant Horizons pass speed: lay out only up to the highest solid block; writes overlap reads (the user, 2026-12-12: C; D21)
The user chose C (speed up first, then decide on a radius cap) over keeping D21's 381 s full pass or capping it.

Profile (JFR, one full pass): 88% of the pass thread was in our per-column layout, not in DH. DH stores the sky over a
column as air points, so each column was laid out a block at a time from the water bottom to the world top, about 380
blocks on the superflat rig. Now only the part up to one block over the highest block that is not air is laid out; DH
points over it are kept, cut at that height. Unchanged columns still return nothing, and the cut air merges back with
the laid-out air (same id and light), so DH's data keeps its shape.

Writes: `updateDataSourcesAsync` runs on DH's chunk-to-LoD pool. A pass now keeps up to 4 writes queued there (each
source closed when DH is done with it, as DH does itself) and reads on; it waits for all of them before it logs.
The pass log line now gives the time spent waiting on DH's writes.

Measured, LoD rig, Bitsum Highest Performance, one full pass over 16,577 sections each: D21 381 s (16,320 written);
layout cut 161 s (16,320 written, 95 s waiting on writes); plus overlapped writes 82.6 s (15,951 written, 9.4 s
waiting). Separate runs: they swing 1.5-2x, the gain is larger than that. A radius cap stays open until the user
judges this speed.

### D23 — Distant Horizons: our own writes do not wake the new-data pass (the user, 2026-12-12: B; D21)
DH calls its save listener for every section it saves, our own writes included (`FullDataUpdaterV2.updateDataSource`,
on the pool thread, before the write's future completes). So after each pass that wrote, a "new data" pass re-read every
section written and changed nothing: 12,490 sections, 27.6 s of one thread after a join on the LoD rig.

Now each section is marked while our write to it is queued; the listener skips one save of a marked section, and the
write's completion clears the mark. When DH saves its own data in that section meanwhile, whichever save comes first is
skipped and the other still counts. Only when our write saves nothing (no change after the merge) and DH's lands while it
is queued is DH's lost, until the next full pass. Rejected: removing every written section from the new-data set after
a pass (a whole pass long window, not one write), and running DH's update ourselves to tag the thread (skips DH's
own in-flight bookkeeping).

Measured, LoD rig: join pass wrote 7,776 sections, no new-data pass followed (before: one 12,490-section re-read).
Measured cost of a pass, same rig, one run: FPS 236 idle, 235 during a pass; game CPU 1.8 cores idle, 4.35 during it.

### D24 — Fabric runs the server half too (the user, 2026-12-12: "lets do all 3"; D1, D10)
Fabric now wires what NeoForge does: the chunk snow mark is a persistent Fabric API attachment with the same id and
codec (`winterexpansions:snow_mark`), `ServerTickEvents.END_WORLD_TICK`, `ServerChunkEvents.CHUNK_LOAD`/`CHUNK_UNLOAD`
and `ServerWorldEvents.UNLOAD` call the same `SnowUpdater` hooks, and `fabric.mod.json` loads the common mixin config.
The Fabric release jar's mixins are remapped in place to intermediary names, so no refmap is needed.

The GameTests' bodies moved to common (`gametest/SnowChecks`), with one thin holder per loader, because the two loaders
name structures differently: NeoForge prefixes the holder's namespace to `template` (`empty`), Fabric takes `template`
whole (`winterexpansions:empty`). One holder for both would need one of them to guess the other's naming.
Fabric dev runs add GlitchCore's nested jars (typetools, night-config 3.6.7) to the run classpath, because Loom's dev
runs do not load jar-in-jars of a remapped mod dependency; players' Fabric Loader does.
Both loaders' GameTest runs pass all 5 tests.

### D25 — Lake ice stays in every pass: its cost measured (the user, 2026-12-12: "lets do all 3"; D12, D14)
The perf run times lake ice A/B in one run when its scenario says `iceAB`: chunks with an odd x + z get depth 0 for every
column (no depth scan, frost, stage or writes), and each chunk update is timed into its half. Same ticks, same machine.
Mean microseconds per chunk update, ice on vs off: rotation 25.3 vs 23.3 in mid winter and 27.5 vs 25.5 in mid spring,
with 3.5% of the columns freezable water; catch-up on load 115.8 vs 95.8 in winter on a square with 22% water, and even in
spring (0.6% water). So about 0.2-0.4 us per freezable column, about 60-90 us for a chunk that is all lake.
Decision: keep updating ice on every pass. Rejected: updating ice only when its stage can change (a frost cache per
chunk), because it would save about 2 us of a 25 us update on ordinary land and add state to save and sync.

### D26 — Snow Real Magic: our depth in SRM's snowy blocks, SRM's own snow off (the user, 2026-12-12: "Yes, do it" and "Yes, cover them"; D3, D5)
With SRM installed, this mod owns the depth. Mixins into SRM (`@Pseudo`, `require = 0`, never its config file): its
`WorldTickHandler.tick` returns at once while `replaceVanillaSnow` is on (no SRM snowfall, and no SRM warm-biome ice melt,
which lives there too), and in `Hooks.randomTick` its growth while it snows (`snowAccumulationNow`) and its temperature
melt (`shouldMeltByTemperature`) answer false under `replaceVanillaSnow` and `replaceSereneSeasonsMelt`. SRM's melt by
block light stays. Our updater puts the column's layers into SRM's blocks: a plant on ground that holds snow, and a
fence, wall, gate, bottom slab or stair with air above, become SRM's snowy block at our depth (through `Hooks.convert`,
so SRM's own rules and config decide what converts), grow and shrink with the column, and give the block back from the
block entity when they melt to 0. Snow SRM placed counts as ours.
SRM's blocks need the level (block entities, `convert`), and the chunk-load catch-up must not read or write the level
(deadlock, D10). So in a loading chunk the SRM spots are queued and covered at the start of the next server tick under the
tick budget: those spots, unlike vanilla snow, are not written before the chunk is sent; players may see a plant or fence
get its snow a tick or a few after the chunk appears. Block entity update packets ride with our section packets, since the
level sends those only in ticking chunks.
Far LoDs (D5): the LoD column has no block entities, so an SRM snowy plant becomes air and vanilla snow with the column's
layers goes over the ground; a covered fence or slab is the ground and gets vanilla snow on top. Same maths as the server.
Common compiles against the Fabric SRM and Kiwi jars (the NeoForge `SnowVariant` extends a NeoForge interface) and
never names `SnowVariant` or calls a method of `SnowBlockEntity` (both extend Fabric API types): SRM blocks are found by
their registry namespace and the `layers` property, the contained state through a MethodHandle. All SRM types sit in
`compat/SnowRealMagicCompat`'s nested class, loaded only with SRM present.
Checked by `srmCoversPlantsAndFences`, run with SRM by `runGameTestServerSrm` (NeoForge), whose
`mixin.debug.countInjections` fails the run when an SRM injection point matches nothing (tried: a wrong target fails it).

### D27 — Smooth blanket: neighbouring columns draw from one smooth field (the user, 2026-12-12: "Smooth blanket"; D3, D5, D8)
Before, each column drew its own uniform number per sub-season (D8), so next-door columns could sit 0 and 4 layers
apart: speckled snow. Now `SnowMath.blanketUnit` gives each sub-season's snow and melt draw from a smooth field: a
Gaussian value on a lattice 8 blocks apart, smoothstep-bilinear between them, rescaled to unit variance and put through
the normal CDF. So each column alone still draws uniformly (vanilla's mean, D3) while neighbours draw nearly the same.
The streams stay D8's (16+2i snow, 17+2i melt), one independent field per sub-season. One shared draw for the whole year
was tried first and was wrong: the same spots stayed bare all winter (bare share e^-max rate instead of e^-total, 37%
instead of 5% for three months at one layer each); the core tests then had only one sub-season and missed it.
Measured on 256x256 columns at an expected 4 layers: neighbours more than one layer apart 0.3% at cap 4 and 1.6% at cap 8
(1-4% with a 6 block lattice, 31-58% before). Bare ground now lies in smooth patches instead of single columns.
The spacing is a constant, not config. Determinism and the one-way count (D8) hold: the draws are fixed per column and
year. Far LoDs get it with no change, since they run the same `SnowMath.layers`.
Cost: about 380 instead of 185 ns per column for a year with nine active sub-seasons (same-run A/B), so about 50 us more
per chunk on a chunk-load catch-up.
Checks: `blanketStepsOneLayerAtATime`, `aWholeWinterLeavesLittleBareGround`, and the D8 checks unchanged.

### D28 — Snow line: depth by height, melt by warmth (the user, 2026-12-12: "Snow line"; D3, D5, D8, D14)
Most layers on open ground now rise with height: `valleyLayers` (2) up to y 72, `maxLayers` (now the peak, 8, was 4 for
all ground) from y 168, linear between (one layer per 16 blocks of height). A smooth field (D27's, stream 8, the same
every year) dithers the whole number, so the mean is exact and the line where the depth steps up wanders instead of
tracing one contour. Thin ice still holds one layer; canopy snow keeps `canopyMaxLayers`.
Melt is graded by warmth, like lake ice's thaw (D14): a warm column gets `meltShare` = (temperature - 0.15) / 0.5 of the
logged melt, clamped to 0.1-1. Plains at sea level in early spring (0.55) get 0.8; a forest at y 150 (0.36) 0.42; a
taiga in mid spring (0.25) 0.2. So the low, warm ground clears in days and the snow line climbs through the spring. The
floor of 0.1 keeps a spot just above freezing from holding snow all summer. Both numbers are constants, not config.
Why height and not temperature for the depth: the user's words were "graded by how cold a spot is". Temperature includes
the biome's base, which jumps at biome borders (plains 0.8 next to taiga 0.25), so a temperature-graded depth put snow
cliffs of up to 6 layers on biome borders, undoing D27. Height changes smoothly with the terrain. The biome still counts
through the season length (a taiga is cold for five sub-seasons, plains for three) and through the melt share, which
only changes how fast snow goes, not how much ends up there.
Same maths on LoDs (D5): `SnowSync.groundCap` takes the column's height, `SnowUpdater.layers` takes the temperatures and
applies both. A saved config keeps its own `maxLayers`: a world made before this with 4 gets 2 to 4.
`clientSyncPredictsNewChunks` now asks for two distinct counts, not three: its 12 x 3 patch sits under one smooth patch
at 2 layers. Checks: `snowLineRisesFromValleyToPeak`, `meltIsSlowNearTheSnowLine`; the GameTests expect each spot's own cap.

### D29 — Packed paths: footsteps press snow down to 1 layer (the user, 2026-12-12: "Packed paths"; D3, D5, D16, D26)
Where players and mobs walk, snow packs down. Each tick a living entity on the ground has moved, the snow under its
feet loses 1 layer with chance `packChance` (config, default 0.2, 0 turns it off), down to 1 layer, never to bare
ground. Walking pace is about 4.6 ticks a block, so one walk over a block presses about 1 layer: 2 layers of low ground
pack in one pass, 8 on a peak in about 7. Standing still, items and other non-living entities press nothing.
Fresh snow builds on top again by itself: the update (D3) adds only snowfall since the chunk's mark, so a packed spot
grows from 1 as a dug spot grows from 0. No new state is stored.
The hook wraps Entity.move's one Block.stepOn call, not Block.stepOn: Snow Real Magic overrides stepOn on snow layers
without calling super (found by the SRM GameTest run). Vanilla gives stepOn the block 0.2 below the feet: the snow itself
from 3 layers up, the ground under 2 layers, so `SnowUpdater.trample` also looks one block up.
Far LoDs (D5): packed paths do not show there. The LoD column is worked out from the weather alone, like a chunk loading
for the first time (D16), and so already leaves out dug spots; showing paths would need the packed columns sent to every
client. Paths lie where players are, mostly inside the normal view distance. Brought to the user as a follow-up choice.
`clientSyncPredictsNewChunks` failed at some test positions since D27: its 12 x 3 patch lies under one smooth draw, so
spring melt could clear every column. It now uses deep snow and no spring melt (mid-winter melt still crosses the codec)
and asks only that some column holds snow. Check: GameTest `footstepsPackSnow` (a mob shuffling on 6 layers presses its
column to 1; the columns beside it keep 6), green with and without SRM.
The user chose server-only paths (2026-12-12: "A"): far LoDs show unpacked snow; no packed-column sync.

### D30 — Light keeps snow and lake ice away (the user, 2026-12-12: "lets go through 4"; D3, D5, D10, D14)
Vanilla forms snow and ice only in block light below 10 (Biome.shouldSnow, shouldFreeze); ours ignored light, so lit
water froze and snow piled around torches. The updater now follows vanilla's rule per column. It reads
`ServerLevel.getBrightness(BLOCK)`, which reads only the light engine's visible section data and never the chunk source,
so it is safe while a chunk loads.
- Lake ice: where the water's surface is lit, the stage now counts as open. The stage at the mark stays, so lit ice
  thaws as in spring and lit water never freezes.
- Snow: a gain at a lit ground or canopy spot becomes 0. Melt still applies. Vanilla's own random ticks also melt snow
  layers and ice in light above 11 in ticking chunks.
- Taking a light away brings nothing back at once: the spot is like a dug spot (D10) or a broken hole (D14). Later
  snowfall or the next ice stage change fills it.
Far LoDs (D5) cannot see light: the client has no light for far columns. Torches stand where players are, mostly inside
the normal view distance.
Cost: one light lookup per freezable water column and per column gaining snow, inside the D12 per-tick figures.
Check: GameTest `lightKeepsSnowAndIceAway` (lit water stays open, dark water freezes, no snow by a glowstone, snow in the
dark; a glowstone set by the frozen pond thaws it), green on both loaders and with SRM.

### D31 — Snow left at a year's end melts the next year (the user, 2026-12-12: "lets go through 4"; D3, D8, D9, D16)
D9's delta walked each snow year from 0, so snow still lying when a year ended (a summer cut short by a season set
back, or snow near the snow line that D28's slow melt left) was never taken by any later melt and stayed until dug.
Now each year's walk (`SnowMath.layers`) starts from the layers the year before left: `SnowUpdater.carry` walks that one
year from 0 with its final totals (`WeatherLog.totals(year - 1)`). The updater takes differences of walks that share
that start, so this year's melt removes the carried snow too. Older years are not followed: the LoD client knows only
the last year (`SnowSync.last`), and both sides must give the same number. The cost of the extra walk is small:
it is skipped when a sub-season after the year's last snow melted 40 or more, which takes any cap (at most 8 layers)
in all but about one column in 10^10. A normal summer melts about 190.
A chunk loading for the first time (D16) gets the carried snow as well, so it matches its neighbours: its first year's
from side is 0, not the carry, and it is caught up even before this year has logged anything. Far LoDs show the same.
`WeatherLog.newYear` is the old rollover in `tick`, pulled out for the GameTest.
Check: unit test `lastYearsSnowMeltsThisYear`; GameTest `snowLeftLastYearMeltsNextSpring` (a winter with no summer, then
a new year: a fresh chunk and its far LoD show the cap, and the next spring melts it), in its own batch because it moves
the shared log on a year. Green on both loaders and with SRM.

### D32 — Snow's server cost: exact speedups, and no chunk loads from Snow Real Magic spots (the user, 2026-12-12: "lets go through 4"; D12, D13, D26)
Split timing (`-PperfSplit`, below) showed where a chunk update's time went. Three changes, each giving the same layers
bit for bit (the server and far LoD clients must agree):
- Temperatures go through `Biome.getHeightAdjustedTemperature` (an invoker), not `getTemperature`: its 1024-entry
  per-thread cache always misses on a sweep over whole chunks, and the miss cost most of the lookup (about 190 to 45 ns).
- Serene Seasons' 12 temperature adjustments are read once per chunk update, and a biome's "seasonal" check once per
  biome cell, not once per column.
- `SnowMath.layers` skips the snowfall draw for a column already at its cap and the melt draw for a bare one: both
  would be clamped away.
The winter stall of about 100 ms in one tick was a chunk loaded from disk on the server thread: a live Snow Real Magic
spot goes through the level, SRM's block entity calls `setChanged`, and vanilla's comparator check
(`Level.updateNeighbourForOutputSignal`) reads two blocks out on each side, the second without a loaded check. At the
edge of the loaded area that loaded the next chunk (which then ran our `onChunkLoad` inside the update). `srm()` now
skips a spot whose chunks two blocks out on either axis are not loaded; that spot loses that one change (it lags by it
until the thaw takes it to 0). Queuing it until the neighbour loads is the upgrade if anyone notices.
Perf run (same run, microseconds per tick over 441 chunks, winter / spring): ours 380 / 351 before, 240 / 215 after;
vanilla snow 94 / 85, Serene Seasons' melt in spring 110. Ours is now about 2.5x vanilla snow, and in spring about
vanilla snow plus Serene Seasons' melt, which ours replaces. Winter max tick 108 ms before, 1.5 ms after.
`chunkIntervalTicks` stays 100 (200 would halve it again; a design choice for the user).

### D33 — Water in a waterlogged bottom slab freezes with the lake (the user, 2026-12-13: "water with a half slab on the bottom half can freeze the top half where the water is"; D4, D5, D14, D19)
Countered's Terrain Slabs rounds lake edges with waterlogged bottom slabs at the water line (only where the biome is not
freezing at world generation, so with Serene Seasons in temperate biomes). Our lake ice skipped them: the column's top is
a slab, not open water, so a frozen lake had a ring of open water. The slab must stay (it is the terrain), so its ice
goes in the cell above.
- `SlabIceBlock` (`thin_slab_ice`, `medium_slab_ice`): in the air cell over the slab, with its shape and model drawn
  below its own cell (2 px or 8 px down), so its top is flush with the lake ice beside it. `forceSolidOff` and no fluid
  keep it out of the heightmaps: the slab stays the column's surface and the updater's logic is unchanged. Solid ice
  becomes medium here (the slab's half is all the water). Vanilla ice texture (D4); the model has top and bottom faces
  only, since its sides meet lake ice, more slab ice or the shore.
- The water counts as 1 deep, so it freezes with the shallowest water. Any waterlogged bottom slab counts, not only
  Terrain Slabs' (the test uses oak slabs).
- Thin has no collision (you step through onto the slab); medium is walked on. Steps and landings count on the slab
  below (vanilla's on-position is 0.2 under the feet), so slab ice never cracks or breaks under a player or a boat.
- It is replaceable (a block placed on the slab takes its cell) and goes when the slab under it stops being a
  waterlogged bottom slab. It needs no iced bit: only the updater places it.
- Snow: none lands on slab ice (the cell is not air). Terrain Slabs lets snow lie on slabs, and snow already on a slab
  keeps its water open, as a player's block over water does. A fresh chunk gets its ice before its snow.
- Far LoDs (D5, D19): `LodColumn` puts the same slab ice over the slab.
Check: GameTest `slabWaterFreezesAndThaws` (wet slabs freeze at the 1-deep stage and stay the surface, a dry slab does
not, ice goes with its slab, the LoD column matches with and without its ice, spring thaws it), green on both loaders
and with SRM. In game (Eyes & Hands): the rim ice is flush with thin and medium lake ice, no seam.

### D34 — Snow lies on the frozen slab rim, like on lake ice (the user, 2026-12-13: "Snow on it"; D15, D33)
D33 left the frozen slab rim bare: its ice fills the cell snow would take. The user picked snow on it, as on the lake.
- Snow on slab ice is the block's own `snow` property, 0 to 8, drawn in its cell on the ice top by a multipart
  blockstate with vanilla's snow layer models (no new art). The ice stays under it. Outline and collision add the snow
  as `SnowLayerBlock` does (collision one layer lower); thin ice under snow keeps no collision.
- The updater moves it like any snow (`SnowUpdater.apply`), with the same cap as on lake ice: the column's cap, at most
  1 layer on thin ice. A stage change keeps the snow (trimmed to 1 on thin); thaw to none takes the snow with the ice.
  No Snow Real Magic spot there. Packed paths (D29) do not press it.
- Our snow no longer lands on an open waterlogged slab (Terrain Slabs lists slabs in `snow_layer_can_survive_on`): it
  would keep the water from freezing. The snow comes once the ice is there. A player's snow on the slab still keeps it open.
- Far LoDs: `LodColumn` puts the same layers on the slab ice.
Check: `slabWaterFreezesAndThaws` now asserts snow on each rim cell (1 on thin), the LoD column with it, and none after
the spring thaw; green on both loaders and with SRM. In game (Eyes & Hands, NeoForge): snow layers 1 to 8 sit on the rim
ice at the lake ice's height.
Also: `lightKeepsSnowAndIceAway` resets its own spots before its winter. Another test's winter on a shared chunk could
reach them before the glowstone light did (seen once).
### D35 — Snow builds three times as fast (the user, 2026-12-13: "option B"; D3, D9)
The user found snow slow to gather. Default `rateScale` 0.1 to 0.3: one layer per about 13,650 snowing ticks a column.
With Serene Seasons' winter weather (clear spells 12k-36k ticks, rain 12k-24k: snowing about 43% of the time), one
snowy day gives about 0.75 expected layers (about 47% bare, e^-0.75); an early winter sub-season about 6 (valleys reach
their cap of 2). Picked over 0.1 (78% bare after a day) and 0.5 (28%). The config file is never rewritten, so a file
written before keeps its 0.1: the user's AIFIX client file was set by hand; the server's waits on the user.

### D36 — No Sable physics for snow at the edge of the loaded area (server hang, 2026-12-24; D8, D26, D32)
Seen in the user's pack: a singleplayer world with Sable froze for good while flying in winter. The chunk catch-up runs in
the chunk load event and writes snow with `LevelChunk.setBlockState`. Sable hooks that call and reads the blocks up to two
away through the level (`SableCommonEvents.handleBlockChange`), so at a chunk's edge it loaded the chunk next door on the
server thread, whose own catch-up loaded the next one, and so on until the thread waited for itself.
- `SnowUpdater.set` marks a write made while a chunk loads, or one with a chunk within two blocks that is not loaded
  (`surroundingsLoaded`, the check `srm()` got in D32). `SableBlockChangeMixin` leaves the physics part out for those.
- Physics loses nothing: Sable takes in a chunk only once it ticks blocks (all its neighbours are loaded), each section
  whole. Blocks inside a ship's own chunks keep the call.
- `require` stays 1: a Sable that renames the method must fail at start, not hang a world later.
Rejected: queuing the snow until all neighbours are loaded (every chunk would show bare first, D8).
Check: a scripted flight in the user's pack (winter, new terrain) that hung before. No GameTest: Sable is not on the test
class path.
