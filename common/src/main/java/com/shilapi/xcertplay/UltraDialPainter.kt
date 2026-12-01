package com.shilapi.xcertplay

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.shilapi.xcertplay.airplay.UltraSettings
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws one round Ultra-style dial:
 *
 * - a face tinted with the accent towards its rim, inside a thin bezel;
 * - a scale of fine, medium and labelled ticks from half past seven to half past four;
 * - a band that fills the scale up to the value (silver in Classic, orange in Sport, none in Minimal),
 *   with the ticks and numbers inside the band drawn dark;
 * - a black centre disc ringed with the accent, lit up to the value;
 * - the info band in the gap at the bottom of the scale, and optionally a level arc outside it.
 *
 * The caller draws the value in the middle ([drawValue]) and the info text ([drawInfo]). Paints, paths and
 * shaders are reused, so a dial can be drawn on every animation frame without garbage.
 */
internal class UltraDialPainter {
    /** A scale from 0 to [max]: fine ticks every [fine], medium every [medium], labels every [label]. */
    data class Scale(
        val max: Float,
        val fine: Float,
        val medium: Float,
        val label: Float,
        /** Shown label value = tick value / [labelDivisor] (a battery dial labels 0–10 for 0–100%). */
        val labelDivisor: Float = 1f,
        /** Labels at or below this value are red (a low-battery zone, like a tachometer's red line). */
        val redAtOrBelow: Float? = null,
        /** Small text along the lower left of the scale, like "RPM × 1000". */
        val caption: String? = null,
    )

    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val caption = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = .08f
    }
    private val value = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val info = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val bandPath = Path()
    private val captionPath = Path()
    private val oval = RectF()
    private val inner = RectF()

    // Shaders depend on the dial's position, size and colours; rebuilt only when one of them changes.
    private var faceKey = 0L
    private var faceShader: Shader? = null
    private var bandKey = 0L
    private var bandShader: Shader? = null

    fun draw(
        canvas: Canvas, cx: Float, cy: Float, r: Float, fraction: Float, scale: Scale,
        style: UltraSettings.Style, accent: Int, level: Float? = null,
    ) {
        val f = fraction.coerceIn(0f, 1f)
        val band = style != UltraSettings.Style.MINIMAL
        val sport = style == UltraSettings.Style.SPORT

        // Face: black in the middle, tinted towards the rim.
        val tint = if (sport) Color.rgb(40, 40, 42) else faceTint(accent)
        val key = (cx.toBits().toLong() shl 32) xor r.toBits().toLong() xor (tint.toLong() shl 7) xor cy.toBits().toLong()
        if (key != faceKey || faceShader == null) {
            faceKey = key
            faceShader = RadialGradient(cx, cy, r, intArrayOf(Color.BLACK, Color.BLACK, tint, tint),
                floatArrayOf(0f, .55f, .9f, 1f), Shader.TileMode.CLAMP)
        }
        face.shader = faceShader
        canvas.drawCircle(cx, cy, r * .985f, face)
        face.shader = null

        // Bezel.
        line.strokeWidth = r * .012f
        line.color = Color.argb(150, 150, 160, 157)
        canvas.drawCircle(cx, cy, r * .985f, line)

        // Info band in the gap at the bottom of the scale.
        val outerR = r * .955f
        val innerR = r * .64f
        val bandGap = 360f - UltraGauge.SWEEP_DEGREES
        sector(UltraGauge.START_DEGREES - bandGap, bandGap, outerR, innerR, cx, cy)
        fill.shader = null
        fill.color = if (sport) Color.rgb(44, 44, 46) else blend(tint, Color.rgb(150, 160, 156), .14f)
        canvas.drawPath(path, fill)

        // Value band.
        val bandOn = band && f > 0f
        if (bandOn) {
            sector(UltraGauge.START_DEGREES, UltraGauge.SWEEP_DEGREES * f, outerR, innerR, cx, cy)
            bandPath.set(path)
            if (sport) {
                fill.shader = null
                fill.color = SPORT_ORANGE
            } else {
                val bandK = key xor 0x5A5A5A
                if (bandK != bandKey || bandShader == null) {
                    bandKey = bandK
                    bandShader = RadialGradient(cx, cy, outerR,
                        intArrayOf(blend(tint, Color.rgb(170, 186, 180), .80f), Color.rgb(216, 226, 222), Color.rgb(245, 248, 247)),
                        floatArrayOf(innerR / outerR, .84f, 1f), Shader.TileMode.CLAMP)
                }
                fill.shader = bandShader
            }
            canvas.drawPath(bandPath, fill)
            fill.shader = null
        }

        // Ticks, numbers and caption: light on the face, then dark again clipped to the band, so a number
        // that the band's edge crosses is drawn in two tones.
        scale(canvas, cx, cy, r, scale, dark = false)
        if (bandOn) {
            val saved = canvas.save()
            canvas.clipPath(bandPath)
            scale(canvas, cx, cy, r, scale, dark = true)
            canvas.restoreToCount(saved)
        }

        // Centre disc and its accent ring, lit up to the value.
        fill.color = Color.BLACK
        canvas.drawCircle(cx, cy, innerR, fill)
        val ringR = r * .595f
        inner.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR)
        line.strokeWidth = r * .018f
        val ring = if (sport) Color.rgb(120, 122, 124) else accent
        line.color = UltraGauge.withAlpha(ring, 55)
        canvas.drawArc(inner, 0f, 360f, false, line)
        if (f > 0f) {
            line.color = ring
            canvas.drawArc(inner, UltraGauge.START_DEGREES, UltraGauge.SWEEP_DEGREES * f, false, line)
        }

        // Level arc outside the bezel, across the left half of the gap (like a fuel gauge).
        if (level != null) {
            val lr = r * 1.045f
            oval.set(cx - lr, cy - lr, cx + lr, cy + lr)
            line.strokeWidth = r * .02f
            line.color = Color.argb(70, 255, 255, 255)
            canvas.drawArc(oval, UltraGauge.START_DEGREES, -bandGap / 2f, false, line)
            val l = level.coerceIn(0f, 1f)
            if (l > 0f) {
                line.color = Color.WHITE
                canvas.drawArc(oval, UltraGauge.START_DEGREES, -bandGap / 2f * l, false, line)
            }
        }
    }

    private fun scale(canvas: Canvas, cx: Float, cy: Float, r: Float, scale: Scale, dark: Boolean) {
        val steps = (scale.max / scale.fine).toInt().coerceAtLeast(1)
        label.textSize = r * .115f
        for (index in 0..steps) {
            val v = index * scale.fine
            val angle = UltraGauge.angle(v / scale.max)
            val isLabel = isMultiple(v, scale.label)
            val isMedium = isMultiple(v, scale.medium)
            val rad = Math.toRadians(angle.toDouble())
            val c = cos(rad).toFloat(); val s = sin(rad).toFloat()
            val from = r * when { isLabel -> .845f; isMedium -> .865f; else -> .895f }
            val to = r * .935f
            tick.strokeWidth = r * when { isLabel -> .016f; isMedium -> .012f; else -> .007f }
            tick.color = if (dark) Color.argb(if (isMedium) 230 else 170, 24, 30, 28)
                else Color.argb(if (isLabel || isMedium) 235 else 150, 255, 255, 255)
            canvas.drawLine(cx + c * from, cy + s * from, cx + c * to, cy + s * to, tick)
            if (isLabel) {
                val red = scale.redAtOrBelow?.let { v <= it + .001f } == true
                label.color = when {
                    red && dark -> Color.rgb(150, 20, 16)
                    red -> RED
                    dark -> Color.rgb(24, 30, 28)
                    else -> Color.WHITE
                }
                val lr = r * .74f
                canvas.drawText(formatLabel(v / scale.labelDivisor), cx + c * lr, cy + s * lr - (label.ascent() + label.descent()) / 2f, label)
            }
        }
        scale.caption?.let { text ->
            // Along the inside of the scale at the lower left, reading upwards from the start of the scale.
            val cr = r * .648f
            captionPath.reset()
            inner.set(cx - cr, cy - cr, cx + cr, cy + cr)
            captionPath.addArc(inner, UltraGauge.START_DEGREES + 4f, 48f)
            caption.textSize = r * .05f
            caption.color = if (dark) Color.argb(200, 24, 30, 28) else Color.argb(160, 220, 228, 225)
            caption.textAlign = Paint.Align.LEFT
            canvas.drawTextOnPath(text, captionPath, 0f, 0f, caption)
        }
    }

    /** The large value in the middle, with its unit or label below. */
    fun drawValue(canvas: Canvas, cx: Float, cy: Float, r: Float, text: String, unit: String?) {
        // A missing reading ("—") is drawn small, so it does not read as a heavy bar.
        value.textSize = r * (if (text == "—") .24f else .46f)
        value.color = Color.WHITE
        canvas.drawText(text, cx, cy + r * (if (text == "—") .06f else .13f), value)
        if (unit != null) {
            value.textSize = r * .115f
            value.color = Color.argb(215, 225, 232, 229)
            canvas.drawText(unit, cx, cy + r * .33f, value)
        }
    }

    /** Icon and text centred in the info band at the bottom of the dial. */
    fun drawInfo(canvas: Canvas, cx: Float, cy: Float, r: Float, kind: InfoIcon, text: String) {
        info.textSize = r * .125f
        val iconW = r * .11f
        val gap = r * .045f
        val width = iconW + gap + info.measureText(text)
        val left = cx - width / 2f
        val baseline = cy + r * .835f
        val iconTop = baseline - info.textSize * .78f
        drawIcon(canvas, kind, left, iconTop, iconW, info.textSize * .82f)
        canvas.drawText(text, left + iconW + gap, baseline, info)
    }

    enum class InfoIcon { RANGE, BATTERY, CLOCK }

    private fun drawIcon(canvas: Canvas, kind: InfoIcon, left: Float, top: Float, w: Float, h: Float) {
        icon.color = Color.WHITE
        icon.style = Paint.Style.FILL
        when (kind) {
            InfoIcon.BATTERY -> {
                icon.style = Paint.Style.STROKE; icon.strokeWidth = h * .1f
                oval.set(left, top + h * .18f, left + w * .86f, top + h * .9f)
                canvas.drawRoundRect(oval, h * .12f, h * .12f, icon)
                icon.style = Paint.Style.FILL
                canvas.drawRect(left + w * .88f, top + h * .4f, left + w, top + h * .68f, icon)
                oval.set(left + h * .16f, top + h * .34f, left + w * .55f, top + h * .74f)
                canvas.drawRect(oval, icon)
            }
            InfoIcon.RANGE -> {
                // A lightning bolt: electric range.
                path.reset()
                path.moveTo(left + w * .62f, top)
                path.lineTo(left + w * .08f, top + h * .58f)
                path.lineTo(left + w * .46f, top + h * .58f)
                path.lineTo(left + w * .30f, top + h)
                path.lineTo(left + w * .92f, top + h * .36f)
                path.lineTo(left + w * .54f, top + h * .36f)
                path.close()
                canvas.drawPath(path, icon)
            }
            InfoIcon.CLOCK -> {
                icon.style = Paint.Style.STROKE; icon.strokeWidth = h * .1f
                val ccx = left + w / 2f; val ccy = top + h / 2f; val rr = minOf(w, h) / 2f * .92f
                canvas.drawCircle(ccx, ccy, rr, icon)
                canvas.drawLine(ccx, ccy, ccx, ccy - rr * .6f, icon)
                canvas.drawLine(ccx, ccy, ccx + rr * .45f, ccy, icon)
            }
        }
        icon.style = Paint.Style.FILL
    }

    /** An annular sector from [start] sweeping [sweep] degrees, between radii [outer] and [inner]. */
    private fun sector(start: Float, sweep: Float, outer: Float, inner: Float, cx: Float, cy: Float) {
        path.reset()
        oval.set(cx - outer, cy - outer, cx + outer, cy + outer)
        this.inner.set(cx - inner, cy - inner, cx + inner, cy + inner)
        path.arcTo(oval, start, sweep, true)
        path.arcTo(this.inner, start + sweep, -sweep, false)
        path.close()
    }

    private fun isMultiple(v: Float, step: Float): Boolean {
        val q = v / step
        return kotlin.math.abs(q - kotlin.math.round(q)) < 1e-3f
    }

    private fun formatLabel(v: Float): String =
        if (kotlin.math.abs(v - kotlin.math.round(v)) < 1e-3f) kotlin.math.round(v).toInt().toString() else "%.1f".format(v)

    companion object {
        val SPORT_ORANGE = Color.rgb(255, 84, 24)
        val RED = Color.rgb(255, 59, 48)

        /** The rim colour of a face: the accent, darkened and muted, so the dial reads as dark green for teal. */
        fun faceTint(accent: Int): Int {
            val hsv = UltraGauge.rgbToHsv(accent)
            return UltraGauge.hsvToRgb(hsv[0], (hsv[1] * .55f).coerceAtMost(.5f), .23f)
        }

        fun blend(a: Int, b: Int, t: Float): Int {
            fun ch(x: Int, y: Int) = (x + (y - x) * t).toInt().coerceIn(0, 255)
            return Color.rgb(ch(Color.red(a), Color.red(b)), ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b)))
        }
    }
}
