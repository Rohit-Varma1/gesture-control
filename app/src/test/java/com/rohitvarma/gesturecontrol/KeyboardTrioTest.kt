package com.rohitvarma.gesturecontrol

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round 20's keyboard designs (2026-11-08): Window light, Twilight mist and Moon jelly. Each is a scene the keys stand
 * in, the key edges lit by the scene's own light. Rohit marked all three Build from work/keyboard-trio-20261108.
 */
class KeyboardTrioTest {
    private val density = 2.625f
    private val top = 1366f          // Gboard's picture area on Rohit's Pixel
    private val width = 1080
    private val height = 1044
    private val picture = 918

    private fun row(top: Int, bottom: Int, from: Int, labels: List<String>, pitch: Int = 107): List<KeyBounds> =
        labels.mapIndexed { i, l -> KeyBounds(from + i * pitch, top, from + (i + 1) * pitch, bottom, l) }

    private val toolbar = listOf(
        KeyBounds(5, 1366, 115, 1490, "Open features menu"), KeyBounds(216, 1366, 384, 1490, "Clipboard"),
        KeyBounds(456, 1366, 624, 1490, "Writing Tools"), KeyBounds(696, 1366, 864, 1490, "Translate"),
        KeyBounds(965, 1366, 1075, 1490, "Use voice typing"),
    )

    private fun bottom(left: String, third: String) = listOf(
        KeyBounds(5, 2100, 165, 2265, left), KeyBounds(165, 2100, 272, 2265, ","),
        KeyBounds(272, 2100, 379, 2265, third), KeyBounds(379, 2100, 807, 2265, "Space"),
        KeyBounds(807, 2100, 914, 2265, "Period"), KeyBounds(914, 2100, 1075, 2265, "Search"),
    )

    // Gboard's keys on Rohit's Pixel (2026-11-02): the letters page and the first symbols page
    private val letters = toolbar + row(1511, 1651, 5, "1234567890".map { "$it" }) +
        row(1651, 1800, 5, "qwertyuiop".map { "$it" }) +
        listOf(KeyBounds(5, 1800, 165, 1950, "a")) + row(1800, 1950, 165, "sdfghjk".map { "$it" }) +
        listOf(KeyBounds(914, 1800, 1075, 1950, "l")) +
        listOf(KeyBounds(5, 1950, 165, 2100, "Shift")) + row(1950, 2100, 165, "zxcvbnm".map { "$it" }) +
        listOf(KeyBounds(914, 1950, 1075, 2100, "Delete")) + bottom("Symbol keyboard", "Emoji button")
    private val symbols = toolbar + row(1511, 1707, 5, "1234567890".map { "$it" }) +
        row(1707, 1903, 5, listOf("@", "#", "$", "underline", "Ampersand", "Dash", "Plus", "(", ")", "slash")) +
        listOf(KeyBounds(5, 1903, 165, 2100, "Symbols")) +
        row(1903, 2100, 165, listOf("*", "\"", "Apostrophe", "Colon", "Semicolon", "Exclamation", "?")) +
        listOf(KeyBounds(914, 1903, 1075, 2100, "Delete")) + bottom("Letter keyboard", "Numbers")

    private fun plates(keys: List<KeyBounds>) = KeyboardPlates.from(keys, density, top)!!.artKeys()
    private val ids = listOf("window_light", "twilight_mist", "moon_jelly")

    private fun draw(id: String, keys: List<KeyBounds> = letters, tone: KeyboardThemeArt.Tone = KeyboardThemeArt.Tone.AS_MADE) =
        KeyboardThemeArt.render(width, height, picture, plates(keys), emptyList(), density,
            KeyboardThemeArt.lookNamed(id), keepScene = false, tone = tone)

    /** What the screen shows at (x, y): the layer over Gboard's plain picture, 0..255 a channel. */
    private fun shown(layer: IntArray, x: Int, y: Int) = KeyboardThemeArt.colourOf(layer[y * width + x])

