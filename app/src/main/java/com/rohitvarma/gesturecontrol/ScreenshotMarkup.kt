package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Marks drawn on a screenshot in the editor ([LongScreenshotEditor]). Every mark is kept in the
 * picture's own pixels, not burnt into it: a long screenshot is loaded in parts, so marks stay
 * sharp at any zoom, and they are burnt in only on Save or Share ([burn]). One painter draws them
 * on screen and into the saved picture, so what is saved is what was seen.
 */
internal enum class MarkTool(val label: String, val icon: ImageVector) {
    PEN("Pen", Icons.Rounded.Draw),
    HIGHLIGHT("Marker", Icons.Rounded.BorderColor),
    HIDE("Hide", Icons.Rounded.BlurOn),
    ARROW("Arrow", Icons.Rounded.NorthEast),
    BOX("Box", Icons.Rounded.CropSquare),
    TEXT("Text", Icons.Rounded.TextFields),
    ;

    val coloured get() = this != HIDE
    val sized get() = this != HIDE
}

internal enum class MarkSize(val label: String, val pen: Float, val marker: Float, val text: Float) {
    THIN("Thin", 0.006f, 0.032f, 0.042f),
    MEDIUM("Medium", 0.011f, 0.048f, 0.062f),
    THICK("Thick", 0.022f, 0.072f, 0.092f),
}

/** The colours offered, red first (what most marks are). */
internal val MARK_COLOURS = listOf(
    0xFFFF3B30.toInt(),
    0xFFFFD60A.toInt(),
    0xFF34C759.toInt(),
    0xFF0A84FF.toInt(),
    0xFFFFFFFF.toInt(),
    0xFF111111.toInt(),
)

internal sealed class Mark {
    abstract val id: Long

    /** Freehand: x, y pairs in picture pixels. */
    class Stroke(override val id: Long, val marker: Boolean, val colour: Int, val width: Float, val points: FloatArray) : Mark()
    class Arrow(override val id: Long, val x1: Float, val y1: Float, val x2: Float, val y2: Float, val colour: Int, val width: Float) : Mark()
    class Box(override val id: Long, val rect: RectF, val colour: Int, val width: Float) : Mark()
    /** Pixelated: the rows under it are read again to draw it. */
    class Hide(override val id: Long, val rect: RectF) : Mark()
    /** [x], [y] is the top left of the first line. */
    class Text(override val id: Long, val x: Float, val y: Float, val text: String, val colour: Int, val size: Float) : Mark()
}

/**
 * Picking up marks after they are drawn: where a mark's grab dots are, whether a point is on it,
 * and the mark moved or reshaped. All in picture pixels; [slop] is how far off still counts.
 */
internal object MarkEdits {
    /** Arrows have a dot at each end, boxes and hidden areas one at each corner; the rest only move. */
    fun handles(mark: Mark): List<android.graphics.PointF> = when (mark) {
        is Mark.Arrow -> listOf(android.graphics.PointF(mark.x1, mark.y1), android.graphics.PointF(mark.x2, mark.y2))
        is Mark.Box -> corners(mark.rect)
        is Mark.Hide -> corners(mark.rect)
        else -> emptyList()
    }

    private fun corners(r: RectF) = listOf(
        android.graphics.PointF(r.left, r.top),
        android.graphics.PointF(r.right, r.top),
        android.graphics.PointF(r.right, r.bottom),
        android.graphics.PointF(r.left, r.bottom),
    )

    /** The mark with grab dot [index] at [x], [y]; a box's corner keeps the opposite corner still. */
    fun withHandle(mark: Mark, index: Int, x: Float, y: Float): Mark = when (mark) {
        is Mark.Arrow -> if (index == 0) Mark.Arrow(mark.id, x, y, mark.x2, mark.y2, mark.colour, mark.width)
        else Mark.Arrow(mark.id, mark.x1, mark.y1, x, y, mark.colour, mark.width)
        is Mark.Box -> Mark.Box(mark.id, reshaped(mark.rect, index, x, y), mark.colour, mark.width)
        is Mark.Hide -> Mark.Hide(mark.id, reshaped(mark.rect, index, x, y))
        else -> mark
    }

