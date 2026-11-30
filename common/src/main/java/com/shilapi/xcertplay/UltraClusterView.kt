package com.shilapi.xcertplay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.shilapi.xcertplay.airplay.ClusterPlayerSettings
import com.shilapi.xcertplay.airplay.UltraSettings
import com.shilapi.xcertplay.hud.ClusterVehicleReading
import java.text.NumberFormat
import java.util.Date

/**
 * The Ultra-style cluster view: DiPlay's own gauges drawn at the sides of the live CarPlay cluster map,
 * which stays visible (and keeps its turn-by-turn guidance) in the middle.
 *
 * - Left: speed dial with a gear strip (P R N D) below.
 * - Right: battery dial with the electric range, or a large clock when vehicle information is off.
 * - Top: clock. Bottom: the current song in a small pill, with its progress.
 *
 * It reads speed, gear, battery and range through the existing read-only vehicle readers, which expire
 * stale values; a missing value shows "—". It writes nothing to the car and does not replace the car's
 * own warning lights. Animation frames run only while a needle moves or the ignition sweep plays.
 */
internal class UltraClusterView(
    context: Context,
    private val observeVehicle: ((ClusterVehicleReading) -> Unit) -> (() -> Unit) = { changed ->
        com.shilapi.xcertplay.hud.BydClusterVehicleReader.observe(context, changed)
    },
    private val observeSpeed: ((Int?) -> Unit) -> (() -> Unit) = { changed ->
        com.shilapi.xcertplay.hud.BydClusterSpeedReader.observe(context, changed)
    },
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : View(context), ClusterOutputVisibility {
    private val main = Handler(Looper.getMainLooper())
    private var stopSettings: (() -> Unit)? = null
    private var stopState: (() -> Unit)? = null
    private var stopSpeed: (() -> Unit)? = null
    private var stopVehicle: (() -> Unit)? = null
    private var speedGeneration = 0
    private var vehicleGeneration = 0
    private var outputVisible = true

    // Settings, refreshed by refresh().
    internal var style = UltraSettings.Style.CLASSIC
        private set
    private var accentSetting = UltraSettings.Accent.ALBUM
    internal var showVehicle = true
        private set
    private var fit = true

    // Live data.
    internal var speedKmh: Int? = null
        private set
    internal var vehicle = ClusterVehicleReading()
        private set
    private var snapshot = ClusterMusicState.Snapshot()
    private var cover: Bitmap? = null
    private var albumColor: Int? = null

    // Animation state.
    internal var speedNeedle = 0f
        private set
    internal var batteryNeedle = 0f
        private set
    private var lastFrameAt = 0L
    internal var sweepStartedAt: Long? = null
        private set
    private var showing = false

    private val dial = UltraDialPainter()
    private val numbers = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint()
    private var leftShade: Shader? = null
    private var rightShade: Shader? = null
    private val pill = RectF()
    private val art = RectF()
    private val artSource = Rect()
    private val artClip = Path()
    private var numberLocale: java.util.Locale? = null
    private var integerFormat: NumberFormat? = null

    private val frame = Runnable { invalidate() }
    private val expireSpeed = Runnable { speedKmh = null; invalidate() }
    private val expireVehicle = Runnable { vehicle = ClusterVehicleReading(); invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        stopSettings = UltraSettings.observe(context) { refresh() }
        stopState = ClusterMusicState.observe { next ->
            val redraw = snapshot.artwork !== next.artwork || snapshot.info.title != next.info.title ||
                snapshot.info.artist != next.info.artist || snapshot.info.playing != next.info.playing ||
                snapshot.info.durationMillis != next.info.durationMillis
            snapshot = next
            if (cover !== next.artwork) {
                cover = next.artwork?.takeUnless { it.isRecycled }
                // Sample once per cover, never on animation frames.
                albumColor = cover?.let { ClusterMusicView.coverFrameColor(it) }
            }
            if (redraw) invalidate()
        }
        refresh()
    }

    override fun onDetachedFromWindow() {
        stopReaders()
        stopState?.invoke(); stopState = null
        stopSettings?.invoke(); stopSettings = null
        main.removeCallbacksAndMessages(null); removeCallbacks(frame)
        snapshot = ClusterMusicState.Snapshot()
        cover = null; albumColor = null
        showing = false; sweepStartedAt = null
        super.onDetachedFromWindow()
    }

    override fun setOutputVisible(visible: Boolean) {
        outputVisible = visible
        main.removeCallbacks(frame); removeCallbacks(frame)
        refresh()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        // Visibility callbacks may run from View's constructor, before our fields initialize.
        if (isAttachedToWindow) { main.removeCallbacks(frame); removeCallbacks(frame); refresh() }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (isAttachedToWindow) { main.removeCallbacks(frame); removeCallbacks(frame); refresh() }
    }

    private fun active(): Boolean = isAttachedToWindow && UltraSettings.enabled(context) &&
        isShown && windowVisibility == VISIBLE && outputVisible

    private fun refresh() {
        style = UltraSettings.style(context)
        accentSetting = UltraSettings.accent(context)
        showVehicle = UltraSettings.vehicle(context)
        fit = ClusterPlayerSettings.fitVisible(context)
        val active = active()
        if (active && !showing) {
            // Coming into view: play the ignition sweep from an empty dial, as a car does at start-up.
            sweepStartedAt = clock()
            speedNeedle = 0f; batteryNeedle = 0f
            lastFrameAt = 0L
        }
        showing = active
        if (active && stopSpeed == null) {
            val token = ++speedGeneration
            stopSpeed = observeSpeed { value ->
                val received = SystemClock.elapsedRealtime()
                main.post {
                    if (speedGeneration == token && isAttachedToWindow) {
                        speedKmh = value?.takeIf { it in 0..300 && SystemClock.elapsedRealtime() - received < STALE_SPEED_MILLIS }
                        main.removeCallbacks(expireSpeed)
                        main.postDelayed(expireSpeed, STALE_SPEED_MILLIS)
                        invalidate()
                    }
                }
            }
        } else if (!active) {
            ++speedGeneration
            stopSpeed?.invoke(); stopSpeed = null
            speedKmh = null
            main.removeCallbacks(expireSpeed)
        }
        val readVehicle = active && showVehicle
        if (readVehicle && stopVehicle == null) {
            val token = ++vehicleGeneration
            stopVehicle = observeVehicle { reading ->
                main.post {
                    if (vehicleGeneration == token && isAttachedToWindow) {
                        vehicle = reading.fresh(SystemClock.elapsedRealtime())
                        main.removeCallbacks(expireVehicle)
                        main.postDelayed(expireVehicle, STALE_VEHICLE_MILLIS)
                        invalidate()
                    }
                }
            }
        } else if (!readVehicle) {
            ++vehicleGeneration
            stopVehicle?.invoke(); stopVehicle = null
            vehicle = ClusterVehicleReading()
            main.removeCallbacks(expireVehicle)
        }
        invalidate()
    }

    private fun stopReaders() {
        ++speedGeneration; ++vehicleGeneration
        stopSpeed?.invoke(); stopSpeed = null
        stopVehicle?.invoke(); stopVehicle = null
        speedKmh = null
        vehicle = ClusterVehicleReading()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Darken the sides so the dials read well over any map, and leave the middle of the map clear.
        val edge = Color.argb(235, 0, 0, 0)
        leftShade = LinearGradient(0f, 0f, w * .40f, 0f, intArrayOf(edge, Color.argb(170, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        rightShade = LinearGradient(w.toFloat(), 0f, w * .60f, 0f, intArrayOf(edge, Color.argb(170, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
    }

    /** Advances both needles and the sweep to [now]; true while anything is still moving. */
    internal fun step(now: Long): Boolean {
        val elapsed = if (lastFrameAt == 0L) 0L else (now - lastFrameAt).coerceIn(0L, 250L)
        lastFrameAt = now
        val sweep = sweepStartedAt?.let { UltraGauge.sweep(now - it) }
        if (sweep == null) sweepStartedAt = null
        val speedTarget = UltraGauge.fraction((speedKmh ?: 0).toFloat(), UltraGauge.SPEED_MAX_KMH.toFloat())
        val batteryTarget = UltraGauge.fraction((vehicle.batteryPercent ?: 0.0).toFloat(), 100f)
        speedNeedle = UltraGauge.approach(speedNeedle, speedTarget, elapsed)
        batteryNeedle = UltraGauge.approach(batteryNeedle, batteryTarget, elapsed)
        return sweep != null || speedNeedle != speedTarget || batteryNeedle != batteryTarget
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val now = clock()
        val moving = step(now)
        val sweep = sweepStartedAt?.let { UltraGauge.sweep(now - it) }
        val w = width.toFloat()
        val full = height.toFloat()
        val accent = UltraGauge.accent(accentSetting, albumColor)

        shade.shader = leftShade; canvas.drawRect(0f, 0f, w * .40f, full, shade)
        shade.shader = rightShade; canvas.drawRect(w * .60f, 0f, w, full, shade)

        // Clusters with native strips at the top and bottom keep the gauges between them (the player's rule).
        val top = if (fit) full * .18f else 0f
        val bottom = if (fit) full * .76f else full
        val h = bottom - top
        val radius = minOf(h * .40f, w * .135f)
        val cy = top + h * .48f
        val leftX = maxOf(w * .16f, radius * 1.18f)
        val rightX = w - leftX

        val locale = resources.configuration.locales[0]
        if (numberLocale != locale) { numberLocale = locale; integerFormat = NumberFormat.getIntegerInstance(locale) }
        val format = integerFormat!!

        // Speed.
        val speedFraction = sweep ?: speedNeedle
        val labels = speedLabels
        dial.draw(canvas, leftX, cy, radius, speedFraction, accent, style,
            majorTicks = UltraGauge.SPEED_MAX_KMH / UltraGauge.SPEED_MAJOR_STEP,
            minorPerMajor = UltraGauge.SPEED_MAJOR_STEP / UltraGauge.SPEED_MINOR_STEP, labels = labels)
        val speedSize = radius * (if (style == UltraSettings.Style.MINIMAL) .78f else .58f)
        numbers.textSize = speedSize; numbers.color = Color.WHITE
        canvas.drawText(speedKmh?.let { format.format(it) } ?: DASH, leftX, cy + speedSize * .36f, numbers)
        text.textSize = radius * .13f; text.color = Color.argb(200, 255, 255, 255)
        canvas.drawText(KMH, leftX, cy + speedSize * .36f + radius * .26f, text)
        if (showVehicle) drawGears(canvas, leftX, cy + radius * .98f, radius, accent)

        // Battery and range, or a clock.
        if (showVehicle) {
            val percent = vehicle.batteryPercent
            val level = UltraGauge.batteryLevel(percent)
            val batteryColor = UltraGauge.batteryColor(level, accent)
            dial.draw(canvas, rightX, cy, radius, sweep ?: batteryNeedle, batteryColor, style,
                majorTicks = 4, minorPerMajor = 1, labels = null)
            val size = radius * (if (style == UltraSettings.Style.MINIMAL) .62f else .46f)
            numbers.textSize = size; numbers.color = Color.WHITE
            val value = percent?.let { format.format(kotlin.math.round(it)) + "%" } ?: DASH
            canvas.drawText(value, rightX, cy + size * .36f, numbers)
            text.textSize = radius * .15f; text.color = Color.argb(210, 255, 255, 255)
            val range = vehicle.rangeKm?.let { format.format(it) + " km" } ?: DASH
            canvas.drawText(range, rightX, cy + size * .36f + radius * .30f, text)
        } else {
            numbers.textSize = radius * .62f; numbers.color = Color.WHITE
            canvas.drawText(clockText(), rightX, cy + radius * .22f, numbers)
        }

        // Clock at the top, unless the right side already shows it.
        if (showVehicle) {
            text.textSize = minOf(h * .085f, w * .03f); text.color = Color.argb(220, 255, 255, 255)
            canvas.drawText(clockText(), w / 2f, top + h * .10f, text)
        }

        drawNowPlaying(canvas, w, top, h, now, accent)

        main.removeCallbacks(frame); removeCallbacks(frame)
        if (outputVisible && isShown && windowVisibility == VISIBLE) {
            if (moving) postOnAnimation(frame)
            else main.postDelayed(frame, nextTickMillis())
        }
    }

    private fun drawGears(canvas: Canvas, cx: Float, y: Float, radius: Float, accent: Int) {
        val current = UltraGauge.gearIndex(vehicle.gear)
        val gap = radius * .30f
        val start = cx - gap * (UltraGauge.GEARS.size - 1) / 2f
        text.textSize = radius * .17f
        UltraGauge.GEARS.forEachIndexed { index, gear ->
            text.color = if (index == current) accent else Color.argb(if (current == null) 70 else 110, 255, 255, 255)
            text.isFakeBoldText = index == current
            canvas.drawText(gear, start + gap * index, y, text)
        }
        text.isFakeBoldText = false
    }

    private fun drawNowPlaying(canvas: Canvas, w: Float, top: Float, h: Float, now: Long, accent: Int) {
        val info = snapshot.info
        val title = info.title?.takeIf { it.isNotBlank() } ?: return
        val height = h * .15f
        val width = minOf(w * .36f, height * 7f)
        pill.set(w / 2f - width / 2f, top + h - height - h * .03f, w / 2f + width / 2f, top + h - h * .03f)
        fill.shader = null
        fill.color = Color.argb(165, 0, 0, 0)
        canvas.drawRoundRect(pill, height / 2f, height / 2f, fill)
        val pad = height * .16f
        art.set(pill.left + pad, pill.top + pad, pill.left + height - pad, pill.bottom - pad)
        val bitmap = cover?.takeUnless { it.isRecycled }
        if (bitmap != null) {
            val crop = minOf(bitmap.width, bitmap.height)
            artSource.set((bitmap.width - crop) / 2, (bitmap.height - crop) / 2, (bitmap.width + crop) / 2, (bitmap.height + crop) / 2)
            artClip.reset(); artClip.addRoundRect(art, art.width() * .18f, art.width() * .18f, Path.Direction.CW)
            val saved = canvas.save(); canvas.clipPath(artClip)
            fill.color = Color.WHITE
            canvas.drawBitmap(bitmap, artSource, art, fill)
            canvas.restoreToCount(saved)
        } else {
            fill.color = UltraGauge.withAlpha(accent, 90)
            canvas.drawRoundRect(art, art.width() * .18f, art.width() * .18f, fill)
        }
        val textLeft = art.right + pad
        val available = (pill.right - height / 2f - textLeft).coerceAtLeast(1f)
        text.textAlign = Paint.Align.LEFT
        text.textSize = height * .30f; text.color = Color.WHITE
        canvas.drawText(TextUtils.ellipsize(title, text, available, TextUtils.TruncateAt.END).toString(),
            textLeft, pill.top + height * .45f, text)
        info.artist?.takeIf { it.isNotBlank() }?.let { artist ->
            text.textSize = height * .24f; text.color = Color.argb(185, 255, 255, 255)
            canvas.drawText(TextUtils.ellipsize(artist, text, available, TextUtils.TruncateAt.END).toString(),
                textLeft, pill.top + height * .78f, text)
        }
        text.textAlign = Paint.Align.CENTER
        val duration = info.durationMillis?.takeIf { it > 0 } ?: return
        val elapsed = ClusterPlayerView.elapsed(snapshot, now) ?: return
        val line = maxOf(2f, height * .05f)
        fill.color = UltraGauge.withAlpha(accent, 230)
        val progress = (elapsed.toFloat() / duration).coerceIn(0f, 1f)
        canvas.drawRoundRect(textLeft, pill.bottom - pad * .55f - line, textLeft + available * progress,
            pill.bottom - pad * .55f, line, line, fill)
    }

    private fun clockText(): String = android.text.format.DateFormat.getTimeFormat(context).format(Date())

    /** The next redraw without motion: once a second while a song plays (its progress), else at the next minute. */
    private fun nextTickMillis(): Long {
        if (snapshot.info.playing && !snapshot.info.title.isNullOrBlank()) return 1_000L
        val wall = System.currentTimeMillis()
        return (60_000L - wall % 60_000L).coerceAtLeast(250L)
    }

    companion object {
        const val STALE_SPEED_MILLIS = 2_000L
        const val STALE_VEHICLE_MILLIS = 3_000L
        private const val DASH = "—"
        private const val KMH = "km/h"
        // Every major tick (20 km/h) but only every other one labelled, so the numbers do not crowd the dial.
        private val speedLabels = UltraGauge.speedLabels().map { if (it % 40 == 0) it.toString() else "" }
    }
}
