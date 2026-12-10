package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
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
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Corridor's programs: the hallway (one pass over the whole screen), a card's light, a soft shadow. */
internal object CorridorShaders {
    private val M = CorridorMotion

    private const val SD_RR = """
float sdRR(float2 p, float2 b, float r) {
  float2 q = abs(p) - b + r;
  return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}
"""

    /** The draft's lights, haze and fog (same numbers), in the draft's world units. */
    private val LIGHT = """
const float3 HAZE = float3(0.24, 0.13, 0.30);
// soft linear lights along the ceiling: segments 900 long every 1500, on the line z = LAMP_Z
float lampAt(float3 P) {
  float s = 0.0;
  float k0 = floor((P.x - 150.0) / 1500.0);
  for (int j = -1; j <= 2; j++) {
    float xk = 150.0 + (k0 + float(j)) * 1500.0 + 750.0;
    float dx = max(0.0, abs(P.x - xk) - 450.0);
    float3 d = float3(dx, P.y, P.z - ${M.LAMP_Z});
    s += 1.0 / (1.0 + dot(d, d) / (900.0 * 900.0));
  }
  return s;
}
// emission of the ceiling lights seen at the ceiling point H
float lampLine(float3 H) {
  float k = floor((H.x - 150.0) / 1500.0);
  float xk = 150.0 + k * 1500.0 + 750.0;
  float along = 1.0 - smoothstep(380.0, 470.0, abs(H.x - xk));
  float dz = H.z - ${M.LAMP_Z};
  float across = exp(-(dz / 60.0) * (dz / 60.0)) + 0.22 * exp(-(dz / 240.0) * (dz / 240.0));
  float halo = 0.10 * exp(-(dz / 520.0) * (dz / 520.0)) * (1.0 - smoothstep(300.0, 900.0, abs(H.x - xk)));
  return along * across + halo;
}
float3 fogged(float3 c, float a, float3 P, float3 C) {
  float dist = length(P - C);
  float f = 1.0 - exp(-max(0.0, dist - 900.0) / 5200.0);
  return mix(c, HAZE * a, f * 0.8);
}
"""

    /**
     * The hallway: for each pixel the camera's ray is followed to the face of the box it leaves by
     * (from inside a convex box that is the one face it sees, so this is the draft's five quads in
     * one pass), the blurred wallpaper is read there with the draft's mapping and mirrored tiling,
     * at the draft's mip level (worked out from the ray's footprint, read from a pyramid of the
     * backdrop), then lit by the ceiling lights and hazed with distance.
     */
    val HALL = """
uniform shader back;
uniform float4 uLv[8];
uniform float uLevels;
uniform float uLod0;
uniform float2 uWin;
uniform float4 uBackRect;
uniform float uUnit;
uniform float2 uWall;
uniform float3 uC;
uniform float3 uR;
uniform float3 uFw;
uniform float uFx;
uniform float uLights;
uniform float uGain;
uniform float uAlpha;
uniform float uWallBias;
uniform float uPageLod;
$LIGHT
float mirror1(float x) { return 1.0 - abs(mod(x, 2.0) - 1.0); }
float3 level(int i, float2 fr) {
  float3 c = float3(0.0);
  for (int j = 0; j < 8; j++) {
    if (j == i) {
      float4 L = uLv[j];
      float2 p = L.xy + clamp(fr * L.zw, float2(0.5), L.zw - 0.5);
      c = float3(back.eval(p).rgb);
    }
  }
  return c;
}
float3 tex(float2 uv, float lod) {
  float2 fr = (uv * uWin - uBackRect.xy) * uBackRect.zw;
  float l = clamp(lod - uLod0, 0.0, uLevels - 1.0);
  float fl = floor(l);
  float t = l - fl;
  int i0 = int(fl);
  float3 a = level(i0, fr);
  if (t < 0.002) return a;
  return mix(a, level(i0 + 1, fr), t);
}
half4 main(float2 loc) {
  float F = ${M.F};
  float2 p = loc / uUnit;
  float3 d = uFw + uR * ((p.x - uWall.x * 0.5) / F) + float3(0.0, (p.y - uWall.y * 0.5) / F, 0.0);
  float tx = d.x < -1e-6 ? (${M.XFAR} - uC.x) / d.x : (d.x > 1e-6 ? (${M.XNEAR} - uC.x) / d.x : 1e9);
  float ty = d.y < -1e-6 ? (0.0 - uC.y) / d.y : (d.y > 1e-6 ? (uWall.y - uC.y) / d.y : 1e9);
  float tz = d.z < -1e-6 ? (0.0 - uC.z) / d.z : (d.z > 1e-6 ? (${M.ZO} - uC.z) / d.z : 1e9);
  float t = min(tx, min(ty, tz));
  float3 n = float3(0.0, 0.0, 1.0);
  float4 mA = float4(0.0);
  float4 mB = float4(0.0);
  float dim = 1.0;
  float emit = 0.0;
  float bias = 0.0;
  float outB = 0.0;
  if (t == ty) {
    if (d.y < 0.0) {
      // ceiling
      n = float3(0.0, 1.0, 0.0);
      mA = float4(0.4 / uWall.x, 0.0, 0.0, 0.0); mB = float4(0.0, 0.0, 0.14 / ${M.ZO}, 0.10);
      dim = 0.9; emit = 0.6; bias = 5.0;
    } else {
      // the glass floor
      n = float3(0.0, 1.0, 0.0);
      mA = float4(0.5 / uWall.x, 0.0, 0.0, 0.0); mB = float4(0.0, 0.0, -0.30 / ${M.ZO}, 0.93);
      dim = 0.70; bias = 4.6;
    }
  } else if (t == tz) {
    if (d.z > 0.0) {
      // the opposite glass wall
      n = float3(0.0, 0.0, 1.0);
      mA = float4(-0.6 / uWall.x, 0.0, 0.0, 1.0); mB = float4(0.0, 1.0 / uWall.y, 0.0, 0.0);
      dim = 0.66; bias = 4.6;
    } else {
      // the wall of cards: the screen itself
      n = float3(0.0, 0.0, 1.0);
      mA = float4(1.0 / uWall.x, 0.0, 0.0, 0.0); mB = float4(0.0, 1.0 / uWall.y, 0.0, 0.0);
      dim = 0.80; bias = uWallBias; outB = 3.2;
    }
  } else {
    if (d.x > 0.0) return half4(0.0, 0.0, 0.0, half(uAlpha));
    // the far wall
    n = float3(1.0, 0.0, 0.0);
    mA = float4(0.0, 0.0, -0.62 / ${M.ZO}, 0.81); mB = float4(0.0, 1.0 / uWall.y, 0.0, 0.0);
    dim = 1.0; bias = 3.4;
  }
  float3 P = uC + d * t;
  float2 uv = float2(dot(P, mA.xyz) + mA.w, dot(P, mB.xyz) + mB.w);
  // The ray's footprint on the face per screen pixel (textureGrad's gradients), in wallpaper texels.
  float nd = dot(n, d);
  float3 dPx = (uR - d * (dot(n, uR) / nd)) * (t / F);
  float3 dPy = (float3(0.0, 1.0, 0.0) - d * (n.y / nd)) * (t / F);
  float2 gx = float2(dot(dPx, mA.xyz) * uWall.x, dot(dPx, mB.xyz) * uWall.y);
  float2 gy = float2(dot(dPy, mA.xyz) * uWall.x, dot(dPy, mB.xyz) * uWall.y);
  float rho = max(max(length(gx), length(gy)), 1e-6);
  float out1 = max(max(-uv.x, uv.x - 1.0), 0.0);
  float lod = log2(rho) + uPageLod + bias + outB * min(1.0, out1 * 3.0);
  float3 base = tex(float2(mirror1(uv.x), mirror1(uv.y)), lod) * uGain;
  if (uFx <= 0.0005) return half4(half3(base * uAlpha), half(uAlpha));
  float la = lampAt(P) * uLights;
  float3 lit = base * dim * (0.62 + 0.55 * la);
  lit += 0.075 * la * float3(0.62, 0.42, 0.86);
  lit += emit * uLights * lampLine(P) * float3(1.0, 0.93, 0.98);
  lit = fogged(lit, 1.0, P, uC);
  return half4(half3(mix(base, lit, uFx) * uAlpha), half(uAlpha));
}
"""

