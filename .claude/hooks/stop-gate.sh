#!/usr/bin/env bash
# Stop: once src/ changed (.claude/.dirty, set by post-edit.sh), the turn ends only with STATE.md updated this session
# and the gate green. A failure is fed back to Claude (exit 2); after MAX_TRIES blocked stops the next one goes through
# and .dirty stays, so the next session starts with a warning.

# The gate's Gradle tasks: add this repo's test runs (a GameTest server, say); trim them when each try is too slow:
# "compileJava" only compiles. The hook's timeout in .claude/settings.json (900 s) must cover them.
GATE_TASKS="build"
MAX_TRIES=3

cd "$(dirname "$0")/../.." || exit 0
cat > /dev/null   # stdin JSON: stop_hook_active is not used, the .stop-tries counter bounds the loop
D=.claude
[ -f $D/.dirty ] || exit 0
problem= result= skip=

tries=$(cat $D/.stop-tries 2>/dev/null)
tries=${tries:-0}
if [ "$tries" -ge "$MAX_TRIES" ]; then
  rm -f $D/.stop-tries
  echo "{\"systemMessage\":\"Stop gate: let through after $MAX_TRIES failed tries; .claude/.dirty stays (unverified src/ changes).\"}"
  exit 0
fi

# STATE.md first: it is cheap, and a stale one should not cost a Gradle run
if [ ! -f STATE.md ]; then
  problem="STATE.md is missing: write it with the handoff skill (.claude/skills/handoff/SKILL.md)."
elif [ -f $D/.session-start ] && ! [ STATE.md -nt $D/.session-start ]; then
  problem="STATE.md was not updated this session: follow the handoff skill (.claude/skills/handoff/SKILL.md)."
fi

if [ -z "$problem" ]; then
  # a green run of every gate task after the last src/ edit already proves it
  ok=$D/logs/gradle-ok
  if [ "$ok" -nt $D/.dirty ]; then
    skip=1
    for t in $GATE_TASKS; do grep -qw -- "$t" "$ok" || skip=; done
  fi
  if [ -n "$skip" ]; then
    result="already green after the last edit: $(cat "$ok")"
  else
    result=$(bash $D/bin/gb $GATE_TASKS)
    rc=$?
    if [ $rc -eq 75 ]; then   # another Gradle or game run is going: its end wakes Claude, the next stop is gated
      echo "{\"systemMessage\":\"Stop gate skipped: another Gradle or game run is going; .claude/.dirty stays.\"}"
      exit 0
    fi
    [ $rc -eq 0 ] || problem=$result
  fi
fi

if [ -z "$problem" ]; then
  rm -f $D/.dirty $D/.stop-tries
  echo "{\"systemMessage\":\"Stop gate passed ($(printf '%s' "${result%%. Full log*}" | tr -d '"\\'))\"}"
  exit 0
fi
echo $((tries + 1)) > $D/.stop-tries
{
  echo "Not done yet (stop gate, try $((tries + 1)) of $MAX_TRIES):"
  printf '%s\n' "$problem"
} >&2
exit 2
