package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.unit.dp

/**
 * Quick Controls' Screen timeout tile (2026-10-16). Android's Settings stop at 30 minutes, but
 * the setting itself (Settings.System screen_off_timeout) takes any value: on the Pixel and the
 * Oppo, 1 hour and Integer.MAX_VALUE ("never") were taken by the power service and kept. The
 * quick_control helper writes it as the shell. Whatever is set stays until Rohit changes it.
 *
 * A timeout past what Settings offers lights the tile and draws its value as the tile's icon
 * ("1h", "90′", "∞"), so it shows in every layout and look, named or not.
 */
internal object ScreenTimeout {
    const val MIN_MILLIS = 10_000
    const val NEVER = Int.MAX_VALUE
    /** The longest Android's own Settings offer; past it the tile lights up. */
    const val SETTINGS_MAX_MILLIS = 30 * 60_000

    private const val MINUTE = 60_000
    private const val HOUR = 60 * MINUTE

    val USUAL = listOf(30_000, MINUTE, 2 * MINUTE, 5 * MINUTE, 10 * MINUTE, 30 * MINUTE)
    val LONGER = listOf(HOUR, 90 * MINUTE, 2 * HOUR, 4 * HOUR, 8 * HOUR, NEVER)

    private const val DEFAULT_USUAL = 2 * MINUTE
    private const val DEFAULT_LONGER = HOUR
    private const val KEY_USUAL = "quick_control_timeout_usual_ms"
    private const val KEY_LONGER = "quick_control_timeout_longer_ms"

    fun isLong(millis: Int) = millis > SETTINGS_MAX_MILLIS

    /** Anything past a day is "never" to a person (Integer.MAX_VALUE is 24.8 days). */
    private fun isNever(millis: Int) = millis >= 24 * HOUR

