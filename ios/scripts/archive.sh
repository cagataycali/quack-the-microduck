#!/bin/bash
# Archive Quack and make it ready for TestFlight.
#   scripts/archive.sh            archive and export an .ipa (nothing leaves this Mac)
#   scripts/archive.sh upload     the same, then send it to App Store Connect
# The build number is the UTC date and time, so every upload is newer than the last.
set -u
cd "$(dirname "$0")/.." || exit 1
B="$HOME/Library/Caches/quack-build/archive"; mkdir -p "$B"; N=$(date -u +%Y%m%d%H%M)
xcodebuild -project Quack.xcodeproj -scheme Quack -configuration Release -destination 'generic/platform=iOS' -archivePath "$B/Quack.xcarchive" \
  -derivedDataPath "$B/dd" -allowProvisioningUpdates -jobs 8 CURRENT_PROJECT_VERSION="$N" COMPILER_INDEX_STORE_ENABLE=NO archive > "$B/archive.log" 2>&1
grep -q "ARCHIVE SUCCEEDED" "$B/archive.log" || { grep -E "error:" "$B/archive.log" | sort -u | head -20; exit 1; }
[ "${1:-}" = upload ] && DEST=upload || DEST=export
cat > "$B/options.plist" <<P
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>method</key><string>app-store-connect</string><key>destination</key><string>$DEST</string>
<key>signingStyle</key><string>automatic</string><key>uploadSymbols</key><true/><key>manageAppVersionAndBuildNumber</key><false/>
<key>teamID</key><string>$(cat Config/Local.xcconfig Config/Quack.xcconfig 2>/dev/null | sed -n 's/^DEVELOPMENT_TEAM = //p' | head -1)</string>
</dict></plist>
P
rm -rf "$B/out"
xcodebuild -exportArchive -archivePath "$B/Quack.xcarchive" -exportPath "$B/out" -exportOptionsPlist "$B/options.plist" -allowProvisioningUpdates > "$B/export.log" 2>&1
grep -E "error:|EXPORT|Upload" "$B/export.log" | sort -u | head -20
echo "build $N"; ls -la "$B/out" 2>/dev/null | grep ipa
grep -q "EXPORT SUCCEEDED" "$B/export.log"
