#!/usr/bin/env bash
# Creates the release signing key once (keep it and its passwords safe: every update must be
# signed with the same key, otherwise Android refuses to install it over the existing app).
set -euo pipefail
KS="${1:-kiosk-release.keystore}"
[[ -f "$KS" ]] && { echo "$KS already exists"; exit 1; }
read -r -s -p "Keystore password: " PW; echo
keytool -genkeypair -v -keystore "$KS" -storepass "$PW" -keypass "$PW" -alias kiosk -keyalg RSA -keysize 3072 -validity 10950 -dname "CN=Kiosk"
cat > signing.properties <<PROPS
storeFile=$(cd "$(dirname "$KS")" && pwd)/$(basename "$KS")
storePassword=$PW
keyAlias=kiosk
keyPassword=$PW
PROPS
echo "Created $KS and signing.properties (both are git-ignored). Build with ./gradlew assembleRelease"
