# Winter Expansions

Real winters on top of Serene Seasons: snow that builds up over the season and drifts, lakes that freeze from the
shore inwards, and far land (Voxy, Distant Horizons) that shows it all. For Minecraft 1.21.1 on NeoForge and Fabric.

<!-- The page players read; the Modrinth description is made from it. Plain words, no class names. -->

## What it adds

- **Snow that builds up.** Over the winter, snow piles up layer by layer, with drifts, and melts back in spring.
  Chunks you were away from show the snow they missed as soon as they load.
- **A snow line.** Low ground keeps a thin cover; the snow gets deeper with height, up to a full block on peaks. In
  spring it melts first where it is warmest, so the snow line climbs the hills.
- **One smooth blanket.** Neighbouring spots differ by one layer at most: no speckles, smooth bare patches instead.
- **Trees.** Snow lies thinner under trees, and a thin layer rests on the leaves. Grass stays green under snow.
- **Packed paths.** Where players and mobs walk, the snow presses down to a thin packed layer. Fresh snow covers the
  path again.
- **Lakes that freeze in stages.** From the shore inwards: first a thin sheet that breaks when anything stands on it
  (boats too), then thicker ice that cracks and gives way if you jump onto it, then solid ice that snow settles on.
  Deep water stays open. It all thaws in spring. Ice you placed yourself is never touched.
- **Snow on ice.** Snow can lie on any ice block except packed and blue ice.
- **Light keeps winter away.** No snow or ice forms in block light 10 or more (torches and the like), and lit lake
  ice thaws, as in vanilla.

## Requirements

- Minecraft 1.21.1, NeoForge 21.1.263 or newer, or Fabric (Loader 0.20.1+, Fabric API).
- [Serene Seasons](https://modrinth.com/mod/serene-seasons) (required).
- Needed on the client and the server.

## Install

Put the jar in the `mods` folder of the client and the server, next to Serene Seasons.

## Getting started

Nothing to craft: play through to winter. Snow starts building once a winter sub-season brings snowfall, and about
half the open ground is white after the first snowy day.

To see it without waiting, set the season with Serene Seasons' command (needs cheats or operator rights), for example
`/season set mid_winter`, then `/season set early_spring` to watch it melt.

## Configuration

One file, `config/winterexpansions.json` (comments allowed), read when the world or server starts. The keys most
players change:

| Key | Default | What it does |
|---|---|---|
| `rateScale` | 0.3 | How fast snow builds. Higher is faster. |
| `meltScale` | 1.0 | How fast snow melts in spring. |
| `maxLayers` | 8 | The deepest snow on peaks (8 = a full block). |
| `valleyLayers` | 2 | The snow cover on low ground. |
| `packChance` | 0.2 | How quickly walking packs the snow. 0 turns packed paths off. |
| `driftStrength` | 0.5 | How strong the drifts are. |
| `farSnow` | true | Client: show the season's snow and ice in Voxy and Distant Horizons. |

`replaceVanillaSnow`, `replaceVanillaFreeze` and `replaceSereneSeasonsMelt` stop vanilla's snowfall, vanilla's
freezing and Serene Seasons' melting, so this mod's own take their place. Set one to false to let that part run again. Every key is in [CONFIG_REFERENCE.md](CONFIG_REFERENCE.md).
A config file from an older version keeps its own values: delete it to get the new defaults.

## Commands

None of its own. Serene Seasons' `/season` command sets the season.

## Optional mods

- **Voxy** (on NeoForge through Roxy) and **Distant Horizons**: far land shows the season's snow and lake ice, not
  the snow of whenever you last saw it. It catches up within a minute or two of new snowfall. Far away it shows where
  snow lies, not how deep. Tested on NeoForge.
- **Snow Real Magic**: its snowy plants, fences, walls, slabs and stairs get this mod's snow depth and melt back in
  spring. Its own snow buildup is replaced by this mod's; its melting near torches stays.
- **Terrain Slabs** (or any waterlogged bottom slab): the water in the slabs round a lake's edge freezes with the
  rest of the lake, and snow lies on that frozen rim.

## Documents

- [CHANGELOG.md](CHANGELOG.md): what changed for players.
- [KNOWN_ISSUES.md](KNOWN_ISSUES.md): what does not work yet.
- [CONFIG_REFERENCE.md](CONFIG_REFERENCE.md): every config key.
- [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md): building from source.

## Licence

MIT, copyright TooCoolCello.
