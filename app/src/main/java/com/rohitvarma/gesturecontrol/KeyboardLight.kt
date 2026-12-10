package com.rohitvarma.gesturecontrol

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.annotation.RequiresApi
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Keyboard light (2026-11-02): Gesture Control draws light in the gaps between Gboard's keys as
 * Rohit types, in a window over the keyboard that lets every touch through. Picked from the
 * drafts in work/gboard-themes (all four Build): Seam bloom, Ripple, Trail, Rhythm; from round 5
 * (2026-11-03, round5.html): Afterglow, Runner, Drip, Orbit (Chameleon skipped). The light
 * never covers the letters: it lives in the gaps and fades out over a key's outer edge.
 *
 * Fingers come from the touchscreen helper's raw reader (`onKeyboardTouch`), the keys from what
 * Gboard gives Accessibility (the same read as "Edge keys press at touch"). Android 13+ (AGSL).
 */
/**
 * [mode] is the light's branch in [KEYBOARD_LIGHT_AGSL], fixed (not the position in this list), so a light that is
 * removed leaves the others drawing exactly as before. Trail, Rhythm, Afterglow, Drip, Orbit and Glide were removed on
 * 2026-11-04 at Rohit's word ("I don't like"); a stored one reads as Off.
 */
internal enum class KeyboardLightStyle(val preferenceValue: String, val label: String, val hint: String, val mode: Int) {
    OFF("off", "Off", "No light over the keyboard", 0),
    BLOOM("bloom", "Seam bloom", "The gaps round the key you press light up and fade", 1),
    RIPPLE("ripple", "Ripple", "Each press sends a ring of light out across the board", 2),
    RUNNER("runner", "Runner", "Each press sends a pulse of light running along its row both ways", 6),
    // round 7 (2026-11-03, work/gboard-themes/round7.html)
    FRAME("frame", "Frame", "Each press sends two pulses of light round the keyboard's edge; they meet on the far side and flash", 10),
    // round 18 (2026-11-04, work/gboard-themes/round18.html): Rohit marked these three Build
    CASCADE("cascade", "Cascade", "The keys round the one you press light up ring by ring, stepping outward one key at a time", 11),
    MOOD("mood", "Mood", "While you type the whole board glows softly in a slowly drifting colour, brighter where you press", 12),
    SPIRAL("spiral", "Spiral", "Two arms of light spiral outward from the key you press and fade as they open", 13),
    PRISM("prism", "Prism sweep", "A broad slanted pane of light sweeps across the keys, with a bright edge and a split reflection", 14),
    CURTAIN("curtain", "Aurora curtain", "A flowing curtain of light rises through the keys, bends toward your touch and gently settles", 15),
    CONTOUR("contour", "Contour", "Two soft reflections travel around the pressed key and fade without a flash", 16),
    SATIN_GLINT("satin_glint", "Satin glint", "A polished reflection rolls across the key you touch", 17),
    INNER_AMBER("inner_amber", "Inner amber", "Warm light gathers inside the keys and softly settles", 18),
    SATIN_CURRENT("satin_current", "Satin current", "A smooth connected strand follows the keys you touch", 19),
    // 2026-11-08: the light made for Last light (KeyboardSwell.kt), with its own program
    SWELL("swell", "Swell", "The key you touch fills with light, then a swell carries it through the gaps to the horizon, lighting the keys it passes", 20),
    // 2026-11-08: the light made for Comet (KeyboardStreamer.kt), with its own program
    STREAMER("streamer", "Streamer", "The key you touch flares and throws off a comet's tails: a small gold tail of dust streams away, bending, and a straight blue ray of gas shoots up beside it", 21),
    // 2026-11-16 (work/keyboard-lights-20261116): three lights that show through the keys' glass, each its own program.
    // Rohit marked these Build from live drafts on his own keyboard and skipped Marble (rings that push each other).
    INK("ink", "Ink", "Each key lets a drop of glowing dye into real water under the keys: it spins, rises and curls, and dyes from different keys run into each other", 22),
    CAUSTICS("caustics", "Caustics", "The net of light a pool throws on its floor spreads from the key you press, bends as the ripple passes through it, and stills", 23),
    CRYSTAL("crystal", "Crystal", "The keyboard as the face of a cut stone: its flat facets catch a glint one after another as it travels out from the key", 24),
    UNDERTOW("undertow", "Undertow", "A jade swell lifts the keys as it rolls upward", 25),
    BELLOWS("bellows", "Bellows", "Copper pleats fold open across the pressed row", 26),
    LOUVER("louver", "Louver", "Horizontal slats turn across the rows and catch a steel gleam", 27),
    // 2026-11-21 (work/keyboard-lights-20261121): three more that bend the keys, each its own movement. Rohit tried five
    // live drafts and then all five on the Pixel with the effect low where they start; he kept these and had Marble (a
    // glass ball rolling along the row, mode 28) and Eddy (the keys wound round the press, 29) removed. A stored one reads as Off.
    KEEL("keel", "Keel", "The whole keyboard is one slab afloat: it dips at the key you press and the far side lifts and catches the light", 30),
    BREATHE("breathe", "Breathe", "The keys round your press swell toward you, like a breath under a sheet, and let it out", 31),
    LEVITATE("levitate", "Levitate", "The letters lift off their keys as a soft wave passes outward from your press, and settle again", 32);

    val bendsKeys: Boolean get() = this == UNDERTOW || this == BELLOWS || this == LOUVER || mode in 30..32

    /** Every light that bends the keys repaints letters at their full strength ([KeyboardMotionLight.bindPage]); Undertow,
     *  Bellows and Louver too since 2026-11-22 (their letters went grey under the light before). */
    val wholeLetters: Boolean get() = bendsKeys

    val isTouchLight: Boolean get() = mode in 17..19
    /** Lights that may draw on a key's face near its letters, so the preview gives them letters to keep clear of. */
    val protectsInk: Boolean get() = bendsKeys || isTouchLight || this == SWELL || this == STREAMER || showsThroughGlass
    /** Lights drawn from the map of the keys ([KeyboardKeyMap]), made as soon as a page is known. */
    val readsKeyMap: Boolean get() = this == SWELL || this == STREAMER || showsThroughGlass
    /**
     * Ink, Caustics and Crystal: light under the keys, seen through their glass over the whole board (KeyboardGlassLights.kt).
     * Their map of the keys keeps each key's top-right corner only half as quiet as Swell's, and only inside the key.
     */
    val showsThroughGlass: Boolean get() = this == INK || this == CAUSTICS || this == CRYSTAL
    /** Lights with colours of their own (their first colour chip reads "Its own colours"). */
    val hasOwnColours: Boolean get() = showsThroughGlass || bendsKeys
    /** The colour chip for the light's usual colours. */
    val usualColourLabel: String
        get() = when {
            isTouchLight -> "Designed palette"
            matchesDesignColour -> "Match design"
            hasOwnColours -> "Its own colours"
            else -> "Across the board"
        }
    /**
     * Where the light's Brightness, Length and Size start (percent; 100 is as drafted). Rohit, marking the three drafts of
     * 2026-11-16: "keep it medium to low brightness at default", and of Caustics "too busy heavy keep it at very little
     * default whatever this light supports": it starts faint, short and close round the key.
     */
    val defaultStrength: Int get() = when (this) { INK, CRYSTAL -> 60; CAUSTICS -> 35; else -> 100 }
    val defaultLength: Int get() = if (this == CAUSTICS) 80 else 100
    val defaultSize: Int get() = if (this == CAUSTICS) 45 else 100
    /** The dials only this light has, in the order shown. */
    val dials: List<KeyboardLightDial> by lazy { KeyboardLightDial.entries.filter { it.style == this } }
    /** Lights whose own colour is the design's (their first colour chip reads "Match design"). */
    val matchesDesignColour: Boolean get() = this == SWELL || this == STREAMER
    /**
     * Lights made before each light had its own dials (2026-11-08): until one of their own is set they read the dials all
     * lights shared, so they draw as before. Modes are never reused, so this is exactly those lights.
     */
    val readsSharedDials: Boolean get() = mode <= 20

    companion object {
        fun fromPreference(value: String?): KeyboardLightStyle =
            entries.firstOrNull { it.preferenceValue == value } ?: OFF
    }
}

/**
 * A dial only one light has (2026-11-16), beside the Brightness, Length and Size every light has. Stored per light as
 * keyboard_light_<name>_percent_<light>; saved setups carry them ([KeyboardLightSettings.isLightDialKey]).
 */
