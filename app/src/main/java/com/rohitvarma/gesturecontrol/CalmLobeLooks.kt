package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Lantern: a quiet lobe look meant to be seen on every swipe. A paper lantern hanging from a cord that swings after the thumb as a real pendulum on
 * a moving pivot, and swings back and dims on release. Nothing is thrown off at the end; all
 * drawing is paths, strokes and gradients, never blurs.
 */
internal class CalmLobeLooks(private val density: Float) {
    private enum class Finale { LANTERN }

    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    /** The lobe view's width; set on each draw. */
    var viewWidth = Float.MAX_VALUE

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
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
    private val ribPath = Path()
    private val rect = RectF()

    private var finale: Finale? = null
    private var finaleStartedAt = 0L
    private var capTuning = LookTuning()
    private var capArrow = Color.WHITE
    private var capLong = false
    private var capVx = 1f
    private var capVy = 0f
    private var arrowX = 0f
    private var arrowY = 0f
    private var time = 0f

    fun reset() {
        finale = null
        lanternFresh = true
    }

    fun draw(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        if (t.live && finale != null) finale = null
        time += frameSeconds
        when (t.look) {
            LobeLook.LANTERN -> drawLantern(canvas, t, f, now)
            else -> Unit
        }
    }

    fun finaleActive(now: Long): Boolean {
        val kind = finale ?: return false
        val age = now - finaleStartedAt
        val alive = when (kind) {
            Finale.LANTERN -> age < LANTERN_FINALE_MILLIS * finishOf(LookParam.LANTERN_FINISH)
        }
        if (!alive) finale = null
        return alive
    }

    fun drawFinale(canvas: Canvas, now: Long) {
        val age = (now - finaleStartedAt).toFloat()
        // Finish length slows the sway and flicker along with the finale's clock.
        time += frameSeconds / when (finale) {
            Finale.LANTERN -> finishOf(LookParam.LANTERN_FINISH)
            null -> 1f
        }
        when (finale) {
            Finale.LANTERN -> drawLanternRelease(canvas, age, now)
            null -> Unit
        }
    }

    private fun finishOf(param: LookParam): Float = capTuning.fraction(param).coerceIn(0.3f, 3f)

    private fun startFinale(kind: Finale, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        finale = kind
        finaleStartedAt = now
        capTuning = t.tuning
        capArrow = t.arrowColor
        capLong = t.isLong
        capVx = f.vx
        capVy = f.vy
    }

    private fun reach(f: LobeView.DomeFrame): Float = (f.shapeDepth * REACH).coerceAtMost(viewWidth * 0.42f)

    // ---------------------------------------------------------------------------------------------
    // Lantern

    private var lanternFresh = true
    private val pivotX = FeedbackSpring()
    private val pivotY = FeedbackSpring()
    private var lastPivotVx = 0f
    private var swing = 0f
    private var swingRate = 0f
    private var tassel = 0f
    private var tasselRate = 0f
    private var anchorX = 0f
    private var anchorY = 0f
    private var lanternInward = 1f
    private var lanternEdgeX = 0f
    private var lanternHeight = 0f
    private var lanternLight = 1f

    /**
     * Lantern: a paper lantern on a cord from the edge. Its hook follows a point a little past the
     * thumb on a soft spring, and the lantern hangs from the hook as a real pendulum: when the hook
     * speeds up or stops, the lantern swings the other way and settles, and its tassel swings a
     * beat behind. A candle glows inside, breathing slowly. On release the hook drifts back toward
     * the edge, the lantern swinging with it, and its light dims out.
     */
    private fun drawLantern(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        val tune = t.tuning
        val reach = reach(f)
        if (!t.live && f.succeeded) {
            if (f.justReleased) startFinale(Finale.LANTERN, t, f, now)
            return
        }
        val grow = smooth(f.shapeDepth / (density * FULL_AT_DP))
        lanternHeight = (density * 40f + reach * 0.26f) * tune.fraction(LookParam.LANTERN_SIZE) * (0.45f + 0.55f * grow)
        lanternInward = f.inwardSign
        lanternEdgeX = f.edgeX
        anchorX = f.edgeX
        anchorY = f.center
        val hang = lanternHeight * HANG
        // The lantern itself sits a little past the thumb, never over the edge.
        val along = max(reach * 1.02f + lanternHeight * 0.15f, lanternHeight * 0.75f)
        val targetX = f.edgeX + f.vx * along
        val targetY = f.center + f.vy * along - hang
        if (lanternFresh) {
            pivotX.snapTo(f.edgeX + f.inwardSign * lanternHeight * 0.6f)
            pivotY.snapTo(f.center - hang)
            lastPivotVx = 0f
            swing = 0f
            swingRate = 0f
            tassel = 0f
            tasselRate = 0f
            lanternFresh = false
        }
        val k = t.feel.stiffnessScale
        pivotX.step(targetX, 170f * k, 0.8f, frameSeconds)
        pivotY.step(targetY, 170f * k, 0.8f, frameSeconds)
        stepPendulum(tune, frameSeconds, hang)
        lanternLight = 1f
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        paintLantern(canvas, tune, alpha, lanternLight)
        drawArrow(canvas, t.arrowColor, arrowX, arrowY, f.vx, f.vy, f.visibility * f.arrowRetract, (255f * alpha * f.arrowRetract).roundToInt(), t.isLong, t.longStartedAtMillis, now)
    }

