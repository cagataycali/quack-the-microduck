#!/bin/bash
# Touch the app in an emulator like fingers would, and check on the dashboard what really happened.
#   scripts/taps.sh                          every test in app/src/androidTest
#   scripts/taps.sh DriveTests               one class
#   scripts/taps.sh DriveTests#twoThumbs     one test; several with commas between them
#   scripts/taps.sh unit                     instead the tests of the app that need no phone (app/src/test)
#   BUILD=1 scripts/taps.sh                  only builds them, without an emulator
# SHOTS=<folder> keeps a picture of the screen for every test that failed.
# SIZE=old or tablet takes that emulator. It runs the debug app of this checkout against the real server with a simulated
# duck and with a pretend real one (ios/scripts/fake_robot.py), which it starts and stops.
set -u
cd "$(dirname "$0")/.." || exit 1
SCRIPTS=$(pwd -P)/scripts; IOS=$(cd ../ios && pwd -P); L=$(mktemp)
if [ "${1:-}" = unit ]; then
  . scripts/env.sh; . scripts/slot.sh; take_slot gradle 2; trap give_slot EXIT
  rm -f app/build/test-results/testDebugUnitTest/*.xml
  nice -n 10 ./gradlew :app:testDebugUnitTest --console=plain -q > "$L" 2>&1; ok=$?
  grep -vE "^$|^\s+at (java|jdk|org\.(junit|gradle)|kotlin)" "$L" | cut -c1-300 | head -40
  echo "$(cat app/build/test-results/testDebugUnitTest/*.xml 2>/dev/null | grep -c "<testcase") tests"; rm -f "$L"; exit $ok
fi
only=
for t in $(echo "${1:-}" | tr , ' '); do
  file=$(find app/src/androidTest -name "${t%%#*}.kt" | head -1); [ -n "$file" ] || { echo "No such test: $t"; exit 1; }
  only+="${only:+,}$(sed -n 's/^package //p' "$file" | head -1).$t"
done
. scripts/env.sh; . scripts/slot.sh
port=; hand=
# Ends what this run has started, and nothing else: other checkouts have dashboards too.
bye() {
  [ -n "$hand" ] && kill "$hand" 2>/dev/null
  if [ -n "$port" ]; then
    for p in $port $((port + 1)) $((port + 2)); do adb reverse --remove tcp:$p; done >/dev/null 2>&1
    kill -CONT "$(cat "${TMPDIR:-/tmp}/quack-sim-$port/pid" 2>/dev/null)" 2>/dev/null
    scripts/sim.sh $port stop >/dev/null 2>&1; "$IOS/scripts/fake_robot.py" $((port + 1)) stop >/dev/null 2>&1
    rm -rf "${TMPDIR:-/tmp}/quack-sim-$port" "${TMPDIR:-/tmp}/quack-fake-$((port + 1))"
  fi
  give_slot; rm -f "$L"
}
trap bye EXIT; trap 'exit 130' INT TERM HUP
take_slot gradle 2
nice -n 10 ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --console=plain -q > "$L" 2>&1 || { grep -E "^e: |error:|What went wrong|^> " "$L" | cut -c1-300 | head -30; exit 1; }
give_slot
[ -n "${BUILD:-}" ] && { echo "Built"; exit 0; }
. "$SCRIPTS/emu.sh"; trap bye EXIT
take_emu "${SIZE:-phone}" || exit 1
# Only now: the wait for an emulator can be long, and dashboards that wait with it slow everybody down.
# Nobody else has this emulator now, so nobody else counts from the same number. What answers there already is not ours.
free=$((10300 + (${ANDROID_SERIAL#emulator-} - 5554) * 5))
while nc -z 127.0.0.1 $free || nc -z 127.0.0.1 $((free + 1)) || nc -z 127.0.0.1 $((free + 2)); do free=$((free + 3)); done 2>/dev/null
port=$free; export QUACK_TEST_KEY=${QUACK_TEST_KEY:-$(openssl rand -hex 32)}
scripts/sim.sh $port >/dev/null || { echo "The private dashboard did not start"; exit 1; }
"$IOS/scripts/fake_robot.py" $((port + 1)) --fast >/dev/null || { echo "The pretend robot did not start"; exit 1; }
python3 "$SCRIPTS/hand.py" $((port + 2)) "${TMPDIR:-/tmp}/quack-sim-$port/pid" >/dev/null 2>&1 & hand=$!; disown
ID=$(sed -n 's/^quack.id=//p' gradle.properties)
adb shell "settings put system accelerometer_rotation 0; settings put system user_rotation 0; settings put system font_scale 1.0; cmd uimode night no; svc power stayon true
locksettings set-disabled true; wm dismiss-keyguard; cmd statusbar collapse; settings put secure immersive_mode_confirmations confirmed; settings put secure show_ime_with_hard_keyboard 1
pm uninstall $ID; pm uninstall $ID.test" >/dev/null 2>&1
adb install -g -t app/build/outputs/apk/debug/app-debug.apk 2>&1 | grep -iE "fail|error" && exit 1
adb install -g -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk 2>&1 | grep -iE "fail|error" && exit 1
# The dashboard only answers to the address it was started for, so the emulator's own loopback leads here.
for p in $port $((port + 1)) $((port + 2)); do adb reverse tcp:$p tcp:$p >/dev/null || exit 1; done
curl -sf -m 5 "http://127.0.0.1:$((port + 2))/wake" >/dev/null || { echo "The helper for the tests does not answer"; exit 1; }
start=$(date +%s); at=http://127.0.0.1
adb shell am instrument -w -r ${only:+-e class "'$only'"} -e sim $at:$port -e key "$QUACK_TEST_KEY" -e robot $at:$((port + 1)) -e hand $at:$((port + 2)) "$ID.test/androidx.test.runner.AndroidJUnitRunner" > "$L" 2>&1
[ -n "${VERBOSE:-}" ] && cat "$L"
python3 - "$L" <<'P'
import re, sys
bad, n, now, stack = 0, 0, {}, []
for line in open(sys.argv[1], errors="replace"):
    m = re.match(r"INSTRUMENTATION_STATUS: (\w+)=(.*)", line)
    if m: now[m[1]] = m[2]; key = m[1]
    elif line.startswith("INSTRUMENTATION_STATUS_CODE:"):
        code = int(line.split(":")[1])
        if code <= 0: n += 1
        if code < 0 and code > -3: bad += 1; print("FAILED", now.get("class", "").split(".")[-1] + "#" + now.get("test", "")); print("\n".join(l for l in now.get("stack", "").split("\n")[:90])[:4000])
        now = {}
    elif line.startswith("INSTRUMENTATION_"): print(line.strip()[:300]) if "CODE: -1" not in line else None
    elif now and key == "stack": now["stack"] += "\n" + line.rstrip()
print(f"{n} tests, {bad} failed" if n else "The tests did not run"); sys.exit(1 if bad or not n else 0)
P
ok=$?
[ -n "${SHOTS:-}" ] && { mkdir -p "$SHOTS"; adb exec-out run-as "$ID" tar c -C files failed 2>/dev/null | tar x -C "$SHOTS" 2>/dev/null; }
[ $ok = 0 ] || adb logcat -b crash -d -v raw 2>/dev/null | grep -v "^$" | head -20 | cut -c1-250
echo "$(( $(date +%s) - start )) seconds"
# The next one may take pictures with this emulator.
adb shell "am force-stop $ID; pm uninstall $ID.test; cmd statusbar collapse" >/dev/null 2>&1
exit $ok
