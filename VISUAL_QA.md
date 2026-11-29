# Visual QA

Every check below was made in a real client. Screenshots land in `run-eyes/eyes/shots/` (Eyes & Hands) or
`run/screenshots/`; the sheets used for review are in `run/screenshots/evidence/`.

How to look, cheapest first:

1. State as text: a GameTest, or `screen_inspect` / `block_info` (Eyes & Hands). Skill `ui-test-text-first`.
2. A model without the game: modelshot `check_model`, then `render_model`, and look at the sheet.
3. The live game: Eyes & Hands `screenshot` (set `orbit`, `hide_hud`), `screenshot_sequence` for motion.
4. Real lighting by day and night: mcshot with a scene file.
5. One combined, labelled sheet per round for the user (skill `lean-visual-iteration`), named by its full path.

Check every screen at GUI scale 2, 3, 4 and auto, and at 1920x1080 and 2560x1440.

## Scripts and scenes

| Script or scene | What it covers |
|---|---|
| (path) | (screens, blocks, states) |

## Issues found and their status

Severity: **(!)** wrong or broken, (·) cosmetic.

| # | Area | Finding | Sev. | Status | Evidence |
|---|---|---|---|---|---|
| V01 | (area) | (what was wrong) | (!) | (Fixed: how, Dn / Open) | (sheet path) |
