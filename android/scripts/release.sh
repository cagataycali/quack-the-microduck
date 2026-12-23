#!/bin/bash
# Build, sign and check what people download: Quack.apk for phones and tablets, Quack-watch.apk for Wear OS.
#   scripts/release.sh             leaves both in build/release, with their checksums
#   scripts/release.sh publish     the same, then puts them on GitHub as a release (needs `gh` and a pushed commit)
# The names stay the same for every version, so .../releases/latest/download/Quack.apk is always the newest.
# QUACK_SIGNING names the file with store, alias and password; it never lies in the repository. Every version needs the
# same key, or people have to remove the app before they can install the new one.
set -eu
cd "$(dirname "$0")/.."
. scripts/env.sh; . scripts/slot.sh
export QUACK_SIGNING="${QUACK_SIGNING:-$HOME/.quack-android/signing.properties}"
[ -f "$QUACK_SIGNING" ] || { echo "No signing key: $QUACK_SIGNING"; exit 1; }
[ -z "$(git status --porcelain -- . ../ios/Quack/duck.bin)" ] || { echo "Commit first: a release is made from a commit."; exit 1; }
of() { sed -n "s/^quack.$1=//p" gradle.properties; }
version=$(of version); tag=android-v$version; out=build/release
take_slot gradle 2; trap give_slot EXIT
nice -n 10 ./gradlew :app:assembleRelease :wear:assembleRelease --console=plain -q
give_slot
rm -rf "$out"; mkdir -p "$out"
cp app/build/outputs/apk/release/app-release.apk "$out/Quack.apk"
cp wear/build/outputs/apk/release/wear-release.apk "$out/Quack-watch.apk"

tools=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1); key=
for apk in "$out"/*.apk; do
  mine=$("$tools/apksigner" verify --print-certs "$apk" | sed -n 's/.*certificate SHA-256 digest: //p' | head -1)
  [ -n "$mine" ] && [ "${key:-$mine}" = "$mine" ] || { echo "$apk is not signed with the same key"; exit 1; }
  key=$mine
  about=$("$tools/aapt2" dump badging "$apk")
  grep -q "^package: name='$(of id)' .*versionName='$version'" <<< "$about" || { echo "$apk has another name or version"; exit 1; }
  ! grep -q "^application-debuggable" <<< "$about" || { echo "$apk can be debugged"; exit 1; }
  "$tools/zipalign" -c -P 16 4 "$apk" || { echo "$apk is not aligned for 16 KB pages"; exit 1; }
done
(cd "$out"; shasum -a 256 -- *.apk > SHA256SUMS.txt; cat SHA256SUMS.txt)
echo "Quack $version ($(of build)), key $key"

[ "${1:-}" = publish ] || exit 0
git fetch -q origin; git merge-base --is-ancestor HEAD origin/main || { echo "Push this commit to main first."; exit 1; }
gh release create "$tag" "$out"/* --target "$(git rev-parse HEAD)" --title "Quack for Android $version" --notes-file docs/release-notes.md
