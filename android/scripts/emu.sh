#!/bin/bash
# Emulators without a window, from a pool of a few for all checkouts on this Mac.
#   scripts/emu.sh run <kind> <command…>   runs a command with an emulator; $ANDROID_SERIAL names it, plain `adb` finds it
#   scripts/emu.sh start <kind>            keeps one for up to 15 minutes and prints its serial number
#   scripts/emu.sh stop <serial>           gives it back
#   scripts/emu.sh list | down             what runs now | shuts down all that nobody uses
# Kinds: phone (Android 16), new (Android 17), old (Android 10, small), tablet, watch.
# A script that ends in any way, even killed, gives its emulator back. It then waits a little for the next one who
# needs the same kind, because starting takes half a minute, and shuts down.
EMU_HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)
. "$EMU_HERE/env.sh"; . "$EMU_HERE/slot.sh"
EMU_STATE="$HOME/Library/Caches/quack-build/emulators"; EMU_SLOTS="$HOME/Library/Caches/quack-build/emus"
export ANDROID_AVD_HOME="$EMU_STATE/avd"
EMU_MOST=3; EMU_IDLE=${EMU_IDLE:-90}; EMU_HOLD=900

emu_port() { echo $((5578 + $1 * 2)); }
emu_alive() { local p; p=$(cat "$EMU_STATE/$1/pid" 2>/dev/null); [ -n "$p" ] && kill -0 "$p" 2>/dev/null; }

# Writes the virtual device, once for each kind and place: two emulators cannot share one.
emu_avd() {
  local name="quack-$1-$2" image w h dpi more=
  case $1 in
    phone) image=android-36/google_apis; w=1080 h=2400 dpi=420;;
    new) image=android-37.0/google_apis; w=1080 h=2400 dpi=420;;
    old) image=android-29/google_apis; w=1080 h=1920 dpi=420;;
    tablet) image=android-36/google_apis; w=2560 h=1600 dpi=320; more="hw.initialOrientation=landscape";;
    watch) image=android-36/android-wear-signed; w=454 h=454 dpi=320; more="hw.lcd.circular=yes";;
    *) echo "No such kind: $1 (phone, new, old, tablet, watch)" >&2; return 1;;
  esac
  [ -d "$ANDROID_HOME/system-images/$image/arm64-v8a" ] || { echo "Missing: sdkmanager 'system-images;${image/\//;};arm64-v8a'" >&2; return 1; }
  local dir="$ANDROID_AVD_HOME/$name.avd"; mkdir -p "$dir"
  printf 'avd.ini.encoding=UTF-8\npath=%s\npath.rel=avd/%s.avd\ntarget=%s\n' "$dir" "$name" "${image%%/*}" > "$ANDROID_AVD_HOME/$name.ini"
  cat > "$dir/config.ini" <<INI
AvdId=$name
avd.ini.encoding=UTF-8
avd.ini.displayname=$name
abi.type=arm64-v8a
hw.cpu.arch=arm64
hw.cpu.ncore=4
hw.ramSize=2048
vm.heapSize=384
disk.dataPartition.size=6G
image.sysdir.1=system-images/$image/arm64-v8a/
tag.id=${image#*/}
hw.lcd.width=$w
hw.lcd.height=$h
hw.lcd.density=$dpi
hw.keyboard=no
hw.mainKeys=no
hw.camera.back=emulated
hw.camera.front=emulated
hw.audioInput=no
hw.gpu.enabled=yes
hw.gpu.mode=host
hw.sensors.orientation=yes
fastboot.forceColdBoot=yes
showDeviceFrame=no
$more
INI
}

# Shuts one down and waits until it is gone.
emu_down() {
  local p; p=$(cat "$EMU_STATE/$1/pid" 2>/dev/null); [ -n "$p" ] || return 0
  adb -s "emulator-$(emu_port "$1")" emu kill >/dev/null 2>&1
  for _ in $(seq 40); do kill -0 "$p" 2>/dev/null || break; sleep .25; done
  kill -9 "$p" 2>/dev/null
  rm -f "$EMU_STATE/$1/pid" "$EMU_STATE/$1/kind"
}

# In a session of its own, so that ending the script (or its terminal) does not end this too.
emu_detached() { perl -MPOSIX -e 'POSIX::setsid(); exec @ARGV' "$@" </dev/null & }

