package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ColorPickTest {
    @Test
    fun hsvMatchesPrimaryColours() {
        assertHsv(0xFFFF0000.toInt(), 0f, 1f, 1f)
        assertHsv(0xFF00FF00.toInt(), 120f, 1f, 1f)
        assertHsv(0xFF0000FF.toInt(), 240f, 1f, 1f)
        assertHsv(0xFF808080.toInt(), 0f, 0f, 128f / 255f)
        assertHsv(0xFF000000.toInt(), 0f, 0f, 0f)
    }

    @Test
    fun fromHsvRoundTrips() {
        assertEquals(0xFF00FF00.toInt(), ColorPick.fromHsv(120f, 1f, 1f))
        assertEquals(0xFFFF00FF.toInt(), ColorPick.fromHsv(300f, 1f, 1f))
        val teal = 0xFF35D7E8.toInt()
        val (h, s, v) = ColorPick.hsv(teal)
        assertEquals(teal, ColorPick.fromHsv(h, s, v))
    }

    @Test
    fun greyWhiteAndTransparentIconsHaveNoColour() {
        assertNull(ColorPick.dominantVividColor(IntArray(1024) { 0xFFFFFFFF.toInt() }, 18f))
        assertNull(ColorPick.dominantVividColor(IntArray(1024) { 0xFF202020.toInt() }, 18f))
        assertNull(ColorPick.dominantVividColor(IntArray(1024) { 0x0000FF00 }, 18f))
    }

    @Test
    fun aSmallSplashOfColourIsNotEnough() {
        val pixels = IntArray(1024) { if (it < 10) 0xFF00C853.toInt() else 0xFFFFFFFF.toInt() }
        assertNull(ColorPick.dominantVividColor(pixels, 18f))
    }

    @Test
    fun theMostProminentHueWinsAndIsLiftedToAnEvenTone() {
        // Mostly green like WhatsApp, with a little red.
        val pixels = IntArray(1024) {
            when {
                it < 500 -> 0xFF25D366.toInt()
                it < 560 -> 0xFFE53935.toInt()
                else -> 0xFFFFFFFF.toInt()
            }
        }
        val colour = assertNotNull(ColorPick.dominantVividColor(pixels, 18f))
        val (hue, saturation, value) = ColorPick.hsv(colour)
        assertEquals(ColorPick.hsv(0xFF25D366.toInt())[0], hue, 1.5f)
        assertEquals(0.93f, value, 0.01f)
        assertEquals(0.72f, saturation, 0.01f)
    }

    @Test
    fun greyWallpapersYieldNoPalette() {
        assertNull(ColorPick.wallpaperHues(listOf(0xFF111111.toInt(), 0xFF777777.toInt())))
        assertNull(ColorPick.wallpaperHues(emptyList()))
    }

    @Test
    fun wallpaperUsesTheFirstColourfulHueAndADistinctAccent() {
        val hues = assertNotNull(
            ColorPick.wallpaperHues(
                listOf(0xFF050505.toInt(), 0xFF1E4FD8.toInt(), 0xFF7B3FE4.toInt()),
            ),
        )
        assertEquals(ColorPick.hsv(0xFF1E4FD8.toInt())[0], hues.mainHue, 0.5f)
        assertEquals(ColorPick.hsv(0xFF7B3FE4.toInt())[0], hues.accentHue, 0.5f)
    }

    @Test
    fun aWallpaperWithOneHueGetsANeighbouringAccent() {
        val hues = assertNotNull(
            ColorPick.wallpaperHues(listOf(0xFF1E4FD8.toInt(), 0xFF2A5BE0.toInt())),
        )
        assertEquals((hues.mainHue + 48f) % 360f, hues.accentHue, 0.01f)
    }

    @Test
    fun hueDistanceWrapsAroundTheWheel() {
        assertEquals(20f, ColorPick.hueDistance(350f, 10f), 0.001f)
        assertEquals(180f, ColorPick.hueDistance(0f, 180f), 0.001f)
    }

    @Test
    fun appFeedbackColourIsStoredLikeTheOthers() {
        assertEquals(FeedbackColor.APP, FeedbackColor.fromPreference("app", FeedbackColor.CYAN))
    }

    private fun assertHsv(argb: Int, hue: Float, saturation: Float, value: Float) {
        val (h, s, v) = ColorPick.hsv(argb)
        assertEquals(hue, h, 0.01f)
        assertEquals(saturation, s, 0.01f)
        assertEquals(value, v, 0.01f)
    }

    private fun <T> assertNotNull(value: T?): T {
        assertNotNull(null, value)
        return value!!
    }
}
