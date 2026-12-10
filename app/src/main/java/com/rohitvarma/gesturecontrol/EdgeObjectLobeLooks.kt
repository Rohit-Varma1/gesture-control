package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The looks Rohit picked from the live drafts (2026-10-03), each drawn per pixel on the GPU (AGSL,
 * Android 13 and later):
 *
 * - Water balloon: a heavy rubber balloon half full of water hangs out of the edge on its neck.
 *   It jiggles as you move and the water sloshes inside, with light rippling through it.
 * - Candle: a big soft flame grows out of the edge and leans after your thumb, blue at its root
 *   and gold in the middle, flickering slowly.
 * - Snow globe: a glass globe with snowy hills, pines and a moon inside; moving it stirs the snow,
 *   which settles while you hold.
 * - Portal: a round opening in the edge looks down a tunnel of slow rings toward a far light that
 *   shifts as you move.
 * - Honey: a thick amber drop on a slow, stretchy neck, golden where thin and brown where thick;
 *   the longer you hold, the more it droops into a drip.
 * - Page peel: the screen peels back from the edge like a page, the fold following the thumb,
 *   showing a dark, warmly lit layer beneath; the flap casts a soft shadow.
 * - Moonrise: a big moon rises half out of the edge, its lit side turned to face the swipe, so a
 *   diagonal up lights its upper side; Phase runs from a thin crescent to a full moon.
 * - Card deal: playing cards are dealt out of the edge, spinning, and settle in a fan pointing the
 *   swipe's way; letting go gathers them back in.
 * - Lamplight: the edge opens like a door ajar and warm light spills out toward the swipe, with
 *   the thumb's shadow in it; the screen around dims a little so it reads on light screens too.
 *
 * Each grows out of the edge as one connected shape and ends by going back into it (Finish length
 * slows that); nothing is thrown off. Before Android 13, or if a program fails to compile, a plain
 * painted version is drawn.
 */
internal class EdgeObjectLooks(private val density: Float) {
    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    /** The lobe view's width; set on each draw. */
    var viewWidth = Float.MAX_VALUE

    private var programsTried = false
    private var programs: Any? = null

    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // The body (balloon, globe, flame or portal) rides a spring toward a point past the thumb.
    private val bodyX = FeedbackSpring()
    private val bodyY = FeedbackSpring()
    private var radius = 0f
    private var anchorX = 0f
    private var anchorY = 0f
    private var inward = 1f
    private var fresh = true
    private var time = 0f
    private var lastVx = 0f
    private var lastVy = 0f
    private var accX = 0f
    private var accY = 0f

    // Water balloon: the water's tilt and the rubber's jiggle.
    private val slosh = FeedbackSpring()
    private val jiggle = FeedbackSpring()

    // Candle: how far the flame bends behind a sideways move.
    private var lean = 0f

    // Snow globe: each flake's x, y, z and velocity in the globe's own units (radius 1, y down).
    private val flakes = FloatArray(FLAKES * 6)
    private val flakeUniform = FloatArray(FLAKES * 3)
    private var flakesSeeded = false

    // Portal: how far the rings have travelled.
    private var ringPhase = 0f

    // Moonrise: how far the moon's face has turned with the swipe's motion along the edge.
    private var moonTurn = 0f

    // Card deal: each card's place, turn and how much it shows, dealt and gathered in turn.
    private val cardX = Array(MAX_CARDS) { FeedbackSpring() }
    private val cardY = Array(MAX_CARDS) { FeedbackSpring() }
    private val cardAngle = Array(MAX_CARDS) { FeedbackSpring() }
    private val cardShow = FloatArray(MAX_CARDS)
    private val cardUniform = FloatArray(MAX_CARDS * 4)
    private var cardsSeeded = false

    // Honey: how long the swipe has been held, and how far the drop droops into a drip.
    private var hold = 0f
    private var drip = 0f

    // Lamplight: how far the door is open (px), what it is opening toward, and the thumb's place.
    private val lampOpen = FeedbackSpring()
    private var lampWant = 0f
    private var thumbX = 0f
    private var thumbY = 0f

    private var finaleLook: LobeLook? = null
    private var finaleStartedAt = 0L
    private var capTuning = LookTuning()
    private var capArrow = Color.WHITE
    private var capLong = false
    private var capVx = 1f
    private var capVy = 0f
    private var capRadius = 0f
    private var capOffsetX = 0f
    private var capOffsetY = 0f
    private var capJiggle = 0f
    private var capDrip = 0f

    // While a shape slides back, the share of its neck's fixed part, shrinking with it (NaN otherwise).
    private var slideFill = Float.NaN

    fun reset() {
        finaleLook = null
        fresh = true
    }

    fun draw(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        if (t.live && finaleLook != null) finaleLook = null
        val look = t.look
        if (look !in LOOKS) return
        if (!t.live && f.succeeded) {
            if (f.justReleased) startFinale(t, f, now)
            return
        }
        val tune = t.tuning
        // Bubblegum's proportions: a body about a thumb wide at a normal swipe, centred near the thumb.
        val p = f.shapeDepth * REACH
        val grow = (f.shapeDepth / (density * 40f)).coerceIn(0f, 1f)
        radius = (density * 12f + p * 0.62f * tune.fraction(sizeOf(look))) * (0.4f + 0.6f * grow)
        val along = when (look) {
            LobeLook.PAGE_PEEL -> p * 1.15f + density * 16f
            LobeLook.CARD_DEAL -> p * 0.8f + density * 10f
            else -> p * 0.8f + radius * 0.3f
        }
        thumbX = f.edgeX + f.vx * p * 0.8f
        thumbY = f.center + f.vy * p * 0.8f
        anchorX = f.edgeX
        anchorY = f.center
        inward = f.inwardSign
        if (fresh) {
            bodyX.snapTo(f.edgeX)
            bodyY.snapTo(f.center)
            slosh.snapTo(0f)
            jiggle.snapTo(0f)
            lean = 0f
            hold = 0f
            drip = 0f
            lampOpen.snapTo(0f)
            cardsSeeded = false
            lastVx = 0f
            lastVy = 0f
            accX = 0f
            accY = 0f
            fresh = false
        }
        val sag = density * grow * when (look) {
            LobeLook.WATER_BALLOON -> 14f
            LobeLook.SNOW_GLOBE -> 5f
            LobeLook.HONEY -> 18f
            else -> 0f
        }
        hold += frameSeconds
        lampWant = min(radius * 0.95f, p * 0.32f) * tune.fraction(LookParam.LAMP_OPENING)
        val k = t.feel.stiffnessScale
        bodyX.step(f.edgeX + f.vx * along, stiffnessOf(look) * k, dampingOf(look), frameSeconds)
        bodyY.step(f.center + f.vy * along + sag, stiffnessOf(look) * k, dampingOf(look), frameSeconds)
        stepMotion(look, tune, frameSeconds)
        if (look == LobeLook.CARD_DEAL) stepCards(tune, frameSeconds, dealing = true, since = hold)
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        paint(canvas, look, tune, bodyX.value, bodyY.value, radius, alpha)
        val (ax, ay) = arrowPoint(look, bodyX.value, bodyY.value, radius)
        drawArrow(
            canvas, t.arrowColor, ax, ay, f.vx, f.vy, f.visibility * f.arrowRetract,
            (255f * alpha * f.arrowRetract).roundToInt(), t.isLong, t.longStartedAtMillis, now,
        )
    }

    fun finaleActive(now: Long): Boolean {
        val look = finaleLook ?: return false
        val alive = now - finaleStartedAt < FINALE_MILLIS * finishOf(capTuning, look)
        if (!alive) finaleLook = null
        return alive
    }

