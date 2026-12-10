package com.rohitvarma.gesturecontrol

import kotlin.math.max
import kotlin.math.min

/**
 * One key of the on-screen keyboard, in screen pixels ([right] and [bottom] exclusive), with
 * what the keyboard calls it ("0", "Delete", "Symbol keyboard").
 */
internal data class KeyBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val label: String? = null,
) {
    val width: Int get() = right - left

    /**
     * Whether pressing it can lay the keyboard out anew (?123, ABC, emoji, language), so its
     * keys are read again after it. A character, Delete, Shift, Space or Enter cannot.
     */
    val mayChangeLayout: Boolean
        get() = label == null || (label.length > 1 && label !in KEYS_THAT_KEEP_THE_LAYOUT)
}

private val KEYS_THAT_KEEP_THE_LAYOUT =
    setOf("Delete", "Shift", "Space", "Period", "Enter", "Search", "Send", "Done", "Go", "Next")

/** Where to press [key] for "Edge keys press at touch" ([edgeKeyPressPoint]). */
internal data class EdgeKeyTarget(val at: ScreenPoint, val key: KeyBounds)

/**
 * "Edge keys press at touch": where to press the key under a thumb that landed at [x], [y] on a
 * handle covering screen x [handleFrom] to [handleTo]. The key is the one under the thumb, or
 * the nearest in its row within [nearestWithin] (the keyboard gives the screen's last few pixels
 * to its edge keys). The point is the middle of the part of that key beside the handle, at the
 * thumb's height, so the keyboard gets the very key the thumb is on. Null when the touch is on
 * no key or the key has less than [minStrip] of itself beside the handle.
 */
internal fun edgeKeyPressPoint(
    x: Float,
    y: Float,
    keys: List<KeyBounds>,
    handleFrom: Float,
    handleTo: Float,
    minStrip: Float,
    nearestWithin: Float = minStrip * 8f,
): EdgeKeyTarget? {
    val row = keys.filter { y >= it.top && y < it.bottom && it.width > 0 }
    val key = row.firstOrNull { x >= it.left && x < it.right }
        ?: row.minByOrNull { horizontalGap(x, it) }?.takeIf { horizontalGap(x, it) <= nearestWithin }
        ?: return null
    // The key's parts left and right of the handle; a handle sits at one edge, so one is empty.
    val leftPart = key.left.toFloat() to min(key.right.toFloat(), handleFrom)
    val rightPart = max(key.left.toFloat(), handleTo) to key.right.toFloat()
    val (from, to) = if (leftPart.second - leftPart.first >= rightPart.second - rightPart.first) {
        leftPart
    } else {
        rightPart
    }
    if (to - from < minStrip) return null
    val pressY = y.coerceIn(key.top + 1f, key.bottom - 1f)
    return EdgeKeyTarget(ScreenPoint((from + to) / 2f, pressY), key)
}

private fun horizontalGap(x: Float, key: KeyBounds): Float = when {
    x < key.left -> key.left - x
    x >= key.right -> x - key.right + 1f
    else -> 0f
}
