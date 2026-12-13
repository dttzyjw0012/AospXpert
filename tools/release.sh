#!/bin/sh
# Release build signed with your own key. Prompts for the keystore password; nothing is written to disk.
# Needs release-keystore.properties in the repo root with storeFile=... and keyAlias=... (no passwords).
# usage (from repo root): sh tools/release.sh
set -eu
cd "$(dirname "$0")/.."

if [ ! -f release-keystore.properties ]; then
	echo "release-keystore.properties missing (needs storeFile=... and keyAlias=...)" >&2
	exit 1
fi

printf 'Keystore password: '
stty -echo
trap 'stty echo' EXIT INT TERM
IFS= read -r AOSPXPERT_KEYSTORE_PASSWORD
stty echo
printf '\n'
export AOSPXPERT_KEYSTORE_PASSWORD

# Gradle 8.10 needs JDK 17 (see docs/development.md)
: "${JAVA_HOME:=/usr/lib/jvm/java-17-openjdk}"
export JAVA_HOME

sh ./gradlew --no-daemon -q :app:assembleRelease
unset AOSPXPERT_KEYSTORE_PASSWORD
sh makeMagisk.sh

# the zipped APK must be signed by the pinned release certificate (certSha256= in release-keystore.properties),
# so a debug-key fallback or wrong key stops the release
SDK=$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null || true)
APKSIGNER=$(ls -d "${SDK:-$HOME/Android/Sdk}"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1 || true)
[ -n "$APKSIGNER" ] || { echo "apksigner not found (Android SDK build-tools); can't verify the signer" >&2; exit 1; }
CHECK=$(mktemp)
trap 'stty echo 2>/dev/null; rm -f "$CHECK"' EXIT
unzip -p AOSPXpert.zip system/priv-app/AOSPXpert/AOSPXpert.apk > "$CHECK"
CERTS=$("$APKSIGNER" verify --print-certs "$CHECK")
echo "$CERTS" | grep -E 'Signer #1 certificate (DN|SHA-256)'
ACTUAL=$(echo "$CERTS" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
EXPECTED=$(sed -n 's/^certSha256=//p' release-keystore.properties | tr -d ' :' | tr 'A-F' 'a-f')
if [ -z "$EXPECTED" ]; then
	echo "release-keystore.properties lacks certSha256=; if the DN above is your key, add: certSha256=$ACTUAL" >&2
	exit 1
fi
[ "$ACTUAL" = "$EXPECTED" ] || { echo "APK signer $ACTUAL doesn't match certSha256 $EXPECTED" >&2; exit 1; }
VERSION=$(sed -n 's/^version=\([^ ]*\).*/\1/p' MagiskModBase/module.prop)
cp AOSPXpert.zip "../AOSPXpert-${VERSION}.zip"
echo "Built ../AOSPXpert-${VERSION}.zip"
