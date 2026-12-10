package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardCoversTest {
    private val density = 2.625f

    // Gboard's bottom row on Rohit's Pixel (2026-11-02), screen pixels.
    private val keys = listOf(
        KeyBounds(5, 1951, 165, 2100, "Shift"),
        KeyBounds(5, 2100, 165, 2265, "Symbol keyboard"),
        KeyBounds(165, 2100, 272, 2265, ","),
        KeyBounds(272, 2100, 379, 2265, "Emoji button"),
        KeyBounds(379, 2100, 807, 2265, "Space"),
        KeyBounds(807, 2100, 914, 2265, "Period"),
        KeyBounds(914, 2100, 1075, 2265, "Search"),
        // the navigation buttons under the keyboard, which Gboard reports too
        KeyBounds(91, 2284, 274, 2410, "Back"),
        KeyBounds(806, 2284, 989, 2410, "Switch input method"),
    )

    @Test
    fun theThreeKeysGboardDrawsItself() {
        val (a, b, c) = assertNotNullTriple(KeyboardCovers.targets(keys))
        assertEquals("Symbol keyboard", a.label)
        assertEquals("Space", b.label)
        assertEquals("Search", c.label)
    }

    @Test
    fun capsulesWhereGboardDrawsThem() {
        // measured: pill x 12-157, 386-799, 921-1067, y 2114-2208
        val symbol = KeyboardCovers.capsuleOf(keys[1], density)
        assertEquals(12, symbol[0]); assertEquals(157, symbol[2])
        assertEquals(2114, symbol[1]); assertTrue(symbol[3] in 2207..2209)
        val action = KeyboardCovers.capsuleOf(keys[6], density)
        assertEquals(921, action[0]); assertEquals(1067, action[2])
    }

    @Test
    fun coversTakeTheNeighboursGlassAndKeepGboardsLabel() {
        val w = 1080; val h = 2410
        val glass = 0xFF1E2A28.toInt()
        val px = IntArray(w * h) { glass }
        // Gboard's 45% white pill on ?123, with a white label stroke in its middle
        val pill = KeyboardCovers.capsuleOf(keys[1], density)
        val pillColour = 0xFF8C9592.toInt()
        for (y in pill[1]..pill[3]) for (x in pill[0]..pill[2]) px[y * w + x] = pillColour
        for (y in 2150..2170) for (x in 80..84) px[y * w + x] = 0xFFFFFFFF.toInt()
        // a blue circle on the action key
        val circle = KeyboardCovers.capsuleOf(keys[6], density)
        for (y in circle[1]..circle[3]) for (x in circle[0]..circle[2]) px[y * w + x] = 0xFF5E97F6.toInt()
        // bright capsule rims hugging the pills, as the picture themes draw them
        for (x in pill[0]..pill[2]) { px[(pill[1] - 5) * w + x] = 0xFF40E090.toInt(); px[(pill[3] + 6) * w + x] = 0xFF40E090.toInt() }
        val covers = KeyboardCovers.build(px, w, h, keys, density)
        val what = covers.map { it.what }
        assertTrue(what.toString(), "symbol/pill" in what)
        assertTrue(what.toString(), "action/circle" in what)
        val symbol = covers.first { it.what == "symbol/pill" }
        fun at(x: Int, y: Int) = symbol.argb[(y - symbol.top) * symbol.width + (x - symbol.left)]
        // the pill's grey is replaced by the glass beside it, opaque
        val mid = at(40, 2160)
        assertEquals(glass and 0xFFFFFF, mid and 0xFFFFFF)
        assertEquals(255, mid ushr 24)
        // Gboard's label is kept, white
        assertTrue(KeyboardCovers.lum(at(82, 2160)) > 240)
        // round ends: the corner of the box is left clear
        assertEquals(0, at(symbol.left, symbol.top) ushr 24)
    }

    // A label's mask over the capsule Gboard draws on ?123 (145 x 95 on the Pixel), 1 where [ink] says.
    private fun mask(w: Int = 145, h: Int = 95, ink: (Int, Int) -> Boolean) =
        FloatArray(w * h) { if (ink(it % w, it / w)) 1f else 0f }

    @Test
    fun aLabelInTheMiddleOfItsShapeIsALabel() {
        // "?123": about 70 x 30 px in the middle
        assertTrue(KeyboardCovers.plausibleLabel(mask { x, y -> x in 38..107 && y in 33..62 && (x + y) % 3 != 0 }, 145, density))
        // the action key's arrow on the number pad's wider Done key
        assertTrue(KeyboardCovers.plausibleLabel(mask(255) { x, y -> x in 103..152 && y in 28..67 }, 255, density))
        // nothing of Gboard's on a blank space bar
        assertTrue(KeyboardCovers.plausibleLabel(mask(413) { _, _ -> false }, 413, density))
        // a "." sits low on its key: centred across is asked, not up and down
        assertTrue(KeyboardCovers.plausibleLabel(mask(255) { x, y -> x in 123..132 && y in 66..75 }, 255, density))
        assertTrue(KeyboardCovers.plausibleLabel(mask(255) { x, y -> x in 123..132 && y in 64..82 }, 255, density))
    }

    @Test
    fun partOfSomethingElseCaughtWhileTheKeyboardMovedIsNot() {
        // the bottom of the toolbar's grid icon, in the number pad's "," cover (2026-11-09)
        assertFalse(KeyboardCovers.plausibleLabel(mask(255) { x, y -> y in 13..31 && (x in 20..38 || x in 46..64) }, 255, density))
        // the same squares faint, as the real bad cover was (0.3): faint ink is still ink
        val faint = FloatArray(255 * 95) { i -> val x = i % 255; val y = i / 255; if (y in 13..31 && (x in 20..38 || x in 46..64)) 0.3f else 0f }
        assertFalse(KeyboardCovers.plausibleLabel(faint, 255, density))
        // a faint pill's end against Done's right rim, as on the number pad
        val pill = FloatArray(255 * 95) { i -> val x = i % 255; val y = i / 255; if (y in 50..85 && x in 150..245) 0.2f else 0f }
        assertFalse(KeyboardCovers.plausibleLabel(pill, 255, density))
        // a button of the app's dialog, against the bottom rim of "."
        assertFalse(KeyboardCovers.plausibleLabel(mask(255) { x, y -> y in 62..92 && x in 10..140 }, 255, density))
        // the end of a pill against Done's right rim
        assertFalse(KeyboardCovers.plausibleLabel(mask(255) { x, y -> y in 40..80 && x in 120..250 }, 255, density))
        // half the shape lit: not a label
        assertFalse(KeyboardCovers.plausibleLabel(mask { x, y -> x in 30..115 && y in 20..75 }, 145, density))
        // well inside, but far off to one side of a wide key
        assertFalse(KeyboardCovers.plausibleLabel(mask(413) { x, y -> x in 60..100 && y in 37..57 }, 413, density))
    }

    // A stadium (fully round capsule) from l to r, t to b, in screen pixels.
    private fun stadium(l: Int, t: Int, r: Int, b: Int): (Int, Int) -> Boolean = { x, y ->
        val rad = (b - t) / 2f; val cy = (t + b) / 2f
        val cx = (x + 0.5f).coerceIn(l + rad, r - rad)
        x in l until r && y in t until b && kotlin.math.hypot(x + 0.5f - cx, y + 0.5f - cy) <= rad
    }

    @Test
    fun gboardsShapeIsMeasuredWhereItReallyIs() {
        // the number pad's Done on Rohit's Pixel: a 152 px pill 20 px lower than the letters page's, in a 253 px key
        val done = KeyBounds(807, 2101, 1075, 2265, "Done")
        val guess = KeyboardCovers.capsuleOf(done, density)
        val pill = stadium(865, 2135, 1017, 2230)
        val tick: (Int, Int) -> Boolean = { x, y -> x in 925..955 && y in 2165..2200 }
        val got = KeyboardCovers.measuredCapsule(guess, done, 1464, 2410, 1080) { x, y -> pill(x, y) || tick(x, y) }
        assertEquals(listOf(865, 2135, 1017, 2230), got.toList())
        // the letters page's ?123, where capsuleOf puts it
        val symbol = KeyBounds(5, 2100, 165, 2265, "Symbol keyboard")
        val g2 = KeyboardCovers.capsuleOf(symbol, density)
        assertEquals(g2.toList(), KeyboardCovers.measuredCapsule(g2, symbol, 1366, 2410, 1080, stadium(g2[0], g2[1], g2[2], g2[3])).toList())
    }

    @Test
    fun withNoShapeOfThatSizeTheUsualPlaceIsKept() {
        val dot = KeyBounds(539, 2101, 807, 2265, "Period")
        val guess = KeyboardCovers.capsuleOf(dot, density)
        // a plain "." and no pill
        assertEquals(guess.toList(), KeyboardCovers.measuredCapsule(guess, dot, 1464, 2410, 1080) { x, y -> x in 670..678 && y in 2195..2203 }.toList())
        // something running the key's whole height (light left in the picture): not a pill
        assertEquals(guess.toList(), KeyboardCovers.measuredCapsule(guess, dot, 1464, 2410, 1080) { _, _ -> true }.toList())
        // nothing at all
        assertEquals(guess.toList(), KeyboardCovers.measuredCapsule(guess, dot, 1464, 2410, 1080) { _, _ -> false }.toList())
    }

    @Test
    fun twoPicturesAgreeOnlyWhenTheyShowTheSameLabel() {
        val a = mask { x, y -> x in 38..107 && y in 33..62 && (x + y) % 3 != 0 }
        assertTrue(KeyboardCovers.labelsAgree(a, a.copyOf()))
        assertTrue(KeyboardCovers.labelsAgree(a, FloatArray(a.size) { (a[it] + if (it % 2 == 0) 0.02f else -0.02f).coerceIn(0f, 1f) }))
        assertTrue(KeyboardCovers.labelsAgree(null, null))
        assertFalse(KeyboardCovers.labelsAgree(a, null))
        // the same glyph 8 px further right: a picture caught mid-slide
        assertFalse(KeyboardCovers.labelsAgree(a, mask { x, y -> x in 46..115 && y in 33..62 && (x - 8 + y) % 3 != 0 }))
        assertFalse(KeyboardCovers.labelsAgree(a, mask(146) { _, _ -> false }))
        // two small dots 24 px apart in an otherwise empty capsule (an average over the whole mask hid this)
        val dotA = mask(255) { x, y -> x in 110..119 && y in 40..49 }
        val dotB = mask(255) { x, y -> x in 134..143 && y in 40..49 }
        assertFalse(KeyboardCovers.labelsAgree(dotA, dotB))
        assertTrue(KeyboardCovers.labelsAgree(dotA, dotA.copyOf()))
        // a label and a blank capsule
        assertFalse(KeyboardCovers.labelsAgree(dotA, mask(255) { _, _ -> false }))
        assertTrue(KeyboardCovers.labelsAgree(mask(255) { _, _ -> false }, mask(255) { _, _ -> false }))
    }

    private fun <A, B, C> assertNotNullTriple(t: Triple<A, B, C>?): Triple<A, B, C> {
        assertNotNull(t)
        return t!!
    }
}
