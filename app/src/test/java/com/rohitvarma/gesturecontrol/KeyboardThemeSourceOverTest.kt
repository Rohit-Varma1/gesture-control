package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The theme layer as the screen gets it (KeyboardThemeArt.sourceOver): the Oppo Find X9's display hardware drops
 * colour with alpha 0, so the layer goes out as valid premultiplied pixels that land on the same colour over Gboard's
 * base picture.
 */
class KeyboardThemeSourceOverTest {
    private val base = KeyboardThemeArt.BASE

    /** What the screen shows: a pixel packed as render()'s (R low) drawn source-over on [under] (r, g, b). */
    private fun over(packed: Int, under: IntArray): IntArray {
        val keep = (255 - (packed ushr 24)) / 255f
        return intArrayOf(
            min(255f, (packed and 255) + under[0] * keep).roundToInt(),
            min(255f, ((packed shr 8) and 255) + under[1] * keep).roundToInt(),
            min(255f, ((packed shr 16) and 255) + under[2] * keep).roundToInt(),
        )
    }

    private fun page(look: KeyboardThemeArt.Look): IntArray {
        val w = 540; val h = 460
        val keys = (0 until 4).flatMap { r ->
            (0 until 10).map { c -> KeyboardThemeArt.Key(4f + c * 53f, 70f + r * 75f, 52f + c * 53f, 138f + r * 75f, c == 9) }
        }
        return KeyboardThemeArt.render(w, h, 420, keys, emptyList(), 1.3125f, look = look)
    }

    @Test
    fun everyPixelIsValidAndLandsWhereTheAddedLightDid() {
        for (id in listOf("backlit_seams", "nebula", "synthwave")) {
            val px = page(KeyboardThemeArt.lookNamed(id))
            var lit = 0
            for (p in px) {
                val shown = KeyboardThemeArt.sourceOverPixel(p)
                val a = shown ushr 24
                assertTrue("$id: a channel above alpha", (shown and 255) <= a && ((shown shr 8) and 255) <= a && ((shown shr 16) and 255) <= a)
                val wanted = over(p, base)
                val got = over(shown, base)
                for (c in 0..2) assertTrue("$id: ${wanted.toList()} became ${got.toList()}", abs(wanted[c] - got[c]) <= 1)
                if (p != 0 && p ushr 24 == 0) lit++
            }
            assertTrue("$id drew no light to test", lit > 1000)
        }
    }

    @Test
    fun onlyGooglePhonesGetTheLightAsDrawn() {
        assertTrue(KeyboardThemeArt.screenAddsLightOn("Google", "google"))
        assertTrue(!KeyboardThemeArt.screenAddsLightOn("OPPO", "OPPO"))
        assertTrue(!KeyboardThemeArt.screenAddsLightOn("samsung", "samsung"))
        assertTrue(!KeyboardThemeArt.screenAddsLightOn(null, null))
    }

    @Test
    fun onAGooglePhoneTheLayerAndItsReadingAreAsBefore() {
        val px = page(KeyboardThemeArt.lookNamed("synthwave"))
        try {
            KeyboardThemeArt.screenAddsLight = true
            assertTrue(KeyboardThemeArt.shown(px) === px)
            val lit = px.first { it != 0 && it ushr 24 == 0 }
            val screen = (0xFF shl 24) or (200 shl 16) or (210 shl 8) or 220
            val back = KeyboardThemeArt.gboardUnder(screen, lit)!!
            assertEquals(200 - (lit and 255), back[0])
            assertEquals(210 - ((lit shr 8) and 255), back[1])
            assertEquals(220 - ((lit shr 16) and 255), back[2])
        } finally {
            KeyboardThemeArt.screenAddsLight = false
        }
        // elsewhere the bright design goes out converted, and tints a white letter under it (accepted off the Pixel)
        val shown = KeyboardThemeArt.shown(px)
        assertTrue(shown !== px)
        val worst = px.indices.filter { px[it] != 0 && px[it] ushr 24 == 0 }
            .minOf { over(shown[it], intArrayOf(255, 255, 255)).min() }
        assertTrue("Synthwave's brightest light should tint a white letter, got $worst", worst < 230)
    }

    @Test
    fun emptyAndOpaquePixelsStayAsTheyAre() {
        assertEquals(0, KeyboardThemeArt.sourceOverPixel(0))
        val opaque = (255 shl 24) or (40 shl 16) or (120 shl 8) or 200
        assertEquals(opaque, KeyboardThemeArt.sourceOverPixel(opaque))
    }

    @Test
    fun lightOnAKeysBodyLeavesGboardsLettersNearlyWhite() {
        // Backlit seams' smoked body adds about this much over the base
        val body = (20 shl 16) or (15 shl 8) or 14
        val letter = over(KeyboardThemeArt.sourceOverPixel(body), intArrayOf(255, 255, 255))
        assertTrue(letter.toList().toString(), letter.all { it >= 245 })
    }

    @Test
    fun gboardsOwnColourIsReadBackFromTheScreen() {
        val px = page(KeyboardThemeArt.BACKLIT_SEAMS)
        val gboard = listOf(base, intArrayOf(255, 255, 255), intArrayOf(118, 119, 121), intArrayOf(60, 130, 240))
        var read = 0
        for (p in px) {
            if (p ushr 24 != 0) continue
            for (g in gboard) {
                val screen = over(KeyboardThemeArt.sourceOverPixel(p), g).let { (0xFF shl 24) or (it[0] shl 16) or (it[1] shl 8) or it[2] }
                val back = KeyboardThemeArt.gboardUnder(screen, p) ?: continue
                // where the screen tops out at 255 nothing more can be read; elsewhere within the screen's rounding
                val clipped = over(p, g).any { it >= 255 }
                if (clipped) continue
                for (c in 0..2) assertTrue("${g.toList()} read back as ${back.toList()}", abs(back[c] - g[c]) <= 6)
                read++
            }
        }
        assertTrue(read > 1000)
        // under our light Gboard's base picture reads back as itself
        assertNotNull(KeyboardThemeArt.gboardUnder((0xFF shl 24) or (base[0] shl 16) or (base[1] shl 8) or base[2], 0))
    }
}