    private fun reshaped(r: RectF, index: Int, x: Float, y: Float): RectF {
        val opposite = corners(r)[(index + 2) % 4]
        return RectF(min(x, opposite.x), min(y, opposite.y), max(x, opposite.x), max(y, opposite.y))
    }

    fun moved(mark: Mark, dx: Float, dy: Float): Mark = when (mark) {
        is Mark.Stroke -> Mark.Stroke(
            mark.id, mark.marker, mark.colour, mark.width,
            FloatArray(mark.points.size) { mark.points[it] + if (it % 2 == 0) dx else dy },
        )
        is Mark.Arrow -> Mark.Arrow(mark.id, mark.x1 + dx, mark.y1 + dy, mark.x2 + dx, mark.y2 + dy, mark.colour, mark.width)
        is Mark.Box -> Mark.Box(mark.id, RectF(mark.rect).apply { offset(dx, dy) }, mark.colour, mark.width)
        is Mark.Hide -> Mark.Hide(mark.id, RectF(mark.rect).apply { offset(dx, dy) })
        is Mark.Text -> Mark.Text(mark.id, mark.x + dx, mark.y + dy, mark.text, mark.colour, mark.size)
    }

    /** Where the mark is drawn, its stroke width included. */
    fun bounds(mark: Mark): RectF = when (mark) {
        is Mark.Stroke -> {
            val r = RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            var i = 0
            while (i + 1 < mark.points.size) {
                r.union(mark.points[i], mark.points[i + 1])
                i += 2
            }
            r.apply { inset(-mark.width / 2, -mark.width / 2) }
        }
        is Mark.Arrow -> RectF(min(mark.x1, mark.x2), min(mark.y1, mark.y2), max(mark.x1, mark.x2), max(mark.y1, mark.y2))
            .apply { inset(-mark.width * 2, -mark.width * 2) }
        is Mark.Box -> RectF(mark.rect).apply { inset(-mark.width / 2, -mark.width / 2) }
        is Mark.Hide -> RectF(mark.rect)
        is Mark.Text -> MarkPainter.textBounds(mark)
    }

    /** Whether [x], [y] is on the mark: near its line for strokes and arrows, inside for areas. */
    fun hit(mark: Mark, x: Float, y: Float, slop: Float): Boolean = when (mark) {
        is Mark.Stroke -> {
            val p = mark.points
            val reach = slop + mark.width / 2
            var near = false
            if (p.size == 2) near = hypot(x - p[0], y - p[1]) < reach
            var i = 0
            while (!near && i + 3 < p.size) {
                near = segmentDistance(x, y, p[i], p[i + 1], p[i + 2], p[i + 3]) < reach
                i += 2
            }
            near
        }
        is Mark.Arrow -> segmentDistance(x, y, mark.x1, mark.y1, mark.x2, mark.y2) < slop + mark.width
        else -> RectF(bounds(mark)).apply { inset(-slop / 2, -slop / 2) }.contains(x, y)
    }

    private fun segmentDistance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val lengthSq = dx * dx + dy * dy
        val t = if (lengthSq == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / lengthSq).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }
}

