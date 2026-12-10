package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidDeepNamesTest {
    private val dp = 1f / 272f

    private fun key(left: Float, top: Float, size: Float = 32f) = Rect(left * dp, top * dp, (left + size) * dp, (top + size) * dp)

    @Test
    fun onlyRoundControlsGetNameRowsAndEachRowIsOneBox() {
        val shapes = CraftShapes()
        var index = 0
        // Media row: four keys with no control and Play (Media): no names.
        for (i in 0 until 5) shapes.setButton(index++, key(10f + i * 48f, 80f), 16f * dp, 0f, tag = if (i == 2) QuickControlItem.MEDIA.ordinal else -1)
        // Two pills (wide): names inside them, not under.
        shapes.setButton(index++, Rect(10f * dp, 140f * dp, 120f * dp, 176f * dp), 18f * dp, 1f, tag = QuickControlItem.WIFI.ordinal)
        shapes.setButton(index++, Rect(130f * dp, 140f * dp, 240f * dp, 176f * dp), 18f * dp, 0f, tag = QuickControlItem.BLUETOOTH.ordinal)
        // A row of square keys with 9 dp corners (Segmented): names inside, none under.
        for (i in 0 until 5) shapes.setButton(index++, key(10f + i * 46f, 300f + 120f, 43f), 9f * dp, 0f, tag = QuickControlItem.FLASHLIGHT.ordinal)
        // Two rows of round keys.
        for (row in 0 until 2) for (i in 0 until 5) {
            shapes.setButton(index++, key(10f + i * 50f, 200f + row * 53f), 16f * dp, 0f, tag = QuickControlItem.DND.ordinal)
        }
        val out = FloatArray(LiquidDeepNames.ROWS * 4)
        LiquidDeepNames.fill(shapes, out)
        val rows = (0 until LiquidDeepNames.ROWS).count { out[it * 4 + 2] > 0f }
        assertEquals(2, rows)
        // First row: under the keys of the first row (bottom 232 dp), spanning all five keys.
        assertEquals((232f + 8.5f) * dp, out[1], 1e-5f)
        assertEquals((10f + 242f) / 2f * dp, out[0], 1e-5f)
        assertEquals((242f - 10f) / 2f * dp + 4f * dp, out[2], 1e-5f)
        assertTrue(out[5] > out[1])
    }
}
