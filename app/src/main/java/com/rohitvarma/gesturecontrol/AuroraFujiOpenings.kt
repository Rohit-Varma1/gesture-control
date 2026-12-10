package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Two openings from Rohit's round-16 picks (2026-11-15, drafts work/recents-round16/index.html), both moving
 * the real cards (their poses) under or over one program each. Lengths are the drafts' units: 1080 across.
 *
 * Aurora: the app you were in lifts off the screen as northern lights. Each point of it streams upward into
 * rays in its own colours, the sheet of light folds and drifts, and its bright lower hem rises from the
 * bottom edge to the top; the cards are already coming up underneath, seen through the light. One AGSL
 * program over everything Visual Recents draws ([RECENTS_AURORA_AGSL], Android 13+; below it the app picture
 * fades away over the rising cards).
 *
 * Fuji: the camera pulls back to Mount Fuji under the moon, mirrored in a still lake with a band of mist on
 * the waterline, which is the gap in the middle of the grid. The rows above it rise out of the mist like the
 * mountain, the rows below sink out of it like its reflection, rippling at first and then still; the app
 * shrinks into its own card. The mountain and sky are baked once ([FujiBake]); the lake, its ripples and the
 * mist are drawn live under the cards ([FUJI_AGSL]); a small program over the grid ripples the lower rows and
 * lays the mist over the cards as they leave it ([FUJI_OVER_AGSL]).
 */
internal object AuroraOpening : PoseOpening(), PreviewHolder {
    override val motion = RecentsMotion.AURORA
    override val openMillis = AuroraModel.OPEN_MS
    override val backFrom = 1000f
    override val tapsFrom = 450f

    private const val TAG = "GestureAurora"

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "aurora-opening").apply { isDaemon = true }
    }
    private val program = lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            null
        } else {
            runCatching { RuntimeShader(RECENTS_AURORA_AGSL) }
                .onFailure { Log.w(TAG, "The program did not compile: the cards rise over the fading app instead", it) }
                .getOrNull()
        }
    }

    private fun shader(): RuntimeShader? =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) null else program.value

    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        runCatching {
            worker.execute {
                shader()
                GlassSwellLevels.warm()
            }
        }
    }

    private val m = FloatArray(2)
    private val geo = FloatArray(3)
    private val inputs = SceneInputs()
    // The Settings preview draws with a program and inputs of its own.
    private val previewInputs = SceneInputs()
    private var previewProgram: RuntimeShader? = null
    private var previewTried = false

    private fun previewShader(): RuntimeShader? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        if (!previewTried) {
            previewTried = true
            previewProgram = runCatching { RuntimeShader(RECENTS_AURORA_AGSL) }.getOrNull()
        }
        return previewProgram
    }

    override val hasOwnPreview = true

    @androidx.compose.runtime.Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) = PosePreview(this, time, dials)

    override fun dropPreview() {
        previewInputs.release()
        val s = previewProgram
        if (s != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) previewInputs.unbind(s)
    }

    override fun pose(
        pose: CardPose, opening: Boolean, time: Float, exit: Float, returning: Boolean, pictureShown: Boolean,
        slot: Rect, index: Int, row: Int, column: Int, rows: Int, count: Int, bounds: Size, density: Float,
        thumb: Offset, dials: Map<OpeningDial, Float>,
    ) {
        if (!moment(opening, time, exit, returning, pictureShown, m)) {
            if (!opening) pose.alpha = 1f - away(exit)
            return
        }
        val columns = max(1, (count + max(rows, 1) - 1) / max(rows, 1))
        AuroraModel.rise(m[0], row, column, rows, columns, bounds.width / 1080f, geo)
        pose.translationY = geo[0]
        pose.scaleX = geo[1]
        pose.scaleY = geo[1]
        pose.alpha = geo[2]
        ease(pose, m[1])
        if (!opening && !(returning && pictureShown)) pose.alpha *= 1f - away(exit)
    }

    override val runsUnderLaunch: Boolean get() = shader() != null

    override fun renderEffect(f: SpectacleFrame): RenderEffect? {
        lastFrame = f
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val shader = (if (f.preview) previewShader() else shader()) ?: return null
        val inputs = if (f.preview) previewInputs else inputs
        if (f.appPicture == null) return null
        if (!moment(f.opening, f.time, f.exit, f.returning, true, m)) return null
        val t = m[0]
        val k = m[1]
        val veil = AuroraModel.veil(t)
        val glow = AuroraModel.glow(t) * k * f.dials.of(OpeningDial.AFTERGLOW).coerceIn(0f, 2f)
        if (veil <= 0.002f && glow <= 0.002f) return null
        inputs.bind(shader, f)
        shader.setFloatUniform("uT", t / 1000f)
        shader.setFloatUniform("uLift", AuroraModel.lift(t))
        shader.setFloatUniform("uVeil", veil)
        shader.setFloatUniform("uHem", AuroraModel.hem(t))
        shader.setFloatUniform("uFold", AuroraModel.fold(t) * f.dials.of(OpeningDial.FOLDS).coerceIn(0f, 2f))
        shader.setFloatUniform("uGlow", glow)
        shader.setFloatUniform("uRays", f.dials.of(OpeningDial.RAYS).coerceIn(0f, 2f))
        return RenderEffect.createRuntimeShaderEffect(shader, "grid")
    }

    /** No program (below Android 13): the app picture fades away as the cards rise under it. */
    override fun DrawScope.drawOver(f: SpectacleFrame) {
        if (shader() != null) return
        val picture = f.appPicture ?: return
        if (!moment(f.opening, f.time, f.exit, f.returning, true, m)) return
        val a = AuroraModel.veil(m[0])
        if (a <= 0.002f) return
        val r = f.appRect
        drawImage(
            picture,
            dstOffset = androidx.compose.ui.unit.IntOffset(r.left.toInt(), r.top.toInt()),
            dstSize = androidx.compose.ui.unit.IntSize(r.width.toInt(), r.height.toInt()),
            alpha = a,
        )
    }

    override fun prepare(f: SpectacleFrame) {
        super.prepare(f)
        val ready = shader() != null
        inputs.prepare(f.appPicture?.asAndroidBitmap())
        Log.d(TAG, "Aurora ready: program=$ready, picture=${f.appPicture != null}, cards=${f.slots.size}")
    }

    override fun release() {
        super.release()
        inputs.release()
        val s = if (program.isInitialized()) program.value else null
        if (s != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) inputs.unbind(s)
    }
}

