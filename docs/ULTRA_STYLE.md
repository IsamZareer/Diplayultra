# Ultra-style gauges (experimental)

DiPlay can make a BYD look and behave much like a car with CarPlay Ultra: CarPlay's map on the instrument cluster with animated gauges around it, and a matching panel next to CarPlay on the centre screen, in one gauge style and one accent colour.

**This is not Apple's CarPlay Ultra.** Ultra runs only in cars whose maker works with Apple: the iPhone draws the gauges from vehicle data in a private format and with design assets made for that car. No accessory can start it. Here the iPhone sends the ordinary CarPlay streams, and DiPlay draws the gauges itself from the read-only vehicle readings it already has. Nothing is written to the car, and the car's own warning lights and alerts stay in charge.

## Turning it on

1. **Cluster:** Settings → Advanced → *CarPlay map on dashboard (experimental)* on, then **View · Ultra (experimental)**. It switches instantly and does not reconnect CarPlay.
2. **Centre screen:** Settings → Display → *Side panel next to CarPlay (experimental)* on, then Settings → Advanced → *Ultra-style gauges (experimental)* → **Ultra-style side panel**.
3. **Look:** in the same Ultra card, pick a **Gauge style** (Classic, Sport, Minimal) and an **Accent colour** (Album artwork, Blue, Teal, Amber, Red, Violet, White). Both apply to the cluster and the side panel at once.

## On the cluster

The map stays live in the middle, with its turn-by-turn guidance and turn card. DiPlay draws over the same region as the map (the saved dashboard shape, including DiLink 3's half-screen):

| Where | What |
| --- | --- |
| Left | Speed dial (0–240 km/h) with the speed in the middle and a P R N D gear strip below |
| Right | Battery dial with the percentage and electric range; a large clock when *Show gear, battery and range* is off |
| Top | Clock |
| Bottom | The current song: cover, title, artist and progress |

- **Ignition sweep:** when the gauges come into view, both needles sweep to the end of the scale and back, as a car's dials do at start-up.
- **Needles** follow the readings with damping instead of jumping. Frames run only while a needle moves; a still dashboard redraws once a second while music plays, or once a minute.
- **Low battery:** the battery dial turns amber at 20% and red at 10%. This is a reading, not a warning: the car's own warning still decides.
- **Album artwork accent:** the accent takes the cover's main colour, brightened so it reads on a dark cluster. A grey, black or white cover keeps the default blue.
- **Native strips:** *Fit gauges between native strips* keeps the gauges inside the area that clusters with top and bottom vehicle strips leave visible. The player uses the same setting.
- The sides are darkened behind the dials so they read over any map; the middle of the map stays clear.
- In Ultra the separate dashboard speedometer and music card are hidden, so the cluster never shows two speedometers. They come back when you choose Map again.

### Readings

Speed (four times a second), gear (once a second) and battery and range (every ten seconds) come from the same read-only readers as the player, over DiPlay's existing local ADB access. A reading older than 2 s (speed) or 3 s (gear, battery) shows **—**. The readers run only while the gauges are visible.

## On the centre screen

With the Ultra side panel on, the panel next to CarPlay shows a clock, a battery dial with the range, the four tyres around a top view of the car (pressure in kPa and, where the car reports it, temperature), and the current song with its progress. On a landscape screen the blocks are stacked; in the band at the bottom of a portrait screen they sit side by side. It follows the app's day and night appearance.

Battery and range come from the battery reading DiPlay already sends to the iPhone when that is on; otherwise the panel reads them itself while it is open. Tyres come from the same reader as the classic panel.

## Files

| File | Role |
| --- | --- |
| `shared/.../airplay/UltraSettings.kt` | Settings; Ultra and the player are two choices of one cluster *View* |
| `common/.../UltraGauge.kt` | Dial geometry, needle damping, sweep timing, battery levels, accent colours |
| `common/.../UltraDialPainter.kt` | Draws a dial in the Classic, Sport or Minimal style |
| `common/.../UltraClusterView.kt` | The cluster gauges |
| `common/.../UltraPanelView.kt` | The side panel layout |
| `common/.../ClusterDashboardView.kt` | Shows the gauges over the map when Ultra is selected |

## Validation

`UltraGaugeTest` covers the geometry, damping, sweep and colours. `UltraClusterTest` covers the settings choice, map/player/Ultra switching, legacy half-width bounds, reader start/stop and stale values, the sweep, hiding the separate speedometer and music card, and renders every style (PNG captures in `common/build/ultra-captures`).

With the change, the repository's CI command builds all three debug APKs and passes lint. The new tests and the existing cluster, settings, translation and host-activity suites pass. The remaining unit-test failures in a sandbox without IPv6 and audio devices (network listener, call audio and microphone tests, one Home map-panel test) fail the same way on the unchanged upstream commit.

These are desktop checks. The gauges still need to be checked in a parked car on each cluster route (DiLink 3 presentation, DiLink 4 and platform-21 ADB windows, DiLink 5/5.1): placement against the native readouts, readability in daylight, and that native warnings stay visible.
