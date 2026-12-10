package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import java.nio.ShortBuffer
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Three glass looks on the Classic lobe's own outline (2026-10-21). Rohit asked for "glassy, iOS,
 * blurry" lobes with real physics; built first on the material drop, they were "tinny" and, made
 * bigger, "weird": he wanted the Classic lobe's girth. So, like Obsidian and Satin, each is an
 * AGSL program painted inside the Classic path, over the screen as it was when the swipe began:
 *
 * - Frosted glass: the screen blurred and lifted bright under the lobe (an eighth-size blurred
 *   copy of the picture, made off this thread; until it arrives the program blurs the sharp one),
 *   a clear bevel along the rim bending the sharp screen outward as iOS's liquid glass does, and a
 *   light that sways with the lobe's motion.
 * - Melt: clear glass under which the screen melts: the picture runs down in strands that grow the
 *   longer the lobe is held and heal as the glass sinks back after release.
 * - Water drop: a wave equation on a grid over the lobe, its walls the outline, driven by the
 *   lobe's acceleration the way water in a moving glass is (the wall cells hold the tilted surface
 *   a resting liquid would take). The program bends the screen by the surface's slope and brightens
 *   it where the surface focuses light.
 * - Ink in glass: ink poured in from the edge as the lobe grows, carried on the same grid by a flow
 *   of vortices that the lobe's accelerations shed (a counter-turning pair each time it jerks) and
 *   by its own lag behind the glass, advected semi-Lagrangian and a little diffused, so it curls
 *   and keeps swirling after a swipe and slowly settles. Its colour is the app's, or the user's own.
 *
 * Below Android 13, or if a program will not compile, a plain graded glass is painted.
 */
internal class GlassDomeLobeLooks(private val density: Float) {
    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    /** Where the lobe view's top left corner is on the screen; set on each draw. */
    var viewLeft = 0
    var viewTop = 0

    private var screen: Bitmap? = null
    private var screenLeft = 0
    private var screenTop = 0
    private var screenFade = 0f
    private var screenShader: Shader? = null
    private var shaderBitmap: Bitmap? = null
    private var blankShader: Shader? = null
    private var currentLook: LobeLook? = null
    private val owner = Handler(Looper.myLooper() ?: Looper.getMainLooper())

    // Frosted glass's blurred copy of the screen.
    private var blur: Bitmap? = null
    private var blurFor: Bitmap? = null
    private var blurJob = 0
    private var blurShader: Shader? = null
    private var blurShaderFor: Bitmap? = null
    private var blurFade = 0f

    private val programs = HashMap<LobeLook, Any>()
    private val failed = HashSet<LobeLook>()
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    // The light sways with the nose's motion and settles when it stops.
    private val swayX = FeedbackSpring()
    private val swayY = FeedbackSpring()
    private var lastNoseX = Float.NaN
    private var lastNoseY = Float.NaN
    private var lastVx = 0f
    private var lastVy = 0f
    private var accelX = 0f
    private var accelY = 0f
    private var fresh = true
    private var age = 0f
    private var time = 0f

    // Water drop: the wave grid over the lobe (height, its rate, curvature, walls) and its picture.
    private val waveH = FloatArray(WAVE_N * WAVE_N)
    private val waveV = FloatArray(WAVE_N * WAVE_N)
    private val waveCurve = FloatArray(WAVE_N * WAVE_N)
    private val waveWall = BooleanArray(WAVE_N * WAVE_N)
    private val waveHalves = ShortArray(WAVE_N * WAVE_N * 4)
    private var waveBitmap: Bitmap? = null
    private var waveShader: Shader? = null

    // Ink in glass: the ink on the grid, the vortices stirring it, and its picture.
    private val ink = FloatArray(WAVE_N * WAVE_N)
    private val inkNext = FloatArray(WAVE_N * WAVE_N)
    private val vortexX = FloatArray(VORTICES)
    private val vortexY = FloatArray(VORTICES)
    private val vortexS = FloatArray(VORTICES)
    private var vortexNext = 0
    private var sinceSpawn = 0f
    private var inkBitmap: Bitmap? = null
    private var inkShader: Shader? = null
    private var appColor = 0

    fun reset() {
        fresh = true
    }

    /** The picture of the screen, in screen pixels; null clears it. */
    fun setScreen(bitmap: Bitmap?, left: Int, top: Int) {
        screen = bitmap
        screenLeft = left
        screenTop = top
        screenFade = 0f
        blur = null
        blurFor = null
        blurFade = 0f
        if (bitmap != null && currentLook == LobeLook.FROSTED_GLASS) startBlur(bitmap)
    }

    /** The lobe is gone: let go of the pictures so their memory can be freed. */
    fun dropScreen() {
        screen = null
        screenShader = null
        shaderBitmap = null
        blur = null
        blurFor = null
        blurShader = null
        blurShaderFor = null
        blurFade = 0f
    }

