package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import java.util.concurrent.Executors

/**
 * Glass swell's one full-screen program (the draft's fragment shader, lens.js:19-121), run as a
 * RenderEffect over everything Visual Recents draws. Its input `grid` is that content as drawn this
 * frame (backdrop, posed cards, pills, shadows); `app0` is the app you were in, `atlas` the same
 * picture at six levels of blur (each a box average of 2^k x 2^k pixels: what the draft's mip
 * levels were, read the same way, two neighbouring levels mixed by the fraction of the level).
 *
 * Coordinates: the program receives window pixels and works in the draft's units (1080 across,
 * [GlassSwellModel]), mirrored when the swipe came from the left edge so the drop always leaves the
 * draft's right edge. Colour is premultiplied throughout: where the grid is see-through (the system
 * blur behind the window, or a backdrop fading out) the glass is see-through too.
 *
 * AGSL changes from the draft's GLSL: textureLod becomes the level mix above (and a small disc of
 * taps for the grid, which has no levels: it is only read blurred in the band where the app
 * dissolves into it, at most about 4 draft px); the draft's levels were of its 822 px wide canvas,
 * so a level here is that much coarser (uAppLod and uGridLod carry it, with each screen's own
 * pixel size); exp(-pow(v, 2)) becomes exp(-sq(v)) (pow of a negative base is NaN); the bend, the
 * push outside the rim, the colour split and the fold blur take the Bend dial; nothing samples
 * outside the window. Not in the draft: the status bar's band is read unbent (the draft drew the
 * status icons over everything), and a closing that goes away mid-opening fades it out (uGone).
 */
