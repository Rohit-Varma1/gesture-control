package com.rohitvarma.gesturecontrol

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lantern keys (2026-11-09, round 21, work/keyboard-skins-20261109): the light is inside the keys and the board is the
 * dark, the first design that is not a scene behind dark glass keys. Rohit picked it from three drafts.
 */
class KeyboardLanternTest {
    private val density = 2.625f
    private val top = 1366f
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

    // Gboard's keys on Rohit's Pixel: the letters page and the first symbols page
    private val letters = toolbar + row(1511, 1651, 5, "1234567890".map { "$it" }) +
        row(1651, 1800, 5, "qwertyuiop".map { "$it" }) +
        listOf(KeyBounds(5, 1800, 165, 1950, "a")) + row(1800, 1950, 165, "sdfghjk".map { "$it" }) +
        listOf(KeyBounds(914, 1800, 1075, 1950, "l")) +
        listOf(KeyBounds(5, 1950, 165, 2100, "Shift")) + row(1950, 2100, 165, "zxcvbnm".map { "$it" }) +
        listOf(KeyBounds(914, 1950, 1075, 2100, "Delete")) + bottom("Symbol keyboard", "Emoji button")
    private val symbols = toolbar + row(1511, 1707, 5, "1234567890".map { "$it" }) +
        row(1707, 1903, 5, listOf("@", "#", "$", "underline", "Ampersand", "Dash", "Plus", "(", ")", "slash")) +
        listOf(KeyBounds(5, 1903, 165, 2100, "More symbols")) +
        row(1903, 2100, 165, listOf("*", "\"", "Apostrophe", "Colon", "Semicolon", "Exclamation", "?")) +
        listOf(KeyBounds(914, 1903, 1075, 2100, "Delete")) + bottom("Letter keyboard", "Digit keyboard")

    private fun plates(keys: List<KeyBounds>) = KeyboardPlates.from(keys, density, top)!!.artKeys()

    private fun draw(keys: List<KeyBounds> = letters, tone: KeyboardThemeArt.Tone = KeyboardThemeArt.Tone.AS_MADE) =
        KeyboardThemeArt.render(width, height, picture, plates(keys), emptyList(), density,
            KeyboardThemeArt.lookNamed("lantern_keys"), keepScene = false, tone = tone)

    private fun shown(layer: IntArray, x: Int, y: Int) = KeyboardThemeArt.colourOf(layer[y * width + x])