/** Aurora's motion in closed form; times are ms of the opening at normal speed. */
internal object AuroraModel {
    const val OPEN_MS = 1150f

    private fun easeOut(x: Float) = 1f - (1f - x.coerceIn(0f, 1f)).pow(3)

    /** How far each point of the app has streamed upward (0..1). */
    fun lift(t: Float) = easeOut(t / 950f)

    fun fold(t: Float) = DivideModel.smooth(0f, 300f, t)

    /** How much of the screen the sheet of light still covers (1 at the start: the app itself). */
    fun veil(t: Float) = (1f - DivideModel.smooth(30f, 420f, t) * 0.72f) * (1f - DivideModel.smooth(400f, 800f, t))

    /** The light left on the night once the apps show through. */
    fun glow(t: Float) = DivideModel.smooth(120f, 420f, t) * (1f - DivideModel.smooth(620f, 1120f, t)) * 0.9f

    /** How far the sheet's lower hem has risen from the bottom edge (0..1). */
    fun hem(t: Float) = DivideModel.smooth(80f, 1050f, t)

    /** One card's rise into [out]: offset down (window px), scale, alpha. The bottom row comes first. */
    fun rise(t: Float, row: Int, column: Int, rows: Int, columns: Int, u: Float, out: FloatArray) {
        val delay = 20f + (rows - 1 - row).coerceAtLeast(0) * 30f + (columns - 1 - column).coerceAtLeast(0) * 10f
        var q = DivideModel.spring((t - delay) / 1000f, 16f, 0.76f)
        q += (1f - q) * DivideModel.smooth(950f, 1100f, t)
        out[0] = (1f - q) * 54f * u
        out[1] = 0.9f + 0.1f * q
        out[2] = DivideModel.smooth(delay, delay + 160f, t)
    }
}

/**
 * Aurora's one program, over everything Visual Recents draws (input `grid`). Window pixels, y down. Each
 * pixel gathers the app along a line running down from itself (so every point of the app streams upward),
 * softer the further it has come, in the app's own hue at a glow that never reaches white.
 */
