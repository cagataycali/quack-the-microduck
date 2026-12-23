#!/bin/bash
# The pictures for the App Store, and the plain ones for README and docs, made of the demo flock while a finger uses the app.
#   scripts/store_shots.sh [iphone] [ipad] [watch] [duo-open] [duo-closed]     takes the pictures and puts the captions on
#   Without a name: iphone, ipad and watch. iPhone Duo has to be opened or closed by hand first, see scripts/film.sh.
#   FRAME=1 scripts/store_shots.sh …                   only the captions, over the pictures from last time
# Build first: scripts/build.sh, and scripts/build.sh watch. What the finger does is in AppStore/film/takes/still-*.txt.
# Results: AppStore/shots/<device>-<size>/01-….png with captions, AppStore/shots/docs/ios-….png without.
# The full-size plain pictures stay in ~/Library/Caches/quack-build/film/<device>.
#
# Sizes App Store Connect accepted on 22 December 2026 (developer.apple.com/help/app-store-connect/reference/app-information/screenshot-specifications):
#   iPhone 1320 × 2868   large display. The sharpest one; Apple scales it for the other large iPhones.
#   iPhone 1206 × 2622   medium display. Apple calls this one required, and would otherwise scale pictures of another shape down.
#   iPad   2064 × 2752   13-inch display, required because the app runs on iPad. Scaled for all other iPads.
#   Watch   422 × 514    Ultra 3 and 4. One size stands for every watch.
#   Duo    1398 × 2034 outside and 2007 × 2853 inside. Required from April 2027, and today they give the page a badge.
# Up to ten for each. The first three show in search results. No transparency.
set -u
cd "$(dirname "$0")/.." || exit 1
B="$HOME/Library/Caches/quack-build/film"; DOCS=AppStore/shots/docs; mkdir -p "$B" "$DOCS"
[ $# -gt 0 ] || set -- iphone ipad watch
[ "$B/frame" -nt AppStore/shots/frame.swift ] || nice -n 5 xcrun swiftc -O AppStore/shots/frame.swift -o "$B/frame" || exit 1
bad=0
# The picture, and its caption. No caption says that Stop ends a move: a real duck plays a move that runs to its end.
for kind in "$@"; do
  SHOTS=(
    "duck|Your robot duck,|in your pocket|duck"
    "drive|Drive it, and see|what it sees"
    "map|Send it anywhere|on its own map"
    "talk|Just tell it|what to do"
    "together|Many ducks,|one Stop button"
    "moves|Teach it|new moves"
    "runs|Look back|at every run"
  )
  # An iPad does not fit in a pocket.
  [ "$kind" = ipad ] && SHOTS[0]="duck|Meet your|robot duck|duck"
  # name of the plain picture = the picture it is made of
  PLAIN=(ios-duck=duck ios-drive=drive ios-map=map ios-talk=talk ios-flock=flock ios-care=care ios-runs=runs ios-siri=siri ios-widgets=widgets ios-live-activity=live-activity); width=780
  case $kind in
    iphone) SIZES=(1320x2868 1206x2622); takes=(still-flock still-duck still-drive still-map still-talk still-moves docs-runs still-care still-more docs-island docs-widgets);;
    duo-*) SIZES=(2007x2853); PLAIN=(); takes=(still-flock still-duck still-drive still-map-duo still-talk still-moves docs-runs)
      [ "$kind" = duo-closed ] && { SIZES=(1398x2034); takes[3]=still-map; };;
    ipad) SIZES=(2064x2752); takes=(still-flock still-duck still-drive still-map-ipad still-talk still-moves docs-runs docs-ipad); PLAIN=(ios-ipad=wide); width=1600;;
    watch) SIZES=(422x514); takes=(); PLAIN=(ios-watch=drive-walking); width=422
      SHOTS=("home|" "drive-walking|" "actions|" "talk|" "ducks|");;
    *) echo "There are no pictures for “$kind”"; exit 1;;
  esac
  if [ -z "${FRAME:-}" ]; then
    if [ "$kind" = watch ]; then
      scripts/watch-shot.sh home,actions,camera,ducks "$B/watch" -- -demoScene armed || exit 1
      NAME=-walking scripts/watch-shot.sh drive "$B/watch" -- -demoScene armed -push 0.3,0.8 || exit 1
      WAIT=12 scripts/watch-shot.sh talk "$B/watch" -- -ask "What do you see?" || exit 1
    else scripts/film.sh "$kind" "${takes[@]}" || bad=1; fi
  fi
  for size in "${SIZES[@]}"; do
    OUT="AppStore/shots/${kind%%-*}-$size"; rm -rf "$OUT"; mkdir -p "$OUT"; n=0
    for entry in "${SHOTS[@]}"; do
      IFS='|' read -r name one two extra <<< "$entry"; n=$((n + 1)); out=$(printf '%s/%02d-%s.png' "$OUT" $n "${name%-walking}"); in="$B/$kind/$name.png"
      [ -f "$in" ] || { echo "MISSING: $in"; bad=1; continue; }
      # A watch is too small for words beside it.
      if [ -z "$one" ]; then "$B/frame" "$in" "$out" "${size%x*}" plain || exit 1
      else "$B/frame" "$in" "$out" "$size" "$one|$two" $extra $(cat "$B/$kind/$name.fingers" 2>/dev/null) || exit 1; fi
      # What App Store Connect would refuse.
      got=$(sips -g pixelWidth -g pixelHeight -g hasAlpha "$out" | awk '/pixel|hasAlpha/ {print $2}' | xargs)
      [ "$got" = "${size/x/ } no" ] && echo "$out" || { echo "$out is $got, not $size without transparency"; bad=1; }
    done
  done
  for pair in ${PLAIN[@]+"${PLAIN[@]}"}; do
    in="$B/$kind/${pair#*=}.png"; [ -f "$in" ] || { echo "MISSING: $in"; bad=1; continue; }
    "$B/frame" "$in" "$DOCS/${pair%%=*}.png" "$width" plain && echo "$DOCS/${pair%%=*}.png"
  done
done
# The store takes ten for iPhone Duo, open and closed together: all seven open, then three closed.
if [[ " $* " == *" duo-"* ]] && [ -d AppStore/shots/duo-2007x2853 ] && [ -d AppStore/shots/duo-1398x2034 ]; then
  OUT=AppStore/shots/duo; rm -rf "$OUT"; mkdir -p "$OUT"; cp AppStore/shots/duo-2007x2853/*.png "$OUT/"; n=7
  for name in duck drive talk; do n=$((n + 1)); cp AppStore/shots/duo-1398x2034/*-$name.png "$(printf '%s/%02d-closed-%s.png' "$OUT" $n $name)" || bad=1; done
  echo "$OUT: $(ls "$OUT" | wc -l | xargs) pictures"
fi
exit $bad
