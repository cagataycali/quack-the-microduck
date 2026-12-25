#!/bin/bash
# Test QuackKit on this Mac, without a simulator. The live tests get private dashboards with a simulated duck of their
# own, started here and stopped at the end, because two test runs on one duck take it from each other.
#   scripts/kit.sh [filter]        everything, in four parts side by side, or only what matches the filter
# QUACK_TEST_URL=http://127.0.0.1:<port> with QUACK_TEST_KEY uses a running dashboard; OFFLINE=1 leaves the live tests out.
cd "$(dirname "$0")/.." || exit 1
calm=; if [ -z "${FIRST:-}" ]; then calm="nice -n 10"; . scripts/slot.sh; take_slot work 3; fi
T=$(mktemp -d); ports=(); export QUACK_TEST_KEY=${QUACK_TEST_KEY:-$(openssl rand -hex 32)}
bye() { for p in "${ports[@]}"; do scripts/sim.sh "$p" stop >/dev/null; rm -rf "${TMPDIR:-/tmp}/quack-sim-$p"; done; rm -rf "$T"; [ -n "${FIRST:-}" ] || give_slot; }
trap bye EXIT
kit=(--package-path Packages/QuackKit --scratch-path "${QUACK_KIT_BUILD:-$HOME/Library/Caches/quack-kit/$(pwd -P | shasum | cut -c1-10)}")
said() {
  sed -E $'s/\x1b\\[[0-9;]*m//g' | grep -E "error:|warning: var|↳|✘|Test run|recorded an issue|Expectation failed|[Ff]atal" \
    | grep -v "^error: SwiftCompile\|builtin-\|↳ Testing Lib\|↳ Target Pl\|↳ ///\|Test run started" | cut -c1-300 | head -"${1:-50}"
}
$calm swift build --build-tests --jobs "$([ -n "${FIRST:-}" ] && echo 8 || echo 4)" "${kit[@]}" > "$T/build" 2>&1 || { said < "$T/build"; exit 1; }
# One part: its own dashboard, its own process, one test after another.
part() {
  local name=$1 port=$2; shift 2
  if [ -n "$port" ]; then scripts/sim.sh "$port" >/dev/null || { echo "The private dashboard did not start on $port"; return 1; }; export QUACK_TEST_URL=http://127.0.0.1:$port; fi
  $calm swift test --skip-build --ignore-lock --no-parallel "${kit[@]}" "$@" > "$T/$name" 2>&1; local ok=$?
  said 24 < "$T/$name" > "$T/$name.said"; return $ok
}
port() { [ -n "${QUACK_TEST_URL:-}${OFFLINE:-}" ] || { ports+=("$1"); P=$1; }; }
base=$((8200 + $$ % 1200 * 4)); P=
if [ $# -gt 0 ] || [ -n "${QUACK_TEST_URL:-}${OFFLINE:-}" ]; then
  port $base; part one "$P" ${1:+--filter "$1"}; ok=$?; cat "$T/one.said"; exit $ok
fi
# Suites named here run in a part of their own; everything else shares the last one, so that no new test is forgotten.
A='\.Care|\.Run'; B='\.Demo|\.Live|\.Errand|\.Wrist'; C='\.Drive|\.Voice|\.Pairing|\.Moves|\.Dial'
jobs=(); n=0
for only in "$A" "$B" "$C" ""; do
  port $((base + n)); if [ -n "$only" ]; then part $n "$P" --filter "$only" & else part $n "$P" --skip "$A" --skip "$B" --skip "$C" & fi
  jobs+=($!); n=$((n + 1))
done
ok=0; for j in "${jobs[@]}"; do wait "$j" || ok=1; done
cat "$T"/[0-9].said | grep -v "Test run with\|✔ Test runs\|◇"
# A part that ran nothing is a mistake in the names above, not a success.
for i in $(seq 0 $((n - 1))); do grep -q "Test run with [1-9]" "$T/$i.said" || { echo "part $i ran no tests"; tail -3 "$T/$i"; ok=1; }; done
cat "$T"/[0-9].said | sed -nE 's/.*Test run with ([0-9]+) tests? in ([0-9]+) suites?.* after ([0-9.]+) sec.*/\1 \2 \3/p' \
  | awk '{t += $1; s += $2; if ($3 + 0 > m) m = $3 + 0; each = each " " $1} END {printf "with %d tests in %d suites (%s ), slowest part %.0f seconds\n", t, s, each, m}'
[ $ok = 0 ] && echo "all passed"
exit $ok
