# Ultra-style gauges (experimental)

DiPlay can make a BYD look and behave much like a car with CarPlay Ultra: CarPlay's map on the instrument cluster with animated gauges around it, and a matching panel next to CarPlay on the centre screen, in one gauge style and one accent colour.

**This is not Apple's CarPlay Ultra.** Ultra runs only in cars whose maker works with Apple: the iPhone draws the gauges from vehicle data in a private format and with design assets made for that car. No accessory can start it. Here the iPhone sends the ordinary CarPlay streams, and DiPlay draws the gauges itself from the read-only vehicle readings it already has. Nothing is written to the car, and the car's own warning lights and alerts stay in charge.

## Turning it on

1. **Cluster:** Settings → Advanced → *CarPlay map on dashboard (experimental)* on, then **View · Ultra (experimental)**. It switches instantly and does not reconnect CarPlay.
2. **Centre screen:** Settings → Advanced → Display (experimental) → *Side panel next to CarPlay (experimental)* on, then Settings → Advanced → *Ultra-style gauges (experimental)* → **Ultra-style side panel**.
3. **Look:** in the same Ultra card, pick a **Gauge style** (Classic, Sport, Minimal) and an **Accent colour** (Album artwork, Blue, Teal, Amber, Red, Violet, White). Both apply to the cluster and the side panel at once.

## On the cluster

The layout follows the CarPlay Ultra instrument cluster: two large round dials on black, and the map, the tyres or the current song between them. DiPlay draws it over the same region as the dashboard map (the saved dashboard shape, including DiLink 3's half-screen).

| Where | What |
| --- | --- |
| Left dial | Speed, 0–220 km/h, numbers every 20. The electric range sits in the band at the bottom of the dial, and the battery level is the white arc outside it, like a fuel gauge. |
| Right dial | Battery charge on a 0–10 (× 10%) scale with the low end in red, the gear (P, R, N, D and its name) in the middle and the percentage in the bottom band. With *Show gear, battery and range* off it shows the time. |
| Centre | **Map**: the live CarPlay map through a rounded window (everything else is black). **Tyres**: the four pressures in bar around a car seen from above. **Now playing**: cover, title and artist. Choose it with *Centre*. |
| Top | The time |

- **Dial look:** each dial has a fine scale (ticks every 2 km/h), a band that fills the scale up to the value, and a black centre with an accent ring lit up to the value. Where the band's edge crosses a number, the number is drawn in two tones.
- **Gauge styles:** *Classic* fills with a silver band on a face tinted with the accent (dark green with the default teal). *Sport* fills with orange on graphite. *Minimal* has no band, only the accent ring.
- **Accent colour:** teal by default. *Album artwork* takes the cover's main colour, brightened so it reads on a dark cluster; a grey, black or white cover keeps teal.
- **Ignition sweep:** when the gauges come into view, both dials fill to the end of their scale and empty again, as a car's dials do at start-up. After that they follow the readings with damping instead of jumping. Frames run only while a dial moves.
- **Native strips:** *Fit gauges between native strips* keeps the dials inside the area that clusters with top and bottom vehicle strips leave visible. The player uses the same setting.
- In Ultra the separate dashboard speedometer and music card are hidden, so the cluster never shows two speedometers. They come back when you choose Map again.
- No Aston Martin or other carmaker branding is drawn.

### Readings

Speed (four times a second), gear (once a second) and battery and range (every ten seconds) come from the same read-only readers as the player, over DiPlay's existing local ADB access; tyres (every ten seconds) from the same reader as the side panel, only while the Tyres centre shows. A reading older than 2 s (speed) or 3 s (gear, battery) shows **—**. The readers run only while the gauges are visible.

## On the centre screen

With the Ultra side panel on, the panel next to CarPlay shows a clock, the battery dial in the same style as the cluster (range in its bottom band), the four tyre pressures in bar around the car, and the current song with its progress. On a landscape screen the blocks are stacked; in the band at the bottom of a portrait screen they sit side by side. It follows the app's day and night appearance.

Battery and range come from the battery reading DiPlay already sends to the iPhone when that is on; otherwise the panel reads them itself while it is open. Tyres come from the same reader as the classic panel.

## Files

| File | Role |
| --- | --- |
| `shared/.../airplay/UltraSettings.kt` | Settings; Ultra and the player are two choices of one cluster *View* |
| `common/.../UltraGauge.kt` | Dial geometry, needle damping, sweep timing, battery levels, accent colours |
| `common/.../UltraDialPainter.kt` | Draws a dial in the Classic, Sport or Minimal style |
| `common/.../UltraCarPainter.kt` | The car seen from above and the tyre pressures |
| `common/.../UltraClusterView.kt` | The cluster gauges |
| `common/.../UltraPanelView.kt` | The side panel layout |
| `common/.../ClusterDashboardView.kt` | Shows the gauges over the map when Ultra is selected |

## Validation

`UltraGaugeTest` covers the geometry, damping, sweep and colours. `UltraClusterTest` covers the settings choice, map/player/Ultra switching, legacy half-width bounds, reader start/stop and stale values, the sweep, hiding the separate speedometer and music card, and renders every style and centre (PNG captures in `common/build/ultra-captures`).

With the change, the repository's CI command builds all three debug APKs and passes lint. The new tests and the existing cluster, settings, translation and host-activity suites pass. The remaining unit-test failures in a sandbox without IPv6 and audio devices (network listener, call audio and microphone tests, one Home map-panel test) fail the same way on the unchanged upstream commit.

These are desktop checks. The gauges still need to be checked in a parked car on each cluster route (DiLink 3 presentation, DiLink 4 and platform-21 ADB windows, DiLink 5/5.1): placement against the native readouts, readability in daylight, and that native warnings stay visible.