internal enum class KeyboardLightDial(
    val style: KeyboardLightStyle, val id: String, val label: String, val hint: String,
    val range: IntRange = 0..200, val default: Int = 100,
) {
    INK_SWIRL(KeyboardLightStyle.INK, "swirl", "Swirl", "How hard each drop spins the water; 0 only lets the dye rise"),
    INK_RISE(KeyboardLightStyle.INK, "rise", "Rise", "How fast the dye floats up; 0 leaves it where it lands"),
    CAUSTICS_NET(KeyboardLightStyle.CAUSTICS, "net", "Net size", "How big the meshes of the net of light are", 50..200),
    CAUSTICS_RIPPLE(KeyboardLightStyle.CAUSTICS, "ripple", "Ripple", "How much the ripple bends the net as it passes; 0 leaves it unbent"),
    CAUSTICS_DRIFT(KeyboardLightStyle.CAUSTICS, "drift", "Drift", "How fast the net itself moves; 0 holds it still"),
    CRYSTAL_FACETS(KeyboardLightStyle.CRYSTAL, "facets", "Facet size", "How big the stone's facets are", 50..200),
    CRYSTAL_EDGES(KeyboardLightStyle.CRYSTAL, "edges", "Edge light", "The line of light along each facet's edge; 0 shows none"),
    UNDERTOW_LIFT(KeyboardLightStyle.UNDERTOW, "lift", "Lift", "How far the swell lifts the keys"),
    BELLOWS_DEPTH(KeyboardLightStyle.BELLOWS, "depth", "Fold depth", "How deeply the keys fold"),
    LOUVER_TURN(KeyboardLightStyle.LOUVER, "turn", "Slat turn", "How deeply the horizontal slats rotate"),
    // Rohit keeps effects low (he wears Undertow at Lift 30): these start well under as drafted (100)
    KEEL_TILT(KeyboardLightStyle.KEEL, "tilt", "Tilt", "How far the keyboard dips under the press; 0 holds it level", default = 40),
    BREATHE_SWELL(KeyboardLightStyle.BREATHE, "swell", "Swell", "How far the keys swell toward you; 0 leaves them flat", default = 40),
    LEVITATE_LIFT(KeyboardLightStyle.LEVITATE, "lift", "Lift", "How high the letters float off their keys; 0 leaves them down", default = 45);

    val key: String get() = "keyboard_light_${id}_percent_${style.preferenceValue}"
}

internal data class KeyboardLightSettings(
    val style: KeyboardLightStyle = KeyboardLightStyle.OFF,
    /** False: colours run teal to violet to rose across the board; true: one colour, [hue]. */
    val oneColour: Boolean = false,
    /** Contour only: 0 matches the design, 1 uses the board spectrum, 2 uses [hue]. */
    val contourColour: Int = 0,
    val hue: Int = DEFAULT_HUE,
    val strengthPercent: Int = 100,
    val lengthPercent: Int = 100,
    val sizePercent: Int = 100,
    /** The worn light's own dials ([KeyboardLightStyle.dials], in that order), percent. */
    val ownDials: List<Int> = emptyList(),
    val coverKeys: Boolean = false,
    /** The keyboard theme's design (KeyboardThemeArt.LOOKS, by id). */
    val look: String = KeyboardThemeArt.BACKLIT_SEAMS.id,
    /** That design's own dials (each design keeps its own), percent of as made. */
    val keysPercent: Int = 100,
    val backgroundPercent: Int = 100,
    val glowPercent: Int = 100,
    val richnessPercent: Int = 100,
    val hueDegrees: Int = 0,
    /** Hold a key for an emoji: holding [holdKey] types [holdText] instead (KeyboardHoldEmoji). */
    val holdEmoji: Boolean = false,
    val holdKey: String = DEFAULT_HOLD_KEY,
    val holdText: String = DEFAULT_HOLD_TEXT,
    /** The small mark of the emoji in the key's corner, percent of its standard size (0: none). */
    val holdMarkPercent: Int = 100,
    /** The mark in the keyboard design's own glow colour (true) or in the emoji's own colours. */
    val holdMarkTint: Boolean = true,
) {
    val usesOneColour: Boolean get() = if (style == KeyboardLightStyle.CONTOUR) contourColour == 2 else oneColour

    /** One of the worn light's own dials, as a fraction of as made (its default while the light is another's). */
    fun dial(dial: KeyboardLightDial): Float =
        (ownDials.getOrNull(style.dials.indexOf(dial)) ?: dial.default) / 100f

    /** Whether the worn light's dials or colour are off where they start (so Restore has something to put back). */
    val lightChanged: Boolean
        get() = strengthPercent != style.defaultStrength || lengthPercent != style.defaultLength ||
            sizePercent != style.defaultSize || style.dials.withIndex().any { (i, d) -> (ownDials.getOrNull(i) ?: d.default) != d.default } ||
            hue != DEFAULT_HUE || oneColour || contourColour != 0
    val matchesDesign: Boolean get() = style == KeyboardLightStyle.CONTOUR && contourColour == 0

    val tone: KeyboardThemeArt.Tone
        get() = KeyboardThemeArt.Tone(
            keysPercent / 100f, backgroundPercent / 100f, glowPercent / 100f, richnessPercent / 100f,
            hueDegrees.toFloat(),
        )

    companion object {
        const val KEY_STYLE = "keyboard_light_style"
        const val KEY_ONE_COLOUR = "keyboard_light_one_colour"
        const val KEY_CONTOUR_COLOUR = "keyboard_light_contour_colour"
        const val KEY_HUE = "keyboard_light_hue"
        const val KEY_STRENGTH = "keyboard_light_strength_percent"
        const val KEY_LENGTH = "keyboard_light_length_percent"
        const val KEY_SIZE = "keyboard_light_size_percent"
        /** Paint over Gboard's own ?123, space and enter (KeyboardCovers); off by default. */
        const val KEY_COVER_KEYS = "keyboard_light_cover_keys"
        const val KEY_THEME_LOOK = "keyboard_theme_look"
        const val DEFAULT_HUE = 190
        const val KEY_HOLD_EMOJI = "keyboard_hold_emoji"
        const val KEY_HOLD_KEY = "keyboard_hold_emoji_key"
        const val KEY_HOLD_TEXT = "keyboard_hold_emoji_text"
        const val KEY_HOLD_MARK = "keyboard_hold_emoji_mark_percent"
        const val KEY_HOLD_MARK_TINT = "keyboard_hold_emoji_mark_tint"
        const val DEFAULT_HOLD_KEY = "5"
        const val DEFAULT_HOLD_TEXT = "\uD83D\uDE02"
        val KEYS = setOf(
            KEY_STYLE, KEY_ONE_COLOUR, KEY_CONTOUR_COLOUR, KEY_HUE, KEY_STRENGTH, KEY_LENGTH, KEY_SIZE, KEY_COVER_KEYS, KEY_THEME_LOOK,
            KEY_HOLD_EMOJI, KEY_HOLD_KEY, KEY_HOLD_TEXT, KEY_HOLD_MARK, KEY_HOLD_MARK_TINT,
        )

        /**
         * Each light's own dials (2026-11-08): keyboard_light_strength_percent_<light> and so on. Before, Brightness, Length
         * and Size were shared by every light (Rohit's 60/50/55 made every light faint, the new Streamer too). A light made
         * before ([KeyboardLightStyle.readsSharedDials]) reads those shared dials until one of its own is set, so it draws as
         * before and a setup saved before puts back exactly what it had; a light made after starts as made, at 100%.
         */
        fun strengthKey(style: KeyboardLightStyle) = "${KEY_STRENGTH}_${style.preferenceValue}"
        fun lengthKey(style: KeyboardLightStyle) = "${KEY_LENGTH}_${style.preferenceValue}"
        fun sizeKey(style: KeyboardLightStyle) = "${KEY_SIZE}_${style.preferenceValue}"
        fun isLightDialKey(key: String) =
            key.startsWith("${KEY_STRENGTH}_") || key.startsWith("${KEY_LENGTH}_") || key.startsWith("${KEY_SIZE}_") ||
                KeyboardLightDial.entries.any { it.key == key }
        val STRENGTH_RANGE = 0..200
        val LENGTH_RANGE = 25..300
        val SIZE_RANGE = 25..200

        /** Puts the light's own dials back where they start (100% but for the lights with their own start) and its colour back. */
        fun restoreLight(editor: SharedPreferences.Editor, style: KeyboardLightStyle) {
            for (key in listOf(strengthKey(style), lengthKey(style), sizeKey(style))) {
                // removed, a light made before would read the shared dials (his 60/50/55), not 100%
                if (style.readsSharedDials) editor.putInt(key, 100) else editor.remove(key)
            }
            for (dial in style.dials) editor.remove(dial.key)
            editor.remove(KEY_ONE_COLOUR)
            editor.remove(KEY_CONTOUR_COLOUR)
            editor.remove(KEY_HUE)
        }

        /** A design's dials, stored per design: keyboard_theme_keys_percent_<design id> and so on. */
        fun keysKey(look: String) = "keyboard_theme_keys_percent_$look"
        fun backgroundKey(look: String) = "keyboard_theme_background_percent_$look"
        fun glowKey(look: String) = "keyboard_theme_glow_percent_$look"
        fun richnessKey(look: String) = "keyboard_theme_richness_percent_$look"
        fun hueKey(look: String) = "keyboard_theme_hue_degrees_$look"

        /** Whether a change to this preference changes what the keyboard light or theme draws. */
        fun concerns(key: String?): Boolean = key != null && (key in KEYS || key.startsWith("keyboard_theme_") || isLightDialKey(key))

        /** A design's dials as stored ([look] by id). */
        fun toneOf(preferences: SharedPreferences, look: String) = KeyboardThemeArt.Tone(
            preferences.getInt(keysKey(look), 100).coerceIn(0, 200) / 100f,
            preferences.getInt(backgroundKey(look), 100).coerceIn(0, 200) / 100f,
            preferences.getInt(glowKey(look), 100).coerceIn(0, 200) / 100f,
            preferences.getInt(richnessKey(look), 100).coerceIn(0, 200) / 100f,
            preferences.getInt(hueKey(look), 0).coerceIn(-180, 180).toFloat(),
        )

        fun read(preferences: SharedPreferences): KeyboardLightSettings {
            val look = KeyboardThemeArt.lookNamed(preferences.getString(KEY_THEME_LOOK, null)).id
            val style = KeyboardLightStyle.fromPreference(preferences.getString(KEY_STYLE, null))
            // the light's own dial; until it has one, a light made before reads the dial all lights shared
            fun dial(own: String, shared: String, range: IntRange): Int {
                val start = when (shared) { KEY_STRENGTH -> style.defaultStrength; KEY_LENGTH -> style.defaultLength; else -> style.defaultSize }
                val before = if (style.readsSharedDials) preferences.getInt(shared, 100).coerceIn(range) else start
                return preferences.getInt(own, before).coerceIn(range)
            }
            return KeyboardLightSettings(
                style = style,
                oneColour = preferences.getBoolean(KEY_ONE_COLOUR, false),
                contourColour = preferences.getInt(KEY_CONTOUR_COLOUR, 0).coerceIn(0, 2),
                hue = preferences.getInt(KEY_HUE, DEFAULT_HUE).coerceIn(0, 359),
                strengthPercent = dial(strengthKey(style), KEY_STRENGTH, STRENGTH_RANGE),
                lengthPercent = dial(lengthKey(style), KEY_LENGTH, LENGTH_RANGE),
                sizePercent = dial(sizeKey(style), KEY_SIZE, SIZE_RANGE),
                ownDials = style.dials.map { preferences.getInt(it.key, it.default).coerceIn(it.range) },
                coverKeys = preferences.getBoolean(KEY_COVER_KEYS, false),
                look = look,
                keysPercent = preferences.getInt(keysKey(look), 100).coerceIn(0, 200),
                backgroundPercent = preferences.getInt(backgroundKey(look), 100).coerceIn(0, 200),
                glowPercent = preferences.getInt(glowKey(look), 100).coerceIn(0, 200),
                richnessPercent = preferences.getInt(richnessKey(look), 100).coerceIn(0, 200),
                hueDegrees = preferences.getInt(hueKey(look), 0).coerceIn(-180, 180),
                holdEmoji = preferences.getBoolean(KEY_HOLD_EMOJI, false),
                holdKey = preferences.getString(KEY_HOLD_KEY, null)?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_HOLD_KEY,
                holdText = preferences.getString(KEY_HOLD_TEXT, null)?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_HOLD_TEXT,
                holdMarkPercent = preferences.getInt(KEY_HOLD_MARK, 100).coerceIn(0, 200),
                holdMarkTint = preferences.getBoolean(KEY_HOLD_MARK_TINT, true),
            )
        }
    }
}

