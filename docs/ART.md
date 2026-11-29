# Winter Expansions: art rules

The source of truth for every texture, icon, model and screen. A new look is written here first, then drawn. The
user judges the art: passing the tools is the floor.

## Before drawing

1. Skill `pixel-art`: read its `critiques.md` (the user's taste; it wins over every rule here).
2. This file, then the palette file of the set you are drawing.
3. Look at 3 to 6 comparable references on one sheet. Vanilla textures for study are in
   `C:/Users/Carson/tools/pixelgen/refs/` (Mojang's: study them, never copy them into the mod).

## Pixel-art rules

- Only the ramps of the set's palette file. A colour that is not on a ramp is a bug.
- Light from the top left.
- Coloured outlines: a dark step of the material's own ramp, lighter on the lit side, darker on the shaded side.
  Never black.
- No dithering, no anti-aliasing. Alpha is 0 or 255 only.
- Size: items 16x16. Blocks 16x16 unless a decision says otherwise (name the D number here).
- 16x16 sprites are drawn as text grids (`pixel-art` skill: `grid.py`, `pixcheck.py`), not generated.

## Palettes

| Set | Palette file | texlint family |
|---|---|---|
| Item icons | `assets_in/items/palette.md` | (family TOML path) |
| (blocks, GUI, ...) | | |

A palette file lists each ramp by name, hex values from light to dark, and what the ramp is for.

## How sprites are made

- Each set is painted by one Aseprite Lua script in `tools/aseprite/` (or through the `aseprite` MCP server), never
  by hand-editing a PNG:
  `"E:\SteamLibrary\steamapps\common\Aseprite\Aseprite.exe" -b --script-param root=<repo> --script tools/aseprite/<set>.lua`
- Each set has a check script that fails on a wrong palette, size, alpha or edge, and writes a review sheet.
- texlint runs on every texture written (the carson-toolkit hook). Fix what it reports, or record in
  `DECISIONS.md` why the file is exempt and add the exemption to `texlint-families.json`.

## Models

- Blockbench sources (`.bbmodel`) live in `assets_in/`; the shipped JSON, OBJ or `.geo.json` is exported or
  generated from them.
- After every model or animation change: modelshot `check_model`, `render_model`, look at the sheet. Huge models:
  `huge: true`.
- Static shapes bake into chunk models (no cost per frame). Only moving parts go in a block entity renderer.
- Check the model in the game before calling it done: Eyes & Hands `screenshot`, or mcshot for day and night.

## Screens and HUD

- Screens are drawn with the mod's own UI helpers and named palette roles, never raw colours.
- Check each screen at GUI scale 2, 3, 4 and auto, at 1920x1080 and 2560x1440 (`VISUAL_QA.md`).
- A screen that draws its own widgets has an `eyesInspect()` method, so tests click by label.

## Review

One combined, labelled sheet per round (skill `lean-visual-iteration`), named for the user by its full absolute
path. Before and after side by side. The user's verdicts go into `pixel-art`'s `critiques.md` when they are about
taste, and into this file when they are about this mod.

## Sounds

Only the user judges sounds. Offer candidates on a review page; ship what the user picked; credit every source in
`SOUND_CREDITS.md`.
