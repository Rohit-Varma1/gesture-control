package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The lobe looks Rohit picked on 2026-10-16 after asking for "a regular classic thing... just like
 * your glass one", raised as far as it goes. All eight share one plain outline, the Liquid lens
 * drop (a cone tangent to a small circle on the edge and a big one at the thumb, filleted into the
 * edge), and differ in what the drop is made of and how it moves:
 *
 * - Liquid lens: clear glass that bends and enlarges the real screen behind it.
 * - Tinted glass: deep coloured glass (the app's colour, held deep) throwing a coloured pool.
 * - Moonlit smoke: smoked glass with a soft cool light inside that drifts toward the thumb.
 * - Liquid gold: polished metal reflecting a dim studio; ripples run out from the thumb.
 * - Velvet: matt cloth whose edges glow, its crushed nap shifting as it moves.
 * - Celadon: jade glaze under a wet gloss, lit from behind by a light that follows the thumb.
 * - Mother of pearl: silver shell whose soft lustre rolls as it moves.
 * - Lumen: a drop made only of light that lights the screen around it.
 *
 * The three glass looks show the screen as it was when the swipe began ([setScreen]); until that
 * picture arrives, a dim stand-in shows through them. The light over every drop sways a little with
 * the swipe, so highlights slide as it moves. Letting go freezes the drop and slides it back out
 * through the edge whole, shrinking a little, as Water balloon does; nothing is thrown off. Each is
 * an AGSL program compiled the first time its look draws; before Android 13, or if a program fails
 * to compile, a plain painted drop is drawn.
 */
internal class MaterialLobeLooks(private val density: Float) {
    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    /** The lobe view's width; set on each draw. */
    var viewWidth = Float.MAX_VALUE

    /** Where the lobe view's top left corner is on the screen; set on each draw. */
    var viewLeft = 0
    var viewTop = 0

    // The screen as the swipe began, its top left corner on the screen, and how far it has faded in.
    private var screen: Bitmap? = null
    private var screenLeft = 0
    private var screenTop = 0
    private var screenFade = 0f
    private var screenShader: Shader? = null
    private var shaderBitmap: Bitmap? = null
    private var blankShader: Shader? = null

    private val programs = HashMap<LobeLook, Any>()
    private val failed = HashSet<LobeLook>()

    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // The drop rides a spring toward a point a little short of the thumb; Weight slows it.
    private val bodyX = FeedbackSpring()
    private val bodyY = FeedbackSpring()
    // The light sways with the drop's motion and settles back when it stops.
    private val swayX = FeedbackSpring()
    private val swayY = FeedbackSpring()
    private var radius = 0f
    private var anchorX = 0f
    private var anchorY = 0f
    private var inward = 1f
    private var thumbX = 0f
    private var thumbY = 0f
    private var appColor = 0
    private var fresh = true
    private var time = 0f
    // Liquid gold: how stirred the surface is, and how far its ripples have run.
    private var rippleEnergy = 0f
    private var ripplePhase = 0f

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

    fun reset() {
        finaleLook = null
        fresh = true
    }

    /** The picture of the screen for the glass looks, in screen pixels; null clears it. */
    fun setScreen(bitmap: Bitmap?, left: Int, top: Int) {
        screen = bitmap
        screenLeft = left
        screenTop = top
        screenFade = 0f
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
        appColor = t.appColor
        val thumb = f.shapeDepth * REACH * 0.8f
        val grow = (f.shapeDepth / (density * 40f)).coerceIn(0f, 1f)
        // The drafts' proportions: a drop about a thumb wide at a normal swipe, its middle just
        // short of the thumb, so most of it shows past the finger.
        radius = (density * 12f + thumb * 0.62f) * 0.8f * tune.fraction(sizeOf(look)) * (0.4f + 0.6f * grow)
        val along = thumb * 0.6f + density * 16f
        thumbX = f.edgeX + f.vx * thumb
        thumbY = f.center + f.vy * thumb
        anchorX = f.edgeX
        anchorY = f.center
        inward = f.inwardSign
        if (fresh) {
            bodyX.snapTo(f.edgeX)
            bodyY.snapTo(f.center)
            swayX.snapTo(0f)
            swayY.snapTo(0f)
            rippleEnergy = 0f
            fresh = false
        }
        val sag = density * grow * if (look == LobeLook.VELVET) 16f else 12f
        val (stiffness, damping) = springOf(look, tune, t.feel.stiffnessScale)
        bodyX.step(f.edgeX + f.vx * along, stiffness, damping, frameSeconds)
        bodyY.step(f.center + f.vy * along + sag, stiffness, damping, frameSeconds)
        stepMotion(tune, frameSeconds, settle = false)
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        paint(canvas, look, tune, bodyX.value, bodyY.value, radius, alpha)
        drawArrow(
            canvas, t.arrowColor, bodyX.value, bodyY.value, f.vx, f.vy, f.visibility * f.arrowRetract,
            (255f * alpha * f.arrowRetract).roundToInt(), t.isLong, t.longStartedAtMillis, now,
        )
    }

    fun finaleActive(now: Long): Boolean {
        val look = finaleLook ?: return false
        val alive = now - finaleStartedAt < FINALE_MILLIS * finishOf(capTuning, look)
        if (!alive) finaleLook = null
        return alive
    }

    /**
     * Released: the drop is frozen as it was let go and slides straight back out through the
     * edge along the line it came out on, easing in and out, shrinking the whole shape together
     * to [SLIDE_END_SCALE] so its outline never changes. Only what is inside keeps moving.
     */
    fun drawFinale(canvas: Canvas, now: Long) {
        val look = finaleLook ?: return
        val tune = capTuning
        val finish = finishOf(tune, look)
        val elapsed = (now - finaleStartedAt).toFloat()
        val p = (elapsed / finish / FINALE_MILLIS).coerceIn(0f, 1f)
        stepMotion(tune, frameSeconds / finish, settle = true)
        val length = hypot(capOffsetX, capOffsetY)
        val ux = if (length > 1f) capOffsetX / length else inward
        val uy = if (length > 1f) capOffsetY / length else 0f
        // Far enough along that line for the drop's far side to pass the edge.
        val inwardPart = (ux * inward).coerceAtLeast(0.35f)
        val travel = (length * (ux * inward).coerceAtLeast(0f) + capRadius * 1.7f + density * 8f) / inwardPart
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
        paint(canvas, look, tune, cx, cy, radius, 1f - smooth((p - 0.9f) / 0.1f))
        val arrowFade = (1f - elapsed / finish / 160f).coerceIn(0f, 1f)
        if (arrowFade > 0f) {
            drawArrow(canvas, capArrow, cx, cy, capVx, capVy, arrowFade, (255f * arrowFade).roundToInt(), capLong, 0L, now)
        }
        anchorX = homeX
        anchorY = homeY
    }

    /** The lobe is gone: let go of the picture of the screen so its memory can be freed. */
    fun dropScreen() {
        screen = null
        screenShader = null
        shaderBitmap = null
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
    }

    /** The light's sway, gold's ripples and the screen picture fading in, from the drop's motion. */
    private fun stepMotion(tune: LookTuning, dt: Float, settle: Boolean) {
        if (dt <= 0f) return
        time += dt
        val vx = if (settle) 0f else bodyX.velocity
        val vy = if (settle) 0f else bodyY.velocity
        swayX.step((vx / (density * 1200f)).coerceIn(-1f, 1f), SWAY_STIFFNESS, 0.5f, dt)
        swayY.step((vy / (density * 1200f)).coerceIn(-1f, 1f), SWAY_STIFFNESS, 0.5f, dt)
        val speed = (hypot(vx, vy) / (density * 700f)).coerceIn(0f, 1f)
        rippleEnergy += (speed - rippleEnergy) * (1f - exp(-(if (speed > rippleEnergy) 8f else 1.4f) * dt))
        ripplePhase = (ripplePhase + dt * (2f + 5f * rippleEnergy)) % 1000f
        if (screen != null) screenFade = min(1f, screenFade + dt / SCREEN_FADE_SECONDS)
    }

    private fun paint(canvas: Canvas, look: LobeLook, tune: LookTuning, cx: Float, cy: Float, r: Float, alpha: Float) {
        if (alpha <= 0.01f || r < density * 2f) return
        val margin = r * if (look == LobeLook.TINTED_GLASS || look == LobeLook.LUMEN) 2.6f else 1.6f
        val left = min(anchorX, cx) - margin - density * 24f
        val right = max(anchorX, cx) + margin + density * 24f
        val top = min(anchorY, cy) - margin - density * 24f
        val bottom = max(anchorY, cy) + margin + density * 30f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canvas.isHardwareAccelerated) {
            val shader = runCatching { setUp(look, tune, cx, cy, r, alpha) }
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
    private fun program(look: LobeLook): RuntimeShader? {
        if (look in failed) return null
        (programs[look] as? RuntimeShader)?.let { return it }
        return runCatching { RuntimeShader(MATERIAL_LOBE_PRELUDE + SHOWPIECE_NOISE + MATERIAL_LOBE_FBM + sourceOf(look)) }
            .onFailure {
                failed += look
                Log.w(TAG, "$look falls back to its painted version", it)
            }
            .getOrNull()
            ?.also { programs[look] = it }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun setUp(look: LobeLook, tune: LookTuning, cx: Float, cy: Float, r: Float, alpha: Float): Shader? {
        val shader = program(look) ?: return null
        when (look) {
            LobeLook.LIQUID_LENS -> shader.apply {
                setFloatUniform("uMagnify", tune.fraction(LookParam.LENS_MAGNIFY))
                setFloatUniform("uFringe", tune.fraction(LookParam.LENS_FRINGE))
                setFloatUniform("uSmoke", tune.fraction(LookParam.LENS_SMOKE))
                setFloatUniform("uShine", tune.fraction(LookParam.LENS_SHINE))
                setFloatUniform("uShadow", tune.fraction(LookParam.LENS_SHADOW))
            }
            LobeLook.TINTED_GLASS -> shader.apply {
                val hue = tintHue(tune)
                val deep = Color.HSVToColor(floatArrayOf(hue, 0.85f, 0.55f))
                setFloatUniform(
                    "uAbsorb",
                    -ln(max(Color.red(deep) / 255f, 0.02f)),
                    -ln(max(Color.green(deep) / 255f, 0.02f)),
                    -ln(max(Color.blue(deep) / 255f, 0.02f)),
                )
                color(this, "uTint", Color.HSVToColor(floatArrayOf(hue, 0.62f, 0.85f)))
                setFloatUniform("uDepth", tune.fraction(LookParam.TINT_DEPTH))
                setFloatUniform("uMagnify", tune.fraction(LookParam.TINT_MAGNIFY))
                setFloatUniform("uPool", tune.fraction(LookParam.TINT_POOL))
                setFloatUniform("uShine", tune.fraction(LookParam.TINT_SHINE))
            }
            LobeLook.MOONLIT_SMOKE -> shader.apply {
                color(this, "uGlow", Color.HSVToColor(floatArrayOf(tune[LookParam.SMOKE_HUE].toFloat(), 0.3f, 1f)))
                setFloatUniform("uDark", tune.fraction(LookParam.SMOKE_DARKNESS))
                setFloatUniform("uLight", tune.fraction(LookParam.SMOKE_LIGHT))
                setFloatUniform("uFollow", tune.fraction(LookParam.SMOKE_FOLLOW))
                setFloatUniform("uRim", tune.fraction(LookParam.SMOKE_RIM))
                setFloatUniform("uBreath", tune.fraction(LookParam.SMOKE_BREATH))
            }
            LobeLook.LIQUID_GOLD -> shader.apply {
                val metal = METALS[tune[LookParam.GOLD_METAL].coerceIn(0, METALS.size - 1)]
                setFloatUniform("uMetal", metal[0], metal[1], metal[2])
                setFloatUniform("uRipple", (0.008f + 0.14f * rippleEnergy) * tune.fraction(LookParam.GOLD_RIPPLES))
                setFloatUniform("uPhase", ripplePhase)
                setFloatUniform("uReflect", tune.fraction(LookParam.GOLD_REFLECTIONS))
                setFloatUniform("uDark", tune.fraction(LookParam.GOLD_DARKNESS))
            }
            LobeLook.VELVET -> shader.apply {
                val hue = tune[LookParam.VELVET_HUE].toFloat()
                color(this, "uBase", Color.HSVToColor(floatArrayOf(hue, 0.62f, 0.24f)))
                color(this, "uSheen", Color.HSVToColor(floatArrayOf(hue, 0.42f, 0.80f)))
                setFloatUniform("uEdge", tune.fraction(LookParam.VELVET_EDGE))
                setFloatUniform("uCrush", tune.fraction(LookParam.VELVET_CRUSH))
                setFloatUniform("uNap", tune.fraction(LookParam.VELVET_NAP))
            }
            LobeLook.CELADON -> shader.apply {
                val hue = tune[LookParam.CELADON_HUE].toFloat()
                color(this, "uDeep", Color.HSVToColor(floatArrayOf(hue, 0.44f, 0.34f)))
                color(this, "uPale", Color.HSVToColor(floatArrayOf(hue, 0.21f, 0.70f)))
                setFloatUniform("uLight", tune.fraction(LookParam.CELADON_LIGHT))
                setFloatUniform("uFollow", tune.fraction(LookParam.CELADON_FOLLOW))
                setFloatUniform("uGloss", tune.fraction(LookParam.CELADON_GLOSS))
            }
            LobeLook.MOTHER_OF_PEARL -> shader.apply {
                setFloatUniform("uLustre", tune.fraction(LookParam.NACRE_LUSTRE))
                setFloatUniform("uShift", tune.fraction(LookParam.NACRE_SHIFT))
                setFloatUniform("uLines", tune.fraction(LookParam.NACRE_LINES))
                setFloatUniform("uTone", tune.fraction(LookParam.NACRE_TONE))
                setFloatUniform("uShine", tune.fraction(LookParam.NACRE_SHINE))
            }
            else -> shader.apply {
                val hue = tune[LookParam.LUMEN_HUE].toFloat()
                color(this, "uEdgeColour", Color.HSVToColor(floatArrayOf(hue, 0.67f, 0.55f)))
                color(this, "uBodyColour", Color.HSVToColor(floatArrayOf((hue + 30f) % 360f, 0.58f, 0.80f)))
                setFloatUniform("uBright", tune.fraction(LookParam.LUMEN_BRIGHTNESS))
                setFloatUniform("uHeart", tune.fraction(LookParam.LUMEN_HEART))
                setFloatUniform("uFlow", tune.fraction(LookParam.LUMEN_FLOW))
                setFloatUniform("uGlowAround", tune.fraction(LookParam.LUMEN_GLOW))
                setFloatUniform("uBreath", tune.fraction(LookParam.LUMEN_BREATH))
            }
        }
        if (look in NEEDS_SCREEN) bindScreen(shader)
        shader.setFloatUniform("uAnchor", anchorX, anchorY)
        shader.setFloatUniform("uInward", inward)
        shader.setFloatUniform("uBody", cx, cy)
        shader.setFloatUniform("uR", r)
        shader.setFloatUniform("uDp", density)
        shader.setFloatUniform("uAlpha", alpha)
        shader.setFloatUniform("uTime", time % 1000f)
        shader.setFloatUniform("uSway", swayX.value, swayY.value)
        shader.setFloatUniform("uThumb", thumbX, thumbY)
        return shader
    }

    /** Hands the picture of the screen to a glass program, or a stand-in until it arrives. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindScreen(shader: RuntimeShader) {
        val bitmap = screen
        if (bitmap != null && shaderBitmap !== bitmap) {
            screenShader = runCatching { BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }.getOrNull()
            shaderBitmap = bitmap
        }
        val picture = if (bitmap != null) screenShader else null
        if (picture != null) {
            shader.setInputShader("uScreen", picture)
            shader.setFloatUniform("uScreenOff", (viewLeft - screenLeft).toFloat(), (viewTop - screenTop).toFloat())
            shader.setFloatUniform("uScreenMax", bitmap!!.width - 1f, bitmap.height - 1f)
            shader.setFloatUniform("uHasScreen", screenFade)
        } else {
            val blank = blankShader ?: BitmapShader(
                Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
                Shader.TileMode.CLAMP,
                Shader.TileMode.CLAMP,
            ).also { blankShader = it }
            shader.setInputShader("uScreen", blank)
            shader.setFloatUniform("uScreenOff", 0f, 0f)
            shader.setFloatUniform("uScreenMax", 0f, 0f)
            shader.setFloatUniform("uHasScreen", 0f)
        }
    }

    /** Tinted glass's hue: the app's colour (held deep by the program) or the user's own. */
    private fun tintHue(tune: LookTuning): Float {
        if (tune[LookParam.TINT_SOURCE] == 0 && appColor != 0) {
            val hsv = FloatArray(3)
            Color.colorToHSV(appColor, hsv)
            if (hsv[1] > 0.12f) return hsv[0]
        }
        return tune[LookParam.TINT_HUE].toFloat()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun color(shader: RuntimeShader, name: String, color: Int) {
        shader.setFloatUniform(name, Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f)
    }

    /** Painted versions for phones without runtime shaders: the drop as a shaded disc on the edge. */
    private fun paintFallback(canvas: Canvas, look: LobeLook, tune: LookTuning, cx: Float, cy: Float, r: Float, alpha: Float) {
        val (inner, outer) = when (look) {
            LobeLook.LIQUID_LENS -> Color.argb(90, 230, 238, 255) to Color.argb(150, 120, 130, 160)
            LobeLook.TINTED_GLASS -> {
                val hue = tintHue(tune)
                Color.HSVToColor(170, floatArrayOf(hue, 0.5f, 0.75f)) to Color.HSVToColor(220, floatArrayOf(hue, 0.85f, 0.35f))
            }
            LobeLook.MOONLIT_SMOKE -> Color.rgb(150, 165, 200) to Color.rgb(40, 44, 60)
            LobeLook.LIQUID_GOLD -> {
                val m = METALS[tune[LookParam.GOLD_METAL].coerceIn(0, METALS.size - 1)]
                Color.rgb((m[0] * 255).roundToInt(), (m[1] * 255).roundToInt(), (m[2] * 255).roundToInt()) to
                    Color.rgb((m[0] * 90).roundToInt(), (m[1] * 90).roundToInt(), (m[2] * 90).roundToInt())
            }
            LobeLook.VELVET -> {
                val hue = tune[LookParam.VELVET_HUE].toFloat()
                Color.HSVToColor(floatArrayOf(hue, 0.62f, 0.24f)) to Color.HSVToColor(floatArrayOf(hue, 0.42f, 0.7f))
            }
            LobeLook.CELADON -> {
                val hue = tune[LookParam.CELADON_HUE].toFloat()
                Color.HSVToColor(floatArrayOf(hue, 0.21f, 0.72f)) to Color.HSVToColor(floatArrayOf(hue, 0.44f, 0.34f))
            }
            LobeLook.MOTHER_OF_PEARL -> Color.rgb(200, 196, 210) to Color.rgb(110, 106, 120)
            else -> {
                val hue = tune[LookParam.LUMEN_HUE].toFloat()
                Color.rgb(255, 230, 210) to Color.HSVToColor(200, floatArrayOf(hue, 0.67f, 0.55f))
            }
        }
        val a255 = (255f * alpha).roundToInt().coerceIn(0, 255)
        fillPaint.shader = RadialGradient(cx, cy, r * 1.05f, inner, outer, Shader.TileMode.CLAMP)
        fillPaint.alpha = a255
        canvas.drawCircle(cx, cy, r * 1.05f, fillPaint)
        canvas.drawCircle(anchorX, anchorY, r * 0.62f, fillPaint)
        fillPaint.shader = null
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

    /** The drop's spring: the drafts' 2 Hz with a light overshoot (Velvet slower), slowed by Weight. */
    private fun springOf(look: LobeLook, tune: LookTuning, scale: Float): Pair<Float, Float> {
        val weight = weightOf(look)?.let { tune.fraction(it).coerceIn(0.3f, 3f) } ?: 1f
        val base = if (look == LobeLook.VELVET) 89f else 158f
        val damping = if (look == LobeLook.VELVET) 0.5f else 0.45f
        return base * scale / (weight * weight) to damping
    }

    private fun sizeOf(look: LobeLook): LookParam = when (look) {
        LobeLook.LIQUID_LENS -> LookParam.LENS_SIZE
        LobeLook.TINTED_GLASS -> LookParam.TINT_SIZE
        LobeLook.MOONLIT_SMOKE -> LookParam.SMOKE_SIZE
        LobeLook.LIQUID_GOLD -> LookParam.GOLD_SIZE
        LobeLook.VELVET -> LookParam.VELVET_SIZE
        LobeLook.CELADON -> LookParam.CELADON_SIZE
        LobeLook.MOTHER_OF_PEARL -> LookParam.NACRE_SIZE
        else -> LookParam.LUMEN_SIZE
    }

    private fun weightOf(look: LobeLook): LookParam? = when (look) {
        LobeLook.LIQUID_LENS -> LookParam.LENS_WEIGHT
        LobeLook.TINTED_GLASS -> LookParam.TINT_WEIGHT
        LobeLook.MOONLIT_SMOKE -> LookParam.SMOKE_WEIGHT
        LobeLook.LIQUID_GOLD -> LookParam.GOLD_WEIGHT
        LobeLook.VELVET -> LookParam.VELVET_WEIGHT
        LobeLook.CELADON -> LookParam.CELADON_WEIGHT
        LobeLook.MOTHER_OF_PEARL -> LookParam.NACRE_WEIGHT
        else -> null
    }

    private fun finishOf(tune: LookTuning, look: LobeLook): Float = tune.fraction(
        when (look) {
            LobeLook.LIQUID_LENS -> LookParam.LENS_FINISH
            LobeLook.TINTED_GLASS -> LookParam.TINT_FINISH
            LobeLook.MOONLIT_SMOKE -> LookParam.SMOKE_FINISH
            LobeLook.LIQUID_GOLD -> LookParam.GOLD_FINISH
            LobeLook.VELVET -> LookParam.VELVET_FINISH
            LobeLook.CELADON -> LookParam.CELADON_FINISH
            LobeLook.MOTHER_OF_PEARL -> LookParam.NACRE_FINISH
            else -> LookParam.LUMEN_FINISH
        },
    ).coerceIn(0.3f, 3f)

    private fun sourceOf(look: LobeLook): String = when (look) {
        LobeLook.LIQUID_LENS -> MATERIAL_LOBE_SCREEN + LENS_SKSL
        LobeLook.TINTED_GLASS -> MATERIAL_LOBE_SCREEN + TINT_SKSL
        LobeLook.MOONLIT_SMOKE -> MATERIAL_LOBE_SCREEN + SMOKE_SKSL
        LobeLook.LIQUID_GOLD -> GOLD_SKSL
        LobeLook.VELVET -> VELVET_SKSL
        LobeLook.CELADON -> CELADON_SKSL
        LobeLook.MOTHER_OF_PEARL -> NACRE_SKSL
        else -> LUMEN_SKSL
    }

    private fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    companion object {
        private const val TAG = "GestureMaterialLooks"
        private const val REACH = 0.36f
        private const val FINALE_MILLIS = 650L
        private const val SLIDE_END_SCALE = 0.7f
        // The light's sway settles at 1.2 Hz with no bounce to speak of.
        private const val SWAY_STIFFNESS = 57f
        private const val SCREEN_FADE_SECONDS = 0.08f
        val LOOKS = setOf(
            LobeLook.LIQUID_LENS, LobeLook.TINTED_GLASS, LobeLook.MOONLIT_SMOKE, LobeLook.LIQUID_GOLD,
            LobeLook.VELVET, LobeLook.CELADON, LobeLook.MOTHER_OF_PEARL, LobeLook.LUMEN,
        )

        /**
         * Looks that show the screen behind them, so a swipe in them captures it as it begins:
         * these three, and the glass domes of [GlassDomeLobeLooks].
         */
        val NEEDS_SCREEN = setOf(
            LobeLook.LIQUID_LENS, LobeLook.TINTED_GLASS, LobeLook.MOONLIT_SMOKE,
            LobeLook.FROSTED_GLASS, LobeLook.MELT, LobeLook.WATER_DROP, LobeLook.INK_GLASS,
            LobeLook.GLASS_ARROW, LobeLook.ARROW_COLOURED, LobeLook.ARROW_OBSIDIAN, LobeLook.ARROW_AURORA,
        )

        // Gold, rose gold, platinum and bronze.
        private val METALS = arrayOf(
            floatArrayOf(1f, 0.74f, 0.36f),
            floatArrayOf(1f, 0.66f, 0.58f),
            floatArrayOf(0.86f, 0.88f, 0.92f),
            floatArrayOf(0.86f, 0.56f, 0.34f),
        )
    }
}

// Shared by all eight: the drop's outline, its normal, the swaying light and how a body is laid
// over the screen. Colours are premultiplied, so shadows darken the screen (alpha only) and glows
// add to it (alpha 0).
private const val MATERIAL_LOBE_PRELUDE = """
uniform float2 uAnchor;
uniform float uInward;
uniform float2 uBody;
uniform float uR;
uniform float uDp;
uniform float uAlpha;
uniform float uTime;
uniform float2 uSway;
uniform float2 uThumb;

// smoothstep whose edges may run either way.
float ss(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

float smin(float a, float b, float k) {
    k = max(k, 0.001);
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

// A cone tangent to a circle of r1 at the origin and one of r2 at h along y.
float sdUneven(float2 p, float r1, float r2, float h) {
    p.x = abs(p.x);
    float b = (r1 - r2) / h;
    float a = sqrt(max(1.0 - b * b, 0.0));
    float k = dot(p, float2(-b, a));
    if (k < 0.0) return length(p) - r1;
    if (k > a * h) return length(p - float2(0.0, h)) - r2;
    return dot(p, float2(a, b)) - r1;
}

// The drop: small on the edge, big just short of the thumb, filleted into the edge by a foot.
float lensSd(float2 p) {
    float r = max(uR, 1.0);
    float2 ax = uBody - uAnchor;
    float l = length(ax);
    float2 dir = l > 1.0 ? ax / l : float2(uInward, 0.0);
    float r1 = r * 0.62;
    float r2 = r * 1.05;
    float h = max(l, r2 - r1 + 1.0);
    float2 q = p - uAnchor;
    float2 lq = float2(dot(q, float2(-dir.y, dir.x)), dot(q, dir));
    float2 fq = (p - uAnchor) / float2(r * 0.32, r * 0.62);
    float foot = (length(fq) - 1.0) * r * 0.32;
    return smin(sdUneven(lq, r1, r2, h), foot, r * 0.22);
}

// The outline's direction, read over a wide step so the neck's crease rolls smoothly.
float2 lensG(float2 p) {
    float e = max(3.0 * uDp, uR * 0.14);
    float2 g = float2(lensSd(p + float2(e, 0.0)) - lensSd(p - float2(e, 0.0)),
                      lensSd(p + float2(0.0, e)) - lensSd(p - float2(0.0, e)));
    return g / max(length(g), 0.0001);
}

// A body's height over the screen, read from how far inside its outline a pixel is, as a normal.
float3 bodyNormal(float d, float2 g, float r) {
    float ins = clamp(-d, 0.0, r);
    float h = sqrt(max(ins * (2.0 * r - ins), 0.0));
    return normalize(float3(g * (r - ins), h + 0.001));
}

// The light comes from the top left and sways a little with the drop's motion.
float2 lightDir() { return normalize(float2(-0.5, -0.65) + uSway * 0.45); }

float3 highlight(float3 n, float2 lv, float k) {
    float3 l = normalize(float3(lv, 0.75));
    float nh = max(dot(n, normalize(l + float3(0.0, 0.0, 1.0))), 0.0);
    return float3(1.0) * (pow(nh, 180.0) * 1.2 + pow(nh, 18.0) * 0.04) * k;
}

// What a glossy surface reflects: dim below, a soft sky above.
float3 envAt(float3 n) { return mix(float3(0.24, 0.25, 0.33), float3(0.74, 0.78, 0.90), clamp(0.5 - n.y * 0.8, 0.0, 1.0)); }

// A thin line of light a little inside the outline.
float edgeLine(float d, float at, float w) {
    float x = (d + at * uDp) / (w * uDp);
    return exp(-x * x);
}

float lum(float3 c) { return dot(c, float3(0.299, 0.587, 0.114)); }

// The drop's soft shadow on the screen below and a little inward.
float dropShadow(float2 p) {
    return 1.0 - ss(-12.0 * uDp, 16.0 * uDp, lensSd(p - float2(uInward * 4.0, 11.0) * uDp));
}

// The body (premultiplied by its coverage) over its shadow and any light it throws.
half4 laid(float3 c, float d, float shadow, float3 glow) {
    float cov = clamp(0.5 - d / uDp, 0.0, 1.0);
    float a = cov + clamp(shadow, 0.0, 1.0) * (1.0 - cov);
    float3 pc = clamp(c, 0.0, 1.0) * cov + glow * (1.0 - cov);
    return half4(half3(pc * uAlpha), half(a * uAlpha));
}
"""

private const val MATERIAL_LOBE_FBM = """
float fbm4(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * vnoise(p);
        p = p * 2.03 + float2(1.7, 9.2);
        a *= 0.5;
    }
    return v;
}
"""

// The screen as the swipe began, for the glass looks. Until it arrives a dim stand-in shows.
private const val MATERIAL_LOBE_SCREEN = """
uniform shader uScreen;
uniform float2 uScreenOff;
uniform float2 uScreenMax;
uniform float uHasScreen;

float3 behind(float2 p) {
    float2 q = clamp(p + uScreenOff, float2(0.5), max(uScreenMax, float2(0.5)));
    float3 s = float3(uScreen.eval(q).rgb);
    float3 stand = mix(float3(0.13, 0.12, 0.18), float3(0.20, 0.19, 0.26), clamp((p.y - uBody.y) / (uR * 2.0) + 0.5, 0.0, 1.0));
    return mix(stand, s, uHasScreen);
}

// The screen seen through glass, red bent a little less and blue a little more than green.
float3 refr(float2 p, float2 off, float disp) {
    return float3(behind(p + off * (1.0 - disp)).r, behind(p + off).g, behind(p + off * (1.0 + disp)).b);
}
"""

private const val LENS_SKSL = """
uniform float uMagnify;
uniform float uFringe;
uniform float uSmoke;
uniform float uShine;
uniform float uShadow;

half4 main(float2 p) {
    float r = max(uR, 1.0);
    float d = lensSd(p);
    float sh = dropShadow(p) * 0.30 * uShadow;
    if (d > 2.0 * uDp) return half4(0.0, 0.0, 0.0, half(clamp(sh, 0.0, 1.0) * uAlpha));
    float3 n = bodyNormal(d, lensG(p), r * 0.85);
    float3 c = refr(p, -n.xy * r * 0.42 * uMagnify, 0.09 * uFringe);
    c = c * float3(0.93, 0.96, 1.0) + float3(0.035, 0.04, 0.055) * (1.0 - lum(c));
    c = mix(c, float3(0.11, 0.11, 0.15), uSmoke * 0.7);
    c = mix(c, envAt(n), pow(1.0 - clamp(n.z, 0.0, 1.0), 2.5) * 0.42);
    float2 lv = lightDir();
    c += highlight(n, lv, uShine);
    // Light gathered inside the far side of the drop.
    float2 q = (p - uBody) / r - float2(-uInward * 0.30, 0.40);
    c += float3(1.0, 0.96, 0.9) * exp(-dot(q, q) * 9.0) * 0.10 * uShine;
    c += float3(0.9, 0.95, 1.0) * edgeLine(d, 1.6, 1.1) * 0.32 * uShine;
    return laid(c, d, sh, float3(0.0));
}
"""

private const val TINT_SKSL = """
uniform float3 uAbsorb;
uniform float3 uTint;
uniform float uDepth;
uniform float uMagnify;
uniform float uPool;
uniform float uShine;

half4 main(float2 p) {
    float r = max(uR, 1.0);
    float2 lv = lightDir();
    float d = lensSd(p);
    float sh = dropShadow(p) * 0.26;
    // Light passing through the glass lands beside it as a faint pool of its colour.
    float2 cr = p - (uBody - lv * r * 1.2);
    float3 glow = uTint * 0.22 * exp(-dot(cr, cr) / (r * r * 0.12)) * 0.65 * uPool * ss(-6.0 * uDp, 6.0 * uDp, d);
    if (d > 2.0 * uDp) return half4(half3(glow * uAlpha), half(clamp(sh, 0.0, 1.0) * uAlpha));
    float3 n = bodyNormal(d, lensG(p), r * 0.85);
    // Thicker glass holds more colour; over a bright screen the colour is held deep.
    float3 tr = exp(-uAbsorb * (0.35 + 0.95 * n.z) * uDepth);
    float3 s = refr(p, -n.xy * r * 0.44 * uMagnify, 0.06);
    float3 c = s * tr * (1.3 - 0.62 * lum(s)) + uTint * 0.2 * (0.6 + 0.4 * n.z) * min(uDepth, 1.0);
    c = mix(c, envAt(n) * mix(float3(1.0), uTint * 1.2, 0.3), pow(1.0 - clamp(n.z, 0.0, 1.0), 2.5) * 0.36);
    c += highlight(n, lv, uShine);
    c += mix(float3(1.0), uTint, 0.3) * edgeLine(d, 1.3, 1.0) * 0.28 * uShine;
    return laid(c, d, sh, glow);
}
"""

private const val SMOKE_SKSL = """
uniform float3 uGlow;
uniform float uDark;
uniform float uLight;
uniform float uFollow;
uniform float uRim;
uniform float uBreath;

half4 main(float2 p) {
    float r = max(uR, 1.0);
    float2 lv = lightDir();
    float d = lensSd(p);
    float sh = dropShadow(p) * 0.30;
    if (d > 2.0 * uDp) return half4(0.0, 0.0, 0.0, half(clamp(sh, 0.0, 1.0) * uAlpha));
    float2 g = lensG(p);
    float3 n = bodyNormal(d, g, r * 0.85);
    float3 c = refr(p, -n.xy * r * 0.32, 0.04) * (1.0 - uDark) + float3(0.10, 0.11, 0.16) * (uDark / 0.58);
    // A cool light deep inside, drifting toward the thumb, breathing very slowly.
    float2 i = mix(uBody, uThumb, 0.35 * uFollow) + float2(-uInward * 0.08, -0.06) * r;
    float breathe = 1.0 - 0.08 * uBreath + 0.08 * uBreath * sin(uTime * 0.9);
    float2 iq = p - i;
    c += uGlow * exp(-dot(iq, iq) / (r * r * 0.28)) * 0.42 * uLight * breathe;
    c += uGlow * exp(-dot(iq, iq) / (r * r * 1.6)) * 0.10 * uLight * breathe;
    float far = max(dot(g, normalize(iq + float2(0.0001, 0.0))), 0.0);
    c += uGlow * edgeLine(d, 3.5, 3.0) * far * 0.30 * uRim * min(uLight, 1.0) * exp(-length(iq) / (r * 1.4));
    c = mix(c, envAt(n) * 0.7, pow(1.0 - clamp(n.z, 0.0, 1.0), 2.5) * 0.30);
    c += highlight(n, lv, 0.8);
    c += float3(0.85, 0.9, 1.0) * edgeLine(d, 1.3, 1.0) * 0.22;
    return laid(c, d, sh, float3(0.0));
}
"""

private const val GOLD_SKSL = """
uniform float3 uMetal;
uniform float uRipple;
uniform float uPhase;
uniform float uReflect;
uniform float uDark;

// A dim studio: warm floor, a soft sky, a long light above and one to the side.
float3 studio(float3 rf, float2 lv) {
    float3 c = mix(float3(0.10, 0.075, 0.05), float3(0.62, 0.52, 0.38), ss(0.45, -0.75, rf.y));
    float top = ss(0.22, 0.06, abs(rf.y + 0.58 + lv.y * 0.15)) * ss(0.85, 0.45, abs(rf.x + lv.x * 0.4));
    float side = ss(0.16, 0.04, abs(rf.x - 0.55 - lv.x * 0.2)) * ss(0.8, 0.4, abs(rf.y + 0.1));
    float hy = (rf.y - 0.20) / 0.10;
    float hor = exp(-hy * hy) * 0.22;
    return c + float3(1.0) * (top * 0.75 + side * 0.35 + hor) * uReflect;
}

half4 main(float2 p) {
    float r = max(uR, 1.0);
    float2 lv = lightDir();
    float d = lensSd(p);
    float sh = dropShadow(p) * 0.36;
    if (d > 2.0 * uDp) return half4(0.0, 0.0, 0.0, half(clamp(sh, 0.0, 1.0) * uAlpha));
    float3 n = bodyNormal(d, lensG(p), r * 0.85);
    // Ripples running out from the thumb, strong while it moves and nearly gone at rest.
    float2 tq = p - uThumb;
    float tr = length(tq);
    float amp = uRipple * exp(-tr / (r * 1.2));
    n.xy += normalize(tq + float2(0.0001, 0.0)) * cos(tr / (r * 0.16) - uPhase * 6.0) * amp;
    n = normalize(n);
    float3 rf = reflect(float3(0.0, 0.0, -1.0), n);
    float fres = pow(1.0 - clamp(n.z, 0.0, 1.0), 3.0);
    float3 c = studio(rf, lv) * mix(uMetal, mix(uMetal, float3(1.0), 0.7), fres * 0.6);
    c *= (0.78 + 0.22 * n.z) * (1.0 - 0.6 * uDark);
    return laid(c, d, sh, float3(0.0));
}
"""

private const val VELVET_SKSL = """
uniform float3 uBase;
uniform float3 uSheen;
uniform float uEdge;
uniform float uCrush;
uniform float uNap;

half4 main(float2 p) {
    float r = max(uR, 1.0);
    float2 lv = lightDir();
    float d = lensSd(p);
    float sh = dropShadow(p) * 0.42;
    if (d > 2.0 * uDp) return half4(0.0, 0.0, 0.0, half(clamp(sh, 0.0, 1.0) * uAlpha));
    float3 n = bodyNormal(d, lensG(p), r * 0.85);
    float diff = max(dot(n, normalize(float3(lv, 0.7))), 0.0);
    // Crushed nap: soft patches that catch more light, shifting with the drop's motion.
    float crush = fbm4((p - uBody) / r * 1.7 + uSway * 0.9 * uNap + float2(3.1, 1.2));
    float tuft = 1.0 + (crush - 0.5) * 0.8 * uCrush;
    float rim = pow(1.0 - clamp(n.z, 0.0, 1.0), 2.2);
    float back = pow(max(dot(normalize(n.xy + float2(0.0001, 0.0)), lv), 0.0), 2.0) * rim;
    float3 c = uBase * (0.45 + 0.45 * diff) * (1.0 + (crush - 0.5) * 0.8 * min(uCrush, 1.0) * 0.5);
    c += uSheen * rim * 0.85 * tuft * uEdge;
    c += mix(uSheen, float3(1.0), 0.3) * back * 0.25 * uEdge;
    return laid(c, d, sh, float3(0.0));
}
"""

private const val CELADON_SKSL = """
uniform float3 uDeep;
uniform float3 uPale;
uniform float uLight;
uniform float uFollow;
uniform float uGloss;

half4 main(float2 p) {
    float r = max(uR, 1.0);
    float2 lv = lightDir();
    float d = lensSd(p);
    float sh = dropShadow(p) * 0.34;
    if (d > 2.0 * uDp) return half4(0.0, 0.0, 0.0, half(clamp(sh, 0.0, 1.0) * uAlpha));
    float3 n = bodyNormal(d, lensG(p), r * 0.85);
    // The glaze pools darker where it is thick and is paler at the edges.
    float3 c = mix(uPale, uDeep, ss(0.15, 0.95, n.z));
    // A warm light behind it shines through the thinner glaze and follows the thumb.
    float2 lq = (p - mix(uBody, uThumb, 0.5 * uFollow)) / r;
    float through = exp(-dot(lq, lq) * 1.6) * (1.0 - 0.55 * n.z);
    c += float3(1.0, 0.86, 0.62) * through * 0.42 * uLight;
    c += mix(uPale, float3(1.0), 0.5) * exp(-dot(lq, lq) * 0.8) * 0.06 * uLight;
    c *= 0.80 + 0.25 * max(dot(n, normalize(float3(lv, 0.7))), 0.0);
    float3 rf = reflect(float3(0.0, 0.0, -1.0), n);
    float window = ss(0.45, 0.75, -rf.y) * ss(0.55, 0.2, abs(rf.x - lv.x * 0.5));
    c = mix(c, envAt(n), pow(1.0 - clamp(n.z, 0.0, 1.0), 3.0) * 0.25 * uGloss);
    c += float3(1.0) * window * 0.12 * uGloss + highlight(n, lv, uGloss);
    return laid(c, d, sh, float3(0.0));
}
"""

private const val NACRE_SKSL = """
uniform float uLustre;
uniform float uShift;
uniform float uLines;
uniform float uTone;
uniform float uShine;

half4 main(float2 p) {
    float r = max(uR, 1.0);
    float2 lv = lightDir();
    float d = lensSd(p);
    float sh = dropShadow(p) * 0.32;
    if (d > 2.0 * uDp) return half4(0.0, 0.0, 0.0, half(clamp(sh, 0.0, 1.0) * uAlpha));
    float3 n = bodyNormal(d, lensG(p), r * 0.85);
    float2 q = (p - uBody) / r;
    float w = fbm4(q * 1.4 + float2(1.3, 7.1));
    float lines = 0.5 + 0.5 * sin((q.y * 1.2 + q.x * 0.5 + w * 0.8) * 30.0);
    // The lustre lies in broad soft zones and rolls across the shell as it moves.
    float ph = dot(n.xy, float2(0.8, 0.6)) * 0.7 + w * 0.5 + (uSway.x * 1.2 + uSway.y * 0.9) * uShift;
    float3 irid = 0.5 + 0.5 * cos(6.2832 * (ph + float3(0.0, 0.33, 0.67)));
    irid = mix(float3(lum(irid)), irid, 0.6);
    float diff = 0.55 + 0.45 * max(dot(n, normalize(float3(lv, 0.7))), 0.0);
    float3 base = mix(float3(0.62, 0.61, 0.65), float3(0.26, 0.26, 0.30), uTone) * diff;
    float zone = ss(0.15, 0.9, 1.0 - n.z) * 0.6 + 0.25;
    float3 c = base * mix(float3(1.0), irid * 1.3, 0.30 * zone * uLustre) * (1.0 - 0.03 * uLines + 0.03 * uLines * lines);
    c = mix(c, envAt(n), pow(1.0 - clamp(n.z, 0.0, 1.0), 3.0) * 0.3);
    c += highlight(n, lv, 0.9 * uShine);
    return laid(c, d, sh, float3(0.0));
}
"""

private const val LUMEN_SKSL = """
uniform float3 uEdgeColour;
uniform float3 uBodyColour;
uniform float uBright;
uniform float uHeart;
uniform float uFlow;
uniform float uGlowAround;
uniform float uBreath;

half4 main(float2 p) {
    float r = max(uR, 1.0);
    float d = lensSd(p);
    float breathe = 1.0 - 0.07 * uBreath + 0.07 * uBreath * sin(uTime * 1.1);
    // It lights the screen around it: added, not painted over.
    float3 glow = uEdgeColour * 0.55 * exp(-max(d, 0.0) / (r * 0.32)) * 0.30 * uGlowAround * breathe * uBright;
    if (d > 2.0 * uDp) return half4(half3(glow * uAlpha), half(0.0));
    float2 ax = uBody - uAnchor;
    float2 dir = length(ax) > 1.0 ? normalize(ax) : float2(uInward, 0.0);
    // Light flows slowly inside it toward the thumb.
    float flow = fbm4((p - uAnchor) / r * 1.3 - dir * uTime * 0.35 * uFlow);
    float inner = ss(0.0, r * 0.95, -d);
    float2 hq = p - mix(uBody, uThumb, 0.4);
    float heart = exp(-dot(hq, hq) / (r * r * 0.22 * max(uHeart, 0.05)));
    float3 c = mix(uEdgeColour * 0.85, uBodyColour, inner);
    c = mix(c, float3(1.0, 0.90, 0.82), heart * 0.85 * min(uHeart, 1.0));
    c *= (1.0 + (flow - 0.5) * 0.30 * min(uFlow, 2.0)) * breathe * uBright;
    // A body of light: the screen behind it dims to a quarter and the light is added.
    float cov = clamp(0.5 - d / (2.0 * uDp), 0.0, 1.0);
    float3 pc = clamp(c, 0.0, 1.0) * cov + glow * (1.0 - cov);
    return half4(half3(pc * uAlpha), half(0.75 * cov * uAlpha));
}
"""