# Runs beside each emulator: shuts it down when nobody has used it for a while.
emu_watch() {
  local n=$1 p=$2 idle=0 owner
  while kill -0 "$p" 2>/dev/null; do
    sleep 5
    owner=$(cat "$EMU_SLOTS/$n/pid" 2>/dev/null)
    if [ -d "$EMU_SLOTS/$n" ] && { [ -z "$owner" ] || kill -0 "$owner" 2>/dev/null; }; then idle=0; continue; fi
    idle=$((idle + 5)); [ $idle -lt "$EMU_IDLE" ] && continue
    # Taking the place first, so that nobody gets an emulator that is about to go.
    [ -n "$owner" ] && rm -rf "${EMU_SLOTS:?}/$n"
    mkdir "$EMU_SLOTS/$n" 2>/dev/null || continue
    echo $$ > "$EMU_SLOTS/$n/pid"; emu_down "$n"; rm -rf "${EMU_SLOTS:?}/$n"
  done
}

emu_boot() {
  local n=$1 kind=$2 log="$EMU_STATE/$1/log"
  emu_avd "$kind" "$n" || return 1
  adb start-server >/dev/null 2>&1
  emu_detached emulator -avd "quack-$kind-$n" -port "$(emu_port "$n")" -no-window -no-audio -no-boot-anim -no-snapshot \
    -no-metrics -memory 2048 -cores 4 -gpu host -camera-back emulated -camera-front emulated > "$log" 2>&1
  echo $! > "$EMU_STATE/$n/pid"; echo "$kind" > "$EMU_STATE/$n/kind"
  emu_detached "$EMU_HERE/emu.sh" watch "$n" "$!" >/dev/null 2>&1
}

# Up to three minutes, for a busy Mac.
emu_ready() {
  local serial; serial="emulator-$(emu_port "$1")"
  for _ in $(seq 360); do
    emu_alive "$1" || break
    [ "$(adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && adb -s "$serial" shell pm path android >/dev/null 2>&1 && return 0
    sleep .5
  done
  echo "The $(cat "$EMU_STATE/$1/kind" 2>/dev/null) emulator did not start:" >&2; tail -5 "$EMU_STATE/$1/log" >&2; emu_down "$1"; return 1
}

# Sourced by shot.sh: waits for a place, then for its emulator. Exports ANDROID_SERIAL.
take_emu() {
  take_slot emus $EMU_MOST; mkdir -p "$EMU_STATE/$slot"
  if ! { emu_alive "$slot" && [ "$(cat "$EMU_STATE/$slot/kind" 2>/dev/null)" = "$1" ]; }; then
    emu_down "$slot"; emu_boot "$slot" "$1" || return 1
  fi
  # Also when it was running: whoever started it may have been stopped before it was ready.
  emu_ready "$slot" || return 1
  ANDROID_SERIAL="emulator-$(emu_port "$slot")"; export ANDROID_SERIAL
}

[ "${BASH_SOURCE[0]}" = "$0" ] || return 0
case ${1:-} in
  run) trap give_slot EXIT; trap 'exit 130' INT TERM HUP; take_emu "${2:?kind}" || exit 1; shift 2; "$@"; exit;;
  start)
    trap give_slot EXIT; trap 'exit 130' INT TERM HUP; take_emu "${2:?kind}" || exit 1
    # The place now belongs to this sleep: when it ends or is stopped, the emulator is free.
    emu_detached sleep $EMU_HOLD >/dev/null 2>&1; echo $! > "$slot_dir/pid"; slot_dir=
    echo "$ANDROID_SERIAL";;
  stop) n=$(( (${2#emulator-} - 5578) / 2 )); p=$(cat "$EMU_SLOTS/$n/pid" 2>/dev/null)
    case $(ps -o command= -p "${p:-0}" 2>/dev/null) in *sleep*) kill "$p"; rm -rf "${EMU_SLOTS:?}/$n"; echo "given back";; *) echo "$2 was not started with emu.sh start";; esac;;
  list) for n in $(seq $EMU_MOST); do
      emu_alive $n || continue; o=$(cat "$EMU_SLOTS/$n/pid" 2>/dev/null)
      echo "emulator-$(emu_port $n) $(cat "$EMU_STATE/$n/kind") $([ -n "$o" ] && kill -0 "$o" 2>/dev/null && echo "in use by $o" || echo free)"
    done;;
  down) for n in $(seq $EMU_MOST); do
      emu_alive $n || continue; o=$(cat "$EMU_SLOTS/$n/pid" 2>/dev/null)
      if [ -n "$o" ] && kill -0 "$o" 2>/dev/null; then echo "emulator-$(emu_port $n) is in use"; else emu_down $n; echo "emulator-$(emu_port $n) is down"; fi
    done;;
  watch) emu_watch "$2" "$3";;
  *) sed -n '2,8p' "$0"; exit 1;;
esac
