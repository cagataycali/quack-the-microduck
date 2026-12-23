#!/bin/bash
# The pictures of the app in the README and the guide, taken again from the demo flock in an emulator.
#   scripts/readme_shots.sh                  all of them
#   scripts/readme_shots.sh duck,watch       only these again: duck drive map talk flock care runs tablet watch
#   scripts/readme_shots.sh draw             none: only draws from the pictures of last time
# It writes docs/screens/android-*.png, docs/media/android-app.webp and docs/media/android-screens.webp. Look at every
# picture before you commit it: on a busy computer one may show a screen that still waits for its duck.
# Needs the repository's Python (`make install`), or name another one with Pillow and PyAV: PYTHON=/path/to/python.
# WAIT=seconds for each screen to settle (default 8): the camera, the 3D duck and the chat arrive after the screen itself.
set -u -o pipefail
cd "$(dirname "$0")/.." || exit 1
PYTHON=${PYTHON:-../.venv/bin/python}; out=shots/readme
"$PYTHON" -c "import PIL, av" 2>/dev/null || { echo "Run make install in the main folder first, or set PYTHON."; exit 1; }
export FULL=1 WAIT=${WAIT:-8}

# One duck with its controls on. In the pictures of driving both sticks are held, like thumbs would.
# The app lets go of them when the camera's picture comes late, so on a busy computer they may rest.
sticks=(--es demoScene armed --es show camera --es push 0.6 --es pushFor 60)
take() { scripts/shot.sh "$1" "$out" -- "${@:2}" | tee "$out/log" && ! grep -q CRASHED "$out/log" || exit 1; }

wanted=${1:-duck,drive,map,talk,flock,care,runs,tablet,watch}; [ "$wanted" = draw ] && wanted=
mkdir -p "$out"; phone=
for one in ${wanted//,/ }; do
  case $one in
    duck|drive|map|talk|flock|care|runs) phone=$phone,$one;;
    tablet) DUCK=biscuit SIZE=tablet take drive "${sticks[@]}";;
    watch) SIZE=watch take drive --es demoScene armed --es push 0.3,0.8;;
    *) echo "No such picture: $one"; exit 1;;
  esac
done
[ -z "$phone" ] || DUCK=biscuit take "${phone#,}" "${sticks[@]}"
"$PYTHON" scripts/readme_shots.py "$out"