/**
 * Where Gboard draws its keys, worked out from the touch areas it gives Accessibility. Measured
 * on Rohit's Pixel (2026-11-02, a black and a white picture theme): a key's plate sits at the top
 * of its touch area, 2.7 dp in from each side, ends 8.6 dp above the touch area's bottom (11.8 dp in
 * the bottom row, whose keys are taller), with 6.5 dp corners; the middle row's outer letters (a, l) reach the screen's edge with a plate as wide as
 * any letter's; a key is never taller than 55.6 dp (the symbols pages' 196 px rows have 146 px keys). The
 * toolbar above the keys and the navigation buttons below have no plates.
 */
/** A key's plate, in pixels. */
internal data class PlateBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun toRectF() = RectF(left, top, right, bottom)
}

internal class KeyboardPlates(
    val plates: List<PlateBox>,
    /** What the keyboard calls each plate's key, in the same order. */
    val labels: List<String?>,
    /** The top of the key rows and the bottom of the last row, in the same pixels. */
    val keysTop: Float,
    val keysBottom: Float,
) {
    companion object {
        fun from(keys: List<KeyBounds>, density: Float, originY: Float = 0f): KeyboardPlates? {
            if (keys.isEmpty()) return null
            // Every key but the toolbar's buttons (the row at the keyboard's very top, [originY]) and the
            // navigation buttons under the keyboard: the letters, both symbols pages and the number pad alike.
            val toolbarTop = keys.minOf { it.top }
            // the toolbar's buttons and anything else in that row: clipboard chips start a little lower and got plates
            val toolbarBottom = KeyboardPageGeometry.toolbarBottom(keys, toolbarTop)
            val hasToolbar = originY > 0f && abs(toolbarTop - originY) <= 2f &&
                keys.count { KeyboardPageGeometry.inToolbar(it, toolbarTop, toolbarBottom) } < keys.size
            val candidates = keys.filter { k ->
                // (Gboard's number pad reports a 1 px tall "Left parenthesis" key under its left column)
                k.width > 0 && k.bottom - k.top >= 10 * density && k.label !in NAV_BUTTONS &&
                    !(hasToolbar && KeyboardPageGeometry.inToolbar(k, toolbarTop, toolbarBottom))
            }
            if (candidates.size < 4) return null
            val rows = candidates.groupBy { (it.top / (4 * density)).roundToInt() }.values
                .sortedBy { row -> row.minOf { it.top } }
            val keysTop = candidates.minOf { it.top }.toFloat()
            val inRows = rows
            val keysBottom = inRows.maxOf { row -> row.maxOf { it.bottom } }.toFloat()
            val inset = 2.7f * density
            val trim = 8.6f * density
            val lastTrim = 11.8f * density
            val lastRowTop = inRows.last().minOf { it.top }
            val singles = inRows.flatten().filter { it.label?.length == 1 }.map { it.width }.sorted()
            val letter = singles.getOrNull(singles.size / 2) ?: 0
            val inKeys = inRows.flatten()
            val plates = inKeys.map { key ->
                var left = key.left + inset
                var right = key.right - inset
                if (letter > 0 && key.label?.length == 1 && key.width > letter * 1.3f) {
                    // An outer letter whose touch area runs to the edge: its plate is a letter's width,
                    // on the side towards the other keys.
                    val plateWidth = letter - 2 * inset
                    val leftEdge = inRows.flatten().minOf { it.left }
                    if (key.left <= leftEdge) left = right - plateWidth else right = left + plateWidth
                }
                val bottomTrim = if (key.top >= lastRowTop) lastTrim else trim
                // never taller than 55.6 dp: the symbols pages' taller rows keep Gboard's key height, with
                // bigger gaps (measured with Gboard's own key borders, 2026-11-02: 196 px rows, 146 px keys)
                val bottom = min(key.bottom - bottomTrim, key.top + 55.6f * density)
                PlateBox(left, key.top - originY, right, bottom - originY)
            }
            return KeyboardPlates(plates, inKeys.map { it.label }, keysTop - originY, keysBottom - originY)
        }

        val NAV_BUTTONS = setOf("Back", "Switch input method", "Hide keyboard")
    }

    /** The plates as the keyboard theme draws them: function keys marked (Shift, Delete, page keys, emoji, the action key). */
    fun artKeys(): List<KeyboardThemeArt.Key> {
        val lastTop = plates.maxOfOrNull { it.top } ?: 0f
        val action = plates.withIndex().filter { abs(it.value.top - lastTop) <= 2f }.maxByOrNull { it.value.right }?.index
        return plates.mapIndexed { i, b ->
            KeyboardThemeArt.Key(b.left, b.top, b.right, b.bottom, i == action || KeyboardThemeArt.isAccent(labels.getOrNull(i)))
        }
    }
}

