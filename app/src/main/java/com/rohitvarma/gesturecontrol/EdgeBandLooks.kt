package com.rohitvarma.gesturecontrol

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Neon, for up/down swipes: a glass neon tube mounted beside the edge, the same thickness all the
 * way along, lit from where the swipe began to a little past the thumb, where it bends back into
 * the edge. It flickers on like a real sign and hums; after a successful swipe it powers down
 * right where it is, and nothing is thrown off.
 */
internal class EdgeBandLooks(private val density: Float) {
    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val highlight = Path()
    private val hsv = FloatArray(3)
    private var blurWidth = -1f
    private var wideBlur: BlurMaskFilter? = null
    private var midBlur: BlurMaskFilter? = null

    // Set when a swipe's tube first lights; drives the switch-on flicker.
    private var litAt = 0L

    private var poweringDown = false
    private var powerDownAt = 0L
    private var capEdgeX = 0f
    private var capInward = 1f
    private var capTail = 0f
    private var capTip = 0f
    private var capDirection = 1f
    private var capWidth = 0f
    private var capFill = Color.WHITE
    private var capArrow = Color.WHITE
    private var capLong = false
    private var capFinish = 1f
    private var capTuning = LookTuning()

    fun reset() {
        poweringDown = false
        litAt = 0L
    }

    /**
     * Draws the live tube. After a successful release it captures where the tube was and hands
     * over to [drawFinale].
     */
    fun draw(
        canvas: Canvas,
        t: LobeTargets,
        edgeX: Float,
        inwardSign: Float,
        tailY: Float,
        tipY: Float,
        direction: Float,
        releaseAge: Float,
        visibility: Float,
        now: Long,
    ) {
        if (t.live && poweringDown) poweringDown = false
        val width = tubeWidth(t)
        if (releaseAge >= 0f && !t.cancelled) {
            if (!poweringDown && litAt != 0L) {
                poweringDown = true
                powerDownAt = now
                capEdgeX = edgeX
                capInward = inwardSign
                capTail = tailY
                capTip = tipY
                capDirection = direction
                capWidth = width
                capFill = t.fillColor
                capArrow = t.arrowColor
                capLong = t.isLong
                capFinish = t.bandFinish
                capTuning = t.tuning
                litAt = 0L
            }
            return
        }
        if (visibility <= 0.01f) return
        if (litAt == 0L) litAt = now
        val flicker = switchOnFlicker(now - litAt, t.tuning.fraction(LookParam.NEON_SPARK))
        drawNeon(canvas, edgeX, inwardSign, width, tailY, tipY, direction, t.fillColor, visibility * flicker, 1f, t.tuning.fraction(LookParam.NEON_GLOW), now)
        drawArrow(canvas, t.arrowColor, arrowX(edgeX, inwardSign, width), arrowY(tipY, direction, width), direction, visibility, t.isLong, t.longStartedAtMillis, now)
    }

    fun finaleActive(now: Long): Boolean {
        if (!poweringDown) return false
        val alive = now - powerDownAt < NEON_FINALE_MILLIS * capFinish
        if (!alive) poweringDown = false
        return alive
    }

    /** Powering down: two flickers, then the gas fades as the tube cools. */
    fun drawFinale(canvas: Canvas, now: Long) {
        if (!poweringDown) return
        val p = ((now - powerDownAt) / (NEON_FINALE_MILLIS * capFinish)).coerceIn(0f, 1f)
        // Power-down flicker scales the dips away from a plain fade (1 easing to 0.75, then out).
        val flickerAmount = capTuning.fraction(LookParam.NEON_FLICKER)
        val fade = if (p < 0.33f) 1f - 0.25f * p / 0.33f else 0.75f * (1f - (p - 0.33f) / 0.67f).coerceAtLeast(0f).pow(1.4f)
        val stutter = if (flickerAmount <= 0f || p >= 0.33f) fade else {
            val stepped = when {
                p < 0.1f -> 1f
                p < 0.17f -> 0.18f
                p < 0.27f -> 0.9f
                else -> 0.08f
            }
            if (flickerAmount == 1f) stepped else (fade + (stepped - fade) * flickerAmount).coerceIn(0f, 1f)
        }
        val cool = ((p - 0.33f) / 0.67f).coerceIn(0f, 1f)
        drawNeon(canvas, capEdgeX, capInward, capWidth, capTail, capTip, capDirection, capFill, stutter, 1f - cool, capTuning.fraction(LookParam.NEON_GLOW), now)
        drawArrow(canvas, capArrow, arrowX(capEdgeX, capInward, capWidth), arrowY(capTip, capDirection, capWidth), capDirection, (1f - p).pow(1.5f), capLong, 0L, now)
    }

    /** One fixed thickness for the whole swipe, from the Up/down band width setting. */
    private fun tubeWidth(t: LobeTargets): Float = density * t.feel.edgeBandWidthDp * WIDTH_SCALE

