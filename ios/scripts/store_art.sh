#!/bin/bash
# The two large images of the App Store page: AppStore/shots/art/header.png and search.png.
#   scripts/store_art.sh [guide]        guide marks the area that Apple shows on every device
# They show the app on a phone held sideways. That picture comes from  scripts/film.sh iphone docs-ipad  (wide.png).
# Sizes: developer.apple.com/help/app-store-connect/reference/app-information/creative-assets-specifications
set -eu
cd "$(dirname "$0")/.."
B="$HOME/Library/Caches/quack-build"; SCREEN="$B/film/iphone/wide.png"; OUT="$PWD/AppStore/shots/art"
[ -f "$SCREEN" ] || { echo "First: scripts/film.sh iphone docs-ipad"; exit 1; }
nice -n 10 swift build --package-path AppStore/art -c release --build-path "$B/art" -j 4 > "$B/art.log" 2>&1 || { grep error: "$B/art.log"; exit 1; }
BIN=$(swift build --package-path AppStore/art -c release --build-path "$B/art" --show-bin-path); cp Quack/duck.bin "$BIN/"; mkdir -p "$OUT"
for what in header search; do "$BIN/art" "$what" "$SCREEN" "$OUT/$what.png" "$@"; done