internal object MarkPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val blocks = Paint().apply { isFilterBitmap = false }

    /** Draws [marks] on a canvas laid out in picture pixels. [hidden] gives a Hide's pixelated picture. */
    fun draw(canvas: Canvas, marks: List<Mark>, hidden: (Mark.Hide) -> Bitmap?) {
        for (mark in marks) {
            when (mark) {
                is Mark.Hide -> drawHide(canvas, mark, hidden(mark))
                else -> drawMark(canvas, mark)
            }
        }
    }

    fun drawMark(canvas: Canvas, mark: Mark) {
        when (mark) {
            is Mark.Stroke -> drawStroke(canvas, mark)
            is Mark.Arrow -> drawArrow(canvas, mark)
            is Mark.Box -> {
                line.color = mark.colour
                line.strokeWidth = mark.width
                val r = mark.rect
                canvas.drawRoundRect(r, mark.width * 1.2f, mark.width * 1.2f, line)
            }
            is Mark.Text -> drawText(canvas, mark)
            is Mark.Hide -> drawHide(canvas, mark, null)
        }
    }

    fun drawHide(canvas: Canvas, mark: Mark.Hide, small: Bitmap?) {
        val r = mark.rect
        if (small != null && !small.isRecycled) {
            canvas.drawBitmap(small, null, r, blocks)
        } else {
            // Until its blocks are read: a plain grey cover, so nothing shows meanwhile.
            fill.color = 0xFF55585F.toInt()
            canvas.drawRect(r, fill)
        }
    }

    private fun drawStroke(canvas: Canvas, mark: Mark.Stroke) {
        val p = mark.points
        if (p.size < 2) return
        line.color = if (mark.marker) withAlpha(mark.colour, 0.42f) else mark.colour
        line.strokeWidth = mark.width
        line.strokeCap = if (mark.marker) Paint.Cap.SQUARE else Paint.Cap.ROUND
        if (p.size < 4) {
            canvas.drawPoint(p[0], p[1], line)
        } else {
            canvas.drawPath(smoothPath(p), line)
        }
        line.strokeCap = Paint.Cap.ROUND
    }

    /** Through the midpoints, so a stroke drawn at finger speed has no corners. */
    private fun smoothPath(p: FloatArray): Path = Path().apply {
        moveTo(p[0], p[1])
        var i = 2
        while (i + 3 < p.size) {
            val mx = (p[i] + p[i + 2]) / 2
            val my = (p[i + 1] + p[i + 3]) / 2
            quadTo(p[i], p[i + 1], mx, my)
            i += 2
        }
        lineTo(p[p.size - 2], p[p.size - 1])
    }

    private fun drawArrow(canvas: Canvas, mark: Mark.Arrow) {
        val length = hypot(mark.x2 - mark.x1, mark.y2 - mark.y1)
        if (length < 1f) return
        val angle = atan2(mark.y2 - mark.y1, mark.x2 - mark.x1)
        val head = min(length * 0.45f, mark.width * 4.2f)
        // The shaft stops inside the head, so its round end never pokes past the tip.
        val sx = mark.x2 - cos(angle) * head * 0.6f
        val sy = mark.y2 - sin(angle) * head * 0.6f
        line.color = mark.colour
        line.strokeWidth = mark.width
        canvas.drawLine(mark.x1, mark.y1, sx, sy, line)
        val spread = 0.46f
        val path = Path().apply {
            moveTo(mark.x2, mark.y2)
            lineTo(mark.x2 - cos(angle - spread) * head, mark.y2 - sin(angle - spread) * head)
            lineTo(mark.x2 - cos(angle + spread) * head, mark.y2 - sin(angle + spread) * head)
            close()
        }
        fill.color = mark.colour
        canvas.drawPath(path, fill)
        line.strokeWidth = mark.width * 0.5f
        canvas.drawPath(path, line)
    }

    private fun drawText(canvas: Canvas, mark: Mark.Text) {
        textPaint.textSize = mark.size
        val lines = mark.text.split('\n')
        val step = mark.size * 1.2f
        val light = luminance(mark.colour) > 0.5f
        // A soft outline in the opposite tone, so the words read over anything.
        textPaint.style = Paint.Style.STROKE
        textPaint.strokeJoin = Paint.Join.ROUND
        textPaint.strokeWidth = mark.size * 0.16f
        textPaint.color = if (light) 0xCC000000.toInt() else 0xE6FFFFFF.toInt()
        lines.forEachIndexed { i, text -> canvas.drawText(text, mark.x, mark.y + mark.size + i * step, textPaint) }
        textPaint.style = Paint.Style.FILL
        textPaint.color = mark.colour
        lines.forEachIndexed { i, text -> canvas.drawText(text, mark.x, mark.y + mark.size + i * step, textPaint) }
    }

    /** Where a text mark is, in picture pixels, a little larger than its letters for a finger. */
    fun textBounds(mark: Mark.Text): RectF {
        textPaint.textSize = mark.size
        val lines = mark.text.split('\n')
        val width = lines.maxOf { textPaint.measureText(it) }
        val height = mark.size * 1.2f * lines.size
        val pad = mark.size * 0.3f
        return RectF(mark.x - pad, mark.y - pad, mark.x + width + pad, mark.y + height + pad)
    }

    /** A Hide's picture: the rows under it in big blocks. [src] holds the rows; [rect] is in its pixels. */
    fun pixelate(src: Bitmap, rect: RectF, pictureWidth: Int): Bitmap? {
        val l = rect.left.roundToInt().coerceIn(0, src.width - 1)
        val t = rect.top.roundToInt().coerceIn(0, src.height - 1)
        val r = rect.right.roundToInt().coerceIn(l + 1, src.width)
        val b = rect.bottom.roundToInt().coerceIn(t + 1, src.height)
        val block = max(14f, pictureWidth / 36f)
        val across = max(1, ((r - l) / block).roundToInt())
        val down = max(1, ((b - t) / block).roundToInt())
        val part = Bitmap.createBitmap(src, l, t, r - l, b - t)
        val small = Bitmap.createScaledBitmap(part, across, down, true)
        if (part !== src && part !== small) part.recycle()
        return small
    }

    /** Burns [marks] into [bitmap], whose first row is picture row [firstRow]. */
    fun burn(bitmap: Bitmap, firstRow: Int, pictureWidth: Int, marks: List<Mark>) {
        if (marks.isEmpty()) return
        val canvas = Canvas(bitmap)
        canvas.translate(0f, -firstRow.toFloat())
        for (mark in marks) {
            if (mark is Mark.Hide) {
                // Read from the picture as it is by now, so a Hide over an earlier mark hides it too.
                val inBitmap = RectF(mark.rect).apply { offset(0f, -firstRow.toFloat()) }
                if (inBitmap.bottom <= 0f || inBitmap.top >= bitmap.height) continue
                val small = pixelate(bitmap, inBitmap, pictureWidth)
                drawHide(canvas, mark, small)
                small?.recycle()
            } else {
                drawMark(canvas, mark)
            }
        }
    }

    /** A highlighter line drawn nearly level becomes a straight one at its middle height. */
    fun straightened(points: FloatArray): FloatArray {
        if (points.size < 6) return points
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var sumY = 0f
        var i = 0
        while (i + 1 < points.size) {
            minX = min(minX, points[i]); maxX = max(maxX, points[i])
            minY = min(minY, points[i + 1]); maxY = max(maxY, points[i + 1])
            sumY += points[i + 1]
            i += 2
        }
        val across = maxX - minX
        if (across < 40f || (maxY - minY) > across * 0.14f) return points
        val y = sumY / (points.size / 2)
        val first = points[0]
        val last = points[points.size - 2]
        return floatArrayOf(first, y, last, y)
    }

    private fun withAlpha(colour: Int, alpha: Float): Int = ((alpha * 255).roundToInt() shl 24) or (colour and 0xFFFFFF)

    fun luminance(colour: Int): Float {
        val r = (colour shr 16 and 0xFF) / 255f
        val g = (colour shr 8 and 0xFF) / 255f
        val b = (colour and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }
}