internal const val GLASS_SWELL_AGSL = """
uniform shader grid;
uniform shader app0;
uniform shader atlas;

uniform float2 uSizePx;
uniform float uU;
uniform float uMirror;
uniform float2 uC;
uniform float uR;
uniform float uW;
uniform float4 uShape;
uniform float2 uShapeA;
uniform float uK;
uniform float uMag;
uniform float uConv;
uniform float uPush;
uniform float uPushL;
uniform float uAO;
uniform float uDark;
uniform float uLod;
uniform float uSpec;
uniform float uTint;
uniform float uRefl;
uniform float3 uReflB;
uniform float uCaus;
uniform float uBead;
uniform float uAA;
uniform float uOn;
uniform float uNs;
uniform float uWLead;
uniform float uFold;
uniform float uSplit;
uniform float2 uLdir;
uniform float3 uHalf;
uniform float2 uSbar;
uniform float2 uBar;
uniform float uAppLod;
uniform float uGridLod;
uniform float uHasBlur;
uniform float uNoApp;
uniform float uGone;
// The app picture's place in the window (left, top, 1/width, 1/height) and its pixel's size there.
uniform float4 uAppMap;
uniform float uAppPx;
// Each blurred level's place in the atlas (x, y, width, height), in atlas pixels.
uniform float4 uLv1;
uniform float4 uLv2;
uniform float4 uLv3;
uniform float4 uLv4;
uniform float4 uLv5;
uniform float4 uLv6;

const float CAP = 0.975;

float sq(float v) { return v * v; }

float2 toPx(float2 q) {
    float2 p = q * uU;
    if (uMirror > 0.5) p.x = uSizePx.x - p.x;
    return clamp(p, float2(0.5), uSizePx - float2(0.5));
}

// A blur level asked in the draft's units, as a level of a picture whose own pixels are [off]
// levels finer: a blur of 2^lod draft units is lod + off levels there, but lod 0 is a sharp read
// on any screen, so the offset comes in over the first level.
float levelFor(float lod, float off) {
    return lod + off * clamp(lod, 0.0, 1.0);
}

float4 ringAt(float2 p, float r) {
    float4 s = float4(0.0);
    float2 o = float2(r, 0.0);
    for (int i = 0; i < 8; i++) {
        s += float4(grid.eval(clamp(p + o, float2(0.5), uSizePx - float2(0.5))));
        o = float2(o.x * 0.70710678 - o.y * 0.70710678, o.x * 0.70710678 + o.y * 0.70710678);
    }
    return s * 0.125;
}

// The live grid has no mip levels: a sharp read, or a small disc of taps about the size the
// draft's level would have blurred it (it is only read blurred where the app dissolves into it,
// and through the whole rim when there is no app picture: two rings then).
float4 gridAt(float2 q, float lod) {
    float2 p = toPx(q);
    float4 c = float4(grid.eval(p));
    float l = max(levelFor(lod, uGridLod), 0.0);
    if (l < 0.25) return c;
    float r = 0.75 * exp2(min(l, 4.5));
    float4 s = 0.2 * c + 0.8 * ringAt(p, r);
    if (l > 2.0) s = mix(s, 0.2 * c + 0.4 * ringAt(p, 0.5 * r) + 0.4 * ringAt(p, r), smoothstep(2.0, 3.0, l));
    return mix(c, s, smoothstep(0.25, 0.75, l));
}

// A blurred level of the app at window pixel p: its place in the atlas, kept inside its own cell.
float4 levelAt(float4 L, float2 p) {
    float2 c = (p - uAppMap.xy) * uAppMap.zw * L.zw;
    return float4(atlas.eval(L.xy + clamp(c, float2(0.5), L.zw - float2(0.5))));
}

float4 appLevel(float k, float2 p) {
    if (k < 0.5) return float4(app0.eval(p));
    if (k < 1.5) return levelAt(uLv1, p);
    if (k < 2.5) return levelAt(uLv2, p);
    if (k < 3.5) return levelAt(uLv3, p);
    if (k < 4.5) return levelAt(uLv4, p);
    if (k < 5.5) return levelAt(uLv5, p);
    return levelAt(uLv6, p);
}

float4 appRing(float2 p, float r) {
    float4 s = float4(0.0);
    float2 o = float2(r, 0.0);
    for (int i = 0; i < 8; i++) {
        s += float4(app0.eval(p + o));
        o = float2(o.x * 0.70710678 - o.y * 0.70710678, o.x * 0.70710678 + o.y * 0.70710678);
    }
    return s * 0.125;
}

// The app at a blur level (the draft's textureLod): two neighbouring levels, mixed. Premultiplied
// as drawn: where the picture is see-through, so is this. Until the levels are made (the first
// frames of a show) the sharp picture is read through a disc of taps instead, so a squeezed fold
// is soft from the first frame, never speckled.
float4 appAt(float2 q, float lod) {
    if (uNoApp > 0.5) return gridAt(q, min(lod, 4.5));
    float2 p = toPx(q);
    float l = clamp(levelFor(lod, uAppLod), 0.0, 6.0);
    float4 c = float4(0.0);
    if (uHasBlur > 0.0) {
        float k = floor(l);
        float f = l - k;
        c = appLevel(k, p);
        if (f > 0.002) c = mix(c, appLevel(k + 1.0, p), f);
    }
    if (uHasBlur < 1.0) {
        float4 d = float4(app0.eval(p));
        if (l >= 0.25) {
            float r = 0.75 * exp2(min(l, 4.5)) * uAppPx;
            float4 s = 0.2 * d + 0.8 * appRing(p, r);
            if (l > 2.0) s = mix(s, 0.2 * d + 0.4 * appRing(p, 0.5 * r) + 0.4 * appRing(p, r), smoothstep(2.0, 3.0, l));
            d = mix(d, s, smoothstep(0.25, 0.75, l));
        }
        c = mix(d, c, uHasBlur);
    }
    return c;
}

// The outline in polar form around uC: radius at angle th (x) and its derivative (y). A bulge on
// the leading side and two wobble modes (an oval and a three-lobe).
float2 shapeR(float th) {
    float a = th - uShape.y;
    float cl = 0.5 + 0.5 * cos(a);
    float r = 1.0 + uShape.x * cl * cl * cl + uShape.z * cos(2.0 * (th - uShapeA.x)) + uShape.w * cos(3.0 * (th - uShapeA.y));
    float dr = -1.5 * uShape.x * cl * cl * sin(a) - 2.0 * uShape.z * sin(2.0 * (th - uShapeA.x)) - 3.0 * uShape.w * sin(3.0 * (th - uShapeA.y));
    return uR * float2(r, dr);
}

// Signed distance to the outline (< 0 inside) and its outward normal.
float3 geo(float2 p) {
    float2 v = p - uC;
    float r = max(length(v), 1e-3);
    float2 er = v / r;
    float2 et = float2(-er.y, er.x);
    float2 s = shapeR(atan(er.y, er.x));
    float2 g = er - (s.y / r) * et;
    float gl = length(g);
    return float3((r - s.x) / gl, g / gl);
}

// The rim is fatter on the leading side (the liquid piles up where it is pushed).
float rimW(float2 n) {
    return max(min(uW, uR * 0.85) * (1.0 + uWLead * dot(n, float2(cos(uShape.y), sin(uShape.y)))), 1e-3);
}

// Where a point looks through the glass (xy) and how soft that read is (z, a blur level).
float3 refractTo(float2 p, float3 G) {
    float w = rimW(G.yz);
    float x = clamp(1.0 + G.x / w, 0.0, 1.0);
    float k = max(1.0 - CAP * x * x, 1e-4);
    float D = uK * x / sqrt(k) / 8.2;
    float dD = uK / (8.2 * w) * pow(k, -1.5);
    float squeeze = abs(1.0 - dD) / uMag;
    float lod = min(max(0.0, log2(max(squeeze, 1e-3))) + uFold * (1.6 * smoothstep(0.72, 1.0, x) + 1.6 * smoothstep(0.85, 1.0, x)), 5.5);
    return float3(uC + (p - uC) / uMag - G.yz * D, lod);
}

// Under the glass: the outer rim still shows the app (drawn into the glass); toward the flat top
// it dissolves into the grid through a soft, blurred band.
float4 surf(float3 q, float g) {
    float melt = 4.0 * g * (1.0 - g);
    if (g > 0.999) return gridAt(q.xy, q.z + 2.2 * melt);
    float4 ac = appAt(q.xy, q.z + 2.2 * melt + 0.8 * (1.0 - g));
    if (g < 0.001) return ac;
    return mix(ac, gridAt(q.xy, q.z + 2.2 * melt), g);
}

half4 main(float2 fragCoord) {
    float2 p = float2(uMirror > 0.5 ? uSizePx.x - fragCoord.x : fragCoord.x, fragCoord.y) / uU;
    if (uOn < 0.5) {
        float4 app = appAt(p, 0.0);
        if (uGone > 0.0) app = mix(app, gridAt(p, 0.0), uGone);
        return half4(app);
    }
    float3 G = geo(p);
    float d = G.x;
    float2 n = G.yz;
    float w = rimW(n);
    float x = clamp(1.0 + d / w, 0.0, 1.0);
    float a = 1.0 - smoothstep(-uAA, uAA, d);
    // The status bar is read unbent, as the draft drew the status icons over everything: the app's
    // own icons hand over to Recents' keyed ones where the app has turned into the grid, while the
    // glass's light and shade carry on across it. The hand-over to the bent app is a narrow edge
    // at the bar's bottom (uBar), where an app's bar is a plain colour.
    float band = 1.0 - smoothstep(uBar.x, uBar.y, p.y);
    float4 lens = float4(0.0);
    if (a > 0.0) {
        float qs = x / sqrt(max(1.0 - CAP * x * x, 1e-4));
        float g = (1.0 - smoothstep(0.46, 0.66, x)) * smoothstep(uConv, uConv + 170.0, -d);
        float cs = uSplit * 1.6 * smoothstep(0.7, 0.98, x);
        if (cs > 0.01) {
            float2 pr = p + n * cs;
            float2 pb = p - n * cs * 1.2;
            float4 cg = surf(refractTo(p, G), g);
            lens = float4(surf(refractTo(pr, geo(pr)), g).r, cg.g, surf(refractTo(pb, geo(pb)), g).b, cg.a);
        } else {
            lens = surf(refractTo(p, G), g);
        }
        if (band > 0.0) lens = mix(lens, mix(appAt(p, 0.0), gridAt(p, 0.0), g), band);
        float3 c = lens.rgb;
        float facing = dot(n, uLdir);
        float fw = sq(max(facing, 0.0));
        float lum = dot(c, float3(0.3, 0.55, 0.15));
        float sbar = smoothstep(uSbar.x, uSbar.y, p.y);
        // A thick lip: the glass absorbs a little across its rounded edge, more away from the light.
        c *= 1.0 - (0.07 + 0.07 * (0.5 - 0.5 * facing)) * smoothstep(0.25, 0.7, x) * (1.0 - smoothstep(0.9, 1.0, x));
        // The inner bevel gathers light where the rim meets the flat top.
        float bev = exp(-sq((x - 0.13) / 0.05));
        c *= 1.0 + uCaus * bev * (0.5 + 0.5 * fw);
        c += uCaus * bev * 0.02 * float3(0.85, 0.92, 1.0) * sbar;
        // Light leaving the glass on the far inner rim gives the lip its thickness.
        float sec = sq(max(-facing, 0.0)) * exp(-sq((x - 0.86) / 0.07));
        c *= 1.0 + 0.28 * sec * uSpec;
        c += 0.04 * sec * uSpec * float3(0.9, 0.95, 1.0) * sbar;
        // The small bead has a body of its own: lighter at the top, deeper below, a lit lower rim.
        float vy = clamp((p.y - uC.y) / max(uR, 1.0), -1.0, 1.0);
        c *= 1.0 - uBead * 0.10 * vy;
        float low = pow(max(-facing, 0.0), 1.5) * smoothstep(0.5, 0.88, x) * (1.0 - smoothstep(0.95, 1.0, x));
        c += uBead * low * 0.14 * float3(0.85, 0.93, 1.0);
        // The glass body: a cool tint and a broad soft reflection that slides across as it moves.
        c = mix(c, c * float3(0.93, 0.97, 1.05) + float3(0.0, 0.006, 0.02), clamp(uTint + 0.6 * uBead, 0.0, 1.0));
        float rb = dot(p - uC, uReflB.xy) - uReflB.z;
        float bw = 0.09 * uR + 40.0;
        float refl = uRefl * (smoothstep(-bw, -0.35 * bw, rb) * (1.0 - smoothstep(0.35 * bw, bw, rb))
            + 0.55 * smoothstep(-0.2 * bw, 0.0, rb - 1.7 * bw) * (1.0 - smoothstep(0.0, 0.2 * bw, rb - 1.7 * bw)));
        float rk = refl * (1.0 - 0.7 * x) * (0.4 + 0.6 * sbar) * (1.0 - 0.5 * smoothstep(0.3, 0.8, lum));
        float al = mix(lens.a, 1.0, rk);
        c = mix(c, float3(0.80, 0.87, 1.0), rk);
        // Specular: a narrow soft-clipped line on the lit side only, gentler over bright detail.
        float3 N = normalize(float3(n * qs * uNs, 1.0));
        float sraw = pow(max(dot(N, uHalf), 0.0), 1400.0) * smoothstep(0.0, 0.1, x);
        float spec = (1.0 - exp(-2.0 * sraw)) * fw * (1.0 - 0.8 * smoothstep(0.3, 0.8, lum));
        float edge = pow(x, 16.0) * (0.07 + 0.24 * fw + 0.04 * max(-facing, 0.0));
        c += uSpec * sbar * (spec * 0.78 * float3(1.0, 0.98, 0.95) + edge * float3(0.85, 0.9, 1.0));
        lens = float4(c, max(al, max(c.r, max(c.g, c.b))));
    }
    float4 outside = float4(0.0);
    if (a < 1.0) {
        // Outside: the app squeezed away from the rim, a contact shadow, a little depth.
        float od = max(d, 0.0);
        float M = uPush * exp(-od / uPushL);
        outside = appAt(p - n * M, uLod * (0.45 + 0.55 * exp(-od / 500.0)));
        if (band > 0.0) outside = mix(outside, appAt(p, 0.0), band);
        outside.rgb *= 1.0 - uDark * (0.6 + 0.4 * exp(-od / 600.0));
        outside.rgb *= 1.0 - uAO * mix(0.5, 1.0, smoothstep(150.0, 700.0, p.y)) * exp(-od / 55.0);
    }
    float4 col = mix(outside, lens, a);
    // A closing that goes away while the drop is still spreading: it fades into Recents.
    if (uGone > 0.0) col = mix(col, gridAt(p, 0.0), uGone);
    return half4(col);
}
"""

