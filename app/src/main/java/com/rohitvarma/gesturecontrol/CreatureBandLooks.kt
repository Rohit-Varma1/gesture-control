package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Manta, Sea sparkle, Dragon, Lava tube and Seahorses, for up/down swipes. Like Koi, each is a
 * steady channel the same width from where the swipe began to a little past the thumb with
 * something alive inside: a manta ray beating its wings, plankton lighting up where the thumb
 * passed, a dragon chasing its pearl through cloud, goo stretching and merging in a glass tube, a
 * little herd of seahorses. They keep their whole channel after release ([KeptBand]), so what
 * lives in it finishes in plain sight, then everything fades out as one. Plain shapes, strokes,
 * gradients and one AGSL program, never blurs; nothing is thrown off at the end.
 */
internal class CreatureBandLooks(private val density: Float) {
    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    // The swipe's direction, held through the release.
    private var heldDirection = 1f

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val bodyPath = Path()
    private val halfPath = Path()
    private val mirrorPath = Path()
    private val channelPath = Path()
    private val finPath = Path()
    private val rect = RectF()
    private val matrix = Matrix()
    private val mirror = Matrix().apply { setScale(1f, -1f) }
    private val matrixValues = FloatArray(9)

    // The frame every look shares, set at the top of draw().
    private var edgeX = 0f
    private var inward = 1f
    private var w = 0f
    private var start = 0f
    private var head = 0f
    private var tip = 0f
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
        mantaFresh = true
        dragonFresh = true
        lavaFresh = true
        horsesFresh = true
        sparkLit.fill(-100f)
        sparkLastTip = Float.NaN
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
        tip = tipY
        head = tipY + dir * w * LEAD
        start = tailY - dir * w * 0.2f
        axisX = edgeX + inward * w * 0.5f
        released = releaseAge >= 0f && !t.cancelled
        finish = t.bandFinish.coerceAtLeast(0.1f)
        val remaining = if (released) KeptBand.remaining(releaseAge, finish) else 1f
        a = 255f * visibility * remaining
        time = (now % 1_000_000L) / 1000f
        // Finish length slows everything that plays after release, not only its clock.
        dt = if (released) frameSeconds / finish else frameSeconds
        buildChannel()
        when (t.bandLook) {
            BandLook.MANTA -> drawManta(canvas)
            BandLook.SEA_SPARKLE -> drawSeaSparkle(canvas)
            BandLook.DRAGON -> drawDragon(canvas)
            BandLook.LAVA_TUBE -> drawLavaTube(canvas)
            BandLook.SEAHORSES -> drawSeahorses(canvas)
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
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawPath(channelPath, fillPaint)
        fillPaint.shader = null
    }

    /** The channel's crisp glassy rim. */
    private fun rim(canvas: Canvas, color: Int, strength: Float) {
        strokePaint.shader = null
        strokePaint.color = color
        strokePaint.strokeWidth = density * 1.1f
        strokePaint.alpha = alpha(a * strength)
        canvas.drawPath(channelPath, strokePaint)
    }

