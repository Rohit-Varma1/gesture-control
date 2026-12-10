package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.graphics.withClip
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The light-and-space looks: Aurora, Nebula and Prism. Each is painted per pixel by a small GPU
 * program (AGSL, Android 13 and later), so light, gas and glass can glow, swirl and refract in
 * ways paths and gradients cannot. They share the Classic lobe's springs through
 * [LobeView.DomeFrame], and each plays its own finale after a successful swipe: the aurora
 * drifts off and dissolves, the nebula collapses into a supernova, the prism fires its rainbow.
 * Before Android 13, or if a program fails to compile, a simpler painted version is drawn.
 */
internal class ShaderLooks(private val density: Float) {
    private enum class Finale { AURORA, NEBULA, PRISM }

    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    private var programsTried = false
    private var programs: Any? = null

    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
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
    private val hsv = FloatArray(3)

    private var finale: Finale? = null
    private var finaleStartedAt = 0L

    // What a finale needs from the moment of release.
    private var capEdgeX = 0f
    private var capInward = 1f
    private var capCenter = 0f
    private var capReach = 0f
    private var capHalf = 0f
    private var capNoseShift = 0f
    private var capVx = 1f
    private var capVy = 0f
    private var capFill = Color.WHITE
    private var capLong = false
    private var capEnergy = 0f
    private var capTuning = LookTuning()
    private var capX = 0f
    private var capY = 0f
    private var capLength = 0f

    // Motes, sparks and glints that live on after release.
    private val motesX = FloatArray(MAX_MOTES)
    private val motesY = FloatArray(MAX_MOTES)
    private val motesVx = FloatArray(MAX_MOTES)
    private val motesVy = FloatArray(MAX_MOTES)
    private val motesSize = FloatArray(MAX_MOTES)
    private val motesTint = FloatArray(MAX_MOTES)
    private var moteCount = 0
    private var seed = 0x51F15EED

    fun reset() {
        finale = null
        moteCount = 0
    }

    fun draw(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        if (t.live && finale != null) finale = null
        when (t.look) {
            LobeLook.AURORA -> drawAurora(canvas, t, f, now)
            LobeLook.NEBULA -> drawNebula(canvas, t, f, now)
            LobeLook.PRISM -> drawPrism(canvas, t, f, now)
            else -> Unit
        }
    }

    /**
     * The finale's Finish length dial: 1 is normal, 2 twice as long. Its clock and the motes'
     * physics both run that much slower.
     */
    private fun finaleFinish(kind: Finale): Float = capTuning.fraction(
        when (kind) {
            Finale.AURORA -> LookParam.AURORA_FINISH
            Finale.NEBULA -> LookParam.NEBULA_FINISH
            Finale.PRISM -> LookParam.PRISM_FINISH
        },
    ).coerceIn(0.3f, 3f)

