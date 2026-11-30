package com.shilapi.xcertplay

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.shilapi.xcertplay.airplay.UltraSettings
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws one Ultra-style dial in one of the three [UltraSettings.Style]s. It only draws the scale, the
 * value and the needle; the caller draws the numbers in the middle. All paints are allocated once, so a
 * dial can be drawn on every animation frame without garbage.
 */
internal class UltraDialPainter {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val value = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val needle = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val oval = RectF()

    /**
     * @param fraction where the value sits on the scale (0–1).
     * @param majorTicks number of intervals between labelled ticks (Classic only); 0 for none.
     * @param minorPerMajor minor ticks per major interval (Classic only).
     * @param labels text for each major tick (Classic only), or null for unlabelled ticks; an empty text skips that label.
     * @param foreground colour of the track, ticks, labels and needle: white on a dark background, dark on a light one.
     */
    fun draw(
        canvas: Canvas, cx: Float, cy: Float, radius: Float, fraction: Float, color: Int,
        style: UltraSettings.Style, majorTicks: Int = 0, minorPerMajor: Int = 0, labels: List<String>? = null,
        showNeedle: Boolean = true, foreground: Int = Color.WHITE,
    ) {
        this.foreground = foreground
        when (style) {
            UltraSettings.Style.CLASSIC -> classic(canvas, cx, cy, radius, fraction, color, majorTicks, minorPerMajor, labels, showNeedle)
            UltraSettings.Style.SPORT -> sport(canvas, cx, cy, radius, fraction, color)
            UltraSettings.Style.MINIMAL -> minimal(canvas, cx, cy, radius, fraction, color)
        }
    }

    private var foreground = Color.WHITE
    private fun fg(alpha: Int) = UltraGauge.withAlpha(foreground, alpha)

    private fun arcs(canvas: Canvas, cx: Float, cy: Float, radius: Float, fraction: Float, color: Int, width: Float, glowing: Boolean) {
        oval.set(cx - radius, cy - radius, cx + radius, cy + radius)
        track.strokeWidth = width
        track.color = fg(46)
        canvas.drawArc(oval, UltraGauge.START_DEGREES, UltraGauge.SWEEP_DEGREES, false, track)
        if (fraction <= 0f) return
        val sweep = UltraGauge.SWEEP_DEGREES * fraction.coerceIn(0f, 1f)
        if (glowing) {
            glow.strokeWidth = width * 3.2f
            glow.color = UltraGauge.withAlpha(color, 46)
            canvas.drawArc(oval, UltraGauge.START_DEGREES, sweep, false, glow)
        }
        value.strokeWidth = width
        value.color = color
        canvas.drawArc(oval, UltraGauge.START_DEGREES, sweep, false, value)
    }

    private fun classic(
        canvas: Canvas, cx: Float, cy: Float, radius: Float, fraction: Float, color: Int,
        majorTicks: Int, minorPerMajor: Int, labels: List<String>?, showNeedle: Boolean,
    ) {
        arcs(canvas, cx, cy, radius, fraction, color, radius * .035f, glowing = true)
        if (majorTicks > 0) {
            val minorCount = majorTicks * minorPerMajor.coerceAtLeast(1)
            label.textSize = radius * .115f
            label.color = fg(190)
            for (index in 0..minorCount) {
                val major = index % minorPerMajor.coerceAtLeast(1) == 0
                val angle = Math.toRadians(UltraGauge.angle(index.toFloat() / minorCount).toDouble())
                val outer = radius * .90f
                val inner = radius * (if (major) .78f else .84f)
                tick.strokeWidth = radius * (if (major) .022f else .012f)
                tick.color = fg(if (major) 200 else 110)
                val c = cos(angle).toFloat(); val s = sin(angle).toFloat()
                canvas.drawLine(cx + c * inner, cy + s * inner, cx + c * outer, cy + s * outer, tick)
                if (major && labels != null) {
                    val text = labels.getOrNull(index / minorPerMajor.coerceAtLeast(1))?.takeIf { it.isNotEmpty() } ?: continue
                    val at = radius * .64f
                    canvas.drawText(text, cx + c * at, cy + s * at - (label.ascent() + label.descent()) / 2f, label)
                }
            }
        }
        if (!showNeedle) return
        // The needle is a stub along the outside of the dial, so it never covers the numbers in the middle.
        val angle = Math.toRadians(UltraGauge.angle(fraction).toDouble())
        val c = cos(angle).toFloat(); val s = sin(angle).toFloat()
        val inner = radius * .52f
        val outer = radius * .97f
        needle.strokeWidth = radius * .085f
        needle.color = UltraGauge.withAlpha(color, 70)
        canvas.drawLine(cx + c * inner, cy + s * inner, cx + c * outer, cy + s * outer, needle)
        needle.strokeWidth = radius * .03f
        needle.color = foreground
        canvas.drawLine(cx + c * inner, cy + s * inner, cx + c * outer, cy + s * outer, needle)
    }

    private fun sport(canvas: Canvas, cx: Float, cy: Float, radius: Float, fraction: Float, color: Int) {
        val segments = SPORT_SEGMENTS
        val lit = UltraGauge.litSegments(fraction, segments)
        val step = UltraGauge.SWEEP_DEGREES / segments
        val gap = step * .28f
        oval.set(cx - radius * .9f, cy - radius * .9f, cx + radius * .9f, cy + radius * .9f)
        value.strokeCap = Paint.Cap.BUTT
        value.strokeWidth = radius * .16f
        for (index in 0 until segments) {
            val on = index < lit
            // Lit segments brighten towards the value, like a light bar filling up.
            value.color = if (on) UltraGauge.withAlpha(color, 120 + 135 * (index + 1) / lit.coerceAtLeast(1))
                else fg(34)
            canvas.drawArc(oval, UltraGauge.START_DEGREES + index * step + gap / 2f, step - gap, false, value)
        }
        value.strokeCap = Paint.Cap.ROUND
    }

    private fun minimal(canvas: Canvas, cx: Float, cy: Float, radius: Float, fraction: Float, color: Int) {
        arcs(canvas, cx, cy, radius * .92f, fraction, color, radius * .02f, glowing = false)
    }

    companion object {
        const val SPORT_SEGMENTS = 36
    }
}
