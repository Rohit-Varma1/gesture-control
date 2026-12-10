package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetPageRingTest {
    private val start = WidgetPageRing.START

    @Test
    fun twoPagesAlternateBothWays() {
        val origin = WidgetPageRing.originFor(start, 0)
        // Swiping on (left) and back (right) from page 1: 1, 2, 1, 2... either way.
        assertEquals(listOf(0, 1, 0, 1, 0), (0..4).map { WidgetPageRing.realPage(start + it, origin, 2) })
        assertEquals(listOf(0, 1, 0, 1, 0), (0..4).map { WidgetPageRing.realPage(start - it, origin, 2) })
    }

    @Test
    fun threePagesGoRoundInOrder() {
        val origin = WidgetPageRing.originFor(start, 2)
        assertEquals(listOf(2, 0, 1, 2, 0), (0..4).map { WidgetPageRing.realPage(start + it, origin, 3) })
        assertEquals(listOf(2, 1, 0, 2, 1), (0..4).map { WidgetPageRing.realPage(start - it, origin, 3) })
    }

    @Test
    fun onePageIsAlwaysThatPage() {
        assertEquals(0, WidgetPageRing.realPage(start + 7, start, 1))
        assertEquals(0, WidgetPageRing.realPage(start - 3, start, 1))
    }

    @Test
    fun addingOrRemovingPagesKeepsThePageInView() {
        val origin = WidgetPageRing.originFor(start + 5, 1)
        // A page added: page 2 of 2 stays page 2 of 3.
        val added = WidgetPageRing.rebase(start + 5, origin, 2, 3)
        assertEquals(1, WidgetPageRing.realPage(start + 5, added, 3))
        // The last of three pages removed: the new last page is in view.
        val onLast = WidgetPageRing.originFor(start + 5, 2)
        val removed = WidgetPageRing.rebase(start + 5, onLast, 3, 2)
        assertEquals(1, WidgetPageRing.realPage(start + 5, removed, 2))
        // Down to one page.
        val single = WidgetPageRing.rebase(start + 5, removed, 2, 1)
        assertEquals(0, WidgetPageRing.realPage(start + 5, single, 1))
        // And back to two: still the first page, and both neighbours are the second.
        val two = WidgetPageRing.rebase(start + 5, single, 1, 2)
        assertEquals(0, WidgetPageRing.realPage(start + 5, two, 2))
        assertEquals(1, WidgetPageRing.realPage(start + 4, two, 2))
        assertEquals(1, WidgetPageRing.realPage(start + 6, two, 2))
    }

    @Test
    fun jumpsTakeTheShortWayRound() {
        val origin = WidgetPageRing.originFor(start, 0)
        // From the first of five pages to the last: one step back, not four on.
        assertEquals(start - 1, WidgetPageRing.nearestPosition(start, origin, 5, 4))
        assertEquals(start + 2, WidgetPageRing.nearestPosition(start, origin, 5, 2))
        assertEquals(start - 2, WidgetPageRing.nearestPosition(start, origin, 5, 3))
        // Half way round goes forward; with two pages the other page is always one step on.
        assertEquals(start + 2, WidgetPageRing.nearestPosition(start, origin, 4, 2))
        assertEquals(start + 1, WidgetPageRing.nearestPosition(start, origin, 2, 1))
        // Already there, or only one page: no move.
        assertEquals(start, WidgetPageRing.nearestPosition(start, origin, 3, 0))
        assertEquals(start, WidgetPageRing.nearestPosition(start, start, 1, 0))
    }

    /** The positions showing [real] near the pager, of which exactly one may hold its widgets. */
    private fun liveCopies(real: Int, pagerPage: Int, fraction: Float, count: Int, origin: Int): List<Int> =
        (pagerPage - 3..pagerPage + 3)
            .filter { WidgetPageRing.realPage(it, origin, count) == real }
            .filter { WidgetPageRing.owns(WidgetPageRing.distance(it, pagerPage, fraction), count) }

    @Test
    fun everyPageHasExactlyOneLiveCopyWhereverThePagerIs() {
        for (count in 1..5) {
            val origin = WidgetPageRing.originFor(start, 0)
            for (step in -40..40) {
                // Every turn position from half a page back to half a page on.
                val fraction = step / 80f
                for (real in 0 until count) {
                    assertEquals("count=$count real=$real f=$fraction", 1, liveCopies(real, start, fraction, count, origin).size)
                }
            }
        }
    }

    @Test
    fun withTwoPagesTheCopyComingIntoViewIsTheLiveOne() {
        // Turning on (finger moving left): the page on the right comes in and is live.
        assertTrue(WidgetPageRing.owns(WidgetPageRing.distance(start + 1, start, 0.1f), 2))
        assertFalse(WidgetPageRing.owns(WidgetPageRing.distance(start - 1, start, 0.1f), 2))
        // Turning back: the page on the left.
        assertTrue(WidgetPageRing.owns(WidgetPageRing.distance(start - 1, start, -0.1f), 2))
        assertFalse(WidgetPageRing.owns(WidgetPageRing.distance(start + 1, start, -0.1f), 2))
        // The page in view is always live.
        assertTrue(WidgetPageRing.owns(WidgetPageRing.distance(start, start, 0.49f), 2))
        assertTrue(WidgetPageRing.owns(WidgetPageRing.distance(start, start, -0.49f), 2))
    }

    @Test
    fun threePagesKeepBothNeighboursLive() {
        // Both pages beside the one in view are composed and hold their widgets (the weather
        // refresh can find a widget on either side).
        assertTrue(WidgetPageRing.owns(WidgetPageRing.distance(start + 1, start, 0f), 3))
        assertTrue(WidgetPageRing.owns(WidgetPageRing.distance(start - 1, start, 0f), 3))
    }

    @Test
    fun distanceKeepsTheFractionAtAMillion() {
        assertEquals(0.75f, WidgetPageRing.distance(start + 1, start, 0.25f), 1e-6f)
        assertEquals(-0.03125f, WidgetPageRing.distance(WidgetPageRing.PAGES - 1, WidgetPageRing.PAGES - 1, 0.03125f), 1e-6f)
    }
}
