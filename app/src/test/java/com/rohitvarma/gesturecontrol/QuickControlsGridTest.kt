package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickControlsGridTest {
    private val slots = QuickControlGridSlots(columns = 5, width = 620f, cellWidth = 100f, cellHeight = 100f, rowGap = 20f)

    @Test
    fun cellsSpreadEvenlyLikeTheOldRows() {
        // 620 wide, five 100 wide cells: six equal gaps of 20.
        assertEquals(20f, slots.x(0), 0.001f)
        assertEquals(140f, slots.x(1), 0.001f)
        assertEquals(500f, slots.x(4), 0.001f)
        assertEquals(0f, slots.y(4), 0.001f)
        assertEquals(120f, slots.y(5), 0.001f)
        assertEquals(2, slots.rows(10))
        assertEquals(220f, slots.height(10), 0.001f)
        assertEquals(0f, slots.height(0), 0.001f)
    }

    @Test
    fun aDraggedControlLandsInTheNearestCell() {
        assertEquals(0, slots.nearest(70f, 50f, 10))
        assertEquals(6, slots.nearest(190f, 170f, 10))
        // Past the last control, it goes last.
        assertEquals(6, slots.nearest(560f, 170f, 7))
    }

    @Test
    fun movingKeepsEveryOtherControlInOrder() {
        assertEquals(listOf("b", "c", "a", "d"), listOf("a", "b", "c", "d").movedTo(0, 2))
        assertEquals(listOf("d", "a", "b", "c"), listOf("a", "b", "c", "d").movedTo(3, 0))
        assertEquals(listOf("a", "b"), listOf("a", "b").movedTo(0, 5))
    }

    @Test
    fun keysThatAreNotSwitchesKeepTheirCellsAndSwitchesFlowRoundThem() {
        // Harmony: Ringer first, then the two volume keys, then the other switches.
        assertEquals(0, slotWithExtras(0, extrasStart = 1, extraCount = 2))
        assertEquals(3, slotWithExtras(1, extrasStart = 1, extraCount = 2))
        assertEquals(14, slotWithExtras(12, extrasStart = 1, extraCount = 2))
        assertEquals(0, switchAtSlot(0, extrasStart = 1, extraCount = 2, switchCount = 13))
        // Dropped on a volume key, a switch goes just before them.
        assertEquals(1, switchAtSlot(1, extrasStart = 1, extraCount = 2, switchCount = 13))
        assertEquals(1, switchAtSlot(2, extrasStart = 1, extraCount = 2, switchCount = 13))
        assertEquals(1, switchAtSlot(3, extrasStart = 1, extraCount = 2, switchCount = 13))
        // Past the last switch, it goes last.
        assertEquals(12, switchAtSlot(19, extrasStart = 1, extraCount = 2, switchCount = 13))
        // With none, cells are switches one for one.
        assertEquals(7, slotWithExtras(7, extrasStart = 0, extraCount = 0))
        assertEquals(7, switchAtSlot(7, extrasStart = 0, extraCount = 0, switchCount = 10))
    }

    @Test
    fun hiddenControlsKeepTheirPlacesWhenTheVisibleOnesMove() {
        val full = listOf(QuickControlItem.WIFI, QuickControlItem.CAST, QuickControlItem.BLUETOOTH, QuickControlItem.DND)
        // Cast is hidden; Bluetooth is dragged in front of Wi-Fi.
        val reordered = reorderedSmallItems(full, listOf(QuickControlItem.BLUETOOTH, QuickControlItem.WIFI, QuickControlItem.DND))
        assertEquals(
            listOf(QuickControlItem.BLUETOOTH, QuickControlItem.CAST, QuickControlItem.WIFI, QuickControlItem.DND),
            reordered,
        )
    }

    @Test
    fun segmentedPutsEverySwitchInTheBarForWhatItDoes() {
        // As drafted on his panel: connect, sound and screen, tools.
        assertEquals(
            listOf(QuickControlItem.WIFI, QuickControlItem.BLUETOOTH, QuickControlItem.HOTSPOT, QuickControlItem.TAILSCALE, QuickControlItem.ADGUARD),
            HIS_ORDER.filter { segmentedBar(it) == 0 },
        )
        assertEquals(
            listOf(QuickControlItem.RINGER, QuickControlItem.ROTATION, QuickControlItem.ADAPTIVE_BRIGHTNESS, QuickControlItem.DND, QuickControlItem.SCREEN_TIMEOUT),
            HIS_ORDER.filter { segmentedBar(it) == 1 },
        )
        assertEquals(
            listOf(QuickControlItem.FLASHLIGHT, QuickControlItem.BATTERY_SAVER, QuickControlItem.SCREEN_RECORD, QuickControlItem.POINTER, QuickControlItem.WATCH_DEBUG),
            HIS_ORDER.filter { segmentedBar(it) == 2 },
        )
        // Every switch has a bar, and the ones he doesn't use go where they belong.
        QuickControlItem.entries.forEach { assert(segmentedBar(it) in 0 until SEGMENTED_BARS) }
        assertEquals(0, segmentedBar(QuickControlItem.CAST))
        assertEquals(0, segmentedBar(QuickControlItem.VPN))
        assertEquals(2, segmentedBar(QuickControlItem.SCREENSHOT))
    }

    @Test
    fun aLoneKeyOnTheLastRowIsEvenedOutWithoutAddingARow() {
        // Harmony on his Pixel: 16 keys five to a row left 180° alone; four rows of four.
        assertEquals(4, evenColumns(16, 5))
        // Tall: 12 keys five to a row left two under five; three rows of four.
        assertEquals(4, evenColumns(12, 5))
        // Control centre: 13 keys three to a row left one; still five rows, three to a row at most.
        assertEquals(3, evenColumns(13, 3))
        // Compact's 12 six to a row is already even.
        assertEquals(6, evenColumns(12, 6))
        // A last row more than half full stays as it is.
        assertEquals(6, evenColumns(10, 6))
        assertEquals(5, evenColumns(13, 5))
        // Never more rows than before.
        for (count in 1..40) for (columns in 1..7) {
            val evened = evenColumns(count, columns)
            assertEquals((count + columns - 1) / columns, (count + evened - 1) / evened)
        }
        // One row, or nothing, is left alone.
        assertEquals(5, evenColumns(3, 5))
        assertEquals(5, evenColumns(0, 5))
    }

    private companion object {
        // His switches on the Pixel, in his order (2026-10-24).
        val HIS_ORDER = listOf(
            QuickControlItem.WIFI, QuickControlItem.BLUETOOTH, QuickControlItem.RINGER, QuickControlItem.HOTSPOT,
            QuickControlItem.ROTATION, QuickControlItem.ADAPTIVE_BRIGHTNESS, QuickControlItem.FLASHLIGHT, QuickControlItem.DND,
            QuickControlItem.BATTERY_SAVER, QuickControlItem.SCREEN_RECORD, QuickControlItem.TAILSCALE, QuickControlItem.ADGUARD,
            QuickControlItem.POINTER, QuickControlItem.WATCH_DEBUG, QuickControlItem.SCREEN_TIMEOUT,
        )
    }
}
