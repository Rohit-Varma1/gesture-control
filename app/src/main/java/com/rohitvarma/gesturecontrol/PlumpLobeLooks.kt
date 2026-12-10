package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The playful inward/diagonal looks: Gummy, Lava, Bubblegum and Bloom. They ride
 * the same springs as the Classic lobe (through [LobeView.DomeFrame]) but add their own physics on
 * top, and each plays a finale after release (a boing, a pop, a scatter) that keeps
 * running after the lobe itself has gone.
 *
 * Gummy and Lava are drawn as metaballs: soft radial fields drawn into a layer whose colour filter
 * turns everything above a threshold solid, so nearby blobs melt into one another with gooey necks.
 */
internal class PlumpLooks(private val density: Float) {
    private enum class Finale { GUMMY, LAVA, BUBBLE, BLOOM }

    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    private var viewHeight = 0f
    private val path = Path()
    private val extraPath = Path()
    private val rect = RectF()
    private val bounds = RectF()
    private val matrix = Matrix()
    private val measure = PathMeasure()
    private val pos = FloatArray(2)
    private val tan = FloatArray(2)
    private val ring = FloatArray(BUBBLE_SAMPLES * 2)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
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

    // Metaballs: each blob is this unit field, scaled into place through its local matrix.
    private val unitField = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(Color.WHITE, Color.WHITE, Color.argb(0, 255, 255, 255)),
        floatArrayOf(0f, FIELD_CORE, 1f),
        Shader.TileMode.CLAMP,
    )
    private val fieldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = unitField }
    private val layerPaint = Paint()
    private val gooPaint = Paint()
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
    }
    private var gooThreshold = 0.5f
    private var filterColor = 0
    private var filterThreshold = -1f
    private var gooFilter: ColorMatrixColorFilter? = null

    private var finale: Finale? = null
    private var finaleStartedAt = 0L
    private var seed = 0x2545F491

    // What a finale needs from the moment of release.
    private var capEdgeX = 0f
    private var capInward = 1f
    private var capCenterY = 0f
    private var capVx = 1f
    private var capVy = 0f
    private var capFill = Color.WHITE
    private var capArrow = Color.WHITE
    private var capLong = false
    private var capTuning = LookTuning()
    private var capX = 0f
    private var capY = 0f
    private var capRadius = 0f
    private var capRootRx = 0f
    private var capRootRy = 0f
    private var capExtra = 0f

    // Gummy
    private val gumX = FeedbackSpring()
    private val gumY = FeedbackSpring()
    private val gumStretch = FeedbackSpring()
    private val gumSwell = FeedbackSpring(1f)
    private val gumDepth = FeedbackSpring()
    private var gumAxis = 0f
    private var gumFresh = true
    private var gumKicked = false

    // Lava
    private val dropX = FloatArray(LAVA_MAX_DROPS)
    private val dropY = FloatArray(LAVA_MAX_DROPS)
    private val dropVx = FloatArray(LAVA_MAX_DROPS)
    private val dropVy = FloatArray(LAVA_MAX_DROPS)
    private val dropR = FloatArray(LAVA_MAX_DROPS)
    private val dropBorn = LongArray(LAVA_MAX_DROPS)
    private val dropAlive = BooleanArray(LAVA_MAX_DROPS)
    private var lastDropAt = 0L
    private var lavaSteppedAt = 0L
    private var lavaThreshold = 0.5f
    private var lavaGlow = 0.6f

    // Bubblegum
    private val bubbleSwell = FeedbackSpring(1f)
    private var sheenFor = 0
    private val sheenColors = IntArray(7)

    // Bloom
    private val bloomOpen = FeedbackSpring()
    private val bloomOuter = FeedbackSpring()
    private val petalAngle = FloatArray(BLOOM_MAX_PETALS)
    private val petalLength = FloatArray(BLOOM_MAX_PETALS)
    private val petalWidth = FloatArray(BLOOM_MAX_PETALS)
    private val petalTint = FloatArray(BLOOM_MAX_PETALS)
    private val petalAlpha = FloatArray(BLOOM_MAX_PETALS)
    private var petalCount = 0

    /** A fresh swipe: everything starts from the edge again. */
    fun reset() {
        gumFresh = true
        gumStretch.snapTo(0f)
        gumSwell.snapTo(1f)
        dropAlive.fill(false)
        lastDropAt = 0L
        bubbleSwell.snapTo(1f)
        bloomOpen.snapTo(0f)
        bloomOuter.snapTo(0f)
        finale = null
    }

    fun draw(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long, releaseAge: Float, height: Float) {
        viewHeight = height
        // A new swipe takes over from a finale still playing; Lava's drops simply rejoin it.
        if (t.live && finale != null && finale != Finale.LAVA) finale = null
        when (t.look) {
            LobeLook.GUMMY -> drawGummy(canvas, t, f, now)
            LobeLook.LAVA -> drawLava(canvas, t, f, now)
            LobeLook.BUBBLEGUM -> drawBubble(canvas, t, f, now)
            LobeLook.BLOOM -> drawBloom(canvas, t, f, now)
            else -> Unit
        }
    }

    /**
     * The finale's Finish length dial: 1 is normal, 2 twice as long. Its clock and its physics
     * both run that much slower, so bounces, flights and fades keep their shape.
     */
    private fun finaleFinish(kind: Finale): Float = capTuning.fraction(
        when (kind) {
            Finale.GUMMY -> LookParam.GUMMY_FINISH
            Finale.LAVA -> LookParam.LAVA_FINISH
            Finale.BUBBLE -> LookParam.BUBBLE_FINISH
            Finale.BLOOM -> LookParam.BLOOM_FINISH
        },
    ).coerceIn(0.3f, 3f)

    fun finaleActive(now: Long): Boolean {
        val kind = finale ?: return false
        val age = (now - finaleStartedAt) / finaleFinish(kind)
        val alive = when (kind) {
            Finale.GUMMY -> age < GUMMY_FINALE_MILLIS
            Finale.LAVA -> dropAlive.any { it } && age < LAVA_FINALE_MAX_MILLIS
            Finale.BUBBLE -> age < BUBBLE_POP_MILLIS
            Finale.BLOOM -> age < BLOOM_SCATTER_MILLIS
        }
        if (!alive) finale = null
        return alive
    }

    fun drawFinale(canvas: Canvas, now: Long) {
        val kind = finale ?: return
        val finish = finaleFinish(kind)
        val age = (now - finaleStartedAt) / finish
        val realFrameSeconds = frameSeconds
        frameSeconds = realFrameSeconds / finish
        try {
            when (kind) {
                Finale.GUMMY -> drawGummyFinale(canvas, age, now)
                Finale.LAVA -> drawLavaFinale(canvas, age, now)
                Finale.BUBBLE -> drawPop(canvas, age, now)
                Finale.BLOOM -> drawScatter(canvas, age, now)
            }
        } finally {
            frameSeconds = realFrameSeconds
        }
    }

    private fun startFinale(kind: Finale, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        finale = kind
        finaleStartedAt = now
        capEdgeX = f.edgeX
        capInward = f.inwardSign
        capCenterY = f.center
        capVx = f.vx
        capVy = f.vy
        capFill = t.fillColor
        capArrow = t.arrowColor
        capLong = t.isLong
        capTuning = t.tuning
    }

    /** How far the Classic lobe's nose reaches from the edge; every look sizes itself from it. */
    private fun reach(f: LobeView.DomeFrame): Float = f.shapeDepth * 0.36f

    private fun grow(f: LobeView.DomeFrame): Float = (f.shapeDepth / (density * 40f)).coerceIn(0f, 1f)

    // ---------------------------------------------------------------------------------------------
    // Gummy

    /**
     * Gummy: a jelly ball joined to the edge by a stretchy gummy neck. It chases the swipe on
     * wobbly springs, stretches along its motion and jiggles when it stops, swells up when the swipe
     * turns long, and on release boings back into the edge, squashing flat, and spits the arrow out.
     */
    private fun drawGummy(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        val tune = t.tuning
        val k = t.feel.stiffnessScale
        val dt = frameSeconds
        val wobble = tune.fraction(LookParam.GUMMY_WOBBLE)
        val damping = (0.62f - 0.45f * wobble + t.feel.dampingOffset).coerceIn(0.12f, 1f)
        val p = reach(f) * tune.fraction(LookParam.GUMMY_REACH)
        gumSwell.step(if (t.isLong) GUMMY_LONG_SWELL else 1f, 320f * k, 0.3f, dt)
        val radius = (density * 15f + p * 0.5f) * tune.fraction(LookParam.GUMMY_SIZE) *
            (0.35f + 0.65f * grow(f)) * gumSwell.value
        val d = p * 0.9f
        val targetX = f.edgeX + f.vx * d
        val targetY = f.center + f.vy * d
        if (gumFresh) {
            // Born inside the edge, so the first frames spring it out.
            gumX.snapTo(f.edgeX)
            gumY.snapTo(targetY)
            gumFresh = false
        }
        val neck = tune.fraction(LookParam.GUMMY_NECK)
        val rootRx = radius * 0.55f * neck + density * 6f
        val rootRy = radius * (0.8f + 0.5f * neck)
        if (!t.live && f.succeeded) {
            if (f.justReleased) {
                startFinale(Finale.GUMMY, t, f, now)
                capX = gumX.value
                capY = gumY.value
                capRadius = radius
                capRootRx = rootRx
                capRootRy = rootRy
                gumDepth.snapTo(((gumX.value - f.edgeX) * f.vx + (gumY.value - f.center) * f.vy))
                gumKicked = false
            }
            return
        }
        gumX.step(targetX, 520f * k, damping, dt)
        gumY.step(targetY, 520f * k, damping, dt)
        val speed = hypot(gumX.velocity, gumY.velocity)
        if (speed > density * 60f) gumAxis = atan2(gumY.velocity, gumX.velocity)
        val squash = tune.fraction(LookParam.GUMMY_SQUASH)
        gumStretch.step((speed / (density * 1300f)).coerceAtMost(0.5f) * squash, 420f * k, damping, dt)
        drawGummyBody(
            canvas, t.fillColor, tune.fraction(LookParam.GUMMY_GLOSS), tune.fraction(LookParam.GUMMY_SHADOW), f.edgeX, f.inwardSign,
            f.center + f.vy * d * 0.3f, rootRx, rootRy, radius, gumX.value, gumY.value, gumStretch.value, gumAxis, f.alpha,
        )
        drawArrow(
            canvas, t, gumX.value, gumY.value, f.vx, f.vy,
            f.visibility * f.arrowRetract * (radius / (density * 36f)).coerceIn(0.6f, 1.25f),
            (f.alpha * f.arrowRetract).roundToInt(), now,
        )
    }

    private fun drawGummyFinale(canvas: Canvas, age: Float, now: Long) {
        val dt = frameSeconds
        val tune = capTuning
        val bounce = tune.fraction(LookParam.GUMMY_BOUNCE)
        val progress = (age / GUMMY_FINALE_MILLIS).coerceIn(0f, 1f)
        // Snaps back, bounces off the edge like a trampoline, then sinks in.
        val target = if (age < GUMMY_BOUNCE_MILLIS) -capRadius * 0.15f else -capRadius * 1.5f
        val damping = if (bounce < 1f) 1f - 0.68f * bounce else 0.5f - 0.18f * bounce
        gumDepth.step(target, 380f, damping.coerceAtLeast(0.12f), dt)
        // With Release bounce at 0 there is no squash kick: it just sinks.
        if (bounce > 0f && !gumKicked && gumDepth.value < capRadius * 0.35f && gumDepth.velocity < 0f) {
            gumKicked = true
            gumStretch.velocity -= GUMMY_SQUASH_KICK * bounce * tune.fraction(LookParam.GUMMY_SQUASH).coerceAtLeast(0.3f)
        }
        gumStretch.step(0f, 460f, 0.22f, dt)
        // Takes a quick breath before it goes.
        val inhale = 1f + 0.14f * tune.fraction(LookParam.GUMMY_PUFF) * sin(PI.toFloat() * (age / 160f).coerceAtMost(1f))
        val radius = capRadius * inhale * (1f - 0.3f * progress)
        val x = capEdgeX + capVx * gumDepth.value
        val y = capCenterY + capVy * gumDepth.value
        val fade = 1f - smooth((progress - 0.55f) / 0.45f)
        drawGummyBody(
            canvas, capFill, tune.fraction(LookParam.GUMMY_GLOSS), tune.fraction(LookParam.GUMMY_SHADOW), capEdgeX, capInward, capCenterY,
            capRootRx * (1f - 0.4f * progress), capRootRy * (1f - 0.4f * progress), radius, x, y,
            gumStretch.value, atan2(capVy, capVx), (255f * fade).roundToInt(),
        )
        drawFlyingArrow(canvas, age, GUMMY_SPIT_DP * tune.fraction(LookParam.GUMMY_FLIGHT), GUMMY_SPIT_MILLIS)
    }

    private fun drawGummyBody(
        canvas: Canvas,
        fill: Int,
        gloss: Float,
        shadow: Float,
        edgeX: Float,
        inwardSign: Float,
        rootY: Float,
        rootRx: Float,
        rootRy: Float,
        radius: Float,
        x: Float,
        y: Float,
        stretch: Float,
        axis: Float,
        alpha: Int,
    ) {
        if (alpha <= 0 || radius <= 0.5f) return
        val s = stretch.coerceIn(-0.55f, 0.8f)
        val along = radius * (1f + s)
        val across = radius / (1f + s)
        // A soft contact shadow.
        if (shadow > 0f) {
            glowPaint.shader = RadialGradient(
                x + inwardSign * density * 2f, y + density * 4f, radius * 1.25f,
                Color.argb((alpha * 0.28f * shadow).roundToInt().coerceIn(0, 255), 0, 0, 0), Color.argb(0, 0, 0, 0),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(x + inwardSign * density * 2f, y + density * 4f, radius * 1.25f, glowPaint)
            glowPaint.shader = null
        }
        bounds.setEmpty()
        includeBlob(edgeX, rootY, maxOf(rootRx, rootRy))
        includeBlob(x, y, maxOf(along, across))
        val outer = beginGoo(canvas, fill, 0.5f, alpha)
        gooBlob(canvas, edgeX, rootY, rootRx, rootRy)
        gooBlob(canvas, x, y, along, across, Math.toDegrees(axis.toDouble()).toFloat())
        solidifyGoo(canvas)
        // Candy shading: deeper at the rim and toward the edge, a soft glow, a glossy highlight.
        shade(canvas, RadialGradient(
            x, y, radius * 1.3f,
            intArrayOf(Color.TRANSPARENT, withAlpha(lift(fill, -0.42f), 150)),
            floatArrayOf(0.5f, 1f), Shader.TileMode.CLAMP,
        ))
        shade(canvas, LinearGradient(
            edgeX, 0f, edgeX + inwardSign * radius * 1.1f, 0f,
            withAlpha(lift(fill, -0.4f), 120), Color.TRANSPARENT, Shader.TileMode.CLAMP,
        ))
        shade(canvas, RadialGradient(
            x + radius * 0.25f, y + radius * 0.55f, radius * 0.55f,
            withAlpha(lift(fill, 0.5f), (110 * gloss).roundToInt()), Color.TRANSPARENT, Shader.TileMode.CLAMP,
        ))
        if (gloss > 0f) {
            shade(canvas, RadialGradient(
                x - radius * 0.3f, y - radius * 0.38f, radius * 0.62f,
                Color.argb((205 * gloss).roundToInt(), 255, 255, 255), Color.argb(0, 255, 255, 255),
                Shader.TileMode.CLAMP,
            ))
            shadePaint.shader = null
            shadePaint.color = Color.argb((250 * gloss).roundToInt(), 255, 255, 255)
            canvas.drawCircle(x - radius * 0.42f, y - radius * 0.5f, radius * 0.1f, shadePaint)
        }
        canvas.restoreToCount(outer)
    }

    // ---------------------------------------------------------------------------------------------
    // Lava

    /**
     * Lava: a lava-lamp lobe whose surface keeps boiling. Blobs bud off its nose while the thumb is
     * down, float off against gravity, then get slurped back in, melting into the lobe with gooey
     * necks. On release every blob is sucked back into the edge.
     */
    private fun drawLava(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        val tune = t.tuning
        val p = reach(f)
        val noseDistance = p * 0.62f
        val noseX = f.edgeX + f.vx * noseDistance
        val noseY = f.center + f.vy * noseDistance
        val noseR = (density * 8f + p * 0.42f) * (0.4f + 0.6f * grow(f))
        lavaThreshold = 0.64f - 0.3f * tune.fraction(LookParam.LAVA_GOO)
        lavaGlow = tune.fraction(LookParam.LAVA_GLOW)
        capEdgeX = f.edgeX
        capInward = f.inwardSign
        capCenterY = f.center
        capFill = t.fillColor
        capTuning = tune
        val rate = tune.fraction(LookParam.LAVA_DROPS)
        if (t.live && rate > 0f && p > density * 14f && now - lastDropAt > LAVA_SLOWEST_MILLIS - LAVA_RATE_MILLIS * rate) {
            spawnDrop(t, f, noseX, noseY, noseR, p, now)
        }
        if (!t.live && f.justReleased) {
            finale = Finale.LAVA
            finaleStartedAt = now
        }
        if (t.live) stepDrops(noseX, noseY, noseR, live = true, now) else stepDrops(f.edgeX, f.center, density * 12f, live = false, now)
        lavaSteppedAt = now

        val boil = tune.fraction(LookParam.LAVA_BOIL)
        val rootRx = density * 6f + p * 0.5f
        val rootRy = f.rootHalfHeight * 0.5f
        // A warm glow bleeding out around the goo.
        if (lavaGlow > 0f) {
            glowPaint.shader = RadialGradient(
                noseX, noseY, noseR * 2.8f,
                withAlpha(t.fillColor, (f.alpha * 0.35f * lavaGlow).roundToInt()), Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(noseX, noseY, noseR * 2.8f, glowPaint)
            glowPaint.shader = null
        }
        bounds.setEmpty()
        includeBlob(f.edgeX, f.center, maxOf(rootRx, rootRy))
        includeBlob(noseX, noseY, noseR * 1.6f)
        includeDrops()
        val outer = beginGoo(canvas, t.fillColor, lavaThreshold, f.alpha)
        gooBlob(canvas, f.edgeX, f.center, rootRx, rootRy)
        gooBlob(canvas, noseX, noseY, noseR, noseR)
        // Two lumps churn around inside the nose, so its surface never stops moving.
        if (boil > 0f) {
            for (i in 0 until 2) {
                val a = now * 0.0034f * (0.6f + 0.4f * boil) + i * PI.toFloat()
                val wobble = sin(now * 0.0051f + i * 2.1f)
                gooBlob(
                    canvas,
                    noseX + cos(a) * noseR * 0.55f * boil.coerceAtMost(1.4f),
                    noseY + sin(a) * noseR * 0.75f * boil.coerceAtMost(1.4f),
                    noseR * (0.5f + 0.08f * wobble), noseR * (0.5f - 0.08f * wobble),
                )
            }
        }
        drawDropFields(canvas)
        solidifyGoo(canvas)
        shadeLava(canvas, t.fillColor, noseX, noseY, noseR, f.edgeX, f.inwardSign, p)
        canvas.restoreToCount(outer)
        drawArrow(
            canvas, t, noseX, noseY, f.vx, f.vy,
            f.visibility * f.arrowRetract * (noseR / (density * 28f)).coerceIn(0.55f, 1.1f),
            (f.alpha * f.arrowRetract).roundToInt(), now,
        )
    }

    private fun spawnDrop(t: LobeTargets, f: LobeView.DomeFrame, noseX: Float, noseY: Float, noseR: Float, p: Float, now: Long) {
        val slot = dropAlive.indexOfFirst { !it }
        if (slot < 0) return
        lastDropAt = now
        val tune = t.tuning
        val speed = density * 260f * tune.fraction(LookParam.LAVA_DRIFT) * (0.8f + 0.4f * random())
        val spread = (random() - 0.5f) * 0.8f
        dropVx[slot] = (f.vx - f.vy * spread) * speed
        dropVy[slot] = (f.vy + f.vx * spread) * speed
        dropX[slot] = noseX + f.vx * noseR * 0.4f
        dropY[slot] = noseY + f.vy * noseR * 0.4f
        dropR[slot] = (density * 5f + p * 0.2f) * tune.fraction(LookParam.LAVA_DROP_SIZE) * (0.75f + 0.4f * random())
        dropBorn[slot] = now
        dropAlive[slot] = true
    }

    private fun stepDrops(targetX: Float, targetY: Float, targetR: Float, live: Boolean, now: Long) {
        val dt = frameSeconds
        // Slurp on release: below 100% the blobs are reeled in more weakly and instead slow down
        // and melt away where they are; at 0 they only melt.
        val slurp = if (live) 1f else capTuning.fraction(LookParam.LAVA_SLURP)
        val melt = (1f - slurp).coerceIn(0f, 1f)
        val drag = exp(-(2.6f + 8f * melt) * dt)
        val shrink = exp(-6f * melt * dt)
        for (i in 0 until LAVA_MAX_DROPS) {
            if (!dropAlive[i]) continue
            val age = (now - dropBorn[i]).toFloat()
            // Out they float, rising against gravity, until the lobe reels them back in.
            val pullBack = if (live) 30f * smooth((age - 250f) / 400f) else 150f * slurp
            val ax = (targetX - dropX[i]) * pullBack
            val ay = (targetY - dropY[i]) * pullBack - (if (live) density * LAVA_LIFT_DP else 0f)
            dropVx[i] = (dropVx[i] + ax * dt) * drag
            dropVy[i] = (dropVy[i] + ay * dt) * drag
            dropX[i] += dropVx[i] * dt
            dropY[i] += dropVy[i] * dt
            if (melt > 0f) {
                dropR[i] *= shrink
                if (dropR[i] < density * 0.5f) {
                    dropAlive[i] = false
                    continue
                }
            }
            val distance = hypot(targetX - dropX[i], targetY - dropY[i])
            if ((age > 300f && distance < maxOf(targetR * 0.5f, dropR[i] * 0.6f)) || age > LAVA_DROP_MAX_MILLIS) {
                dropAlive[i] = false
            }
        }
    }

    private fun includeDrops() {
        for (i in 0 until LAVA_MAX_DROPS) if (dropAlive[i]) includeBlob(dropX[i], dropY[i], dropR[i])
    }

    private fun drawDropFields(canvas: Canvas) {
        for (i in 0 until LAVA_MAX_DROPS) {
            if (dropAlive[i]) gooBlob(canvas, dropX[i], dropY[i], dropR[i], dropR[i])
        }
    }

    private fun shadeLava(canvas: Canvas, fill: Int, noseX: Float, noseY: Float, noseR: Float, edgeX: Float, inwardSign: Float, p: Float) {
        if (lavaGlow > 0f) {
            shade(canvas, RadialGradient(
                noseX, noseY, noseR * 2.2f,
                intArrayOf(
                    withAlpha(lift(fill, 0.6f), (230 * lavaGlow).roundToInt()),
                    withAlpha(lift(fill, 0.2f), (90 * lavaGlow).roundToInt()),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
            ))
        }
        shade(canvas, LinearGradient(
            edgeX, 0f, edgeX + inwardSign * (p * 0.9f + density * 10f), 0f,
            withAlpha(lift(fill, -0.45f), 130), Color.TRANSPARENT, Shader.TileMode.CLAMP,
        ))
        shadePaint.shader = null
        for (i in 0 until LAVA_MAX_DROPS) {
            if (!dropAlive[i]) continue
            val r = dropR[i]
            shadePaint.color = Color.argb(150, 255, 255, 255)
            canvas.drawCircle(dropX[i] - r * 0.3f, dropY[i] - r * 0.35f, r * 0.22f, shadePaint)
        }
    }

    /** After the lobe has gone, the last blobs still get slurped into the edge. */
    private fun drawLavaFinale(canvas: Canvas, age: Float, now: Long) {
        if (lavaSteppedAt == now) return
        val progress = (age / 500f).coerceIn(0f, 1f)
        val rootR = density * 14f * (1f - progress)
        stepDrops(capEdgeX, capCenterY, maxOf(rootR, density * 6f), live = false, now)
        lavaSteppedAt = now
        if (dropAlive.none { it }) return
        bounds.setEmpty()
        includeBlob(capEdgeX, capCenterY, density * 16f)
        includeDrops()
        val outer = beginGoo(canvas, capFill, lavaThreshold, 255)
        if (rootR > 0.5f) gooBlob(canvas, capEdgeX, capCenterY, rootR, rootR * 2f)
        drawDropFields(canvas)
        solidifyGoo(canvas)
        shadeLava(canvas, capFill, capEdgeX, capCenterY, density * 10f, capEdgeX, capInward, density * 20f)
        canvas.restoreToCount(outer)
    }

    // ---------------------------------------------------------------------------------------------
    // Bubblegum

    /**
     * Bubblegum: a thin, shimmering bubble blown out of the edge on a neck of gum. Its film wobbles
     * and swirls with rainbow colours, it inflates extra when the swipe turns long, and on release it
     * pops: a flash, shreds of film that fly out and snap back to the edge, sparkles, and the arrow.
     */
    private fun drawBubble(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        val tune = t.tuning
        val k = t.feel.stiffnessScale
        val p = reach(f)
        bubbleSwell.step(if (t.isLong) BUBBLE_LONG_SWELL else 1f, 260f * k, 0.3f, frameSeconds)
        val radius = (density * 12f + p * 0.62f * tune.fraction(LookParam.BUBBLE_SIZE)) *
            (0.4f + 0.6f * grow(f)) * bubbleSwell.value
        val d = p * 0.8f + radius * 0.3f
        val cx = f.edgeX + f.vx * d
        val cy = f.center + f.vy * d
        val neck = tune.fraction(LookParam.BUBBLE_NECK)
        if (!t.live && f.succeeded) {
            if (f.justReleased) {
                startFinale(Finale.BUBBLE, t, f, now)
                capX = cx
                capY = cy
                capRadius = radius
                capExtra = neck
                seed = (now and 0x7FFFFFFF).toInt() or 1
            }
            return
        }
        buildBubble(cx, cy, radius, tune.fraction(LookParam.BUBBLE_WOBBLE), now)
        if (neck > 0f) {
            buildNeck(f.edgeX, f.inwardSign, f.center, cx, cy, radius, neck)
            path.op(extraPath, Path.Op.UNION)
        }
        paintBubble(canvas, t.fillColor, cx, cy, radius, tune, f.alpha, now)
        drawArrow(
            canvas, t, cx, cy, f.vx, f.vy,
            f.visibility * f.arrowRetract * (radius / (density * 40f)).coerceIn(0.6f, 1.2f),
            (f.alpha * f.arrowRetract).roundToInt(), now,
        )
    }

    private fun buildBubble(cx: Float, cy: Float, radius: Float, wobble: Float, now: Long) {
        val n = BUBBLE_SAMPLES
        for (i in 0 until n) {
            val a = 2f * PI.toFloat() * i / n
            val r = radius * (1f + wobble * (
                0.032f * sin(3f * a + now * 0.0061f) +
                    0.022f * sin(5f * a - now * 0.0089f) +
                    0.014f * sin(2f * a + now * 0.0043f)
                ))
            ring[i * 2] = cx + cos(a) * r
            ring[i * 2 + 1] = cy + sin(a) * r
        }
        // Smooth through the midpoints so the samples never show as corners.
        path.reset()
        path.moveTo((ring[0] + ring[2]) / 2f, (ring[1] + ring[3]) / 2f)
        for (i in 1..n) {
            val j = i % n
            val next = (i + 1) % n
            path.quadTo(ring[j * 2], ring[j * 2 + 1], (ring[j * 2] + ring[next * 2]) / 2f, (ring[j * 2 + 1] + ring[next * 2 + 1]) / 2f)
        }
        path.close()
    }

    private fun buildNeck(edgeX: Float, inwardSign: Float, center: Float, cx: Float, cy: Float, radius: Float, neck: Float) {
        val half = ((density * 8f + radius * 0.5f) * neck).coerceAtMost(radius * 0.95f)
        val middle = (center + cy) / 2f
        val spread = abs(cy - center) / 2f
        buildLobeInto(
            extraPath, viewHeight, density,
            edgeX = edgeX,
            inwardSign = inwardSign,
            upperRootY = middle - half - spread,
            lowerRootY = middle + half + spread,
            noseY = cy,
            depth = abs(cx - edgeX) / 0.36f,
            leanAmount = 0f,
        )
    }

    private fun paintBubble(canvas: Canvas, fill: Int, cx: Float, cy: Float, radius: Float, tune: LookTuning, alpha: Int, now: Long) {
        val film = tune.fraction(LookParam.BUBBLE_FILM)
        // Clear in the middle, denser toward the rim, as a real film looks.
        fillPaint.shader = RadialGradient(
            cx - radius * 0.15f, cy - radius * 0.2f, radius * 1.1f,
            intArrayOf(
                withAlpha(fill, (alpha * film * 0.35f).roundToInt()),
                withAlpha(fill, (alpha * film * 0.7f).roundToInt()),
                withAlpha(lift(fill, 0.3f), (alpha * (film + 0.35f).coerceAtMost(1f)).roundToInt()),
            ),
            floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
        val sheen = tune.fraction(LookParam.BUBBLE_SHEEN)
        if (sheen > 0f) {
            // Rainbow swirls around the film, slowly turning.
            val sweep = SweepGradient(cx, cy, sheenFor(fill), null)
            matrix.setRotate((now * 0.09f) % 360f, cx, cy)
            sweep.setLocalMatrix(matrix)
            canvas.save()
            canvas.clipPath(path)
            strokePaint.shader = sweep
            strokePaint.strokeWidth = radius * 0.32f
            strokePaint.alpha = (alpha * sheen * 0.55f).roundToInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, radius, strokePaint)
            strokePaint.shader = null
            canvas.restore()
        }
        strokePaint.color = lift(fill, 0.55f)
        strokePaint.strokeWidth = density * 1.4f
        strokePaint.alpha = (alpha * 0.85f).roundToInt()
        canvas.drawPath(path, strokePaint)
        // The window reflection: a curved highlight, a bright dot, and a faint one below.
        rect.set(cx - radius * 0.72f, cy - radius * 0.72f, cx + radius * 0.72f, cy + radius * 0.72f)
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = radius * 0.1f
        strokePaint.alpha = (alpha * 0.8f).roundToInt()
        canvas.drawArc(rect, 198f, 52f, false, strokePaint)
        rect.set(cx - radius * 0.78f, cy - radius * 0.78f, cx + radius * 0.78f, cy + radius * 0.78f)
        strokePaint.strokeWidth = radius * 0.05f
        strokePaint.alpha = (alpha * 0.35f).roundToInt()
        canvas.drawArc(rect, 20f, 35f, false, strokePaint)
        fillPaint.color = Color.WHITE
        fillPaint.alpha = (alpha * 0.9f).roundToInt()
        canvas.drawCircle(cx - radius * 0.1f, cy - radius * 0.71f, radius * 0.06f, fillPaint)
    }

    private fun sheenFor(fill: Int): IntArray {
        if (sheenFor != fill) {
            sheenFor = fill
            val hsv = FloatArray(3)
            Color.colorToHSV(fill, hsv)
            val shifts = floatArrayOf(0f, 55f, 130f, 200f, 270f, 320f, 360f)
            for (i in shifts.indices) {
                sheenColors[i] = Color.HSVToColor(floatArrayOf((hsv[0] + shifts[i]) % 360f, 0.55f, 1f))
            }
        }
        return sheenColors
    }

    private fun drawPop(canvas: Canvas, age: Float, now: Long) {
        val tune = capTuning
        val pop = tune.fraction(LookParam.BUBBLE_POP)
        val progress = (age / BUBBLE_POP_MILLIS).coerceIn(0f, 1f)
        val cx = capX
        val cy = capY
        val radius = capRadius
        val neckX = capEdgeX + capInward * density * 3f
        val neckY = capCenterY
        // The flash and sparkles only play when it pops at all.
        val flash = if (pop > 0f) tune.fraction(LookParam.BUBBLE_FLASH) else 0f
        val sparkles = if (pop > 0f) tune.fraction(LookParam.BUBBLE_SPARKLES) else 0f
        if (pop <= 0f) {
            // No pop: the bubble shrinks back into the edge and fades.
            val q = easeOut(progress)
            val r = radius * (1f - q)
            if (r > 0.5f) {
                val x = cx + (neckX - cx) * q
                val y = cy + (neckY - cy) * q
                buildBubble(x, y, r, tune.fraction(LookParam.BUBBLE_WOBBLE), now)
                paintBubble(canvas, capFill, x, y, r, tune, (255f * (1f - progress)).roundToInt(), now)
            }
        }
        // The flash.
        if (flash > 0f && age < BUBBLE_FLASH_MILLIS) {
            val q = age / BUBBLE_FLASH_MILLIS
            fillPaint.color = lift(capFill, 0.6f)
            fillPaint.alpha = (110f * (1f - q) * flash).roundToInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, radius * (1f + 0.2f * q), fillPaint)
            strokePaint.color = lift(capFill, 0.7f)
            strokePaint.strokeWidth = density * 3f * (1f - q) * flash.coerceAtLeast(1f) + 0.5f
            strokePaint.alpha = (230f * (1f - q) * flash).roundToInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, radius * (1f + (0.25f + 0.3f * pop) * q), strokePaint)
        }
        // Shreds of film fly out, then snap back to the edge like gum to lips.
        val shreds = if (pop > 0f) (5f + 4f * pop).roundToInt().coerceIn(3, 9) else 0
        val out = radius * (1f + 0.85f * pop * easeOut((progress / 0.4f).coerceAtMost(1f)))
        val back = if (progress > 0.4f) easeIn((progress - 0.4f) / 0.6f) else 0f
        strokePaint.color = lift(capFill, 0.25f)
        strokePaint.strokeWidth = density * 3.4f * (1f - 0.55f * progress)
        strokePaint.alpha = (255f * (1f - progress).pow(0.8f)).roundToInt()
        for (i in 0 until shreds) {
            val theta = 2f * PI.toFloat() * i / shreds + (hash(i) - 0.5f) * 0.6f
            val span = 0.6f * (1f - 0.4f * progress)
            val x0 = cx + cos(theta - span / 2f) * out
            val y0 = cy + sin(theta - span / 2f) * out
            val xc = cx + cos(theta) * out * 1.14f
            val yc = cy + sin(theta) * out * 1.14f
            val x1 = cx + cos(theta + span / 2f) * out
            val y1 = cy + sin(theta + span / 2f) * out
            extraPath.reset()
            extraPath.moveTo(x0 + (neckX - x0) * back, y0 + (neckY - y0) * back)
            extraPath.quadTo(xc + (neckX - xc) * back, yc + (neckY - yc) * back, x1 + (neckX - x1) * back, y1 + (neckY - y1) * back)
            canvas.drawPath(extraPath, strokePaint)
        }
        // Sparkles, fewer with a smaller Pop and none at 0.
        val sparkle = density * 5f * (1f - progress) * sparkles
        if (sparkle > 0.3f && sparkles > 0f) {
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = density * 1.4f
            strokePaint.alpha = (255f * (1f - progress) * pop.coerceAtMost(1f) * sparkles.coerceAtMost(1f)).roundToInt()
            for (j in 0 until 6) {
                val a = 2f * PI.toFloat() * j / 6f + 0.4f
                val r = radius * (1.15f + 0.7f * easeOut(progress) * (0.5f + 0.5f * pop))
                val x = cx + cos(a) * r
                val y = cy + sin(a) * r
                canvas.drawLine(x - sparkle, y, x + sparkle, y, strokePaint)
                canvas.drawLine(x, y - sparkle, x, y + sparkle, strokePaint)
            }
        }
        // What's left of the gum shrinks back into the edge.
        if (capExtra > 0f) {
            val left = (1f - progress) * (1f - progress)
            buildLobeInto(
                extraPath, viewHeight, density, capEdgeX, capInward,
                capCenterY - radius * 0.5f * capExtra - density * 6f, capCenterY + radius * 0.5f * capExtra + density * 6f,
                capCenterY, abs(cx - capEdgeX) * 0.7f / 0.36f * left, 0f,
            )
            fillPaint.color = capFill
            fillPaint.alpha = (200f * left).roundToInt()
            canvas.drawPath(extraPath, fillPaint)
        }
        drawFlyingArrow(canvas, age, BUBBLE_ARROW_FLIGHT_DP * tune.fraction(LookParam.BUBBLE_FLIGHT), BUBBLE_ARROW_MILLIS)
    }

    // ---------------------------------------------------------------------------------------------
    // Bloom

    /**
     * Bloom: plump petals unfurl from the edge like a flower opening toward the swipe, the middle
     * ones first. They sway on their own, a second ring blooms behind when the swipe turns long,
     * and on release the petals scatter and flutter away.
     */
    private fun drawBloom(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        val tune = t.tuning
        val k = t.feel.stiffnessScale
        val dt = frameSeconds
        val p = reach(f)
        bloomOpen.step(smooth((p - density * 6f) / (density * 34f)), 300f * k, 0.42f, dt)
        bloomOuter.step(if (t.isLong) 1f else 0f, 260f * k, 0.4f, dt)
        val scatter = tune.fraction(LookParam.BLOOM_SCATTER)
        if (!t.live && f.succeeded && scatter > 0f) {
            if (f.justReleased) {
                layoutPetals(t, f, now)
                startFinale(Finale.BLOOM, t, f, now)
                capX = f.edgeX + f.vx * density * 2f
                capY = f.center + f.vy * p * 0.2f
                capRadius = (density * 18f + p) * tune.fraction(LookParam.BLOOM_SIZE)
            }
            return
        }
        layoutPetals(t, f, now)
        val pivotX = f.edgeX + f.vx * density * 2f
        val pivotY = f.center + f.vy * p * 0.2f
        for (i in 0 until petalCount) {
            drawPetal(canvas, pivotX, pivotY, petalAngle[i], petalLength[i], petalWidth[i], t.fillColor, petalTint[i], (f.alpha * petalAlpha[i]).roundToInt())
        }
        val open = bloomOpen.value.coerceIn(0f, 1.2f)
        val length = (density * 18f + p) * tune.fraction(LookParam.BLOOM_SIZE)
        val discRadius = length * 0.3f * tune.fraction(LookParam.BLOOM_PLUMP).coerceIn(0.6f, 1.4f) * 0.55f * open
        if (discRadius > 0.5f) {
            fillPaint.shader = RadialGradient(
                pivotX, pivotY, discRadius,
                intArrayOf(lift(t.fillColor, 0.85f), lift(t.fillColor, 0.45f), lift(t.fillColor, 0.1f)),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP,
            )
            fillPaint.alpha = f.alpha
            canvas.drawCircle(pivotX, pivotY, discRadius, fillPaint)
            fillPaint.shader = null
        }
        drawArrow(
            canvas, t, pivotX + f.vx * length * 0.55f * open, pivotY + f.vy * length * 0.55f * open, f.vx, f.vy,
            f.visibility * f.arrowRetract, (f.alpha * f.arrowRetract).roundToInt(), now,
        )
    }

    /** Lays out every petal (back ring, main ring, inner ring) in drawing order. */
    private fun layoutPetals(t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        val tune = t.tuning
        val p = reach(f)
        val n = tune[LookParam.BLOOM_PETALS].coerceIn(1, BLOOM_MAX_MAIN)
        val open = bloomOpen.value.coerceIn(0f, 1.2f)
        val length = (density * 18f + p) * tune.fraction(LookParam.BLOOM_SIZE)
        val width = length * 0.3f * tune.fraction(LookParam.BLOOM_PLUMP)
        val spread = tune[LookParam.BLOOM_SPREAD] * open
        val spin = tune.fraction(LookParam.BLOOM_SPIN)
        val base = Math.toDegrees(atan2(f.vy, f.vx).toDouble()).toFloat() + spin * 10f * sin(now * 0.0011f)
        petalCount = 0
        val outer = bloomOuter.value
        if (outer > 0.02f) {
            val m = n + 1
            for (i in 0 until m) {
                val frac = if (m == 1) 0f else i / (m - 1f) - 0.5f
                addPetal(base + spread * 1.15f * frac + spin * 6f * sin(now * 0.0027f + i), length * 1.28f * outer, width * 0.9f, -0.12f, 0.75f * outer.coerceAtMost(1f))
            }
        }
        for (i in 0 until n) {
            val frac = if (n == 1) 0f else i / (n - 1f) - 0.5f
            // The middle petals open first, the outer ones follow.
            val unfurl = (open * 1.35f - abs(frac) * 0.7f).coerceIn(0f, 1.1f)
            addPetal(
                base + spread * frac + spin * 7f * sin(now * 0.0032f + i * 1.7f),
                length * unfurl * (1f - 0.35f * abs(frac)), width * (0.6f + 0.4f * unfurl), 0f, 1f,
            )
        }
        for (i in 0 until n - 1) {
            val frac = (i + 0.5f) / (n - 1f) - 0.5f
            addPetal(base + spread * 0.8f * frac - spin * 5f * sin(now * 0.0029f + i), length * 0.6f * open, width * 0.75f, 0.22f, 1f)
        }
    }

    private fun addPetal(angle: Float, length: Float, width: Float, tint: Float, alpha: Float) {
        if (petalCount >= BLOOM_MAX_PETALS || length < density) return
        petalAngle[petalCount] = angle
        petalLength[petalCount] = length
        petalWidth[petalCount] = width
        petalTint[petalCount] = tint
        petalAlpha[petalCount] = alpha
        petalCount += 1
    }

    private fun drawPetal(canvas: Canvas, x: Float, y: Float, angle: Float, length: Float, width: Float, fill: Int, tint: Float, alpha: Int) {
        if (alpha <= 0 || length < density) return
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angle)
        path.reset()
        path.moveTo(0f, 0f)
        path.cubicTo(length * 0.18f, -width * 0.95f, length * 0.72f, -width * 1.05f, length * 0.97f, -width * 0.28f)
        path.quadTo(length * 1.04f, 0f, length * 0.97f, width * 0.28f)
        path.cubicTo(length * 0.72f, width * 1.05f, length * 0.18f, width * 0.95f, 0f, 0f)
        path.close()
        fillPaint.shader = LinearGradient(
            0f, 0f, length, 0f,
            intArrayOf(lift(fill, -0.3f + tint), lift(fill, tint), lift(fill, 0.4f + tint)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = alpha
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
        strokePaint.color = lift(fill, 0.35f)
        strokePaint.strokeWidth = density * 0.9f
        strokePaint.alpha = (alpha * 0.5f).roundToInt()
        canvas.drawPath(path, strokePaint)
        strokePaint.color = lift(fill, 0.6f)
        strokePaint.strokeWidth = density * 1.1f
        strokePaint.alpha = (alpha * 0.45f).roundToInt()
        canvas.drawLine(length * 0.12f, 0f, length * 0.78f, 0f, strokePaint)
        canvas.restore()
    }

    private fun drawScatter(canvas: Canvas, age: Float, now: Long) {
        val scatter = capTuning.fraction(LookParam.BLOOM_SCATTER)
        val tumble = capTuning.fraction(LookParam.BLOOM_TUMBLE)
        val fall = capTuning.fraction(LookParam.BLOOM_FALL)
        val progress = (age / BLOOM_SCATTER_MILLIS).coerceIn(0f, 1f)
        val eased = easeOut(progress)
        val fade = (1f - progress).pow(1.3f)
        for (i in 0 until petalCount) {
            val rnd = hash(i)
            val a = Math.toRadians(petalAngle[i].toDouble()).toFloat()
            val distance = density * (50f + 60f * rnd) * scatter * eased
            val drift = density * 45f * scatter * eased
            val flutter = sin(progress * PI.toFloat() * 3f + i) * density * 9f * scatter * progress
            val x = capX + cos(a) * distance + capVx * drift - sin(a) * flutter
            val y = capY + sin(a) * distance + capVy * drift + cos(a) * flutter + density * 30f * fall * progress * progress
            canvas.save()
            canvas.translate(x, y)
            canvas.scale(1f - 0.45f * progress, 1f - 0.45f * progress)
            drawPetal(canvas, 0f, 0f, petalAngle[i] + (rnd - 0.5f) * 420f * progress * scatter * tumble, petalLength[i], petalWidth[i], capFill, petalTint[i], (255f * petalAlpha[i] * fade).roundToInt())
            canvas.restore()
        }
        drawFlyingArrow(canvas, age, BLOOM_ARROW_FLIGHT_DP * capTuning.fraction(LookParam.BLOOM_FLIGHT), BLOOM_ARROW_MILLIS, startX = capX + capVx * capRadius * 0.55f, startY = capY + capVy * capRadius * 0.55f)
    }

    // ---------------------------------------------------------------------------------------------
    // Shared pieces

    /**
     * The arrow leaving after release, from where the shape was, along the swipe, fading out. A
     * [flightDp] of 0 (its look's Arrow flight dial at 0) fades it where it is.
     */
    private fun drawFlyingArrow(
        canvas: Canvas,
        age: Float,
        flightDp: Float,
        millis: Float,
        startX: Float = capX,
        startY: Float = capY,
    ) {
        val flight = (age / millis).coerceIn(0f, 1f)
        if (flight >= 1f) return
        val travel = density * flightDp * easeOut(flight)
        arrowPaint.color = capArrow
        arrowPaint.strokeWidth = density * 2.9f
        arrowPaint.alpha = (255f * (1f - flight).pow(1.2f)).roundToInt()
        val length = density * 18f
        val x = startX + capVx * travel
        val y = startY + capVy * travel
        drawArrowStroke(
            canvas = canvas,
            paint = arrowPaint,
            isLong = capLong,
            tipX = x + capVx * length / 2f,
            tipY = y + capVy * length / 2f,
            tailX = x - capVx * length / 2f,
            tailY = y - capVy * length / 2f,
            vx = capVx,
            vy = capVy,
            perpendicularX = -capVy,
            perpendicularY = capVx,
            headLength = density * 6.8f,
            headWidth = density * 5.5f,
            longChevronProgress = 1f,
        )
    }

    private fun drawArrow(
        canvas: Canvas,
        t: LobeTargets,
        cx: Float,
        cy: Float,
        vx: Float,
        vy: Float,
        scale: Float,
        alpha: Int,
        now: Long,
    ) {
        if (scale <= 0.03f || alpha <= 0) return
        val length = density * 18f * scale
        val longProgress = if (t.longStartedAtMillis > 0L) ((now - t.longStartedAtMillis) / 105f).coerceIn(0f, 1f) else 1f
        arrowPaint.color = if (t.failed) FAILED_COLOR else t.arrowColor
        arrowPaint.strokeWidth = density * 2.7f
        arrowPaint.alpha = alpha.coerceIn(0, 255)
        drawArrowStroke(
            canvas = canvas,
            paint = arrowPaint,
            isLong = t.isLong,
            tipX = cx + vx * length / 2f,
            tipY = cy + vy * length / 2f,
            tailX = cx - vx * length / 2f,
            tailY = cy - vy * length / 2f,
            vx = vx,
            vy = vy,
            perpendicularX = -vy,
            perpendicularY = vx,
            headLength = density * 6.8f * scale,
            headWidth = density * 5.5f * scale,
            longChevronProgress = longProgress * longProgress * (3f - 2f * longProgress),
        )
    }

    private fun includeBlob(x: Float, y: Float, radius: Float) {
        val r = radius * 1.7f + density * 2f
        bounds.union(x - r, y - r, x + r, y + r)
    }

    /**
     * Opens the two goo layers: the outer one fades the whole thing by [alpha], the inner one
     * thresholds the blob fields drawn into it into one solid shape of [color].
     */
    private fun beginGoo(canvas: Canvas, color: Int, threshold: Float, alpha: Int): Int {
        gooThreshold = threshold
        layerPaint.alpha = alpha.coerceIn(0, 255)
        val outer = canvas.saveLayer(bounds, layerPaint)
        gooPaint.colorFilter = gooFilterFor(color, threshold)
        canvas.saveLayer(bounds, gooPaint)
        return outer
    }

    /** One blob: an ellipse [rx] by [ry] (as it will look once solid), turned by [degrees]. */
    private fun gooBlob(canvas: Canvas, x: Float, y: Float, rx: Float, ry: Float, degrees: Float = 0f) {
        if (rx <= 0.1f || ry <= 0.1f) return
        // The threshold is crossed partway down the field's falloff; scale so the solid edge lands
        // exactly on the requested size.
        val scale = 1f / (1f - (1f - FIELD_CORE) * gooThreshold)
        val fx = rx * scale
        val fy = ry * scale
        canvas.save()
        canvas.translate(x, y)
        if (degrees != 0f) canvas.rotate(degrees)
        matrix.setScale(fx, fy)
        unitField.setLocalMatrix(matrix)
        rect.set(-fx, -fy, fx, fy)
        canvas.drawOval(rect, fieldPaint)
        canvas.restore()
    }

    /** Ends the field layer; what follows until the outer layer closes only paints onto the goo. */
    private fun solidifyGoo(canvas: Canvas) {
        canvas.restore()
    }

    private fun shade(canvas: Canvas, shader: Shader) {
        shadePaint.shader = shader
        shadePaint.alpha = 255
        canvas.drawRect(bounds, shadePaint)
        shadePaint.shader = null
    }

    private fun gooFilterFor(color: Int, threshold: Float): ColorMatrixColorFilter {
        val cached = gooFilter
        if (cached != null && color == filterColor && threshold == filterThreshold) return cached
        filterColor = color
        filterThreshold = threshold
        val m = GOO_SHARPNESS
        return ColorMatrixColorFilter(
            floatArrayOf(
                0f, 0f, 0f, 0f, Color.red(color).toFloat(),
                0f, 0f, 0f, 0f, Color.green(color).toFloat(),
                0f, 0f, 0f, 0f, Color.blue(color).toFloat(),
                0f, 0f, 0f, m, -m * 255f * threshold,
            ),
        ).also { gooFilter = it }
    }

    private fun random(): Float {
        seed = seed * 1103515245 + 12345
        return ((seed ushr 8) and 0xFFFF) / 65535f
    }

    /** A stable pseudo-random 0..1 for index [i] of the current finale. */
    private fun hash(i: Int): Float {
        var x = (i + 1) * 374761393 + seed
        x = (x xor (x ushr 13)) * 1274126177
        return ((x xor (x ushr 16)) and 0xFFFF) / 65535f
    }

    private fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun easeOut(x: Float): Float = 1f - (1f - x).pow(3)

    private fun easeIn(x: Float): Float = x * x * x

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private companion object {
        const val FAILED_COLOR = 0xFFFF6E78.toInt()
        const val FIELD_CORE = 0.35f
        const val GOO_SHARPNESS = 40f
        const val GUMMY_LONG_SWELL = 1.2f
        const val GUMMY_FINALE_MILLIS = 760f
        const val GUMMY_BOUNCE_MILLIS = 300f
        const val GUMMY_SQUASH_KICK = 7f
        const val GUMMY_SPIT_DP = 95f
        const val GUMMY_SPIT_MILLIS = 380f
        const val LAVA_MAX_DROPS = 12
        const val LAVA_SLOWEST_MILLIS = 560f
        const val LAVA_RATE_MILLIS = 430f
        const val LAVA_LIFT_DP = 140f
        const val LAVA_DROP_MAX_MILLIS = 2200f
        const val LAVA_FINALE_MAX_MILLIS = 1500L
        const val BUBBLE_SAMPLES = 60
        const val BUBBLE_LONG_SWELL = 1.22f
        const val BUBBLE_POP_MILLIS = 560f
        const val BUBBLE_FLASH_MILLIS = 150f
        const val BUBBLE_ARROW_FLIGHT_DP = 110f
        const val BUBBLE_ARROW_MILLIS = 420f
        const val BLOOM_MAX_MAIN = 9
        const val BLOOM_MAX_PETALS = 28
        const val BLOOM_SCATTER_MILLIS = 800f
        const val BLOOM_ARROW_FLIGHT_DP = 100f
        const val BLOOM_ARROW_MILLIS = 420f
    }
}
