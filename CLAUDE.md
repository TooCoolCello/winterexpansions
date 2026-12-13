# Winter Expansions (NeoForge + Fabric 1.21.1)

Winter everywhere on top of Serene Seasons: deterministic snow buildup and drifts, staged lake ice, and far LoDs that show it. Mod id `winterexpansions`, Java packages `com.winterexpansions`, version in `gradle.properties`.
The owner is the user (GitHub TooCoolCello); the repo is private until release.

## Where things are

| What | Where |
|---|---|
| Where the last session stopped (read first) | `STATE.md` |
| Build commands, test environment, the QA gate | `docs/DEVELOPMENT.md` |
| How the code fits together | `ARCHITECTURE.md` |
| Every design decision, numbered D1, D2, ... (append only) | `DECISIONS.md` (the next number is the last heading + 1) |
| What each pass did, and what waits on the user | `PROGRESS.md` (newest at the bottom) |
| Bugs and limits we know of | `KNOWN_ISSUES.md` |
| Player-facing changes | `CHANGELOG.md` |
| Art rules, palettes, the art tools | `docs/ART.md` |
| Client checks and screenshots | `VISUAL_QA.md` |
| The page players read | `README.md` |

`DECISIONS.md`, `PROGRESS.md` and `KNOWN_ISSUES.md` grow large. Never read one whole: grep for the D number or the
word, then read that entry.

Layout (D1): `core/` (pure Java snow and ice maths, no `net.minecraft` imports, JUnit checks), `common/`
(Minecraft code shared by both loaders; `compat` holds each optional mod in its own class), `neoforge/`, `fabric/`
(thin loader glue). Stonecutter nodes per Minecraft version: `versions/<mc>/gradle.properties`; keep `1.21.1` active
when committing. Build from another session's cwd: `CLAUDE_PROJECT_DIR=<this repo> bash .claude/bin/gb` (gb cds to
`$CLAUDE_PROJECT_DIR` first).

## Tools: use these, do not work around them

Every tool below exists on this PC. Use the tool for its job instead of guessing or doing the job by hand.

| Job | Tool | How |
|---|---|---|
| Build, test | `gb` (the Gradle kit) | `bash .claude/bin/gb [tasks]`. See "Builds and handoff" |
| End a session | skill `handoff` | Writes `STATE.md`; the Stop hook enforces it |
| See or use the running game | Eyes & Hands: MCP `eyes` (`mcp__eyes__*`), skill `eyes-and-hands` | `game_launch`, `screenshot`, `screen_inspect`, `screen_click`, `place_block`, `reload_resources`, `game_stop`. One change, one look |
| Check a model without the game | MCP `modelshot` (`mcp__plugin_carson-toolkit_modelshot__check_model`, `render_model`) | After every block/item model or GeckoLib geo/animation change: check, render, look at the sheet |
| Real in-game look of a block (lighting, day and night) | skill `carson-toolkit:mcshot` | `node C:/Users/Carson/ClaudeProjects/mcshot/mcshot.mjs <scene.json>`; needs the `runMcshot` Gradle task |
| Check a texture | skill `carson-toolkit:texlint` | The hook runs it on every PNG written under `textures/`; whole folder: `~/ClaudeProjects/texlint/.venv/Scripts/python.exe ~/ClaudeProjects/texlint/texlint.py <dir> -c <family.toml>` |
| Draw pixel art | skill `pixel-art` (tools in `C:/Users/Carson/tools/pixelgen`) | Read its `critiques.md` first; draw 16x16 sprites as text grids |
| Paint sprite sets | MCP `aseprite` (`mcp__aseprite__*`), Aseprite Lua scripts in `tools/aseprite/` | One script per set; never hand-edit a PNG |
| Edit a model in Blockbench | MCP `blockbench` (`mcp__blockbench__*`) | Then modelshot |
| Read Minecraft or another mod's code | MCP `minecraft-dev` (`mcp__minecraft-dev__*`) | `search_minecraft_code`, `get_minecraft_source`, `decompile_mod_jar`. Check every API against the source, not memory |
| Porting, loaders, Gradle, mixins, GeckoLib | skill `minecraft-modding:minecraft-modding` | Before any version or loader change |
| A crash report or a long log | skill `mc-log-triage` | Filter by script before reading |
| Test a screen or a block's behaviour | skill `ui-test-text-first` | GameTest or a text dump first, screenshots last |
| Several rounds on a texture, icon or screenshot | skill `lean-visual-iteration` | Measure in code; one small sheet per round |
| A bug with an unclear cause | skill `caveman:investigate-first` | Before any edit |
| Broad code search, 1-2 file edits in large files, diff review | agents `cavecrew-investigator`, `cavecrew-builder`, `cavecrew-reviewer` | As the user's global CLAUDE.md says |
| One narrow decision over 20 or more items | skill `claude-x-jev` (presets `mod-side`, `item-tab`, `same-item` in `~/.claude/jev-presets/`) | `/jev-route`, then read only the unsure items |
| The Modrinth page, versions, uploads | MCP `modrinth` (`mcp__modrinth__*`) | Publishing needs the user's yes each time |
| The test server | MCP `pterodactyl` (`mcp__pterodactyl__*`) | Files, console, power. Never reinstall or delete without the user's yes |
| Client mods against server mods | `python C:/Users/Carson/ClaudeProjects/mc-server-tools/modsync.py` | Read-only report |
| IntelliJ (inspections, run configs) | MCP `idea` | Works only while IntelliJ is open |

If a tool in this table is missing in a session (not in the tool list, a failed MCP connection), say so at once and
name it. Do not replace it silently with guesswork.

## Testing

- Before every push: `gb test` and `gb runGameTestServer`, both green. After moving code, compile main AND test.
  After a model or texture drop, run the tests too.
