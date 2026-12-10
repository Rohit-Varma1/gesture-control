package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.ceil

internal const val NAV_PILL_TAG = "GestureNavPill"

/** A Google Pixel (the coloured pill and its looks are for Pixel's gesture pill); false where it cannot be read. */
internal fun isPixelPhone(): Boolean = runCatching {
    isGooglePixelDevice(android.os.Build.MANUFACTURER.orEmpty(), android.os.Build.BRAND.orEmpty())
}.getOrDefault(false)

/**
 * The coloured navigation pill: Gesture Control's own pill drawn over the phone's, in the feedback
 * window it already has (no new window; an always-there extra window over Home made the panels'
 * icons come late, 2026-10-13). The helper can hide the Pixel's pill with the status bar "home"
 * disable flag (2026-11-22). Until applied, ours stays at least as large as the phone's.
 */
internal data class NavPillLook(
    val enabled: Boolean = false,
    val style: NavPillStyle = NavPillStyle.PLAIN,
    /** How far the pill answers the thumb, percent; 0 is not at all. */
    val react: Int = NavPillSettings.DEFAULT_REACT,
    /** How much it moves by itself, percent; 0 is still. */
    val idle: Int = NavPillSettings.DEFAULT_IDLE,
    val hue: Int = NavPillSettings.DEFAULT_HUE,
    val colour: Int = NavPillSettings.DEFAULT_COLOUR,
    val brightness: Int = NavPillSettings.DEFAULT_BRIGHTNESS,
    val widthDp: Int = NavPillSettings.DEFAULT_WIDTH_DP,
    val thicknessDp: Int = NavPillSettings.DEFAULT_THICKNESS_DP,
) {
    fun coveringStock() = copy(
        widthDp = widthDp.coerceAtLeast(NavPillSettings.STOCK_WIDTH_DP),
        thicknessDp = thicknessDp.coerceAtLeast(NavPillSettings.STOCK_THICKNESS_DP),
    )

    val argb: Int get() = ColorPick.fromHsv(hue.toFloat(), colour / 100f, brightness / 100f)
}

/**
 * What the pill is made of. [PLAIN] is the flat coloured bar; the others are drawn by [NavPillLooks] and answer the
 * thumb on the bottom bar. Each keeps its own colour and size (keys end in its [id]); [ownColours] looks ignore hue.
 */
internal enum class NavPillStyle(
    val id: String, val title: String, val hint: String,
    val hue: Int, val colour: Int, val brightness: Int, val widthDp: Int, val thicknessDp: Int,
    val ownColours: Boolean = false,
) {
    PLAIN("plain", "Plain", "A flat bar in your colour", 168, 60, 92, 124, 5),
    TAFFY("taffy", "Taffy", "A bead of glass that swells under your thumb and pulls up after it", 168, 66, 92, 132, 9),
    AURORA("aurora", "Aurora", "Many colours along the bar; light rises where your thumb is. Its colours are its own", 165, 78, 100, 156, 7, true),
    INK_TUBE("tube", "Ink tube", "A glass tube of two inks that slosh as you swipe sideways. Its colours are its own", 350, 78, 100, 150, 13, true),
    LANTERN("lantern", "Lantern", "Smoked glass with a light inside that runs to your thumb", 278, 85, 100, 130, 10),
    EMERALD("emerald", "Emerald", "A deep green gem with light caught low inside", 150, 100, 100, 92, 15),
    GLASS("glass", "Liquid glass", "Clear glass in your wallpaper's colours", 0, 100, 100, 120, 15, true),
    CHERRY("cherry", "Cherry", "Wet cherry lacquer", 350, 100, 100, 100, 13),
    CATS_EYE("catseye", "Cat's eye", "Silky stone with one band of light", 168, 100, 100, 96, 13),
    OPAL("opal", "Opal", "Dark opal with soft fire inside", 0, 100, 100, 112, 13, true),
    STEP_CUT("stepcut", "Step cut", "A cut gem with step facets in a dark chrome setting", 174, 100, 100, 100, 16),
    CANDY("candy", "Candy", "Mint and raspberry ribbons twisted in clear sugar glass", 0, 100, 100, 96, 16, true),
    NEBULA("nebula", "Nebula", "Clear glass with deep space and soft clouds inside", 0, 100, 100, 116, 16, true),
    TOURMALINE("tourmaline", "Tourmaline", "One crystal, green at one end and rose-red at the other", 0, 100, 100, 104, 15, true),
    ABALONE("abalone", "Abalone", "Polished shell bands under a clear dome", 0, 100, 100, 112, 14, true);

    companion object {
        fun from(id: String?) = entries.firstOrNull { it.id == id } ?: PLAIN
    }
}

