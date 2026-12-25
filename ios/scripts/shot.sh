#!/bin/bash
# Screenshot screens in a simulator from a shared pool of three.
#   scripts/shot.sh <screen[,screen…]> [folder] [-- extra launch arguments]
# Screens: duck drive map talk flock call live agents care moves runs friends settings telemetry pair
# Shows the demo flock. For a local dashboard:  scripts/shot.sh drive shots -- -demo NO -dashboard http://127.0.0.1:8101 -token "$(cat <file>)"
#   scripts/sim.sh 8101 starts one and names the file with its key.
# DARK=1 dark mode, WAIT=seconds before each picture (default 4), SIZE=accessibility-large for big text.
set -u
cd "$(dirname "$0")/.." || exit 1
ROOT=$(pwd -P); HASH=$(echo "$ROOT" | shasum | cut -c1-10)
screens=$1; shift; out=shots; [ $# -gt 0 ] && [ "$1" != "--" ] && { out=$1; shift; }; [ "${1:-}" = "--" ] && shift
BUNDLE=$(cat Config/Local.xcconfig Config/Quack.xcconfig 2>/dev/null | sed -n "s/^QUACK_BUNDLE = //p" | head -1)
APP="${QUACK_DD:-$HOME/Library/Caches/quack-build/$HASH}/Build/Products/Debug-iphonesimulator/Quack.app"
[ -d "$APP" ] || { echo "Build first: scripts/build.sh"; exit 1; }
mkdir -p "$out"; . scripts/slot.sh; take_slot sims 3; trap give_slot EXIT
NAME="Quack-pool-$slot"
ID=$(xcrun simctl list devices | grep "$NAME (" | grep -oE "[0-9A-F-]{36}" | head -1)
[ -n "$ID" ] || ID=$(xcrun simctl create "$NAME" "iPhone 18 Pro" com.apple.CoreSimulator.SimRuntime.iOS-27-2)
xcrun simctl bootstatus "$ID" -b >/dev/null 2>&1
xcrun simctl ui "$ID" appearance "$([ -n "${DARK:-}" ] && echo dark || echo light)" >/dev/null 2>&1
xcrun simctl ui "$ID" content_size "${SIZE:-large}" >/dev/null 2>&1
xcrun simctl status_bar "$ID" override --time 9:41 --batteryState charged --batteryLevel 100 --cellularBars 4 --wifiBars 3 >/dev/null 2>&1
xcrun simctl terminate "$ID" $BUNDLE >/dev/null 2>&1
xcrun simctl install "$ID" "$APP" || exit 1
for p in camera microphone; do xcrun simctl privacy "$ID" grant $p $BUNDLE >/dev/null 2>&1; done
for screen in ${screens//,/ }; do
  file="$out/$screen${DARK:+-dark}${SIZE:+-$SIZE}.png"
  xcrun simctl launch --terminate-running-process "$ID" $BUNDLE -demo YES -screen "$screen" "$@" >/dev/null || { echo "$screen did not start"; continue; }
  sleep "${WAIT:-4}"
  xcrun simctl io "$ID" screenshot "$file" >/dev/null 2>&1
  # Small enough to look at.
  sips -Z 1100 "$file" >/dev/null 2>&1
  xcrun simctl spawn "$ID" launchctl list 2>/dev/null | grep -q "$BUNDLE" && echo "$file" || echo "$file  THE APP CRASHED: ~/Library/Logs/DiagnosticReports"
done
