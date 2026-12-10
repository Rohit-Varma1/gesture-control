package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Swallow and Night train, for up/down swipes. Like the creature looks, each is a steady channel
 * the same width from where the swipe began to a little past the thumb, with something moving in
 * it: a swallow flying through a strip of dusk sky, or a lit train running along the edge at night
 * with hills passing behind. They keep their whole channel after release ([KeptBand]) and finish
 * in plain sight, then fade out as one. Paths, strokes and gradients only; nothing is thrown off.
 */
internal class CalmBandLooks(private val density: Float) {
    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    private var heldDirection = 1f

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
    private val bodyPath = Path()
    private val halfPath = Path()
    private val mirrorPath = Path()
    private val channelPath = Path()
    private val rect = RectF()
    private val matrix = Matrix()
    private val mirror = Matrix().apply { setScale(1f, -1f) }
    private val matrixValues = FloatArray(9)

    // The frame both looks share, set at the top of draw().
    private var edgeX = 0f
    private var inward = 1f
    private var w = 0f
    private var start = 0f
    private var head = 0f
    private var dir = 1f
    private var axisX = 0f
    private var lo = 0f
    private var hi = 0f
    private var released = false
    private var releaseAge = -1f
    private var finish = 1f
    private var a = 0f
    private var time = 0f
    private var dt = 0f
    private var tuning = LookTuning()

    /** The end of the channel where the swipe began. */
    private val tailEnd get() = if (dir > 0f) lo else hi

