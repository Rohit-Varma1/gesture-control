package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.util.Log
import android.annotation.SuppressLint
import android.os.Build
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
import kotlin.math.sqrt

/*
 * The screenshot card looks picked from the round-two drafts (2026-10-20): Liquid orb, Glass card,
 * Instant photo, Peel and Flip print. Each is one AGSL program, ported from the drafts' GLSL, that
 * draws the card and what it does to the app behind it over the whole screen; names and icons are
 * drawn on top with the canvas (Flip print's are in a texture, so they turn with the card).
 *
 * The window shows the live app behind the card, so a program never paints the app: it returns the
 * card's own colour where the card is, and elsewhere only what it does to the app (a shadow or dim
 * as black at some alpha, light added, the blurred screenshot mixed over it while the app softens).
 * Everything is worked out in dp: [W] by [H] is the screen.
 */

private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun smooth(a: Float, b: Float, x: Float): Float { val t = clamp01((x - a) / (b - a)); return t * t * (3 - 2 * t) }
private fun eOut3(t: Float): Float { val c = clamp01(t); return 1 - (1 - c).pow(3) }
private fun eIn3(t: Float): Float { val c = clamp01(t); return c * c * c }
private fun eInOut3(t: Float): Float { val c = clamp01(t); return if (c < 0.5f) 4 * c * c * c else 1 - (-2 * c + 2).pow(3) / 2 }
private fun back(t: Float, s: Float): Float { val c = clamp01(t); val x = c - 1; return 1 + (s + 1) * x * x * x + s * x * x }
private fun bump(a: Float, rise: Float, fall: Float): Float = when {
    a <= 0f -> 0f
    a < rise -> eOut3(a / rise)
    else -> max(0f, 1 - (a - rise) / fall).pow(2)
}
private fun smoother(t: Float): Float { val c = clamp01(t); return c * c * c * (c * (c * 6 - 15) + 10) }
/** Where a damped spring released at 0 is after [t] seconds, heading for 1. */
private fun spring(t: Float, zeta: Float, omega: Float): Float {
    if (t <= 0f) return 0f
    val wd = omega * sqrt(1 - zeta * zeta)
    return 1 - exp(-zeta * omega * t) * (cos(wd * t) + zeta * omega / wd * sin(wd * t))
}

/** The blurred copies of the screenshot and the two colours taken from it, made once per card. */
internal class CardBackdrop(screen: Bitmap) {
    val quarter: Bitmap
    val blurS: Bitmap
    val blurL: Bitmap
    val pal0: Int
    val pal1: Int

    init {
        val source = if (screen.config == Bitmap.Config.HARDWARE) screen.copy(Bitmap.Config.ARGB_8888, false) else screen
        val qw = (source.width / 4).coerceAtLeast(2)
        val qh = (source.height / 4).coerceAtLeast(2)
        quarter = Bitmap.createScaledBitmap(source, qw, qh, true).let { if (it.isMutable) it else it.copy(Bitmap.Config.ARGB_8888, true) }
        if (source !== screen) source.recycle()
        blurS = quarter.copy(Bitmap.Config.ARGB_8888, true)
        boxBlur(blurS, 3, 3)
        val small = Bitmap.createScaledBitmap(blurS, (qw / 2).coerceAtLeast(2), (qh / 2).coerceAtLeast(2), true)
        blurL = if (small.isMutable) small else small.copy(Bitmap.Config.ARGB_8888, true).also { small.recycle() }
        boxBlur(blurL, 4, 3)
        val picked = palette(blurS)
        pal0 = picked.first
        pal1 = picked.second
    }

    fun recycle() {
        quarter.recycle(); blurS.recycle(); blurL.recycle()
    }

    private fun palette(bitmap: Bitmap): Pair<Int, Int> {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        val n = 24
        val weight = FloatArray(n)
        val sumR = FloatArray(n)
        val sumG = FloatArray(n)
        val sumB = FloatArray(n)
        val hsv = FloatArray(3)
        var i = 0
        while (i < px.size) {
            val c = px[i]
            i += 3
            Color.colorToHSV(c, hsv)
            val s = hsv[1]
            val v = hsv[2]
            if (v < 0.14f || s * v < 0.12f) continue
            val wgt = s * s * min(1f, v * 1.4f)
            val bin = ((hsv[0] / 360f) * n).toInt().coerceIn(0, n - 1)
            weight[bin] += wgt
            sumR[bin] += Color.red(c) * wgt
            sumG[bin] += Color.green(c) * wgt
            sumB[bin] += Color.blue(c) * wgt
        }
        val order = (0 until n).filter { weight[it] > 0f }.sortedByDescending { weight[it] }
        val picks = mutableListOf<Int>()
        for (b in order) {
            if (picks.size >= 2 || weight[b] < weight[order[0]] * 0.06f) break
            if (picks.all { val d = abs(it - b); min(d, n - d) >= 3 }) picks += b
        }
        fun vivid(bin: Int): Int {
            val c = Color.rgb((sumR[bin] / weight[bin]).toInt(), (sumG[bin] / weight[bin]).toInt(), (sumB[bin] / weight[bin]).toInt())
            Color.colorToHSV(c, hsv)
            return hslColor(hsv[0], 0.72f, 0.56f)
        }
        val a = picks.getOrNull(0)?.let(::vivid) ?: Color.rgb(51, 189, 173)
        val b = picks.getOrNull(1)?.let(::vivid) ?: Color.rgb(133, 107, 255)
        return a to b
    }
}

internal fun hslColor(hue: Float, s: Float, l: Float): Int {
    val a = s * min(l, 1 - l)
    fun f(n: Float): Float {
        val k = (n + hue / 30f) % 12f
        return l - a * max(-1f, min(min(k - 3f, 9f - k), 1f))
    }
    return Color.rgb((f(0f) * 255).toInt().coerceIn(0, 255), (f(8f) * 255).toInt().coerceIn(0, 255), (f(4f) * 255).toInt().coerceIn(0, 255))
}

private fun boxBlur(bitmap: Bitmap, radius: Int, passes: Int) {
    val w = bitmap.width
    val h = bitmap.height
    val a = IntArray(w * h)
    val b = IntArray(w * h)
    bitmap.getPixels(a, 0, w, 0, 0, w, h)
    repeat(passes) {
        blurLine(a, b, w, h, radius, true)
        blurLine(b, a, w, h, radius, false)
    }
    bitmap.setPixels(a, 0, w, 0, 0, w, h)
}

private fun blurLine(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
    val lines = if (horizontal) h else w
    val length = if (horizontal) w else h
    val span = radius * 2 + 1
    for (line in 0 until lines) {
        var sr = 0
        var sg = 0
        var sb = 0
        fun at(i: Int): Int {
            val k = i.coerceIn(0, length - 1)
            return if (horizontal) src[line * w + k] else src[k * w + line]
        }
        for (i in -radius..radius) {
            val c = at(i)
            sr += (c shr 16) and 0xff; sg += (c shr 8) and 0xff; sb += c and 0xff
        }
        for (i in 0 until length) {
            val index = if (horizontal) line * w + i else i * w + line
            dst[index] = (0xff shl 24) or ((sr / span) shl 16) or ((sg / span) shl 8) or (sb / span)
            val out = at(i - radius)
            val inn = at(i + radius + 1)
            sr += ((inn shr 16) and 0xff) - ((out shr 16) and 0xff)
            sg += ((inn shr 8) and 0xff) - ((out shr 8) and 0xff)
            sb += (inn and 0xff) - (out and 0xff)
        }
    }
}

/** The four actions' glyphs in a 24-unit box, as on the drafts page. */
internal fun cardGlyph(action: ScreenshotCardAction): Path {
    val p = Path()
    when (action) {
        ScreenshotCardAction.EDIT -> {
            p.moveTo(6.5f, 2.5f); p.lineTo(6.5f, 15.5f); p.quadTo(6.5f, 17.5f, 8.5f, 17.5f); p.lineTo(21.5f, 17.5f)
            p.moveTo(2.5f, 6.5f); p.lineTo(15.5f, 6.5f); p.quadTo(17.5f, 6.5f, 17.5f, 8.5f); p.lineTo(17.5f, 21.5f)
        }
        ScreenshotCardAction.SHARE -> {
            p.addCircle(18f, 5f, 2.6f, Path.Direction.CW)
            p.addCircle(6f, 12f, 2.6f, Path.Direction.CW)
            p.addCircle(18f, 19f, 2.6f, Path.Direction.CW)
            p.moveTo(8.4f, 13.4f); p.lineTo(15.6f, 17.6f)
            p.moveTo(15.6f, 6.4f); p.lineTo(8.4f, 10.6f)
        }
        ScreenshotCardAction.EXTEND -> {
            // A page whose bottom runs on, with a chevron: a longer screenshot.
            p.moveTo(5.5f, 13.5f); p.lineTo(5.5f, 5f); p.quadTo(5.5f, 3f, 7.5f, 3f); p.lineTo(16.5f, 3f)
            p.quadTo(18.5f, 3f, 18.5f, 5f); p.lineTo(18.5f, 13.5f)
            p.moveTo(8.8f, 7.2f); p.lineTo(15.2f, 7.2f)
            p.moveTo(8.8f, 10.2f); p.lineTo(15.2f, 10.2f)
            p.moveTo(8.5f, 16.5f); p.lineTo(12f, 20f); p.lineTo(15.5f, 16.5f)
        }
        ScreenshotCardAction.DELETE -> {
            p.moveTo(4f, 7f); p.lineTo(20f, 7f)
            p.moveTo(9.5f, 7f); p.lineTo(9.5f, 4.5f); p.lineTo(14.5f, 4.5f); p.lineTo(14.5f, 7f)
            p.moveTo(6.5f, 7f); p.lineTo(7.5f, 20f); p.lineTo(16.5f, 20f); p.lineTo(17.5f, 7f)
        }
        else -> Unit
    }
    return p
}

/**
 * One of the shader looks. [frame] works out the look's geometry for a moment (in dp) and hands it
 * to the program; [draw] draws the program over the screen and the names and icons over it.
 */
