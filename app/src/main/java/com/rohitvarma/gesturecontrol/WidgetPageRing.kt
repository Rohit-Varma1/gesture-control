package com.rohitvarma.gesturecontrol

/**
 * The Widgets panel's pages go round: past the last page comes the first again, and before the
 * first the last, both ways (Rohit, 2026-12-02: "make it circular").
 *
 * The pager runs over [PAGES] positions and each position shows real page
 * `floorMod(position - origin, pageCount)`. The origin moves whenever the number of pages
 * changes, so the page under the finger stays the same page.
 *
 * One widget can be on screen in only one place, and with two pages the page to the left and the
 * page to the right are the same page. So each real page is drawn live only at the position nearest
 * to where the pager is ([owns]); its other copies stay empty. They are out of sight whenever that
 * changes: it happens exactly as the pager passes the middle of a page.
 */
object WidgetPageRing {
    /** Positions the pager runs over: far more than any amount of swiping reaches. */
    const val PAGES = 1_000_000

    /** Where the pager starts. */
    const val START = PAGES / 2

    /** The real page shown at [position]. */
    fun realPage(position: Int, origin: Int, pageCount: Int): Int =
        if (pageCount <= 1) 0 else Math.floorMod(position - origin, pageCount)

    /** The origin that keeps [position] on [realPage]. */
    fun originFor(position: Int, realPage: Int): Int = position - realPage

    /**
     * The origin after the number of pages changed from [oldCount] to [newCount] with the pager at
     * [position]: the same page stays under it, or the last page if that one is gone.
     */
    fun rebase(position: Int, origin: Int, oldCount: Int, newCount: Int): Int {
        val shown = realPage(position, origin, oldCount).coerceAtMost((newCount - 1).coerceAtLeast(0))
        return originFor(position, shown)
    }

    /**
     * The position nearest to [from] that shows [target], so a jump takes the short way round.
     * A tie (half way round) goes forward.
     */
    fun nearestPosition(from: Int, origin: Int, pageCount: Int, target: Int): Int {
        if (pageCount <= 1) return from
        var steps = Math.floorMod(target - realPage(from, origin, pageCount), pageCount)
        if (steps * 2 > pageCount) steps -= pageCount
        return from + steps
    }

    /**
     * True if the copy of a page [distance] pages from where the pager is (its position minus the
     * pager's page plus how far it has turned; work it out with [distance]) is the live one. Of the
     * copies of any page exactly one owns it: the one within half the ring, counting a copy exactly
     * half way round ahead as nearer. With one page only the page in view does.
     */
    fun owns(distance: Float, pageCount: Int): Boolean {
        val half = if (pageCount <= 1) 0.5f else pageCount / 2f
        return distance > -half && distance <= half
    }

    /**
     * [position] minus where the pager is, worked out in whole pages first: positions run to a
     * million, too large for a Float to keep the fraction of a turn.
     */
    fun distance(position: Int, pagerPage: Int, pagerFraction: Float): Float =
        (position - pagerPage).toFloat() - pagerFraction
}
