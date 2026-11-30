# Decisions

Each entry: the decision, then why. Newest decisions are appended at the end; an entry is never rewritten. A later
decision that changes an earlier one says so ("replaces D12") and the old entry stays.

How to write one:

- Heading `### Dn — <the decision in one line>`. The next number is the last heading + 1.
- Body: what was chosen, what was tried and dropped, why, and the files or classes it lives in. Numbers measured in
  this session, with how they were measured. Under 15 lines where possible.
- A plan that is not built yet is marked `(PLAN ONLY)` in the heading and ends with what waits on the user.
- A decision the user made is marked `(the user, YYYY-MM-DD)`.
- This file gets large. Read it by grep (`### D41`), never whole.

### D1 — Toolchain: Stonecutter 0.9.8 + Architectury Loom 1.17, NeoForge 21.1.263 + Fabric, Minecraft 1.21.1, Java 21, Gradle 9.8.2 (the user, 2026-11-29)
The user wants every Minecraft version and every LoD mod in the end, so the build is multi-version from day one: Stonecutter
nodes per Minecraft version (only `1.21.1` now; a new version = one `versions(...)` entry plus `versions/<mc>/gradle.properties`),
Architectury Loom with `common` / `fabric` / `neoforge` branches. The build scripts are Heartwrought's (its Phase 1.5 had them green
on 1.21.1 and 26.3), cut to one node: no access widener, no resource overlay, no smoke client yet. No Architectury API runtime
library: a ServiceLoader seam replaces `@ExpectPlatform` when the first loader-specific call comes. NeoForge 21.1.263 = ForeverCraft's
build. Official Mojang mappings. Every loader or Minecraft API is checked against the decompiled sources (`minecraft-dev`), not memory.

### D2 — Pure-Java maths core (`:core`, outside the Stonecutter tree)
`com.winterexpansions.core` has no Minecraft imports: `SnowMath` (column hash, inverse Poisson, drift noise) and `IceMath` (frost
depth, ice stage). The server, every client and every LoD adapter call the same code on the same inputs, which is what makes far
LoDs exact (D5). Checks: `core/src/test/.../PoissonSnowCheck` (deterministic, monotonic buildup and melt, mean = vanilla's
1/4096 rate, cap, a new pattern each year, smooth drift noise) and `FreezeOrderCheck` (shore first, middle thaws first, past the
cap never freezes, stages nest one step at a time). Run with `gb :core:test`.

### D3 — Snow: closed-form depth per column, applied as a delta (PLAN, building)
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

### D4 — Lake ice from one frost depth per column (PLAN)
Water depth = surface minus OCEAN_FLOOR. Frost depth D rises with cold time and falls with warm time (`IceMath.frostDepth`), capped
at `deepCap`; stage from how far the water is below D (`IceMath.stage`): thin sheet (2 px, waterlogged, y 14-16, holds 1 snow layer,
breaks when stood on), medium (waterlogged top slab, vanilla break cracks via destroyBlockProgress, breaks on a jump landing),
vanilla ice. All vanilla ice texture, no new art (the user). A 256-bit per-chunk set marks columns we froze: player and worldgen ice
are never staged or thawed. Boats break thin ice (Boat tick mixin); mobs path around it (one common WalkNodeEvaluator mixin).

### D5 — Far LoDs show the exact snow (PLAN ONLY) (the user, 2026-11-29: exact, not a tint)
Because depth is a pure function (D2, D3), a client can compute any column's snow without the chunk. Needed: (1) a small
server-to-client sync of the salt (a one-way hash of the seed, never the seed), the weather log and the numbers the maths uses;
(2) one adapter per LoD mod, inside this mod as an optional compat class, that rewrites the surface of its stored LoD data in the
background (snow layer voxels on the top surface, ice stages on water) through that mod's own update path, so its coarser levels and
meshes rebuild; (3) a pass after each sub-season change and every few minutes of snowfall, time-sliced on a worker thread. LoD data
holds the surface, leaves, water and biome per column, so under-tree snow, drifts and ice order come out the same as on the server.
Not live, close: the user agreed. First Voxy (Roxy on NeoForge: Roxy-loaded classes can't take mixins, so wrap call sites or reflect),
then Distant Horizons (public API). Waits on: a read of Voxy's storage and update API and its licence before any code.

### D6 — Config: one Gson file, no config library
`config/winterexpansions.json`, comments allowed (lenient Gson). Works the same on both loaders and needs no Forge Config API Port on
Fabric. `CONFIG_REFERENCE.md` will be generated by a test from the config class.

### D7 — Eyes & Hands on Architectury Loom (the user, 2026-11-29: port it now)
The casino's bridge copied to `eyesandhands/` unchanged (it is NeoForge code, so NeoForge only). Instead of MDG's `loadedMods`, an
`eyes` source set in `:neoforge` and a `clientEyes` run whose own Loom `mods` list (main + eyesandhands) replaces the global one, so
no other run loads it. `verifyNoEyes` reads `remapJar`. Loom puts no `fml.modFolders` on the command line, so gb and `EYES_BUSY`
match `winterexpansions/.gradle/loom-cache` (every run's launch.cfg path) instead. Not wired: the multiplayer server run and the
bridge's own unit tests (they live in the casino repo). Fabric gets none until a Fabric-side look is needed.
