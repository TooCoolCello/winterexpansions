#!/usr/bin/env bash
# Far snow in Voxy, end to end (D17, D19, D20): start the LoD rig on lod_test, start a new snow year (which clears the
# far snow), wait for a far snow pass that changes columns, quit. It leaves lod_test in a snowless early autumn. Nothing touches the keyboard or mouse: the client opens unfocused behind other windows.
#
#   bash tools/qa/lodcheck.sh            # LODCHECK_SECONDS=600 by default: the stall timeout once the game is up
#
# Exit 0: a pass after the new year changed columns. 1: none before the timeout. 2: the game did not start.
# The run's log: build/qa/lodcheck-<time>.log. The game quits in every case (trap).
set -u
cd "$(dirname "$0")/../.."
export EYES_GAME_DIR=neoforge/versions/1.21.1/run-lod EYES_LAUNCH="python -I tools/lodclient.py"
GAME_LOG=neoforge/versions/1.21.1/run-lod/logs/latest.log
OUT=build/qa/lodcheck-$(date +%Y%m%d-%H%M%S).log
LIMIT=${LODCHECK_SECONDS:-600}
mkdir -p build/qa

eyes() { timeout 600 python eyesandhands/mcp/eyes_mcp.py call "$@" >>"$OUT" 2>&1; }
trap 'eyes game_stop "{}"; echo "log: $OUT"' EXIT

echo "== launch $(date +%T)" >>"$OUT"
eyes game_launch '{"world":"lod_test","wait_s":420}'
if ! tail -1 "$OUT" | grep -q '"ready":true'; then
    echo "FAIL: the game did not get ready"
    exit 2
fi
seen=$(grep -ac "Voxy far snow:" "$GAME_LOG")   # passes before the change (the join pass) do not count
# A new snow year (late summer, then autumn) zeroes the year's totals, so every snowy far column must lose its snow:
# a real change whatever the save held. Snowing instead changes nothing once lod_test's far snow is at full depth.
eyes command '{"cmd":"season set late_summer"}'
eyes wait_ticks '{"ticks":40}'
for c in "season set early_autumn" "weather clear 12000"; do
    eyes command "{\"cmd\":\"$c\"}"
done

end=$((SECONDS + LIMIT))
while ((SECONDS < end)); do
    sleep 10
    line=$(grep -a "Voxy far snow:" "$GAME_LOG" | tail -n +$((seen + 1)) | grep -E "[1-9][0-9]* columns changed" | head -1)
    if [[ -n $line ]]; then
        echo "PASS: ${line#*Voxy far snow: }"
        grep -a "Voxy far snow:" "$GAME_LOG" >>"$OUT"
        exit 0
    fi
    if grep -aq "Voxy far snow is off\|far snow pass stopped" "$GAME_LOG"; then
        echo "FAIL: $(grep -am1 "Voxy far snow is off\|far snow pass stopped" "$GAME_LOG")"
        exit 1
    fi
done
echo "FAIL: no far snow pass changed columns in ${LIMIT}s"
grep -a "Voxy far snow:" "$GAME_LOG" >>"$OUT"
exit 1
