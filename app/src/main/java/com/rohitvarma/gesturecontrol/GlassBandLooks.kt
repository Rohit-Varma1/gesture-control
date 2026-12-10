package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Drops and Melt inside (2026-11-13): up/down looks Rohit picked from the glass round
 * (work/updown-subtle). Both are one clean capsule of glass, the band's width from where the swipe
 * began to a little past the thumb, over the screen as it was when the swipe began; only what is
 * inside differs, the outline never changes ("non uniform shape" was why he hated Cloud streak
 * and Smoke).
 *
 * - Drops: his Quick Controls Drops glass as a rod: the blurred screen a little brighter and more
 *   colourful, its colours pulled into the rim and parted, a soft crescent of light.
 * - Melt inside: clear glass; the longer the thumb holds, the more the screen inside runs down in
 *   soft drips; it heals as the glass slides away.
 *
 * Both keep their whole band after release ([KeptBand]) and then slide straight back out through
 * the edge, outline unchanged (as [SLIDE_BACK] lobes do). Below Android 13, or if the program will
 * not compile, a plain graded glass is painted.
 */
internal class GlassBandLooks(private val density: Float) {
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

    private var blur: Bitmap? = null
    private var blurFor: Bitmap? = null
    private var blurJob = 0
    private var blurShader: Shader? = null
    private var blurShaderFor: Bitmap? = null
    private var blurFade = 0f
    private val owner = Handler(Looper.myLooper() ?: Looper.getMainLooper())

    private var program: Any? = null
    private var failed = false
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var fresh = true
    private var held = 0f
    private var time = 0f

    fun reset() {
        fresh = true
    }

    fun setScreen(bitmap: Bitmap?, left: Int, top: Int) {
        screen = bitmap
        screenLeft = left
        screenTop = top
        screenFade = 0f
        blur = null
        blurFor = null
        blurFade = 0f
        if (bitmap != null) startBlur(bitmap)
    }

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

    fun draw(
        canvas: Canvas,
        t: LobeTargets,
        edgeX: Float,
        inwardSign: Float,
        tailY: Float,
        tipY: Float,
        direction: Float,
        releaseAge: Float,
        grow: Float,
        visibility: Float,
    ) {
        if (t.live && fresh) {
            held = 0f
            fresh = false
        }
        val dt = frameSeconds
        if (dt > 0f) {
            time += dt
            if (t.live) held += dt
            if (screen != null) screenFade = min(1f, screenFade + dt / FADE_SECONDS)
            if (blur != null) blurFade = min(1f, blurFade + dt / FADE_SECONDS)
        }
        screen?.let { if (blurFor !== it) startBlur(it) }
        val tune = t.tuning
        val radius = density * t.feel.edgeBandWidthDp * 0.5f * (0.55f + 0.45f * grow)
        val gap = density * GAP_DP
        val past = density * PAST_DP
        val tip = tipY + direction * past * grow
        val lo = min(tailY, tip)
        val hi = max(tailY, tip)
        if (hi - lo < density) return
        // Kept whole through the hold, then slid straight out through the edge.
        val out = KeptBand.fadeProgress(releaseAge, t.bandFinish)
        val slideP = out * out * (3f - 2f * out)
        val slide = slideP * (radius * 2f + gap + density * 6f)
        val alpha = visibility * (1f - smooth((out - 0.65f) / 0.35f)) * if (t.failed) 0.6f else 1f
        if (alpha <= 0.01f) return
        val spineX = edgeX + inwardSign * (gap + radius - slide)
        val reach = radius + density * 14f
        val left = spineX - reach
        val right = spineX + reach
        val top = lo - reach
        val bottom = hi + reach
        val melt = if (t.bandLook == BandLook.GLASS_MELT) {
            val speed = tune.fraction(LookParam.GMELT_SPEED).coerceIn(0.3f, 3f)
            density * MELT_MAX_DP * tune.fraction(LookParam.GMELT_AMOUNT) * smooth(held * speed / 1.2f) * (1f - slideP)
        } else 0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canvas.isHardwareAccelerated) {
            val shader = runCatching { setUp(t, tune, spineX, inwardSign, lo, hi, radius, alpha, melt, slide) }
                .onFailure { Log.w(TAG, "Could not set up ${t.bandLook}", it) }
                .getOrNull()
            if (shader != null) {
                shaderPaint.shader = shader
                canvas.drawRect(left, top, right, bottom, shaderPaint)
                shaderPaint.shader = null
                return
            }
        }
        fillPaint.shader = LinearGradient(
            spineX - radius, 0f, spineX + radius, 0f,
            Color.rgb(120, 128, 160), Color.rgb(70, 76, 104), Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = (255f * alpha * 0.85f).roundToInt().coerceIn(0, 255)
        canvas.drawRoundRect(spineX - radius, lo - radius, spineX + radius, hi + radius, radius, radius, fillPaint)
        fillPaint.shader = null
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun program(): RuntimeShader? {
        if (failed) return null
        (program as? RuntimeShader)?.let { return it }
        return runCatching { RuntimeShader(GLASS_BAND_SKSL) }
            .onFailure {
                failed = true
                Log.w(TAG, "Glass up/down looks fall back to their painted version", it)
            }
            .getOrNull()
            ?.also { program = it }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun setUp(
        t: LobeTargets, tune: LookTuning, spineX: Float, inwardSign: Float, lo: Float, hi: Float,
        radius: Float, alpha: Float, melt: Float, slide: Float,
    ): Shader? {
        val shader = program() ?: return null
        val drops = t.bandLook == BandLook.GLASS_DROPS
        shader.setFloatUniform("uMode", if (drops) 0f else 1f)
        shader.setFloatUniform("uSpineX", spineX)
        shader.setFloatUniform("uInward", inwardSign)
        shader.setFloatUniform("uSpan", lo, hi)
        shader.setFloatUniform("uR", radius)
        shader.setFloatUniform("uDp", density)
        shader.setFloatUniform("uAlpha", alpha)
        shader.setFloatUniform("uMelt", melt)
        shader.setFloatUniform("uSlide", slide)
        shader.setFloatUniform("uTime", time % 1000f)
        if (drops) {
            shader.setFloatUniform("uColour", tune.fraction(LookParam.GDROPS_COLOUR))
            shader.setFloatUniform("uBend", tune.fraction(LookParam.GDROPS_BEND))
            shader.setFloatUniform("uShine", tune.fraction(LookParam.GDROPS_LIGHT))
        } else {
            shader.setFloatUniform("uColour", 1f)
            shader.setFloatUniform("uBend", tune.fraction(LookParam.GMELT_BEND))
            shader.setFloatUniform("uShine", tune.fraction(LookParam.GMELT_LIGHT))
        }
        bindScreen(shader)
        bindBlur(shader)
        return shader
    }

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
            shader.setFloatUniform("uHasScreen", screenFade)
        } else {
            shader.setInputShader("uScreen", blankShaderOf())
            shader.setFloatUniform("uScreenOff", 0f, 0f)
            shader.setFloatUniform("uScreenMax", 0f, 0f)
            shader.setFloatUniform("uHasScreen", 0f)
        }
    }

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

