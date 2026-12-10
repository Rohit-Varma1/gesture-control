package com.rohitvarma.gesturecontrol

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp

/**
 * Quick Apps' own icons, drawn rather than taken from the stock set: soft rounded shapes with a
 * light-to-deep fill of one tint, so they sit in the dark glass like small objects instead of
 * flat outlines. Everything is laid out on a 24-unit square, like Material icons.
 */
internal enum class QuickGlyph {
    ADD_APPS,
    SHORTCUT,
    NEW_FOLDER,
    FOLDER,
    DONE,
    BACK,
    PREVIOUS,
    NEXT,
    MUSIC,
    RECENT,
    CLOSE,
    // The Widgets panel's edit bar.
    ADD_WIDGET,
    ADD_PAGE,
    RESIZE,
    REMOVE_PAGE,
    // The look strip (Quick Apps' edit bar): three overlapping discs, like swatches.
    LOOK,
}

/** [contrast] is what is cut into a filled glyph (the check, the plus, the bolt). */
@Composable
internal fun QuickGlyphIcon(
    glyph: QuickGlyph,
    tint: Color,
    modifier: Modifier = Modifier,
    contrast: Color = GlyphInk,
) {
    Canvas(modifier) { drawGlyph(glyph, tint, contrast) }
}

/** Play and pause as one shape that folds between them; [pause] runs 0 (play) to 1 (pause). */
@Composable
internal fun PlayPauseGlyph(pause: Float, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        onGlyphGrid {
            val t = pause.coerceIn(0f, 1f)
            // Each half of the play triangle unfolds into one pause bar.
            val left = listOf(
                Offset(8f, 5.5f) to Offset(6.6f, 5.6f),
                Offset(13.4f, 8.7f) to Offset(10.4f, 5.6f),
                Offset(13.4f, 15.3f) to Offset(10.4f, 18.4f),
                Offset(8f, 18.5f) to Offset(6.6f, 18.4f),
            )
            val right = listOf(
                Offset(13.4f, 8.7f) to Offset(13.6f, 5.6f),
                Offset(19f, 12f) to Offset(17.4f, 5.6f),
                Offset(19f, 12f) to Offset(17.4f, 18.4f),
                Offset(13.4f, 15.3f) to Offset(13.6f, 18.4f),
            )
            // Nudged right as play, so the triangle looks centred.
            val shift = 0.6f * (1f - t)
            listOf(left, right).forEach { corners ->
                val path = Path()
                corners.forEachIndexed { index, (play, bar) ->
                    val point = androidx.compose.ui.geometry.lerp(play, bar, t) + Offset(shift, 0f)
                    if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                }
                path.close()
                softFill(path, tint)
            }
        }
    }
}

/** The red remove badge on a tile in edit mode: a raised disc with a white bar. */
@Composable
internal fun RemoveBadgeGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        onGlyphGrid {
            drawCircle(GlyphInk.copy(alpha = 0.85f), radius = 11.6f, center = Offset(12f, 12f))
            drawCircle(
                Brush.linearGradient(
                    listOf(lerp(color, Color.White, 0.22f), lerp(color, Color.Black, 0.18f)),
                    start = Offset(6f, 4f),
                    end = Offset(18f, 20f),
                ),
                radius = 9.6f,
                center = Offset(12f, 12f),
            )
            // A sheen across the top makes it read as a raised button.
            drawArc(
                Color.White.copy(alpha = 0.28f),
                startAngle = 200f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(4.6f, 4.6f),
                size = Size(14.8f, 14.8f),
                style = Stroke(width = 1.2f, cap = StrokeCap.Round),
            )
            drawLine(Color.White, Offset(7.6f, 12f), Offset(16.4f, 12f), strokeWidth = 2.6f, cap = StrokeCap.Round)
        }
    }
}

/** The small badge that marks a shortcut tile: a raised tinted disc with a bolt cut in. */
@Composable
internal fun ShortcutBadgeGlyph(color: Color, ink: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        onGlyphGrid {
            drawCircle(GlyphInk.copy(alpha = 0.8f), radius = 11.8f, center = Offset(12f, 12f))
            drawCircle(gradient(color), radius = 9.8f, center = Offset(12f, 12f))
            drawPath(boltPath(12f, 12f, 1f), ink)
        }
    }
}

