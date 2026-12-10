package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Fan's two small programs (Android 13+), shared by the overlay and the Settings preview: the card's
 * lit rim and faint glass sheen (one distance field, the light from the top left of the SCREEN), and
 * the soft shadow (a distance falloff, no blur pass). Both work in the card's own coordinates,
 * centred on the card.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object FanPrograms {
    private const val SD = """
        float sdRR(float2 p, float2 b, float r) {
            float2 q = abs(p) - b + r;
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
        }
    """

    /**
     * The draft's rim and sheen, as one see-through layer over the card: it darkens the edge facing
     * away from the light and lights the one facing it (premultiplied, drawn source-over).
     */
    const val RIM = SD + """
        uniform float2 uHalf;
        uniform float uR;
        uniform float2 uCS;
        uniform float uRim;
        uniform float uAlpha;
        uniform float uU;
        half4 main(float2 p) {
            float sd = sdRR(p, uHalf, uR);
            float mask = 1.0 - smoothstep(-0.75, 0.75, sd);
            if (mask <= 0.0) return half4(0.0);
            float2 e = float2(0.75, 0.0);
            float2 n = normalize(float2(sdRR(p + e.xy, uHalf, uR) - sdRR(p - e.xy, uHalf, uR),
                                        sdRR(p + e.yx, uHalf, uR) - sdRR(p - e.yx, uHalf, uR)) + 1e-5);
            float2 ns = float2(n.x * uCS.x - n.y * uCS.y, n.x * uCS.y + n.y * uCS.x);
            float lit = dot(ns, normalize(float2(-0.55, -0.83)));
            float band = 1.0 - smoothstep(0.0, 4.5 * uU, -sd);
            float inner = 1.0 - smoothstep(0.0, 26.0 * uU, -sd);
            float dark = uRim * (0.28 * band * max(-lit, 0.0) + 0.06 * inner);
            float light = uRim * (band * (0.10 + 0.55 * max(lit, 0.0) * max(lit, 0.0)) + inner * 0.05 * max(lit, 0.0));
            float2 ps = float2(p.x * uCS.x - p.y * uCS.y, p.x * uCS.y + p.y * uCS.x);
            float k = dot(ps, normalize(float2(0.62, 0.78))) / length(uHalf);
            float g = (k + 0.38) / 0.10;
            float sheen = uRim * (0.055 * (1.0 - smoothstep(-1.0, -0.15, k)) + 0.035 * exp(-g * g));
            float3 rgb = float3(1.0, 0.97, 0.92) * light + float3(0.92, 0.96, 1.0) * sheen;
            float a = clamp(dark + max(light, 0.0) + sheen, 0.0, 1.0);
            float m = mask * uAlpha;
            return half4(half3(rgb * m), half(a * m));
        }
    """

    /** A soft shadow, a little violet like the wallpaper's own shade. */
    const val SHADOW = SD + """
        uniform float2 uHalf;
        uniform float uR;
        uniform float uBlur;
        uniform float uA;
        half4 main(float2 p) {
            float sd = sdRR(p, uHalf, uR);
            float a = uA * (1.0 - smoothstep(-uBlur, uBlur, sd));
            return half4(half3(0.012, 0.0, 0.03) * a, half(a));
        }
    """

    val rim: RuntimeShader by lazy { RuntimeShader(RIM) }
    val shadow: RuntimeShader by lazy { RuntimeShader(SHADOW) }

    fun warm(): Boolean =
        runCatching { rim; shadow }
            .onFailure { Log.w("GestureFan", "A Fan program did not compile", it) }
            .isSuccess
}

/**
 * Draws Fan over the grid: the app as a card and every card of the page, each over its own soft
 * shadow, in the fan's one drawing order, from the real cards' recorded layers. One per drawing
 * place (the overlay, each Settings preview); nothing here allocates per frame.
 */
internal class FanRenderer(private val cornerDp: Float) {
    private val scene = FanScene()
    private val pose = FanPose()
    private val matrix = Matrix()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private val appPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val appMatrix = Matrix()
    private val rimPaint = Paint()
    private val shadowPaint = Paint()
    private val fallbackShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var appBitmap: Bitmap? = null
    private var appShader: BitmapShader? = null
    private var appW = 1f
    private var appH = 1f
    private var cornerPx = 0f
    private var shadows = 1f
    private var swing = 1f

    fun release() {
        appBitmap = null
        appShader = null
        appPaint.shader = null
    }

    private fun bindApp(f: SpectacleFrame): Boolean {
        val bitmap = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (bitmap == null || f.appRect.width <= 1f || f.appRect.height <= 1f) return false
        if (bitmap !== appBitmap) {
            appBitmap = bitmap
            appShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            appPaint.shader = appShader
        }
        appW = bitmap.width.toFloat()
        appH = bitmap.height.toFloat()
        return true
    }

