# Winter Expansions: development

## Building from source

Claude Code sessions run every task through `bash .claude/bin/gb <task>` (one OK line or only the errors; the full
log in `.claude/logs/gradle-last.log`). By hand, `gradlew <task>` does the same.

```
gradlew build                 # compile + unit tests + jar (build/libs)
gradlew test                  # unit tests only
gradlew runGameTestServer     # in-game tests
gradlew runClient             # play
gradlew runServer             # dedicated server (run/)
gradlew :neoforge:1.21.1:runClientEyes   # the Eyes & Hands client; started by the MCP tool game_launch, not by hand
```

Add a line here for every run or task the build gains, with what it is for.

Python tools: `tools/.venv/Scripts/python.exe` (make it with `uv venv tools/.venv`; list the packages here).

## Test environment

| Folder | Used by | Notes |
|---|---|---|
| `run/` | `runClient`, `runServer` | The user's own test world. Scripts do not touch it |
| `neoforge/versions/1.21.1/run-eyes/` | `runClientEyes` | Eyes & Hands: superflat `eyes_test`, creative, noon. Unfocused, behind other windows |
| `neoforge/versions/1.21.1/run-gametest-srm/` | `runGameTestServerSrm` | The GameTests with SRM + Kiwi in its `mods`; fails on a missed SRM mixin. Run after touching SRM compat or updating SRM |
| `neoforge/versions/1.21.1/run-perf/` | `runServerPerf` | Perf run: fresh fixed-seed world each run, SRM + Kiwi in its `mods` |
| `build/qa/` | scripted runs | One log per run |

- One Gradle or Minecraft run at a time. While a game runs, gb answers BUSY (exit 75).
- The loader live-reloads `run/config`: never edit it while a run is going.
- Optional mods for compatibility tests go in their own run folder and run config, never in `run/mods`.

## Seeing and using the game (Eyes & Hands)

MCP server `eyes` (`.mcp.json`), skill `eyes-and-hands`, source in `eyesandhands/`. The verify loop:

1. `game_launch` (about 25 s). Multiplayer sessions are not wired in this build yet (D7).
2. Set the scene: `command` for cheats, `place_block` for anything a player places (a multi-block needs it;
   `/setblock` makes one cell).
3. Look: `screenshot` with `orbit` and `hide_hud`; `screen_inspect` for a screen as text; `screen_click` by label.
4. After an asset edit: `reload_resources`, then look again. After a code edit: `game_restart`.
5. `game_stop` before any build.

Without the MCP tools: `python eyesandhands/mcp/eyes_mcp.py call <tool> '<json>'`.

Traps in this repo:
- `game_restart` fails here: the MCP's shell has no JAVA_HOME for the build. Stop, `gb build`, then `game_launch` with
  `fresh:false`.
- `game_launch` sets noon and turns `doDaylightCycle` off, which moves and then freezes the Serene Seasons clock. Turn the
  gamerule back on before a seasons run; never use `/time set` there (it jumps the season).
- Snow over a whole year in a few minutes: `run-eyes/config/sereneseasons/seasons.toml` `sub_season_duration = 1` and
  `run-eyes/config/winterexpansions.json` `rateScale` 0.8 (both outside git; edit only while the game is stopped), then
  `/weather rain` and `/tick sprint`. Check results with a region-file dump before screenshots.

## Perf run (dev only, D12)

`gb :neoforge:1.21.1:runServerPerf` (about 3 minutes). First `powercfg /getactivescheme`: if the PC is throttled, see the
user's global rules. A dedicated server with no players loads the square in `neoforge/src/perf/scenario.json`, times ours,
vanilla precipitation, Serene Seasons' melt and Snow Real Magic in the same ticks per season, plus our catch-up per loaded
chunk, writes `neoforge/versions/1.21.1/run-perf/perf-results.txt` (microseconds per tick) and halts. Nothing touches the
keyboard or mouse. Compare numbers within one run only (they swing 1.5-2x between runs).
`"iceAB": true` in the scenario times lake ice A/B (D25): chunks with an odd x + z skip the ice step, and each chunk
update is timed by its half. It changes "ours", so leave it off for the usual comparison.
`-PperfSplit` (D32) also times the calls inside each chunk update and the steps of the tick, adds a per-call table
to the results, and logs the server thread's stack whenever one of our ticks runs past 5 ms. The timer reads slow what
they time: use it to find where time goes, then take the numbers from a run without it.

