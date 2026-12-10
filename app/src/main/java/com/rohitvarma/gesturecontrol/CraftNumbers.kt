package com.rohitvarma.gesturecontrol

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit

/**
 * How a crafted look writes its levels (2026-10-15, from the panel drafts): in the font, or in
 * white LED dots ([DOTS], Black glass). Split-flap's flipping numbers were built and removed the
 * same day ("didn't like").
 */
internal enum class CraftNumbers { PLAIN, DOTS }

// 5 by 7 dots per digit, as the draft's LED numbers.
private val DOT_FONT: Map<Char, Array<String>> = mapOf(
    '0' to arrayOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
    '1' to arrayOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
    '2' to arrayOf("01110", "10001", "00001", "00010", "00100", "01000", "11111"),
    '3' to arrayOf("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
    '4' to arrayOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
    '5' to arrayOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
    '6' to arrayOf("00110", "01000", "10000", "11110", "10001", "10001", "01110"),
    '7' to arrayOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
    '8' to arrayOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
    '9' to arrayOf("01110", "10001", "10001", "01111", "00001", "00010", "01100"),
)

private fun digits(value: Int): String = value.coerceIn(0, 100).toString().padStart(3, ' ')

/** How tall the number is drawn for a font of [fontPx]: the dots a little shorter. */
internal fun craftNumberHeight(numbers: CraftNumbers, fontPx: Float): Float = when (numbers) {
    CraftNumbers.DOTS -> fontPx * 0.78f
    CraftNumbers.PLAIN -> fontPx
}

/** How wide three places are at [height]. */
internal fun craftNumberWidth(numbers: CraftNumbers, height: Float): Float = when (numbers) {
    CraftNumbers.DOTS -> 17f * height / 7f
    CraftNumbers.PLAIN -> 0f
}

/** Draws [value] in LED dots of [color] with its top left at [topLeft], [height] tall. */
internal fun DrawScope.drawCraftNumber(value: Int, numbers: CraftNumbers, topLeft: Offset, height: Float, color: Color) {
    if (numbers != CraftNumbers.DOTS) return
    val pitch = height / 7f
    digits(value).forEachIndexed { place, ch ->
        val rows = DOT_FONT[ch]
        for (r in 0 until 7) for (c in 0 until 5) {
            val lit = rows != null && rows[r][c] == '1'
            val centre = Offset(topLeft.x + (place * 6 + c + 0.5f) * pitch, topLeft.y + (r + 0.5f) * pitch)
            if (lit) {
                drawCircle(color.copy(alpha = color.alpha * 0.28f), radius = pitch * 0.62f, center = centre)
                drawCircle(color, radius = pitch * 0.36f, center = centre)
            } else {
                drawCircle(color.copy(alpha = color.alpha * 0.08f), radius = pitch * 0.32f, center = centre)
            }
        }
    }
}

/**
 * A level written the look's way: [Text] in the font, or LED dots. [align] places it in
 * [modifier]'s box as the text would sit.
 */
@Composable
internal fun LevelNumber(
    value: Int,
    fontSize: TextUnit,
    color: Color,
    fontWeight: FontWeight,
    modifier: Modifier = Modifier,
    align: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    style: TextStyle = TextStyle.Default,
) {
    val numbers = if (LocalCraftSurface.current != null) LocalCraftInk.current.numbers else CraftNumbers.PLAIN
    if (numbers == CraftNumbers.PLAIN) {
        Text(
            value.toString(), modifier = modifier, textAlign = align, fontSize = fontSize, lineHeight = lineHeight,
            letterSpacing = letterSpacing, fontWeight = fontWeight, color = color, maxLines = 1, style = style,
        )
        return
    }
    val density = LocalDensity.current
    val fontPx = with(density) { fontSize.toPx() }
    val heightPx = craftNumberHeight(numbers, fontPx)
    val height = with(density) { heightPx.toDp() }
    val width = with(density) { craftNumberWidth(numbers, heightPx).toDp() }
    val placed = when (align) {
        TextAlign.End, TextAlign.Right -> Alignment.End
        TextAlign.Start, TextAlign.Left -> Alignment.Start
        else -> Alignment.CenterHorizontally
    }
    // The dots light in the slider's ink, except under a colour style: that ink is near black there,
    // for a coloured fill, and these numbers sit on the dark plate (Black glass read dark on dark).
    val lit = LocalCraftInk.current.slider.takeIf { it != COLOUR_STYLE_INK } ?: color
    Box(modifier.height(height), contentAlignment = Alignment.Center) {
        Canvas(Modifier.wrapContentWidth(placed, unbounded = true).size(width, height)) {
            drawCraftNumber(value, numbers, Offset.Zero, size.height, lit)
        }
    }
}
