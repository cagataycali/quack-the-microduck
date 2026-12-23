#!/bin/bash
# Build Quack and put it on the iPhone that is connected to this Mac.
#   scripts/phone.sh [-- launch arguments]
# ONLY=build only builds for a real phone and watch (their 32-bit numbers and signing differ from the simulator's);
# ONLY=install installs what was built last; NOLAUNCH=1 does not open the app.
set -u
cd "$(dirname "$0")/.." || exit 1
ROOT=$(pwd -P); DD="$HOME/Library/Caches/quack-build/device-$(echo "$ROOT" | shasum | cut -c1-10)"; mkdir -p "$DD"
if [ "${ONLY:-}" != install ]; then
  xcodebuild -project Quack.xcodeproj -scheme Quack -configuration Debug -destination 'generic/platform=iOS' -derivedDataPath "$DD" \
    -allowProvisioningUpdates -jobs 6 COMPILER_INDEX_STORE_ENABLE=NO build > "$DD/last.log" 2>&1
  grep -aE "error:|\*\* BUILD" "$DD/last.log" | sed "s|$ROOT/||g" | sort -u | cut -c1-300 | head -20
  grep -aq "BUILD SUCCEEDED" "$DD/last.log" || exit 1
fi
[ "${ONLY:-}" = build ] && exit 0
ID=$(xcrun devicectl list devices 2>/dev/null | grep physical | grep iPhone | grep -vE "unavailable|disconnected" | grep -oE "[0-9A-F]{8}-[0-9A-F]{16}" | head -1)
[ -n "$ID" ] || { echo "No iPhone found. Connect it, unlock it and trust this Mac."; exit 1; }
xcrun devicectl device install app --device "$ID" "$DD/Build/Products/Debug-iphoneos/Quack.app" 2>&1 | grep -E "bundleID|rror" | cut -c1-200
[ -n "${NOLAUNCH:-}" ] && exit 0
[ "${1:-}" = "--" ] && shift
xcrun devicectl device process launch --terminate-existing --device "$ID" "$(cat Config/Local.xcconfig Config/Quack.xcconfig 2>/dev/null | sed -n "s/^QUACK_BUNDLE = //p" | head -1)" "$@" 2>&1 | tail -2 | cut -c1-240
