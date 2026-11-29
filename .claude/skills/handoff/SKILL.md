---
name: handoff
description: Use at the end of any session that changed code or assets, so the next session (often started from a phone) can resume without re-exploring. Writes STATE.md at the repo root; the Stop hook holds the end of a turn that changed src/ until STATE.md is fresh and the gate is green.
---

# Handoff: write STATE.md

Overwrite `STATE.md` at the repo root (never append). Keep it under 40 lines: facts and file paths only, no prose,
no history. The next session reads it first (the SessionStart hook prints it), often from a phone.

## Template

```markdown
# STATE (YYYY-MM-DD)

## Goal now
<one line>

## Build
<the last gb summary line of this session, verbatim>

## Done this session
- <what changed> (`path/or/Class`, Dnnn)

## Next up
1. <step>: start in `path/to/File.java` (or the class, script, asset)

## Traps & decisions
- <what the next session would trip on> (`path`)

## Open questions for Carson
- <question>
```

## Rules

- Durable design decisions go in the design docs (for example `DECISIONS.md`), not in
  STATE.md. STATE.md may point at them (Dnnn).
- Remove traps that no longer bite and questions Carson has answered.
- If Next up is empty, say what is waiting on Carson.
- Every step in Next up names the file or class to start in.
- Build is a gb line you saw this session (`bash .claude/bin/gb ...`); the Stop hook re-runs the gate itself, so do not
  run it again just for this section.