    /** Draws [look] inside [path], the Classic outline [o] built for this frame. */
    fun draw(canvas: Canvas, path: Path, t: LobeTargets, f: LobeView.DomeFrame, o: LobeOutline) {
        val look = t.look
        val tune = t.tuning
        val depth = abs(o.noseX - f.edgeX)
        if (depth < density) return
        currentLook = look
        if (t.live && fresh) {
            swayX.snapTo(0f)
            swayY.snapTo(0f)
            lastNoseX = o.noseX
            lastNoseY = o.noseY
            lastVx = 0f
            lastVy = 0f
            accelX = 0f
            accelY = 0f
            age = 0f
            waveH.fill(0f); waveV.fill(0f); waveCurve.fill(0f)
            ink.fill(0f); vortexS.fill(0f); sinceSpawn = 1f
            fresh = false
        }
        val dt = frameSeconds
        if (dt > 0f) {
            time += dt
            val vx = if (lastNoseX.isNaN()) 0f else (o.noseX - lastNoseX) * f.inwardSign / dt
            val vy = if (lastNoseY.isNaN()) 0f else (o.noseY - lastNoseY) / dt
            val acc = 1f - exp(-dt / 0.03f)
            accelX += ((vx - lastVx) / dt - accelX) * acc
            accelY += ((vy - lastVy) / dt - accelY) * acc
            lastVx = vx
            lastVy = vy
            swayX.step((vx / (density * 1200f)).coerceIn(-1f, 1f), SWAY_STIFFNESS, 0.5f, dt)
            swayY.step((vy / (density * 1200f)).coerceIn(-1f, 1f), SWAY_STIFFNESS, 0.5f, dt)
            if (t.live) age += dt
            if (screen != null) screenFade = min(1f, screenFade + dt / FADE_SECONDS)
            if (blur != null) blurFade = min(1f, blurFade + dt / FADE_SECONDS)
            if (look == LobeLook.WATER_DROP) stepWaves(dt, f, o, depth, tune)
            if (look == LobeLook.INK_GLASS) stepInk(dt, t.live, vx, vy, o, depth, tune)
        }
        appColor = t.appColor
        lastNoseX = o.noseX
        lastNoseY = o.noseY
        if (look == LobeLook.FROSTED_GLASS) screen?.let { if (blurFor !== it) startBlur(it) }
        val end = if (t.live) 0f else (1f - f.retract).coerceIn(0f, 1f)
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canvas.isHardwareAccelerated) {
            val shader = runCatching { setUp(look, tune, f, o, depth, alpha, end) }
                .onFailure { Log.w(TAG, "Could not set up $look", it) }
                .getOrNull()
            if (shader != null) {
                shaderPaint.shader = shader
                shaderPaint.alpha = 255
                canvas.drawPath(path, shaderPaint)
                shaderPaint.shader = null
                return
            }
        }
        val (near, far) = when (look) {
            LobeLook.FROSTED_GLASS -> Color.rgb(205, 210, 222) to Color.rgb(150, 156, 172)
            LobeLook.INK_GLASS -> {
                val hue = inkHue(tune)
                Color.HSVToColor(floatArrayOf(hue, 0.85f, 0.45f)) to Color.HSVToColor(floatArrayOf(hue, 0.7f, 0.9f))
            }
            else -> Color.rgb(70, 78, 96) to Color.rgb(130, 140, 160)
        }
        fillPaint.shader = LinearGradient(f.edgeX, o.upper, f.edgeX, o.lower, far, near, Shader.TileMode.CLAMP)
        fillPaint.alpha = (255f * alpha * 0.85f).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun program(look: LobeLook): RuntimeShader? {
        if (look in failed) return null
        (programs[look] as? RuntimeShader)?.let { return it }
        val source = GLASS_DOME_PRELUDE + SHOWPIECE_NOISE + when (look) {
            LobeLook.FROSTED_GLASS -> FROSTED_DOME_SKSL
            LobeLook.MELT -> MELT_DOME_SKSL
            LobeLook.INK_GLASS -> INK_DOME_SKSL
            else -> WATER_DOME_SKSL
        }
        return runCatching { RuntimeShader(source) }
            .onFailure {
                failed += look
                Log.w(TAG, "$look falls back to its painted version", it)
            }
            .getOrNull()
            ?.also { programs[look] = it }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun setUp(
        look: LobeLook, tune: LookTuning, f: LobeView.DomeFrame, o: LobeOutline, depth: Float, alpha: Float, end: Float,
    ): Shader? {
        val shader = program(look) ?: return null
        when (look) {
            LobeLook.FROSTED_GLASS -> shader.apply {
                setFloatUniform("uFrost", tune.fraction(LookParam.FROSTED_BLUR))
                setFloatUniform("uMilk", tune.fraction(LookParam.FROSTED_MILK))
                setFloatUniform("uRimW", tune.fraction(LookParam.FROSTED_RIM))
                setFloatUniform("uShine", tune.fraction(LookParam.FROSTED_SHINE))
                bindBlur(this)
            }
            LobeLook.MELT -> shader.apply {
                // The melt grows over about a third of a second of holding (Melt speed), and
                // heals as the glass sinks back.
                val speed = tune.fraction(LookParam.MELT_SPEED).coerceIn(0.3f, 3f)
                val grown = smooth(age * speed / 0.22f)
                setFloatUniform("uMelt", grown * (1f - smooth(end / 0.8f)) * tune.fraction(LookParam.MELT_DRIP))
                setFloatUniform("uAge", age * speed)
                setFloatUniform("uWidth", tune.fraction(LookParam.MELT_WIDTH).coerceAtLeast(0.2f))
                setFloatUniform("uMagnify", tune.fraction(LookParam.MELT_MAGNIFY))
                setFloatUniform("uShine", tune.fraction(LookParam.MELT_SHINE))
            }
            LobeLook.INK_GLASS -> shader.apply {
                val bitmap = inkBitmap
                val picture = inkShader ?: if (bitmap != null) {
                    BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                        .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
                        .also { inkShader = it }
                } else null
                setInputShader("uInk", picture ?: blankShaderOf())
                setFloatUniform("uInkN", if (picture != null) WAVE_N.toFloat() else 0f)
                val hue = inkHue(tune)
                colour(this, "uInkA", Color.HSVToColor(floatArrayOf(hue, 0.70f, 0.92f)))
                colour(this, "uInkB", Color.HSVToColor(floatArrayOf(hue, 0.88f, 0.40f)))
                setFloatUniform("uShine", tune.fraction(LookParam.INK_SHINE))
            }
            else -> shader.apply {
                val bitmap = waveBitmap
                val wave = waveShader ?: if (bitmap != null) {
                    BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                        .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
                        .also { waveShader = it }
                } else null
                setInputShader("uWave", wave ?: blankShaderOf())
                setFloatUniform("uWaveN", if (wave != null) WAVE_N.toFloat() else 0f)
                setFloatUniform("uCaustics", tune.fraction(LookParam.WATER_CAUSTICS))
                setFloatUniform("uBend", tune.fraction(LookParam.WATER_BEND))
                setFloatUniform("uShine", tune.fraction(LookParam.WATER_SHINE))
            }
        }
        bindScreen(shader, o)
        shader.setFloatUniform("uEdgeX", f.edgeX)
        shader.setFloatUniform("uInward", f.inwardSign)
        shader.setFloatUniform("uUpper", o.upper)
        shader.setFloatUniform("uLower", o.lower)
        shader.setFloatUniform("uNoseY", o.noseY)
        shader.setFloatUniform("uDepth", depth)
        shader.setFloatUniform("uUpH", o.upperHandle)
        shader.setFloatUniform("uLoH", o.lowerHandle)
        shader.setFloatUniform("uUpC", o.noseUpperU, o.noseUpperY)
        shader.setFloatUniform("uLoC", o.noseLowerU, o.noseLowerY)
        shader.setFloatUniform("uDp", density)
        shader.setFloatUniform("uAlpha", alpha)
        shader.setFloatUniform("uEnd", end)
        shader.setFloatUniform("uSway", swayX.value, swayY.value)
        shader.setFloatUniform("uTime", time % 1000f)
        return shader
    }

    /** The ink's hue: the app's colour, when it has one, or the user's own. */
    private fun inkHue(tune: LookTuning): Float {
        if (tune[LookParam.INK_SOURCE] == 0 && appColor != 0) {
            val hsv = FloatArray(3)
            Color.colorToHSV(appColor, hsv)
            if (hsv[1] > 0.12f) return hsv[0]
        }
        return tune[LookParam.INK_HUE].toFloat()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun colour(shader: RuntimeShader, name: String, color: Int) {
        shader.setFloatUniform(name, Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f)
    }

    /** The flow at a grid point, in grid widths a second: the vortices' turning plus [driftX]/[driftY]. */
    private fun inkFlow(px: Float, py: Float, driftX: Float, driftY: Float, out: FloatArray) {
        var ux = driftX
        var uy = driftY
        for (v in 0 until VORTICES) {
            val sv = vortexS[v]
            if (abs(sv) < 0.001f) continue
            val rx = px - vortexX[v]
            val ry = py - vortexY[v]
            val r2 = rx * rx + ry * ry + VORTEX_CORE2
            ux += -ry * sv / r2 * 0.02f
            uy += rx * sv / r2 * 0.02f
        }
        out[0] = ux
        out[1] = uy
    }

    private val flow = FloatArray(2)

    /**
     * The ink: poured in at the edge while the lobe grows, carried by the vortices the lobe's jerks
     * shed and by its lag behind the glass, advected semi-Lagrangian on the grid and a little
     * diffused. Walls hold it in.
     */
    private fun stepInk(dt: Float, live: Boolean, vx: Float, vy: Float, o: LobeOutline, depth: Float, tune: LookTuning) {
        val n = WAVE_N
        val w = max(depth, 1f)
        val h = max(o.lower - o.upper, 1f)
        val hMax = depth * 0.8f
        for (j in 0 until n) {
            val y = o.upper + (j + 0.5f) * (h / n)
            for (i in 0 until n) {
                val x = (i + 0.5f) * (w / n)
                waveWall[j * n + i] = domeHeight(x, y, o, w) < hMax * 0.04f
            }
        }
        val stir = tune.fraction(LookParam.INK_STIR)
        val settle = tune.fraction(LookParam.INK_SETTLE).coerceIn(0.3f, 3f)
        val amount = tune.fraction(LookParam.INK_AMOUNT)
        // A jerk sheds a counter-turning pair of vortices beside the nose, set across the jerk's
        // direction; their strength is in grid widths a second.
        sinceSpawn += dt
        val accel = hypot(accelX, accelY)
        val jerk = (accel / density / 24000f).coerceIn(0f, 1f)
        if (jerk > 0.12f && sinceSpawn > 0.06f && stir > 0f) {
            sinceSpawn = 0f
            val ax = accelX / max(accel, 1f)
            val ay = accelY / max(accel, 1f)
            val cx = 0.55f
            val cy = ((o.noseY - o.upper) / h).coerceIn(0.1f, 0.9f)
            val strength = jerk * 1.6f * stir
            for (side in 0 until 2) {
                val sgn = if (side == 0) 1f else -1f
                val k = vortexNext
                vortexNext = (vortexNext + 1) % VORTICES
                vortexX[k] = (cx - ay * 0.14f * sgn).coerceIn(0.05f, 0.95f)
                vortexY[k] = (cy + ax * 0.14f * sgn * (w / h)).coerceIn(0.05f, 0.95f)
                vortexS[k] = sgn * strength
            }
        }
        for (k in 0 until VORTICES) vortexS[k] *= exp(-dt * 1.1f * settle)
        // The ink lags the glass: in the lobe's frame it drifts against the lobe's motion.
        val driftX = (-vx / w * 0.18f).coerceIn(-2f, 2f)
        val driftY = (-vy / h * 0.18f).coerceIn(-2f, 2f)
        val pour = if (live && age < 0.7f) amount * 5f * (1f - age / 0.7f) else 0f
        val pourY = ((o.noseY - o.upper) / h).coerceIn(0.15f, 0.85f)
        for (j in 0 until n) {
            val py = (j + 0.5f) / n
            for (i in 0 until n) {
                val k = j * n + i
                if (waveWall[k]) { inkNext[k] = 0f; continue }
                val px = (i + 0.5f) / n
                inkFlow(px, py, driftX, driftY, flow)
                // Back along the flow, read the ink that arrives here (bilinear, inside the grid).
                val sx = ((px - flow[0] * dt) * n - 0.5f).coerceIn(0f, n - 1.001f)
                val sy = ((py - flow[1] * dt) * n - 0.5f).coerceIn(0f, n - 1.001f)
                val i0 = sx.toInt()
                val j0 = sy.toInt()
                val fx = sx - i0
                val fy = sy - j0
                val a = ink[j0 * n + i0]
                val b = ink[j0 * n + i0 + 1]
                val c = ink[(j0 + 1) * n + i0]
                val d = ink[(j0 + 1) * n + i0 + 1]
                var value = (a * (1f - fx) + b * fx) * (1f - fy) + (c * (1f - fx) + d * fx) * fy
                if (pour > 0f && px < 0.12f && abs(py - pourY) < 0.10f) value += pour * dt
                inkNext[k] = value.coerceIn(0f, 1f)
            }
        }
        // A little diffusion, so the ink's edges stay soft.
        val e = 0.025f
        for (j in 1 until n - 1) for (i in 1 until n - 1) {
            val k = j * n + i
            if (waveWall[k]) { ink[k] = 0f; continue }
            ink[k] = inkNext[k] * (1f - 4f * e) + (inkNext[k - 1] + inkNext[k + 1] + inkNext[k - n] + inkNext[k + n]) * e
        }
        // The picture: the ink in red; how fast it flows in green, for a sheen on the stirred parts.
        for (j in 0 until n) for (i in 0 until n) {
            val k = j * n + i
            var speed = 0f
            if (!waveWall[k]) {
                inkFlow((i + 0.5f) / n, (j + 0.5f) / n, 0f, 0f, flow)
                speed = (hypot(flow[0], flow[1]) * 0.6f).coerceIn(0f, 1f)
            }
            waveHalves[k * 4] = half(ink[k].coerceIn(0f, 1f))
            waveHalves[k * 4 + 1] = half(speed)
            waveHalves[k * 4 + 2] = HALF_ONE
            waveHalves[k * 4 + 3] = HALF_ONE
        }
        val bitmap = inkBitmap ?: Bitmap.createBitmap(n, n, Bitmap.Config.RGBA_F16, false, ColorSpace.get(ColorSpace.Named.SRGB))
            .also { inkBitmap = it }
        bitmap.copyPixelsFromBuffer(ShortBuffer.wrap(waveHalves))
        inkShader = null
    }

    /** Hands the picture of the screen to a program, or a stand-in until it arrives. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindScreen(shader: RuntimeShader, o: LobeOutline) {
        val bitmap = screen
        if (bitmap != null && shaderBitmap !== bitmap) {
            screenShader = runCatching {
                BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            }.getOrNull()
            shaderBitmap = bitmap
        }
        val picture = if (bitmap != null) screenShader else null
        if (picture != null) {
            shader.setInputShader("uScreen", picture)
            shader.setFloatUniform("uScreenOff", (viewLeft - screenLeft).toFloat(), (viewTop - screenTop).toFloat())
            shader.setFloatUniform("uScreenMax", bitmap!!.width - 1f, bitmap.height - 1f)
            shader.setFloatUniform("uHasScreen", screenFade)
        } else {
            shader.setInputShader("uScreen", blankShaderOf())
            shader.setFloatUniform("uScreenOff", 0f, 0f)
            shader.setFloatUniform("uScreenMax", 0f, 0f)
            shader.setFloatUniform("uHasScreen", 0f)
        }
    }

    /** Frosted glass's blurred copy of the screen, an eighth its size, once the worker has made it. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindBlur(shader: RuntimeShader) {
        val bitmap = blur?.takeIf { screen != null && !it.isRecycled }
        if (bitmap != null && blurShaderFor !== bitmap) {
            blurShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            blurShaderFor = bitmap
        }
        val picture = if (bitmap != null) blurShader else null
        if (picture != null) {
            shader.setInputShader("uBlur", picture)
            shader.setFloatUniform("uBlurScale", screen!!.width.toFloat() / bitmap!!.width)
            shader.setFloatUniform("uBlurMax", bitmap.width - 1f, bitmap.height - 1f)
            shader.setFloatUniform("uHasBlur", blurFade)
        } else {
            shader.setInputShader("uBlur", blankShaderOf())
            shader.setFloatUniform("uBlurScale", 1f)
            shader.setFloatUniform("uBlurMax", 0f, 0f)
            shader.setFloatUniform("uHasBlur", 0f)
        }
    }

    private fun blankShaderOf(): Shader = blankShader ?: BitmapShader(
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
        Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP,
    ).also { blankShader = it }

    /** Makes Frosted glass's eighth-size blurred copy of [sharp] on a worker and hands it over here. */
    private fun startBlur(sharp: Bitmap) {
        blurFor = sharp
        val job = ++blurJob
        BLUR_WORKER.execute {
            val made = runCatching { eighthBlur(sharp) }
                .onFailure { Log.w(TAG, "Could not blur the lobe picture", it) }
                .getOrNull()
            owner.post {
                if (job != blurJob || blurFor !== sharp || screen !== sharp) {
                    made?.recycle()
                    return@post
                }
                blur = made
                blurFade = 0f
            }
        }
    }

    /**
     * The water: a wave equation on the grid over the lobe's box (its depth inward, its height
     * along the edge), the walls read from the outline each frame. The nose's acceleration tilts
     * the surface a resting liquid would take, held at the walls, so the water piles against the
     * back wall and sloshes; a little viscosity lets ripples a few cells long die at once.
     */
    private fun stepWaves(dt: Float, f: LobeView.DomeFrame, o: LobeOutline, depth: Float, tune: LookTuning) {
        val n = WAVE_N
        val w = max(depth, 1f)
        val h = max(o.lower - o.upper, 1f)
        val dx = w / n
        val dy = h / n
        val hMax = depth * 0.8f
        for (j in 0 until n) {
            val y = o.upper + (j + 0.5f) * dy
            for (i in 0 until n) {
                val x = (i + 0.5f) * dx
                waveWall[j * n + i] = domeHeight(x, y, o, w) < hMax * 0.06f
            }
        }
        val waves = tune.fraction(LookParam.WATER_WAVES)
        val damping = 2.2f * tune.fraction(LookParam.WATER_SETTLE).coerceIn(0.3f, 3f)
        // The tilt the surface wants, from the acceleration in dp per second squared, across the
        // lobe's own width and height.
        var tx = -accelX / density * 0.000017f * waves
        var ty = -accelY / density * 0.000017f * waves
        val tl = hypot(tx, ty)
        if (tl > 0.8f) { tx *= 0.8f / tl; ty *= 0.8f / tl }
        // Per cell: the step in the resting surface between neighbours.
        val stepX = tx / n
        val stepY = ty / n
        val c = WAVE_CROSSINGS * h
        val cx2 = c * c / (dx * dx)
        val cy2 = c * c / (dy * dy)
        val sub = min(WAVE_SUBSTEP, 0.5f * min(dx, dy) / c)
        var remaining = dt.coerceAtMost(0.05f)
        while (remaining > 0f) {
            val step = min(remaining, sub)
            remaining -= step
            var mean = 0f
            var cells = 0
            for (j in 1 until n - 1) {
                for (i in 1 until n - 1) {
                    val k = j * n + i
                    if (waveWall[k]) { waveH[k] = 0f; waveV[k] = 0f; waveCurve[k] = 0f; continue }
                    val hc = waveH[k]
                    val l = if (waveWall[k - 1]) hc - stepX else waveH[k - 1]
                    val r = if (waveWall[k + 1]) hc + stepX else waveH[k + 1]
                    val u = if (waveWall[k - n]) hc - stepY else waveH[k - n]
                    val d = if (waveWall[k + n]) hc + stepY else waveH[k + n]
                    val lapX = l + r - 2f * hc
                    val lapY = u + d - 2f * hc
                    waveCurve[k] = lapX + lapY
                    waveV[k] += (cx2 * lapX + cy2 * lapY - damping * waveV[k]) * step
                    mean += hc
                    cells++
                }
            }
            if (cells > 0) mean /= cells
            for (j in 1 until n - 1) for (i in 1 until n - 1) {
                val k = j * n + i
                if (!waveWall[k]) waveH[k] += waveV[k] * step - mean + waveCurve[k] * WAVE_VISCOSITY
            }
        }
        // The picture: curvature in red, the slope (per lobe height) in green and blue.
        for (j in 0 until n) for (i in 0 until n) {
            val k = j * n + i
            val wall = waveWall[k]
            val gx = if (wall || i == 0 || i == n - 1) 0f else (waveH[k + 1] - waveH[k - 1]) * 0.5f * n
            val gy = if (wall || j == 0 || j == n - 1) 0f else (waveH[k + n] - waveH[k - n]) * 0.5f * n
            waveHalves[k * 4] = half((waveCurve[k] * n * n * 0.004f + 0.5f).coerceIn(0f, 1f))
            waveHalves[k * 4 + 1] = half((gx * 0.3f + 0.5f).coerceIn(0f, 1f))
            waveHalves[k * 4 + 2] = half((gy * 0.3f + 0.5f).coerceIn(0f, 1f))
            waveHalves[k * 4 + 3] = HALF_ONE
        }
        val bitmap = waveBitmap ?: Bitmap.createBitmap(n, n, Bitmap.Config.RGBA_F16, false, ColorSpace.get(ColorSpace.Named.SRGB))
            .also { waveBitmap = it }
        bitmap.copyPixelsFromBuffer(ShortBuffer.wrap(waveHalves))
        waveShader = null
    }

    /** The dome's height at ([x] inward from the edge, [y] down the screen), as the programs' domeH. */
    private fun domeHeight(x0: Float, y: Float, o: LobeOutline, depth: Float): Float {
        val x = x0.coerceIn(0f, depth)
        var lo = 0f
        var hi = 1f
        repeat(12) {
            val m = 0.5f * (lo + hi)
            if (bezY(0f, 0f, o.noseUpperU, depth, m) < x) lo = m else hi = m
        }
        val top = bezY(o.upper, o.upper + o.upperHandle, o.noseUpperY, o.noseY, 0.5f * (lo + hi))
        lo = 0f
        hi = 1f
        repeat(12) {
            val m = 0.5f * (lo + hi)
            if (bezY(depth, o.noseLowerU, 0f, 0f, m) > x) lo = m else hi = m
        }
        val bottom = bezY(o.noseY, o.noseLowerY, o.lower - o.lowerHandle, o.lower, 0.5f * (lo + hi))
        val rowHalf = max((bottom - top) * 0.5f, 0.001f)
        val sv = (y - (bottom + top) * 0.5f) / rowHalf
        val s = x / depth
        return sqrt(max(0f, 1f - sv * sv)) * sqrt(max(0f, 1f - Math.pow(s.toDouble(), 2.2).toFloat())) * depth * 0.8f
    }

    private fun bezY(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val m = 1f - t
        return m * m * m * p0 + 3f * m * m * t * p1 + 3f * m * t * t * p2 + t * t * t * p3
    }

    private fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    companion object {
        private const val TAG = "GestureGlassDome"
        private const val SWAY_STIFFNESS = 57f
        private const val FADE_SECONDS = 0.08f
        private const val WAVE_N = 40
        private const val VORTICES = 12
        private const val VORTEX_CORE2 = 0.012f
        // Wave speed: this many lobe heights a second.
        private const val WAVE_CROSSINGS = 1.6f
        private const val WAVE_SUBSTEP = 0.004f
        private const val WAVE_VISCOSITY = 0.05f
        private val HALF_ONE = half(1f)
        private val BLUR_WORKER = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "gesture-lobe-blur") }

        /** A half float for a value from 0 to 1 (truncated, enough for a slope read by the GPU). */
        private fun half(f: Float): Short {
            val bits = f.toRawBits()
            val sign = (bits ushr 16) and 0x8000
            val exponent = ((bits ushr 23) and 0xff) - 127 + 15
            if (exponent <= 0) return sign.toShort()
            if (exponent >= 31) return (sign or 0x7bff).toShort()
            return (sign or (exponent shl 10) or ((bits ushr 13) and 0x3ff)).toShort()
        }

        /** Worker thread: [sharp] halved three times to an eighth, then blurred about 9 dp. */
        private fun eighthBlur(sharp: Bitmap): Bitmap {
            val copy = sharp.copy(Bitmap.Config.ARGB_8888, false) ?: error("no copy")
            val width = (copy.width / 8).coerceAtLeast(1)
            val height = (copy.height / 8).coerceAtLeast(1)
            var small = copy
            for (step in 1..3) {
                val w = if (step == 3) width else (small.width / 2).coerceAtLeast(1)
                val h = if (step == 3) height else (small.height / 2).coerceAtLeast(1)
                val next = Bitmap.createScaledBitmap(small, w, h, true)
                if (next !== small) small.recycle()
                small = next
            }
            val pixels = IntArray(width * height)
            small.getPixels(pixels, 0, width, 0, 0, width, height)
            small.recycle()
            blurOpaqueSnapshotPixels(pixels, width, height, 3)
            return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }
    }
}