    /** Light rippling on the bottom: lazy wavy streaks along the channel. Clip to it first. */
    private fun streaks(canvas: Canvas, color: Int, strength: Float, count: Int) {
        strokePaint.shader = null
        strokePaint.color = color
        strokePaint.strokeWidth = density * 1.2f
        strokePaint.alpha = alpha(a * strength)
        for (k in 0 until count) {
            path.reset()
            val base = edgeX + inward * w * (0.18f + 0.64f * k / max(1, count - 1))
            var y = lo
            var first = true
            while (y <= hi) {
                val x = base + inward * w * 0.08f * sin(y / (density * 24f) + time * (1.1f + 0.3f * k) + k * 2f)
                if (first) path.moveTo(x, y) else path.lineTo(x, y)
                first = false
                y += density * 6f
            }
            canvas.drawPath(path, strokePaint)
        }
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
    // Manta

    private var mantaFresh = true
    private var mantaLastY = 0f
    private val mantaSpeed = FeedbackSpring()
    private val mantaBeat = FeedbackSpring(1f)
    private var mantaPhase = 0f
    private val mantaTailX = FloatArray(MANTA_TAIL_POINTS)
    private val mantaTailY = FloatArray(MANTA_TAIL_POINTS)

    /**
     * Manta: a manta ray seen from above in a channel of deep water, its nose leading the thumb.
     * Its wings beat in slow strokes (narrowing as they rise and fall, tips trailing, a ripple
     * running back across them), faster the faster you swipe, its whip tail following like a
     * rope and its shadow flying over the sand below. On release it spreads its wings and glides
     * on in plain sight, then fades.
     */
    private fun drawManta(canvas: Canvas) {
        val size = w * MANTA_SIZE
        // It glides on after release, but stays inside its water (its nose short of the round end).
        val glideReach = w * (0.3f * tuning.fraction(LookParam.MANTA_GLIDE)).coerceIn(0f, 0.45f)
        val glide = if (released && glideReach > 0f) glideReach * easeOut(releaseAge / KeptBand.millis(finish)) else 0f
        val noseY = head - dir * w * 0.62f + dir * glide
        val cy = noseY - dir * size * 0.46f
        val cx = axisX
        val rootY = cy - dir * size * 0.4f
        val segment = size * MANTA_TAIL_LENGTH / (MANTA_TAIL_POINTS - 1)
        if (mantaFresh) {
            for (i in 0 until MANTA_TAIL_POINTS) {
                mantaTailX[i] = cx
                mantaTailY[i] = rootY - dir * segment * i
            }
            mantaLastY = cy
            mantaBeat.snapTo(1f)
            mantaFresh = false
        }
        val velocity = if (frameSeconds > 0f) abs(cy - mantaLastY) / frameSeconds else 0f
        mantaLastY = cy
        mantaSpeed.step((velocity / (density * 900f)).coerceIn(0f, 1f), 60f, 1f, frameSeconds)
        // Beating while you swipe; once you let go it spreads its wings and glides.
        val spreadBeat = 1f - 0.75f * tuning.fraction(LookParam.MANTA_SPREAD).coerceIn(0f, 1f)
        mantaBeat.step(if (released) spreadBeat else 1f, 30f, 1f, dt)
        val beat = mantaBeat.value
        mantaPhase += dt * MANTA_BEAT_HZ * (1f + 1.2f * mantaSpeed.value) * (0.45f + 0.55f * beat) * 2f * PI.toFloat()
        // The tail follows the body like a rope, drifting back to the middle of the channel.
        mantaTailX[0] = cx
        mantaTailY[0] = rootY
        val settle = 1f - exp(-5f * frameSeconds)
        for (i in 1 until MANTA_TAIL_POINTS) {
            mantaTailX[i] += (cx + inward * w * 0.06f * sin(mantaPhase * 0.5f - i * 0.6f) - mantaTailX[i]) * settle
            val dx = mantaTailX[i] - mantaTailX[i - 1]
            val dy = mantaTailY[i] - mantaTailY[i - 1]
            val d = hypot(dx, dy).coerceAtLeast(0.001f)
            mantaTailX[i] = mantaTailX[i - 1] + dx / d * segment
            mantaTailY[i] = mantaTailY[i - 1] + dy / d * segment
        }
        if (a <= 2f) return

        // Deep water over pale sand, with light netting across the bottom and specks drifting.
        fillChannel(canvas, argb(a * 0.86f, 8, 44, 84), argb(a * 0.78f, 22, 92, 140), argb(a * 0.8f, 72, 158, 196))
        canvas.save()
        canvas.clipPath(channelPath)
        streaks(canvas, Color.rgb(150, 215, 255), 0.13f, 4)
        drawMotes(canvas, Color.rgb(190, 225, 255), 0.5f)
        canvas.restore()

        // The whip tail, tapering.
        taper(mantaTailX, mantaTailY, MANTA_TAIL_POINTS) { f -> density * (1.3f - 0.95f * f) }
        fillPaint.shader = null
        fillPaint.color = Color.rgb(14, 20, 36)
        fillPaint.alpha = alpha(a * 0.9f)
        canvas.drawPath(path, fillPaint)

        val s = sin(mantaPhase)
        val depth = tuning.fraction(LookParam.MANTA_BEAT).coerceIn(0f, 2f)
        val span = 1f - 0.26f * depth * beat * s * s
        val tipShift = 0.07f * depth * beat * sin(mantaPhase - 0.9f)
        buildMantaOutline(span, tipShift)
        setBodyMatrix(cx, cy, size)
        val unit = 1f / size

        // Its shadow on the sand, a little down and toward the edge.
        canvas.save()
        canvas.translate(-inward * density * 3f, density * 8f)
        canvas.concat(matrix)
        fillPaint.shader = null
        fillPaint.color = Color.BLACK
        fillPaint.alpha = alpha(a * 0.32f)
        canvas.drawPath(bodyPath, fillPaint)
        canvas.restore()

        canvas.save()
        canvas.concat(matrix)
        // The body: dark on top, lighter at the middle, the wings catching light as they tilt.
        val tilt = 0.14f * beat * cos(mantaPhase)
        fillPaint.shader = RadialGradient(
            0.02f, 0f, 0.56f,
            intArrayOf(
                lift(Color.rgb(44, 54, 76), tilt),
                lift(Color.rgb(26, 32, 50), tilt),
                lift(Color.rgb(10, 14, 26), tilt * 1.4f),
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = alpha(a)
        canvas.drawPath(bodyPath, fillPaint)
        fillPaint.shader = null
        canvas.save()
        canvas.clipPath(bodyPath)
        // White shoulder patches, like a reef manta.
        for (side in intArrayOf(-1, 1)) {
            canvas.save()
            canvas.translate(0.1f, side * 0.2f)
            canvas.rotate(side * 28f)
            rect.set(-0.12f, -0.045f, 0.12f, 0.045f)
            fillPaint.color = Color.rgb(236, 242, 250)
            fillPaint.alpha = alpha(a * 0.55f)
            canvas.drawOval(rect, fillPaint)
            canvas.restore()
        }
        // A ripple of light running back across the wings with every stroke.
        val sweep = fract(mantaPhase / (2f * PI.toFloat()))
        strokePaint.color = Color.rgb(170, 210, 255)
        strokePaint.strokeWidth = density * 2f * unit
        strokePaint.alpha = alpha(a * 0.24f * beat * (1f - sweep))
        for (side in intArrayOf(-1, 1)) {
            val back = sweep * 0.34f
            path.reset()
            path.moveTo(0.32f - back, side * 0.12f)
            path.cubicTo(
                0.24f - back, side * 0.26f * span,
                0.08f + tipShift - back * 0.6f, side * 0.40f * span,
                -0.04f + tipShift - back * 0.4f, side * 0.46f * span,
            )
            canvas.drawPath(path, strokePaint)
        }
        // Its spine.
        strokePaint.color = Color.rgb(120, 150, 190)
        strokePaint.strokeWidth = density * 1f * unit
        strokePaint.alpha = alpha(a * 0.22f)
        canvas.drawLine(0.3f, 0f, -0.36f, 0f, strokePaint)
        canvas.restore()
        // Eyes on the sides of its head, and a crisp edge.
        fillPaint.color = Color.rgb(210, 226, 244)
        fillPaint.alpha = alpha(a * 0.7f)
        canvas.drawCircle(0.37f, 0.125f, 0.018f, fillPaint)
        canvas.drawCircle(0.37f, -0.125f, 0.018f, fillPaint)
        strokePaint.color = Color.rgb(190, 225, 255)
        strokePaint.strokeWidth = density * 1.2f * unit
        strokePaint.alpha = alpha(a * 0.6f)
        canvas.drawPath(bodyPath, strokePaint)
        canvas.restore()

        rim(canvas, Color.rgb(170, 220, 255), 0.42f)
    }

    /** The manta's outline in unit coordinates, both wings, into [bodyPath]. */
    private fun buildMantaOutline(span: Float, tipShift: Float) {
        val tipU = -0.04f + tipShift
        val tipV = 0.48f * span
        halfPath.reset()
        halfPath.moveTo(0.4f, -0.02f)
        halfPath.lineTo(0.4f, 0f)
        // A cephalic fin curling forward beside the mouth.
        halfPath.quadTo(0.44f, 0.03f, 0.51f, 0.075f)
        halfPath.quadTo(0.5f, 0.13f, 0.36f, 0.14f)
        // The wing's leading edge sweeping out to its tip, and the trailing edge curving back in.
        halfPath.cubicTo(0.28f, 0.26f * span + 0.02f, 0.1f + tipShift, 0.42f * span, tipU, tipV)
        halfPath.cubicTo(tipU - 0.08f, 0.4f * span, -0.26f, 0.28f * span, -0.25f, 0.13f)
        halfPath.quadTo(-0.34f, 0.13f, -0.38f, 0.05f)
        halfPath.lineTo(-0.41f, 0f)
        halfPath.lineTo(-0.41f, -0.02f)
        halfPath.close()
        halfPath.transform(mirror, mirrorPath)
        bodyPath.reset()
        bodyPath.op(halfPath, mirrorPath, Path.Op.UNION)
    }

    /** Specks drifting slowly in the water, fading in and out. Clip to the channel first. */
    private fun drawMotes(canvas: Canvas, color: Int, strength: Float) {
        val cell = density * 22f
        fillPaint.shader = null
        fillPaint.color = color
        var j = floor(lo / cell).toInt()
        val last = (hi / cell).toInt() + 1
        while (j <= last) {
            val drift = fract(time * (0.08f + 0.06f * hash(j * 3.1f)) + hash(j * 1.7f))
            val y = (j + hash(j * 0.37f)) * cell - drift * cell
            val x = edgeX + inward * w * (0.12f + 0.76f * hash(j * 5.3f))
            fillPaint.alpha = alpha(a * strength * sin(PI.toFloat() * drift))
            canvas.drawCircle(x, y, density * (0.7f + 0.6f * hash(j * 9.1f)), fillPaint)
            j++
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Sea sparkle

    // When each speck of plankton last lit up (in [time] seconds), by its place along the screen.
    private val sparkLit = FloatArray(SPARK_SLOTS) { -100f }
    private var sparkLastTip = Float.NaN
    private val sparkPoints = Array(SPARK_LEVELS) { FloatArray(SPARK_MAX_PER_LEVEL * 2) }
    private val sparkCounts = IntArray(SPARK_LEVELS)

    /**
     * Sea sparkle: dark water full of plankton that lights up electric blue wherever the thumb
     * passes, brightest just past it, the trail behind shimmering and dimming. The water around
     * the thumb glows. On release a last ripple of light runs back down the trail, then it fades.
     */
    private fun drawSeaSparkle(canvas: Canvas) {
        val pitch = density * SPARK_PITCH_DP
        if (sparkLastTip.isNaN()) sparkLastTip = tip
        // Everything between where the tip was last frame and just past it now lights up; after
        // release the tip still carries on to where the thumb lifted.
        val zoneLo = min(sparkLastTip - dir * w * 0.2f, head)
        val zoneHi = max(sparkLastTip - dir * w * 0.2f, head)
        sparkLastTip = tip
        // On release, a ripple of light runs back from the head to where the swipe began.
        val ripple = tuning.fraction(LookParam.SPARKLE_RIPPLE)
        val wave = if (released && ripple > 0f) {
            val headEnd = if (dir > 0f) hi else lo
            headEnd - dir * (hi - lo) * easeOut(releaseAge / (KeptBand.HOLD_MILLIS * finish))
        } else {
            Float.NaN
        }
        if (a <= 2f) return

        fillChannel(canvas, argb(a * 0.92f, 1, 6, 18), argb(a * 0.86f, 3, 16, 38), argb(a * 0.86f, 8, 34, 66))
        canvas.save()
        canvas.clipPath(channelPath)
        // The wake: glowing water around the thumb, fading back along the trail.
        val wakeGlow = tuning.fraction(LookParam.SPARKLE_WAKE)
        if (wakeGlow > 0f) {
            // Without a ripple it stays where the thumb lifted.
            val glowY = if (released && !wave.isNaN()) wave else tip + dir * w * 0.2f
            val glowFade = (if (released) 0.6f else 1f) * wakeGlow
            fillPaint.shader = LinearGradient(
                0f, glowY, 0f, tailEnd,
                argb(a * 0.2f * glowFade, 30, 120, 255), Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
            fillPaint.alpha = 255
            canvas.drawPath(channelPath, fillPaint)
            fillPaint.shader = RadialGradient(
                axisX, glowY, w * 1.1f,
                argb(a * 0.38f * glowFade, 30, 130, 255), Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(edgeX - w, glowY - w * 1.2f, edgeX + w, glowY + w * 1.2f, fillPaint)
            fillPaint.shader = null
        }

        // Sort the plankton by brightness so each level draws in one batch.
        sparkCounts.fill(0)
        val trailSeconds = SPARK_GLOW_SECONDS * tuning.fraction(LookParam.SPARKLE_TRAIL)
        val radius = w * 0.85f
        var j = floor(lo / pitch).toInt()
        val last = (hi / pitch).toInt() + 1
        while (j <= last) {
            for (m in 0 until 2) {
                val id = j * 2 + m
                val h = hash(id * 1.31f)
                val y = (j + 0.15f + 0.7f * h) * pitch
                if (y < lo || y > hi) continue
                val across = 0.1f + 0.8f * hash(id * 7.7f)
                // Only inside the rounded ends.
                val ey = when {
                    y < lo + radius -> lo + radius - y
                    y > hi - radius -> y - (hi - radius)
                    else -> 0f
                }
                val ex = w * across - (w - radius)
                if (ey > 0f && ex > 0f && ex * ex + ey * ey > (radius - density * 2f).let { it * it }) continue
                val slot = Math.floorMod(id, SPARK_SLOTS)
                if (y in zoneLo..zoneHi) {
                    sparkLit[slot] = time
                } else if (released && ripple > 0f && abs(y - wave) < w * 0.3f) {
                    // A weaker ripple relights them as if disturbed longer ago.
                    sparkLit[slot] = max(sparkLit[slot], time - 0.15f / ripple)
                }
                val age = time - sparkLit[slot]
                // A bright flash as it is disturbed, then a glow that lingers and dims.
                val lit = if (age < 0f || age > 6f) {
                    0f
                } else if (trailSeconds > 0f) {
                    0.5f * exp(-age / trailSeconds) + 0.5f * exp(-age / 0.1f)
                } else {
                    0.5f * exp(-age / 0.1f)
                }
                val twinkle = 0.8f + 0.2f * sin(time * 9f + h * 40f)
                val resting = 0.06f + 0.05f * sin(time * 2.6f + h * 25f)
                val brightness = max(resting, lit * twinkle).coerceIn(0f, 1f)
                val level = (brightness * SPARK_LEVELS).toInt().coerceIn(0, SPARK_LEVELS - 1)
                val count = sparkCounts[level]
                if (count >= SPARK_MAX_PER_LEVEL) continue
                // They swirl a little, pushed aside in the thumb's wake.
                val wake = exp(-((y - tip) / (w * 0.6f)).let { it * it }) * if (released) 0f else 1f
                val x = edgeX + inward * (w * across +
                    density * (1.2f * sin(time * 0.9f + h * 30f) + 3f * wake * (across - 0.5f) * 2f))
                sparkPoints[level][count * 2] = x
                sparkPoints[level][count * 2 + 1] = y
                sparkCounts[level] = count + 1
            }
            j++
        }
        for (level in 0 until SPARK_LEVELS) {
            val count = sparkCounts[level]
            if (count == 0) continue
            val b = (level + 0.5f) / SPARK_LEVELS
            val points = sparkPoints[level]
            pointPaint.color = Color.rgb(30, 110, 255)
            pointPaint.strokeWidth = density * 6.5f * (0.5f + b)
            pointPaint.alpha = alpha(a * 0.12f * b)
            canvas.drawPoints(points, 0, count * 2, pointPaint)
            pointPaint.color = Color.rgb(80, 200, 255)
            pointPaint.strokeWidth = density * 3f * (0.6f + 0.6f * b)
            pointPaint.alpha = alpha(a * 0.45f * b)
            canvas.drawPoints(points, 0, count * 2, pointPaint)
            pointPaint.color = Color.rgb(225, 250, 255)
            pointPaint.strokeWidth = density * 1.3f * (0.6f + 0.7f * b)
            pointPaint.alpha = alpha(a * (0.25f + 0.75f * b))
            canvas.drawPoints(points, 0, count * 2, pointPaint)
        }
        canvas.restore()
        rim(canvas, Color.rgb(80, 160, 255), 0.4f)
    }

    // ---------------------------------------------------------------------------------------------
    // Dragon

    private val dragonSpineX = FloatArray(DRAGON_POINTS)
    private val dragonSpineY = FloatArray(DRAGON_POINTS)
    private val dragonX = FloatArray(DRAGON_POINTS)
    private val dragonY = FloatArray(DRAGON_POINTS)
    private val dragonNX = FloatArray(DRAGON_POINTS)
    private val dragonNY = FloatArray(DRAGON_POINTS)
    private var dragonFresh = true
    private var dragonLastY = 0f
    private val dragonSpeed = FeedbackSpring()
    private var dragonPhase = 0f

    /**
     * Dragon: a slim red-and-gold dragon swimming through a twilight sky of curling clouds after
     * its flaming pearl, which floats just past the thumb. Its long body winds behind it in
     * S-curves, longer the further you swipe, legs paddling, mane and whiskers streaming. On
     * release it catches up and takes the pearl in its jaws, the pearl flaring, then fades.
     */
    private fun drawDragon(canvas: Canvas) {
        val pearlY = head - dir * w * 0.3f
        val reach = if (released) easeOut(releaseAge / (KeptBand.HOLD_MILLIS * finish)) else 0f
        val closeIn = reach * tuning.fraction(LookParam.DRAGON_CATCH).coerceIn(0f, 1f)
        val flare = reach * tuning.fraction(LookParam.DRAGON_FLARE).coerceAtLeast(0f)
        // Its snout reaches 0.28 band widths past its nose; on release it closes in to hold the pearl.
        val noseY = pearlY - dir * w * (0.75f - 0.4f * closeIn)
        // It uncoils as the channel grows, its tail flame kept inside the water.
        val length = (abs(noseY - tailEnd) - w * 0.55f).coerceIn(w * 0.6f, w * DRAGON_MAX_LENGTH)
        val segment = length / (DRAGON_POINTS - 1)
        if (dragonFresh) {
            for (i in 0 until DRAGON_POINTS) {
                dragonSpineX[i] = axisX
                dragonSpineY[i] = noseY - dir * segment * i
            }
            dragonLastY = noseY
            dragonFresh = false
        }
        val velocity = if (frameSeconds > 0f) abs(noseY - dragonLastY) / frameSeconds else 0f
        dragonLastY = noseY
        dragonSpeed.step((velocity / (density * 900f)).coerceIn(0f, 1f), 60f, 1f, frameSeconds)
        dragonPhase += dt * DRAGON_WAVE_HZ * (1f + 1.5f * dragonSpeed.value) * 2f * PI.toFloat()
        dragonSpineX[0] = axisX
        dragonSpineY[0] = noseY
        val settle = 1f - exp(-4f * frameSeconds)
        for (i in 1 until DRAGON_POINTS) {
            dragonSpineX[i] += (axisX - dragonSpineX[i]) * settle
            val dx = dragonSpineX[i] - dragonSpineX[i - 1]
            val dy = dragonSpineY[i] - dragonSpineY[i - 1]
            val d = hypot(dx, dy).coerceAtLeast(0.001f)
            dragonSpineX[i] = dragonSpineX[i - 1] + dx / d * segment
            dragonSpineY[i] = dragonSpineY[i - 1] + dy / d * segment
        }
        if (a <= 2f) return

        // A twilight sky with curling clouds.
        fillChannel(canvas, argb(a * 0.86f, 16, 10, 44), argb(a * 0.78f, 42, 26, 90), argb(a * 0.8f, 90, 60, 146))
        canvas.save()
        canvas.clipPath(channelPath)
        drawClouds(canvas)
        canvas.restore()

        layOutDragon()
        drawDragonLegs(canvas)
        // The body.
        buildDragonOutline()
        fillPaint.shader = null
        fillPaint.color = Color.rgb(196, 34, 40)
        fillPaint.alpha = alpha(a)
        canvas.drawPath(bodyPath, fillPaint)
        // Scales: dark chevrons pointing back down the body.
        canvas.save()
        canvas.clipPath(bodyPath)
        strokePaint.shader = null
        strokePaint.color = Color.rgb(120, 14, 24)
        strokePaint.strokeWidth = density * 0.8f
        strokePaint.alpha = alpha(a * 0.55f)
        for (i in 3 until DRAGON_POINTS - 2) {
            val hw = dragonHalf(i)
            val bx = dragonX[i] - (dragonX[i - 1] - dragonX[i]) * 0.6f
            val by = dragonY[i] - (dragonY[i - 1] - dragonY[i]) * 0.6f
            path.reset()
            path.moveTo(dragonX[i] + dragonNX[i] * hw, dragonY[i] + dragonNY[i] * hw)
            path.lineTo(bx, by)
            path.lineTo(dragonX[i] - dragonNX[i] * hw, dragonY[i] - dragonNY[i] * hw)
            canvas.drawPath(path, strokePaint)
        }
        canvas.restore()
        // A gold ridge down its back with little spines.
        taper(dragonX, dragonY, DRAGON_POINTS) { f -> dragonHalf((f * (DRAGON_POINTS - 1)).roundToInt()) * 0.24f }
        fillPaint.color = Color.rgb(240, 186, 64)
        fillPaint.alpha = alpha(a)
        canvas.drawPath(path, fillPaint)
        fillPaint.color = Color.rgb(255, 208, 90)
        fillPaint.alpha = alpha(a)
        for (i in 3 until DRAGON_POINTS - 3 step 2) {
            val hw = dragonHalf(i) * 0.32f
            path.reset()
            path.moveTo(dragonX[i] + dragonNX[i] * hw, dragonY[i] + dragonNY[i] * hw)
            path.lineTo(dragonX[i + 1] * 0.9f + dragonX[i] * 0.1f, dragonY[i + 1] * 0.9f + dragonY[i] * 0.1f)
            path.lineTo(dragonX[i] - dragonNX[i] * hw, dragonY[i] - dragonNY[i] * hw)
            path.close()
            canvas.drawPath(path, fillPaint)
        }
        drawDragonTail(canvas)
        drawDragonHead(canvas, closeIn)
        drawPearl(canvas, pearlY, flare)
        rim(canvas, Color.rgb(220, 190, 255), 0.4f)
    }

    /** Places the body along the spine, an S-curve wave running down it to the tail. */
    private fun layOutDragon() {
        // Capped so the widest part of the body stays inside the channel.
        val swayAmount = (DRAGON_SWAY * tuning.fraction(LookParam.DRAGON_SWAY)).coerceIn(0f, 0.38f)
        for (i in 0 until DRAGON_POINTS) {
            val prev = (i - 1).coerceAtLeast(0)
            val next = (i + 1).coerceAtMost(DRAGON_POINTS - 1)
            var tx = dragonSpineX[prev] - dragonSpineX[next]
            var ty = dragonSpineY[prev] - dragonSpineY[next]
            val d = hypot(tx, ty).coerceAtLeast(0.001f)
            tx /= d
            ty /= d
            dragonNX[i] = -ty
            dragonNY[i] = tx
            val envelope = 0.12f + 0.88f * (i / 5f).coerceAtMost(1f)
            val sway = w * swayAmount * sin(i * 0.5f - dragonPhase) * envelope
            dragonX[i] = dragonSpineX[i] + dragonNX[i] * sway
            dragonY[i] = dragonSpineY[i] + dragonNY[i] * sway
        }
    }

    /** Half the body's width at point [i]: a slim neck behind the head, tapering to the tail. */
    private fun dragonHalf(i: Int): Float {
        val x = i / (DRAGON_POINTS - 1f)
        val neck = 1f - 0.3f * exp(-((x - 0.08f) / 0.04f).let { it * it })
        return w * (0.1f * (1f - x).pow(0.6f) + 0.02f) * neck
    }

    private fun buildDragonOutline() {
        bodyPath.reset()
        bodyPath.moveTo(dragonX[0] + dragonNX[0] * dragonHalf(0), dragonY[0] + dragonNY[0] * dragonHalf(0))
        for (i in 1 until DRAGON_POINTS) {
            val hw = dragonHalf(i)
            bodyPath.lineTo(dragonX[i] + dragonNX[i] * hw, dragonY[i] + dragonNY[i] * hw)
        }
        for (i in DRAGON_POINTS - 1 downTo 0) {
            val hw = dragonHalf(i)
            bodyPath.lineTo(dragonX[i] - dragonNX[i] * hw, dragonY[i] - dragonNY[i] * hw)
        }
        bodyPath.close()
    }

    /** Four short legs paddling, each ending in gold claws. */
    private fun drawDragonLegs(canvas: Canvas) {
        strokePaint.shader = null
        for (index in intArrayOf((DRAGON_POINTS * 0.2f).toInt(), (DRAGON_POINTS * 0.52f).toInt())) {
            val fx = dragonX[index - 1] - dragonX[index + 1]
            val fy = dragonY[index - 1] - dragonY[index + 1]
            val fd = hypot(fx, fy).coerceAtLeast(0.001f)
            val ux = fx / fd
            val uy = fy / fd
            val hw = dragonHalf(index)
            for (side in intArrayOf(-1, 1)) {
                val paddle = 0.55f + 0.4f * sin(dragonPhase * 1.3f + side * 1.6f + index)
                val ox = dragonNX[index] * side
                val oy = dragonNY[index] * side
                val lx = ox * cos(paddle) - ux * sin(paddle)
                val ly = oy * cos(paddle) - uy * sin(paddle)
                val rootX = dragonX[index] + ox * hw * 0.6f
                val rootY = dragonY[index] + oy * hw * 0.6f
                val length = w * 0.2f
                val kneeX = rootX + ox * length * 0.55f
                val kneeY = rootY + oy * length * 0.55f
                val footX = kneeX + lx * length * 0.6f
                val footY = kneeY + ly * length * 0.6f
                strokePaint.color = Color.rgb(176, 28, 36)
                strokePaint.strokeWidth = w * 0.055f
                strokePaint.alpha = alpha(a)
                canvas.drawLine(rootX, rootY, kneeX, kneeY, strokePaint)
                canvas.drawLine(kneeX, kneeY, footX, footY, strokePaint)
                strokePaint.color = Color.rgb(255, 214, 110)
                strokePaint.strokeWidth = density * 0.9f
                for (c in -1..1) {
                    val angle = c * 0.5f
                    val cx = lx * cos(angle) - ly * sin(angle)
                    val cy = lx * sin(angle) + ly * cos(angle)
                    canvas.drawLine(footX, footY, footX + cx * w * 0.06f, footY + cy * w * 0.06f, strokePaint)
                }
            }
        }
    }

    /** A fan of flame-like strands at the tail's tip. */
    private fun drawDragonTail(canvas: Canvas) {
        val last = DRAGON_POINTS - 1
        var bx = dragonX[last] - dragonX[last - 2]
        var by = dragonY[last] - dragonY[last - 2]
        val d = hypot(bx, by).coerceAtLeast(0.001f)
        bx /= d
        by /= d
        val px = -by
        val py = bx
        val length = w * 0.42f
        strokePaint.shader = null
        for (pass in 0 until 2) {
            strokePaint.color = if (pass == 0) Color.rgb(255, 120, 40) else Color.rgb(255, 222, 120)
            strokePaint.strokeWidth = density * if (pass == 0) 2.2f else 1f
            strokePaint.alpha = alpha(a * if (pass == 0) 0.85f else 0.9f)
            for (k in -2..2) {
                val wave = sin(dragonPhase * 1.4f + k * 0.9f) * 0.12f
                val spread = k * 0.2f + wave
                val ex = dragonX[last] + bx * length * (1f - 0.15f * abs(k)) + px * spread * length
                val ey = dragonY[last] + by * length * (1f - 0.15f * abs(k)) + py * spread * length
                path.reset()
                path.moveTo(dragonX[last], dragonY[last])
                path.quadTo(
                    dragonX[last] + bx * length * 0.5f - px * spread * length * 0.4f,
                    dragonY[last] + by * length * 0.5f - py * spread * length * 0.4f,
                    ex, ey,
                )
                canvas.drawPath(path, strokePaint)
            }
        }
    }

    /** The head: horns, a streaming mane, gold eyes and long whiskers curling back. */
    private fun drawDragonHead(canvas: Canvas, reach: Float) {
        var fx = dragonX[0] - dragonX[2]
        var fy = dragonY[0] - dragonY[2]
        val fd = hypot(fx, fy).coerceAtLeast(0.001f)
        fx /= fd
        fy /= fd
        // Head coordinates: x forward, y across, in band widths.
        matrixValues[0] = fx * w
        matrixValues[1] = -fy * w
        matrixValues[2] = dragonX[0]
        matrixValues[3] = fy * w
        matrixValues[4] = fx * w
        matrixValues[5] = dragonY[0]
        matrixValues[6] = 0f
        matrixValues[7] = 0f
        matrixValues[8] = 1f
        matrix.setValues(matrixValues)
        val unit = 1f / w
        canvas.save()
        canvas.concat(matrix)
        strokePaint.shader = null
        // The mane, streaming back along the neck.
        strokePaint.color = Color.rgb(255, 150, 60)
        strokePaint.strokeWidth = density * 1.6f * unit
        strokePaint.alpha = alpha(a * 0.85f)
        for (side in intArrayOf(-1, 1)) {
            for (k in 0 until 4) {
                val wave = 0.05f * sin(dragonPhase * 1.2f + k * 1.1f + side)
                path.reset()
                path.moveTo(-0.06f, side * (0.06f + k * 0.012f))
                path.quadTo(
                    -0.22f - k * 0.03f, side * (0.13f + k * 0.025f) + wave,
                    -0.38f - k * 0.05f, side * (0.08f + k * 0.035f) - wave,
                )
                canvas.drawPath(path, strokePaint)
            }
        }
        // Antler horns, forked.
        strokePaint.color = Color.rgb(250, 214, 120)
        strokePaint.strokeWidth = density * 2f * unit
        strokePaint.alpha = alpha(a)
        for (side in intArrayOf(-1, 1)) {
            canvas.drawLine(-0.04f, side * 0.07f, -0.3f, side * 0.15f, strokePaint)
            canvas.drawLine(-0.17f, side * 0.11f, -0.23f, side * 0.21f, strokePaint)
        }
        // The head.
        path.reset()
        path.moveTo(-0.14f, 0f)
        path.cubicTo(-0.14f, 0.13f, 0.04f, 0.15f, 0.12f, 0.09f)
        path.cubicTo(0.2f, 0.07f, 0.27f, 0.06f, 0.28f, 0f)
        path.cubicTo(0.27f, -0.06f, 0.2f, -0.07f, 0.12f, -0.09f)
        path.cubicTo(0.04f, -0.15f, -0.14f, -0.13f, -0.14f, 0f)
        path.close()
        fillPaint.shader = LinearGradient(
            -0.14f, 0f, 0.28f, 0f,
            Color.rgb(186, 30, 38), Color.rgb(232, 70, 56),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = alpha(a)
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
        // Gold brows, eyes and nostrils.
        strokePaint.strokeWidth = density * 1.2f * unit
        for (side in intArrayOf(-1, 1)) {
            canvas.drawLine(0.02f, side * 0.1f, 0.12f, side * 0.1f, strokePaint)
            fillPaint.color = Color.rgb(255, 214, 90)
            fillPaint.alpha = alpha(a)
            canvas.drawCircle(0.07f, side * 0.075f, 0.032f, fillPaint)
            fillPaint.color = Color.rgb(20, 10, 10)
            canvas.drawCircle(0.08f, side * 0.075f, 0.016f, fillPaint)
            fillPaint.color = Color.rgb(90, 10, 16)
            canvas.drawCircle(0.25f, side * 0.028f, 0.012f, fillPaint)
        }
        // Long whiskers from the snout, curling back and waving; they reach for the pearl.
        strokePaint.color = Color.rgb(255, 234, 170)
        strokePaint.strokeWidth = density * 1f * unit
        strokePaint.alpha = alpha(a * 0.9f)
        for (side in intArrayOf(-1, 1)) {
            val wave = sin(dragonPhase * 0.8f + side)
            path.reset()
            path.moveTo(0.22f, side * 0.05f)
            path.cubicTo(
                0.42f, side * 0.1f,
                0.3f + 0.06f * wave + 0.1f * reach, side * 0.34f,
                0.02f + 0.06f * wave, side * (0.44f - 0.04f * wave),
            )
            canvas.drawPath(path, strokePaint)
        }
        canvas.restore()
    }

    /** The flaming pearl just past the thumb; it flares when the dragon catches it. */
    private fun drawPearl(canvas: Canvas, y: Float, reach: Float) {
        val r = w * 0.14f * (1f + 0.15f * reach)
        val x = axisX
        fillPaint.shader = RadialGradient(
            x, y, r * (3f + 1.2f * reach),
            argb(a * (0.45f + 0.3f * reach), 255, 214, 140), Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawCircle(x, y, r * (3f + 1.2f * reach), fillPaint)
        fillPaint.shader = null
        // Flames licking around it.
        fillPaint.color = Color.rgb(255, 130, 50)
        for (k in 0 until 3) {
            val angle = time * 2.4f + k * 2.094f
            val ox = cos(angle)
            val oy = sin(angle)
            val px = -oy
            val py = ox
            val flicker = 1f + 0.25f * sin(time * 11f + k * 2f)
            val length = r * 1.1f * flicker
            path.reset()
            path.moveTo(x + ox * r * 0.8f + px * r * 0.45f, y + oy * r * 0.8f + py * r * 0.45f)
            path.quadTo(x + ox * (r + length * 0.6f) + px * r * 0.4f, y + oy * (r + length * 0.6f) + py * r * 0.4f, x + ox * (r + length) - px * r * 0.3f, y + oy * (r + length) - py * r * 0.3f)
            path.quadTo(x + ox * (r + length * 0.3f), y + oy * (r + length * 0.3f), x + ox * r * 0.8f - px * r * 0.45f, y + oy * r * 0.8f - py * r * 0.45f)
            path.close()
            fillPaint.alpha = alpha(a * 0.75f)
            canvas.drawPath(path, fillPaint)
        }
        fillPaint.shader = RadialGradient(
            x - r * 0.35f, y - r * 0.35f, r * 1.4f,
            intArrayOf(Color.WHITE, Color.rgb(250, 226, 180), Color.rgb(214, 156, 84)),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = alpha(a)
        canvas.drawCircle(x, y, r, fillPaint)
        fillPaint.shader = null
    }

    /** Stylised curling clouds, fixed in the sky so the dragon is seen to move through them. */
    private fun drawClouds(canvas: Canvas) {
        val cell = w * 0.95f
        var j = floor(lo / cell).toInt() - 1
        val last = (hi / cell).toInt() + 1
        while (j <= last) {
            val cy = (j + 0.5f * hash(j * 2.3f)) * cell + density * 4f * sin(time * 0.6f + j)
            val cx = edgeX + inward * w * (0.25f + 0.5f * hash(j * 4.1f))
            val s = w * (0.8f + 0.4f * hash(j * 6.7f))
            fillPaint.shader = null
            fillPaint.color = Color.rgb(196, 176, 246)
            fillPaint.alpha = alpha(a * 0.16f)
            canvas.drawCircle(cx, cy, s * 0.2f, fillPaint)
            canvas.drawCircle(cx - inward * s * 0.18f, cy + s * 0.08f, s * 0.14f, fillPaint)
            canvas.drawCircle(cx + inward * s * 0.2f, cy + s * 0.06f, s * 0.15f, fillPaint)
            strokePaint.shader = null
            strokePaint.color = Color.rgb(226, 214, 255)
            strokePaint.strokeWidth = density * 1.2f
            strokePaint.alpha = alpha(a * 0.28f)
            rect.set(cx - s * 0.08f, cy - s * 0.08f, cx + s * 0.08f, cy + s * 0.08f)
            canvas.drawArc(rect, time * 20f + j * 70f, 260f, false, strokePaint)
            j++
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Lava tube

    private val lavaY = Array(LAVA_BLOBS) { FeedbackSpring() }
    private val lavaBlobs = FloatArray(LAVA_BLOBS * 3)
    private var lavaFresh = true
    private var lavaTried = false
    private var lavaProgram: Any? = null

    /**
     * Lava tube: a glass tube of dark fluid with glowing blobs of goo. The blobs chase the thumb
     * on springs of different stiffness, so a quick swipe stretches them into a string that
     * necks and splits, and when you stop they catch up and merge; they rise and fall on their
     * own like a lava lamp. On release they keep drifting and merging while their heat cools from
     * yellow to deep red, then it fades.
     */
    private fun drawLavaTube(canvas: Canvas) {
        val lead = head - dir * w * 0.5f
        val reachBack = (abs(lead - tailEnd) - w * 0.45f).coerceAtLeast(0f)
        if (lavaFresh) {
            for (k in 0 until LAVA_BLOBS) lavaY[k].snapTo(lead - dir * w * 0.1f * k)
            lavaFresh = false
        }
        val edgeMargin = w * 0.35f
        val drift = tuning.fraction(LookParam.TUBE_DRIFT).coerceAtLeast(0f)
        for (k in 0 until LAVA_BLOBS) {
            val frac = k / (LAVA_BLOBS - 1f)
            val bob = if (drift <= 0f) 0f else w * 0.28f * drift * sin(time * (0.7f + 0.23f * k) + k * 2.1f) * frac.coerceAtLeast(0.25f)
            val target = lead - dir * reachBack * frac + bob
            // The lead blob keeps up with the thumb; each one behind is lazier, so they string out.
            lavaY[k].step(target, LAVA_STIFFNESS / (1f + 2.5f * k), if (k == 0) 0.8f else 0.55f, dt)
            val y = lavaY[k].value.coerceIn(lo + edgeMargin, hi - edgeMargin)
            val radius = w * (0.3f - 0.022f * k) * (1f + 0.12f * sin(time * 1.3f + k * 1.7f))
            lavaBlobs[k * 3] = edgeX + inward * w * (0.5f + 0.1f * sin(time * 0.9f + k * 2.3f))
            lavaBlobs[k * 3 + 1] = y
            lavaBlobs[k * 3 + 2] = radius
        }
        if (a <= 2f) return
        val cooling = tuning.fraction(LookParam.TUBE_COOL).coerceIn(0f, 1f)
        val heat = if (released && cooling > 0f) 1f - cooling * (KeptBand.fadeProgress(releaseAge, finish) * 0.8f +
            0.2f * easeOut(releaseAge / (KeptBand.HOLD_MILLIS * finish))) else 1f
        val glow = tuning.fraction(LookParam.TUBE_GLOW).coerceAtLeast(0f)

        val program = lavaProgram(canvas)
        val ready = program != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            runCatching { program.set(lavaBlobs, edgeX, inward, w, a / 255f, heat, glow) }
                .onFailure {
                    Log.w(TAG, "Lava tube falls back to painted blobs", it)
                    lavaProgram = null
                }
                .isSuccess
        if (ready && program != null) {
            shaderPaint.shader = program.shader
            canvas.drawPath(channelPath, shaderPaint)
            shaderPaint.shader = null
        } else {
            drawPaintedLava(canvas, heat)
        }
        // The glass: a long highlight down its inner side and a warm rim.
        strokePaint.shader = null
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = density * 2f
        strokePaint.alpha = alpha(a * 0.18f)
        val glassX = edgeX + inward * w * 0.8f
        if (hi - lo > w * 1.4f) canvas.drawLine(glassX, lo + w * 0.7f, glassX, hi - w * 0.7f, strokePaint)
        rim(canvas, Color.rgb(255, 190, 150), 0.42f)
    }

    private fun lavaProgram(canvas: Canvas): LavaProgram? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !canvas.isHardwareAccelerated) return null
        if (!lavaTried) {
            lavaTried = true
            lavaProgram = runCatching { LavaProgram() }
                .onFailure { Log.w(TAG, "Lava tube falls back to painted blobs", it) }
                .getOrNull()
        }
        return lavaProgram as? LavaProgram
    }

    /** Without the GPU program: the fluid, round blobs and necks between blobs that are close. */
    private fun drawPaintedLava(canvas: Canvas, heat: Float) {
        fillChannel(canvas, argb(a * 0.9f, 18, 3, 8), argb(a * 0.9f, 40, 8, 14), argb(a * 0.9f, 52, 10, 18))
        canvas.save()
        canvas.clipPath(channelPath)
        val hot = lift(Color.rgb(255, 120, 30), 0.1f * heat)
        val cool = Color.rgb(140, 20, 16)
        val color = blend(cool, hot, heat)
        strokePaint.shader = null
        strokePaint.color = color
        strokePaint.alpha = alpha(a)
        fillPaint.shader = null
        fillPaint.color = color
        fillPaint.alpha = alpha(a)
        for (k in 0 until LAVA_BLOBS) {
            val x = lavaBlobs[k * 3]
            val y = lavaBlobs[k * 3 + 1]
            val r = lavaBlobs[k * 3 + 2]
            canvas.drawCircle(x, y, r, fillPaint)
            for (m in k + 1 until LAVA_BLOBS) {
                val gap = hypot(lavaBlobs[m * 3] - x, lavaBlobs[m * 3 + 1] - y) - r - lavaBlobs[m * 3 + 2]
                if (gap < w * 0.3f) {
                    strokePaint.strokeWidth = min(r, lavaBlobs[m * 3 + 2]) * (1f - gap.coerceAtLeast(0f) / (w * 0.3f)) * 1.3f
                    canvas.drawLine(x, y, lavaBlobs[m * 3], lavaBlobs[m * 3 + 1], strokePaint)
                }
            }
        }
        canvas.restore()
    }

    // ---------------------------------------------------------------------------------------------
    // Seahorses

    private val horseY = Array(HORSES) { FeedbackSpring() }
    private val horseShow = Array(HORSES) { FeedbackSpring() }
    private var horsesFresh = true
    private var horseLastY = 0f
    private val horseSpeed = FeedbackSpring()
    private val horseCurl = FeedbackSpring(1f)
    private var horseFinPhase = 0f
    private val tailPointsX = FloatArray(HORSE_TAIL_POINTS)
    private val tailPointsY = FloatArray(HORSE_TAIL_POINTS)

    /**
     * Seahorses: up to four seahorses in a channel of sunny shallow water with seagrass swaying,
     * the first just past the thumb and the others following one behind another on springs,
     * bobbing upright, dorsal fins fluttering, tails uncurling a little as they hurry. More join
     * the longer the swipe. On release they drift on a little and curl their tails, then fade.
     */
    private fun drawSeahorses(canvas: Canvas) {
        val size = w * HORSE_SIZE
        val spacing = size * 1.3f
        // The leader drifts on a little after release, its curled tail staying inside the water.
        val drift = tuning.fraction(LookParam.HORSE_GLIDE).coerceAtLeast(0f)
        val glide = if (released && drift > 0f) w * 0.2f * drift * easeOut(releaseAge / KeptBand.millis(finish)) else 0f
        val leader = head - dir * w * 0.75f + dir * glide
        val most = tuning[LookParam.HORSE_COUNT].coerceIn(1, HORSES)
        val count = (1 + ((abs(leader - tailEnd) - size * 0.45f) / spacing).toInt()).coerceIn(1, most)
        if (horsesFresh) {
            horseY[0].snapTo(leader)
            horseShow[0].snapTo(1f)
            for (k in 1 until HORSES) {
                horseY[k].snapTo(leader - dir * spacing * 0.5f)
                horseShow[k].snapTo(0f)
            }
            horseLastY = leader
            horseCurl.snapTo(1f)
            horsesFresh = false
        }
        val velocity = if (frameSeconds > 0f) abs(leader - horseLastY) / frameSeconds else 0f
        horseLastY = leader
        horseSpeed.step((velocity / (density * 900f)).coerceIn(0f, 1f), 60f, 1f, frameSeconds)
        for (k in 0 until HORSES) {
            val stiffness = if (k == 0) 900f else 420f / (1f + 0.7f * k)
            horseY[k].step(leader - dir * spacing * k, stiffness, if (k == 0) 1f else 0.5f, dt)
            horseShow[k].step(if (k < count) 1f else 0f, 90f, 1f, dt)
        }
        horseCurl.step(if (released) 1f else 1f - 0.6f * horseSpeed.value, 40f, 1f, dt)
        horseFinPhase += dt * HORSE_FIN_HZ * 2f * PI.toFloat()
        if (a <= 2f) return

        fillChannel(canvas, argb(a * 0.86f, 8, 70, 96), argb(a * 0.76f, 20, 122, 140), argb(a * 0.76f, 74, 184, 190))
        canvas.save()
        canvas.clipPath(channelPath)
        streaks(canvas, Color.rgb(210, 255, 250), 0.14f, 3)
        drawSeagrass(canvas)
        canvas.restore()
        val margin = size * 0.5f
        for (k in HORSES - 1 downTo 0) {
            val show = horseShow[k].value.coerceIn(0f, 1f)
            if (show <= 0.02f) continue
            val y = if (hi - lo > margin * 2f) horseY[k].value.coerceIn(lo + margin, hi - margin) else (lo + hi) / 2f
            drawSeahorse(canvas, k, y, size, show)
        }
        rim(canvas, Color.rgb(210, 255, 250), 0.42f)
    }

    /** Blades of seagrass growing from the edge, swaying. */
    private fun drawSeagrass(canvas: Canvas) {
        val cell = w * 0.38f
        strokePaint.shader = null
        strokePaint.strokeWidth = density * 2.4f
        var j = floor(lo / cell).toInt()
        val last = (hi / cell).toInt() + 1
        while (j <= last) {
            val y = (j + 0.6f * hash(j * 3.3f)) * cell
            val h = hash(j * 8.9f)
            val reach = w * (0.28f + 0.22f * h)
            val sway = w * 0.14f * sin(time * 1.4f + j * 0.8f)
            strokePaint.color = if (h > 0.5f) Color.rgb(70, 170, 110) else Color.rgb(46, 140, 96)
            strokePaint.alpha = alpha(a * 0.55f)
            path.reset()
            path.moveTo(edgeX, y)
            path.quadTo(edgeX + inward * reach * 0.6f, y + sway * 0.3f, edgeX + inward * reach, y + sway)
            canvas.drawPath(path, strokePaint)
            j++
        }
    }

    /** One seahorse in profile, snout toward the middle of the screen, in unit coordinates. */
    private fun drawSeahorse(canvas: Canvas, k: Int, cy: Float, size: Float, show: Float) {
        val ha = a * show
        val light = HORSE_LIGHT[k % HORSE_LIGHT.size]
        val dark = HORSE_DARK[k % HORSE_DARK.size]
        val bobAmount = tuning.fraction(LookParam.HORSE_BOB).coerceAtLeast(0f)
        val bob = if (bobAmount > 0f) bobAmount * sin(time * 2.4f + k * 1.3f) else 0f
        val unit = 1f / size
        canvas.save()
        canvas.translate(axisX - inward * size * 0.02f, cy + size * 0.04f * bob)
        if (bobAmount > 0f) canvas.rotate(inward * 5f * bobAmount * sin(time * 2.4f + k * 1.3f + 0.9f))
        canvas.scale(inward * size, size)
        canvas.translate(-0.04f, -0.45f)

        // Dorsal fin on its back, fluttering fast.
        finPath.reset()
        finPath.moveTo(-0.155f, 0.34f)
        for (r in 0..6) {
            finPath.lineTo(-0.235f - 0.02f * sin(horseFinPhase + r * 0.9f + k), 0.34f + r * 0.03f)
        }
        finPath.lineTo(-0.15f, 0.53f)
        finPath.close()
        fillPaint.shader = null
        fillPaint.color = lift(light, 0.4f)
        fillPaint.alpha = alpha(ha * 0.55f)
        canvas.drawPath(finPath, fillPaint)
        strokePaint.shader = null
        strokePaint.color = light
        strokePaint.strokeWidth = density * 0.6f * unit
        strokePaint.alpha = alpha(ha * 0.6f)
        for (r in 0..6 step 2) {
            canvas.drawLine(-0.155f, 0.36f + r * 0.025f, -0.23f - 0.02f * sin(horseFinPhase + r * 0.9f + k), 0.34f + r * 0.03f, strokePaint)
        }

        // The tail, curling forward under the belly; it uncurls a little while hurrying.
        val curl = horseCurl.value.coerceIn(0f, 1f)
        val sweep = PI.toFloat() * (1.3f + 0.9f * curl)
        val centerX = 0.13f
        val centerY = 0.84f
        val r0 = 0.218f
        val a0 = -2.127f
        for (i in 0 until HORSE_TAIL_POINTS) {
            val s = i / (HORSE_TAIL_POINTS - 1f)
            val angle = a0 - sweep * s
            val r = r0 * (1f - 0.72f * s)
            tailPointsX[i] = centerX + r * cos(angle)
            tailPointsY[i] = centerY + r * sin(angle)
        }
        taper(tailPointsX, tailPointsY, HORSE_TAIL_POINTS) { s -> 0.055f * (1f - s) + 0.011f }
        fillPaint.shader = null
        fillPaint.color = dark
        fillPaint.alpha = alpha(ha)
        canvas.drawPath(path, fillPaint)
        strokePaint.color = blend(dark, light, 0.5f)
        strokePaint.strokeWidth = density * 0.7f * unit
        strokePaint.alpha = alpha(ha * 0.5f)
        for (i in 2 until HORSE_TAIL_POINTS - 2 step 2) {
            val nx = -(tailPointsY[i + 1] - tailPointsY[i - 1])
            val ny = tailPointsX[i + 1] - tailPointsX[i - 1]
            val nd = hypot(nx, ny).coerceAtLeast(0.0001f)
            val half = (0.11f * (1f - i / (HORSE_TAIL_POINTS - 1f)) + 0.022f) * 0.45f
            canvas.drawLine(
                tailPointsX[i] + nx / nd * half, tailPointsY[i] + ny / nd * half,
                tailPointsX[i] - nx / nd * half, tailPointsY[i] - ny / nd * half,
                strokePaint,
            )
        }

        // Head, neck and belly in one outline, snout pointing forward.
        bodyPath.reset()
        bodyPath.moveTo(0.34f, 0.115f)
        bodyPath.quadTo(0.22f, 0.105f, 0.13f, 0.07f)
        bodyPath.quadTo(0.1f, -0.03f, 0f, -0.02f)
        bodyPath.quadTo(-0.09f, -0.01f, -0.1f, 0.08f)
        bodyPath.cubicTo(-0.06f, 0.17f, -0.15f, 0.24f, -0.16f, 0.36f)
        bodyPath.cubicTo(-0.17f, 0.5f, -0.11f, 0.6f, -0.04f, 0.665f)
        bodyPath.lineTo(0.07f, 0.64f)
        bodyPath.cubicTo(0.17f, 0.56f, 0.2f, 0.4f, 0.14f, 0.29f)
        bodyPath.cubicTo(0.11f, 0.22f, 0.07f, 0.19f, 0.09f, 0.165f)
        bodyPath.quadTo(0.2f, 0.175f, 0.34f, 0.155f)
        bodyPath.quadTo(0.36f, 0.135f, 0.34f, 0.115f)
        bodyPath.close()
        fillPaint.shader = LinearGradient(-0.16f, 0f, 0.18f, 0f, dark, light, Shader.TileMode.CLAMP)
        fillPaint.alpha = alpha(ha)
        canvas.drawPath(bodyPath, fillPaint)
        fillPaint.shader = null
        canvas.save()
        canvas.clipPath(bodyPath)
        // Bony rings down the body, a pale belly and a few spots.
        strokePaint.color = dark
        strokePaint.strokeWidth = density * 0.9f * unit
        strokePaint.alpha = alpha(ha * 0.4f)
        var ring = 0.2f
        while (ring < 0.66f) {
            canvas.drawLine(-0.3f, ring, 0.3f, ring + 0.03f, strokePaint)
            ring += 0.045f
        }
        rect.set(0.05f, 0.3f, 0.15f, 0.56f)
        fillPaint.color = Color.WHITE
        fillPaint.alpha = alpha(ha * 0.3f)
        canvas.drawOval(rect, fillPaint)
        fillPaint.alpha = alpha(ha * 0.7f)
        canvas.drawCircle(-0.06f, 0.3f, 0.012f, fillPaint)
        canvas.drawCircle(-0.03f, 0.45f, 0.01f, fillPaint)
        canvas.drawCircle(0.02f, 0.21f, 0.009f, fillPaint)
        canvas.restore()
        // The coronet on its crown, a fluttering fin behind the head and its eye.
        fillPaint.color = dark
        fillPaint.alpha = alpha(ha)
        canvas.drawCircle(-0.02f, -0.02f, 0.02f, fillPaint)
        canvas.drawCircle(0.02f, -0.035f, 0.016f, fillPaint)
        canvas.drawCircle(-0.055f, -0.005f, 0.015f, fillPaint)
        finPath.reset()
        finPath.moveTo(-0.04f, 0.15f)
        finPath.quadTo(-0.1f - 0.02f * sin(horseFinPhase * 1.2f + k), 0.13f, -0.09f, 0.21f)
        finPath.close()
        fillPaint.color = lift(light, 0.5f)
        fillPaint.alpha = alpha(ha * 0.6f)
        canvas.drawPath(finPath, fillPaint)
        fillPaint.color = Color.rgb(250, 250, 240)
        fillPaint.alpha = alpha(ha)
        canvas.drawCircle(0.045f, 0.045f, 0.03f, fillPaint)
        fillPaint.color = Color.rgb(20, 20, 30)
        canvas.drawCircle(0.05f, 0.045f, 0.018f, fillPaint)
        fillPaint.color = Color.WHITE
        canvas.drawCircle(0.056f, 0.038f, 0.006f, fillPaint)
        canvas.restore()
    }

    // ---------------------------------------------------------------------------------------------
    // Shared pieces

    /** The arrow, with a halo in the opposite brightness so it reads on any colour. */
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

    /**
     * A tapered ribbon along the points into [path], [halfWidth] of 0 at the first point to 1 at
     * the last. One filled shape, so it stays even when see-through (overlapping strokes bead).
     */
    private inline fun taper(xs: FloatArray, ys: FloatArray, count: Int, halfWidth: (Float) -> Float) {
        path.reset()
        for (pass in 0 until 2) {
            for (step in 0 until count) {
                val i = if (pass == 0) step else count - 1 - step
                val prev = (i - 1).coerceAtLeast(0)
                val next = (i + 1).coerceAtMost(count - 1)
                val tx = xs[next] - xs[prev]
                val ty = ys[next] - ys[prev]
                val d = hypot(tx, ty).coerceAtLeast(0.0001f)
                val side = if (pass == 0) 1f else -1f
                val hw = halfWidth(i / (count - 1f)) * side
                val x = xs[i] - ty / d * hw
                val y = ys[i] + tx / d * hw
                if (pass == 0 && step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
        }
        path.close()
    }

    private fun hash(x: Float): Float {
        val s = sin(x * 127.1f) * 43758.547f
        return s - floor(s)
    }

    private fun hash(x: Int): Float = hash(x.toFloat())

    private fun fract(x: Float): Float = x - floor(x)

    private fun easeOut(x: Float): Float = 1f - (1f - x.coerceIn(0f, 1f)).pow(3)

    private fun alpha(value: Float): Int = value.roundToInt().coerceIn(0, 255)

    private fun argb(alpha: Float, r: Int, g: Int, b: Int): Int = Color.argb(alpha(alpha), r, g, b)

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
        const val TAG = "GestureCreatureLooks"
        const val WIDTH_SCALE = 1.15f
        /** How far past the thumb the head runs, in band widths. */
        const val LEAD = 0.6f

        /** The manta's length, nose to tail root, in band widths. */
        const val MANTA_SIZE = 1.05f
        const val MANTA_TAIL_POINTS = 10
        const val MANTA_TAIL_LENGTH = 1.1f
        const val MANTA_BEAT_HZ = 1.1f

        const val SPARK_SLOTS = 4096
        const val SPARK_PITCH_DP = 2.8f
        const val SPARK_LEVELS = 5
        const val SPARK_MAX_PER_LEVEL = 400
        const val SPARK_GLOW_SECONDS = 0.7f

        const val DRAGON_POINTS = 28
        /** The longest the dragon grows, in band widths. */
        const val DRAGON_MAX_LENGTH = 6.5f
        const val DRAGON_SWAY = 0.2f
        const val DRAGON_WAVE_HZ = 1.1f

        const val LAVA_BLOBS = 8
        const val LAVA_STIFFNESS = 1400f

        const val HORSES = 4
        /** Each seahorse's height, in band widths. */
        const val HORSE_SIZE = 0.88f
        const val HORSE_TAIL_POINTS = 16
        const val HORSE_FIN_HZ = 7f
        val HORSE_LIGHT = intArrayOf(
            Color.rgb(255, 150, 96), Color.rgb(255, 210, 90), Color.rgb(255, 140, 180), Color.rgb(186, 160, 255),
        )
        val HORSE_DARK = intArrayOf(
            Color.rgb(206, 78, 48), Color.rgb(214, 148, 28), Color.rgb(196, 64, 120), Color.rgb(116, 88, 212),
        )
    }
}

/** The Lava tube's metaball program; compiled on first use, Android 13 and later only. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class LavaProgram {
    val shader = RuntimeShader(LAVA_SKSL)
    private val blobNames = Array(8) { "uB$it" }

    fun set(blobs: FloatArray, edgeX: Float, inward: Float, width: Float, alpha: Float, heat: Float, glow: Float) {
        for (k in 0 until 8) {
            shader.setFloatUniform(blobNames[k], blobs[k * 3], blobs[k * 3 + 1], blobs[k * 3 + 2])
        }
        shader.setFloatUniform("uEdge", edgeX, inward)
        shader.setFloatUniform("uWidth", width)
        shader.setFloatUniform("uAlpha", alpha)
        shader.setFloatUniform("uHeat", heat)
        shader.setFloatUniform("uGlow", glow)
    }
}

/**
 * Metaballs: each blob adds r²/d² to a field and the goo is wherever the field passes 1, so
 * blobs neck together as they approach and pinch apart as they separate. The field's slope gives
 * a surface direction for a glossy highlight, and a warm halo around the goo is read straight
 * from the field, no blur needed.
 */
private const val LAVA_SKSL = """
uniform float3 uB0;
uniform float3 uB1;
uniform float3 uB2;
uniform float3 uB3;
uniform float3 uB4;
uniform float3 uB5;
uniform float3 uB6;
uniform float3 uB7;
uniform float2 uEdge;
uniform float uWidth;
uniform float uAlpha;
uniform float uHeat;
uniform float uGlow;

float ball(float2 p, float3 b, inout float2 slope) {
    float2 q = p - b.xy;
    float d = dot(q, q) + 1.0;
    float f = b.z * b.z / d;
    slope += -2.0 * f / d * q;
    return f;
}

half4 main(float2 p) {
    float2 slope = float2(0.0);
    float field = ball(p, uB0, slope) + ball(p, uB1, slope) + ball(p, uB2, slope) + ball(p, uB3, slope)
        + ball(p, uB4, slope) + ball(p, uB5, slope) + ball(p, uB6, slope) + ball(p, uB7, slope);
    float across = clamp((p.x - uEdge.x) * uEdge.y / uWidth, 0.0, 1.0);
    float3 col = mix(float3(0.07, 0.012, 0.03), float3(0.2, 0.04, 0.07), across);
    col += float3(0.55, 0.16, 0.03) * smoothstep(0.25, 1.0, field) * 0.55 * uHeat * uGlow;
    float inside = smoothstep(0.92, 1.08, field);
    float core = smoothstep(1.0, 3.2, field);
    float3 hot = mix(float3(1.0, 0.36, 0.06), float3(1.0, 0.86, 0.5), core);
    float3 cool = mix(float3(0.42, 0.05, 0.04), float3(0.72, 0.2, 0.07), core);
    float3 goo = mix(cool, hot, uHeat);
    float len = length(slope);
    float2 n = len > 0.00001 ? -slope / len : float2(0.0);
    float2 light = normalize(float2(-uEdge.y * 0.35, -1.0));
    float rimBand = 1.0 - smoothstep(1.0, 1.9, field);
    float spec = pow(max(dot(n, light), 0.0), 5.0) * rimBand;
    goo = goo * (0.78 + 0.22 * smoothstep(1.0, 1.6, field)) + float3(1.0, 0.95, 0.85) * spec * 0.55;
    col = mix(col, goo, inside);
    float alpha = uAlpha * mix(0.9, 1.0, inside);
    return half4(half3(col * alpha), half(alpha));
}
"""