/** One press on the keyboard, in the view's pixels, at [atMillis] (uptime). */
internal data class KeyboardPress(val x: Float, val y: Float, val atMillis: Long)

/**
 * Draws the light: one AGSL program over the keyboard, masked to the gaps. Shared by the overlay
 * and the Settings preview. Light is written premultiplied with alpha 0, so it adds to what is
 * under it, like the drafts' "lighter" blend.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class KeyboardLightRenderer(var density: Float) {
    // Never throws: a program that will not compile logs once and draws nothing.
    private val shader: RuntimeShader? = runCatching { RuntimeShader(KEYBOARD_LIGHT_AGSL) }
        .onFailure { Log.e(KeyboardLightView.TAG, "Keyboard light program did not compile", it) }
        .getOrNull()
    private val paint = Paint().apply { shader = this@KeyboardLightRenderer.shader }
    init { KeyboardThemeArt.screenAddsLight = KeyboardThemeArt.screenAddsLightOn(Build.MANUFACTURER, Build.BRAND) }
    private val touchLightHolder = lazy { KeyboardTouchLightRenderer() }
    private val touchLight by touchLightHolder
    private val keyMapHolder = lazy { KeyboardKeyMap() }
    private val keyMap by keyMapHolder
    private val swellHolder = lazy { KeyboardSwellRenderer(keyMap) }
    private val swell by swellHolder
    private val streamerHolder = lazy { KeyboardStreamerRenderer(keyMap) }
    private val streamer by streamerHolder
    private val inkHolder = lazy { KeyboardInkRenderer(keyMap) }
    private val ink by inkHolder
    private val causticsHolder = lazy { KeyboardCausticsRenderer(keyMap) }
    private val caustics by causticsHolder
    private val motion by lazy { KeyboardMotionLight() }
    private val crystalHolder = lazy { KeyboardCrystalRenderer(keyMap) }
    private val crystal by crystalHolder
    var glyphs: List<KeyboardThemeArt.Cover>? = null
        set(value) { field = value; prepareSwell(); prepareMotion() }
    /** Where the design's light comes from (Swell climbs toward it) and its colour, layer pixels; null: the top middle. */
    var lightPoint: FloatArray? = null
    var lightColour: FloatArray? = null
    /** The keyboard theme's page under the light, as the screen gets it (null without the theme). */
    var lightBackdrop: Bitmap? = null
        set(value) { field = value; prepareMotion() }
    private var boardShader: Pair<Bitmap, BitmapShader>? = null
    private val noBoard by lazy { androidx.core.graphics.createBitmap(1, 1) }
    private val presses = ArrayDeque<KeyboardPress>()
    private val pressData = FloatArray(MAX_PRESSES * 4)
    private val rectData = FloatArray(MAX_PRESSES * 4)
    private var materialColourKey: Triple<String, Int, Int>? = null
    private var materialColour = floatArrayOf(1f, 1f, 1f)

    private fun designColour(): FloatArray {
        val key = Triple(settings.look, settings.richnessPercent, settings.hueDegrees)
        if (materialColourKey != key) {
            val look = KeyboardThemeArt.lookNamed(settings.look)
            val rgb = KeyboardThemeArt.gradient(look.rim, 0.5f)
            val radians = Math.toRadians(settings.hueDegrees.toDouble())
            KeyboardThemeArt.adjustColour(rgb, settings.richnessPercent / 100f,
                kotlin.math.cos(radians).toFloat(), kotlin.math.sin(radians).toFloat())
            materialColour = FloatArray(3) { (rgb[it] / 255f).coerceIn(0f, 1f) }
            materialColourKey = key
        }
        return materialColour
    }
    private var mask: Bitmap? = null
    private var maskFor: Triple<Int, Int, KeyboardPlates?>? = null
    var plates: KeyboardPlates? = null
        set(value) { field = value; prepareSwell() }
    var settings = KeyboardLightSettings()
        set(value) {
            if (field.style != value.style && (field.style.isTouchLight || value.style.isTouchLight || field.style.bendsKeys || value.style.bendsKeys)) presses.clear()
            // the water is emptied when Ink is taken off or put on: no dye from before turns up later
            if (field.style != value.style && inkHolder.isInitialized()) ink.empty()
            field = value
            prepareMotion()
            prepareSwell()
        }
    /** The view's size, for making Swell's map of the keys ahead of the first touch. */
    var viewSize: Pair<Int, Int>? = null
        set(value) { field = value; prepareSwell() }

    /** Swell's and Streamer's map of the keys is made in the background as soon as the page is known, not at the first touch. */
    private fun prepareMotion() {
        if (settings.style.bendsKeys) motion.bindPage(lightBackdrop?.takeUnless { it.isRecycled }, glyphs, settings.style.wholeLetters)
    }

    private fun prepareSwell() {
        if (!settings.style.readsKeyMap) return
        val p = plates ?: return
        val (w, h) = viewSize ?: return
        keyMap.prepare(w, h, p, glyphs, density, settings.style.showsThroughGlass)
    }

    fun press(press: KeyboardPress) {
        if (settings.style.isTouchLight && presses.lastOrNull()?.let { press.atMillis-it.atMillis >= lifeMillis } == true) presses.clear()
        presses.addLast(press)
        while (presses.size > MAX_PRESSES) presses.removeFirst()
    }

    fun clearPresses() = presses.clear()

    /** Test hook (keyboard-light-frames): Ink's water stepped as each frame is drawn, so the frames come out the same every time. */
    var inkStepsInline = false
        set(value) { field = value; ink.stepsInline = value }

    /** Whether the worn light can draw yet: a light that reads the map of the keys waits for it to be made. */
    fun ready(width: Int, height: Int): Boolean {
        val p = plates ?: return false
        return !settings.style.readsKeyMap ||
            keyMap.shaderFor(width, height, p, glyphs, density, settings.style.showsThroughGlass) != null
    }

    private val lengthScale get() = settings.lengthPercent / 100f

    /** How long, at most, a press keeps drawing (ms). */
    private val lifeMillis get() = when (settings.style) {
        KeyboardLightStyle.UNDERTOW, KeyboardLightStyle.BELLOWS, KeyboardLightStyle.LOUVER,
        KeyboardLightStyle.KEEL, KeyboardLightStyle.BREATHE, KeyboardLightStyle.LEVITATE -> (motionLightLife(settings.style) * lengthScale).toLong()
        KeyboardLightStyle.FRAME -> (1600 * lengthScale).toLong() + 200
        KeyboardLightStyle.CASCADE -> (1300 * lengthScale).toLong() + 200
        KeyboardLightStyle.MOOD -> (6000 * lengthScale).toLong() + 200
        KeyboardLightStyle.PRISM -> (1600 * lengthScale).toLong() + 200
        KeyboardLightStyle.CURTAIN -> (2200 * lengthScale).toLong() + 200
        KeyboardLightStyle.SATIN_GLINT -> (2600 * lengthScale).toLong()
        KeyboardLightStyle.INNER_AMBER -> (3200 * lengthScale).toLong()
        KeyboardLightStyle.SATIN_CURRENT -> (3400 * lengthScale).toLong()
        KeyboardLightStyle.CONTOUR -> (1500 * lengthScale).toLong() + 200
        // its glow, swell and flare have faded out by 1.3 s (at Length 100%); nothing is drawn after
        KeyboardLightStyle.SWELL -> (KeyboardSwellRenderer.LIFE_SECONDS * 1000 * lengthScale).toLong() + 60
        // its dust, gas and flare have faded out by 1.45 s (at Length 100%)
        KeyboardLightStyle.STREAMER -> (KeyboardStreamerRenderer.LIFE_SECONDS * 1000 * lengthScale).toLong() + 60
        // each has faded out by its own life (at Length 100%); nothing is drawn after
        KeyboardLightStyle.INK -> (KeyboardInkRenderer.LIFE_SECONDS * 1000 * lengthScale).toLong() + 60
        KeyboardLightStyle.CAUSTICS -> (KeyboardCausticsRenderer.LIFE_SECONDS * 1000 * lengthScale).toLong() + 60
        KeyboardLightStyle.CRYSTAL -> (KeyboardCrystalRenderer.LIFE_SECONDS * 1000 * lengthScale).toLong() + 60
        else -> (1200 * lengthScale).toLong() + 200
    }

    /** How many of the newest presses the program sees. */
    private val pressesSeen get() = 16

    private fun plateUnder(plates: KeyboardPlates, x: Float, y: Float): PlateBox? =
        plates.plates.firstOrNull { x >= it.left && x <= it.right && y >= it.top && y <= it.bottom }
            ?: plates.plates.minByOrNull { abs((it.left + it.right) / 2f - x) + abs((it.top + it.bottom) / 2f - y) }

    /** Whether anything is still changing at [now] (so another frame is wanted). */
    fun animating(now: Long): Boolean {
        val last = presses.lastOrNull() ?: return false
        return now - last.atMillis < lifeMillis
    }


    fun draw(canvas: Canvas, width: Int, height: Int, now: Long) {
        val plates = plates ?: return
        if (settings.style.isTouchLight) {
            if (!animating(now)) { presses.clear(); return }
            touchLight.draw(canvas, width, height, now, plates, glyphs, settings, presses.toList(), density, lightBackdrop)
            return
        }
        if (settings.style == KeyboardLightStyle.SWELL) {
            while (presses.isNotEmpty() && now - presses.first().atMillis > lifeMillis) presses.removeFirst()
            if (presses.isEmpty() || settings.strengthPercent == 0) return
            swell.draw(canvas, width, height, now, plates, glyphs, settings, presses, density,
                lightBackdrop?.takeUnless { it.isRecycled }, lightPoint, lightColour)
            return
        }
        if (settings.style == KeyboardLightStyle.STREAMER) {
            while (presses.isNotEmpty() && now - presses.first().atMillis > lifeMillis) presses.removeFirst()
            if (presses.isEmpty() || settings.strengthPercent == 0) return
            streamer.draw(canvas, width, height, now, plates, glyphs, settings, presses, density,
                lightBackdrop?.takeUnless { it.isRecycled })
            return
        }
        if (settings.style.bendsKeys) {
            while (presses.isNotEmpty() && now - presses.first().atMillis >= lifeMillis) presses.removeFirst()
            if (presses.isNotEmpty() && settings.strengthPercent > 0) {
                motion.draw(canvas, width, now, plates, settings, presses, lightBackdrop?.takeUnless { it.isRecycled }, glyphs)
            }
            return
        }
        if (settings.style.showsThroughGlass) {
            while (presses.isNotEmpty() && now - presses.first().atMillis > lifeMillis) presses.removeFirst()
            if (presses.isEmpty() || settings.strengthPercent == 0) {
                if (inkHolder.isInitialized()) ink.empty()
                return
            }
            val board = lightBackdrop?.takeUnless { it.isRecycled }
            when (settings.style) {
                KeyboardLightStyle.INK -> ink.draw(canvas, width, height, now, plates, glyphs, settings, presses, density, board,
                    (now - presses.last().atMillis) / lifeMillis.toFloat())
                KeyboardLightStyle.CAUSTICS -> caustics.draw(canvas, width, height, now, plates, glyphs, settings, presses, density, board)
                else -> crystal.draw(canvas, width, height, now, plates, glyphs, settings, presses, density, board)
            }
            return
        }
        val shader = shader ?: return
        if (settings.style == KeyboardLightStyle.OFF || settings.strengthPercent == 0) return
        val mask = maskFor(width, height, plates)
        while (presses.isNotEmpty() && now - presses.first().atMillis > lifeMillis * 3) presses.removeFirst()
        pressData.fill(0f); rectData.fill(0f)
        val seen = presses.size.coerceAtMost(pressesSeen)
        val from = presses.size - seen
        for (index in 0 until seen) {
            val p = presses[from + index]
            pressData[index * 4] = p.x
            pressData[index * 4 + 1] = p.y
            pressData[index * 4 + 2] = (p.atMillis - now) / 1000f   // seconds before now (<= 0)
            pressData[index * 4 + 3] = 1f
            // the key pressed (Runner runs along its row): the plate under the press
            val box = plateUnder(plates, p.x, p.y)
            if (box != null) {
                rectData[index * 4] = box.left; rectData[index * 4 + 1] = box.top
                rectData[index * 4 + 2] = box.right; rectData[index * 4 + 3] = box.bottom
            }
        }
        shader.setInputShader("uMask", BitmapShader(mask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        // what the light lands on, so it can be drawn as plain see-through pixels that reach the same colours
        val board = lightBackdrop?.takeUnless { it.isRecycled }
        val boardShaderNow = boardShader?.takeIf { it.first === (board ?: noBoard) }?.second
            ?: BitmapShader(board ?: noBoard, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { boardShader = (board ?: noBoard) to it }
        shader.setInputShader("uBoard", boardShaderNow)
        shader.setFloatUniform("uHasBoard", if (board != null) 1f else 0f)
        shader.setFloatUniform("uAdds", if (KeyboardThemeArt.screenAddsLight) 1f else 0f)
        shader.setFloatUniform("uSize", width.toFloat(), height.toFloat())
        shader.setFloatUniform("uDp", density)
        shader.setFloatUniform("uP", pressData)
        shader.setFloatUniform("uR", rectData)
        shader.setFloatUniform("uN", seen.toFloat())
        shader.setFloatUniform("uBot", plates.keysBottom)
        shader.setFloatUniform("uMode", settings.style.mode.toFloat())
        shader.setFloatUniform("uStrength", settings.strengthPercent / 100f)
        shader.setFloatUniform("uLength", lengthScale)
        shader.setFloatUniform("uReach", settings.sizePercent / 100f)
        val own = if (settings.matchesDesign) designColour() else hueColour(settings.hue)
        shader.setFloatUniform("uOwn", if (settings.usesOneColour || settings.matchesDesign) 1f else 0f)
        shader.setFloatUniform("uOwnCol", own[0], own[1], own[2])
        shader.setFloatUniform("uTop", plates.keysTop)
        // Mood's drifting colour: seconds on a clock that wraps every 1000 s (small numbers keep the float exact)
        shader.setFloatUniform("uT", (now % 1_000_000L) / 1000f)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    /**
     * Where light may show: 1 in the gaps, fading to 0 over each key's outer 4.6 dp (never near its
     * letter), nothing over the toolbar above the keys or below the last row.
     */
    private fun maskFor(width: Int, height: Int, plates: KeyboardPlates): Bitmap {
        val key = Triple(width, height, plates)
        // (density is part of the plates: a new scale always comes with new plates)
        mask?.takeIf { maskFor == key }?.let { return it }
        mask?.recycle()
        val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ALPHA_8)
        val canvas = Canvas(bitmap)
        val fill = Paint().apply { color = Color.WHITE }
        val top = max(0f, plates.keysTop - 9f * density)
        val bottom = min(height.toFloat(), plates.keysBottom + 4f * density)
        canvas.drawRect(0f, top, width.toFloat(), bottom, fill)
        val fade = 2.3f * density
        val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            maskFilter = BlurMaskFilter(fade, BlurMaskFilter.Blur.NORMAL)
        }
        val radius = 6.5f * density
        for (plate in plates.plates) {
            val inner = plate.toRectF().apply { inset(fade, fade) }
            canvas.drawRoundRect(inner, radius - fade, radius - fade, cut)
        }
        mask = bitmap
        maskFor = key
        return bitmap
    }

    fun release() {
        if (touchLightHolder.isInitialized()) touchLight.release()
        if (swellHolder.isInitialized()) swell.release()
        if (streamerHolder.isInitialized()) streamer.release()
        if (inkHolder.isInitialized()) ink.release()
        if (causticsHolder.isInitialized()) caustics.release()
        if (crystalHolder.isInitialized()) crystal.release()
        if (keyMapHolder.isInitialized()) keyMap.release()
        mask?.recycle()
        mask = null
        maskFor = null
    }

    companion object {
        const val MAX_PRESSES = 32

        fun hueColour(hue: Int): FloatArray {
            val rgb = Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.72f, 0.96f))
            return floatArrayOf(Color.red(rgb) / 255f, Color.green(rgb) / 255f, Color.blue(rgb) / 255f)
        }
    }
}

