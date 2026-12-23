#!/bin/bash
# Build Quack for the simulator. Prints only errors and the result.
#   scripts/build.sh          the iPhone app, its widgets, the watch app and its complications
#   scripts/build.sh watch    only the watch app
# CONFIG=Release builds what people get: optimised and without the debug launch arguments.
# Each checkout has its own build folder. At most three builds or package tests run at once on this Mac, at low
# priority;
# FIRST=1 (used when merging) neither waits nor steps back.
set -u
cd "$(dirname "$0")/.." || exit 1
ROOT=$(pwd -P)
DD="${QUACK_DD:-$HOME/Library/Caches/quack-build/$(echo "$ROOT" | shasum | cut -c1-10)}"
mkdir -p "$DD"; calm=
if [ -z "${FIRST:-}" ]; then calm="nice -n 10"; . scripts/slot.sh; take_slot work 3; trap give_slot EXIT; fi
if [ "${1:-}" = watch ]; then SCHEME=QuackWatch; DEST='generic/platform=watchOS Simulator'; else SCHEME=Quack; DEST='generic/platform=iOS Simulator'; fi
LOG="$DD/last-$SCHEME.log"; CONFIG=${CONFIG:-Debug}
$calm xcodebuild -project Quack.xcodeproj -scheme "$SCHEME" -configuration "$CONFIG" -destination "$DEST" -derivedDataPath "$DD" \
  -jobs 5 ARCHS=arm64 ONLY_ACTIVE_ARCH=YES COMPILER_INDEX_STORE_ENABLE=NO build > "$LOG" 2>&1
grep -E "error:|\*\* BUILD" "$LOG" | sed "s|$ROOT/||g" | sort -u | cut -c1-320 | head -40
echo "app: $DD/Build/Products/$CONFIG-iphonesimulator/Quack.app  log: $LOG"
grep -q "BUILD SUCCEEDED" "$LOG"
