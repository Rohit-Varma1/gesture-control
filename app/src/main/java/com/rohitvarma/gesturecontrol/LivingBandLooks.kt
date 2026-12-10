package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Comb jelly, Plasma and Koi, for up/down swipes. Each keeps one steady silhouette the same width
 * from where the swipe began to a little past the thumb, and puts something alive inside it: rainbow
 * comb rows rippling along a see-through jelly, lightning crackling through a glass tube to the
 * thumb, a koi swimming in a channel of water. Everything is drawn with plain shapes, strokes and
 * gradients, never blurs, since blurs are rasterised on the CPU on the render thread every panel
 * shares. Nothing is thrown off at the end.
 */
internal class LivingBandLooks(private val density: Float) {
    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    // The swipe's direction, held through the release: the zip can overshoot the start a hair,
    // which would otherwise flip the head to the other end for a frame.
    private var heldDirection = 1f

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val bodyPath = Path()
    private val channelPath = Path()
    private val finPath = Path()
    private val rect = RectF()
    private val hsv = FloatArray(3)

    // Comb jelly: the comb plates, sorted by colour and brightness so they draw in a few batches.
    private val plateLines = Array(COMB_HUES * COMB_LEVELS) { FloatArray(COMB_MAX_PLATES * 4) }
    private val plateCounts = IntArray(COMB_HUES * COMB_LEVELS)
    private val hueColors = IntArray(COMB_HUES) { Color.HSVToColor(floatArrayOf(it * 360f / COMB_HUES, 0.72f, 1f)) }

    // Koi: its spine, which follows its nose like a rope, and how fast the nose is moving.
    private val spineX = FloatArray(KOI_POINTS)
    private val spineY = FloatArray(KOI_POINTS)
    private val bodyX = FloatArray(KOI_POINTS)
    private val bodyY = FloatArray(KOI_POINTS)
    private val normalX = FloatArray(KOI_POINTS)
    private val normalY = FloatArray(KOI_POINTS)
    private var koiFresh = true
    private var koiLastNoseY = 0f
    private val koiSpeed = FeedbackSpring()
    private var koiSwimPhase = 0f

    fun reset() {
        koiFresh = true
        koiSpeed.snapTo(0f)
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
        val dir = heldDirection
        val w = density * t.feel.edgeBandWidthDp * WIDTH_SCALE
        val head = tipY + dir * w * LEAD
        val start = tailY - dir * w * 0.2f
        when (t.bandLook) {
            BandLook.COMB_JELLY -> drawCombJelly(canvas, t, edgeX, inward, w, start, head, dir, releaseAge, visibility, now)
            BandLook.PLASMA -> drawPlasma(canvas, t, edgeX, inward, w, start, head, dir, releaseAge, visibility, now)
            BandLook.KOI -> drawKoi(canvas, t, edgeX, inward, w, start, head, dir, releaseAge, visibility, now)
            else -> Unit
        }
    }

    /** The band's steady outline: a half-capsule hugging the edge, round at both ends. */
    private fun buildBand(edgeX: Float, w: Float, start: Float, head: Float, into: Path) {
        var lo = min(start, head)
        var hi = max(start, head)
        val shortest = w * 1.8f
        if (hi - lo < shortest) {
            val middle = (lo + hi) / 2f
            lo = middle - shortest / 2f
            hi = middle + shortest / 2f
        }
        rect.set(edgeX - w, lo, edgeX + w, hi)
        into.reset()
        into.addRoundRect(rect, w * 0.85f, w * 0.85f, Path.Direction.CW)
    }

    private fun seconds(now: Long): Float = (now % 1_000_000L) / 1000f

    // ---------------------------------------------------------------------------------------------
    // Comb jelly