    /** Released: the hook drifts back to the edge (Swing back), the lantern swings along and dims. */
    private fun drawLanternRelease(canvas: Canvas, elapsed: Float, now: Long) {
        val tune = capTuning
        val finish = finishOf(LookParam.LANTERN_FINISH)
        val age = elapsed / finish
        val p = (age / LANTERN_FINALE_MILLIS).coerceIn(0f, 1f)
        val dt = frameSeconds / finish
        val hang = lanternHeight * HANG
        val back = tune.fraction(LookParam.LANTERN_RETURN).coerceIn(0f, 1f)
        val homeX = lanternEdgeX + lanternInward * lanternHeight * 0.85f
        val homeY = anchorY - hang
        val targetX = pivotX.value + (homeX - pivotX.value) * back
        val targetY = pivotY.value + (homeY - pivotY.value) * back
        pivotX.step(targetX, 60f, 0.9f, dt)
        pivotY.step(targetY, 60f, 0.9f, dt)
        stepPendulum(tune, dt, hang)
        lanternLight = 1f - 0.85f * smooth(p / 0.8f)
        paintLantern(canvas, tune, 1f - smooth((p - 0.55f) / 0.45f), lanternLight)
        val arrowFade = (1f - age / 160f).coerceIn(0f, 1f)
        if (arrowFade > 0f) drawArrow(canvas, capArrow, arrowX, arrowY, capVx, capVy, arrowFade, (255f * arrowFade).roundToInt(), capLong, 0L, now)
    }

    /**
     * A pendulum on a moving pivot: θ'' = -(g/l) sin θ - c θ' - (a/l) cos θ, where a is the hook's
     * sideways acceleration. g/l is chosen for a swing of about a second, which reads as calm at
     * phone size (a true 1 cm pendulum would buzz).
     */
    private fun stepPendulum(tune: LookTuning, dt: Float, hang: Float) {
        val freedom = tune.fraction(LookParam.LANTERN_SWING).coerceIn(0f, 2f)
        if (dt <= 0f) return
        val ax = (pivotX.velocity - lastPivotVx) / dt
        lastPivotVx = pivotX.velocity
        val drive = -(ax / hang.coerceAtLeast(1f)) * SWING_COUPLING * freedom
        var remaining = dt.coerceAtMost(0.05f)
        while (remaining > 0f) {
            val h = minOf(remaining, 0.004f)
            val acc = -SWING_G * sin(swing) - SWING_DAMPING * swingRate + drive * cos(swing)
            swingRate += acc * h
            swing = (swing + swingRate * h).coerceIn(-MAX_SWING, MAX_SWING)
            if (swing == MAX_SWING || swing == -MAX_SWING) swingRate *= 0.5f
            // The tassel trails the lantern a beat behind.
            val tAcc = -TASSEL_STIFFNESS * (tassel - swing) - TASSEL_DAMPING * tasselRate
            tasselRate += tAcc * h
            tassel += tasselRate * h
            remaining -= h
        }
    }