    /**
     * Draws this moment. [cut] is the opening's moment a closing cut short (-1: it had settled).
     * Returns false when there was nothing to draw.
     */
    fun over(scope: DrawScope, f: SpectacleFrame, cut: Float): Boolean {
        val spread = f.dials.of(OpeningDial.SPREAD)
        if (!scene.build(f.slots, f.size, f.thumbOnLeft, spread)) return false
        shadows = f.dials.of(OpeningDial.SHADOWS)
        swing = f.dials.of(OpeningDial.SWING)
        cornerPx = cornerDp * f.density
        val app = scene.hasCard0 && bindApp(f)
        lastAppRect = f.appRect
        val canvas = scope.drawContext.canvas.nativeCanvas
        if (f.opening) {
            drawOpen(scope, canvas, f, f.time, app)
            return true
        }
        val exitTime = f.exit * FanOpening.exitMillis
        when {
            cut >= 0f && f.returning && app -> drawOpen(scope, canvas, f, FanOpening.rewind(cut, exitTime), app)
            cut >= 0f -> faded(canvas, f, 1f - FanOpening.awayFade(exitTime)) { drawOpen(scope, canvas, f, cut, app) }
            f.returning && app -> drawClose(scope, canvas, f, exitTime)
            f.returning -> faded(canvas, f, 1f - FanOpening.awayFade(exitTime)) { drawOpen(scope, canvas, f, FanMotion.OPEN_MS, false) }
            else -> Unit
        }
        return true
    }

    private inline fun faded(canvas: Canvas, f: SpectacleFrame, alpha: Float, block: () -> Unit) {
        if (alpha <= 0.002f) return
        if (alpha >= 0.998f) {
            block()
            return
        }
        val saved = canvas.saveLayerAlpha(0f, 0f, f.size.width, f.size.height, (alpha * 255f).toInt())
        block()
        canvas.restoreToCount(saved)
    }

    private fun drawOpen(scope: DrawScope, canvas: Canvas, f: SpectacleFrame, t: Float, app: Boolean) {
        for (k in 0 until scene.orderCount) {
            val i = scene.order[k]
            scene.open(pose, i, t, app, f.appRect, cornerPx, swing)
            drawCard(scope, canvas, f, i)
        }
    }

    private fun drawClose(scope: DrawScope, canvas: Canvas, f: SpectacleFrame, t: Float) {
        for (k in 0 until scene.orderCount) {
            val i = scene.order[k]
            scene.close(pose, i, t, true, f.appRect, cornerPx)
            drawCard(scope, canvas, f, i)
        }
    }

    private fun drawCard(scope: DrawScope, canvas: Canvas, f: SpectacleFrame, i: Int) {
        val p = pose
        if (p.alpha <= 0.002f) return
        val layer = f.cardLayers.getOrNull(i)
        val isApp = p.appA >= 0f
        if (!isApp && layer == null) return
        if (p.shadow * shadows > 0.001f) drawShadow(canvas, p.shadow * shadows)
        if (p.atRest && !isApp && layer != null) {
            // Exactly the card where it is laid out: the hand-over to the real card is pixel for pixel.
            val left = scene.cx[i] - scene.hw[i]
            val top = scene.cy[i] - scene.hh[i]
            val saved = if (p.alpha < 0.998f) {
                canvas.saveLayerAlpha(left - 1f, top - 1f, left + 2f * scene.hw[i] + 1f, top + 2f * scene.hh[i] + 1f, (p.alpha * 255f).toInt())
            } else {
                canvas.save()
            }
            canvas.translate(left, top)
            scope.drawLayer(layer)
            canvas.restoreToCount(saved)
            return
        }
        if (!placeMatrix()) return
        val saved = if (p.alpha < 0.998f) {
            var l = dst[0]
            var t = dst[1]
            var r = dst[0]
            var b = dst[1]
            for (c in 1 until 4) {
                l = min(l, dst[c * 2]); r = max(r, dst[c * 2])
                t = min(t, dst[c * 2 + 1]); b = max(b, dst[c * 2 + 1])
            }
            canvas.saveLayerAlpha(l - 2f, t - 2f, r + 2f, b + 2f, (p.alpha * 255f).toInt())
        } else {
            canvas.save()
        }
        canvas.concat(matrix)
        if (isApp) {
            if (p.mix < 0.999f) drawAppFace(canvas)
            val card0 = f.cardLayers.getOrNull(0)
            if (p.mix > 0.001f && card0 != null) {
                val inner = if (p.mix < 0.999f) {
                    canvas.saveLayerAlpha(-p.hw - 1f, -p.hh - 1f, p.hw + 1f, p.hh + 1f, (p.mix * 255f).toInt())
                } else {
                    canvas.save()
                }
                drawLayerInto(scope, canvas, card0)
                canvas.restoreToCount(inner)
            }
        } else if (layer != null) {
            val inner = canvas.save()
            drawLayerInto(scope, canvas, layer)
            canvas.restoreToCount(inner)
        }
        if (p.rim > 0.001f) drawRim(canvas)
        canvas.restoreToCount(saved)
    }

    /** The layer stretched over the pose's local rect (-hw..hw, -hh..hh). */
    private fun drawLayerInto(scope: DrawScope, canvas: Canvas, layer: GraphicsLayer) {
        val lw = layer.size.width.toFloat()
        val lh = layer.size.height.toFloat()
        if (lw < 1f || lh < 1f) return
        canvas.translate(-pose.hw, -pose.hh)
        canvas.scale(2f * pose.hw / lw, 2f * pose.hh / lh)
        scope.drawLayer(layer)
    }

