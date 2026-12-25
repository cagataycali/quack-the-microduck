#!/bin/bash
# Pictures of the watch app in a watch simulator, at full size (Ultra 4: 422 × 514). Needs no phone beside it.
#   scripts/watch-shot.sh <screen[,screen…]> [folder] [-- extra launch arguments]
# Screens: home drive actions camera talk ducks enable, and unpaired (as on the first day). Build first: scripts/build.sh watch
# Shows the demo flock; the app plays the phone's part itself. More arguments are explained in QuackWatch/WatchStage.swift:
#   scripts/watch-shot.sh drive shots/watch -- -push 0.2,0.9
#   scripts/watch-shot.sh talk shots/watch -- -ask "What do you see?"
#   scripts/watch-shot.sh home shots/watch -- -near NO -demoScene fallen
#   scripts/watch-shot.sh home shots/watch -- -demo NO -dashboard http://127.0.0.1:8125 -token "$(cat <file>)"      scripts/sim.sh 8125 names the file
# SMALL=1 the smallest watch (SE 3, 40 mm). SIZE=AccessibilityL big text (also XXXL, AccessibilityM …). NAME=-walking added to the file's name.
# watchOS allows no other clock than the real one. WAIT=seconds before each picture (default 7). The simulator is made when it is missing and shut down at the end;
# KEEP=1 leaves it on for the next picture, for whoever holds a place in the pool already.
set -u
cd "$(dirname "$0")/.." || exit 1
ROOT=$(pwd -P); DD="${QUACK_DD:-$HOME/Library/Caches/quack-build/$(echo "$ROOT" | shasum | cut -c1-10)}"
screens=${1:?screen}; shift; out=shots/watch; [ $# -gt 0 ] && [ "$1" != "--" ] && { out=$1; shift; }; [ "${1:-}" = "--" ] && shift
BUNDLE=$(cat Config/Local.xcconfig Config/Quack.xcconfig 2>/dev/null | sed -n "s/^QUACK_BUNDLE = //p" | head -1).watchkitapp; APP="$DD/Build/Products/Debug-watchsimulator/QuackWatch.app"
[ -d "$APP" ] || { echo "Build first: scripts/build.sh watch"; exit 1; }
name=Quack-watch-ultra; type="Apple Watch Ultra 4 (49mm)"; tail=
[ -n "${SMALL:-}" ] && { name=Quack-watch-small; type="Apple Watch SE 3 (40mm)"; tail=-small; }
mkdir -p "$out"
if [ -z "${KEEP:-}" ]; then
  . scripts/slot.sh; take_slot sims 3
  trap 'xcrun simctl shutdown "$ID" >/dev/null 2>&1; give_slot' EXIT
fi
ID=$(xcrun simctl list devices | grep "$name (" | grep -oE "[0-9A-F-]{36}" | head -1)
[ -n "$ID" ] || ID=$(xcrun simctl create "$name" "$type" com.apple.CoreSimulator.SimRuntime.watchOS-27-3)
xcrun simctl list devices booted | grep -q "$ID" || { xcrun simctl bootstatus "$ID" -b >/dev/null 2>&1; sleep 5; }
xcrun simctl install "$ID" "$APP" || exit 1
for screen in ${screens//,/ }; do
  file="$out/$screen${NAME:-}$tail${SIZE:+-$SIZE}.png"
  args=(-demo YES -screen "$screen"); [ "$screen" = unpaired ] && args=(-demo NO)
  [ -n "${SIZE:-}" ] && args+=(-UIPreferredContentSizeCategoryName "UICTContentSizeCategory$SIZE")
  xcrun simctl launch --terminate-running-process "$ID" $BUNDLE "${args[@]}" "$@" >/dev/null || { echo "$screen did not start"; continue; }
  sleep "${WAIT:-7}"
  xcrun simctl io "$ID" screenshot "$file" >/dev/null 2>&1
  xcrun simctl spawn "$ID" launchctl list 2>/dev/null | grep -q "$BUNDLE" && echo "$file" || echo "$file  THE APP CRASHED: ~/Library/Logs/DiagnosticReports"
done