    private fun paintLantern(canvas: Canvas, tune: LookTuning, alpha: Float, light: Float) {
        if (alpha <= 0.01f || lanternHeight < density * 4f) return
        val a255 = 255f * alpha
        val height = lanternHeight
        val width = height * 0.82f
        val hang = height * HANG
        val px = pivotX.value
        val py = pivotY.value
        val cx = px + sin(swing) * hang
        val cy = py + cos(swing) * hang
        arrowX = cx
        arrowY = cy
        val hue = tune[LookParam.LANTERN_HUE].toFloat()
        val flicker = tune.fraction(LookParam.LANTERN_FLICKER).coerceIn(0f, 2f)
        // A slow, uneven breathing, never a strobe.
        val breathe = 0.5f + 0.25f * sin(time * 2.3f) + 0.25f * sin(time * 3.7f + 1.1f)
        val glowLevel = light * (1f - 0.14f * flicker * breathe)
        val paper = Color.HSVToColor(floatArrayOf(hue, 0.82f, 0.78f))
        val paperDark = Color.HSVToColor(floatArrayOf(hue, 0.9f, 0.34f))
        val warm = Color.HSVToColor(floatArrayOf((hue + 38f) % 360f, 0.55f, 1f))
        val core = Color.rgb(255, 244, 214)

        // The warm light around it.
        val glow = tune.fraction(LookParam.LANTERN_GLOW).coerceIn(0f, 1.5f)
        if (glow > 0f && glowLevel > 0.02f) {
            val r = height * 1.25f
            fillPaint.shader = RadialGradient(
                cx, cy, r,
                intArrayOf(withAlpha(warm, (a255 * 0.34f * glow * glowLevel).roundToInt()), withAlpha(warm, 0)),
                floatArrayOf(0.25f, 1f),
                Shader.TileMode.CLAMP,
            )
            fillPaint.alpha = 255
            canvas.drawCircle(cx, cy, r, fillPaint)
            fillPaint.shader = null
        }

        // The cord from the edge, sagging under its own weight, to the hook.
        path.reset()
        path.moveTo(anchorX, anchorY - hang)
        val sag = density * 10f + hypot(px - anchorX, py - anchorY + hang) * 0.14f
        path.quadTo((anchorX + px) / 2f, (anchorY - hang + py) / 2f + sag, px, py)
        strokePaint.shader = null
        strokePaint.color = Color.rgb(58, 40, 30)
        strokePaint.strokeWidth = density * 1.3f
        strokePaint.alpha = (a255 * 0.9f).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, strokePaint)