    /** Released: the body goes back into the edge (the portal closes) and fades as it arrives. */
    fun drawFinale(canvas: Canvas, now: Long) {
        val look = finaleLook ?: return
        val tune = capTuning
        val finish = finishOf(tune, look)
        val elapsed = (now - finaleStartedAt).toFloat()
        val p = (elapsed / finish / FINALE_MILLIS).coerceIn(0f, 1f)
        val dt = frameSeconds / finish
        hold = 0f
        lampWant = 0f
        if (look in SLIDE_BACK) {
            drawSlideBack(canvas, look, tune, p, dt, elapsed / finish, now)
            return
        }
        bodyX.step(anchorX + inward * capRadius * 0.15f, stiffnessOf(look), dampingOf(look), dt)
        bodyY.step(anchorY, stiffnessOf(look), dampingOf(look), dt)
        stepMotion(look, tune, dt)
        if (look == LobeLook.CARD_DEAL) stepCards(tune, dt, dealing = false, since = elapsed / finish / 1000f)
        val shrink = when (look) {
            LobeLook.CARD_DEAL -> 1f
            LobeLook.PORTAL -> 1f - smooth(p / 0.85f)
            LobeLook.CANDLE -> 1f - smooth(p / 0.8f)
            else -> 1f - 0.9f * smooth((p - 0.25f) / 0.75f)
        }
        radius = capRadius * shrink
        val fade = 1f - smooth((p - 0.65f) / 0.35f)
        paint(canvas, look, tune, bodyX.value, bodyY.value, radius, fade)
        val arrowFade = (1f - elapsed / finish / 160f).coerceIn(0f, 1f)
        if (arrowFade > 0f) {
            val (ax, ay) = arrowPoint(look, bodyX.value, bodyY.value, radius)
            drawArrow(canvas, capArrow, ax, ay, capVx, capVy, arrowFade, (255f * arrowFade).roundToInt(), capLong, 0L, now)
        }
    }

    /**
     * Released, for a body on a neck: the shape is frozen as it was let go (ball, neck, foot and
     * angle, no bounce) and slides straight back out through the edge along the line it came out
     * on, easing in and out, until all of it is past the edge. It shrinks a little as it goes, the
     * whole shape together (to [SLIDE_END_SCALE]), so it keeps its outline. Only what is inside keeps
     * moving (the water still sloshes). Rohit found the old ending, the ball springing to the edge
     * and shrinking there on its own to a small circle, wrong to look at even if it was physical;
     * with no shrinking at all it looked stiff.
     */
    private fun drawSlideBack(canvas: Canvas, look: LobeLook, tune: LookTuning, p: Float, dt: Float, age: Float, now: Long) {
        jiggle.snapTo(capJiggle)
        stepMotion(look, tune, dt)
        drip = capDrip
        val length = hypot(capOffsetX, capOffsetY)
        val ux = if (length > 1f) capOffsetX / length else inward
        val uy = if (length > 1f) capOffsetY / length else 0f
        // Far enough along that line for the ball's far side to pass the edge.
        val inwardPart = (ux * inward).coerceAtLeast(0.35f)
        val travel = (length * (ux * inward).coerceAtLeast(0f) + capRadius * 1.6f + density * 8f) / inwardPart
        val eased = smooth(p)
        val back = travel * eased
        val scale = 1f - (1f - SLIDE_END_SCALE) * eased
        val homeX = anchorX
        val homeY = anchorY
        anchorX = homeX - ux * back
        anchorY = homeY - uy * back
        radius = capRadius * scale
        val cx = anchorX + capOffsetX * scale
        val cy = anchorY + capOffsetY * scale
        slideFill = (capRadius / (density * 30f)).coerceIn(0f, 1f) * scale
        paint(canvas, look, tune, cx, cy, radius, 1f - smooth((p - 0.9f) / 0.1f))
        slideFill = Float.NaN
        val arrowFade = (1f - age / 160f).coerceIn(0f, 1f)
        if (arrowFade > 0f) {
            val (ax, ay) = arrowPoint(look, cx, cy, radius)
            drawArrow(canvas, capArrow, ax, ay, capVx, capVy, arrowFade, (255f * arrowFade).roundToInt(), capLong, 0L, now)
        }
        anchorX = homeX
        anchorY = homeY
    }

    private fun startFinale(t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        finaleLook = t.look
        finaleStartedAt = now
        capTuning = t.tuning
        capArrow = t.arrowColor
        capLong = t.isLong
        capVx = f.vx
        capVy = f.vy
        capRadius = radius
        capOffsetX = bodyX.value - anchorX
        capOffsetY = bodyY.value - anchorY
        capJiggle = jiggle.value
        capDrip = drip
    }

    /** Sloshing water, a leaning flame, swirling snow and travelling rings, each from the body's motion. */
    private fun stepMotion(look: LobeLook, tune: LookTuning, dt: Float) {
        if (dt <= 0f) return
        time += dt
        val ax = (bodyX.velocity - lastVx) / dt
        val ay = (bodyY.velocity - lastVy) / dt
        lastVx = bodyX.velocity
        lastVy = bodyY.velocity
        accX += (ax - accX) * 0.35f
        accY += (ay - accY) * 0.35f
        when (look) {
            LobeLook.WATER_BALLOON -> {
                val tilt = atan2(-accX, density * 2600f).coerceIn(-0.7f, 0.7f) * tune.fraction(LookParam.BALLOON_SLOSH)
                slosh.step(tilt, 114f, 0.12f, dt)
                val squash = (-accY / (density * 14000f)).coerceIn(-0.12f, 0.12f) * tune.fraction(LookParam.BALLOON_JIGGLE)
                jiggle.step(squash, 510f, 0.16f, dt)
                jiggle.value = jiggle.value.coerceIn(-0.16f, 0.16f)
            }
            LobeLook.CANDLE -> {
                val dx = bodyX.value - anchorX
                val dy = bodyY.value - anchorY
                val length = hypot(dx, dy)
                val side = if (length > 1f) (bodyX.velocity * -dy + bodyY.velocity * dx) / length else 0f
                val want = (-side / (density * 700f)).coerceIn(-1f, 1f) * tune.fraction(LookParam.CANDLE_LEAN)
                lean += (want - lean) * (1f - exp(-6f * dt))
            }
            LobeLook.SNOW_GLOBE -> stepFlakes(tune, dt)
            LobeLook.PORTAL -> ringPhase = (ringPhase + dt * 1.4f * tune.fraction(LookParam.PORTAL_SPEED)) % 6283.1853f
            LobeLook.MOONRISE -> moonTurn = (moonTurn + bodyY.velocity * dt / max(radius, density * 30f) * 0.25f) % 100f
            LobeLook.HONEY -> {
                val want = (max(0f, hold - 0.2f) * 0.28f).coerceAtMost(0.55f) * tune.fraction(LookParam.HONEY_DRIP)
                drip += (want - drip) * (1f - exp(-(if (want > drip) 3f else 4f) * dt))
            }
            LobeLook.LAMPLIGHT -> {
                lampOpen.step(lampWant, 158f, 0.55f, dt)
                lampOpen.value = lampOpen.value.coerceAtLeast(0f)
            }
            else -> Unit
        }
    }

    /**
     * Card deal: while dealing, each card in turn flies from the edge to its place in a fan aimed
     * along the swipe, turning as it goes (Spin); on release they gather back to the edge in turn,
     * last dealt first. [since] is how long the deal or the gathering has been going, in seconds.
     */
    private fun stepCards(tune: LookTuning, dt: Float, dealing: Boolean, since: Float) {
        val count = cardCount(tune)
        val dx = bodyX.value - anchorX
        val dy = bodyY.value - anchorY
        val length = hypot(dx, dy)
        val base = if (length > 1f) atan2(dy, dx) else if (inward > 0f) 0f else PI_F
        if (!cardsSeeded) {
            for (i in 0 until MAX_CARDS) {
                cardX[i].snapTo(anchorX - inward * density * 10f)
                cardY[i].snapTo(anchorY)
                cardAngle[i].snapTo(base + 2.5f * tune.fraction(LookParam.CARDS_SPIN))
                cardShow[i] = 0f
            }
            cardsSeeded = true
        }
        val open = (length / (density * 140f)).coerceIn(0f, 1f)
        val spread = 0.32f * tune.fraction(LookParam.CARDS_SPREAD) * open
        for (i in 0 until count) {
            val out = if (dealing) since > i * DEAL_STAGGER else since < (count - 1 - i) * DEAL_STAGGER
            val angle = base + (i - (count - 1) / 2f) * spread
            val reach = if (out) length * 0.78f else 0f
            val targetX = anchorX + cos(angle) * reach
            val targetY = anchorY + sin(angle) * reach
            cardX[i].step(targetX, 400f, 0.7f, dt)
            cardY[i].step(targetY, 400f, 0.7f, dt)
            cardAngle[i].step(if (out) angle else base, 265f, 0.6f, dt)
            val want = if (out || dealing) 1f else 0f
            cardShow[i] += (want - cardShow[i]) * (1f - exp(-10f * dt))
        }
        for (i in count until MAX_CARDS) cardShow[i] = 0f
    }

    private fun cardCount(tune: LookTuning): Int = tune[LookParam.CARDS_COUNT].coerceIn(1, MAX_CARDS)