/** The light itself; the same view runs over the keyboard and in the Settings preview. */
@SuppressLint("ViewConstructor")
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class KeyboardLightView(
    context: Context,
    density: Float = context.resources.displayMetrics.density,
) : View(context) {
    val renderer = KeyboardLightRenderer(density)
    /** Drawn under the light (the Settings preview's stand-in keyboard); null over Gboard. */
    var underlay: ((Canvas) -> Unit)? = null
    /** Asked when the light has played out and nothing shows any more. */
    var onIdle: (() -> Unit)? = null
    private var idleSent = false
    /** Painted over Gboard's own ?123, space and enter (KeyboardCovers), in this view's pixels. */
    var covers: List<Pair<Bitmap, android.graphics.PointF>> = emptyList()
        set(value) {
            field.forEach { it.first.recycle() }
            field = value
            invalidate()
        }
    private val coverPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    /** Keyboard theme: ?123/ABC, space and the action key, painted over Gboard's own (opaque, this view's pixels). */
    var fixed: List<Pair<Bitmap, android.graphics.PointF>> = emptyList()
        set(value) {
            field = value
            invalidate()
        }
    /** Keyboard theme: keys held down, painted over Gboard's grey pressed pill (opaque, in this view's pixels). */
    var pressed: List<Pair<Bitmap, android.graphics.PointF>> = emptyList()
        set(value) {
            field = value
            invalidate()
        }
    /** Keyboard theme: the keys, seams and covers for the page showing (KeyboardThemeArt), in this view's pixels. */
    var theme: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }
    /**
     * Where Gboard's own pop-ups are showing (a letter's bubble, a hold's alternates): nothing of ours is drawn
     * there, so they show clean. Rounded rects: left, top, right, bottom, corner radius.
     */
    var holes: List<FloatArray> = emptyList()
        set(value) {
            field = value
            invalidate()
        }
    // Cleared after drawing, anti-aliased: at the hole's edge what is left of ours is in step with how much of
    // the pixel Gboard's own (anti-aliased) pop-up covers, so its edge blends as it does on a plain picture.
    private val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
    }

    /**
     * A small emoji drawn over the theme (Hold a key for an emoji's hint), centred at [x], [y], [size] px tall; with a
     * [tint] (rgb) it is drawn in that colour, its own light and shade kept (a face still reads as a face).
     */
    data class Hint(val text: String, val x: Float, val y: Float, val size: Float, val tint: Int? = null)

    var hint: Hint? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var tintFor = 0
    private var tinted: android.graphics.ColorMatrixColorFilter? = null

    /** Every colour of the glyph to [rgb] times its brightness (lifted a little), alpha kept. */
    private fun tintFilter(rgb: Int): android.graphics.ColorMatrixColorFilter {
        tinted?.takeIf { tintFor == rgb }?.let { return it }
        val r = Color.red(rgb) / 255f * 1.25f; val g = Color.green(rgb) / 255f * 1.25f; val b = Color.blue(rgb) / 255f * 1.25f
        fun row(c: Float) = floatArrayOf(0.299f * c, 0.587f * c, 0.114f * c, 0f, 0f)
        val m = row(r) + row(g) + row(b) + floatArrayOf(0f, 0f, 0f, 1f, 0f)
        return android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(m)).also { tinted = it; tintFor = rgb }
    }

    fun press(x: Float, y: Float) {
        renderer.press(KeyboardPress(x, y, SystemClock.uptimeMillis()))
        idleSent = false
        postInvalidateOnAnimation()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) renderer.viewSize = w to h
    }

    fun refresh() {
        idleSent = false
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        underlay?.invoke(canvas)
        theme?.let { canvas.drawBitmap(it, 0f, 0f, null) }
        for ((bitmap, at) in covers) canvas.drawBitmap(bitmap, at.x, at.y, coverPaint)
        for ((bitmap, at) in fixed) canvas.drawBitmap(bitmap, at.x, at.y, null)
        for ((bitmap, at) in pressed) canvas.drawBitmap(bitmap, at.x, at.y, null)
        hint?.let { h ->
            hintPaint.textSize = h.size
            hintPaint.colorFilter = h.tint?.let { tintFilter(it) }
            val m = hintPaint.fontMetrics
            canvas.drawText(h.text, h.x, h.y - (m.ascent + m.descent) / 2f, hintPaint)
        }
        val now = SystemClock.uptimeMillis()
        runCatching { renderer.draw(canvas, width, height, now) }
            .onFailure { Log.w(TAG, "Keyboard light could not draw", it) }
        for (h in holes) canvas.drawRoundRect(h[0], h[1], h[2], h[3], h[4], h[4], holePaint)
        if (renderer.animating(now)) {
            postInvalidateOnAnimation()
        } else if (!idleSent) {
            idleSent = true
            post { onIdle?.invoke() }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        renderer.release()
        covers = emptyList()
    }

    companion object {
        const val TAG = "GestureKeyboardLight"
    }
}

