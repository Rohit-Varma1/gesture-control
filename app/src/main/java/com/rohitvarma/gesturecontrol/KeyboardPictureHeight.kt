package com.rohitvarma.gesturecontrol

import kotlin.math.roundToInt

/**
 * Where Gboard's picture ends for a keyboard whose top is at [of]'s `top`: where its navigation buttons start. Learned
 * per keyboard top from the Back key at the screen's bottom edge (kept over restarts by the service). For a top not
 * learned yet it is worked out from the buttons' row, which is the same height whatever the keyboard's: the row the
 * learned tops show (their middle value), else 48 dp. Before 2026-11-09 an unlearned top took the full keyboard's 918 px
 * (Pixel), so a shorter keyboard (946 px, picture 820) was drawn for the wrong picture on every first opening after a
 * restart and then drawn again ("The keyboard's picture now ends at 820" in the journal).
 */
internal object KeyboardPictureHeight {
    fun of(top: Int, displayHeight: Int, learned: Map<Int, Int>, density: Float): Int {
        learned[top]?.let { return it }
        val rows = learned.map { (t, h) -> displayHeight - t - h }
            .filter { it >= 24 * density && it <= 96 * density }
            .sorted()
        val navRow = if (rows.isNotEmpty()) rows[rows.size / 2] else (48 * density).roundToInt()
        return (displayHeight - navRow - top).coerceAtLeast(1)
    }
}