    /**
     * Snow in water: each flake lags behind the globe's acceleration (Swirl), drifts and sinks
     * slowly through the water, bounces off the glass and comes to rest on the hills.
     */
    private fun stepFlakes(tune: LookTuning, dt: Float) {
        if (!flakesSeeded) {
            for (i in 0 until FLAKES) {
                val o = i * 6
                flakes[o] = (hash(i * 3 + 1) * 2f - 1f) * 0.7f
                flakes[o + 1] = 0.3f + hash(i * 3 + 2) * 0.3f
                flakes[o + 2] = hash(i * 3 + 3) * 2f - 1f
            }
            flakesSeeded = true
        }
        val r = max(radius, density * 25f)
        val swirl = tune.fraction(LookParam.GLOBE_SWIRL)
        val kickX = -accX / r * 0.22f * swirl
        val kickY = -accY / r * 0.22f * swirl
        val drag = exp(-2.6f * dt)
        for (i in 0 until FLAKES) {
            val o = i * 6
            var vx = flakes[o + 3] + (kickX + sin(time * 0.7f + i) * 0.03f) * dt
            var vy = flakes[o + 4] + (kickY + 0.55f) * dt
            var vz = flakes[o + 5] + cos(time * 0.5f + i * 1.7f) * 0.05f * dt
            vx *= drag
            vy *= drag
            vz *= drag
            val speed = hypot(vx, vy)
            if (speed > 2.5f) {
                vx *= 2.5f / speed
                vy *= 2.5f / speed
            }
            var x = flakes[o] + vx * dt
            var y = flakes[o + 1] + vy * dt
            val z = (flakes[o + 2] + vz * dt).coerceIn(-1f, 1f)
            val d = hypot(x, y)
            if (d > GLASS) {
                x *= GLASS / d
                y *= GLASS / d
                val out = (vx * x + vy * y) / GLASS
                vx -= 1.3f * out * x / GLASS
                vy -= 1.3f * out * y / GLASS
            }
            val ground = hillAt(x) - 0.015f
            if (y > ground) {
                y = ground
                vy = min(vy, 0f)
                vx *= 0.85f
            }
            flakes[o] = x
            flakes[o + 1] = y
            flakes[o + 2] = z
            flakes[o + 3] = vx
            flakes[o + 4] = vy
            flakes[o + 5] = vz
        }
    }

