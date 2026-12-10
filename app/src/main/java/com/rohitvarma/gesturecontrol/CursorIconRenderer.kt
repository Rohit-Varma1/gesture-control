package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient

/**
 * Draws the refined cursor designs (Pointers, Minimal, Glow, Retro, Playful) for the overlay and
 * the settings picker, so the two can never drift apart. Coordinates are in units of the cursor
 * radius around the drawing center. Paints and paths are reused; call from one thread only.
 */
internal class CursorIconRenderer(private val density: Float) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    private val facet = Path()

    fun draws(style: CursorIconStyle): Boolean = style.category in REFINED_CATEGORIES

    fun draw(canvas: Canvas, style: CursorIconStyle, cx: Float, cy: Float, r: Float) {
        val accent = style.accentColor
        when (style) {
            CursorIconStyle.STANDARD -> {
                classicArrow(cx, cy, r)
                fillPath(canvas, WHITE, shadow = true)
                strokePath(canvas, INK, 1.1f)
            }

            CursorIconStyle.MIDNIGHT -> {
                classicArrow(cx, cy, r)
                fillPath(canvas, INK, shadow = true)
                strokePath(canvas, WHITE, 1.3f)
            }

            CursorIconStyle.GLASS -> {
                classicArrow(cx, cy, r)
                fillPath(canvas, withAlpha(WHITE, 0x5C), shadow = true)
                strokePath(canvas, withAlpha(WHITE, 0xE6), 1.2f)
            }

            CursorIconStyle.GRADIENT -> {
                classicArrow(cx, cy, r)
                fill.shader = LinearGradient(
                    cx - r * 0.6f, cy - r, cx + r * 0.6f, cy + r,
                    lighten(accent, 0.45f), accent, Shader.TileMode.CLAMP,
                )
                fillPath(canvas, WHITE, shadow = true)
                fill.shader = null
                strokePath(canvas, withAlpha(WHITE, 0xCC), 1f)
            }

            CursorIconStyle.FACET -> {
                // Two-tone faces read as a lit 3D dart instead of a flat sticker.
                val tipX = cx - r * 0.82f
                val tipY = cy - r * 0.82f
                val notchX = cx + r * 0.18f
                val notchY = cy + r * 0.18f
                path.reset()
                path.moveTo(tipX, tipY)
                path.lineTo(cx + r * 0.95f, cy + r * 0.02f)
                path.lineTo(notchX, notchY)
                path.lineTo(cx + r * 0.02f, cy + r * 0.95f)
                path.close()
                fillPath(canvas, darken(accent, 0.35f), shadow = true)
                facet.reset()
                facet.moveTo(tipX, tipY)
                facet.lineTo(cx + r * 0.95f, cy + r * 0.02f)
                facet.lineTo(notchX, notchY)
                facet.close()
                fill.color = lighten(accent, 0.25f)
                canvas.drawPath(facet, fill)
                strokePath(canvas, withAlpha(WHITE, 0x66), 0.8f)
            }

            CursorIconStyle.NAVIGATE -> {
                path.reset()
                path.moveTo(cx - r * 0.85f, cy - r * 0.85f)
                path.lineTo(cx + r * 0.9f, cy - r * 0.12f)
                path.lineTo(cx + r * 0.04f, cy + r * 0.04f)
                path.lineTo(cx - r * 0.12f, cy + r * 0.9f)
                path.close()
                fillPath(canvas, accent, shadow = true)
                strokePath(canvas, WHITE, 1.4f)
            }

            CursorIconStyle.HAIRLINE -> {
                classicArrow(cx, cy, r)
                stroke.setShadowLayer(2.5f * density, 0f, 0.8f * density, SHADOW)
                strokePath(canvas, accent, 1.6f)
                stroke.clearShadowLayer()
            }

            CursorIconStyle.STEALTH -> {
                path.reset()
                path.moveTo(cx - r * 0.5f, cy - r)
                path.lineTo(cx - r * 0.34f, cy + r * 0.66f)
                path.lineTo(cx - r * 0.02f, cy + r * 0.26f)
                path.lineTo(cx + r * 0.26f, cy + r * 0.9f)
                path.lineTo(cx + r * 0.46f, cy + r * 0.8f)
                path.lineTo(cx + r * 0.18f, cy + r * 0.18f)
                path.lineTo(cx + r * 0.66f, cy + r * 0.12f)
                path.close()
                fillPath(canvas, 0xFF101419.toInt(), shadow = true)
                strokePath(canvas, accent, 1.2f)
            }

            CursorIconStyle.HALO -> {
                // iPad-style pointer: a soft tinted disc that stays out of the way of content.
                fill.color = withAlpha(accent, 0x6E)
                fill.setShadowLayer(4f * density, 0f, 1f * density, 0x33000000)
                canvas.drawCircle(cx, cy, r * 0.72f, fill)
                fill.clearShadowLayer()
                stroke.color = withAlpha(WHITE, 0xB3)
                stroke.strokeWidth = 1f * density
                canvas.drawCircle(cx, cy, r * 0.72f, stroke)
            }

            CursorIconStyle.PULSE -> {
                stroke.strokeWidth = 1.4f * density
                stroke.color = withAlpha(accent, 0x45)
                canvas.drawCircle(cx, cy, r * 0.92f, stroke)
                stroke.color = withAlpha(accent, 0x99)
                canvas.drawCircle(cx, cy, r * 0.58f, stroke)
                fill.color = accent
                fill.setShadowLayer(3f * density, 0f, 0.8f * density, SHADOW)
                canvas.drawCircle(cx, cy, r * 0.24f, fill)
                fill.clearShadowLayer()
                stroke.color = WHITE
                stroke.strokeWidth = 1.3f * density
                canvas.drawCircle(cx, cy, r * 0.24f, stroke)
            }

            CursorIconStyle.RETICLE -> {
                stroke.color = WHITE
                stroke.strokeWidth = 1.4f * density
                stroke.setShadowLayer(2f * density, 0f, 0.6f * density, SHADOW)
                val inner = r * 0.3f
                canvas.drawLine(cx - r, cy, cx - inner, cy, stroke)
                canvas.drawLine(cx + inner, cy, cx + r, cy, stroke)
                canvas.drawLine(cx, cy - r, cx, cy - inner, stroke)
                canvas.drawLine(cx, cy + inner, cx, cy + r, stroke)
                stroke.clearShadowLayer()
                fill.color = accent
                canvas.drawCircle(cx, cy, r * 0.09f, fill)
            }

            CursorIconStyle.CARET -> {
                stroke.strokeWidth = 1.9f * density
                stroke.setShadowLayer(2f * density, 0f, 0.6f * density, SHADOW)
                chevron(cx, cy - r * 0.18f, r)
                stroke.color = accent
                canvas.drawPath(path, stroke)
                chevron(cx, cy + r * 0.2f, r * 0.8f)
                stroke.color = withAlpha(accent, 0x8C)
                canvas.drawPath(path, stroke)
                stroke.clearShadowLayer()
            }

            CursorIconStyle.NEON -> {
                classicArrow(cx, cy, r)
                glow(canvas, accent)
            }

            CursorIconStyle.NEON_RING -> {
                path.reset()
                path.addCircle(cx, cy, r * 0.7f, Path.Direction.CW)
                glow(canvas, accent)
                fill.color = WHITE
                fill.setShadowLayer(4f * density, 0f, 0f, accent)
                canvas.drawCircle(cx, cy, r * 0.12f, fill)
                fill.clearShadowLayer()
            }

            CursorIconStyle.COMET -> {
                // The bright head is the tap point; the tail trails down and to the right.
                val headX = cx - r * 0.45f
                val headY = cy - r * 0.45f
                val head = r * 0.3f
                path.reset()
                path.moveTo(headX - head * 0.7f, headY + head * 0.7f)
                path.lineTo(cx + r, cy + r)
                path.lineTo(headX + head * 0.7f, headY - head * 0.7f)
                path.close()
                fill.shader = LinearGradient(
                    headX, headY, cx + r, cy + r,
                    withAlpha(accent, 0xCC), withAlpha(accent, 0x00), Shader.TileMode.CLAMP,
                )
                canvas.drawPath(path, fill)
                fill.shader = null
                fill.color = WHITE
                fill.setShadowLayer(6f * density, 0f, 0f, accent)
                canvas.drawCircle(headX, headY, head, fill)
                fill.clearShadowLayer()
            }

            CursorIconStyle.AURORA -> {
                stroke.shader = SweepGradient(cx, cy, AURORA_COLORS, null)
                stroke.strokeWidth = 3.2f * density
                stroke.setShadowLayer(3f * density, 0f, 0.8f * density, SHADOW)
                canvas.drawCircle(cx, cy, r * 0.72f, stroke)
                stroke.clearShadowLayer()
                stroke.shader = null
                fill.color = WHITE
                canvas.drawCircle(cx, cy, r * 0.14f, fill)
            }

            CursorIconStyle.CHROME -> metalArrow(canvas, cx, cy, r, CHROME_STOPS, 0xFF2A3036.toInt())

            CursorIconStyle.GOLD -> metalArrow(canvas, cx, cy, r, GOLD_STOPS, 0xFF5A4000.toInt())

            CursorIconStyle.ROUNDED -> {
                classicArrow(cx, cy, r)
                val corners = CornerPathEffect(r * 0.14f)
                fill.pathEffect = corners
                stroke.pathEffect = corners
                fillPath(canvas, WHITE, shadow = true)
                strokePath(canvas, withAlpha(INK, 0x99), 0.8f)
                fill.pathEffect = null
                stroke.pathEffect = null
            }

            CursorIconStyle.PENCIL -> pencil(canvas, cx, cy, r, accent)

            CursorIconStyle.PINPOINT -> {
                fill.color = WHITE
                fill.setShadowLayer(3f * density, 0f, 1f * density, SHADOW)
                canvas.drawCircle(cx, cy, r * 0.2f, fill)
                fill.clearShadowLayer()
                stroke.color = withAlpha(INK, 0x80)
                stroke.strokeWidth = 0.8f * density
                canvas.drawCircle(cx, cy, r * 0.2f, stroke)
            }

            CursorIconStyle.SQUARE -> {
                val half = r * 0.66f
                stroke.color = WHITE
                stroke.strokeWidth = 1.4f * density
                stroke.setShadowLayer(2f * density, 0f, 0.6f * density, SHADOW)
                canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, r * 0.16f, r * 0.16f, stroke)
                stroke.clearShadowLayer()
                fill.color = accent
                canvas.drawCircle(cx, cy, r * 0.09f, fill)
            }

            CursorIconStyle.BRACKETS -> {
                path.reset()
                path.moveTo(cx - r * 0.42f, cy - r * 0.72f)
                path.lineTo(cx - r * 0.76f, cy - r * 0.72f)
                path.lineTo(cx - r * 0.76f, cy + r * 0.72f)
                path.lineTo(cx - r * 0.42f, cy + r * 0.72f)
                path.moveTo(cx + r * 0.42f, cy - r * 0.72f)
                path.lineTo(cx + r * 0.76f, cy - r * 0.72f)
                path.lineTo(cx + r * 0.76f, cy + r * 0.72f)
                path.lineTo(cx + r * 0.42f, cy + r * 0.72f)
                stroke.setShadowLayer(2f * density, 0f, 0.6f * density, SHADOW)
                strokePath(canvas, accent, 1.8f)
                stroke.clearShadowLayer()
                fill.color = WHITE
                canvas.drawCircle(cx, cy, r * 0.12f, fill)
            }

            CursorIconStyle.DASHED -> {
                stroke.pathEffect = DashPathEffect(floatArrayOf(3f * density, 2.4f * density), 0f)
                stroke.color = accent
                stroke.strokeWidth = 1.8f * density
                stroke.setShadowLayer(2f * density, 0f, 0.6f * density, SHADOW)
                canvas.drawCircle(cx, cy, r * 0.76f, stroke)
                stroke.clearShadowLayer()
                stroke.pathEffect = null
                fill.color = WHITE
                canvas.drawCircle(cx, cy, r * 0.12f, fill)
            }

            CursorIconStyle.CROSS -> {
                val inner = r * 0.26f * DIAGONAL
                val outer = r * 0.86f * DIAGONAL
                stroke.color = WHITE
                stroke.strokeWidth = 1.4f * density
                stroke.setShadowLayer(2f * density, 0f, 0.6f * density, SHADOW)
                for ((dx, dy) in DIAGONALS) {
                    canvas.drawLine(cx + dx * inner, cy + dy * inner, cx + dx * outer, cy + dy * outer, stroke)
                }
                stroke.clearShadowLayer()
                fill.color = accent
                canvas.drawCircle(cx, cy, r * 0.09f, fill)
            }

            CursorIconStyle.LASER -> {
                fill.color = withAlpha(accent, 0x2E)
                canvas.drawCircle(cx, cy, r * 0.62f, fill)
                fill.color = accent
                fill.setShadowLayer(8f * density, 0f, 0f, accent)
                canvas.drawCircle(cx, cy, r * 0.26f, fill)
                fill.clearShadowLayer()
                fill.color = withAlpha(WHITE, 0xE6)
                canvas.drawCircle(cx, cy, r * 0.1f, fill)
            }

            CursorIconStyle.PLASMA -> {
                fill.shader = RadialGradient(
                    cx, cy, r * 0.8f,
                    intArrayOf(WHITE, accent, withAlpha(accent, 0)), floatArrayOf(0f, 0.38f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(cx, cy, r * 0.8f, fill)
                fill.shader = null
            }

            CursorIconStyle.FIREFLY -> {
                fill.color = accent
                fill.setShadowLayer(9f * density, 0f, 0f, accent)
                canvas.drawCircle(cx, cy, r * 0.2f, fill)
                fill.clearShadowLayer()
                fill.color = withAlpha(lighten(accent, 0.5f), 0xCC)
                canvas.drawCircle(cx + r * 0.55f, cy - r * 0.42f, r * 0.07f, fill)
                canvas.drawCircle(cx - r * 0.5f, cy - r * 0.6f, r * 0.05f, fill)
                canvas.drawCircle(cx - r * 0.35f, cy + r * 0.58f, r * 0.06f, fill)
            }

            CursorIconStyle.NEON_PLUS -> {
                val arm = r * 0.8f
                path.reset()
                path.moveTo(cx - arm, cy)
                path.lineTo(cx + arm, cy)
                path.moveTo(cx, cy - arm)
                path.lineTo(cx, cy + arm)
                glow(canvas, accent)
            }

            CursorIconStyle.PIXEL -> pixels(canvas, cx, cy, r, PIXEL_ARROW, INK, WHITE)

            CursorIconStyle.PIXEL_INVERT -> pixels(canvas, cx, cy, r, PIXEL_ARROW, WHITE, INK)

            CursorIconStyle.PIXEL_CROSS -> pixels(canvas, cx, cy, r * 0.8f, PIXEL_PLUS, INK, accent)

            CursorIconStyle.HEART -> {
                path.reset()
                path.moveTo(cx, cy + r * 0.8f)
                path.cubicTo(cx - r * 1.05f, cy + r * 0.08f, cx - r * 0.9f, cy - r * 0.9f, cx, cy - r * 0.38f)
                path.cubicTo(cx + r * 0.9f, cy - r * 0.9f, cx + r * 1.05f, cy + r * 0.08f, cx, cy + r * 0.8f)
                path.close()
                gradientBadge(canvas, cx, cy, r, accent)
            }

            CursorIconStyle.STAR -> {
                path.reset()
                for (point in 0 until 10) {
                    val radius = if (point % 2 == 0) r * 0.95f else r * 0.42f
                    val angle = Math.toRadians(-90.0 + point * 36.0)
                    val x = cx + (radius * Math.cos(angle)).toFloat()
                    val y = cy + r * 0.06f + (radius * Math.sin(angle)).toFloat()
                    if (point == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                gradientBadge(canvas, cx, cy, r, accent)
            }

            CursorIconStyle.PAW -> {
                path.reset()
                path.addOval(cx - r * 0.46f, cy - r * 0.02f, cx + r * 0.46f, cy + r * 0.72f, Path.Direction.CW)
                for ((dx, dy) in PAW_TOES) path.addCircle(cx + dx * r, cy + dy * r, r * 0.2f, Path.Direction.CW)
                fillPath(canvas, accent, shadow = true)
                strokePath(canvas, withAlpha(WHITE, 0xB3), 0.9f)
            }

            CursorIconStyle.BOLT -> {
                path.reset()
                BOLT.forEachIndexed { index, point ->
                    val x = cx + point[0] * r
                    val y = cy + point[1] * r
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                gradientBadge(canvas, cx, cy, r, accent)
            }

            CursorIconStyle.LEAF -> {
                path.reset()
                path.moveTo(cx - r * 0.8f, cy + r * 0.8f)
                path.cubicTo(cx - r * 0.95f, cy - r * 0.35f, cx + r * 0.05f, cy - r * 0.95f, cx + r * 0.85f, cy - r * 0.85f)
                path.cubicTo(cx + r * 0.95f, cy - r * 0.05f, cx + r * 0.35f, cy + r * 0.85f, cx - r * 0.8f, cy + r * 0.8f)
                path.close()
                gradientBadge(canvas, cx, cy, r, accent)
                stroke.color = withAlpha(darken(accent, 0.45f), 0xCC)
                stroke.strokeWidth = 1.1f * density
                canvas.drawLine(cx - r * 0.7f, cy + r * 0.7f, cx + r * 0.55f, cy - r * 0.55f, stroke)
            }

            else -> Unit
        }
    }

    private fun metalArrow(canvas: Canvas, cx: Float, cy: Float, r: Float, stops: IntArray, edge: Int) {
        classicArrow(cx, cy, r)
        fill.shader = LinearGradient(
            cx - r * 0.61f, cy - r, cx + r * 0.6f, cy + r * 0.25f, stops, METAL_POSITIONS, Shader.TileMode.CLAMP,
        )
        fillPath(canvas, WHITE, shadow = true)
        fill.shader = null
        strokePath(canvas, edge, 0.9f)
    }

    /** A diagonal pencil whose graphite tip, not its body, is the tap point. */
    private fun pencil(canvas: Canvas, cx: Float, cy: Float, r: Float, body: Int) {
        val checkpoint = canvas.save()
        canvas.rotate(45f, cx, cy)
        val half = r * 0.2f
        fun band(left: Float, right: Float, color: Int) {
            fill.color = color
            canvas.drawRect(cx + left * r, cy - half, cx + right * r, cy + half, fill)
        }
        fill.setShadowLayer(3f * density, 0f, 1.2f * density, SHADOW)
        band(-0.72f, 0.96f, body)
        fill.clearShadowLayer()
        band(-0.72f, 0.96f, body)
        fill.color = darken(body, 0.18f)
        canvas.drawRect(cx - r * 0.72f, cy + half * 0.2f, cx + r * 0.8f, cy + half, fill)
        band(0.8f, 0.96f, 0xFFC0C6CC.toInt())
        fill.color = 0xFFFF8FA3.toInt()
        canvas.drawRoundRect(cx + r * 0.94f, cy - half, cx + r * 1.2f, cy + half, half * 0.6f, half * 0.6f, fill)
        path.reset()
        path.moveTo(cx - r * 0.72f, cy - half)
        path.lineTo(cx - r * 1.2f, cy)
        path.lineTo(cx - r * 0.72f, cy + half)
        path.close()
        fill.color = 0xFFF2C894.toInt()
        canvas.drawPath(path, fill)
        path.reset()
        path.moveTo(cx - r * 1.04f, cy - half * 0.33f)
        path.lineTo(cx - r * 1.2f, cy)
        path.lineTo(cx - r * 1.04f, cy + half * 0.33f)
        path.close()
        fill.color = 0xFF30343A.toInt()
        canvas.drawPath(path, fill)
        stroke.color = withAlpha(INK, 0x80)
        stroke.strokeWidth = 0.7f * density
        path.reset()
        path.moveTo(cx - r * 1.2f, cy)
        path.lineTo(cx - r * 0.72f, cy - half)
        path.lineTo(cx + r * 1.2f, cy - half)
        path.lineTo(cx + r * 1.2f, cy + half)
        path.lineTo(cx - r * 0.72f, cy + half)
        path.close()
        canvas.drawPath(path, stroke)
        canvas.restoreToCount(checkpoint)
    }

    /** Draws a character grid: 'X' in [edge], 'o' in [body], anything else transparent. */
    private fun pixels(canvas: Canvas, cx: Float, cy: Float, r: Float, rows: List<String>, edge: Int, body: Int) {
        val size = r * 2f / rows.size
        val left = cx - rows.maxOf { it.length } * size / 2f
        val top = cy - r
        fill.setShadowLayer(3f * density, 0f, 1f * density, SHADOW)
        rows.forEachIndexed { row, line ->
            line.forEachIndexed { column, cell ->
                val color = when (cell) {
                    'X' -> edge
                    'o' -> body
                    else -> return@forEachIndexed
                }
                fill.color = color
                val x = left + column * size
                val y = top + row * size
                // Slight overlap hides hairline seams between antialiased squares.
                canvas.drawRect(x, y, x + size + 0.5f, y + size + 0.5f, fill)
            }
        }
        fill.clearShadowLayer()
    }

    /** Fills the current path with a soft top-lit gradient and a thin light edge. */
    private fun gradientBadge(canvas: Canvas, cx: Float, cy: Float, r: Float, accent: Int) {
        fill.shader = LinearGradient(
            cx, cy - r, cx, cy + r, lighten(accent, 0.35f), darken(accent, 0.12f), Shader.TileMode.CLAMP,
        )
        fillPath(canvas, WHITE, shadow = true)
        fill.shader = null
        strokePath(canvas, withAlpha(WHITE, 0xB3), 0.9f)
    }

    /** Standard desktop arrow proportions with its tip at [CLASSIC_TIP_X], [CLASSIC_TIP_Y]. */
    private fun classicArrow(cx: Float, cy: Float, r: Float) {
        path.reset()
        CLASSIC_ARROW.forEachIndexed { index, point ->
            val x = cx + point[0] * r
            val y = cy + point[1] * r
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }

    private fun chevron(cx: Float, cy: Float, r: Float) {
        path.reset()
        path.moveTo(cx - r * 0.85f, cy + r * 0.38f)
        path.lineTo(cx, cy - r * 0.46f)
        path.lineTo(cx + r * 0.85f, cy + r * 0.38f)
    }

    private fun fillPath(canvas: Canvas, color: Int, shadow: Boolean) {
        fill.color = color
        if (shadow) fill.setShadowLayer(3.5f * density, 0f, 1.2f * density, SHADOW)
        canvas.drawPath(path, fill)
        fill.clearShadowLayer()
    }

    private fun strokePath(canvas: Canvas, color: Int, widthDp: Float) {
        stroke.color = color
        stroke.strokeWidth = widthDp * density
        canvas.drawPath(path, stroke)
    }

    /** A colored glow with a thin white-hot core, like a neon tube. */
    private fun glow(canvas: Canvas, accent: Int) {
        stroke.color = accent
        stroke.strokeWidth = 2.2f * density
        stroke.setShadowLayer(7f * density, 0f, 0f, accent)
        canvas.drawPath(path, stroke)
        stroke.clearShadowLayer()
        stroke.color = withAlpha(WHITE, 0xE6)
        stroke.strokeWidth = 0.8f * density
        canvas.drawPath(path, stroke)
    }

    companion object {
        private val REFINED_CATEGORIES = setOf(
            CursorIconCategory.POINTERS,
            CursorIconCategory.MINIMAL,
            CursorIconCategory.GLOW,
            CursorIconCategory.RETRO,
            CursorIconCategory.PLAYFUL,
        )
        private const val DIAGONAL = 0.7071f
        private val DIAGONALS = listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f)
        private val METAL_POSITIONS = floatArrayOf(0f, 0.3f, 0.55f, 0.75f, 1f)
        private val CHROME_STOPS = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFFC9D1D9.toInt(), 0xFF7D8790.toInt(), 0xFFE6EBF0.toInt(), 0xFF9AA3AD.toInt(),
        )
        private val GOLD_STOPS = intArrayOf(
            0xFFFFF3B0.toInt(), 0xFFF5C542.toInt(), 0xFFB8860B.toInt(), 0xFFFFE082.toInt(), 0xFFC9971A.toInt(),
        )
        private val PAW_TOES = listOf(-0.56f to -0.14f, -0.21f to -0.52f, 0.21f to -0.52f, 0.56f to -0.14f)
        private val BOLT = listOf(
            floatArrayOf(0.2f, -1f), floatArrayOf(-0.6f, 0.12f), floatArrayOf(-0.08f, 0.12f),
            floatArrayOf(-0.28f, 1f), floatArrayOf(0.6f, -0.2f), floatArrayOf(0.06f, -0.2f),
            floatArrayOf(0.38f, -1f),
        )

        // The classic 8-bit desktop arrow; its first pixel is the tip.
        private val PIXEL_ARROW = listOf(
            "X",
            "XX",
            "XoX",
            "XooX",
            "XoooX",
            "XooooX",
            "XoooooX",
            "XooooooX",
            "XoooooooX",
            "XooooooooX",
            "XoooooXXXXX",
            "XooXooX",
            "XoX XooX",
            "XX  XooX",
            "X    XooX",
            "     XooX",
            "      XX",
        )
        private val PIXEL_PLUS = listOf(
            "  XXX  ",
            "  XoX  ",
            "XXXoXXX",
            "XoooooX",
            "XXXoXXX",
            "  XoX  ",
            "  XXX  ",
        )
        // Tip of PIXEL_ARROW: the middle of its first pixel, in cursor radii from center.
        const val PIXEL_TIP_X = -11f / 17f + 1f / 17f
        const val PIXEL_TIP_Y = -1f + 1f / 17f
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val INK = 0xFF0B0D10.toInt()
        private const val SHADOW = 0x66000000
        private val AURORA_COLORS = intArrayOf(
            0xFF4DE4FF.toInt(), 0xFF9B7BFF.toInt(), 0xFFFF6FB5.toInt(),
            0xFFFFC857.toInt(), 0xFF4DE4FF.toInt(),
        )

        // A 12 x 18.5 unit desktop arrow scaled to the cursor's 2r height.
        private val CLASSIC_ARROW = listOf(
            floatArrayOf(0f, 0f), floatArrayOf(0f, 16f), floatArrayOf(4f, 12f),
            floatArrayOf(7f, 18.5f), floatArrayOf(9.3f, 17.5f), floatArrayOf(6.3f, 11.3f),
            floatArrayOf(11.3f, 11.3f),
        ).map { floatArrayOf(it[0] * 2f / 18.5f - 0.61f, it[1] * 2f / 18.5f - 1f) }
        const val CLASSIC_TIP_X = -0.61f
        const val CLASSIC_TIP_Y = -1f

        private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

        private fun lighten(color: Int, amount: Float): Int = blend(color, WHITE, amount)

        private fun darken(color: Int, amount: Float): Int = blend(color, 0xFF000000.toInt(), amount)

        private fun blend(from: Int, to: Int, amount: Float): Int {
            fun channel(shift: Int): Int {
                val a = (from shr shift) and 0xFF
                val b = (to shr shift) and 0xFF
                return (a + (b - a) * amount).toInt().coerceIn(0, 255) shl shift
            }
            return (from and 0xFF000000.toInt()) or channel(16) or channel(8) or channel(0)
        }
    }
}