// The Classic outline as a rounded solid (as the showpiece looks read it), the screen behind it,
// and the light. Positions: fc is the pixel, q = domeLocal(fc) its place inward from the edge and
// down the screen; the path clips the drawing, so every program paints a full-coverage colour.
private const val GLASS_DOME_PRELUDE = """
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
uniform float2 uSway;
uniform float uTime;
uniform shader uScreen;
uniform float2 uScreenOff;
uniform float2 uScreenMax;
uniform float uHasScreen;

float ss(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

float lum(float3 c) { return dot(c, float3(0.299, 0.587, 0.114)); }

float bezY(float p0, float p1, float p2, float p3, float t) {
    float m = 1.0 - t;
    return m * m * m * p0 + 3.0 * m * m * t * p1 + 3.0 * m * t * t * p2 + t * t * t * p3;
}

// The outline's top and bottom at this column, each found by bisecting its curve inward.
float2 domeSpan(float2 q) {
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
    return float2(top, bottom);
}

// The lobe as a pillow: full height at the edge, falling to nothing at the outline and the nose.
float domeH(float2 q) {
    float D = max(uDepth, 1.0);
    float2 span = domeSpan(q);
    float rowHalf = max((span.y - span.x) * 0.5, 0.001);
    float sv = (q.y - (span.y + span.x) * 0.5) / rowHalf;
    float s = clamp(q.x, 0.0, D) / D;
    return sqrt(max(0.0, 1.0 - sv * sv)) * sqrt(max(0.0, 1.0 - pow(s, 2.2))) * D * 0.8;
}

float2 domeLocal(float2 fc) { return float2((fc.x - uEdgeX) * uInward, fc.y); }

// The surface's normal in screen space, read over a few pixels so the rim rolls smoothly.
float3 domeNormal(float2 q) {
    float e = max(2.0 * uDp, 2.0);
    float gx = (domeH(q + float2(e, 0.0)) - domeH(q - float2(e, 0.0))) / (2.0 * e);
    float gy = (domeH(q + float2(0.0, e)) - domeH(q - float2(0.0, e))) / (2.0 * e);
    return normalize(float3(-gx * uInward, -gy, 1.0));
}

// The screen as the swipe began, or a dim stand-in until it arrives.
float3 behind(float2 p) {
    float2 c = clamp(p + uScreenOff, float2(0.5), max(uScreenMax, float2(0.5)));
    float3 s = float3(uScreen.eval(c).rgb);
    float3 stand = mix(float3(0.13, 0.12, 0.18), float3(0.20, 0.19, 0.26), clamp((p.y - uUpper) / max(uLower - uUpper, 1.0), 0.0, 1.0));
    return mix(stand, s, uHasScreen);
}

// The screen seen through glass, red bent a little less and blue a little more than green.
float3 refr(float2 p, float2 off, float disp) {
    return float3(behind(p + off * (1.0 - disp)).r, behind(p + off).g, behind(p + off * (1.0 + disp)).b);
}

// The light comes from the top left and sways a little with the lobe's motion.
float2 lightDir() { return normalize(float2(-0.5, -0.65) + uSway * 0.45); }

float3 highlight(float3 n, float2 lv, float sharp, float k) {
    float3 l = normalize(float3(lv, 0.75));
    float nh = max(dot(n, normalize(l + float3(0.0, 0.0, 1.0))), 0.0);
    return float3(1.0) * (pow(nh, sharp) * 1.1 + pow(nh, 12.0) * 0.05) * k;
}

// What a glossy surface reflects: dim below, a soft sky above.
float3 envAt(float3 n) { return mix(float3(0.24, 0.25, 0.33), float3(0.74, 0.78, 0.90), clamp(0.5 - n.y * 0.8, 0.0, 1.0)); }

// How near the rim a pixel is, 1 on the outline, from the pillow's height.
float rimOf(float h) { return 1.0 - ss(0.0, 0.32, h / max(uDepth * 0.8, 1.0)); }

// A thin line of light just inside the outline.
float edgeLineOf(float h, float at, float w) {
    float x = (h / max(uDepth * 0.8, 1.0) - at) / w;
    return exp(-x * x);
}
"""