/**
 * The window over the keyboard. Not touchable, not focusable: every touch goes to Gboard. While
 * nothing plays its view is GONE, so Android frees its surface and it is no layer on screen (one
 * extra always-there layer over Home made the panels draw late, see GlanceLockStrip).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class KeyboardLightOverlay(private val context: Context, private val windowManager: WindowManager) {
    private var view: KeyboardLightView? = null
    private var shownRect: Rect? = null
    val rect: Rect? get() = shownRect
    val isShowing: Boolean get() = view != null

    fun show(rect: Rect, plates: KeyboardPlates, settings: KeyboardLightSettings) {
        val current = view
        if (current != null && shownRect == rect) {
            current.renderer.plates = plates
            current.renderer.settings = settings
            current.visibility = if (current.covers.isNotEmpty()) View.VISIBLE else current.visibility
            current.refresh()
            return
        }
        hide()
        val created = KeyboardLightView(context).apply {
            renderer.plates = plates
            renderer.settings = settings
            visibility = View.GONE
            onIdle = { if (covers.isEmpty()) visibility = View.GONE }
        }
        val params = WindowManager.LayoutParams(
            rect.width(),
            rect.height(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = rect.left
            y = rect.top
            title = WINDOW_TITLE
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
        }
        val added = runCatching { windowManager.addView(created, params) }
            .onFailure { Log.w(KeyboardLightView.TAG, "Could not add the keyboard light", it) }
            .isSuccess
        if (!added) return
        view = created
        shownRect = Rect(rect)
        Log.i(KeyboardLightView.TAG, "Showing over the keyboard $rect, ${plates.plates.size} keys, ${settings.style.preferenceValue}")
    }

    /** Paints [list] (screen positions) over the keyboard, or nothing when empty. */
    fun setCovers(list: List<KeyboardCovers.Cover>) {
        val v = view ?: return
        val r = shownRect ?: return
        v.covers = list.mapNotNull { c ->
            runCatching {
                Bitmap.createBitmap(c.argb, c.width, c.height, Bitmap.Config.ARGB_8888) to
                    android.graphics.PointF((c.left - r.left).toFloat(), (c.top - r.top).toFloat())
            }.getOrNull()
        }
        if (list.isNotEmpty()) v.visibility = View.VISIBLE
        else v.refresh()
    }

    val coverCount: Int get() = view?.covers?.size ?: 0

    /** A finger landed at screen [x], [y]. */
    fun press(x: Float, y: Float) {
        val v = view ?: return
        val r = shownRect ?: return
        v.visibility = View.VISIBLE
        v.press(x - r.left, y - r.top)
    }

    fun hide() {
        val v = view ?: return
        view = null
        shownRect = null
        runCatching { windowManager.removeView(v) }
        Log.i(KeyboardLightView.TAG, "Hidden")
    }

    companion object {
        const val WINDOW_TITLE = "Gesture keyboard light"
    }
}

