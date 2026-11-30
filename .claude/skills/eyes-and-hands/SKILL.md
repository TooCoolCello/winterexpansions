---
name: eyes-and-hands
description: Use to look at or use the running game from Claude Code - launch a dev client, screenshot blocks and terrain from chosen angles, inspect a block or screen as text, run commands, place and use blocks, reload resources after an asset edit. For checking a visual or in-game change live instead of guessing. Tools are mcp__eyes__* (or `python eyesandhands/mcp/eyes_mcp.py call <tool> '<json>'`).
---

# Eyes & Hands: see and use the running game

A dev-only bridge mod (`eyesandhands/`, copied from the casino repo) plus an MCP server. NeoForge only. The game runs
as the `clientEyes` run of `:neoforge:1.21.1`, in `neoforge/versions/1.21.1/run-eyes/`, in the background
(unfocused, behind other windows, never paused). That run alone loads the bridge; `runClient` and the GameTest server
never do, and `verifyNoEyes` (on `check`) fails if the release jar names it.

If the `mcp__eyes__*` tools are not loaded, the same tools run from a shell, with the `env` of `.mcp.json`'s `eyes`
entry exported first (`EYES_GAME_DIR`, `EYES_LAUNCH`, `EYES_BUILD`, `EYES_BUSY`, `EYES_SYNC`), plus
`CLAUDE_PROJECT_DIR=<this repo>` when the session is rooted elsewhere (gb cds there):
`python eyesandhands/mcp/eyes_mcp.py call <tool> '<json>'`.

## When to use it, and when not

- Use it for: "does the snow look right", a model or texture change, a block's state, what a command does. One
  change, one look.
- Use a GameTest or a core check for rules and numbers. This tool leaves nothing behind that a gate can run.
- One Gradle or game run at a time: while the game is up, `gb` answers BUSY (exit 75). Stop the game before a build,
  or use `game_restart`, which does stop, build, launch.

## The verify loop

1. `game_launch` (about 25 s after a build; an empty superflat `eyes_test`, creative, noon). It returns `ready:true`.
   Another save: put it in `run-eyes/saves/` and pass `world`.
2. Set the scene: `command` for cheats (`time set`, `weather`, `gamerule randomTickSpeed`, `season set`),
   `place_block` for anything a player places.
3. Look: `screenshot` with `orbit` (`{"block":[x,y,z],"distance":6,"yaw":180,"pitch":25}`), `hide_hud:true`.
   Yaw 0 looks south (+z), 180 north; pitch 90 looks down.
4. Check the result as text first (`block_info`, `log_tail`), then one `screenshot` for the look.
5. `game_stop` when done. A session left running blocks every build.

After an asset edit: `reload_resources` (it copies changed files from `neoforge/src/main/resources` to the build's
resources, reloads, and returns when the reload is finished). After a Java edit: `game_restart` (`fresh:false` keeps
what was built in the world).

## Not wired here

- Multiplayer sessions (`game_launch {"clients": N}`): they need `runServer -PeyesServer` with the bridge, which this
  build does not have yet. Port it from the casino's `build.gradle` (search `eyesServer`) when two players are needed.
- The camera rig (`cam_*`) runs client-side and should work, but has not been tried here. Its roulette `track` is
  casino-only.

## Token tips

- Text before pictures. `block_info` costs a few hundred tokens; a 960x540 screenshot costs far more. Screenshot only
  what has to be judged by eye.
- Small first. Default is 960 wide. Use `width: 480` for "is it there at all", `crop: [x, y, w, h]` (GUI pixels) for
  one part. `width: 0` (1920) only when a pixel-level judgement needs it.
- Motion: `screenshot_sequence`, not a row of screenshots. It answers with numbers first (`motion.per_step`,
  `changed_pct`, `box`) and ONE contact sheet. Read the numbers; open the sheet only to judge the look.
- One sheet per round: when comparing shots, measure in code and view one combined image (lean-visual-iteration).
- Screenshots are files in `neoforge/versions/1.21.1/run-eyes/eyes/shots/`; name them (`name`) and give the user
  full paths.

## Things to know

- Coordinates on screen are GUI-scaled pixels (480x270 at the default 1920x1080 window, scale 4).
- Camera arguments move the player (flying).
- A screen that draws its own widgets can answer `screen_inspect` with named regions: a public
  `Map<String, Object> eyesInspect()` (shape in `eyesandhands/src/main/java/dev/eyesandhands/EyesInspectable.java`).
  Never import anything from the bridge in mod code: it never ships.
- A texture experiment made straight in the build's resources is not undone by the sync (it copies sources that are
  newer or differ in size): copy the original back, or stop the game and run `gb processResources`.
- `attack_block` breaks at once in creative; a survival break is not held.
- Never judge a sound from here: the run's master volume is 0, and sounds are the user's to judge.
- The window is 1920x1080 and stays behind other windows. Never bring it to the front or use the user's mouse or
  keyboard.