    fun reset() {
        swallowFresh = true
        trainFresh = true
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
        w = density * t.feel.edgeBandWidthDp * WIDTH_SCALE
        head = tipY + dir * w * LEAD
        start = tailY - dir * w * 0.2f
        axisX = edgeX + inward * w * 0.5f
        released = releaseAge >= 0f && !t.cancelled
        finish = t.bandFinish.coerceAtLeast(0.1f)
        val remaining = if (released) KeptBand.remaining(releaseAge, finish) else 1f
        a = 255f * visibility * remaining
        // Finish length slows everything that plays after release, not only its clock.
        dt = if (released) frameSeconds / finish else frameSeconds
        time += dt
        buildChannel()
        when (t.bandLook) {
            BandLook.SWALLOW -> drawSwallow(canvas)
            BandLook.NIGHT_TRAIN -> drawTrain(canvas)
            else -> Unit
        }
        drawArrow(canvas, t, axisX, head + dir * w * 0.1f, dir, visibility * remaining, now)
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

    private fun rim(canvas: Canvas, color: Int, strength: Float) {
        strokePaint.shader = null
        strokePaint.color = color
        strokePaint.strokeWidth = density * 1.1f
        strokePaint.alpha = alpha(a * strength)
        canvas.drawPath(channelPath, strokePaint)
    }

    /** Sets [matrix] so unit coordinates (u forward along the swipe, v across) land on screen. */
    private fun setBodyMatrix(cx: Float, cy: Float, size: Float) {
        matrixValues[0] = 0f
        matrixValues[1] = size
        matrixValues[2] = cx
        matrixValues[3] = dir * size
        matrixValues[4] = 0f
        matrixValues[5] = cy
        matrixValues[6] = 0f
        matrixValues[7] = 0f
        matrixValues[8] = 1f
        matrix.setValues(matrixValues)
    }

    // ---------------------------------------------------------------------------------------------
    // Swallow

    private var swallowFresh = true
    private var swallowLastY = 0f
    private val swallowSpeed = FeedbackSpring()
    private val swallowBeat = FeedbackSpring(1f)
    private var swallowPhase = 0f

    /**
     * Swallow: a strip of dusk sky, deep blue at the edge warming to peach at its rim, with soft
     * clouds drifting back past. A swallow seen from above flies just ahead of the thumb, its long
     * wings sweeping in quick strokes (faster when you swipe faster) and its forked tail streaming.
     * On release it stops beating, spreads its wings and glides on inside its sky, then fades.
     */
    private fun drawSwallow(canvas: Canvas) {
        val size = w * SWALLOW_SIZE
        val glideReach = w * (0.3f * tuning.fraction(LookParam.SWALLOW_GLIDE)).coerceIn(0f, 0.45f)
        val glide = if (released && glideReach > 0f) glideReach * easeOut(releaseAge / KeptBand.millis(finish)) else 0f
        val noseY = head - dir * w * 0.55f + dir * glide
        val cy = noseY - dir * size * 0.28f
        val cx = axisX + inward * w * 0.04f
        if (swallowFresh) {
            swallowLastY = cy
            swallowBeat.snapTo(1f)
            swallowPhase = 0f
            swallowFresh = false
        }
        val velocity = if (frameSeconds > 0f) abs(cy - swallowLastY) / frameSeconds else 0f
        swallowLastY = cy
        swallowSpeed.step((velocity / (density * 900f)).coerceIn(0f, 1f), 60f, 1f, frameSeconds)
        swallowBeat.step(if (released) 0f else 1f, 28f, 1f, dt)
        val beat = swallowBeat.value
        swallowPhase += dt * SWALLOW_BEAT_HZ * (1f + 0.9f * swallowSpeed.value) * (0.3f + 0.7f * beat) * 2f * PI.toFloat()
        if (a <= 2f) return

        // Dusk sky, and clouds drifting back as it flies.
        fillChannel(canvas, argb(a * 0.92f, 34, 40, 92), argb(a * 0.88f, 128, 98, 150), argb(a * 0.88f, 246, 186, 150))
        canvas.save()
        canvas.clipPath(channelPath)
        drawClouds(canvas, tuning.fraction(LookParam.SWALLOW_CLOUDS).coerceIn(0f, 2f))
        canvas.restore()

        val depth = tuning.fraction(LookParam.SWALLOW_BEAT).coerceIn(0f, 2f)
        val s = sin(swallowPhase)
        // Seen from above a wing beat shows as the wings sweeping back and narrowing.
        val span = 1f - 0.42f * depth * beat * s * s
        val sweep = 0.16f * depth * beat * sin(swallowPhase - 0.8f)
        buildSwallowOutline(span, sweep)
        setBodyMatrix(cx, cy, size)
        val unit = 1f / size

        // A faint shadow on the sky below it gives it a little height.
        canvas.save()
        canvas.translate(-inward * density * 2f, density * 5f)
        canvas.concat(matrix)
        fillPaint.shader = null
        fillPaint.color = Color.rgb(20, 16, 50)
        fillPaint.alpha = alpha(a * 0.22f)
        canvas.drawPath(bodyPath, fillPaint)
        canvas.restore()

        canvas.save()
        canvas.concat(matrix)
        // Glossy steel-blue back, darker toward the wingtips.
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, 0.55f,
            intArrayOf(Color.rgb(46, 70, 132), Color.rgb(24, 32, 70), Color.rgb(14, 16, 36)),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.MIRROR,
        )
        fillPaint.alpha = alpha(a)
        canvas.drawPath(bodyPath, fillPaint)
        fillPaint.shader = null
        // A rust-red face.
        fillPaint.color = Color.rgb(176, 78, 52)
        fillPaint.alpha = alpha(a * 0.9f)
        canvas.drawCircle(0.27f, 0f, 0.035f, fillPaint)
        // Light catching its back and the leading edges as they turn.
        strokePaint.shader = null
        strokePaint.color = Color.rgb(170, 190, 255)
        strokePaint.strokeWidth = density * 1f * unit
        strokePaint.alpha = alpha(a * (0.3f + 0.25f * beat * cos(swallowPhase)).coerceIn(0.05f, 0.6f))
        path.reset()
        for (side in intArrayOf(-1, 1)) {
            path.moveTo(0.08f, side * 0.05f)
            path.cubicTo(0.15f, side * 0.22f * span, 0.05f - sweep, side * 0.42f * span, -0.1f - sweep, side * 0.54f * span)
        }
        canvas.drawPath(path, strokePaint)
        strokePaint.color = Color.rgb(255, 214, 190)
        strokePaint.alpha = alpha(a * 0.35f)
        canvas.drawPath(bodyPath, strokePaint)
        canvas.restore()

        rim(canvas, Color.rgb(255, 222, 200), 0.4f)
    }

