# Sourced by the other scripts: take one of a few places, so that many checkouts together do not overload this Mac.
#   take_slot <name> <how many>      sets $slot and gives the place back when the script ends
take_slot() {
  local dir="$HOME/Library/Caches/quack-build/$1" n pid; mkdir -p "$dir"; slot=
  while :; do
    for n in $(seq "$2"); do
      # A place whose owner has ended is free again. An empty file means that somebody is taking it right now.
      pid=$(cat "$dir/$n/pid" 2>/dev/null || true)  # Some callers stop at any error.
      [ -n "$pid" ] && ! kill -0 "$pid" 2>/dev/null && rm -rf "${dir:?}/$n"
      if mkdir "$dir/$n" 2>/dev/null; then
        slot=$n; echo $$ > "$dir/$n/pid"; slot_dir="$dir/$n"
        return
      fi
    done
    sleep 1
  done
}
give_slot() { [ -n "${slot_dir:-}" ] && rm -rf "$slot_dir"; slot_dir=; }