    private fun paint(canvas: Canvas, look: LobeLook, tune: LookTuning, cx: Float, cy: Float, r: Float, alpha: Float) {
        if (alpha <= 0.01f || r < density * 2f) return
        val margin = r * when (look) {
            LobeLook.CANDLE, LobeLook.PORTAL, LobeLook.MOONRISE -> 2.6f
            LobeLook.LAMPLIGHT -> 5f
            else -> 1.9f
        }
        var left = min(anchorX, cx) - margin - density * 24f
        var right = max(anchorX, cx) + margin + density * 24f
        var top = min(anchorY, cy) - margin - density * 24f
        var bottom = max(anchorY, cy) + margin + density * 30f
        if (look == LobeLook.CARD_DEAL) {
            val reach = max(r, density * 30f) * 1.3f
            for (i in 0 until cardCount(tune)) {
                left = min(left, cardX[i].value - reach)
                right = max(right, cardX[i].value + reach)
                top = min(top, cardY[i].value - reach)
                bottom = max(bottom, cardY[i].value + reach)
            }
        }
        val programs = programs(canvas)
        if (programs != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = runCatching { setUp(programs, look, tune, cx, cy, r, alpha) }
                .onFailure { Log.w(TAG, "Could not set up $look", it) }
                .getOrNull()
            if (shader != null) {
                shaderPaint.shader = shader
                shaderPaint.alpha = 255
                canvas.drawRect(left, top, right, bottom, shaderPaint)
                shaderPaint.shader = null
                return
            }
        }
        paintFallback(canvas, look, tune, cx, cy, r, alpha)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun setUp(programs: EdgeObjectPrograms, look: LobeLook, tune: LookTuning, cx: Float, cy: Float, r: Float, alpha: Float): Shader {
        val fill = if (slideFill.isNaN()) (r / (density * 30f)).coerceIn(0f, 1f) else slideFill
        val shader = when (look) {
            LobeLook.WATER_BALLOON -> programs.balloon.apply {
                neck(this, density * 12f * fill + r * 0.4f, r * 0.32f, r * 0.08f, r * 0.32f)
                color(this, "uLatex", Color.HSVToColor(floatArrayOf(tune[LookParam.BALLOON_HUE].toFloat(), 0.8f, 0.55f)))
                setFloatUniform("uLevel", tune.fraction(LookParam.BALLOON_WATER))
                setFloatUniform("uTilt", slosh.value)
                setFloatUniform("uWave", (abs(slosh.velocity) * 0.5f + 0.15f).coerceAtMost(1f) * tune.fraction(LookParam.BALLOON_SLOSH).coerceAtMost(1f))
                setFloatUniform("uJiggle", jiggle.value)
                setFloatUniform("uShine", tune.fraction(LookParam.BALLOON_SHINE))
            }
            LobeLook.CANDLE -> programs.candle.apply {
                val hue = tune[LookParam.CANDLE_HUE].toFloat()
                color(this, "uFlame", Color.HSVToColor(floatArrayOf(hue, 0.93f, 1f)))
                color(this, "uDeep", Color.HSVToColor(floatArrayOf((hue + 348f) % 360f, 0.97f, 0.62f)))
                color(this, "uCore", Color.HSVToColor(floatArrayOf((hue + 15f) % 360f, 0.42f, 1f)))
                setFloatUniform("uLean", lean)
                setFloatUniform("uFlicker", tune.fraction(LookParam.CANDLE_FLICKER))
                setFloatUniform("uBlue", tune.fraction(LookParam.CANDLE_BLUE))
                setFloatUniform("uGlow", tune.fraction(LookParam.CANDLE_GLOW))
            }
            LobeLook.SNOW_GLOBE -> programs.globe.apply {
                neck(this, density * 13f * fill + r * 0.45f, r * 0.38f, r * 0.1f, r * 0.3f)
                val hue = tune[LookParam.GLOBE_HUE].toFloat()
                color(this, "uSkyTop", Color.HSVToColor(floatArrayOf(hue, 0.64f, 0.36f)))
                color(this, "uSkyLow", Color.HSVToColor(floatArrayOf(hue, 0.7f, 0.17f)))
                for (i in 0 until FLAKES) {
                    flakeUniform[i * 3] = flakes[i * 6]
                    flakeUniform[i * 3 + 1] = flakes[i * 6 + 1]
                    flakeUniform[i * 3 + 2] = flakes[i * 6 + 2]
                }
                setFloatUniform("uFlakes", flakeUniform)
                setFloatUniform("uCount", FLAKES * tune.fraction(LookParam.GLOBE_SNOW).coerceIn(0f, 1f))
                setFloatUniform("uMoon", tune.fraction(LookParam.GLOBE_MOON))
                setFloatUniform("uGlass", tune.fraction(LookParam.GLOBE_GLASS))
            }
            LobeLook.HONEY -> programs.honey.apply {
                neck(this, density * 14f * fill + r * 0.55f, r * 0.48f, r * (0.1f + drip * 0.22f), r * 0.45f)
                val hue = tune[LookParam.HONEY_HUE].toFloat()
                color(this, "uAmber", Color.HSVToColor(floatArrayOf(hue, 0.52f, 1f)))
                val deep = Color.HSVToColor(floatArrayOf(hue, 0.95f, 0.6f))
                val depth = tune.fraction(LookParam.HONEY_DEPTH)
                setFloatUniform(
                    "uAbsorb",
                    -kotlin.math.ln(max(Color.red(deep) / 255f, 0.02f)) * depth,
                    -kotlin.math.ln(max(Color.green(deep) / 255f, 0.02f)) * depth,
                    -kotlin.math.ln(max(Color.blue(deep) / 255f, 0.02f)) * depth,
                )
                setFloatUniform("uDrip", drip)
                setFloatUniform("uShine", tune.fraction(LookParam.HONEY_SHINE))
            }
            LobeLook.PAGE_PEEL -> programs.peel.apply {
                val hue = tune[LookParam.PEEL_HUE].toFloat()
                val shade = tune.fraction(LookParam.PEEL_FLAP).coerceIn(0.05f, 1f)
                color(this, "uUnder", Color.HSVToColor(floatArrayOf(hue, 0.6f, 0.17f)))
                color(this, "uBackDark", Color.HSVToColor(floatArrayOf(hue, 0.25f, shade * 0.7f)))
                color(this, "uBackLit", Color.HSVToColor(floatArrayOf(hue, 0.15f, (shade * 2.2f).coerceAtMost(1f))))
                setFloatUniform("uLampGlow", tune.fraction(LookParam.PEEL_GLOW))
                setFloatUniform("uShadowAmt", tune.fraction(LookParam.PEEL_SHADOW))
            }
            LobeLook.LAMPLIGHT -> programs.lamp.apply {
                color(this, "uWarm", Color.HSVToColor(floatArrayOf(tune[LookParam.LAMP_HUE].toFloat(), 0.62f, 1f)))
                setFloatUniform("uOpen", lampOpen.value)
                setFloatUniform("uDoor", max(r * 1.2f, density * 20f))
                setFloatUniform("uReach", (r * 2.4f + density * 40f) * tune.fraction(LookParam.LAMP_REACH))
                setFloatUniform("uThumb", thumbX, thumbY)
                setFloatUniform("uThumbShadow", tune.fraction(LookParam.LAMP_SHADOW))
                setFloatUniform("uDim", tune.fraction(LookParam.LAMP_DIM))
            }
            LobeLook.MOONRISE -> programs.moon.apply {
                // Plain silver, tinted toward its Colour by Colour strength, at its Brightness.
                val tint = tune.fraction(LookParam.MOON_TINT).coerceIn(0f, 1f)
                val bright = tune.fraction(LookParam.MOON_BRIGHTNESS)
                val hued = Color.HSVToColor(floatArrayOf(tune[LookParam.MOON_HUE].toFloat(), 0.78f, 1f))
                setFloatUniform(
                    "uLit",
                    (0.93f + (Color.red(hued) / 255f - 0.93f) * tint) * bright,
                    (0.92f + (Color.green(hued) / 255f - 0.92f) * tint) * bright,
                    (0.89f + (Color.blue(hued) / 255f - 0.89f) * tint) * bright,
                )
                setFloatUniform("uPhase", -0.75f + 2.35f * tune.fraction(LookParam.MOON_PHASE).coerceIn(0f, 1f))
                setFloatUniform("uCraters", tune.fraction(LookParam.MOON_CRATERS))
                setFloatUniform("uEarthshine", tune.fraction(LookParam.MOON_EARTHSHINE))
                setFloatUniform("uHalo", tune.fraction(LookParam.MOON_HALO))
                setFloatUniform("uTurn", moonTurn)
            }
            LobeLook.CARD_DEAL -> programs.cards.apply {
                val count = cardCount(tune)
                for (i in 0 until MAX_CARDS) {
                    cardUniform[i * 4] = cardX[i].value
                    cardUniform[i * 4 + 1] = cardY[i].value
                    cardUniform[i * 4 + 2] = cardAngle[i].value
                    cardUniform[i * 4 + 3] = if (i < count) cardShow[i] else 0f
                }
                setFloatUniform("uCards", cardUniform)
                setFloatUniform("uCount", count.toFloat())
                setFloatUniform("uCardSize", max(r, density * 30f) * tune.fraction(LookParam.CARDS_SIZE))
                color(this, "uBack", Color.HSVToColor(floatArrayOf(tune[LookParam.CARDS_HUE].toFloat(), 0.62f, 0.18f)))
            }
            else -> programs.portal.apply {
                val hue = tune[LookParam.PORTAL_HUE].toFloat()
                color(this, "uWallA", Color.HSVToColor(floatArrayOf((hue + 70f) % 360f, 0.75f, 0.22f)))
                color(this, "uWallB", Color.HSVToColor(floatArrayOf(hue, 0.75f, 0.62f)))
                color(this, "uRim", Color.HSVToColor(floatArrayOf(hue, 0.6f, 0.85f)))
                setFloatUniform("uVel", bodyX.velocity, bodyY.velocity)
                setFloatUniform("uRings", tune.fraction(LookParam.PORTAL_DEPTH))
                setFloatUniform("uPhase", ringPhase)
                setFloatUniform("uRimGlow", tune.fraction(LookParam.PORTAL_RIM))
                setFloatUniform("uLight", tune.fraction(LookParam.PORTAL_LIGHT))
            }
        }
        shader.setFloatUniform("uAnchor", anchorX, anchorY)
        shader.setFloatUniform("uInward", inward)
        shader.setFloatUniform("uBody", cx, cy)
        shader.setFloatUniform("uR", r)
        shader.setFloatUniform("uDp", density)
        shader.setFloatUniform("uAlpha", alpha)
        shader.setFloatUniform("uTime", time % 1000f)
        return shader
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun neck(shader: RuntimeShader, root: Float, end: Float, pinch: Float, blend: Float) {
        shader.setFloatUniform("uNeck", root, end, pinch, blend)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun color(shader: RuntimeShader, name: String, color: Int) {
        shader.setFloatUniform(name, Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f)
    }

    /** Painted versions for phones without runtime shaders: the body as a shaded disc. */
    private fun paintFallback(canvas: Canvas, look: LobeLook, tune: LookTuning, cx: Float, cy: Float, r: Float, alpha: Float) {
        val a255 = (255f * alpha).roundToInt().coerceIn(0, 255)
        val (inner, outer) = when (look) {
            LobeLook.WATER_BALLOON -> {
                val c = Color.HSVToColor(floatArrayOf(tune[LookParam.BALLOON_HUE].toFloat(), 0.8f, 0.55f))
                Color.HSVToColor(floatArrayOf(tune[LookParam.BALLOON_HUE].toFloat(), 0.5f, 0.85f)) to c
            }
            LobeLook.CANDLE -> {
                val hue = tune[LookParam.CANDLE_HUE].toFloat()
                Color.HSVToColor(floatArrayOf((hue + 15f) % 360f, 0.42f, 1f)) to Color.HSVToColor(floatArrayOf(hue, 0.93f, 1f))
            }
            LobeLook.SNOW_GLOBE -> Color.rgb(40, 52, 96) to Color.rgb(14, 18, 40)
            LobeLook.HONEY -> Color.rgb(255, 200, 110) to Color.rgb(150, 70, 8)
            LobeLook.PAGE_PEEL -> Color.rgb(150, 145, 165) to Color.rgb(40, 36, 52)
            LobeLook.MOONRISE -> Color.rgb(236, 230, 214) to Color.rgb(120, 116, 108)
            LobeLook.CARD_DEAL -> Color.rgb(30, 36, 70) to Color.rgb(16, 20, 44)
            LobeLook.LAMPLIGHT -> Color.HSVToColor(floatArrayOf(tune[LookParam.LAMP_HUE].toFloat(), 0.4f, 1f)) to
                Color.HSVToColor(160, floatArrayOf(tune[LookParam.LAMP_HUE].toFloat(), 0.7f, 0.8f))
            else -> Color.rgb(230, 240, 255) to Color.HSVToColor(floatArrayOf(tune[LookParam.PORTAL_HUE].toFloat(), 0.75f, 0.3f))
        }
        val opening = look == LobeLook.PORTAL || look == LobeLook.MOONRISE
        val x = if (opening) anchorX + (cx - anchorX) * 0.4f else cx
        val y = if (opening) anchorY + (cy - anchorY) * 0.4f else cy
        fillPaint.shader = RadialGradient(x, y, r, inner, outer, Shader.TileMode.CLAMP)
        fillPaint.alpha = a255
        canvas.drawCircle(x, y, r, fillPaint)
        fillPaint.shader = null
    }

    private fun programs(canvas: Canvas): EdgeObjectPrograms? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !canvas.isHardwareAccelerated) return null
        if (!programsTried) {
            programsTried = true
            programs = runCatching { EdgeObjectPrograms() }
                .onFailure { Log.w(TAG, "Edge object looks fall back to painted versions", it) }
                .getOrNull()
        }
        return programs as? EdgeObjectPrograms
    }

    /** Where the direction arrow sits: on the body, in the flame's heart or down the tunnel. */
    private fun arrowPoint(look: LobeLook, cx: Float, cy: Float, r: Float): Pair<Float, Float> {
        val dx = cx - anchorX
        val dy = cy - anchorY
        val length = hypot(dx, dy)
        if (length < 1f) return cx to cy
        val ux = dx / length
        val uy = dy / length
        return when (look) {
            LobeLook.CANDLE -> {
                val along = (length + r * 1.1f) * 0.42f
                anchorX + ux * along to anchorY + uy * along
            }
            LobeLook.PORTAL, LobeLook.MOONRISE -> {
                val along = r * 1.05f * 0.65f
                anchorX + ux * along to anchorY + uy * along
            }
            LobeLook.PAGE_PEEL -> anchorX + dx * 0.72f to anchorY + dy * 0.72f
            else -> cx to cy
        }
    }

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

    private fun sizeOf(look: LobeLook): LookParam = when (look) {
        LobeLook.WATER_BALLOON -> LookParam.BALLOON_SIZE
        LobeLook.CANDLE -> LookParam.CANDLE_SIZE
        LobeLook.SNOW_GLOBE -> LookParam.GLOBE_SIZE
        LobeLook.HONEY -> LookParam.HONEY_SIZE
        LobeLook.PAGE_PEEL -> LookParam.PEEL_SIZE
        LobeLook.LAMPLIGHT -> LookParam.LAMP_SIZE
        LobeLook.MOONRISE -> LookParam.MOON_SIZE
        LobeLook.CARD_DEAL -> LookParam.CARDS_SIZE
        else -> LookParam.PORTAL_SIZE
    }

    private fun finishOf(tune: LookTuning, look: LobeLook): Float = tune.fraction(
        when (look) {
            LobeLook.WATER_BALLOON -> LookParam.BALLOON_FINISH
            LobeLook.CANDLE -> LookParam.CANDLE_FINISH
            LobeLook.SNOW_GLOBE -> LookParam.GLOBE_FINISH
            LobeLook.HONEY -> LookParam.HONEY_FINISH
            LobeLook.PAGE_PEEL -> LookParam.PEEL_FINISH
            LobeLook.LAMPLIGHT -> LookParam.LAMP_FINISH
            LobeLook.MOONRISE -> LookParam.MOON_FINISH
            LobeLook.CARD_DEAL -> LookParam.CARDS_FINISH
            else -> LookParam.PORTAL_FINISH
        },
    ).coerceIn(0.3f, 3f)

    // Heavy and jiggly, quick and soft, weighty glass, slow and viscous, calm openings.
    private fun stiffnessOf(look: LobeLook): Float = when (look) {
        LobeLook.WATER_BALLOON -> 265f
        LobeLook.CANDLE -> 400f
        LobeLook.SNOW_GLOBE -> 210f
        LobeLook.HONEY -> 90f
        LobeLook.PAGE_PEEL -> 355f
        LobeLook.LAMPLIGHT -> 265f
        LobeLook.CARD_DEAL -> 355f
        else -> 310f
    }

    private fun dampingOf(look: LobeLook): Float = when (look) {
        LobeLook.CARD_DEAL -> 0.8f
        LobeLook.WATER_BALLOON -> 0.34f
        LobeLook.CANDLE -> 0.6f
        LobeLook.SNOW_GLOBE -> 0.5f
        LobeLook.HONEY -> 0.9f
        else -> 0.7f
    }

    private fun hillAt(x: Float): Float = 0.45f + 0.07f * sin(x * 3.1f + 1f) + 0.04f * sin(x * 7.3f)

    private fun hash(i: Int): Float {
        val s = sin(i * 12.9898f) * 43758.547f
        return s - kotlin.math.floor(s)
    }

    private fun abs(x: Float): Float = kotlin.math.abs(x)

    private fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private companion object {
        const val TAG = "GestureEdgeObjectLooks"
        const val REACH = 0.36f
        const val FINALE_MILLIS = 650L
        const val FLAKES = 28
        const val GLASS = 0.86f
        val LOOKS = setOf(
            LobeLook.WATER_BALLOON, LobeLook.CANDLE, LobeLook.SNOW_GLOBE, LobeLook.PORTAL,
            LobeLook.HONEY, LobeLook.PAGE_PEEL, LobeLook.LAMPLIGHT, LobeLook.MOONRISE,
            LobeLook.CARD_DEAL,
        )
        // Looks whose release slides the frozen shape back out through the edge.
        val SLIDE_BACK = setOf(LobeLook.WATER_BALLOON, LobeLook.SNOW_GLOBE, LobeLook.HONEY, LobeLook.MOONRISE)
        const val SLIDE_END_SCALE = 0.7f
        const val MAX_CARDS = 7
        const val DEAL_STAGGER = 0.05f
        const val PI_F = 3.1415927f
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class EdgeObjectPrograms {
    val balloon = RuntimeShader(EDGE_OBJECT_PRELUDE + SHOWPIECE_NOISE + BALLOON_SKSL)
    val candle = RuntimeShader(EDGE_OBJECT_PRELUDE + SHOWPIECE_NOISE + CANDLE_SKSL)
    val globe = RuntimeShader(EDGE_OBJECT_PRELUDE + SHOWPIECE_NOISE + GLOBE_SKSL)
    val portal = RuntimeShader(EDGE_OBJECT_PRELUDE + SHOWPIECE_NOISE + PORTAL_SKSL)
    val honey = RuntimeShader(EDGE_OBJECT_PRELUDE + SHOWPIECE_NOISE + HONEY_SKSL)
    val peel = RuntimeShader(EDGE_OBJECT_PRELUDE + PEEL_SKSL)
    val lamp = RuntimeShader(EDGE_OBJECT_PRELUDE + LAMP_SKSL)
    val moon = RuntimeShader(EDGE_OBJECT_PRELUDE + SHOWPIECE_NOISE + MOON_SKSL)
    val cards = RuntimeShader(EDGE_OBJECT_PRELUDE + CARDS_SKSL)
}

// Shared by all four: where the look is anchored on the edge, the body, and the neck between them.
private const val EDGE_OBJECT_PRELUDE = """
uniform float2 uAnchor;
uniform float uInward;
uniform float2 uBody;
uniform float uR;
uniform float uDp;
uniform float uAlpha;
uniform float uTime;

float smin(float a, float b, float k) {
    k = max(k, 0.001);
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

// A body's height over the screen, read from how far inside its outline a pixel is, as a normal.
float3 bodyNormal(float d, float2 g, float r) {
    float ins = clamp(-d, 0.0, r);
    float h = sqrt(max(ins * (2.0 * r - ins), 0.0));
    return normalize(float3(g * (r - ins), h + 0.001));
}
"""

// A neck from a foot on the edge to the body, pinched in its middle (root, end, pinch, blend).
private const val NECK_SKSL = """
uniform float4 uNeck;

float neckSd(float2 p) {
    float2 a = uAnchor;
    float2 ba = uBody - a;
    float l2 = max(dot(ba, ba), 1.0);
    float h = clamp(dot(p - a, ba) / l2, 0.0, 1.0);
    float r = mix(uNeck.x, uNeck.y, h) - uNeck.z * sin(3.14159 * h);
    return length(p - a - ba * h) - max(r, 0.5);
}

float footSd(float2 p) {
    float rx = max(uNeck.x * 0.9, 1.0);
    float ry = max(uNeck.x * 2.0, 1.0);
    float2 q = (p - uAnchor) / float2(rx, ry);
    return (length(q) - 1.0) * rx;
}
"""

private const val BALLOON_SKSL = NECK_SKSL + """
uniform float3 uLatex;
uniform float uLevel;
uniform float uTilt;
uniform float uWave;
uniform float uJiggle;
uniform float uShine;

// Heavier at the bottom, squashed and stretched by the jiggle.
float ballSd(float2 p) {
    float2 q = p - uBody;
    float heavy = 1.0 + 0.12 * smoothstep(-uR, uR, q.y);
    q.x /= (1.0 + uJiggle) * heavy;
    q.y /= (1.0 - uJiggle);
    return (length(q) - uR) * 0.9;
}

float sdf(float2 p) {
    float d = smin(neckSd(p), footSd(p), uNeck.w);
    return smin(d, ballSd(p), uNeck.w * 1.3);
}

half4 main(float2 fc) {
    float d = sdf(fc);
    float ds = sdf(fc - float2(0.0, 4.0 * uDp));
    float shadow = (1.0 - smoothstep(-4.0 * uDp, 12.0 * uDp, ds)) * 0.3;
    if (d > 1.0) return half4(0.0, 0.0, 0.0, half(shadow * uAlpha));
    float2 g = float2(sdf(fc + float2(1.0, 0.0)) - d, sdf(fc + float2(0.0, 1.0)) - d);
    g /= max(length(g), 0.0001);
    float r = max(uR, 1.0);
    float3 n = bodyNormal(d, g, r);
    float2 q = (fc - uBody) / r;
    // The water line stays level as the balloon swings (Slosh), with a wave running along it.
    float2 down = float2(sin(uTilt), cos(uTilt));
    float2 side = float2(down.y, -down.x);
    float sd = dot(q, down);
    float along = dot(q, side);
    float wave = 0.06 * uWave * sin(along * 6.0 - uTime * 5.0) + 0.015 * sin(along * 3.0 + uTime * 2.0);
    float inBody = smoothstep(1.15, 0.85, length(q));
    float level = 1.0 - 2.0 * uLevel;
    float hasWater = step(0.01, uLevel);
    float water = smoothstep(-0.02, 0.02, sd - level - wave) * inBody * hasWater;
    float fres = pow(1.0 - n.z, 2.0);
    // Thin rubber over air, denser where the water is, with light rippling through the water.
    float a = mix(0.5 + 0.3 * fres, 0.88, water);
    float3 c = mix(uLatex * 1.25, uLatex * 0.55 + float3(0.02, 0.03, 0.07), water);
    float3 pc = c * a;
    float caustic = pow(abs(sin(q.x * 6.0 + fbm3(q * 2.5 + float2(uTime * 0.5, uTime * 0.3)) * 5.0)), 10.0)
        * 0.22 * smoothstep(level, 0.9, sd);
    pc += mix(uLatex, float3(1.0), 0.55) * caustic * water;
    pc += mix(uLatex, float3(1.0), 0.6) * exp(-pow((sd - level - wave) / 0.025, 2.0)) * 0.35 * inBody * hasWater;
    float rim = fres * 0.35;
    pc = pc * (1.0 - rim) + min(uLatex * 1.9, float3(1.0)) * rim;
    a = a * (1.0 - rim) + rim;
    float3 l = normalize(float3(-0.5, -0.6, 0.62));
    float nh = max(dot(n, normalize(l + float3(0.0, 0.0, 1.0))), 0.0);
    float3 l2 = normalize(float3(0.6, 0.35, 0.7));
    float nh2 = max(dot(n, normalize(l2 + float3(0.0, 0.0, 1.0))), 0.0);
    pc += (pow(nh, 140.0) * 1.5 + pow(nh, 12.0) * 0.1 + pow(nh2, 60.0) * 0.35) * uShine;
    pc = clamp(pc, 0.0, 1.0);
    float cov = clamp(0.5 - d, 0.0, 1.0);
    float alpha = a * cov + shadow * (1.0 - a * cov);
    return half4(half3(pc * cov * uAlpha), half(alpha * uAlpha));
}
"""

private const val CANDLE_SKSL = """
uniform float3 uFlame;
uniform float3 uDeep;
uniform float3 uCore;
uniform float uLean;
uniform float uFlicker;
uniform float uBlue;
uniform float uGlow;

half4 main(float2 fc) {
    float2 a = uAnchor;
    float2 ax = uBody - a;
    float l0 = length(ax);
    float2 dir = l0 > 1.0 ? ax / l0 : float2(uInward, 0.0);
    float2 nr = float2(-dir.y, dir.x);
    float r = max(uR, 1.0);
    float len = l0 + r * 1.1;
    float2 rel = fc - a;
    float x = dot(rel, dir);
    float y = dot(rel, nr);
    float u = x / len;
    // The tip trails behind a sideways move (Lean) and licks slowly (Flicker).
    y -= uLean * r * 0.9 * u * u;
    float fl = (vnoise(float2(x / r * 1.4 - uTime * 1.8, uTime * 0.6)) - 0.5) * uFlicker;
    y -= fl * r * 0.3 * u;
    float uc = clamp(u, 0.0, 1.0);
    // A teardrop: round near the edge, widest a third of the way out, pointed at the tip.
    float w = r * 1.8 * pow(uc, 0.45) * pow(1.0 - uc, 0.7) * (1.0 + 0.05 * sin(uTime * 2.1) * uFlicker);
    float f = 1.0 - abs(y) / max(w, 0.001);
    float inside = step(0.0, u) * step(u, 1.0);
    float m = smoothstep(0.0, 0.4, f) * inside;
    float core = smoothstep(0.35, 1.0, f) * smoothstep(0.05, 0.3, u) * (1.0 - smoothstep(0.5, 0.9, u));
    float3 c = mix(uDeep, uFlame, smoothstep(0.0, 0.55, f));
    c = mix(c, uCore, core);
    c = mix(c, float3(0.16, 0.26, 0.85), (1.0 - smoothstep(0.04, 0.2, u)) * smoothstep(0.1, 0.6, f) * 0.75 * uBlue);
    // Warm light on the screen around it, added rather than painted over.
    float dist = length(fc - (a + dir * len * 0.42));
    float glow = exp(-dist / (r * 1.3)) * 0.32;
    float3 pc = uFlame * glow * glow * uGlow;
    float al = m * 0.92;
    pc = c * al + pc * (1.0 - al) + c * al * 0.22;
    pc = clamp(pc, 0.0, 1.0);
    return half4(half3(pc * uAlpha), half(al * uAlpha));
}
"""

private const val GLOBE_SKSL = NECK_SKSL + """
uniform float3 uSkyTop;
uniform float3 uSkyLow;
uniform float3 uFlakes[28];
uniform float uCount;
uniform float uMoon;
uniform float uGlass;

float sdf(float2 p) {
    float d = smin(neckSd(p), footSd(p), uNeck.w);
    return smin(d, length(p - uBody) - uR, uNeck.w * 1.3);
}

float hill(float x) { return 0.45 + 0.07 * sin(x * 3.1 + 1.0) + 0.04 * sin(x * 7.3); }

// The little world inside: a night sky, a moon, three pines on snowy hills, and the snow.
float3 scene(float2 sq) {
    float3 sc = mix(uSkyTop, uSkyLow, clamp(sq.y * 0.6 + 0.5, 0.0, 1.0));
    float md = length(sq - float2(0.3, -0.36));
    sc += float3(0.85, 0.88, 1.0) * (smoothstep(0.13, 0.115, md) * 0.8 + exp(-md * md * 10.0) * 0.25) * uMoon;
    float tree = 0.0;
    for (int i = 0; i < 3; i++) {
        float cx = i == 0 ? -0.36 : (i == 1 ? 0.06 : 0.4);
        float ht = i == 0 ? 0.36 : (i == 1 ? 0.5 : 0.3);
        float top = hill(cx) + 0.02 - ht;
        float yy = (sq.y - top) / ht;
        float hw = yy * ht * 0.38;
        tree = max(tree, step(0.0, yy) * step(yy, 1.0) * smoothstep(hw, hw - 0.012, abs(sq.x - cx)));
    }
    sc = mix(sc, float3(0.02, 0.05, 0.06), tree);
    float h = hill(sq.x);
    sc = mix(sc, float3(0.62, 0.68, 0.82) * (0.85 - 0.4 * (sq.y - h)), smoothstep(h - 0.01, h + 0.01, sq.y));
    float fl = 0.0;
    for (int i = 0; i < 28; i++) {
        if (float(i) < uCount) {
            float3 f = uFlakes[i];
            float dep = (f.z + 1.0) * 0.5;
            float sz = mix(0.024, 0.052, dep);
            float dd = length(sq - f.xy * (1.0 + f.z * 0.06));
            fl += smoothstep(sz, sz * 0.25, dd) * mix(0.45, 1.0, dep);
        }
    }
    return sc + float3(0.92, 0.95, 1.0) * min(fl, 1.0) * 0.85;
}

half4 main(float2 fc) {
    float d = sdf(fc);
    float ds = sdf(fc - float2(0.0, 4.0 * uDp));
    float shadow = (1.0 - smoothstep(-4.0 * uDp, 12.0 * uDp, ds)) * 0.3;
    if (d > 1.0) return half4(0.0, 0.0, 0.0, half(shadow * uAlpha));
    float2 g = float2(sdf(fc + float2(1.0, 0.0)) - d, sdf(fc + float2(0.0, 1.0)) - d);
    g /= max(length(g), 0.0001);
    float r = max(uR, 1.0);
    float3 n = bodyNormal(d, g, r);
    float2 q = (fc - uBody) / r;
    float inside = smoothstep(1.0, 0.965, length(q));
    // Clear glass in the neck; the world inside the globe, magnified toward its middle.
    float3 pc = float3(0.072, 0.084, 0.096);
    float a = 0.12;
    if (inside > 0.0) {
        float3 sc = scene(q * (0.8 + 0.2 * n.z));
        pc = mix(pc, sc, inside);
        a = mix(a, 1.0, inside);
    }
    float fres = pow(1.0 - n.z, 3.0);
    float3 l = normalize(float3(-0.45, -0.65, 0.6));
    float nh = max(dot(n, normalize(l + float3(0.0, 0.0, 1.0))), 0.0);
    float3 rv = float3(2.0 * n.z * n.x, 2.0 * n.z * n.y, 2.0 * n.z * n.z - 1.0);
    float strip = smoothstep(0.45, 0.8, -rv.y) * smoothstep(0.85, 0.3, abs(rv.x));
    pc = pc * (1.0 - fres * 0.4) + float3(0.8, 0.85, 0.95) * (pow(nh, 110.0) * 1.4 + fres * 0.35 + strip * 0.18) * uGlass;
    a = max(a, fres * 0.35 * uGlass);
    pc = clamp(pc, 0.0, 1.0);
    float cov = clamp(0.5 - d, 0.0, 1.0);
    float alpha = a * cov + shadow * (1.0 - a * cov);
    return half4(half3(pc * cov * uAlpha), half(alpha * uAlpha));
}
"""

private const val PORTAL_SKSL = """
uniform float3 uWallA;
uniform float3 uWallB;
uniform float3 uRim;
uniform float2 uVel;
uniform float uRings;
uniform float uPhase;
uniform float uRimGlow;
uniform float uLight;

half4 main(float2 fc) {
    float2 ax = uBody - uAnchor;
    float l = length(ax);
    float2 dir = l > 1.0 ? ax / l : float2(uInward, 0.0);
    float rp = max(uR * 1.05, 1.0);
    // A round opening in the edge, cut by it, reaching past the thumb.
    float2 c = uAnchor + dir * rp * 0.5;
    float d = length(fc - c) - rp;
    float3 glow = uRim * exp(-max(d, 0.0) / (rp * 0.22)) * 0.25 * uRimGlow;
    if (d > 1.0) return half4(half3(glow * uAlpha), 0.0);
    // The far end shifts against the motion, so the tunnel shows its depth.
    float2 off = -uVel * 0.02;
    float ol = length(off);
    if (ol > rp * 0.3) off *= rp * 0.3 / ol;
    float2 v = (fc - (c + dir * rp * 0.15 + off)) / rp;
    float rv = length(v);
    float ang = atan(v.y, v.x);
    float z = 0.3 / max(rv, 0.015);
    float rings = 0.5 + 0.5 * sin(z * 5.0 * uRings - uPhase);
    float swirl = 0.5 + 0.5 * sin(ang * 4.0 + z * 1.2 - uPhase * 0.43);
    float lit = 1.0 - exp(-z * 0.25);
    float3 col = mix(uWallA, uWallB, rings * 0.6 + swirl * 0.4) * (0.4 + 0.9 * lit);
    col += float3(0.95, 0.9, 1.0) * exp(-rv * rv * 30.0) * 0.7 * uLight;
    col += uRim * exp(-abs(d) / (3.0 * uDp)) * 0.9 * uRimGlow;
    col = clamp(col, 0.0, 1.0);
    float cov = clamp(0.5 - d, 0.0, 1.0);
    float3 pc = col * cov + glow * (1.0 - cov);
    return half4(half3(pc * uAlpha), half(cov * uAlpha));
}
"""

private const val HONEY_SKSL = NECK_SKSL + """
uniform float3 uAmber;
uniform float3 uAbsorb;
uniform float uDrip;
uniform float uShine;

// The drop sags below its middle into a drip the longer it is held.
float dropSd(float2 p) {
    float2 q = p - uBody;
    if (q.y > 0.0) q.y /= (1.0 + uDrip);
    q.x *= 1.0 + uDrip * 0.3 * smoothstep(0.0, uR, q.y);
    return (length(q) - uR) * 0.9;
}

float sdf(float2 p) {
    float d = smin(neckSd(p), footSd(p), uNeck.w);
    return smin(d, dropSd(p), uNeck.w * 1.4);
}

half4 main(float2 fc) {
    float d = sdf(fc);
    float ds = sdf(fc - float2(0.0, 4.0 * uDp));
    float shadow = (1.0 - smoothstep(-4.0 * uDp, 12.0 * uDp, ds)) * 0.28;
    if (d > 1.0) return half4(0.0, 0.0, 0.0, half(shadow * uAlpha));
    float2 g = float2(sdf(fc + float2(1.0, 0.0)) - d, sdf(fc + float2(0.0, 1.0)) - d);
    g /= max(length(g), 0.0001);
    float r = max(uR, 1.0);
    float3 n = bodyNormal(d, g, r);
    float ins = clamp(-d, 0.0, r);
    float thick = sqrt(max(ins * (2.0 * r - ins), 0.0)) / r;
    // Light through honey: golden where it is thin, deep brown where it is thick.
    float3 through = exp(-uAbsorb * (0.2 + thick * 1.15));
    float2 ax = uBody - uAnchor;
    float l = length(ax);
    float2 dir = l > 1.0 ? ax / l : float2(uInward, 0.0);
    float2 nr = float2(-dir.y, dir.x);
    float streak = fbm3(float2(dot(fc - uAnchor, dir) / r * 1.2 - uTime * 0.12, dot(fc - uAnchor, nr) / r * 5.0));
    float2 cq = (fc - uBody) / r - float2(0.1, 0.55 + uDrip * 0.4);
    float focus = exp(-dot(cq, cq) * 8.0);
    float3 col = uAmber * 1.2 * through * (0.78 + 0.35 * streak) + uAmber * focus * 0.55 * through.r;
    float3 pc = col * 0.9;
    float a = 0.9;
    float3 l1 = normalize(float3(-0.45, -0.65, 0.6));
    float nh = max(dot(n, normalize(l1 + float3(0.0, 0.0, 1.0))), 0.0);
    pc += float3(1.0, 0.97, 0.9) * (pow(nh, 110.0) * 1.4 + pow(nh, 14.0) * 0.06) * uShine;
    pc += float3(0.7, 0.75, 0.85) * pow(1.0 - n.z, 3.0) * 0.22 * uShine;
    pc = clamp(pc, 0.0, 1.0);
    float cov = clamp(0.5 - d, 0.0, 1.0);
    float alpha = a * cov + shadow * (1.0 - a * cov);
    return half4(half3(pc * cov * uAlpha), half(alpha * uAlpha));
}
"""

private const val PEEL_SKSL = """
uniform float3 uUnder;
uniform float3 uBackDark;
uniform float3 uBackLit;
uniform float uLampGlow;
uniform float uShadowAmt;

// How far past the screen's edge a point is (positive off the screen).
float beyond(float2 p) { return (uAnchor.x - p.x) * uInward; }

half4 main(float2 fc) {
    float2 a = uAnchor;
    float2 at = a - uBody;
    float len = length(at);
    if (len < 2.0 * uDp) return half4(0.0);
    // The fold is the line halfway between where the page was held and where it has been pulled.
    float2 n = at / len;
    float2 m = (a + uBody) * 0.5;
    float rr = len * 0.5 + 16.0 * uDp + uR * 0.28;
    float s = dot(fc - m, n);
    float2 q = fc - 2.0 * s * n;
    float dLift = max(max(-s, length(fc - a) - rr), beyond(fc));
    float dFlap = max(max(s, length(q - a) - rr), beyond(q));
    float2 ps = fc - float2(uInward * 5.0 * uDp, 9.0 * uDp);
    float ss = dot(ps - m, n);
    float2 qs = ps - 2.0 * ss * n;
    float dShadow = max(max(ss, length(qs - a) - rr), beyond(qs));
    float3 c = float3(0.0);
    float al = smoothstep(16.0 * uDp, -6.0 * uDp, dShadow) * 0.5 * uShadowAmt;
    // Under the page: a dark layer lit warmly near the edge, darker under the fold.
    float mLift = clamp(0.5 - dLift, 0.0, 1.0);
    float2 uv = (fc - a) / max(rr, 1.0);
    float3 under = mix(uUnder, uUnder * 0.35, clamp(length(uv), 0.0, 1.0));
    under += float3(0.95, 0.55, 0.35) * exp(-dot(uv, uv) * 5.0) * 0.2 * uLampGlow;
    under *= 0.45 + 0.55 * smoothstep(0.0, 36.0 * uDp, s);
    c = under * mLift + c * (1.0 - mLift);
    al = mLift + al * (1.0 - mLift);
    // The lifted flap's back, bright where it rolls over the fold.
    float mFlap = clamp(0.5 - dFlap, 0.0, 1.0);
    float fd = -s;
    float3 back = mix(uBackLit, uBackDark, smoothstep(0.0, 70.0 * uDp, fd));
    back += float3(0.9, 0.88, 1.0) * exp(-fd / (6.0 * uDp)) * 0.35;
    back *= 1.0 - 0.35 * smoothstep(-14.0 * uDp, 0.0, dFlap);
    c = clamp(back, 0.0, 1.0) * mFlap + c * (1.0 - mFlap);
    al = mFlap + al * (1.0 - mFlap);
    return half4(half3(c * uAlpha), half(al * uAlpha));
}
"""

private const val LAMP_SKSL = """
uniform float3 uWarm;
uniform float uOpen;
uniform float uDoor;
uniform float uReach;
uniform float2 uThumb;
uniform float uThumbShadow;
uniform float uDim;

float boxSd(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 fc) {
    float w = uOpen;
    if (w < 0.5 * uDp) return half4(0.0);
    // Work inward from the edge: x is the distance in from the edge, y down the screen.
    float2 p = float2((fc.x - uAnchor.x) * uInward, fc.y);
    float2 body = float2((uBody.x - uAnchor.x) * uInward, uBody.y);
    float2 thumb = float2((uThumb.x - uAnchor.x) * uInward, uThumb.y);
    float y0 = uAnchor.y;
    float2 dir = body - float2(0.0, y0);
    dir = length(dir) > 1.0 ? normalize(dir) : float2(1.0, 0.0);
    // The lamp stands well back behind the doorway on the swipe's line, so the light leaves the
    // door as a beam aimed the way the thumb is going: up, straight in or down.
    float2 lamp = float2(w, y0) - dir * (uDoor * 2.2 + w);
    float open = clamp(w / (30.0 * uDp), 0.0, 1.0);
    float3 c = float3(0.0);
    float al = 0.0;
    if (p.x > w) {
        float t = (w - lamp.x) / (p.x - lamp.x);
        float yi = lamp.y + (p.y - lamp.y) * t;
        float soft = 2.0 * uDp + (1.0 / max(t, 0.01) - 1.0) * 3.0 * uDp;
        float beam = smoothstep(-soft, soft, uDoor - abs(yi - y0));
        float2 fromDoor = p - float2(w, y0);
        float dist = length(fromDoor);
        float aim = dot(fromDoor / max(dist, 0.001), dir);
        float cone = smoothstep(0.55, 0.93, aim);
        float spill = beam * cone * exp(-dist / max(uReach, 1.0)) * open;
        // The thumb stands in the light and casts its shadow away from the door.
        float2 st = thumb - lamp;
        float tt = dot(p - lamp, st) / max(dot(st, st), 1.0);
        if (tt > 1.0) {
            float perp = length((p - lamp) - st * tt) / tt;
            spill *= 1.0 - (1.0 - smoothstep(24.0 * uDp, 36.0 * uDp, perp)) * 0.8 * uThumbShadow;
        }
        // The room around dims a little, so the light reads on bright screens too.
        al = uDim * 0.28 * exp(-dist / max(uReach * 1.6, 1.0)) * (1.0 - spill) * open;
        c = uWarm * spill * 0.42;
    }
    float xa = -20.0 * uDp;
    float ds = boxSd(p - float2((xa + w) * 0.5, y0), float2((w - xa) * 0.5, uDoor), 3.0 * uDp);
    float ms = clamp(0.5 - ds, 0.0, 1.0);
    float3 room = uWarm * (0.6 + 0.55 * smoothstep(w, 0.0, p.x)) * (1.0 - 0.35 * abs(p.y - y0) / max(uDoor, 1.0));
    c = room * ms + c * (1.0 - ms);
    al = ms + al * (1.0 - ms);
    float fr = smoothstep(2.5 * uDp, 1.0 * uDp, abs(ds)) * clamp(w / (6.0 * uDp), 0.0, 1.0);
    c = float3(0.1, 0.07, 0.05) * fr + c * (1.0 - fr);
    al = fr + al * (1.0 - fr);
    c = clamp(c, 0.0, 1.0);
    return half4(half3(c * uAlpha), half(al * uAlpha));
}
"""

private const val MOON_SKSL = """
uniform float3 uLit;
uniform float uCraters;
uniform float uEarthshine;
uniform float uHalo;
uniform float uTurn;
uniform float uPhase;

half4 main(float2 fc) {
    float2 ax = uBody - uAnchor;
    float l = length(ax);
    float2 dir = l > 1.0 ? ax / l : float2(uInward, 0.0);
    float rm = max(uR * 1.1, 1.0);
    // Half risen out of the edge, its middle a little inside the screen.
    float2 c = uAnchor + dir * rm * 0.35;
    float2 q = (fc - c) / rm;
    float rr = length(q);
    float3 halo = uLit * exp(-max(rr - 1.0, 0.0) * 7.0) * 0.12 * uHalo;
    if (rr > 1.0 + 2.0 * uDp / rm) return half4(half3(halo * uAlpha), 0.0);
    float z = sqrt(max(1.0 - rr * rr, 0.0));
    float3 n = float3(q, z);
    // Lit from the way the swipe is going, so its phase points there. Phase moves the sun from
    // behind the moon (a thin crescent) round to behind the viewer (a full moon).
    float lit = smoothstep(-0.06, 0.3, dot(n, normalize(float3(dir, uPhase))));
    float2 uv = q / (0.55 + z * 0.45) + float2(0.0, uTurn);
    float mare = fbm3(uv * 1.8 + float2(3.1, 1.7));
    float crater = fbm3(uv * 6.0 + float2(9.0, 9.0));
    float albedo = 0.72 - (0.22 * smoothstep(0.45, 0.68, mare) + 0.08 * smoothstep(0.55, 0.75, crater)) * uCraters;
    float3 col = uLit * albedo * lit * (0.72 + 0.28 * z);
    col += float3(0.05, 0.07, 0.11) * albedo * (1.0 - lit) * uEarthshine;
    col = clamp(col, 0.0, 1.0);
    float cov = clamp((1.0 - rr) * rm / uDp * 0.66 + 0.5, 0.0, 1.0);
    float3 pc = col * cov + halo * (1.0 - cov);
    return half4(half3(pc * uAlpha), half(cov * uAlpha));
}
"""

private const val CARDS_SKSL = """
uniform float4 uCards[7];
uniform float uCount;
uniform float uCardSize;
uniform float3 uBack;

float boxSd(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 fc) {
    float2 hs = float2(uCardSize * 0.62, uCardSize * 0.42);
    float3 c = float3(0.0);
    float a = 0.0;
    for (int i = 0; i < 7; i++) {
        float4 cd = uCards[i];
        if (float(i) < uCount && cd.w > 0.01) {
            float2 q = fc - cd.xy;
            float ca = cos(cd.z);
            float sa = sin(cd.z);
            float2 lq = float2(q.x * ca + q.y * sa, -q.x * sa + q.y * ca);
            // A soft shadow under the card, then the card over it.
            float ds = boxSd(lq - float2(3.0, 4.0) * uDp, hs, 6.0 * uDp);
            float sh = smoothstep(8.0 * uDp, -4.0 * uDp, ds) * 0.35 * cd.w;
            a = sh + a * (1.0 - sh);
            c = c * (1.0 - sh);
            float d = boxSd(lq, hs, 6.0 * uDp);
            float m = clamp(0.5 - d, 0.0, 1.0) * cd.w;
            // Its back: a dark field with a faint diamond lattice and a fine gold border, in a white margin.
            float3 back = uBack;
            float2 lat = lq / (7.0 * uDp);
            float diamond = abs(fract((lat.x + lat.y) * 0.5) - 0.5) + abs(fract((lat.x - lat.y) * 0.5) - 0.5);
            back += uBack * 0.6 * smoothstep(0.45, 0.5, diamond) * step(d, -9.0 * uDp);
            back = mix(back, float3(0.78, 0.62, 0.32), smoothstep(1.6 * uDp, 0.4 * uDp, abs(d + 6.0 * uDp)) * 0.85);
            back += float3(0.25) * pow(clamp(0.5 - lq.x / hs.x * 0.5, 0.0, 1.0), 3.0) * 0.25;
            float3 card = mix(float3(0.92, 0.91, 0.88), back, smoothstep(-1.5 * uDp, -3.0 * uDp, d));
            c = card * m + c * (1.0 - m);
            a = m + a * (1.0 - m);
        }
    }
    return half4(half3(clamp(c, 0.0, 1.0) * uAlpha), half(a * uAlpha));
}
"""