internal object NavPillSettings {
    const val KEY_STYLE = "nav_pill_style"
    const val KEY_REACT = "nav_pill_react"
    const val KEY_IDLE = "nav_pill_idle"
    const val DEFAULT_REACT = 100
    const val MAX_REACT = 200
    const val DEFAULT_IDLE = 0

    /** A look's own key for [key] (hue, colour, brightness, width, thickness): Plain keeps the first keys. */
    fun keyFor(style: NavPillStyle, key: String) = if (style == NavPillStyle.PLAIN) key else "${key}_${style.id}"

    const val KEY_HIDE_STOCK = "pixel_pill_hidden"
    const val KEY_ENABLED = "nav_pill_enabled"
    const val KEY_HUE = "nav_pill_hue"
    const val KEY_COLOUR = "nav_pill_colour"
    const val KEY_BRIGHTNESS = "nav_pill_brightness"
    const val KEY_WIDTH_DP = "nav_pill_width_dp"
    const val KEY_THICKNESS_DP = "nav_pill_thickness_dp"

    // The Pixel's own pill, measured on the Pixel 11 Pro (Android 17, 420 dpi): 284 x 10 px, its
    // lower edge 42 px above the screen's.
    const val STOCK_WIDTH_DP = 108
    const val STOCK_THICKNESS_DP = 4
    const val STOCK_BOTTOM_DP = 16

    const val DEFAULT_HUE = 168
    const val DEFAULT_COLOUR = 60
    const val DEFAULT_BRIGHTNESS = 92
    const val DEFAULT_WIDTH_DP = 124
    const val DEFAULT_THICKNESS_DP = 5
    const val MIN_WIDTH_DP = 16
    const val MIN_THICKNESS_DP = 2
    const val MAX_WIDTH_DP = 260
    const val MAX_THICKNESS_DP = 22

    fun concerns(key: String?): Boolean = key != null && key.startsWith("nav_pill_")

    fun hideStock(preferences: SharedPreferences) = preferences.getBoolean(KEY_HIDE_STOCK, false)
    fun minWidthDp(preferences: SharedPreferences) = if (hideStock(preferences)) MIN_WIDTH_DP else STOCK_WIDTH_DP
    fun minThicknessDp(preferences: SharedPreferences) = if (hideStock(preferences)) MIN_THICKNESS_DP else STOCK_THICKNESS_DP

    fun read(preferences: SharedPreferences): NavPillLook {
        val style = NavPillStyle.from(preferences.getString(KEY_STYLE, null))
        return NavPillLook(
            enabled = preferences.getBoolean(KEY_ENABLED, false),
            style = style,
            react = preferences.getInt(KEY_REACT, DEFAULT_REACT).coerceIn(0, MAX_REACT),
            idle = preferences.getInt(KEY_IDLE, DEFAULT_IDLE).coerceIn(0, 100),
            hue = preferences.getInt(keyFor(style, KEY_HUE), style.hue).coerceIn(0, 360),
            colour = preferences.getInt(keyFor(style, KEY_COLOUR), style.colour).coerceIn(0, 100),
            brightness = preferences.getInt(keyFor(style, KEY_BRIGHTNESS), style.brightness).coerceIn(0, 100),
            widthDp = preferences.getInt(keyFor(style, KEY_WIDTH_DP), style.widthDp).coerceIn(minWidthDp(preferences), MAX_WIDTH_DP),
            thicknessDp = preferences.getInt(keyFor(style, KEY_THICKNESS_DP), style.thicknessDp)
                .coerceIn(minThicknessDp(preferences), MAX_THICKNESS_DP),
        )
    }
}