        canvas.save()
        canvas.rotate(-Math.toDegrees(swing.toDouble()).toFloat(), px, py)
        canvas.translate(px, py)
        val top = hang - height / 2f
        val bottom = hang + height / 2f
        val capH = height * 0.07f
        // The string from the hook to the top cap.
        strokePaint.strokeWidth = density * 1.1f
        canvas.drawLine(0f, 0f, 0f, top - capH, strokePaint)
        // Its tassel, swinging a beat behind.
        val tasselAmount = tune.fraction(LookParam.LANTERN_TASSEL).coerceIn(0f, 1f)
        if (tasselAmount > 0f) {
            canvas.save()
            canvas.rotate(-Math.toDegrees((tassel - swing).toDouble()).toFloat(), 0f, bottom + capH)
            val len = height * 0.34f * tasselAmount
            strokePaint.color = paperDark
            strokePaint.alpha = (a255 * 0.9f).roundToInt().coerceIn(0, 255)
            strokePaint.strokeWidth = density * 1f
            canvas.drawLine(0f, bottom + capH, 0f, bottom + capH + len * 0.35f, strokePaint)
            strokePaint.color = lift(Color.HSVToColor(floatArrayOf((hue + 30f) % 360f, 0.7f, 0.75f)), 0.1f)
            strokePaint.alpha = (a255 * 0.9f).roundToInt().coerceIn(0, 255)
            strokePaint.strokeWidth = density * 0.9f
            for (s in -2..2) {
                canvas.drawLine(0f, bottom + capH + len * 0.35f, s * len * 0.07f, bottom + capH + len, strokePaint)
            }
            canvas.restore()
        }
        // The paper body, lit from the candle inside.
        rect.set(-width / 2f, top, width / 2f, bottom)
        val lit = glowLevel.coerceIn(0f, 1f)
        fillPaint.shader = RadialGradient(
            0f, hang + height * 0.08f, width * 0.62f,
            intArrayOf(blend(paper, core, 0.75f * lit), blend(paper, warm, 0.45f * lit), blend(paperDark, paper, 0.35f * lit)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = a255.roundToInt().coerceIn(0, 255)
        canvas.drawOval(rect, fillPaint)
        fillPaint.shader = null
        // The ribs: curved lines round the body, so it reads as round.
        ribPath.reset()
        for (k in -3..3) {
            if (k == 0) continue
            val m = width / 2f * sin(k * PI.toFloat() / 8f)
            val end = m * 0.42f
            ribPath.moveTo(end, top + height * 0.04f)
            ribPath.quadTo(2f * m - end, hang, end, bottom - height * 0.04f)
        }
        ribPath.moveTo(0f, top + height * 0.02f)
        ribPath.lineTo(0f, bottom - height * 0.02f)
        for (r in intArrayOf(-1, 1)) {
            val y = hang + r * height * 0.22f
            val half = width / 2f * 0.9f
            ribPath.moveTo(-half, y)
            ribPath.quadTo(0f, y + height * 0.05f, half, y)
        }
        strokePaint.color = paperDark
        strokePaint.strokeWidth = density * 0.9f
        strokePaint.alpha = (a255 * 0.4f).roundToInt().coerceIn(0, 255)
        canvas.drawPath(ribPath, strokePaint)
        strokePaint.alpha = (a255 * 0.7f).roundToInt().coerceIn(0, 255)
        canvas.drawOval(rect, strokePaint)
        // Dark lacquered caps top and bottom.
        fillPaint.color = Color.rgb(40, 28, 24)
        fillPaint.alpha = a255.roundToInt().coerceIn(0, 255)
        rect.set(-width * 0.24f, top - capH, width * 0.24f, top + capH * 0.6f)
        canvas.drawRoundRect(rect, capH * 0.5f, capH * 0.5f, fillPaint)
        rect.set(-width * 0.24f, bottom - capH * 0.6f, width * 0.24f, bottom + capH)
        canvas.drawRoundRect(rect, capH * 0.5f, capH * 0.5f, fillPaint)
        canvas.restore()
    }

    // ---------------------------------------------------------------------------------------------
    // Shared pieces

    private fun drawArrow(
        canvas: Canvas,
        color: Int,
        x: Float,
        y: Float,
        vx: Float,
        vy: Float,
        scale: Float,
        alpha: Int,
        isLong: Boolean,
        longStartedAt: Long,
        now: Long,
    ) {
        if (scale <= 0.05f || alpha <= 0) return
        val length = density * 18f * scale
        val longProgress = if (longStartedAt > 0L) ((now - longStartedAt) / 105f).coerceIn(0f, 1f) else 1f
        val luminance = (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f
        val halo = if (luminance < 0.5f) Color.WHITE else Color.BLACK
        for (pass in 0 until 2) {
            arrowPaint.color = if (pass == 0) halo else color
            arrowPaint.strokeWidth = density * if (pass == 0) 6.5f else 2.7f
            arrowPaint.alpha = if (pass == 0) (alpha * 0.32f).roundToInt() else alpha.coerceIn(0, 255)
            drawArrowStroke(
                canvas = canvas,
                paint = arrowPaint,
                isLong = isLong,
                tipX = x + vx * length / 2f,
                tipY = y + vy * length / 2f,
                tailX = x - vx * length / 2f,
                tailY = y - vy * length / 2f,
                vx = vx,
                vy = vy,
                perpendicularX = -vy,
                perpendicularY = vx,
                headLength = density * 6.8f * scale,
                headWidth = density * 5.5f * scale,
                longChevronProgress = longProgress * longProgress * (3f - 2f * longProgress),
            )
        }
    }

    private fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private fun blend(from: Int, to: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        fun channel(x: Int, y: Int) = (x + (y - x) * t).roundToInt().coerceIn(0, 255)
        return Color.rgb(
            channel(Color.red(from), Color.red(to)),
            channel(Color.green(from), Color.green(to)),
            channel(Color.blue(from), Color.blue(to)),
        )
    }

    private companion object {
        const val REACH = 0.92f
        const val FULL_AT_DP = 70f

        /** From the hook to the lantern's middle, in lantern heights. */
        const val HANG = 0.72f
        const val SWING_G = 45f
        const val SWING_DAMPING = 2.4f
        const val SWING_COUPLING = 0.35f
        const val MAX_SWING = 1.1f
        const val TASSEL_STIFFNESS = 70f
        const val TASSEL_DAMPING = 5f
        const val LANTERN_FINALE_MILLIS = 900L
    }
}
