package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Joining two pictures of a scrolled page ([Match]), with and without something floating over it. */
class WindowScrollMatchTest {
    private val height = 1000
    private val cells = 90
    private val headerEnd = 100
    private val footerTop = 900

    /** A page of lines of "text" on white: every row its own pattern. */
    private fun page(row: Int, cell: Int): Float {
        if (row / 12 % 3 == 2) return 255f
        val seed = (row * 31 + cell * 17) * 2654435761L.toInt()
        return if ((seed ushr 13) % 3 == 0) 30f + (seed ushr 5) % 97 else 255f
    }

    /** The screen with the page scrolled by [offset]; [button] rows hold a floating button in cells 70 to 82. */
    private fun screen(offset: Int, button: IntRange? = null): RowPrint {
        val print = RowPrint(height, cells)
        for (y in 0 until height) {
            var low = 255f
            var high = 0f
            for (c in 0 until cells) {
                val value = when {
                    y < headerEnd -> if (c % 7 == 0) 20f else 90f
                    y >= footerTop -> if (c % 5 == 0) 200f else 240f
                    button != null && y in button && c in 70..82 -> 120f
                    else -> page(y - headerEnd + offset, c)
                }
                print.grey[y * cells + c] = value
                if (value < low) low = value
                if (value > high) high = value
            }
            print.detailed[y] = high - low > 20f
        }
        return print
    }

    @Test
    fun findsTheShiftOfAPlainPage() {
        val match = Match.find(screen(0), screen(620), height)
        assertNotNull(match)
        assertEquals(620, match!!.shift)
        assertEquals(headerEnd, match.fixedTop)
        assertEquals(height - footerTop, match.fixedBottom)
        assertEquals(0, match.staleTail)
    }

    @Test
    fun aFloatingButtonInTheSharedRowsDoesNotHideTheShift() {
        // The pictures share rows 720 to 900 of the first one; the button sits inside them.
        val button = 760 until 840
        val match = Match.find(screen(0, button), screen(620, button), height)
        assertNotNull(match)
        assertEquals(620, match!!.shift)
        // Its rows, a margin above them and those under it come from the second picture, where the button is not.
        assertEquals(footerTop - 760 + 24, match.staleTail)
    }

    @Test
    fun aFloatingButtonAboveTheSharedRowsStaysInThePicture() {
        val button = 400 until 480
        val match = Match.find(screen(0, button), screen(620, button), height)
        assertNotNull(match)
        assertEquals(620, match!!.shift)
        assertEquals(0, match.staleTail)
    }

    @Test
    fun aPageThatDidNotMoveHasNoShift() {
        assertNull(Match.find(screen(300), screen(300), height))
    }
}