/**
 * The tools: a glass bar of the tools (Crop first, where the handles are), Undo and Redo, and
 * under it, for a tool that has them, its colours and sizes.
 */
@Composable
internal fun MarkupToolbar(
    tool: MarkTool?,
    onTool: (MarkTool?) -> Unit,
    colour: Int,
    onColour: (Int) -> Unit,
    size: MarkSize,
    onSize: (MarkSize) -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    accent: Color,
    /** Typing needs Android 14's touchable region (the keyboard lies under the editor). */
    textTool: Boolean,
    modifier: Modifier = Modifier,
) {
    val glass = Brush.verticalGradient(listOf(Color(0xFF2C303A), Color(0xFF22252D)))
    Column(modifier.padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Always there, so choosing a tool never resizes the picture (and loses the zoom).
        run {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(glass)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tool == null || !tool.coloured) {
                    Text(
                        if (tool == null) "Drag any edge to crop  ·  pinch to zoom" else "Drag over what to hide",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 14.sp,
                        modifier = Modifier.height(34.dp).padding(start = 4.dp, top = 7.dp),
                    )
                } else {
                    ColourDots(colour, onColour)
                    Spacer(Modifier.weight(1f))
                    if (tool.sized) SizeKeys(size, text = tool == MarkTool.TEXT, onSize)
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(glass)
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp))
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolKey(Icons.Rounded.Crop, "Crop", tool == null, accent) { onTool(null) }
            for (t in MarkTool.entries) {
                if (t == MarkTool.TEXT && !textTool) continue
                ToolKey(t.icon, t.label, tool == t, accent) { onTool(if (tool == t) null else t) }
            }
            Spacer(Modifier.weight(1f))
            ToolKey(Icons.AutoMirrored.Rounded.Undo, "Undo", false, accent, enabled = canUndo, onClick = onUndo)
            ToolKey(Icons.AutoMirrored.Rounded.Redo, "Redo", false, accent, enabled = canRedo, onClick = onRedo)
        }
    }
}

