#!/bin/bash
# Test everything without a screen on this computer, against a private dashboard with a simulated duck that this
# script starts and stops. The dashboard is the code of this repository.
#   scripts/kit.sh [filter]        a filter such as '*Drive*'; OFFLINE=1 leaves the dashboard out, PARTS=1 runs one by one
cd "$(dirname "$0")/.." || exit 1
. scripts/env.sh; . scripts/slot.sh
L=$(mktemp); ports=()
bye() { for p in "${ports[@]:-}"; do [ -z "$p" ] || { scripts/sim.sh "$p" stop >/dev/null; rm -rf "${TMPDIR:-/tmp}/quack-sim-$p"; }; done; give_slot; rm -f "$L"; }
take_slot gradle 2; trap bye EXIT
# Everything runs in three parts side by side, each with a dashboard of its own: two tests on one duck take it
# from each other. A filter needs only one.
export QUACK_TEST_PARTS=1 QUACK_TEST_URL= QUACK_TEST_KEY=${QUACK_TEST_KEY:-$(openssl rand -hex 32)}; [ $# -gt 0 ] || QUACK_TEST_PARTS=${PARTS:-3}
if [ -z "${OFFLINE:-}" ]; then
  for n in $(seq "$QUACK_TEST_PARTS"); do ports+=($((9000 + ($$ + n * 211) % 900))); done
  for p in "${ports[@]}"; do scripts/sim.sh "$p" >/dev/null & done; wait
  for p in "${ports[@]}"; do curl -sf -m 2 "http://127.0.0.1:$p/api/health" >/dev/null || { echo "The private dashboard did not start on $p"; exit 1; }; QUACK_TEST_URL+=" http://127.0.0.1:$p"; done
fi
rm -f kit/build/test-results/test/*.xml
nice -n 10 ./gradlew :kit:test ${1:+--tests "$1"} --console=plain -q > "$L" 2>&1; ok=$?
grep -vE "^$|^\s+at (java|jdk|org\.(junit|gradle)|kotlin)" "$L" | cut -c1-300 | head -60
python3 - <<'P'
import glob, xml.etree.ElementTree as E
n = bad = skip = 0
for f in glob.glob("kit/build/test-results/test/*.xml"):
    r = E.parse(f).getroot(); n += int(r.get("tests")); bad += int(r.get("failures")) + int(r.get("errors")); skip += int(r.get("skipped"))
    for case in r.iter("testcase"):
        for why in case.findall("failure") + case.findall("error"):
            where = [w.strip() for w in (why.text or "").splitlines() if "technology.tiny.quack" in w and ".kt:" in w][:3]
            print("FAILED", case.get("classname").split(".")[-1] + "#" + case.get("name"), "·", (why.get("message") or "")[:300], *where, sep="\n   ")
print("The tests did not run" if n == 0 else f"{n} tests, {bad} failed, {skip} skipped")
P
exit $ok
