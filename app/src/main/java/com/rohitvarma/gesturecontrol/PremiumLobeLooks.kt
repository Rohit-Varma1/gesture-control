package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Orb: a product-grade lobe look with one solid, weighty body. A glass sphere is drawn out of the
 * edge on a liquid neck, colours flowing and sloshing inside it, lit with a rim, a highlight and a
 * contact shadow. It moves on springs with a little overshoot so it feels heavy. Gradients and
 * paths only, never blurs; nothing is thrown off at the end.
 */
internal class PremiumLobeLooks(private val density: Float) {
    private enum class Finale { ORB }

    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    /** The lobe view's width; set on each draw. */
    var viewWidth = Float.MAX_VALUE

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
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
    private val orbPath = Path()
    private val neckPath = Path()
    private val bodyPath = Path()
    private val matrix = Matrix()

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

    // Where the look is anchored on the edge, held through the release.
    private var anchorX = 0f
    private var anchorY = 0f
    private var inward = 1f

    fun reset() {
        finale = null
        orbFresh = true
    }

    fun draw(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        if (t.live && finale != null) finale = null
        time += frameSeconds
        when (t.look) {
            LobeLook.ORB -> drawOrb(canvas, t, f, now)
            else -> Unit
        }
    }

    fun finaleActive(now: Long): Boolean {
        val kind = finale ?: return false
        val age = now - finaleStartedAt
        val alive = when (kind) {
            Finale.ORB -> age < ORB_FINALE_MILLIS * finishOf(LookParam.ORB_FINISH)
        }
        if (!alive) finale = null
        return alive
    }

