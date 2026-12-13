#!/bin/sh
# Builds AOSPXpert.zip from MagiskModBase/ and the release APK. Fails on any error and replaces the previous zip
# only after the new one is complete.
set -eu
cd "$(dirname "$0")"

APK=app/build/outputs/apk/release/AOSPXpert.apk
DEST=MagiskModBase/system/priv-app/AOSPXpert/AOSPXpert.apk
[ -s "$APK" ] || { echo "makeMagisk: $APK missing; build :app:assembleRelease first" >&2; exit 1; }

TMP=$(mktemp "$PWD/AOSPXpert.zip.XXXXXX")
trap 'rm -f "$TMP" "$DEST"' EXIT
rm -f "$TMP" #zip must create the file itself
cp "$APK" "$DEST"
(cd MagiskModBase && zip -r -9 -q "$TMP" ./*)

for entry in module.prop sepolicy.rule system/priv-app/AOSPXpert/AOSPXpert.apk; do
	unzip -l "$TMP" | grep -q " $entry\$" || { echo "makeMagisk: $entry missing from zip" >&2; exit 1; }
done
mv "$TMP" AOSPXpert.zip
echo "Built AOSPXpert.zip"
