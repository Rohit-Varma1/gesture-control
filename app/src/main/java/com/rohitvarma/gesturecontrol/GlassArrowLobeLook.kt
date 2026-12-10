package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Glass arrow (2026-10-23, design drafts): Rohit's
 * Water drop showed up too late at his speed (a sliver at 50 ms, still under his thumb at 150 ms),
 * so he asked for "an arrow itself... watery iOS-ish, same glassy depth", and when he picked it:
 * "I need a consistent shape, at least in width, like how an arrow is... don't change width".
 *
 * One body of clear glass: a thumb-wide shaft that runs straight out of the screen's edge and a
 * full, rounded head that points where the swipe goes. Its widths never change: not as it appears,
 * not while the finger moves, not as it leaves. The first build had a low dome where it left the
 * edge, which made its first frames a plump blob ("get rid of the initial plump shape"): now the
 * edge cuts the shaft straight and nothing else is there. It slides out of the edge as one rigid
 * arrow, so its first frame is only its head coming out, never a short, squashed arrow, and it is
 * all out about 60 ms after the swipe is recognised. Only its length follows the swipe, so the
 * head stays [LEAD_DP] past the fingertip, where the thumb does not hide it, up to Longest
 * ([LookParam.ARROW_LONGEST], "limit the length how much it extends... make it configurable"),
 * however long the swipe. It comes out only once the finger has moved [LOCK_DP], pointing the way
 * the finger went from its first frame, and turns again only when the swipe turns a lot.
 *
 * The glass is the drafts' iOS-style lens over the screen as the swipe began: the middle shows the
 * screen as it is, only a band inside the rim bends it (never steep enough to fold writing), and
 * right at the outline it shows softened. A light frosted veil keeps the body visible on any
 * screen, a sheen runs down the shaft into the head, and a fine rim line is light over a dark
 * screen and darker over a light one. The picture is taken at touch-down and can arrive a frame or
 * two after the arrow first shows: until it does, the glass lets the screen itself through and adds
 * only its light, then the picture's bend fades in. It used to show a dim grey stand-in there, which
 * on the Pixel made the first frames a solid grey lump over his icons.
 *
 * Letting go: it holds a beat, then slides straight back into the edge along its own line at full
 * size, fading only at the end. Nothing is thrown off. Below Android 13, or if the program will
 * not compile, a plain translucent arrow is painted.
 *
 * The same arrow in three more materials (2026-10-23, round 9 drafts at
 * design drafts: Rohit marked Coloured glass, Obsidian and
 * Aurora Build, and skipped Pool, Lantern and Mercury): [LobeLook.ARROW_COLOURED],
 * [LobeLook.ARROW_OBSIDIAN] and [LobeLook.ARROW_AURORA]. Shape, motion and ending are this class's,
 * each with its own Width, Reach past thumb, Longest, Shadow and Finish length; only the program
 * that colours it differs ([ArrowMaterial]).
 */
/**
 * [seeThrough] is true on the real screen, where the glass lets the screen through until its picture
 * arrives; a Settings preview has no picture and keeps the dim stand-in so the arrow shows on its card.
 */
internal class GlassArrowLobeLook(private val density: Float, private val seeThrough: Boolean = true) {
    /** What an arrow look is made of. */
    private enum class ArrowMaterial { GLASS, COLOURED, OBSIDIAN, AURORA }

    /** One arrow look's shape dials and material. */
    private class ArrowDials(
        val material: ArrowMaterial,
        val width: LookParam,
        val lead: LookParam,
        val longest: LookParam,
        val shadow: LookParam,
        val finish: LookParam,
    )

    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    /** Where the lobe view's top left corner is on the screen; set on each draw. */
    var viewLeft = 0
    var viewTop = 0

    private var screen: Bitmap? = null
    private var screenLeft = 0
    private var screenTop = 0
    private var screenFade = 0f
    // How much of the picture the glass still shows: all of it while the finger is down, then fading
    // out as the arrow is let go, since whatever the swipe opens changes the screen under it.
    private var pictureLeft = 1f
    private var screenShader: Shader? = null
    private var shaderBitmap: Bitmap? = null
    private var blankShader: Shader? = null
    private val owner = Handler(Looper.myLooper() ?: Looper.getMainLooper())

    // The eighth-size blurred copy of the screen: the softened rim, the frost and how light the screen is.
    private var blur: Bitmap? = null
    private var blurFor: Bitmap? = null
    private var blurJob = 0
    private var blurShader: Shader? = null
    private var blurShaderFor: Bitmap? = null
    private var blurFade = 0f

    private val programs = arrayOfNulls<RuntimeShader>(ArrowMaterial.entries.size)
    private val programFailed = BooleanArray(ArrowMaterial.entries.size)
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val fallbackPath = Path()

    private val angle = FeedbackSpring()
    private val length = FeedbackSpring()
    private var fresh = true
    private var locked = false
    private var lockedAngle = 0f
    private var time = 0f
    private var drewThisSwipe = false
    // The finger has lifted since this swipe began: a live frame after it is a new swipe.
    private var released = false
    // The aurora's own clock, which Motion speeds up or stops, and how far the reflection has swept.
    private var auroraClock = 0f
    private var sweep = 0f
    private var appColor = 0

    // The shape as it was let go, for the slide back.
    private var finaleStartedAt = -1L
    private var capTuning = LookTuning()
    private var capLook = LobeLook.GLASS_ARROW
    private var capBaseX = 0f
    private var capBaseY = 0f
    private var capUx = 0f
    private var capUy = 0f
    private var capLength = 0f
    private var capEdgeX = 0f
    private var capInward = 1f
    private var capFade = 1f

    fun reset() {
        fresh = true
        // Each swipe finds its own direction: kept from the last one, a new swipe came out pointing
        // the old way and swung round once it had gone 40 dp.
        locked = false
        finaleStartedAt = -1L
        drewThisSwipe = false
        released = false
    }

    /** The picture of the screen as the swipe began, in screen pixels; null clears it. */
    fun setScreen(bitmap: Bitmap?, left: Int, top: Int) {
        screen = bitmap
        screenLeft = left
        screenTop = top
        screenFade = 0f
        blur = null
        blurFor = null
        blurFade = 0f
    }