    fun drawFinale(canvas: Canvas, now: Long) {
        val age = (now - finaleStartedAt).toFloat()
        when (finale) {
            Finale.ORB -> drawOrbRelease(canvas, age, now)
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
    // Orb

    private var orbFresh = true
    private val orbX = FeedbackSpring()
    private val orbY = FeedbackSpring()
    private val sloshX = FeedbackSpring()
    private val sloshY = FeedbackSpring()
    private var orbRadius = 0f
    private var flowPhase = 0f
    private var capOrbX = 0f
    private var capOrbY = 0f

    /**
     * Orb: a heavy glass sphere a little past the thumb, joined to the edge by a liquid neck that
     * thins as it is drawn further out. It rides on a soft spring, so it lags, overshoots a touch
     * and squashes slightly along its motion. Inside, a few colours drift slowly and slosh against
     * its movement like liquid. The glass is darker at its edge, rim-lit from above, with a soft
     * highlight and a contact shadow under it. On release the edge draws it back in along its
     * neck and it fades.
     */
    private fun drawOrb(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        val tune = t.tuning
        val reach = reach(f)
        if (!t.live && f.succeeded) {
            if (f.justReleased) {
                startFinale(Finale.ORB, t, f, now)
                capOrbX = orbX.value
                capOrbY = orbY.value
            }
            return
        }
        val grow = smooth(f.shapeDepth / (density * FULL_AT_DP))
        orbRadius = (density * 34f + reach * 0.17f) * tune.fraction(LookParam.ORB_SIZE) * (0.4f + 0.6f * grow)
        anchorX = f.edgeX
        anchorY = f.center
        inward = f.inwardSign
        val along = max(reach, orbRadius * 1.25f)
        val targetX = f.edgeX + f.vx * along
        val targetY = f.center + f.vy * along
        if (orbFresh) {
            orbX.snapTo(f.edgeX + f.inwardSign * orbRadius * 0.3f)
            orbY.snapTo(f.center)
            sloshX.snapTo(0f)
            sloshY.snapTo(0f)
            orbFresh = false
        }
        val k = t.feel.stiffnessScale
        orbX.step(targetX, 260f * k, 0.72f, frameSeconds)
        orbY.step(targetY, 260f * k, 0.72f, frameSeconds)
        stepSlosh(frameSeconds)
        flowPhase += frameSeconds * tune.fraction(LookParam.ORB_FLOW) * (if (t.isLong) 1.6f else 1f)
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        paintOrb(canvas, tune, orbX.value, orbY.value, orbRadius, orbX.velocity, orbY.velocity, tune.fraction(LookParam.ORB_NECK), alpha)
        drawArrow(canvas, t.arrowColor, arrowX, arrowY, f.vx, f.vy, f.visibility * f.arrowRetract, (255f * alpha * f.arrowRetract).roundToInt(), t.isLong, t.longStartedAtMillis, now)
    }

    /** Released: drawn back to the edge along its neck (Draw back), shrinking a little, and fading. */
    private fun drawOrbRelease(canvas: Canvas, elapsed: Float, now: Long) {
        val tune = capTuning
        val finish = finishOf(LookParam.ORB_FINISH)
        val age = elapsed / finish
        val p = (age / ORB_FINALE_MILLIS).coerceIn(0f, 1f)
        val back = tune.fraction(LookParam.ORB_RETURN).coerceIn(0f, 1f)
        val e = smooth(p)
        val homeX = anchorX + inward * orbRadius * 0.2f
        val x = capOrbX + (homeX - capOrbX) * back * e
        val y = capOrbY + (anchorY - capOrbY) * back * e
        val radius = orbRadius * (1f - (0.1f + 0.35f * back) * e)
        flowPhase += frameSeconds / finish * tune.fraction(LookParam.ORB_FLOW)
        stepSlosh(frameSeconds / finish)
        // The neck swells back as the orb sinks into the edge, like liquid rejoining.
        val neck = (tune.fraction(LookParam.ORB_NECK) * (1f + 0.6f * back * e)).coerceAtMost(1f)
        paintOrb(canvas, tune, x, y, radius, 0f, 0f, neck, 1f - smooth((p - 0.6f) / 0.4f))
        val arrowFade = (1f - age / 160f).coerceIn(0f, 1f)
        if (arrowFade > 0f) drawArrow(canvas, capArrow, arrowX, arrowY, capVx, capVy, arrowFade, (255f * arrowFade).roundToInt(), capLong, 0L, now)
    }

    /** The liquid inside lags behind the glass: it sloshes against the orb's motion and settles. */
    private fun stepSlosh(dt: Float) {
        val speed = density * 1400f
        sloshX.step((-orbX.velocity / speed).coerceIn(-0.4f, 0.4f), 90f, 0.45f, dt)
        sloshY.step((-orbY.velocity / speed).coerceIn(-0.4f, 0.4f), 90f, 0.45f, dt)
    }

    private fun paintOrb(
        canvas: Canvas,
        tune: LookTuning,
        cx: Float,
        cy: Float,
        radius: Float,
        vx: Float,
        vy: Float,
        neck: Float,
        alpha: Float,
    ) {
        if (alpha <= 0.01f || radius < density * 3f) return
        arrowX = cx
        arrowY = cy
        val a255 = 255f * alpha
        val hue = tune[LookParam.ORB_HUE].toFloat()
        val spread = tune[LookParam.ORB_SPREAD].toFloat()
        val main = Color.HSVToColor(floatArrayOf(hue, 0.7f, 1f))

        // The glass, squashed a touch along its motion, joined to the edge by its neck.
        val speed = (hypot(vx, vy) / (density * 2600f)).coerceIn(0f, 0.12f)
        orbPath.reset()
        orbPath.addCircle(cx, cy, radius, Path.Direction.CW)
        if (speed > 0.005f) {
            val deg = Math.toDegrees(atan2(vy, vx).toDouble()).toFloat()
            matrix.reset()
            matrix.postRotate(-deg, cx, cy)
            matrix.postScale(1f + speed, 1f / (1f + speed), cx, cy)
            matrix.postRotate(deg, cx, cy)
            orbPath.transform(matrix)
        }
        bodyPath.set(orbPath)
        if (neck > 0.01f) {
            buildNeck(cx, cy, radius, neck)
            bodyPath.op(neckPath, Path.Op.UNION)
        }

        // A soft contact shadow under it, and its light on what is around it.
        canvas.save()
        canvas.translate(cx, cy + radius * 0.95f)
        canvas.scale(1f, 0.28f)
        fillPaint.shader = RadialGradient(
            0f, 0f, radius * 1.05f,
            intArrayOf(argb(a255 * 0.34f, 0, 0, 0), argb(0f, 0, 0, 0)),
            null, Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawCircle(0f, 0f, radius * 1.05f, fillPaint)
        canvas.restore()
        val glow = tune.fraction(LookParam.ORB_GLOW).coerceIn(0f, 1.5f)
        if (glow > 0f) {
            fillPaint.shader = RadialGradient(
                cx, cy, radius * 1.75f,
                intArrayOf(withAlpha(main, (a255 * 0.26f * glow).roundToInt()), withAlpha(main, 0)),
                floatArrayOf(0.5f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, radius * 1.75f, fillPaint)
        }

        // Deep tinted glass, lit from the upper left.
        fillPaint.shader = RadialGradient(
            cx - radius * 0.25f, cy - radius * 0.3f, radius * 1.45f,
            intArrayOf(
                Color.HSVToColor(floatArrayOf(hue, 0.5f, 0.32f)),
                Color.HSVToColor(floatArrayOf(hue, 0.6f, 0.14f)),
                Color.HSVToColor(floatArrayOf(hue, 0.6f, 0.06f)),
            ),
            floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = a255.roundToInt().coerceIn(0, 255)
        canvas.drawPath(bodyPath, fillPaint)

        canvas.save()
        canvas.clipPath(bodyPath)
        // The neck carries the orb's colour back to the edge, fainter toward it.
        if (neck > 0.01f) {
            blobPaint.shader = LinearGradient(
                anchorX, anchorY, cx, cy,
                intArrayOf(withAlpha(main, (a255 * 0.18f).roundToInt()), withAlpha(main, (a255 * 0.5f).roundToInt())),
                null, Shader.TileMode.CLAMP,
            )
            neckPath.op(orbPath, Path.Op.DIFFERENCE)
            canvas.drawPath(neckPath, blobPaint)
        }
        // Colours drifting inside, sloshing against its motion.
        for (b in 0 until 3) {
            val blobHue = (hue + spread * (b - 1) + 360f) % 360f
            val turn = flowPhase * (0.55f + 0.22f * b) * 2f * PI.toFloat() * 0.35f + b * 2.1f
            val bx = cx + radius * (0.34f * cos(turn) + sloshX.value)
            val by = cy + radius * (0.34f * sin(turn * 0.9f + b) + sloshY.value)
            val color = Color.HSVToColor(floatArrayOf(blobHue, 0.72f, 1f))
            blobPaint.shader = RadialGradient(
                bx, by, radius * 0.8f,
                intArrayOf(withAlpha(color, (a255 * 0.72f).roundToInt()), withAlpha(color, 0)),
                null, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(bx, by, radius * 0.8f, blobPaint)
        }
        // Darker toward its edge, so it reads as a sphere, not a disc.
        fillPaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(argb(0f, 0, 0, 0), argb(a255 * 0.5f, 0, 0, 0)),
            floatArrayOf(0.6f, 1f), Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawPath(orbPath, fillPaint)
        canvas.restore()

        // Rim light from above, and a coloured bounce along the bottom.
        strokePaint.color = Color.WHITE
        strokePaint.shader = LinearGradient(
            cx, cy - radius, cx, cy + radius,
            intArrayOf(argb(a255 * 0.7f, 255, 255, 255), argb(a255 * 0.08f, 255, 255, 255), withAlpha(main, (a255 * 0.5f).roundToInt())),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        strokePaint.strokeWidth = density * 1.3f
        canvas.drawPath(orbPath, strokePaint)
        strokePaint.shader = null
        // A soft window highlight, and a small sharp glint.
        canvas.save()
        canvas.translate(cx - radius * 0.3f, cy - radius * 0.45f)
        canvas.rotate(-28f)
        canvas.scale(1f, 0.52f)
        fillPaint.shader = RadialGradient(
            0f, 0f, radius * 0.36f,
            intArrayOf(argb(a255 * 0.55f, 255, 255, 255), argb(0f, 255, 255, 255)),
            null, Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(0f, 0f, radius * 0.36f, fillPaint)
        canvas.restore()
        fillPaint.shader = null
        fillPaint.color = Color.WHITE
        fillPaint.alpha = (a255 * 0.8f).roundToInt().coerceIn(0, 255)
        canvas.drawCircle(cx - radius * 0.46f, cy - radius * 0.46f, radius * 0.05f, fillPaint)
    }

    /**
     * The liquid neck into [neckPath]: wide where it meets the edge, pinching toward its middle
     * the further the orb is drawn out, and flaring again into the orb.
     */
    private fun buildNeck(cx: Float, cy: Float, radius: Float, neck: Float) {
        val ax = anchorX - inward * density * 2f
        val ay = anchorY
        val d = hypot(cx - ax, cy - ay).coerceAtLeast(1f)
        val ux = (cx - ax) / d
        val uy = (cy - ay) / d
        var nx = -uy
        var ny = ux
        if (ny > 0f) {
            nx = -nx
            ny = -ny
        }
        val base = radius * (0.25f + 0.5f * neck)
        // Pinched in the middle, more so the further the orb is drawn out, like a stretched drop.
        val waist = radius * (0.05f + 0.32f * neck) * (1.3f * radius / d).coerceIn(0.35f, 1f)
        val mx = ax + ux * d * 0.45f
        val my = ay + uy * d * 0.45f
        val reachIn = d * 0.2f
        val t1x = cx + nx * radius * 0.75f - ux * radius * 0.42f
        val t1y = cy + ny * radius * 0.75f - uy * radius * 0.42f
        val t2x = cx - nx * radius * 0.75f - ux * radius * 0.42f
        val t2y = cy - ny * radius * 0.75f - uy * radius * 0.42f
        neckPath.reset()
        neckPath.moveTo(ax, ay - base)
        neckPath.cubicTo(ax + inward * reachIn, ay - base, mx + nx * waist - ux * reachIn, my + ny * waist - uy * reachIn, mx + nx * waist, my + ny * waist)
        neckPath.cubicTo(mx + nx * waist + ux * reachIn, my + ny * waist + uy * reachIn, t1x - ux * radius * 0.35f, t1y - uy * radius * 0.35f, t1x, t1y)
        neckPath.lineTo(cx, cy)
        neckPath.lineTo(t2x, t2y)
        neckPath.cubicTo(t2x - ux * radius * 0.35f, t2y - uy * radius * 0.35f, mx - nx * waist + ux * reachIn, my - ny * waist + uy * reachIn, mx - nx * waist, my - ny * waist)
        neckPath.cubicTo(mx - nx * waist - ux * reachIn, my - ny * waist - uy * reachIn, ax + inward * reachIn, ay + base, ax, ay + base)
        neckPath.close()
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

    private fun argb(alpha: Float, r: Int, g: Int, b: Int): Int = Color.argb(alpha.roundToInt().coerceIn(0, 255), r, g, b)

    private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private companion object {
        const val REACH = 0.92f
        const val FULL_AT_DP = 70f

        const val ORB_FINALE_MILLIS = 700L
    }
}