/**
 * Makes the six blurred levels into one atlas in one GPU pass: level k (1 to 6) is the picture
 * shrunk 2^k times, each of its pixels the average of the 2^k x 2^k block under it (what a mip
 * level is), read as bilinear taps that each average 2 x 2 pixels (at most 32 x 32 of them).
 */
internal const val GLASS_SWELL_LEVELS_AGSL = """
uniform shader src;
uniform float2 uOrigin;
uniform float2 uStep;
uniform float uTaps;
uniform float2 uSrcMax;

half4 main(float2 xy) {
    float2 base = floor(xy - uOrigin) * uStep;
    float2 stride = uStep / uTaps;
    float4 s = float4(0.0);
    for (int j = 0; j < 32; j++) {
        if (float(j) >= uTaps) break;
        for (int i = 0; i < 32; i++) {
            if (float(i) >= uTaps) break;
            float2 at = min(base + (float2(float(i), float(j)) + 0.5) * stride, uSrcMax);
            s += float4(src.eval(at));
        }
    }
    return half4(s / (uTaps * uTaps));
}
"""

/**
 * The app picture's six blurred levels, in one atlas made by one GPU render
 * ([GLASS_SWELL_LEVELS_AGSL]): nothing is read back to the CPU, and the RenderThread renders once
 * (a render of its own: each `createBitmap(Picture, HARDWARE)` is a whole frame on a new surface,
 * so six of them, one per level, took 429 ms on the emulator). The drawing is recorded on the
 * caller's (main) thread, so the worker never touches the picture itself, which the overlay
 * recycles as it closes; the worker only renders the recording. Until the atlas is ready the
 * program reads the sharp picture through a disc of taps, then the levels fade in over
 * [FADE_MILLIS]. Main thread only, apart from the worker's rendering.
 */
