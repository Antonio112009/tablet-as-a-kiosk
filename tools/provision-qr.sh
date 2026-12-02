#!/usr/bin/env bash
# Prints the JSON for QR provisioning (spec 5.2, fallback; see SPEC.md 21.3).
# Host the APK at an HTTPS address the tablet can reach, then paste the JSON into tools/qr.html.
# Usage: tools/provision-qr.sh <signed.apk> <https://host/kiosk.apk> [wifi-ssid] [wifi-password] [config-url]
set -euo pipefail
APK="$1"; URL="$2"; SSID="${3:-}"; PASS="${4:-}"; CONFIG_URL="${5:-}"
APKSIGNER="$(ls -d "${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"/build-tools/*/apksigner | sort | tail -1)"
HEX="$("$APKSIGNER" verify --print-certs "$APK" | grep -m1 'SHA-256 digest' | awk '{print $NF}')"
CHECKSUM="$(echo "$HEX" | xxd -r -p | base64 | tr '+/' '-_' | tr -d '=')"
python3 - "$URL" "$CHECKSUM" "$SSID" "$PASS" "$CONFIG_URL" <<'PY'
import json, sys
url, checksum, ssid, password, config_url = sys.argv[1:6]
d = {
  "android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME": "app.tabletkiosk/.lockdown.AdminReceiver",
  "android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION": url,
  "android.app.extra.PROVISIONING_DEVICE_ADMIN_SIGNATURE_CHECKSUM": checksum,
  "android.app.extra.PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED": True,
  "android.app.extra.PROVISIONING_SKIP_ENCRYPTION": True,
}
if ssid:
  d["android.app.extra.PROVISIONING_WIFI_SSID"] = ssid
  d["android.app.extra.PROVISIONING_WIFI_SECURITY_TYPE"] = "WPA" if password else "NONE"
  if password: d["android.app.extra.PROVISIONING_WIFI_PASSWORD"] = password
if config_url:
  d["android.app.extra.PROVISIONING_ADMIN_EXTRAS_BUNDLE"] = {"configUrl": config_url}
print(json.dumps(d, ensure_ascii=False))
PY
