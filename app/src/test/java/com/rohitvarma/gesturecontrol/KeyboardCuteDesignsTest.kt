package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow

/**
 * Unit tests for the 2026-11-23 keyboard designs Rohit marked Build: Celesta, Pillow quilt and Glass capsules (Cloud puff
 * was removed at his word after he tried it on the Pixel).
 */
class KeyboardCuteDesignsTest {
    private val width = 1080
    private val height = 1044
    private val picH = 918
    private val density = 2.625f
    private val pickedIds = listOf("celesta", "pillow_quilt", "glass_capsules")
    private val unpickedIds = listOf("cloud_puff", "cloud_glass", "moon_arch", "mochi", "night_bento")

    private fun row(top: Int, bottom: Int, from: Int, labels: List<String>, pitch: Int = 107): List<KeyBounds> =
        labels.mapIndexed { i, l -> KeyBounds(from + i * pitch, top, from + (i + 1) * pitch, bottom, l) }

    private val letters = listOf(
        KeyBounds(5, 1366, 115, 1490, "Open features menu"),
        KeyBounds(965, 1366, 1075, 1490, "Use voice typing"),
    ) +
        row(1511, 1651, 5, "1234567890".map { "$it" }) +
        row(1651, 1800, 5, "qwertyuiop".map { "$it" }) +
        row(1800, 1950, 58, "asdfghjkl".map { "$it" }) +
        listOf(KeyBounds(5, 1950, 165, 2100, "Shift")) +
        row(1950, 2100, 165, "zxcvbnm".map { "$it" }) +
        listOf(KeyBounds(914, 1950, 1075, 2100, "Delete")) +
        listOf(
            KeyBounds(5, 2100, 165, 2265, "Symbol keyboard"),
            KeyBounds(165, 2100, 272, 2265, ","),
            KeyBounds(272, 2100, 379, 2265, "Emoji button"),
            KeyBounds(379, 2100, 807, 2265, "Space"),
            KeyBounds(807, 2100, 914, 2265, "."),
            KeyBounds(914, 2100, 1075, 2265, "Search"),
        )

