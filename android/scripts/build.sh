#!/bin/bash
# Build the app and the watch app and print only errors.
#   scripts/build.sh [app|wear|release]     nothing = the debug builds of both
cd "$(dirname "$0")/.." || exit 1
. scripts/env.sh; . scripts/slot.sh; take_slot gradle 2; trap give_slot EXIT
case ${1:-} in app) t=":app:assembleDebug";; wear) t=":wear:assembleDebug";; release) t=":app:assembleRelease :wear:assembleRelease";; *) t=":app:assembleDebug :wear:assembleDebug";; esac
L=$(mktemp); nice -n 10 ./gradlew $t --console=plain -q > "$L" 2>&1; ok=$?
grep -E "^e: |error:|warning: .*deprecated|What went wrong|^> |FAILED" "$L" | grep -v "^> Run\|^> Get" | cut -c1-300 | head -40
[ $ok = 0 ] && echo "BUILD SUCCEEDED" || { echo "BUILD FAILED, log: $L"; exit 1; }
rm -f "$L"
