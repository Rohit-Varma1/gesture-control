package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavPillTest {
    // The Pixel 11 Pro: 1080 x 2410 at 2.625 px per dp, navigation strip 95 px, its own pill at x 398..681, y 2358..2367.
    private val density = 2.625f
    private val stock = NavPillLook(
        enabled = true,
        widthDp = NavPillSettings.STOCK_WIDTH_DP,
        thicknessDp = NavPillSettings.STOCK_THICKNESS_DP,
    )

    @Test
    fun coveringStockRaisesOnlyUndersizedDimensions() {
        val small = stock.copy(widthDp = 16, thicknessDp = 2)
        val large = stock.copy(widthDp = 160, thicknessDp = 10)
        assertEquals(stock, small.coveringStock())
        assertEquals(large, large.coveringStock())
        assertEquals(stock.copy(widthDp = 160), small.copy(widthDp = 160).coveringStock())
    }

    private fun hiddenBy(
        enabled: Boolean = true,
        masterEnabled: Boolean = true,
        pixelGesturePill: Boolean = true,
        navigationBarShown: Boolean = true,
        screenOn: Boolean = true,
        smallScreen: Boolean = false,
        panelCovers: Boolean = false,
        goingToSleep: Boolean = false,
    ) = navPillHiddenBy(
        enabled, masterEnabled, pixelGesturePill, navigationBarShown, screenOn, smallScreen, panelCovers, goingToSleep,
    )

    @Test
    fun smallestPillCoversThePhonesOwnInPortrait() {
        val box = navPillBox(stock, 1080, 2410, density, navigationStripPx = 95)
        assertTrue("left ${box.left}", box.left <= 397f)
        assertTrue("right ${box.right}", box.right >= 683f)
        assertTrue("top ${box.top}", box.top <= 2357f)
        assertTrue("bottom ${box.bottom}", box.bottom >= 2369f)
    }

    @Test
    fun smallestPillCoversThePhonesOwnInLandscape() {
        // Measured: x 1063..1346, y 1028..1037 on the 2410 x 1080 screen.
        val box = navPillBox(stock, 2410, 1080, density, navigationStripPx = 95)
        assertTrue(box.left <= 1062f && box.right >= 1348f && box.top <= 1027f && box.bottom >= 1039f)
    }

    @Test
    fun withoutTheStripsHeightThePillStillCoversThePhonesOwn() {
        val box = navPillBox(stock, 1080, 2410, density, navigationStripPx = 0)
        assertTrue(box.top <= 2357f && box.bottom >= 2369f)
    }

    @Test
    fun pillGrowsAboutTheSameCentre() {
        val small = navPillBox(stock, 1080, 2410, density, 95)
        val big = navPillBox(stock.copy(widthDp = 260, thicknessDp = 14), 1080, 2410, density, 95)
        assertEquals((small.top + small.bottom) / 2f, (big.top + big.bottom) / 2f, 0.01f)
        assertEquals((small.left + small.right) / 2f, (big.left + big.right) / 2f, 0.01f)
        assertTrue(big.right - big.left > small.right - small.left && big.bottom - big.top > small.bottom - small.top)
    }

    @Test
    fun shownWhereverThePhoneShowsItsOwn() {
        assertNull(hiddenBy())
    }

    @Test
    fun hiddenWhereThereIsNoPillToCover() {
        assertEquals("off", hiddenBy(enabled = false))
        assertEquals("off", hiddenBy(masterEnabled = false))
        assertEquals("no Pixel gesture pill here", hiddenBy(pixelGesturePill = false))
        assertEquals("navigation bar hidden", hiddenBy(navigationBarShown = false))
        assertEquals(NAV_PILL_HIDDEN_SCREEN_OFF, hiddenBy(screenOn = false))
        // Locking: ours stays over the phone's pill through the screen-off animation and goes with the bars, at once.
        assertNull(hiddenBy(goingToSleep = true))
        assertEquals(NAV_PILL_HIDDEN_SCREEN_OFF, hiddenBy(goingToSleep = true, navigationBarShown = false))
        assertEquals(NAV_PILL_HIDDEN_WITH_BARS, hiddenBy(navigationBarShown = false))
        assertEquals("Small screen", hiddenBy(smallScreen = true))
        assertEquals(NAV_PILL_HIDDEN_BY_PANEL, hiddenBy(panelCovers = true))
    }

    @Test
    fun pillStaysSolidWhileThePhonesOwnFadesWithTheBarsThenGoes() {
        val leave = NavPillLeave.WITH_BARS
        assertEquals(1f, leave.alpha(0L), 0f)
        // The phone's own pill is still nearly solid half a second in and faint at one second.
        assertEquals(1f, leave.alpha(1000L), 0f)
        assertTrue(leave.alpha(1150L) in 0.01f..0.99f)
        assertEquals(0f, leave.alpha(1330L), 0f)
        assertEquals(0f, leave.alpha(60_000L), 0f)
    }

    @Test
    fun pillStaysSolidUntilAPanelsBackdropCoversThePhonesOwn() {
        val leave = NavPillLeave.UNDER_PANEL
        assertEquals(1f, leave.alpha(250L), 0f)
        assertTrue(leave.alpha(320L) in 0.4f..0.6f)
        assertEquals(0f, leave.alpha(360L), 0f)
    }

    @Test
    fun pillFadesWithThePhonesOwnUnderAScreensaver() {
        val leave = NavPillLeave.UNDER_SCREENSAVER
        assertEquals(1f, leave.alpha(30L), 0f)
        assertTrue(leave.alpha(60L) in 0.4f..0.6f)
        assertEquals(0f, leave.alpha(90L), 0f)
    }

    @Test
    fun colourIsOpaqueAtEveryDialValue() {
        for (hue in 0..360 step 30) for (colour in 0..100 step 25) for (brightness in 0..100 step 25) {
            val argb = NavPillLook(hue = hue, colour = colour, brightness = brightness).argb
            assertEquals(0xFF, argb ushr 24)
        }
        assertEquals(0xFFFFFFFF.toInt(), NavPillLook(colour = 0, brightness = 100).argb)
        assertEquals(0xFF000000.toInt(), NavPillLook(brightness = 0).argb)
    }
}
