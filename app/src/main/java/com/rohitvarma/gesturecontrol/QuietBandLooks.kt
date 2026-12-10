package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Spirit level, Quicksilver, Cable car, Drape and Frosted rail: quiet up/down looks without flash
 * or glitter, meant to be seen on every swipe. Each is a steady channel the same width from where
 * the swipe began to a little past the thumb, made of one material (glass, liquid metal, cloth)
 * with one weighty thing moving in it on real springs. Colour is muted: one Colour dial and its
 * strength, which at 0 leaves the look grey. Like [CalmBandLooks] they keep their whole channel
 * after release ([KeptBand]), settle in plain sight and fade out as one. Paths, strokes and
 * gradients only; nothing is thrown off.
 */
/** Where Frosted rail's light takes its colour, in [LookParam.FROST_SOURCE] order. */
internal val FROST_SOURCES = listOf("My colour", "App colour")

internal class QuietBandLooks(private val density: Float) {
    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    private var heldDirection = 1f
    private var fresh = true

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
    private val channelPath = Path()
    private val rect = RectF()
    private val hsv = FloatArray(3)

    // The frame every look shares, set at the top of draw().
    private var edgeX = 0f
    private var inward = 1f
    private var w = 0f
    private var tip = 0f
    private var start = 0f
    private var head = 0f
    private var dir = 1f
    private var lo = 0f
    private var hi = 0f
    private var released = false
    private var releaseAge = -1f
    private var finish = 1f
    private var a = 0f
    private var time = 0f
    private var dt = 0f
    private var tuning = LookTuning()
    private var appColor = 0

    /** The end of the channel where the swipe began, and the end past the thumb. */
    private val tailEnd get() = if (dir > 0f) lo else hi
    private val headEnd get() = if (dir > 0f) hi else lo

    fun reset() {
        fresh = true
    }

    fun draw(
        canvas: Canvas,
        t: LobeTargets,
        edgeX: Float,
        inward: Float,
        tailY: Float,
        tipY: Float,
        direction: Float,
        releaseAge: Float,
        visibility: Float,
        now: Long,
    ) {
        if (releaseAge < 0f) heldDirection = direction
        dir = heldDirection
        this.edgeX = edgeX
        this.inward = inward
        this.releaseAge = releaseAge
        tuning = t.tuning
        appColor = t.appColor
        w = density * t.feel.edgeBandWidthDp * WIDTH_SCALE
        tip = tipY
        head = tipY + dir * w * LEAD
        start = tailY - dir * w * 0.2f
        released = releaseAge >= 0f && !t.cancelled
        finish = t.bandFinish.coerceAtLeast(0.1f)
        val remaining = if (released) KeptBand.remaining(releaseAge, finish) else 1f
        a = 255f * visibility * remaining
        // Finish length slows everything that plays after release, not only its clock.
        dt = if (released) frameSeconds / finish else frameSeconds
        time += dt
        buildChannel()
        when (t.bandLook) {
            BandLook.SPIRIT_LEVEL -> drawSpiritLevel(canvas)
            BandLook.QUICKSILVER -> drawQuicksilver(canvas)
            BandLook.CABLE_CAR -> drawCableCar(canvas)
            BandLook.DRAPE -> drawDrape(canvas)
            BandLook.FROSTED_RAIL -> drawFrostedRail(canvas)
            else -> Unit
        }
        fresh = false
        drawArrow(canvas, t, x(0.5f), head + dir * w * 0.1f, dir, visibility * remaining, now)
    }

    /** The channel's steady outline: a half-capsule hugging the edge, round at both ends. */
    private fun buildChannel() {
        lo = min(start, head)
        hi = max(start, head)
        val shortest = w * 1.8f
        if (hi - lo < shortest) {
            val middle = (lo + hi) / 2f
            lo = middle - shortest / 2f
            hi = middle + shortest / 2f
        }
        rect.set(edgeX - w, lo, edgeX + w, hi)
        channelPath.reset()
        channelPath.addRoundRect(rect, w * 0.85f, w * 0.85f, Path.Direction.CW)
    }