// Light in the gaps only (uMask), reaching what adding it to the screen would (see lit()).
private val KEYBOARD_LIGHT_AGSL = """
uniform shader uMask;
uniform shader uBoard;
uniform float uHasBoard;
uniform float uAdds;
uniform float2 uSize;
uniform float uDp;
uniform float4 uP[32];
uniform float4 uR[32];
uniform float uN;
uniform float uBot;
uniform float uMode;
uniform float uStrength;
uniform float uLength;
uniform float uReach;
uniform float uOwn;
uniform float3 uOwnCol;
uniform float uTop;
uniform float uT;

float3 acrossBoard(float x) {
    float t = clamp(x / uSize.x, 0.0, 1.0);
    float3 a = float3(0.157, 0.804, 0.745);
    float3 b = float3(0.471, 0.431, 0.961);
    float3 c = float3(0.941, 0.412, 0.686);
    return t < 0.5 ? mix(a, b, t * 2.0) : mix(b, c, (t - 0.5) * 2.0);
}

float3 tint(float x) { return uOwn > 0.5 ? uOwnCol : acrossBoard(x); }

// smoothstep that runs either way (AGSL leaves reversed edges undefined)
float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

// The light as this phone's screen can show it (KeyboardThemeArt.screenAddsLight). On Google's phones it is added as
// drawn (colour with alpha 0). Elsewhere it is plain see-through pixels (2026-11-07): the Oppo Find X9's display
// hardware drops colour with alpha 0 (none of it showed there, though screenshots had it). Over the theme's page
// (uBoard, over Gboard's base picture) they land exactly where adding the light would; with no page known (the light
// over Gboard's own theme) they are worked out over black, which on a dark keyboard is close.
half4 lit(float3 light, float2 xy) {
    if (uAdds > 0.5) return half4(half3(light), 0.0);
    float3 under = float3(0.0);
    if (uHasBoard > 0.5) {
        float4 b = uBoard.eval(xy);
        under = clamp(b.rgb + float3(16.0, 19.0, 28.0) / 255.0 * (1.0 - b.a), float3(0.0), float3(1.0));
    }
    float3 target = min(under + light, float3(1.0));
    float3 need = (target - under) / max(float3(1.0) - under, float3(0.001));
    float a = clamp(max(need.r, max(need.g, need.b)), 0.0, 1.0);
    return half4(half3(clamp(target - under * (1.0 - a), float3(0.0), float3(a))), half(a));
}

// Frame: where a point lies along the keyboard's outer frame (0 to its perimeter, clockwise from the top left)
float perim(float2 q, float L, float T, float R, float B) {
    float w = R - L; float h = B - T;
    float dt = abs(q.y - T); float dr = abs(q.x - R); float db = abs(q.y - B); float dl = abs(q.x - L);
    float m = min(min(dt, dr), min(db, dl));
    if (m == dt) return clamp(q.x - L, 0.0, w);
    if (m == dr) return w + clamp(q.y - T, 0.0, h);
    if (m == db) return w + h + clamp(R - q.x, 0.0, w);
    return 2.0 * w + h + clamp(B - q.y, 0.0, h);
}

// Distance clockwise along the rounded path, starting just after the upper-left arc.
float roundedPerim(float2 xy, float L, float T, float R, float B, float r) {
    float w = max(R - L - 2.0 * r, 0.0); float h = max(B - T - 2.0 * r, 0.0);
    float arc = 1.570796327 * r;
    if (xy.x > R-r && xy.y < T+r) return w + r * (clamp(atan(xy.y-T-r, xy.x-R+r), -1.570796327, 0.0) + 1.570796327);
    if (xy.x > R-r && xy.y > B-r) return w + arc + h + r * clamp(atan(xy.y-B+r, xy.x-R+r), 0.0, 1.570796327);
    if (xy.x < L+r && xy.y > B-r) return 2.0*w + 2.0*arc + h + r * (clamp(atan(xy.y-B+r, xy.x-L-r), 1.570796327, 3.141592654) - 1.570796327);
    if (xy.x < L+r && xy.y < T+r) return 2.0*w + 2.0*h + 3.0*arc + r * (clamp(atan(xy.y-T-r, xy.x-L-r), -3.141592654, -1.570796327) + 3.141592654);
    float dt=abs(xy.y-T); float dr=abs(xy.x-R); float db=abs(xy.y-B); float dl=abs(xy.x-L);
    float nearest=min(min(dt,dr),min(db,dl));
    if (nearest==dt) return clamp(xy.x-L-r,0.0,w);
    if (nearest==dr) return w+arc+clamp(xy.y-T-r,0.0,h);
    if (nearest==db) return w+2.0*arc+h+clamp(R-r-xy.x,0.0,w);
    return 2.0*w+3.0*arc+h+clamp(B-r-xy.y,0.0,h);
}

half4 main(float2 xy) {
    float m = uMask.eval(xy).a;
    if (m <= 0.002) return half4(0.0);
    float3 light = float3(0.0);
    if (uMode < 1.5) {
        // Seam bloom: a pool of light round each press, fading in half a second.
        float R = 88.0 * uDp * uReach;
        for (int i = 0; i < 32; i++) {
            if (float(i) >= uN) break;
            float4 p = uP[i];
            float a = -p.z / uLength;
            if (a < 0.0 || a > 0.9) continue;
            float k = exp(-a / 0.42);
            float d = length(xy - p.xy) / R;
            float g = d < 0.5 ? 1.0 - 0.4 * d : 1.6 * max(0.0, 1.0 - d);
            light += tint(p.x) * (k * g);
        }
    } else if (uMode < 2.5) {
        // Ripple: one ring of light out across the board per press.
        float w = 23.0 * uDp * uReach;
        for (int i = 0; i < 32; i++) {
            if (float(i) >= uN) break;
            float4 p = uP[i];
            float a = -p.z / uLength;
            if (a < 0.0 || a > 0.95) continue;
            float r = 23.0 * uDp + a * 495.0 * uDp;
            float k = pow(max(0.0, 1.0 - a / 0.95), 1.2);
            float g = max(0.0, 1.0 - abs(length(xy - p.xy) - r) / w);
            light += tint(p.x) * (k * g);
        }
    } else if (uMode < 6.5) {
        // Runner: a pulse runs along the pressed key's row both ways, a tail behind it.
        for (int i = 0; i < 32; i++) {
            if (float(i) >= uN) break;
            float4 p = uP[i]; float4 r = uR[i];
            float a = -p.z / uLength;
            if (a < 0.0 || a > 0.9) continue;
            float cy = (r.y + r.w) * 0.5;
            float hh = (r.w - r.y) * 0.5 + 12.0 * uDp / 2.625 * uReach;
            float inRow = ss(hh + 10.0, hh - 4.0, abs(xy.y - cy));
            float D = a * 1700.0 * uDp / 2.625;
            float dx = abs(xy.x - p.x);
            float e = (dx - D) / 40.0;
            float head = exp(-e * e);
            float tail = dx < D ? exp(-(D - dx) / 170.0) * 0.5 : 0.0;
            float fade = 1.0 - ss(0.4, 0.9, a);
            light += tint(xy.x) * (head * 1.3 + tail) * inRow * fade;
        }
    } else if (uMode < 10.5) {
        // Frame: two pulses per press run round the keyboard's outer edge from the point nearest the key and meet
        // opposite with a flash; the frame glows faintly while you type.
        float k = uDp / 2.625;
        float Lf = 3.0 * k; float Rf = uSize.x - 3.0 * k; float Tf = uTop - 4.0 * k; float Bf = uBot + 7.0 * k;
        float edge = min(min(xy.x - Lf, Rf - xy.x), min(xy.y - Tf, Bf - xy.y));
        float band = exp(-max(edge, 0.0) / (8.0 * uDp * uReach)) * step(-2.0 * k, edge);
        float P = 2.0 * (Rf - Lf) + 2.0 * (Bf - Tf);
        float s = perim(xy, Lf, Tf, Rf, Bf);
        float g = 0.0; float idle = 0.0;
        float v = 2600.0 * k;
        for (int i = 0; i < 32; i++) {
            if (float(i) >= uN) break;
            float4 p = uP[i];
            float a = -p.z / uLength;
            if (a < 0.0 || a > 1.6) continue;
            float s0 = perim(p.xy, Lf, Tf, Rf, Bf);
            float D = a * v;
            float ds = abs(s - s0); ds = min(ds, P - ds);
            float e = (ds - D) / (80.0 * k);
            float head = exp(-e * e) * 2.6 * (1.0 - ss(P * 0.42, P * 0.5, D));
            float tail = ds < D ? exp(-(D - ds) / (260.0 * k)) * 0.45 : 0.0;
            float f = (ds - P * 0.5) / (110.0 * k);
            float meet = exp(-f * f) * ss(P * 0.40, P * 0.5, D) * exp(-max(a - P * 0.5 / v, 0.0) / 0.3) * 2.6;
            g += (head + tail + meet) * (1.0 - ss(1.0, 1.6, a));
            idle += exp(-a / 1.2);
        }
        light = tint(xy.x) * band * (g + 0.25 * min(idle, 1.0));
    } else if (uMode < 11.5) {
        // Cascade: the keys round the pressed one light ring by ring, in square steps one key apart.
        float k = uDp / 2.625;
        float2 pitch = float2(107.0, 150.0) * k;
        for (int i = 0; i < 32; i++) {
            if (float(i) >= uN) break;
            float4 p = uP[i];
            float a = -p.z / uLength;
            if (a < 0.0 || a > 1.3) continue;
            float2 v = xy - p.xy;
            float n = floor(max(abs(v.x) / pitch.x, abs(v.y) / pitch.y) + 0.5);
            float rings = floor(4.0 * uReach + 0.5);
            if (n > rings) continue;
            float ts = n * 0.075;
            if (a < ts) continue;
            light += tint(xy.x) * (exp(-(a - ts) / 0.14) * (1.0 - n / (rings + 1.0)) * 0.9);
        }
    } else if (uMode < 12.5) {
        // Mood: a soft glow over the whole board while you type, its colour drifting slowly, brighter where you press.
        float k = uDp / 2.625;
        float E = 0.0; float near = 0.0;
        for (int i = 0; i < 32; i++) {
            if (float(i) >= uN) break;
            float4 p = uP[i];
            float a = -p.z / uLength;
            if (a < 0.0 || a > 6.0) continue;
            E += exp(-a / 1.8);
            near += exp(-length(xy - p.xy) / (170.0 * k * uReach)) * exp(-a / 0.45);
        }
        float level = 1.0 - exp(-E / 4.0);
        float h = fract(uT * 0.035);
        float3 c = 0.55 + 0.45 * cos(6.2832 * (h + float3(0.0, 0.33, 0.67)));
        c = mix(c, float3(dot(c, float3(0.33))), 0.25);
        if (uOwn > 0.5) c = uOwnCol;
        float vig = 0.65 + 0.35 * (1.0 - abs(xy.x / uSize.x - 0.5) * 1.4);
        light = c * (level * 0.26 * vig + near * 0.5);
    } else if (uMode < 13.5) {
        // Spiral: two arms of light open outward from the key, turning, and fade.
        float k = uDp / 2.625;
        for (int i = 0; i < 32; i++) {
            if (float(i) >= uN) break;
            float4 p = uP[i];
            float a = -p.z / uLength;
            if (a < 0.0 || a > 0.9) continue;
            float2 v = xy - p.xy;
            float r = length(v) / k;
            float ang = atan(v.y, v.x);
            float e = (r - a * 620.0 * uReach) / (190.0 * uReach);
            float env = exp(-e * e);
            float arm = pow(0.5 + 0.5 * cos(2.0 * ang - 2.6 * log(max(r, 8.0) / 20.0) + a * 7.0), 6.0);
            light += tint(xy.x) * (arm * env * (1.0 - a / 0.9) * 1.3);
        }
    } else if (uMode < 14.5) {
        // Prism: a slanted light pane travels from the press toward the far edge. Its narrow
        // white-lit face, broad body and displaced reflection read as one piece of refracting glass.
        // The strongest pane wins where presses overlap: fast typing never piles up a white blanket.
        float w = (9.0 + 25.0 * uReach) * uDp;
        float travel = uSize.x + 0.42 * (uBot - uTop);
        for (int i = 0; i < 32; i++) {
            if (float(i) >= uN) break;
            float4 p = uP[i];
            float a = -p.z / uLength;
            if (a < 0.0 || a >= 1.6) continue;
            float direction = p.x < uSize.x * 0.5 ? 1.0 : -1.0;
            float d = direction * (xy.x - p.x) + 0.42 * (xy.y - p.y);
            float e = (d - travel * a / 1.35) / w;
            float face = exp(-e * e * 5.0);
            float body = exp(-(e + 0.95) * (e + 0.95) * 0.65);
            float reflection = exp(-(e + 2.15) * (e + 2.15) * 7.0);
            float envelope = ss(0.0, 0.035, a) * (1.0 - ss(0.85, 1.6, a));
            float3 base = tint(xy.x);
            float3 rim = mix(base, float3(1.0), 0.34);
            float3 reflected = uOwn > 0.5 ? uOwnCol : mix(base, float3(0.96, 0.61, 0.32), 0.62);
            float3 pane = (rim * face * 1.7 + base * body * 0.65 + reflected * reflection * 0.85) * envelope;
            light = max(light, pane);
        }
    } else if (uMode < 15.5) {
        // Aurora curtain: one broad, folded crest lifts from the keyboard's foot, leans toward
        // the touch and settles back down. A soft hanging skirt makes the crest a surface rather
        // than a line. The whole movement ends at zero before the renderer stops requesting frames.
        float h = max(uBot - uTop, uDp);
        float w = (12.0 + 24.0 * uReach) * uDp;
        float qx = xy.x / uSize.x;
        for (int i = 0; i < 32; i++) {
            if (float(i) >= uN) break;
            float4 p = uP[i];
            float a = -p.z / uLength;
            if (a < 0.0 || a >= 2.2) continue;
            float phase = a / 2.2;
            float lift = sin(phase * 3.14159265);
            float toward = (xy.x - p.x) / (uSize.x * 0.32);
            float fold = 0.075 * cos(qx * 6.2831853 + lift * 0.9)
                + 0.045 * sin(qx * 12.566371 - phase * 2.0);
            float crestY = uBot - h * (0.12 + 0.70 * lift + fold
                + 0.10 * exp(-toward * toward) * lift);
            float d = xy.y - crestY;
            float e = d / w;
            float crest = exp(-e * e * 1.8);
            float skirt = ss(-w * 0.25, w * 0.5, d) * exp(-max(d, 0.0) / (h * 0.17 * uReach));
            float envelope = ss(0.0, 0.045, a) * (1.0 - ss(1.4, 2.2, a));
            float3 base = tint(xy.x);
            float3 lip = mix(base, float3(0.65, 1.0, 0.90), uOwn > 0.5 ? 0.0 : 0.32);
            light = max(light, (lip * crest * 1.35 + base * skirt * 0.62) * envelope);
        }
    } else {
        // Contour: two reflections move round the pressed key's rounded shoulder. Their tails
        // dissolve at 1.5 s; overlapping presses never add up to a white blanket.
        float k = uDp / 2.625;
        float reachLimit = 35.0 * k * sqrt(max(uReach, 0.01));
        for (int i = 0; i < 32; i++) {
            if (float(i) >= uN) break;
            float4 p = uP[i]; float4 r = uR[i];
            float a = -p.z / uLength;
            if (a < 0.0 || a >= 1.5 || r.z <= r.x || r.w <= r.y) continue;
            float phase = a / 1.5;
            float envelope = pow(max(0.0, sin(phase * 3.14159265)), 0.8);
            float2 center = (r.xy + r.zw) * 0.5;
            float2 halfSize = max((r.zw - r.xy) * 0.5 - 3.0 * k, float2(2.0 * k));
            float radius = min(19.0 * k, min(halfSize.x * 0.6666667, halfSize.y));
            float2 q = abs(xy - center) - halfSize + radius;
            float distance = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - radius;
            if (abs(distance) > reachLimit) continue;
            float width = (4.0 + 3.0 * uReach) * k;
            // A perimeter coordinate keeps the two reflections circulating around wide space/enter keys too.
            float L = center.x - halfSize.x; float T = center.y - halfSize.y;
            float R = center.x + halfSize.x; float B = center.y + halfSize.y;
            float perimeter = max(2.0 * (R - L + B - T), 1.0);
            float along = fract(roundedPerim(xy, L, T, R, B, radius) / perimeter - phase * 0.9);
            float segment = abs(fract(along - 0.12 + 0.5) - 0.5);
            segment = min(segment, abs(fract(along - 0.62 + 0.5) - 0.5));
            float tipDistance = max(segment - 0.12, 0.0) * perimeter;
            float strokeDistance = length(float2(distance, tipDistance));
            float core = 1.0 - ss(width * 0.5 - 0.7*k, width * 0.5 + 0.7*k, strokeDistance);
            float halo = exp(-strokeDistance * strokeDistance / max(100.0 * k * k * uReach, 0.1)) * 0.18;
            float3 reflected = mix(tint(xy.x), float3(1.0), 0.28);
            light = max(light, reflected * (core + halo) * envelope * 0.35);
        }
    }
    // Only the new styles use a smooth shoulder, including at Brightness 200%. Keep every older
    // style's original output unchanged, and keep the mask outside the shoulder to protect text.
    if (uMode > 13.5) return lit((float3(1.0) - exp(-light * uStrength)) * m, xy);
    light = min(light * uStrength * m, float3(1.0));
    return lit(light, xy);
}
"""