    fun finaleActive(now: Long): Boolean {
        val kind = finale ?: return false
        val age = (now - finaleStartedAt) / finaleFinish(kind)
        val alive = when (kind) {
            Finale.AURORA -> age < AURORA_FINALE_MILLIS * capTuning.fraction(LookParam.AURORA_DRIFT).coerceAtLeast(0.5f)
            Finale.NEBULA -> age < if (capTuning[LookParam.NEBULA_NOVA] > 0) NEBULA_FINALE_MILLIS else NOVA_COLLAPSE_MILLIS
            Finale.PRISM -> age < PRISM_FINALE_MILLIS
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
                Finale.AURORA -> drawAuroraFinale(canvas, age, now)
                Finale.NEBULA -> drawNova(canvas, age, now)
                Finale.PRISM -> drawPrismFire(canvas, age, now)
            }
        } finally {
            frameSeconds = realFrameSeconds
        }
    }

    private fun programs(canvas: Canvas): ShaderPrograms? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !canvas.isHardwareAccelerated) return null
        if (!programsTried) {
            programsTried = true
            programs = runCatching { ShaderPrograms() }
                .onFailure { Log.w(TAG, "Light looks fall back to painted versions", it) }
                .getOrNull()
        }
        return programs as? ShaderPrograms
    }

    private fun startFinale(kind: Finale, t: LobeTargets, f: LobeView.DomeFrame, now: Long, reach: Float, half: Float) {
        finale = kind
        finaleStartedAt = now
        capEdgeX = f.edgeX
        capInward = f.inwardSign
        capCenter = f.center
        capReach = reach
        capHalf = half
        capNoseShift = f.lean * f.rootHalfHeight * 0.23f
        capVx = f.vx
        capVy = f.vy
        capFill = t.fillColor
        capLong = t.isLong
        capEnergy = energyOf(t)
        capTuning = t.tuning
        moteCount = 0
    }

    /**
     * How far a light look reaches into the screen: about twice the Classic lobe's nose, so the
     * light has room, but never past 42% of the screen width.
     */
    private fun lightReach(f: LobeView.DomeFrame, size: Float): Float =
        (f.shapeDepth * 0.36f * LIGHT_REACH * size).coerceAtMost(viewWidth * 0.42f)

    /** The lobe view's width; set on each draw. */
    var viewWidth = Float.MAX_VALUE

    private fun energyOf(t: LobeTargets): Float =
        (t.plumpness.coerceIn(0f, 1f) * 0.6f + if (t.isLong) 0.4f else 0f).coerceIn(0f, 1f)

    private fun timeSeconds(now: Long): Float = (now % 3_600_000L) / 1000f

    // ---------------------------------------------------------------------------------------------
    // Aurora

    /**
     * Aurora: the lobe is a window onto the night sky. Curtains of northern light hang back from a
     * bright hem near the nose and stream toward the arrow, folding and shimmering; a long swipe
     * sends a surge of light out along them. On release the curtain lifts away along the swipe and
     * dissolves into drifting motes.
     */
    private fun drawAurora(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        val reach = lightReach(f, 1f)
        // Height stretches the curtain along the edge only; how far it reaches in stays the same.
        val half = f.rootHalfHeight * 1.1f * t.tuning.fraction(LookParam.AURORA_HEIGHT).coerceIn(0.5f, 2f)
        if (!t.live && f.succeeded) {
            if (f.justReleased) {
                startFinale(Finale.AURORA, t, f, now, reach, half)
                spawnAuroraMotes()
            }
            return
        }
        if (reach < density) return
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        val surgeOn = t.longStartedAtMillis > 0L && t.tuning[LookParam.AURORA_SURGE] > 0
        val surge = if (surgeOn) ((now - t.longStartedAtMillis) / AURORA_SURGE_MILLIS) * 1.25f else -1f
        paintAurora(
            canvas, t.tuning, t.fillColor, f.edgeX, f.inwardSign, f.center, reach, half,
            f.lean * f.rootHalfHeight * 0.23f, f.vx, f.vy, now, alpha, energyOf(t), surge, 1f,
        )
        drawArrowAtNose(canvas, t, f, reach, now)
    }

    private fun paintAurora(
        canvas: Canvas,
        tune: LookTuning,
        fill: Int,
        edgeX: Float,
        inward: Float,
        center: Float,
        reach: Float,
        half: Float,
        noseShift: Float,
        vx: Float,
        vy: Float,
        now: Long,
        alpha: Float,
        energy: Float,
        surge: Float,
        sky: Float,
    ) {
        val (hem, mid, top) = auroraPalette(tune, fill)
        val glow = tune.fraction(LookParam.AURORA_GLOW)
        val margin = 1.55f + 1.1f * glow
        val left = min(edgeX, edgeX + inward * reach * margin)
        val right = max(edgeX, edgeX + inward * reach * margin)
        val top0 = center + min(0f, noseShift) - half * 2.35f
        val bottom0 = center + max(0f, noseShift) + half * 2.35f
        val programs = programs(canvas)
        if (programs != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val ok = programs.setAurora(
                edgeX, center, inward, reach, half, noseShift, vx, vy, timeSeconds(now), density, alpha,
                energy, tune[LookParam.AURORA_CURTAINS].toFloat(), tune.fraction(LookParam.AURORA_FLOW),
                tune.fraction(LookParam.AURORA_SHIMMER), tune.fraction(LookParam.AURORA_SKY) * sky, glow,
                tune.fraction(LookParam.AURORA_STARS), surge, tune.fraction(LookParam.AURORA_SURGE), hem, mid, top,
            )
            if (ok) {
                shaderPaint.shader = programs.aurora
                shaderPaint.alpha = 255
                canvas.drawRect(left, top0, right, bottom0, shaderPaint)
                return
            }
        }
        // Painted fallback: a night-sky dome with a few soft curtains.
        buildLobeInto(path, Float.MAX_VALUE, density, edgeX, inward, center - half, center + half, center + noseShift, reach / 0.36f, 0f)
        fillPaint.shader = LinearGradient(edgeX, 0f, edgeX + inward * reach, 0f, Color.rgb(8, 10, 30), Color.rgb(22, 16, 46), Shader.TileMode.CLAMP)
        fillPaint.alpha = (255f * alpha * tune.fraction(LookParam.AURORA_SKY) * sky).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
        val phase = timeSeconds(now) * tune.fraction(LookParam.AURORA_FLOW)
        canvas.withClip(path) {
            for (i in 0 until 5) {
                val y = center + (i - 2f) * half * 0.34f + sin(phase * 1.3f + i) * half * 0.08f
                fillPaint.shader = LinearGradient(edgeX, y, edgeX + inward * reach, y, withAlpha(top, 0), withAlpha(hem, 200), Shader.TileMode.CLAMP)
                fillPaint.alpha = (255f * alpha * 0.55f).roundToInt()
                drawRect(left, y - half * 0.06f, right, y + half * 0.06f, fillPaint)
            }
        }
        fillPaint.shader = null
        strokePaint.color = hem
        strokePaint.strokeWidth = density * 1.3f
        strokePaint.alpha = (255f * alpha * 0.7f).roundToInt()
        canvas.drawPath(path, strokePaint)
    }

    /** Hem, middle and top colours: a natural green-to-violet aurora, blended toward the feedback colour. */
    private fun auroraPalette(tune: LookTuning, fill: Int): Triple<Int, Int, Int> {
        Color.colorToHSV(fill, hsv)
        val tint = tune.fraction(LookParam.AURORA_TINT)
        val fillHue = if (hsv[1] < 0.15f) AURORA_BASE_HUE else hsv[0]
        val base = mixHue(AURORA_BASE_HUE, fillHue, tint)
        val spread = tune[LookParam.AURORA_SPREAD].toFloat()
        return Triple(
            Color.HSVToColor(floatArrayOf(base, 0.8f, 1f)),
            Color.HSVToColor(floatArrayOf((base + spread * 0.14f) % 360f, 0.78f, 0.95f)),
            Color.HSVToColor(floatArrayOf((base + spread) % 360f, 0.72f, 0.92f)),
        )
    }

    private fun spawnAuroraMotes() {
        // Fewer motes as Motes goes down, and none at 0.
        val count = (18f * capTuning.fraction(LookParam.AURORA_MOTES)).roundToInt().coerceIn(0, MAX_MOTES)
        for (i in 0 until count) {
            val across = (random() - 0.5f) * 1.6f
            val along = 0.35f + 0.6f * random()
            motesX[i] = capEdgeX + capInward * capReach * along
            motesY[i] = capCenter + capNoseShift * along + across * capHalf * sqrtSafe(1f - along * along * 0.8f)
            val speed = density * (40f + 90f * random())
            motesVx[i] = capVx * speed + (random() - 0.5f) * density * 30f
            motesVy[i] = capVy * speed + (random() - 0.5f) * density * 30f - density * 25f
            motesSize[i] = density * (1.1f + 1.6f * random())
            motesTint[i] = random()
        }
        moteCount = count
    }

    private fun drawAuroraFinale(canvas: Canvas, age: Float, now: Long) {
        val drift = capTuning.fraction(LookParam.AURORA_DRIFT)
        val millis = AURORA_FINALE_MILLIS * drift.coerceAtLeast(0.5f)
        val p = (age / millis).coerceIn(0f, 1f)
        val e = easeOut(p)
        val travel = density * 70f * drift * e
        val stretch = e * drift.coerceAtMost(1f)
        val fade = (1f - p).pow(1.6f)
        if (fade > 0.01f) {
            // The curtain lifts off along the swipe, stretching thinner as it dissolves; at 0 it
            // simply fades where it is.
            paintAurora(
                canvas, capTuning, capFill,
                capEdgeX + capVx * travel, capInward, capCenter + capVy * travel,
                capReach * (1f + 0.35f * stretch), capHalf * (1f - 0.25f * stretch), capNoseShift,
                capVx, capVy, now, fade, capEnergy, -1f, (1f - p).pow(2.5f),
            )
        }
        val (hem, mid, _) = auroraPalette(capTuning, capFill)
        val motes = capTuning.fraction(LookParam.AURORA_MOTES).coerceAtMost(1f)
        val dt = frameSeconds
        for (i in 0 until moteCount) {
            motesVx[i] *= 0.985f
            motesVy[i] *= 0.985f
            motesX[i] += motesVx[i] * dt
            motesY[i] += motesVy[i] * dt
            val twinkle = 0.6f + 0.4f * sin(age * 0.02f + i * 1.7f)
            val color = if (motesTint[i] > 0.5f) hem else mid
            val a = (255f * (1f - p).pow(1.2f) * twinkle * motes).roundToInt().coerceIn(0, 255)
            glowDot(canvas, motesX[i], motesY[i], motesSize[i] * (1f + p), color, a)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Nebula

    /**
     * Nebula: a pocket of deep space opens in the edge. Glowing gas in two colours swirls around a
     * bright core where the arrow sits, threaded with dark dust and twinkling, flaring stars; a
     * long swipe makes the core blaze and the swirl quicken. On release the nebula collapses into
     * its core, flashes, and throws out a shockwave ring and sparks: a supernova.
     */
    private fun drawNebula(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        val size = 1f
        val reach = lightReach(f, size)
        val half = f.rootHalfHeight * (0.8f + 0.2f * size)
        if (!t.live && f.succeeded) {
            if (f.justReleased) {
                startFinale(Finale.NEBULA, t, f, now, reach, half)
                capX = f.edgeX + f.inwardSign * reach * NEBULA_CORE_DEPTH
                capY = f.center + f.lean * f.rootHalfHeight * 0.23f * NEBULA_CORE_DEPTH
            }
            return
        }
        if (reach < density) return
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        val noseShift = f.lean * f.rootHalfHeight * 0.23f
        val flare = if (t.longStartedAtMillis > 0L) {
            (1f - ((now - t.longStartedAtMillis) / 500f).coerceIn(0f, 1f)) * 0.8f + 0.4f
        } else {
            0f
        }
        paintNebula(
            canvas, t.tuning, t.fillColor, f.edgeX, f.inwardSign, f.center, reach, half, noseShift,
            f.vx, f.vy, now, alpha, (energyOf(t) + flare).coerceIn(0f, 1.6f), 0f,
        )
        drawArrowAtNose(canvas, t, f, reach, now)
    }

    private fun paintNebula(
        canvas: Canvas,
        tune: LookTuning,
        fill: Int,
        edgeX: Float,
        inward: Float,
        center: Float,
        reach: Float,
        half: Float,
        noseShift: Float,
        vx: Float,
        vy: Float,
        now: Long,
        alpha: Float,
        energy: Float,
        collapse: Float,
    ) {
        val (a, b, core) = nebulaPalette(tune, fill)
        val coreX = edgeX + inward * reach * NEBULA_CORE_DEPTH
        val coreY = center + noseShift * NEBULA_CORE_DEPTH
        val margin = 1.45f * max(1f, 1f - 0.94f * collapse)
        val left = min(edgeX, edgeX + inward * reach * margin)
        val right = max(edgeX, edgeX + inward * reach * margin)
        val top = center + min(0f, noseShift) - half * margin
        val bottom = center + max(0f, noseShift) + half * margin
        val programs = programs(canvas)
        if (programs != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val ok = programs.setNebula(
                edgeX, center, inward, reach, half, noseShift, vx, vy, timeSeconds(now), density, alpha,
                coreX, coreY, tune.fraction(LookParam.NEBULA_SWIRL), tune.fraction(LookParam.NEBULA_CLOUDS),
                tune.fraction(LookParam.NEBULA_STARS), tune.fraction(LookParam.NEBULA_CORE), energy, collapse,
                a, b, core,
            )
            if (ok) {
                shaderPaint.shader = programs.nebula
                shaderPaint.alpha = 255
                canvas.drawRect(left, top, right, bottom, shaderPaint)
                return
            }
        }
        // Painted fallback: a dark dome with a glowing core.
        val shrink = (1f - 0.9f * collapse).coerceAtLeast(0.1f)
        buildLobeInto(path, Float.MAX_VALUE, density, edgeX, inward, center - half * shrink, center + half * shrink, center + noseShift, reach * shrink / 0.36f, 0f)
        fillPaint.color = Color.rgb(6, 7, 20)
        fillPaint.alpha = (255f * alpha).roundToInt()
        canvas.drawPath(path, fillPaint)
        val r = density * (26f + 20f * energy)
        fillPaint.shader = RadialGradient(coreX, coreY, r, intArrayOf(lift(core, 0.5f), a, withAlpha(b, 0)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(coreX, coreY, r, fillPaint)
        fillPaint.shader = null
    }

    /** Main gas, second gas and the hot core: magenta and teal by default, or the feedback colour. */
    private fun nebulaPalette(tune: LookTuning, fill: Int): Triple<Int, Int, Int> {
        Color.colorToHSV(fill, hsv)
        val tint = tune.fraction(LookParam.NEBULA_TINT)
        val fillHue = if (hsv[1] < 0.15f) NEBULA_BASE_HUE else hsv[0]
        val base = mixHue(NEBULA_BASE_HUE, fillHue, tint)
        val second = (base - tune[LookParam.NEBULA_HUE] + 360f) % 360f
        return Triple(
            Color.HSVToColor(floatArrayOf(base, 0.78f, 0.95f)),
            Color.HSVToColor(floatArrayOf(second, 0.8f, 0.9f)),
            Color.HSVToColor(floatArrayOf((base + 30f) % 360f, 0.35f, 1f)),
        )
    }

    private fun drawNova(canvas: Canvas, age: Float, now: Long) {
        val tune = capTuning
        val nova = tune.fraction(LookParam.NEBULA_NOVA)
        val (a, b, core) = nebulaPalette(tune, capFill)
        // 1. The nebula falls into its core (with Supernova at 0 it goes out as it falls)...
        if (age < NOVA_COLLAPSE_MILLIS) {
            val c = easeIn(age / NOVA_COLLAPSE_MILLIS)
            paintNebula(
                canvas, tune, capFill, capEdgeX, capInward, capCenter, capReach, capHalf, capNoseShift,
                capVx, capVy, now, 1f - c * (1f - nova.coerceIn(0f, 1f)), capEnergy + c, c,
            )
        }
        val burst = age - NOVA_COLLAPSE_MILLIS * 0.75f
        if (burst <= 0f) return
        // 2. ...its gas is thrown back out as a fading remnant...
        val remnant = (burst / NOVA_REMNANT_MILLIS).coerceIn(0f, 1f)
        val remnantGlow = tune.fraction(LookParam.NEBULA_REMNANT)
        if (remnant < 1f && nova > 0f && remnantGlow > 0f) {
            paintNebula(
                canvas, tune, capFill, capEdgeX, capInward, capCenter, capReach, capHalf, capNoseShift,
                capVx, capVy, now, (0.55f * remnantGlow).coerceAtMost(1f) * (1f - remnant).pow(2f), capEnergy, -0.9f * easeOut(remnant) * nova.coerceAtMost(1.4f),
            )
        }
        // 3. ...a white-hot flash...
        val flash = tune.fraction(LookParam.NEBULA_FLASH)
        if (burst < NOVA_FLASH_MILLIS && nova > 0f && flash > 0f) {
            val p = burst / NOVA_FLASH_MILLIS
            val strength = flash * nova.coerceAtMost(1f) * if (p < 0.2f) p / 0.2f else (1f - (p - 0.2f) / 0.8f).pow(1.6f)
            val r = density * (16f + 44f * nova.coerceIn(0.3f, 1.6f) * easeOut(p))
            fillPaint.shader = RadialGradient(
                capX, capY, r,
                intArrayOf(
                    withAlpha(Color.WHITE, (255f * strength).roundToInt()),
                    withAlpha(lift(core, 0.3f), (200f * strength).roundToInt()),
                    withAlpha(a, (70f * strength).roundToInt()),
                    withAlpha(a, 0),
                ),
                floatArrayOf(0f, 0.12f, 0.4f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(capX, capY, r, fillPaint)
            fillPaint.shader = null
        }
        // 4. ...and a soft shockwave ring with a coloured fringe, and sparks.
        val p = (burst / NOVA_RING_MILLIS).coerceIn(0f, 1f)
        val shockwave = tune.fraction(LookParam.NEBULA_SHOCKWAVE)
        if (p < 1f && nova > 0f && shockwave > 0f) {
            val radius = density * (10f + 135f * nova * easeOut(p))
            val fade = (1f - p).pow(1.3f) * shockwave
            val band = density * (10f + 14f * p)
            glowRing(canvas, capX, capY, radius * 1.06f, band * 1.2f, b, (150f * fade).roundToInt().coerceAtMost(255))
            glowRing(canvas, capX, capY, radius, band, lift(core, 0.35f), (235f * fade).roundToInt().coerceAtMost(255))
        }
        if (moteCount == 0) spawnNovaSparks(nova, tune.fraction(LookParam.NEBULA_SPARKS))
        val dt = frameSeconds
        val sparkFade = (1f - (burst / (NEBULA_FINALE_MILLIS - NOVA_COLLAPSE_MILLIS)).coerceIn(0f, 1f)).pow(1.3f)
        for (i in 0 until moteCount) {
            motesVx[i] *= 0.955f
            motesVy[i] *= 0.955f
            motesX[i] += motesVx[i] * dt
            motesY[i] += motesVy[i] * dt
            val color = when {
                motesTint[i] < 0.4f -> a
                motesTint[i] < 0.75f -> b
                else -> core
            }
            val speed = hypot(motesVx[i], motesVy[i])
            if (speed > density * 40f) {
                strokePaint.shader = null
                strokePaint.color = lift(color, 0.35f)
                strokePaint.strokeWidth = motesSize[i] * 0.8f
                strokePaint.alpha = (220f * sparkFade).roundToInt()
                canvas.drawLine(motesX[i] - motesVx[i] * 0.045f, motesY[i] - motesVy[i] * 0.045f, motesX[i], motesY[i], strokePaint)
            }
            glowDot(canvas, motesX[i], motesY[i], motesSize[i], lift(color, 0.4f), (255f * sparkFade).roundToInt())
        }
    }

    /** A soft glowing band around a circle: clear inside and out, brightest at [radius]. */
    private fun glowRing(canvas: Canvas, x: Float, y: Float, radius: Float, band: Float, color: Int, alpha: Int) {
        if (alpha <= 0 || radius <= 0f) return
        val outer = radius + band
        val inner = ((radius - band) / outer).coerceIn(0f, 0.999f)
        val mid = (radius / outer).coerceIn(inner + 0.0005f, 0.9995f)
        fillPaint.shader = RadialGradient(
            x, y, outer,
            intArrayOf(withAlpha(color, 0), withAlpha(color, 0), withAlpha(color, alpha), withAlpha(color, 0)),
            floatArrayOf(0f, inner, mid, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(x, y, outer, fillPaint)
        fillPaint.shader = null
    }

    private fun spawnNovaSparks(nova: Float, sparks: Float) {
        // Fewer sparks as Supernova or Sparks goes down, and none at 0.
        val count = ((14f + 16f * nova.coerceIn(0f, 2f)) * nova.coerceIn(0f, 1f) * sparks).roundToInt().coerceIn(0, MAX_MOTES)
        for (i in 0 until count) {
            val angle = random() * 2f * PI.toFloat()
            val speed = density * (160f + 380f * random()) * nova.coerceAtLeast(0.3f)
            val bias = density * 220f * nova
            motesX[i] = capX
            motesY[i] = capY
            motesVx[i] = cos(angle) * speed + capVx * bias
            motesVy[i] = sin(angle) * speed + capVy * bias
            motesSize[i] = density * (1.2f + 1.8f * random())
            motesTint[i] = random()
        }
        moteCount = count
    }

    // ---------------------------------------------------------------------------------------------
    // Prism

    /**
     * Prism: a clear glass lens grows out of the edge, glinting at its rim with moving caustics
     * inside. A beam of white light runs into it from the edge and leaves through the nose split
     * into a rainbow fanning out the way you swipe; a long swipe widens it. On release the rainbow
     * fires off along the swipe like a beam of light and the glass flashes and fades.
     */
    private fun drawPrism(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        val tune = t.tuning
        val reach = lightReach(f, 1f) * 0.8f
        val half = f.rootHalfHeight * 0.8f
        val noseShift = f.lean * f.rootHalfHeight * 0.23f
        val noseX = f.edgeX + f.inwardSign * reach * 0.95f
        val noseY = f.center + noseShift * 0.95f
        val spread = prismSpread(tune, t.isLong, t.longStartedAtMillis, now)
        val length = (density * 70f + reach * 1.3f) * tune.fraction(LookParam.PRISM_LENGTH)
        if (!t.live && f.succeeded) {
            if (f.justReleased) {
                startFinale(Finale.PRISM, t, f, now, reach, half)
                capX = noseX
                capY = noseY
                capLength = length
            }
            return
        }
        if (reach < density) return
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        val energy = energyOf(t)
        val beam = tune.fraction(LookParam.PRISM_BEAM)
        if (beam > 0f) drawBeamIn(canvas, f.edgeX, f.center + noseShift * 0.2f, noseX, noseY, alpha * beam)
        paintSpectrum(canvas, tune, noseX, noseY, f.vx, f.vy, length, spread, now, alpha * f.arrowRetract.coerceAtLeast(0.2f), energy)
        paintLens(canvas, tune, t.fillColor, f.edgeX, f.inwardSign, f.center, reach, half, noseShift, now, alpha)
        drawArrowAtNose(canvas, t, f, reach, now)
    }

    private fun prismSpread(tune: LookTuning, isLong: Boolean, longStartedAt: Long, now: Long): Float {
        val widen = if (isLong && longStartedAt > 0L) ((now - longStartedAt) / 200f).coerceIn(0f, 1f) else 0f
        return Math.toRadians(tune[LookParam.PRISM_SPREAD].toDouble()).toFloat() * (1f + 0.45f * widen)
    }

    /** White light running into the glass from the edge and gathering at the nose. */
    private fun drawBeamIn(canvas: Canvas, fromX: Float, fromY: Float, toX: Float, toY: Float, alpha: Float) {
        strokePaint.shader = LinearGradient(fromX, fromY, toX, toY, withAlpha(Color.WHITE, 0), withAlpha(Color.WHITE, 255), Shader.TileMode.CLAMP)
        strokePaint.strokeWidth = density * 9f
        strokePaint.alpha = (38f * alpha).roundToInt().coerceIn(0, 255)
        canvas.drawLine(fromX, fromY, toX, toY, strokePaint)
        strokePaint.strokeWidth = density * 3.5f
        strokePaint.alpha = (70f * alpha).roundToInt().coerceIn(0, 255)
        canvas.drawLine(fromX, fromY, toX, toY, strokePaint)
        strokePaint.strokeWidth = density * 1.2f
        strokePaint.alpha = (190f * alpha).roundToInt().coerceIn(0, 255)
        canvas.drawLine(fromX, fromY, toX, toY, strokePaint)
        strokePaint.shader = null
    }

    private fun paintLens(
        canvas: Canvas,
        tune: LookTuning,
        fill: Int,
        edgeX: Float,
        inward: Float,
        center: Float,
        reach: Float,
        half: Float,
        noseShift: Float,
        now: Long,
        alpha: Float,
    ) {
        val left = min(edgeX, edgeX + inward * reach * 1.04f)
        val right = max(edgeX, edgeX + inward * reach * 1.04f)
        val top = center + min(0f, noseShift) - half * 1.04f
        val bottom = center + max(0f, noseShift) + half * 1.04f
        val programs = programs(canvas)
        if (programs != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val ok = programs.setLens(
                edgeX, center, inward, reach, half, noseShift, timeSeconds(now), density, alpha,
                tune.fraction(LookParam.PRISM_CAUSTICS), tune.fraction(LookParam.PRISM_SHINE),
                tune.fraction(LookParam.PRISM_GLASS), fill,
            )
            if (ok) {
                shaderPaint.shader = programs.lens
                shaderPaint.alpha = 255
                canvas.drawRect(left, top, right, bottom, shaderPaint)
                return
            }
        }
        buildLobeInto(path, Float.MAX_VALUE, density, edgeX, inward, center - half, center + half, center + noseShift, reach / 0.36f, 0f)
        fillPaint.color = lift(fill, 0.7f)
        fillPaint.alpha = (255f * alpha * (0.12f + 0.3f * tune.fraction(LookParam.PRISM_GLASS))).roundToInt()
        canvas.drawPath(path, fillPaint)
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = density * 1.6f
        strokePaint.alpha = (230f * alpha).roundToInt()
        canvas.drawPath(path, strokePaint)
    }

    private fun paintSpectrum(
        canvas: Canvas,
        tune: LookTuning,
        noseX: Float,
        noseY: Float,
        vx: Float,
        vy: Float,
        length: Float,
        spread: Float,
        now: Long,
        alpha: Float,
        energy: Float,
    ) {
        if (length < density || alpha <= 0.01f) return
        // Bounds of the fan: its two outer rays out to its full length.
        val c = cos(spread)
        val s = sin(spread)
        val ax = (vx * c - vy * s) * length
        val ay = (vx * s + vy * c) * length
        val bx = (vx * c + vy * s) * length
        val by = (-vx * s + vy * c) * length
        val cx = vx * length
        val cy = vy * length
        val left = min(min(noseX, noseX + cx), min(noseX + ax, noseX + bx)) - density * 4f
        val right = max(max(noseX, noseX + cx), max(noseX + ax, noseX + bx)) + density * 4f
        val top = min(min(noseY, noseY + cy), min(noseY + ay, noseY + by)) - density * 4f
        val bottom = max(max(noseY, noseY + cy), max(noseY + ay, noseY + by)) + density * 4f
        val programs = programs(canvas)
        if (programs != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val ok = programs.setSpectrum(
                noseX, noseY, vx, vy, length, spread, timeSeconds(now), density, alpha, energy,
                tune.fraction(LookParam.PRISM_SHIMMER),
            )
            if (ok) {
                shaderPaint.shader = programs.spectrum
                shaderPaint.alpha = 255
                canvas.drawRect(left, top, right, bottom, shaderPaint)
                return
            }
        }
        // Painted fallback: seven coloured wedges.
        for (i in 0 until 7) {
            val a0 = -spread + 2f * spread * i / 7f
            val a1 = -spread + 2f * spread * (i + 1) / 7f
            path.reset()
            path.moveTo(noseX, noseY)
            path.lineTo(noseX + (vx * cos(a0) - vy * sin(a0)) * length, noseY + (vx * sin(a0) + vy * cos(a0)) * length)
            path.lineTo(noseX + (vx * cos(a1) - vy * sin(a1)) * length, noseY + (vx * sin(a1) + vy * cos(a1)) * length)
            path.close()
            fillPaint.color = Color.HSVToColor(floatArrayOf(i * 300f / 6f, 0.85f, 1f))
            fillPaint.alpha = (150f * alpha).roundToInt()
            canvas.drawPath(path, fillPaint)
        }
    }

    private fun drawPrismFire(canvas: Canvas, age: Float, now: Long) {
        val tune = capTuning
        val fire = tune.fraction(LookParam.PRISM_FIRE)
        val p = (age / PRISM_FINALE_MILLIS).coerceIn(0f, 1f)
        val e = easeOut(p)
        // The rainbow leaves the glass as a beam: it travels, stretches and narrows as it fades.
        val travel = density * 180f * fire * e
        val spread = prismSpread(tune, capLong, 0L, now) * (1f - 0.55f * e * fire.coerceAtMost(1f))
        val beamX = capX + capVx * travel
        val beamY = capY + capVy * travel
        val beamLength = capLength * (1f + 1.1f * e * fire)
        paintSpectrum(canvas, tune, beamX, beamY, capVx, capVy, beamLength, spread, now, (1f - p).pow(1.3f), capEnergy + 0.5f)
        // A white-hot core racing ahead along the beam.
        val streak = (1f - p).pow(1.6f)
        if (streak > 0.02f && fire > 0f && beamLength > density) {
            strokePaint.shader = LinearGradient(
                beamX, beamY, beamX + capVx * beamLength * 0.8f, beamY + capVy * beamLength * 0.8f,
                withAlpha(Color.WHITE, (240f * streak).roundToInt()), withAlpha(Color.WHITE, 0), Shader.TileMode.CLAMP,
            )
            strokePaint.strokeWidth = density * 2.4f
            strokePaint.alpha = 255
            canvas.drawLine(beamX, beamY, beamX + capVx * beamLength * 0.8f, beamY + capVy * beamLength * 0.8f, strokePaint)
            strokePaint.shader = null
        }
        // The glass flashes and fades.
        val lensFade = (1f - age / 220f).coerceIn(0f, 1f)
        if (lensFade > 0f) {
            paintLens(canvas, tune, capFill, capEdgeX, capInward, capCenter, capReach * (1f - 0.3f * (1f - lensFade)), capHalf, capNoseShift, now, lensFade)
        }
        // A four-point glint where the light left.
        val glintAmount = tune.fraction(LookParam.PRISM_GLINT)
        val glint = sin(PI.toFloat() * (age / 280f).coerceIn(0f, 1f)).coerceAtLeast(0f) * fire.coerceIn(0f, 1f) * glintAmount
        if (glintAmount > 0f && glint > 0.01f) {
            val r = density * 22f * glint
            strokePaint.shader = null
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = density * 1.6f
            strokePaint.alpha = (255f * glint).roundToInt().coerceIn(0, 255)
            canvas.drawLine(capX - r, capY, capX + r, capY, strokePaint)
            canvas.drawLine(capX, capY - r, capX, capY + r, strokePaint)
            strokePaint.strokeWidth = density * 1f
            val d = r * 0.45f
            canvas.drawLine(capX - d, capY - d, capX + d, capY + d, strokePaint)
            canvas.drawLine(capX - d, capY + d, capX + d, capY - d, strokePaint)
            glowDot(canvas, capX, capY, density * 5f * glint, Color.WHITE, (255f * glint).roundToInt().coerceIn(0, 255))
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Up/down: Aurora, Nebula, Prism and Liquid along the edge

    private var bandProgramsTried = false
    private var bandPrograms: Any? = null
    // The swipe's direction, held through the release: the zip can overshoot the start a hair,
    // which would otherwise flip the head to the other end for a frame.
    private var bandDirection = 1f

    /**
     * The capsule looks for up/down swipes. They keep the Glow band's silhouette exactly: a
     * half-capsule hugging the edge, one width from where the swipe began to a round head a little
     * past the thumb. Only what is inside moves (curtains of light, star gas, rainbow light,
     * liquid and bubbles), so the eye reads one steady band. On release they zip into the head
     * like the Glow band.
     */
    fun drawBand(
        canvas: Canvas,
        t: LobeTargets,
        edgeX: Float,
        inward: Float,
        tailY: Float,
        tipY: Float,
        direction: Float,
        released: Boolean,
        visibility: Float,
        now: Long,
    ) {
        if (!released) bandDirection = direction
        @Suppress("NAME_SHADOWING")
        val direction = bandDirection
        if (visibility <= 0.01f) return
        val w = density * t.feel.edgeBandWidthDp * BAND_WIDTH_SCALE
        val headY = tipY + direction * w * BAND_LEAD
        // The lobe looks' dials never reach the up/down band (it keeps their defaults); only its
        // own band dials do.
        paintCapsule(canvas, t.bandLook, LookTuning(), t.tuning, t.fillColor, edgeX, inward, w, tailY, headY, direction, now, visibility, energyOf(t))
        // The arrow rides in the head, as it does in the Glow band.
        drawArrow(
            canvas, t.arrowColor, edgeX + inward * w * 0.46f, headY - direction * w * 0.5f, 0f, direction,
            visibility, (255f * visibility).roundToInt(), t.isLong, t.longStartedAtMillis, now,
        )
    }

    private fun paintCapsule(
        canvas: Canvas,
        look: BandLook,
        tune: LookTuning,
        bandTune: LookTuning,
        fill: Int,
        edgeX: Float,
        inward: Float,
        w: Float,
        tailY: Float,
        headY: Float,
        direction: Float,
        now: Long,
        alpha: Float,
        energy: Float,
    ) {
        val reach = w * 1.75f
        val left = min(edgeX, edgeX + inward * reach)
        val right = max(edgeX, edgeX + inward * reach)
        val top = min(tailY, headY) - w * 1.75f
        val bottom = max(tailY, headY) + w * 1.75f
        val programs = bandPrograms(canvas)
        if (programs != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val time = timeSeconds(now)
            val shader = when (look) {
                BandLook.AURORA -> {
                    val (hem, mid, topColor) = auroraPalette(tune, fill)
                    programs.setAurora(
                        edgeX, inward, tailY, headY, direction, w, time, density, alpha, energy,
                        tune[LookParam.AURORA_CURTAINS].toFloat(),
                        tune.fraction(LookParam.AURORA_FLOW) * bandTune.fraction(LookParam.AURORA_BAND_FLOW),
                        tune.fraction(LookParam.AURORA_SHIMMER), tune.fraction(LookParam.AURORA_SKY),
                        tune.fraction(LookParam.AURORA_GLOW) * bandTune.fraction(LookParam.AURORA_BAND_GLOW),
                        tune.fraction(LookParam.AURORA_STARS), hem, mid, topColor,
                    )
                }
                BandLook.NEBULA -> {
                    val (a, b, core) = nebulaPalette(tune, fill)
                    programs.setNebula(
                        edgeX, inward, tailY, headY, direction, w, time, density, alpha,
                        tune.fraction(LookParam.NEBULA_SWIRL), bandTune.fraction(LookParam.NEBULA_BAND_SWIRL),
                        tune.fraction(LookParam.NEBULA_CLOUDS), tune.fraction(LookParam.NEBULA_STARS),
                        tune.fraction(LookParam.NEBULA_CORE) * bandTune.fraction(LookParam.NEBULA_BAND_STAR), energy, a, b, core,
                    )
                }
                BandLook.PRISM -> programs.setPrism(
                    edgeX, inward, tailY, headY, direction, w, time, density, alpha, energy,
                    tune.fraction(LookParam.PRISM_SHIMMER), tune.fraction(LookParam.PRISM_SHINE),
                    tune.fraction(LookParam.PRISM_CAUSTICS), bandTune.fraction(LookParam.PRISM_BAND_SHIMMER),
                    bandTune.fraction(LookParam.PRISM_BAND_GLINT),
                )
                else -> programs.setLiquid(
                    edgeX, inward, tailY, headY, direction, w, time, density, alpha, energy, fill,
                    bandTune.fraction(LookParam.LIQUID_BUBBLES), bandTune.fraction(LookParam.LIQUID_MENISCUS),
                )
            }
            if (shader != null) {
                shaderPaint.shader = shader
                shaderPaint.alpha = 255
                canvas.drawRect(left, top, right, bottom, shaderPaint)
                return
            }
        }
        // Painted fallback: the Glow band's half-capsule in the look's main colour.
        val color = when (look) {
            BandLook.AURORA -> auroraPalette(tune, fill).first
            BandLook.NEBULA -> nebulaPalette(tune, fill).first
            BandLook.PRISM -> Color.WHITE
            else -> fill
        }
        fillPaint.shader = null
        fillPaint.color = color
        fillPaint.alpha = (220f * alpha).roundToInt().coerceIn(0, 255)
        canvas.drawRoundRect(edgeX - w, min(tailY, headY) - w, edgeX + w, max(tailY, headY) + w, w, w, fillPaint)
    }

    private fun bandPrograms(canvas: Canvas): BandPrograms? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !canvas.isHardwareAccelerated) return null
        if (!bandProgramsTried) {
            bandProgramsTried = true
            bandPrograms = runCatching { BandPrograms() }
                .onFailure { Log.w(TAG, "Up/down light looks fall back to painted versions", it) }
                .getOrNull()
        }
        return bandPrograms as? BandPrograms
    }

    // ---------------------------------------------------------------------------------------------
    // Shared pieces

    /** The arrow just inside the nose, with a soft glow behind it so it reads on any colour. */
    private fun drawArrowAtNose(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, reach: Float, now: Long) {
        val scale = f.visibility * f.arrowRetract
        if (scale <= 0.05f) return
        val depth = (reach - density * 12f * scale).coerceAtLeast(density * 4f * scale)
        val x = f.edgeX + f.inwardSign * depth
        val y = f.center + f.lean * f.rootHalfHeight * 0.23f
        drawArrow(canvas, t.arrowColor, x, y, f.vx, f.vy, scale, (f.alpha * f.arrowRetract).roundToInt(), t.isLong, t.longStartedAtMillis, now)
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
        val length = density * 18f * scale
        val longProgress = if (longStartedAt > 0L) ((now - longStartedAt) / 105f).coerceIn(0f, 1f) else 1f
        // A halo in the opposite brightness keeps a dark arrow readable on light and vice versa.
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

    private fun glowDot(canvas: Canvas, x: Float, y: Float, r: Float, color: Int, alpha: Int) {
        if (alpha <= 0 || r <= 0f) return
        fillPaint.shader = RadialGradient(
            x, y, r * 3.2f,
            intArrayOf(withAlpha(lift(color, 0.6f), alpha), withAlpha(color, (alpha * 0.35f).roundToInt()), withAlpha(color, 0)),
            floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(x, y, r * 3.2f, fillPaint)
        fillPaint.shader = null
    }

    private fun random(): Float {
        seed = seed xor (seed shl 13)
        seed = seed xor (seed ushr 17)
        seed = seed xor (seed shl 5)
        return ((seed ushr 8) and 0xFFFF) / 65535f
    }

    private fun sqrtSafe(x: Float): Float = kotlin.math.sqrt(x.coerceAtLeast(0f))

    private fun easeOut(x: Float): Float = 1f - (1f - x.coerceIn(0f, 1f)).pow(3)

    private fun easeIn(x: Float): Float = x.coerceIn(0f, 1f).let { it * it }

    private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private fun mixHue(from: Float, to: Float, amount: Float): Float {
        var delta = (to - from) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return ((from + delta * amount.coerceIn(0f, 1f)) % 360f + 360f) % 360f
    }

    private companion object {
        const val TAG = "GestureLightLooks"
        const val MAX_MOTES = 48
        const val LIGHT_REACH = 1.9f
        /** The capsules are a little thicker than the Glow band at the same width setting. */
        const val BAND_WIDTH_SCALE = 1.2f
        /** How far past the thumb the head runs, in band widths. */
        const val BAND_LEAD = 0.9f
        const val AURORA_BASE_HUE = 140f
        const val AURORA_SURGE_MILLIS = 420f
        const val AURORA_FINALE_MILLIS = 900f
        const val NEBULA_BASE_HUE = 312f
        const val NEBULA_CORE_DEPTH = 0.62f
        const val NEBULA_FINALE_MILLIS = 1000f
        const val NOVA_COLLAPSE_MILLIS = 150f
        const val NOVA_FLASH_MILLIS = 220f
        const val NOVA_RING_MILLIS = 760f
        const val NOVA_REMNANT_MILLIS = 850f
        const val PRISM_FINALE_MILLIS = 620f
    }
}

/** The four GPU programs; compiled on first use, Android 13 and later only. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class ShaderPrograms {
    val aurora = RuntimeShader(DOME_PRELUDE + AURORA_SKSL)
    val nebula = RuntimeShader(DOME_PRELUDE + NEBULA_SKSL)
    val lens = RuntimeShader(DOME_PRELUDE + LENS_SKSL)
    val spectrum = RuntimeShader(SPECTRUM_SKSL)

    private fun RuntimeShader.dome(edgeX: Float, center: Float, inward: Float, reach: Float, half: Float, noseShift: Float) {
        setFloatUniform("uEdge", edgeX, center)
        setFloatUniform("uInward", inward)
        setFloatUniform("uReach", reach)
        setFloatUniform("uHalf", half)
        setFloatUniform("uNoseShift", noseShift)
    }

    private fun RuntimeShader.color(name: String, color: Int) {
        setFloatUniform(name, Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f)
    }

    fun setAurora(
        edgeX: Float, center: Float, inward: Float, reach: Float, half: Float, noseShift: Float,
        vx: Float, vy: Float, time: Float, dp: Float, alpha: Float, energy: Float, curtains: Float,
        flow: Float, shimmer: Float, sky: Float, glow: Float, stars: Float, surge: Float, surgeGain: Float,
        hem: Int, mid: Int, top: Int,
    ): Boolean = runCatching {
        aurora.dome(edgeX, center, inward, reach, half, noseShift)
        aurora.setFloatUniform("uDir", vx, vy)
        aurora.setFloatUniform("uTime", time)
        aurora.setFloatUniform("uDp", dp)
        aurora.setFloatUniform("uAlpha", alpha)
        aurora.setFloatUniform("uEnergy", energy)
        aurora.setFloatUniform("uCurtains", curtains)
        aurora.setFloatUniform("uFlow", flow)
        aurora.setFloatUniform("uShimmer", shimmer)
        aurora.setFloatUniform("uSky", sky)
        aurora.setFloatUniform("uGlow", glow)
        aurora.setFloatUniform("uStars", stars)
        aurora.setFloatUniform("uSurge", surge)
        aurora.setFloatUniform("uSurgeGain", surgeGain)
        aurora.color("uHem", hem)
        aurora.color("uMid", mid)
        aurora.color("uTop", top)
    }.isSuccess

    fun setNebula(
        edgeX: Float, center: Float, inward: Float, reach: Float, half: Float, noseShift: Float,
        vx: Float, vy: Float, time: Float, dp: Float, alpha: Float, coreX: Float, coreY: Float,
        swirl: Float, clouds: Float, stars: Float, coreGlow: Float, energy: Float, collapse: Float,
        a: Int, b: Int, core: Int,
    ): Boolean = runCatching {
        nebula.dome(edgeX, center, inward, reach, half, noseShift)
        nebula.setFloatUniform("uDir", vx, vy)
        nebula.setFloatUniform("uTime", time)
        nebula.setFloatUniform("uDp", dp)
        nebula.setFloatUniform("uAlpha", alpha)
        nebula.setFloatUniform("uCore", coreX, coreY)
        nebula.setFloatUniform("uSwirl", swirl)
        nebula.setFloatUniform("uClouds", clouds)
        nebula.setFloatUniform("uStars", stars)
        nebula.setFloatUniform("uCoreGlow", coreGlow)
        nebula.setFloatUniform("uEnergy", energy)
        nebula.setFloatUniform("uCollapse", collapse)
        nebula.color("uColA", a)
        nebula.color("uColB", b)
        nebula.color("uColC", core)
    }.isSuccess

    fun setLens(
        edgeX: Float, center: Float, inward: Float, reach: Float, half: Float, noseShift: Float,
        time: Float, dp: Float, alpha: Float, caustics: Float, shine: Float, tint: Float, tintColor: Int,
    ): Boolean = runCatching {
        lens.dome(edgeX, center, inward, reach, half, noseShift)
        lens.setFloatUniform("uTime", time)
        lens.setFloatUniform("uDp", dp)
        lens.setFloatUniform("uAlpha", alpha)
        lens.setFloatUniform("uCaustics", caustics)
        lens.setFloatUniform("uShine", shine)
        lens.setFloatUniform("uTint", tint)
        lens.color("uTintColor", tintColor)
    }.isSuccess

    fun setSpectrum(
        noseX: Float, noseY: Float, vx: Float, vy: Float, length: Float, spread: Float, time: Float,
        dp: Float, alpha: Float, energy: Float, shimmer: Float,
    ): Boolean = runCatching {
        spectrum.setFloatUniform("uNose", noseX, noseY)
        spectrum.setFloatUniform("uDir", vx, vy)
        spectrum.setFloatUniform("uLen", length)
        spectrum.setFloatUniform("uSpread", spread)
        spectrum.setFloatUniform("uTime", time)
        spectrum.setFloatUniform("uDp", dp)
        spectrum.setFloatUniform("uAlpha", alpha)
        spectrum.setFloatUniform("uEnergy", energy)
        spectrum.setFloatUniform("uShimmer", shimmer)
    }.isSuccess
}

/** Shared by the dome programs: noise, and coordinates across the lobe (r is 1 on its outline). */
private const val DOME_PRELUDE = """
uniform float2 uEdge;
uniform float uInward;
uniform float uReach;
uniform float uHalf;
uniform float uNoseShift;

float hash21(float2 p) {
    p = fract(p * float2(234.34, 435.345));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    // Corners go through floor before hashing so neighbouring cells hash the same number; the
    // GPU compiler rewriting (i + 1) * k left hard steps along cell edges (see ShowpieceLobeLooks).
    float a = hash21(floor(i + float2(0.5, 0.5)));
    float b = hash21(floor(i + float2(1.5, 0.5)));
    float c = hash21(floor(i + float2(0.5, 1.5)));
    float d = hash21(floor(i + float2(1.5, 1.5)));
    // Quintic easing: smooth enough that stretched cells never show their edges.
    float2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * vnoise(p);
        // Each layer turned against the last, so no grid shows through.
        p = float2(0.8 * p.x - 0.6 * p.y, 0.6 * p.x + 0.8 * p.y) * 2.03 + float2(17.1, 9.2);
        a *= 0.5;
    }
    return v;
}

// Three turned layers: for broad, slow shapes where the fine fourth layer isn't seen.
float fbm3(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        v += a * vnoise(p);
        p = float2(0.8 * p.x - 0.6 * p.y, 0.6 * p.x + 0.8 * p.y) * 2.03 + float2(17.1, 9.2);
        a *= 0.5;
    }
    return v / 0.875;
}

// Two straight layers: the aurora's slow hem and folds.
float fbmS2(float2 p) {
    return (vnoise(p) * 0.5 + vnoise(p * 2.03 + float2(17.1, 9.2)) * 0.25) / 0.75;
}

// Straight layers: keeps streaks lined up with the swipe (the aurora's rays).
float fbmS(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * vnoise(p);
        p = p * 2.03 + float2(17.1, 9.2);
        a *= 0.5;
    }
    return v;
}

float3 dome(float2 fc) {
    float2 rel = fc - uEdge;
    float along = rel.x * uInward;
    float x = along / max(uReach, 1.0);
    float across = rel.y - uNoseShift * clamp(x, 0.0, 1.0);
    float y = across / max(uHalf, 1.0);
    return float3(x, y, length(float2(x, y)));
}
"""

private const val AURORA_SKSL = """
uniform float2 uDir;
uniform float uTime;
uniform float uDp;
uniform float uAlpha;
uniform float uEnergy;
uniform float uCurtains;
uniform float uFlow;
uniform float uShimmer;
uniform float uSky;
uniform float uGlow;
uniform float uStars;
uniform float uSurge;
uniform float uSurgeGain;
uniform half3 uHem;
uniform half3 uMid;
uniform half3 uTop;

half4 main(float2 fc) {
    float2 rel = fc - uEdge;
    float along = rel.x * uInward;
    float reach = max(uReach, 1.0);
    if (along < -uDp * 2.0) {
        return half4(0.0);
    }
    float across = rel.y - uNoseShift * clamp(along / reach, 0.0, 1.0);
    float an = across / max(uHalf, 1.0);
    // A long, low band of light along the edge that swells into a deep bulge at the thumb.
    float bulge = exp(-an * an * 1.5);
    float span = 1.0 - smoothstep(1.1, 2.3, abs(an));
    float prof = reach * (0.14 + 0.86 * bulge) * span;
    if (span <= 0.0) {
        return half4(0.0);
    }
    float x = along / max(prof, 1.0);
    // Past the curtain's glow nothing is drawn.
    if (x > 2.0) {
        return half4(0.0);
    }
    float2 p = rel / uDp;
    float2 perp = float2(-uDir.y, uDir.x);
    float y = dot(p, perp) / 40.0;
    float t = uTime * uFlow;
    float body = (1.0 - smoothstep(0.7, 1.3, x)) * span * smoothstep(-0.02, 0.12, along / reach);
    float3 light = float3(0.0);
    float glowSum = 0.0;
    for (int i = 0; i < 2; i++) {
        float fi = float(i);
        // Waves travel along each hem, so the curtain ripples like the real thing.
        float hem = 0.9 - 0.24 * fi
            + 0.07 * sin(y * (1.2 + 0.4 * fi) - t * (1.0 + 0.3 * fi) + fi * 2.1)
            + 0.04 * sin(y * 3.1 + t * 0.7 + fi)
            + 0.1 * (fbmS2(float2(y * 1.0 + fi * 7.0, t * 0.12 + fi)) - 0.5);
        float dist = hem - x;
        float cut = smoothstep(-0.07, 0.025, dist);
        float tail = exp(-max(dist, 0.0) * (1.7 + 0.7 * fi));
        float ys = y + 0.05 * sin(dist * 5.0 + t * 0.9 + fi);
        float n = fbmS(float2(ys * uCurtains * 1.7 + fi * 9.0, dist * 1.1 - t * 0.32));
        float flicker = vnoise(float2(y * uCurtains * 1.6 + fi * 3.0, uTime * (1.2 + 2.0 * uShimmer)));
        float rays = smoothstep(0.15, 0.9, n) * (0.65 + 0.35 * flicker);
        rays = mix(0.85, rays, clamp(0.25 + uShimmer * 0.5, 0.0, 1.0));
        float fold = 0.45 + 0.55 * smoothstep(0.2, 0.8, fbmS2(float2(y * 0.8 + fi * 3.0 - t * 0.25, t * 0.15)));
        float pulse = 0.8 + 0.2 * sin(y * 0.9 - t * 1.6 + fi * 1.4);
        float hemGlow = exp(-pow(dist / 0.06, 2.0));
        float intensity = cut * fold * pulse * (tail * rays * 1.2 + hemGlow * 0.65) * (1.0 - 0.35 * fi);
        float3 c = mix(float3(uHem), float3(uMid), smoothstep(0.05, 0.3, dist));
        c = mix(c, float3(uTop), smoothstep(0.25, 0.8, dist));
        c = mix(c, float3(1.0), hemGlow * 0.2);
        light += c * intensity;
        glowSum += intensity;
    }
    float surge = uSurge >= 0.0 ? exp(-pow((x - uSurge) / 0.12, 2.0)) * 0.9 * span * uSurgeGain : 0.0;
    light = light * (1.15 + 0.55 * uEnergy) + float3(uHem) * surge * (0.3 + 0.7 * glowSum);
    light *= body;
    float3 sky = mix(float3(0.012, 0.018, 0.06), float3(0.05, 0.035, 0.13), clamp(x, 0.0, 1.0));
    float2 sp = p / 6.0 + float2(t * 0.012, 0.0);
    float2 cell = floor(sp);
    float rnd = hash21(cell);
    float2 off = float2(hash21(cell + 3.1), hash21(cell + 7.7)) - 0.5;
    float sd = length(fract(sp) - 0.5 - off * 0.6);
    float twinkle = 0.45 + 0.55 * sin(uTime * (1.5 + 4.0 * rnd) + rnd * 40.0);
    float star = step(1.0 - 0.28 * uStars, rnd) * smoothstep(0.11, 0.0, sd) * twinkle * (1.0 - clamp(glowSum, 0.0, 1.0));
    // Light spilling past the curtain onto the screen: soft, and fading well before the bounds.
    float beyond = max(x - 0.85, 0.0);
    float spill = exp(-beyond * beyond * (6.0 - 4.0 * uGlow)) * (1.0 - body) * span * uGlow * 0.42
        * smoothstep(-0.02, 0.12, along / reach) * (0.5 + 0.5 * bulge);
    float lightI = clamp(max(light.r, max(light.g, light.b)), 0.0, 1.0);
    float a = body * max(uSky, lightI * 0.92) + spill * 0.35;
    float3 col = (sky + float3(star)) * uSky * body + light + float3(uHem) * spill * (0.6 + 0.4 * uEnergy);
    col = 1.0 - exp(-col * 1.35);
    return half4(half3(col * uAlpha), half(clamp(a, 0.0, 1.0) * uAlpha));
}
"""

private const val NEBULA_SKSL = """
uniform float2 uDir;
uniform float uTime;
uniform float uDp;
uniform float uAlpha;
uniform float2 uCore;
uniform float uSwirl;
uniform float uClouds;
uniform float uStars;
uniform float uCoreGlow;
uniform float uEnergy;
uniform float uCollapse;
uniform half3 uColA;
uniform half3 uColB;
uniform half3 uColC;

float starLayer(float2 p, float amount, float t) {
    float2 cell = floor(p);
    float rnd = hash21(cell);
    float2 off = float2(hash21(cell + 1.7), hash21(cell + 5.3)) - 0.5;
    float2 lp = fract(p) - 0.5 - off * 0.7;
    float dd = length(lp);
    float on = step(1.0 - amount, rnd);
    float tw = 0.6 + 0.4 * sin(t * (1.0 + 3.0 * rnd) + rnd * 50.0);
    float core = smoothstep(0.1, 0.0, dd);
    float flare = step(0.93, rnd) * (exp(-abs(lp.x) * 70.0) + exp(-abs(lp.y) * 70.0)) * exp(-dd * 9.0) * 0.6;
    return on * (core + flare) * tw;
}

half4 main(float2 fc) {
    float shrink = max(1.0 - 0.94 * uCollapse, 0.04);  // below zero the cloud grows: the remnant
    float2 q = uCore + (fc - uCore) / shrink;
    float3 d = dome(q);
    if (d.x < -0.02 || d.z > 1.4) {
        return half4(0.0);
    }
    float r = d.z;
    float body = 1.0 - smoothstep(0.7, 1.0, r);
    float rim = exp(-pow((r - 0.95) / 0.03, 2.0)) * step(0.0, d.x) * 0.06;
    float haze = (1.0 - smoothstep(0.85, 1.4, r)) * (1.0 - body) * step(0.0, d.x);
    float2 pc = (q - uCore) / uDp;
    float rad = length(pc);
    // A fixed spiral twist plus a slow turn of the whole cloud: no winding up over time.
    float ang = 3.4 / (1.0 + rad * 0.04) + uTime * uSwirl * 0.18;
    float cs = cos(ang);
    float sn = sin(ang);
    float2 pr = float2(cs * pc.x - sn * pc.y, sn * pc.x + cs * pc.y) / 36.0 + uDir * uTime * 0.02;
    float tw = uTime * (0.03 + 0.05 * uSwirl);
    float2 w = float2(fbm3(pr + float2(0.0, tw)), fbm3(pr + float2(5.2, 1.3) - tw * 0.8));
    float n = fbm(pr * 1.3 + w * 1.7);
    float n2 = fbm3(pr * 2.6 - w * 1.6 + 11.0);
    float gas = (smoothstep(0.18, 1.0, n) * 0.85 + 0.15 * n) * uClouds;
    float dust = smoothstep(0.45, 0.9, n2) * 0.5;
    float3 nebula = mix(float3(uColA), float3(uColB), smoothstep(0.25, 0.8, n2));
    float3 col = float3(0.01, 0.012, 0.03) + nebula * gas * 1.35 * (1.0 - dust);
    float coreR = 7.0 + 6.0 * uEnergy + 30.0 * uCollapse;
    float core = exp(-rad * rad / (2.0 * coreR * coreR)) * uCoreGlow;
    float halo = exp(-rad / (26.0 + 14.0 * uEnergy)) * uCoreGlow * 0.35;
    col += float3(uColC) * (core * (0.9 + 2.5 * uCollapse) + halo) + float3(1.0) * pow(core, 4.0) * (0.35 + 2.0 * uCollapse);
    float s = starLayer(pr * 5.0 + 3.0, 0.12 * uStars, uTime) + starLayer(pr * 11.0 + 17.0, 0.2 * uStars, uTime * 1.3) * 0.6;
    col += float3(s) * (1.0 - gas * 0.6);
    col = 1.0 - exp(-col * 1.25);
    float3 rimCol = float3(uColA) * 0.9 + float3(uColB) * 0.3;
    float3 hazeCol = mix(float3(uColA), float3(uColB), 0.35) * haze * 0.35;
    float a = clamp(body * 0.97 + rim * 0.6 + haze * 0.2, 0.0, 1.0);
    return half4(half3((col * body + rimCol * rim + hazeCol) * uAlpha), half(a * uAlpha));
}
"""

private const val LENS_SKSL = """
uniform float uTime;
uniform float uDp;
uniform float uAlpha;
uniform float uCaustics;
uniform float uShine;
uniform float uTint;
uniform half3 uTintColor;

float3 spectrum(float x) {
    x = clamp(x, 0.0, 1.0) * 0.83;
    return clamp(float3(abs(x * 6.0 - 3.0) - 1.0, 2.0 - abs(x * 6.0 - 2.0), 2.0 - abs(x * 6.0 - 4.0)), 0.0, 1.0);
}

half4 main(float2 fc) {
    float3 d = dome(fc);
    if (d.x < -0.02) {
        return half4(0.0);
    }
    float r = d.z;
    float body = 1.0 - smoothstep(0.9, 1.0, r);
    float fres = pow(clamp(r, 0.0, 1.0), 4.0);
    // Light through moving water: a classic caustic network from iterated, smooth sine warps.
    float2 p = (fc - uEdge) / uDp / 16.0 - 250.0;
    float2 wi = p;
    float acc = 1.0;
    for (int n = 0; n < 4; n++) {
        float tt = uTime * 0.35 * (1.0 - 3.5 / float(n + 1));
        wi = p + float2(cos(tt - wi.x) + sin(tt + wi.y), sin(tt - wi.y) + cos(tt + wi.x));
        acc += 1.0 / length(float2(p.x / (sin(wi.x + tt) / 0.005), p.y / (cos(wi.y + tt) / 0.005)));
    }
    acc /= 4.0;
    acc = 1.17 - pow(acc, 1.4);
    float c = clamp(pow(abs(acc), 8.0), 0.0, 1.5) * uCaustics * 0.8 * smoothstep(1.0, 0.35, r);
    float2 hq = (d.xy - float2(0.45, -0.42)) * float2(3.2, 5.5);
    float hl = exp(-dot(hq, hq)) * uShine;
    float band = exp(-pow((r - 0.9) / 0.05, 2.0));
    float lip = exp(-pow((r - 0.975) / 0.02, 2.0)) * uShine * step(0.0, d.x);
    float hueAt = 0.5 + 0.5 * sin(atan(d.y, max(d.x, 0.001)) * 2.0 + uTime * 0.6);
    float3 fringe = spectrum(hueAt);
    float3 col = float3(uTintColor) * (0.1 + 0.25 * uTint) * body
        + float3(1.0) * (fres * 0.45 + hl * 0.7 + c * 0.8) * body
        + fringe * lip * 0.9
        - float3(0.25) * band * body;
    float a = clamp(body * (0.08 + 0.35 * uTint + fres * 0.45 + hl * 0.5 + c * 0.35 + band * 0.35) + lip * 0.85, 0.0, 1.0);
    col = max(col, float3(0.0));
    return half4(half3(col * uAlpha), half(a * uAlpha));
}
"""

private const val SPECTRUM_SKSL = """
uniform float2 uNose;
uniform float2 uDir;
uniform float uLen;
uniform float uSpread;
uniform float uTime;
uniform float uDp;
uniform float uAlpha;
uniform float uEnergy;
uniform float uShimmer;

float3 spectrum(float x) {
    x = clamp(x, 0.0, 1.0) * 0.83;
    return clamp(float3(abs(x * 6.0 - 3.0) - 1.0, 2.0 - abs(x * 6.0 - 2.0), 2.0 - abs(x * 6.0 - 4.0)), 0.0, 1.0);
}

half4 main(float2 fc) {
    float2 v = fc - uNose;
    float along = dot(v, uDir);
    if (along <= 0.0) {
        return half4(0.0);
    }
    float2 perp = float2(-uDir.y, uDir.x);
    float side = dot(v, perp);
    float ang = atan(side, along);
    float u = ang / max(uSpread, 0.001);
    float inside = 1.0 - smoothstep(0.78, 1.0, abs(u));
    float l = along / max(uLen, 1.0);
    float fade = (1.0 - smoothstep(0.45, 1.0, l)) * smoothstep(0.0, 0.06, l);
    float3 spec = spectrum(0.5 + 0.5 * u);
    // A soft shimmer running out along the beam, and a brighter core toward its middle.
    float shimmer = 1.0 + 0.12 * uShimmer * sin(along / uDp * 0.18 - uTime * 7.0);
    float core = 0.75 + 0.25 * (1.0 - abs(u));
    float intensity = inside * fade * shimmer * core * (0.8 + 0.4 * uEnergy);
    float throat = exp(-l * 14.0) * inside;
    float3 col = spec * intensity + float3(1.0) * throat * 0.6;
    float a = clamp(intensity * 0.75 + throat * 0.4, 0.0, 1.0);
    return half4(half3(col * uAlpha), half(a * uAlpha));
}
"""

/** The up/down programs; compiled on first use, separately from the lobe ones. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class BandPrograms {
    private val aurora = RuntimeShader(NOISE_PRELUDE + CAPSULE_UNIFORMS + AURORA_CAPSULE_SKSL)
    private val nebula = RuntimeShader(NOISE_PRELUDE + CAPSULE_UNIFORMS + NEBULA_CAPSULE_SKSL)
    private val prism = RuntimeShader(NOISE_PRELUDE + CAPSULE_UNIFORMS + PRISM_CAPSULE_SKSL)
    private val liquid = RuntimeShader(NOISE_PRELUDE + CAPSULE_UNIFORMS + LIQUID_CAPSULE_SKSL)

    private fun RuntimeShader.capsule(
        edgeX: Float, inward: Float, tail: Float, head: Float, direction: Float, width: Float,
        time: Float, dp: Float, alpha: Float, energy: Float,
    ) {
        setFloatUniform("uEdgeX", edgeX)
        setFloatUniform("uInward", inward)
        setFloatUniform("uTail", tail)
        setFloatUniform("uHead", head)
        setFloatUniform("uDir", direction)
        setFloatUniform("uW", width)
        setFloatUniform("uTime", time)
        setFloatUniform("uDp", dp)
        setFloatUniform("uAlpha", alpha)
        setFloatUniform("uEnergy", energy)
    }

    private fun RuntimeShader.color(name: String, color: Int) {
        setFloatUniform(name, Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f)
    }

    fun setAurora(
        edgeX: Float, inward: Float, tail: Float, head: Float, direction: Float, width: Float, time: Float,
        dp: Float, alpha: Float, energy: Float, curtains: Float, flow: Float, shimmer: Float, sky: Float,
        glow: Float, stars: Float, hem: Int, mid: Int, top: Int,
    ): Shader? = runCatching {
        aurora.capsule(edgeX, inward, tail, head, direction, width, time, dp, alpha, energy)
        aurora.setFloatUniform("uCurtains", curtains)
        aurora.setFloatUniform("uFlow", flow)
        aurora.setFloatUniform("uShimmer", shimmer)
        aurora.setFloatUniform("uSky", sky)
        aurora.setFloatUniform("uGlow", glow)
        aurora.setFloatUniform("uStars", stars)
        aurora.color("uHem", hem)
        aurora.color("uMid", mid)
        aurora.color("uTop", top)
        aurora
    }.getOrNull()

    fun setNebula(
        edgeX: Float, inward: Float, tail: Float, head: Float, direction: Float, width: Float, time: Float,
        dp: Float, alpha: Float, swirl: Float, flowRate: Float, clouds: Float, stars: Float, coreGlow: Float,
        energy: Float, a: Int, b: Int, core: Int,
    ): Shader? = runCatching {
        nebula.capsule(edgeX, inward, tail, head, direction, width, time, dp, alpha, energy)
        nebula.setFloatUniform("uSwirl", swirl)
        nebula.setFloatUniform("uFlowRate", flowRate)
        nebula.setFloatUniform("uClouds", clouds)
        nebula.setFloatUniform("uStars", stars)
        nebula.setFloatUniform("uCoreGlow", coreGlow)
        nebula.color("uColA", a)
        nebula.color("uColB", b)
        nebula.color("uColC", core)
        nebula
    }.getOrNull()

    fun setPrism(
        edgeX: Float, inward: Float, tail: Float, head: Float, direction: Float, width: Float, time: Float,
        dp: Float, alpha: Float, energy: Float, shimmer: Float, shine: Float, caustics: Float,
        stream: Float, glint: Float,
    ): Shader? = runCatching {
        prism.capsule(edgeX, inward, tail, head, direction, width, time, dp, alpha, energy)
        prism.setFloatUniform("uShimmer", shimmer)
        prism.setFloatUniform("uShine", shine)
        prism.setFloatUniform("uCaustics", caustics)
        prism.setFloatUniform("uStream", stream)
        prism.setFloatUniform("uGlint", glint)
        prism
    }.getOrNull()

    fun setLiquid(
        edgeX: Float, inward: Float, tail: Float, head: Float, direction: Float, width: Float, time: Float,
        dp: Float, alpha: Float, energy: Float, liquidColor: Int, bubbles: Float, meniscus: Float,
    ): Shader? = runCatching {
        liquid.capsule(edgeX, inward, tail, head, direction, width, time, dp, alpha, energy)
        liquid.color("uLiquid", liquidColor)
        liquid.setFloatUniform("uBubbles", bubbles)
        liquid.setFloatUniform("uMeniscus", meniscus)
        liquid
    }.getOrNull()
}

/** Noise and colour helpers for the up/down programs (no uniforms, so none go unused). */
private const val NOISE_PRELUDE = """
float hash21(float2 p) {
    p = fract(p * float2(234.34, 435.345));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    // Corners go through floor before hashing so neighbouring cells hash the same number; the
    // GPU compiler rewriting (i + 1) * k left hard steps along cell edges (see ShowpieceLobeLooks).
    float a = hash21(floor(i + float2(0.5, 0.5)));
    float b = hash21(floor(i + float2(1.5, 0.5)));
    float c = hash21(floor(i + float2(0.5, 1.5)));
    float d = hash21(floor(i + float2(1.5, 1.5)));
    float2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * vnoise(p);
        p = float2(0.8 * p.x - 0.6 * p.y, 0.6 * p.x + 0.8 * p.y) * 2.03 + float2(17.1, 9.2);
        a *= 0.5;
    }
    return v;
}

float fbm3(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        v += a * vnoise(p);
        p = float2(0.8 * p.x - 0.6 * p.y, 0.6 * p.x + 0.8 * p.y) * 2.03 + float2(17.1, 9.2);
        a *= 0.5;
    }
    return v / 0.875;
}

float fbmS(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * vnoise(p);
        p = p * 2.03 + float2(17.1, 9.2);
        a *= 0.5;
    }
    return v;
}

float fbmS2(float2 p) {
    return (vnoise(p) * 0.5 + vnoise(p * 2.03 + float2(17.1, 9.2)) * 0.25) / 0.75;
}

float3 spectrum(float x) {
    x = clamp(x, 0.0, 1.0) * 0.83;
    return clamp(float3(abs(x * 6.0 - 3.0) - 1.0, 2.0 - abs(x * 6.0 - 2.0), 2.0 - abs(x * 6.0 - 4.0)), 0.0, 1.0);
}
"""

/**
 * Shared by the capsule programs. [capsule] gives, for a pixel, its distance from the edge line
 * between the tail and the head in band widths (1 on the outline) and how far along it is.
 */
private const val CAPSULE_UNIFORMS = """
uniform float uEdgeX;
uniform float uInward;
uniform float uTail;
uniform float uHead;
uniform float uDir;
uniform float uW;
uniform float uTime;
uniform float uDp;
uniform float uAlpha;
uniform float uEnergy;

float3 capsule(float2 fc) {
    float across = (fc.x - uEdgeX) * uInward;
    float lo = min(uTail, uHead);
    float hi = max(uTail, uHead);
    float cy = clamp(fc.y, lo, hi);
    float d = length(float2(across, fc.y - cy)) / uW;
    float s = clamp((fc.y - uTail) * uDir / max(hi - lo, 1.0), 0.0, 1.0);
    return float3(across, d, s);
}

float capsuleBody(float d) {
    float aa = uDp * 1.2 / uW;
    return 1.0 - smoothstep(1.0 - aa, 1.0, d);
}
"""

/** Curtains of northern light inside the band, with a wavy glowing hem that runs your way. */
private const val AURORA_CAPSULE_SKSL = """
uniform float uCurtains;
uniform float uFlow;
uniform float uShimmer;
uniform float uSky;
uniform float uGlow;
uniform float uStars;
uniform half3 uHem;
uniform half3 uMid;
uniform half3 uTop;

half4 main(float2 fc) {
    float3 c3 = capsule(fc);
    float across = c3.x;
    float d = c3.y;
    if (d > 1.75) {
        return half4(0.0);
    }
    float body = capsuleBody(d);
    float t = uTime * uFlow;
    float y = fc.y / uDp;
    // The hem: a bright, softly waving line of light just inside the outline.
    float hem = 0.8 + 0.06 * sin(y * 0.085 - t * 2.4 * uDir) + 0.05 * (fbmS2(float2(y * 0.03 - t * 0.35 * uDir, t * 0.2)) - 0.5);
    float dist = hem - d;
    // Rays hang from the hem toward the edge and stream along the band.
    float n = fbmS(float2(y * 0.3 * (uCurtains / 5.0) - t * 1.4 * uDir, d * 1.3 + t * 0.1));
    float flicker = vnoise(float2(y * 0.12, uTime * (1.5 + 2.0 * uShimmer)));
    float rays = smoothstep(0.25, 0.85, n) * (0.65 + 0.35 * flicker);
    rays = mix(0.8, rays, clamp(0.3 + uShimmer * 0.5, 0.0, 1.0));
    float fall = exp(-max(dist, 0.0) * 2.1);
    float hemGlow = exp(-pow(dist / 0.07, 2.0));
    float inside = smoothstep(-0.08, 0.02, dist);
    float intensity = inside * (fall * rays * 1.15 + hemGlow * 0.75) * (1.1 + 0.5 * uEnergy);
    float3 c = mix(float3(uHem), float3(uMid), smoothstep(0.03, 0.3, dist));
    c = mix(c, float3(uTop), smoothstep(0.25, 0.75, dist));
    c = mix(c, float3(1.0), hemGlow * 0.2);
    float3 light = c * intensity * body;
    float3 sky = mix(float3(0.05, 0.035, 0.13), float3(0.012, 0.018, 0.06), clamp(d, 0.0, 1.0));
    float2 sp = float2(across, fc.y) / uDp / 6.0 + float2(0.0, t * 0.6 * uDir);
    float2 cell = floor(sp);
    float rnd = hash21(cell);
    float2 off = float2(hash21(cell + 3.1), hash21(cell + 7.7)) - 0.5;
    float sd = length(fract(sp) - 0.5 - off * 0.6);
    float twinkle = 0.45 + 0.55 * sin(uTime * (1.5 + 4.0 * rnd) + rnd * 40.0);
    float star = step(1.0 - 0.28 * uStars, rnd) * smoothstep(0.11, 0.0, sd) * twinkle * (1.0 - clamp(intensity, 0.0, 1.0)) * body;
    // An even glow all along the outline, never changing its shape.
    float glow = (1.0 - smoothstep(1.0, 1.1 + 0.55 * uGlow, d)) * (1.0 - body) * uGlow * 0.55;
    float lightI = clamp(max(light.r, max(light.g, light.b)), 0.0, 1.0);
    float a = body * max(uSky, lightI * 0.92) + glow * 0.45;
    float3 col = sky * uSky * body + float3(star) * uSky + light + float3(uHem) * glow;
    col = 1.0 - exp(-col * 1.35);
    return half4(half3(col * uAlpha), half(clamp(a, 0.0, 1.0) * uAlpha));
}
"""

/** Star gas flowing through the band toward a bright star in its head. */
private const val NEBULA_CAPSULE_SKSL = """
uniform float uSwirl;
uniform float uFlowRate;
uniform float uClouds;
uniform float uStars;
uniform float uCoreGlow;
uniform half3 uColA;
uniform half3 uColB;
uniform half3 uColC;

float starLayer(float2 p, float amount, float t) {
    float2 cell = floor(p);
    float rnd = hash21(cell);
    float2 off = float2(hash21(cell + 1.7), hash21(cell + 5.3)) - 0.5;
    float2 lp = fract(p) - 0.5 - off * 0.7;
    float dd = length(lp);
    float on = step(1.0 - amount, rnd);
    float tw = 0.6 + 0.4 * sin(t * (1.0 + 3.0 * rnd) + rnd * 50.0);
    float core = smoothstep(0.1, 0.0, dd);
    float flare = step(0.93, rnd) * (exp(-abs(lp.x) * 70.0) + exp(-abs(lp.y) * 70.0)) * exp(-dd * 9.0) * 0.6;
    return on * (core + flare) * tw;
}

half4 main(float2 fc) {
    float3 c3 = capsule(fc);
    float across = c3.x;
    float d = c3.y;
    if (d > 1.6) {
        return half4(0.0);
    }
    float body = capsuleBody(d);
    // Flow (uFlowRate) slows both the stream and the churn; at 0 the gas stands still.
    float flow = uTime * uFlowRate * (8.0 + 22.0 * uSwirl) * uDir;
    float2 pr = float2(across / uDp, fc.y / uDp - flow) / 24.0;
    float tw = uTime * uFlowRate * 0.06;
    float2 w = float2(fbm3(pr + float2(0.0, tw)), fbm3(pr + float2(5.2, 1.3) - tw));
    float n = fbm(pr * 1.1 + w * 1.2);
    float n2 = fbm3(pr * 2.2 - w * 1.2 + 11.0);
    float gas = (smoothstep(0.15, 1.0, n) * 0.85 + 0.15 * n) * uClouds;
    float dust = smoothstep(0.5, 0.95, n2) * 0.4;
    float3 neb = mix(float3(uColA), float3(uColB), smoothstep(0.25, 0.8, n2));
    float3 col = float3(0.01, 0.012, 0.03) + neb * gas * 1.35 * (1.0 - dust);
    float2 hp = float2(across - uW * 0.46, fc.y - (uHead - uDir * uW * 0.5)) / uDp;
    float rad = length(hp);
    float coreR = 5.0 + 4.0 * uEnergy;
    float core = exp(-rad * rad / (2.0 * coreR * coreR)) * uCoreGlow;
    float halo = exp(-rad / 14.0) * uCoreGlow * 0.4;
    col += float3(uColC) * (core * 0.9 + halo) + float3(1.0) * pow(core, 4.0) * 0.45;
    float s = starLayer(pr * 5.0 + 3.0, 0.12 * uStars, uTime) + starLayer(pr * 11.0 + 17.0, 0.2 * uStars, uTime * 1.3) * 0.6;
    col += float3(s) * (1.0 - gas * 0.6);
    col = 1.0 - exp(-col * 1.25);
    float rim = exp(-pow((d - 0.965) / 0.03, 2.0)) * 0.5;
    float glow = (1.0 - smoothstep(1.0, 1.5, d)) * (1.0 - body);
    float3 glowCol = mix(float3(uColA), float3(uColB), 0.35);
    float a = clamp(body * 0.97 + glow * 0.3, 0.0, 1.0);
    float3 outCol = col * body + glowCol * (rim * body + glow * 0.4);
    return half4(half3(outCol * uAlpha), half(a * uAlpha));
}
"""

/** A glass band with rainbow light flowing through it toward the head. */
private const val PRISM_CAPSULE_SKSL = """
uniform float uShimmer;
uniform float uShine;
uniform float uCaustics;
uniform float uStream;
uniform float uGlint;

half4 main(float2 fc) {
    float3 c3 = capsule(fc);
    float across = c3.x;
    float d = c3.y;
    if (d > 1.5) {
        return half4(0.0);
    }
    float body = capsuleBody(d);
    // Bands of the spectrum stream along the glass toward the head.
    // Swings smoothly through the spectrum and back, so no band ever jumps from violet to red.
    float st = uTime * uStream;
    float phase = (fc.y * uDir) / (uW * 7.0) - st * 0.3 + d * 0.1;
    float3 spec = spectrum(0.5 + 0.5 * sin(phase * 6.2832));
    // Clear glass in the middle; the rainbow gathers toward the rim, where the glass bends light most.
    float refract = smoothstep(0.35, 0.97, d);
    float shimmer = 1.0 + 0.12 * uShimmer * sin(fc.y / uDp * 0.12 - st * 5.0 * uDir);
    float caustic = 1.0 + 0.3 * uCaustics * (fbm3(float2(across / uDp * 0.07, fc.y / uDp * 0.05 - st * 0.6 * uDir)) - 0.5);
    float3 glass = float3(0.62, 0.72, 0.8) * 0.16;
    float3 col = glass + spec * refract * shimmer * caustic * (0.75 + 0.35 * uEnergy);
    float rim = exp(-pow((d - 0.955) / 0.025, 2.0)) * uShine;
    float streak = exp(-pow((d - 0.42) / 0.05, 2.0)) * 0.3;
    float2 hp = float2(across - uW * 0.46, fc.y - (uHead - uDir * uW * 0.5)) / uDp;
    float glint = exp(-dot(hp, hp) / 30.0) * (0.7 + 0.4 * uEnergy) * uGlint;
    col += float3(1.0) * (rim * 0.8 + streak + glint);
    float glow = (1.0 - smoothstep(1.0, 1.4, d)) * (1.0 - body);
    float a = clamp(body * (0.42 + 0.45 * refract) + (rim + glint) * 0.5 + glow * 0.22, 0.0, 1.0);
    float3 outCol = col * body + spec * glow * 0.3;
    return half4(half3(outCol * uAlpha), half(a * uAlpha));
}
"""

/** A glass band of liquid in your colour, bubbles streaming toward a bright meniscus at the head. */
private const val LIQUID_CAPSULE_SKSL = """
uniform half3 uLiquid;
uniform float uBubbles;
uniform float uMeniscus;

half4 main(float2 fc) {
    float3 c3 = capsule(fc);
    float across = c3.x;
    float d = c3.y;
    if (d > 1.5) {
        return half4(0.0);
    }
    float body = capsuleBody(d);
    float3 liquid = float3(uLiquid);
    // Deeper at the edge, lighter where the glass is thinnest.
    float3 col = liquid * (0.55 + 0.45 * smoothstep(0.1, 0.9, d)) + liquid * 0.15 * (1.0 - d);
    // Light drifting softly through the liquid.
    float ripple = fbm3(float2(across / uDp * 0.08, fc.y / uDp * 0.05 - uTime * 0.8 * uDir)) - 0.5;
    col += float3(0.14) * ripple * (1.0 - d * 0.5);
    // Bubbles rising toward the head.
    float2 q = float2(across / uDp, (fc.y * uDir) / uDp - uTime * (30.0 + 25.0 * uEnergy)) / 11.0;
    float2 cell = floor(q);
    float rnd = hash21(cell);
    float2 center = float2(0.25 + 0.5 * hash21(cell + 2.3), 0.5);
    float r = 0.1 + 0.18 * hash21(cell + 5.9);
    float bd = length(fract(q) - center);
    // Bubbles sets how many cells hold one (22% at 100%), none at 0.
    float bubble = step(0.001, uBubbles) * step(1.0 - 0.22 * uBubbles, rnd) * smoothstep(0.85, 0.2, d)
        * (smoothstep(r + 0.04, r, bd) - smoothstep(r - 0.02, r - 0.08, bd) * 0.7);
    col += float3(1.0) * bubble * 0.55;
    // The glass: a bright rim and a highlight running its length.
    float rim = exp(-pow((d - 0.955) / 0.025, 2.0)) * 0.7;
    float streak = exp(-pow((d - 0.5) / 0.06, 2.0)) * 0.28;
    // A bright meniscus curving around the head.
    float headSide = step(0.0, (fc.y - uHead) * uDir);
    float meniscus = exp(-pow((d - 0.88) / 0.05, 2.0)) * headSide * 0.6 * uMeniscus;
    col += float3(1.0) * (rim + streak + meniscus);
    float glow = (1.0 - smoothstep(1.0, 1.45, d)) * (1.0 - body);
    float a = clamp(body * 0.94 + glow * 0.35, 0.0, 1.0);
    float3 outCol = col * body + liquid * glow * 0.5;
    return half4(half3(outCol * uAlpha), half(a * uAlpha));
}
"""
