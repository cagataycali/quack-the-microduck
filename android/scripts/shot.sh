#!/bin/bash
# Pictures of screens from an emulator of the shared pool. Builds the app first when its sources are newer.
#   scripts/shot.sh <screen[,screen…]> [folder] [-- extra arguments for `am start`]
# Screens: duck drive map talk flock call live agents care moves runs friends settings telemetry pair
# Shows the demo flock. DASHBOARD=http://127.0.0.1:<port> shows a private local one from scripts/sim.sh instead,
# and reads its key from where that script keeps it. For any other: TOKEN=<key>.
# DARK=1, FONT=2.0 (big text), SIZE=tablet|landscape|new|old|watch, WAIT=seconds after the screen is ready (default 1.5),
# DUCK=biscuit shows that duck of the demo flock instead of all. new is Android 17, old Android 10. FULL=1 keeps every pixel. SIZE=landscape can also be SIZE=old-landscape or SIZE=tablet-upright.
set -u
cd "$(dirname "$0")/.." || exit 1
[ $# -gt 0 ] || { sed -n '2,8p' scripts/shot.sh; exit 1; }
screens=$1; shift; out=shots; [ $# -gt 0 ] && [ "$1" != "--" ] && { out=$1; shift; }; [ "${1:-}" = "--" ] && shift
SIZE=${SIZE:-}; module=app; turn=0
case $SIZE in
  "") kind=phone;; landscape) kind=phone; turn=1;; new) kind=new;; old) kind=old;; old-landscape) kind=old; turn=1;;
  tablet) kind=tablet;; tablet-upright) kind=tablet; turn=1;; watch) kind=watch; module=wear;;
  *) echo "SIZE is tablet, landscape, new, old or watch"; exit 1;;
esac
APK="$module/build/outputs/apk/debug/$module-debug.apk"
if [ ! -f "$APK" ] || [ -n "$(find $module/src look/src kit/src/main gradle ./*.kts ./*/build.gradle.kts gradle.properties -type f -newer "$APK" 2>/dev/null | head -1)" ]; then
  scripts/build.sh $module || exit 1
  touch "$APK"
fi
APK="$(pwd -P)/$APK"; mkdir -p "$out"
. scripts/emu.sh
trap give_slot EXIT; trap 'exit 130' INT TERM HUP
take_emu $kind || exit 1
ID=$(sed -n 's/^quack.id=//p' gradle.properties)
on() { adb shell "$@" 2>/dev/null; }

# The one before may have left other settings, so all of them are set each time.
on "settings put system accelerometer_rotation 0; settings put system user_rotation $turn; settings put system font_scale ${FONT:-1.0}
cmd uimode night $([ -n "${DARK:-}" ] && echo yes || echo no); svc power stayon true; input keyevent KEYCODE_WAKEUP; locksettings set-disabled true; wm dismiss-keyguard
settings put secure immersive_mode_confirmations confirmed; settings put global hide_error_dialogs 1; settings put secure show_ime_with_hard_keyboard 1
settings put global sysui_demo_allowed 1; demo='am broadcast -a com.android.systemui.demo -e command'
\$demo enter; \$demo clock -e hhmm 0941; \$demo battery -e level 100 -e plugged false; \$demo notifications -e visible false
\$demo network -e wifi show -e level 4 -e fully true; \$demo network -e mobile hide
# Most phones have a hole in the screen; what lies under it would go unnoticed here.
{ [ $kind = phone ] || [ $kind = new ]; } && cmd overlay enable-exclusive --category com.android.internal.display.cutout.emulation.hole" >/dev/null
# Fresh each time: nothing another checkout has saved shows up here.
on "pm uninstall $ID" >/dev/null
adb install -g -t "$APK" 2>&1 | grep -iE "fail|error" && exit 1

from=(--ez demo true); [ -n "${DASHBOARD:-}" ] && from=(--es dashboard "$DASHBOARD")
# A dashboard on this computer only answers to its own address, so the emulator's 127.0.0.1 leads to this computer.
case ${DASHBOARD:-} in http://127.0.0.1:*|http://localhost:*) port=${DASHBOARD##*:}; port=${port%%/*}; adb reverse "tcp:$port" "tcp:$port" >/dev/null
  key="${TMPDIR:-/tmp}/quack-sim-$port/key"; [ -n "${TOKEN:-}" ] || [ ! -f "$key" ] || TOKEN=$(cat "$key");; esac
[ -n "${TOKEN:-}" ] && from+=(--es token "$TOKEN")
more=("$@")
start() { adb shell am start -S -W -n "$ID/technology.tiny.quack$([ $module = wear ] && echo .wear).MainActivity" "${from[@]}" --es screen "$screen" ${DUCK:+-d "quack://duck/$DUCK/$screen"} ${more[@]+"${more[@]}"} 2>&1 | grep -E "^Error|Exception"; }
for screen in ${screens//,/ }; do
  file="$out/$screen${DARK:+-dark}${SIZE:+-$SIZE}${FONT:+-font$FONT}.png"
  adb logcat -c 2>/dev/null
  start
  # The home screen turns the phone back upright, so it is turned once the app is in front.
  on "wm user-rotation lock $turn || settings put system user_rotation $turn" >/dev/null
  # The app says when its first real content is there (reportFullyDrawn).
  for _ in $(seq 40); do
    [ -n "$(on "logcat -d -s ActivityTaskManager:I ActivityManager:I | grep -m1 'Fully drawn $ID'")" ] && break
    [ -n "$(on "pidof $ID")" ] || break
    sleep .25
  done
  sleep "${WAIT:-1.5}"
  # After its start an emulator may put a page of its own over the app: a watch shows how it charges.
  for _ in 1 2 3; do
    on "dumpsys window" | grep -q "mCurrentFocus.*$ID" && break
    on "input keyevent KEYCODE_WAKEUP"; start; sleep "${WAIT:-3}"
  done
  adb exec-out screencap -p > "$file"
  [ -n "${FULL:-}" ] || [ $kind = watch ] || sips -Z 1200 "$file" >/dev/null 2>&1
  if [ -n "$(on "pidof $ID")" ]; then echo "$file"; else echo "$file  THE APP CRASHED:"; on "logcat -b crash -d -v raw" | grep -v "^$" | head -15 | cut -c1-250; fi
done
on "am force-stop $ID" >/dev/null