internal const val RECENTS_AURORA_AGSL = SCENE_INPUTS_AGSL + """
uniform float uT;
uniform float uLift;
uniform float uVeil;
uniform float uHem;
uniform float uFold;
uniform float uGlow;
uniform float uRays;

float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
float lum(float3 c) { return dot(c, float3(0.299, 0.587, 0.114)); }
float foldX(float2 d, float t) {
    return sin(d.y * 0.0021 + 1.7 * sin(d.x * 0.0038 + t * 1.1) + t * 1.7) * 120.0 + sin(d.y * 0.0049 - t * 2.3 + d.x * 0.0021) * 46.0;
}
float ign(float2 f) { return fract(52.9829189 * fract(dot(f, float2(0.06711056, 0.00583715)))); }

float3 appRay(float2 q, float lod) {
    q = clamp(q, uAppBox.xy + float2(0.5), uAppBox.zw - float2(0.5));
    if (uHasGround > 0.5 && q.y < uBandEnd + 2.0) return float4(ground.eval(q)).rgb;
    if (lod < 0.75 || uHasBlur < 0.5) return float4(app0.eval(q)).rgb;
    return appLevel(floor(lod + 0.5), q).rgb;
}

half4 main(float2 p) {
    float u = uU;
    float4 g = float4(grid.eval(p));
    float3 col = g.rgb;
    float2 d = p / u;
    float t = uT;
    float fx = foldX(d, t) * uFold;
    float L = uLift * 1900.0 * uRays * u;
    float jit = ign(p);
    float soft = smoothstep(0.0, 0.3, uLift);
    float3 acc = float3(0.0);
    float ws = 0.0;
    for (int k = 0; k < 16; k++) {
        float s = (float(k) + jit) / 16.0;
        float2 q = float2(p.x + fx * (1.0 - 0.5 * s) * u, p.y + s * L);
        float w = (1.0 - s) * sqrt(1.0 - s) * ss(uSizePx.y + 60.0 * u, uSizePx.y - 200.0 * u, q.y);
        acc += w * appRay(q, soft * (2.2 + 4.2 * s));
        ws += w;
    }
    float3 ray = acc / max(ws, 0.001);
    float fade = clamp(ws / 6.1, 0.0, 1.0);
    float l = lum(ray);
    float3 sat = clamp(float3(l) + (ray - float3(l)) * (1.0 + 1.1 * soft), 0.0, 1.0);
    float3 glow = sat / max(lum(sat), 0.03) * min(pow(max(l, 0.0001), 0.62) * 1.05, 0.70);
    float3 veil = mix(ray, glow, soft);
    float stri = 0.60 + 0.40 * vnoise(float2((d.x + fx) * 0.040, t * 0.9 + d.y * 0.0005));
    float broad = 0.72 + 0.28 * sin((d.x + fx * 1.4) * 0.0062 + t * 0.7);
    veil *= mix(1.0, stri * broad * 1.3, soft);
    float H = uSizePx.y / u;
    float hemY = H + 200.0 - uHem * (H + 900.0) + sin(d.x * 0.0045 + t * 2.1) * 70.0 * uFold + fx * 0.35;
    float above = ss(hemY + 10.0, hemY - 260.0, d.y);
    float fringe = exp(-abs(d.y - (hemY - 80.0)) / 100.0) * min(uFold, 1.0);
    float a = clamp(uVeil * mix(1.0, above, smoothstep(0.0, 0.10, uHem)) * mix(1.0, fade, soft), 0.0, 1.0);
    float3 outc = mix(col, veil, a);
    outc += veil * uGlow * above * fade * (1.0 - a) * (0.55 + 0.45 * (1.0 - lum(col)));
    outc += glow * fringe * 0.50 * max(uVeil, uGlow) * (1.0 - a * 0.5);
    outc = iconsOver(clamp(outc, 0.0, 1.0), p);
    return half4(half3(outc), half(g.a * (1.0 - a) + a));
}
"""

internal object FujiOpening : PoseOpening(), PreviewHolder {
    override val hasOwnPreview = true