    private fun startBlur(sharp: Bitmap) {
        blurFor = sharp
        val job = ++blurJob
        BLUR_WORKER.execute {
            val made = runCatching { eighthBlur(sharp) }
                .onFailure { Log.w(TAG, "Could not blur the band picture", it) }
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

    private fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    companion object {
        private const val TAG = "GestureGlassBand"

        /** Up/down looks that show the screen as the swipe began; the service captures it at touch-down. */
        val NEEDS_SCREEN = setOf(BandLook.GLASS_DROPS, BandLook.GLASS_MELT)
        private const val FADE_SECONDS = 0.08f
        private const val GAP_DP = 3f
        private const val PAST_DP = 30f
        private const val MELT_MAX_DP = 26f
        private val BLUR_WORKER = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "gesture-band-blur") }

        /** Worker thread: [sharp] halved three times to an eighth, then blurred. */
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
            blurOpaqueSnapshotPixels(pixels, width, height, 2)
            return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }
    }
}

// Ported from the round's draft (work/updown-subtle/index.html), whose lengths were the Pixel's
// pixels: here they are dp (draft px / 2.625). The capsule: a spine at uSpineX from uSpan.x to
// uSpan.y, radius uR. Colour out is premultiplied.
private const val GLASS_BAND_SKSL = """
uniform float uMode;
uniform float uSpineX;
uniform float uInward;
uniform float2 uSpan;
uniform float uR;
uniform float uDp;
uniform float uAlpha;
uniform float uMelt;
uniform float uSlide;
uniform float uTime;
uniform float uColour;
uniform float uBend;
uniform float uShine;
uniform shader uScreen;
uniform float2 uScreenOff;
uniform float2 uScreenMax;
uniform float uHasScreen;
uniform shader uBlur;
uniform float uBlurScale;
uniform float2 uBlurMax;
uniform float uHasBlur;

float ss(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}
float lum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = p - i;
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash(floor(i + float2(0.5, 0.5)));
    float b = hash(floor(i + float2(1.5, 0.5)));
    float c = hash(floor(i + float2(0.5, 1.5)));
    float d = hash(floor(i + float2(1.5, 1.5)));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}
float fbm(float2 p) {
    return vnoise(p) * 0.55 + vnoise(p * 2.1 + float2(5.0, 0.0)) * 0.3 + vnoise(p * 4.3 + float2(0.0, 7.0)) * 0.15;
}
float3 sharpAt(float2 p) {
    // The picture inside rides with the glass as it slides back out, so it never reads past the edge.
    p.x += uInward * uSlide;
    return uScreen.eval(clamp(p + uScreenOff, float2(0.0), uScreenMax)).rgb;
}
float3 softAt(float2 p) {
    if (uHasBlur <= 0.0) { return sharpAt(p); }
    float2 q = clamp((p + float2(uInward * uSlide, 0.0) + uScreenOff) / uBlurScale, float2(0.0), uBlurMax);
    return mix(sharpAt(p), uBlur.eval(q).rgb, uHasBlur);
}
float3 sat(float3 c, float k, float b) {
    float l = lum(c);
    return clamp((float3(l) + (c - float3(l)) * k) * b, 0.0, 1.0);
}

half4 main(float2 fc) {
    float cy = clamp(fc.y, uSpan.x, uSpan.y);
    float2 d = fc - float2(uSpineX, cy);
    float dd = length(d);
    float sd = dd - uR;
    // A soft contact shadow just outside, falling a little down.
    if (sd > 0.0) {
        float2 ds = fc - float2(uSpineX, clamp(fc.y - 2.5 * uDp, uSpan.x, uSpan.y));
        float s = max(length(ds) - uR, 0.0);
        float a = 0.30 * exp(-s / (4.0 * uDp)) * uAlpha;
        return half4(0.0, 0.0, 0.0, a);
    }
    float cov = 1.0 - ss(-0.9, 0.6, sd);
    float nd = min(dd / uR, 0.999);
    float2 ax = dd > 0.0 ? d / dd : float2(0.0);
    float slope = min(3.0, nd / sqrt(max(0.02, 1.0 - nd * nd)));
    float rim = ss(0.72, 1.0, nd);
    float2 toLight = normalize(float2(uInward * 0.6, -0.8));
    float facing = max(0.0, dot(ax, toLight));
    float3 c;
    if (uMode < 0.5) {
        // Drops: the blurred screen, pulled into the rim with its colours parted.
        float k = min(23.0 * uDp, 6.9 * uDp * slope * slope) * uBend;
        float3 cr = softAt(fc - ax * k * 1.3);
        float3 cg = softAt(fc - ax * k);
        float3 cb = softAt(fc - ax * k * 0.75);
        c = float3(cr.r, cg.g, cb.b);
        c = sat(c, mix(1.0, mix(1.45, 1.6, rim), uColour), mix(1.0, 1.22, uColour));
        c = min(c, float3((160.0 + 50.0 * rim) / 255.0));
        float cres = exp(-(nd - 0.78) * (nd - 0.78) / 0.01) * facing * 0.32 * uShine;
        c += (1.0 - c) * cres;
    } else {
        // Melt inside: the sharp screen running down in drips the longer it is held.
        float k = 3.8 * uDp * slope * uBend;
        float x = fc.x / uDp;
        float len = uMelt * (0.4 + 0.9 * fbm(float2(x / 5.3, 1.3))) * (1.0 - ss(0.85, 1.0, nd));
        float sy = fc.y - len * sqrt(fbm(float2(x / 3.4 + 3.0, fc.y / uDp / 23.0)));
        // Drips come from inside the glass only, never from the screen above it.
        sy = max(sy, uSpan.x - uR * 0.6);
        float2 sp = float2(fc.x - ax.x * k, sy - ax.y * k);
        c = sharpAt(sp);
        c = mix(c, softAt(float2(fc.x, sy)), ss(0.0, 23.0 * uDp, len) * 0.35);
    }
    float hl = exp(-(nd - 0.5) * (nd - 0.5) / 0.05) * facing * 0.2 * uShine;
    c += (1.0 - c) * hl;
    // The glass has a body: what is seen through it is lifted, and its edge catches light.
    c = min(sat(c, 1.3, 1.0) * 1.3 + 16.0 / 255.0, float3(1.0));
    float rl = ss(0.6, 1.0, nd) * (0.10 + 0.22 * facing) * uShine;
    c += (1.0 - c) * rl;
    // Until the picture of the screen arrives (a frame or two): smoked glass.
    float3 stand = mix(float3(0.30, 0.31, 0.40), float3(0.45, 0.46, 0.56), facing);
    c = mix(stand, c, uHasScreen);
    // A hairline so the outline reads on any screen.
    float edge = exp(-(sd + 1.2) * (sd + 1.2) / 1.2) * 0.35;
    c = c * (1.0 - edge * 0.5) + edge * 0.25;
    float a = cov * uAlpha;
    // Outside the very edge the shadow shows under the coverage ramp.
    float shadow = (1.0 - cov) * 0.30 * uAlpha;
    return half4(half3(c * a), half(a + shadow * (1.0 - a)));
}
"""
