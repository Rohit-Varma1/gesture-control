package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Time stack's three small programs (the draft's pane program split in two, and its backdrop pass). */
internal object TimeStackShaders {
    private const val SD_RR = """
float sdRR(float2 p, float2 b, float r) {
  float2 q = abs(p) - b + r;
  return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}
"""

    /** A pane's soft contact shadow: a rounded rect of half size uHalf inside a quad of size uSize. */
    const val SHADOW = SD_RR + """
uniform float2 uSize;
uniform float2 uHalf;
uniform float uRad;
uniform float uSoft;
uniform float uAlpha;
half4 main(float2 loc) {
  float2 lp = loc - uSize * 0.5;
  float d = sdRR(lp, uHalf, uRad);
  float a = 1.0 - smoothstep(-0.55 * uSoft, uSoft, d);
  a *= a;
  return half4(0.0, 0.0, 0.0, half(a * uAlpha));
}
"""

    /**
     * A pane's glass, added over what it shows: a lit rim brightest on the top left (a hair on the
     * far side, never thinner than a pixel on screen), a faint inner glow, and a broad soft sheen.
     * Drawn with PLUS, so it returns light only (alpha 0).
     */
    const val GLASS = SD_RR + """
uniform float2 uSize;
uniform float uRad;
uniform float uAA;
uniform float uU;
uniform float uRim;
uniform float uSheen;
uniform float uAlpha;
half4 main(float2 loc) {
  float2 hb = uSize * 0.5;
  float2 lp = loc - hb;
  float d = sdRR(lp, hb, uRad);
  float aa = max(uAA, 0.35);
  float m = 1.0 - smoothstep(-aa, aa, d);
  if (m <= 0.0) return half4(0.0);
  float2 q = abs(lp) - (hb - uRad);
  float2 n = (q.x > 0.0 && q.y > 0.0) ? normalize(q) : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
  n *= sign(lp + 1e-4);
  float lit = 0.18 + 0.82 * pow(clamp(dot(n, normalize(float2(-0.45, -0.9))), 0.0, 1.0), 1.4);
  float rw = max(3.0 * uU, 1.15 * aa);
  float rim = (1.0 - smoothstep(0.0, rw, -d)) * m;
  float inner = exp(d / (26.0 * uU)) * m;
  float3 c = uRim * (rim * lit * 0.62 + inner * lit * 0.10) * float3(0.93, 0.96, 1.0);
  float sb = dot(lp / uSize.x, normalize(float2(1.0, 0.75)));
  float sh = smoothstep(-0.75, -0.35, sb) * (1.0 - smoothstep(-0.35, 0.05, sb));
  c += uSheen * 0.075 * sh * float3(0.9, 0.95, 1.0) * m;
  return half4(half3(c * uAlpha), 0.0);
}
"""

    /**
     * The wallpaper while the stack is out: zoomed about the vanishing point, dimmed and
     * vignetted. Over the status strip it fades to nothing, so the status bar's icons and their
     * ground stay exactly as Visual Recents draws them.
     */
    const val BACK = """
uniform shader back;
uniform float uHasBack;
uniform float2 uBackSize;
uniform float4 uBackRect;
uniform float uGain;
uniform float2 uVP;
uniform float uWidth;
uniform float uZoom;
uniform float uDim;
uniform float uVig;
uniform float uStrip;
half4 main(float2 loc) {
  float keep = uStrip > 0.0 ? smoothstep(uStrip * 0.7, uStrip * 1.5, loc.y) : 1.0;
  if (keep <= 0.0) return half4(0.0);
  float v = smoothstep(0.35, 1.45, length((loc - uVP) / uWidth));
  float k = (1.0 - uDim) * (1.0 - uVig * v);
  if (uHasBack > 0.5) {
    float2 src = uVP + (loc - uVP) / uZoom;
    float2 uv = (src - uBackRect.xy) * uBackRect.zw * uBackSize;
    float3 b = float3(back.eval(uv).rgb) * uGain * k;
    return half4(half3(b * keep), half(keep));
  }
  return half4(0.0, 0.0, 0.0, half((1.0 - k) * keep));
}
"""
}