    /**
     * A card (or the app's pane, or a reflection) as the draft's glass quad: its own look lit by the
     * ceiling lights, the light line's reflection sliding over it, a lit rim and the haze, all per
     * pixel from where that pixel is in the hallway. A RenderEffect over the card's recorded layer.
     */
    val CARD = SD_RR + """
uniform shader content;
uniform float2 uSize;
uniform float3 uO;
uniform float3 uAx;
uniform float3 uAy;
uniform float3 uN;
uniform float3 uC;
uniform float uFx;
uniform float uLights;
uniform float uRim;
uniform float uRad;
uniform float uAA;
uniform float uU;
$LIGHT
half4 main(float2 loc) {
  half4 c = content.eval(loc);
  if (c.a <= 0.0) return c;
  float3 P = uO + uAx * loc.x + uAy * loc.y;
  float3 cc = float3(c.rgb);
  float ca = float(c.a);
  float L = 0.70 + 0.42 * uLights * lampAt(P);
  float3 v = normalize(P - uC);
  float3 R = reflect(v, uN);
  float g = 0.0;
  if (R.y < -0.02) { float3 H = P + R * (-P.y / R.y); g = lampLine(H); }
  float3 lc = cc * L + (0.20 * g * uLights) * float3(1.0, 0.95, 1.0) * ca;
  if (uRim > 0.0) {
    float2 hb = uSize * 0.5;
    float2 lp = loc - hb;
    float d = sdRR(lp, hb, uRad);
    float aa = max(uAA, 0.35);
    float m = 1.0 - smoothstep(-aa, aa, d);
    float2 q = abs(lp) - (hb - uRad);
    float2 nn = (q.x > 0.0 && q.y > 0.0) ? normalize(q) : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    nn *= sign(lp + 1e-4);
    float lit = 0.2 + 0.8 * pow(clamp(dot(nn, normalize(float2(-0.35, -0.94))), 0.0, 1.0), 1.4);
    float rw = max(3.0 * uU, 1.15 * aa);
    float rim = (1.0 - smoothstep(0.0, rw, -d)) * m;
    lc += uRim * rim * lit * 0.55 * float3(0.94, 0.96, 1.0) * ca;
  }
  lc = fogged(lc, ca, P, uC);
  return half4(half3(mix(cc, lc, uFx)), c.a);
}
"""

    /** The soft shadow a hanging card casts on the wall (the draft's kind 2), in the quad's px. */
    const val SHADOW = SD_RR + """
uniform float2 uSize;
uniform float uRad;
uniform float uSoft;
uniform float uAlpha;
half4 main(float2 loc) {
  float2 lp = loc - uSize * 0.5;
  float d = sdRR(lp, uSize * 0.5 - uSoft * 1.2, uRad);
  float a = 1.0 - smoothstep(-0.6 * uSoft, uSoft, d);
  a *= a;
  return half4(0.0, 0.0, 0.0, half(a * uAlpha));
}
"""
}

/** Corridor's programs, compiled once and shared by the overlay and the Settings preview. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object CorridorPrograms {
    val hall: RuntimeShader by lazy { RuntimeShader(CorridorShaders.HALL) }
    val card: RuntimeShader by lazy { RuntimeShader(CorridorShaders.CARD) }
    /** The same glass as [card], as a paint over the app's picture (the pane drawn with no layer). */
    val cardDirect: RuntimeShader by lazy { RuntimeShader(CorridorShaders.CARD) }
    val shadow: RuntimeShader by lazy { RuntimeShader(CorridorShaders.SHADOW) }

    /** Compiles every program now; false when one does not compile (Corridor then turns itself off). */
    fun warm(): Boolean =
        runCatching { hall; card; cardDirect; shadow }
            .onFailure { Log.w("GestureCorridor", "A Corridor program did not compile", it) }
            .isSuccess

    private val WORKER = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "gesture-corridor").apply { isDaemon = true }
    }

    fun runOnWorker(block: () -> Unit) = WORKER.execute(block)
}

