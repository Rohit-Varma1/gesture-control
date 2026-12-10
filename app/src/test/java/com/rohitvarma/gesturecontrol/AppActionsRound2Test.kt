package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppActionsRound2Test {

    @Test
    fun newLooksRoundTripAndHaveDedicatedDials() {
        val added = listOf(
            RecentAppActionsLook.GLASS_FOLIO,
            RecentAppActionsLook.FLOATING_JEWELS,
            RecentAppActionsLook.GLASS_CURL,
            RecentAppActionsLook.JADE_BOOKEND,
        )
        added.forEach { look ->
            assertEquals(look, RecentAppActionsLook.fromPreference(look.preferenceValue))
            assertTrue(look in TunableAppActionsLooks)
            val dedicated = AppActionsParam.entries.filter { it.look == look }
            assertEquals("Expected 2 dedicated dials for ${look.displayName}", 2, dedicated.size)
            dedicated.forEach { param ->
                assertEquals(0, param.min)
                assertTrue(param.default in param.min..param.max)
            }
        }
    }

    @Test
    fun folioLayoutStaysWithinPortraitAndNarrowBounds() {
        val pixel = computeFolioLayout(screenW = 1080f, screenH = 2410f, dp = 2.625f, actionCount = 4)
        assertTrue(pixel.spineX - pixel.spineGap - pixel.leftW >= 12f)
        assertTrue(pixel.spineX + pixel.spineGap + pixel.rightW <= 1068f)

        val quickApps6 = computeFolioLayout(screenW = 900f, screenH = 2100f, dp = 2.625f, actionCount = 6)
        assertTrue(quickApps6.spineX - quickApps6.spineGap - quickApps6.leftW >= 10f)
        assertTrue(quickApps6.spineX + quickApps6.spineGap + quickApps6.rightW <= 890f)
        assertTrue(quickApps6.leafH <= 2100f * 0.62f + 1f)
    }

    @Test
    fun floatingJewelsAdaptsBetweenRecentsAndQuickApps() {
        val recents = computeFloatingJewelsLayout(1080f, 2410f, 2.625f, actionCount = 4)
        assertEquals(4, recents.centers.size)
        recents.centers.forEach { c ->
            assertTrue(c.x - recents.jewelHW >= 12f)
            assertTrue(c.x + recents.jewelHW <= 1068f)
            assertTrue(c.y - recents.jewelHH > recents.headCy + recents.headHH)
        }
        // Right column staggers slightly lower than left column for organic floating silhouette
        assertTrue(recents.centers[1].y > recents.centers[0].y)

        val quickApps = computeFloatingJewelsLayout(1080f, 2410f, 2.625f, actionCount = 6)
        assertEquals(6, quickApps.centers.size)
        assertTrue(quickApps.centers.last().y + quickApps.jewelHH <= 2410f - 40f)
    }

    @Test
    fun glassCurlMidUnrollGatesHiddenRows() {
        val layout = computeGlassCurlLayout(1080f, 2410f, 2.625f, actionCount = 4)
        assertTrue(layout.sheetW <= 1080f - 36f * 2.625f + 1f)

        // At 35% curl, yFront is around 35% down the 4 rows -> row 0 is tappable, row 3 (Force stop) is NOT!
        val yFront35 = layout.sheetTop + layout.sheetH * 0.35f
        assertTrue(isGlassCurlRowTappable(0, layout.sheetTop, layout.rowH, yFront35, curlE = 0.35f))
        assertFalse(isGlassCurlRowTappable(2, layout.sheetTop, layout.rowH, yFront35, curlE = 0.35f))
        assertFalse(isGlassCurlRowTappable(3, layout.sheetTop, layout.rowH, yFront35, curlE = 0.35f))

        // At 100% curl, all 4 rows are tappable
        val yFront100 = layout.sheetTop + layout.sheetH + 2f
        for (i in 0 until 4) {
            assertTrue(isGlassCurlRowTappable(i, layout.sheetTop, layout.rowH, yFront100, curlE = 1f))
        }
    }

    @Test
    fun jadeBookendMirrorsOnRightColumnAndClampsEdges() {
        // Middle column (YT Music): extends right (+1) and shifts left enough so tabs fit onscreen
        val midCard = Rect(383f, 729f, 696f, 1044f)
        val mid = computeJadeBookendLayout(1080f, 2410f, 2.625f, midCard, actionCount = 4, hasThumbnail = true)
        assertEquals(1f, mid.dir, 0.001f)
        assertTrue(mid.targetCardCx - mid.cardHW >= 12f)
        val midTabsRight = mid.targetCardCx + mid.spineOffset + mid.tabWidths.max() + 10f * 2.625f
        assertTrue("Tabs must fit inside right edge: $midTabsRight", midTabsRight <= 1080f - 10f)

        // Right column (Google Play): automatically mirrors left (-1) and keeps card inside right margin
        val rightCard = Rect(730f, 1451f, 1043f, 1766f)
        val right = computeJadeBookendLayout(1080f, 2410f, 2.625f, rightCard, actionCount = 4, hasThumbnail = true)
        assertEquals(-1f, right.dir, 0.001f)
        assertTrue(right.targetCardCx + right.cardHW <= 1080f - 12f)
        val rightTabsLeft = right.targetCardCx - right.spineOffset - right.tabWidths.max() - 10f * 2.625f
        assertTrue("Mirrored tabs must fit inside left edge: $rightTabsLeft", rightTabsLeft >= 10f)

        // Bottom-row card clamps vertically so bottom tab stays onscreen
        val bottomCard = Rect(37f, 1812f, 350f, 2127f)
        val bot = computeJadeBookendLayout(1080f, 2410f, 2.625f, bottomCard, actionCount = 6, hasThumbnail = false)
        assertTrue(bot.spineCy + bot.spineH * 0.5f <= 2410f - 40f)
    }

    @Test
    fun folioHingeZeroOpensCompletelyFlat() {
        assertEquals(0f, folioRightLeafDegrees(hingeDepth = 0f, swingE = 0f, tiltX = 0f), 0.0001f)
        assertEquals(0f, folioRightLeafDegrees(hingeDepth = 0f, swingE = 0.5f, tiltX = 0.4f), 0.0001f)
        assertEquals(0f, folioRightLeafDegrees(hingeDepth = 0f, swingE = 1f, tiltX = -0.3f), 0.0001f)
        assertTrue(folioRightLeafDegrees(hingeDepth = 1f, swingE = 0f, tiltX = 0f) > 100f)
    }

    @Test
    fun allFourLooksFitInsideShortLandscapeWindowAboveNavigationInset() {
        val w = 2410f
        val h = 1080f // 411 dp tall landscape Pixel
        val dp = 2.625f
        val navReserve = 24f * dp

        val curl = computeGlassCurlLayout(w, h, dp, actionCount = 4)
        assertTrue("Curl top inside screen: ${curl.cardCy - curl.cardHH}", curl.cardCy - curl.cardHH >= 0f)
        assertTrue(
            "Curl bottom (${curl.sheetTop + curl.sheetH}) must stay above nav inset (${h - navReserve})",
            curl.sheetTop + curl.sheetH <= h - navReserve,
        )

        val folio = computeFolioLayout(w, h, dp, actionCount = 4)
        assertTrue(folio.spineY - folio.leafH * 0.5f >= 0f)
        assertTrue(folio.spineY + folio.leafH * 0.5f <= h - navReserve)

        val jewels = computeFloatingJewelsLayout(w, h, dp, actionCount = 4)
        assertTrue(jewels.headCy - jewels.headHH >= 0f)
        assertTrue(jewels.centers.maxOf { it.y + jewels.jewelHH } <= h - navReserve)

        val jade = computeJadeBookendLayout(w, h, dp, sourceCard = null, actionCount = 4, hasThumbnail = true)
        assertTrue(jade.spineCy - jade.spineH * 0.5f >= 0f)
        assertTrue(jade.spineCy + jade.spineH * 0.5f <= h - navReserve)
    }

    @Test
    fun jadeBookendSpineIsFlushWithTabsAndCardOnFourActions() {
        val dp = 2.625f
        for (count in listOf(2, 4, 6)) {
            val layout = computeJadeBookendLayout(
                screenW = 1080f,
                screenH = 2410f,
                dp = dp,
                sourceCard = Rect(383f, 729f, 696f, 1044f),
                actionCount = count,
                hasThumbnail = count <= 4,
            )
            val tabsSpanH = (count - 1) * layout.pitch + layout.tabH
            assertEquals("Spine must match exact tab stack height for $count actions", tabsSpanH, layout.spineH, 0.01f)
            assertEquals("Card must center cleanly with spine for $count actions", layout.spineCy, layout.targetCardCy, 0.01f)
            if (count == 4) {
                assertEquals("Card height must match spine & 4-tab height", layout.spineH, layout.cardHH * 2f, 0.01f)
            }
        }
    }
}
