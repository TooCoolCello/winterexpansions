# Eyes & Hands

A development tool: lets Claude Code (or any program on this computer) see and use a running Minecraft client.
It never ships. Two parts:

- **The bridge**, a client mod (`src/`, mod id `eyesandhands`, NeoForge 21.1, Minecraft 1.21.1): an HTTP server inside
  the game on `127.0.0.1`, random port, random token.
- **The MCP server**, `mcp/eyes_mcp.py` (Python 3, standard library only): maps MCP tools to the bridge, starts and
  stops the game, reads its log, copies changed resources before a reload.

## Safety

- The bridge starts only when all of these hold: a client, not a production game (`FMLEnvironment.production`), and
  the JVM has `-Deyesandhands.enabled=true`. A production game also needs `-Deyesandhands.production=true` (the
  far LoD client, `tools/lodclient.py`: Voxy runs only in a production NeoForge game).
- It binds to `127.0.0.1`. Every request needs the `X-Eyes-Token` header and a `Host` of `127.0.0.1` or `localhost`.
  The token is new on every start and is written to `<game dir>/eyesandhands.json` with the port and the pid; the file
  is removed when the game closes.
- The host project must keep it out of its release jar. Here the root build's `verifyNoEyes` task fails `check` if
  the jar names it.

## The bridge's routes