    private fun drawNeon(
        canvas: Canvas,
        edgeX: Float,
        inward: Float,
        width: Float,
        tailY: Float,
        tipY: Float,
        direction: Float,
        fill: Int,
        brightness: Float,
        heat: Float,
        glow: Float,
        now: Long,
    ) {
        val inset = width * 0.5f
        val tubeX = edgeX + inward * inset
        // It runs on a little past the thumb, so the lit head is never hidden under it.
        val headY = tipY + direction * width * LEAD
        path.reset()
        path.moveTo(edgeX, tailY - direction * inset)
        path.quadTo(tubeX, tailY - direction * inset, tubeX, tailY)
        path.lineTo(tubeX, headY)
        path.quadTo(tubeX, headY + direction * inset, edgeX, headY + direction * inset)
        val gas = neonColor(fill)
        val hum = 1f + 0.035f * sin(now * 0.052f) + 0.02f * sin(now * 0.131f)
        val a = (brightness * hum).coerceIn(0f, 1.1f)
        ensureBlurs(width)
        // The glass tube itself, faintly visible even where the light is dim.
        strokePaint.maskFilter = null
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = width * 0.42f
        strokePaint.alpha = (26f * min(1f, brightness * 3f + 0.3f)).roundToInt()
        canvas.drawPath(path, strokePaint)
        if (a <= 0.01f) return
        // Light thrown onto the screen around it.
        if (glow > 0f) {
            glowPaint.maskFilter = wideBlur
            glowPaint.color = gas
            glowPaint.strokeWidth = width * 0.95f
            glowPaint.alpha = (105f * a * glow).roundToInt().coerceIn(0, 255)
            canvas.drawPath(path, glowPaint)
            glowPaint.maskFilter = midBlur
            glowPaint.strokeWidth = width * 0.42f
            glowPaint.alpha = (185f * a * glow).roundToInt().coerceIn(0, 255)
            canvas.drawPath(path, glowPaint)
            glowPaint.maskFilter = null
        }
        // The gas column, and its white-hot core that cools on the way out.
        strokePaint.color = lift(gas, 0.22f)
        strokePaint.strokeWidth = width * 0.24f
        strokePaint.alpha = (255f * a).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, strokePaint)
        strokePaint.color = lift(gas, 0.35f + 0.55f * heat)
        strokePaint.strokeWidth = width * 0.085f
        strokePaint.alpha = (255f * a).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, strokePaint)
        // A sliver of reflection along the glass.
        highlight.reset()
        highlight.moveTo(tubeX - inward * width * 0.13f, tailY)
        highlight.lineTo(tubeX - inward * width * 0.13f, headY)
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = density * 1.1f
        strokePaint.alpha = (120f * a).roundToInt().coerceIn(0, 255)
        canvas.drawPath(highlight, strokePaint)
    }

    private fun arrowX(edgeX: Float, inward: Float, width: Float): Float = edgeX + inward * width * 1.05f

    private fun arrowY(tipY: Float, direction: Float, width: Float): Float = tipY + direction * width * LEAD * 0.55f

    /** Saturated and bright, like lit gas; grey or white feedback colours glow hot pink. */
    private fun neonColor(fill: Int): Int {
        Color.colorToHSV(fill, hsv)
        if (hsv[1] < 0.15f) hsv[0] = 330f
        hsv[1] = max(hsv[1], 0.78f)
        hsv[2] = 1f
        return Color.HSVToColor(hsv)
    }

    /** On, off, on: the first 240 ms of a sign coming to life, then steady. [amount] scales the dips. */
    private fun switchOnFlicker(sinceStart: Long, amount: Float): Float {
        if (amount <= 0f) return 1f
        val level = when {
            sinceStart < 40L -> 0.55f
            sinceStart < 75L -> 0.05f
            sinceStart < 120L -> 0.85f
            sinceStart < 150L -> 0.2f
            sinceStart < 240L -> 0.8f + 0.2f * ((sinceStart - 150L) / 90f)
            else -> 1f
        }
        return if (amount == 1f) level else (1f - (1f - level) * amount).coerceIn(0f, 1f)
    }

    /** The arrow beside the head, fading in place. */
    private fun drawArrow(
        canvas: Canvas,
        color: Int,
        x: Float,
        y: Float,
        direction: Float,
        alpha: Float,
        isLong: Boolean,
        longStartedAt: Long,
        now: Long,
    ) {
        if (alpha <= 0.01f) return
        val length = density * 15f
        val longProgress = if (longStartedAt > 0L) ((now - longStartedAt) / 105f).coerceIn(0f, 1f) else 1f
        val luminance = (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f
        val halo = if (luminance < 0.5f) Color.WHITE else Color.BLACK
        for (pass in 0 until 2) {
            arrowPaint.color = if (pass == 0) halo else color
            arrowPaint.strokeWidth = density * if (pass == 0) 6f else 2.6f
            arrowPaint.alpha = ((if (pass == 0) 0.3f else 1f) * 255f * alpha).roundToInt().coerceIn(0, 255)
            drawArrowStroke(
                canvas = canvas,
                paint = arrowPaint,
                isLong = isLong,
                tipX = x,
                tipY = y + direction * length / 2f,
                tailX = x,
                tailY = y - direction * length / 2f,
                vx = 0f,
                vy = direction,
                perpendicularX = -direction,
                perpendicularY = 0f,
                headLength = density * 6f,
                headWidth = density * 5f,
                longChevronProgress = longProgress * longProgress * (3f - 2f * longProgress),
            )
        }
    }

    private fun ensureBlurs(width: Float) {
        if (blurWidth == width) return
        blurWidth = width
        wideBlur = BlurMaskFilter(width * 0.36f, BlurMaskFilter.Blur.NORMAL)
        midBlur = BlurMaskFilter(width * 0.1f, BlurMaskFilter.Blur.NORMAL)
    }

    private companion object {
        /** Thicker than the Glow band at the same setting, so it reads beside the thumb. */
        const val WIDTH_SCALE = 1.25f
        /** How far past the thumb the tube runs, in tube widths. */
        const val LEAD = 0.85f
        const val NEON_FINALE_MILLIS = 560f
    }
}
