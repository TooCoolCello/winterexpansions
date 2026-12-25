# Changelog

All notable changes to Winter Expansions, written for players. Versions follow [semantic versioning](https://semver.org/).
Why each choice was made: [DECISIONS.md](DECISIONS.md) (the D numbers below).

Rules: one line per change a player can notice, in plain words, with its D number. No class names. Tooling and test
changes do not go here (they go in `PROGRESS.md`).

## 0.1.0 (unreleased)

The first release, for Minecraft 1.21.1 on NeoForge 21.1.263 or newer, or Fabric (Loader 0.20.1+, Fabric API).

### Added
- Snow builds up over the whole winter, with drifts, and melts back in spring.
  Chunks you were away from show the snow they missed as soon as they load. Needs Serene Seasons. (D3, D8, D9, D10)
- Packed paths: where players and mobs walk, the snow presses down, a layer at a time, to a thin packed layer. Fresh
  snow covers the path again. Turn it off with `packChance = 0`. Far LoDs show unpacked snow. (D29)
- A snow line: low ground holds a thin cover (2 layers by default), rising evenly with height to a full block
  on peaks (8 layers, from y 168). In spring the snow goes first where it is warmest and lingers where it is only just
  above freezing, so the line climbs the hills over the spring. Far LoDs show the same. (D28)
- Snow lies as one smooth blanket: next-door spots differ by a layer at most, with smooth bare patches instead of
  speckles. Far LoDs show the same. (D27)
- Snow lies thinner under trees, and a thin layer rests on the leaves. (D10)
- Grass stays green under snow instead of turning to dirt. (D11)
- Lakes freeze from the shore inwards as winter goes on: first a thin sheet that breaks when anything stands on it
  (boats break through it too), then thicker ice that cracks under you and gives way if you land on it from a jump,
  then solid ice that snow settles on. Deep water stays open. It all thaws in spring; ice you placed yourself is never touched. (D4, D14)
- Snow, drifts and lake ice now work on Fabric too, the same as on NeoForge. (D24)
- With Voxy (NeoForge), far land shows the season's snow and lake ice too, not the snow of whenever you last saw it. It
  catches up within a minute or two of new snowfall; far away it shows where snow lies, not how deep. The client config
  `farSnow` turns it off. (D5, D18, D19, D20)
- With Distant Horizons, far land shows the season's snow and lake ice too. Near far land catches up first; at DH's
  default distance the horizon takes a minute or two. `farSnow` turns it off. (D21, D22, D23)
- Snow can lie on ice (any ice block, not packed or blue ice). (D15)
- With Terrain Slabs, the water in the half slabs round a lake's edge freezes with the rest of the lake, so a frozen
  lake no longer keeps a ring of open water. (D33)
- Snow lies on that frozen rim as on the lake ice beside it. (D34)
- With Snow Real Magic, its snowy plants, fences, walls, slabs and stairs get this mod's snow depth, and melt back to the
  plain block in spring. Snow Real Magic no longer adds snow of its own beside ours; its melting near torches stays. (D26)
- One config file, `config/winterexpansions.json`; every key is listed in `CONFIG_REFERENCE.md`. (D6)
- Torches and other lights keep snow and lake ice away, as in vanilla: no snow or ice forms in block light 10 or more,
  and lit lake ice thaws. (D30)
- Snow left over when a summer is cut short (a season set back) melts the next spring. Chunks you load for the first
  time, and far LoDs, show that leftover snow too. (D31)

### Changed
- Snow builds three times as fast (`rateScale` 0.1 to 0.3): about half the open ground is white after the first snowy
  day, and valleys fill within a few days. An existing `config/winterexpansions.json` keeps its own value. (D35)

### Fixed
- With Sable, the world no longer freezes when chunks with snow load in winter. (D36)