    @androidx.compose.runtime.Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) = PosePreview(this, time, dials)

    override fun dropPreview() {}

    // The Settings preview's mist and ripples run in a program of their own.
    private var overPreview: RuntimeShader? = null

    override val motion = RecentsMotion.FUJI
    override val openMillis = FujiModel.OPEN_MS
    override val backFrom = 1100f
    override val tapsFrom = 520f

    private const val TAG = "GestureFuji"

    private val m = FloatArray(2)
    private val geo = FloatArray(5)
    private val usual = ArrayList<Rect>()

    private var scene: RuntimeShader? = null
    private var over: RuntimeShader? = null
    private var tried = false

    private fun programs(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (!tried) {
            tried = true
            scene = runCatching { RuntimeShader(FUJI_AGSL) }
                .onFailure { Log.w(TAG, "The lake's program did not compile; the cards move without it", it) }
                .getOrNull()
            over = runCatching { RuntimeShader(FUJI_OVER_AGSL) }
                .onFailure { Log.w(TAG, "The mist's program did not compile; no mist over the cards", it) }
                .getOrNull()
        }
        return scene != null
    }

    override fun prewarm(size: Size, thumb: Offset) {
        programs()
        FujiBake.request()
    }

    override fun pose(
        pose: CardPose, opening: Boolean, time: Float, exit: Float, returning: Boolean, pictureShown: Boolean,
        slot: Rect, index: Int, row: Int, column: Int, rows: Int, count: Int, bounds: Size, density: Float,
        thumb: Offset, dials: Map<OpeningDial, Float>,
    ) {
        if (!moment(opening, time, exit, returning, pictureShown, m)) {
            if (!opening) pose.alpha = 1f - away(exit)
            return
        }
        val t = m[0]
        val columns = max(1, (count + max(rows, 1) - 1) / max(rows, 1))
        // Where the app's picture sits: the window (a Settings preview has a window of its own).
        val appRect = if (abs(appRect.width - bounds.width) < 1f) appRect else Rect(Offset.Zero, bounds)
        val first = index == 0 && pictureShown && appRect.width > 0f
        if (first) {
            // The app's own card: under its picture, shrinking from the app into its place.
            val s = FujiModel.shrink(t)
            val l = appRect.left + (slot.left - appRect.left) * s
            val tp = appRect.top + (slot.top - appRect.top) * s
            val r = appRect.right + (slot.right - appRect.right) * s
            val b = appRect.bottom + (slot.bottom - appRect.bottom) * s
            pose.translationX = (l + r) / 2f - slot.center.x
            pose.translationY = (tp + b) / 2f - slot.center.y
            pose.scaleX = (r - l) / slot.width.coerceAtLeast(1f)
            pose.scaleY = (b - tp) / slot.height.coerceAtLeast(1f)
            pose.alpha = FujiModel.appMix(t)
        } else {
            FujiModel.card(t, slot, row, column, rows, columns, bounds.width, geo)
            pose.translationX = geo[0]
            pose.translationY = geo[1]
            pose.scaleX = geo[2]
            pose.scaleY = geo[2]
            pose.alpha = geo[3]
        }
        ease(pose, m[1])
        if (!opening && !(returning && pictureShown)) pose.alpha *= 1f - away(exit)
    }

    private val scenePaint = Paint()
    private var bakeFor: Bitmap? = null
    private var bakeShader: Shader? = null
    private var blank: Shader? = null

    private fun blankShader(): Shader = blank ?: BitmapShader(
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
        Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP,
    ).also { blank = it }

    /** The waterline for [f] in window px: the gap in the middle of the grid. */
    private fun waterline(f: SpectacleFrame): Float {
        val slots = sceneSlots(f, usual)
        val columns = max(1, f.columns)
        return FujiModel.waterline(slots, columns, f.size.width / 1080f)
    }

    /** The mountain, the lake and the mist, under the cards. */
    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        lastFrame = f
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !programs()) return
        if (!moment(f.opening, f.time, f.exit, f.returning, f.appPicture != null, m)) return
        val t = m[0]
        val alpha = FujiModel.sceneAlpha(t) * m[1]
        if (alpha <= 0.002f) return
        val p = scene ?: return
        val u = f.size.width / 1080f
        val baked = FujiBake.get()
        if (baked !== bakeFor) {
            bakeShader = baked?.let {
                BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            }
            bakeFor = baked
        }
        p.setInputShader("bake", bakeShader ?: blankShader())
        p.setFloatUniform("uBaked", if (baked != null) FujiBake.fade() else 0f)
        p.setFloatUniform("uU", u)
        p.setFloatUniform("uOrigin", f.size.width / 2f, waterline(f))
        p.setFloatUniform("uZoom", FujiModel.zoom(t))
        p.setFloatUniform("uPanY", FujiModel.pan(t))
        p.setFloatUniform("uT", t / 1000f)
        p.setFloatUniform("uAlpha", alpha)
        p.setFloatUniform("uMist", f.dials.of(OpeningDial.HAZE).coerceIn(0f, 2f))
        p.setFloatUniform("uRip", f.dials.of(OpeningDial.RIPPLES).coerceIn(0f, 2f))
        drawIntoCanvas { c ->
            scenePaint.shader = p
            c.nativeCanvas.drawRect(0f, 0f, f.size.width, f.size.height, scenePaint)
        }
    }

    /** Over the grid: the lower rows ripple as a reflection, and the mist lies over the cards leaving it. */
    override fun renderEffect(f: SpectacleFrame): RenderEffect? {
        lastFrame = f
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !programs()) return null
        val p = (if (f.preview) overPreview ?: runCatching { RuntimeShader(FUJI_OVER_AGSL) }.getOrNull()?.also { overPreview = it } else over) ?: return null
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        if (!moment(f.opening, f.time, f.exit, f.returning, f.appPicture != null, m)) return null
        val t = m[0]
        val rip = FujiModel.ripple(t) * m[1] * f.dials.of(OpeningDial.RIPPLES).coerceIn(0f, 2f)
        val mist = FujiModel.mistOver(t) * m[1] * f.dials.of(OpeningDial.HAZE).coerceIn(0f, 2f)
        if (rip <= 0.002f && mist <= 0.002f) return null
        p.setFloatUniform("uU", f.size.width / 1080f)
        p.setFloatUniform("uSizePx", f.size.width, f.size.height)
        p.setFloatUniform("uYw", waterline(f))
        p.setFloatUniform("uT", t / 1000f)
        p.setFloatUniform("uRip", rip)
        p.setFloatUniform("uMist", mist)
        return RenderEffect.createRuntimeShaderEffect(p, "grid")
    }

    private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val pictureClip = android.graphics.Path()
    private val pictureDst = RectF()

    /** The app you were in, shrinking into its card, over everything. */
    override fun DrawScope.drawOver(f: SpectacleFrame) {
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled } ?: return
        val slots = sceneSlots(f, usual)
        if (slots.isEmpty() || slots[0].width <= 0f || f.appRect.width <= 0f) return
        if (!moment(f.opening, f.time, f.exit, f.returning, true, m)) return
        val a = 1f - FujiModel.appMix(m[0])
        if (a <= 0.002f) return
        val slot = slots[0]
        val s = FujiModel.shrink(m[0]) * m[1]
        val l = f.appRect.left + (slot.left - f.appRect.left) * s
        val tp = f.appRect.top + (slot.top - f.appRect.top) * s
        val r = f.appRect.right + (slot.right - f.appRect.right) * s
        val b = f.appRect.bottom + (slot.bottom - f.appRect.bottom) * s
        val corner = f.screenCornerPx + (42f * f.size.width / 1080f - f.screenCornerPx) * s
        drawIntoCanvas { c ->
            val canvas = c.nativeCanvas
            canvas.save()
            pictureClip.rewind()
            pictureClip.addRoundRect(l, tp, r, b, corner, corner, android.graphics.Path.Direction.CW)
            canvas.clipPath(pictureClip)
            pictureDst.set(l, tp, r, b)
            picturePaint.alpha = (255f * a).toInt().coerceIn(0, 255)
            canvas.drawBitmap(picture, null, pictureDst, picturePaint)
            val band = f.statusBarPx * (b - tp) / picture.height
            if (band > 0f) {
                canvas.translate(l, tp)
                drawStripGround(canvas, f, 0f, r - l, b - tp, band, corner, a)
            }
            canvas.restore()
        }
    }

    override fun prepare(f: SpectacleFrame) {
        super.prepare(f)
        val ready = programs()
        FujiBake.request()
        Log.d(TAG, "Fuji ready: programs=$ready, baked=${FujiBake.get() != null}, picture=${f.appPicture != null}, cards=${f.slots.size}")
    }

    override fun release() {
        super.release()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) scene?.setInputShader("bake", blankShader())
        bakeFor = null
        bakeShader = null
    }
}