@Composable
private fun ToolKey(
    icon: ImageVector,
    label: String,
    chosen: Boolean,
    accent: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    // The icon in its disc, and its name under it, so every tool says what it is.
    val tint = when {
        chosen -> accent
        enabled -> Color.White.copy(alpha = 0.75f)
        else -> Color.White.copy(alpha = 0.3f)
    }
    Column(
        Modifier
            .width(40.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(if (chosen) accent else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = when {
                    chosen -> Color(0xFF10131A)
                    enabled -> Color.White
                    else -> Color.White.copy(alpha = 0.3f)
                },
                modifier = Modifier.size(21.dp),
            )
        }
        Text(
            label,
            color = tint,
            fontSize = 9.5.sp,
            lineHeight = 11.sp,
            maxLines = 1,
            softWrap = false,
            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(top = 1.dp),
        )
    }
}

@Composable
private fun ColourDots(colour: Int, onColour: (Int) -> Unit) {
    for (c in MARK_COLOURS) {
        val chosen = c == colour
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable { onColour(c) },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(if (chosen) 26.dp else 22.dp)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(
                        if (chosen) 2.5.dp else 1.dp,
                        if (chosen) Color.White else Color.White.copy(alpha = 0.25f),
                        CircleShape,
                    ),
            )
        }
    }
}

@Composable
private fun SizeKeys(size: MarkSize, text: Boolean, onSize: (MarkSize) -> Unit) {
    for (s in MarkSize.entries) {
        val chosen = s == size
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(if (chosen) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                .clickable { onSize(s) },
            contentAlignment = Alignment.Center,
        ) {
            if (text) {
                Text(
                    "A",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = when (s) { MarkSize.THIN -> 11.sp; MarkSize.MEDIUM -> 15.sp; MarkSize.THICK -> 20.sp },
                )
            } else {
                Box(
                    Modifier
                        .width(18.dp)
                        .height(when (s) { MarkSize.THIN -> 2.dp; MarkSize.MEDIUM -> 4.dp; MarkSize.THICK -> 7.dp })
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White),
                )
            }
        }
    }
}

/**
 * Where words are typed: a glass bar at the top of the picture with the words, their colour and
 * size, Delete and Done. The words also show on the picture where they go as they are typed.
 */
@Composable
internal fun TextBar(
    value: TextFieldValue,
    onValue: (TextFieldValue) -> Unit,
    colour: Int,
    onColour: (Int) -> Unit,
    size: MarkSize,
    onSize: (MarkSize) -> Unit,
    onDone: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
    Column(
        modifier
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF2C303A), Color(0xFF22252D))))
            .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(22.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(vertical = 6.dp)) {
                if (value.text.isEmpty()) Text("Type here", color = Color.White.copy(alpha = 0.4f), fontSize = 17.sp)
                BasicTextField(
                    value = value,
                    onValueChange = onValue,
                    textStyle = TextStyle(color = Color.White, fontSize = 17.sp),
                    cursorBrush = SolidColor(Color(0xFF8FD3E8)),
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Delete, contentDescription = "Delete words", tint = Color.White.copy(alpha = 0.8f)) }
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF8FD3E8)).clickable(onClick = onDone),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Check, contentDescription = "Done", tint = Color(0xFF10131A)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ColourDots(colour, onColour)
            Spacer(Modifier.weight(1f))
            SizeKeys(size, text = true, onSize)
        }
    }
}
