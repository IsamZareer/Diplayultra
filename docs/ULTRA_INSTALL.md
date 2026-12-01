# Install the Ultra build

The Ultra build is DiPlay with the [Ultra-style gauges](ULTRA_STYLE.md). Its package is
`com.shihab.diplay.hudtest`, so it installs next to the official DiPlay (`com.shihab.diplay`)
instead of replacing it. Both are named DiPlay on the head unit; run only one at a time.

## 1. It needs an iPhone identity to connect

CarPlay only starts when the app can prove to the iPhone that it is an accessory. The source
build has no such identity: upstream keeps the authentication files out of the source on purpose.
An APK built without them installs and opens, but cannot start CarPlay, so the cluster gauges
never appear.

To build an APK that connects, put your two runtime files in a folder outside the repository and
build the standalone variant (see [Build DiPlay](BUILD.md#build-a-standalone-car-test-apk)):

```text
runtime-assets/
└── offline-mfi/
    ├── identity.pk8
    └── certificate.p7b
```

```sh
DIPLAY_AUTH_ASSETS_DIR=/absolute/path/to/runtime-assets ./gradlew :mobile:assembleStandaloneDebug
```

The APK is `mobile/build/outputs/apk/debug/mobile-debug.apk`.

## 2. Install

With the car parked, either install the APK the way your head unit allows (USB stick and file
manager), or from a computer with adb:

```sh
adb install -r mobile-debug.apk
```

A debug APK is signed with the key of the machine that built it. An APK built on another machine
cannot update it in place: uninstall first (this clears its settings).

## 3. Grant permissions with adb

From a computer connected to the head unit over adb:

```sh
./scripts/grant-permissions.sh
```

It grants location, Bluetooth, nearby Wi-Fi, microphone, notifications and local network; allows
drawing over other apps, system settings, usage access, update installs and the VPN used by wired
CarPlay; keeps DiPlay out of battery optimisation; adds the wheel-key and USB auto-confirm
accessibility services to those already on; and turns on ADB over network (port 5555) until the
next reboot. Skipped lines are permissions that your Android version does not have.

The same commands by hand (replace the package for the official app):

```sh
PKG=com.shihab.diplay.hudtest
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION BLUETOOTH_CONNECT NEARBY_WIFI_DEVICES RECORD_AUDIO POST_NOTIFICATIONS; do
  adb shell pm grant $PKG android.permission.$p
done
for op in SYSTEM_ALERT_WINDOW WRITE_SETTINGS GET_USAGE_STATS REQUEST_INSTALL_PACKAGES ACTIVATE_VPN; do
  adb shell appops set $PKG $op allow
done
adb shell dumpsys deviceidle whitelist +$PKG
adb shell settings get secure enabled_accessibility_services   # note what is already there
adb shell settings put secure enabled_accessibility_services "<existing>:$PKG/com.shilapi.xcertplay.WheelKeyService"
adb shell settings put secure accessibility_enabled 1
adb tcpip 5555
```

## 4. Let DiPlay read the car

The gauges read speed, gear, battery, range and tyres through the head unit's own ADB on port 5555.

1. Turn on ADB over network: `adb tcpip 5555` (above) until the next reboot, or **ADB over
   network / wireless debugging** in the head unit's developer options to keep it on.
2. Open DiPlay → **Settings → Connection**, tap **Check ADB access**, and on the car's screen allow
   DiPlay with **Always allow** ticked.

Without this, CarPlay still works but the dials show "—".

## 5. Connect CarPlay

Follow [Install and connect](INSTALL.md): wireless through the car hotspot (Settings → Connection →
Connection setup), or USB with a data cable.

## 6. Turn on Ultra

1. **Settings → Advanced → CarPlay map on dashboard (experimental)**: on. On DiLink 4 or a
   platform-21 car, also turn on its cluster route in the same card and tap **Authorize ADB / retry
   cluster routing**.
2. In the same card: **View · Ultra (experimental)**.
3. **Settings → Advanced → Ultra-style gauges (experimental)**: choose the gauge style (Classic,
   Sport, Minimal), the centre (Map, Tyres, Now playing) and the accent colour. If the dials overlap
   the car's own top or bottom strips, turn on **Fit gauges between native strips**.
4. Optional: **Settings → Advanced → Display (experimental) → Side panel next to CarPlay**, then **Ultra-style side panel** in
   the Ultra card.

Check the cluster while parked: the car's own warning lights must stay visible.
