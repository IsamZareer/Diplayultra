#!/bin/sh
# Grants DiPlay every permission and special access it can use, over adb from a computer
# connected to the head unit (USB or network). Run it once after installing, with the car parked.
#
#   ./scripts/grant-permissions.sh                      # the debug / Ultra test build
#   ./scripts/grant-permissions.sh com.shihab.diplay    # the official release build
#
# A permission that this Android version does not have is skipped, not an error.
set -u
PKG="${1:-com.shihab.diplay.hudtest}"

if ! adb shell pm path "$PKG" >/dev/null 2>&1; then
    echo "$PKG is not installed on the connected device." >&2
    exit 1
fi

grant() {
    if adb shell pm grant "$PKG" "android.permission.$1" >/dev/null 2>&1; then
        echo "granted   $1"
    else
        echo "skipped   $1 (not on this Android version)"
    fi
}

allow() {
    if adb shell appops set "$PKG" "$1" allow >/dev/null 2>&1; then
        echo "allowed   $1"
    else
        echo "skipped   $1 (not on this Android version)"
    fi
}

# Runtime permissions: location (wireless setup and GPS to the iPhone), Bluetooth and nearby
# Wi-Fi (wireless CarPlay), microphone (Siri and calls), notifications, local network, and
# storage for diagnostic reports on Android 7-9.
for permission in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION BLUETOOTH_CONNECT NEARBY_WIFI_DEVICES \
    RECORD_AUDIO POST_NOTIFICATIONS ACCESS_LOCAL_NETWORK WRITE_EXTERNAL_STORAGE; do
    grant "$permission"
done

# Special access: draw over other apps (centre map card, launcher bubble), modify system settings,
# usage access (BYD navigation card), install updates, and VPN consent (wired CarPlay's local link).
for op in SYSTEM_ALERT_WINDOW WRITE_SETTINGS GET_USAGE_STATS REQUEST_INSTALL_PACKAGES ACTIVATE_VPN; do
    allow "$op"
done

# Keep DiPlay out of battery optimisation so the connection survives in the background.
adb shell dumpsys deviceidle whitelist +"$PKG" >/dev/null 2>&1 && echo "allowed   background running"

# Accessibility services: wheel keys (Siri, play/pause, map zoom) and USB-permission auto-confirm.
# They are added to the services already enabled, never replacing them.
current=$(adb shell settings get secure enabled_accessibility_services | tr -d '\r')
for service in WheelKeyService UsbAutoConfirmService; do
    component="$PKG/com.shilapi.xcertplay.$service"
    case "$current" in
        *"$component"*) ;;
        null|"") current="$component" ;;
        *) current="$current:$component" ;;
    esac
done
adb shell settings put secure enabled_accessibility_services "$current"
adb shell settings put secure accessibility_enabled 1
echo "enabled   accessibility: wheel keys, USB auto-confirm"

# DiPlay reads speed, gear, battery and tyres through the head unit's own adbd on port 5555.
# This turns it on until the next reboot (many BYD units also have "ADB over network" in
# developer options, which keeps it on). DiPlay then asks once on the car's screen; tap
# "Always allow".
adb tcpip 5555 >/dev/null 2>&1 && echo "enabled   ADB over network on port 5555 (until reboot)"

echo
echo "Done. Open DiPlay > Settings > Connection, tap \"Check ADB access\", then allow DiPlay on the car screen (tick Always allow)."