    private fun luminance(c: IntArray): Double {
        fun lin(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * lin(c[0]) + 0.7152 * lin(c[1]) + 0.0722 * lin(c[2])
    }

    private fun meanLuminance(layer: IntArray, x0: Float, y0: Float, x1: Float, y1: Float): Double {
        var sum = 0.0; var n = 0
        for (y in y0.toInt() until y1.toInt()) for (x in x0.toInt() until x1.toInt()) { sum += luminance(shown(layer, x, y)); n++ }
        return sum / n
    }

    @Test
    fun theThreeAreTheNewestDesignsInTheOrderTheyWereDrafted() {
        val all = KeyboardThemeArt.LOOKS.map { it.id }
        assertEquals(ids, all.subList(all.indexOf("window_light"), all.indexOf("window_light") + 3))
        assertEquals(all.indexOf("comet") + 1, all.indexOf("window_light"))
        assertEquals(listOf(KeyboardThemeArt.Scene.WINDOW, KeyboardThemeArt.Scene.MIST, KeyboardThemeArt.Scene.JELLY),
            ids.map { KeyboardThemeArt.lookNamed(it).scene })
    }

    @Test
    fun withKeysBackgroundAndGlowAtZeroTheyAddNothing() {
        for (id in ids) {
            val layer = draw(id, tone = KeyboardThemeArt.Tone(keys = 0f, background = 0f, glow = 0f))
            assertTrue("$id adds light at zero dials", layer.all { it == 0 })
        }
    }

    @Test
    fun noBrownishYellowAnywhere() {
        // Rohit, 2026-11-08: "Not a fan of this… basically brownish yellow color… so this shouldnt be there"
        for (id in ids) for (keys in listOf(letters, symbols)) {
            val layer = draw(id, keys)
            var brown = 0; var counted = 0
            for (y in 0 until picture step 2) for (x in 0 until width step 2) {
                val c = shown(layer, x, y)
                val hi = max(c[0], max(c[1], c[2])); val lo = min(c[0], min(c[1], c[2]))
                counted++
                if (hi < 24 || hi - lo < 0.25f * hi) continue
                val r = c[0].toFloat(); val g = c[1].toFloat(); val b = c[2].toFloat()
                // amber, gold and copper: red highest, green next, blue lowest, green between a third and most of red
                if (r >= g && g > b && g >= 0.35f * r && g <= 0.85f * r && b < 0.6f * g) brown++
            }
            assertTrue("$id shows brownish yellow in $brown of $counted pixels", brown < counted / 500)
        }
    }

    @Test
    fun keyFacesStayDarkEnoughForWhiteLetters() {
        for (id in ids) for (keys in listOf(letters, symbols)) {
            val layer = draw(id, keys)
            for (k in plates(keys)) {
                val w = k.right - k.left; val h = k.bottom - k.top
                // where a letter sits: the middle of the face, its brightest tenth (the worst ground next to a glyph)
                val lums = ArrayList<Double>()
                for (y in (k.top + h * 0.30f).toInt() until (k.top + h * 0.75f).toInt())
                    for (x in (k.left + w * 0.25f).toInt() until (k.right - w * 0.25f).toInt()) lums += luminance(shown(layer, x, y))
                lums.sort()
                val ground = lums[(lums.size * 0.9).toInt()]
                val contrast = 1.05 / (ground + 0.05)
                assertTrue("$id: a face reads ${"%.1f".format(contrast)}:1 against white", contrast >= 4.5)
            }
        }
    }

    @Test
    fun twilightMistHidesEveryKeysFootOnEveryPage() {
        // the mist follows each page's own rows: every key's foot is veiled, lighter than where its letter sits
        for (keys in listOf(letters, symbols)) {
            val layer = draw("twilight_mist", keys)
            for (k in plates(keys)) {
                val h = k.bottom - k.top
                val foot = meanLuminance(layer, k.left + 14f, k.bottom - h * 0.07f, k.right - 14f, k.bottom - 6f)
                val face = meanLuminance(layer, k.left + 14f, k.top + h * 0.40f, k.right - 14f, k.top + h * 0.55f)
                assertTrue("a key's foot at ${k.left},${k.top} is not veiled ($foot against $face)", foot > face * 1.4)
            }
        }
    }

    @Test
    fun windowLightsKeysCastShadowsAwayFromTheWindow() {
        val layer = draw("window_light")
        // the t key (plate 440..533, 285..411 in layer pixels) stands in the evening light, clear of the window's bar:
        // right below its foot it shades the floor; near the next row's top the light reaches the floor again
        val t = plates(letters).first { 486f in it.left..it.right && 350f in it.top..it.bottom }
        val x = 486
        val shaded = luminance(shown(layer, x, t.bottom.toInt() + 4))
        val lit = luminance(shown(layer, x, t.bottom.toInt() + 20))
        assertTrue("no shadow under a key in the light ($shaded against $lit)", shaded < lit * 0.75)
        // and the edge facing the window catches the light: the key's top edge is brighter than its far (bottom) edge
        val near = luminance(shown(layer, x, t.top.toInt() + 1))
        val far = luminance(shown(layer, x, t.bottom.toInt() - 2))
        assertTrue("the edge facing the window is not lit ($near against $far)", near > far)
    }

    @Test
    fun theirLightPointsAreWhereTheirScenesLightComesFrom() {
        // lights that face a design's light (Swell) turn to the window far up to the left, the moon and the jellyfish
        val window = KeyboardThemeArt.lightPoint(KeyboardThemeArt.lookNamed("window_light"), width, null)
        assertTrue(window[0] < 0f && window[1] < 0f)
        val moon = KeyboardThemeArt.lightPoint(KeyboardThemeArt.lookNamed("twilight_mist"), width, null)
        assertEquals(662f, moon[0], 1f); assertEquals(54f, moon[1], 1f)
        val jelly = KeyboardThemeArt.lightPoint(KeyboardThemeArt.lookNamed("moon_jelly"), width, null)
        assertEquals(719f, jelly[0], 1f); assertEquals(186f, jelly[1], 1f)
    }
}
