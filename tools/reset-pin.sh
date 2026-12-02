#!/usr/bin/env bash
# Forgotten PIN (spec 12.4). Works only from a computer whose key the tablet already accepted,
# while USB debugging is allowed. The kiosk asks for a new PIN at the next exit gesture.
set -euo pipefail
ADB="${ADB:-adb}"
"$ADB" wait-for-device
"$ADB" shell am broadcast -a app.tabletkiosk.action.RESET_PIN -n app.tabletkiosk/.service.PinResetReceiver
echo "Now make the exit gesture on the tablet and choose a new PIN."
