#!/usr/bin/env bash
# Cable update (spec 14.1): the reliable way in v1. Settings are kept.
# The APK must be signed with the same key as the installed app.
# Usage: tools/update.sh [path/to/app.apk]
set -euo pipefail
ADB="${ADB:-adb}"
APK="${1:-app/build/outputs/apk/release/app-release.apk}"
[[ -f "$APK" ]] || APK="app/build/outputs/apk/debug/app-debug.apk"
[[ -f "$APK" ]] || { echo "APK not found"; exit 1; }
"$ADB" wait-for-device
"$ADB" install -r "$APK"
"$ADB" shell am start -n app.tabletkiosk/.ui.KioskActivity >/dev/null
echo "Updated: $("$ADB" shell dumpsys package app.tabletkiosk | grep -m1 versionName | tr -d ' \r')"
