# Config reference

Generated from `core/.../SnowConfig.java` by `ConfigReferenceCheck`: do not edit by hand.
File: `config/winterexpansions.json` (comments allowed). Read when the server starts.

| Key | Default | What it does |
|---|---|---|
| `replaceVanillaSnow` | `true` | Stop vanilla's precipitation snow (ServerLevel.tickPrecipitation): this mod places all snow. Cauldron filling stays vanilla. |
| `replaceVanillaFreeze` | `true` | Stop vanilla's precipitation freezing (ServerLevel.tickPrecipitation): this mod freezes lakes in stages (D4). |
| `replaceSereneSeasonsMelt` | `true` | Stop Serene Seasons' random snow melt (RandomUpdateHandler.meltInChunk), and its ice melt on lake ice this mod froze. |
| `rateScale` | `0.3` | Snowfall speed against vanilla's 1 layer per 4096 snowing ticks per column (at randomTickSpeed 3). 0.3 = about half the open ground white after one snowy day. |
| `meltScale` | `1.0` | Melt speed against Serene Seasons' melt_percent x melt_rolls of the sub-season. |
| `maxLayers` | `8` | Most snow layers on open ground on peaks, from y 168 up (1-8). Between y 72 and 168 it rises evenly from valleyLayers. |
| `valleyLayers` | `2` | Most snow layers on open ground in valleys, up to y 72 (1 to maxLayers). |
| `packChance` | `0.2` | Packed paths: the chance per tick that a walking player or mob presses the snow under it down 1 layer, to 1 (0 = off). 0.2 = about 1 layer each time one walks over a block. |
| `canopyMaxLayers` | `1` | Most snow layers on top of leaves (0-8). |
| `underTreeFactor` | `0.35` | Snowfall on the ground under leaves, as a share of open ground. |
| `driftStrength` | `0.5` | How much drifts change snowfall: each column gets 1 +- this (0 = flat). |
| `driftWavelength` | `24.0` | Typical drift size in blocks. |
| `iceFreezeRate` | `1.7` | Lake ice growth: blocks of frost depth per day per 1.0 of temperature below 0.15. Plains in winter (0.0): about 2 blocks per 8-day sub-season. |
| `iceThawRate` | `1.7` | Lake ice thaw: blocks of frost depth lost per day per 1.0 of temperature above 0.15. |
| `iceDeepCap` | `6.0` | Deepest water that can freeze, in blocks. Deeper water (oceans, the middle of big lakes) stays open. |
| `iceEdgeJitter` | `1.5` | Up to this many blocks of random extra depth per column, so the ice edge is ragged instead of a contour line. |
| `iceStageWidth` | `1.0` | Frost depth, in blocks, from the ice edge to medium ice and again to solid ice. |
| `tickBudgetMicros` | `500` | Server time per tick per dimension for updating loaded chunks, in microseconds. |
| `chunkIntervalTicks` | `100` | A loaded chunk is brought up to date at most once per this many ticks. |
| `farSnow` | `true` | Client only: snow and ice on far LoDs (Voxy), worked out from the server's weather. False leaves far terrain as the LoD mod stored it. |
