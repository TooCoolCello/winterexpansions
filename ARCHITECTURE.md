# Winter Expansions — Architecture

NeoForge 21.1.263 + Fabric (Loader 0.20.1) for Minecraft 1.21.1, official Mojang mappings, Java (version).
Mod id `winterexpansions`, base package `com.winterexpansions`.

This file says how the code fits together today. Why it is so is in `DECISIONS.md`; cite the D number. Update the
section a change touches in the same commit.

## 1. Layers

Gradle projects (D1): `:core` (plain Java, outside the Stonecutter tree), then per Minecraft version node
`:common:<mc>`, `:fabric:<mc>`, `:neoforge:<mc>` (Architectury Loom). Versions: `versions/<mc>/gradle.properties`.

```
core/      com.winterexpansions.core      Snow and ice maths (SnowMath, IceMath). No net.minecraft imports. JUnit checks
                                          in core/src/test. Bundled into both loader jars.
common/    com.winterexpansions           Everything that touches Minecraft but not a loader: snow and ice updaters,
                                          blocks, saved data, mixins, compat (each optional mod in its own class).
neoforge/  com.winterexpansions.neoforge  @Mod entry, NeoForge events and attachments, NeoForge-only compat (Aeronautics/Sable).
fabric/    com.winterexpansions.fabric    ModInitializer, Fabric API events and attachments.
```

The server decides all snow and ice. Clients only get what LoD adapters need to compute the same answer (D5).

## 2. Snow

- `core/SnowMath.layers` (D8): a column's layers for a year, from the per-sub-season snow and melt totals, in order. Pure.
  Its draws come from `blanketUnit`, a smooth field on an 8 block lattice, so neighbours step one layer at a time (D27).
- The snow line (D28): `SnowUpdater.groundCap` (height to most layers, `SnowMath.groundCap`) and the melt share
  (`SnowMath.meltShare`, by warmth) sit in the shared `SnowUpdater.layers` path, so the server and LoDs agree.
- Packed paths (D29): `mixin/SnowTrampleMixin` wraps Entity.move's stepOn call into `SnowUpdater.trample`, which
  presses snow down a layer at a time to 1. Server only; nothing is stored, and LoDs do not show it.
- `snow/WeatherLog` (D9): per dimension, adds each tick's snow (while raining) and melt to the current sub-season's totals.
- `snow/SnowUpdater` (D10): `onChunkLoad` catches a chunk up before it is sent; `tick` (end of each level tick) logs the
  weather, then updates due chunks of the rotation under the time budget and sends section updates to watching players.
  Per column: ground and canopy heights, biome cold per sub-season (`compat/SereneSeasonsCompat.temperature`), drift noise,
  then the layer difference since the chunk's mark is added or taken (air and existing snow only).
- Mixins (`common/mixin`): `ServerLevelSnowMixin` turns off vanilla precipitation snow, `SereneMeltMixin` turns off Serene
  Seasons' pile removal (its ice melt stays, except on our lake ice, D14), `GrassUnderSnowMixin` keeps grass alive under snow (D11),
  `SnowOnIceMixin` lets snow stand on ice (D15).
- `compat/SereneSeasonsCompat` is the only class that touches Serene Seasons.
- Snow Real Magic (D26): `compat/SnowRealMagicCompat` is the only class that names SRM (its nested `Srm` class loads
  only with SRM present). The updater asks it which spot of a column is SRM's (a plant, fence, slab) and writes the
  layers there through the level; a loading chunk queues those spots (`Rotation.srm`) for the next tick. Mixins
  `SrmWorldTickMixin` and `SrmRandomTickMixin` turn off SRM's snowfall and temperature melt.

## 2b. Lake ice (D4, D14)

- `core/IceMath`: frost depth over the sub-seasons (carried from last year) and the stage for a water depth. Pure.
- `ice/LakeIce`: per column, called from `SnowUpdater` in the same pass as the snow: water depth, frost, stage, and the
  change since the chunk's mark written to the chunk. `SnowMark.iced` holds a bit per column we froze.
- `ice/LakeIceBlock`: thin (2 px) and medium (8 px) ice, both holding a water source; breaking by step, landing and boat.
- `ice/SlabIceBlock` (D33): ice over a waterlogged bottom slab (Terrain Slabs lake edges), in the cell above with its
  shape below the cell; not solid to heightmaps, so the slab stays the surface. `LakeIce.slabWater` finds those slabs. Snow on
  it is its `snow` property (D34).
- Mixins: `ServerLevelSnowMixin` also turns off vanilla freezing, `SereneMeltMixin` skips Serene Seasons' ice melt on our columns.

## 3. Data and saving

- `WeatherLog`: SavedData `winterexpansions_weather` per dimension: year, the current totals, past years' totals by number.
- `SnowMark`: per chunk (NeoForge attachment `winterexpansions:snow_mark`, codec), the year and totals the chunk was brought
  to. Loader code reaches it through `ChunkMarks`. A chunk without one starts from its year's beginning.
- `config/winterexpansions.json` (D6): written once with every key, never rewritten; `CONFIG_REFERENCE.md` is generated
  by `ConfigReferenceCheck`.

## 4. Networking

(Each payload: direction, what it carries, what the receiver checks.)

- `winterexpansions:snow_sync` (D16), server to client, `SnowSync`: salt, snow year, this and last year's weather totals,
  the config. Sent on arrival in a dimension with seasons and once a minute to all. The client only stores it
  (`SnowSync.client`); LoD adapters read it to compute far columns.
  `snow/LodColumn` gives one far column the server's snow and ice; `compat/VoxyCompat` (client, reflection only) feeds
  it Voxy's stored sections when a sync changes something and writes changed voxels back through Voxy's own path
  (D18, D19, D20). `compat/DistantHorizonsCompat` (client, compileOnly on DH's LGPL jar) does the same for Distant
  Horizons' detail-6 sections through DH's internal provider and updater, and also passes over sections DH saves
  while no sync changes (D21). `compat/FarPass` is what both share: when a pass is due, one background thread.

## 5. Rendering

(Static models baked into chunks; moving parts in block entity renderers; what costs per frame.)

## 6. Asset pipeline (`tools/`)

(What is generated, from which sources in `assets_in/`, by which script. Generated files are never edited by hand.)

## 7. Tests

(Unit tests on `core`, GameTests, scripted client runs, the gate. Which test guards which rule.)

## 8. Dev-only tools

Eyes & Hands (`eyesandhands/`, NeoForge only, D7): the `eyes` source set of `:neoforge`, loaded by the `clientEyes` run alone
(that run's own Loom `mods` list replaces the global one). `verifyNoEyes` on `check` fails if the release jar names it.

Perf run (`neoforge/src/perf`, NeoForge only, D12): the `perf` source set, loaded by the `serverPerf` run alone, with Snow
Real Magic and Kiwi synced into `run-perf/mods` by `copyPerfMods`. `verifyNoEyes` also fails on any perf class or id.