/**
 * A pyramid of the blurred backdrop, each level half the one before, packed in one atlas (level 0
 * on the left, the rest stacked to its right), so the hallway can read the wallpaper at any mip
 * level as the draft's textureGrad does. Built from the small backdrop on the CPU (a few ms).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class CorridorBackdropPyramid(val source: Bitmap) {
    val atlas: Bitmap
    /** Per level: x, y, width, height in the atlas. */
    val levels = FloatArray(32)
    val count: Int

    init {
        val list = ArrayList<Bitmap>()
        var cur = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
        list.add(cur)
        while (list.size < 8 && (cur.width > 2 || cur.height > 2)) {
            val nw = max(1, cur.width / 2)
            val nh = max(1, cur.height / 2)
            cur = Bitmap.createScaledBitmap(cur, nw, nh, true)
            list.add(cur)
        }
        count = list.size
        val w0 = list[0].width
        val h0 = list[0].height
        var restH = 0
        var restW = 0
        for (i in 1 until count) {
            restH += list[i].height
            restW = max(restW, list[i].width)
        }
        atlas = Bitmap.createBitmap(w0 + restW, max(h0, restH), Bitmap.Config.ARGB_8888)
        val c = Canvas(atlas)
        var y = 0
        for (i in 0 until count) {
            val b = list[i]
            val x = if (i == 0) 0 else w0
            val yy = if (i == 0) 0 else y
            c.drawBitmap(b, x.toFloat(), yy.toFloat(), null)
            levels[i * 4] = x.toFloat()
            levels[i * 4 + 1] = yy.toFloat()
            levels[i * 4 + 2] = b.width.toFloat()
            levels[i * 4 + 3] = b.height.toFloat()
            if (i > 0) y += b.height
        }
        for (i in count until 8) {
            levels[i * 4] = levels[(count - 1) * 4]
            levels[i * 4 + 1] = levels[(count - 1) * 4 + 1]
            levels[i * 4 + 2] = levels[(count - 1) * 4 + 2]
            levels[i * 4 + 3] = levels[(count - 1) * 4 + 3]
        }
    }

    val shader: BitmapShader = BitmapShader(atlas, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
}

