# Config reference

Generated from `core/.../SnowConfig.java` by `ConfigReferenceCheck`: do not edit by hand.
File: `config/winterexpansions.json` (comments allowed). Read when the server starts.

| Key | Default | What it does |
|---|---|---|
| `replaceVanillaSnow` | `true` | Stop vanilla's precipitation snow (ServerLevel.tickPrecipitation): this mod places all snow. Freezing and cauldron filling stay vanilla. |
| `replaceSereneSeasonsMelt` | `true` | Stop Serene Seasons' random snow melt (RandomUpdateHandler.meltInChunk); its ice melt stays. |
| `rateScale` | `0.1` | Snowfall speed against vanilla's 1 layer per 4096 snowing ticks per column (at randomTickSpeed 3). 0.1 = snow builds over a whole winter. |
| `meltScale` | `1.0` | Melt speed against Serene Seasons' melt_percent x melt_rolls of the sub-season. |
| `maxLayers` | `4` | Most snow layers on open ground (1-8). |
| `canopyMaxLayers` | `1` | Most snow layers on top of leaves (0-8). |
| `underTreeFactor` | `0.35` | Snowfall on the ground under leaves, as a share of open ground. |
| `driftStrength` | `0.5` | How much drifts change snowfall: each column gets 1 +- this (0 = flat). |
| `driftWavelength` | `24.0` | Typical drift size in blocks. |
| `tickBudgetMicros` | `500` | Server time per tick per dimension for updating loaded chunks, in microseconds. |
| `chunkIntervalTicks` | `100` | A loaded chunk is brought up to date at most once per this many ticks. |
