package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * What the screen shows while a long screenshot is taken: the screen as it was shrinks into a
 * card over a dark backdrop, and every strip captured slides on below it, so the long picture
 * builds up in front of you. The ribbon keeps its newest edge in view, where a soft fade and a
 * slowly breathing line show it is still growing. Pieces are shown at [rowsPerSecond], not as
 * fast as they arrive: Android's scroll capture takes a long Reddit post in about 3 s, too fast
 * to see or to stop (2026-10-17), so the capture runs ahead and the ribbon follows at a pace Stop
 * can use; Stop then means "up to what is shown". Everything here is in screen pixels; the window
 * sits below the status bar, so drawing is shifted by where the window is.
 */
internal class LongScreenshotRibbon(
    context: Context,
    private val screen: Bitmap,
    /** How fast the ribbon shows what was captured; infinite shows it as it comes. */
    private val rowsPerSecond: Float,
    /** Where the screen picture starts (the screenshot card's pose); null starts from the whole screen. */
    private val from: Pose? = null,
) : View(context) {
    /** Where the picture lies on the screen when the ribbon stops, for the editor to start from. */
    class Pose(
        val left: Float,
        val rowZeroTop: Float,
        val scale: Float,
        val firstRow: Int,
        val lastRow: Int,
        /** The corner radius it is shown with there; negative is the usual. */
        val radius: Float = -1f,
    )

    private class Piece(val row: Int, val bitmap: Bitmap)

    private val density = context.resources.displayMetrics.density
    private val location = IntArray(2)
    private val pieces = mutableListOf<Piece>()
    private val started = SystemClock.uptimeMillis()
    private var lastFrame = started
    private var scroll = 0f
    private var frozen: Pose? = null
    /** Rows captured so far, and rows shown so far (it follows at [rowsPerSecond]). */
    private var available = screen.height
    private var revealed = screen.height.toFloat()
    private val rows: Int get() = revealed.toInt()

    /** Told when the pill's Stop is tapped. */
    var onStop: (() -> Unit)? = null
    private var lastReported = -1
    private val pill = Pill()

    /** Rows shown, readable from any thread. */
    @Volatile
    var shownRows = screen.height
        private set

    /** True once everything captured so far is on show. */
    val caughtUp: Boolean get() = shownRows >= available - 1

    private val backdrop = Paint().apply { color = BACKDROP }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val image = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val fade = Paint()
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT }
    private val clip = Path()
    private val card = RectF()
    private val source = Rect()
    private val target = RectF()

    /** How wide the strips' small pictures should be: the ribbon's width at rest. */
    val pieceWidth: Int get() = (screen.width * SCALE).toInt()

    /** A strip from picture row [row], already [pieceWidth] wide. */
    fun addPiece(row: Int, bitmap: Bitmap) {
        if (frozen != null) {
            bitmap.recycle()
            return
        }
        pieces += Piece(row, bitmap)
        available = max(available, row + (bitmap.height / SCALE).toInt())
    }

    /** Stops the ribbon where it is and says where that is. */
    fun freeze(): Pose {
        frozen?.let { return it }
        val e = intro()
        val scale = lerp(from?.scale ?: 1f, SCALE, e)
        val left = lerp(from?.left ?: 0f, (screen.width - screen.width * SCALE) / 2, e)
        val top = lerp(from?.rowZeroTop ?: 0f, restTop() - scroll, e)
        val first = ((0 - top) / scale).toInt().coerceIn(0, rows - 1)
        val last = ((screen.height - top) / scale).toInt().coerceIn(first + 1, rows)
        return Pose(left, top, scale, first, last).also { frozen = it }
    }

    private fun restTop() = 88 * density

    private fun intro(): Float {
        val t = ((SystemClock.uptimeMillis() - started) / INTRO_MILLIS).coerceIn(0f, 1f)
        return 1f - (1f - t).pow(3)
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = (now - lastFrame).coerceIn(0, 100) / 1000f
        lastFrame = now
        getLocationOnScreen(location)
        canvas.save()
        canvas.translate(-location[0].toFloat(), -location[1].toFloat())
        val pose = frozen
        val e = if (pose != null) 1f else intro()
        if (pose == null) {
            // Show what was captured at the chosen pace, once the card has settled.
            if (e >= 1f) {
                revealed = if (rowsPerSecond.isInfinite()) available.toFloat() else (revealed + rowsPerSecond * dt).coerceAtMost(available.toFloat())
            }
            shownRows = revealed.toInt()
            if (shownRows != lastReported) {
                lastReported = shownRows
                pill.text = "Capturing · ${"%,d".format(shownRows)} px"
            }
            // Keep the newest rows about three quarters down the screen.
            val wanted = max(0f, restTop() + rows * SCALE - screen.height * 0.74f)
            scroll += (wanted - scroll) * (1f - exp(-dt / 0.14f))
        }
        val scale = pose?.scale ?: lerp(from?.scale ?: 1f, SCALE, e)
        val left = pose?.left ?: lerp(from?.left ?: 0f, (screen.width - screen.width * SCALE) / 2, e)
        val top = pose?.rowZeroTop ?: lerp(from?.rowZeroTop ?: 0f, restTop() - scroll, e)
        backdrop.alpha = (255 * e).toInt()
        canvas.drawRect(0f, 0f, screen.width.toFloat(), (screen.height + location[1]).toFloat(), backdrop)

        val width = screen.width * scale
        val height = rows * scale
        val start = if (pose == null) from else null
        if (start != null && e < 1f) {
            // From the rows the card showed (the orb shows a square) out to the whole picture.
            card.set(left, top + start.firstRow * scale * (1f - e), left + width, top + lerp(start.lastRow.toFloat(), rows.toFloat(), e) * scale)
        } else {
            card.set(left, top, left + width, top + height)
        }
        val radius = if (start != null && start.radius >= 0f) lerp(start.radius, 18 * density, e) else 18 * density * (if (from != null) 1f else e)
        // A soft shadow from stacked translucent shapes (no blur filter on a moving shape).
        for (i in 1..6) {
            val spread = i * 3 * density * e
            shadow.alpha = (14 * e).toInt()
            canvas.drawRoundRect(card.left - spread, card.top - spread / 2, card.right + spread, card.bottom + spread * 1.5f, radius + spread, radius + spread, shadow)
        }
        canvas.save()
        clip.reset()
        clip.addRoundRect(card, radius, radius, Path.Direction.CW)
        canvas.clipPath(clip)
        source.set(0, 0, screen.width, screen.height)
        target.set(left, top, left + width, top + screen.height * scale)
        canvas.drawBitmap(screen, source, target, image)
        for (piece in pieces) {
            val pieceTop = top + piece.row * scale
            val pieceHeight = piece.bitmap.height / SCALE * scale
            if (pieceTop > screen.height || pieceTop + pieceHeight < 0) continue
            target.set(left, pieceTop, left + width, pieceTop + pieceHeight)
            canvas.drawBitmap(piece.bitmap, null, target, image)
        }
        canvas.restore()

        if (pose == null && e > 0.5f) {
            // The growing edge: the picture fades into the backdrop, with a line that breathes.
            val fadeHeight = 56 * density
            fade.shader = LinearGradient(
                0f, card.bottom - fadeHeight, 0f, card.bottom,
                Color.TRANSPARENT, BACKDROP, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(card.left, card.bottom - fadeHeight, card.right, card.bottom + 1, fade)
            val breath = 0.55f + 0.45f * sin((now - started) / 900f * Math.PI.toFloat()).let { it * it }
            edge.alpha = (255 * breath * (e - 0.5f) * 2).toInt()
            val inset = width * 0.12f
            canvas.drawRoundRect(card.left + inset, card.bottom + 6 * density, card.right - inset, card.bottom + 9 * density, 2 * density, 2 * density, edge)
        }
        if (pose == null) pill.draw(canvas, pillBoxOnScreen(), now - started)
        canvas.restore()
        if (pose == null) postInvalidateOnAnimation()
    }

    /** "Finishing" in place of the length, and the Stop dimmed. */
    fun finishing() {
        pill.stopping = true
        pill.text = "Finishing"
        invalidate()
    }

    /** Where the pill is on the screen: centred, 72 dp above the bottom. */
    fun pillBoxOnScreen(): Rect {
        val width = pill.width().toInt()
        val height = pill.height().toInt()
        val left = (screen.width - width) / 2
        val top = screen.height - (72 * density).toInt() - height
        return Rect(left, top, left + width, top + height)
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP && frozen == null && !pill.stopping &&
            pillBoxOnScreen().contains(event.rawX.toInt(), event.rawY.toInt())
        ) {
            onStop?.invoke()
        }
        // Every other touch stops here: the app under the still picture must not get it.
        return true
    }

    /**
     * "Capturing · 8,400 px" and a Stop: a mid-tone body with a light rim and a bright Stop, so it
     * stands out over the dark backdrop and dark apps (a near-black pill was missed over Boost's
     * comments, 2026-10-17). The whole pill is the Stop.
     */
    private inner class Pill {
        private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(62, 67, 80) }
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * density
            color = Color.argb(70, 255, 255, 255)
        }
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        private val stopBack = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15f * density
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        private val stopText = Paint(label).apply {
            color = Color.rgb(16, 19, 26)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 106, 106) }
        var text = "Capturing"
        var stopping = false

        private fun stopWidth() = stopText.measureText("Stop") + 40 * density
        fun width() = 40 * density + label.measureText("Capturing · 00,000 px") + 14 * density + stopWidth() + 7 * density
        fun height() = 56 * density

        fun draw(canvas: Canvas, box: Rect, age: Long) {
            val body = RectF(box)
            val r = body.height() / 2
            for (i in 1..5) {
                val spread = i * 1.6f * density
                shade.alpha = 22
                canvas.drawRoundRect(body.left - spread, body.top - spread / 2, body.right + spread, body.bottom + spread * 1.4f, r + spread, r + spread, shade)
            }
            canvas.drawRoundRect(body, r, r, back)
            canvas.drawRoundRect(body, r, r, rim)
            // A slow breathing dot while it records.
            val phase = (age % 1600) / 1600f
            dot.alpha = if (stopping) 110 else (190 + 65 * sin(phase * 2 * Math.PI)).toInt().coerceIn(0, 255)
            canvas.drawCircle(body.left + 22 * density, body.centerY(), 5.5f * density, dot)
            val baseline = body.centerY() - (label.ascent() + label.descent()) / 2
            canvas.drawText(text, body.left + 40 * density, baseline, label)
            val stop = RectF(body.right - 7 * density - stopWidth(), body.top + 7 * density, body.right - 7 * density, body.bottom - 7 * density)
            stopBack.alpha = if (stopping) 110 else 255
            canvas.drawRoundRect(stop, stop.height() / 2, stop.height() / 2, stopBack)
            canvas.drawText("Stop", stop.centerX() - stopText.measureText("Stop") / 2, baseline, stopText)
        }
    }

    fun release() {
        pieces.forEach { it.bitmap.recycle() }
        pieces.clear()
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    companion object {
        /** The ribbon's width at rest, as a share of the screen's. */
        const val SCALE = 0.58f
        const val INTRO_MILLIS = 460f
        val BACKDROP = Color.rgb(0x1A, 0x1C, 0x22)
        val ACCENT = Color.rgb(0x8F, 0xD3, 0xE8)
    }
}