/** Why the coloured pill is not drawn right now, or null when it is: it shows only where the phone shows its own. */
internal fun navPillHiddenBy(
    enabled: Boolean,
    masterEnabled: Boolean,
    pixelGesturePill: Boolean,
    navigationBarShown: Boolean,
    screenOn: Boolean,
    smallScreen: Boolean,
    panelCovers: Boolean,
    goingToSleep: Boolean = false,
): String? = when {
    !enabled || !masterEnabled -> "off"
    !pixelGesturePill -> "no Pixel gesture pill here"
    // The display not on: dark, or the always-on display, which has no pill. The lit lock screen has the phone's
    // pill, so ours too. While the phone locks, the phone's pill stays through the screen-off animation (about
    // 0.65 s on the Pixel 11 Pro) and goes as the bars are reported hidden; the display itself stays "on" for
    // about 4 s more, so ours goes with the bars, at once (it sat on the black screen for 1.5 s, 2026-11-22).
    // The same under a screensaver (the charging screen): the phone's pill goes and comes with the bars there.
    !screenOn || (goingToSleep && !navigationBarShown) -> NAV_PILL_HIDDEN_SCREEN_OFF
    !navigationBarShown -> NAV_PILL_HIDDEN_WITH_BARS
    // Small screen draws a pill of its own under its frame and covers the phone's.
    smallScreen -> "Small screen"
    // Quick Apps, Quick Controls, Widgets and Visual Recents cover the phone's pill with their backdrop.
    panelCovers -> NAV_PILL_HIDDEN_BY_PANEL
    else -> null
}

internal const val NAV_PILL_HIDDEN_WITH_BARS = "navigation bar hidden"
internal const val NAV_PILL_HIDDEN_BY_PANEL = "a Gesture Control panel covers it"
internal const val NAV_PILL_HIDDEN_SCREEN_OFF = "screen off"

/** How the coloured pill leaves: solid for [holdMillis], then fading over [fadeMillis]. */
internal data class NavPillLeave(val holdMillis: Long, val fadeMillis: Long) {
    /** How solid the pill is [elapsedMillis] after it began to leave; 0 is gone. */
    fun alpha(elapsedMillis: Long): Float = when {
        elapsedMillis <= holdMillis -> 1f
        else -> (1f - (elapsedMillis - holdMillis) / fadeMillis.toFloat()).coerceIn(0f, 1f)
    }

    companion object {
        /**
         * As the bars hide (full-screen video) the phone keeps its own pill solid for about half a second and then
         * fades it over about 0.8 s (Pixel 11 Pro, 2026-11-22: gone 1.3 s after the bars were reported hidden). Ours
         * stays over it until it is faint, so no white pill is bared.
         */
        val WITH_BARS = NavPillLeave(holdMillis = 1000L, fadeMillis = 330L)

        /**
         * A panel's backdrop comes over the phone's pill about 0.25 to 0.35 s into the panel's opening (Quick Apps
         * on the Pixel 11 Pro, 2026-11-22); until then the phone's pill shows, so ours stays solid over it.
         */
        val UNDER_PANEL = NavPillLeave(holdMillis = 280L, fadeMillis = 80L)

        /**
         * Under a screensaver the phone's pill fades over about 60 ms from the moment the bars are reported hidden
         * (5 to 7 frames of it showed once ours was cut at once; Pixel 11 Pro, 2026-11-22).
         */
        val UNDER_SCREENSAVER = NavPillLeave(holdMillis = 30L, fadeMillis = 60L)

    }
}

/** Left, top, right and bottom of the coloured pill in screen pixels. */
internal data class NavPillBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Where [look] is drawn: centred on the phone's own pill, which sits in the middle of the navigation
 * strip ([navigationStripPx] high; 0 when unknown), and a pixel proud of it all round so none of it shows.
 */
internal fun navPillBox(
    look: NavPillLook,
    screenWidth: Int,
    screenHeight: Int,
    density: Float,
    navigationStripPx: Int,
): NavPillBox {
    val centreY = screenHeight - if (navigationStripPx > 0) {
        navigationStripPx / 2f
    } else {
        (NavPillSettings.STOCK_BOTTOM_DP + NavPillSettings.STOCK_THICKNESS_DP / 2f) * density
    }
    val halfWidth = ceil(look.widthDp * density / 2f) + 1f
    val halfThickness = ceil(look.thicknessDp * density / 2f) + 1f
    return NavPillBox(
        screenWidth / 2f - halfWidth,
        centreY - halfThickness,
        screenWidth / 2f + halfWidth,
        centreY + halfThickness,
    )
}

internal class NavPillPainter(private val density: Float) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(canvas: Canvas, look: NavPillLook, screenWidth: Int, screenHeight: Int, navigationStripPx: Int, alpha: Float = 1f) {
        val box = navPillBox(look, screenWidth, screenHeight, density, navigationStripPx)
        val radius = (box.bottom - box.top) / 2f
        paint.color = look.argb
        paint.alpha = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, radius, radius, paint)
    }
}