private const val FROSTED_DOME_SKSL = """
uniform shader uBlur;
uniform float uBlurScale;
uniform float2 uBlurMax;
uniform float uHasBlur;
uniform float uFrost;
uniform float uMilk;
uniform float uRimW;
uniform float uShine;

// The screen softened: a ring of taps over the sharp picture, and the blurred copy once it is
// here, which takes over as Frost rises past what the taps can do.
float3 soft(float2 p, float rad) {
    float3 acc = behind(p);
    for (int i = 0; i < 12; i++) {
        float a = float(i) * 0.5236 + 0.26;
        float rr = 0.55 + 0.45 * fract(float(i) * 0.5) * 2.0;
        acc += behind(p + float2(cos(a), sin(a)) * rad * rr);
    }
    float3 s = acc / 13.0;
    if (uHasBlur > 0.001) {
        float2 q = (p + uScreenOff) / uBlurScale;
        float2 mx = max(uBlurMax, float2(0.5));
        float3 b = float3(0.0);
        float spread = rad * 0.6 / uBlurScale;
        for (int i = 0; i < 4; i++) {
            float a = float(i) * 1.5708 + 0.785;
            b += float3(uBlur.eval(clamp(q + float2(cos(a), sin(a)) * spread, float2(0.5), mx)).rgb);
        }
        b = (b * 0.25 + float3(uBlur.eval(clamp(q, float2(0.5), mx)).rgb)) * 0.5;
        float3 stand = mix(float3(0.13, 0.12, 0.18), float3(0.20, 0.19, 0.26), clamp((p.y - uUpper) / max(uLower - uUpper, 1.0), 0.0, 1.0));
        b = mix(stand, b, uHasScreen);
        s = mix(s, b, uHasBlur * clamp(uFrost, 0.0, 1.0));
    }
    return s;
}

half4 main(float2 fc) {
    float2 q = domeLocal(fc);
    float D = max(uDepth, 1.0);
    float h = domeH(q);
    float3 n = domeNormal(q);
    float2 lv = lightDir();
    // The frosted body: the screen blurred, lifted toward white (more where it is dark) and a
    // touch more colourful, as iOS's material does, with a faint lens over it.
    float3 fr = soft(fc - n.xy * D * 0.05, uFrost * 9.0 * uDp);
    float l = lum(fr);
    float lift = 0.40 * uMilk * (0.55 + 0.45 * (1.0 - l));
    float3 milky = fr + (float3(1.0) - fr) * lift;
    milky = mix(float3(lum(milky)), milky, 1.18);
    // The clear bevel along the rim pulls the sharp screen from outside in, as a lens's edge does.
    float rim = rimOf(h);
    float bev = pow(ss(0.0, 1.0, (rim - (1.0 - 0.06 - 0.5 * uRimW)) / max(0.06 + 0.5 * uRimW, 0.01)), 1.4);
    float3 clear = refr(fc, n.xy * D * 0.22 * bev * (0.5 + 0.5 * uRimW), 0.10);
    clear = clear * float3(0.95, 0.97, 1.0) + float3(0.03, 0.035, 0.05) * (1.0 - lum(clear));
    float3 c = mix(milky, clear, bev * 0.92);
    // Light on the rim facing the lamp, a shade inside the rim on the far side.
    float2 g = normalize(n.xy + float2(0.0001, 0.0));
    float lit = dot(g, lv);
    c += float3(1.0) * edgeLineOf(h, 0.035, 0.03) * (0.16 + 0.48 * max(lit, 0.0)) * uShine;
    c -= float3(1.0) * edgeLineOf(h, 0.09, 0.07) * 0.12 * max(-lit, 0.0);
    c *= 1.0 - 0.10 * bev * max(-lit, 0.0);
    // A broad soft sheen in the upper part of the body, and the sharp highlight.
    float2 hq = float2((q.x - D * 0.35) / (D * 0.9), (fc.y - (uUpper * 0.65 + uLower * 0.35)) / max(uLower - uUpper, 1.0) * 1.6) - lv * 0.18;
    c += float3(1.0) * exp(-dot(hq, hq) * 3.2) * 0.11 * uShine * (1.0 - bev);
    c += highlight(n, lv, 160.0, uShine) * 0.75;
    c = clamp(c, 0.0, 1.0);
    return half4(half3(c * uAlpha), half(uAlpha));
}
"""

