package com.shilapi.xcertplay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.shilapi.xcertplay.airplay.UltraSettings
import com.shilapi.xcertplay.hud.BydTyreReading
import java.text.NumberFormat
import java.util.Date

/**
 * The Ultra layout of the side panel next to CarPlay: a clock, a battery dial with the range, the four
 * tyres around a car outline, and the current song. It uses the same gauge style and accent colour as the
 * Ultra cluster gauges ([UltraClusterView]), so the centre screen and the cluster look like one system.
 *
 * The host ([CarPlayHostActivity]) supplies the battery and tyre readings it already reads for the classic
 * panel; this view reads the song itself. A tall panel stacks its blocks; a wide one (the band at the
 * bottom of a portrait screen) puts them side by side.
 */
internal class UltraPanelView(context: Context) : View(context) {
    private var stopSettings: (() -> Unit)? = null
    private var stopState: (() -> Unit)? = null

    private var style = UltraSettings.Style.CLASSIC
    private var accentSetting = UltraSettings.Accent.ALBUM
    private var night = true

    internal var batteryPercent: Double? = null
        private set
    internal var rangeKm: Int? = null
        private set
    internal var tyres: BydTyreReading? = null
        private set
    private var snapshot = ClusterMusicState.Snapshot()
    private var cover: Bitmap? = null
    private var albumColor: Int? = null
    private var batteryNeedle = 0f
    private var lastFrameAt = 0L

    private val dial = UltraDialPainter()
    private val numbers = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val body = RectF()
    private val art = RectF()
    private val artSource = Rect()
    private val artClip = Path()
    private var numberLocale: java.util.Locale? = null
    private var integerFormat: NumberFormat? = null
    private val frame = Runnable { invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun setNight(value: Boolean) { if (night != value) { night = value; invalidate() } }

    fun setBattery(percent: Double?, range: Int?) {
        val nextPercent = percent?.takeIf { it.isFinite() && it in 0.0..100.0 }
        val nextRange = range?.takeIf { it in 0..3000 }
        if (nextPercent == batteryPercent && nextRange == rangeKm) return
        batteryPercent = nextPercent; rangeKm = nextRange
        invalidate()
    }

    fun setTyres(reading: BydTyreReading?) { if (tyres != reading) { tyres = reading; invalidate() } }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        stopSettings = UltraSettings.observe(context) { applySettings() }
        stopState = ClusterMusicState.observe { next ->
            snapshot = next
            if (cover !== next.artwork) {
                cover = next.artwork?.takeUnless { it.isRecycled }
                albumColor = cover?.let { ClusterMusicView.coverFrameColor(it) }
            }
            invalidate()
        }
        applySettings()
    }