/**
 * Draws one Corridor moment ([CorridorScene]). Under the cards' layer of Visual Recents: the hallway
 * (one AGSL pass over the whole frame), the cards' faint reflections in the glass floor and the
 * opposite glass wall, their soft shadows on the wall and the cards themselves, each a card's own
 * recorded look ([SpectacleFrame.cardLayers]) under its exact homography with the light program as
 * its RenderEffect (and a blur for the far ones). Over everything: the app's pane (its picture
 * cross-fading to card 0), its reflection and shadow, and the status icons. One instance per
 * drawing place (the overlay, each preview).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class CorridorRenderer(private val cardCornerDp: Float) {
    val scene = CorridorScene()

    private val hallPaint = Paint()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val appPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val iconPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private val appMatrix = Matrix()
    private val inverse = Matrix()
    private val cropRect = RectF()
    private val paneRect = RectF()
    private val roundPath = Path()
    private val panePath = Path()
    private val stripSrc = android.graphics.Rect()
    private val stripDst = RectF()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private val world = FloatArray(12)
    private val normal = FloatArray(3)
    private val paneDst = FloatArray(8)
    private var paneShown = false

    private class Lit(name: String) {
        /** Carries the light (and blur) effect; draws the body. */
        val effect = RenderNode("$name fx")
        /** A compositing layer round [effect], so the effect is resolved before the perspective. */
        val layer = RenderNode("$name layer").apply { setUseCompositingLayer(true, null) }
        var body: RenderNode? = null
        var w = 0
        var h = 0
        var drawnAt = 0L

        fun discard() {
            effect.discardDisplayList()
            layer.discardDisplayList()
            body = null
            w = 0
            h = 0
            drawnAt = 0L
        }
    }

    private val bodies = Array(CorridorScene.MAX) { RenderNode("Corridor card $it") }
    private val bodyFor = arrayOfNulls<GraphicsLayer>(CorridorScene.MAX)
    private val bodyW = IntArray(CorridorScene.MAX)
    private val bodyH = IntArray(CorridorScene.MAX)
    private val bodyDrawnAt = LongArray(CorridorScene.MAX)
    private val cards = Array(CorridorScene.MAX) { Lit("Corridor card $it") }
    // The cards' reflections in the glass floor and wall: each a plain node (its body at its
    // alpha), all drawn into one screen-sized node blurred once. One layer of its own each, lit and
    // blurred, cost about 5 ms a frame on the main thread and as much on the render thread, and
    // Corridor missed every other frame at 120 Hz (perfetto, 2026-10-28).
    private val reflections = Array(2) { m -> Array(CorridorScene.MAX) { RenderNode("Corridor reflection $m $it").apply { setHasOverlappingRendering(false) } } }
    private val reflectionGroups = Array(2) { RenderNode("Corridor reflections ${if (it == 0) "far" else "near"}") }
    private val reflectionAt = arrayOfNulls<RenderNode>(2 * CorridorScene.MAX)
    private val reflectionMatrix = Array(2 * CorridorScene.MAX) { Matrix() }
    private val reflectionSigma = FloatArray(2 * CorridorScene.MAX)
    // Card 0's reflection under the pane while the pane turns into it.
    private val paneCardReflection = RenderNode("Corridor pane card reflection").apply { setHasOverlappingRendering(false) }
    private val paneCardReflectionGroup = RenderNode("Corridor pane card reflection layer")
    private val pane = Lit("Corridor pane")
    private val nodeScope = CanvasDrawScope()
    private var nodeDensity = Density(1f)

    private var appBitmap: Bitmap? = null
    private var appShader: BitmapShader? = null
    // A small soft copy of the app's picture for the pane's floor reflection (made once a show).
    @Volatile private var appSoftOf: Bitmap? = null
    @Volatile private var appSoft: Bitmap? = null
    @Volatile private var appSoftShader: BitmapShader? = null
    private val directPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var pyramid: CorridorBackdropPyramid? = null

    fun release() {
        appBitmap = null
        appShader = null
        appSoftOf = null
        appSoft = null
        appSoftShader = null
        directPaint.shader = null
        pyramid = null
        bodies.forEach { it.discardDisplayList() }
        bodyFor.fill(null)
        bodyDrawnAt.fill(0L)
        cards.forEach { it.discard() }
        reflections.forEach { row -> row.forEach { it.discardDisplayList() } }
        reflectionGroups.forEach { it.discardDisplayList() }
        reflectionAt.fill(null)
        paneCardReflection.discardDisplayList()
        paneCardReflectionGroup.discardDisplayList()
        pane.discard()
    }

    /**
     * The soft copy of the app's picture for the pane's reflection: the picture scaled down by
     * halves to 1/8 (bilinear each time, so it is smooth, not sampled). Made on a worker (about
     * 15 ms on the Pixel, which delayed the first frame on the main thread); until it is ready the
     * reflection uses the sharp picture.
     */
    fun prepareApp(picture: Bitmap?) {
        if (picture == null || picture.isRecycled || picture === appSoftOf) return
        appSoftOf = picture
        appSoft = null
        appSoftShader = null
        softWorker.execute { makeSoft(picture) }
    }

    private fun makeSoft(picture: Bitmap) {
        if (picture !== appSoftOf || picture.isRecycled) return
        val made = runCatching {
            var cur: Bitmap = picture
            var w = picture.width
            var h = picture.height
            repeat(3) {
                w = max(1, w / 2)
                h = max(1, h / 2)
                val rec = android.graphics.Picture()
                rec.beginRecording(w, h).drawBitmap(cur, null, android.graphics.Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
                rec.endRecording()
                cur = Bitmap.createBitmap(rec, w, h, Bitmap.Config.HARDWARE)
            }
            cur
        }.onFailure { Log.w("GestureCorridor", "Could not make the reflection's picture", it) }.getOrNull() ?: return
        if (picture !== appSoftOf) return
        // The bitmap first: a frame that sees the shader reads its size.
        appSoft = made
        appSoftShader = BitmapShader(made, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
    }

    /** Builds the backdrop's pyramid now if it is not built for this picture (call off the draw when possible). */
    fun preparePyramid(backdrop: Bitmap?) {
        if (backdrop == null || backdrop.isRecycled) return
        if (pyramid?.source === backdrop) return
        pyramid = runCatching { CorridorBackdropPyramid(backdrop) }
            .onFailure { Log.w("GestureCorridor", "Could not build the backdrop's levels", it) }
            .getOrNull()
    }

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

    // ---- under the cards' layer: the hallway and the wall ----

    fun under(scope: DrawScope, f: SpectacleFrame, fade: Float) {
        val canvas = scope.drawContext.canvas.nativeCanvas
        if (!canvas.isHardwareAccelerated) return
        val s = scene
        if (s.atRest || fade <= 0.002f) return
        val faded = fade < 0.998f
        if (faded) canvas.saveLayerAlpha(0f, 0f, s.width, s.height, (fade * 255f).roundToInt())
        drawHall(canvas, f)
        val n = s.count
        if (s.fx > 0.01f && s.reflectionsDial > 0f) drawReflections(canvas, f)
        if (s.fx >= 0.01f && s.shadowsDial > 0f) {
            for (k in 0 until n) {
                if (k == 0 && s.swing > 0.02f) continue
                drawShadow(canvas, k, 0.42f * s.fx * s.shadowsDial)
            }
        }
        for (k in 1 until n) drawCard(canvas, f, k, mirror = 0, alpha = 1f)
        if (faded) canvas.restore()
    }

    private fun drawHall(canvas: Canvas, f: SpectacleFrame) {
        val s = scene
        val p = CorridorPrograms.hall
        val back = f.backdrop?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        preparePyramid(back)
        val pyr = pyramid
        if (pyr == null) {
            canvas.drawColor(0xFF15101C.toInt())
            return
        }
        p.setInputShader("back", pyr.shader)
        p.setFloatUniform("uLv", pyr.levels)
        p.setFloatUniform("uLevels", pyr.count.toFloat())
        val r = f.backdropRect
        val rw = if (r.width > 0f) r.width else s.width
        val rh = if (r.height > 0f) r.height else s.height
        // Level 0's mip level in the draft's terms (its wallpaper is 1080 texels wide).
        p.setFloatUniform("uLod0", log2(rw / s.unit / max(1f, pyr.levels[2])))
        p.setFloatUniform("uWin", s.width, s.height)
        p.setFloatUniform("uBackRect", if (r.width > 0f) r.left else 0f, if (r.height > 0f) r.top else 0f, 1f / rw, 1f / rh)
        p.setFloatUniform("uUnit", s.unit)
        p.setFloatUniform("uWall", s.sw, s.sh)
        p.setFloatUniform("uC", s.cam[0], s.cam[1], s.cam[2])
        p.setFloatUniform("uR", s.rt[0], s.rt[1], s.rt[2])
        p.setFloatUniform("uFw", s.fw[0], s.fw[1], s.fw[2])
        p.setFloatUniform("uFx", s.fx)
        p.setFloatUniform("uLights", s.lightsDial)
        p.setFloatUniform("uGain", (1f - f.backdropShade).coerceIn(0f, 1f))
        p.setFloatUniform("uAlpha", 1f)
        p.setFloatUniform("uWallBias", 1.4f * s.fx)
        p.setFloatUniform("uPageLod", PAGE_LOD)
        hallPaint.shader = p
        canvas.drawRect(0f, 0f, s.width, s.height, hallPaint)
    }

    /** Projects [world] (TL, TR, BR, BL) into [dst]; false when a corner is behind the camera or the quad has no area. */
    private fun projectQuad(): Boolean {
        val s = scene
        for (c in 0 until 4) {
            if (!s.project(world[c * 3], world[c * 3 + 1], world[c * 3 + 2], dst, c * 2)) return false
        }
        return projectedArea() >= 0.5f
    }

    private fun projectedArea(): Float {
        var a = 0f
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            a += dst[i * 2] * dst[j * 2 + 1] - dst[j * 2] * dst[i * 2 + 1]
        }
        return abs(a) * 0.5f
    }

    private fun mapFrom(w: Float, h: Float): Boolean {
        src[0] = 0f; src[1] = 0f; src[2] = w; src[3] = 0f; src[4] = w; src[5] = h; src[6] = 0f; src[7] = h
        return matrix.setPolyToPoly(src, 0, dst, 0, 4)
    }

    private fun drawShadow(canvas: Canvas, k: Int, alpha: Float) {
        val s = scene
        if (!s.hasSlot[k] || alpha <= 0.002f) return
        val g = 44f
        s.cardCorners(k, g, 26f * s.fx, 0.5f, 0, world)
        if (!projectQuad()) return
        val u = s.unit
        val w = (s.cw[k] + 2f * g) * u
        val h = (s.ch[k] + 2f * g) * u
        if (!mapFrom(w, h)) return
        val p = CorridorPrograms.shadow
        p.setFloatUniform("uSize", w, h)
        p.setFloatUniform("uRad", (s.cardRadius + 20f) * u)
        p.setFloatUniform("uSoft", 36f * u)
        p.setFloatUniform("uAlpha", alpha)
        shadowPaint.shader = p
        canvas.save()
        canvas.concat(matrix)
        canvas.drawRect(0f, 0f, w, h, shadowPaint)
        canvas.restore()
    }

    /** Card [k] on the wall ([mirror] 0), or its reflection in the floor (1) or the glass wall (2). */
    /**
     * Every card's reflection in the floor (mirror 1) and the glass wall (mirror 2), as the draft's
     * (its mip bias 2.2): each one lit by the ceiling lights and hazed with distance as the draft's
     * glass does, taken at its centre and applied as its strength (at 16% and 12% the light's
     * variation across one reflection does not show), and blurred in two groups, the nearer sharper
     * and the farther softer, each group's layer blurred once at its mean softness.
     */
    private fun drawReflections(canvas: Canvas, f: SpectacleFrame) {
        val s = scene
        var count = 0
        var sigmaSum = 0f
        for (mirror in 1..2) {
            val base = (if (mirror == 1) 0.16f else 0.12f) * s.fx * s.reflectionsDial
            for (k in 1 until s.count) {
                if (!s.hasSlot[k]) continue
                val layer: GraphicsLayer = f.cardLayers.getOrNull(k) ?: continue
                val lw = if (layer.size.width > 0) layer.size.width.toFloat() else s.cw[k] * s.unit
                val lh = if (layer.size.height > 0) layer.size.height.toFloat() else s.ch[k] * s.unit
                if (lw <= 0f || lh <= 0f) continue
                s.cardCorners(k, 0f, 0f, s.lift, mirror, world)
                if (!projectQuad() || !mapFrom(lw, lh)) continue
                val body = body(f, k, layer, lw, lh)
                val node = reflections[mirror - 1][k]
                val iw = ceil(lw).toInt()
                val ih = ceil(lh).toInt()
                node.setPosition(0, 0, iw, ih)
                node.beginRecording(iw, ih).drawRenderNode(body)
                node.endRecording()
                node.setAlpha((base * glassShade(s)).coerceIn(0f, 1f))
                val i = count++
                reflectionAt[i] = node
                reflectionMatrix[i].set(matrix)
                // This reflection's softness as drawLit works it out, in screen px.
                val perPixel = sqrt(lw * lh / max(projectedArea(), 1e-3f))
                val lambda = log2(perPixel)
                val lod = max(0f, lambda + PAGE_LOD + 2.2f)
                val sigma = 0.41f * sqrt(max(0f, pow4(lod) - pow4(max(0f, lambda)))) / max(perPixel, 1e-3f)
                reflectionSigma[i] = sigma
                sigmaSum += sigma
            }
        }
        if (count == 0) return
        // Two groups (near sharper, far softer) cost a second blurred layer: the Pixel's GPU then
        // went over its 8.3 ms in two runs of six (perfetto, 2026-10-28), so one group, at the mean.
        val split = if (REFLECTION_GROUPS > 1) sigmaSum / count else Float.MAX_VALUE
        for (g in (2 - REFLECTION_GROUPS)..1) {
            val group = reflectionGroups[g]
            // At half the screen's size: they are blurred, and a blur's cost goes with its area.
            val w = ceil(s.width * REFLECTION_SCALE).toInt().coerceAtLeast(1)
            val h = ceil(s.height * REFLECTION_SCALE).toInt().coerceAtLeast(1)
            group.setPosition(0, 0, w, h)
            val rc = group.beginRecording(w, h)
            rc.scale(REFLECTION_SCALE, REFLECTION_SCALE)
            var sum = 0f
            var n = 0
            // The softer (farther) group first, under the sharper.
            for (i in 0 until count) {
                val far = reflectionSigma[i] > split
                if (far != (g == 0)) continue
                rc.save()
                rc.concat(reflectionMatrix[i])
                rc.drawRenderNode(reflectionAt[i]!!)
                rc.restore()
                sum += reflectionSigma[i]
                n++
            }
            group.endRecording()
            if (n == 0) continue
            group.setRenderEffect(blurFor(sum / n * REFLECTION_SCALE))
            canvas.save()
            canvas.scale(1f / REFLECTION_SCALE, 1f / REFLECTION_SCALE)
            canvas.drawRenderNode(group)
            canvas.restore()
        }
        reflectionAt.fill(null, 0, count)
    }

    /**
     * Card 0's reflection in the floor while the pane turns into it (the draft reflects the pane's
     * mix of app and card): the card's body under the pane's mirrored quad, at the mix, blurred once.
     */
    private fun drawPaneCardReflection(canvas: Canvas, f: SpectacleFrame, mix: Float) {
        val s = scene
        val layer = f.cardLayers.getOrNull(0) ?: return
        val lw = if (layer.size.width > 0) layer.size.width.toFloat() else s.cw[0] * s.unit
        val lh = if (layer.size.height > 0) layer.size.height.toFloat() else s.ch[0] * s.unit
        if (lw <= 0f || lh <= 0f) return
        s.paneCorners(world, mirrorFloor = true)
        if (!projectQuad() || !mapFrom(lw, lh)) return
        val body = body(f, 0, layer, lw, lh)
        val iw = ceil(lw).toInt()
        val ih = ceil(lh).toInt()
        paneCardReflection.setPosition(0, 0, iw, ih)
        paneCardReflection.beginRecording(iw, ih).drawRenderNode(body)
        paneCardReflection.endRecording()
        paneCardReflection.setAlpha((0.16f * s.fx * s.reflectionsDial * s.paneAlpha * mix * glassShade(s)).coerceIn(0f, 1f))
        val perPixel = sqrt(lw * lh / max(projectedArea(), 1e-3f))
        val lambda = log2(perPixel)
        val lod = max(0f, lambda + PAGE_LOD + 2.2f)
        val sigma = 0.41f * sqrt(max(0f, pow4(lod) - pow4(max(0f, lambda)))) / max(perPixel, 1e-3f)
        val w = ceil(s.width * REFLECTION_SCALE).toInt().coerceAtLeast(1)
        val h = ceil(s.height * REFLECTION_SCALE).toInt().coerceAtLeast(1)
        paneCardReflectionGroup.setPosition(0, 0, w, h)
        val rc = paneCardReflectionGroup.beginRecording(w, h)
        rc.scale(REFLECTION_SCALE, REFLECTION_SCALE)
        rc.concat(matrix)
        rc.drawRenderNode(paneCardReflection)
        paneCardReflectionGroup.endRecording()
        paneCardReflectionGroup.setRenderEffect(blurFor(sigma * REFLECTION_SCALE))
        canvas.save()
        canvas.scale(1f / REFLECTION_SCALE, 1f / REFLECTION_SCALE)
        canvas.drawRenderNode(paneCardReflectionGroup)
        canvas.restore()
    }

    /**
     * The draft's glass light and haze at the centre of the quad in [world]: the ceiling lights'
     * gain (0.70 + 0.42 lights x lampAt) times what the haze leaves of it (fogged: 1 - 0.8 f).
     */
    private fun glassShade(s: CorridorScene): Float {
        val px = (world[0] + world[3] + world[6] + world[9]) / 4f
        val py = (world[1] + world[4] + world[7] + world[10]) / 4f
        val pz = (world[2] + world[5] + world[8] + world[11]) / 4f
        var lamp = 0f
        val k0 = kotlin.math.floor((px - 150f) / 1500f)
        for (j in -1..2) {
            val xk = 150f + (k0 + j) * 1500f + 750f
            val dx = max(0f, abs(px - xk) - 450f)
            val dz = pz - CorridorMotion.LAMP_Z
            lamp += 1f / (1f + (dx * dx + py * py + dz * dz) / (900f * 900f))
        }
        val light = 0.70f + 0.42f * s.lightsDial * lamp
        val ddx = px - s.cam[0]
        val ddy = py - s.cam[1]
        val ddz = pz - s.cam[2]
        val dist = sqrt(ddx * ddx + ddy * ddy + ddz * ddz)
        val fog = 1f - kotlin.math.exp(-max(0f, dist - 900f) / 5200f)
        return light * (1f - 0.8f * fog)
    }

    private fun drawCard(canvas: Canvas, f: SpectacleFrame, k: Int, mirror: Int, alpha: Float) {
        val s = scene
        if (!s.hasSlot[k] || alpha <= 0.002f) return
        val layer: GraphicsLayer = f.cardLayers.getOrNull(k) ?: return
        val lw = if (layer.size.width > 0) layer.size.width.toFloat() else s.cw[k] * s.unit
        val lh = if (layer.size.height > 0) layer.size.height.toFloat() else s.ch[k] * s.unit
        if (lw <= 0f || lh <= 0f) return
        s.cardCorners(k, 0f, 0f, s.lift, mirror, world)
        if (!projectQuad() || !mapFrom(lw, lh)) return
        val body = body(f, k, layer, lw, lh)
        val bias = if (mirror == 0) {
            s.fx * ((s.distance(s.cx[k] + s.cw[k] / 2f, s.cy[k] + s.ch[k] / 2f, 0f) - 1700f) / 1400f).coerceIn(0f, 1.6f)
        } else {
            2.2f
        }
        normal[0] = 0f; normal[1] = 0f; normal[2] = 1f
        val lit = cards[k]
        drawLit(canvas, lit, body, lw, lh, bias, rim = if (mirror == 0) 1f else 0f, rad = s.cardRadius * s.unit, alpha = alpha)
    }

    private fun body(f: SpectacleFrame, k: Int, layer: GraphicsLayer, lw: Float, lh: Float): RenderNode {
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
        }
        return body
    }

    /**
     * [body] (local size [lw] x [lh]) under [matrix], lit as glass at the world quad in [world]
     * (its local axes run TL to TR and TL to BL), softened by the draft's mip [bias].
     */
    private fun drawLit(canvas: Canvas, lit: Lit, body: RenderNode, lw: Float, lh: Float, bias: Float, rim: Float, rad: Float, alpha: Float) {
        val s = scene
        val iw = ceil(lw).toInt()
        val ih = ceil(lh).toInt()
        val now = SystemClock.uptimeMillis()
        if (now - lit.drawnAt > STALE_MILLIS || lit.body !== body || lit.w != iw || lit.h != ih) {
            lit.body = body
            lit.w = iw
            lit.h = ih
            lit.effect.setPosition(0, 0, iw, ih)
            lit.effect.beginRecording(iw, ih).drawRenderNode(body)
            lit.effect.endRecording()
            lit.layer.setPosition(0, 0, iw, ih)
            lit.layer.beginRecording(iw, ih).drawRenderNode(lit.effect)
            lit.layer.endRecording()
        }
        lit.drawnAt = now
        val area = projectedArea()
        val perPixel = sqrt(lw * lh / max(area, 1e-3f))
        // Depth softness, as the draft's mip bias over the plain draw (see TimeStackRenderer).
        val lambda = log2(perPixel)
        val base = max(0f, lambda)
        val lod = max(0f, lambda + PAGE_LOD + bias)
        val sigma = 0.41f * sqrt(max(0f, pow4(lod) - pow4(base)))
        val blur = blurFor(sigma)
        var effect: RenderEffect? = null
        if (s.fx > 0.0005f) {
            val p = CorridorPrograms.card
            p.setFloatUniform("uSize", lw, lh)
            p.setFloatUniform("uO", world[0], world[1], world[2])
            p.setFloatUniform("uAx", (world[3] - world[0]) / lw, (world[4] - world[1]) / lw, (world[5] - world[2]) / lw)
            p.setFloatUniform("uAy", (world[9] - world[0]) / lh, (world[10] - world[1]) / lh, (world[11] - world[2]) / lh)
            p.setFloatUniform("uN", normal[0], normal[1], normal[2])
            p.setFloatUniform("uC", s.cam[0], s.cam[1], s.cam[2])
            p.setFloatUniform("uFx", s.fx)
            p.setFloatUniform("uLights", s.lightsDial)
            p.setFloatUniform("uRim", rim)
            p.setFloatUniform("uRad", min(rad, min(lw, lh) / 2f))
            p.setFloatUniform("uAA", perPixel)
            p.setFloatUniform("uU", s.unit)
            effect = RenderEffect.createRuntimeShaderEffect(p, "content")
        }
        if (blur != null) effect = if (effect != null) RenderEffect.createChainEffect(effect, blur) else blur
        lit.effect.setRenderEffect(effect)
        lit.layer.setAlpha(alpha.coerceIn(0f, 1f))
        canvas.save()
        canvas.concat(matrix)
        canvas.drawRenderNode(lit.layer)
        canvas.restore()
    }

    // ---- over everything: the app's pane, the status icons ----

    fun over(scope: DrawScope, f: SpectacleFrame, fade: Float) {
        val canvas = scope.drawContext.canvas.nativeCanvas
        if (!canvas.isHardwareAccelerated) return
        val s = scene
        paneShown = false
        if (s.atRest || fade <= 0.002f) return
        val faded = fade < 0.998f
        if (faded) canvas.saveLayerAlpha(0f, 0f, s.width, s.height, (fade * 255f).roundToInt())
        bindApp(f)
        val pw = s.paneW * s.unit
        val ph = s.paneH * s.unit
        if (pw >= 1f && ph >= 1f && s.paneAlpha > 0.002f) {
            // The pane is drawn straight onto the screen with its glass as a paint over the app's
            // picture. Through a layer of its own (as the cards are), that layer changed size on
            // every frame while the pane shrank or grew, and the Pixel rebuilt it each time: 10 to
            // 53 ms frames at the start and at the end of a closing (perfetto, 2026-10-28).
            val mix = s.paneMix
            val rad = s.paneRad * s.unit
            s.paneNormal(normal)
            if (s.fx > 0.01f) {
                // Its reflection in the floor first, then its shadow on the wall as it comes to rest.
                if (s.reflectionsDial > 0f && mix < 0.998f) {
                    s.paneCorners(world, mirrorFloor = true)
                    if (projectQuad() && mapFrom(pw, ph)) {
                        drawPaneDirect(canvas, appSoftShader ?: appShader, pw, ph, rim = 0f, rad = rad, alpha = 0.16f * s.fx * s.reflectionsDial * s.paneAlpha * (1f - mix))
                    }
                }
                if (PANE_CARD_REFLECTION && s.reflectionsDial > 0f && mix > 0.002f) drawPaneCardReflection(canvas, f, mix)
                val sh = 0.42f * s.fx * CorridorMotion.smooth(0.55f, 1f, 1f - s.swing / CorridorMotion.HALF_TURN) * s.shadowsDial
                if (sh > 0.005f) drawShadow(canvas, 0, sh)
            }
            s.paneCorners(world, mirrorFloor = false)
            val projected = projectQuad()
            if (projected) {
                s.paneNormal(normal)
                // Card 0 under the app as the pane turns into it: c = app (1 - m) + card m. The card
                // keeps its own layer, at its own (fixed) size.
                val layer = f.cardLayers.getOrNull(0)
                if (mix > 0.002f && layer != null) {
                    val lw = if (layer.size.width > 0) layer.size.width.toFloat() else s.cw[0] * s.unit
                    val lh = if (layer.size.height > 0) layer.size.height.toFloat() else s.ch[0] * s.unit
                    if (lw > 0f && lh > 0f && mapFrom(lw, lh)) {
                        val body = body(f, 0, layer, lw, lh)
                        drawLit(canvas, pane, body, lw, lh, 0f, rim = s.paneRim, rad = rad * lw / pw, alpha = s.paneAlpha)
                    }
                }
                if (mapFrom(pw, ph) && mix < 0.998f && appBitmap != null) {
                    drawPaneDirect(canvas, appShader, pw, ph, rim = s.paneRim, rad = rad, alpha = s.paneAlpha * (1f - mix))
                }
            }
            if (projected && mapFrom(pw, ph)) {
                System.arraycopy(dst, 0, paneDst, 0, 8)
                paneShown = true
                if (s.paneMix < 1f) {
                    canvas.save()
                    canvas.concat(matrix)
                    pinStatusStrip(canvas, f, pw, ph, 1f - s.paneMix)
                    canvas.restore()
                }
            }
        }
        drawStatusIcons(canvas, f)
        if (faded) canvas.restore()
    }

    /**
     * The app's picture (through [content], the sharp one or the reflection's soft copy) cropped to
     * the pane under [matrix], lit as the cards' glass ([CorridorShaders.CARD]) with no layer.
     */
    private fun drawPaneDirect(canvas: Canvas, content: BitmapShader?, pw: Float, ph: Float, rim: Float, rad: Float, alpha: Float) {
        val bitmap = appBitmap ?: return
        if (content == null || alpha <= 0.002f) return
        val s = scene
        crop(bitmap)
        val soft = content !== appShader
        val sx = if (soft) (appSoft?.width ?: bitmap.width).toFloat() / bitmap.width else 1f
        val sy = if (soft) (appSoft?.height ?: bitmap.height).toFloat() / bitmap.height else 1f
        cropRect.set(cropRect.left * sx, cropRect.top * sy, cropRect.right * sx, cropRect.bottom * sy)
        paneRect.set(0f, 0f, pw, ph)
        appMatrix.setRectToRect(cropRect, paneRect, Matrix.ScaleToFit.FILL)
        content.setLocalMatrix(appMatrix)
        val r = min(rad, min(pw, ph) / 2f)
        if (s.fx > 0.0005f) {
            val p = CorridorPrograms.cardDirect
            p.setInputShader("content", content)
            p.setFloatUniform("uSize", pw, ph)
            p.setFloatUniform("uO", world[0], world[1], world[2])
            p.setFloatUniform("uAx", (world[3] - world[0]) / pw, (world[4] - world[1]) / pw, (world[5] - world[2]) / pw)
            p.setFloatUniform("uAy", (world[9] - world[0]) / ph, (world[10] - world[1]) / ph, (world[11] - world[2]) / ph)
            p.setFloatUniform("uN", normal[0], normal[1], normal[2])
            p.setFloatUniform("uC", s.cam[0], s.cam[1], s.cam[2])
            p.setFloatUniform("uFx", s.fx)
            p.setFloatUniform("uLights", s.lightsDial)
            p.setFloatUniform("uRim", rim)
            p.setFloatUniform("uRad", r)
            p.setFloatUniform("uAA", sqrt(pw * ph / max(projectedArea(), 1e-3f)))
            p.setFloatUniform("uU", s.unit)
            directPaint.shader = p
        } else {
            directPaint.shader = content
        }
        directPaint.alpha = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
        canvas.save()
        canvas.concat(matrix)
        canvas.drawRoundRect(0f, 0f, pw, ph, r, r, directPaint)
        canvas.restore()
    }

    /** The app cropped to the pane's shape, about its middle (the draft's appUv), into [cropRect]. */
    private fun crop(bitmap: Bitmap) {
        val s = scene
        val bw = bitmap.width.toFloat()
        val bh = bitmap.height.toFloat()
        val ch = min(bh, bw * s.paneH / max(s.paneW, 1e-3f))
        cropRect.set(0f, bh / 2f - ch / 2f, bw, bh / 2f + ch / 2f)
    }

    /**
     * The app's own status strip, drawn into the top of its picture, does not travel with the pane
     * (as Time stack's): over the strip's part of the pane its ground is laid, and the icons are
     * drawn where they are on the screen, seen only through that part. The canvas is in the pane's
     * local px (its homography is [matrix]).
     */
    private fun pinStatusStrip(canvas: Canvas, f: SpectacleFrame, w: Float, h: Float, alpha: Float) {
        val bitmap = appBitmap ?: return
        val shader = appShader ?: return
        val strip = f.statusBarPx
        val picH = bitmap.height.toFloat()
        if (strip < 2f || picH <= 0f || f.appRect.height <= 0f) return
        crop(bitmap)
        val top = cropRect.top
        val span = cropRect.height()
        if (span <= 0f || strip <= top) return
        val band = min(h, (strip - top) / span * h)
        if (band <= 0.01f) return
        val s = scene
        val rad = min(s.paneRad * s.unit, min(w, h) / 2f)
        appPaint.alpha = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
        canvas.save()
        canvas.clipRect(0f, 0f, w, band)
        roundPath.rewind()
        roundPath.addRoundRect(0f, 0f, w, h, rad, rad, Path.Direction.CW)
        canvas.clipPath(roundPath)
        // Its ground: the strip as it was before the icons went in (Home's wallpaper, the app's
        // own top); without one, two rows from the strip's bottom stretched over the band.
        appPaint.shader = shader
        if (!drawStripGround(canvas, f, top, w, h, band, rad, alpha)) {
            cropRect.set(0f, strip - 3f, bitmap.width.toFloat(), strip - 1f)
            paneRect.set(0f, 0f, w, band)
            appMatrix.setRectToRect(cropRect, paneRect, Matrix.ScaleToFit.FILL)
            shader.setLocalMatrix(appMatrix)
            canvas.drawRect(0f, 0f, w, band, appPaint)
        }
        // The icons where they are on the screen, through the band.
        if (matrix.invert(inverse)) {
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

    /**
     * Visual Recents' own status icons (see-through ground) over the hallway, as the draft draws its
     * status bar over everything; not over the pane, which carries the app's own strip.
     */
    private fun drawStatusIcons(canvas: Canvas, f: SpectacleFrame) {
        val icons = f.statusIcons?.asAndroidBitmap()?.takeIf { !it.isRecycled } ?: return
        val s = scene
        canvas.save()
        if (paneShown) {
            panePath.rewind()
            panePath.moveTo(paneDst[0], paneDst[1])
            panePath.lineTo(paneDst[2], paneDst[3])
            panePath.lineTo(paneDst[4], paneDst[5])
            panePath.lineTo(paneDst[6], paneDst[7])
            panePath.close()
            canvas.clipOutPath(panePath)
        }
        stripSrc.set(0, 0, icons.width, icons.height)
        stripDst.set(0f, 0f, s.width, icons.height.toFloat())
        canvas.drawBitmap(icons, stripSrc, stripDst, iconPaint)
        canvas.restore()
    }

    /**
     * The header pills' and Clear all's homography this moment, in frame px: they hang on the wall
     * (half the cards' lift off it) and are seen by the same camera.
     */
    fun chromeMatrix(out: Matrix): Boolean {
        val s = scene
        if (s.atRest) return false
        val z = s.lift * 0.5f
        val w = s.width / s.unit
        val h = s.height / s.unit
        if (!s.project(0f, 0f, z, dst, 0) || !s.project(w, 0f, z, dst, 2) ||
            !s.project(w, h, z, dst, 4) || !s.project(0f, h, z, dst, 6)
        ) {
            return false
        }
        src[0] = 0f; src[1] = 0f; src[2] = s.width; src[3] = 0f; src[4] = s.width; src[5] = s.height; src[6] = 0f; src[7] = s.height
        return out.setPolyToPoly(src, 0, dst, 0, 4)
    }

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

    companion object {
        /**
         * Rohit judged the draft on his Pixel, where the page draws it 822 px wide (411 dp at the
         * page's DPR cap of 2) and the screen shows it at 1080: its mip levels are this much
         * softer than a full-size render's.
         */
        val PAGE_LOD = log2(1080f / 822f)
        /** The reflections' layers are drawn at this fraction of the screen's size, then scaled up. */
        private const val REFLECTION_SCALE = 0.5f
        /** Card 0's reflection while the pane turns into it: one more blurred layer then. */
        private const val PANE_CARD_REFLECTION = true
        /** How many blur groups the reflections are split into (2: near and far). */
        private const val REFLECTION_GROUPS = 2
        private val softWorker = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "Corridor reflection").apply { isDaemon = true } }
        private const val BLUR_STEPS = 120
        private const val STALE_MILLIS = 40L

        fun log2(x: Float): Float = (ln(x.toDouble()) / ln(2.0)).toFloat()
        private fun pow4(x: Float): Float = Math.pow(4.0, x.toDouble()).toFloat()
    }
}