    private fun luminance(c: IntArray): Double {
        fun lin(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * lin(c[0]) + 0.7152 * lin(c[1]) + 0.0722 * lin(c[2])
    }

    private fun mean(layer: IntArray, x0: Float, y0: Float, x1: Float, y1: Float): Double {
        var sum = 0.0; var n = 0
        for (y in y0.toInt() until y1.toInt()) for (x in x0.toInt() until x1.toInt()) { sum += luminance(shown(layer, x, y)); n++ }
        return sum / n
    }

    private val wasAdding = KeyboardThemeArt.screenAddsLight

    @After fun putBack() { KeyboardThemeArt.screenAddsLight = wasAdding }

    @Test
    fun itComesRightAfterMoonJelly() {
        val all = KeyboardThemeArt.LOOKS.map { it.id }
        assertEquals(all.indexOf("moon_jelly") + 1, all.indexOf("lantern_keys"))
        assertEquals(KeyboardThemeArt.Scene.LANTERN, KeyboardThemeArt.lookNamed("lantern_keys").scene)
    }

    @Test
    fun withKeysBackgroundAndGlowAtZeroItAddsNothing() {
        for (adds in listOf(true, false)) {
            KeyboardThemeArt.screenAddsLight = adds
            val layer = draw(tone = KeyboardThemeArt.Tone(keys = 0f, background = 0f, glow = 0f))
            assertTrue("adds light at zero dials (screen adds light: $adds)", layer.all { it == 0 })
        }
    }

    @Test
    fun theKeysAreTheLightAndTheBoardIsTheDark() {
        KeyboardThemeArt.screenAddsLight = true
        val layer = draw()
        for (k in plates(letters)) {
            val h = k.bottom - k.top
            // low in the key, where its lamp sits, against the board in the gap a key's width further down
            val lamp = mean(layer, k.left + 12f, k.bottom - h * 0.16f, k.right - 12f, k.bottom - 4f)
            val gapY = k.bottom + 9f
            if (gapY + 4f >= picture) continue
            val gap = mean(layer, (k.left + k.right) / 2f - 3f, gapY, (k.left + k.right) / 2f + 3f, gapY + 4f)
            assertTrue("key at ${k.left},${k.top}: lamp $lamp is not brighter than the board $gap", lamp > gap * 2.0)
        }
    }

    @Test
    fun noBrownishYellowAnywhere() {
        for (keys in listOf(letters, symbols)) {
            val layer = draw(keys)
            var brown = 0; var counted = 0
            for (y in 0 until picture step 2) for (x in 0 until width step 2) {
                val c = shown(layer, x, y)
                val hi = max(c[0], max(c[1], c[2])); val lo = min(c[0], min(c[1], c[2]))
                counted++
                if (hi < 24 || hi - lo < 0.25f * hi) continue
                val r = c[0].toFloat(); val g = c[1].toFloat(); val b = c[2].toFloat()
                if (r >= g && g > b && g >= 0.35f * r && g <= 0.85f * r && b < 0.6f * g) brown++
            }
            assertTrue("brownish yellow in $brown of $counted pixels", brown < counted / 500)
        }
    }

    @Test
    fun keyFacesStayDarkEnoughForWhiteLettersOnEveryPage() {
        for (adds in listOf(true, false)) for (keys in listOf(letters, symbols)) {
            KeyboardThemeArt.screenAddsLight = adds
            val layer = draw(keys)
            for (k in plates(keys)) {
                val w = k.right - k.left; val h = k.bottom - k.top
                val lums = ArrayList<Double>()
                for (y in (k.top + h * 0.30f).toInt() until (k.top + h * 0.75f).toInt())
                    for (x in (k.left + w * 0.30f).toInt() until (k.right - w * 0.30f).toInt()) lums += luminance(shown(layer, x, y))
                lums.sort()
                val ground = lums[(lums.size * 0.9).toInt()]
                val contrast = 1.05 / (ground + 0.05)
                assertTrue("a face reads ${"%.1f".format(contrast)}:1 against white (adds light: $adds)", contrast >= 7.0)
            }
        }
    }

    @Test
    fun whereTheScreenCannotAddLightTheKeyMiddleStaysNearerTheBase() {
        // Samsung and Oppo get the layer as plain see-through pixels, which tint Gboard's white letters by how far the
        // colour is from Gboard's base: there the middle of a key is drawn nearer that base; the Pixel's is as made
        KeyboardThemeArt.screenAddsLight = true
        val pixel = draw()
        KeyboardThemeArt.screenAddsLight = false
        val other = draw()
        val g = plates(letters).first { 540f in it.left..it.right && 500f in it.top..it.bottom }
        val cx = ((g.left + g.right) / 2).toInt(); val cy = ((g.top + g.bottom) / 2).toInt()
        fun distance(layer: IntArray): Int { val c = shown(layer, cx, cy); return (0..2).sumOf { kotlin.math.abs(c[it] - KeyboardThemeArt.BASE[it]) } }
        assertTrue("middle not nearer the base off Google phones (${distance(other)} against ${distance(pixel)})",
            distance(other) < distance(pixel))
        // and the lamp low in the key is the same on both
        val lowY = (g.bottom - 6f).toInt()
        assertEquals(shown(pixel, cx, lowY).toList(), shown(other, cx, lowY).toList())
    }
}
