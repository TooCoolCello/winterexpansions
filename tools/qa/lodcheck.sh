#!/usr/bin/env bash
# Far snow in Voxy or Distant Horizons, end to end (D17, D19, D20, D21): start the LoD rig on lod_test, start a new snow
# year and snow a little, wait for a far snow pass that changes columns, quit. It leaves lod_test in early winter with thin snow. Nothing touches the keyboard or mouse: the client opens unfocused behind other windows.
#
#   bash tools/qa/lodcheck.sh            # LODCHECK_SECONDS=600 by default: the stall timeout once the game is up
#   LOD=dh bash tools/qa/lodcheck.sh     # the same with Distant Horizons instead of Voxy (D21)
#
# Exit 0: a pass after the new year changed columns. 1: none before the timeout. 2: the game did not start.
# The run's log: build/qa/lodcheck-<time>.log. The game quits in every case (trap).
set -u
cd "$(dirname "$0")/../.."
LOD=${LOD:-voxy}
export EYES_GAME_DIR=neoforge/versions/1.21.1/run-lod EYES_LAUNCH="python -I tools/lodclient.py -Plod=$LOD"
if [[ $LOD == dh ]]; then NAME="Distant Horizons"; else NAME="Voxy"; fi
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
seen=$(grep -ac "$NAME far snow:" "$GAME_LOG")   # passes before the change (the join pass) do not count
# A new snow year (late summer, then autumn) zeroes the year's totals, then a short fast snow (about 3 layers) gives the
# new year thin snow. Whatever the save held, a far snow pass must change columns: a snowy save loses its snow to the new
# year, a snowless one gains the thin snow. Snowing alone changes nothing once the far snow is at full depth (D20), and
# the new year alone changes nothing in a snowless save (a fresh Distant Horizons world, D21).
eyes command '{"cmd":"season set late_summer"}'
eyes wait_ticks '{"ticks":40}'
for c in "season set early_autumn" "season set early_winter" "weather rain 12000" "gamerule randomTickSpeed 1000"; do
    eyes command "{\"cmd\":\"$c\"}"
done
eyes wait_ticks '{"ticks":400}'
for c in "gamerule randomTickSpeed 3" "weather clear 12000"; do
    eyes command "{\"cmd\":\"$c\"}"
done

end=$((SECONDS + LIMIT))
while ((SECONDS < end)); do
    sleep 10
    line=$(grep -a "$NAME far snow:" "$GAME_LOG" | tail -n +$((seen + 1)) | grep -E "[1-9][0-9]* sections written" | head -1)
    if [[ -n $line ]]; then
        echo "PASS: ${line#*$NAME far snow: }"
        grep -a "$NAME far snow:" "$GAME_LOG" >>"$OUT"
        exit 0
    fi
    if grep -aq "$NAME far snow is off\|far snow pass stopped" "$GAME_LOG"; then
        echo "FAIL: $(grep -am1 "$NAME far snow is off\|far snow pass stopped" "$GAME_LOG")"
        exit 1
    fi
done
echo "FAIL: no far snow pass changed columns in ${LIMIT}s"
grep -a "$NAME far snow:" "$GAME_LOG" >>"$OUT"
exit 1