    /** Fills the channel, from [edge] at the screen edge through [middle] to [inner] at its rim. */
    private fun fillChannel(canvas: Canvas, edge: Int, middle: Int, inner: Int) {
        fillPaint.shader = LinearGradient(
            edgeX, 0f, edgeX + inward * w, 0f,
            intArrayOf(edge, middle, inner),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawPath(channelPath, fillPaint)
        fillPaint.shader = null
    }

    /** A glass tube's light: a fine bright line near the rim, a soft band beside it, and its outline. */
    private fun drawGlass(canvas: Canvas, strength: Float) {
        if (strength <= 0f) return
        canvas.save()
        canvas.clipPath(channelPath)
        fillPaint.shader = LinearGradient(
            x(0.6f), 0f, x(0.8f), 0f,
            intArrayOf(argb(0f, 255, 255, 255), argb(a * 0.14f * strength, 255, 255, 255), argb(0f, 255, 255, 255)),
            null,
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        rect.set(min(x(0.6f), x(0.8f)), lo, max(x(0.6f), x(0.8f)), hi)
        canvas.drawRect(rect, fillPaint)
        fillPaint.shader = null
        canvas.restore()
        strokePaint.shader = null
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = density * 1.4f
        strokePaint.alpha = alpha(a * 0.42f * strength)
        val inset = w * 0.6f
        if (hi - lo > inset * 2f) canvas.drawLine(x(0.87f), lo + inset, x(0.87f), hi - inset, strokePaint)
        strokePaint.color = Color.rgb(30, 34, 42)
        strokePaint.strokeWidth = density * 1.1f
        strokePaint.alpha = alpha(a * 0.45f)
        canvas.drawPath(channelPath, strokePaint)
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = density * 0.7f
        strokePaint.alpha = alpha(a * 0.2f * strength)
        canvas.drawPath(channelPath, strokePaint)
    }

    // ---------------------------------------------------------------------------------------------
    // Spirit level

    private val bubble = FeedbackSpring()
    private val bubbleStretch = FeedbackSpring(1f)

    /**
     * Spirit level: the channel is a glass vial of pale liquid with one big air bubble just past the
     * thumb. The bubble is on a spring, so it lags a fast swipe, stretches long while it moves,
     * then overshoots and rocks to rest where you let go, its outline wobbling as it settles.
     */
    private fun drawSpiritLevel(canvas: Canvas) {
        val hue = tuning[LookParam.SPIRIT_HUE].toFloat()
        val tint = tuning.fraction(LookParam.SPIRIT_TINT).coerceIn(0f, 1f)
        val size = tuning.fraction(LookParam.SPIRIT_SIZE).coerceIn(0.6f, 1.6f)
        val wobble = tuning.fraction(LookParam.SPIRIT_WOBBLE).coerceIn(0f, 2f)
        val target = tip + dir * w * 0.3f
        if (fresh) {
            bubble.snapTo(target)
            bubbleStretch.snapTo(1f)
        }
        bubble.step(target, 380f, (1f - 0.33f * wobble).coerceIn(0.32f, 1f), dt)
        val speed = (abs(bubble.velocity) / (density * 1400f)).coerceAtMost(1f)
        bubbleStretch.step(1f + 0.45f * speed, 420f, (1f - 0.3f * wobble).coerceIn(0.3f, 1f), dt)
        if (a <= 2f) return

        val stretch = bubbleStretch.value.coerceIn(0.75f, 1.6f)
        val half = w * 0.62f * size * stretch
        val across = (w * 0.56f * size / sqrt(stretch)).coerceAtMost(w * 0.78f)
        val cy = clampSafe(bubble.value, lo + half + w * 0.1f, hi - half - w * 0.1f)
        val bx = x(0.56f)

        // The liquid, deeper toward the edge.
        fillChannel(canvas, shade(0.34f, hue, tint, a * 0.92f), shade(0.6f, hue, tint, a * 0.9f), shade(0.48f, hue, tint, a * 0.9f))
        canvas.save()
        canvas.clipPath(channelPath)
        rect.set(bx - across / 2f, cy - half, bx + across / 2f, cy + half)
        // Darker liquid hugging the bubble, where the light bends around it.
        strokePaint.shader = null
        strokePaint.color = shade(0.16f, hue, tint, 1f)
        strokePaint.strokeWidth = density * 4f
        strokePaint.alpha = alpha(a * 0.16f)
        canvas.drawOval(rect, strokePaint)
        // The air, lighter toward the rim.
        fillPaint.shader = LinearGradient(
            bx - inward * across / 2f, 0f, bx + inward * across / 2f, 0f,
            intArrayOf(shade(0.62f, hue, tint * 0.5f, a), shade(0.9f, hue, tint * 0.4f, a), shade(0.98f, hue, tint * 0.2f, a)),
            null,
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawOval(rect, fillPaint)
        fillPaint.shader = null
        // Its meniscus: a dark ring, and a fine bright ring just inside it.
        strokePaint.color = shade(0.2f, hue, tint, 1f)
        strokePaint.strokeWidth = density * 1.4f
        strokePaint.alpha = alpha(a * 0.6f)
        canvas.drawOval(rect, strokePaint)
        rect.inset(density * 1.8f, density * 1.8f)
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = density * 0.9f
        strokePaint.alpha = alpha(a * 0.4f)
        if (rect.width() > 0f && rect.height() > 0f) canvas.drawOval(rect, strokePaint)
        // A soft highlight on its upper rim side.
        val hx = bx + inward * across * 0.2f
        rect.set(hx - across * 0.09f, cy - half * 0.72f, hx + across * 0.09f, cy - half * 0.08f)
        fillPaint.color = Color.WHITE
        fillPaint.alpha = alpha(a * 0.65f)
        canvas.drawOval(rect, fillPaint)
        canvas.restore()
        drawGlass(canvas, 1f)
    }

    // ---------------------------------------------------------------------------------------------
    // Quicksilver

    private val silverFront = FeedbackSpring()
    private val silverDome = FeedbackSpring()
    private var silverReleaseFront = Float.NaN

    /**
     * Quicksilver: a smoked glass tube that fills with liquid metal from where the swipe began to
     * just past the thumb. The column's rounded front is on a spring: it surges ahead of a fast
     * swipe, its dome bulging, then wobbles still when you let go and slowly drains back toward
     * the start while the tube fades.
     */
    private fun drawQuicksilver(canvas: Canvas) {
        val hue = tuning[LookParam.QS_HUE].toFloat()
        val tint = tuning.fraction(LookParam.QS_TINT).coerceIn(0f, 1f)
        val shine = tuning.fraction(LookParam.QS_SHINE).coerceIn(0f, 1.5f)
        val wobble = tuning.fraction(LookParam.QS_WOBBLE).coerceIn(0f, 2f)
        val drain = tuning.fraction(LookParam.QS_DRAIN).coerceIn(0f, 1f)
        val back = tailEnd + dir * w * 0.14f
        val shortest = back + dir * w * 0.9f
        var target = tip + dir * w * 0.3f
        if (fresh) {
            silverFront.snapTo(target)
            silverDome.snapTo(w * 0.3f)
            silverReleaseFront = Float.NaN
        }
        if (released) {
            if (silverReleaseFront.isNaN()) silverReleaseFront = target
            val p = smooth(releaseAge / KeptBand.millis(finish))
            target = silverReleaseFront + (shortest - silverReleaseFront) * drain * p
        }
        silverFront.step(target, 420f, (1f - 0.3f * wobble).coerceIn(0.35f, 1f), dt)
        val surge = (silverFront.velocity * dir / (density * 1500f)).coerceIn(-1f, 1f)
        silverDome.step(w * (0.3f + 0.22f * surge * (0.5f + 0.5f * wobble)), 520f, (1f - 0.35f * wobble).coerceIn(0.3f, 1f), dt)
        if (a <= 2f) return

        // Smoked glass, so the whole tube shows even where the metal hasn't reached.
        fillChannel(canvas, shade(0.12f, hue, 0f, a * 0.42f), shade(0.2f, hue, 0f, a * 0.34f), shade(0.16f, hue, 0f, a * 0.4f))

        val xa = x(0.14f)
        val xb = x(0.86f)
        val xL = min(xa, xb)
        val xR = max(xa, xb)
        val hw = (xR - xL) / 2f
        val cx = (xL + xR) / 2f
        val front = clampAlong(silverFront.value, shortest, headEnd - dir * w * 0.12f)
        val dome = silverDome.value.coerceIn(hw * 0.25f, hw * 1.25f)
        var bodyEnd = front - dir * dome
        if ((bodyEnd - back) * dir < hw) bodyEnd = back + dir * hw
        path.reset()
        path.moveTo(xL, bodyEnd)
        path.lineTo(xL, back + dir * hw)
        path.quadTo(xL, back, cx, back)
        path.quadTo(xR, back, xR, back + dir * hw)
        path.lineTo(xR, bodyEnd)
        path.cubicTo(xR, bodyEnd + dir * dome * 0.6f, cx + hw * 0.6f, front, cx, front)
        path.cubicTo(cx - hw * 0.6f, front, xL, bodyEnd + dir * dome * 0.6f, xL, bodyEnd)
        path.close()
        // A polished cylinder: dark edges, a bright band, a darker core and a second soft band.
        val colors = IntArray(CHROME_LEVELS.size) { i ->
            val level = (0.45f + (CHROME_LEVELS[i] - 0.45f) * shine).coerceIn(0.04f, 1f)
            shade(level, hue, tint, a)
        }
        fillPaint.shader = LinearGradient(xa, 0f, xb, 0f, colors, CHROME_STOPS, Shader.TileMode.CLAMP)
        fillPaint.alpha = 255
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
        strokePaint.shader = null
        strokePaint.color = shade(0.12f, hue, tint, 1f)
        strokePaint.strokeWidth = density * 0.8f
        strokePaint.alpha = alpha(a * 0.5f)
        canvas.drawPath(path, strokePaint)
        drawGlass(canvas, 1f)
    }

    // ---------------------------------------------------------------------------------------------
    // Cable car

    private val carPivot = FeedbackSpring()
    private var carReleasePivot = Float.NaN
    private var carLastVelocity = 0f
    private var carSwing = 0f
    private var carSwingRate = 0f
    private var carDistance = 0f
    private var carLastPivot = 0f

    /**
     * Cable car: a cable runs along the channel's inner side over a misty valley, and a cabin rides
     * it just past the thumb, hanging toward the edge. The cabin is a real pendulum on a moving
     * grip: starting off it swings back, stopping it swings forward, and on release it glides on
     * a little and rocks to rest. Distant ridges slide by as it travels.
     */
    private fun drawCableCar(canvas: Canvas) {
        val hue = tuning[LookParam.CABLE_HUE].toFloat()
        val tint = tuning.fraction(LookParam.CABLE_TINT).coerceIn(0f, 1f)
        val size = tuning.fraction(LookParam.CABLE_SIZE).coerceIn(0.6f, 1.6f)
        val freedom = tuning.fraction(LookParam.CABLE_SWING).coerceIn(0f, 2f)
        val glide = tuning.fraction(LookParam.CABLE_GLIDE).coerceIn(0f, 2f)
        val hang = w * 0.16f * min(size, 1.1f)
        val depth = w * 0.6f * min(size, 1.1f)
        val length = w * 0.95f * size
        var target = tip + dir * w * 0.25f
        if (fresh) {
            carPivot.snapTo(target)
            carReleasePivot = Float.NaN
            carLastVelocity = 0f
            carSwing = 0f
            carSwingRate = 0f
            carDistance = 0f
            carLastPivot = target
        }
        if (released) {
            if (carReleasePivot.isNaN()) carReleasePivot = carPivot.value
            target = carReleasePivot + dir * w * 0.5f * glide * easeOut(releaseAge / KeptBand.millis(finish) * 1.6f)
        }
        carPivot.step(target, 200f, 0.9f, dt)
        carDistance += abs(carPivot.value - carLastPivot)
        carLastPivot = carPivot.value
        stepCarSwing(hang + depth / 2f, freedom)
        if (a <= 2f) return

        // Misty valley air: darker at the edge (the valley floor), paler up by the cable.
        fillChannel(canvas, shade(0.3f, 215f, 0.22f, a * 0.92f), shade(0.55f, 215f, 0.16f, a * 0.9f), shade(0.66f, 215f, 0.12f, a * 0.88f))
        canvas.save()
        canvas.clipPath(channelPath)
        drawRidges(canvas)
        canvas.restore()
        // The cable.
        val cableX = x(0.88f)
        strokePaint.shader = null
        strokePaint.color = Color.rgb(38, 42, 50)
        strokePaint.strokeWidth = density * 1.5f
        strokePaint.alpha = alpha(a * 0.85f)
        canvas.drawLine(cableX, lo + w * 0.3f, cableX, hi - w * 0.3f, strokePaint)

        val py = clampSafe(carPivot.value, lo + length * 0.6f, hi - length * 0.6f)
        // Its shadow on the valley floor.
        rect.set(min(x(0.02f), x(0.13f)), py - length * 0.55f, max(x(0.02f), x(0.13f)), py + length * 0.55f)
        fillPaint.shader = null
        fillPaint.color = Color.BLACK
        fillPaint.alpha = alpha(a * 0.2f * (1f - 0.5f * abs(carSwing)))
        canvas.drawOval(rect, fillPaint)

        // The cabin, drawn hanging straight toward the edge, then turned by its swing about the grip.
        canvas.save()
        canvas.rotate(Math.toDegrees((-inward * carSwing).toDouble()).toFloat(), cableX, py)
        val out = -inward
        val roof = cableX + out * hang
        val floor = cableX + out * (hang + depth)
        // The hanger arm.
        strokePaint.color = Color.rgb(46, 50, 58)
        strokePaint.strokeWidth = density * 1.8f
        strokePaint.alpha = alpha(a)
        canvas.drawLine(cableX, py, roof, py, strokePaint)
        canvas.drawLine(roof, py - length * 0.2f, roof, py + length * 0.2f, strokePaint)
        // The body, lit from the sky side.
        rect.set(min(roof, floor), py - length / 2f, max(roof, floor), py + length / 2f)
        val corner = w * 0.12f * size
        fillPaint.shader = LinearGradient(
            roof, 0f, floor, 0f,
            intArrayOf(shade(0.8f, hue, tint, a), shade(0.62f, hue, tint, a), shade(0.44f, hue, tint, a)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawRoundRect(rect, corner, corner, fillPaint)
        fillPaint.shader = null
        // A darker roof cap.
        val capEnd = roof + out * depth * 0.1f
        rect.set(min(roof, capEnd), py - length / 2f + corner * 0.3f, max(roof, capEnd), py + length / 2f - corner * 0.3f)
        fillPaint.color = shade(0.28f, hue, tint, 1f)
        fillPaint.alpha = alpha(a * 0.9f)
        canvas.drawRoundRect(rect, corner * 0.5f, corner * 0.5f, fillPaint)
        // Two dark glass windows with a soft reflection across them.
        val winTop = roof + out * depth * 0.2f
        val winBottom = roof + out * depth * 0.56f
        val paneGap = length * 0.05f
        val paneEnd = length / 2f - length * 0.12f
        for (side in intArrayOf(-1, 1)) {
            val y0 = py + side * paneGap
            val y1 = py + side * paneEnd
            rect.set(min(winTop, winBottom), min(y0, y1), max(winTop, winBottom), max(y0, y1))
            fillPaint.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(argb(a * 0.95f, 34, 40, 52), argb(a * 0.95f, 70, 80, 96), argb(a * 0.95f, 30, 36, 48)),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            fillPaint.alpha = 255
            canvas.drawRoundRect(rect, w * 0.03f, w * 0.03f, fillPaint)
            fillPaint.shader = null
        }
        // A trim line low on the body, and its outline.
        val trim = roof + out * depth * 0.8f
        strokePaint.color = shade(0.3f, hue, tint, 1f)
        strokePaint.strokeWidth = density * 1f
        strokePaint.alpha = alpha(a * 0.6f)
        canvas.drawLine(trim, py - length / 2f + corner, trim, py + length / 2f - corner, strokePaint)
        rect.set(min(roof, floor), py - length / 2f, max(roof, floor), py + length / 2f)
        strokePaint.color = Color.rgb(28, 30, 36)
        strokePaint.strokeWidth = density * 0.9f
        strokePaint.alpha = alpha(a * 0.55f)
        canvas.drawRoundRect(rect, corner, corner, strokePaint)
        canvas.restore()
        // The grip on the cable.
        fillPaint.color = Color.rgb(52, 56, 64)
        fillPaint.alpha = alpha(a)
        canvas.drawCircle(cableX, py, w * 0.075f, fillPaint)
        strokePaint.color = Color.rgb(170, 176, 188)
        strokePaint.strokeWidth = density * 0.8f
        strokePaint.alpha = alpha(a * 0.6f)
        canvas.drawCircle(cableX, py, w * 0.075f, strokePaint)

        strokePaint.color = Color.rgb(30, 34, 42)
        strokePaint.strokeWidth = density * 1.1f
        strokePaint.alpha = alpha(a * 0.4f)
        canvas.drawPath(channelPath, strokePaint)
    }

    /**
     * The cabin as a pendulum on a moving grip: θ'' = -(g/l) sin θ - c θ' - (a/l) cos θ, where a is
     * the grip's acceleration along the cable. g/l gives a swing of about a second, which reads as
     * a heavy cabin rather than a toy.
     */
    private fun stepCarSwing(armLength: Float, freedom: Float) {
        if (dt <= 0f) return
        val acceleration = (carPivot.velocity - carLastVelocity) / dt
        carLastVelocity = carPivot.velocity
        val drive = -(acceleration / armLength.coerceAtLeast(1f)) * SWING_COUPLING * freedom
        var remaining = dt.coerceAtMost(0.05f)
        while (remaining > 0f) {
            val h = minOf(remaining, 0.004f)
            val acc = -SWING_G * sin(carSwing) - SWING_DAMPING * carSwingRate + drive * cos(carSwing)
            carSwingRate += acc * h
            carSwing = (carSwing + carSwingRate * h).coerceIn(-MAX_SWING, MAX_SWING)
            if (carSwing == MAX_SWING || carSwing == -MAX_SWING) carSwingRate *= 0.5f
            remaining -= h
        }
    }

    /** Two soft ranges of distant ridges rising from the valley floor, sliding back as the cabin goes. */
    private fun drawRidges(canvas: Canvas) {
        for (layer in 0 until 2) {
            val scroll = -dir * carDistance * (0.12f + 0.12f * layer)
            val baseV = 0.28f + 0.1f * (1 - layer)
            path.reset()
            path.moveTo(edgeX, lo)
            var y = lo
            while (y <= hi + density * 4f) {
                val q = y - scroll + layer * w * 3f
                val h = baseV + 0.09f * sin(q / (w * 1.3f)) + 0.05f * sin(q / (w * 0.5f) + 1.7f)
                path.lineTo(x(h.coerceIn(0.1f, 0.7f)), y)
                y += density * 5f
            }
            path.lineTo(edgeX, hi + density * 4f)
            path.close()
            fillPaint.shader = null
            fillPaint.color = if (layer == 0) Color.rgb(96, 104, 118) else Color.rgb(70, 76, 90)
            fillPaint.alpha = alpha(a * 0.55f)
            canvas.drawPath(path, fillPaint)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Drape

    private val drapeGather = FeedbackSpring()
    private var drapeLastTip = 0f
    private var drapeVerts = FloatArray(0)
    private var drapeVertColors = IntArray(0)
    private var drapeIndices = ShortArray(0)

    /**
     * Drape: a strip of velvet laid along the edge from where the swipe began, lit per vertex as a
     * real surface (as Cloth is). Two long soft folds run along it, meandering slowly; while you
     * pull, cross folds bunch up toward the thumb (more when you swipe faster) and a sheen follows
     * just behind it. Velvet catches light on its slopes, so the folds glow at their sides. On
     * release the cross folds fall open, swinging once past flat, and the sheen slides on to the
     * end before the cloth fades. The outline never changes.
     */
    private fun drawDrape(canvas: Canvas) {
        val hue = tuning[LookParam.DRAPE_HUE].toFloat()
        val tint = tuning.fraction(LookParam.DRAPE_TINT).coerceIn(0f, 1f)
        val light = 0.08f + 0.8f * tuning.fraction(LookParam.DRAPE_LIGHT).coerceIn(0f, 1f)
        val folds = tuning.fraction(LookParam.DRAPE_FOLDS).coerceIn(0f, 2f)
        val sheen = tuning.fraction(LookParam.DRAPE_SHEEN).coerceIn(0f, 1.5f)
        val sway = tuning.fraction(LookParam.DRAPE_SWAY).coerceIn(0f, 2f)
        if (fresh) {
            drapeGather.snapTo(0.45f)
            drapeLastTip = tip
        }
        val speed = if (frameSeconds > 0f) abs(tip - drapeLastTip) / frameSeconds / (density * 1200f) else 0f
        drapeLastTip = tip
        val gatherTarget = if (released) 0f else 0.45f + 0.55f * speed.coerceAtMost(1f)
        drapeGather.step(gatherTarget, 60f, (1f - 0.3f * sway).coerceIn(0.35f, 1f), dt)
        if (a <= 2f) return

        val g = drapeGather.value
        val lengthS = (hi - lo) / w
        val tipS = (tip - tailEnd) * dir / w
        val sheenS = tipS - 0.9f + if (released) 1.8f * easeOut(releaseAge / KeptBand.millis(finish)) else 0f
        val rows = ((hi - lo) / (density * DRAPE_ROW_DP)).toInt().coerceIn(4, MAX_DRAPE_ROWS) + 1
        val cols = DRAPE_COLUMNS
        val count = rows * cols
        if (drapeVertColors.size < count) {
            drapeVerts = FloatArray(count * 2)
            drapeVertColors = IntArray(count)
            drapeIndices = ShortArray((rows - 1) * (cols - 1) * 6)
        }
        val e = 0.02f
        for (r in 0 until rows) {
            val y = lo + (hi - lo) * r / (rows - 1f)
            // Along the cloth from where it starts, in channel widths.
            val s = (y - tailEnd) * dir / w
            val tailShade = 0.72f + 0.28f * smooth(s / 0.8f)
            val d = (s - sheenS) / 1.1f
            val sheenHere = 0.18f * sheen * exp(-d * d)
            for (c in 0 until cols) {
                val u = -0.06f + 1.12f * c / (cols - 1f)
                val i = r * cols + c
                drapeVerts[i * 2] = x(u)
                drapeVerts[i * 2 + 1] = y
                // The surface's slope across (toward the rim) and down the screen, per channel width.
                val du = (drapeHeight(u + e, s, g, folds, lengthS) - drapeHeight(u - e, s, g, folds, lengthS)) / (2f * e)
                val dy = dir * (drapeHeight(u, s + e, g, folds, lengthS) - drapeHeight(u, s - e, g, folds, lengthS)) / (2f * e)
                val nz = 1f / sqrt(1f + du * du + dy * dy)
                // Light from the rim side and the top of the screen.
                val diffuse = ((-du * LIGHT_U + dy * LIGHT_Y + LIGHT_Z) * nz).coerceIn(0f, 1f)
                val velvet = 0.32f * (1f - nz) * (0.4f + light)
                val round = 0.68f + 0.32f * smooth(u / 0.16f) * smooth((1f - u) / 0.16f)
                val level = (light * (0.45f + 0.7f * diffuse) + velvet + sheenHere) * round * tailShade
                drapeVertColors[i] = shade(level, hue, tint, a)
            }
        }
        var k = 0
        for (r in 0 until rows - 1) {
            for (c in 0 until cols - 1) {
                val i0 = r * cols + c
                val i2 = i0 + cols
                drapeIndices[k++] = i0.toShort()
                drapeIndices[k++] = (i0 + 1).toShort()
                drapeIndices[k++] = i2.toShort()
                drapeIndices[k++] = (i0 + 1).toShort()
                drapeIndices[k++] = (i2 + 1).toShort()
                drapeIndices[k++] = i2.toShort()
            }
        }
        // A soft shadow under the cloth, so it sits on the screen with some weight.
        canvas.save()
        canvas.translate(inward * density * 2.5f, density * 1.5f)
        fillPaint.shader = null
        fillPaint.color = Color.BLACK
        fillPaint.alpha = alpha(a * 0.16f)
        canvas.drawPath(channelPath, fillPaint)
        canvas.restore()
        canvas.save()
        canvas.clipPath(channelPath)
        fillPaint.color = Color.WHITE
        fillPaint.alpha = 255
        canvas.drawVertices(
            Canvas.VertexMode.TRIANGLES, count * 2, drapeVerts, 0, null, 0, drapeVertColors, 0, drapeIndices, 0, k, fillPaint,
        )
        canvas.restore()
        // The hem, which also smooths the clipped outline.
        strokePaint.shader = null
        strokePaint.color = shade(light + 0.25f, hue, tint, 1f)
        strokePaint.strokeWidth = density * 1.2f
        strokePaint.alpha = alpha(a * 0.4f)
        canvas.drawPath(channelPath, strokePaint)
    }

    /**
     * The velvet's height at [u] across the strip (0 at the screen edge, 1 at the rim) and [s]
     * channel widths along it: two long folds that meander slowly, cross folds bunched toward the
     * head by [gather], and a faint slow swell.
     */
    private fun drapeHeight(u: Float, s: Float, gather: Float, folds: Float, lengthS: Float): Float {
        val twoPi = 2f * PI.toFloat()
        val meander = 0.2f * sin(twoPi * s / 3.2f + time * 0.4f)
        val long = 0.16f * cos(twoPi * (1.8f * u + meander))
        val bunch = 0.12f * gather * exp(-(lengthS - s) / 1.4f) * sin(twoPi * (s / 0.85f + 0.3f * u))
        val swell = 0.04f * sin(twoPi * s / 2.3f - time * 0.3f)
        return folds * (long + bunch + swell)
    }

    // ---------------------------------------------------------------------------------------------
    // Frosted rail

    private val frostGlow = FeedbackSpring()
    private var frostReleaseGlow = Float.NaN

    /**
     * Frosted rail: a pill of frosted glass along the edge with a soft light inside it, a little
     * behind the thumb and catching up, its glow spilling along the rail. The light breathes very
     * slowly; on release it drifts on a little and the rail fades. No sparkle, nothing bright.
     */
    private fun drawFrostedRail(canvas: Canvas) {
        // App colour takes the hue of the app underneath and keeps the rail's calm treatment, so
        // Colour strength still decides how much of it shows.
        val hue = if (tuning[LookParam.FROST_SOURCE] == 1 && appColor != 0) {
            Color.colorToHSV(appColor, hsv)
            hsv[0]
        } else {
            tuning[LookParam.FROST_HUE].toFloat()
        }
        val tint = tuning.fraction(LookParam.FROST_TINT).coerceIn(0f, 1f)
        val glow = tuning.fraction(LookParam.FROST_GLOW).coerceIn(0f, 1.5f)
        val frost = tuning.fraction(LookParam.FROST_OPACITY).coerceIn(0.2f, 1f) / 0.6f
        val drift = tuning.fraction(LookParam.FROST_DRIFT).coerceIn(0f, 2f)
        val size = tuning.fraction(LookParam.FROST_SIZE).coerceIn(0.5f, 3f)
        var target = tip + dir * w * 0.15f
        if (fresh) {
            frostGlow.snapTo(target)
            frostReleaseGlow = Float.NaN
        }
        if (released) {
            if (frostReleaseGlow.isNaN()) frostReleaseGlow = target
            target = frostReleaseGlow + dir * w * 0.6f * drift * easeOut(releaseAge / KeptBand.millis(finish))
        }
        frostGlow.step(target, 280f, 0.9f, dt)
        if (a <= 2f) return

        val gy = clampSafe(frostGlow.value, lo + w * 0.4f, hi - w * 0.4f)
        // A faint shadow, so the glass reads on light screens too.
        canvas.save()
        canvas.translate(inward * density * 2f, density * 1f)
        fillPaint.shader = null
        fillPaint.color = Color.BLACK
        fillPaint.alpha = alpha(a * 0.1f)
        canvas.drawPath(channelPath, fillPaint)
        canvas.restore()
        fillChannel(
            canvas,
            argb(a * 0.3f * frost, 226, 230, 236),
            argb(a * 0.36f * frost, 238, 241, 245),
            argb(a * 0.46f * frost, 248, 250, 252),
        )
        if (glow > 0f) {
            val lightColor = shade(0.92f, hue, tint, 255f)
            val breathe = 1f + 0.06f * sin(time * 2f * PI.toFloat() * 0.45f)
            canvas.save()
            canvas.clipPath(channelPath)
            // Its light spilling along the rail, streaming back the way it came (Light size).
            val ahead = w * 3.2f * size
            val behind = w * 6f * size
            val from = gy - if (dir >= 0f) behind else ahead
            val to = gy + if (dir >= 0f) ahead else behind
            val middle = (gy - from) / (to - from)
            val tailAt = if (dir >= 0f) middle * 0.45f else middle + (1f - middle) * 0.55f
            fillPaint.shader = LinearGradient(
                0f, from, 0f, to,
                intArrayOf(
                    withAlpha(lightColor, 0f), withAlpha(lightColor, a * 0.2f * glow),
                    withAlpha(lightColor, a * 0.34f * glow), withAlpha(lightColor, 0f),
                ).let { if (dir >= 0f) it else intArrayOf(it[0], it[2], it[1], it[3]) },
                if (dir >= 0f) floatArrayOf(0f, tailAt, middle, 1f) else floatArrayOf(0f, middle, tailAt, 1f),
                Shader.TileMode.CLAMP,
            )
            fillPaint.alpha = 255
            canvas.drawPath(channelPath, fillPaint)
            // The glow itself, stretched along the rail.
            val r = w * 0.62f * breathe
            canvas.save()
            canvas.translate(x(0.5f), gy)
            canvas.scale(1f, 1.9f * size)
            fillPaint.shader = RadialGradient(
                0f, 0f, r,
                intArrayOf(withAlpha(lightColor, a * 0.85f * glow), withAlpha(lightColor, a * 0.38f * glow), withAlpha(lightColor, 0f)),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(0f, 0f, r, fillPaint)
            canvas.restore()
            fillPaint.shader = null
            canvas.restore()
            // The rim catches the light near it.
            strokePaint.shader = LinearGradient(
                0f, gy - w * 1.6f * size, 0f, gy + w * 1.6f * size,
                intArrayOf(withAlpha(lightColor, 0f), withAlpha(lightColor, a * 0.6f * glow.coerceAtMost(1f)), withAlpha(lightColor, 0f)),
                null,
                Shader.TileMode.CLAMP,
            )
            strokePaint.strokeWidth = density * 1.4f
            strokePaint.alpha = 255
            canvas.drawPath(channelPath, strokePaint)
            strokePaint.shader = null
        }
        drawGlass(canvas, 1.2f)
    }

    // ---------------------------------------------------------------------------------------------
    // Shared pieces

    private fun drawArrow(canvas: Canvas, t: LobeTargets, x: Float, y: Float, dir: Float, visibility: Float, now: Long) {
        if (visibility <= 0.05f) return
        val length = density * 16f
        val longProgress = if (t.longStartedAtMillis > 0L) ((now - t.longStartedAtMillis) / 105f).coerceIn(0f, 1f) else 1f
        val color = t.arrowColor
        val luminance = (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f
        val halo = if (luminance < 0.5f) Color.WHITE else Color.BLACK
        for (pass in 0 until 2) {
            arrowPaint.color = if (pass == 0) halo else color
            arrowPaint.strokeWidth = density * if (pass == 0) 6f else 2.6f
            arrowPaint.alpha = ((if (pass == 0) 0.32f else 1f) * 255f * visibility).roundToInt().coerceIn(0, 255)
            drawArrowStroke(
                canvas = canvas,
                paint = arrowPaint,
                isLong = t.isLong,
                tipX = x,
                tipY = y + dir * length / 2f,
                tailX = x,
                tailY = y - dir * length / 2f,
                vx = 0f,
                vy = dir,
                perpendicularX = -dir,
                perpendicularY = 0f,
                headLength = density * 6f,
                headWidth = density * 5f,
                longChevronProgress = longProgress * longProgress * (3f - 2f * longProgress),
            )
        }
    }

    /** Screen x of [v], a fraction of the channel's width in from the edge. */
    private fun x(v: Float): Float = edgeX + inward * w * v

    /**
     * A muted colour of brightness [level] (0 to 1): grey at [strength] 0, and at 1 the [hue] at
     * moderate saturation with about the same brightness, so no setting turns it loud.
     */
    private fun shade(level: Float, hue: Float, strength: Float, alpha: Float): Int {
        val l = level.coerceIn(0f, 1f)
        hsv[0] = hue
        hsv[1] = 0.6f
        hsv[2] = 1f
        val c = Color.HSVToColor(hsv)
        val cr = Color.red(c) / 255f
        val cg = Color.green(c) / 255f
        val cb = Color.blue(c) / 255f
        val k = l / (0.299f * cr + 0.587f * cg + 0.114f * cb).coerceAtLeast(0.05f)
        val s = strength.coerceIn(0f, 1f)
        val r = l + ((cr * k).coerceAtMost(1f) - l) * s
        val g = l + ((cg * k).coerceAtMost(1f) - l) * s
        val b = l + ((cb * k).coerceAtMost(1f) - l) * s
        return Color.argb(alpha(alpha), (r * 255f).roundToInt(), (g * 255f).roundToInt(), (b * 255f).roundToInt())
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        Color.argb(alpha(alpha), Color.red(color), Color.green(color), Color.blue(color))

    /** [value] kept between [from] and [to] measured along the swipe; [from] if they cross. */
    private fun clampAlong(value: Float, from: Float, to: Float): Float {
        val reach = (to - from) * dir
        if (reach <= 0f) return from
        return from + dir * ((value - from) * dir).coerceIn(0f, reach)
    }

    /** Like coerceIn, but the middle when the range is empty (a channel shorter than the body). */
    private fun clampSafe(value: Float, low: Float, high: Float): Float =
        if (low > high) (low + high) / 2f else value.coerceIn(low, high)

    private fun smooth(x: Float): Float {
        val p = x.coerceIn(0f, 1f)
        return p * p * (3f - 2f * p)
    }

    private fun easeOut(x: Float): Float = 1f - (1f - x.coerceIn(0f, 1f)).pow(3)

    private fun alpha(value: Float): Int = value.roundToInt().coerceIn(0, 255)

    private fun argb(alpha: Float, r: Int, g: Int, b: Int): Int = Color.argb(alpha(alpha), r, g, b)

    private companion object {
        const val WIDTH_SCALE = 1.15f
        /** How far past the thumb the channel runs, in channel widths; enough to see past a thumb. */
        const val LEAD = 0.9f

        val CHROME_LEVELS = floatArrayOf(0.16f, 0.55f, 0.92f, 0.5f, 0.26f, 0.66f, 0.3f)
        val CHROME_STOPS = floatArrayOf(0f, 0.14f, 0.27f, 0.44f, 0.64f, 0.82f, 1f)

        const val SWING_G = 45f
        const val SWING_DAMPING = 2.2f
        const val SWING_COUPLING = 0.35f
        const val MAX_SWING = 0.6f

        const val DRAPE_COLUMNS = 9
        const val DRAPE_ROW_DP = 5f
        const val MAX_DRAPE_ROWS = 600
        const val LIGHT_U = 0.4f
        const val LIGHT_Y = 0.45f
        const val LIGHT_Z = 0.8f
    }
}
