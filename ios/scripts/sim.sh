#!/bin/bash
# Run a private local dashboard with a simulated duck, for the live tests and the simulator.
#   scripts/sim.sh <port>          start (or say it runs already); data in a temporary folder
#   scripts/sim.sh <port> stop
port=${1:?port}; MINI=${DUCK_THE_MINI:-$(cd "$(dirname "$0")/../.." && pwd -P)}
D="${TMPDIR:-/tmp}/quack-sim-$port"; mkdir -p "$D"
if [ "${2:-}" = stop ]; then kill "$(cat "$D/pid")" 2>/dev/null; echo stopped; exit; fi
curl -sf -m 1 "http://127.0.0.1:$port/api/health" >/dev/null && { echo "runs: http://127.0.0.1:$port"; exit; }
cd "$MINI" || exit 1
DUCK_DATA="$D/data" nohup .venv/bin/python -m app --preview --port "$port" > "$D/log" 2>&1 &
echo $! > "$D/pid"
for _ in $(seq 40); do curl -sf -m 1 "http://127.0.0.1:$port/api/health" >/dev/null && { echo "runs: http://127.0.0.1:$port"; exit; }; sleep .3; done
tail -5 "$D/log"; exit 1