- Rules and money: unit tests on `core` and GameTests. They must run the same code the server runs.
- Behaviour in game: a GameTest or a text dump first (`ui-test-text-first`). A look in the real game: Eyes & Hands.
  A check that must run again later: a scripted client run (see `docs/DEVELOPMENT.md`), never a manual step.
- Two real players: an Eyes & Hands multiplayer session (`game_launch {"clients": 2}`) once its server run is wired (not yet: D7).
- Art: the carson-toolkit hooks run texlint and modelshot on every texture and model written. Fix what they report
  before going on. This mod's texture families: `~/ClaudeProjects/carson-toolkit/plugin/hooks/texlint-families.json`.
- A public API change: bump its version in the docs and in code together.

## Builds and handoff (the Claude Code kit)

- Build only with `bash .claude/bin/gb [tasks]` (default `build`). Never call `./gradlew` directly: every
  `./gradlew <task>` in the docs means `gb <task>`. gb prints one OK line or only the errors, and refuses (exit 75)
  while another Gradle or game run of this repo is alive.
- Read `.claude/logs/gradle-last.log` only if gb's summary isn't enough.
- Follow the handoff skill (`.claude/skills/handoff/SKILL.md`, it writes `STATE.md`) before finishing. The Stop hook
  enforces it: once `src/` changed, a turn ends only with `STATE.md` updated and the gate green.
- One session per repo at a time. Use worktrees for parallel work, because the marker files are per repo.

## Hard rules (each one cost hours once)

- One Gradle or Minecraft run at a time. Before starting one, check that no JVM from the last is still alive (a
  `gradle-wrapper.jar` or `fml.modFolders=winterexpansions` process). Do not edit `src/` while a gate runs.
- Runs must not hang. Every scripted client run ends with a quit and has a stall timeout. Compare a run's expected
  length with the clock; say at once when a run stalls or fails. Background commands die at 2 h: split long gates.
- Stopping a background script does not kill its child processes. To abort a run, stop the script's bash PIDs and
  their gradlew and game JVMs (leave the Gradle daemons).
- QA never touches the user's mouse, keyboard or focus. Test clients open unfocused behind other windows; never
  drive the user's desktop to test.
- The loader live-reloads `run/config`: never edit it while a run is going.
- Line endings: keep each file's own. Never `sed -i` (Git Bash rewrites the file as LF). Use the Edit tool, and
  check that `git diff --stat` shows only the lines you meant.
- `/fill` over 32,768 blocks fails silently. Split big clears.
- Performance numbers swing 1.5-2x from run to run on this machine: compare A and B inside one run. Check the power
  plan first (the user's global CLAUDE.md).
- Dev-only code (Eyes & Hands, mcshot, test helpers) never ships: a build task fails `check` if the jar names it.
- Check every Minecraft or loader API against the decompiled source (`minecraft-dev`) before using it.

## How the user wants work done

- One item at a time: code, tests, a `DECISIONS.md` entry, a line in `CHANGELOG.md` (player-facing) and
  `PROGRESS.md`, then one commit named `<Pass>: <what changed> (Dnnn)` and a push to `origin master`.
- Fix clear bugs, crashes and leftovers directly, bugs first. Bring art, animation, camera feel and game design to
  the user first, as a short proposal or before/after screenshots, with a short A or B choice.
- The user often follows from a phone. Work unattended, show evidence (a test line, a sheet), keep questions short.
- Name screenshots and files for the user by their full absolute path.
- Shipped art must be better than "good enough". texlint passing is the floor, not the bar: the user judges the art.
- Never call a sound good: only the user judges sounds.
- The release jar (`build/libs/`): rebuild or copy it only when the user asks.
- Git: push over HTTPS (`gh` is git's credential helper; SSH fails here). Never force-push, rewrite history or
  delete branches or tags; never put a token in a file, URL or chat.
- Licence: MIT, copyright TooCoolCello, unless the user says otherwise.

## Art and UI: read before drawing anything

- `docs/ART.md` is the source of truth: the palette files, the light direction, the outline rule, sizes.
- Pixel art: only the ramps in the set's palette file. Light from the top left, coloured outlines, never black; no
  dithering, no anti-aliasing, alpha 0 or 255 only.
- A new look goes into `docs/ART.md` (or the design system) first, then into the code.
- In Java, draw screens with the mod's own UI helpers and palette roles, not raw colours.
- Python tools run with `tools/.venv/Scripts/python.exe`.

## Add these files when the mod needs them

| File | When |
|---|---|
| `CONFIG_REFERENCE.md` | The mod has config. Generate it from the config spec in a test, so the build fails when it is stale |
| `MATH.md` | Odds, drop rates or balance numbers. Tests cite it, so it describes the shipped game |
| `docs/API.md` | Other mods may call this mod. Versioned; a test keeps API-only code API-only |
| `PERFORMANCE.md` | A budget exists (tick time, draw cost). GameTests named `*staysinbudget` enforce it |
| `SOUND_CREDITS.md`, `docs/LISTENING_CHECKLIST.md` | The mod has sounds. The user picks them on a review page |
| `MODEL_CHANGES.md` | Models come from outside drafts and get changed on import |

## Decided by the user

- 2026-11-29 Multi-loader and multi-version (Stonecutter), every LoD mod in the end (D1, D5)
- 2026-11-29 Serene Seasons required (D3)
- 2026-11-29 Far LoDs show the exact snow, not a tint; close to live is enough (D5)
- 2026-11-29 Ice: no new textures, vanilla ice texture on all stages (D4)
- 2026-11-29 Private GitHub repo
- 2026-12-12 Packed paths are server-only: far LoDs show unpacked snow (D29)