/** Fuji's motion in closed form; times are ms of the opening at normal speed, lengths the draft's px. */
internal object FujiModel {
    const val OPEN_MS = 1250f

    private fun easeOut(x: Float) = 1f - (1f - x.coerceIn(0f, 1f)).pow(3)

    /** The app shrinking into its card: 0 the app, 1 the card's place. */
    fun shrink(t: Float) = easeOut(t / 520f)

    fun appMix(t: Float) = DivideModel.smooth(260f, 460f, t)

    /** The camera pulling back: the scene's zoom about the waterline, and how far it still looks up. */
    fun zoom(t: Float) = 1.45f + (1f - 1.45f) * easeOut(t / 850f)

    fun pan(t: Float) = -120f * (1f - easeOut(t / 850f))

    /** How much of the place still shows before Visual Recents' own backdrop takes over. */
    fun sceneAlpha(t: Float) = 1f - DivideModel.smooth(780f, 1180f, t)

    /** How much the lower rows ripple (0..1): nothing at the very start, strongest as they leave the mist. */
    fun ripple(t: Float) = DivideModel.smooth(30f, 140f, t) * (1f - DivideModel.smooth(260f, 760f, t))

    /** How thick the mist lies over the cards along the waterline (0..1). */
    fun mistOver(t: Float) = DivideModel.smooth(0f, 110f, t) * (1f - DivideModel.smooth(160f, 640f, t))