@SuppressLint("NewApi") // made only on Android 13+ (ScreenshotCardPainter checks)
internal class ShaderCardLook(
    val style: ScreenshotCardStyle,
    private val density: Float,
    widthPx: Int,
    heightPx: Int,
    extend: Boolean,
    delete: Boolean,
    private val tuning: Map<ScreenshotCardDial, Float> = emptyMap(),
    /** Silk's cloth steps on the drawing thread (the frame-render test hook draws moments out of real time). */
    private val stepClothHere: Boolean = false,
) {
    private val W = widthPx / density
    private val H = heightPx / density
    private fun dial(d: ScreenshotCardDial) = tuning[d] ?: 1f
    /** Round three's looks play at their Pace dial. */
    private val pace = dial(ScreenshotCardDial.PACE).coerceIn(0.25f, 2f)
    private val isSurface = style == ScreenshotCardStyle.RIBBON || style == ScreenshotCardStyle.WORMHOLE
    private var surface: ScreenshotSurfaceRenderer? = null
    private val program: RuntimeShader? = runCatching { RuntimeShader(CARD_PRELUDE + sourceOf(style)) }
        .onFailure { Log.w("GestureLongShot", "Card look ${style.storageValue} did not compile", it) }
        .getOrNull()
    val ok: Boolean get() = program != null

    /** The actions this card offers, in the look's own order. */
    private val actions: List<ScreenshotCardAction> = when (style) {
        ScreenshotCardStyle.LIQUID_ORB -> listOf(ScreenshotCardAction.EXTEND, ScreenshotCardAction.SHARE, ScreenshotCardAction.EDIT, ScreenshotCardAction.DELETE)
        ScreenshotCardStyle.INSTANT_PHOTO -> listOf(ScreenshotCardAction.SHARE, ScreenshotCardAction.EDIT, ScreenshotCardAction.EXTEND, ScreenshotCardAction.DELETE)
        else -> listOf(ScreenshotCardAction.EDIT, ScreenshotCardAction.SHARE, ScreenshotCardAction.EXTEND, ScreenshotCardAction.DELETE)
    }.filter { (it != ScreenshotCardAction.EXTEND || extend) && (it != ScreenshotCardAction.DELETE || delete) }
    private val extIndex = actions.indexOf(ScreenshotCardAction.EXTEND).toFloat()

    /** How long a menu (the orb's column, the print's turn) takes to open or close. */
    val menuMillis: Float = when (style) {
        ScreenshotCardStyle.FLIP_PRINT -> 640f
        else -> 480f
    }
    val usesMenu = style == ScreenshotCardStyle.LIQUID_ORB || style == ScreenshotCardStyle.FLIP_PRINT
    fun leaveMillis(slide: Boolean): Float = when {
        style == ScreenshotCardStyle.INSTANT_PHOTO -> 560f
        slide -> 380f
        else -> 240f
    }
    fun animating(age: Long): Boolean {
        if (touches.any { age - it[2] < 1300f }) return true
        return age < when (style) {
            ScreenshotCardStyle.INSTANT_PHOTO -> 1400
            ScreenshotCardStyle.PEEL -> 1000
            ScreenshotCardStyle.LIQUID_ORB -> 1300
            ScreenshotCardStyle.RIPPLE, ScreenshotCardStyle.SILK, ScreenshotCardStyle.DRIFT -> (1700 / pace).toLong()
            ScreenshotCardStyle.RIBBON -> (1600 / pace).toLong()
            ScreenshotCardStyle.WORMHOLE -> (1800 / pace).toLong()
            ScreenshotCardStyle.TRACE, ScreenshotCardStyle.APERTURE -> (1300 / pace).toLong()
            ScreenshotCardStyle.TRACE_WAVE -> (1900 / pace).toLong()
            ScreenshotCardStyle.TWIRL, ScreenshotCardStyle.AURORA -> (1400 / pace).toLong()
            ScreenshotCardStyle.SWELL, ScreenshotCardStyle.BEAM, ScreenshotCardStyle.MIRROR -> (1300 / pace).toLong()
            else -> 900
        }
    }

    /** How long after the screenshot the card is at rest, ms. */
    val settleMillis: Long = when (style) {
        ScreenshotCardStyle.RIPPLE, ScreenshotCardStyle.SILK, ScreenshotCardStyle.DRIFT -> (1600 / pace).toLong()
        ScreenshotCardStyle.RIBBON -> (1600 / pace).toLong()
        ScreenshotCardStyle.WORMHOLE -> (1800 / pace).toLong()
        ScreenshotCardStyle.TRACE, ScreenshotCardStyle.APERTURE -> (1100 / pace).toLong()
        ScreenshotCardStyle.TRACE_WAVE -> (1700 / pace).toLong()
        ScreenshotCardStyle.TWIRL, ScreenshotCardStyle.AURORA -> (1000 / pace).toLong()
        ScreenshotCardStyle.SWELL, ScreenshotCardStyle.BEAM, ScreenshotCardStyle.MIRROR -> (1020 / pace).toLong()
        else -> (ScreenshotCardPainter.INTRO_DELAY_MILLIS + ScreenshotCardPainter.INTRO_MILLIS).toLong()
    }

    /** Ripple's rings under a finger: x, y (dp) and the card's age when it came down. */
    private val touches = ArrayList<FloatArray>()

    fun touch(xPx: Float, yPx: Float, age: Long) {
        if (style != ScreenshotCardStyle.RIPPLE || dial(ScreenshotCardDial.TOUCH) <= 0f) return
        touches.add(0, floatArrayOf(xPx / density, yPx / density, age.toFloat()))
        while (touches.size > 3) touches.removeAt(touches.size - 1)
    }

    /** Where the picture rests (for the editor and the ribbon to grow out of), in px. */
    val restRect = RectF()
    val restClip = RectF()
    var restRadius = 0f
        private set

    init {
        val d = density
        when (style) {
            ScreenshotCardStyle.LIQUID_ORB -> {
                val k = 2 * ORB_R * 1.1f / W
                restRect.set((ORB_X - W * k / 2) * d, (H - 100 - H * k / 2) * d, (ORB_X + W * k / 2) * d, (H - 100 + H * k / 2) * d)
                restClip.set((ORB_X - ORB_R) * d, (H - 100 - ORB_R) * d, (ORB_X + ORB_R) * d, (H - 100 + ORB_R) * d)
                restRadius = ORB_R * d
            }
            ScreenshotCardStyle.GLASS_CARD -> {
                restRect.set(24 * d, (H - 163.5f - 111.5f) * d, 124 * d, (H - 163.5f + 111.5f) * d)
                restClip.set(restRect)
                restRadius = 16 * d
            }
            ScreenshotCardStyle.INSTANT_PHOTO -> {
                val cy = H - 92 + 14 - CAM_PHY
                restRect.set((W / 2 - CAM_PHX + 5) * d, (cy - CAM_PHY + 5) * d, (W / 2 + CAM_PHX - 5) * d, (cy + CAM_PHY - 5) * d)
                restClip.set(restRect)
                restRadius = 7 * d
            }
            ScreenshotCardStyle.PEEL -> {
                val s = PEEL_S
                restRect.set((PEEL_X - W * s / 2) * d, (H - 165.5f - H * s / 2) * d, (PEEL_X + W * s / 2) * d, (H - 165.5f + H * s / 2) * d)
                restClip.set(restRect)
                restRadius = 34 * s * d
            }
            ScreenshotCardStyle.RIPPLE, ScreenshotCardStyle.SILK, ScreenshotCardStyle.RIBBON, ScreenshotCardStyle.WORMHOLE, ScreenshotCardStyle.TRACE, ScreenshotCardStyle.TRACE_WAVE, ScreenshotCardStyle.APERTURE, ScreenshotCardStyle.TWIRL, ScreenshotCardStyle.AURORA, ScreenshotCardStyle.SWELL, ScreenshotCardStyle.BEAM, ScreenshotCardStyle.MIRROR -> {
                val hy = CARD_HX * H / W
                restRect.set((CARD_X - CARD_HX) * d, (H - CARD_FROM_BOTTOM - hy) * d, (CARD_X + CARD_HX) * d, (H - CARD_FROM_BOTTOM + hy) * d)
                restClip.set(restRect)
                restRadius = (if (isSurface || style == ScreenshotCardStyle.TRACE || style == ScreenshotCardStyle.TRACE_WAVE || style == ScreenshotCardStyle.APERTURE || style == ScreenshotCardStyle.TWIRL || style == ScreenshotCardStyle.AURORA || style == ScreenshotCardStyle.SWELL || style == ScreenshotCardStyle.BEAM || style == ScreenshotCardStyle.MIRROR) 12f else if (style == ScreenshotCardStyle.RIPPLE) 18f else 0f) * d
            }
            ScreenshotCardStyle.DRIFT -> {
                val hy = CARD_HX * H / W
                restRect.set((DRIFT_X - CARD_HX) * d, (H - DRIFT_FROM_BOTTOM - hy) * d, (DRIFT_X + CARD_HX) * d, (H - DRIFT_FROM_BOTTOM + hy) * d)
                restClip.set(restRect)
                restRadius = 14f * d
            }
            else -> {
                restRect.set((FLIP_X - FLIP_HX) * d, (H - 191 - FLIP_HY) * d, (FLIP_X + FLIP_HX) * d, (H - 191 + FLIP_HY) * d)
                restClip.set(restRect)
                restRadius = 16 * d
            }
        }
    }

    // ---- what the last frame laid out, for touches and the names drawn on top (dp) ----
    private class Label(val action: ScreenshotCardAction, var x: Float = 0f, var y: Float = 0f, var shown: Boolean = false, var scale: Float = 1f, var clipRight: Float = 1e5f, var stacked: Boolean = false, var hitBox: RectF = RectF(), var clipBottom: Float = 1e5f)

    private val labels = actions.map { Label(it) }
    private val cardBox = RectF()
    private val cardBox2 = RectF()
    private var orbCx = 0f
    private var orbCy = 0f
    private var flip = 0f
    private var flipBack = RectF()
    private var curlX = 0f
    private var curlY = 0f
    private var filmO = floatArrayOf(0f, 0f, 1f, 0f)
    private var leaveCx = 0f
    private var leaveCy = 0f

    private var backdrop: CardBackdrop? = null
    private var backdropFor: Bitmap? = null
    private var atlas: Bitmap? = null
    private val paint = Paint()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2f
    }
    private val glyphs = actions.associateWith { cardGlyph(it) }

    /** Stops what the look runs on its own (Silk's cloth flight). */
    fun stopMotion() {
        cloth?.land()
    }

    fun release() {
        stopMotion()
        if (Build.VERSION.SDK_INT >= 34) surface?.release()
        surface = null
        backdrop?.recycle(); backdrop = null
        atlas?.recycle(); atlas = null
        lightMap?.recycle(); lightMap = null
        ribbonMaps?.forEach { it.recycle() }; ribbonMaps = null
    }

    /**
     * Does the first frame's work ahead, on the caller's thread (the controller's worker): the blurred
     * backdrop, the programs' pictures and, for Silk, the cloth, whose flight starts here. Done in the first
     * frame it took 23 to 33 ms on the Pixel, and the frames after it stuttered catching up.
     */
    fun warm(screen: Bitmap, widthPx: Int, heightPx: Int) {
        if (broken) return
        try {
            prepare(screen, widthPx, heightPx)
            if (style == ScreenshotCardStyle.SILK && cloth == null) cloth = makeCloth().also { it.takeOff() }
        } catch (e: RuntimeException) {
            Log.w("GestureLongShot", "Card look ${style.storageValue} failed to warm", e)
        }
    }

    private fun makeCloth() = SilkCloth(
        W, H, CARD_X, H - CARD_FROM_BOTTOM, dial(ScreenshotCardDial.FOLDS), dial(ScreenshotCardDial.SHEEN), synchronous = stepClothHere,
    )

    private fun prepare(screen: Bitmap, widthPx: Int, heightPx: Int) {
        val rs = program ?: return
        if (backdropFor === screen && backdrop != null) return
        backdrop?.recycle()
        val b = CardBackdrop(screen)
        backdrop = b
        backdropFor = screen
        fun shaderOf(bitmap: Bitmap): BitmapShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
            setLocalMatrix(Matrix().apply { setScale(widthPx / bitmap.width.toFloat(), heightPx / bitmap.height.toFloat()) })
        }
        rs.setInputShader("shot", shaderOf(screen))
        rs.setInputShader("shotQ", shaderOf(b.quarter))
        rs.setInputShader("blurS", shaderOf(b.blurS))
        rs.setInputShader("blurL", shaderOf(b.blurL))
        rs.setFloatUniform("uPhone", W, H)
        rs.setFloatUniform("uDp", density)
        rs.setFloatUniform("uPal0", Color.red(b.pal0) / 255f, Color.green(b.pal0) / 255f, Color.blue(b.pal0) / 255f)
        rs.setFloatUniform("uPal1", Color.red(b.pal1) / 255f, Color.green(b.pal1) / 255f, Color.blue(b.pal1) / 255f)
        if (isSurface && Build.VERSION.SDK_INT >= 34) {
            val wormhole = style == ScreenshotCardStyle.WORMHOLE
            val renderer = surface ?: ScreenshotSurfaceRenderer(
                density, widthPx, heightPx, wormhole,
                dial(if (wormhole) ScreenshotCardDial.TUNNEL else ScreenshotCardDial.ROLL),
                dial(ScreenshotCardDial.TWIST), dial(ScreenshotCardDial.GLOSS), dial(ScreenshotCardDial.SHADOW),
            ).also { surface = it }
            renderer.warm(screen, b.blurL)
        }
        if (style == ScreenshotCardStyle.FLIP_PRINT) {
            val a = makeAtlas()
            atlas = a
            rs.setInputShader("atlas", BitmapShader(a, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        }
        if (style == ScreenshotCardStyle.TWIRL) {
            ribbonShader = runCatching { RuntimeShader(TWIRL_RIBBON_AGSL) }
                .onFailure { Log.w("GestureLongShot", "Twirl's ribbon did not compile", it) }
                .getOrNull()
                ?.apply {
                    setInputShader("shot", shaderOf(screen))
                    setInputShader("soft", shaderOf(b.blurS))
                    setInputShader("far", shaderOf(b.blurL))
                    setFloatUniform("uGrid", TWIRL_NX - 1f, TWIRL_NY - 1f)
                    setFloatUniform("uSize", widthPx.toFloat(), heightPx.toFloat())
                }
            ribbonTexs = FloatArray(TWIRL_NX * TWIRL_NY * 2).also { tx ->
                for (j in 0 until TWIRL_NY) for (i in 0 until TWIRL_NX) {
                    val k = j * TWIRL_NX + i
                    tx[k * 2] = i / (TWIRL_NX - 1f) * widthPx
                    tx[k * 2 + 1] = j / (TWIRL_NY - 1f) * heightPx
                }
            }
            if (ribbon == null) ribbon = TwirlRibbon(W, H, CARD_X, H - CARD_FROM_BOTTOM, CARD_HX / (W / 2), dial(ScreenshotCardDial.TURN))
        }
        if (style == ScreenshotCardStyle.SILK) {
            // The satin: the screenshot's own colour, held between a quarter and a third of the way to white.
            val r = Color.red(b.pal0) / 255f; val g = Color.green(b.pal0) / 255f; val bl = Color.blue(b.pal0) / 255f
            val l = 0.2126f * r + 0.7152f * g + 0.0722f * bl
            val k = if (l > 0.002f) 0.22f / l else 1f
            satin[0] = min(1f, r * k); satin[1] = min(1f, g * k); satin[2] = min(1f, bl * k)
            clothShader = runCatching { RuntimeShader(SILK_CLOTH_AGSL) }
                .onFailure { Log.w("GestureLongShot", "Silk's cloth did not compile", it) }
                .getOrNull()
                ?.apply {
                    setInputShader("shot", shaderOf(screen))
                    setFloatUniform("uGrid", SILK_NX - 1f, SILK_NY - 1f)
                    setFloatUniform("uSize", widthPx.toFloat(), heightPx.toFloat())
                    setFloatUniform("uBack", satin[0], satin[1], satin[2])
                }
            texs = FloatArray(SILK_NX * SILK_NY * 2).also { tx ->
                for (j in 0 until SILK_NY) for (i in 0 until SILK_NX) {
                    val k = j * SILK_NX + i
                    tx[k * 2] = i / (SILK_NX - 1f) * widthPx
                    tx[k * 2 + 1] = j / (SILK_NY - 1f) * heightPx
                }
            }
        }
    }

    // ---- Silk's cloth: simulated in dp, drawn as a mesh carrying the screenshot ----
    private var cloth: SilkCloth? = null
    private var clothShader: RuntimeShader? = null
    private var lightMap: Bitmap? = null
    private var texs: FloatArray? = null
    private val satin = floatArrayOf(0.2f, 0.2f, 0.2f)
    private val clothPaint = Paint()
    private val shadowPaint = Paint().apply { color = Color.WHITE }
    private var shadowVerts: FloatArray? = null
    private var shadowColors: IntArray? = null

    // ---- Twirl's ribbon: its twist simulated in dp, drawn as a mesh carrying the screenshot ----
    private var ribbon: TwirlRibbon? = null
    private var ribbonShader: RuntimeShader? = null
    private var ribbonMaps: Array<Bitmap>? = null
    private var ribbonTexs: FloatArray? = null
    private var ribbonShadow = 0f

    /** Twirl's ribbon over its ground: its shadow on the screen under it, then the glass, far patches first. */
    private fun drawRibbon(canvas: Canvas, fade: Float) {
        val r = ribbon ?: return
        val shader = ribbonShader ?: return
        val tx = ribbonTexs ?: return
        val n = TWIRL_NX * TWIRL_NY
        if (ribbonShadow > 0f) {
            val verts = shadowVerts ?: FloatArray(n * 2).also { shadowVerts = it }
            val colors = shadowColors ?: IntArray(n).also { shadowColors = it }
            for (pass in 0 until 4) {
                val grow = pass * 2.2f * density
                val a = (255f * 0.10f * ribbonShadow * fade * (1f - pass * 0.18f)).roundToInt().coerceIn(0, 255)
                colors.fill(Color.argb(a, 0, 0, 0))
                for (k in 0 until n) {
                    verts[k * 2] = r.floor[k * 2] + grow * 0.4f
                    verts[k * 2 + 1] = r.floor[k * 2 + 1] + grow
                }
                canvas.drawVertices(Canvas.VertexMode.TRIANGLES, n * 2, verts, 0, null, 0, colors, 0, r.indices, 0, r.indices.size, shadowPaint)
            }
        }
        val maps = ribbonMaps ?: Array(3) { Bitmap.createBitmap(TWIRL_NX, TWIRL_NY, Bitmap.Config.ARGB_8888) }.also { ribbonMaps = it }
        maps[0].setPixels(r.lightA, 0, TWIRL_NX, 0, 0, TWIRL_NX, TWIRL_NY)
        maps[1].setPixels(r.lightB, 0, TWIRL_NX, 0, 0, TWIRL_NX, TWIRL_NY)
        maps[2].setPixels(r.lightC, 0, TWIRL_NX, 0, 0, TWIRL_NX, TWIRL_NY)
        fun light(map: Bitmap) = BitmapShader(map, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        shader.setInputShader("la", light(maps[0]))
        shader.setInputShader("lb", light(maps[1]))
        shader.setInputShader("lc", light(maps[2]))
        // The corner is the resting card's, in the picture's own px.
        shader.setFloatUniform("uLook", dial(ScreenshotCardDial.SHINE), restRadius / (CARD_HX / (W / 2)), density, 0f)
        shader.setFloatUniform("uAlpha", fade)
        clothPaint.shader = shader
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, n * 2, r.points, 0, tx, 0, null, 0, r.indices, 0, r.indices.size, clothPaint)
    }

    /** Flip print's names and icons, 2 by 2 cells of 256 px (64 dp of the card each). */
    private fun makeAtlas(): Bitmap {
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val order = listOf(ScreenshotCardAction.EDIT, ScreenshotCardAction.SHARE, ScreenshotCardAction.EXTEND, ScreenshotCardAction.DELETE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = text.typeface
            textSize = 58f
            textAlign = Paint.Align.CENTER
        }
        val stroke = Paint(icon).apply { strokeWidth = 2f }
        order.forEachIndexed { i, action ->
            if (action !in actions) return@forEachIndexed
            val ox = (i % 2) * 256f
            val oy = (i / 2) * 256f
            c.save()
            c.translate(ox + 128 - 56, oy + 92 - 56)
            c.scale(112f / 24f, 112f / 24f)
            c.drawPath(cardGlyph(action), stroke)
            c.restore()
            c.drawText(action.label, ox + 128, oy + 188 - (p.ascent() + p.descent()) / 2, p)
        }
        return bitmap
    }

    /** Draws one frame; [menu] is the linear progress (0 to 1) since the menu was last opened or closed. */
    /** Set when drawing ever fails: the painter then falls back to the Corner card instead of crashing. */
    var broken = false
        private set

    fun draw(canvas: Canvas, screen: Bitmap, widthPx: Int, heightPx: Int, age: Long, menu: Float, menuOpen: Boolean, leave: Float, slide: Boolean, pressed: ScreenshotCardAction?) {
        if (broken) return
        val saved = canvas.saveCount
        try {
            drawFrame(canvas, screen, widthPx, heightPx, age, menu, menuOpen, leave, slide, pressed)
        } catch (e: RuntimeException) {
            Log.w("GestureLongShot", "Card look ${style.storageValue} failed to draw", e)
            broken = true
            canvas.restoreToCount(saved)
        }
    }

    private fun drawFrame(canvas: Canvas, screen: Bitmap, widthPx: Int, heightPx: Int, age: Long, menu: Float, menuOpen: Boolean, leave: Float, slide: Boolean, pressed: ScreenshotCardAction?) {
        val rs = program ?: return
        prepare(screen, widthPx, heightPx)
        val a = age.toFloat()
        val g = clamp01(leave)
        val retract = style == ScreenshotCardStyle.INSTANT_PHOTO
        val slideG = if (slide && !retract) g else 0f
        val pressedIndex = pressed?.let { actions.indexOf(it) }?.toFloat() ?: -1f
        frame(rs, a, menu, menuOpen, slideG, if (retract) g else 0f, pressedIndex)
        val fade = if (slide || retract) 1f else clamp01(1f - (g - 0.75f) / 0.25f)
        rs.setFloatUniform("uAlpha", fade)
        canvas.save()
        if (!slide && !retract && g > 0f) {
            val s = 1f - 0.7f * g * g
            canvas.scale(s, s, leaveCx * density, leaveCy * density)
        }
        paint.shader = rs
        canvas.drawRect(0f, 0f, widthPx.toFloat(), heightPx.toFloat(), paint)
        if (style == ScreenshotCardStyle.SILK) drawCloth(canvas, fade)
        if (style == ScreenshotCardStyle.TWIRL) drawRibbon(canvas, fade)
        if (Build.VERSION.SDK_INT >= 34) surface?.draw(canvas, -360f * eIn3(slideG), fade)
        if (fade > 0.5f) drawLabels(canvas)
        canvas.restore()
    }

    /** Silk's cloth over its background: its soft shadow on the floor, then the cloth, far patches first. */
    private fun drawCloth(canvas: Canvas, fade: Float) {
        val c = cloth ?: return
        val shader = clothShader ?: return
        val tx = texs ?: return
        val n = SILK_NX * SILK_NY
        // The shadow: the cloth's footprint, three times, each a little further out and fainter.
        val shadow = dial(ScreenshotCardDial.SHADOW)
        if (shadow > 0f) {
            val verts = shadowVerts ?: FloatArray(n * 2).also { shadowVerts = it }
            val colors = shadowColors ?: IntArray(n).also { shadowColors = it }
            for (pass in 0 until 3) {
                val grow = (pass + 1) * 1.6f * density
                val a = (255f * 0.11f * shadow * fade * (1f - pass * 0.22f)).roundToInt().coerceIn(0, 255)
                colors.fill(Color.argb(a, 0, 0, 0))
                for (k in 0 until n) {
                    verts[k * 2] = c.floor[k * 2] + grow * 0.4f
                    verts[k * 2 + 1] = c.floor[k * 2 + 1] + grow
                }
                canvas.drawVertices(Canvas.VertexMode.TRIANGLES, n * 2, verts, 0, null, 0, colors, 0, c.indices, 0, c.indices.size, shadowPaint)
            }
        }
        val map = lightMap ?: Bitmap.createBitmap(SILK_NX, SILK_NY, Bitmap.Config.ARGB_8888).also { lightMap = it }
        map.setPixels(c.light, 0, SILK_NX, 0, 0, SILK_NX, SILK_NY)
        shader.setInputShader("light", BitmapShader(map, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        shader.setFloatUniform("uAlpha", fade)
        clothPaint.shader = shader
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, n * 2, c.points, 0, tx, 0, null, 0, c.indices, 0, c.indices.size, clothPaint)
    }

    private fun drawLabels(canvas: Canvas) {
        val d = density
        for (l in labels) {
            if (!l.shown) continue
            canvas.save()
            if (l.clipRight < 1e4f) canvas.clipRect(-1e4f, -1e4f, l.clipRight * d, 1e5f)
            if (l.clipBottom < 1e4f) canvas.clipRect(-1e4f, -1e4f, 1e5f, l.clipBottom * d)
            canvas.translate(l.x * d, l.y * d)
            canvas.scale(l.scale, l.scale)
            val size = 22f * d
            if (l.stacked) {
                drawGlyph(canvas, l.action, 0f, -8f * d, size)
                text.textSize = 12.5f * d
                text.textAlign = Paint.Align.CENTER
                canvas.drawText(l.action.label, 0f, 15f * d - (text.ascent() + text.descent()) / 2, text)
            } else {
                drawGlyph(canvas, l.action, 0f, 0f, size)
                text.textSize = (if (isSurface) 16f else 15.5f) * d
                text.textAlign = Paint.Align.LEFT
                canvas.drawText(l.action.label, (if (isSurface) 24.5f else if (style == ScreenshotCardStyle.LIQUID_ORB) 27f else 20f) * d, -(text.ascent() + text.descent()) / 2, text)
            }
            canvas.restore()
        }
    }

    private fun drawGlyph(canvas: Canvas, action: ScreenshotCardAction, cx: Float, cy: Float, size: Float) {
        val path = glyphs[action] ?: return
        canvas.save()
        canvas.translate(cx - size / 2, cy - size / 2)
        canvas.scale(size / 24f, size / 24f)
        icon.strokeWidth = 2f
        canvas.drawPath(path, icon)
        canvas.restore()
    }

    private fun frame(rs: RuntimeShader, a: Float, menuT: Float, open: Boolean, g: Float, retract: Float, pressed: Float) {
        for (l in labels) { l.shown = false; l.clipRight = 1e5f; l.clipBottom = 1e5f; l.scale = 1f }
        when (style) {
            ScreenshotCardStyle.LIQUID_ORB -> orbFrame(rs, a, menuT, open, g, pressed)
            ScreenshotCardStyle.GLASS_CARD -> cardFrame(rs, a, g, pressed)
            ScreenshotCardStyle.INSTANT_PHOTO -> photoFrame(rs, a, retract, pressed)
            ScreenshotCardStyle.PEEL -> peelFrame(rs, a, g, pressed)
            ScreenshotCardStyle.RIPPLE -> rippleFrame(rs, a, g, pressed)
            ScreenshotCardStyle.SILK -> silkFrame(rs, a, g, pressed)
            ScreenshotCardStyle.DRIFT -> driftFrame(rs, a, g, pressed)
            ScreenshotCardStyle.RIBBON, ScreenshotCardStyle.WORMHOLE -> surfaceFrame(rs, a, g, pressed)
            ScreenshotCardStyle.TRACE -> traceFrame(rs, a, g, pressed, wave = false)
            ScreenshotCardStyle.TRACE_WAVE -> traceFrame(rs, a, g, pressed, wave = true)
            ScreenshotCardStyle.APERTURE -> apertureFrame(rs, a, g, pressed)
            ScreenshotCardStyle.TWIRL -> twirlFrame(rs, a, g, pressed)
            ScreenshotCardStyle.AURORA -> auroraFrame(rs, a, g, pressed)
            ScreenshotCardStyle.SWELL -> swellFrame(rs, a, g, pressed)
            ScreenshotCardStyle.BEAM -> beamFrame(rs, a, g, pressed)
            ScreenshotCardStyle.MIRROR -> mirrorFrame(rs, a, g, pressed)
            else -> flipFrame(rs, a, menuT, open, g, pressed)
        }
    }

    /**
     * Ripple, Silk and Drift lay their actions out in rows 52 dp apart, centred on the picture beside them,
     * and size their body to the rows it holds: four as drafted, three where nothing scrolls (no Extend).
     */
    private fun firstRow(centerY: Float) = centerY - 26f * (actions.size - 1)

    private fun bodyHalf(pad: Float) = 26f * (actions.size - 1) + pad

    private fun surfaceFrame(rs: RuntimeShader, age: Float, leave: Float, pressed: Float) {
        if (Build.VERSION.SDK_INT < 34) return
        val renderer = checkNotNull(surface)
        renderer.frame(age * pace / 1000f)
        val s = renderer.scene
        val dx = -360f * eIn3(leave)
        val cy = H - CARD_FROM_BOTTOM
        val left = 116f + dx
        val right = lerp(118f, 280f, s.opening) + dx
        val y0 = firstRow(cy)
        rs.setFloatUniform("uSurface", s.envelope, s.opening, 0f, 0f)
        rs.setFloatUniform("uTray", (left + right) / 2f, cy, (right - left) / 2f, bodyHalf(32f))
        rs.setFloatUniform("uRows", 205f + dx, y0, actions.size.toFloat(), 0f)
        rs.setFloatUniform("uActions", pressed, 0f)
        labels.forEachIndexed { i, label ->
            label.x = 165.5f + dx; label.y = y0 + 52f * i
            label.shown = right > 154f + dx
            label.clipRight = right - 8f
            label.hitBox.set(140f + dx, label.y - 25f, min(270f + dx, right), label.y + 25f)
        }
        val hy = CARD_HX * H / W
        cardBox.set(CARD_X - CARD_HX + dx, cy - hy, CARD_X + CARD_HX + dx, cy + hy)
        cardBox2.set(left, cy - bodyHalf(32f), right, cy + bodyHalf(32f))
        leaveCx = 144f + dx; leaveCy = cy
    }

    // ---------------- Round five: Trace and Aperture (quick: resting with their actions by about 0.6 s) ----------------
    /** Where the card's window starts on screen (px); Trace's light runs along it while the picture is full size. */
    var windowTopPx = 0f

    private val traceRowX = 214f
    private val trayX = 210f
    private val trayHx = 80f

    /** The actions' glass beside the resting picture, opened behind a moving edge as [reveal] goes 0 to 1. */
    private fun roundFiveTray(rs: RuntimeShader, dx: Float, reveal: Float, pressed: Float) {
        val cy = H - CARD_FROM_BOTTOM
        val half = bodyHalf(32f)
        val row0 = firstRow(cy)
        rs.setFloatUniform("uTray", trayX + dx, cy, trayHx, half)
        rs.setFloatUniform("uTray2", 28f, reveal, pressed, extIndex)
        rs.setFloatUniform("uRows", traceRowX + dx, row0, 62f, 22f)
        rs.setFloatUniform("uMisc", actions.size.toFloat(), 0f, 0f, 0f)
        val edge = trayX - trayHx + 2f * trayHx * reveal + dx
        actions.indices.forEach { i ->
            val l = labels[i]
            l.x = traceRowX - 62f + 22f + dx; l.y = row0 + 52f * i
            l.shown = reveal > 0.02f
            l.clipRight = edge - 6f
            l.hitBox.set(traceRowX - 65f + dx, l.y - 25f, traceRowX + 65f + dx, l.y + 25f)
        }
        val hy = CARD_HX * H / W
        cardBox.set(CARD_X - CARD_HX + dx, cy - hy, CARD_X + CARD_HX + dx, cy + hy)
        cardBox2.set(trayX - trayHx + dx, cy - half, trayX + trayHx + dx, cy + half)
        leaveCx = 150f + dx; leaveCy = cy
    }

    /**
     * Trace, and with [wave] Trace wave: where the two lines of light meet at the bottom a soft glass wave
     * runs up through the picture (in the picture's own space, so it rides the lift), bending it and
     * catching the light; the picture lifts as the wave nears the top.
     */
    private fun traceFrame(rs: RuntimeShader, aMs: Float, g: Float, pressed: Float, wave: Boolean) {
        val a = aMs / 1000f * pace
        val dx = -360f * eIn3(g)
        val head = eInOut3(a / 0.45f)
        val late = if (wave) 0.55f else 0f
        val lift = smooth(0.40f + late, 0.55f + late, a)
        val l = spring(a - 0.45f - late, 0.86f, 13f)
        val waveOn = if (wave) dial(ScreenshotCardDial.WAVE) * smooth(0.44f, 0.50f, a) * (1f - smooth(1.30f, 1.60f, a)) else 0f
        rs.setFloatUniform("uWave", ((a - 0.45f).coerceAtLeast(0f)) * 1300f, waveOn, 80f + 40f * (waveOn - 1f).coerceAtLeast(0f), 240f)
        val sRest = CARD_HX / (W / 2)
        val s = lerp(lerp(1f, 0.94f, lift), sRest, l)
        val cx = lerp(W / 2, CARD_X, l) + dx
        val cy = lerp(H / 2, H - CARD_FROM_BOTTOM, l)
        val swell = 1f + 0.35f * exp(-((a - 0.47f) / 0.07f).pow(2))
        val glow = swell * lerp(1f, 0.42f, smooth(0.75f, 1.30f, a)) * dial(ScreenshotCardDial.LIGHT)
        rs.setFloatUniform("uPic", cx, cy, W / 2 * s, H / 2 * s)
        rs.setFloatUniform("uPic2", lerp(45f, 12f, l), head, glow, a)
        rs.setFloatUniform("uFx", 0.22f * lift * (1f - smooth(0.60f, 1.00f, a)), lift * dial(ScreenshotCardDial.SHADOW), windowTopPx / density, 0f)
        roundFiveTray(rs, dx, eOut3((a - 0.70f - late) / 0.35f), pressed)
    }

    private fun apertureFrame(rs: RuntimeShader, aMs: Float, g: Float, pressed: Float) {
        val a = aMs / 1000f * pace
        val dx = -360f * eIn3(g)
        val cx0 = W / 2
        val cy0 = H * 0.465f
        val e1 = eInOut3(a / 0.36f)
        val hold = hypot(CARD_HX, CARD_HX * H / W) + 3f
        val start = hypot(W, H) * 0.62f
        val er = eIn3((a - 0.46f) / 0.30f)
        val ra = when {
            a < 0.36f -> lerp(start, hold, e1)
            a < 0.46f -> hold - 5.3f * sin(PI.toFloat() * (a - 0.36f) / 0.10f)
            else -> lerp(hold, start * 1.15f, er)
        }
        val blades = dial(ScreenshotCardDial.BLADES)
        val sRest = CARD_HX / (W / 2)
        val s = lerp(1f, sRest, e1)
        val l = spring(a - 0.42f, 0.86f, 13f)
        val px = lerp(lerp(W / 2, cx0, e1), CARD_X, l) + dx
        val py = lerp(lerp(H / 2, cy0, e1), H - CARD_FROM_BOTTOM, l)
        rs.setFloatUniform("uIris", cx0 + dx, cy0, ra, 1.15f * e1 - 1.15f * er)
        rs.setFloatUniform("uIris2", (1f - smooth(0.46f, 0.75f, a)) * min(1f, blades), min(1f, blades), if (blades > 0.01f && a < 0.80f) 1f else 0f, 0f)
        rs.setFloatUniform("uPic", px, py, W / 2 * s, H / 2 * s)
        rs.setFloatUniform("uPic2", lerp(0f, 12f, e1), smooth(0.40f, 0.70f, a) * dial(ScreenshotCardDial.SHADOW), smooth(0.32f, 0.42f, a) * (1f - smooth(0.90f, 1.30f, a)), 0f)
        roundFiveTray(rs, dx, eOut3((a - 0.70f) / 0.35f), pressed)
    }

    // ---------------- Round six: Twirl and Aurora (ScreenshotCardRoundSix.kt) ----------------
    private fun twirlFrame(rs: RuntimeShader, aMs: Float, g: Float, pressed: Float) {
        val a = aMs / 1000f * pace
        val dx = -360f * eIn3(g)
        ribbon?.frame(a, density, dx)
        ribbonShadow = smooth(0.02f, 0.15f, a) * dial(ScreenshotCardDial.SHADOW)
        rs.setFloatUniform("uFx", 0.55f * smooth(0f, 0.10f, a) * (1f - smooth(0.60f, 0.90f, a)), 0f, 0f, 0f)
        roundFiveTray(rs, dx, eOut3((a - 0.62f) / 0.26f), pressed)
    }

    private fun auroraFrame(rs: RuntimeShader, aMs: Float, g: Float, pressed: Float) {
        val a = aMs / 1000f * pace
        val dx = -360f * eIn3(g)
        val rays = dial(ScreenshotCardDial.RAYS)
        val l = spring(a - 0.16f, 0.94f, 11.5f)
        val s = lerp(1f, CARD_HX / (W / 2), l)
        val amt = smooth(0f, 0.14f, a) * (1f - smooth(0.50f, 0.78f, a)) * min(1f, rays)
        val glow = smooth(0.50f, 0.80f, a) * lerp(1f, 0.45f, smooth(0.80f, 1.10f, a)) * dial(ScreenshotCardDial.AFTERGLOW)
        rs.setFloatUniform("uPic", lerp(W / 2, CARD_X, l) + dx, lerp(H / 2, H - CARD_FROM_BOTTOM, l), W / 2 * s, H / 2 * s)
        rs.setFloatUniform("uPic2", lerp(45f, 12f, l), amt, lerp(571f, 236f, clamp01(l)), glow)
        rs.setFloatUniform("uFx", 0.72f * smooth(0f, 0.12f, a) * (1f - smooth(0.60f, 0.90f, a)) * min(1f, rays), a, dial(ScreenshotCardDial.CURTAIN), 1.35f * rays)
        roundFiveTray(rs, dx, eOut3((a - 0.62f) / 0.26f), pressed)
    }

    // ---------------- Round ten: Swell and Beam (ScreenshotCardRoundTen.kt) ----------------
    private val swellRig: SwellRig? = if (style == ScreenshotCardStyle.SWELL) {
        SwellRig(W, H, CARD_X, H - CARD_FROM_BOTTOM, CARD_HX / (W / 2))
    } else null
    private val beamRig: BeamRig? = if (style == ScreenshotCardStyle.BEAM) {
        BeamRig(W, H, CARD_X, H - CARD_FROM_BOTTOM, CARD_HX / (W / 2))
    } else null

    private fun leanUniforms(rs: RuntimeShader, pose: LeanPose, eye: Float) {
        rs.setFloatUniform("uPose", pose.cx, pose.cy, pose.scale, pose.radius)
        rs.setFloatUniform("uC0", pose.c0[0], pose.c0[1], pose.c0[2])
        rs.setFloatUniform("uC1", pose.c1[0], pose.c1[1], pose.c1[2])
        rs.setFloatUniform("uC2", pose.c2[0], pose.c2[1], pose.c2[2])
        rs.setFloatUniform("uEye", eye, pose.dim, pose.live, dial(ScreenshotCardDial.SHADOW).coerceAtMost(1.6f))
    }

    private fun swellFrame(rs: RuntimeShader, aMs: Float, g: Float, pressed: Float) {
        val rig = swellRig ?: return
        val a = aMs / 1000f * pace
        val dx = -360f * eIn3(g)
        rig.frame(a, dx, dial(ScreenshotCardDial.SWELL), dial(ScreenshotCardDial.LEAN))
        leanUniforms(rs, rig, SwellRig.EYE)
        rs.setFloatUniform("uSea", rig.height, a, 0f, dial(ScreenshotCardDial.SEA_LIGHT))
        rs.setFloatUniform("uOm", SwellRig.OMEGA[0], SwellRig.OMEGA[1], SwellRig.OMEGA[2], SwellRig.OMEGA[3])
        roundFiveTray(rs, dx, smooth(0.66f, 0.92f, a), pressed)
    }

    private fun beamFrame(rs: RuntimeShader, aMs: Float, g: Float, pressed: Float) {
        val rig = beamRig ?: return
        val a = aMs / 1000f * pace
        val dx = -360f * eIn3(g)
        val glass = dial(ScreenshotCardDial.PANE)
        rig.frame(a, dx, dial(ScreenshotCardDial.BEAMS), dial(ScreenshotCardDial.SWING), glass)
        leanUniforms(rs, rig, BeamRig.EYE)
        rs.setFloatUniform("uLamp", rig.lampX, rig.lampY, rig.strength, BeamRig.REACH)
        rs.setFloatUniform("uPane", rig.thick, rig.sheen, glass.coerceAtMost(2f), 0f)
        roundFiveTray(rs, dx, smooth(0.66f, 0.92f, a), pressed)
    }

    private val mirrorRig: MirrorRig? = if (style == ScreenshotCardStyle.MIRROR) {
        MirrorRig(W, H, CARD_X, H - CARD_FROM_BOTTOM, CARD_HX / (W / 2))
    } else null

    private fun mirrorFrame(rs: RuntimeShader, aMs: Float, g: Float, pressed: Float) {
        val rig = mirrorRig ?: return
        val a = aMs / 1000f * pace
        val dx = -360f * eIn3(g)
        val glass = dial(ScreenshotCardDial.PANE)
        rig.frame(a, dx, dial(ScreenshotCardDial.FLOOR), glass)
        rs.setFloatUniform("uPose", rig.cx, rig.cy, rig.scale, rig.radius)
        rs.setFloatUniform("uC0", rig.c0[0], rig.c0[1], rig.c0[2])
        rs.setFloatUniform("uC1", rig.c1[0], rig.c1[1], rig.c1[2])
        rs.setFloatUniform("uC2", rig.c2[0], rig.c2[1], rig.c2[2])
        rs.setFloatUniform("uEye", MirrorRig.EYE, rig.dim, rig.live, 0f)
        rs.setFloatUniform("uFloor", rig.floorY, rig.floor, dial(ScreenshotCardDial.REFLECTION), dial(ScreenshotCardDial.FLOOR_LIGHT))
        rs.setFloatUniform("uPane", rig.thick, rig.sheen, glass.coerceAtMost(2f), 0f)
        roundFiveTray(rs, dx, smooth(0.66f, 0.92f, a), pressed)
    }

    /** Round three's rows of actions: icon and name, 52 dp apart, from [y0]. */
    private fun rowLabels(x: Float, y0: Float, shown: Boolean, scale: Float, pivotX: Float = 0f, pivotY: Float = 0f, sx: Float = 1f, sy: Float = 1f) {
        actions.indices.forEach { i ->
            val l = labels[i]
            val rowY = y0 + 52f * i
            l.x = pivotX + (x - pivotX) * sx
            l.y = pivotY + (rowY - pivotY) * sy
            l.shown = shown
            l.scale = scale
        }
    }

    // ---------------- 6 · Ripple ----------------
    private fun rippleFrame(rs: RuntimeShader, aMs: Float, g: Float, pressed: Float) {
        val a = aMs / 1000f * pace
        val dx = -360f * eIn3(g)
        val picY = H - CARD_FROM_BOTTOM
        val picHy = CARD_HX * H / W
        val start = 0.30f
        val tc = a - start
        fun ease(t: Float) = if (t <= 0f) 0f else spring(t, 0.74f, 9f)
        fun px(e: Float) = lerp(W / 2, CARD_X, e) + 0.905f * 24f * sin(PI.toFloat() * clamp01(e))
        fun py(e: Float) = lerp(H / 2, picY, e) + 0.426f * 24f * sin(PI.toFloat() * clamp01(e))
        val e = ease(tc)
        val e0 = ease(tc - 0.01f)
        val e1 = ease(tc + 0.01f)
        val vx = (px(e1) - px(e0)) / 0.02f
        val vy = (py(e1) - py(e0)) / 0.02f
        val sp0 = hypot(vx, vy)
        val sp = if (sp0 > 0f) sp0 else 1f
        val cx = px(e)
        val cy = py(e)
        val hx = lerp(W / 2, CARD_HX, e)
        val hy = lerp(H / 2, picHy, e)
        // Water in motion stretches a little along its path, and wobbles when it lands.
        val st = (sp / 7000f).coerceIn(0f, 0.06f)
        val ux = abs(vx) / sp
        val uy = abs(vy) / sp
        var sx = 1 + st * (ux - uy)
        var sy = 1 + st * (uy - ux)
        var pvx = cx + dx
        var pvy = cy
        val land = start + 0.55f
        if (a > land) {
            val w = 0.03f * exp(-(a - land) / 0.16f) * sin(2 * PI.toFloat() * (a - land) / 0.2f)
            sx *= 1 + w; sy *= 1 - w
            pvx = 138f + dx; pvy = picY
        }
        val r = lerp(34f, 18f, smooth(0f, 0.6f, e))
        val gp = clamp01((a - (start + 0.38f)) / 0.45f)
        val ge = back(gp, 1.15f)
        val pcx = lerp(124f, 205f, ge)
        val phx = max(4f, lerp(4f, 73f, ge))
        val row0 = firstRow(picY)
        val half = bodyHalf(32f)
        val phy = lerp(half * 0.33f, half, eOut3(clamp01(gp * 1.6f)))
        val ws = clamp01((gp - 0.15f) / 0.6f)
        // The whole screen is water until the rings have died away; then only the pool is drawn.
        val full = if (a < 1.55f) 1f else 0f
        val rings = 2.6f * dial(ScreenshotCardDial.WAVES) * (1f - smooth(1.0f, 1.5f, a))
        rs.setFloatUniform("uRip", W / 2, H * 0.61f, a, rings)
        rs.setFloatUniform("uPic", cx + dx, cy, hx, hy)
        rs.setFloatUniform("uPic2", r, hx / (W / 2), full, dial(ScreenshotCardDial.GLINT))
        rs.setFloatUniform("uPan", pcx + dx, picY, if (gp > 0f) phx else 0f, phy)
        rs.setFloatUniform("uPan2", 26f, lerp(28f, 16f, gp), 0.10f * bump(a, 0.15f, 0.9f), 0.55f * smooth(0.15f, 0.6f, e))
        rs.setFloatUniform("uRows", 205f + dx, row0, 62f, 22f)
        rs.setFloatUniform("uRows2", actions.size.toFloat(), extIndex, pressed, ws)
        rs.setFloatUniform("uMen", 2.6f * smooth(0.05f, 0.4f, e), 1f, 0f, 0f)
        val touchAmp = 0.9f * dial(ScreenshotCardDial.TOUCH)
        val names = arrayOf("uT0", "uT1", "uT2")
        for (i in 0 until 3) {
            val t = touches.getOrNull(i)
            if (t == null) rs.setFloatUniform(names[i], 0f, 0f, -1f, 0f)
            else rs.setFloatUniform(names[i], t[0], t[1], (aMs - t[2]) / 1000f, touchAmp)
        }
        rs.setFloatUniform("uWob", sx, sy, pvx, pvy)
        rowLabels(205f - 62f + 22f + dx, row0, ws > 0.02f, lerp(0.6f, 1f, ws), pvx, pvy, sx, sy)
        actions.indices.forEach { i -> labels[i].hitBox.set(205f - 65f + dx, row0 + 52f * i - 25f, 205f + 65f + dx, row0 + 52f * i + 25f) }
        leaveCx = 138f + dx; leaveCy = picY
        cardBox.set(CARD_X - CARD_HX - 4f + dx, picY - picHy - 4f, CARD_X + CARD_HX + 4f + dx, picY + picHy + 4f)
        cardBox2.set(205f - 73f + dx, picY - half, 205f + 73f + dx, picY + half)
    }

    // ---------------- 7 · Silk ----------------
    private fun silkFrame(rs: RuntimeShader, aMs: Float, g: Float, pressed: Float) {
        val a = aMs / 1000f * pace
        val dx = -360f * eIn3(g)
        val ribY = H - CARD_FROM_BOTTOM
        val c = cloth ?: makeCloth().also { cloth = it }
        c.frameAt(clamp01(a / 1.6f) * 1.6f)
        c.prepare(a, density, dx)
        val ra = clamp01((a - 1.0f) / 0.45f)
        val row0 = firstRow(ribY)
        val half = bodyHalf(30f)
        val lead = lerp(ribY - half - 2f, ribY + half + 2f, eOut3(ra))
        val ribOn = ra > 0f
        val amp = lerp(4.5f, 1.1f, smooth(0f, 1f, ra))
        rs.setFloatUniform("uS0", 0.10f * bump(a, 0.15f, 0.9f), 0.35f * bump(a, 0.15f, 0.9f), 0f, lead)
        rs.setFloatUniform("uRib", 202f + dx, ribY, 68f, half)
        rs.setFloatUniform("uRib2", 16f, amp, a * 3.2f * (1 - ra * 0.7f), if (ribOn) 1f else 0f)
        rs.setFloatUniform("uRows", 202f + dx, row0, 58f, 22f)
        rs.setFloatUniform("uRows2", pressed, extIndex, actions.size.toFloat(), 0f)
        rs.setFloatUniform("uSatin", satin[0], satin[1], satin[2], dial(ScreenshotCardDial.SHEEN))
        actions.indices.forEach { i ->
            val l = labels[i]
            val rowY = row0 + 52f * i
            l.x = 202f - 58f + 20f + dx
            l.y = rowY
            l.shown = ribOn && lead > rowY - 20f
            l.clipBottom = lead - 3f
            l.hitBox.set(202f - 62f + dx, rowY - 25f, 202f + 62f + dx, rowY + 25f)
        }
        leaveCx = CARD_X + dx; leaveCy = ribY
        val hy = CARD_HX * H / W
        cardBox.set(CARD_X - CARD_HX - 4f + dx, ribY - hy - 4f, CARD_X + CARD_HX + 4f + dx, ribY + hy + 4f)
        cardBox2.set(202f - 68f + dx, ribY - half, 202f + 68f + dx, ribY + half)
    }

    // ---------------- 8 · Drift ----------------
    private fun driftFrame(rs: RuntimeShader, aMs: Float, g: Float, pressed: Float) {
        val a = aMs / 1000f * pace
        val dx = -360f * eIn3(g)
        val restY = H - DRIFT_FROM_BOTTOM
        val hy = CARD_HX * H / W
        val f = 1000f
        val sway = dial(ScreenshotCardDial.SWAY)
        val s0 = (W / 2) / CARD_HX
        val lift = eOut3(clamp01(a / 0.12f)) * (1 - smooth(0.10f, 0.40f, a))
        val raw = clamp01((a - 0.10f) / 1.20f)
        val en = raw + 0.55f * sin(8 * PI.toFloat() * raw) / (8 * PI.toFloat())
        val ee = 1 - (1 - en).coerceAtLeast(0f).pow(1.7f)
        val s = (1 + (s0 - 1) * (1 - ee)) * (1 + 0.035f * lift)
        val z = f * (1 - 1 / s)
        val phi = 4 * PI.toFloat() * raw
        val env = sin(PI.toFloat() * raw).coerceAtLeast(0f)
        val asw = 34f * env.pow(0.8f) * (1 - raw).pow(0.5f) * sway
        val yaw = lerp(0f, DRIFT_YAW, ee) + 0.12f * sin(phi * 0.5f + 0.4f) * env * min(sway, 1.5f)
        val sw = asw * sin(phi)
        val sx = lerp(W / 2, DRIFT_X, ee) + cos(yaw) * sw
        val sy = lerp(H / 2, restY, ee) + sin(yaw) * sw + 5f * sin(2 * phi) * env * sway
        val x = W / 2 + (sx - W / 2) / s
        val y = H / 2 + (sy - H / 2) / s
        val roll = 0.55f * env.pow(0.7f) * cos(phi) * sway
        val pitch = 0.16f * sin(2 * phi) * env * sway
        val ex = floatArrayOf(cos(yaw), sin(yaw), 0f)
        val ey = floatArrayOf(-sin(yaw), cos(yaw), 0f)
        val nz = floatArrayOf(0f, 0f, 1f)
        val cr = cos(roll); val sr = sin(roll)
        val ex2 = FloatArray(3) { ex[it] * cr - nz[it] * sr }
        val n2 = FloatArray(3) { nz[it] * cr + ex[it] * sr }
        val cp = cos(pitch); val spp = sin(pitch)
        val ey3 = FloatArray(3) { ey[it] * cp - n2[it] * spp }
        val n3 = FloatArray(3) { n2[it] * cp + ey[it] * spp }
        val gt = clamp01((a - 1.0f) / 0.42f)
        val ge = back(gt, 1.2f)
        val tcx = lerp(DRIFT_X + 20f, 206f, ge)
        val thx = max(8f, lerp(30f, 84f, ge))
        val row0 = firstRow(restY)
        val half = bodyHalf(40f)
        val thy = lerp(half * 0.76f, half, eOut3(gt))
        val ws = clamp01((gt - 0.2f) / 0.6f)
        rs.setFloatUniform("uC", x + dx, y, z, f / (f - z))
        rs.setFloatUniform("uEx", ex2[0], ex2[1], ex2[2], CARD_HX)
        rs.setFloatUniform("uEy", ey3[0], ey3[1], ey3[2], hy)
        rs.setFloatUniform("uN", n3[0], n3[1], n3[2], 14f)
        rs.setFloatUniform("uEye", W / 2, H / 2, f, 2.2f)
        rs.setFloatUniform("uFx", 0.10f * bump(a, 0.15f, 1.0f), if (gt > 0f) 1f else 0f, dial(ScreenshotCardDial.GLOSS), 0.42f * dial(ScreenshotCardDial.SHADOW))
        rs.setFloatUniform("uTray", tcx + dx, restY, thx, thy)
        rs.setFloatUniform("uTray2", 28f, ws, pressed, extIndex)
        rs.setFloatUniform("uRows", 221f + dx, row0, 62f, 22f)
        rs.setFloatUniform("uMisc", actions.size.toFloat(), smooth(0f, 0.10f, a), 0f, 0f)
        rowLabels(221f - 62f + 22f + dx, row0, ws > 0.02f, lerp(0.6f, 1f, ws))
        actions.indices.forEach { i -> labels[i].hitBox.set(221f - 65f + dx, row0 + 52f * i - 25f, 221f + 65f + dx, row0 + 52f * i + 25f) }
        leaveCx = 150f + dx; leaveCy = restY
        cardBox.set(DRIFT_X - CARD_HX - 6f + dx, restY - hy - 6f, DRIFT_X + CARD_HX + 6f + dx, restY + hy + 6f)
        cardBox2.set(206f - 84f + dx, restY - half, 206f + 84f + dx, restY + half)
    }

    // ---------------- 1 · Liquid orb ----------------
    private fun orbFrame(rs: RuntimeShader, a: Float, menuT: Float, open: Boolean, g: Float, pressed: Float) {
        val oy = H - 100f
        val t = clamp01((a - 20) / 500f)
        val ep = eOut3(t)
        val sq = 1 - 0.08f * sin(PI.toFloat() * clamp01((t - 0.55f) / 0.45f))
        var hx = lerp(W / 2, ORB_R, ep) * sq
        var hy = lerp(H / 2, ORB_R, ep) * sq
        val radius = lerp(30f, min(hx, hy), smooth(0.05f, 0.5f, t))
        var cx = lerp(W / 2, ORB_X, ep)
        val cy = lerp(H / 2, oy, ep)
        val tl = (a - 20 - 460) / 1000f
        if (tl > 0) { val w = 0.13f * exp(-7 * tl) * sin(20 * tl); hx *= 1 + w; hy *= 1 - w }
        val lens = smooth(0.15f, 0.7f, t)
        val kc = lerp(1f, 2 * ORB_R * 1.1f / W, ep) * sq
        val dim = 0.08f * sin(PI.toFloat() * t)
        cx += -(ORB_X + 300) * eIn3(g)
        leaveCx = cx; leaveCy = cy
        val mt = menuT * menuMillis
        val n = actions.size
        val beads = Array(4) { floatArrayOf(0f, 0f, 0f, 0f) }
        for (i in 0 until n) {
            val p = if (open) clamp01((mt - 40 * i) / 320f) else 1 - clamp01((mt - 30 * (n - 1 - i)) / 240f)
            val posE = if (open) back(p, 1.15f) else eInOut3(p)
            val extE = eOut3((p - 0.45f) / 0.55f)
            val by = lerp(cy, cy - 70 - 52 * i, posE)
            val r = if (p > 0) lerp(10f, 23f, clamp01(p * 2.2f)) else 0f
            val ext = 112 * extE
            beads[i] = floatArrayOf(cx, by, r, ext)
            val l = labels[i]
            l.x = cx; l.y = by
            l.shown = (if (open) p > 0.62f else p > 0.75f) && r > 12f
            l.scale = lerp(0.7f, 1f, clamp01((p - 0.62f) / 0.38f))
            l.clipRight = cx + ext + r - 10
            l.hitBox.set(cx - 26, by - 27, cx + ext + 26, by + 27)
        }
        orbCx = cx; orbCy = cy
        rs.setFloatUniform("uOrb", cx, cy, hx, hy)
        rs.setFloatUniform("uOrb2", radius, lens, kc, dim)
        rs.setFloatUniform("uOrb3", lens, if (open || mt < 300) 26f else 18f, pressed, extIndex)
        rs.setFloatUniform("uB0", beads[0][0], beads[0][1], beads[0][2], beads[0][3])
        rs.setFloatUniform("uB1", beads[1][0], beads[1][1], beads[1][2], beads[1][3])
        rs.setFloatUniform("uB2", beads[2][0], beads[2][1], beads[2][2], beads[2][3])
        rs.setFloatUniform("uB3", beads[3][0], beads[3][1], beads[3][2], beads[3][3])
        cardBox.set(cx - ORB_R - 8, cy - ORB_R - 8, cx + ORB_R + 8, cy + ORB_R + 8)
        cardBox2.set(cx - 26, cy - 70 - 52 * (n - 1) - 27, cx + 23 + 112 + 12, cy)
    }

    // ---------------- 2 · Glass card ----------------
    private fun cardFrame(rs: RuntimeShader, a: Float, g: Float, pressed: Float) {
        val ty0 = H - 163.5f
        val ry = H - 241.5f
        val t = clamp01((a - 20) / 440f)
        val e = back(t, 0.7f)
        val er = eOut3(t)
        var tx = lerp(W / 2, 74f, e)
        val ty = lerp(H / 2, ty0, e)
        val thx = lerp(W / 2, 50f, e)
        val thy = lerp(H / 2, 111.5f, e)
        val tr = lerp(30f, 16f, er)
        val kc = 2 * thx / W
        val dim = 0.12f * bump(a, 90f, 420f)
        val bl = 0.45f * bump(a, 90f, 420f)
        val gr = clamp01((a - 260) / 380f)
        val ge = back(gr, 1.05f)
        val thR = 124f
        val lead = lerp(thR, 276f, ge)
        val hyP = lerp(111.5f + 10, 123.5f, eOut3(clamp01(gr * 2.2f)))
        val xm = thR + 2
        var fcx = (12 + xm) / 2
        val fhx = (xm - 12) / 2
        val wl = xm - 24
        var wcx = (wl + lead) / 2
        val whx = max((lead - wl) / 2, 4f)
        val pr = lerp(min(hyP, max(30f, whx)), 30f, smooth(0.55f, 1f, gr))
        val goo = lerp(24f, 6f, gr)
        val dx = -310 * eIn3(g)
        tx += dx; fcx += dx; wcx += dx
        leaveCx = 144f + dx; leaveCy = ty0
        rs.setFloatUniform("uThumb", tx, ty, thx, thy)
        rs.setFloatUniform("uThumb2", tr, kc, dim, bl)
        rs.setFloatUniform("uFrame", fcx, ty0, fhx, hyP)
        rs.setFloatUniform("uWave", wcx, ty0, whx, hyP)
        rs.setFloatUniform("uPan", pr, goo, if (gr > 0) 1f else 0f, lead + dx)
        rs.setFloatUniform("uRows", 200f + dx, ry, 64f, 23f)
        rs.setFloatUniform("uPress", pressed, extIndex, actions.size.toFloat(), 0f)
        actions.indices.forEach { i ->
            val l = labels[i]
            val ix = 200 - 64 + 22 + dx
            val rowY = ry + 52 * i
            val ey = abs(rowY - ty0) + 23 - (hyP - pr)
            val lim = if (ey <= 0) lead else lead - pr + sqrt(max(pr * pr - ey * ey, 0f))
            l.x = ix; l.y = rowY; l.shown = gr > 0; l.clipRight = lim + dx - 14
            l.hitBox.set(200 - 64 - 3 + dx, rowY - 26, 200 + 64 + 3 + dx, rowY + 26)
        }
        cardBox.set(12f + dx, ty0 - 123.5f, 276f + dx, ty0 + 123.5f)
        cardBox2.set(24f + dx, ty0 - 111.5f, 124f + dx, ty0 + 111.5f)
    }

    // ---------------- 3 · Instant photo ----------------
    private fun photoFrame(rs: RuntimeShader, a: Float, g: Float, pressed: Float) {
        val iy = H - 61f
        val homeY = H - 17f
        val n = actions.size
        val xs = FloatArray(4) { i -> W / 2 + (i - (n - 1) / 2f) * 74f }
        val sk = clamp01(a / 380f).pow(1.5f)
        val dim = 0.12f * bump(a, 180f, 520f)
        val glow = 0.8f * bump(a - 300, 90f, 260f)
        var wg = back(clamp01((a - 300) / 300f), 1.3f)
        var hg = back(clamp01((a - 360) / 260f), 1.2f)
        var pe = back(clamp01((a - 480) / 500f), 1.05f)
        if (g > 0) {
            pe = min(pe, 1 - eIn3(clamp01(g / 0.45f)))
            val ic = 1 - eIn3(clamp01((g - 0.30f) / 0.55f))
            wg = min(wg, ic); hg = min(hg, ic)
        }
        val on = wg > 0.001f
        val hx = lerp(27f, 152f, wg)
        val hy = lerp(2.5f, 34f, hg)
        val icy = lerp(homeY, iy, hg)
        val slotY = icy - hy + 3
        val pcy = lerp(slotY + CAM_PHY + 6, slotY + 14 - CAM_PHY, pe)
        val ts = (a - 480 - 450) / 1000f
        val ang = if (ts > 0 && g == 0f) 0.03f * exp(-4.5f * ts) * sin(8.5f * ts) else 0f
        val dev = 1 - smooth(0f, 1f, (a - 480) / 420f)
        val ws = clamp01((min(hg, wg) - 0.35f) / 0.65f)
        leaveCx = W / 2; leaveCy = iy
        rs.setFloatUniform("uSuck", sk, dim, glow, homeY)
        rs.setFloatUniform("uIsl", W / 2, icy, if (on) hx else 0f, if (on) hy else 0f)
        rs.setFloatUniform("uIsl2", hy, extIndex, 1f, pressed)
        rs.setFloatUniform("uPh", W / 2, pcy, CAM_PHX, CAM_PHY)
        rs.setFloatUniform("uPh2", 12f, ang, W / 2, slotY)
        rs.setFloatUniform("uPh3", if (pe > 0.001f) 1f else 0f, slotY, dev, n.toFloat())
        rs.setFloatUniform("uIcons", xs[0], xs[1], xs[2], xs[3])
        rs.setFloatUniform("uWell", if (ws > 0.5f) ws else 0f, 0f, 0f, 0f)
        actions.indices.forEach { i ->
            val l = labels[i]
            l.x = xs[i]; l.y = icy; l.stacked = true; l.shown = ws > 0.5f; l.scale = lerp(0.6f, 1f, ws)
            l.hitBox.set(xs[i] - 36, iy - 30, xs[i] + 36, iy + 30)
        }
        cardBox.set(W / 2 - 152, iy - 34, W / 2 + 152, iy + 34)
        cardBox2.set(W / 2 - CAM_PHX - 4, slotY + 14 - 2 * CAM_PHY - 4, W / 2 + CAM_PHX + 4, slotY)
    }

    // ---------------- 4 · Peel ----------------
    private fun peelFrame(rs: RuntimeShader, a: Float, g: Float, pressed: Float) {
        val oy0 = H - 165.5f
        val sy = H - 79f
        val n = actions.size
        val sx0 = 138f
        val sx1 = sx0 + 2 + 64f * n
        val dir = floatArrayOf(1f / hypot(1f, 0.85f), 0.85f / hypot(1f, 0.85f))
        val pmax = W * dir[0] + H * dir[1]
        val dx = -300 * eIn3(g)
        val pa = clamp01(a / 420f)
        val da = lerp(0f, 0.70f * pmax, eInOut3(pa))
        val ra = lerp(30f, 64f, pa)
        val pb = clamp01((a - 300) / 460f)
        val eb = eOut3(pb)
        val ed = eInOut3(pb)
        val s = lerp(1f, PEEL_S, eb)
        val th = lerp(0f, -0.05f, eb)
        val ox = lerp(W / 2, PEEL_X, eb) + dx
        val oy = lerp(H / 2, oy0, eb)
        val dd = lerp(da, 150f, ed)
        val rr = lerp(ra, 64f, ed)
        val soften = 0.7f * bump(a - 120, 260f, 520f)
        val sg = clamp01((a - 560) / 260f)
        val se = back(sg, 1.05f)
        val lead = lerp(sx0 + 30, sx1, se)
        val scx = (sx0 + lead) / 2 + dx
        val shx = (lead - sx0) / 2
        val srad = lerp(min(33f, max(22f, (lead - sx0) * 0.5f)), 22f, smooth(0.55f, 1f, sg))
        val xs = FloatArray(4) { i -> 172f + 64f * i + dx }
        leaveCx = ox; leaveCy = oy
        rs.setFloatUniform("uFilm", ox, oy, s, th)
        rs.setFloatUniform("uCurl", dd, rr, soften, 1f)
        rs.setFloatUniform("uFx", clamp01(pb * 3), extIndex, clamp01(pb * 2.5f), 0f)
        rs.setFloatUniform("uShelf", scx, sy, shx, 33f)
        rs.setFloatUniform("uShelf2", srad, lead + dx, pressed, if (sg > 0) 1f else 0f)
        rs.setFloatUniform("uItems", xs[0], xs[1], xs[2], xs[3])
        rs.setFloatUniform("uCount", n.toFloat())
        actions.indices.forEach { i ->
            val l = labels[i]
            l.x = xs[i]; l.y = sy; l.stacked = true; l.shown = sg > 0; l.clipRight = lead + dx - 6
            l.hitBox.set(xs[i] - 31, sy - 35, xs[i] + 31, sy + 35)
        }
        filmO = floatArrayOf(ox, oy, s, th)
        val hx = W / 2 * s
        val hy = H / 2 * s
        curlX = ox + cos(th) * hx - sin(th) * hy
        curlY = oy + sin(th) * hx + cos(th) * hy
        cardBox.set(ox - hx - 6, oy - hy - 6, ox + hx + 6, oy + hy + 6)
        cardBox2.set(sx0 + dx, sy - 33, sx1 + dx, sy + 33)
    }

    // ---------------- 5 · Flip print ----------------
    private fun flipFrame(rs: RuntimeShader, a: Float, menuT: Float, open: Boolean, g: Float, pressed: Float) {
        val y0 = H - 191f
        val dx = -330 * eIn3(g)
        val lift = eOut3(clamp01(a / 140f))
        val f = clamp01((a - 120) / 500f)
        val fe = eOut3(f)
        val fs = back(f, 0.6f)
        val ls = 1 + 0.03f * lift * (1 - fe)
        var hx = lerp(W / 2, FLIP_HX, fs) * ls
        val hy = lerp(H / 2, FLIP_HY, fs) * ls
        var cx = lerp(W / 2, FLIP_X, fe)
        val cy = lerp(H / 2, y0, fe)
        var yaw = FLIP_YAW * back(f, 1.6f)
        var pitch = -0.08f * fe
        val r = lerp(34f, 16f, fe)
        val dim = 0.14f * bump(a, 140f, 520f)
        val bl = 0.6f * bump(a, 140f, 520f)
        val ft = menuT * menuMillis
        val fl = if (open) eInOut3(ft / 600f) else 1 - eInOut3(ft / 520f)
        if (fl > 0) {
            yaw = lerp(FLIP_YAW, -PI.toFloat(), fl)
            pitch = lerp(-0.08f, 0f, fl)
            hx = lerp(FLIP_HX, FLIP_BX, eInOut3(fl))
            cx = 22 + hx
        }
        cx += dx
        flip = fl
        leaveCx = cx; leaveCy = cy
        rs.setFloatUniform("uCard", cx, cy, hx, hy)
        rs.setFloatUniform("uRot", yaw, pitch, r, 5f)
        rs.setFloatUniform("uFx", dim, bl, lift, flipPressed(pressed))
        rs.setFloatUniform("uFl", fl, fe, if (ScreenshotCardAction.EXTEND in actions) 2f else -1f, 0f)
        val thx = (2 * hx - 28) / 4
        val thy = (2 * hy - 28) / 4
        val order = listOf(ScreenshotCardAction.EDIT, ScreenshotCardAction.SHARE, ScreenshotCardAction.EXTEND, ScreenshotCardAction.DELETE)
        order.forEachIndexed { i, action ->
            val l = labels.firstOrNull { it.action == action } ?: return@forEachIndexed
            val ux = (if (i % 2 == 0) -1 else 1) * (thx + 4)
            val uy = (if (i < 2) -1 else 1) * (thy + 4)
            l.hitBox.set(cx + ux - thx, cy + uy - thy, cx + ux + thx, cy + uy + thy)
        }
        cardBox.set(cx - hx - 6, cy - hy - 6, cx + hx + 6, cy + hy + 6)
        flipBack.set(cx - hx, cy - hy, cx + hx, cy + hy)
    }

    /** The flip program numbers its tiles Edit, Share, Extend, Delete whatever the card offers. */
    private fun flipPressed(pressed: Float): Float {
        if (pressed < 0) return -1f
        val action = actions.getOrNull(pressed.toInt()) ?: return -1f
        return listOf(ScreenshotCardAction.EDIT, ScreenshotCardAction.SHARE, ScreenshotCardAction.EXTEND, ScreenshotCardAction.DELETE).indexOf(action).toFloat()
    }

    // ---------------- touches (all in screen px) ----------------
    fun hit(xPx: Float, yPx: Float, open: Boolean): ScreenshotCardAction? {
        val x = xPx / density
        val y = yPx / density
        when (style) {
            ScreenshotCardStyle.LIQUID_ORB -> {
                if (open) labels.firstOrNull { it.hitBox.contains(x, y) && it.shown }?.let { return it.action }
                if (hypot(x - orbCx, y - orbCy) < ORB_R + 10) return ScreenshotCardAction.ORB
            }
            ScreenshotCardStyle.GLASS_CARD -> {
                labels.firstOrNull { it.hitBox.contains(x, y) }?.let { return it.action }
                if (cardBox2.contains(x, y)) return ScreenshotCardAction.EDIT
                if (cardBox.contains(x, y)) return ScreenshotCardAction.PANEL
            }
            ScreenshotCardStyle.INSTANT_PHOTO -> {
                labels.firstOrNull { it.hitBox.contains(x, y) }?.let { return it.action }
                if (cardBox.contains(x, y)) return ScreenshotCardAction.PANEL
                if (cardBox2.contains(x, y)) return ScreenshotCardAction.EDIT
            }
            ScreenshotCardStyle.PEEL -> {
                labels.firstOrNull { it.hitBox.contains(x, y) }?.let { return it.action }
                if (cardBox2.contains(x, y)) return ScreenshotCardAction.PANEL
                if (ScreenshotCardAction.EXTEND in actions && hypot(x - curlX + 12, y - curlY + 12) < 34) return ScreenshotCardAction.EXTEND
                val vx = x - filmO[0]
                val vy = y - filmO[1]
                val c = cos(-filmO[3])
                val sn = sin(-filmO[3])
                val fx = (c * vx - sn * vy) / filmO[2]
                val fy = (sn * vx + c * vy) / filmO[2]
                if (abs(fx) < W / 2 && abs(fy) < H / 2) return ScreenshotCardAction.EDIT
            }
            ScreenshotCardStyle.RIPPLE, ScreenshotCardStyle.SILK, ScreenshotCardStyle.RIBBON, ScreenshotCardStyle.WORMHOLE, ScreenshotCardStyle.TRACE, ScreenshotCardStyle.TRACE_WAVE, ScreenshotCardStyle.APERTURE, ScreenshotCardStyle.TWIRL, ScreenshotCardStyle.AURORA, ScreenshotCardStyle.SWELL, ScreenshotCardStyle.BEAM, ScreenshotCardStyle.MIRROR -> {
                labels.firstOrNull { it.shown && it.hitBox.contains(x, y) }?.let { return it.action }
                if (cardBox.contains(x, y)) return ScreenshotCardAction.EDIT
                if (cardBox2.contains(x, y)) return ScreenshotCardAction.PANEL
            }
            ScreenshotCardStyle.DRIFT -> {
                labels.firstOrNull { it.shown && it.hitBox.contains(x, y) }?.let { return it.action }
                // The photo lies turned a little.
                val vx = x - (cardBox.centerX())
                val vy = y - (cardBox.centerY())
                val c = cos(-DRIFT_YAW)
                val sn = sin(-DRIFT_YAW)
                if (abs(c * vx - sn * vy) < CARD_HX + 4f && abs(sn * vx + c * vy) < CARD_HX * H / W + 4f) return ScreenshotCardAction.EDIT
                if (cardBox2.contains(x, y)) return ScreenshotCardAction.PANEL
            }
            else -> {
                if (open) {
                    if (flip < 0.98f) return ScreenshotCardAction.PANEL
                    labels.firstOrNull { it.hitBox.contains(x, y) }?.let { return it.action }
                    if (flipBack.contains(x, y)) return ScreenshotCardAction.ORB
                } else {
                    if (flip > 0.02f) return if (cardBox.contains(x, y)) ScreenshotCardAction.PANEL else null
                    if (cardBox.contains(x, y)) return ScreenshotCardAction.ORB
                }
            }
        }
        return null
    }

    fun touchRegion(open: Boolean): Region {
        val region = Region()
        val d = density
        fun add(r: RectF) = region.union(Rect((r.left * d).toInt(), (r.top * d).toInt(), (r.right * d).toInt() + 1, (r.bottom * d).toInt() + 1))
        when (style) {
            ScreenshotCardStyle.LIQUID_ORB -> {
                add(RectF(ORB_X - ORB_R - 10, H - 100 - ORB_R - 10, ORB_X + ORB_R + 10, H - 100 + ORB_R + 10))
                if (open) add(RectF(ORB_X - 28, H - 100 - 70 - 52 * 3 - 28, ORB_X + 23 + 112 + 28, H - 100))
            }
            ScreenshotCardStyle.GLASS_CARD -> add(RectF(12f, H - 163.5f - 123.5f, 276f, H - 163.5f + 123.5f))
            ScreenshotCardStyle.INSTANT_PHOTO -> {
                add(RectF(W / 2 - 152, H - 61 - 34, W / 2 + 152, H - 61 + 34))
                add(RectF(W / 2 - CAM_PHX - 4, H - 92 + 14 - 2 * CAM_PHY - 4, W / 2 + CAM_PHX + 4, H - 92))
            }
            ScreenshotCardStyle.PEEL -> {
                add(RectF(PEEL_X - W * PEEL_S / 2 - 8, H - 165.5f - H * PEEL_S / 2 - 8, PEEL_X + W * PEEL_S / 2 + 16, H - 165.5f + H * PEEL_S / 2 + 16))
                add(RectF(138f, H - 79 - 35, 140f + 64 * actions.size + 4, H - 79 + 35))
            }
            ScreenshotCardStyle.RIPPLE, ScreenshotCardStyle.SILK, ScreenshotCardStyle.RIBBON, ScreenshotCardStyle.WORMHOLE, ScreenshotCardStyle.TRACE, ScreenshotCardStyle.TRACE_WAVE, ScreenshotCardStyle.APERTURE, ScreenshotCardStyle.TWIRL, ScreenshotCardStyle.AURORA, ScreenshotCardStyle.SWELL, ScreenshotCardStyle.BEAM, ScreenshotCardStyle.MIRROR -> {
                val hy = CARD_HX * H / W
                add(RectF(CARD_X - CARD_HX - 6f, H - CARD_FROM_BOTTOM - hy - 6f, 280f, H - CARD_FROM_BOTTOM + hy + 6f))
            }
            ScreenshotCardStyle.DRIFT -> {
                val hy = CARD_HX * H / W
                add(RectF(DRIFT_X - CARD_HX - 14f, H - DRIFT_FROM_BOTTOM - hy - 14f, 206f + 84f + 4f, H - DRIFT_FROM_BOTTOM + hy + 14f))
            }
            else -> {
                if (open) add(RectF(22f, H - 191 - FLIP_HY - 4, 22 + 2 * FLIP_BX + 4, H - 191 + FLIP_HY + 4))
                else add(RectF(FLIP_X - FLIP_HX - 8, H - 191 - FLIP_HY - 8, FLIP_X + FLIP_HX + 8, H - 191 + FLIP_HY + 8))
            }
        }
        return region
    }

    companion object {
        const val ORB_X = 62f
        const val ORB_R = 42f
        const val CAM_PHX = 62f
        const val CAM_PHY = 138f
        const val PEEL_X = 73.6f
        const val PEEL_S = 0.26f
        const val FLIP_X = 87f
        const val FLIP_HX = 65f
        const val FLIP_HY = 145f
        const val FLIP_BX = 112f
        const val FLIP_YAW = -0.22f

        // Round three: where the card rests (dp from the left and from the bottom) and its half width.
        const val CARD_X = 72f
        const val CARD_HX = 52f
        const val CARD_FROM_BOTTOM = 175f
        const val DRIFT_X = 74f
        const val DRIFT_FROM_BOTTOM = 177f
        const val DRIFT_YAW = -0.07f

        fun sourceOf(style: ScreenshotCardStyle): String = when (style) {
            ScreenshotCardStyle.LIQUID_ORB -> ORB_AGSL
            ScreenshotCardStyle.GLASS_CARD -> CARD_AGSL
            ScreenshotCardStyle.INSTANT_PHOTO -> PHOTO_AGSL
            ScreenshotCardStyle.PEEL -> PEEL_AGSL
            ScreenshotCardStyle.RIPPLE -> CARD_PHYS_PRELUDE + RIPPLE_AGSL
            ScreenshotCardStyle.SILK -> CARD_PHYS_PRELUDE + SILK_BG_AGSL
            ScreenshotCardStyle.DRIFT -> CARD_PHYS_PRELUDE + DRIFT_AGSL
            ScreenshotCardStyle.RIBBON, ScreenshotCardStyle.WORMHOLE -> SCREENSHOT_SURFACE_BG_AGSL
            ScreenshotCardStyle.TRACE, ScreenshotCardStyle.TRACE_WAVE -> CARD_PHYS_PRELUDE + TRACE_AGSL
            ScreenshotCardStyle.APERTURE -> CARD_PHYS_PRELUDE + APERTURE_AGSL
            ScreenshotCardStyle.TWIRL -> CARD_PHYS_PRELUDE + TWIRL_BG_AGSL
            ScreenshotCardStyle.AURORA -> CARD_PHYS_PRELUDE + SHOT_AURORA_AGSL
            ScreenshotCardStyle.SWELL -> CARD_PHYS_PRELUDE + SHOT_SWELL_AGSL
            ScreenshotCardStyle.BEAM -> CARD_PHYS_PRELUDE + SHOT_BEAM_AGSL
            ScreenshotCardStyle.MIRROR -> CARD_PHYS_PRELUDE + SHOT_MIRROR_AGSL
            else -> FLIP_AGSL
        }
    }
}

// =====================================================================================
// AGSL. Everything below works in dp (p = xy / uDp). Children are mapped to screen px.
// =====================================================================================

internal const val CARD_PRELUDE = """
uniform shader shot;
uniform shader shotQ;
uniform shader blurS;
uniform shader blurL;
uniform float2 uPhone;
uniform float uDp;
uniform float3 uPal0;
uniform float3 uPal1;
uniform float uAlpha;

float3 sharpAt(float2 p) { return float3(shot.eval(p * uDp).rgb); }
float3 sharpQ(float2 p) { return float3(shotQ.eval(p * uDp).rgb); }
float3 blurSAt(float2 p) { return float3(blurS.eval(p * uDp).rgb); }
float3 blurLAt(float2 p) { return float3(blurL.eval(p * uDp).rgb); }
float luma(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
float3 sat3(float3 c, float s) { float l = luma(c); return max(mix(float3(l), c, s), float3(0.0)); }
float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
float3 band(float3 c, float lo, float hi) { float l = luma(c); float t = lo + (hi - lo) * ss(0.0, 1.0, l); return l > 0.002 ? c * (t / l) : float3(t); }
float sdBox(float2 p, float2 c, float2 hb, float r) { r = min(r, min(hb.x, hb.y)); float2 q = abs(p - c) - hb + float2(r); return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r; }
float sdCap(float2 p, float2 a, float2 b, float r) { float2 pa = p - a; float2 ba = b - a; float h = clamp(dot(pa, ba) / max(dot(ba, ba), 0.0001), 0.0, 1.0); return length(pa - ba * h) - r; }
float smin(float a, float b, float k) { if (k <= 0.001) { return min(a, b); } float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0); return mix(b, a, h) - k * h * (1.0 - h); }
float cover(float d) { return clamp(0.5 - d * uDp, 0.0, 1.0); }
float soft(float d, float blur) { return 1.0 - ss(-blur * 0.35, blur, d); }
float2 rot(float2 v, float a) { float c = cos(a); float s = sin(a); return float2(c * v.x - s * v.y, s * v.x + c * v.y); }
float facingL(float2 n) { return dot(n, normalize(float2(-0.55, -0.83))); }
float sq(float x) { return x * x; }

// Mid-tone glass: the blurred screen shows through, bent at the bevel, lifted to between a third
// and a half of the way to white; where the screen behind is plain, the screenshot's colour fills in.
float3 glassMid(float2 p, float d, float2 n, float bevel, float bend, float3 tint, float baseTint) {
  float rim = clamp(1.0 + d / bevel, 0.0, 1.0); rim = rim * rim * rim;
  float2 at = p - n * rim * bend;
  float sp = rim * 2.2;
  float3 fr = float3(blurLAt(at - n * sp).r, blurLAt(at).g, blurLAt(at + n * sp).b);
  float3 ln = float3(blurSAt(at - n * sp).r, blurSAt(at).g, blurSAt(at + n * sp).b);
  float3 c = sat3(mix(fr, ln, 0.35 + rim * 0.5), 1.5);
  float mx = max(c.r, max(c.g, c.b));
  float mn = min(c.r, min(c.g, c.b));
  float chroma = (mx - mn) / max(mx, 0.02);
  float l = luma(c);
  c = mix(c, tint, clamp(baseTint + 0.34 * (1.0 - ss(0.15, 0.5, chroma)) + 0.18 * ss(0.6, 0.95, l), 0.0, 0.62));
  l = luma(c);
  float tg = 0.30 + 0.16 * ss(0.0, 1.0, l);
  c = l > 0.002 ? c * (tg / l) : float3(tg);
  c = sat3(c, 1.3);
  float f = facingL(n);
  c += float3(rim * 0.18 * ss(-0.2, 0.7, f));
  c *= 1.0 - rim * 0.22 * ss(-0.2, 0.7, -f);
  c += float3(exp(-abs(d + 0.8) / 0.6) * (0.05 + 0.45 * ss(-0.3, 0.8, f)));
  c *= 1.0 - 0.14 * exp(-abs(d + 2.3) / 0.9);
  return c;
}

// A body lit from inside in one hue, brighter than the glass, with a bright lip along its top.
float3 litBody(float2 p, float2 c0, float2 hb, float d, float3 hue) {
  float v = clamp((p.y - (c0.y - hb.y)) / max(2.0 * hb.y, 1.0), 0.0, 1.0);
  float3 h = sat3(hue, 1.2);
  float3 c = mix(band(h, 0.52, 0.56), band(h, 0.40, 0.44), v);
  c += h * 0.10 * exp(-sq((v - 0.25) / 0.3));
  c += float3(0.40 * exp(-abs(d + 0.9) / 0.55) * (1.0 - ss(0.0, 0.45, v)));
  c += float3(0.06 * exp(-abs(d + 0.9) / 0.55));
  return c;
}

// The card over the live app, premultiplied. k darkens the app (shadow, dim), b mixes the blurred
// screenshot over it (the app softening), g adds light to it.
half4 outp(float4 bodyP, float k, float b, float3 bl, float3 g) {
  float cov = bodyP.a;
  float aBg = 1.0 - (1.0 - b) * k;
  float3 oBg = bl * b * k + g;
  float a = cov + (1.0 - cov) * aBg;
  float3 o = bodyP.rgb + (1.0 - cov) * oBg;
  return half4(half3(o * uAlpha), half(a * uAlpha));
}
// Lays colour c at coverage a over what is already there (premultiplied).
float4 over(float4 acc, float3 c, float a) { return float4(clamp(c, 0.0, 1.0) * a, a) + acc * (1.0 - a); }
"""

private const val ORB_AGSL = """
uniform float4 uOrb;
uniform float4 uOrb2;
uniform float4 uOrb3;
uniform float4 uB0;
uniform float4 uB1;
uniform float4 uB2;
uniform float4 uB3;

float4 beadOf(int i) { if (i == 0) { return uB0; } if (i == 1) { return uB1; } if (i == 2) { return uB2; } return uB3; }
float dOrb(float2 p) { return sdBox(p, uOrb.xy, uOrb.zw, uOrb2.x); }
float dBead(float2 p, int i) { float4 b = beadOf(i); if (b.z < 0.5) { return 10000.0; } return sdCap(p, b.xy, b.xy + float2(b.w, 0.0), b.z); }
float bodyAt(float2 p) { float d = dOrb(p); for (int i = 0; i < 4; i++) { d = smin(d, dBead(p, i), uOrb3.y); } return d; }
float2 nrm(float2 p) { float e = 0.8; float2 gr = float2(bodyAt(p + float2(e, 0.0)) - bodyAt(p - float2(e, 0.0)), bodyAt(p + float2(0.0, e)) - bodyAt(p - float2(0.0, e))); return gr / max(length(gr), 0.0001); }

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float2 c = uOrb.xy;
  float2 hb = uOrb.zw;
  float lens = uOrb2.y;
  float kc = uOrb2.z;
  float dim = uOrb2.w;
  float shA = uOrb3.x;
  float pressed = uOrb3.z;
  float extI = uOrb3.w;
  float dO = dOrb(p);
  float dB = 10000.0;
  for (int i = 0; i < 4; i++) { dB = min(dB, dBead(p, i)); }
  float d = bodyAt(p);
  float rr = max(min(hb.x, hb.y), 1.0);
  float3 cc = mix(uPal0, uPal1, 0.4);
  float k = (1.0 - dim) * (1.0 - 0.32 * shA * soft(bodyAt(p - float2(0.0, 7.0)), 16.0));
  float2 cq = (p - (c + float2(rr * 0.22, rr * 0.86))) / float2(rr * 0.95, rr * 0.40);
  float caus = exp(-dot(cq, cq)) * lens * ss(-2.0, 6.0, dO);
  float3 g = cc * caus * 0.35;
  if (d > 2.0 / uDp) { return outp(float4(0.0), k, 0.0, float3(0.0), g); }
  float2 q = p - c;
  float lq = length(q);
  float dn = clamp(lq / rr, 0.0, 1.0);
  float bend = lens * pow(ss(0.55, 1.0, dn), 2.0);
  float2 sp = q * (1.0 + 0.55 * bend) / kc + uPhone * 0.5;
  float3 orb = kc < 0.35 ? sharpQ(sp) : sharpAt(sp);
  float2 n2 = lq > 0.001 ? q / lq : float2(0.0);
  float rimW = ss(0.94, 0.995, dn) * lens;
  float2 at = p - n2 * 10.0 * rimW;
  float3 rimC = sat3(float3(blurSAt(at - n2 * 2.0).r, blurSAt(at).g, blurSAt(at + n2 * 2.0).b), 1.4);
  orb = mix(orb, rimC, rimW * 0.6);
  orb *= mix(1.0, 0.86 + 0.14 * sqrt(max(1.0 - dn * dn, 0.0)), lens);
  orb *= 1.0 - lens * 0.18 * ss(0.92, 0.965, dn) * (1.0 - ss(0.965, 0.99, dn));
  float tl = dot(-n2, normalize(float2(0.62, 0.78)));
  orb += lens * 0.55 * ss(0.90, 0.985, dn) * (1.0 - ss(0.985, 1.0, dn)) * ss(0.35, 0.95, tl);
  float2 hl = (q / rr - float2(-0.36, -0.42)) * float2(1.0, 1.8);
  orb += lens * 0.38 * exp(-dot(hl, hl) / 0.020);
  float2 cg = q / rr - float2(0.25, 0.62);
  orb += lens * 0.28 * exp(-dot(cg, cg) / 0.05) * cc;
  orb += (1.0 - lens) * 0.20 * exp(-abs(dO + 0.8) / 0.6);
  float3 col = orb;
  float wO = ss(-5.0, 5.0, dB - dO);
  if (wO < 0.999) {
    float2 n = nrm(p);
    float3 gl = glassMid(p, d, n, 12.0, 16.0, cc, 0.08);
    for (int i = 0; i < 4; i++) {
      float di = dBead(p, i);
      float fi = float(i);
      if (abs(extI - fi) < 0.5) {
        float4 e = beadOf(i);
        float3 lit = litBody(p, float2(e.x + e.w * 0.5, e.y), float2(e.w * 0.5 + e.z, e.z), di, mix(uPal0, uPal1, 0.35));
        if (abs(pressed - fi) < 0.5) { lit *= 1.15; }
        gl = mix(gl, lit, ss(1.5, -1.5, di));
      } else if (abs(pressed - fi) < 0.5) {
        gl += float3(0.10 * ss(1.0, -1.0, di));
      }
    }
    col = mix(gl, orb, wO);
  }
  return outp(over(float4(0.0), col, cover(d)), k, 0.0, float3(0.0), g);
}
"""

private const val CARD_AGSL = """
uniform float4 uThumb;
uniform float4 uThumb2;
uniform float4 uFrame;
uniform float4 uWave;
uniform float4 uPan;
uniform float4 uRows;
uniform float4 uPress;

float dThumb(float2 p) { return sdBox(p, uThumb.xy, uThumb.zw, uThumb2.x); }
float dPanel(float2 p) { return smin(sdBox(p, uFrame.xy, uFrame.zw, 30.0), sdBox(p, uWave.xy, uWave.zw, uPan.x), 10.0); }
float bodyAt(float2 p) { return smin(dPanel(p), dThumb(p), uPan.y); }
float2 nrm(float2 p) { float e = 0.8; float2 gr = float2(bodyAt(p + float2(e, 0.0)) - bodyAt(p - float2(e, 0.0)), bodyAt(p + float2(0.0, e)) - bodyAt(p - float2(0.0, e))); return gr / max(length(gr), 0.0001); }

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float dim = uThumb2.z;
  float bl = uThumb2.w;
  float on = uPan.z;
  float lead = uPan.w;
  float dT = dThumb(p);
  float dP = on > 0.5 ? bodyAt(p) : 10000.0;
  float3 cc = mix(uPal0, uPal1, 0.5);
  float sh = on > 0.5 ? soft(bodyAt(p - float2(0.0, 10.0)), 24.0) : soft(dThumb(p - float2(0.0, 7.0)), 16.0);
  float k = (1.0 - dim) * (1.0 - 0.40 * sh);
  float3 blr = bl > 0.001 ? blurSAt(p) : float3(0.0);
  if (min(dP, dT) > 2.0 / uDp) { return outp(float4(0.0), k, bl, blr, float3(0.0)); }
  float4 acc = float4(0.0);
  if (dP < 2.0 / uDp) {
    float2 n = nrm(p);
    float xf = clamp((p.x - (uFrame.x - uFrame.z)) / max(uWave.x + uWave.z - (uFrame.x - uFrame.z), 1.0), 0.0, 1.0);
    float3 gl = glassMid(p, dP, n, 16.0, 22.0, mix(uPal0, uPal1, xf), 0.08);
    gl *= 1.0 - 0.35 * soft(dThumb(p - float2(0.0, 3.0)), 9.0) * step(0.0, dT);
    for (int i = 0; i < 4; i++) {
      float fi = float(i);
      if (fi < uPress.z) {
        float2 rc = uRows.xy + float2(0.0, 52.0 * fi);
        bool pr = abs(uPress.x - fi) < 0.5;
        if (abs(uPress.y - fi) < 0.5) {
          float rr = uPan.x;
          float e = abs(rc.y - uWave.y) + uRows.w - (uWave.w - rr);
          float lim = e <= 0.0 ? lead : lead - rr + sqrt(max(rr * rr - e * e, 0.0));
          float r0 = rc.x - uRows.z;
          float r1 = min(rc.x + uRows.z, lim - 9.0);
          if (r1 > r0 + 8.0) {
            float2 lc = float2((r0 + r1) * 0.5, rc.y);
            float2 lh = float2((r1 - r0) * 0.5, uRows.w);
            float dr = sdBox(p, lc, lh, 16.0);
            float3 lit = litBody(p, lc, lh, dr, mix(uPal0, uPal1, 0.35));
            if (pr) { lit *= 1.15; }
            gl = mix(gl, lit, cover(dr));
          }
        } else if (pr) {
          gl += float3(0.10 * cover(sdBox(p, rc, uRows.zw, 16.0)));
        }
      }
    }
    acc = over(acc, gl, cover(dP));
  }
  if (dT < 2.0 / uDp) {
    float2 sp = (p - uThumb.xy) / uThumb2.y + uPhone * 0.5;
    float3 sc = uThumb2.y < 0.35 ? sharpQ(sp) : sharpAt(sp);
    float2 qd = (p - uThumb.xy) / max(uThumb.zw, float2(1.0));
    float f = dot(normalize(qd + float2(0.0001)), normalize(float2(-0.55, -0.83)));
    sc += exp(-abs(dT + 0.6) / 0.5) * (0.08 + 0.35 * ss(0.0, 0.8, f));
    sc *= 1.0 - 0.20 * exp(-abs(dT + 1.8) / 0.8);
    acc = over(acc, sc, cover(dT));
  }
  return outp(acc, k, bl, blr, float3(0.0));
}
"""

private const val PHOTO_AGSL = """
uniform float4 uSuck;
uniform float4 uIsl;
uniform float4 uIsl2;
uniform float4 uPh;
uniform float4 uPh2;
uniform float4 uPh3;
uniform float4 uIcons;
uniform float4 uWell;

float dIsland(float2 p) { return sdBox(p, uIsl.xy, uIsl.zw, uIsl2.x); }
float dPhoto(float2 pp) { return sdBox(pp, uPh.xy, uPh.zw, uPh2.x); }
float2 nrmI(float2 p) { float e = 0.8; float2 gr = float2(dIsland(p + float2(e, 0.0)) - dIsland(p - float2(e, 0.0)), dIsland(p + float2(0.0, e)) - dIsland(p - float2(0.0, e))); return gr / max(length(gr), 0.0001); }
float iconX(int i) { if (i == 0) { return uIcons.x; } if (i == 1) { return uIcons.y; } if (i == 2) { return uIcons.z; } return uIcons.w; }

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float sk = uSuck.x;
  float dim = uSuck.y;
  float2 home = float2(uPhone.x * 0.5, uSuck.w);
  float3 cc = mix(uPal0, uPal1, 0.5);
  float k = 1.0 - dim;
  float3 g = float3(0.0);
  float4 acc = float4(0.0);
  // the screen pulled into the home bar
  if (sk > 0.0 && sk < 1.0) {
    float2 rel = p - home;
    float r = length(rel);
    float S = 1.0 - sk;
    float pull = sk * 1.6 * exp(-r / 170.0);
    float rs = r / max(S, 0.001) * (1.0 + pull);
    float ang = atan(rel.y, rel.x) - 0.25 * sk * exp(-r / 260.0);
    float2 dv = float2(cos(ang), sin(ang));
    float2 src = home + dv * rs;
    float2 e2 = min(src, uPhone - src);
    float de = min(e2.x, e2.y);
    float scl = S / (1.0 + pull);
    float dout = -de * scl;
    if (dout > 0.0) { k *= 1.0 - 0.40 * soft(dout, 18.0); }
    if (dout < 2.0 / uDp) {
      float near = sk * exp(-r / 130.0);
      float2 off = dv * near * 5.0 / max(scl, 0.05);
      float3 s = scl < 0.4 ? sharpQ(src) : float3(sharpAt(src - off).r, sharpAt(src).g, sharpAt(src + off).b);
      s = mix(s, blurSAt(src), ss(0.0, 0.6, near));
      s += 0.35 * exp(-max(-dout, 0.0) / 1.4) * mix(cc, float3(1.0), 0.4);
      acc = over(acc, s, cover(dout));
    }
  }
  g += uSuck.z * exp(-length((p - home) * float2(0.5, 1.0)) / 10.0) * mix(cc, float3(1.0), 0.5) * 0.7;
  float slotY = uPh3.y;
  // the photo, standing in the island's slot
  if (uPh3.x > 0.5 && p.y < slotY + 0.5) {
    float2 pv = uPh2.zw;
    float2 pp = rot(p - pv, -uPh2.y) + pv;
    float dF = dPhoto(pp);
    k *= 1.0 - 0.38 * soft(dPhoto(pp - float2(0.0, 8.0)), 18.0);
    if (dF < 2.0 / uDp) {
      float e = 0.8;
      float2 nF = normalize(float2(dPhoto(pp + float2(e, 0.0)) - dPhoto(pp - float2(e, 0.0)), dPhoto(pp + float2(0.0, e)) - dPhoto(pp - float2(0.0, e))) + float2(0.00001));
      float fw = 5.0;
      float2 ih = uPh.zw - float2(fw);
      float dIn = sdBox(pp, uPh.xy, ih, max(uPh2.x - fw, 4.0));
      float3 fr = glassMid(p, dF, nF, fw, 8.0, cc, 0.10);
      float2 lc = (pp - uPh.xy) / ih;
      float2 sp = (lc * 0.5 + 0.5) * uPhone;
      float3 pic = sharpQ(sp);
      float3 milky = band(mix(blurLAt(sp), cc, 0.35), 0.50, 0.62);
      pic = mix(pic, milky, uPh3.z);
      pic *= 1.0 - 0.25 * exp(-abs(dIn) / 2.0);
      float3 ph = mix(fr, pic, cover(dIn));
      acc = over(acc, ph, cover(dF));
    }
  }
  // the island
  if (uIsl.z > 0.5) {
    float dI = dIsland(p);
    k *= 1.0 - 0.42 * soft(dIsland(p - float2(0.0, 7.0)), 20.0);
    if (dI < 2.0 / uDp) {
      float2 n = nrmI(p);
      float3 gl = glassMid(p, dI, n, 12.0, 16.0, cc, 0.08);
      float ws = uWell.x;
      for (int i = 0; i < 4; i++) {
        float fi = float(i);
        if (fi < uPh3.w) {
          float2 ic = float2(iconX(i), uIsl.y);
          float2 wh = float2(33.0, 27.0) * ws;
          float dw = sdBox(p, ic, wh, 18.0 * ws);
          bool pr = abs(uIsl2.w - fi) < 0.5;
          if (abs(uIsl2.y - fi) < 0.5 && ws > 0.05) {
            float3 lit = litBody(p, ic, wh, dw, mix(uPal0, uPal1, 0.35));
            if (pr) { lit *= 1.15; }
            gl = mix(gl, lit, cover(dw));
          } else if (pr) {
            gl += float3(0.10 * cover(dw));
          }
        }
      }
      float slot = sdBox(p, float2(uPhone.x * 0.5, slotY + 1.5), float2(uPh.z + 4.0, 1.4), 1.4);
      gl = mix(gl, gl * 0.35, cover(slot) * uPh3.x);
      acc = over(acc, gl, cover(dI));
    }
  }
  return outp(acc, k, 0.0, float3(0.0), g);
}
"""

private const val PEEL_AGSL = """
uniform float4 uFilm;
uniform float4 uCurl;
uniform float4 uFx;
uniform float4 uShelf;
uniform float4 uShelf2;
uniform float4 uItems;
uniform float uCount;

float dF(float2 s) { return sdBox(s, uPhone * 0.5, uPhone * 0.5, 34.0); }
float dShelf(float2 p) { return sdBox(p, uShelf.xy, uShelf.zw, uShelf2.x); }
float2 nrmS(float2 p) { float e = 0.8; float2 gr = float2(dShelf(p + float2(e, 0.0)) - dShelf(p - float2(e, 0.0)), dShelf(p + float2(0.0, e)) - dShelf(p - float2(0.0, e))); return gr / max(length(gr), 0.0001); }
float itemX(int i) { if (i == 0) { return uItems.x; } if (i == 1) { return uItems.y; } if (i == 2) { return uItems.z; } return uItems.w; }

// What the film shows at p: rgb and 1, or no film and minus the curl's shadow there.
float4 film(float2 p) {
  float2 O = uFilm.xy;
  float s = uFilm.z;
  float th = uFilm.w;
  float2 f = rot(p - O, -th) / s + uPhone * 0.5;
  float2 dir = normalize(float2(1.0, 0.85));
  float D = uCurl.x;
  float R = uCurl.y;
  float2 fp = uPhone - dir * D;
  float x = dot(f - fp, dir);
  float2 base = f - x * dir;
  int kind = 0;
  float2 src = f;
  float a = 0.0;
  if (x < 0.0) {
    float2 s3 = base + dir * (3.14159265 * R - x);
    if (dF(s3) < 0.0) { kind = 3; src = s3; a = 3.14159265; }
    else if (dF(f) < 0.0) { kind = 1; }
  } else if (x <= R) {
    float an = asin(clamp(x / R, 0.0, 1.0));
    float2 s2 = base + dir * (R * (3.14159265 - an));
    float2 s1 = base + dir * (R * an);
    if (dF(s2) < 0.0) { kind = 3; src = s2; a = 3.14159265 - an; }
    else if (dF(s1) < 0.0) { kind = 2; src = s1; a = an; }
  }
  if (kind == 0) {
    float sh = 0.0;
    if (x > 0.0 && dF(base - dir * 2.0) < 0.0) { sh = 0.45 * exp(-max(x - R * 0.6, 0.0) * s / 8.0); }
    return float4(0.0, 0.0, 0.0, -sh);
  }
  float3 c;
  float dr = dF(src) * s;
  if (kind != 3) {
    c = s < 0.4 ? sharpQ(src) : sharpAt(src);
    if (kind == 2) { c *= 1.0 - 0.38 * sin(a); c += 0.14 * exp(-sq((a - 0.25) / 0.2)); }
    c = mix(c, float3(1.0), 0.40 * uFx.z * exp(-abs(dr + 0.6) / 0.4));
  } else {
    c = band(sat3(blurSAt(src), 1.2), 0.26, 0.52);
    c *= 0.86 + 0.14 * sin(a);
    if (a < 3.1405) { c += 0.38 * exp(-sq((a - 0.60 * 3.14159265) / 0.15)); }
    c = mix(c, float3(1.0), 0.35 * exp(-abs(dr + 0.6) / 0.4));
  }
  return float4(c, 1.0);
}

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float soften = uCurl.z;
  float k = 1.0 - soften * 0.25;
  float3 blr = soften > 0.001 ? blurSAt(p) : float3(0.0);
  float2 O = uFilm.xy;
  float s = uFilm.z;
  float th = uFilm.w;
  float3 cc = mix(uPal0, uPal1, 0.5);
  float2 fc = rot(p - O, -th) / s + uPhone * 0.5;
  float near = dF(fc) * s;
  // the film's shadow, cast only where the film really is
  if (uFx.x > 0.0 && near < 24.0) {
    float cs = 0.0;
    if (film(p - float2(1.0, 5.0)).a > 0.5) { cs += 1.0; }
    if (film(p - float2(3.0, 9.0)).a > 0.5) { cs += 1.0; }
    if (film(p - float2(5.0, 13.0)).a > 0.5) { cs += 1.0; }
    if (film(p - float2(7.0, 17.0)).a > 0.5) { cs += 1.0; }
    k *= 1.0 - uFx.x * 0.40 * cs * 0.25;
  }
  float4 acc = float4(0.0);
  if (uCurl.w > 0.5 && near < 3.0) {
    float h = 0.25 / uDp;
    float4 f0 = film(p + float2(-h, -h));
    float4 f1 = film(p + float2(h, -h));
    float4 f2 = film(p + float2(-h, h));
    float4 f3 = film(p + float2(h, h));
    float3 fs = float3(0.0);
    float cnt = 0.0;
    float shd = 0.0;
    if (f0.a > 0.5) { fs += clamp(f0.rgb, 0.0, 1.0); cnt += 1.0; } else { shd += -f0.a; }
    if (f1.a > 0.5) { fs += clamp(f1.rgb, 0.0, 1.0); cnt += 1.0; } else { shd += -f1.a; }
    if (f2.a > 0.5) { fs += clamp(f2.rgb, 0.0, 1.0); cnt += 1.0; } else { shd += -f2.a; }
    if (f3.a > 0.5) { fs += clamp(f3.rgb, 0.0, 1.0); cnt += 1.0; } else { shd += -f3.a; }
    acc = float4(fs * 0.25, cnt * 0.25);
    if (cnt < 4.0) { k *= 1.0 - shd / (4.0 - cnt); }
  }
  // the glass shelf
  if (uShelf2.w > 0.5) {
    float dS = dShelf(p);
    k *= 1.0 - 0.40 * soft(dShelf(p - float2(0.0, 7.0)), 16.0);
    if (dS < 2.0 / uDp) {
      float2 n = nrmS(p);
      float3 gl = glassMid(p, dS, n, 12.0, 16.0, cc, 0.08);
      float lead = uShelf2.y;
      for (int i = 0; i < 4; i++) {
        float fi = float(i);
        if (fi < uCount) {
          float2 ic = float2(itemX(i), uShelf.y);
          bool pr = abs(uShelf2.z - fi) < 0.5;
          if (abs(uFx.y - fi) < 0.5) {
            float r0 = ic.x - 29.0;
            float r1 = min(ic.x + 29.0, lead - 6.0);
            if (r1 > r0 + 8.0) {
              float2 lc = float2((r0 + r1) * 0.5, ic.y);
              float2 lh = float2((r1 - r0) * 0.5, 27.0);
              float dw = sdBox(p, lc, lh, 16.0);
              float3 lit = litBody(p, lc, lh, dw, mix(uPal0, uPal1, 0.35));
              if (pr) { lit *= 1.15; }
              gl = mix(gl, lit, cover(dw));
            }
          } else if (pr) {
            gl += float3(0.10 * cover(sdBox(p, ic, float2(29.0, 27.0), 16.0)));
          }
        }
      }
      acc = over(acc, gl, cover(dS));
    }
  }
  return outp(acc, k, soften, blr, float3(0.0));
}
"""

private const val FLIP_AGSL = """
uniform shader atlas;
uniform float4 uCard;
uniform float4 uRot;
uniform float4 uFx;
uniform float4 uFl;

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float dim = uFx.x;
  float bl = uFx.y;
  float shA = uFx.z;
  float pressed = uFx.w;
  float fl = uFl.x;
  float gloss = uFl.y;
  float extI = uFl.z;
  float2 c = uCard.xy;
  float2 hs = uCard.zw;
  float yaw = uRot.x;
  float pitch = uRot.y;
  float rad = uRot.z;
  float th = uRot.w;
  float3 blr = bl > 0.001 ? blurSAt(p) : float3(0.0);
  float pw = hs.x * max(abs(cos(yaw)), 0.12);
  float k = (1.0 - dim) * (1.0 - shA * 0.42 * soft(sdBox(p, c + float2(10.0, 16.0), float2(pw, hs.y), rad), 22.0));
  float cy = cos(yaw);
  float sy = sin(yaw);
  float cp = cos(pitch);
  float sp = sin(pitch);
  float3 ex = float3(cy, sp * sy, -cp * sy);
  float3 ey = float3(0.0, cp, sp);
  float3 nz = float3(sy, -sp * cy, cp * cy);
  float Dd = 760.0;
  float3 eye = float3(c, -Dd);
  float3 dir = float3(p - c, Dd);
  float dn = dot(dir, nz);
  if (abs(dn) < 0.001) { return outp(float4(0.0), k, bl, blr, float3(0.0)); }
  bool front = dn > 0.0;
  float3 A0 = float3(c, 0.0);
  float3 A1 = float3(c, 0.0) + nz * th;
  float3 Cn = front ? A0 : A1;
  float3 Cf = front ? A1 : A0;
  float3 Xn = eye + dir * (dot(Cn - eye, nz) / dn);
  float3 Xf = eye + dir * (dot(Cf - eye, nz) / dn);
  float2 ln = float2(dot(Xn - Cn, ex), dot(Xn - Cn, ey));
  float2 lf = float2(dot(Xf - Cf, ex), dot(Xf - Cf, ey));
  float scl = Dd / max(Xn.z + Dd, 1.0);
  float dN = sdBox(ln, float2(0.0), hs, rad) * scl;
  float dFa = sdBox(lf, float2(0.0), hs, rad) * scl;
  float3 nv = front ? -nz : nz;
  float3 Ld = normalize(float3(-0.45, -0.65, -0.62));
  float diff = max(dot(nv, Ld), 0.0);
  float4 acc = float4(0.0);
  if (dFa < 2.0 / uDp) {
    float3 side = band(sat3(blurSAt(p), 1.3), 0.30, 0.55);
    side = mix(side, mix(uPal0, uPal1, 0.5), 0.18) * (0.70 + 0.45 * diff) + float3(0.12);
    acc = over(acc, side, cover(dFa));
  }
  if (dN < 2.0 / uDp) {
    float3 fc;
    float2 lb = front ? ln : float2(-ln.x, ln.y);
    float bb = lb.x / hs.x * 0.55 + lb.y / hs.y * 0.45 - (sin(yaw) * 1.9 - 0.15);
    if (front) {
      float2 lc = ln / hs;
      float2 sp2 = (lc * 0.5 + 0.5) * uPhone;
      fc = hs.x < 120.0 ? sharpQ(sp2) : sharpAt(sp2);
      fc *= 0.80 + 0.30 * diff;
      fc += gloss * 0.16 * exp(-bb * bb / 0.025);
    } else {
      float2 lc = lb / hs;
      float3 b = sat3(blurLAt((lc * 0.5 + 0.5) * uPhone), 1.5);
      float mx = max(b.r, max(b.g, b.b));
      float mn = min(b.r, min(b.g, b.b));
      float3 gl = mix(b, mix(uPal0, uPal1, lc.x * 0.5 + 0.5), clamp(0.08 + 0.34 * (1.0 - ss(0.15, 0.5, (mx - mn) / max(mx, 0.02))) + 0.18 * ss(0.6, 0.95, luma(b)), 0.0, 0.62));
      float l = luma(gl);
      float tg = 0.30 + 0.16 * ss(0.0, 1.0, l);
      gl = sat3(l > 0.002 ? gl * (tg / l) : float3(tg), 1.3);
      gl *= 0.82 + 0.28 * diff;
      float2 tH = float2((2.0 * hs.x - 28.0) / 4.0, (2.0 * hs.y - 28.0) / 4.0);
      for (int i = 0; i < 4; i++) {
        float fi = float(i);
        float colI = fi - 2.0 * floor(fi * 0.5);
        float rowI = floor(fi * 0.5);
        float2 tc = float2(colI < 0.5 ? -(tH.x + 4.0) : (tH.x + 4.0), rowI < 0.5 ? -(tH.y + 4.0) : (tH.y + 4.0));
        float dt = sdBox(lb, tc, tH, 18.0) * scl;
        bool pr = abs(pressed - fi) < 0.5;
        if (abs(extI - fi) < 0.5) {
          float3 lit = litBody(lb, tc, tH, dt, mix(uPal0, uPal1, 0.35)) * (0.85 + 0.2 * diff);
          if (pr) { lit *= 1.15; }
          gl = mix(gl, lit, cover(dt));
        } else if (pr) {
          gl += float3(0.10 * cover(dt));
        }
        float2 gu = (lb - tc) / 64.0 + 0.5;
        if (gu.x > 0.0 && gu.y > 0.0 && gu.x < 1.0 && gu.y < 1.0) {
          float2 cell = float2(colI, rowI) * 0.5;
          float aa = float(atlas.eval((cell + gu * 0.5) * 512.0).a) * ss(0.0, 0.08, gu.x) * ss(1.0, 0.92, gu.x) * ss(0.0, 0.08, gu.y) * ss(1.0, 0.92, gu.y);
          gl = mix(gl, float3(1.0), aa);
        }
      }
      gl += 0.08 * exp(-bb * bb / 0.03);
      fc = gl;
    }
    float2 nn = normalize(lb / hs + float2(0.0001));
    fc += exp(-abs(dN + 0.6) / 0.5) * (0.10 + 0.30 * ss(-0.2, 0.8, dot(nn, normalize(float2(-0.55, -0.83)))));
    fc *= 1.0 - 0.16 * exp(-abs(dN + 2.0) / 0.8);
    acc = over(acc, fc, cover(dN));
  }
  return outp(acc, k, bl, blr, float3(0.0));
}
"""