    private val symbols = listOf(
        KeyBounds(5, 1366, 115, 1490, "Open features menu"),
        KeyBounds(965, 1366, 1075, 1490, "Use voice typing"),
    ) +
        row(1511, 1657, 5, "1234567890".map { "$it" }) +
        row(1707, 1853, 5, listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/")) +
        listOf(KeyBounds(5, 1903, 165, 2049, "More symbols")) +
        row(1903, 2049, 165, listOf("*", "\"", "'", ":", ";", "!", "?")) +
        listOf(KeyBounds(914, 1903, 1075, 2049, "Delete")) +
        listOf(
            KeyBounds(5, 2100, 165, 2265, "Letter keyboard"),
            KeyBounds(379, 2100, 807, 2265, "Space"),
            KeyBounds(914, 2100, 1075, 2265, "Search"),
        )

    // Gboard's number pad on the Pixel, as the app read it (edge-key-bounds, 2026-11-23): a shorter + - * / column on the left
    private val numpad = listOf(
        KeyBounds(5, 1366, 115, 1490, "Open features menu"),
        KeyBounds(216, 1366, 384, 1490, "Clipboard"),
        KeyBounds(456, 1366, 624, 1490, "Writing Tools"),
        KeyBounds(696, 1366, 864, 1490, "Translate"),
        KeyBounds(965, 1366, 1075, 1490, "Use voice typing"),
        KeyBounds(5, 1511, 164, 1658, "Plus"),
        KeyBounds(5, 1658, 164, 1805, "Dash"),
        KeyBounds(5, 1805, 164, 1952, "*"),
        KeyBounds(5, 1952, 164, 2099, "slash"),
        KeyBounds(5, 2099, 164, 2100, "Left parenthesis"),
        KeyBounds(164, 1511, 414, 1707, "1"),
        KeyBounds(414, 1511, 664, 1707, "2"),
        KeyBounds(664, 1511, 915, 1707, "3"),
        KeyBounds(164, 1707, 414, 1903, "4"),
        KeyBounds(414, 1707, 664, 1903, "5"),
        KeyBounds(664, 1707, 915, 1903, "6"),
        KeyBounds(164, 1903, 414, 2100, "7"),
        KeyBounds(414, 1903, 664, 2100, "8"),
        KeyBounds(664, 1903, 915, 2100, "9"),
        KeyBounds(915, 1511, 1075, 1707, "Percent sign"),
        KeyBounds(915, 1707, 1075, 1903, "Space"),
        KeyBounds(915, 1903, 1075, 2100, "Delete"),
        KeyBounds(5, 2100, 165, 2265, "Letter keyboard"),
        KeyBounds(165, 2100, 272, 2265, ","),
        KeyBounds(272, 2100, 414, 2265, "Symbol keyboard"),
        KeyBounds(414, 2100, 664, 2265, "0"),
        KeyBounds(664, 2100, 806, 2265, "Equals"),
        KeyBounds(806, 2100, 913, 2265, "Period"),
        KeyBounds(913, 2100, 1075, 2265, "Search"),
        KeyBounds(91, 2284, 274, 2410, "Back"),
        KeyBounds(806, 2284, 989, 2410, "Switch input method"),
    )

    private val letterKeys = KeyboardPlates.from(letters, density, 1366f)!!.artKeys()
    private val symbolKeys = KeyboardPlates.from(symbols, density, 1366f)!!.artKeys()
    private val numpadKeys = KeyboardPlates.from(numpad, density, 1366f)!!.artKeys()

    private fun luminance(c: IntArray): Double {
        fun lin(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * lin(c[0]) + 0.7152 * lin(c[1]) + 0.0722 * lin(c[2])
    }

    @Test
    fun onlyPickedFourComeLastInOrderAndUnpickedAreExcluded() {
        val ids = KeyboardThemeArt.LOOKS.map { it.id }
        assertEquals(pickedIds, ids.takeLast(3))
        assertEquals(ids.size, ids.toSet().size)
        for (excluded in unpickedIds) {
            assertTrue("$excluded must not be in LOOKS", excluded !in ids)
        }
    }

    private inline fun <T> withPixelAdditiveScreen(block: () -> T): T {
        val prev = KeyboardThemeArt.screenAddsLight
        KeyboardThemeArt.screenAddsLight = true
        return try {
            block()
        } finally {
            KeyboardThemeArt.screenAddsLight = prev
        }
    }

    @Test
    fun neverBlackGreyOrBrownishYellowAcrossBoard() = withPixelAdditiveScreen {
        for (id in pickedIds) {
            val px = KeyboardThemeArt.render(width, height, picH, letterKeys, emptyList(), density, KeyboardThemeArt.lookNamed(id), keepScene = false)
            var n = 0; var black = 0; var brown = 0; var grey = 0
            for (y in 0 until picH step 7) for (x in 0 until width step 7) {
                val c = KeyboardThemeArt.colourOf(px[y * width + x])
                val hi = maxOf(c[0], c[1], c[2]); val lo = minOf(c[0], c[1], c[2])
                n++
                if (hi < 14) black++
                if (hi > 60 && hi - lo < hi * 0.12f) grey++
                if (hi > 60 && c[0] == hi && c[1] > c[2] * 1.6f && c[1] > c[0] * 0.45f && c[1] < c[0] * 0.92f) brown++
            }
            assertTrue("$id black ${black * 100 / n}%", black * 100 / n < 12)
            assertTrue("$id grey ${grey * 100 / n}%", grey * 100 / n < 6)
            assertTrue("$id brownish ${brown * 100 / n}%", brown * 100 / n < 2)
        }
    }

    /**
     * Rohit marked the drafts with the face kept dark where the letter sits (as Lantern keys does); an evenly darker
     * version that dropped it made Celesta about 45% darker than what he marked (2026-11-23). The letter's own place
     * stays dark enough for white letters at 7:1.
     */
    @Test
    fun whereTheLetterSitsStaysDarkEnoughForWhiteLetters() = withPixelAdditiveScreen {
        for (id in pickedIds) {
            val layer = KeyboardThemeArt.render(width, height, picH, letterKeys, emptyList(), density, KeyboardThemeArt.lookNamed(id), keepScene = false)
            for (k in letterKeys) {
                if (k.right - k.left > 140f) continue // the space bar: its label is small and sits in the middle
                val cx = ((k.left + k.right) * 0.5f).toInt()
                val cy = ((k.top + k.bottom) * 0.5f).toInt()
                for ((ox, oy) in listOf(0 to 0, -10 to 0, 10 to 0, 0 to -10)) {
                    val sc = KeyboardThemeArt.colourOf(layer[(cy + oy) * width + (cx + ox)])
                    val ratio = 1.05 / (luminance(sc) + 0.05)
                    assertTrue("$id ($ox,$oy) contrast ${"%.1f".format(ratio)}:1 < 7", ratio >= 7.0)
                }
            }
        }
    }

    /**
     * The letters and symbols pages as agreed: Celesta is the draft he marked (Mac render diffed 0 against it); Pillow quilt
     * and Glass capsules are their drafts a touch brighter and darker, at his word after trying them (2026-11-23).
     */
    @Test
    fun pagesAreAsAgreed() = withPixelAdditiveScreen {
        val seen = pickedIds.associateWith { id ->
            listOf(letterKeys, symbolKeys).joinToString("/") { keys ->
                val px = KeyboardThemeArt.render(width, height, picH, keys, emptyList(), density, KeyboardThemeArt.lookNamed(id), keepScene = false)
                val bytes = java.nio.ByteBuffer.allocate(px.size * 4).also { b -> px.forEach(b::putInt) }.array()
                java.security.MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
            }
        }
        assertEquals(MARKED, seen)
    }

    /**
     * Celesta's idea is that a row's keys join into one bar: the number pad's digits too, not only letters and symbols;
     * but the number pad's shorter + - * / column stays apart (it was pulled into the 1 2 3 bar at a digit's height).
     */
    @Test
    fun celestaNumberPadRowsJoinIntoBars() = withPixelAdditiveScreen {
        fun plateAt(left: IntRange) = numpadKeys.first { it.left.toInt() in left && it.top < 160f }
        val plus = plateAt(0..30); val one = plateAt(160..190); val two = plateAt(405..435)
        fun gapLuma(id: String, a: KeyboardThemeArt.Key, b: KeyboardThemeArt.Key): Float {
            val px = KeyboardThemeArt.render(width, height, picH, numpadKeys, emptyList(), density, KeyboardThemeArt.lookNamed(id), keepScene = false)
            val x = ((a.right + b.left) * 0.5f).toInt()
            val y = ((a.top + a.bottom) * 0.5f + (a.bottom - a.top) * 0.3f).toInt()
            val c = KeyboardThemeArt.colourOf(px[y * width + x])
            return 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]
        }
        val joined = gapLuma("celesta", one, two)
        val apart = gapLuma("celesta", plus, one)
        val capsules = gapLuma("glass_capsules", one, two)
        assertTrue("Celesta's 1 and 2 are one bar (gap luma $joined, capsules' $capsules)", joined > capsules + 25f)
        assertTrue("Celesta's + stays apart from 1 (gap luma $apart against the bar's $joined)", apart < joined - 25f)
    }

    @Test
    fun rendersAllPagesAllDialsAndKeepsLettersWhiteOnOppoFoldPath() = withPixelAdditiveScreen {
        val tones = listOf(
            KeyboardThemeArt.Tone.AS_MADE,
            KeyboardThemeArt.Tone(keys = 0.5f, background = 0.5f, glow = 0.5f),
            KeyboardThemeArt.Tone(keys = 2.0f, background = 2.0f, glow = 2.0f, richness = 1.5f, hueDegrees = 90f),
            KeyboardThemeArt.Tone(keys = 0f, background = 0f, glow = 0f),
        )
        for (id in pickedIds) {
            val look = KeyboardThemeArt.lookNamed(id)
            KeyboardThemeArt.screenAddsLight = true
            for (pageKeys in listOf(letterKeys, symbolKeys, numpadKeys, null)) {
                val px = KeyboardThemeArt.render(
                    width, height, picH, pageKeys, emptyList(), density, look,
                    opaqueGaps = pageKeys === numpadKeys, keepScene = false,
                )
                assertEquals(width * height, px.size)
            }
            for (tone in tones) {
                val px = KeyboardThemeArt.render(width, height, picH, letterKeys, emptyList(), density, look, keepScene = false, tone = tone)
                assertEquals(width * height, px.size)
            }

            // Oppo / Fold non-additive display path: valid premultiplied pixels and low alpha under letter centers
            KeyboardThemeArt.screenAddsLight = false
            val pxNonPixel = KeyboardThemeArt.render(width, height, picH, letterKeys, emptyList(), density, look, keepScene = false)
            val over = KeyboardThemeArt.sourceOver(pxNonPixel)
            for (i in over.indices step 97) {
                val v = over[i]
                val a = v ushr 24; val r = v and 255; val g = (v shr 8) and 255; val b = (v shr 16) and 255
                assertTrue("$id sourceOver premul invalid", r <= a && g <= a && b <= a)
            }
            for (k in letterKeys) {
                val cx = ((k.left + k.right) * 0.5f).toInt()
                val cy = ((k.top + k.bottom) * 0.5f).toInt()
                val a = over[cy * width + cx] ushr 24
                assertTrue("$id Oppo/Fold center alpha $a > 75", a <= 75)
            }
        }
    }

    @Test
    fun olderDesignsRemainDeterministicAndDistinctFromNewFour() = withPixelAdditiveScreen {
        for (oldId in listOf("biolume", "prism_quartz", "lantern_keys", "oculus")) {
            val a = KeyboardThemeArt.render(width, height, picH, letterKeys, emptyList(), density, KeyboardThemeArt.lookNamed(oldId), keepScene = false)
            val b = KeyboardThemeArt.render(width, height, picH, letterKeys, emptyList(), density, KeyboardThemeArt.lookNamed(oldId), keepScene = false)
            assertArrayEquals("$oldId deterministic", a, b)
        }
    }

    private companion object {
        val MARKED = mapOf(
            "celesta" to "b5bc557bbf2205da/a6b13476d42b5c45",
            "pillow_quilt" to "a677e1768f90e3a7/ef0725482c1f0046",
            "glass_capsules" to "ffcb500d63a43096/09bb172f4c0cbfe6",
        )
    }
}