`POST /<route>` with a JSON object. An error is `{"error": "..."}` with status 400 (the caller's mistake), 401, 403,
404 or 500.

| Route | Arguments | Thread |
|---|---|---|
| `status` | none | client |
| `screenshot` | `name`, camera arguments, `hide_hud`, `width`, `crop` (GUI pixels), `settle_frames` | end of a rendered frame |
| `screenshot_sequence` | `name`, `frames`, `every_ticks` or `every_ms`, `width` (one frame), `crop`, `columns`, `heatmap`, `hide_hud` | ends of rendered frames; the sheet is put together on the caller's thread |
| `camera_set` | `orbit` or `pos` + `look_at` or `yaw`/`pitch` | server (teleport), then client |
| `command` | `cmd` | server |
| `reload_resources` | none; answers when the reload has finished | client |
| `stop` | none | client |
| `block_info` | `pos`, `max_chars` | server |
| `screen_inspect` | `filter` | client |
| `container_slots` | `all` | client |
| `use_block`, `attack_block` | `pos`, `face`, `sneak` | server (the move), then client |
| `place_block` | `item`, `pos`, `face` | server, then client |
| `give_item`, `select_hotbar` | `item`, `count`, `slot` | server / client |
| `screen_click` | `label` or `x`, `y`; `button`; `force` (an occluded region) | client |
| `screen_type`, `key_press` | `text`, `clear`, `enter` / `key`, `mods` | client |
| `close_screen`, `wait_ticks` | `ticks` | client |
| `cam_load` | `path` (the path's JSON) | client |
| `cam_goto` | `t`, `settle_frames` | client, then whole frames |
| `cam_play` | `start_t`, `end_t`, `wait`, `countdown_ticks`, `hold_last` | client; with `wait` it answers when the play ends |
| `cam_stop`, `cam_status` | none / `wheel` (a roulette table's block: adds the ball) | client |
| `hud`, `fov`, `fps_limit` | `hidden` / `value` or null / `value` | client |
| `walk_to` | `pos` or `path`, `sprint`, `timeout_ticks`; answers at once | client, then a tick at a time |
| `walk_status` | `stop` | client |
| `look_at` | `pos`, or `yaw` and/or `pitch`; `ticks`; answers at once | client, then a tick at a time |

The camera is the player, flying. Yaw 0 looks south (+z), 180 north; pitch 90 looks down. Screen coordinates are
GUI-scaled pixels everywhere.

## Tools

`game_launch`, `game_stop`, `game_status`, `game_restart`, `screenshot`, `screenshot_sequence`, `camera_set`, `command`, `reload_resources`,
`log_tail`, `block_info`, `screen_inspect`, `container_slots`, `use_block`, `attack_block`, `place_block`, `give_item`,
`select_hotbar`, `screen_click`, `screen_type`, `key_press`, `close_screen`, `wait_ticks`, and the camera rig's `cam_load`, `cam_goto`,
`cam_play`, `cam_stop`, `cam_status`, `hud`, `fov`, `fps_limit`, `world_freeze`, `preload`, and the actors' `walk_to`, `walk_status`,
`look_at`. Each tool's description and schema are in `mcp/eyes_mcp.py` (`TOOLS`). Without MCP:

```bash
python eyesandhands/mcp/eyes_mcp.py call game_launch
python eyesandhands/mcp/eyes_mcp.py call screenshot '{"name":"look","orbit":{"block":[0,-60,6],"distance":4}}'
python eyesandhands/mcp/eyes_mcp.py selftest
```

## Multiplayer sessions

`game_launch {"clients": N}` (1 to 4) starts a dedicated server with the bridge, then N clients that join it one after
another. Each member is its own JVM, game directory and bridge (its token file in its game directory): `a` in
`EYES_GAME_DIR` (`run-eyes`), `b` to `d` beside it (`run-eyes-b` ...), the server in `EYES_SERVER_DIR` (`run`, started
by `EYES_SERVER_LAUNCH`, `runServer -PeyesServer`; the clients join `EYES_JOIN`, `localhost:25565`). Every tool takes
`client`.

The server's bridge (`ServerEyes`) has `status`, `command` (`cmd`, `player`: as that player; none: as the server),
`block_info`, `teleport` and `stop`. A client's bridge started with `-Deyesandhands.server=<that token file>` sends
it what needs the server (`ServerSide`): commands as its player, block data, camera moves. The server makes each
player who joins creative, flying (a client is ready once it flies) and an operator until they leave.

A shooting session (the trailer's): `game_launch {"clients": N, "camera": true, "world": "trailer_set", "world_from":
"run-trailer/saves/trailer_set"}` adds a camera client, member `cam`, started last: its game directory is
`EYES_CAM_DIR` (`run-trailer`: Iris and the shader packs), its window 1920x1080, its player `Camera`
(`-PeyesName=Camera`), which the server's bridge makes a spectator: no other client draws it, and it draws no body of
its own. The actors' windows are 854x480 unless `window` says otherwise. `world_from` copies that save to the
server's folder as `world` first (`fresh: false` keeps the copy from last time); only a folder that is such a copy
(`eyes_copy.txt` in it) is ever replaced, and the original is never changed.

## The camera rig

A camera that flies a path on its own (`Cam`, `CamPath`, `mixin/CameraMixin`): the player stays where they are and is
drawn like any other. The mixin runs at the end of `Camera.setup` with priority 2000, after the host mod's own camera
mixin, so the rig wins over a table's play camera; the field of view is set last in `ViewportEvent.ComputeFov`. Time
is client ticks since the play started plus the frame's partial tick, so the motion is smooth at any frame rate and
in step with the game's 20 ticks a second.

- `cam_load {"path": "trailer/paths/<shot>.json"}` (the tool reads the file; or the JSON itself) checks a path and
  returns its duration and bounds. `cam_goto {"t": 2.5}` stands the camera at that time (then `screenshot` without
  camera arguments takes that frame). `cam_play` flies it and, with `wait` (default), answers with the play's frames:
  `frames`, `avg_ms`, `worst_ms`, `over_25ms`, `over_50ms`, `worst_step_blocks`, `wall_s`. `cam_stop` gives the
  camera back. `preload` visits the path first so its chunks are built; `world_freeze` stops time, weather and random
  ticks; `fps_limit {"value": 60}` for takes; `hud {"hidden": true}` is F1 plus any open screen.
- A path is `{"keyframes": [...]}`; other keys are ignored (`_doc`). A keyframe: `t` (seconds, rising),
  `pos` [x, y, z], `yaw`, `pitch`, `roll`, `fov`; one left out keeps the keyframe before's. `ease` shapes the segment
  that starts at its keyframe: `smooth` (default, starts and stops at the keyframes), `linear` (passes a keyframe at
  speed), `in`, `out`, `inout`.
- `pos` runs through a centripetal Catmull-Rom spline; `yaw` (the shortest way round), `pitch`, `roll` and `fov`
  through a Catmull-Rom spline over time.
- `look_at` [x, y, z]: the keyframe looks at that point. Between two such keyframes the camera stays on the point;
  next to a free keyframe the look blends in or out.
- `orbit` {`centre`, `radius`, `height`, `angle`, `look_offset`}: the segment to the next keyframe circles the
  centre. `angle` [start, end] is where the camera stands as seen from the centre (0 south of it, 90 west, 180 north;
  the end may be more than 360 away); `radius` and `height` (above the centre) are a number or [start, end]. Both
  keyframes take their `pos` from the orbit.
- `track` {`wheel` [block], `offset`, `blend`} in an orbit: the angle follows the roulette ball of the table at that
  block, plus `offset` degrees, blended in from the keyframed angle over the first `blend` seconds the ball is there.
  The bridge reads the ball from the host mod's own renderer by reflection (`RouletteRenderer.ball`, `rotor`,
  `wheelCentre` and `AnimClock.now`: what the mod draws that frame), so the mod has no code for it. Without a ball
  the keyframed angle plays. `cam_status {"wheel": [x, y, z]}` gives the wheel's centre (the orbit's `centre`) and
  the ball's angle now.
- While the rig has the camera it sets the host mod's scripted-camera switch (`AutoTest.devCam`, by reflection), so
  a seated player is drawn whole instead of faded for the play view, and it draws no first-person hand. In another
  mod both reflections find nothing and the rig still flies.
- Chunks and entities load round the player, not the camera: keep the player within view distance of the path.

## Frame sequences

`screenshot_sequence` is for motion (a wheel, a reel, an animation): N frames of the current view at a fixed
interval on ONE contact sheet, each cell tagged with its number and time (`3 +10t`, `3 +214ms`), and the motion as
numbers in the answer: `motion.per_step` (the mean change of a pixel from each frame to the next, 0-255),
`changed_pct` (the share of the picture that moved) and `box` (where, in GUI pixels: pass it back as `crop`).
`heatmap: true` adds a last cell: where it moved, from red to white, over the dimmed first frame. Defaults are small
(8 frames, 240 px each, 4 a row: a sheet of about 970 x 280). The numbers and the sheet are made by `Sheet` (plain
Java, `SheetTest`).

## Screens that draw their own buttons

`screen_inspect` lists a screen's widgets. A screen that draws its buttons by hand adds one method, found by name:

```java
public Map<String, Object> eyesInspect() {
    return Map.of(
            "state", Map.of("phase", phase),
            "regions", List.of(Map.of("name", "Spin", "x", 300, "y", 240, "w", 60, "h", 16)));
}
```

`state` is a small map of what a test wants to read; each region has `name`, `x`, `y`, `w`, `h` in GUI pixels and
optionally `enabled` and `occluded`. `screen_inspect` returns both, and `screen_click {"label": "Spin"}` clicks a
region's centre. A region the screen marks `occluded: true` (something else of the screen lies over it and would take
the click) is listed with that flag, and `screen_click` refuses it by label unless `force` is true.
A screen that ships must not import `dev.eyesandhands.EyesInspectable` (the tool is absent in release); a dev-only
screen may implement it.

## The test world

With `-Deyesandhands.world=<save>` the first title screen opens that save. A missing one is created: superflat,
creative, cheats on, peaceful, seed 0, no daylight or weather cycle, no mob spawning. In `eyes_test` every join also
sets noon and clear weather and puts the player, flying, at `0.5 -60 0.5` facing south. `game_launch` deletes
`<game dir>/saves/eyes_test` first unless `fresh` is false; it deletes nothing else.

The launcher writes the run's own `options.txt` (no pause on lost focus, no first-run screens, master volume 0 on
first creation) and `config/fml.toml` (`earlyWindowControl = false`, which the unfocused window needs).

## Using it in another mod

1. Copy this folder into the project and add `include 'eyesandhands'` to `settings.gradle`. Outside a project that
   defines `neo_version`, `parchment_mappings_version` and `parchment_minecraft_version`, set them in `build.gradle`.
2. In the host's `build.gradle`: `evaluationDependsOn(':eyesandhands')`, add
   `eyesandhands { sourceSet(project(':eyesandhands').sourceSets.main) }` to `neoForge.mods`, and add a run with its own
   `gameDirectory` and the system properties `eyesandhands.enabled=true`, `eyesandhands.world`,
   `eyesandhands.background=true`. Set `loadedMods` on every other run so they leave it out.
3. Register `mcp/eyes_mcp.py` in `.mcp.json` and set its environment (see the top of that file): `EYES_LAUNCH`,
   `EYES_BUILD`, `EYES_BUSY`, `EYES_GAME_DIR`, `EYES_SYNC`.

`mixin/WindowMixin` (the unfocused window) is tied to this Minecraft version's `Window` constructor; on another
version, check its injection point first.

## For a shot: the host mod's tags off, the players by name (D383)

- `shoot_hide {"status": true, "tags": true, "cursors": true}` (on the client that films): what the casino mod draws
  over its tables in the world, which `hud` leaves. `status`: who sits and when it starts; `tags`: every hologram
  tag (those, hand totals, results, win pops); `cursors`: the players' cursor squares. True hides, false shows, left
  out stays. It sets the mod's dev switch `client.dev.Shoot.hide` by reflection; the mod reads it only in a dev run
  with `-Dletsgogambling.shoot=true`, which the `clientEyes` and `runServer -PeyesServer` runs set. Refused when the
  host mod has no such switch.
- `game_launch {"clients": 4, "names": ["Ace", "Jinx", "Duke", "Stax"], "camera_name": "Camera"}`: the session's
  players by name (a to d) instead of Eyes, EyesB, EyesC, EyesD. Each client gets `-PeyesName`; the server gets
  `-PeyesPlayers` and `-PeyesCamera` (`eyesandhands.players`, `eyesandhands.camera`), so its bridge knows the camera
  (a spectator), each player's start slot and whom to deop. `game_restart` keeps them.
- Forced outcomes are the host mod's own dev command, run through `command`: `lgg rig <x y z> <what>`
  (`trailer/hooks.md`).

## Actors that walk and turn their heads (D384)

- `walk_to {"pos": [x, y, z]}` or `{"path": [[x, y, z], ...]}`, `sprint` (false), `timeout_ticks` (200): the client's
  own player turns towards each waypoint, 18 degrees a tick at most, and walks there with its forward key mapping held
  in-process (`KeyMapping.setDown` every tick, no OS input); it walks only while the waypoint is within 50 degrees
  ahead, passes a waypoint on the way at 0.6 block and stops within 0.4 block of the last. It answers at once;
  `walk_status` gives `state` (`walking`, `arrived`, `timeout`, `stopped`), the waypoint, the distance, the ticks
  walked and the player's place; `walk_status {"stop": true}` ends a walk. A flying player comes down first
  (`camera_set` leaves a creative player flying); a seated one is refused. Walking pace is 4.3 blocks a second.
- Put the player's feet on or just above the floor before a walk (`camera_set` with the eye 1.62 above it): feet a
  hair inside a carpet's 1/16 block sink through it, and the next carpet then stops them.
- `look_at {"pos": [x, y, z]}` or `{"yaw": .., "pitch": ..}`, `ticks` (10): the player's view eases there
  (smoothstep), the short way round. In a seat it turns across the seat's front, never through its back, and the seat
  clamps it (the casino's seats: 105 degrees each side); the body stays. Refused during a walk.
- A seated turn does not show at a casino table: the mod draws a player on a table's stool with the head straight
  ahead whatever they look at (`HumanoidModelMixin`, D87). The player's yaw and pitch do change, on the server too.
  It shows standing and in a lounge chair.
- The maths (`Steer`: the yaw to a point, a tick's turn, the eased head turn) has no game in it: `SteerTest`.