    /** The swallow's outline in unit coordinates, into [bodyPath]: body, both wings and forked tail. */
    private fun buildSwallowOutline(span: Float, sweep: Float) {
        halfPath.reset()
        halfPath.moveTo(0.33f, 0f)
        // Head and shoulder.
        halfPath.quadTo(0.32f, 0.05f, 0.22f, 0.055f)
        halfPath.lineTo(0.1f, 0.055f)
        // The long sickle wing, leading edge bowed forward, out to its tip and back.
        halfPath.cubicTo(0.17f, 0.24f * span, 0.06f - sweep, 0.44f * span, -0.12f - sweep, 0.56f * span)
        halfPath.cubicTo(-0.06f - sweep * 0.5f, 0.38f * span, -0.02f, 0.18f * span, -0.04f, 0.06f)
        // Along the body to the forked tail streamer, and back in to the middle of the fork.
        halfPath.lineTo(-0.16f, 0.045f)
        halfPath.lineTo(-0.52f, 0.11f)
        halfPath.lineTo(-0.24f, 0.02f)
        halfPath.lineTo(-0.24f, 0f)
        halfPath.close()
        halfPath.transform(mirror, mirrorPath)
        bodyPath.reset()
        bodyPath.op(halfPath, mirrorPath, Path.Op.UNION)
    }