internal class GlassSwellLevels {
    /** The levels: one hardware bitmap, and each level's cell in it (x, y, width, height; 6 x 4). */
    class Made(val atlas: Bitmap, val cells: FloatArray)

    private var source: Bitmap? = null
    private var made: Made? = null
    private var readyAt = 0L
    @Volatile private var job = 0

    /** The levels, once made for the current picture; null before. */
    val levels: Made? get() = made

    /** 0 to 1: how far the blurred levels have faded in. */
    fun fade(now: Long = SystemClock.uptimeMillis()): Float {
        if (made == null) return 0f
        return ((now - readyAt).toFloat() / FADE_MILLIS).coerceIn(0f, 1f)
    }

    /** Starts making the levels for [bitmap] on the worker (nothing when they are under way or made). */
    fun start(bitmap: Bitmap) {
        if (bitmap === source) return
        clear()
        source = bitmap
        // Only the program reads them (Android 13+); a picture too small to halve needs none.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (bitmap.isRecycled || bitmap.width < 2 || bitmap.height < 2) return
        val mine = ++job
        val startedAt = SystemClock.uptimeMillis()
        val cells = FloatArray(LEVELS * 4)
        val recorded = runCatching { record(bitmap, cells) }
            .onFailure { Log.w(TAG, "Could not record the app picture's levels: it is read through taps", it) }
            .getOrNull() ?: return
        WORKER.execute {
            val atlas = runCatching {
                if (mine != job) {
                    null
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    Bitmap.createBitmap(recorded.picture, recorded.width, recorded.height, Bitmap.Config.HARDWARE)
                } else {
                    null
                }
            }.onFailure { Log.w(TAG, "Could not render the app picture's levels: it is read through taps", it) }
                .getOrNull()
            main.post {
                if (mine != job) {
                    atlas?.recycle()
                    return@post
                }
                if (atlas == null) return@post
                made = Made(atlas, cells)
                readyAt = SystemClock.uptimeMillis()
                Log.d(TAG, "Blurred levels of the ${bitmap.width}x${bitmap.height} picture made on the GPU in ${readyAt - startedAt}ms (atlas ${atlas.width}x${atlas.height})")
            }
        }
    }

