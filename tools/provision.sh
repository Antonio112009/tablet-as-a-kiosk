#!/usr/bin/env bash
# Full mode setup over a cable (spec 5.1).
#
# Before running:
#   1. Factory-reset the tablet and finish the initial setup WITHOUT adding Google or Samsung accounts.
#   2. Enable Developer options and USB debugging, connect the cable, accept the computer's key on the tablet.
#
# Usage: tools/provision.sh [path/to/app.apk] [path/to/initial-config.json]
set -euo pipefail

PKG="app.tabletkiosk"
ADMIN="$PKG/.lockdown.AdminReceiver"
APK="${1:-}"
CONFIG="${2:-}"
ADB="${ADB:-adb}"

if [[ -z "$APK" ]]; then
  for candidate in app/build/outputs/apk/release/app-release.apk app/build/outputs/apk/debug/app-debug.apk; do
    [[ -f "$candidate" ]] && APK="$candidate" && break
  done
fi
[[ -f "$APK" ]] || { echo "APK not found. Build it first: ./gradlew assembleRelease (or assembleDebug)"; exit 1; }

step() { printf '\n==> %s\n' "$1"; }

step "Waiting for the tablet"
"$ADB" wait-for-device
MODEL="$("$ADB" shell getprop ro.product.model | tr -d '\r')"
SDK="$("$ADB" shell getprop ro.build.version.sdk | tr -d '\r')"
echo "Tablet: $MODEL, API $SDK"

step "Checking for accounts"
ACCOUNTS="$("$ADB" shell dumpsys account 2>/dev/null | grep -c 'Account {' || true)"
if [[ "$ACCOUNTS" != "0" ]]; then
  echo "The tablet has $ACCOUNTS account(s). Android allows a device owner only without accounts."
  echo "Remove them in Settings → Accounts (or factory-reset and skip adding accounts), then run again."
  exit 2
fi
echo "No accounts: OK"

step "Installing $APK"
"$ADB" install -r -g "$APK"

step "Making the kiosk the device owner"
if "$ADB" shell dumpsys device_policy | grep -q "admin=ComponentInfo{$PKG/"; then
  echo "Already the device owner"
else
  # Right after installation Android sometimes reports accounts that are not there yet; retry a few times.
  OK=""
  for attempt in 1 2 3 4 5; do
    if OUT="$("$ADB" shell dpm set-device-owner "$ADMIN" 2>&1)" && [[ "$OUT" == *Success* ]]; then OK=1; break; fi
    echo "Attempt $attempt: $(echo "$OUT" | grep -m1 -E 'Exception|Error|Not allowed' || echo "$OUT" | head -1)"
    sleep 5
  done
  if [[ -z "$OK" ]]; then
    echo "$OUT"
    echo
    echo "Android refused. Typical reasons: accounts or other users exist, or the device was already set up"
    echo "with a device owner. If the message mentions a blocked or unapproved admin app, see SPEC.md 21.3."
    exit 3
  fi
  echo "$OUT"
fi

step "Granting permissions the kiosk cannot ask for itself"
"$ADB" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
"$ADB" shell appops set "$PKG" WRITE_SETTINGS allow
"$ADB" shell pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS
"$ADB" shell dumpsys deviceidle whitelist "+$PKG" >/dev/null
"$ADB" shell cmd appops set "$PKG" RUN_ANY_IN_BACKGROUND allow 2>/dev/null || true
echo "Done"

if [[ -n "$CONFIG" ]]; then
  step "Passing the initial configuration"
  "$ADB" shell mkdir -p "/sdcard/Android/data/$PKG/files"
  "$ADB" push "$CONFIG" "/sdcard/Android/data/$PKG/files/provision-config.json" >/dev/null
  echo "The kiosk imports it on start and deletes the file."
fi

step "Starting the kiosk"
"$ADB" shell am start -n "$PKG/.ui.KioskActivity" >/dev/null
echo
echo "The setup wizard is now open on the tablet: language, PIN, content, exit gesture."
echo "Keep USB debugging allowed until you are sure the PIN is written down (tools/reset-pin.sh needs it)."