private const val MELT_DOME_SKSL = """
uniform float uMelt;
uniform float uAge;
uniform float uWidth;
uniform float uMagnify;
uniform float uShine;

float mhash(float2 p) {
    float3 p3 = fract(float3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

// The strand under this column: its length, 0 to 1 (rounded caps of random length, so the melt
// runs down in separate tongues), and where across its tongue the column lies, -1 to 1.
float2 dripInfo(float x, float row) {
    float cw = 9.0 * uDp * uWidth;
    float c = floor(x / cw);
    float L = 0.0;
    float across = 1.0;
    for (int k = -1; k <= 1; k++) {
        float ci = c + float(k);
        float h = mhash(float2(ci, row));
        float center = (ci + 0.5) * cw + (mhash(float2(ci, row + 5.0)) - 0.5) * cw * 0.4;
        float halfW = cw * (0.72 + 0.3 * mhash(float2(ci, row + 9.0)));
        float u = (x - center) / halfW;
        float l = (0.3 + 0.7 * h * h) * sqrt(max(0.0, 1.0 - u * u));
        if (l > L) { L = l; across = u; }
    }
    return float2(L, across);
}

half4 main(float2 fc) {
    float2 q = domeLocal(fc);
    float D = max(uDepth, 1.0);
    float h = domeH(q);
    float3 n = domeNormal(q);
    float2 lv = lightDir();
    float2 span = domeSpan(q);
    float tall = max(span.y - span.x, 1.0);
    // Under the glass the picture runs down: each column's strand starts a little below the
    // outline's top and pulls the picture above it down by up to its length, ending in a bright
    // front with a shade below it; the picture under the strand's end stays where it is.
    float2 drip = dripInfo(fc.x, 3.0);
    // The strands keep creeping down a little after they have grown, so the melt never stands.
    float L = tall * (0.7 * drip.x * uMelt + 0.06 * uMelt * clamp(uAge - 0.25, 0.0, 1.0));
    float y0 = span.x + tall * 0.06;
    float dyf = fc.y - (y0 + L);
    float wy = ss(y0, y0 + tall * 0.45, fc.y) * (1.0 - ss(-1.5 * uDp, 2.5 * uDp, dyf));
    float off = L * wy;
    float inStrand = L > 2.0 * uDp ? ss(y0, y0 + 6.0 * uDp, fc.y) * (1.0 - ss(-2.0 * uDp, 1.0 * uDp, dyf)) : 0.0;
    float front = L > 2.0 * uDp ? ss(3.0 * uDp, 0.0, abs(dyf + uDp)) * min(L / (8.0 * uDp), 1.0) : 0.0;
    float below = L > 2.0 * uDp ? ss(0.0, 2.0 * uDp, dyf) * ss(9.0 * uDp, 3.0 * uDp, dyf) * min(L / (8.0 * uDp), 1.0) : 0.0;
    // Clear glass over it: a lens bending the (melted) picture.
    float2 lens = -n.xy * D * 0.18 * uMagnify;
    float3 c = refr(fc - float2(0.0, off), lens, 0.08);
    c *= 1.0 - ss(0.0, tall * 0.3, off) * 0.06;
    // Each strand is a tongue of thick glass: lit along the side facing the lamp, shaded on the
    // other, a glossy bead at its tip and a sheen running down it, so it shows on any screen.
    float side = drip.y * lv.x;
    float nearRim = 1.0 - rimOf(h);
    inStrand *= nearRim;
    front *= nearRim;
    float sideLight = ss(0.3, 0.95, abs(drip.y)) * inStrand;
    c += float3(0.9, 0.95, 1.0) * sideLight * (0.10 + 0.22 * max(side, 0.0)) * uShine;
    c *= 1.0 - sideLight * 0.16 * max(-side, 0.0);
    c += float3(1.0) * front * (0.28 + 0.25 * (1.0 - abs(drip.y))) * uShine;
    float run = fract((fc.y - y0) / max(L, 1.0) * 0.7 - uTime * 0.55);
    c += float3(1.0) * exp(-pow((run - 0.5) * 6.0, 2.0)) * 0.08 * inStrand * (1.0 - abs(drip.y)) * uShine;
    c *= 1.0 - below * 0.3;
    // Dark glass, never black: what is dark behind it is lifted to a deep grey, and the glossy
    // surface reflects the soft sky more toward the rim.
    c = c * float3(0.93, 0.96, 1.0) + float3(0.07, 0.08, 0.11) * (1.0 - lum(c));
    c = mix(c, envAt(n), 0.06 + pow(1.0 - clamp(n.z, 0.0, 1.0), 2.5) * 0.5);
    c += highlight(n, lv, 160.0, uShine);
    c += float3(0.9, 0.95, 1.0) * edgeLineOf(h, 0.035, 0.03) * 0.32 * uShine;
    c = clamp(c, 0.0, 1.0);
    return half4(half3(c * uAlpha), half(uAlpha));
}
"""