    /** Forgets the picture and frees its levels (any still being made are dropped as they finish). */
    fun clear() {
        job++
        source = null
        made?.atlas?.recycle()
        made = null
    }

    private class Recording(val picture: Picture, val width: Int, val height: Int)

    /**
     * Records the six levels of [bitmap] into one picture: level 1 at the top left, the others in a
     * column to its right, [PAD] pixels apart. Fills [cells]. Main thread (the program is shared).
     */
    private fun record(bitmap: Bitmap, cells: FloatArray): Recording? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val program = levelsProgram() ?: return null
        var w = bitmap.width
        var h = bitmap.height
        var columnX = 0
        var columnY = 0
        var width = 0
        var height = 0
        for (k in 0 until LEVELS) {
            w = (w / 2).coerceAtLeast(1)
            h = (h / 2).coerceAtLeast(1)
            val x: Int
            val y: Int
            if (k == 0) {
                x = 0
                y = 0
                columnX = w + PAD
            } else {
                x = columnX
                y = columnY
                columnY += h + PAD
            }
            cells[k * 4] = x.toFloat()
            cells[k * 4 + 1] = y.toFloat()
            cells[k * 4 + 2] = w.toFloat()
            cells[k * 4 + 3] = h.toFloat()
            width = maxOf(width, x + w)
            height = maxOf(height, y + h)
        }
        val src = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        }
        program.setInputShader("src", src)
        program.setFloatUniform("uSrcMax", bitmap.width - 0.5f, bitmap.height - 0.5f)
        val picture = Picture()
        val canvas = picture.beginRecording(width, height)
        val paint = Paint()
        for (k in 0 until LEVELS) {
            val x = cells[k * 4]
            val y = cells[k * 4 + 1]
            val cw = cells[k * 4 + 2]
            val ch = cells[k * 4 + 3]
            val stepX = bitmap.width / cw
            val stepY = bitmap.height / ch
            program.setFloatUniform("uOrigin", x, y)
            program.setFloatUniform("uStep", stepX, stepY)
            program.setFloatUniform("uTaps", kotlin.math.ceil(maxOf(stepX, stepY) / 2f).coerceIn(1f, 32f))
            // Each draw keeps the program as it is now (a fresh native shader after every change).
            paint.shader = program
            canvas.drawRect(x, y, x + cw, y + ch, paint)
        }
        picture.endRecording()
        // The recording holds the picture now; the shared program lets go of it.
        program.setInputShader("src", blank())
        return Recording(picture, width, height)
    }

    companion object {
        private const val TAG = "GlassSwell"
        const val FADE_MILLIS = 90L
        const val LEVELS = 6
        private const val PAD = 2
        private val WORKER = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "glass-swell-levels").apply { isDaemon = true }
        }
        private val main by lazy { Handler(Looper.getMainLooper()) }
        // Compiled once, on Glass swell's worker ahead of a show (warm) or else on first use.
        private val program = lazy {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                null
            } else {
                runCatching { RuntimeShader(GLASS_SWELL_LEVELS_AGSL) }
                    .onFailure { Log.w(TAG, "The levels' program did not compile: the app is read through taps", it) }
                    .getOrNull()
            }
        }
        private var blankShader: Shader? = null

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        private fun levelsProgram(): RuntimeShader? = program.value

        /** Any thread: compiles the levels' program now so the first opening does not. */
        fun warm() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) program.value
        }

        private fun blank(): Shader = blankShader ?: BitmapShader(
            createBitmap(1, 1),
            Shader.TileMode.CLAMP,
            Shader.TileMode.CLAMP,
        ).also { blankShader = it }
    }
}
