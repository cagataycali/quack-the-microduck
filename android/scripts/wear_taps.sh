#!/bin/bash
# Touch the watch app in an emulator like fingers would, with the demo flock.
#   scripts/wear_taps.sh [class or class#test]     such as WatchTaps#stopIsOnEveryScreen
# SHOTS=<folder> keeps the pictures of the tile. THEN=<script> runs in the same emulator afterwards.
cd "$(dirname "$0")/.." || exit 1
SCRIPTS=$(pwd -P)/scripts; L=$(mktemp)
. scripts/env.sh; . scripts/slot.sh; take_slot gradle 2; trap 'give_slot; rm -f "$L"' EXIT; trap 'exit 130' INT TERM HUP
nice -n 10 ./gradlew :wear:assembleDebug :wear:assembleDebugAndroidTest --console=plain -q > "$L" 2>&1 || { grep -E "^e: |error:|What went wrong|^> " "$L" | cut -c1-300 | head -30; exit 1; }
give_slot; . "$SCRIPTS/emu.sh"; take_emu watch || exit 1
ID=$(sed -n 's/^quack.id=//p' gradle.properties); out=wear/build/outputs/apk
adb shell "svc power stayon true; settings put system font_scale 1.0; pm uninstall $ID; pm uninstall $ID.test" >/dev/null 2>&1
for apk in $out/debug/wear-debug.apk $out/androidTest/debug/wear-debug-androidTest.apk; do adb install -g -t $apk 2>&1 | grep -iE "fail|error" && exit 1; done
# A watch that has just started greets first, over every app.
for _ in $(seq 60); do adb shell input keyevent HOME; adb shell dumpsys window 2>/dev/null | grep -q "mCurrentFocus.*sysui" && break; sleep 1; done; sleep 5
# One process for each test: the demo's ducks remember who has their controls.
only=${1:-}; bad=0; n=0
for file in wear/src/androidTest/kotlin/technology/tiny/quack/wear/*.kt; do
  class=$(basename "$file" .kt)
  for name in $(sed -n 's/.*@Test fun \([A-Za-z]*\)().*/\1/p' "$file"); do
    case "$class#$name" in "$only"*) ;; *) continue;; esac
    adb shell am instrument -w -e class "'$ID.wear.$class#$name'" "$ID.test/androidx.test.runner.AndroidJUnitRunner" > "$L" 2>&1; n=$((n + 1))
    grep -q "^OK (1 test)" "$L" && continue
    bad=$((bad + 1)); echo "FAILED $class#$name"; sed -n '/^1) /,/^FAILURES/p' "$L" | grep -vE "^$|^FAILURES|^\s+at (java|android|androidx|org\.junit|com\.android|kotlin)" | cut -c1-600 | head -12
  done
done
echo "$n tests, $bad failed"
[ -n "${SHOTS:-}" ] && for shot in quack-tile quack-tile-none; do adb pull /data/local/tmp/$shot.png "$SHOTS/" >/dev/null 2>&1; done
[ -n "${THEN:-}" ] && "$THEN"
adb shell "pm uninstall $ID.test; rm -f /data/local/tmp/quack-*.png" >/dev/null 2>&1
[ $n -gt 0 ] && [ $bad = 0 ]
