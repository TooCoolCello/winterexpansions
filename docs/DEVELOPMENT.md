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
