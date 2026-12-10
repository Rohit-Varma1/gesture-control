package com.rohitvarma.gesturecontrol

/**
 * Where each small control sits in Quick Controls' grid: [columns] cells of [cellWidth] by
 * [cellHeight] spread evenly across [width] (the same gaps a Row with SpaceEvenly leaves), rows
 * [rowGap] apart. Every cell has a fixed place, so a dragged control can be followed and the others
 * slide to their new places while editing.
 */
internal data class QuickControlGridSlots(
    val columns: Int,
    val width: Float,
    val cellWidth: Float,
    val cellHeight: Float,
    val rowGap: Float,
    // The first and last cells touch the sides (a grid of tiles), with no gap outside them.
    val flush: Boolean = false,
) {
    private val columnGap: Float
        get() = ((width - columns * cellWidth) / (if (flush) (columns - 1).coerceAtLeast(1) else columns + 1)).coerceAtLeast(0f)

    fun rows(count: Int): Int = if (count <= 0) 0 else (count + columns - 1) / columns

    fun height(count: Int): Float {
        val rows = rows(count)
        return if (rows == 0) 0f else rows * cellHeight + (rows - 1) * rowGap
    }

    /** The top-left corner of cell [index]. */
    fun x(index: Int): Float = (if (flush) 0f else columnGap) + (index % columns) * (cellWidth + columnGap)

    fun y(index: Int): Float = (index / columns) * (cellHeight + rowGap)

    /**
     * The place for a control whose centre is at [centerX], [centerY] among [count] controls: the
     * nearest cell, where the empty cells after the last control count as the last place.
     */
    fun nearest(centerX: Float, centerY: Float, count: Int): Int {
        if (count <= 0) return 0
        var best = 0
        var bestDistance = Float.MAX_VALUE
        for (index in 0 until rows(count) * columns) {
            val dx = x(index) + cellWidth / 2f - centerX
            val dy = y(index) + cellHeight / 2f - centerY
            val distance = dx * dx + dy * dy
            if (distance < bestDistance) {
                bestDistance = distance
                best = index
            }
        }
        return best.coerceAtMost(count - 1)
    }
}

/**
 * How many to a row for [count] keys at most [columns] to a row: the same number of rows, but
 * evened out when the last row would hold only one or two keys under a wide row (16 switches five
 * to a row left 180° alone on Harmony's last row; it is now four rows of four). Never more rows.
 */
internal fun evenColumns(count: Int, columns: Int): Int {
    if (columns <= 1 || count <= columns) return columns
    val rows = (count + columns - 1) / columns
    val last = count - (rows - 1) * columns
    if (last * 2 > columns) return columns
    return (count + rows - 1) / rows
}

/**
 * The cell switch [index] sits in when [extraCount] keys that are not switches (Harmony's volume
 * keys) take the cells from [extrasStart] on.
 */
internal fun slotWithExtras(index: Int, extrasStart: Int, extraCount: Int): Int =
    if (index < extrasStart) index else index + extraCount

/**
 * Which of [switchCount] switches a dragged one becomes when dropped on cell [slot], the cells
 * [extrasStart] to [extrasStart] + [extraCount] being other keys: dropped on those, it goes just
 * before them.
 */
internal fun switchAtSlot(slot: Int, extrasStart: Int, extraCount: Int, switchCount: Int): Int =
    when {
        slot < extrasStart -> slot
        slot < extrasStart + extraCount -> extrasStart
        else -> slot - extraCount
    }.coerceIn(0, (switchCount - 1).coerceAtLeast(0))

/** [items] with the one at [from] moved to [to], everything else keeping its order. */
internal fun <T> List<T>.movedTo(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices || from == to) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

/**
 * The full small-control order after the visible ones were rearranged into [visibleOrder]: hidden
 * controls keep their own places, and the visible ones fill the visible places in their new order.
 */
internal fun reorderedSmallItems(
    fullOrder: List<QuickControlItem>,
    visibleOrder: List<QuickControlItem>,
): List<QuickControlItem> {
    val visible = visibleOrder.toSet()
    val queue = ArrayDeque(visibleOrder)
    return fullOrder.map { item -> if (item in visible) queue.removeFirstOrNull() ?: item else item }
}

/**
 * Segmented's bars (round 25, 2026-10-24): which of its three bars a switch joins, by what it does.
 * 0 is what connects you, 1 sound and screen, 2 tools. A switch added later finds its bar here,
 * and anything not named is a tool.
 */
internal fun segmentedBar(item: QuickControlItem): Int = when (item) {
    QuickControlItem.WIFI, QuickControlItem.BLUETOOTH, QuickControlItem.HOTSPOT, QuickControlItem.TAILSCALE,
    QuickControlItem.ADGUARD, QuickControlItem.VPN, QuickControlItem.CAST -> 0
    QuickControlItem.RINGER, QuickControlItem.DND, QuickControlItem.ROTATION, QuickControlItem.UPSIDE_DOWN,
    QuickControlItem.ADAPTIVE_BRIGHTNESS, QuickControlItem.SCREEN_TIMEOUT -> 1
    else -> 2
}

/** Segmented has three bars. */
internal const val SEGMENTED_BARS = 3

