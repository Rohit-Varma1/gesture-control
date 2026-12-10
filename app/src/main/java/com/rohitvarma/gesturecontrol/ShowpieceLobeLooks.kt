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
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The showpiece looks, each rendered per pixel on the GPU (AGSL, Android 13 and later):
 *
 * - Liquid chrome: a drop of liquid metal is drawn out of a pool at the edge on a pinching neck,
 *   reflecting a photo studio (sky, horizon, softboxes) that slides over it as it moves. It
 *   wobbles on soft springs and ripples when yanked; letting go, the edge slurps it back in.
 * - Obsidian and Satin: the Classic lobe's exact outline as a rounded solid (the shader rebuilds
 *   its height from the outline's own curves), in piano-black glass over a slow molten glow, or
 *   satin whose sheen follows the curve and the tilt.
 *
 * Nothing is thrown off at the end. Before Android 13, or if a program fails to compile, a plain
 * painted version is drawn.
 */
internal class ShowpieceLooks(private val density: Float) {
    private enum class Finale { CHROME }

    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    /** The lobe view's width; set on each draw. */
    var viewWidth = Float.MAX_VALUE

    private var programsTried = false
    private var programs: Any? = null

    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private var finale: Finale? = null
    private var finaleStartedAt = 0L
    private var capTuning = LookTuning()
    private var capArrow = Color.WHITE
    private var capLong = false
    private var capVx = 1f
    private var capVy = 0f
    private var fresh = true

    // Where the look is anchored on the edge, held through the release.
    private var anchorX = 0f
    private var anchorY = 0f
    private var inward = 1f

    fun reset() {
        finale = null
        fresh = true
    }

    fun draw(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        if (t.live && finale != null) finale = null
        when (t.look) {
            LobeLook.CHROME -> drawChrome(canvas, t, f, now)
            else -> Unit
        }
    }

    fun finaleActive(now: Long): Boolean {
        val kind = finale ?: return false
        val age = now - finaleStartedAt
        val alive = when (kind) {
            Finale.CHROME -> age < CHROME_FINALE_MILLIS * finishOf(LookParam.CHROME_FINISH)
        }
        if (!alive) finale = null
        return alive
    }

    fun drawFinale(canvas: Canvas, now: Long) {
        val age = (now - finaleStartedAt).toFloat()
        when (finale) {
            Finale.CHROME -> drawChromeRelease(canvas, age, now)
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

    private fun programs(canvas: Canvas): ShowpiecePrograms? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !canvas.isHardwareAccelerated) return null
        if (!programsTried) {
            programsTried = true
            programs = runCatching { ShowpiecePrograms() }
                .onFailure { Log.w(TAG, "Showpiece looks fall back to painted versions", it) }
                .getOrNull()
        }
        return programs as? ShowpiecePrograms
    }

    // ---------------------------------------------------------------------------------------------
    // Liquid chrome

    private val dropX = FeedbackSpring()
    private val dropY = FeedbackSpring()
    private val squashX = FeedbackSpring()
    private val squashY = FeedbackSpring()
    private val envX = FeedbackSpring()
    private val envY = FeedbackSpring()
    private var dropR = 0f
    private var poolGrow = 0f
    private var agitation = 0f
    private var ripplePhase = 0f
    private var lastDropVx = 0f
    private var lastDropVy = 0f
    private var chromeTime = 0f

    /**
     * A drop of liquid metal drawn out of a pool at the edge. It rides a soft spring, stretches
     * along its motion and jiggles when it stops; a sudden pull sends ripples over it.
     */
    private fun drawChrome(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        val tune = t.tuning
        if (!t.live && f.succeeded) {
            if (f.justReleased) startFinale(Finale.CHROME, t, f, now)
            return
        }
        val reach = reach(f)
        val grow = smooth(f.shapeDepth / (density * FULL_AT_DP))
        dropR = (density * 19f + reach * 0.11f) * tune.fraction(LookParam.CHROME_SIZE) * (0.45f + 0.55f * grow)
        poolGrow = grow
        anchorX = f.edgeX
        anchorY = f.center
        inward = f.inwardSign
        val along = max(reach * 0.95f, dropR * 1.5f)
        if (fresh) {
            dropX.snapTo(f.edgeX + f.inwardSign * dropR * 0.4f)
            dropY.snapTo(f.center)
            squashX.snapTo(0f)
            squashY.snapTo(0f)
            envX.snapTo(0f)
            envY.snapTo(0f)
            agitation = 0f
            lastDropVx = 0f
            lastDropVy = 0f
            fresh = false
        }
        val k = t.feel.stiffnessScale
        val wobble = tune.fraction(LookParam.CHROME_WOBBLE).coerceIn(0f, 2f)
        val damping = (0.9f - 0.22f * wobble).coerceIn(0.4f, 0.95f)
        dropX.step(f.edgeX + f.vx * along, 300f * k, damping, frameSeconds)
        dropY.step(f.center + f.vy * along, 300f * k, damping, frameSeconds)
        stepChromeMotion(tune, frameSeconds)
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        paintChrome(canvas, tune, dropX.value, dropY.value, dropR, 1f, alpha)
        drawArrow(
            canvas, t.arrowColor, dropX.value, dropY.value, f.vx, f.vy, f.visibility * f.arrowRetract,
            (255f * alpha * f.arrowRetract).roundToInt(), t.isLong, t.longStartedAtMillis, now,
        )
    }