    /** How many rows lie above the waterline. */
    fun split(rows: Int) = (max(rows, 1) + 1) / 2

    /** The waterline (window px) for a grid's [slots]: between its middle rows. */
    fun waterline(slots: List<Rect>, columns: Int, u: Float): Float {
        if (slots.isEmpty()) return 1423f * u
        val rows = (slots.size + columns - 1) / columns
        val above = slots[((split(rows) - 1) * columns).coerceIn(0, slots.size - 1)]
        val below = slots.getOrNull(split(rows) * columns)
        return if (below != null && below.top > above.bottom) (above.bottom + below.top) / 2f else above.bottom + 19f * u
    }

    /**
     * One card's way out of the mist into [out]: offset x, y (window px), scale, alpha. Rows next to the
     * waterline come first; a card starts small on the waterline, a little toward the middle.
     */
    fun card(t: Float, slot: Rect, row: Int, column: Int, rows: Int, columns: Int, width: Float, out: FloatArray) {
        val u = width / 1080f
        val split = split(rows)
        val up = row < split
        val near = row == split - 1 || row == split
        val gap = slot.height * 0.118f
        val water = if (up) {
            slot.bottom + gap / 2f + (split - 1 - row) * (slot.height + gap)
        } else {
            slot.top - gap / 2f - (row - split) * (slot.height + gap)
        }
        val delay = (if (near) 50f else 150f) + abs(column - (columns - 1) / 2f) * 30f
        var q = DivideModel.spring((t - delay) / 1000f, 13.5f, 0.70f)
        q += (1f - q) * DivideModel.smooth(1050f, 1200f, t)
        val y0 = water + (if (up) -70f else 70f) * u
        val x0 = slot.center.x + (width / 2f - slot.center.x) * 0.18f
        out[0] = (x0 - slot.center.x) * (1f - q)
        out[1] = (y0 - slot.center.y) * (1f - q)
        out[2] = 0.42f + 0.58f * q
        out[3] = DivideModel.smooth(delay, delay + 160f, t)
    }
}

/** Fuji's still parts (sky, moon, mountain, shore), baked once by one GPU render on a worker and kept. */
internal object FujiBake {
    private const val TAG = "GestureFuji"
    const val W = 1080
    const val H = 1423
    private const val FADE_MILLIS = 120L

