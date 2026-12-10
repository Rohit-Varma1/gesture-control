package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Homecoming over the whole screen (round 3, marked Build on 2026-11-10 in its whole-screen
 * draft, work/unlock-round4): the glass over Home pulls back from the edges into the fingerprint
 * and gathers into one wobbling drop, which splits into a drop for every app; each flies to its
 * icon, lands on it as a lens that magnifies it, rings once and soaks in.
 *
 * Ported from the draft: the same targets, arcs, wobble, landing spring and metaball program. The
 * targets are a typical Home (four rows of five icons and two widgets, measured on a
 * Pixel), placed as fractions of the screen; another layout gets drops in those places.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockHomecoming(private val width: Int, private val height: Int) {
    private class Target(val x: Float, val y: Float, val rx: Float, val ry: Float, val r: Float) {
        var dist = 0f; var launch = 0f; var flight = 0f; var bulge = 0f; var phase = 0f
    }

    private val asp = width.toFloat() / height
    private val fpx = 0.5f * asp
    private val fpy = 0.893f
    private val targets = ArrayList<Target>()
    private val program = RuntimeShader(HOMECOMING_AGSL)
    private val paint = Paint()
    private val dp = FloatArray(96)
    private val dq = FloatArray(96)
    private val rp = FloatArray(96)
    private var shotShader: BitmapShader? = null
    private var shotFor: Bitmap? = null

    init {
        // A Home layout as the draft measured it (540 x 1205): icon columns and rows, then the widgets.
        val cols = floatArrayOf(70f, 170f, 270f, 370f, 470f)
        for (y in floatArrayOf(560f, 700f, 840f, 980f)) for (x in cols) targets += Target(x / 540f * asp, y / 1205f, 0.042f, 0.042f, 0.021f)
        targets += Target(120f / 540f * asp, 380f / 1205f, 0.094f, 0.122f, 0.036f)
        targets += Target(370f / 540f * asp, 380f / 1205f, 0.142f, 0.122f, 0.042f)
        var seed = 5L
        fun r(): Float { seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL; return seed / 4294967296f }
        for (d in targets) {
            val dx = d.x - fpx
            val dy = d.y - fpy
            d.dist = hypot(dx, dy)
            d.launch = 0.36f + 0.12f * r() * 0.6f + ((atan2(dy, dx) + PI.toFloat()) / (2f * PI.toFloat())) * 0.06f
            d.flight = 0.24f + 0.42f * d.dist
            d.bulge = (r() - 0.5f) * 0.12f + (if (dx > 0) 0.05f else -0.05f)
            d.phase = r() * 6f
        }
    }

    fun matches(w: Int, h: Int) = w == width && h == height

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    fun draw(canvas: Canvas, shot: Bitmap, t: Float, strength: Float, originX: Float, originY: Float, topCut: Float) {
        if (shot !== shotFor) {
            shotFor = shot
            shotShader = BitmapShader(shot, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        }
        val camera = 2.4f
        val soak = 1f - smooth(1.15f, 1.6f, t)
        for ((i, d) in targets.withIndex()) {
            val o = i * 4
            val tau = t - d.launch
            rp[o] = d.x; rp[o + 1] = d.y; rp[o + 2] = -1f; rp[o + 3] = 0f
            if (tau <= 0f) {
                dp[o] = fpx; dp[o + 1] = fpy; dp[o + 2] = 0f; dp[o + 3] = 0f
                dq[o] = 0f; dq[o + 1] = 0f; dq[o + 2] = 0f; dq[o + 3] = 0f
                continue
            }
            val u = tau / d.flight
            if (u < 1f) {
                // flight: a ballistic arc that rises toward the viewer
                val sx = fpx + (d.x - fpx) * u
                val sy = fpy + (d.y - fpy) * u
                val px = -(d.y - fpy) / d.dist
                val py = (d.x - fpx) / d.dist
                val b = d.bulge * 4 * u * (1 - u) * d.dist
                val z = 0.55f * d.dist * 4 * u * (1 - u)
                val k = camera / (camera - z)
                dp[o] = asp / 2 + (sx + px * b - asp / 2) * k
                dp[o + 1] = 0.5f + (sy + py * b - 0.5f) * k
                dp[o + 2] = d.r * k * smooth(0f, 0.12f, tau)
                dp[o + 3] = 0.18f * exp(-tau * 5) * sin(tau * 40 + d.phase)
                dq[o] = 0f; dq[o + 1] = 0f; dq[o + 2] = 0f; dq[o + 3] = 0f
            } else {
                // landed: a lens that splats out, rings once and settles, then soaks in
                val tl = tau - d.flight
                val spring = 1 + 0.38f * exp(-tl * 7) * cos(tl * 24)
                val grow = smooth(0f, 0.08f, tl)
                dp[o] = d.x; dp[o + 1] = d.y; dp[o + 2] = 0f; dp[o + 3] = 0f
                dq[o] = 1f
                dq[o + 1] = (d.r + (d.rx - d.r) * grow) * spring
                dq[o + 2] = (d.r + (d.ry - d.r) * grow) * spring
                dq[o + 3] = (d.r + (0.0085f - d.r) * smooth(0f, 0.1f, tl)) * soak
                rp[o + 2] = d.launch + d.flight; rp[o + 3] = if (d.r > 0.03f) 1.6f else 1f
            }
        }
        val film = if (t < 0.32f) 1f else 0f
        val blobR = if (t < 0.27f) 0f else 0.072f * smooth(0.27f, 0.33f, t) * (1 - smooth(0.42f, 0.66f, t))
        val blobW = if (t > 0.3f) 0.14f * exp(-(t - 0.3f) * 6) * sin((t - 0.3f) * 34) else 0f
        program.setInputShader("uShot", shotShader!!)
        program.setFloatUniform("uScreen", width.toFloat(), height.toFloat())
        program.setFloatUniform("uOrigin", originX, originY)
        program.setFloatUniform("uTopCut", topCut)
        program.setFloatUniform("uT", t)
        program.setFloatUniform("uStrength", strength)
        program.setFloatUniform("uDp", dp)
        program.setFloatUniform("uDq", dq)
        program.setFloatUniform("uRp", rp)
        program.setFloatUniform("uNd", targets.size.toFloat())
        program.setFloatUniform("uRf", max(1.25f - 4f * t, 0.075f))
        program.setFloatUniform("uRw", 0.012f + 0.05f * smooth(0f, 0.3f, t))
        program.setFloatUniform("uFilm", film)
        program.setFloatUniform("uBlobR", blobR)
        program.setFloatUniform("uBlobW", blobW)
        paint.shader = program
        canvas.drawRect(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat(), paint)
        paint.shader = null
    }

    companion object {
        private const val HOMECOMING_AGSL = """
uniform shader uShot;
uniform float2 uScreen;
uniform float2 uOrigin;
uniform float uTopCut;
uniform float uT;
uniform float uStrength;
uniform float4 uDp[24];
uniform float4 uDq[24];
uniform float4 uRp[24];
uniform float uNd;
uniform float uRf;
uniform float uRw;
uniform float uFilm;
uniform float uBlobR;
uniform float uBlobW;
float ss(float a, float b, float x) { return smoothstep(a, b, x); }
float aspect() { return uScreen.x / uScreen.y; }
float2 toS(float2 o) { return float2(o.x / aspect(), o.y); }
float3 shot(float2 s) { return uShot.eval(clamp(s, float2(0.0005), float2(0.9995)) * uScreen).rgb; }
float3 frosted(float2 s, float depth) {
    float2 r = float2(13.0, 13.0) / uScreen;
    float3 c = shot(s) * 0.16;
    c += (shot(s + float2(r.x, 0.0)) + shot(s - float2(r.x, 0.0)) + shot(s + float2(0.0, r.y)) + shot(s - float2(0.0, r.y))) * 0.11;
    c += (shot(s + r * 0.7) + shot(s - r * 0.7) + shot(s + float2(r.x, -r.y) * 0.7) + shot(s + float2(-r.x, r.y) * 0.7)) * 0.08;
    c += (shot(s + float2(r.x * 1.8, 0.0)) + shot(s - float2(r.x * 1.8, 0.0)) + shot(s + float2(0.0, r.y * 1.8)) + shot(s - float2(0.0, r.y * 1.8))) * 0.02;
    c = mix(c, shot(s), 0.12);
    float k = clamp(depth, 0.0, 1.0);
    return c * mix(float3(1.0), float3(0.70, 0.66, 0.97), k) + float3(0.035, 0.03, 0.08) * k;
}
float3 spec(float3 n, float pw) {
    float3 l = normalize(float3(-0.45, -0.75, 0.85));
    float3 h = normalize(l + float3(0.0, 0.0, 1.0));
    return float3(1.0, 0.97, 1.0) * pow(max(dot(n, h), 0.0), pw);
}
float3 env(float3 d) {
    float up = clamp(-d.y * 0.5 + 0.5, 0.0, 1.0);
    float3 c = mix(float3(0.04, 0.03, 0.09), float3(0.34, 0.30, 0.55), up * up);
    float3 L = normalize(float3(-0.5, -0.7, 0.5)); float3 e = d - L; c += float3(1.0, 0.95, 1.0) * 1.5 * exp(-dot(e, e) * 6.0);
    float3 L2 = normalize(float3(0.7, -0.2, 0.6)); e = d - L2; c += float3(0.55, 0.6, 1.0) * 0.5 * exp(-dot(e, e) * 9.0);
    return c;
}
// a drop's height: metaball spheres in flight, flat lenses once landed
float hAll(float2 q, out float lens) {
    float F = 0.0; float rs = 0.0; float ws = 0.0; lens = 0.0;
    float2 fq = float2(0.5 * aspect(), 0.893);
    if (uBlobR > 0.001) {
        float2 dd = q - fq; float ang = atan(dd.y, dd.x);
        float r = uBlobR * (1.0 + uBlobW * cos(2.0 * ang + 0.6)); float R2 = 4.84 * r * r; float x2 = dot(dd, dd);
        if (x2 < R2) { float f = pow(1.0 - x2 / R2, 3.0); F += f; rs += r * f; ws += f; }
    }
    for (int i = 0; i < 24; i++) {
        if (float(i) >= uNd) break;
        float4 a = uDp[i]; float4 b = uDq[i]; float2 dd = q - a.xy;
        if (b.x < 0.5) {
            if (a.z > 0.0) {
                float ang = atan(dd.y, dd.x);
                float r = a.z * (1.0 + a.w * cos(2.0 * ang + float(i) * 1.7)); float R2 = 4.84 * r * r; float x2 = dot(dd, dd);
                if (x2 < R2) { float f = pow(1.0 - x2 / R2, 3.0); F += f; rs += r * f; ws += f; }
            }
        } else {
            float u = (abs(b.y - b.z) < 1e-4) ? dot(dd, dd) / (b.y * b.y) : pow(abs(dd.x) / b.y, 4.0) + pow(abs(dd.y) / b.z, 4.0);
            float hl = b.w * sqrt(max(1.0 - u * u * u, 0.0)); lens = max(lens, hl);
        }
    }
    float hm = 0.0;
    if (ws > 0.0) { float r = rs / ws; hm = r * sqrt(max(1.0 - 4.84 * (1.0 - pow(F, 1.0 / 3.0)), 0.0)); }
    return max(hm, lens);
}
half4 main(float2 p) {
    if (p.y + uOrigin.y < uTopCut) return half4(0.0);
    float2 s = (p + uOrigin) / uScreen;
    float2 q = float2(s.x * aspect(), s.y); float2 fq = float2(0.5 * aspect(), 0.893);
    // Strength scales the bending and the light on the glass: 35% (his setting, where it was
    // approved) as built, 0 none.
    float k = uStrength / 0.35;
    float lit = min(k, 1.5);
    // splash rings from every landing, bending Home
    float2 off = float2(0.0);
    for (int i = 0; i < 24; i++) {
        if (float(i) >= uNd) break;
        float4 r = uRp[i];
        float age = uT - r.z;
        if (r.z >= 0.0 && age >= 0.0) {
            float2 dd = q - r.xy; float dist = length(dd); float rho = 0.03 + 0.75 * age; float w = 0.012 + 0.02 * age; float x = (dist - rho) / w;
            off += dd / (dist + 1e-4) * r.w * exp(-age * 2.6) * x * exp(-x * x) * 0.0045 * k;
        }
    }
    // the film pulling back into the fingerprint, with its fat rim
    float df = length(q - fq) - uRf; float hr = 0.0;
    if (uFilm > 0.5) { float x = (df + uRw) / uRw; hr = uRw * 0.9 * sqrt(max(1.0 - x * x, 0.0)); }
    float lens; float h = hAll(q, lens); h = max(h, hr);
    float3 col;
    bool inFilm = uFilm > 0.5 && df < -uRw;
    if (h > 0.0004) {
        float e = 0.0014; float l1; float l2; float l3; float l4;
        float hx = max(hAll(q + float2(e, 0.0), l1), 0.0) - max(hAll(q - float2(e, 0.0), l2), 0.0);
        float hy = max(hAll(q + float2(0.0, e), l3), 0.0) - max(hAll(q - float2(0.0, e), l4), 0.0);
        if (uFilm > 0.5 && hr >= h - 1e-5) {
            float x1 = (length(q + float2(e, 0.0) - fq) - uRf + uRw) / uRw; float x2 = (length(q - float2(e, 0.0) - fq) - uRf + uRw) / uRw;
            float y1 = (length(q + float2(0.0, e) - fq) - uRf + uRw) / uRw; float y2 = (length(q - float2(0.0, e) - fq) - uRf + uRw) / uRw;
            hx = uRw * 0.9 * (sqrt(max(1.0 - x1 * x1, 0.0)) - sqrt(max(1.0 - x2 * x2, 0.0)));
            hy = uRw * 0.9 * (sqrt(max(1.0 - y1 * y1, 0.0)) - sqrt(max(1.0 - y2 * y2, 0.0)));
        }
        float3 n = normalize(float3(-hx / (2.0 * e), -hy / (2.0 * e), 1.0));
        float2 o2 = toS(n.xy * (h + 0.004) * 2.2) * k + toS(off);
        float3 base = float3(shot(s + o2 * 0.8).r, shot(s + o2).g, shot(s + o2 * 1.3).b);
        base = mix(base, frosted(s + o2, 0.55), 0.45);
        float fr = 0.04 + 0.96 * pow(1.0 - n.z, 5.0);
        col = mix(base, env(reflect(float3(0.0, 0.0, -1.0), n)), fr * 0.9 * min(lit, 1.0));
        col += (spec(n, 70.0) * 1.2 + float3(0.78, 0.72, 1.0) * pow(1.0 - n.z, 2.0) * 0.35
            + float3(0.82, 0.78, 1.0) * pow(max(dot(n.xy, normalize(float2(0.45, 0.75))), 0.0), 1.6) * 0.45
            + float3(0.85, 0.8, 1.0) * 0.12 * (1.0 - ss(0.0, 0.002, h))) * lit;
    } else if (inFilm) {
        col = frosted(s, 1.0);
    } else {
        col = float3(shot(s + toS(off) * 0.8).r, shot(s + toS(off)).g, shot(s + toS(off) * 1.25).b);
    }
    return half4(half3(col), 1.0);
}
"""
    }
}
