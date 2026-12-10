package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetPanelLayoutTest {
    // The Pixel's Large page.
    private val pageWidth = 363f
    private val pageHeight = 575f

    private fun noneOverlap(frames: Collection<WidgetPanelFrame>) = frames.toList().let { list ->
        list.indices.all { i -> (i + 1 until list.size).none { j -> widgetPanelFramesOverlap(list[i], list[j]) } }
    }

    @Test
    fun framesRoundTripAndRejectNonsense() {
        val frame = WidgetPanelFrame(12f, 40f, 200f, 150f)
        assertEquals(frame, WidgetPanelFrame.decode(frame.encode()))
        assertNull(WidgetPanelFrame.decode("broken"))
        assertNull(WidgetPanelFrame.decode("0|0|0|10"))
    }

    @Test
    fun aFrameFitsInsideAPageAndKeepsItsSizeWhereItCan() {
        val big = WidgetPanelFrame(300f, 500f, 200f, 150f)
        val fitted = big.fitIn(pageWidth, pageHeight)
        assertEquals(200f, fitted.width)
        assertEquals(pageWidth - 200f, fitted.x)
        assertEquals(pageHeight - 150f, fitted.y)
        val huge = WidgetPanelFrame(0f, 0f, 900f, 900f).fitIn(pageWidth, pageHeight)
        assertEquals(pageWidth, huge.width)
        assertEquals(pageHeight, huge.height)
    }

    @Test
    fun newWidgetsTakeTheFirstFreeSpotWithoutOverlapping() {
        val existing = listOf(
            WidgetPanelFrame(0f, 0f, pageWidth, 150f),
            WidgetPanelFrame(0f, 156f, 200f, 200f),
        )
        val wide = preferredWidgetFrame(280f, 100f, pageWidth, pageHeight)
        assertEquals(pageWidth, wide.width)
        val placed = placeWidgetFrame(existing, wide, pageWidth, pageHeight)
        assertTrue(existing.none { widgetPanelFramesOverlap(it, placed) })
        assertTrue(placed.bottom <= pageHeight)
    }

    @Test
    fun widgetsInTheWaySlideAsideAndTheRestStay() {
        val others = mapOf(
            1 to WidgetPanelFrame(0f, 0f, pageWidth, 150f),
            2 to WidgetPanelFrame(0f, 160f, pageWidth, 150f),
            3 to WidgetPanelFrame(0f, 320f, 170f, 80f),
        )
        // Dragged over the middle widget only; there is room for it under the small one.
        val dragged = WidgetPanelFrame(0f, 165f, pageWidth, 140f)
        val arranged = slideWidgetsAside(dragged, others, pageWidth, pageHeight)
        assertNotNull(arranged)
        arranged!!
        assertEquals(others[1], arranged[1])
        assertTrue(noneOverlap(arranged.values + dragged))
        assertTrue(arranged.values.all { it.right <= pageWidth + 0.01f && it.bottom <= pageHeight + 0.01f })
        // Moved on, they return.
        val clear = WidgetPanelFrame(190f, 330f, 160f, 100f)
        assertEquals(others, slideWidgetsAside(clear, others, pageWidth, pageHeight))
    }

    @Test
    fun aFullPageRefusesRatherThanStacking() {
        val others = mapOf(
            1 to WidgetPanelFrame(0f, 0f, pageWidth, 280f),
            2 to WidgetPanelFrame(0f, 290f, pageWidth, 285f),
        )
        assertNull(slideWidgetsAside(WidgetPanelFrame(0f, 100f, pageWidth, 300f), others, pageWidth, pageHeight))
    }

    @Test
    fun aNarrowerPageKeepsHeightsAndOnlyFixesWidths() {
        val frames = mapOf(
            1 to WidgetPanelFrame(0f, 0f, pageWidth, 150f),
            2 to WidgetPanelFrame(0f, 156f, pageWidth, 200f),
            3 to WidgetPanelFrame(0f, 362f, pageWidth, 210f),
        )
        // Taller than Compact's page: shown unchanged, the page scrolls.
        assertEquals(frames, fitWidgetFramesToWidth(frames, pageWidth))
        // Narrower: each is narrowed, heights and order kept.
        val narrow = fitWidgetFramesToWidth(frames, 330f)
        assertTrue(narrow.values.all { it.right <= 330.01f })
        assertEquals(frames.values.map { it.height }, narrow.values.map { it.height })
        assertTrue(noneOverlap(narrow.values))
        // Side by side on a wide page, one goes below the other on a narrow one.
        val sideBySide = mapOf(
            1 to WidgetPanelFrame(0f, 0f, 180f, 100f),
            2 to WidgetPanelFrame(186f, 0f, 180f, 100f),
        )
        val stacked = fitWidgetFramesToWidth(sideBySide, 300f)
        assertTrue(noneOverlap(stacked.values))
        assertEquals(180f, stacked[2]!!.width)
        assertTrue(stacked[2]!!.y >= 100f)
    }

    @Test
    fun aFullPagePutsANewWidgetBelowEverything() {
        val existing = listOf(WidgetPanelFrame(0f, 0f, pageWidth, pageHeight))
        val placed = placeWidgetFrame(existing, WidgetPanelFrame(0f, 0f, 200f, 150f), pageWidth, pageHeight)
        assertEquals(pageHeight + WIDGET_GAP_DP, placed.y)
        assertEquals(200f, placed.width)
    }

    @Test
    fun edgesLineUpWithNeighboursWhenClose() {
        val others = listOf(WidgetPanelFrame(0f, 0f, 170f, 150f))
        // Dropped 4 dp too close to its neighbour: pulled back to the gap.
        val moved = snapWidgetFrame(WidgetPanelFrame(172f, 4f, 150f, 150f), WidgetDragEdges.MOVE, others, pageWidth, pageHeight)
        assertEquals(170f + WIDGET_GAP_DP, moved.x)
        assertEquals(0f, moved.y)
        // Far from everything: left where the finger put it.
        val free = WidgetPanelFrame(200f, 300f, 100f, 100f)
        assertEquals(free, snapWidgetFrame(free, WidgetDragEdges.MOVE, others, pageWidth, pageHeight))
        // Resizing the right edge to near the page's edge snaps it there.
        val resized = snapWidgetFrame(
            WidgetPanelFrame(0f, 200f, pageWidth - 6f, 100f),
            WidgetDragEdges(left = false, top = false, right = true, bottom = false),
            others,
            pageWidth,
            pageHeight,
        )
        assertEquals(pageWidth, resized.right)
    }

    @Test
    fun aWidgetMovesToAnotherPageOrANewOne() {
        val state = WidgetPanelState(
            pages = listOf(listOf(8, 9), listOf(15)),
            widgetFrames = mapOf(
                8 to WidgetPanelFrame(0f, 0f, 100f, 100f),
                9 to WidgetPanelFrame(0f, 110f, 100f, 100f),
                15 to WidgetPanelFrame(0f, 0f, 100f, 100f),
            ),
        )
        val spot = WidgetPanelFrame(0f, 110f, 100f, 100f)
        val moved = state.withWidgetMovedToPage(9, 1, spot)
        assertEquals(listOf(listOf(8), listOf(15, 9)), moved.pages)
        assertEquals(1, moved.currentPage)
        val newPage = state.withWidgetMovedToPage(9, 2, spot)
        assertEquals(listOf(listOf(8), listOf(15), listOf(9)), newPage.pages)
        assertFalse(state.withWidgetMovedToPage(9, 5, spot) != state)
    }
}