private const val WATER_DOME_SKSL = """
uniform shader uWave;
uniform float uWaveN;
uniform float uCaustics;
uniform float uBend;
uniform float uShine;

half4 main(float2 fc) {
    float2 q = domeLocal(fc);
    float D = max(uDepth, 1.0);
    float H = max(uLower - uUpper, 1.0);
    float h = domeH(q);
    float3 n = domeNormal(q);
    // The waves: curvature in red, the surface's slope in green and blue, as the grid wrote them.
    float2 uv = float2(q.x / D, (fc.y - uUpper) / H);
    float3 w = uWaveN > 0.5 ? float3(uWave.eval(clamp(uv, 0.0, 1.0) * uWaveN).rgb) : float3(0.5);
    float keep = 1.0 - rimOf(h) * 0.85;
    float curv = (w.r - 0.5) * 250.0 * keep;
    float2 g = (w.gb - 0.5) / 0.3 * keep;
    g.x *= uInward;
    float3 wn = normalize(n + float3(-g * 0.9, 0.0));
    // The screen seen through the water: bent by the pool and again by every wave's slope.
    float2 offs = -n.xy * D * 0.16 * uBend - g * H * 0.22 * uBend;
    float3 c = refr(fc, offs, 0.05);
    c = c * float3(0.95, 0.98, 1.0) + float3(0.07, 0.08, 0.11) * (1.0 - lum(c));
    // Light gathered under the humps of the waves and thinned under their troughs.
    float caust = clamp(-curv * 0.016, -0.4, 1.4) * uCaustics;
    c = c * (1.0 + caust * 0.9) + float3(0.85, 0.93, 1.0) * max(caust, 0.0) * 0.40;
    c = mix(c, envAt(wn), 0.06 + pow(1.0 - clamp(wn.z, 0.0, 1.0), 2.5) * 0.5);
    float2 lv = lightDir();
    // Glints on the waves, broader than glass's needle highlight, so they read as water.
    c += highlight(wn, lv, 36.0, uShine) * 0.85;
    c += highlight(n, lv, 160.0, uShine) * 0.6;
    c += float3(0.9, 0.95, 1.0) * edgeLineOf(h, 0.035, 0.03) * 0.30 * uShine;
    c = clamp(c, 0.0, 1.0);
    return half4(half3(c * uAlpha), half(uAlpha));
}
"""

