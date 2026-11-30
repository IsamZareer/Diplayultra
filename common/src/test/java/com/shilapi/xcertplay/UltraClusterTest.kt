package com.shilapi.xcertplay

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import com.shilapi.xcertplay.airplay.ClusterPlayerSettings
import com.shilapi.xcertplay.airplay.UltraSettings
import com.shilapi.xcertplay.hud.BydTyreReading
import com.shilapi.xcertplay.hud.ClusterVehicleReading
import com.shilapi.xcertplay.media.CarPlayNowPlaying
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UltraClusterTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Before fun clear() {
        context.getSharedPreferences("xcertplay_airplay", 0).edit().clear().commit()
        context.getSharedPreferences("diplay", 0).edit().clear().commit()
        ClusterMusicState.publish(CarPlayNowPlaying(), null); idle()
    }

    @Test fun ultraAndPlayerAreOneChoiceAndNeedTheDashboardMap() {
        assertEquals(UltraSettings.VIEW_MAP, UltraSettings.view(context))
        assertEquals(UltraSettings.Style.CLASSIC, UltraSettings.style(context))
        assertEquals(UltraSettings.Accent.ALBUM, UltraSettings.accent(context))
        assertTrue(UltraSettings.vehicle(context))
        assertFalse(UltraSettings.sidePanel(context))

        UltraSettings.saveView(context, UltraSettings.VIEW_ULTRA)
        assertTrue(UltraSettings.selected(context))
        assertFalse("off until the dashboard map is on", UltraSettings.enabled(context))
        AirPlayPersistence.saveClusterMapEnabled(context, true)
        assertTrue(UltraSettings.enabled(context))
        assertFalse(ClusterPlayerSettings.selected(context))

        // The player's own switch clears Ultra, and the shared choice clears the player.
        ClusterPlayerSettings.save(context, true)
        assertFalse(UltraSettings.selected(context))
        assertEquals(UltraSettings.VIEW_PLAYER, UltraSettings.view(context))
        UltraSettings.saveView(context, UltraSettings.VIEW_ULTRA)
        assertFalse(ClusterPlayerSettings.selected(context))
        assertEquals(UltraSettings.VIEW_ULTRA, UltraSettings.view(context))
        UltraSettings.saveView(context, UltraSettings.VIEW_MAP)
        assertFalse(UltraSettings.selected(context))
        assertFalse(ClusterPlayerSettings.selected(context))

        // Unknown stored names fall back to the defaults.
        context.getSharedPreferences("xcertplay_airplay", 0).edit()
            .putString("cluster_player_ultra_style", "NEON").putString("cluster_player_ultra_accent", "PINK").commit()
        assertEquals(UltraSettings.Style.CLASSIC, UltraSettings.style(context))
        assertEquals(UltraSettings.Accent.ALBUM, UltraSettings.accent(context))
    }

    @Test fun ultraKeepsTheMapAndDrawsOverItWhileThePlayerReplacesIt() {
        AirPlayPersistence.saveClusterMapEnabled(context, true)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val map = View(activity.get())
        val dashboard = ClusterDashboardView(activity.get(), map)
        activity.get().setContentView(dashboard); idle()
        val player = dashboard.getChildAt(1)
        val ultra = dashboard.getChildAt(2)
        assertTrue(ultra is UltraClusterView)
        assertEquals(View.GONE, ultra.visibility)

        UltraSettings.saveView(context, UltraSettings.VIEW_ULTRA); idle()
        assertEquals(View.VISIBLE, map.visibility)
        assertEquals(View.GONE, player.visibility)
        assertEquals(View.VISIBLE, ultra.visibility)

        dashboard.setOutputVisible(false); idle()
        assertEquals("a hidden cluster output hides the gauges", View.GONE, ultra.visibility)
        dashboard.setOutputVisible(true); idle()
        assertEquals(View.VISIBLE, ultra.visibility)

        UltraSettings.saveView(context, UltraSettings.VIEW_PLAYER); idle()
        assertEquals(View.GONE, map.visibility)
        assertEquals(View.VISIBLE, player.visibility)
        assertEquals(View.GONE, ultra.visibility)

        UltraSettings.saveView(context, UltraSettings.VIEW_ULTRA); idle()
        AirPlayPersistence.saveClusterMapEnabled(context, false); idle()
        assertEquals(View.GONE, ultra.visibility)
        activity.pause().stop().destroy()
    }

    @Test fun legacyUltraStaysInsideTheHalfWidthProjection() {
        AirPlayPersistence.saveClusterMapEnabled(context, true)
        UltraSettings.saveView(context, UltraSettings.VIEW_ULTRA)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val dashboard = ClusterDashboardView(activity.get(), View(activity.get()), legacyBounds = true)
        activity.get().setContentView(dashboard)
        dashboard.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        dashboard.layout(0, 0, 1920, 720)
        val params = dashboard.getChildAt(2).layoutParams as FrameLayout.LayoutParams
        assertEquals(960, params.width); assertEquals(360, params.height)
        assertEquals(480, params.leftMargin); assertEquals(180, params.topMargin)
        activity.pause().stop().destroy()
    }

    @Test fun readersRunOnlyWhileTheGaugesShowAndLateCallbacksAreIgnored() {
        AirPlayPersistence.saveClusterMapEnabled(context, true)
        UltraSettings.saveView(context, UltraSettings.VIEW_ULTRA)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().visible()
        var speed: ((Int?) -> Unit)? = null
        var vehicle: ((ClusterVehicleReading) -> Unit)? = null
        var speedStarts = 0; var speedStops = 0; var vehicleStops = 0
        val parent = FrameLayout(activity.get())
        val view = UltraClusterView(activity.get(),
            observeVehicle = { listener -> vehicle = listener; { vehicleStops++ } },
            observeSpeed = { listener -> speedStarts++; speed = listener; { speedStops++ } })
        parent.addView(view)
        activity.get().setContentView(parent); idle()
        assertEquals(1, speedStarts)
        assertNotNull(vehicle)

        speed!!(88); idle()
        assertEquals(88, view.speedKmh)
        vehicle!!(ClusterVehicleReading(gear = "D", batteryPercent = 64.0, rangeKm = 312,
            gearAt = android.os.SystemClock.elapsedRealtime(), batteryAt = android.os.SystemClock.elapsedRealtime())); idle()
        assertEquals("D", view.vehicle.gear)
        assertEquals(312, view.vehicle.rangeKm)

        // Without fresh readings the values expire to unknown.
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(4))
        assertNull(view.speedKmh)
        assertNull(view.vehicle.gear)

        // Turning vehicle information off stops only that reader.
        UltraSettings.saveVehicle(context, false); idle()
        assertEquals(1, vehicleStops)
        assertEquals(0, speedStops)

        // Hiding the projection layer stops speed; a late callback cannot revive it.
        val old = speed!!
        parent.visibility = View.INVISIBLE; idle()
        assertEquals(1, speedStops)
        old(120); idle()
        assertNull(view.speedKmh)
        parent.visibility = View.VISIBLE; idle()
        assertEquals(2, speedStarts)
        activity.pause().stop().destroy()
        assertEquals(2, speedStops)
    }

    @Test fun comingIntoViewPlaysTheSweepThenNeedlesFollowTheReadings() {
        AirPlayPersistence.saveClusterMapEnabled(context, true)
        UltraSettings.saveView(context, UltraSettings.VIEW_ULTRA)
        var now = 10_000L
        val activity = Robolectric.buildActivity(Activity::class.java).setup().visible()
        var speed: ((Int?) -> Unit)? = null
        val view = UltraClusterView(activity.get(), observeVehicle = { { } },
            observeSpeed = { listener -> speed = listener; { } }, clock = { now })
        activity.get().setContentView(view); idle()
        assertEquals(10_000L, view.sweepStartedAt)
        speed!!(120); idle()
        view.step(now)
        now += UltraGauge.SWEEP_TOTAL_MILLIS + 1
        view.step(now)
        assertNull("the sweep has ended", view.sweepStartedAt)
        repeat(200) { now += 16; view.step(now) }
        assertEquals(.5f, view.speedNeedle, 0f)
        assertFalse("settled needles ask for no frames", view.step(now + 16))
        activity.pause().stop().destroy()
    }

    @Test fun everyStyleDrawsWithAndWithoutData() {
        val out = File("build/ultra-captures").apply { mkdirs() }
        AirPlayPersistence.saveClusterMapEnabled(context, true)
        UltraSettings.saveView(context, UltraSettings.VIEW_ULTRA)
        val art = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 40, 90)) }
        for (style in UltraSettings.Style.entries) for (vehicleOn in listOf(true, false)) for (withData in listOf(true, false)) {
            UltraSettings.saveStyle(context, style)
            UltraSettings.saveVehicle(context, vehicleOn)
            ClusterMusicState.publish(if (withData) CarPlayNowPlaying(title = "A song with a fairly long title", artist = "Artist",
                elapsedMillis = 60_000, durationMillis = 200_000, playing = true) else CarPlayNowPlaying(), if (withData) art else null)
            idle()
            val activity = Robolectric.buildActivity(Activity::class.java).setup().visible()
            var speed: ((Int?) -> Unit)? = null
            var vehicle: ((ClusterVehicleReading) -> Unit)? = null
            var now = 50_000L
            val view = UltraClusterView(activity.get(),
                observeVehicle = { listener -> vehicle = listener; { } },
                observeSpeed = { listener -> speed = listener; { } }, clock = { now })
            activity.get().setContentView(view); idle()
            if (withData) {
                speed!!(72)
                val at = android.os.SystemClock.elapsedRealtime()
                vehicle?.invoke(ClusterVehicleReading("D", 15.0, 96, at, at))
                idle()
            }
            view.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 1920, 720)
            // Let the ignition sweep finish and the needles settle before the capture.
            now += UltraGauge.SWEEP_TOTAL_MILLIS + 1
            repeat(200) { now += 16; view.step(now) }
            val bitmap = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 70, 60)) }
            view.draw(Canvas(bitmap))
            // The middle of the map stays clear; the sides are darkened behind the dials.
            assertEquals(Color.rgb(40, 70, 60), bitmap.getPixel(960, 360))
            assertTrue(Color.red(bitmap.getPixel(4, 700)) < 40)
            java.io.FileOutputStream(File(out, "ultra-${style.name.lowercase()}-${if (vehicleOn) "vehicle" else "clock"}-${if (withData) "data" else "empty"}.png"))
                .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            activity.pause().stop().destroy()
        }
    }

    @Test fun ultraHidesTheSeparateSpeedometerAndMusicCard() {
        AirPlayPersistence.saveClusterMapEnabled(context, true)
        AirPlayPersistence.saveClusterSpeedometerEnabled(context, true)
        ClusterMusicSettings.saveEnabled(context, true)
        ClusterMusicSettings.savePermanent(context, true)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val root = FrameLayout(activity.get())
        val music = ClusterMusicView(activity.get())
        val speedometer = ClusterSpeedometerView(activity.get()) { listener -> listener(50); { } }
        root.addView(music); root.addView(speedometer)
        activity.get().setContentView(root); idle()
        ClusterMusicState.publish(CarPlayNowPlaying(title = "Song", artist = "Artist"), null); idle()
        assertEquals(View.VISIBLE, music.visibility)
        assertEquals(View.VISIBLE, speedometer.visibility)
        UltraSettings.saveView(context, UltraSettings.VIEW_ULTRA); idle()
        assertEquals(View.GONE, music.visibility)
        assertEquals(View.GONE, speedometer.visibility)
        UltraSettings.saveView(context, UltraSettings.VIEW_MAP); idle()
        assertEquals(View.VISIBLE, music.visibility)
        assertEquals(View.VISIBLE, speedometer.visibility)
        activity.pause().stop().destroy()
    }

    @Test fun sidePanelDrawsTallAndWideLayouts() {
        val out = File("build/ultra-captures").apply { mkdirs() }
        UltraSettings.saveSidePanel(context, true)
        ClusterMusicState.publish(CarPlayNowPlaying(title = "Song", artist = "Artist", elapsedMillis = 1_000,
            durationMillis = 10_000, playing = true), null); idle()
        for ((name, size) in listOf("tall" to (853 to 1300), "wide" to (1440 to 560))) for (night in listOf(true, false)) {
            val activity = Robolectric.buildActivity(Activity::class.java).setup().visible()
            val panel = UltraPanelView(activity.get())
            activity.get().setContentView(panel); idle()
            panel.setNight(night)
            panel.setBattery(82.4, 401)
            panel.setTyres(BydTyreReading(listOf(250, 248, null, 251), listOf(31, 30, null, 32)))
            assertEquals(401, panel.rangeKm)
            panel.setBattery(140.0, -2)
            assertNull("implausible readings are dropped", panel.batteryPercent)
            assertNull(panel.rangeKm)
            panel.setBattery(82.4, 401)
            panel.setPadding(48, 48, 48, 48)
            panel.measure(View.MeasureSpec.makeMeasureSpec(size.first, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(size.second, View.MeasureSpec.EXACTLY))
            panel.layout(0, 0, size.first, size.second)
            val bitmap = Bitmap.createBitmap(size.first, size.second, Bitmap.Config.ARGB_8888)
                .apply { eraseColor(if (night) Color.BLACK else Color.WHITE) }
            repeat(60) { panel.draw(Canvas(bitmap)); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16)) }
            // The activity lays the panel out at its own window size while idling; capture at the panel's size.
            panel.measure(View.MeasureSpec.makeMeasureSpec(size.first, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(size.second, View.MeasureSpec.EXACTLY))
            panel.layout(0, 0, size.first, size.second)
            bitmap.eraseColor(if (night) Color.BLACK else Color.WHITE)
            panel.draw(Canvas(bitmap))
            java.io.FileOutputStream(File(out, "panel-$name-${if (night) "night" else "day"}.png"))
                .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            activity.pause().stop().destroy()
        }
    }
}