    override fun onDetachedFromWindow() {
        stopSettings?.invoke(); stopSettings = null
        stopState?.invoke(); stopState = null
        removeCallbacks(frame)
        cover = null; albumColor = null
        snapshot = ClusterMusicState.Snapshot()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow && visibility == VISIBLE) {
            // Opening the panel fills the battery dial from empty, like the cluster's sweep.
            batteryNeedle = 0f; lastFrameAt = 0L
            invalidate()
        }
    }

    private fun applySettings() {
        style = UltraSettings.style(context)
        accentSetting = UltraSettings.accent(context)
        invalidate()
    }

    private val primary get() = if (night) Color.WHITE else Color.rgb(18, 20, 24)
    private fun secondary(alpha: Int) = UltraGauge.withAlpha(primary, alpha)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = paddingLeft.toFloat()
        val top = paddingTop.toFloat()
        val w = (width - paddingLeft - paddingRight).toFloat()
        val h = (height - paddingTop - paddingBottom).toFloat()
        if (w <= 0f || h <= 0f) return
        val now = SystemClock.elapsedRealtime()
        val elapsed = if (lastFrameAt == 0L) 0L else (now - lastFrameAt).coerceIn(0L, 250L)
        lastFrameAt = now
        val target = UltraGauge.fraction((batteryPercent ?: 0.0).toFloat(), 100f)
        // A fresh panel starts empty, so the first frame moves it.
        batteryNeedle = UltraGauge.approach(batteryNeedle, target, if (elapsed == 0L) 16L else elapsed)
        val accent = UltraGauge.accent(accentSetting, albumColor)
        val locale = resources.configuration.locales[0]
        if (numberLocale != locale) { numberLocale = locale; integerFormat = NumberFormat.getIntegerInstance(locale) }

        if (h >= w * 1.1f) {
            // Tall: clock, battery dial, tyres, song.
            drawClock(canvas, left + w / 2f, top + h * .10f, minOf(h * .085f, w * .19f))
            val radius = minOf(w * .30f, h * .14f)
            drawBattery(canvas, left + w / 2f, top + h * .34f, radius, accent)
            drawTyres(canvas, left, top + h * .52f, w, h * .25f)
            drawSong(canvas, left, top + h * .82f, w, h * .16f, accent, now)
        } else {
            // Wide: battery dial | clock above tyres | song.
            val column = w / 3f
            val radius = minOf(column * .34f, h * .36f)
            drawBattery(canvas, left + column / 2f, top + h * .52f, radius, accent)
            drawClock(canvas, left + column * 1.5f, top + h * .24f, minOf(h * .20f, column * .22f))
            drawTyres(canvas, left + column, top + h * .36f, column, h * .60f)
            drawSong(canvas, left + column * 2f + column * .06f, top + h * .30f, column * .88f, h * .40f, accent, now)
        }

        removeCallbacks(frame)
        if (isShown && windowVisibility == VISIBLE) {
            if (batteryNeedle != target) postOnAnimation(frame)
            else if (snapshot.info.playing && !snapshot.info.title.isNullOrBlank()) postDelayed(frame, 1_000L)
        }
    }

    private fun drawClock(canvas: Canvas, cx: Float, baseline: Float, size: Float) {
        numbers.textSize = size; numbers.color = primary
        canvas.drawText(android.text.format.DateFormat.getTimeFormat(context).format(Date()), cx, baseline, numbers)
    }

    private fun drawBattery(canvas: Canvas, cx: Float, cy: Float, radius: Float, accent: Int) {
        val level = UltraGauge.batteryLevel(batteryPercent)
        dial.draw(canvas, cx, cy, radius, batteryNeedle, UltraGauge.batteryColor(level, accent), style,
            majorTicks = 4, minorPerMajor = 1, labels = null, foreground = primary)
        val format = integerFormat!!
        val size = radius * (if (style == UltraSettings.Style.MINIMAL) .62f else .46f)
        numbers.textSize = size; numbers.color = primary
        canvas.drawText(batteryPercent?.let { format.format(kotlin.math.round(it)) + "%" } ?: DASH, cx, cy + size * .36f, numbers)
        text.textSize = radius * .16f; text.color = secondary(200)
        canvas.drawText(rangeKm?.let { format.format(it) + " km" } ?: DASH, cx, cy + size * .36f + radius * .30f, text)
    }

    /** A top view of the car with each tyre's pressure (and temperature) beside its wheel. */
    private fun drawTyres(canvas: Canvas, left: Float, top: Float, w: Float, h: Float) {
        val reading = tyres ?: return
        val carW = minOf(w * .22f, h * .45f)
        val carH = minOf(h * .92f, carW * 2.1f)
        val cx = left + w / 2f
        val cy = top + h / 2f
        body.set(cx - carW / 2f, cy - carH / 2f, cx + carW / 2f, cy + carH / 2f)
        outline.strokeWidth = maxOf(2f, carW * .04f); outline.color = secondary(120)
        canvas.drawRoundRect(body, carW * .38f, carW * .38f, outline)
        fill.shader = null
        val format = integerFormat!!
        val valueSize = minOf(h * .16f, w * .085f)
        for (tyre in 0 until 4) {
            val front = tyre < 2
            val leftSide = tyre % 2 == 0
            val wheelY = if (front) body.top + carH * .22f else body.bottom - carH * .22f
            val wheelX = if (leftSide) body.left else body.right
            fill.color = secondary(160)
            canvas.drawRoundRect(wheelX - carW * .09f, wheelY - carH * .09f, wheelX + carW * .09f, wheelY + carH * .09f,
                carW * .05f, carW * .05f, fill)
            val x = if (leftSide) body.left - carW * .25f else body.right + carW * .25f
            text.textAlign = if (leftSide) Paint.Align.RIGHT else Paint.Align.LEFT
            text.textSize = valueSize; text.color = primary
            canvas.drawText(reading.pressureKpa.getOrNull(tyre)?.let { format.format(it) } ?: DASH, x, wheelY, text)
            text.textSize = valueSize * .55f; text.color = secondary(170)
            val temperature = reading.temperatureC.getOrNull(tyre)?.let { "kPa · ${format.format(it)} °C" } ?: "kPa"
            canvas.drawText(temperature, x, wheelY + valueSize * .80f, text)
        }
        text.textAlign = Paint.Align.CENTER
    }

    private fun drawSong(canvas: Canvas, left: Float, top: Float, w: Float, h: Float, accent: Int, now: Long) {
        val info = snapshot.info
        val title = info.title?.takeIf { it.isNotBlank() } ?: return
        val side = minOf(h, w * .30f)
        art.set(left, top + (h - side) / 2f, left + side, top + (h + side) / 2f)
        val bitmap = cover?.takeUnless { it.isRecycled }
        if (bitmap != null) {
            val crop = minOf(bitmap.width, bitmap.height)
            artSource.set((bitmap.width - crop) / 2, (bitmap.height - crop) / 2, (bitmap.width + crop) / 2, (bitmap.height + crop) / 2)
            artClip.reset(); artClip.addRoundRect(art, side * .12f, side * .12f, Path.Direction.CW)
            val saved = canvas.save(); canvas.clipPath(artClip)
            fill.color = Color.WHITE
            canvas.drawBitmap(bitmap, artSource, art, fill)
            canvas.restoreToCount(saved)
        } else {
            fill.color = UltraGauge.withAlpha(accent, 90)
            canvas.drawRoundRect(art, side * .12f, side * .12f, fill)
        }
        val textLeft = art.right + side * .18f
        val available = (left + w - textLeft).coerceAtLeast(1f)
        text.textAlign = Paint.Align.LEFT
        text.textSize = side * .22f; text.color = primary
        canvas.drawText(TextUtils.ellipsize(title, text, available, TextUtils.TruncateAt.END).toString(), textLeft, art.top + side * .34f, text)
        info.artist?.takeIf { it.isNotBlank() }?.let { artist ->
            text.textSize = side * .17f; text.color = secondary(180)
            canvas.drawText(TextUtils.ellipsize(artist, text, available, TextUtils.TruncateAt.END).toString(), textLeft, art.top + side * .60f, text)
        }
        text.textAlign = Paint.Align.CENTER
        val duration = info.durationMillis?.takeIf { it > 0 } ?: return
        val elapsed = ClusterPlayerView.elapsed(snapshot, now) ?: return
        val line = maxOf(3f, side * .035f)
        val y = art.top + side * .82f
        fill.color = secondary(50)
        canvas.drawRoundRect(textLeft, y, textLeft + available, y + line, line, line, fill)
        fill.color = accent
        canvas.drawRoundRect(textLeft, y, textLeft + available * (elapsed.toFloat() / duration).coerceIn(0f, 1f), y + line, line, line, fill)
    }

    companion object {
        private const val DASH = "—"
    }
}
