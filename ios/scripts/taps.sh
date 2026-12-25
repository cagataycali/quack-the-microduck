#!/bin/bash
# Tap through the app in a simulator, like a person would, and check on the dashboard what really happened.
#   scripts/taps.sh                       everything, some minutes
#   scripts/taps.sh DriveTests            one group
#   scripts/taps.sh DriveTests/testStop   one flow, well under a minute
# Prints only failures. Their pictures, and a report for Xcode, are kept in the folder it names.
# It runs the app from scripts/build.sh; CONFIG=Release takes that one (only TourTests works without the debug launch arguments).
# IPAD=1 uses an iPad, which it makes and deletes again. VERBOSE=1 prints everything.
# The dashboards are the real server with a simulated duck (port SIM, 8123) and with a pretend real one (ROBOT, SIM + 1);
# HAND (SIM + 70) lets a test take the first one away for a while.
set -u
cd "$(dirname "$0")/.." || exit 1
ROOT=$(pwd -P); HASH=$(echo "$ROOT" | shasum | cut -c1-10); DD="${QUACK_DD:-$HOME/Library/Caches/quack-build/$HASH}"
BUNDLE=$(cat Config/Local.xcconfig Config/Quack.xcconfig 2>/dev/null | sed -n "s/^QUACK_BUNDLE = //p" | head -1); APP="$DD/Build/Products/${CONFIG:-Debug}-iphonesimulator/Quack.app"
export QUACK_TEST_KEY=${QUACK_TEST_KEY:-$(openssl rand -hex 32)}
SIM=${SIM:-8123}; ROBOT=${ROBOT:-$((SIM + 1))}; HAND=${HAND:-$((SIM + 70))}; OUT="$DD/taps"; TESTS="$DD/taps-build"
[ -d "$APP" ] || { echo "Build first: scripts/build.sh"; exit 1; }
only=(); for t in "$@"; do only+=("-only-testing:Taps/$t"); done
mkdir -p "$OUT"; rm -rf "$OUT/result.xcresult" "$OUT/failures"
. scripts/slot.sh; made=
hand=
bye() { [ -n "$hand" ] && kill "$hand" 2>/dev/null; kill -CONT "$(cat "${TMPDIR:-/tmp}/quack-sim-$SIM/pid" 2>/dev/null)" 2>/dev/null; [ -n "$made" ] && xcrun simctl delete "$made" >/dev/null 2>&1; scripts/sim.sh "$SIM" stop >/dev/null; scripts/fake_robot.py "$ROBOT" stop >/dev/null; give_slot; }
trap bye EXIT

take_slot work 3
nice -n 10 xcodebuild build-for-testing -project Taps/Taps.xcodeproj -scheme Taps -destination 'generic/platform=iOS Simulator' -derivedDataPath "$TESTS" \
  -jobs 4 ARCHS=arm64 COMPILER_INDEX_STORE_ENABLE=NO > "$OUT/build.log" 2>&1 || { grep -E "error:" "$OUT/build.log" | sed "s|$ROOT/||g" | sort -u | head -20; exit 1; }
give_slot
PLAN=$(ls "$TESTS"/Build/Products/*.xctestrun | head -1)

take_slot sims 3
if [ -n "${IPAD:-}" ]; then
  made=$(xcrun simctl create "Quack-taps-ipad-$$" "iPad Pro 11-inch (M5)" com.apple.CoreSimulator.SimRuntime.iOS-27-2); ID=$made
else
  NAME="Quack-pool-$slot"; ID=$(xcrun simctl list devices | grep "$NAME (" | grep -oE "[0-9A-F-]{36}" | head -1)
  [ -n "$ID" ] || ID=$(xcrun simctl create "$NAME" "iPhone 18 Pro" com.apple.CoreSimulator.SimRuntime.iOS-27-2)
fi
xcrun simctl bootstatus "$ID" -b >/dev/null 2>&1
xcrun simctl ui "$ID" appearance "$([ -n "${DARK:-}" ] && echo dark || echo light)" >/dev/null 2>&1
xcrun simctl ui "$ID" content_size "${SIZE:-large}" >/dev/null 2>&1
xcrun simctl terminate "$ID" $BUNDLE >/dev/null 2>&1
xcrun simctl install "$ID" "$APP" || exit 1
for p in camera microphone photos-add speech-recognition; do xcrun simctl privacy "$ID" grant $p $BUNDLE >/dev/null 2>&1; done
scripts/sim.sh "$SIM" >/dev/null || { echo "The dashboard did not start"; exit 1; }
scripts/fake_robot.py "$ROBOT" --fast >/dev/null || { echo "The pretend robot did not start"; exit 1; }
python3 Taps/hand.py $HAND "${TMPDIR:-/tmp}/quack-sim-$SIM/pid" & hand=$!; disown

start=$(date +%s)
env TEST_RUNNER_QUACK_HAND="http://127.0.0.1:$HAND" TEST_RUNNER_QUACK_SIM="http://127.0.0.1:$SIM" TEST_RUNNER_QUACK_KEY="$(cat "${TMPDIR:-/tmp}/quack-sim-$SIM/key")" TEST_RUNNER_QUACK_ROBOT="http://127.0.0.1:$ROBOT" TEST_RUNNER_ROUNDS="${ROUNDS:-}" TEST_RUNNER_LOOK="${LOOK:-}" TEST_RUNNER_LOOK_ON="${LOOK_ON:-}" TEST_RUNNER_LOOK_ARGS="${LOOK_ARGS:-}" \
  xcodebuild test-without-building -xctestrun "$PLAN" -destination "id=$ID" -parallel-testing-enabled NO -test-timeouts-enabled YES -default-test-execution-time-allowance 120 -maximum-test-execution-time-allowance 900 -resultBundlePath "$OUT/result.xcresult" ${only[@]+"${only[@]}"} > "$OUT/run.log" 2>&1
ok=$?
[ -n "${VERBOSE:-}" ] && cat "$OUT/run.log"
grep -E "error: -\[|Restarting after|Testing failed:|crashed" "$OUT/run.log" | grep -v "Enough()" | sed "s|$ROOT/||g" | sort -u | cut -c1-400 | head -40
[ $ok = 0 ] || xcrun xcresulttool export attachments --path "$OUT/result.xcresult" --output-path "$OUT/failures" --only-failures >/dev/null 2>&1
grep -E "Executed [0-9]+ tests?" "$OUT/run.log" | tail -1 | sed 's/^[[:space:]]*//'
echo "$(( $(date +%s) - start )) seconds, $OUT"
exit $ok
