package com.shilapi.xcertplay.airplay

import android.content.Context

/**
 * The Ultra-style layer: DiPlay's own gauges drawn around the CarPlay cluster map, and a matching
 * side panel next to CarPlay on the centre screen. This is not Apple's CarPlay Ultra: the iPhone
 * still sends ordinary CarPlay streams, and DiPlay draws the gauges itself from read-only vehicle data.
 *
 * Keys live in the same preferences file as [ClusterPlayerSettings] and start with "cluster_player_",
 * so every view that already observes the cluster player settings also refreshes for Ultra changes.
 * Ultra and the player are two choices of one "View" setting; selecting one clears the other.
 */
object UltraSettings {
    /**
     * Classic: a silver band fills each dial up to its value, on a face tinted with the accent.
     * Sport: an orange band on a graphite face. Minimal: no band, only the accent ring.
     */
    enum class Style { CLASSIC, SPORT, MINIMAL }

    /** What sits between the two dials on the cluster. */
    enum class Center { MAP, TYRES, MUSIC }

    /** Fixed accents, plus [ALBUM], which follows the current album artwork. */
    enum class Accent(val rgb: Int) {
        // Falls back to teal for a cover without a usable colour.
        ALBUM(0xFF1ECFA4.toInt()),
        BLUE(0xFF3D9BFF.toInt()),
        TEAL(0xFF1ECFA4.toInt()),
        AMBER(0xFFFFB02E.toInt()),
        RED(0xFFFF4D4D.toInt()),
        VIOLET(0xFFA07CFF.toInt()),
        WHITE(0xFFF2F4F7.toInt()),
    }

    private const val PREFS = "xcertplay_airplay"
    private const val MODE = "cluster_player_ultra"
    private const val STYLE = "cluster_player_ultra_style"
    private const val ACCENT = "cluster_player_ultra_accent"
    private const val VEHICLE = "cluster_player_ultra_vehicle"
    private const val SIDE_PANEL = "cluster_player_ultra_side_panel"
    private const val CENTER = "cluster_player_ultra_center"
    private const val PLAYER_MODE = "cluster_player_enabled"
    private const val CLUSTER_MAP = "cluster_map_enabled"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Ultra is the saved cluster view (it only shows while the dashboard map is enabled). */
    fun selected(context: Context): Boolean = prefs(context).getBoolean(MODE, false)

    fun enabled(context: Context): Boolean =
        selected(context) && prefs(context).getBoolean(CLUSTER_MAP, false)

    fun style(context: Context): Style =
        Style.entries.firstOrNull { it.name == prefs(context).getString(STYLE, null) } ?: Style.CLASSIC

    fun accent(context: Context): Accent =
        Accent.entries.firstOrNull { it.name == prefs(context).getString(ACCENT, null) } ?: Accent.TEAL

    fun center(context: Context): Center =
        Center.entries.firstOrNull { it.name == prefs(context).getString(CENTER, null) } ?: Center.MAP

    /** Gear, battery and range around the dials. Speed is always shown in Ultra. */
    fun vehicle(context: Context): Boolean = prefs(context).getBoolean(VEHICLE, true)

    /** The centre-screen side panel uses the Ultra layout (only when the side panel itself is on). */
    fun sidePanel(context: Context): Boolean = prefs(context).getBoolean(SIDE_PANEL, false)

    /**
     * Saves the cluster view: 0 map, 1 player, 2 Ultra. The player and Ultra exclude each other.
     * Only keys whose value changes are written, so observers (the CarPlay host reattaches the cluster
     * surface on each player change) hear about each real change once.
     */
    fun saveView(context: Context, view: Int) {
        val preferences = prefs(context)
        val edit = preferences.edit()
        val player = view == VIEW_PLAYER
        val ultra = view == VIEW_ULTRA
        if (preferences.getBoolean(PLAYER_MODE, false) != player) edit.putBoolean(PLAYER_MODE, player)
        if (preferences.getBoolean(MODE, false) != ultra) edit.putBoolean(MODE, ultra)
        edit.apply()
    }

    fun view(context: Context): Int = when {
        selected(context) -> VIEW_ULTRA
        ClusterPlayerSettings.selected(context) -> VIEW_PLAYER
        else -> VIEW_MAP
    }

    fun saveStyle(context: Context, style: Style) { prefs(context).edit().putString(STYLE, style.name).apply() }
    fun saveAccent(context: Context, accent: Accent) { prefs(context).edit().putString(ACCENT, accent.name).apply() }
    fun saveCenter(context: Context, center: Center) { prefs(context).edit().putString(CENTER, center.name).apply() }
    fun saveVehicle(context: Context, show: Boolean) { prefs(context).edit().putBoolean(VEHICLE, show).apply() }
    fun saveSidePanel(context: Context, ultra: Boolean) { prefs(context).edit().putBoolean(SIDE_PANEL, ultra).apply() }

    /** Same notification rule as [ClusterPlayerSettings.observe]. */
    fun observe(context: Context, changed: () -> Unit): () -> Unit = ClusterPlayerSettings.observe(context, changed)

    const val VIEW_MAP = 0
    const val VIEW_PLAYER = 1
    const val VIEW_ULTRA = 2
}
