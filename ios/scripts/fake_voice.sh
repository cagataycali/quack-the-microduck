#!/bin/bash
# A private dashboard with pretend speech, for voice calls and live sessions. Costs nothing and stays on this Mac.
#   scripts/fake_voice.sh <port> [--robot]     start; --robot gives it a pretend real duck with its own microphone
#   scripts/fake_voice.sh <port> stop
# The app's key is in the file it names:
#   scripts/shot.sh call shots -- -demo NO -dashboard http://127.0.0.1:<port> -token "$(cat <file>)"
port=${1:?port}; MINI=${DUCK_THE_MINI:-$(cd "$(dirname "$0")/../.." && pwd -P)}
HERE=$(cd "$(dirname "$0")" && pwd -P); D="${TMPDIR:-/tmp}/quack-voice-$port"
if [ "${2:-}" = stop ]; then kill "$(cat "$D/pid" 2>/dev/null)" 2>/dev/null; sleep .5; rm -rf "$D"; echo stopped; exit; fi
curl -sf -m 1 "http://127.0.0.1:$port/api/health" >/dev/null && { echo "runs: http://127.0.0.1:$port  key: $D/phone-key"; exit; }
rm -rf "$D"; mkdir -p "$D"; chmod 700 "$D"
cd "$D" || exit 1
nohup "$MINI/.venv/bin/python" "$HERE/fake_voice.py" --mini "$MINI" --data "$D/data" --port "$port" ${2:+"$2"} > "$D/log" 2>&1 &
echo $! > "$D/pid"
for _ in $(seq 60); do
  curl -sf -m 1 "http://127.0.0.1:$port/api/health" >/dev/null && { ln -sf "$D/data/phone-key" "$D/phone-key"; echo "runs: http://127.0.0.1:$port  key: $D/phone-key"; exit; }
  sleep .3
done
tail -8 "$D/log"; exit 1
