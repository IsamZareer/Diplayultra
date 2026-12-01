package com.shilapi.xcertplay

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.shilapi.xcertplay.hud.BydTyreReading
import java.util.Locale

/**
 * A silver car seen from above (front at the top), drawn with paths and gradients, and the four tyre
 * pressures around it in bar, as on the Ultra tyre page. Shaders are rebuilt only when the size changes.
 */
internal class UltraCarPainter {
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glass = Paint(Paint.ANTI_ALIAS_FLAG)
    private val detail = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val value = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val unit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 220, 226, 224)
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val outline = Path()
    private val windscreen = Path()
    private val rearScreen = Path()
    private val roof = RectF()
    private var key = 0L
    private var bodyShader: Shader? = null
    private var glassShader: Shader? = null
    private var roofShader: Shader? = null

    /** Draws the car centred on ([cx], [cy]), [h] tall. Returns its width. */
    fun drawCar(canvas: Canvas, cx: Float, cy: Float, h: Float): Float {
        val w = h * .44f
        val l = cx - w / 2f
        val t = cy - h / 2f
        val k = (cx.toBits().toLong() shl 32) xor cy.toBits().toLong() xor h.toBits().toLong()
        if (k != key) {
            key = k
            build(l, t, w, h)
            bodyShader = LinearGradient(l, 0f, l + w, 0f,
                intArrayOf(Color.rgb(58, 60, 63), Color.rgb(150, 153, 157), Color.rgb(236, 238, 240),
                    Color.rgb(150, 153, 157), Color.rgb(58, 60, 63)),
                floatArrayOf(0f, .2f, .5f, .8f, 1f), Shader.TileMode.CLAMP)
            glassShader = LinearGradient(0f, t, 0f, t + h, intArrayOf(Color.rgb(8, 9, 10), Color.rgb(34, 36, 39)),
                null, Shader.TileMode.CLAMP)
            roofShader = LinearGradient(l, 0f, l + w, 0f,
                intArrayOf(Color.rgb(90, 93, 96), Color.rgb(206, 209, 212), Color.rgb(90, 93, 96)),
                null, Shader.TileMode.CLAMP)
        }
        body.shader = bodyShader
        canvas.drawPath(outline, body)
        glass.shader = glassShader
        canvas.drawPath(windscreen, glass)
        canvas.drawPath(rearScreen, glass)
        body.shader = roofShader
        canvas.drawRoundRect(roof, w * .14f, w * .14f, body)
        body.shader = null
        // Bonnet creases and the mirrors.
        detail.strokeWidth = maxOf(1f, w * .012f)
        detail.color = Color.argb(120, 255, 255, 255)
        canvas.drawLine(l + w * .33f, t + h * .07f, l + w * .36f, t + h * .25f, detail)
        canvas.drawLine(l + w * .67f, t + h * .07f, l + w * .64f, t + h * .25f, detail)
        body.color = Color.rgb(70, 72, 75)
        canvas.drawOval(l - w * .09f, t + h * .30f, l + w * .06f, t + h * .345f, body)
        canvas.drawOval(l + w * .94f, t + h * .30f, l + w * 1.09f, t + h * .345f, body)
        return w
    }

    private fun build(l: Float, t: Float, w: Float, h: Float) {
        outline.reset()
        // Narrow nose, wheel arches swelling out, a rounded tail.
        outline.moveTo(l + w * .5f, t)
        outline.cubicTo(l + w * .80f, t, l + w * .93f, t + h * .02f, l + w * .95f, t + h * .10f)
        outline.cubicTo(l + w * 1.0f, t + h * .18f, l + w * .99f, t + h * .26f, l + w * .95f, t + h * .34f)
        outline.cubicTo(l + w * .93f, t + h * .50f, l + w * .94f, t + h * .62f, l + w * .98f, t + h * .72f)
        outline.cubicTo(l + w * 1.0f, t + h * .82f, l + w * .97f, t + h * .94f, l + w * .84f, t + h * .985f)
        outline.cubicTo(l + w * .70f, t + h * 1.0f, l + w * .30f, t + h * 1.0f, l + w * .16f, t + h * .985f)
        outline.cubicTo(l + w * .03f, t + h * .94f, l, t + h * .82f, l + w * .02f, t + h * .72f)
        outline.cubicTo(l + w * .06f, t + h * .62f, l + w * .07f, t + h * .50f, l + w * .05f, t + h * .34f)
        outline.cubicTo(l + w * .01f, t + h * .26f, l, t + h * .18f, l + w * .05f, t + h * .10f)
        outline.cubicTo(l + w * .07f, t + h * .02f, l + w * .20f, t, l + w * .5f, t)
        outline.close()
        windscreen.reset()
        windscreen.moveTo(l + w * .17f, t + h * .36f)
        windscreen.cubicTo(l + w * .30f, t + h * .29f, l + w * .70f, t + h * .29f, l + w * .83f, t + h * .36f)
        windscreen.lineTo(l + w * .76f, t + h * .45f)
        windscreen.cubicTo(l + w * .62f, t + h * .43f, l + w * .38f, t + h * .43f, l + w * .24f, t + h * .45f)
        windscreen.close()
        rearScreen.reset()
        rearScreen.moveTo(l + w * .25f, t + h * .74f)
        rearScreen.cubicTo(l + w * .40f, t + h * .76f, l + w * .60f, t + h * .76f, l + w * .75f, t + h * .74f)
        rearScreen.lineTo(l + w * .80f, t + h * .82f)
        rearScreen.cubicTo(l + w * .62f, t + h * .855f, l + w * .38f, t + h * .855f, l + w * .20f, t + h * .82f)
        rearScreen.close()
        roof.set(l + w * .22f, t + h * .455f, l + w * .78f, t + h * .73f)
    }

    /**
     * The car with the four pressures beside its wheels (front left, front right, rear left, rear right).
     * [textColor] is white on the cluster and follows the theme on the side panel.
     */
    fun drawTyres(canvas: Canvas, cx: Float, cy: Float, h: Float, tyres: BydTyreReading?, textColor: Int = Color.WHITE) {
        val w = drawCar(canvas, cx, cy, h)
        val size = h * .085f
        value.textSize = size
        unit.textSize = size * .78f
        value.color = textColor
        unit.color = UltraGauge.withAlpha(textColor, 165)
        for (tyre in 0 until 4) {
            val front = tyre < 2
            val left = tyre % 2 == 0
            val y = cy + (if (front) -h * .27f else h * .23f)
            val x = if (left) cx - w / 2f - h * .14f else cx + w / 2f + h * .14f
            value.textAlign = if (left) Paint.Align.RIGHT else Paint.Align.LEFT
            unit.textAlign = value.textAlign
            canvas.drawText(bar(tyres?.pressureKpa?.getOrNull(tyre)), x, y, value)
            canvas.drawText("bar", x, y + size * 1.15f, unit)
        }
    }

    companion object {
        /** kPa as bar with one decimal (250 → "2.5"); "—" without a reading. */
        fun bar(kpa: Int?): String = kpa?.let { String.format(Locale.ROOT, "%.1f", it / 100f) } ?: "—"
    }
}
