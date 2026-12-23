#!/bin/bash
# Test whole voice calls and live sessions against a private dashboard with pretend speech, started here and stopped at the end:
# first with a simulated duck, then with a pretend real one that has its own microphone. Costs nothing.
cd "$(dirname "$0")/.." || exit 1
port=$((9800 + $$ % 1500)); result=0
trap 'scripts/fake_voice.sh "$port" stop >/dev/null' EXIT
for kind in "" --robot; do
  scripts/fake_voice.sh "$port" $kind >/dev/null || { echo "The fake dashboard did not start on $port"; exit 1; }
  echo "${kind:-simulated duck}"
  OFFLINE=1 QUACK_VOICE_URL=http://127.0.0.1:$port QUACK_VOICE_KEY="${TMPDIR:-/tmp}/quack-voice-$port/phone-key" \
    env ${kind:+QUACK_VOICE_ROBOT=1} scripts/kit.sh VoiceLiveTests || { result=1; grep -v INFO "${TMPDIR:-/tmp}/quack-voice-$port/log" | tail -15; }
  scripts/fake_voice.sh "$port" stop >/dev/null
done
exit $result