/** Time stack's programs, compiled once and shared by the overlay and the Settings preview. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object TimeStackPrograms {
    val shadow: RuntimeShader by lazy { RuntimeShader(TimeStackShaders.SHADOW) }
    val glass: RuntimeShader by lazy { RuntimeShader(TimeStackShaders.GLASS) }
    val back: RuntimeShader by lazy { RuntimeShader(TimeStackShaders.BACK) }

    /** Compiles every program now; false when one does not compile (Time stack then turns itself off). */
    fun warm(): Boolean =
        runCatching { shadow; glass; back }
            .onFailure { Log.w("GestureTimeStack", "A Time stack program did not compile", it) }
            .isSuccess

    val blank: BitmapShader by lazy {
        val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF20242E.toInt())
        BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    private val WORKER = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "gesture-time-stack").apply { isDaemon = true }
    }

    fun runOnWorker(block: () -> Unit) = WORKER.execute(block)
}

/**
 * Draws one Time stack moment ([TimeStackScene]). Each pane is one flat quad under its exact
 * homography (Matrix.setPolyToPoly of its four projected corners), drawn back to front, each over
 * its own soft contact shadow: the app's picture (rounded, cropped to the pane's shape) or the
 * card's own recorded look ([SpectacleFrame.cardLayers]), softened with depth by a blur, dimmed and
 * hazed toward dusk, with a lit glass rim and sheen added over it. The wallpaper's zoom, dim and
 * vignette are one pass under the cards. One instance per drawing place (the overlay, each preview).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class TimeStackRenderer(private val cardCornerDp: Float) {
    val scene = TimeStackScene()

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.PLUS }
    private val hazePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val appPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val backPaint = Paint()
    private val matrix = Matrix()
    private val appMatrix = Matrix()
    private val cropRect = RectF()
    private val paneRect = RectF()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private val bodies = Array(TimeStackScene.MAX) { RenderNode("Time stack card $it") }
    // A blurred card is resolved in a layer of its own size first, then mapped with the
    // perspective (an effect drawn straight under a steep perspective can be dropped; Mosaic).
    private val layered = Array(TimeStackScene.MAX) { RenderNode("Time stack card layer $it").apply { setUseCompositingLayer(true, null) } }
    private val bodyFor = arrayOfNulls<GraphicsLayer>(TimeStackScene.MAX)
    private val bodyW = IntArray(TimeStackScene.MAX)
    private val bodyH = IntArray(TimeStackScene.MAX)
    // When each pane's nodes were last drawn (uptime ms). A RenderNode that drops out of the drawn
    // tree loses its display list on the render thread (HWUI deletes it once no parent draws it),
    // so a node not drawn in the last few frames (the settled grid before a closing, say) is
    // recorded again before it is drawn: kept as it was, the stack's panes came out empty when
    // closing back into the app (seen on the Pixel, 2026-10-27).
    private val bodyDrawnAt = LongArray(TimeStackScene.MAX)
    private val nodeScope = CanvasDrawScope()
    private var nodeDensity = Density(1f)

    private var appBitmap: Bitmap? = null
    private var appShader: BitmapShader? = null
    private var backBitmap: Bitmap? = null
    private var backShader: Shader = TimeStackPrograms.blank

    fun release() {
        appBitmap = null
        appShader = null
        backBitmap = null
        backShader = TimeStackPrograms.blank
        bodies.forEach { it.discardDisplayList() }
        layered.forEach { it.discardDisplayList() }
        bodyFor.fill(null)
        bodyDrawnAt.fill(0L)
    }

    /** Lays the scene out for this frame (the caller then updates it for the moment). */
    fun layout(f: SpectacleFrame) {
        scene.layout(
            frameWidth = f.size.width,
            frameHeight = f.size.height,
            slots = f.slots,
            appRect = if (f.appPicture != null) f.appRect.takeIf { it.width > 0f } ?: androidx.compose.ui.geometry.Rect(0f, 0f, f.size.width, f.size.height) else null,
            cardCornerPx = cardCornerDp * f.density,
            dials = f.dials,
        )
    }

    // ---- the wallpaper, under the cards ----

    /** [amountFade] scales the zoom, dim and vignette (a closing that goes away lets them go). */
    fun under(scope: DrawScope, f: SpectacleFrame, amountFade: Float) {
        val canvas = scope.drawContext.canvas.nativeCanvas
        if (!canvas.isHardwareAccelerated) return
        val s = scene
        val dim = s.backDim * amountFade
        val vig = s.backVig * amountFade
        val zoom = 1f + (s.backZoom - 1f) * amountFade
        if (dim <= 0.002f && vig <= 0.002f && zoom <= 1.0005f) return
        val p = TimeStackPrograms.back
        val bitmap = f.backdrop?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (bitmap !== backBitmap) {
            backBitmap = bitmap
            backShader = if (bitmap == null) {
                TimeStackPrograms.blank
            } else {
                BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            }
        }
        p.setInputShader("back", backShader)
        val r = f.backdropRect
        val rw = if (r.width > 0f) r.width else s.width
        val rh = if (r.height > 0f) r.height else s.height
        set(p, "uHasBack", if (bitmap != null) 1f else 0f)
        set(p, "uBackSize", bitmap?.width?.toFloat() ?: 1f, bitmap?.height?.toFloat() ?: 1f)
        set(p, "uBackRect", if (r.width > 0f) r.left else 0f, if (r.height > 0f) r.top else 0f, 1f / rw, 1f / rh)
        set(p, "uGain", (1f - f.backdropShade).coerceIn(0f, 1f))
        set(p, "uVP", s.vpX, s.vpY)
        set(p, "uWidth", s.width)
        set(p, "uZoom", zoom)
        set(p, "uDim", dim)
        set(p, "uVig", vig)
        // The status strip keeps Visual Recents' own drawing (its keyed icons over the backdrop).
        val strip = when {
            f.preview -> 0f
            f.statusBarPx > 0f -> f.statusBarPx * (if (f.appRect.height > 0f && f.appPicture != null) f.appRect.height / max(1f, f.appPicture!!.height.toFloat()) else 1f)
            else -> STATUS_FALLBACK_DP * f.density
        }
        set(p, "uStrip", strip)
        backPaint.shader = p
        canvas.drawRect(0f, 0f, s.width, s.height, backPaint)
    }

    // ---- the panes, over everything ----

    fun over(scope: DrawScope, f: SpectacleFrame) {
        val canvas = scope.drawContext.canvas.nativeCanvas
        if (!canvas.isHardwareAccelerated) return
        val s = scene
        if (s.items == 0) return
        bindApp(f)
        for (i in 0 until s.items) {
            val k = s.order[i]
            if (s.alpha[k] <= 0.002f) continue
            drawShadow(canvas, k)
            drawPane(canvas, f, k)
        }
    }

    /**
     * Pane [k]'s corners, grown by [grow] world px each side, shifted down by [dy] and back by
     * [dz], projected into [dst] (TL, TR, BR, BL); [src] gets the local rect. False when a corner
     * is behind the camera or the quad has no area.
     */
    private fun corners(k: Int, grow: Float, dy: Float, dz: Float): Boolean {
        val s = scene
        val hw = s.w[k] / 2f + grow
        val hh = s.h[k] / 2f + grow
        val cx = cos(s.rx[k])
        val sx = sin(s.rx[k])
        val cy = cos(s.ry[k])
        val sy = sin(s.ry[k])
        for (c in 0 until 4) {
            val lx = if (c == 0 || c == 3) -hw else hw
            val ly = if (c < 2) -hh else hh
            // Tip about x, then turn about y (the draft's order).
            val y1 = ly * cx
            val z1 = ly * sx
            val x2 = lx * cy + z1 * sy
            val z2 = -lx * sy + z1 * cy
            val wz = s.z[k] - dz + z2
            if (s.divisor(wz) < 0.05f) return false
            dst[c * 2] = s.projectX(s.x[k] + x2, wz)
            dst[c * 2 + 1] = s.projectY(s.y[k] + dy + y1, wz)
        }
        val w = hw * 2f
        val h = hh * 2f
        src[0] = 0f; src[1] = 0f; src[2] = w; src[3] = 0f; src[4] = w; src[5] = h; src[6] = 0f; src[7] = h
        return projectedArea() >= 0.5f && matrix.setPolyToPoly(src, 0, dst, 0, 4)
    }

    private fun projectedArea(): Float {
        var a = 0f
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            a += dst[i * 2] * dst[j * 2 + 1] - dst[j * 2] * dst[i * 2 + 1]
        }
        return abs(a) * 0.5f
    }

    private fun drawShadow(canvas: android.graphics.Canvas, k: Int) {
        val s = scene
        val a = s.shadowA[k] * s.alpha[k]
        if (a <= 0.002f) return
        val soft = max(s.shadowSoft[k], 0.5f)
        val g = soft * 1.2f
        if (!corners(k, g, s.shadowDy[k], 1f)) return
        val p = TimeStackPrograms.shadow
        val w = s.w[k] + 2f * g
        val h = s.h[k] + 2f * g
        set(p, "uSize", w, h)
        set(p, "uHalf", s.w[k] / 2f * SPREAD, s.h[k] / 2f * SPREAD)
        set(p, "uRad", min(s.shadowRad[k], min(s.w[k], s.h[k]) / 2f))
        set(p, "uSoft", soft)
        set(p, "uAlpha", a)
        shadowPaint.shader = p
        canvas.save()
        canvas.concat(matrix)
        canvas.drawRect(0f, 0f, w, h, shadowPaint)
        canvas.restore()
    }

    private fun drawPane(canvas: android.graphics.Canvas, f: SpectacleFrame, k: Int) {
        val s = scene
        if (!corners(k, 0f, 0f, 0f)) return
        val w = s.w[k]
        val h = s.h[k]
        val area = projectedArea()
        // Local px per screen px: the draft's fwidth.
        val perPixel = sqrt(w * h / max(area, 1e-3f))
        val rad = min(s.rad[k], min(w, h) / 2f)
        val alpha = s.alpha[k]
        canvas.save()
        canvas.concat(matrix)
        if (s.tex[k] == TimeStackScene.TEX_APP) {
            val shader = appShader
            val bitmap = appBitmap
            if (shader != null && bitmap != null) {
                cropRect.set(0f, s.cropTop[k] * bitmap.height, bitmap.width.toFloat(), s.cropBottom[k] * bitmap.height)
                paneRect.set(0f, 0f, w, h)
                appMatrix.setRectToRect(cropRect, paneRect, Matrix.ScaleToFit.FILL)
                shader.setLocalMatrix(appMatrix)
                appPaint.shader = shader
                appPaint.alpha = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(0f, 0f, w, h, rad, rad, appPaint)
                pinStatusStrip(canvas, f, bitmap, shader, k, w, h, rad)
            }
        } else {
            drawCard(canvas, f, k, w, h, area, alpha)
        }
        // Dimmed with depth and hazed toward dusk: c * mul * (1 - haze) + dusk * haze.
        val haze = s.haze[k]
        val cover = 1f - s.mul[k] * (1f - haze)
        if (cover > 0.002f) {
            val a = cover * alpha
            hazePaint.color = android.graphics.Color.argb(
                a,
                (HAZE_R * haze / cover).coerceIn(0f, 1f),
                (HAZE_G * haze / cover).coerceIn(0f, 1f),
                (HAZE_B * haze / cover).coerceIn(0f, 1f),
            )
            canvas.drawRoundRect(0f, 0f, w, h, rad, rad, hazePaint)
        }
        if (s.rim[k] + s.sheen[k] > 0.002f) {
            val p = TimeStackPrograms.glass
            set(p, "uSize", w, h)
            set(p, "uRad", rad)
            set(p, "uAA", perPixel)
            set(p, "uU", s.unit)
            set(p, "uRim", s.rim[k])
            set(p, "uSheen", s.sheen[k])
            set(p, "uAlpha", alpha)
            glassPaint.shader = p
            canvas.drawRect(0f, 0f, w, h, glassPaint)
        }
        canvas.restore()
    }

    /**
     * The app's own status strip, drawn into the top of its picture, does not travel with the pane:
     * over the strip's part of the pane its ground (the app's bar colour, from the strip's bottom
     * rows) is laid, and the icons are drawn where they are on the screen, seen only through that
     * part. So the clock and icons never show twice (the pane's copy a little below the real ones,
     * seen on the Pixel as the pane grew back into the app), and at full size the pane is the
     * picture exactly. The canvas is in the pane's local px (its homography is [matrix]).
     */
    private fun pinStatusStrip(
        canvas: android.graphics.Canvas,
        f: SpectacleFrame,
        bitmap: Bitmap,
        shader: BitmapShader,
        k: Int,
        w: Float,
        h: Float,
        rad: Float,
    ) {
        val s = scene
        val strip = f.statusBarPx
        val picH = bitmap.height.toFloat()
        if (strip < 2f || picH <= 0f || f.appRect.height <= 0f) return
        val top = s.cropTop[k] * picH
        val span = (s.cropBottom[k] - s.cropTop[k]) * picH
        if (span <= 0f || strip <= top) return
        // The strip's bottom within the pane, in local px.
        val band = min(h, (strip - top) / span * h)
        if (band <= 0.01f) return
        canvas.save()
        canvas.clipRect(0f, 0f, w, band)
        // Its ground: the strip as it was before the icons went in (Home's wallpaper, the app's
        // own top); without one, two rows from the strip's bottom stretched over the band.
        if (!drawStripGround(canvas, f, top, w, h, band, rad, appPaint.alpha / 255f)) {
            cropRect.set(0f, strip - 3f, bitmap.width.toFloat(), strip - 1f)
            paneRect.set(0f, 0f, w, band)
            appMatrix.setRectToRect(cropRect, paneRect, Matrix.ScaleToFit.FILL)
            shader.setLocalMatrix(appMatrix)
            canvas.drawRoundRect(0f, 0f, w, h, rad, rad, appPaint)
        }
        // The icons where they are on the screen, through the band (and the pane's rounded corners).
        if (matrix.invert(inverse)) {
            roundPath.rewind()
            roundPath.addRoundRect(0f, 0f, w, h, rad, rad, android.graphics.Path.Direction.CW)
            canvas.clipPath(roundPath)
            canvas.concat(inverse)
            val r = f.appRect
            stripSrc.set(0, 0, bitmap.width, strip.toInt().coerceAtMost(bitmap.height))
            stripDst.set(r.left, r.top, r.right, r.top + stripSrc.height() * r.height / picH)
            appPaint.shader = null
            canvas.drawBitmap(bitmap, stripSrc, stripDst, appPaint)
            appPaint.shader = shader
        }
        canvas.restore()
    }

    private val inverse = Matrix()
    private val roundPath = android.graphics.Path()
    private val stripSrc = android.graphics.Rect()
    private val stripDst = RectF()

    /** Card [k]'s own look stretched over the pane (the canvas is in the pane's local px). */
    private fun drawCard(
        canvas: android.graphics.Canvas,
        f: SpectacleFrame,
        k: Int,
        w: Float,
        h: Float,
        area: Float,
        alpha: Float,
    ) {
        val s = scene
        val layer: GraphicsLayer = f.cardLayers.getOrNull(k) ?: return
        val slot = f.slots.getOrNull(k)
        val lw = if (layer.size.width > 0) layer.size.width.toFloat() else slot?.width ?: 0f
        val lh = if (layer.size.height > 0) layer.size.height.toFloat() else slot?.height ?: 0f
        if (lw <= 0f || lh <= 0f) return
        val iw = ceil(lw).toInt()
        val ih = ceil(lh).toInt()
        val body = bodies[k]
        val now = SystemClock.uptimeMillis()
        val stale = now - bodyDrawnAt[k] > STALE_MILLIS
        bodyDrawnAt[k] = now
        if (stale || bodyFor[k] !== layer || bodyW[k] != iw || bodyH[k] != ih) {
            bodyFor[k] = layer
            bodyW[k] = iw
            bodyH[k] = ih
            if (nodeDensity.density != f.density) nodeDensity = Density(f.density)
            body.setPosition(0, 0, iw, ih)
            val rc = body.beginRecording(iw, ih)
            nodeScope.draw(nodeDensity, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(rc), Size(lw, lh)) {
                drawLayer(layer)
            }
            body.endRecording()
            val wrap = layered[k]
            wrap.setPosition(0, 0, iw, ih)
            wrap.beginRecording(iw, ih).drawRenderNode(body)
            wrap.endRecording()
        }
        // Depth softness, as the draft's mip bias: at level L a sample spans about 2^L texels; what
        // it adds over the plain draw (level max(0, lambda)) is a blur of about this sigma in card px.
        val lambda = log2(sqrt(lw * lh / max(area, 1e-3f)))
        val base = max(0f, lambda)
        val lod = max(0f, lambda + s.bias[k])
        val sigma = 0.41f * sqrt(max(0f, pow4(lod) - pow4(base)))
        val effect = blurFor(sigma)
        canvas.save()
        canvas.scale(w / lw, h / lh)
        if (effect != null) {
            body.setRenderEffect(effect)
            body.setAlpha(1f)
            val wrap = layered[k]
            wrap.setAlpha(alpha)
            canvas.drawRenderNode(wrap)
        } else {
            body.setRenderEffect(null)
            body.setAlpha(alpha)
            canvas.drawRenderNode(body)
        }
        canvas.restore()
    }

    // Blurs by radius in steps of half a pixel, made once each (never per frame).
    private val blurs = arrayOfNulls<RenderEffect>(BLUR_STEPS + 1)

    private fun blurFor(sigma: Float): RenderEffect? {
        if (sigma < 0.45f) return null
        val radius = max((sigma - 0.5f) / 0.57735f, 0.5f)
        val step = (radius * 2f).roundToInt().coerceIn(1, BLUR_STEPS)
        return blurs[step] ?: RenderEffect.createBlurEffect(step / 2f, step / 2f, Shader.TileMode.CLAMP).also { blurs[step] = it }
    }

    private fun bindApp(f: SpectacleFrame) {
        val bitmap = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (bitmap === appBitmap) return
        appBitmap = bitmap
        appShader = bitmap?.let {
            BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        }
    }

    private fun set(p: RuntimeShader, name: String, a: Float) {
        try { p.setFloatUniform(name, a) } catch (_: IllegalArgumentException) { }
    }

    private fun set(p: RuntimeShader, name: String, a: Float, b: Float) {
        try { p.setFloatUniform(name, a, b) } catch (_: IllegalArgumentException) { }
    }

    private fun set(p: RuntimeShader, name: String, a: Float, b: Float, c: Float, d: Float) {
        try { p.setFloatUniform(name, a, b, c, d) } catch (_: IllegalArgumentException) { }
    }

    companion object {
        /** The draft's shadow is a hair wider than its pane. */
        private const val SPREAD = 1.02f
        /** The draft's dusk haze, vec3(0.20, 0.11, 0.26). */
        private const val HAZE_R = 0.20f
        private const val HAZE_G = 0.11f
        private const val HAZE_B = 0.26f
        private const val BLUR_STEPS = 120
        /** A pane's nodes not drawn for this long are recorded again before they are drawn. */
        private const val STALE_MILLIS = 40L
        /** The status strip's height when the frame does not say (no picture): Android's usual 24 dp and a little. */
        private const val STATUS_FALLBACK_DP = 30f

        private fun log2(x: Float): Float = (ln(x.toDouble()) / ln(2.0)).toFloat()
        private fun pow4(x: Float): Float = Math.pow(4.0, x.toDouble()).toFloat()
    }
}