    /** The app's picture scaled to the card's width and cut from its top (never squashed). */
    private fun drawAppFace(canvas: Canvas) {
        val shader = appShader ?: return
        val p = pose
        val rect: Rect = lastAppRect
        val k = 2f * p.hw / rect.width
        val sx = rect.width / appW * k
        val sy = rect.height / appH * k
        appMatrix.setScale(sx, sy)
        appMatrix.postTranslate(-p.hw, -p.hh - p.cropTop * k)
        shader.setLocalMatrix(appMatrix)
        canvas.drawRoundRect(-p.hw, -p.hh, p.hw, p.hh, p.corner, p.corner, appPaint)
    }

    // Where the app's picture lies this frame (the frame's own rect, no copy).
    private var lastAppRect = Rect(0f, 0f, 1f, 1f)

    private fun drawRim(canvas: Canvas) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !FanOpening.broken) drawRimProgram(canvas)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun drawRimProgram(canvas: Canvas) {
        val p = pose
        val s = FanPrograms.rim
        s.setFloatUniform("uHalf", p.hw, p.hh)
        s.setFloatUniform("uR", p.corner)
        s.setFloatUniform("uCS", cos(p.rot), sin(p.rot))
        s.setFloatUniform("uRim", p.rim)
        s.setFloatUniform("uAlpha", 1f)
        s.setFloatUniform("uU", scene.u)
        rimPaint.shader = s
        canvas.drawRect(-p.hw, -p.hh, p.hw, p.hh, rimPaint)
    }

    private fun drawShadow(canvas: Canvas, strength: Float) {
        val p = pose
        val u = scene.u
        val lift = max(0f, p.z)
        val blur = 14f * u + 0.22f * lift
        val margin = blur * 1.2f + 4f * u
        val a = strength * (1f - 0.35f * FanMotion.smooth(0f, 200f * u, lift))
        if (a <= 0.001f) return
        val saved = canvas.save()
        canvas.translate(p.cx + 5f * u + 0.12f * lift, p.cy + 13f * u + 0.32f * lift)
        canvas.rotate(Math.toDegrees(p.rot.toDouble()).toFloat())
        canvas.scale(p.s, p.s)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !FanOpening.broken) {
            shadowProgram(canvas, blur / p.s, margin, a)
        } else {
            // Below Android 13: a few stacked translucent rounded rects, wider and fainter.
            fallbackShadowPaint.color = 0xFF03000A.toInt()
            for (step in 0 until 4) {
                val grow = blur * (step / 3f - 0.4f)
                fallbackShadowPaint.alpha = (a * 0.3f * 255f).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(-p.hw - grow, -p.hh - grow, p.hw + grow, p.hh + grow, p.corner + grow, p.corner + grow, fallbackShadowPaint)
            }
        }
        canvas.restoreToCount(saved)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun shadowProgram(canvas: Canvas, blur: Float, margin: Float, a: Float) {
        val p = pose
        val s = FanPrograms.shadow
        s.setFloatUniform("uHalf", p.hw, p.hh)
        s.setFloatUniform("uR", p.corner)
        s.setFloatUniform("uBlur", max(0.5f, blur))
        s.setFloatUniform("uA", a)
        shadowPaint.shader = s
        canvas.drawRect(-p.hw - margin, -p.hh - margin, p.hw + margin, p.hh + margin, shadowPaint)
    }

    /** The pose's projective matrix (local, centred) -> window, as the draft's vertex program does. */
    private fun placeMatrix(): Boolean {
        val p = pose
        src[0] = -p.hw; src[1] = -p.hh
        src[2] = p.hw; src[3] = -p.hh
        src[4] = p.hw; src[5] = p.hh
        src[6] = -p.hw; src[7] = p.hh
        val ctx = cos(p.tx)
        val stx = sin(p.tx)
        val cty = cos(p.ty)
        val sty = sin(p.ty)
        val cr = cos(p.rot)
        val sr = sin(p.rot)
        val cam = scene.camera
        for (c in 0 until 4) {
            val x0 = src[c * 2] * p.s
            val y0 = src[c * 2 + 1] * p.s
            val y1 = y0 * ctx
            val z1 = y0 * stx
            val x2 = x0 * cty
            val z2 = z1 - x0 * sty
            var rx = x2 * cr - y1 * sr
            var ry = x2 * sr + y1 * cr
            val w = (cam - (z2 + p.z)) / cam
            if (w <= 0.05f) return false
            rx /= w
            ry /= w
            dst[c * 2] = p.cx + rx
            dst[c * 2 + 1] = p.cy + ry
        }
        return matrix.setPolyToPoly(src, 0, dst, 0, 4)
    }

    companion object {
        private val WORKER = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "gesture-fan-warm").apply { isDaemon = true }
        }

        fun runOnWorker(block: () -> Unit) = WORKER.execute(block)
    }
}
