package com.shilapi.xcertplay

import com.shilapi.xcertplay.airplay.UltraSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UltraGaugeTest {
    @Test fun dialRunsClockwiseFromHalfPastSevenToHalfPastFour() {
        assertEquals(135f, UltraGauge.angle(0f), 0f)
        assertEquals("the middle of the scale is straight up", 270f, UltraGauge.angle(.5f), 0f)
        assertEquals(405f, UltraGauge.angle(1f), 0f)
        assertEquals(405f, UltraGauge.angle(3f), 0f)
        assertEquals(135f, UltraGauge.angle(-1f), 0f)
        assertEquals(.5f, UltraGauge.fraction(110f, UltraGauge.SPEED_MAX_KMH.toFloat()), 0f)
        assertEquals(1f, UltraGauge.fraction(300f, UltraGauge.SPEED_MAX_KMH.toFloat()), 0f)
        assertEquals(0f, UltraGauge.fraction(Float.NaN, 100f), 0f)
        assertEquals(0f, UltraGauge.fraction(50f, 0f), 0f)
    }

    @Test fun needleApproachesItsTargetAndSettles() {
        var needle = 0f
        assertEquals("no time, no movement", 0f, UltraGauge.approach(needle, 1f, 0L), 0f)
        needle = UltraGauge.approach(needle, 1f, 140L)
        assertEquals("one time constant covers about 63%", .632f, needle, .01f)
        repeat(100) { needle = UltraGauge.approach(needle, 1f, 16L) }
        assertEquals("settles exactly, so frames stop", 1f, needle, 0f)
        needle = UltraGauge.approach(needle, .25f, 50L)
        assertTrue(needle < 1f && needle > .25f)
    }

    @Test fun ignitionSweepRisesHoldsFallsAndEnds() {
        assertNull(UltraGauge.sweep(-1L))
        assertEquals(0f, UltraGauge.sweep(0L)!!, 0f)
        var previous = -1f
        for (t in 0L..UltraGauge.SWEEP_UP_MILLIS step 50L) {
            val value = UltraGauge.sweep(t)!!
            assertTrue("rises at $t", value >= previous)
            previous = value
        }
        assertEquals(1f, UltraGauge.sweep(UltraGauge.SWEEP_UP_MILLIS + 10L)!!, 0f)
        assertEquals(1f, UltraGauge.sweep(UltraGauge.SWEEP_UP_MILLIS + UltraGauge.SWEEP_HOLD_MILLIS - 1)!!, 0f)
        val late = UltraGauge.sweep(UltraGauge.SWEEP_TOTAL_MILLIS - 1)!!
        assertTrue("almost back to zero: $late", late < .01f)
        assertNull(UltraGauge.sweep(UltraGauge.SWEEP_TOTAL_MILLIS))
    }

    @Test fun batteryWarnsOnlyWhenLow() {
        assertEquals(UltraGauge.BatteryLevel.NORMAL, UltraGauge.batteryLevel(null))
        assertEquals(UltraGauge.BatteryLevel.NORMAL, UltraGauge.batteryLevel(20.5))
        assertEquals(UltraGauge.BatteryLevel.LOW, UltraGauge.batteryLevel(20.0))
        assertEquals(UltraGauge.BatteryLevel.LOW, UltraGauge.batteryLevel(10.1))
        assertEquals(UltraGauge.BatteryLevel.CRITICAL, UltraGauge.batteryLevel(10.0))
        assertEquals(UltraGauge.BatteryLevel.CRITICAL, UltraGauge.batteryLevel(0.0))
        val accent = 0xFF112233.toInt()
        assertEquals(accent, UltraGauge.batteryColor(UltraGauge.BatteryLevel.NORMAL, accent))
        assertTrue(UltraGauge.batteryColor(UltraGauge.BatteryLevel.LOW, accent) != accent)
    }

    @Test fun gearsAndSegments() {
        assertEquals(0, UltraGauge.gearIndex("P"))
        assertEquals(3, UltraGauge.gearIndex(" d "))
        assertNull(UltraGauge.gearIndex("S"))
        assertNull(UltraGauge.gearIndex(null))
        assertEquals(0, UltraGauge.litSegments(0f, 36))
        assertEquals("any speed lights one segment", 1, UltraGauge.litSegments(.001f, 36))
        assertEquals(18, UltraGauge.litSegments(.5f, 36))
        assertEquals(36, UltraGauge.litSegments(2f, 36))
        assertEquals(0, UltraGauge.litSegments(.5f, 0))
        assertEquals(listOf(0, 20, 40, 60, 80, 100, 120, 140, 160, 180, 200, 220), UltraGauge.speedLabels())
    }

    @Test fun fixedAccentsIgnoreTheAlbum() {
        val vivid = 0xFFD02020.toInt()
        for (accent in UltraSettings.Accent.entries.filter { it != UltraSettings.Accent.ALBUM }) {
            assertEquals(accent.rgb, UltraGauge.accent(accent, vivid))
        }
    }

    @Test fun albumAccentKeepsTheHueAndStaysReadableOnTheCluster() {
        val darkRed = 0xFF601010.toInt()
        val accent = UltraGauge.accent(UltraSettings.Accent.ALBUM, darkRed)
        val hsv = UltraGauge.rgbToHsv(accent)
        assertEquals("red stays red", 0f, hsv[0], 2f)
        assertTrue("bright enough: ${hsv[2]}", hsv[2] >= .9f)
        assertTrue("saturated but not neon: ${hsv[1]}", hsv[1] in .55f..0.85f)
        // A grey, black or missing cover has no hue to follow.
        assertEquals(UltraSettings.Accent.ALBUM.rgb, UltraGauge.accent(UltraSettings.Accent.ALBUM, 0xFF808080.toInt()))
        assertEquals(UltraSettings.Accent.ALBUM.rgb, UltraGauge.accent(UltraSettings.Accent.ALBUM, 0xFF050505.toInt()))
        assertEquals(UltraSettings.Accent.ALBUM.rgb, UltraGauge.accent(UltraSettings.Accent.ALBUM, null))
    }

    @Test fun hsvRoundTripsAndAlphaIsReplaced() {
        for (color in listOf(0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFF3D9BFF, 0xFFFFB02E, 0xFF000000, 0xFFFFFFFF)) {
            val hsv = UltraGauge.rgbToHsv(color.toInt())
            assertEquals(color.toInt(), UltraGauge.hsvToRgb(hsv[0], hsv[1], hsv[2]))
        }
        assertEquals(0x80123456.toInt(), UltraGauge.withAlpha(0xFF123456.toInt(), 128))
        assertEquals(0x00123456, UltraGauge.withAlpha(0xFF123456.toInt(), -5))
    }
}