    @Volatile private var made: Bitmap? = null
    private var madeAt = 0L
    private var asked = false
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "fuji-bake").apply { isDaemon = true }
    }
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun get(): Bitmap? = made

    fun fade(): Float = ((SystemClock.uptimeMillis() - madeAt).toFloat() / FADE_MILLIS).coerceIn(0f, 1f)

    /** Any thread: bakes on the worker, once. */
    fun request() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        synchronized(this) {
            if (asked) return
            asked = true
        }
        runCatching {
            worker.execute {
                val started = SystemClock.uptimeMillis()
                val bitmap = runCatching { render() }
                    .onFailure { Log.w(TAG, "Could not bake the mountain: only the night sky is drawn", it) }
                    .getOrNull()
                main.post {
                    if (bitmap == null) {
                        synchronized(this) { asked = false }
                        return@post
                    }
                    madeAt = SystemClock.uptimeMillis()
                    made = bitmap
                    Log.d(TAG, "The mountain baked in ${SystemClock.uptimeMillis() - started}ms (${bitmap.width}x${bitmap.height})")
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun render(): Bitmap? {
        val program = RuntimeShader(FUJI_BAKE_AGSL)
        val picture = Picture()
        val canvas = picture.beginRecording(W, H)
        val paint = Paint()
        paint.shader = program
        canvas.drawRect(0f, 0f, W.toFloat(), H.toFloat(), paint)
        picture.endRecording()
        return Bitmap.createBitmap(picture, W, H, Bitmap.Config.HARDWARE)
    }
}

private const val FUJI_COMMON_AGSL = SCENE_NOISE_AGSL + """
const float YW = 1423.0;
const float3 MIST = float3(0.42, 0.46, 0.66);
const float2 MOON = float2(880.0, 300.0);
float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
float sq(float x) { return x * x; }
"""

/** Everything above the waterline, in the draft's px (1080 x 1423): the picture's pixel is the draft's. */
internal const val FUJI_BAKE_AGSL = FUJI_COMMON_AGSL + """
float surf(float x) {
    float d = abs(x - 540.0);
    return 390.0 + 1033.0 * (1.0 - exp(-max(d - 30.0, 0.0) / 1050.0)) + 12.0 * ss(30.0, 0.0, d);
}
float3 sky(float2 s) {
    float h = clamp(s.y / YW, 0.0, 1.0);
    float3 c = mix(float3(0.026, 0.032, 0.105), float3(0.120, 0.105, 0.300), pow(max(h, 0.0001), 1.3));
    c += float3(0.46, 0.13, 0.36) * exp(-sq((YW - s.y) / 420.0)) * 0.60 * exp(-sq((s.x - 540.0) / 1000.0));
    c += float3(0.05, 0.20, 0.24) * exp(-sq((s.y - 760.0) / 300.0)) * 0.5 * exp(-sq((s.x - 120.0) / 420.0));
    float2 m = s - MOON;
    float r = length(m);
    c += float3(0.46, 0.52, 0.78) * (0.36 * exp(-r / 130.0) + 0.22 * exp(-r / 460.0));
    c = mix(c, float3(0.76, 0.80, 0.92) * (0.86 + 0.16 * fbm5(m * 0.022 + 3.0)), ss(60.0, 56.0, r) * 0.9);
    float cl = fbm5(float2(s.x * 0.0015, s.y * 0.0080)) * ss(1200.0, 420.0, s.y) * ss(120.0, 420.0, s.y);
    c += float3(0.22, 0.20, 0.36) * ss(0.50, 0.86, cl) * (0.30 + 1.0 * exp(-r / 520.0));
    return c;
}
half4 main(float2 s) {
    float3 c = sky(s);
    float ys = surf(s.x);
    if (s.y > ys) {
        float dx = s.x - 540.0;
        float dy = s.y - 390.0;
        float rad = dx / (dy + 150.0) * 0.62;
        float rid = fbm5(float2(rad * 8.0 + 3.0, dy * 0.0014));
        float lit = ss(-0.60, 0.80, rad) * 0.78 + 0.22;
        float3 rock = mix(float3(0.040, 0.046, 0.125), float3(0.135, 0.150, 0.340), lit) * (0.70 + 0.60 * rid);
        float sn = ss(0.0, 0.22, (210.0 + 150.0 * fbm5(float2(rad * 22.0, 7.0)) - dy) / 230.0 + (rid - 0.5) * 0.5);
        float3 snow = mix(float3(0.26, 0.30, 0.54), float3(0.84, 0.88, 1.0), lit) * (0.78 + 0.34 * rid);
        float3 mt = mix(rock, snow, sn);
        mt = mix(mt, float3(0.200, 0.120, 0.330), ss(300.0, 1000.0, dy) * 0.80);
        c = mix(c, mt, ss(0.0, 3.0, s.y - ys));
        c += float3(0.30, 0.34, 0.55) * exp(-(s.y - ys) / 5.0) * 0.35 * lit;
    }
    float hl = YW - 52.0 - 100.0 * ss(400.0, -40.0, s.x) - 74.0 * ss(720.0, 1120.0, s.x) - 9.0 * vnoise(float2(s.x * 0.06, 1.0)) - 6.0 * vnoise(float2(s.x * 0.19, 4.0));
    c = mix(c, float3(0.020, 0.026, 0.064), ss(0.0, 3.0, s.y - hl));
    for (int k = 0; k < 10; k++) {
        float f = float(k);
        float2 lp = float2(70.0 + f * 104.0 + 40.0 * hash12(float2(f, 3.0)), YW - 9.0 - 14.0 * hash12(float2(f, 8.0)));
        float on = step(0.25, hash12(float2(f, 5.0)));
        float d = length(s - lp);
        c += mix(float3(1.0, 0.82, 0.66), float3(0.72, 0.86, 1.0), hash12(float2(f, 9.0))) * on * (1.0 * exp(-d / 6.0) + 0.26 * exp(-d / 34.0));
    }
    return half4(half3(clamp(c, 0.0, 1.0)), 1.0);
}
"""

/** The place as the camera sees it, drawn under the cards; premultiplied, faded by uAlpha. */
internal const val FUJI_AGSL = FUJI_COMMON_AGSL + """
uniform shader bake;
uniform float uBaked;
uniform float uU;
uniform float2 uOrigin;
uniform float uZoom;
uniform float uPanY;
uniform float uT;
uniform float uAlpha;
uniform float uMist;
uniform float uRip;

float3 aboveAt(float2 s) {
    float2 q = clamp(s, float2(0.5), float2(1079.5, 1422.5));
    float3 plain = mix(float3(0.026, 0.032, 0.105), float3(0.120, 0.105, 0.300), pow(max(q.y / YW, 0.0001), 1.3));
    if (uBaked <= 0.0) return plain;
    return mix(plain, float4(bake.eval(q)).rgb, uBaked);
}
half4 main(float2 fc) {
    float2 s = (fc - uOrigin) / (uU * uZoom) + float2(540.0, YW + uPanY);
    float t = uT;
    float3 c;
    if (s.y < YW) {
        c = aboveAt(s);
    } else {
        float dp = s.y - YW;
        float rp = (sin(dp * 0.085 - t * 1.6 + s.x * 0.004) * (2.0 + dp * 0.018) + sin(dp * 0.031 + t * 0.9) * dp * 0.012) * uRip;
        c = aboveAt(float2(s.x + rp, YW - dp * 0.94)) * 0.62 + float3(0.008, 0.012, 0.035);
        float gl = exp(-sq((s.x + rp * 2.0 - MOON.x) / (40.0 + dp * 0.10))) * ss(0.0, 60.0, dp) * exp(-dp / 900.0);
        c += float3(0.46, 0.52, 0.74) * gl * (0.30 + 0.70 * vnoise(float2(s.x * 0.02, dp * 0.11 - t * 2.0))) * 0.75;
        c *= 1.0 - 0.35 * ss(300.0, 1000.0, dp);
    }
    float mb = exp(-abs(s.y - YW) / 70.0) * (0.55 + 0.45 * fbm3(float2(s.x * 0.0035 + t * 0.05, 2.0)));
    c = mix(c, MIST, clamp(mb * 0.62 * uMist, 0.0, 1.0));
    c = clamp(c, 0.0, 1.0);
    return half4(half3(c * uAlpha), half(uAlpha));
}
"""

/** Over the grid: the rows below the waterline ripple as a reflection; mist lies along the waterline. */
internal const val FUJI_OVER_AGSL = """
uniform shader grid;
uniform float uU;
uniform float2 uSizePx;
uniform float uYw;
uniform float uT;
uniform float uRip;
uniform float uMist;

half4 main(float2 p) {
    float dp = (p.y - uYw) / uU;
    float2 q = p;
    if (dp > 0.0 && uRip > 0.0) {
        float e = clamp(dp / 40.0, 0.0, 1.0);
        q.x += uRip * e * uU * (4.2 * sin(dp * 0.081 + uT * 7.0) + 2.2 * sin(dp * 0.033 - uT * 4.0 + p.x / uU * 0.006));
        q = clamp(q, float2(0.5), uSizePx - float2(0.5));
    }
    float4 g = float4(grid.eval(q));
    if (dp > 0.0) g.rgb *= 1.0 - 0.16 * min(uRip, 1.0);
    float band = exp(-abs(dp) / 150.0) * (0.70 + 0.30 * sin(p.x / uU * 0.011 + uT * 0.6) * sin(p.x / uU * 0.0043 - uT * 0.3));
    float a = clamp(band * 0.80 * uMist, 0.0, 0.92);
    g.rgb = mix(g.rgb, float3(0.42, 0.46, 0.66) * g.a, a);
    return half4(g);
}
"""