private const val INK_DOME_SKSL = """
uniform shader uInk;
uniform float uInkN;
uniform float3 uInkA;
uniform float3 uInkB;
uniform float uShine;

half4 main(float2 fc) {
    float2 q = domeLocal(fc);
    float D = max(uDepth, 1.0);
    float H = max(uLower - uUpper, 1.0);
    float h = domeH(q);
    float3 n = domeNormal(q);
    float2 lv = lightDir();
    // The ink on the grid: how much in red, how fast it flows in green.
    float2 uv = float2(q.x / D, (fc.y - uUpper) / H);
    float2 w = uInkN > 0.5 ? float2(uInk.eval(clamp(uv, 0.0, 1.0) * uInkN).rg) : float2(0.0);
    float amt = w.r;
    // Clear glass bending the screen, then the ink inside it: thin ink a bright wash, thick ink
    // deep and nearly opaque, its curls a little lighter where they are still moving.
    float2 lens = -n.xy * D * 0.18;
    float3 c = refr(fc, lens, 0.08);
    c = c * float3(0.93, 0.96, 1.0) + float3(0.07, 0.08, 0.11) * (1.0 - lum(c));
    float thin = ss(0.0, 0.35, amt);
    float thick = ss(0.25, 0.95, amt);
    float3 inkC = mix(uInkA, uInkB, thick);
    inkC *= 0.75 + 0.25 * n.z;
    c = mix(c, inkC, thin * (0.55 + 0.45 * thick));
    c += uInkA * w.g * 0.18 * thin;
    // The glass: the soft sky at the rim, a highlight and a line of light along the outline.
    c = mix(c, envAt(n), 0.06 + pow(1.0 - clamp(n.z, 0.0, 1.0), 2.5) * 0.5);
    c += highlight(n, lv, 160.0, uShine);
    c += float3(0.9, 0.95, 1.0) * edgeLineOf(h, 0.035, 0.03) * 0.32 * uShine;
    c = clamp(c, 0.0, 1.0);
    return half4(half3(c * uAlpha), half(uAlpha));
}
"""