## Far LoD client (dev only, D17)

Voxy needs a production NeoForge client (Roxy needs FFAPI, which cannot run under Loom). Through Eyes & Hands:

```
EYES_GAME_DIR=neoforge/versions/1.21.1/run-lod EYES_LAUNCH="python -I tools/lodclient.py"   python eyesandhands/mcp/eyes_mcp.py call game_launch '{"world":"lod_test","wait_s":360}'
```

Use the same two variables on every later `call` (`command`, `screenshot`, `game_stop`). `tools/lodclient.py` runs
`gb :neoforge:1.21.1:lodClientMods` first (it fills `run-lod/mods`), then starts the game from ATLauncher's NeoForge
21.1.263 libraries. Its test world is superflat. Voxy picks its level of detail by size on screen: judge far snow at the
normal field of view (a narrow `fov` shows finer levels than a player sees). Our snow updater clears snow placed by
command out of season while the player is near; tp away after building a test. Voxy is all rights reserved: its jar stays
in `run-lod/mods` (gitignored), never in the repo or the mod.

The repeatable check: `bash tools/qa/lodcheck.sh` starts the rig on `lod_test`, makes it snow fast (early winter, rain,
`randomTickSpeed 1000`), waits up to `LODCHECK_SECONDS` (600) for a far snow pass that changes columns, prints PASS or
FAIL with the pass's log line, and quits the game in every case. Log in `build/qa/`.

Distant Horizons instead of Voxy (D21): `-Plod=dh` on `lodclient.py` (`EYES_LAUNCH="python -I tools/lodclient.py -Plod=dh"`)
puts DH 3.4.1 in `run-lod/mods` in place of Voxy and its helpers; the two never load together. The check:
`LOD=dh bash tools/qa/lodcheck.sh`. DH builds its far data on first join, which takes minutes on a new save; the check
leaves `lod_test` in early winter with thin snow.

## Art checks

- The carson-toolkit hooks run texlint on every PNG written under `textures/` and `modelshot check` on every model.
- A model change: `check_model`, `render_model` (front `north` for vanilla-style blocks; say here if this mod's
  furniture faces `south`), look at the sheet, then `gb build`.
- Whole mod: `~/ClaudeProjects/texlint/.venv/Scripts/python.exe ~/ClaudeProjects/texlint/texlint.py
  src/main/resources/assets/winterexpansions/textures -c <family.toml> --sheet review/texlint.png`. `review/` is gitignored.
- In-game look with real lighting: `node C:/Users/Carson/ClaudeProjects/mcshot/mcshot.mjs <scene.json>`.

## QA helpers and the gate

The gate is what must be green before a push: `gb test` and `gb runGameTestServer`. The Stop hook runs
`GATE_TASKS` (`.claude/hooks/stop-gate.sh`) at the end of every turn that changed `src/`.

- A GameTest for every rule, every money path and every hostile-client case (a payload a real client would not send).
- Performance budgets as GameTests named `*staysinbudget`; compare A and B inside one run.
- A scripted client run for a check that must repeat: every script ends with a quit and has a stall timeout; its
  log goes to `build/qa/`. The casino's `tools/qa/regress.sh` is the model.
- A long gate is split so no stage runs over 2 hours, and it does not stop at a failed stage: read every stage's
  result.

## Releasing

1. `gb build runGameTestServer` green; `CHANGELOG.md` has the version and the date.
2. The jar is `build/libs/winterexpansions-<version>.jar`. A build task proves no dev-only mod is in it.
3. The Modrinth page and version through the `modrinth` MCP server, only on the user's yes. The description comes
   from `README.md`.
4. Tag the commit. Never move or delete a tag.

## Documents

`CLAUDE.md` (rules for Claude sessions), `STATE.md`, `ARCHITECTURE.md`, `DECISIONS.md`, `PROGRESS.md`,
`KNOWN_ISSUES.md`, `CHANGELOG.md`, `VISUAL_QA.md`, `docs/ART.md`.