    fun read(context: Context): Int =
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, DEFAULT_USUAL)

    /** Keeps [millis] as the usual or the longer value a tap goes back to. */
    fun remember(preferences: SharedPreferences, millis: Int) {
        if (millis < MIN_MILLIS) return
        val key = if (isLong(millis)) KEY_LONGER else KEY_USUAL
        if (preferences.getInt(key, -1) != millis) preferences.edit().putInt(key, millis).apply()
    }

    /** Where a tap on the tile goes from [current]: the other of the usual and the longer value. */
    fun swapTarget(preferences: SharedPreferences, current: Int): Int =
        if (isLong(current)) preferences.getInt(KEY_USUAL, DEFAULT_USUAL) else preferences.getInt(KEY_LONGER, DEFAULT_LONGER)

    fun label(millis: Int): String {
        val minutes = millis / MINUTE
        return when {
            isNever(millis) -> "Never"
            millis < MINUTE -> "${millis / 1000} sec"
            minutes % 60 != 0 || minutes < 60 -> "$minutes min"
            minutes == 60 -> "1 hour"
            else -> "${minutes / 60} hours"
        }
    }

    /**
     * What the lit tile writes in its icon: "1h", "90′", "∞". Minutes take the minute mark, not
     * "m": "90m" had to shrink to fit the icon and its three legs crowded the digits.
     */
    fun glyphText(millis: Int): String {
        val minutes = millis / MINUTE
        return when {
            isNever(millis) -> "∞"
            minutes % 60 == 0 -> "${minutes / 60}h"
            minutes < 120 -> "${minutes}′"
            else -> "${(minutes + 30) / 60}h"
        }
    }

    private val glyphs = HashMap<String, ImageVector>()

    fun glyph(millis: Int): ImageVector = glyphText(millis).let { text -> glyphs.getOrPut(text) { buildGlyph(text) } }

    /**
     * [text] in rounded strokes on a 24-unit icon, as wide as fits, tinted like any other icon
     * (and made heavier by a crafted look's Writing weight). Glyphs are drawn in a box 10 units
     * tall, each as wide as [GLYPH_WIDTH] says.
     */
    private fun buildGlyph(text: String): ImageVector {
        val width = text.sumOf { (GLYPH_WIDTH[it] ?: 6f).toDouble() }.toFloat() + GLYPH_GAP * (text.length - 1)
        val scale = minOf(GLYPH_BOX_WIDTH / (width + GLYPH_STROKE), GLYPH_BOX_HEIGHT / (10f + GLYPH_STROKE))
        val nodes = PathData {
            var x = 0f
            text.forEach { c ->
                glyph(c, x)
                x += (GLYPH_WIDTH[c] ?: 6f) + GLYPH_GAP
            }
        }
        return ImageVector.Builder(
            name = "timeout_$text",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addGroup(
            scaleX = scale,
            scaleY = scale,
            translationX = 12f - scale * width / 2f,
            translationY = 12f - scale * 5f,
        ).addPath(
            pathData = nodes,
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = GLYPH_STROKE,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).clearGroup().build()
    }

    private const val GLYPH_GAP = 1.4f
    private const val GLYPH_STROKE = 1.9f
    private const val GLYPH_BOX_WIDTH = 20f
    private const val GLYPH_BOX_HEIGHT = 13f
    private val GLYPH_WIDTH = mapOf('h' to 5.8f, '′' to 3.6f, '∞' to 13f)

    private fun PathBuilder.glyph(ch: Char, x: Float) {
        fun m(a: Float, b: Float) = moveTo(x + a, b)
        fun l(a: Float, b: Float) = lineTo(x + a, b)
        fun c(a: Float, b: Float, cc: Float, d: Float, e: Float, f: Float) = curveTo(x + a, b, x + cc, d, x + e, f)
        when (ch) {
            '0' -> { m(3f, 0f); c(6.4f, 0f, 6.4f, 10f, 3f, 10f); c(-0.4f, 10f, -0.4f, 0f, 3f, 0f) }
            '1' -> { m(1f, 2.4f); l(3.4f, 0f); l(3.4f, 10f) }
            '2' -> { m(0.5f, 2.8f); c(0.5f, -0.7f, 5.6f, -0.9f, 5.6f, 2.7f); c(5.6f, 5.2f, 2.4f, 7f, 0.4f, 10f); l(5.8f, 10f) }
            '3' -> {
                m(0.6f, 1.6f); c(2f, -0.6f, 5.6f, 0f, 5.5f, 2.6f); c(5.4f, 4.6f, 3.6f, 4.9f, 2.4f, 4.9f)
                c(4f, 4.9f, 5.8f, 5.6f, 5.8f, 7.4f); c(5.8f, 10.6f, 1.6f, 10.6f, 0.4f, 8.6f)
            }
            '4' -> { m(4.3f, 10f); l(4.3f, 0f); l(0.2f, 6.8f); l(6f, 6.8f) }
            '5' -> { m(5.5f, 0f); l(1f, 0f); l(0.6f, 4.6f); c(2.5f, 3.4f, 5.9f, 3.8f, 5.9f, 7f); c(5.9f, 10.6f, 1.4f, 10.6f, 0.4f, 8.6f) }
            '6' -> { m(5.2f, 0.8f); c(2.6f, -0.8f, 0.3f, 1.6f, 0.3f, 6f); c(0.3f, 11.3f, 5.8f, 11.2f, 5.8f, 6.9f); c(5.8f, 3.4f, 1.2f, 3.4f, 0.4f, 6.4f) }
            '7' -> { m(0.3f, 0f); l(5.8f, 0f); l(2.2f, 10f) }
            '8' -> {
                m(3f, 0.2f); c(6.1f, 0.2f, 6.1f, 5f, 3f, 5f); c(-0.1f, 5f, -0.1f, 0.2f, 3f, 0.2f)
                m(3f, 5f); c(6.6f, 5f, 6.6f, 10f, 3f, 10f); c(-0.6f, 10f, -0.6f, 5f, 3f, 5f)
            }
            '9' -> { m(5.6f, 3.3f); c(5.6f, -0.9f, 0.3f, -0.9f, 0.3f, 3.3f); c(0.3f, 6.8f, 5.6f, 6.8f, 5.6f, 3.3f); c(5.6f, 8.3f, 4f, 10f, 1f, 10f) }
            'h' -> { m(0.6f, 0f); l(0.6f, 10f); m(0.6f, 6.4f); c(0.6f, 3.4f, 5.2f, 3.2f, 5.2f, 6.4f); l(5.2f, 10f) }
            // Set off from the digit before it: drawn heavier by Writing weight, it touched the 0.
            '′' -> { m(3.2f, 0f); l(2f, 3.6f) }
            '∞' -> {
                m(6.5f, 5f); c(8.5f, 1.6f, 12.6f, 1.6f, 12.6f, 5f); c(12.6f, 8.4f, 8.5f, 8.4f, 6.5f, 5f)
                c(4.5f, 1.6f, 0.4f, 1.6f, 0.4f, 5f); c(0.4f, 8.4f, 4.5f, 8.4f, 6.5f, 5f)
            }
        }
    }
}