internal fun DrawScope.drawGlyph(glyph: QuickGlyph, tint: Color, contrast: Color) = onGlyphGrid {
    when (glyph) {
        QuickGlyph.ADD_APPS -> {
            listOf(Offset(3f, 3f), Offset(13f, 3f), Offset(3f, 13f)).forEach { corner ->
                drawRoundRect(gradient(tint), corner, Size(8f, 8f), CornerRadius(2.6f))
            }
            plus(Offset(17f, 17f), arm = 3.9f, color = tint, width = 2.3f)
        }

        QuickGlyph.SHORTCUT -> {
            drawRoundRect(gradient(tint), Offset(2.5f, 2.5f), Size(15f, 15f), CornerRadius(4.4f))
            // A highlight along the tile's top edge, like the app icons around it.
            drawRoundRect(
                Color.White.copy(alpha = 0.22f),
                Offset(4.5f, 4f),
                Size(11f, 2.2f),
                CornerRadius(1.1f),
            )
            drawCircle(contrast, radius = 6.4f, center = Offset(17.5f, 17.5f))
            drawCircle(gradient(lerp(tint, Color.White, 0.18f)), radius = 5.1f, center = Offset(17.5f, 17.5f))
            drawPath(boltPath(17.5f, 17.5f, 0.52f), contrast)
        }

        QuickGlyph.NEW_FOLDER, QuickGlyph.FOLDER -> {
            drawPath(folderBackPath(), gradient(lerp(tint, Color.Black, 0.25f)))
            // The front flap is lighter, so the folder has an inside.
            drawRoundRect(gradient(tint), Offset(2.5f, 8.8f), Size(19f, 10.7f), CornerRadius(2.4f))
            if (glyph == QuickGlyph.NEW_FOLDER) plus(Offset(12f, 14.2f), arm = 3f, color = contrast, width = 2.1f)
        }

        QuickGlyph.DONE -> {
            drawCircle(gradient(tint), radius = 9.8f, center = Offset(12f, 12f))
            val check = Path().apply {
                moveTo(7.5f, 12.3f)
                lineTo(10.6f, 15.3f)
                lineTo(16.6f, 9f)
            }
            drawPath(check, contrast, style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        QuickGlyph.BACK -> {
            val arrow = Path().apply {
                moveTo(11f, 5.8f)
                lineTo(4.8f, 12f)
                lineTo(11f, 18.2f)
                moveTo(5.4f, 12f)
                lineTo(19.2f, 12f)
            }
            drawPath(arrow, tint, style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        QuickGlyph.PREVIOUS, QuickGlyph.NEXT -> {
            val flip = glyph == QuickGlyph.NEXT
            fun x(value: Float) = if (flip) 24f - value else value
            drawLine(tint, Offset(x(6.2f), 6.4f), Offset(x(6.2f), 17.6f), strokeWidth = 2.5f, cap = StrokeCap.Round)
            val triangle = Path().apply {
                moveTo(x(18.4f), 6.6f)
                lineTo(x(9.6f), 12f)
                lineTo(x(18.4f), 17.4f)
                close()
            }
            softFill(triangle, tint)
        }

        QuickGlyph.MUSIC -> {
            drawCircle(gradient(tint), radius = 3.4f, center = Offset(11.6f, 16.6f))
            val stem = Path().apply {
                moveTo(14.8f, 16.4f)
                lineTo(14.8f, 4.8f)
                cubicTo(17.4f, 5.6f, 19.2f, 7.2f, 19f, 9.8f)
            }
            drawPath(stem, tint, style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        QuickGlyph.RECENT -> {
            // A clock face whose rim turns back on itself.
            drawArc(
                tint,
                startAngle = 165f,
                sweepAngle = 300f,
                useCenter = false,
                topLeft = Offset(3.5f, 3.5f),
                size = Size(17f, 17f),
                style = Stroke(width = 2.4f, cap = StrokeCap.Round),
            )
            val head = Path().apply {
                moveTo(1.6f, 10.2f)
                lineTo(4.2f, 14f)
                lineTo(7.4f, 10.8f)
                close()
            }
            softFill(head, tint)
            val hands = Path().apply {
                moveTo(12f, 7.6f)
                lineTo(12f, 12.4f)
                lineTo(15.2f, 14.4f)
            }
            drawPath(hands, tint, style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        QuickGlyph.CLOSE -> {
            drawLine(tint, Offset(7f, 7f), Offset(17f, 17f), strokeWidth = 2.4f, cap = StrokeCap.Round)
            drawLine(tint, Offset(17f, 7f), Offset(7f, 17f), strokeWidth = 2.4f, cap = StrokeCap.Round)
        }

        QuickGlyph.ADD_WIDGET -> {
            // A wide widget over a small one, and a plus where a third would go.
            drawRoundRect(gradient(tint), Offset(3f, 3f), Size(18f, 8f), CornerRadius(2.6f))
            drawRoundRect(gradient(tint), Offset(3f, 13f), Size(8f, 8f), CornerRadius(2.6f))
            plus(Offset(17f, 17f), arm = 3.9f, color = tint, width = 2.3f)
        }

        QuickGlyph.ADD_PAGE, QuickGlyph.REMOVE_PAGE -> {
            // A page in front of another, with a plus (or a minus) cut into a disc at its corner.
            drawRoundRect(gradient(lerp(tint, Color.Black, 0.28f)), Offset(8f, 2.5f), Size(12.5f, 15f), CornerRadius(2.4f))
            drawRoundRect(gradient(tint), Offset(3.5f, 6.5f), Size(12.5f, 15f), CornerRadius(2.4f))
            drawCircle(contrast, radius = 6.4f, center = Offset(17.5f, 17.5f))
            drawCircle(gradient(lerp(tint, Color.White, 0.18f)), radius = 5.1f, center = Offset(17.5f, 17.5f))
            if (glyph == QuickGlyph.ADD_PAGE) {
                plus(Offset(17.5f, 17.5f), arm = 2.6f, color = contrast, width = 1.9f)
            } else {
                drawLine(contrast, Offset(14.9f, 17.5f), Offset(20.1f, 17.5f), strokeWidth = 1.9f, cap = StrokeCap.Round)
            }
        }

        QuickGlyph.LOOK -> {
            drawCircle(gradient(lerp(tint, Color.Black, 0.3f)), radius = 5.6f, center = Offset(8f, 9f))
            drawCircle(gradient(lerp(tint, Color.White, 0.12f)), radius = 5.6f, center = Offset(16f, 9f))
            drawCircle(gradient(tint), radius = 5.6f, center = Offset(12f, 16f))
            drawCircle(contrast.copy(alpha = 0.5f), radius = 1.6f, center = Offset(12f, 16f))
        }

        QuickGlyph.RESIZE -> {
            // A card outline with arrows pulling its corners apart.
            drawRoundRect(tint, Offset(3f, 5f), Size(18f, 14f), CornerRadius(3f), style = Stroke(width = 2f))
            drawLine(tint, Offset(8f, 15f), Offset(16f, 9f), strokeWidth = 2f, cap = StrokeCap.Round)
            val heads = Path().apply {
                moveTo(16.6f, 8.6f)
                lineTo(12.6f, 8.9f)
                lineTo(15.7f, 12.3f)
                close()
                moveTo(7.4f, 15.4f)
                lineTo(11.4f, 15.1f)
                lineTo(8.3f, 11.7f)
                close()
            }
            softFill(heads, tint)
        }
    }
}

/** Draws [block] on a 24-unit square centred in the canvas. */
private inline fun DrawScope.onGlyphGrid(crossinline block: DrawScope.() -> Unit) {
    val unit = size.minDimension / GLYPH_GRID
    translate((size.width - GLYPH_GRID * unit) / 2f, (size.height - GLYPH_GRID * unit) / 2f) {
        scale(unit, pivot = Offset.Zero) { block() }
    }
}

/** Light at the top left, deep at the bottom right: the fill every solid glyph shares. */
private fun gradient(tint: Color): Brush = Brush.linearGradient(
    listOf(lerp(tint, Color.White, 0.28f), tint, lerp(tint, Color.Black, 0.22f)),
    start = Offset(3f, 2f),
    end = Offset(21f, 22f),
)

/** Fills [path] with rounded corners: a fill plus a thin round-joined stroke of the same paint. */
private fun DrawScope.softFill(path: Path, tint: Color) {
    val brush = gradient(tint)
    drawPath(path, brush, style = Fill)
    drawPath(path, brush, style = Stroke(width = 1.8f, join = StrokeJoin.Round))
}

private fun DrawScope.plus(center: Offset, arm: Float, color: Color, width: Float) {
    drawLine(color, center - Offset(arm, 0f), center + Offset(arm, 0f), strokeWidth = width, cap = StrokeCap.Round)
    drawLine(color, center - Offset(0f, arm), center + Offset(0f, arm), strokeWidth = width, cap = StrokeCap.Round)
}

/** A lightning bolt about 12 units tall, centred on ([cx], [cy]), scaled by [scale]. */
private fun boltPath(cx: Float, cy: Float, scale: Float): Path {
    val points = listOf(
        1.4f to -6.4f,
        -3.6f to 0.9f,
        -0.3f to 0.9f,
        -1.4f to 6.4f,
        3.6f to -0.9f,
        0.3f to -0.9f,
    )
    return Path().apply {
        points.forEachIndexed { index, (x, y) ->
            val px = cx + x * scale
            val py = cy + y * scale
            if (index == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
}

/** The folder's back with its tab. */
private fun folderBackPath(): Path = Path().apply {
    moveTo(2.5f, 7.4f)
    quadraticTo(2.5f, 4.8f, 5f, 4.8f)
    lineTo(9.1f, 4.8f)
    quadraticTo(10.2f, 4.8f, 10.9f, 5.6f)
    lineTo(12.1f, 7f)
    lineTo(19f, 7f)
    quadraticTo(21.5f, 7f, 21.5f, 9.5f)
    lineTo(21.5f, 17f)
    quadraticTo(21.5f, 19.5f, 19f, 19.5f)
    lineTo(5f, 19.5f)
    quadraticTo(2.5f, 19.5f, 2.5f, 17f)
    close()
}

private const val GLYPH_GRID = 24f

/** The deep near-black used for cut-ins and badge rims. */
internal val GlyphInk = Color(0xFF15161B)