    /** Soft clouds drifting back along the channel. Clip to the channel first. */
    private fun drawClouds(canvas: Canvas, amount: Float) {
        if (amount <= 0f) return
        val cell = w * 2.4f
        val scroll = -dir * time * density * 16f
        fillPaint.shader = null
        fillPaint.color = Color.rgb(255, 226, 222)
        var j = floor((lo - scroll) / cell).toInt() - 1
        val last = ((hi - scroll) / cell).toInt() + 1
        while (j <= last) {
            val y = (j + hash(j * 0.37f)) * cell + scroll
            val x = edgeX + inward * w * (0.3f + 0.5f * hash(j * 5.3f))
            val r = w * (0.16f + 0.1f * hash(j * 9.1f))
            path.reset()
            // Three puffs as one shape, so they overlap without darker seams.
            path.addOval(x - r * 0.9f, y - r * 1.6f, x + r * 0.9f, y + r * 0.2f, Path.Direction.CW)
            path.addOval(x - r * 1.2f, y - r * 0.6f, x + r * 1.2f, y + r * 1.4f, Path.Direction.CW)
            path.addOval(x - r * 0.7f, y + r * 0.6f, x + r * 0.9f, y + r * 2.2f, Path.Direction.CW)
            fillPaint.alpha = alpha(a * 0.22f * amount.coerceAtMost(1.6f))
            canvas.drawPath(path, fillPaint)
            j++
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Night train

    private var trainFresh = true
    private var trainLastNose = 0f
    private var trainDistance = 0f
    private val trainSpeed = FeedbackSpring()

    /**
     * Night train: seen from the side with its rails along the screen edge, a small train with
     * warm lit windows runs just ahead of the thumb under a night sky, dark hills sliding back
     * behind it and a soft headlight beam ahead. Its carriages come out of the dark at the start of
     * the channel, so more of them join the further you swipe; the wheels turn with the distance
     * it covers. On release it rolls on a little and fades.
     */
    private fun drawTrain(canvas: Canvas) {
        val rollReach = w * (0.3f * tuning.fraction(LookParam.TRAIN_ROLL)).coerceIn(0f, 0.45f)
        val roll = if (released && rollReach > 0f) rollReach * easeOut(releaseAge / KeptBand.millis(finish)) else 0f
        val nose = head - dir * w * 0.45f + dir * roll
        if (trainFresh) {
            trainLastNose = nose
            trainDistance = 0f
            trainFresh = false
        }
        val moved = abs(nose - trainLastNose)
        trainDistance += moved
        trainSpeed.step((if (frameSeconds > 0f) moved / frameSeconds / (density * 900f) else 0f).coerceIn(0f, 1f), 40f, 1f, frameSeconds)
        trainLastNose = nose
        if (a <= 2f) return

        fillChannel(canvas, argb(a * 0.94f, 10, 14, 34), argb(a * 0.9f, 22, 30, 66), argb(a * 0.88f, 40, 54, 100))
        canvas.save()
        canvas.clipPath(channelPath)
        drawHills(canvas, tuning.fraction(LookParam.TRAIN_HILLS).coerceIn(0f, 2f))
        // The ground under the rails, and the rail itself.
        path.reset()
        rect.set(min(edgeX, x(RAIL_V)), lo, max(edgeX, x(RAIL_V)), hi)
        fillPaint.shader = null
        fillPaint.color = Color.rgb(8, 10, 20)
        fillPaint.alpha = alpha(a)
        canvas.drawRect(rect, fillPaint)
        strokePaint.shader = null
        strokePaint.color = Color.rgb(150, 160, 190)
        strokePaint.strokeWidth = density * 1f
        strokePaint.alpha = alpha(a * 0.55f)
        canvas.drawLine(x(RAIL_V), lo, x(RAIL_V), hi, strokePaint)

        drawHeadlight(canvas, nose)
        // Carriages behind the engine, as many as fit before the dark at the channel's start.
        val bob = w * 0.008f * trainSpeed.value
        var back = nose - dir * (ENGINE_LENGTH + GAP) * w
        var k = 0
        while ((back - tailEnd) * dir > -CAR_LENGTH * w && k < MAX_CARS) {
            drawCar(canvas, back - dir * CAR_LENGTH * w, back, bob * sin(time * 9f + k * 1.9f), engine = false)
            back -= dir * (CAR_LENGTH + GAP) * w
            k++
        }
        drawCar(canvas, nose - dir * ENGINE_LENGTH * w, nose, bob * sin(time * 9f + 0.7f), engine = true)
        // The dark it comes out of, at the start of the channel.
        val end = tailEnd
        fillPaint.shader = LinearGradient(
            0f, end, 0f, end + dir * w * 1.1f,
            argb(a, 10, 14, 34), argb(0f, 10, 14, 34),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawPath(channelPath, fillPaint)
        fillPaint.shader = null
        canvas.restore()
        rim(canvas, Color.rgb(150, 170, 230), 0.35f)
    }

    /** Screen x of [v], a fraction of the channel's width in from the edge. */
    private fun x(v: Float): Float = edgeX + inward * w * v

    /** Rolling hills rising from the ground behind the train, sliding back as it goes. */
    private fun drawHills(canvas: Canvas, amount: Float) {
        if (amount <= 0f) return
        val scroll = -dir * trainDistance * 0.25f
        path.reset()
        path.moveTo(edgeX, lo)
        var y = lo
        while (y <= hi + density * 4f) {
            val q = y - scroll
            val h = 0.55f + 0.12f * amount.coerceAtMost(1.5f) * sin(q / (w * 1.4f)) + 0.07f * sin(q / (w * 0.55f) + 1.3f)
            path.lineTo(x(h.coerceIn(0.2f, 0.95f)), y)
            y += density * 5f
        }
        path.lineTo(edgeX, hi + density * 4f)
        path.close()
        fillPaint.shader = null
        fillPaint.color = Color.rgb(14, 20, 44)
        fillPaint.alpha = alpha(a * 0.9f * amount.coerceAtMost(1f))
        canvas.drawPath(path, fillPaint)
    }

    /** A soft cone of light ahead of the engine. */
    private fun drawHeadlight(canvas: Canvas, nose: Float) {
        val amount = tuning.fraction(LookParam.TRAIN_HEADLIGHT).coerceIn(0f, 1.5f)
        if (amount <= 0f) return
        val lampV = 0.34f
        val length = w * 1.4f
        path.reset()
        path.moveTo(x(lampV), nose)
        path.lineTo(x(lampV - 0.16f), nose + dir * length)
        path.lineTo(x(lampV + 0.34f), nose + dir * length)
        path.close()
        fillPaint.shader = LinearGradient(
            0f, nose, 0f, nose + dir * length,
            argb(a * 0.34f * amount, 255, 236, 190), argb(0f, 255, 236, 190),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
    }

    /** One carriage (or the engine) from [from] to [to] along the channel, standing on the rail. */
    private fun drawCar(canvas: Canvas, from: Float, to: Float, lift: Float, engine: Boolean) {
        val y0 = min(from, to)
        val y1 = max(from, to)
        val bodyLow = 0.22f
        val bodyHigh = if (engine) 0.64f else 0.6f
        val xl = x(bodyLow) + inward * lift
        val xh = x(bodyHigh) + inward * lift
        // Wheels: two at each end, spokes turning with the distance covered.
        val r = w * 0.055f
        val turn = trainDistance / r
        for (end in 0 until 2) {
            val base = if (end == 0) y0 + w * 0.2f else y1 - w * 0.2f
            for (n in 0 until 2) {
                val wy = base + (if (end == 0) 1f else -1f) * n * w * 0.14f
                fillPaint.shader = null
                fillPaint.color = Color.rgb(40, 44, 58)
                fillPaint.alpha = alpha(a)
                canvas.drawCircle(x(0.17f), wy, r, fillPaint)
                strokePaint.shader = null
                strokePaint.color = Color.rgb(140, 148, 170)
                strokePaint.strokeWidth = density * 0.8f
                strokePaint.alpha = alpha(a * 0.7f)
                val c = cos(turn) * r * 0.8f
                val s = sin(turn) * r * 0.8f
                canvas.drawLine(x(0.17f) - c, wy - s, x(0.17f) + c, wy + s, strokePaint)
            }
        }
        // The body, lighter toward the roof as if lit from the sky.
        rect.set(min(xl, xh), y0, max(xl, xh), y1)
        val radius = w * 0.07f
        path.reset()
        if (engine) {
            // A rounded, sloping nose.
            val front = if (dir > 0f) y1 else y0
            val backY = if (dir > 0f) y0 else y1
            path.moveTo(xl, backY)
            path.lineTo(xh, backY)
            path.lineTo(xh, front - dir * w * 0.45f)
            path.quadTo(xh, front - dir * w * 0.08f, x(0.36f) + inward * lift, front)
            path.lineTo(xl, front)
            path.close()
        } else {
            path.addRoundRect(rect, radius, radius, Path.Direction.CW)
        }
        fillPaint.shader = LinearGradient(
            xl, 0f, xh, 0f,
            if (engine) Color.rgb(120, 34, 40) else Color.rgb(28, 64, 78),
            if (engine) Color.rgb(196, 70, 64) else Color.rgb(58, 110, 124),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = alpha(a)
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
        strokePaint.color = Color.rgb(200, 220, 240)
        strokePaint.strokeWidth = density * 0.8f
        strokePaint.alpha = alpha(a * 0.35f)
        canvas.drawPath(path, strokePaint)
        // Warm lit windows.
        val light = tuning.fraction(LookParam.TRAIN_WINDOWS).coerceIn(0f, 1.5f)
        val windowLow = x(0.36f) + inward * lift
        val windowHigh = x(0.5f) + inward * lift
        fillPaint.color = Color.rgb(255, 214, 140)
        fillPaint.alpha = alpha(a * (0.25f + 0.6f * light).coerceAtMost(1f))
        val count = if (engine) 1 else 4
        val span = (y1 - y0) - w * 0.3f
        val pane = if (engine) w * 0.3f else span / count - w * 0.08f
        for (n in 0 until count) {
            val centre = if (engine) {
                (if (dir > 0f) y1 else y0) - dir * w * 0.62f
            } else {
                y0 + w * 0.15f + span * (n + 0.5f) / count
            }
            rect.set(min(windowLow, windowHigh), centre - pane / 2f, max(windowLow, windowHigh), centre + pane / 2f)
            canvas.drawRoundRect(rect, w * 0.03f, w * 0.03f, fillPaint)
        }
        if (engine) {
            // The headlamp.
            fillPaint.color = Color.rgb(255, 244, 214)
            fillPaint.alpha = alpha(a)
            canvas.drawCircle(x(0.34f) + inward * lift, (if (dir > 0f) y1 else y0) - dir * w * 0.05f, w * 0.035f, fillPaint)
        }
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

    private fun hash(x: Float): Float {
        val s = sin(x * 127.1f) * 43758.547f
        return s - floor(s)
    }

    private fun easeOut(x: Float): Float = 1f - (1f - x.coerceIn(0f, 1f)).pow(3)

    private fun alpha(value: Float): Int = value.roundToInt().coerceIn(0, 255)

    private fun argb(alpha: Float, r: Int, g: Int, b: Int): Int = Color.argb(alpha(alpha), r, g, b)

    private companion object {
        const val WIDTH_SCALE = 1.15f
        /** How far past the thumb the channel runs, in channel widths. */
        const val LEAD = 0.6f

        const val SWALLOW_SIZE = 1.0f
        const val SWALLOW_BEAT_HZ = 2.2f

        const val RAIL_V = 0.12f
        const val ENGINE_LENGTH = 1.5f
        const val CAR_LENGTH = 1.6f
        const val GAP = 0.1f
        const val MAX_CARS = 12
    }
}
