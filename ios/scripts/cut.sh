#!/bin/bash
# Cut films from the takes of scripts/film.sh.
#   scripts/cut.sh <film> [result.mp4]      for example  scripts/cut.sh preview-iphone
# The films are described in AppStore/film/<film>.json; without a second word the result is AppStore/film/docs/<film>.mp4, away from the plan of the same name.
# LOOK=folder also puts one picture of every second there, to look the film over.
set -u
cd "$(dirname "$0")/.." || exit 1
B="$HOME/Library/Caches/quack-build/film"; mkdir -p "$B"
tool() { # <name> <sources…>
  local out="$B/$1"; shift
  for s in "$@"; do [ -x "$out" ] && [ "$out" -nt "$s" ] || { nice -n 5 xcrun swiftc -O -swift-version 5 -module-name "$(basename "$out")" "$@" -o "$out" 2>&1 | grep -E "error:" ; break; }; done
  [ -x "$out" ] || exit 1
}
# The app's own sounds are made of sine waves; the same source makes them here.
mkdir -p "$B/src"; cp AppStore/film/cut.swift "$B/src/main.swift"; cp Packages/QuackKit/Sources/QuackKit/Demo/DemoSound.swift "$B/src/"
cmp -s AppStore/film/cut.swift "$B/src/built.swift" && [ -x "$B/cut" ] || { rm -f "$B/cut"; tool cut "$B/src/main.swift" "$B/src/DemoSound.swift"; cp AppStore/film/cut.swift "$B/src/built.swift"; }
film=${1:?which film}; out=${2:-AppStore/film/docs/$film.mp4}; mkdir -p "$(dirname "$out")"
nice -n 5 "$B/cut" "AppStore/film/$film.json" "$B" "$out" || exit 1
rm -f "$out".sb-*   # left behind by the system's film writer
if [ -n "${LOOK:-}" ]; then tool frames AppStore/film/frames.swift; mkdir -p "$LOOK"; "$B/frames" "$out" "$LOOK" "${EVERY:-1}"; fi