    /** Released: the edge draws the drop back into its pool (Draw back), which then sinks away. */
    private fun drawChromeRelease(canvas: Canvas, elapsed: Float, now: Long) {
        val tune = capTuning
        val finish = finishOf(LookParam.CHROME_FINISH)
        val dt = frameSeconds / finish
        val p = (elapsed / finish / CHROME_FINALE_MILLIS).coerceIn(0f, 1f)
        val back = tune.fraction(LookParam.CHROME_RETURN).coerceIn(0f, 1f)
        if (back > 0f) {
            val homeX = anchorX + inward * dropR * 0.3f
            val targetX = dropX.value + (homeX - dropX.value) * back
            val targetY = dropY.value + (anchorY - dropY.value) * back
            dropX.step(targetX, 260f, 0.62f, dt)
            dropY.step(targetY, 260f, 0.62f, dt)
        }
        stepChromeMotion(tune, dt)
        val home = hypot(dropX.value - anchorX, dropY.value - anchorY) / max(dropR * 3f, 1f)
        // The drop melts into the pool as it arrives, and the pool sinks into the edge last.
        val merge = back * (1f - home.coerceIn(0f, 1f))
        val radius = dropR * (1f - 0.55f * merge * smooth(p / 0.6f))
        val sink = 1f - smooth((p - 0.4f) / 0.5f)
        val fade = 1f - smooth((p - 0.65f) / 0.35f)
        paintChrome(canvas, tune, dropX.value, dropY.value, radius * (0.4f + 0.6f * sink), sink, fade)
        val arrowFade = (1f - elapsed / finish / 160f).coerceIn(0f, 1f)
        if (arrowFade > 0f) {
            drawArrow(canvas, capArrow, dropX.value, dropY.value, capVx, capVy, arrowFade, (255f * arrowFade).roundToInt(), capLong, 0L, now)
        }
    }

    /** Squash and stretch, the reflections sliding over it, and ripples from sudden pulls. */
    private fun stepChromeMotion(tune: LookTuning, dt: Float) {
        if (dt <= 0f) return
        chromeTime += dt
        val wobble = tune.fraction(LookParam.CHROME_WOBBLE).coerceIn(0f, 2f)
        val speed = density * 2600f
        squashX.step((dropX.velocity / speed).coerceIn(-0.4f, 0.4f) * wobble, 170f, 0.32f, dt)
        squashY.step((dropY.velocity / speed).coerceIn(-0.4f, 0.4f) * wobble, 170f, 0.32f, dt)
        envX.step((-dropX.velocity / (density * 4000f)).coerceIn(-0.45f, 0.45f), 120f, 0.7f, dt)
        envY.step((-dropY.velocity / (density * 4000f)).coerceIn(-0.45f, 0.45f), 120f, 0.7f, dt)
        val jerk = hypot(dropX.velocity - lastDropVx, dropY.velocity - lastDropVy) / (density * 60f)
        lastDropVx = dropX.velocity
        lastDropVy = dropY.velocity
        agitation = max(agitation * exp(-dt * 3.2f), jerk.coerceIn(0f, 1f))
        ripplePhase += dt * 14f
    }

