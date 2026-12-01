package com.shilapi.xcertplay

import com.shilapi.xcertplay.airplay.UltraSettings
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Geometry, motion and colour rules shared by the Ultra-style cluster gauges ([UltraClusterView]) and the
 * Ultra side panel ([UltraPanelView]). Pure functions, so the behaviour is testable without drawing.
 *
 * Angles use Android's canvas convention: 0° points right (3 o'clock) and angles grow clockwise. A dial
 * starts at half past seven ([START_DEGREES]) and sweeps [SWEEP_DEGREES] clockwise over the top to half
 * past four; the gap at the bottom holds the dial's info band (range, battery).
 */
internal object UltraGauge {
    const val START_DEGREES = 135f
    const val SWEEP_DEGREES = 270f

    /** Speed scale of the dial in km/h. Faster readings fill the whole scale. */
    const val SPEED_MAX_KMH = 220

    /** Labelled speed ticks every 20 km/h, medium ticks every 10 km/h, fine ticks every 2 km/h. */
    const val SPEED_MAJOR_STEP = 20
    const val SPEED_MINOR_STEP = 10
    const val SPEED_FINE_STEP = 2

    /** Battery at or below this level is drawn as low (amber), and as critical (red) at [CRITICAL_PERCENT]. */
    const val LOW_PERCENT = 20.0
    const val CRITICAL_PERCENT = 10.0

    /** Needle response: an exponential approach with this time constant, close to a damped analogue needle. */
    const val NEEDLE_TIME_CONSTANT_MILLIS = 140f

    /** The ignition sweep: up to the end of the scale, a short hold, and back down. */
    const val SWEEP_UP_MILLIS = 700L
    const val SWEEP_HOLD_MILLIS = 150L
    const val SWEEP_DOWN_MILLIS = 750L
    const val SWEEP_TOTAL_MILLIS = SWEEP_UP_MILLIS + SWEEP_HOLD_MILLIS + SWEEP_DOWN_MILLIS

    val GEARS = listOf("P", "R", "N", "D")

    enum class BatteryLevel { NORMAL, LOW, CRITICAL }

    fun fraction(value: Float, max: Float): Float =
        if (max <= 0f || value.isNaN()) 0f else (value / max).coerceIn(0f, 1f)

    fun angle(fraction: Float): Float = START_DEGREES + SWEEP_DEGREES * fraction.coerceIn(0f, 1f)

    /**
     * Moves [current] towards [target] after [elapsedMillis], like a damped needle. A gap smaller than
     * [snap] closes at once, so the view stops asking for frames when the needle has arrived.
     */
    fun approach(current: Float, target: Float, elapsedMillis: Long, snap: Float = .002f): Float {
        if (elapsedMillis <= 0L) return current
        val next = current + (target - current) * (1f - exp(-elapsedMillis / NEEDLE_TIME_CONSTANT_MILLIS))
        return if (kotlin.math.abs(target - next) < snap) target else next
    }

    /**
     * Position of the ignition sweep, as a fraction of the scale, [elapsedMillis] after it began;
     * null once the sweep has finished (or for a negative time).
     */
    fun sweep(elapsedMillis: Long): Float? = when {
        elapsedMillis < 0L -> null
        elapsedMillis < SWEEP_UP_MILLIS -> easeOut(elapsedMillis.toFloat() / SWEEP_UP_MILLIS)
        elapsedMillis < SWEEP_UP_MILLIS + SWEEP_HOLD_MILLIS -> 1f
        elapsedMillis < SWEEP_TOTAL_MILLIS ->
            1f - easeInOut((elapsedMillis - SWEEP_UP_MILLIS - SWEEP_HOLD_MILLIS).toFloat() / SWEEP_DOWN_MILLIS)
        else -> null
    }

    private fun easeOut(t: Float): Float { val u = 1f - t.coerceIn(0f, 1f); return 1f - u * u * u }

    private fun easeInOut(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < .5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
    }

    fun batteryLevel(percent: Double?): BatteryLevel = when {
        percent == null -> BatteryLevel.NORMAL
        percent <= CRITICAL_PERCENT -> BatteryLevel.CRITICAL
        percent <= LOW_PERCENT -> BatteryLevel.LOW
        else -> BatteryLevel.NORMAL
    }

    /** Index of [gear] in [GEARS], or null for an unknown or missing gear. */
    fun gearIndex(gear: String?): Int? = gear?.trim()?.uppercase()?.let { GEARS.indexOf(it) }?.takeIf { it >= 0 }

    /** How many of [segments] lit segments show [fraction] (the Sport style). Any non-zero value lights one. */
    fun litSegments(fraction: Float, segments: Int): Int {
        if (segments <= 0 || fraction <= 0f) return 0
        return (fraction.coerceIn(0f, 1f) * segments).roundToInt().coerceIn(1, segments)
    }

    /** Speed values that carry a label on the dial: 0, 20, … [SPEED_MAX_KMH]. */
    fun speedLabels(): List<Int> = (0..SPEED_MAX_KMH step SPEED_MAJOR_STEP).toList()

    /**
     * The accent colour to draw with. A fixed accent is used as is. [UltraSettings.Accent.ALBUM] takes the
     * artwork's dominant colour, lifted so it stays readable on a dark cluster; a grey, black or white
     * cover (or no cover) has no usable hue and keeps the default blue.
     */
    fun accent(accent: UltraSettings.Accent, albumColor: Int?): Int {
        if (accent != UltraSettings.Accent.ALBUM || albumColor == null) return accent.rgb
        val hsv = rgbToHsv(albumColor)
        if (hsv[1] < .18f || hsv[2] < .12f) return accent.rgb
        return hsvToRgb(hsv[0], max(hsv[1], .55f).coerceAtMost(.85f), max(hsv[2], .90f))
    }

    /** [color] with its alpha replaced by [alpha] (0–255). */
    fun withAlpha(color: Int, alpha: Int): Int = (alpha.coerceIn(0, 255) shl 24) or (color and 0xFFFFFF)

    /** Warning colours for a low battery; the accent otherwise. */
    fun batteryColor(level: BatteryLevel, accent: Int): Int = when (level) {
        BatteryLevel.CRITICAL -> 0xFFFF4D4D.toInt()
        BatteryLevel.LOW -> 0xFFFFB02E.toInt()
        BatteryLevel.NORMAL -> accent
    }

    internal fun rgbToHsv(color: Int): FloatArray {
        val r = (color shr 16 and 0xFF) / 255f
        val g = (color shr 8 and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val hue = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        val saturation = if (maxC == 0f) 0f else delta / maxC
        return floatArrayOf(hue, saturation, maxC)
    }

    internal fun hsvToRgb(hue: Float, saturation: Float, value: Float): Int {
        val h = ((hue % 360f) + 360f) % 360f
        val c = value * saturation
        val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
        val m = value - c
        val (r, g, b) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun channel(v: Float) = ((v + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }
}
