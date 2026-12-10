package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shatter over the whole screen (round 3, marked Build on 2026-11-10 in its whole-screen draft,
 * work/unlock-round4): Home lies under a slab of thick frosted glass; the fingerprint cracks it,
 * the cracks run out, and the shards fly at the viewer, tumbling, each carrying the bit of Home
 * that was under it, and melt into drops of liquid glass in mid-air, leaving Home clear.
 *
 * Ported from the draft's JavaScript and GLSL: the same seeds, Voronoi cells, rigid-body flight and
 * shard shading. Lengths in the draft were in screen heights; here they are pixels (× [unit]).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockShatter(private val width: Int, private val height: Int) {
    private class Shard(
        val cx: Float, val cy: Float, // centroid, px
        val poly: FloatArray, // closed: vertex 0 repeated at the end, local px
        val count: Int, // vertices + 1
        val half: Float, val req: Float, val d: Float,
        val dirX: Float, val dirY: Float, val speed: Float, val vz: Float, val spin: Float,
        val ax: Float, val ay: Float, val az: Float, val startAt: Float, val crackAt: Float,
    )

    private val unit = height.toFloat()
    private val asp = width.toFloat() / height
    private val shards: List<Shard> = build()
    private val program = RuntimeShader(SHARD_AGSL)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }
    private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var shotShader: BitmapShader? = null
    private var shotFor: Bitmap? = null
    private val order = IntArray(shards.size)
    private val state = Array(shards.size) { FloatArray(14) } // x, y, z, r(9), melt, crack... packed below

    init {
        Log.i(UNLOCK_TAG, "Shatter: ${shards.size} shards for ${width}x$height")
    }

    fun matches(w: Int, h: Int) = w == width && h == height

    private fun build(): List<Shard> {
        // The draft's seeds, in its units (screen heights, x from 0 to the aspect), from its generator.
        var seed = 11L
        fun r(): Float { seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL; return seed / 4294967296f }
        val fpx = 0.5f * asp
        val fpy = 0.893f
        val seeds = ArrayList<FloatArray>()
        seeds += floatArrayOf(fpx + 0.004f, fpy - 0.003f)
        var k = 0
        while (true) {
            val radius = 0.03f * 1.42f.pow(k)
            if (radius > 1.25f) break
            val n = (5 + 2.6f * k).roundToInt()
            val o = r() * 6.28f
            for (j in 0 until n) {
                val a = o + 6.2832f * j / n + (r() - 0.5f) * 0.5f * 6.2832f / n
                val rr = radius * (1 + (r() - 0.5f) * 0.36f)
                val x = fpx + rr * cos(a)
                val y = fpy + rr * sin(a)
                if (x > -0.05f && x < asp + 0.05f && y > -0.05f && y < 1.05f) seeds += floatArrayOf(x, y)
            }
            k++
        }
        val out = ArrayList<Shard>()
        for ((i, si) in seeds.withIndex()) {
            var poly = mutableListOf(floatArrayOf(0f, 0f), floatArrayOf(asp, 0f), floatArrayOf(asp, 1f), floatArrayOf(0f, 1f))
            for ((j, sj) in seeds.withIndex()) {
                if (j == i || poly.isEmpty()) continue
                val a = sj[0] - si[0]
                val b = sj[1] - si[1]
                if (a * a + b * b > 0.3f) continue
                val c = (a * (sj[0] + si[0]) + b * (sj[1] + si[1])) / 2f
                poly = clip(poly, a, b, c)
            }
            if (poly.size < 3) continue
            var area = 0f
            var cx = 0f
            var cy = 0f
            for (m in poly.indices) {
                val p = poly[m]
                val q = poly[(m + 1) % poly.size]
                val cr = p[0] * q[1] - q[0] * p[1]
                area += cr; cx += (p[0] + q[0]) * cr; cy += (p[1] + q[1]) * cr
            }
            area /= 2f
            if (kotlin.math.abs(area) < 1e-6f) continue
            cx /= 6f * area; cy /= 6f * area; area = kotlin.math.abs(area)
            if (poly.size > 15) continue
            val local = FloatArray(34)
            var mx = 0f
            for ((m, p) in poly.withIndex()) {
                local[m * 2] = (p[0] - cx) * unit
                local[m * 2 + 1] = (p[1] - cy) * unit
                mx = max(mx, hypot(p[0] - cx, p[1] - cy))
            }
            local[poly.size * 2] = local[0]
            local[poly.size * 2 + 1] = local[1]
            val dx = cx - fpx
            val dy = cy - fpy
            val d = hypot(dx, dy) + 1e-4f
            val axAngle = r() * 6.28f
            out += Shard(
                cx = cx * unit, cy = cy * unit, poly = local, count = poly.size + 1,
                half = (mx * 1.12f + 0.004f) * unit, req = sqrt(area / Math.PI.toFloat()) * 0.92f * unit, d = d,
                dirX = dx / d, dirY = dy / d, speed = 0.22f + 0.55f / (d / 0.14f + 1),
                vz = 0.35f + 1.0f / (d / 0.18f + 1), spin = (3.5f + 11f / (d / 0.18f + 1)) * (if (r() < 0.5f) -1 else 1),
                ax = cos(axAngle), ay = sin(axAngle), az = 0.35f * (r() - 0.5f),
                startAt = 0.03f + d * 0.21f, crackAt = d / 3.6f,
            )
        }
        return out
    }

    private fun clip(poly: List<FloatArray>, a: Float, b: Float, c: Float): MutableList<FloatArray> {
        val out = mutableListOf<FloatArray>()
        for (i in poly.indices) {
            val p = poly[i]
            val q = poly[(i + 1) % poly.size]
            val fp = a * p[0] + b * p[1] - c
            val fq = a * q[0] + b * q[1] - c
            if (fp <= 0) out += p
            if ((fp < 0) != (fq < 0) && fp != fq) {
                val t = fp / (fp - fq)
                out += floatArrayOf(p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t)
            }
        }
        return out
    }

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    /**
     * Draws the frame at [t] seconds: Home clear underneath, the shards' shadows, then the shards
     * far to near. [originX]/[originY] is where the window starts on the screen.
     */
    fun draw(canvas: Canvas, shot: Bitmap, t: Float, strength: Float, originX: Float, originY: Float, topCut: Float) {
        if (shot !== shotFor) {
            shotFor = shot
            shotShader = BitmapShader(shot, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        }
        canvas.save()
        canvas.clipRect(0f, topCut - originY, width.toFloat(), height.toFloat())
        canvas.translate(-originX, -originY)
        canvas.drawBitmap(shot, 0f, 0f, picturePaint)
        // How violent the flight is follows Strength, but never stops it.
        val force = 0.6f + 0.8f * strength.coerceIn(0f, 1.5f)
        val alpha = 1f - smooth(1.2f, 1.6f, t)
        val camera = 2.4f * unit
        for ((i, s) in shards.withIndex()) {
            val st = state[i]
            val tau = t - s.startAt
            var px = 0f; var py = 0f; var pz = 0f; var melt = 0f; var angle = 0f
            var crack = smooth(s.crackAt, s.crackAt + 0.025f, t)
            if (tau > 0) {
                val ex = (1 - exp(-1.5f * tau)) / 1.5f
                px = s.dirX * s.speed * force * ex * unit
                py = (s.dirY * s.speed * force * ex + 0.5f * 2.2f * tau * tau) * unit
                pz = s.vz * force * ex * unit
                melt = smooth(0.16f, 0.58f, tau)
                angle = s.spin * force * ex * (1 - melt)
                crack *= 1 - smooth(0f, 0.1f, tau)
            }
            st[0] = px; st[1] = py; st[2] = pz; st[3] = angle; st[4] = melt; st[5] = crack
            st[6] = smooth(s.crackAt, s.crackAt + 0.04f, t)
            order[i] = i
        }
        // shadows on Home, from lifted shards
        if (alpha > 0f) for ((i, s) in shards.withIndex()) {
            val st = state[i]
            val z = st[2] / unit
            if (z < 0.004f) continue
            val k = camera / (camera - st[2])
            val cx = width / 2f + (s.cx + st[0] - width / 2f) * k + 0.05f * z * unit
            val cy = height / 2f + (s.cy + st[1] - height / 2f) * k + 0.08f * z * unit
            val radius = (s.half * 0.75f + (s.req - s.half * 0.75f) * st[4]) * k * (1 + z * 0.4f) * 1.3f
            shadowPaint.alpha = (255 * alpha * 0.55f / (1 + z * 1.6f) * min(z * 30f, 1f)).roundToInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(cx, cy)
            canvas.scale(radius, radius)
            canvas.drawCircle(0f, 0f, 1f, shadowPaint)
            canvas.restore()
        }
        // far to near
        val sorted = order.sortedBy { state[it][2] }
        program.setInputShader("uShot", shotShader!!)
        program.setFloatUniform("uScreen", width.toFloat(), height.toFloat())
        program.setFloatUniform("uUnit", unit)
        program.setFloatUniform("uStrength", strength)
        for (i in sorted) {
            val s = shards[i]
            val st = state[i]
            val melt = st[4]
            val half = max(s.half, s.req * 1.1f)
            // rotation about the shard's own axis (Rodrigues), easing to none as it melts into a drop
            val l = sqrt(s.ax * s.ax + s.ay * s.ay + s.az * s.az)
            val x = s.ax / l; val y = s.ay / l; val z = s.az / l
            val c = cos(st[3]); val sn = sin(st[3]); val cc = 1 - c
            val r00 = c + x * x * cc; val r01 = x * y * cc - z * sn; val r02 = x * z * cc + y * sn
            val r10 = y * x * cc + z * sn; val r11 = c + y * y * cc; val r12 = y * z * cc - x * sn
            val r20 = z * x * cc - y * sn; val r21 = z * y * cc + x * sn; val r22 = c + z * z * cc
            // project the shard's local square through the camera, then map the square onto it
            var j = 0
            for ((lx, ly) in arrayOf(-half to -half, half to -half, half to half, -half to half)) {
                val wx = s.cx + st[0] + r00 * lx + r01 * ly
                val wy = s.cy + st[1] + r10 * lx + r11 * ly
                val wz = st[2] + r20 * lx + r21 * ly
                val k = camera / (camera - wz)
                src[j] = lx; src[j + 1] = ly
                dst[j] = width / 2f + (wx - width / 2f) * k
                dst[j + 1] = height / 2f + (wy - height / 2f) * k
                j += 2
            }
            if (!matrix.setPolyToPoly(src, 0, dst, 0, 4)) continue
            program.setFloatUniform("uC0", s.cx, s.cy)
            program.setFloatUniform("uR0", r00, r01, r02)
            program.setFloatUniform("uR1", r10, r11, r12)
            program.setFloatUniform("uR2", r20, r21, r22)
            program.setFloatUniform("uPoly", s.poly)
            program.setFloatUniform("uN", s.count.toFloat())
            program.setFloatUniform("uMelt", melt)
            program.setFloatUniform("uReq", s.req)
            program.setFloatUniform("uAlpha", alpha)
            program.setFloatUniform("uCrack", st[5])
            program.setFloatUniform("uCr", st[6])
            paint.shader = program
            canvas.save()
            canvas.concat(matrix)
            canvas.drawRect(-half, -half, half, half, paint)
            canvas.restore()
        }
        paint.shader = null
        canvas.restore()
    }

    companion object {
        // The draft's shard program (work/unlock-round4 "shard"), in pixels: p is the point on the
        // shard in its own plane, around its centroid.
        private const val SHARD_AGSL = """
uniform shader uShot;
uniform float2 uScreen;
uniform float uUnit;
uniform float uStrength;
uniform float2 uC0;
uniform float3 uR0;
uniform float3 uR1;
uniform float3 uR2;
uniform float2 uPoly[17];
uniform float uN;
uniform float uMelt;
uniform float uReq;
uniform float uAlpha;
uniform float uCrack;
uniform float uCr;
float ss(float a, float b, float x) { return smoothstep(a, b, x); }
float3 shot(float2 s) { return uShot.eval(clamp(s, float2(0.0005), float2(0.9995)) * uScreen).rgb; }
// Home under thick frosted glass: a wide soft blur of the picture, deepened toward violet.
float3 frosted(float2 s) {
    float2 r = float2(13.0, 13.0) / uScreen;
    float3 c = shot(s) * 0.16;
    c += (shot(s + float2(r.x, 0.0)) + shot(s - float2(r.x, 0.0)) + shot(s + float2(0.0, r.y)) + shot(s - float2(0.0, r.y))) * 0.11;
    c += (shot(s + r * 0.7) + shot(s - r * 0.7) + shot(s + float2(r.x, -r.y) * 0.7) + shot(s + float2(-r.x, r.y) * 0.7)) * 0.08;
    c += (shot(s + float2(r.x * 1.8, 0.0)) + shot(s - float2(r.x * 1.8, 0.0)) + shot(s + float2(0.0, r.y * 1.8)) + shot(s - float2(0.0, r.y * 1.8))) * 0.02;
    float3 sharp = shot(s);
    c = mix(c, sharp, 0.12);
    return c * float3(0.70, 0.66, 0.97) + float3(0.035, 0.03, 0.08);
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
float sdPoly(float2 p) {
    float2 prev = uPoly[0];
    float d = dot(p - prev, p - prev);
    float sg = 1.0;
    for (int i = 1; i < 17; i++) {
        if (float(i) >= uN) break;
        float2 cur = uPoly[i];
        float2 e = prev - cur; float2 w = p - cur;
        float2 b = w - e * clamp(dot(w, e) / dot(e, e), 0.0, 1.0);
        d = min(d, dot(b, b));
        bool c1 = p.y >= cur.y; bool c2 = p.y < prev.y; bool c3 = e.x * w.y > e.y * w.x;
        if ((c1 && c2 && c3) || (!c1 && !c2 && !c3)) sg = -sg;
        prev = cur;
    }
    return sg * sqrt(d);
}
float shape(float2 p) { float m = uMelt * uMelt * (3.0 - 2.0 * uMelt); return mix(sdPoly(p), length(p) - uReq, m); }
float zf(float2 p) {
    float d = shape(p); float e = max(-d, 0.0);
    float slab = (0.0035 + 0.009 * ss(0.0, 0.006 * uUnit, e) * uCr + 0.009 * (1.0 - uCr)) * uUnit;
    float drop = sqrt(max(uReq * uReq - dot(p, p), 0.0));
    return mix(slab, drop, ss(0.0, 1.0, uMelt));
}
half4 main(float2 p) {
    float d = shape(p);
    if (d > 0.002 * uUnit) return half4(0.0);
    float e = max(-d, 0.0);
    float ep = 0.0012 * uUnit;
    float gx = (zf(p + float2(ep, 0.0)) - zf(p - float2(ep, 0.0))) / (2.0 * ep);
    float gy = (zf(p + float2(0.0, ep)) - zf(p - float2(0.0, ep))) / (2.0 * ep);
    float3 nl = normalize(float3(-gx, -gy, 1.0));
    float3 nc = normalize(float3(dot(uR0, nl), dot(uR1, nl), dot(uR2, nl)));
    float2 s0 = (uC0 + p) / uScreen;
    float edge = (1.0 - ss(0.0, 0.005 * uUnit, e)) * uCr;
    // Strength scales all the bending, 35% (his setting, where it was approved) as built, 0 none.
    float k = uStrength / 0.35;
    float2 offPx = (nl.xy * (zf(p) + 0.006 * uUnit) * 1.2 - p * 0.45 * uMelt) * k;
    float2 off = offPx / uScreen;
    float3 col = float3(frosted(s0 + off * 0.8).r, frosted(s0 + off).g, frosted(s0 + off * 1.35).b);
    float3 vd = normalize(float3((s0.x - 0.5) * uScreen.x / uScreen.y, s0.y - 0.5, -2.4));
    float fr = 0.04 + 0.96 * pow(1.0 - clamp(abs(dot(nc, vd)), 0.0, 1.0), 5.0);
    // A big flat shard turned toward the light mirrored the bright window whole and flashed white
    // for a frame on the Pixel: its reflection is held below white.
    float3 refl = min(env(reflect(vd, nc)) * mix(0.55, 1.0, uMelt), float3(0.62, 0.6, 0.72));
    col = mix(col, refl, fr * mix(0.45, 0.85, uMelt) * uCr);
    // The highlight's half vector was the same for every pixel, so a big flat shard turned to the
    // light lit up whole (RGB 240 for two frames in the release recording). On a flat face it is now
    // a glint band that crosses the shard as it turns; curved edges and drops keep their highlight.
    float flatFace = 1.0 - ss(0.04, 0.3, length(nl.xy));
    float across = dot(p, float2(0.8, 0.6)) / max(uReq, 1.0) - uR0.z * 2.2;
    float band = exp(-across * across * 2.5);
    float3 sp = spec(nc, mix(80.0, 110.0, uMelt));
    col += sp * mix(1.0, band * 0.7, flatFace * (1.0 - uMelt)) * 0.9 * uCr;
    col += float3(0.8, 0.75, 1.0) * edge * 0.16;
    col += float3(0.97, 0.93, 1.0) * uCrack * exp(-e / (0.0014 * uUnit));
    float a = mix(1.0, clamp(0.5 - d / (0.0016 * uUnit), 0.0, 1.0), uCr) * uAlpha;
    col = min(col, float3(0.86));
    return half4(half3(col * a), a);
}
"""
    }
}
