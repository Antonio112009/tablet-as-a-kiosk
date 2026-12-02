#!/bin/bash
# Builds a signed release APK and puts it into dist/ with its SHA-256 checksum:
#   dist/tablet-as-a-kiosk-<version>.apk and .apk.sha256
# Needs signing.properties (tools/make-keystore.sh). The version comes from gradle.properties.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -f signing.properties ] || { echo "signing.properties is missing: run tools/make-keystore.sh first" >&2; exit 1; }
VERSION=$(grep '^appVersionName=' gradle.properties | cut -d= -f2)
./gradlew --console=plain testDebugUnitTest lintRelease assembleRelease
mkdir -p dist
OUT="dist/tablet-as-a-kiosk-$VERSION.apk"
cp app/build/outputs/apk/release/app-release.apk "$OUT"
(cd dist && shasum -a 256 "$(basename "$OUT")" > "$(basename "$OUT").sha256")
echo "Built $OUT"
cat "$OUT.sha256"
