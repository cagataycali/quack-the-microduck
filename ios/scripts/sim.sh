#!/bin/bash
# Run a private local dashboard with a simulated duck, for the live tests and the simulator.
#   scripts/sim.sh <port>          start (or say it runs already); data in a temporary folder
#   scripts/sim.sh <port> stop
# The app opens it with a key, like a paired phone: QUACK_TEST_KEY, or one made here. The file with it is named at the end.
port=${1:?port}; MINI=${DUCK_THE_MINI:-$(cd "$(dirname "$0")/../.." && pwd -P)}
D="${TMPDIR:-/tmp}"; D="${D%/}/quack-sim-$port"; mkdir -p "$D"
if [ "${2:-}" = stop ]; then kill "$(cat "$D/pid")" 2>/dev/null; echo stopped; exit; fi
runs() { curl -sf -m 1 "http://127.0.0.1:$port/api/health" >/dev/null && echo "runs: http://127.0.0.1:$port, its key: $D/key"; }
runs && exit
cd "$MINI" || exit 1
umask 077
if [ -n "${QUACK_TEST_KEY:-}" ]; then echo "$QUACK_TEST_KEY" > "$D/key"; elif [ ! -s "$D/key" ]; then openssl rand -hex 32 > "$D/key"; fi
# The live link of an app takes a phone's key and not the owner token, so this key is entered as a phone.
.venv/bin/python -c 'import secrets, sys
from pathlib import Path
from app.phones import digest
from app.store import Store
here = Path(sys.argv[1]); store, key = Store(here / "data/local"), digest((here / "key").read_text().strip())
store.phone_for(key) or store.add_phone(secrets.token_hex(8), "Test phone", key)' "$D" || exit 1
DUCK_DATA="$D/data" nohup env -u DUCK_ORIGIN -u DUCK_OWNER_TOKEN .venv/bin/python -m app --port "$port" > "$D/log" 2>&1 &
echo $! > "$D/pid"
for _ in $(seq 40); do runs && exit; sleep .3; done
tail -5 "$D/log"; exit 1