    private fun paintChrome(
        canvas: Canvas,
        tune: LookTuning,
        cx: Float,
        cy: Float,
        radius: Float,
        pool: Float,
        alpha: Float,
    ) {
        if (alpha <= 0.01f || radius < density * 2f) return
        val poolHalf = radius * 1.5f * (0.5f + 0.5f * poolGrow) * pool
        val poolDepth = radius * 0.45f * poolGrow * pool
        val hue = tune[LookParam.CHROME_HUE].toFloat()
        val tint = Color.HSVToColor(floatArrayOf(hue, 0.55f, 1f))
        val left = min(anchorX - density * 4f, cx - radius * 1.6f) - density * 10f
        val right = max(anchorX + density * 4f, cx + radius * 1.6f) + density * 10f
        val top = min(anchorY - poolHalf, cy - radius * 1.6f) - density * 8f
        val bottom = max(anchorY + poolHalf, cy + radius * 1.6f) + density * 16f
        val programs = programs(canvas)
        if (programs != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val drift = sin(chromeTime * 0.45f) * 0.06f
            programs.setChrome(
                anchorX, inward, anchorY, poolHalf, poolDepth, cx, cy, radius, squashX.value, squashY.value,
                tune.fraction(LookParam.CHROME_NECK), radius * 0.9f, envX.value + drift, envY.value,
                tint, tune.fraction(LookParam.CHROME_TINT), tune.fraction(LookParam.CHROME_LIGHTS),
                agitation * tune.fraction(LookParam.CHROME_RIPPLES), ripplePhase, density, alpha,
            )
            shaderPaint.shader = programs.chrome
            shaderPaint.alpha = 255
            canvas.drawRect(left, top, right, bottom, shaderPaint)
            shaderPaint.shader = null
            return
        }
        // Painted fallback: a polished steel ball with a horizon line.
        val a255 = (255f * alpha).roundToInt().coerceIn(0, 255)
        fillPaint.shader = LinearGradient(
            cx, cy - radius, cx, cy + radius,
            intArrayOf(Color.rgb(235, 238, 245), Color.rgb(150, 155, 165), Color.rgb(30, 30, 32), Color.rgb(90, 88, 86)),
            floatArrayOf(0f, 0.48f, 0.52f, 1f), Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = a255
        canvas.drawCircle(cx, cy, radius, fillPaint)
        fillPaint.shader = null
    }

    // ---------------------------------------------------------------------------------------------
    // Obsidian and Satin

    private val matTiltX = FeedbackSpring()
    private val matTiltY = FeedbackSpring()
    private var matLastNoseX = Float.NaN
    private var matLastNoseY = Float.NaN
    private var matFlow = 0f

    /**
     * Paints Obsidian or Satin inside [path], the Classic outline described by [o]. The shader
     * rebuilds a rounded surface from the outline's curves, so rims, reflections and sheen follow
     * its real shape. Moving the lobe tilts the light and drifts Obsidian's glow; letting go plays
     * each look's release as the lobe sinks.
     */
    fun drawMaterial(canvas: Canvas, path: Path, t: LobeTargets, f: LobeView.DomeFrame, o: LobeOutline, now: Long) {
        val tune = t.tuning
        val depth = abs(o.noseX - f.edgeX)
        if (depth < density) return
        if (t.live && fresh) {
            matTiltX.snapTo(0f)
            matTiltY.snapTo(0f)
            matLastNoseX = o.noseX
            matLastNoseY = o.noseY
            fresh = false
        }
        val dt = frameSeconds.coerceAtLeast(1e-4f)
        val vx = if (matLastNoseX.isNaN()) 0f else (o.noseX - matLastNoseX) * f.inwardSign / dt
        val vy = if (matLastNoseY.isNaN()) 0f else (o.noseY - matLastNoseY) / dt
        matLastNoseX = o.noseX
        matLastNoseY = o.noseY
        val response = if (t.look == LobeLook.SATIN) tune.fraction(LookParam.SATIN_TILT).coerceIn(0f, 2f) else 1f
        matTiltX.step(((vy / (density * 900f)).coerceIn(-0.8f, 0.8f) + f.lean * 0.3f) * response, 90f, 0.55f, frameSeconds)
        matTiltY.step((vx / (density * 900f)).coerceIn(-0.8f, 0.8f) * response, 90f, 0.55f, frameSeconds)
        val flow = when (t.look) {
            LobeLook.OBSIDIAN -> tune.fraction(LookParam.OBSIDIAN_FLOW)
            LobeLook.SATIN -> tune.fraction(LookParam.SATIN_FOLDS).coerceAtMost(1f)
            else -> 1f
        }
        matFlow += frameSeconds * flow
        val end = if (t.live) 0f else (1f - f.retract).coerceIn(0f, 1f)
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        val programs = programs(canvas)
        if (programs != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = programs.setMaterial(
                t.look, tune, f.edgeX, f.inwardSign, o, depth, density, alpha, end,
                matTiltX.value, matTiltY.value, matFlow,
                cueOf(t, f, depth, o.noseY, (o.lower - o.upper) / 2f),
            )
            if (shader != null) {
                shaderPaint.shader = shader
                shaderPaint.alpha = 255
                canvas.drawPath(path, shaderPaint)
                shaderPaint.shader = null
                return
            }
        }
        val (near, far) = when (t.look) {
            LobeLook.OBSIDIAN -> Color.rgb(8, 8, 12) to Color.rgb(120, 40, 10)
            else -> Color.rgb(40, 6, 18) to Color.rgb(170, 90, 120)
        }
        fillPaint.shader = LinearGradient(f.edgeX, o.upper, f.edgeX, o.lower, far, near, Shader.TileMode.CLAMP)
        fillPaint.alpha = (255f * alpha).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
    }

    // ---------------------------------------------------------------------------------------------
    // Direction chevron (Obsidian, Satin)

    private var cuePhase = 0f

    /**
     * The Direction chevron for this frame: its style, strength, the swipe's direction in inward
     * units (x away from the edge, y down), and its tip a little behind the nose on that line.
     * Flowing chevrons travel faster on a Long swipe; Pressed and Glow show a second one.
     */
    private fun cueOf(t: LobeTargets, f: LobeView.DomeFrame, depth: Float, noseY: Float, half: Float): ShowpieceCue {
        val tune = t.tuning
        val speed = tune.fraction(LookParam.CUE_SPEED) * if (t.isLong) 2f else 1f
        cuePhase = (cuePhase + frameSeconds * 5f * speed) % 6283.1853f
        var dx = (f.vx * f.inwardSign).coerceAtLeast(0.2f)
        var dy = f.vy
        val length = hypot(dx, dy)
        dx /= length
        dy /= length
        val back = depth * 0.42f
        return ShowpieceCue(
            style = tune[LookParam.CUE_CHEVRON].toFloat(),
            strength = tune.fraction(LookParam.CUE_STRENGTH),
            dirX = dx,
            dirY = dy,
            apexU = depth - dx * back,
            apexY = noseY - dy * back,
            long = if (t.isLong) 1f else 0f,
            phase = cuePhase,
            span = minOf(half * 0.75f, depth * 0.75f).coerceAtLeast(density * 8f),
            dp = density,
        )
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

    private companion object {
        const val TAG = "GestureShowpieceLooks"
        const val REACH = 0.92f
        const val FULL_AT_DP = 70f
        const val CHROME_FINALE_MILLIS = 650L
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class ShowpiecePrograms {
    val chrome = RuntimeShader(CHROME_SKSL)

    val obsidian = RuntimeShader(SHOWPIECE_NOISE + DOME_PRELUDE + CUE_PRELUDE + DOME_SHADING + OBSIDIAN_SKSL)
    val satin = RuntimeShader(SHOWPIECE_NOISE + DOME_PRELUDE + CUE_PRELUDE + DOME_SHADING + SATIN_SKSL)

    fun setMaterial(
        look: LobeLook, tune: LookTuning, edgeX: Float, inward: Float, o: LobeOutline, depth: Float, dp: Float,
        alpha: Float, end: Float, tiltX: Float, tiltY: Float, flow: Float, cue: ShowpieceCue,
    ): Shader? = runCatching {
        val shader = when (look) {
            LobeLook.OBSIDIAN -> obsidian.apply {
                color("uEmber", Color.HSVToColor(floatArrayOf(tune[LookParam.OBSIDIAN_HUE].toFloat(), 0.95f, 1f)))
                maybe("uGlow", tune.fraction(LookParam.OBSIDIAN_GLOW))
                maybe("uShine", tune.fraction(LookParam.OBSIDIAN_SHINE))
                maybe("uCool", tune.fraction(LookParam.OBSIDIAN_COOL))
            }
            LobeLook.SATIN -> satin.apply {
                val shade = tune.fraction(LookParam.SATIN_SHADE).coerceIn(0.05f, 1f)
                color("uColor", Color.HSVToColor(floatArrayOf(tune[LookParam.SATIN_HUE].toFloat(), 0.85f, shade)))
                maybe("uSheen", tune.fraction(LookParam.SATIN_SHEEN))
                maybe("uFolds", tune.fraction(LookParam.SATIN_FOLDS))
                maybe("uSweep", tune.fraction(LookParam.SATIN_SWEEP))
            }
            else -> return@runCatching null
        }
        shader.maybe("uEdgeX", edgeX)
        shader.maybe("uInward", inward)
        shader.maybe("uUpper", o.upper)
        shader.maybe("uLower", o.lower)
        shader.maybe("uNoseY", o.noseY)
        shader.maybe("uDepth", depth)
        shader.maybe("uUpH", o.upperHandle)
        shader.maybe("uLoH", o.lowerHandle)
        shader.maybe("uUpC", o.noseUpperU, o.noseUpperY)
        shader.maybe("uLoC", o.noseLowerU, o.noseLowerY)
        shader.cue(cue)
        shader.maybe("uDp", dp)
        shader.maybe("uAlpha", alpha)
        shader.maybe("uEnd", end)
        shader.maybe("uTilt", tiltX, tiltY)
        shader.maybe("uFlow", flow)
        shader
    }.getOrNull()

    // A uniform the program doesn't read may be compiled away, so each is set on its own.
    private fun RuntimeShader.maybe(name: String, vararg values: Float) {
        runCatching { setFloatUniform(name, values) }
    }

    private fun RuntimeShader.color(name: String, color: Int) {
        maybe(name, Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f)
    }

    private fun RuntimeShader.cue(cue: ShowpieceCue) {
        maybe("uCue", cue.style)
        maybe("uCueStrength", cue.strength)
        maybe("uCueDir", cue.dirX, cue.dirY)
        maybe("uCueApex", cue.apexU, cue.apexY)
        maybe("uCueLong", cue.long)
        maybe("uCuePhase", cue.phase)
        maybe("uCueSpan", cue.span)
        maybe("uCueDp", cue.dp)
    }

    fun setChrome(
        edgeX: Float, inward: Float, anchorY: Float, poolHalf: Float, poolDepth: Float, dropX: Float, dropY: Float,
        dropR: Float, squashX: Float, squashY: Float, neck: Float, smooth: Float, envX: Float, envY: Float,
        tint: Int, tintAmount: Float, lights: Float, ripple: Float, ripplePhase: Float, dp: Float, alpha: Float,
    ) = chrome.run {
        setFloatUniform("uEdgeX", edgeX)
        setFloatUniform("uInward", inward)
        setFloatUniform("uAnchorY", anchorY)
        setFloatUniform("uPool", poolDepth.coerceAtLeast(0.5f), poolHalf.coerceAtLeast(0.5f))
        setFloatUniform("uDrop", dropX, dropY)
        setFloatUniform("uDropR", dropR)
        setFloatUniform("uSquash", squashX, squashY)
        setFloatUniform("uNeck", neck)
        setFloatUniform("uK", smooth)
        setFloatUniform("uEnv", envX, envY)
        setFloatUniform("uTint", Color.red(tint) / 255f, Color.green(tint) / 255f, Color.blue(tint) / 255f)
        setFloatUniform("uTintAmt", tintAmount)
        setFloatUniform("uLights", lights)
        setFloatUniform("uRipple", ripple)
        setFloatUniform("uRipplePhase", ripplePhase)
        setFloatUniform("uDp", dp)
        setFloatUniform("uAlpha", alpha)
    }
}

/** One frame's Direction chevron, in inward units: x away from the edge, y down the screen. */
private class ShowpieceCue(
    val style: Float,
    val strength: Float,
    val dirX: Float,
    val dirY: Float,
    val apexU: Float,
    val apexY: Float,
    val long: Float,
    val phase: Float,
    val span: Float,
    val dp: Float,
)

internal const val SHOWPIECE_NOISE = """
float hash21(float2 p) {
    p = fract(p * float2(234.34, 435.345));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

float vnoise(float2 p) {
    // Each corner goes through floor before it is hashed, so this cell and its neighbour hash
    // the very same number. The hash is chaotic: when the compiler rewrote (i + 1) * k as
    // i * k + k, the rounding gave each side of a cell edge a different value and the noise
    // showed hard steps along its cell edges.
    float2 i = floor(p);
    float2 f = clamp(p - i, 0.0, 1.0);
    float a = hash21(floor(i + float2(0.5, 0.5)));
    float b = hash21(floor(i + float2(1.5, 0.5)));
    float c = hash21(floor(i + float2(0.5, 1.5)));
    float d = hash21(floor(i + float2(1.5, 1.5)));
    float2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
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
"""

private const val CHROME_SKSL = """
uniform float uEdgeX;
uniform float uInward;
uniform float uAnchorY;
uniform float2 uPool;
uniform float2 uDrop;
uniform float uDropR;
uniform float2 uSquash;
uniform float uNeck;
uniform float uK;
uniform float2 uEnv;
uniform float3 uTint;
uniform float uTintAmt;
uniform float uLights;
uniform float uRipple;
uniform float uRipplePhase;
uniform float uDp;
uniform float uAlpha;

float smin(float a, float b, float k) {
    float h = max(k - abs(a - b), 0.0) / k;
    return min(a, b) - h * h * k * 0.25;
}

float ellipse(float2 p, float2 r) {
    return (length(p / r) - 1.0) * min(r.x, r.y);
}

// The metal's outline: a pool at the edge, a drop, and a neck between them pinched in its middle.
float shape(float2 fc) {
    float pool = ellipse(float2((fc.x - uEdgeX) * uInward, fc.y - uAnchorY), uPool);
    float s = pool;
    if (uNeck > 0.0) {
        float2 a = float2(uEdgeX - uInward * 4.0 * uDp, uAnchorY);
        float2 ba = uDrop - a;
        float l2 = dot(ba, ba) + 0.001;
        float h = clamp(dot(fc - a, ba) / l2, 0.0, 1.0);
        float pinch = clamp(sqrt(l2) / (uDropR * 4.5), 0.0, 1.0);
        float r = (mix(uPool.y * 0.45, uDropR * 0.6, h) - pinch * uDropR * 0.3 * sin(3.14159 * h)) * uNeck;
        s = smin(s, length(fc - a - ba * h) - max(r, 0.5), uK);
    }
    float sq = length(uSquash);
    float2 dir = sq > 0.0001 ? uSquash / sq : float2(1.0, 0.0);
    float2 d = fc - uDrop;
    float2 local = float2(dot(d, dir), -d.x * dir.y + d.y * dir.x);
    float drop = ellipse(local, float2(uDropR * (1.0 + sq), uDropR / (1.0 + sq * 0.7)));
    return smin(s, drop, uK);
}

half4 main(float2 fc) {
    float s = shape(fc);
    float shadowS = shape(fc - float2(0.0, 3.0 * uDp));
    float shadow = (1.0 - smoothstep(-6.0 * uDp, 10.0 * uDp, shadowS)) * 0.35;
    if (s > 1.0) return half4(0.0, 0.0, 0.0, half(shadow * uAlpha));

    float e = 0.75;
    float2 grad = float2(shape(fc + float2(e, 0.0)) - shape(fc - float2(e, 0.0)),
        shape(fc + float2(0.0, e)) - shape(fc - float2(0.0, e)));
    grad /= max(length(grad), 0.0001);
    // A rounded profile: steep at the rim, flat on top, so the drop reads as a sphere.
    float t = clamp(-s / (uDropR * 0.95), 0.002, 1.0);
    float slope = (1.0 - t) / sqrt(1.0 - (1.0 - t) * (1.0 - t));
    float3 n = float3(grad * slope, 1.0);
    if (uRipple > 0.0) {
        float2 rd = fc - uDrop;
        float dist = length(rd) / uDp;
        float w = sin(dist * 0.55 - uRipplePhase) * uRipple * 0.35 * exp(-dist / 40.0);
        n.xy += w * rd / max(dist * uDp, 1.0);
    }
    n = normalize(n);
    // Reflected view ray, turned as the metal moves so the studio slides over it.
    float3 r = float3(2.0 * n.z * n.x + uEnv.x, 2.0 * n.z * n.y + uEnv.y, 2.0 * n.z * n.z - 1.0);
    float up = -r.y;
    float3 sky = mix(float3(0.55, 0.6, 0.68), float3(0.95, 0.97, 1.0), smoothstep(0.0, 0.9, up));
    float3 ground = mix(float3(0.10, 0.09, 0.085), float3(0.30, 0.28, 0.26), smoothstep(0.05, 1.0, -up));
    float3 env = mix(ground, sky, smoothstep(-0.04, 0.04, up));
    env = mix(env, float3(0.12, 0.12, 0.13), smoothstep(0.35, 1.0, r.z) * 0.55);
    float box1 = (1.0 - smoothstep(0.1, 0.18, abs(r.x + 0.45))) * (1.0 - smoothstep(0.12, 0.22, abs(r.y + 0.55)));
    float box2 = (1.0 - smoothstep(0.03, 0.08, abs(r.x - 0.62))) * (1.0 - smoothstep(0.4, 0.55, abs(r.y + 0.1)));
    env += (box1 * 1.4 + box2 * 0.9) * uLights;
    float3 col = env * mix(float3(1.0), uTint, uTintAmt);
    col += pow(1.0 - n.z, 3.0) * 0.15;
    col = clamp(col, 0.0, 1.0);
    float cov = clamp(0.5 - s, 0.0, 1.0);
    float a = cov + shadow * (1.0 - cov);
    return half4(half3(col * cov * uAlpha), half(a * uAlpha));
}
"""

private const val DOME_PRELUDE = """
uniform float uEdgeX;
uniform float uInward;
uniform float uUpper;
uniform float uLower;
uniform float uNoseY;
uniform float uDepth;
uniform float uUpH;
uniform float uLoH;
uniform float2 uUpC;
uniform float2 uLoC;
uniform float uDp;
uniform float uAlpha;
uniform float uEnd;
uniform float2 uTilt;
uniform float uFlow;

float bezY(float p0, float p1, float p2, float p3, float t) {
    float m = 1.0 - t;
    return m * m * m * p0 + 3.0 * m * m * t * p1 + 3.0 * m * t * t * p2 + t * t * t * p3;
}

// The lobe as a rounded solid, from the Classic outline's own curves (round or pointed by
// Direction). For any column the upper curve gives its top and the lower curve its bottom,
// each found by bisecting the curve along the inward axis; the surface rises like a pillow
// between them and falls toward the nose.
float domeH(float2 q) {
    float D = max(uDepth, 1.0);
    float x = clamp(q.x, 0.0, D);
    float lo = 0.0;
    float hi = 1.0;
    for (int k = 0; k < 12; k++) {
        float m = 0.5 * (lo + hi);
        if (bezY(0.0, 0.0, uUpC.x, D, m) < x) { lo = m; } else { hi = m; }
    }
    float top = bezY(uUpper, uUpper + uUpH, uUpC.y, uNoseY, 0.5 * (lo + hi));
    lo = 0.0;
    hi = 1.0;
    for (int k = 0; k < 12; k++) {
        float m = 0.5 * (lo + hi);
        if (bezY(D, uLoC.x, 0.0, 0.0, m) > x) { lo = m; } else { hi = m; }
    }
    float bottom = bezY(uNoseY, uLoC.y, uLower - uLoH, uLower, 0.5 * (lo + hi));
    float rowHalf = max((bottom - top) * 0.5, 0.001);
    float sv = (q.y - (bottom + top) * 0.5) / rowHalf;
    float s = x / D;
    return sqrt(max(0.0, 1.0 - sv * sv)) * sqrt(max(0.0, 1.0 - pow(s, 2.2))) * D * 0.8;
}

// Position along the inward axis (0 at the edge) and down the screen.
float2 domeLocal(float2 fc) { return float2((fc.x - uEdgeX) * uInward, fc.y); }
"""

private const val DOME_SHADING = """
// The surface's normal, with any pressed Direction chevron cut into it.
float surfH(float2 q) { return domeH(q) + cueGroove(q); }

float3 domeNormal(float2 q) {
    float gx = surfH(q + float2(1.0, 0.0)) - surfH(q - float2(1.0, 0.0));
    float gy = surfH(q + float2(0.0, 1.0)) - surfH(q - float2(0.0, 1.0));
    return normalize(float3(-gx * 0.5, -gy * 0.5, 1.0));
}

// A photo studio: a graded sky with a crisp horizon over a dark floor, a darker patch facing
// the viewer, and three softboxes.
float3 studio(float3 r, float lights) {
    float up = -r.y;
    float3 sky = mix(float3(0.42, 0.46, 0.54), float3(0.92, 0.95, 1.0), smoothstep(0.05, 0.85, up));
    float3 ground = mix(float3(0.05, 0.05, 0.055), float3(0.22, 0.21, 0.2), smoothstep(0.1, 1.0, -up));
    float3 env = mix(ground, sky, smoothstep(-0.02, 0.02, up));
    env = mix(env, float3(0.16, 0.16, 0.18), smoothstep(0.55, 1.0, r.z) * 0.4);
    float b1 = (1.0 - smoothstep(0.08, 0.14, abs(r.x + 0.5))) * (1.0 - smoothstep(0.25, 0.35, abs(r.y + 0.45)));
    float b2 = (1.0 - smoothstep(0.03, 0.06, abs(r.x - 0.55))) * (1.0 - smoothstep(0.35, 0.5, abs(r.y + 0.2)));
    float b3 = (1.0 - smoothstep(0.02, 0.05, abs(r.y + 0.8))) * (1.0 - smoothstep(0.3, 0.5, abs(r.x)));
    return env + (b1 * 1.3 + b2 * 0.9 + b3 * 0.6) * lights;
}

float3 reflected(float3 n) { return float3(2.0 * n.z * n.x, 2.0 * n.z * n.y, 2.0 * n.z * n.z - 1.0); }
"""

private const val CUE_PRELUDE = """
uniform float uCue;
uniform float uCueStrength;
uniform float2 uCueDir;
uniform float2 uCueApex;
uniform float uCueLong;
uniform float uCuePhase;
uniform float uCueSpan;
uniform float uCueDp;

// Across a chevron pointing along uCueDir with its tip at uCueApex: x is 0 on its two arms and
// negative ahead of it, y how far from its middle line.
float2 cueFrame(float2 q) {
    float2 r = q - uCueApex;
    float along = dot(r, uCueDir);
    float perp = abs(dot(r, float2(-uCueDir.y, uCueDir.x)));
    return float2(along + perp * 0.75, perp);
}

float cueArms(float perp) { return 1.0 - smoothstep(uCueSpan * 0.55, uCueSpan, perp); }

// One soft chevron line, and a second just behind it on a Long swipe.
float cueBand(float2 q, float width) {
    float2 c = cueFrame(q);
    float w = width * uCueDp;
    float k = c.x / w;
    float b = exp(-k * k);
    if (uCueLong > 0.5) {
        float k2 = (c.x + 10.0 * uCueDp) / w;
        b = max(b, exp(-k2 * k2));
    }
    return b * cueArms(c.y);
}

bool cueIs(float style) { return abs(uCue - style) < 0.5; }

// Pressed: a groove cut into the surface, in pixels of height.
float cueGroove(float2 q) { return cueIs(1.0) ? -cueBand(q, 3.2) * uCueStrength * 5.0 * uCueDp : 0.0; }

// Flowing: chevron waves of light travelling the swipe's way.
float cueFlow(float2 q) {
    if (!cueIs(2.0)) return 0.0;
    float2 c = cueFrame(q);
    // Wide, soft waves: a few broad bands of light, never fine stripes.
    float wave = 0.5 + 0.5 * cos(c.x / (28.0 * uCueDp) * 6.28318 - uCuePhase);
    return wave * wave * cueArms(c.y) * uCueStrength;
}

// Glow: a chevron of light inside the material.
float cueGlow(float2 q) { return cueIs(3.0) ? cueBand(q, 4.5) * uCueStrength : 0.0; }
"""

private const val OBSIDIAN_SKSL = """
uniform float3 uEmber;
uniform float uGlow;
uniform float uShine;
uniform float uCool;

half4 main(float2 fc) {
    float2 q = domeLocal(fc);
    float3 n = domeNormal(q);
    float deep = domeH(q) / max(uDepth * 0.8, 1.0);
    float D = uDepth / uDp;
    float2 p = float2(q.x / uDp, (q.y - uNoseY) / uDp);
    // A pool of molten light deep inside under the thumb, slow soft streaks drifting through it,
    // breathing gently; letting go it cools as the glass sinks (Cool on release).
    float px = (p.x - D * 0.55) / (D * 0.42);
    float py = p.y / (D * 0.65);
    float pool = exp(-(px * px + py * py));
    float streak = smoothstep(0.3, 0.85, fbm3(float2(p.x * 0.025 + uFlow * 0.08, p.y * 0.07 - uFlow * 0.05)));
    float core = pool * (0.4 + 0.6 * streak) * deep * uGlow * (0.88 + 0.12 * sin(uFlow * 1.3)) * (1.0 - uCool * uEnd);
    // Direction: the glow pulses forward in chevrons, or burns as a chevron of its own.
    if (cueIs(2.0)) core *= 0.45 + 1.1 * cueFlow(q);
    core += cueGlow(q) * deep * 0.9 * (1.0 - uCool * uEnd);
    // Pressed: black glass hardly reflects, so light the groove's edges in the glow's colour.
    float pressed = cueIs(1.0) ? cueBand(q, 2.0) * uCueStrength : 0.0;
    float3 ember = uEmber * core * 0.9 + mix(uEmber, float3(1.0, 0.85, 0.6), 0.6) * pow(max(core, 0.0), 2.5) * 0.45;
    // Polished black glass: the studio shows faintly face-on and strongly at the rim.
    float3 rv = reflected(n) + float3(uTilt.x * 0.4, uTilt.y * 0.4, 0.0);
    float fres = (0.06 + 0.6 * pow(1.0 - n.z, 3.0)) * uShine;
    float3 col = float3(0.012, 0.012, 0.018) + ember * (1.0 - clamp(fres, 0.0, 1.0)) + studio(rv, 1.0) * fres;
    col += mix(uEmber, float3(1.0), 0.5) * pressed * 0.45 * (1.0 - uCool * uEnd);
    col = clamp(col, 0.0, 1.0);
    return half4(half3(col * uAlpha), half(uAlpha));
}
"""

private const val SATIN_SKSL = """
uniform float3 uColor;
uniform float uSheen;
uniform float uFolds;
uniform float uSweep;

half4 main(float2 fc) {
    float2 q = domeLocal(fc);
    float3 n = domeNormal(q);
    float2 p = float2(q.x / uDp, (q.y - uNoseY) / uDp);
    // A couple of soft folds running out from the edge, drifting slowly.
    float fold = sin(p.y * 0.075 + sin(p.x * 0.04 + uFlow * 0.7) * 0.9 + uFlow * 0.5);
    n.y += fold * 0.18 * uFolds;
    n.x += sin(p.x * 0.05 - uFlow * 0.4) * 0.06 * uFolds;
    n = normalize(n);
    // Threads run along the edge, so the sheen is a long soft band that slides as the light tilts.
    float3 l = normalize(float3(-0.45 + uTilt.x * 0.6, -0.55 + uTilt.y * 0.4, 0.7));
    float3 h = normalize(l + float3(0.0, 0.0, 1.0));
    float ndh = dot(n, h);
    float tdh = h.y - n.y * ndh;
    float sheen = pow(sqrt(max(0.0, 1.0 - tdh * tdh)), 18.0) * pow(max(ndh, 0.0), 2.0);
    // Direction: the sheen gathers into chevrons travelling the swipe's way.
    if (cueIs(2.0)) sheen *= 0.4 + 1.3 * cueFlow(q);
    float diff = max(dot(n, l), 0.0);
    float3 col = uColor * (0.35 + 0.65 * diff) + sheen * (uColor * 0.6 + float3(0.55, 0.5, 0.52)) * 0.9 * uSheen;
    col += mix(uColor, float3(1.0), 0.6) * cueGlow(q) * 0.45;
    // As it sinks, one last band of light slides across it (Sheen on release).
    if (uSweep > 0.0 && uEnd > 0.0) {
        float across = q.x / max(uDepth, 1.0) * 0.6 + (q.y - uNoseY) / max((uLower - uUpper) * 0.5, 1.0) * 0.8;
        float s2 = (across - (-1.2 + 2.8 * uEnd)) / 0.14;
        col += exp(-s2 * s2) * 0.35 * uSweep * (1.0 - uEnd);
    }
    col = clamp(col, 0.0, 1.0);
    return half4(half3(col * uAlpha), half(uAlpha));
}
"""
