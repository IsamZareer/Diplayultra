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
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.shilapi.xcertplay.airplay.ClusterPlayerSettings
import com.shilapi.xcertplay.airplay.UltraSettings
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.hud.BydTyreReading
import com.shilapi.xcertplay.hud.ClusterVehicleReading
import java.text.NumberFormat
import java.util.Date

/**
 * The Ultra-style cluster: two round dials on black, with the CarPlay map, the tyres or the current song
 * between them.
 *
 * - Left dial: speed (0–220 km/h), with the electric range in its info band and the battery level as an
 *   arc outside it.
 * - Right dial: battery charge (0–10 × 10%, low end in red), with the gear in the middle and the battery
 *   percentage in its info band. With vehicle information off it shows the time instead.
 * - Centre ([UltraSettings.Center]): the live CarPlay map through a rounded window (this view is opaque
 *   everywhere else, so the map shows only there), the four tyre pressures around a car, or the cover,
 *   title and artist of the current song.
 * - Top: the time.
 *
 * It reads speed, gear, battery, range and tyres through the existing read-only readers, which expire stale
 * values; a missing value shows "—". It writes nothing to the car and does not replace the car's own
 * warning lights. Animation frames run only while a dial moves or the ignition sweep plays.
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
    private val acquireTyres: () -> (() -> Unit) = { com.shilapi.xcertplay.hud.BydTyreStatus.acquire(context) },
    private val latestTyres: () -> BydTyreReading? = { com.shilapi.xcertplay.hud.BydTyreStatus.latest() },
) : View(context), ClusterOutputVisibility {
    private val main = Handler(Looper.getMainLooper())
    private var stopSettings: (() -> Unit)? = null
    private var stopState: (() -> Unit)? = null
    private var stopSpeed: (() -> Unit)? = null
    private var stopVehicle: (() -> Unit)? = null
    private var releaseTyres: (() -> Unit)? = null
    private var speedGeneration = 0
    private var vehicleGeneration = 0
    private var outputVisible = true

    // Settings, refreshed by refresh().
    internal var style = UltraSettings.Style.CLASSIC
        private set
    private var accentSetting = UltraSettings.Accent.TEAL
    internal var center = UltraSettings.Center.MAP
        private set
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

    private val left = UltraDialPainter()
    private val right = UltraDialPainter()
    private val car = UltraCarPainter()
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val mask = Path().apply { fillType = Path.FillType.EVEN_ODD }
    internal val window = RectF()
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
                snapshot.info.artist != next.info.artist || snapshot.info.playing != next.info.playing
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
        center = UltraSettings.center(context)
        showVehicle = UltraSettings.vehicle(context)
        fit = ClusterPlayerSettings.fitVisible(context)
        val active = active()
        if (active && !showing) {
            // Coming into view: play the ignition sweep from empty dials, as a car does at start-up.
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
        val readTyres = active && center == UltraSettings.Center.TYRES
        if (readTyres && releaseTyres == null) releaseTyres = acquireTyres()
        else if (!readTyres) { releaseTyres?.invoke(); releaseTyres = null }
        invalidate()
    }

    private fun stopReaders() {
        ++speedGeneration; ++vehicleGeneration
        stopSpeed?.invoke(); stopSpeed = null
        stopVehicle?.invoke(); stopVehicle = null
        releaseTyres?.invoke(); releaseTyres = null
        speedKmh = null
        vehicle = ClusterVehicleReading()
    }

    /** Advances both dials and the sweep to [now]; true while anything is still moving. */
    internal fun step(now: Long): Boolean {
        val elapsed = if (lastFrameAt == 0L) 0L else (now - lastFrameAt).coerceIn(0L, 250L)
        lastFrameAt = now
        val sweep = sweepStartedAt?.let { UltraGauge.sweep(now - it) }
        if (sweep == null) sweepStartedAt = null
        val speedTarget = UltraGauge.fraction((speedKmh ?: 0).toFloat(), UltraGauge.SPEED_MAX_KMH.toFloat())
        val batteryTarget = if (showVehicle) UltraGauge.fraction((vehicle.batteryPercent ?: 0.0).toFloat(), 100f) else 0f
        speedNeedle = UltraGauge.approach(speedNeedle, speedTarget, elapsed)
        batteryNeedle = UltraGauge.approach(batteryNeedle, batteryTarget, elapsed)
        return sweep != null || speedNeedle != speedTarget || batteryNeedle != batteryTarget
    }

    /** Lays out the dials and the centre window for a [w] × [full] view. */
    internal fun plan(w: Float, full: Float): Plan {
        // Clusters with native strips at the top and bottom keep the dials between them (the player's rule).
        val top = if (fit) full * .18f else 0f
        val bottom = if (fit) full * .76f else full
        val h = bottom - top
        val r = minOf(h * .44f, w * .135f)
        val cy = top + h * .52f
        val offset = r * 2.28f
        window.set(w / 2f - r, cy - r * .81f, w / 2f + r, cy + r * .81f)
        return Plan(r, cy, w / 2f - offset, w / 2f + offset)
    }

    data class Plan(val radius: Float, val cy: Float, val leftX: Float, val rightX: Float)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val now = clock()
        val moving = step(now)
        val sweep = sweepStartedAt?.let { UltraGauge.sweep(now - it) }
        val w = width.toFloat()
        val full = height.toFloat()
        val accent = UltraGauge.accent(accentSetting, albumColor)
        val (r, cy, leftX, rightX) = plan(w, full)

        // Black everywhere; with the map in the middle, a rounded window lets it through.
        fill.shader = null
        fill.color = Color.BLACK
        if (center == UltraSettings.Center.MAP) {
            mask.reset()
            mask.addRect(0f, 0f, w, full, Path.Direction.CW)
            mask.addRoundRect(window, r * .13f, r * .13f, Path.Direction.CW)
            canvas.drawPath(mask, fill)
        } else {
            canvas.drawRect(0f, 0f, w, full, fill)
        }

        val locale = resources.configuration.locales[0]
        if (numberLocale != locale) { numberLocale = locale; integerFormat = NumberFormat.getIntegerInstance(locale) }
        val format = integerFormat!!

        // Speed.
        val battery = vehicle.batteryPercent
        left.draw(canvas, leftX, cy, r, sweep ?: speedNeedle, SPEED_SCALE, style, accent,
            level = if (showVehicle) (sweep ?: batteryNeedle) else null)
        left.drawValue(canvas, leftX, cy, r, speedKmh?.let { format.format(it) } ?: DASH, KMH)
        if (showVehicle) left.drawInfo(canvas, leftX, cy, r, UltraDialPainter.InfoIcon.RANGE,
            vehicle.rangeKm?.let { format.format(it) + " km" } ?: DASH)

        // Battery with the gear, or the time.
        if (showVehicle) {
            right.draw(canvas, rightX, cy, r, sweep ?: batteryNeedle, BATTERY_SCALE, style, accent)
            val gear = UltraGauge.gearIndex(vehicle.gear)
            right.drawValue(canvas, rightX, cy, r, gear?.let { UltraGauge.GEARS[it] } ?: DASH,
                gear?.let { context.getString(GEAR_NAMES[it]) })
            right.drawInfo(canvas, rightX, cy, r, UltraDialPainter.InfoIcon.BATTERY,
                battery?.let { format.format(kotlin.math.round(it)) + "%" } ?: DASH)
        } else {
            right.draw(canvas, rightX, cy, r, sweep ?: 0f, BATTERY_SCALE, style, accent)
            right.drawValue(canvas, rightX, cy, r * .62f, clockText(), null)
        }

        // Top row: the time, above the right side of the centre.
        if (showVehicle) {
            text.textAlign = Paint.Align.RIGHT
            text.textSize = r * .105f
            text.color = Color.WHITE
            canvas.drawText(clockText(), window.right - r * .05f, cy - r * .92f, text)
            text.textAlign = Paint.Align.CENTER
        }

        when (center) {
            UltraSettings.Center.MAP -> Unit
            UltraSettings.Center.TYRES -> car.drawTyres(canvas, w / 2f, cy, r * 1.3f, latestTyres())
            UltraSettings.Center.MUSIC -> drawSong(canvas, w / 2f, cy, r, accent)
        }

        main.removeCallbacks(frame); removeCallbacks(frame)
        if (outputVisible && isShown && windowVisibility == VISIBLE) {
            if (moving) postOnAnimation(frame)
            else main.postDelayed(frame, nextTickMillis())
        }
    }

    private fun drawSong(canvas: Canvas, cx: Float, cy: Float, r: Float, accent: Int) {
        val side = r * 1.08f
        art.set(cx - side / 2f, cy - r * .80f, cx + side / 2f, cy - r * .80f + side)
        val radius = side * .05f
        val bitmap = cover?.takeUnless { it.isRecycled }
        val title = snapshot.info.title?.takeIf { it.isNotBlank() }
        if (bitmap != null && title != null) {
            val crop = minOf(bitmap.width, bitmap.height)
            artSource.set((bitmap.width - crop) / 2, (bitmap.height - crop) / 2, (bitmap.width + crop) / 2, (bitmap.height + crop) / 2)
            artClip.reset(); artClip.addRoundRect(art, radius, radius, Path.Direction.CW)
            val saved = canvas.save(); canvas.clipPath(artClip)
            fill.color = Color.WHITE
            canvas.drawBitmap(bitmap, artSource, art, fill)
            canvas.restoreToCount(saved)
        } else {
            fill.color = Color.rgb(28, 30, 30)
            canvas.drawRoundRect(art, radius, radius, fill)
            text.textSize = side * .36f
            text.color = UltraGauge.withAlpha(accent, 200)
            canvas.drawText("♫", art.centerX(), art.centerY() + side * .12f, text)
        }
        val available = r * 2.1f
        text.textAlign = Paint.Align.CENTER
        text.textSize = r * .118f
        text.color = Color.WHITE
        val first = title ?: context.getString(R.string.settings_cluster_player_idle)
        canvas.drawText(TextUtils.ellipsize(first, text, available, TextUtils.TruncateAt.END).toString(),
            cx, art.bottom + r * .21f, text)
        snapshot.info.artist?.takeIf { it.isNotBlank() && title != null }?.let { artist ->
            text.textSize = r * .105f
            text.color = Color.argb(160, 235, 238, 237)
            canvas.drawText(TextUtils.ellipsize(artist, text, available, TextUtils.TruncateAt.END).toString(),
                cx, art.bottom + r * .385f, text)
        }
    }

    private fun clockText(): String = android.text.format.DateFormat.getTimeFormat(context).format(Date())

    /** The next redraw without motion: tyres refresh every few seconds; otherwise at the next minute. */
    private fun nextTickMillis(): Long {
        if (center == UltraSettings.Center.TYRES) return 3_000L
        val wall = System.currentTimeMillis()
        return (60_000L - wall % 60_000L).coerceAtLeast(250L)
    }

    companion object {
        const val STALE_SPEED_MILLIS = 2_000L
        const val STALE_VEHICLE_MILLIS = 3_000L
        private const val DASH = "—"
        private const val KMH = "km/h"
        val SPEED_SCALE = UltraDialPainter.Scale(
            max = UltraGauge.SPEED_MAX_KMH.toFloat(), fine = UltraGauge.SPEED_FINE_STEP.toFloat(),
            medium = UltraGauge.SPEED_MINOR_STEP.toFloat(), label = UltraGauge.SPEED_MAJOR_STEP.toFloat())
        val BATTERY_SCALE = UltraDialPainter.Scale(max = 100f, fine = 2f, medium = 5f, label = 10f,
            labelDivisor = 10f, redAtOrBelow = UltraGauge.CRITICAL_PERCENT.toFloat(), caption = "% × 10")
        private val GEAR_NAMES = intArrayOf(R.string.ultra_gear_park, R.string.ultra_gear_reverse,
            R.string.ultra_gear_neutral, R.string.ultra_gear_drive)
    }
}
