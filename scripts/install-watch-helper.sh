#!/usr/bin/env bash
# Installs Gesture Control's watch helper on a Wear OS watch and grants what only adb can grant:
# WRITE_SECURE_SETTINGS, to switch wireless debugging (and Wi-Fi, when switched off) on, and
# location with background location, to ask for Wi-Fi scans while the watch looks for the hotspot.
# Quick Controls' Watch tile on the phone then brings the watch onto Wi-Fi with debugging on.
#
# Usage: scripts/install-watch-helper.sh SERIAL [APK]
#   SERIAL  the watch as adb lists it, e.g. 100.64.0.10:5556 (through the Watch tile's relay)
#           or the ip:port from the watch's Wireless debugging screen
#   APK     the watch helper APK (default: wear/build/outputs/apk/debug/wear-debug.apk; a
#           downloaded GestureControl-v...-WearOS.apk from Rohit Downloads works too)
set -euo pipefail

serial=${1:?Usage: $0 SERIAL [APK]}
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
apk=${2:-$repo_root/wear/build/outputs/apk/debug/wear-debug.apk}
adb=${ADB:-adb}
[[ -f "$apk" ]] || { echo "APK not found: $apk (build it with ./gradlew :wear:assembleDebug)" >&2; exit 1; }

"$adb" connect "$serial" >/dev/null 2>&1 || true
[[ "$("$adb" -s "$serial" shell pm has-feature android.hardware.type.watch 2>/dev/null)" == *true* ]] \
  || { echo "$serial is not a watch adb can reach" >&2; exit 1; }
"$adb" -s "$serial" install -r "$apk"
"$adb" -s "$serial" shell pm grant com.rohitvarma.gesturecontrol android.permission.WRITE_SECURE_SETTINGS
"$adb" -s "$serial" shell pm grant com.rohitvarma.gesturecontrol android.permission.POST_NOTIFICATIONS 2>/dev/null || true
for permission in ACCESS_COARSE_LOCATION ACCESS_FINE_LOCATION ACCESS_BACKGROUND_LOCATION; do
  "$adb" -s "$serial" shell pm grant com.rohitvarma.gesturecontrol "android.permission.$permission"
done
echo "Watch helper installed on $serial; wireless debugging can now be switched on from the phone's Watch tile."
