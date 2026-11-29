#!/usr/bin/env bash
# SessionStart: start the session clock the Stop gate compares STATE.md with, and put STATE.md in context.
cd "$(dirname "$0")/../.." || exit 0
cat > /dev/null
touch .claude/.session-start
rm -f .claude/.stop-tries
if [ -f .claude/.dirty ]; then
  echo "WARNING: the last session ended with unverified changes under src/ (.claude/.dirty): run the gate before building on them."
fi
if [ -f STATE.md ]; then
  echo "== STATE.md (the last session's handoff) =="
  cat STATE.md
else
  echo "No STATE.md yet: create one (handoff skill, .claude/skills/handoff/SKILL.md) before finishing."
fi
exit 0