    /**
     * Comb jelly: a see-through jelly body along the edge with two rows of comb plates. Waves ripple
     * along the rows toward the head, and each plate flashes a rainbow as a wave passes it, like
     * light diffracting off a real comb jelly's beating cilia. The faster the swipe, the faster the
     * waves. On release one bright rainbow wave sweeps from the tail up to the head.
     */
    private fun drawCombJelly(
        canvas: Canvas,
        t: LobeTargets,
        edgeX: Float,
        inward: Float,
        w: Float,
        start: Float,
        head: Float,
        dir: Float,
        releaseAge: Float,
        visibility: Float,
        now: Long,
    ) {
        if (visibility <= 0.01f) return
        val a = 255f * visibility
        val time = seconds(now)
        val tint = COMB_TINT
        buildBand(edgeX, w, start, head, bodyPath)
        // A soft halo around the jelly, from wide faint strokes rather than a blur.
        strokePaint.shader = null
        strokePaint.color = tint
        strokePaint.strokeWidth = w * 0.45f
        strokePaint.alpha = (a * 0.06f).roundToInt()
        canvas.drawPath(bodyPath, strokePaint)
        strokePaint.strokeWidth = w * 0.18f
        strokePaint.alpha = (a * 0.12f).roundToInt()
        canvas.drawPath(bodyPath, strokePaint)
        // The body: nearly clear, denser toward its rim like real jelly.
        fillPaint.shader = LinearGradient(
            edgeX, 0f, edgeX + inward * w, 0f,
            intArrayOf(withAlpha(tint, (a * 0.1f).roundToInt()), withAlpha(tint, (a * 0.2f).roundToInt()), withAlpha(lift(tint, 0.45f), (a * 0.5f).roundToInt())),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawPath(bodyPath, fillPaint)
        fillPaint.shader = null
        strokePaint.color = lift(tint, 0.7f)
        strokePaint.strokeWidth = density * 1.2f
        strokePaint.alpha = (a * 0.6f).roundToInt()
        canvas.drawPath(bodyPath, strokePaint)
        // Its gut, a faint canal along the middle.
        val lo = min(start, head)
        val hi = max(start, head)
        if (hi - lo > w * 1.4f) {
            linePaint.color = lift(tint, 0.5f)
            linePaint.strokeWidth = density * 1f
            linePaint.alpha = (a * 0.25f).roundToInt()
            val gx = edgeX + inward * w * 0.14f
            canvas.drawLine(gx, lo + w * 0.6f, gx, hi - w * 0.6f, linePaint)
        }

        // The comb rows. Plates are fixed to the body from its tail, so new ones appear at the head
        // as it grows and the waves run over them.
        val energy = t.plumpness.coerceIn(0f, 1f)
        val speed = COMB_WAVE_SPEED * (1f + 1.3f * energy) * t.tuning.fraction(LookParam.COMB_SPEED)
        val length = (head - start) * dir
        val sweepAmount = t.tuning.fraction(LookParam.COMB_SWEEP)
        val sweep = if (releaseAge >= 0f && !t.cancelled && sweepAmount > 0f) {
            start + dir * length * (releaseAge / (COMB_SWEEP_MILLIS * t.bandFinish)).coerceIn(0f, 1.2f)
        } else {
            Float.NaN
        }
        plateCounts.fill(0)
        val pitch = density * COMB_PITCH_DP
        val bodyLength = length + w * 0.2f
        for (row in 0 until COMB_ROWS) {
            // The rows run like meridians: widest apart in the middle of the body, drawing
            // together toward both ends.
            val across = COMB_ROW_ACROSS[row]
            val count = (bodyLength / pitch).toInt().coerceAtMost(COMB_MAX_PLATES / COMB_ROWS)
            val half = density * (2.6f - 0.3f * row)
            // The row's track, faintly, so the plates read as rows on a body.
            path.reset()
            for (k in 0..count) {
                val u = k * pitch
                val x = edgeX + inward * w * across * meridian(u / bodyLength)
                val y = start + dir * u
                if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            strokePaint.shader = null
            strokePaint.color = lift(tint, 0.3f)
            strokePaint.strokeWidth = density * 0.8f
            strokePaint.alpha = (a * 0.18f).roundToInt()
            canvas.drawPath(path, strokePaint)
            for (k in 1 until count) {
                val u = k * pitch
                val reach = meridian(u / bodyLength)
                if (reach < 0.2f) continue
                val x = edgeX + inward * w * across * reach
                val y = start + dir * u
                val phase = u / (density * COMB_WAVE_DP) - time * speed + row * 0.29f
                val crest = (0.5f + 0.5f * sin(2f * PI.toFloat() * phase)).pow(5f)
                var bright = 0.14f + 0.86f * crest
                var hue = fract(phase * 0.6f + u / (density * 150f) + row * 0.2f)
                if (!sweep.isNaN()) {
                    val d = (y - sweep) / (density * 14f)
                    val flash = kotlin.math.exp(-d * d) * sweepAmount
                    bright = max(bright, flash * 1.2f)
                    hue = fract(hue + flash * 0.3f)
                }
                val level = when {
                    bright > 0.72f -> 2
                    bright > 0.4f -> 1
                    else -> 0
                }
                val bucket = (hue * COMB_HUES).toInt().coerceIn(0, COMB_HUES - 1) * COMB_LEVELS + level
                val lines = plateLines[bucket]
                val at = plateCounts[bucket] * 4
                if (at + 4 > lines.size) continue
                val plate = half * (0.55f + 0.45f * reach)
                lines[at] = x - inward * plate
                lines[at + 1] = y
                lines[at + 2] = x + inward * plate
                lines[at + 3] = y
                plateCounts[bucket] += 1
            }
        }
        // A glow behind the brightest plates, then every plate.
        val plateGlow = t.tuning.fraction(LookParam.COMB_GLOW)
        for (pass in (if (plateGlow > 0f) 0 else 1) until 2) {
            for (bucket in plateCounts.indices) {
                val n = plateCounts[bucket]
                if (n == 0) continue
                val level = bucket % COMB_LEVELS
                if (pass == 0 && level < 2) continue
                linePaint.color = if (pass == 0) hueColors[bucket / COMB_LEVELS] else lift(hueColors[bucket / COMB_LEVELS], 0.15f * level)
                linePaint.strokeWidth = density * if (pass == 0) 7f else 1.9f
                linePaint.alpha = (a * if (pass == 0) 0.2f * plateGlow else COMB_LEVEL_ALPHA[level]).roundToInt().coerceIn(0, 255)
                canvas.drawLines(plateLines[bucket], 0, n * 4, linePaint)
            }
        }
        // The balance organ at its head, a tiny bright point.
        val ox = edgeX + inward * w * 0.22f
        val oy = head - dir * w * 0.5f
        dot(canvas, ox, oy, density * 1.6f, lift(tint, 0.6f), a)
        drawArrow(canvas, t, edgeX + inward * w * 0.55f, head - dir * w * 0.25f, dir, visibility, now)
    }

    /** How far a comb row sits from the edge at [s] of the body's length: 0 at its ends, 1 mid-body. */
    private fun meridian(s: Float): Float = sin(PI.toFloat() * s.coerceIn(0f, 1f)).coerceAtLeast(0f).pow(0.45f)

    // ---------------------------------------------------------------------------------------------
    // Plasma

    /**
     * Plasma: a plasma globe laid along the edge. Inside a dark glass tube, lightning filaments
     * crackle from a glowing electrode where the swipe began to a hot spot just past the thumb,
     * wandering, forking and flickering like touching a plasma ball. On release they flare in one
     * discharge and fade.
     */
    private fun drawPlasma(
        canvas: Canvas,
        t: LobeTargets,
        edgeX: Float,
        inward: Float,
        w: Float,
        start: Float,
        head: Float,
        dir: Float,
        releaseAge: Float,
        visibility: Float,
        now: Long,
    ) {
        if (visibility <= 0.01f) return
        val a = 255f * visibility
        val time = seconds(now)
        buildBand(edgeX, w, start, head, bodyPath)
        // Violet light spilling around the glass.
        strokePaint.shader = null
        strokePaint.color = PLASMA_GLOW
        strokePaint.strokeWidth = w * 0.4f
        strokePaint.alpha = (a * 0.07f).roundToInt()
        canvas.drawPath(bodyPath, strokePaint)
        // Dark glass, clearer toward its rim.
        fillPaint.shader = LinearGradient(
            edgeX, 0f, edgeX + inward * w, 0f,
            intArrayOf(Color.argb((a * 0.72f).roundToInt(), 10, 5, 24), Color.argb((a * 0.6f).roundToInt(), 20, 8, 42), Color.argb((a * 0.7f).roundToInt(), 60, 30, 96)),
            floatArrayOf(0f, 0.7f, 1f),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawPath(bodyPath, fillPaint)
        fillPaint.shader = null

        val discharge = t.tuning.fraction(LookParam.PLASMA_DISCHARGE)
        val flare = if (releaseAge >= 0f && !t.cancelled && discharge > 0f) 1f + 1.3f * discharge * kotlin.math.exp(-releaseAge / PLASMA_FLARE_MILLIS) else 1f
        val crackle = t.tuning.fraction(LookParam.PLASMA_CRACKLE)
        val glow = t.tuning.fraction(LookParam.PLASMA_GLOW)
        val ex = edgeX + inward * w * 0.36f
        val ey = start + dir * w * 0.55f
        val cx = edgeX + inward * w * 0.5f
        val cy = head - dir * w * 0.45f
        val length = abs(cy - ey)
        // A violet haze around the electrode.
        dot(canvas, ex, ey, w * 0.18f, PLASMA_GLOW, a * 0.8f)
        if (length > density * 6f) {
            val energy = t.plumpness.coerceIn(0f, 1f)
            val flicker = floor(time * PLASMA_FLICKER_HZ)
            for (f in 0 until PLASMA_FILAMENTS) {
                val seed = f * 1.93f + 0.7f
                val pulse = 0.55f + 0.45f * (0.5f + 0.5f * sin(time * (4.1f + f * 0.9f) + seed * 3f))
                val bright = (pulse * flare).coerceAtMost(2f)
                buildFilament(path, edgeX, inward, w, ex, ey, cx, cy, length, time * (1f + energy), seed, flicker + f * 17f, 0f, 1f, crackle)
                strokeFilament(canvas, path, bright, a, glow)
                // Some filaments fork partway, a thinner spark wandering off and back.
                if (f % 2 == 0) {
                    val from = 0.35f + 0.25f * fract(seed * 7.3f + floor(time * 1.5f) * 0.37f)
                    buildFilament(path, edgeX, inward, w, ex, ey, cx, cy, length, time * 1.4f, seed + 11f, flicker + f * 5f, from, from + 0.22f, crackle)
                    strokeFilament(canvas, path, bright * 0.6f, a, glow)
                }
            }
        }
        // The electrode's glowing core, and the hot spot where the filaments meet the thumb.
        val beat = 0.8f + 0.2f * sin(time * 9f)
        dot(canvas, ex, ey, density * 3.2f, PLASMA_MID, a)
        dot(canvas, cx, cy, density * (4.5f + 2f * (flare - 1f)) * beat, PLASMA_MID, a)
        // The glass: a crisp rim and a reflection running its length.
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = density * 1.1f
        strokePaint.alpha = (a * 0.38f).roundToInt()
        canvas.drawPath(bodyPath, strokePaint)
        val lo = min(start, head)
        val hi = max(start, head)
        if (hi - lo > w * 1.6f) {
            linePaint.color = Color.WHITE
            linePaint.strokeWidth = density * 1.2f
            linePaint.alpha = (a * 0.2f).roundToInt()
            val rx = edgeX + inward * w * 0.8f
            canvas.drawLine(rx, lo + w * 0.7f, rx, hi - w * 0.7f, linePaint)
        }
        drawArrow(canvas, t, cx, cy - dir * density * 2f, dir, visibility, now)
    }

    /**
     * One filament from [from] to [to] of the way between the electrode and the hot spot: pinned at
     * both ends, wandering across the tube in between, with a fine jagged crackle [jagged] times
     * the usual size (0 leaves a smooth arc).
     */
    private fun buildFilament(
        into: Path,
        edgeX: Float,
        inward: Float,
        w: Float,
        ex: Float,
        ey: Float,
        cx: Float,
        cy: Float,
        length: Float,
        time: Float,
        seed: Float,
        crackle: Float,
        from: Float,
        to: Float,
        jagged: Float,
    ) {
        into.reset()
        val samples = PLASMA_SAMPLES
        val scale = length / (density * 26f)
        for (i in 0..samples) {
            val s = from + (to - from) * i / samples
            // sin(π) is a hair below zero in floats, and a negative to the power 0.7 is NaN, which
            // made the whole filament disappear.
            val envelope = sin(PI.toFloat() * s.coerceIn(0f, 1f)).coerceAtLeast(0f).pow(0.7f)
            val wander = 0.55f * sin(s * scale + time * 1.7f + seed) +
                0.3f * sin(s * scale * 2.6f - time * 3.3f + seed * 2.1f) +
                0.15f * sin(s * scale * 6.1f + time * 8.7f + seed * 3.7f)
            val jag = if (jagged > 0f) (hash(seed + i * 0.61f + crackle) - 0.5f) * density * 2.6f * jagged * envelope else 0f
            val x = (ex + (cx - ex) * s + inward * (w * 0.36f * envelope * wander + jag))
            val lowX = edgeX + inward * w * 0.08f
            val highX = edgeX + inward * w * 0.92f
            val clamped = if (inward > 0f) x.coerceIn(lowX, highX) else x.coerceIn(highX, lowX)
            val y = ey + (cy - ey) * s
            if (i == 0) into.moveTo(clamped, y) else into.lineTo(clamped, y)
        }
    }

    /** A filament as lightning: a wide violet glow ([glow] times the usual), a magenta body and a white-hot core. */
    private fun strokeFilament(canvas: Canvas, path: Path, bright: Float, a: Float, glow: Float) {
        strokePaint.shader = null
        if (glow > 0f) {
            strokePaint.color = PLASMA_GLOW
            strokePaint.strokeWidth = density * 11f
            strokePaint.alpha = (a * 0.09f * bright * glow).roundToInt().coerceIn(0, 255)
            canvas.drawPath(path, strokePaint)
            strokePaint.strokeWidth = density * 6f
            strokePaint.alpha = (a * 0.16f * bright * glow).roundToInt().coerceIn(0, 255)
            canvas.drawPath(path, strokePaint)
        }
        strokePaint.color = PLASMA_MID
        strokePaint.strokeWidth = density * 3f
        strokePaint.alpha = (a * 0.5f * bright).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, strokePaint)
        strokePaint.color = PLASMA_CORE
        strokePaint.strokeWidth = density * 1.4f
        strokePaint.alpha = (a * bright.coerceAtMost(1f)).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, strokePaint)
    }

    // ---------------------------------------------------------------------------------------------
    // Koi

    /**
     * Koi: a channel of clear water along the edge with a koi swimming in it. Its nose leads the
     * thumb and its body follows like a rope, bending as it turns; it swims with a wave running down
     * to its tail, faster the faster you go, fins sculling and tail streaming. White with orange-red
     * patches, like a Kohaku. On release the channel stays at its full length and the koi glides on
     * in plain sight, beating faster, then the water and the koi fade out together.
     */
    private fun drawKoi(
        canvas: Canvas,
        t: LobeTargets,
        edgeX: Float,
        inward: Float,
        w: Float,
        start: Float,
        head: Float,
        dir: Float,
        releaseAge: Float,
        visibility: Float,
        now: Long,
    ) {
        val dt = frameSeconds
        val time = seconds(now)
        val axisX = edgeX + inward * w * 0.5f
        val released = releaseAge >= 0f && !t.cancelled
        val glideAmount = t.tuning.fraction(LookParam.KOI_GLIDE)
        val glide = if (released && glideAmount > 0f) w * 0.6f * glideAmount * easeOut(releaseAge / (KeptBand.millis(t.bandFinish))) else 0f
        val noseX = axisX
        val noseY = head - dir * w * 0.55f + dir * glide
        val segment = w * KOI_LENGTH / (KOI_POINTS - 1)
        if (koiFresh) {
            for (i in 0 until KOI_POINTS) {
                spineX[i] = noseX
                spineY[i] = noseY - dir * segment * i
            }
            koiLastNoseY = noseY
            koiFresh = false
        }
        // How fast it is swimming decides how fast its body waves.
        val velocity = if (dt > 0f) abs(noseY - koiLastNoseY) / dt else 0f
        koiLastNoseY = noseY
        koiSpeed.step((velocity / (density * 900f)).coerceIn(0f, 1f), 60f, 1f, dt)
        val beat = KOI_BEAT_HZ * (1f + 1.6f * koiSpeed.value) * if (released) 1f + 0.6f * t.tuning.fraction(LookParam.KOI_SPRINT) else 1f
        koiSwimPhase += dt * beat * 2f * PI.toFloat()
        // The body follows its nose like a rope, drifting back to the middle of the channel.
        spineX[0] = noseX
        spineY[0] = noseY
        for (i in 1 until KOI_POINTS) {
            spineX[i] += (axisX - spineX[i]) * (1f - kotlin.math.exp(-KOI_CENTERING * dt))
            val dx = spineX[i] - spineX[i - 1]
            val dy = spineY[i] - spineY[i - 1]
            val d = hypot(dx, dy).coerceAtLeast(0.001f)
            spineX[i] = spineX[i - 1] + dx / d * segment
            spineY[i] = spineY[i - 1] + dy / d * segment
        }
        // Everything fades out as one once the koi has had its glide.
        val remaining = if (released) KeptBand.remaining(releaseAge, t.bandFinish) else 1f
        if (visibility * remaining <= 0.01f) return
        val a = 255f * visibility * remaining

        // The water.
        buildBand(edgeX, w, start, head, channelPath)
        fillPaint.shader = LinearGradient(
            edgeX, 0f, edgeX + inward * w, 0f,
            intArrayOf(Color.argb((a * 0.8f).roundToInt(), 6, 44, 58), Color.argb((a * 0.66f).roundToInt(), 14, 86, 104), Color.argb((a * 0.72f).roundToInt(), 70, 160, 176)),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawPath(channelPath, fillPaint)
        fillPaint.shader = null
        // Light rippling on the bottom, three lazy streaks.
        val lo = min(start, head)
        val hi = max(start, head)
        canvas.save()
        canvas.clipPath(channelPath)
        strokePaint.shader = null
        strokePaint.color = Color.rgb(170, 240, 245)
        strokePaint.strokeWidth = density * 1.2f
        for (k in 0 until 3) {
            path.reset()
            val base = edgeX + inward * w * (0.25f + 0.25f * k)
            var y = lo
            var first = true
            while (y <= hi) {
                val x = base + inward * w * 0.08f * sin(y / (density * 24f) + time * (1.1f + 0.3f * k) + k * 2f)
                if (first) path.moveTo(x, y) else path.lineTo(x, y)
                first = false
                y += density * 6f
            }
            strokePaint.alpha = (a * 0.14f).roundToInt()
            canvas.drawPath(path, strokePaint)
        }
        canvas.restore()

        // As it fades it sinks a little deeper, its shadow drifting out from under it.
        val sinkAmount = t.tuning.fraction(LookParam.KOI_SINK)
        val sink = if (released && sinkAmount > 0f) KeptBand.fadeProgress(releaseAge, t.bandFinish) * sinkAmount else 0f
        val fishAlpha = a
        val shrink = 1f - 0.15f * sink
        canvas.save()
        canvas.scale(shrink, shrink, spineX[KOI_POINTS / 3], spineY[KOI_POINTS / 3])
        layOutBody(w, t.tuning.fraction(LookParam.KOI_SWIM))
        // Its shadow on the bottom of the channel, a little down and toward the edge.
        buildBodyOutline(w)
        canvas.save()
        canvas.translate(-inward * density * 2f + inward * density * 5f * sink, density * 4f + density * 6f * sink)
        fillPaint.color = Color.BLACK
        fillPaint.alpha = (fishAlpha * 0.3f).roundToInt().coerceIn(0, 255)
        canvas.drawPath(bodyPath, fillPaint)
        canvas.restore()
        drawTail(canvas, w, fishAlpha)
        drawPectorals(canvas, w, fishAlpha)
        // The body: pearly white, deeper at its sides.
        fillPaint.shader = LinearGradient(
            axisX - w * 0.32f, 0f, axisX + w * 0.32f, 0f,
            intArrayOf(Color.rgb(226, 214, 200), Color.rgb(255, 252, 246), Color.rgb(226, 214, 200)),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = fishAlpha.roundToInt().coerceIn(0, 255)
        canvas.drawPath(bodyPath, fillPaint)
        fillPaint.shader = null
        // Kohaku patches: a red cap on its head and two saddles down its back.
        canvas.save()
        canvas.clipPath(bodyPath)
        fillPaint.color = KOI_RED
        fillPaint.alpha = fishAlpha.roundToInt().coerceIn(0, 255)
        patch(canvas, w, 1.4f, 0f, 1.05f, 1.3f)
        patch(canvas, w, 5.2f, 0.35f, 1.25f, 2.1f)
        patch(canvas, w, 9.4f, -0.3f, 1.1f, 1.6f)
        canvas.restore()
        // Its spine ridge and eyes.
        path.reset()
        for (i in 3..10) {
            if (i == 3) path.moveTo(bodyX[i], bodyY[i]) else path.lineTo(bodyX[i], bodyY[i])
        }
        strokePaint.color = Color.rgb(200, 90, 60)
        strokePaint.strokeWidth = density * 1f
        strokePaint.alpha = (fishAlpha * 0.35f).roundToInt()
        canvas.drawPath(path, strokePaint)
        val hw = halfWidth(0.9f, w)
        for (side in intArrayOf(-1, 1)) {
            val ex = bodyX[1] + normalX[1] * side * hw * 0.62f
            val ey = bodyY[1] + normalY[1] * side * hw * 0.62f
            fillPaint.color = Color.rgb(24, 18, 16)
            fillPaint.alpha = fishAlpha.roundToInt().coerceIn(0, 255)
            canvas.drawCircle(ex, ey, density * 1.3f, fillPaint)
        }
        // Wet highlights along its back, glinting as it swims.
        for (i in 2..10 step 2) {
            val glint = (0.5f + 0.5f * sin(koiSwimPhase * 0.5f + i)).pow(3f)
            fillPaint.color = Color.WHITE
            fillPaint.alpha = (fishAlpha * 0.7f * glint).roundToInt().coerceIn(0, 255)
            canvas.drawCircle(bodyX[i] - normalX[i] * halfWidth(i.toFloat(), w) * 0.25f, bodyY[i], density * 1.1f, fillPaint)
        }
        canvas.restore()

        // The glass-like surface of the water: a crisp rim.
        strokePaint.color = Color.rgb(200, 250, 255)
        strokePaint.strokeWidth = density * 1.1f
        strokePaint.alpha = (a * 0.45f).roundToInt()
        canvas.drawPath(channelPath, strokePaint)
        drawArrow(canvas, t, axisX, head + dir * w * 0.1f, dir, visibility * remaining, now)
    }

    /** Places the body along the spine, with the swimming wave running down it, [swim] times the usual sway. */
    private fun layOutBody(w: Float, swim: Float) {
        for (i in 0 until KOI_POINTS) {
            val prev = (i - 1).coerceAtLeast(0)
            val next = (i + 1).coerceAtMost(KOI_POINTS - 1)
            var tx = spineX[prev] - spineX[next]
            var ty = spineY[prev] - spineY[next]
            val d = hypot(tx, ty).coerceAtLeast(0.001f)
            tx /= d
            ty /= d
            normalX[i] = -ty
            normalY[i] = tx
            val along = i / (KOI_POINTS - 1f)
            val sway = w * KOI_SWAY * swim * sin(i * 0.55f - koiSwimPhase) * (0.12f + 0.88f * along.pow(1.5f))
            bodyX[i] = spineX[i] + normalX[i] * sway
            bodyY[i] = spineY[i] + normalY[i] * sway
        }
    }

    /** Half the body's width at spine point [i]: a round head, full shoulders, a slim tail. */
    private fun halfWidth(i: Float, w: Float): Float {
        val x = (i / (KOI_POINTS - 1)).coerceIn(0f, 1f)
        val shape = if (x < 0.12f) {
            0.55f + 0.45f * sin(x / 0.12f * PI.toFloat() / 2f)
        } else {
            0.08f + 0.92f * (1f - (x - 0.12f) / 0.88f).pow(0.85f)
        }
        return w * KOI_WIDTH * shape
    }

    private fun buildBodyOutline(w: Float) {
        bodyPath.reset()
        val hw0 = halfWidth(0f, w)
        // Round nose: around the front from one side to the other. Forward is away from the body.
        var fx = bodyX[0] - bodyX[1]
        var fy = bodyY[0] - bodyY[1]
        val fd = hypot(fx, fy).coerceAtLeast(0.001f)
        fx /= fd
        fy /= fd
        bodyPath.moveTo(bodyX[0] - normalX[0] * hw0, bodyY[0] - normalY[0] * hw0)
        bodyPath.cubicTo(
            bodyX[0] - normalX[0] * hw0 + fx * hw0 * 1.1f, bodyY[0] - normalY[0] * hw0 + fy * hw0 * 1.1f,
            bodyX[0] + normalX[0] * hw0 + fx * hw0 * 1.1f, bodyY[0] + normalY[0] * hw0 + fy * hw0 * 1.1f,
            bodyX[0] + normalX[0] * hw0, bodyY[0] + normalY[0] * hw0,
        )
        for (i in 1 until KOI_POINTS) {
            val hw = halfWidth(i.toFloat(), w)
            bodyPath.lineTo(bodyX[i] + normalX[i] * hw, bodyY[i] + normalY[i] * hw)
        }
        for (i in KOI_POINTS - 1 downTo 1) {
            val hw = halfWidth(i.toFloat(), w)
            bodyPath.lineTo(bodyX[i] - normalX[i] * hw, bodyY[i] - normalY[i] * hw)
        }
        bodyPath.close()
    }

    /**
     * A patch of colour at spine point [at], shifted [side] of a half-width across the body,
     * [width] half-widths wide and [length] half-widths long along it.
     */
    private fun patch(canvas: Canvas, w: Float, at: Float, side: Float, width: Float, length: Float) {
        val i = at.toInt().coerceIn(0, KOI_POINTS - 2)
        val f = at - i
        val x = bodyX[i] + (bodyX[i + 1] - bodyX[i]) * f
        val y = bodyY[i] + (bodyY[i + 1] - bodyY[i]) * f
        val hw = halfWidth(at, w)
        val nx = normalX[i]
        val ny = normalY[i]
        canvas.save()
        canvas.translate(x + nx * side * hw, y + ny * side * hw)
        canvas.rotate(Math.toDegrees(kotlin.math.atan2(-nx, ny).toDouble()).toFloat())
        rect.set(-hw * width, -hw * length, hw * width, hw * length)
        canvas.drawOval(rect, fillPaint)
        canvas.restore()
    }

    /**
     * The tail: two broad, see-through lobes with a notch between them, streaming back from the
     * body and swinging with the swimming wave, fin rays running through them.
     */
    private fun drawTail(canvas: Canvas, w: Float, alpha: Float) {
        val last = KOI_POINTS - 1
        var bx = bodyX[last] - bodyX[last - 2]
        var by = bodyY[last] - bodyY[last - 2]
        val d = hypot(bx, by).coerceAtLeast(0.001f)
        bx /= d
        by /= d
        // The tail swings a beat behind the body.
        val swing = sin(koiSwimPhase - 1.4f - last * 0.55f) * 0.38f
        val cs = cos(swing)
        val sn = sin(swing)
        val dx = bx * cs - by * sn
        val dy = bx * sn + by * cs
        val px = -dy
        val py = dx
        val length = w * KOI_TAIL
        val rootX = bodyX[last]
        val rootY = bodyY[last]
        val root = w * 0.035f
        fun tipX(side: Int) = rootX + dx * length * 0.95f + px * side * length * 0.52f
        fun tipY(side: Int) = rootY + dy * length * 0.95f + py * side * length * 0.52f
        val notchX = rootX + dx * length * 0.52f
        val notchY = rootY + dy * length * 0.52f
        finPath.reset()
        finPath.moveTo(rootX - px * root, rootY - py * root)
        finPath.quadTo(rootX + dx * length * 0.3f - px * length * 0.5f, rootY + dy * length * 0.3f - py * length * 0.5f, tipX(-1), tipY(-1))
        finPath.quadTo(rootX + dx * length * 0.78f - px * length * 0.16f, rootY + dy * length * 0.78f - py * length * 0.16f, notchX, notchY)
        finPath.quadTo(rootX + dx * length * 0.78f + px * length * 0.16f, rootY + dy * length * 0.78f + py * length * 0.16f, tipX(1), tipY(1))
        finPath.quadTo(rootX + dx * length * 0.3f + px * length * 0.5f, rootY + dy * length * 0.3f + py * length * 0.5f, rootX + px * root, rootY + py * root)
        finPath.close()
        fillPaint.shader = LinearGradient(
            rootX, rootY, rootX + dx * length, rootY + dy * length,
            Color.argb((alpha * 0.8f).roundToInt().coerceIn(0, 255), 255, 250, 244),
            Color.argb((alpha * 0.35f).roundToInt().coerceIn(0, 255), 255, 250, 244),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawPath(finPath, fillPaint)
        fillPaint.shader = null
        // Fin rays fanning from the root to the trailing edge.
        strokePaint.shader = null
        strokePaint.color = Color.rgb(236, 226, 214)
        strokePaint.strokeWidth = density * 0.7f
        strokePaint.alpha = (alpha * 0.55f).roundToInt().coerceIn(0, 255)
        for (k in -3..3) {
            val f = k / 3f
            val ex = rootX + dx * length * (0.95f - 0.4f * (1f - abs(f))) + px * f * length * 0.5f
            val ey = rootY + dy * length * (0.95f - 0.4f * (1f - abs(f))) + py * f * length * 0.5f
            canvas.drawLine(rootX, rootY, ex, ey, strokePaint)
        }
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = density * 0.8f
        strokePaint.alpha = (alpha * 0.45f).roundToInt().coerceIn(0, 255)
        canvas.drawPath(finPath, strokePaint)
    }

    private fun drawPectorals(canvas: Canvas, w: Float, alpha: Float) {
        val i = 3
        val hw = halfWidth(i.toFloat(), w)
        val tx = -normalY[i]
        val ty = normalX[i]
        val scull = sin(koiSwimPhase * 0.7f) * 0.35f
        for (side in intArrayOf(-1, 1)) {
            val rootX = bodyX[i] + normalX[i] * side * hw * 0.8f
            val rootY = bodyY[i] + normalY[i] * side * hw * 0.8f
            // Out to the side and back, sculling.
            val angle = side * (0.9f + scull)
            val ox = normalX[i] * side
            val oy = normalY[i] * side
            val dx = ox * cos(angle * 0.5f) - tx * sin(abs(angle) * 0.9f)
            val dy = oy * cos(angle * 0.5f) - ty * sin(abs(angle) * 0.9f)
            val length = w * 0.36f
            finPath.reset()
            finPath.moveTo(rootX + tx * hw * 0.3f, rootY + ty * hw * 0.3f)
            finPath.quadTo(rootX + dx * length * 1.1f + tx * length * 0.3f, rootY + dy * length * 1.1f + ty * length * 0.3f, rootX + dx * length, rootY + dy * length)
            finPath.quadTo(rootX + dx * length * 0.5f - tx * length * 0.3f, rootY + dy * length * 0.5f - ty * length * 0.3f, rootX - tx * hw * 0.3f, rootY - ty * hw * 0.3f)
            finPath.close()
            fillPaint.color = Color.rgb(255, 246, 236)
            fillPaint.alpha = (alpha * 0.5f).roundToInt().coerceIn(0, 255)
            canvas.drawPath(finPath, fillPaint)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Shared pieces

    /** A point of light: a faint halo, a coloured ring and a white core. */
    private fun dot(canvas: Canvas, x: Float, y: Float, r: Float, color: Int, a: Float) {
        fillPaint.shader = null
        fillPaint.color = color
        fillPaint.alpha = (a * 0.14f).roundToInt().coerceIn(0, 255)
        canvas.drawCircle(x, y, r * 2.6f, fillPaint)
        fillPaint.alpha = (a * 0.4f).roundToInt().coerceIn(0, 255)
        canvas.drawCircle(x, y, r * 1.5f, fillPaint)
        fillPaint.color = lift(color, 0.75f)
        fillPaint.alpha = a.roundToInt().coerceIn(0, 255)
        canvas.drawCircle(x, y, r * 0.7f, fillPaint)
    }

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

    private fun hash(x: Float): Float {
        val s = sin(x * 127.1f) * 43758.547f
        return s - floor(s)
    }

    private fun fract(x: Float): Float = x - floor(x)

    private fun easeOut(x: Float): Float = 1f - (1f - x.coerceIn(0f, 1f)).pow(3)

    private fun easeIn(x: Float): Float = x.coerceIn(0f, 1f).let { it * it }

    private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private companion object {
        const val WIDTH_SCALE = 1.15f
        /** How far past the thumb the head runs, in band widths. */
        const val LEAD = 0.6f

        val COMB_TINT = Color.rgb(150, 215, 255)
        const val COMB_HUES = 12
        const val COMB_LEVELS = 3
        val COMB_LEVEL_ALPHA = floatArrayOf(0.28f, 0.7f, 1f)
        const val COMB_MAX_PLATES = 360
        const val COMB_PITCH_DP = 4.4f
        const val COMB_ROWS = 3
        val COMB_ROW_ACROSS = floatArrayOf(0.3f, 0.58f, 0.84f)
        const val COMB_WAVE_DP = 44f
        /** Waves per second along the rows, before the swipe's speed adds to it. */
        const val COMB_WAVE_SPEED = 1.3f
        const val COMB_SWEEP_MILLIS = 360f

        val PLASMA_GLOW = Color.rgb(150, 70, 255)
        val PLASMA_MID = Color.rgb(255, 90, 220)
        val PLASMA_CORE = Color.rgb(255, 230, 250)
        const val PLASMA_FILAMENTS = 5
        const val PLASMA_SAMPLES = 26
        /** How often the fine crackle changes shape. */
        const val PLASMA_FLICKER_HZ = 24f
        const val PLASMA_FLARE_MILLIS = 90f

        const val KOI_POINTS = 16
        /** The koi's length, in band widths. */
        const val KOI_LENGTH = 2.4f
        /** Its widest half-width, in band widths. */
        const val KOI_WIDTH = 0.28f
        const val KOI_TAIL = 0.62f
        const val KOI_SWAY = 0.12f
        const val KOI_BEAT_HZ = 1.6f
        const val KOI_CENTERING = 6f
        val KOI_RED = Color.rgb(236, 78, 36)
    }
}