    /** The lobe is gone: let go of the pictures so their memory can be freed. */
    fun dropScreen() {
        // Each material's program still holds the last pictures it was handed; a blank lets them go.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            for (program in programs) {
                if (program == null) continue
                program.setInputShader("uScreen", blankShaderOf())
                program.setInputShader("uBlur", blankShaderOf())
            }
        }
        screen = null
        screenShader = null
        shaderBitmap = null
        blur = null
        blurFor = null
        blurShader = null
        blurShaderFor = null
        blurFade = 0f
    }

    fun draw(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        if (t.live && released) {
            // A new swipe begun while the last arrow was still sliding back (the view stayed up, so
            // nothing reset it): it finds its own direction and slides out of the edge afresh too.
            fresh = true
            locked = false
            drewThisSwipe = false
            released = false
        }
        if (!t.live) {
            released = true
            // A swipe that turned out to run along the edge ends in the band's own finish; the
            // arrow has faded with the dome and does not slide back.
            if (f.justReleased && drewThisSwipe && t.edgeMix < 0.5f) startFinale(t, f, now)
            return
        }
        val dt = frameSeconds
        val tune = t.tuning
        val dials = dialsOf(t.look)
        appColor = t.appColor
        val edgeX = f.edgeX
        val inward = f.inwardSign
        val startX = if (t.startX.isNaN()) edgeX + inward * density * 14f else t.startX - viewLeft
        val startY = if (t.startY.isNaN()) f.center else t.startY - viewTop
        val swipeRadians = Math.toRadians(t.angle.toDouble()).toFloat()
        val fingerX = if (t.fingerX.isNaN()) startX + inward * t.pull * cos(swipeRadians) else t.fingerX - viewLeft
        val fingerY = if (t.fingerY.isNaN()) startY + t.pull * sin(swipeRadians) else t.fingerY - viewTop

        // Which way it points, in the inward frame: 0 straight in, positive down the screen.
        val mx = (fingerX - startX) * inward
        val my = fingerY - startY
        val travel = hypot(mx, my) / density
        val current = atan2(my, max(mx, 0.01f)).coerceIn(-MAX_TILT, MAX_TILT)
        if (!locked && travel >= LOCK_DP) {
            locked = true
            lockedAngle = current
        } else if (locked && travel >= RELOCK_DP && abs(current - lockedAngle) > RELOCK_RADIANS) {
            lockedAngle = current
        }
        // The picture of the screen fades in, and its blurred copy is made, while the direction is still
        // being found, so the arrow comes out already showing them.
        if (dt > 0f) {
            if (screen != null) screenFade = min(1f, screenFade + dt / SCREEN_FADE_SECONDS)
            if (blur != null) blurFade = min(1f, blurFade + dt / SCREEN_FADE_SECONDS)
        }
        screen?.let { if (blurFor !== it) startBlur(it) }
        // Nothing comes out until the swipe's direction is known (about a frame at a quick swipe's
        // speed), so the arrow never appears pointing one way and swings round to another.
        if (!locked) return
        val target = lockedAngle
        if (fresh) {
            angle.snapTo(target)
            time = 0f
            auroraClock = 0f
        }
        angle.step(target, AIM_STIFFNESS, 1f, dt)
        val ux = inward * cos(angle.value)
        val uy = sin(angle.value)

        // How long, from the edge to the tip: far enough for the head to be past the fingertip, never
        // past Longest. It slides out of the edge, so it starts with only its head out.
        val size = size(tune, dials)
        val baseX = edgeX
        val baseY = startY
        val reach = max(0f, (fingerX - baseX) * ux + (fingerY - baseY) * uy) / density
        val lead = LEAD_DP * tune.fraction(dials.lead).coerceIn(0f, 2f)
        val longest = longestDp(tune, dials)
        val wanted = (reach + lead).coerceIn(min(MIN_LENGTH_DP * size, longest), longest) * density
        if (fresh) {
            length.snapTo(wanted * START_FRACTION)
            fresh = false
        }
        length.step(wanted, GROW_STIFFNESS, GROW_DAMPING, dt)
        // Not even the spring's overshoot reaches past the limit.
        val len = length.value.coerceIn(0f, longest * density)
        if (dt > 0f) {
            time += dt
            if (dials.material == ArrowMaterial.AURORA) auroraClock += dt * tune.fraction(LookParam.AURORA_ARROW_MOTION).coerceIn(0f, 4f)
        }
        // Obsidian's reflection sweeps across as it slides out, then rests.
        sweep = -0.4f + 1.1f * (len / wanted.coerceAtLeast(1f)).coerceIn(0f, 1f)
        // It shows at full strength from its first frame, but fades with the dome when the swipe turns
        // out to be along the edge, as every dome look does.
        val alpha = (if (t.failed) 0.6f else 1f) * f.crossfade
        // The last arrow's slide-back plays on until this one comes out.
        finaleStartedAt = -1L
        pictureLeft = 1f
        paint(canvas, tune, dials, baseX, baseY, ux, uy, len, edgeX, inward, alpha, 1f)
        drewThisSwipe = true
        capBaseX = baseX
        capBaseY = baseY
        capUx = ux
        capUy = uy
        capLength = len
        capEdgeX = edgeX
        capInward = inward
    }

    fun finaleActive(now: Long): Boolean {
        if (finaleStartedAt < 0L) return false
        val alive = now - finaleStartedAt < finaleMillis(capTuning, dialsOf(capLook))
        if (!alive) finaleStartedAt = -1L
        return alive
    }

    /** Released: hold a beat, then slide straight back into the edge along its own line at full size. */
    fun drawFinale(canvas: Canvas, now: Long) {
        if (finaleStartedAt < 0L) return
        val tune = capTuning
        val dials = dialsOf(capLook)
        val finish = finishOf(tune, dials)
        val elapsed = (now - finaleStartedAt).toFloat()
        if (frameSeconds > 0f) {
            time += frameSeconds
            if (dials.material == ArrowMaterial.AURORA) auroraClock += frameSeconds * tune.fraction(LookParam.AURORA_ARROW_MOTION).coerceIn(0f, 4f)
        }
        val hold = HOLD_MILLIS * finish
        val p = ((elapsed - hold) / (SLIDE_MILLIS * finish)).coerceIn(0f, 1f)
        val k = p * p
        // Far enough that the head's far corner, the last part out at a slant, is behind the edge too.
        val size = size(tune, dials)
        val headLength = HEAD_LENGTH_DP * density * size
        val headHalfWidth = HEAD_HALF_WIDTH_DP * density * size
        val slant = abs(capUy) / abs(capUx).coerceAtLeast(0.2f)
        val travel = capLength + max(0f, headHalfWidth * slant - headLength) + density * (HEAD_ROUNDING_DP + 16f) * size
        val back = travel * k
        val alpha = capFade * (1f - smooth((k - 0.7f) / 0.3f))
        // The picture is of the screen as the swipe began; what the swipe opens (Quick Apps, the app
        // Back goes to) appears under the arrow now, so the old picture fades and the arrow slides back
        // as clear glass over what is really there. Kept, a red "Car Audio" slid back over Quick Apps.
        pictureLeft = 1f - smooth(elapsed / FINALE_PICTURE_FADE_MILLIS)
        paint(
            canvas, tune, dials, capBaseX - capUx * back, capBaseY - capUy * back, capUx, capUy, capLength,
            capEdgeX, capInward, alpha, 1f - smooth(k),
        )
    }

    private fun startFinale(t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        finaleStartedAt = now
        capTuning = t.tuning
        capLook = t.look
        capFade = f.crossfade
        drewThisSwipe = false
    }

    private fun dialsOf(look: LobeLook): ArrowDials = when (look) {
        LobeLook.ARROW_COLOURED -> COLOURED_DIALS
        LobeLook.ARROW_OBSIDIAN -> OBSIDIAN_DIALS
        LobeLook.ARROW_AURORA -> AURORA_DIALS
        else -> GLASS_DIALS
    }

    private fun size(tune: LookTuning, dials: ArrowDials): Float = tune.fraction(dials.width).coerceIn(0.5f, 2f)

    /** Longest, in dp, but always enough for the whole head and a little shaft. */
    private fun longestDp(tune: LookTuning, dials: ArrowDials): Float =
        max(tune[dials.longest].toFloat(), HEAD_LENGTH_DP * size(tune, dials) + SHAFT_SHOWN_DP)

    private fun finishOf(tune: LookTuning, dials: ArrowDials): Float = tune.fraction(dials.finish).coerceIn(0.3f, 3f)

    private fun finaleMillis(tune: LookTuning, dials: ArrowDials): Long =
        ((HOLD_MILLIS + SLIDE_MILLIS) * finishOf(tune, dials)).toLong() + 16L

    /** The Coloured arrow's glass: the app's colour (if it has one) or the user's own, full and bright; the program deepens it. */
    private fun colouredTint(tune: LookTuning): FloatArray {
        var hue = tune[LookParam.COLOURED_ARROW_HUE].toFloat()
        if (tune[LookParam.COLOURED_ARROW_SOURCE] == 0 && appColor != 0) {
            val hsv = FloatArray(3)
            Color.colorToHSV(appColor, hsv)
            if (hsv[1] > 0.12f) hue = hsv[0]
        }
        val rgb = Color.HSVToColor(floatArrayOf(hue, 0.70f, 1f))
        return floatArrayOf(Color.red(rgb) / 255f, Color.green(rgb) / 255f, Color.blue(rgb) / 255f)
    }

    private fun paint(
        canvas: Canvas,
        tune: LookTuning,
        dials: ArrowDials,
        baseX: Float,
        baseY: Float,
        ux: Float,
        uy: Float,
        len: Float,
        edgeX: Float,
        inward: Float,
        alpha: Float,
        glow: Float,
    ) {
        if (alpha <= 0.01f) return
        val size = size(tune, dials)
        val shaft = SHAFT_RADIUS_DP * density * size
        val headLength = HEAD_LENGTH_DP * density * size
        val headHalfWidth = HEAD_HALF_WIDTH_DP * density * size
        val tipX = baseX + ux * len
        val tipY = baseY + uy * len
        // The shaft starts this far behind the edge, so at any slant the edge cuts it straight and its
        // rounded end is never on screen.
        val across = abs(ux).coerceAtLeast(0.2f)
        val tail = shaft * (1f + abs(uy) / across) + headLength + density * 24f
        // What can show: the tip, the head's two back corners and where the shaft crosses the edge.
        val cornerX = -uy * headHalfWidth
        val cornerY = ux * headHalfWidth
        val backX = tipX - ux * headLength
        val backY = tipY - uy * headLength
        val crossing = shaft / across
        val margin = density * 26f
        val left = minOf(baseX, tipX, backX + cornerX, backX - cornerX) - margin
        val right = maxOf(baseX, tipX, backX + cornerX, backX - cornerX) + margin
        val top = minOf(baseY - crossing, tipY, backY + cornerY, backY - cornerY) - margin
        val bottom = maxOf(baseY + crossing, tipY, backY + cornerY, backY - cornerY) + margin
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canvas.isHardwareAccelerated) {
            val shader = runCatching {
                setUp(tune, dials, baseX, baseY, ux, uy, tipX, tipY, edgeX, inward, shaft, headLength, headHalfWidth, tail, alpha, glow)
            }.onFailure { Log.w(TAG, "Could not set up the ${dials.material} arrow", it) }.getOrNull()
            if (shader != null) {
                shaderPaint.shader = shader
                shaderPaint.alpha = 255
                canvas.drawRect(left, top, right, bottom, shaderPaint)
                shaderPaint.shader = null
                return
            }
        }
        paintFallback(canvas, baseX, baseY, ux, uy, tipX, tipY, shaft, headLength, headHalfWidth, tail, alpha)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun setUp(
        tune: LookTuning,
        dials: ArrowDials,
        baseX: Float,
        baseY: Float,
        ux: Float,
        uy: Float,
        tipX: Float,
        tipY: Float,
        edgeX: Float,
        inward: Float,
        shaft: Float,
        headLength: Float,
        headHalfWidth: Float,
        tail: Float,
        alpha: Float,
        glow: Float,
    ): Shader? {
        val which = dials.material.ordinal
        if (programFailed[which]) return null
        val shader = programs[which] ?: runCatching { RuntimeShader(sourceOf(dials.material)) }
            .onFailure {
                programFailed[which] = true
                Log.w(TAG, "The ${dials.material} arrow falls back to its painted version", it)
            }
            .getOrNull()
            ?.also { programs[which] = it }
            ?: return null
        bindScreen(shader)
        bindBlur(shader)
        shader.setFloatUniform("uEdge", edgeX)
        shader.setFloatUniform("uInward", inward)
        shader.setFloatUniform("uBase", baseX, baseY)
        shader.setFloatUniform("uDir", ux, uy)
        shader.setFloatUniform("uTip", tipX, tipY)
        shader.setFloatUniform("uSize", shaft, headLength, headHalfWidth, HEAD_ROUNDING_DP * density * (headHalfWidth / (HEAD_HALF_WIDTH_DP * density)))
        shader.setFloatUniform("uTail", tail)
        shader.setFloatUniform("uClear", if (seeThrough) 1f else 0f)
        shader.setFloatUniform("uDp", density)
        shader.setFloatUniform("uAlpha", alpha)
        shader.setFloatUniform("uTime", time % 1000f)
        when (dials.material) {
            ArrowMaterial.GLASS -> shader.setFloatUniform(
                "uLook",
                tune.fraction(LookParam.ARROW_BEND),
                tune.fraction(LookParam.ARROW_FROST),
                tune.fraction(LookParam.ARROW_SHEEN),
                tune.fraction(LookParam.ARROW_SHADOW),
            )
            ArrowMaterial.COLOURED -> {
                val tint = colouredTint(tune)
                shader.setFloatUniform("uLook", tune.fraction(LookParam.COLOURED_ARROW_BEND), 1f, 1f, tune.fraction(dials.shadow))
                shader.setFloatUniform("uMat", tint[0], tint[1], tint[2], tune.fraction(LookParam.COLOURED_ARROW_DEPTH))
                shader.setFloatUniform("uMat2", tune.fraction(LookParam.COLOURED_ARROW_INNER), tune.fraction(LookParam.COLOURED_ARROW_POOL), 0f, 0f)
            }
            ArrowMaterial.OBSIDIAN -> {
                shader.setFloatUniform("uLook", 1f, 1f, 1f, tune.fraction(dials.shadow))
                shader.setFloatUniform(
                    "uMat",
                    tune.fraction(LookParam.OBSIDIAN_ARROW_DARKNESS),
                    tune.fraction(LookParam.OBSIDIAN_ARROW_EDGE),
                    tune.fraction(LookParam.OBSIDIAN_ARROW_SWEEP),
                    tune.fraction(LookParam.OBSIDIAN_ARROW_CREST),
                )
                shader.setFloatUniform("uMat2", sweep, 0f, 0f, 0f)
            }
            ArrowMaterial.AURORA -> {
                shader.setFloatUniform("uLook", 1f, 1f, 1f, tune.fraction(dials.shadow))
                shader.setFloatUniform(
                    "uMat",
                    tune.fraction(LookParam.AURORA_ARROW_CURTAINS),
                    tune.fraction(LookParam.AURORA_ARROW_RAYS),
                    tune.fraction(LookParam.AURORA_ARROW_GLOW),
                    0f,
                )
                // It wakes over 140 ms as it comes out and dims as it slides back.
                shader.setFloatUniform("uMat2", auroraClock % 1000f, smooth(time / 0.14f) * glow, 0f, 0f)
            }
        }
        return shader
    }

    /** Hands the picture of the screen to the program, or a dim stand-in until it arrives. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindScreen(shader: RuntimeShader) {
        val bitmap = screen?.takeIf { !it.isRecycled }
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
            shader.setFloatUniform("uHasScreen", screenFade * pictureLeft)
        } else {
            shader.setInputShader("uScreen", blankShaderOf())
            shader.setFloatUniform("uScreenOff", 0f, 0f)
            shader.setFloatUniform("uScreenMax", 0f, 0f)
            shader.setFloatUniform("uHasScreen", 0f)
        }
    }

    /** The blurred copy of the screen, an eighth its size, once the worker has made it. */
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

    /** Makes the eighth-size blurred copy of [sharp] on a worker and hands it over here. */
    private fun startBlur(sharp: Bitmap) {
        blurFor = sharp
        val job = ++blurJob
        BLUR_WORKER.execute {
            val made = runCatching { eighthBlur(sharp) }
                .onFailure { Log.w(TAG, "Could not blur the arrow's picture", it) }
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

    /** Below Android 13: the same outline as a plain translucent arrow with a light rim. */
    private fun paintFallback(
        canvas: Canvas,
        baseX: Float,
        baseY: Float,
        ux: Float,
        uy: Float,
        tipX: Float,
        tipY: Float,
        shaft: Float,
        headLength: Float,
        headHalfWidth: Float,
        tail: Float,
        alpha: Float,
    ) {
        val vx = -uy
        val vy = ux
        val backX = tipX - ux * headLength
        val backY = tipY - uy * headLength
        val endX = baseX - ux * tail
        val endY = baseY - uy * tail
        fallbackPath.reset()
        fallbackPath.moveTo(endX + vx * shaft, endY + vy * shaft)
        fallbackPath.lineTo(backX + vx * shaft, backY + vy * shaft)
        fallbackPath.lineTo(backX + vx * headHalfWidth, backY + vy * headHalfWidth)
        fallbackPath.lineTo(tipX, tipY)
        fallbackPath.lineTo(backX - vx * headHalfWidth, backY - vy * headHalfWidth)
        fallbackPath.lineTo(backX - vx * shaft, backY - vy * shaft)
        fallbackPath.lineTo(endX - vx * shaft, endY - vy * shaft)
        fallbackPath.close()
        fillPaint.color = Color.argb((70 * alpha).toInt(), 232, 240, 255)
        canvas.drawPath(fallbackPath, fillPaint)
        rimPaint.strokeWidth = density * 1.5f
        rimPaint.color = Color.argb((150 * alpha).toInt(), 255, 255, 255)
        canvas.drawPath(fallbackPath, rimPaint)
    }

    private fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    companion object {
        private const val TAG = "GestureGlassArrow"
        private val GLASS_DIALS = ArrowDials(
            ArrowMaterial.GLASS, LookParam.ARROW_WIDTH, LookParam.ARROW_LEAD, LookParam.ARROW_LONGEST,
            LookParam.ARROW_SHADOW, LookParam.ARROW_FINISH,
        )
        private val COLOURED_DIALS = ArrowDials(
            ArrowMaterial.COLOURED, LookParam.COLOURED_ARROW_WIDTH, LookParam.COLOURED_ARROW_LEAD,
            LookParam.COLOURED_ARROW_LONGEST, LookParam.COLOURED_ARROW_SHADOW, LookParam.COLOURED_ARROW_FINISH,
        )
        private val OBSIDIAN_DIALS = ArrowDials(
            ArrowMaterial.OBSIDIAN, LookParam.OBSIDIAN_ARROW_WIDTH, LookParam.OBSIDIAN_ARROW_LEAD,
            LookParam.OBSIDIAN_ARROW_LONGEST, LookParam.OBSIDIAN_ARROW_SHADOW, LookParam.OBSIDIAN_ARROW_FINISH,
        )
        private val AURORA_DIALS = ArrowDials(
            ArrowMaterial.AURORA, LookParam.AURORA_ARROW_WIDTH, LookParam.AURORA_ARROW_LEAD,
            LookParam.AURORA_ARROW_LONGEST, LookParam.AURORA_ARROW_SHADOW, LookParam.AURORA_ARROW_FINISH,
        )

        private fun sourceOf(material: ArrowMaterial): String = ARROW_COMMON_SKSL + when (material) {
            ArrowMaterial.GLASS -> GLASS_MAIN_SKSL
            ArrowMaterial.COLOURED -> COLOURED_MAIN_SKSL
            ArrowMaterial.OBSIDIAN -> OBSIDIAN_MAIN_SKSL
            ArrowMaterial.AURORA -> AURORA_MAIN_SKSL
        }
        // The arrow's fixed proportions at Width 100%, in dp.
        private const val SHAFT_RADIUS_DP = 20f
        private const val HEAD_LENGTH_DP = 60f
        private const val HEAD_HALF_WIDTH_DP = 52f
        private const val HEAD_ROUNDING_DP = 12f
        // How far the head leads the fingertip, how short it may be (Longest is the other end), and
        // how much shaft shows at the least even when Longest is set below the head.
        private const val LEAD_DP = 70f
        private const val MIN_LENGTH_DP = 150f
        private const val SHAFT_SHOWN_DP = 16f
        // It starts this share of the way out, only its head showing, and is all out in about 60 ms.
        private const val START_FRACTION = 0.35f
        private const val GROW_STIFFNESS = 1300f
        private const val GROW_DAMPING = 0.6f
        // Its direction is taken after this much travel, and taken again only for a big turn.
        private const val LOCK_DP = 10f
        private const val RELOCK_DP = 40f
        private const val RELOCK_RADIANS = 0.21f
        private const val AIM_STIFFNESS = 4900f
        private const val MAX_TILT = 1.2217f
        // The ending: a beat, then the slide back into the edge.
        private const val HOLD_MILLIS = 110f
        private const val SLIDE_MILLIS = 180f
        private const val FINALE_PICTURE_FADE_MILLIS = 90f
        private const val SCREEN_FADE_SECONDS = 0.08f
        private val BLUR_WORKER = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "gesture-arrow-blur") }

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

// Positions are the lobe view's pixels. The output is premultiplied: the glass covers what is under
// it with the screen as the swipe began, and the shadow outside only darkens.
private const val ARROW_COMMON_SKSL = """
uniform shader uScreen;
uniform float2 uScreenOff;
uniform float2 uScreenMax;
uniform float uHasScreen;
uniform float uClear;
uniform shader uBlur;
uniform float uBlurScale;
uniform float2 uBlurMax;
uniform float uHasBlur;
uniform float uEdge;
uniform float uInward;
uniform float2 uBase;
uniform float2 uDir;
uniform float2 uTip;
uniform float4 uSize;
uniform float uTail;
uniform float uDp;
uniform float uAlpha;
uniform float uTime;
uniform float4 uLook;
uniform float4 uMat;
uniform float4 uMat2;

// smoothstep whose edges may run either way.
float ss(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}
float sq(float x) { return x * x; }
float lum(float3 c) { return dot(c, float3(0.299, 0.587, 0.114)); }

// A dim stand-in for the screen until its picture arrives.
float3 stand(float2 p) {
    return mix(float3(0.13, 0.12, 0.18), float3(0.20, 0.19, 0.26), clamp((p.y - uBase.y) / (300.0 * uDp) + 0.5, 0.0, 1.0));
}

// How much of the picture to use in place of the stand-in: on the real screen all of it whenever one is
// bound (uScreenMax is 0 when none is; its fade in and out is done at the output, over the screen
// itself); in a preview, the fade itself.
float pictureWeight() { return uClear > 0.5 ? step(0.5, uScreenMax.x) : uHasScreen; }

float3 behind(float2 p) {
    float2 c = clamp(p + uScreenOff, float2(0.5), max(uScreenMax, float2(0.5)));
    return mix(stand(p), float3(uScreen.eval(c).rgb), pictureWeight());
}

// The screen softened: the blurred copy once it is here, a small ring of taps over the sharp one until then.
float3 soft(float2 p) {
    float3 ring = behind(p);
    for (int i = 0; i < 8; i++) {
        float a = float(i) * 0.7854 + 0.3;
        ring += behind(p + float2(cos(a), sin(a)) * 6.0 * uDp);
    }
    ring /= 9.0;
    if (uHasBlur <= 0.001) return ring;
    float2 q = clamp((p + uScreenOff) / uBlurScale, float2(0.5), max(uBlurMax, float2(0.5)));
    float3 b = mix(stand(p), float3(uBlur.eval(q).rgb), pictureWeight());
    return mix(ring, b, uHasBlur);
}

// The screen seen through glass, red bent a little less and blue a little more than green.
float3 refr(float2 p, float2 off, float disp) {
    return float3(behind(p + off * (1.0 - disp)).r, behind(p + off).g, behind(p + off * (1.0 + disp)).b);
}

float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

float sdCapsule(float2 p, float2 a, float2 b, float r) {
    float2 pa = p - a;
    float2 ba = b - a;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 0.001), 0.0, 1.0);
    return length(pa - ba * h) - r;
}

float sdTri(float2 p, float2 p0, float2 p1, float2 p2) {
    float2 e0 = p1 - p0;
    float2 e1 = p2 - p1;
    float2 e2 = p0 - p2;
    float2 v0 = p - p0;
    float2 v1 = p - p1;
    float2 v2 = p - p2;
    float2 pq0 = v0 - e0 * clamp(dot(v0, e0) / dot(e0, e0), 0.0, 1.0);
    float2 pq1 = v1 - e1 * clamp(dot(v1, e1) / dot(e1, e1), 0.0, 1.0);
    float2 pq2 = v2 - e2 * clamp(dot(v2, e2) / dot(e2, e2), 0.0, 1.0);
    float s = sign(e0.x * e2.y - e0.y * e2.x);
    float2 d = min(min(float2(dot(pq0, pq0), s * (v0.x * e0.y - v0.y * e0.x)),
                       float2(dot(pq1, pq1), s * (v1.x * e1.y - v1.y * e1.x))),
                   float2(dot(pq2, pq2), s * (v2.x * e2.y - v2.y * e2.x)));
    return -sqrt(d.x) * sign(d.y);
}

// The shaft starts uTail behind where it crosses the edge (uBase), so the edge cuts it straight:
// no foot, no cap, the same width all the way out.
float bodySd(float2 p) {
    float2 u = uDir;
    float2 v = float2(-u.y, u.x);
    float r = uSize.x;
    float hl = uSize.y;
    float hw = uSize.z;
    float rr = uSize.w;
    float2 back = uTip - u * hl;
    float head = sdTri(p, uTip - u * rr * 1.3, back + v * (hw - rr), back - v * (hw - rr)) - rr;
    float shaft = sdCapsule(p, uBase - u * uTail, back + u * hl * 0.3, r);
    return smin(shaft, head, 12.0 * uDp);
}

// Height from the distance averaged over a small ring, so the joins and the head carry no creases.
float bodyH(float2 p) {
    float rr = 4.0 * uDp;
    float ds = 0.4 * bodySd(p) + 0.15 * (bodySd(p + float2(rr, 0.0)) + bodySd(p - float2(rr, 0.0)) + bodySd(p + float2(0.0, rr)) + bodySd(p - float2(0.0, rr)));
    float u = clamp(-ds / uSize.x, 0.0, 1.0);
    return uSize.x * 0.9 * sqrt(1.0 - (1.0 - u) * (1.0 - u));
}

// The middle shows the screen as it is; only a band inside the rim bends it, easing to nothing at the outline.
float2 rimBend(float d, float2 nxy, float maxPx, float bandPx) {
    float x = clamp(-d / bandPx, 0.0, 1.0);
    float l = length(nxy);
    return l > 0.0001 ? -nxy / l * maxPx * sin(3.1416 * x) : float2(0.0);
}

float2 lightDir() { return normalize(float2(-0.5, -0.65)); }

float3 highlight(float3 n, float sharp) {
    float3 l = normalize(float3(lightDir(), 0.75));
    float nh = max(dot(n, normalize(l + float3(0.0, 0.0, 1.0))), 0.0);
    return float3(1.0) * (pow(nh, sharp) * 1.1 + pow(nh, 12.0) * 0.05);
}

float3 envAt(float3 n) { return mix(float3(0.24, 0.25, 0.33), float3(0.74, 0.78, 0.90), clamp(0.5 - n.y * 0.8, 0.0, 1.0)); }

// Light screened over the glass, capped below white: a bright screen stays as it is.
float3 addLight(float3 c, float3 l) { return 1.0 - (1.0 - clamp(c, 0.0, 1.0)) * (1.0 - min(l, float3(0.85))); }

// What the materials share beyond the glass: where a point is along and across the arrow, how deep
// inside it is, the light a rounded body gathers on its far side, a studio to mirror, and the finish.
float alongOf(float2 p) { return dot(p - uBase, uDir); }
float acrossOf(float2 p) { return dot(p - uBase, float2(-uDir.y, uDir.x)); }
float halfAt(float a) {
    float hb = dot(uTip - uBase, uDir) - uSize.y;
    float head = max(uSize.z * (1.0 - (a - hb) / uSize.y), uSize.x * 0.6);
    return mix(uSize.x, head, ss(hb - 6.0 * uDp, hb + 6.0 * uDp, a));
}
float depthIn(float2 p, float d) { return clamp(-d / max(halfAt(alongOf(p)), 1.0), 0.0, 1.0); }
float farFocus(float2 p, float d, float3 n) {
    float ln = length(n.xy);
    float far = ln > 0.0001 ? clamp(-dot(n.xy / ln, lightDir()), 0.0, 1.0) : 0.0;
    return exp(-sq((depthIn(p, d) - 0.32) / 0.16)) * far;
}
float3 studio(float3 r) {
    float up = -r.y;
    float3 sky = mix(float3(0.06, 0.065, 0.08), float3(0.82, 0.86, 0.93), ss(-0.45, 0.75, up));
    float box = exp(-sq((r.x + 0.42) / 0.30) - sq((r.y + 0.50) / 0.26));
    float strip = exp(-sq((r.x - 0.55) / 0.10)) * ss(-0.6, 0.2, up) * 0.35;
    return sky + float3(1.0, 0.99, 0.97) * box * 0.65 + float3(0.9, 0.95, 1.0) * strip;
}
// Slopes one-sided at the screen's edge, so no stripe runs down it.
float3 arrowNormal(float2 p) {
    float e = 1.5 * uDp;
    float xa = p.x + e;
    float xb = p.x - e;
    if (uInward < 0.0) { xa = min(xa, uEdge - 0.5); } else { xb = max(xb, uEdge + 0.5); }
    float gx = (bodyH(float2(xa, p.y)) - bodyH(float2(xb, p.y))) / max(xa - xb, 0.5);
    float gy = (bodyH(p + float2(0.0, 1.5 * uDp)) - bodyH(p - float2(0.0, 1.5 * uDp))) / (3.0 * uDp);
    return normalize(float3(-gx, -gy, 1.0));
}
float rimLineOf(float d, float3 n) {
    float rl = exp(-sq((-d / uDp - 1.0) / 0.7));
    float ln = length(n.xy);
    float facing = ln > 0.0001 ? clamp(dot(n.xy / ln, lightDir()) * 0.5 + 0.5, 0.0, 1.0) : 0.5;
    return rl * (0.35 + 0.65 * facing);
}
// The glass's finish over the picture: what is dark lifted a little, the sky in its slopes, the rim
// line (light over a dark screen, darker over a light one) and the highlights.
float3 glassFinish(float3 c, float3 n, float d, float bl) {
    c = c * float3(0.975, 0.985, 1.0) + float3(0.06, 0.07, 0.10) * (1.0 - lum(c)) * (1.0 - bl);
    float tilt = (0.04 + pow(1.0 - clamp(n.z, 0.0, 1.0), 2.5) * 0.4) * (1.0 - 0.8 * bl);
    c = mix(c, envAt(n), tilt);
    float rl = rimLineOf(d, n);
    c *= 1.0 - rl * 0.22 * bl;
    float3 hl = highlight(n, 140.0) * 0.55 + highlight(n, 30.0) * 0.06 + float3(0.92, 0.96, 1.0) * rl * 0.30 * (1.0 - bl);
    return addLight(c, hl);
}
// The same finish over the screen itself, for when there is no picture to bend (see the glass's main):
// the light laid over the screen (rgb) and how much of the screen still shows (a). [add] is the body's
// own light, [cover] how much of the screen the body hides on its own.
float4 glassOver(float3 add, float cover, float3 n, float d) {
    float bn = 0.4;
    float tiltN = (0.04 + pow(1.0 - clamp(n.z, 0.0, 1.0), 2.5) * 0.4) * (1.0 - 0.8 * bn);
    float rl = rimLineOf(d, n);
    float rimDarkN = rl * 0.22 * bn;
    float3 h = min(highlight(n, 140.0) * 0.55 + highlight(n, 30.0) * 0.06 + float3(0.92, 0.96, 1.0) * rl * 0.30 * (1.0 - bn), float3(0.85));
    float hs = max(max(h.r, h.g), h.b);
    float keep = (1.0 - cover) * (1.0 - tiltN) * (1.0 - rimDarkN) * (1.0 - hs);
    float3 lift = float3(0.06, 0.07, 0.10) * (1.0 - bn) * (1.0 - bn);
    float3 over = ((add + lift) * (1.0 - tiltN) + envAt(n) * tiltN) * (1.0 - rimDarkN) * (1.0 - hs) + h;
    return float4(over, keep);
}
// Premultiplied: the body (the picture's version c, or over the screen itself until the picture is
// here), its shadow outside, and light it throws on the screen beside it.
half4 bodyOut(float3 c, float4 over, float a, float k, float shA, float3 outLight) {
    float3 col = mix(over.rgb, c, k);
    float body = a * mix(1.0 - over.a, 1.0, k);
    float outside = 1.0 - body;
    return half4(half3(col * a + outLight * outside), half(body + shA * outside));
}

"""

// Clear glass: the Glass arrow as Rohit approved it.
private const val GLASS_MAIN_SKSL = """
half4 main(float2 fc) {
    float2 p = fc;
    float d = bodySd(p);
    float sd = bodySd(p - float2(3.0, 5.0) * uDp);
    float sh = 0.08 * uLook.w * (1.0 - ss(-2.0 * uDp, 16.0 * uDp, sd)) * ss(-0.5, 1.5, d);
    if (d > 2.0) return half4(0.0, 0.0, 0.0, half(sh * uAlpha));
    // How light the screen is here, from its blurred copy, so no writing leaves a ghost.
    float bl = lum(soft(p));
    // Slopes, one-sided at the screen's edge so no stripe runs down it.
    float e = 1.5 * uDp;
    float xa = p.x + e;
    float xb = p.x - e;
    if (uInward < 0.0) { xa = min(xa, uEdge - 0.5); } else { xb = max(xb, uEdge + 0.5); }
    float gx = (bodyH(float2(xa, p.y)) - bodyH(float2(xb, p.y))) / max(xa - xb, 0.5);
    float gy = (bodyH(p + float2(0.0, e)) - bodyH(p - float2(0.0, e))) / (2.0 * e);
    float3 n = normalize(float3(-gx, -gy, 1.0));
    // The glass: the rim band bends the screen (never steeper than writing can take), the outline softens it.
    float bend = uLook.x;
    float2 off = rimBend(d, n.xy, 5.0 * uDp * bend, 20.0 * uDp);
    float edgeSoft = 1.0 - ss(0.0, 11.0 * uDp, -d);
    float inner = ss(0.0, 6.0 * uDp, -d);
    float3 c = mix(refr(p, off, 0.015 * (1.0 - inner)), soft(p + off), edgeSoft);
    // A light frosted veil, so the body shows on any screen.
    c = mix(c, soft(p + off) * 1.05 + float3(0.025, 0.03, 0.04), clamp(0.38 * uLook.y, 0.0, 0.9) * inner);
    // A sheen running down the shaft into the head.
    float along = dot(p - uBase, uDir);
    float total = max(dot(uTip - uBase, uDir), 1.0);
    float run = fract(along / total * 1.4 - uTime * 2.2);
    float3 sheen = float3(0.82, 0.92, 1.0) * exp(-sq((run - 0.5) * 6.0)) * 0.08 * uLook.z * inner * ss(0.0, 0.25, along / total);
    c += sheen;
    // What is dark behind clear glass is lifted a little (never over a light screen), then the sky,
    // the highlights and a fine rim line: light over a dark screen, darker over a light one.
    c = c * float3(0.975, 0.985, 1.0) + float3(0.06, 0.07, 0.10) * (1.0 - lum(c)) * (1.0 - bl);
    float tilt = (0.04 + pow(1.0 - clamp(n.z, 0.0, 1.0), 2.5) * 0.4) * (1.0 - 0.8 * bl);
    c = mix(c, envAt(n), tilt);
    float rl = exp(-sq((-d / uDp - 1.0) / 0.7));
    float ln = length(n.xy);
    float facing = ln > 0.0001 ? clamp(dot(n.xy / ln, lightDir()) * 0.5 + 0.5, 0.0, 1.0) : 0.5;
    rl *= 0.35 + 0.65 * facing;
    float rimDark = rl * 0.22 * bl;
    c *= 1.0 - rimDark;
    float3 hl = highlight(n, 140.0) * 0.55 + highlight(n, 30.0) * 0.06 + float3(0.92, 0.96, 1.0) * rl * 0.30 * (1.0 - bl);
    c = addLight(c, hl);
    float a = ss(1.0, -1.0, d) * uAlpha;
    // On the real screen, until the picture of the screen is here (and again as the arrow is let go,
    // when the screen under it changes), the glass is drawn over the screen itself: everything above
    // but the bend and the frost's blur, written as light added over the screen (rgb) and how much of
    // the screen it covers (alpha). The picture fades in and out over that, so the first frames are
    // clear glass, never a grey body. A preview has no picture and keeps the stand-in.
    // How light the screen is there is not known (no picture yet, or one of a screen that has since
    // changed), so this glass takes a middle value: a light rim over a dark screen, a darker one and
    // shaded slopes over a light one.
    float k = uClear > 0.5 ? uHasScreen : 1.0;
    float bn = 0.4;
    float tiltN = (0.04 + pow(1.0 - clamp(n.z, 0.0, 1.0), 2.5) * 0.4) * (1.0 - 0.8 * bn);
    float rimDarkN = rl * 0.22 * bn;
    float3 h = min(highlight(n, 140.0) * 0.55 + highlight(n, 30.0) * 0.06 + float3(0.92, 0.96, 1.0) * rl * 0.30 * (1.0 - bn), float3(0.85));
    float hs = max(max(h.r, h.g), h.b);
    float keep = (1.0 - tiltN) * (1.0 - rimDarkN) * (1.0 - hs);
    float3 lift = float3(0.06, 0.07, 0.10) * (1.0 - bn) * (1.0 - bn);
    float3 over = ((lift + sheen) * (1.0 - tiltN) + envAt(n) * tiltN) * (1.0 - rimDarkN) * (1.0 - hs) + h;
    float3 col = mix(over, c, k);
    float body = a * mix(1.0 - keep, 1.0, k);
    float aOut = body + sh * uAlpha * (1.0 - body);
    return half4(half3(col * a), half(aOut));
}
"""

private const val COLOURED_MAIN_SKSL = """
// Coloured glass. uMat: the tint (r, g, b) and Depth of colour; uMat2: Inner light, Coloured light.
half4 main(float2 fc) {
    float2 p = fc;
    float d = bodySd(p);
    float sd = bodySd(p - float2(3.0, 5.0) * uDp);
    float sh = 0.08 * 0.6 * uLook.w * (1.0 - ss(-2.0 * uDp, 16.0 * uDp, sd)) * ss(-0.5, 1.5, d);
    float3 tint = uMat.rgb;
    float3 tn = tint / max(max(tint.r, tint.g), max(tint.b, 0.001));
    float bl = lum(soft(p));
    // The light through the glass lies on the screen to its lower right as a soft pool of its colour.
    float dq = bodySd(p - float2(8.0, 13.0) * uDp);
    float pool = (1.0 - ss(-12.0 * uDp, 16.0 * uDp, dq)) * ss(0.0, 4.0 * uDp, d);
    float3 outLight = tn * 0.16 * uMat2.y * pool * (1.0 - 0.6 * bl) * uAlpha;
    if (d > 2.0) return half4(half3(outLight), half(sh * uAlpha));
    float3 n = arrowNormal(p);
    float inner = ss(0.0, 6.0 * uDp, -d);
    float k = depthIn(p, d);
    float2 off = rimBend(d, n.xy, 6.0 * uDp * uLook.x, 20.0 * uDp);
    float edgeSoft = 1.0 - ss(0.0, 11.0 * uDp, -d);
    float3 seen = mix(refr(p, off, 0.02 * (1.0 - inner)), soft(p + off), edgeSoft);
    seen = mix(seen, soft(p + off), 0.35 * inner);
    // What is not its colour is taken away, more through the thick middle; the colour glows a little of itself.
    float depth = uMat.a;
    float3 trans = pow(clamp(tn, float3(0.03), float3(1.0)), float3((0.5 + 1.5 * k) * depth));
    float3 glow = tint * (0.10 + 0.14 * k) * (0.45 / max(lum(tint), 0.45)) * min(depth, 1.5);
    float3 focus = mix(tn, float3(1.0), 0.45) * farFocus(p, d, n) * 0.55 * uMat2.x;
    float3 c = addLight(seen * trans * 1.05 + glow, focus);
    c = glassFinish(c, n, d, bl);
    float keepS = (trans.r + trans.g + trans.b) / 3.0;
    float4 over = glassOver(glow + focus + tn * 0.30 * (1.0 - keepS), 1.0 - keepS, n, d);
    float a = ss(1.0, -1.0, d) * uAlpha;
    return bodyOut(c, over, a, uClear > 0.5 ? uHasScreen : 1.0, sh * uAlpha, outLight);
}
"""

private const val OBSIDIAN_MAIN_SKSL = """
// Obsidian. uMat: Darkness, Edge shine, Sweep, Crest light; uMat2: where the sweep is along it (0 to 1).
half4 main(float2 fc) {
    float2 p = fc;
    float d = bodySd(p);
    float sd = bodySd(p - float2(3.0, 5.0) * uDp);
    float sh = 0.08 * 1.8 * uLook.w * (1.0 - ss(-2.0 * uDp, 16.0 * uDp, sd)) * ss(-0.5, 1.5, d);
    if (d > 2.0) return half4(0.0, 0.0, 0.0, half(sh * uAlpha));
    float3 n = arrowNormal(p);
    float inner = ss(0.0, 6.0 * uDp, -d);
    float2 off = rimBend(d, n.xy, 5.0 * uDp, 20.0 * uDp);
    // Smoked glass, the screen dim in it, never a black slab.
    float gain = clamp(0.66 - 0.22 * uMat.x, 0.08, 0.9);
    float3 smoke = float3(0.050, 0.056, 0.074) * (0.6 + 0.4 * uMat.x);
    float3 c = soft(p + off) * gain + smoke;
    // Its rounded edges mirror a soft studio.
    float3 r = float3(2.0 * n.z * n.xy, 2.0 * n.z * n.z - 1.0);
    float fres = clamp(pow(1.0 - clamp(n.z, 0.0, 1.0), 1.4) * 1.1 * uMat.y, 0.0, 0.85);
    float3 env = studio(r) * 0.85;
    c = mix(c, env, fres);
    // One softbox sweeping across as it slides out, then resting; a sharp line of light along its crest.
    float along = alongOf(p) / max(dot(uTip - uBase, uDir), 1.0);
    float across = acrossOf(p) / max(uSize.z, 1.0);
    float3 sweepLight = float3(0.72, 0.78, 0.90) * exp(-sq((along + 0.30 * across - uMat2.x) / 0.16)) * inner * 0.16 * uMat.z;
    float3 crest = highlight(n, 220.0) * 0.9 * uMat.w + highlight(n, 40.0) * 0.06;
    c = addLight(addLight(c, sweepLight), crest);
    // Over the screen itself: the same smoke (the screen times the gain), the edges and the light.
    float3 h = min(crest + sweepLight, float3(0.85));
    float hs = max(max(h.r, h.g), h.b);
    float4 over = float4((smoke * (1.0 - fres) + env * fres) * (1.0 - hs) + h, gain * (1.0 - fres) * (1.0 - hs));
    float a = ss(1.0, -1.0, d) * uAlpha;
    return bodyOut(c, over, a, uClear > 0.5 ? uHasScreen : 1.0, sh * uAlpha, float3(0.0));
}
"""

private const val AURORA_MAIN_SKSL = """
// Aurora. uMat: Curtains, Rays, Glow on the screen; uMat2: the aurora's clock (s), how awake it is (0 to 1).
half4 main(float2 fc) {
    float2 p = fc;
    float d = bodySd(p);
    float sd = bodySd(p - float2(3.0, 5.0) * uDp);
    float sh = 0.08 * uLook.w * (1.0 - ss(-2.0 * uDp, 16.0 * uDp, sd)) * ss(-0.5, 1.5, d);
    float s = uMat2.y;
    float3 outLight = float3(0.20, 0.80, 0.62) * 0.08 * uMat.z * s * exp(-max(d, 0.0) / (10.0 * uDp)) * ss(0.0, 1.0, d) * uAlpha;
    if (d > 2.0) return half4(half3(outLight), half(sh * uAlpha));
    float3 n = arrowNormal(p);
    float inner = ss(0.0, 6.0 * uDp, -d);
    float bl = lum(soft(p));
    float2 off = rimBend(d, n.xy, 5.0 * uDp, 20.0 * uDp);
    float edgeSoft = 1.0 - ss(0.0, 11.0 * uDp, -d);
    // Dark clear glass.
    float3 seen = mix(mix(refr(p, off, 0.015), soft(p + off), edgeSoft), soft(p + off), 0.55);
    float3 dark = float3(0.012, 0.02, 0.04);
    float3 c = seen * 0.48 + dark;
    // The curtains: a hem wandering across the middle, the light rising above it green to teal to violet in soft rays.
    float a0 = alongOf(p) / uDp;
    float t = uMat2.x;
    float hw = halfAt(alongOf(p)) / uDp;
    float b0 = acrossOf(p) / uDp / max(hw, 1.0);
    float hem = b0 - (0.10 + 0.32 * sin(a0 * 0.034 - t * 0.7) + 0.12 * sin(a0 * 0.083 + t * 1.1));
    float lineGlow = exp(-sq(hem / 0.30));
    float curtain = ss(-0.30, 0.10, hem) * exp(-max(hem, 0.0) / 1.1);
    float rays = max(1.0 - 0.6 * uMat.y * (0.5 - 0.5 * sin(a0 * 0.16 + 1.2 * sin(a0 * 0.04 - t * 0.5) - t * 0.9)), 0.0);
    float3 col = mix(float3(0.30, 1.0, 0.68), float3(0.22, 0.78, 0.95), ss(0.05, 0.55, hem));
    col = mix(col, float3(0.62, 0.44, 1.0), ss(0.45, 1.25, hem));
    float3 aurora = ((col * curtain * rays * 0.85 + float3(0.45, 1.0, 0.78) * lineGlow * 0.10) * uMat.x + float3(0.30, 0.85, 0.75) * 0.05) * s * inner;
    c = glassFinish(addLight(c, aurora), n, d, bl);
    float4 over = glassOver(dark + aurora, 0.52, n, d);
    float a = ss(1.0, -1.0, d) * uAlpha;
    return bodyOut(c, over, a, uClear > 0.5 ? uHasScreen : 1.0, sh * uAlpha, outLight);
}
"""
