#!/bin/bash
# Film and photograph the app in a simulator while a finger uses it.
#   scripts/film.sh [iphone|ipad|duo-closed|duo-open] <takes> …       for example  scripts/film.sh iphone still-duck still-drive
# What the finger does is written in AppStore/film/takes/<takes>.txt. What comes out, for each take: <take>.mov, <take>.notes.json
# (what happened when) and pictures <name>.png, in ~/Library/Caches/quack-build/film/<device>. scripts/cut.sh makes films of them.
# It films the app from scripts/build.sh. DARK=1 dark mode. PORT, 8126: a local dashboard of its own for the films that pair.
set -u
cd "$(dirname "$0")/.." || exit 1
ROOT=$(pwd -P); DD="${QUACK_DD:-$HOME/Library/Caches/quack-build/$(echo "$ROOT" | shasum | cut -c1-10)}"
BUNDLE=$(cat Config/Local.xcconfig Config/Quack.xcconfig 2>/dev/null | sed -n "s/^QUACK_BUNDLE = //p" | head -1); APP="$DD/Build/Products/Debug-iphonesimulator/Quack.app"; TESTS="$DD/taps-build"; PORT=${PORT:-8126}
export QUACK_TEST_KEY=${QUACK_TEST_KEY:-$(cat "${TMPDIR:-/tmp}/quack-sim-$PORT/key" 2>/dev/null || openssl rand -hex 32)}
kind=iphone; case "${1:-}" in iphone|ipad|duo-closed|duo-open) kind=$1; shift;; esac
# iPhone Duo has two displays: 1 outside, 3 inside. No command opens it (Xcode 27.3): boot Quack-duo, choose it in Device Hub, and press
# Open or Closed under the picture. Open, it lies sideways; Rotate Right stands it up. Then film with STAY=1, or it is switched off afterwards.
case $kind in duo-closed) screen=(--display=1);; duo-open) screen=(--display=3);; *) screen=();; esac
[ $# -gt 0 ] || { echo "Which takes? $(ls AppStore/film/takes | sed 's/\.txt//' | xargs)"; exit 1; }
[ -d "$APP" ] || { echo "Build first: scripts/build.sh"; exit 1; }
OUT="$HOME/Library/Caches/quack-build/film/$kind"; TALK="$DD/film-talk-$kind"; mkdir -p "$OUT"; rm -rf "$TALK"; mkdir -p "$TALK"
for t in "$@"; do cp "AppStore/film/takes/$t.txt" "$TALK/" || exit 1; done
. scripts/slot.sh; mine=
bye() {
  [ -n "${camera:-}" ] && kill -INT "$camera" 2>/dev/null
  [ -n "${test:-}" ] && kill "$test" 2>/dev/null
  # Simulators outside the pool go off again, unless the caller goes on with it (STAY=1).
  [ -n "$mine" ] && [ -z "${STAY:-}" ] && xcrun simctl shutdown "$ID" >/dev/null 2>&1
  [ -f "$TALK/dashboard" ] && scripts/sim.sh "$PORT" stop >/dev/null
  give_slot
}
trap bye EXIT
now() { perl -MTime::HiRes=time -e 'printf "%.3f", time'; }

if [ -z "$(ls "$TESTS"/Build/Products/*.xctestrun 2>/dev/null)" ] || [ -n "$(find Taps -newer "$TESTS/built" 2>/dev/null | head -1)" ] || [ ! -f "$TESTS/built" ]; then
take_slot work 3
nice -n 10 xcodebuild build-for-testing -project Taps/Taps.xcodeproj -scheme Taps -destination 'generic/platform=iOS Simulator' -derivedDataPath "$TESTS" \
  -jobs 4 ARCHS=arm64 COMPILER_INDEX_STORE_ENABLE=NO > "$TALK/build.log" 2>&1 || { grep -E "error:" "$TALK/build.log" | sed "s|$ROOT/||g" | sort -u | head -20; exit 1; }
touch "$TESTS/built"; give_slot
fi
PLAN=$(ls "$TESTS"/Build/Products/*.xctestrun | head -1)

# HAVE_PLACE=1: whoever calls this keeps a place for several films in a row.
[ -n "${HAVE_PLACE:-}" ] || take_slot sims 3
case $kind in ipad) NAME="iPad Pro 13-inch (M5)";; duo-*) NAME="Quack-duo";; *) NAME="iPhone 18 Pro Max";; esac
ID=$(xcrun simctl list devices available | grep -F "$NAME (" | grep -oE "[0-9A-F-]{36}" | head -1); mine=1
[ -n "$ID" ] || { echo "There is no simulator called $NAME"; exit 1; }
xcrun simctl bootstatus "$ID" -b >/dev/null 2>&1
xcrun simctl ui "$ID" appearance "$([ -n "${DARK:-}" ] && echo dark || echo light)"; xcrun simctl ui "$ID" content_size large
# In this order: the simulator shows dots instead of the signal bars when the date comes in the same breath.
bar() { xcrun simctl status_bar "$ID" "$@"; sleep 1; }
bar clear; bar override --time 9:41 --batteryState discharging --batteryLevel 100 --cellularBars 4 --wifiBars 3; bar override --cellularMode active
bar override --time "$(date +%Y-%m-%dT09:41:00.000)$(date +%z | sed 's/..$/:&/')"
# A fresh app, so that nothing is remembered from the last time.
xcrun simctl uninstall "$ID" $BUNDLE >/dev/null 2>&1; xcrun simctl install "$ID" "$APP" || exit 1
for p in camera microphone photos-add speech-recognition; do xcrun simctl privacy "$ID" grant $p $BUNDLE >/dev/null 2>&1; done

# Plays the takes named. A busy Mac sometimes loses one on the way, so those that broke off are played again.
play() {
rm -f "$TALK"/*.{roll,rolling,cut,done,photo,photographed,need,ready} 2>/dev/null
env TEST_RUNNER_FILM="$TALK" TEST_RUNNER_FILM_TAKES="$*" TEST_RUNNER_QUACK_SIM="http://127.0.0.1:$PORT" TEST_RUNNER_QUACK_KEY="$QUACK_TEST_KEY" \
  xcodebuild test-without-building -xctestrun "$PLAN" -destination "id=$ID" -parallel-testing-enabled NO -only-testing:Taps/FilmTests > "$TALK/run.log" 2>&1 &
test=$!
# The film asks through files and goes on when it finds the answer.
while kill -0 $test 2>/dev/null; do
  for ask in "$TALK"/*.roll "$TALK"/*.cut "$TALK"/*.photo "$TALK"/*.need; do
    [ -e "$ask" ] || continue
    name=$(basename "${ask%.*}"); what=${ask##*.}; rm -f "$ask"
    case $what in
      roll)
        rm -f "$TALK/camera.log" "$TALK/$name.done"
        xcrun simctl io "$ID" recordVideo ${screen[@]+"${screen[@]}"} --codec h264 --mask ignored --force "$OUT/$name.mov" 2> "$TALK/camera.log" & camera=$!
        until grep -q "Recording started" "$TALK/camera.log" 2>/dev/null; do kill -0 $camera 2>/dev/null || break; sleep 0.01; done
        now > "$OUT/$name.start"; cp "$OUT/$name.start" "$TALK/$name.rolling";;
      cut)
        kill -INT "$camera"; wait "$camera" 2>/dev/null; camera=
        mv "$TALK/$name.notes.json" "$OUT/" 2>/dev/null; echo "$OUT/$name.mov"; : > "$TALK/$name.done";;
      photo) xcrun simctl io "$ID" screenshot ${screen[@]+"${screen[@]}"} --mask ignored "$OUT/$name.png" >/dev/null 2>&1; mv "$TALK/$name.fingers" "$OUT/" 2>/dev/null; echo "$OUT/$name.png"; : > "$TALK/$name.photographed";;
      need) scripts/sim.sh "$PORT" >/dev/null; : > "$TALK/dashboard"; : > "$TALK/$name.ready";;
    esac
  done
  sleep 0.02
done
wait $test; test=
grep -E "error: -\[|crashed|Testing failed:" "$TALK/run.log" | sed "s|$ROOT/||g" | sort -u | cut -c1-400 | head -20
grep -q "TREE" "$TALK/run.log" && { sed -n '/^TREE/,/^END/p' "$TALK/run.log" > "$OUT/tree.txt"; echo "what was on the screen: $OUT/tree.txt"; }
left=(); for t in "$@"; do grep -q "PLAYED $t \." "$TALK/run.log" || left+=("$t"); done
}
play "$@"
for try in 2 3; do [ ${#left[@]} -gt 0 ] && [ -z "${ONCE:-}" ] && { echo "Try $try: ${left[*]}"; play "${left[@]}"; }; done
[ ${#left[@]} -eq 0 ] || { echo "Not finished: ${left[*]}"; exit 1; }
