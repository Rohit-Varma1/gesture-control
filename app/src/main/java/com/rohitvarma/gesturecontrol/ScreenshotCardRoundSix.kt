package com.rohitvarma.gesturecontrol

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Round six of the screenshot card looks (2026-11-14, drafts work/shots-round6/round7.html). The first five
 * drafts of the round (Crystal, Prism, Scan, Melt, Echo) were all rejected: "lacked substance", each one
 * flat picture moved by a formula. Rohit then marked both of these Build:
 *
 * Twirl: the screen is a ribbon of clear glass. Its foot is caught and given one full turn, and the turn
 * runs up the ribbon as a torsion wave (simulated, [TwirlRibbon]), so for a moment the screen is a spiral
 * of glass, the picture on its face and frosted glass holding its colours on its back; it streams into the
 * corner foot first and the last of the twist runs out as it lies flat.
 *
 * Aurora: the screen turns to light. Every point of it streams upward as a ray of its own colour, a
 * swaying, folding curtain, which is drawn down into the corner and falls back into the picture.
 */

private fun rClamp(x: Float, a: Float = 0f, b: Float = 1f) = x.coerceIn(a, b)
private fun rLerp(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun rSmooth(a: Float, b: Float, x: Float): Float { val t = rClamp((x - a) / (b - a)); return t * t * (3 - 2 * t) }
private fun rInOut3(x: Float): Float { val c = rClamp(x); return if (c < 0.5f) 4 * c * c * c else 1 - (-2 * c + 2).pow(3) / 2 }
private fun rSpring(t: Float, zeta: Float, omega: Float): Float {
    if (t <= 0f) return 0f
    val wd = omega * sqrt(1 - zeta * zeta)
    return 1 - exp(-zeta * omega * t) * (cos(wd * t) + zeta * omega / wd * sin(wd * t))
}

/** Twirl's ribbon points across and along. */
internal const val TWIRL_NX = 25
internal const val TWIRL_NY = 80

/**
 * Twirl's ribbon, in dp: each of its rows has a middle, a size and an angle it has turned about the
 * ribbon's own length. The angles obey the wave equation of a twisted strip (each row is turned by its
 * neighbours, with a little friction), driven from the foot, which a hand turns [turns] times; so the twist
 * travels up the ribbon and dies out by itself. The rows' middles follow the flight to the corner, the foot
 * leading and the top trailing.
 *
 * Each frame it hands over the points on screen (with perspective), the floor points for the shadow, the
 * patches far ones first, and each point's light packed in three pixels ([lightA]: shade, the face's
 * highlight, how far the face shows; [lightB]: edge glow, how far it is turned, the back's highlight;
 * [lightC]: its size).
 */
internal class TwirlRibbon(
    private val W: Float,
    private val H: Float,
    private val restX: Float,
    private val restY: Float,
    private val restScale: Float,
    private val turns: Float,
) {
    private val nx = TWIRL_NX
    private val ny = TWIRL_NY
    private val n = nx * ny
    private val quads = (nx - 1) * (ny - 1)
    private val theta = FloatArray(ny)
    private val omega = FloatArray(ny)
    private var simT = 0f
    private val rowX = FloatArray(ny); private val rowY = FloatArray(ny); private val rowS = FloatArray(ny)
    private val rowZ = FloatArray(ny); private val rowA = FloatArray(ny)
    private val px = FloatArray(n); private val py = FloatArray(n); private val pz = FloatArray(n)
    private val order = LongArray(quads)

    val points = FloatArray(n * 2)
    val floor = FloatArray(n * 2)
    val lightA = IntArray(n)
    val lightB = IntArray(n)
    val lightC = IntArray(n)
    val indices = ShortArray(quads * 6)

    /** Where the twist ends: flat again, the picture facing you. */
    private val target = 2 * PI.toFloat() * round(turns)

    private fun step(t: Float) {
        val drive = 2 * PI.toFloat() * turns * rInOut3((t - 0.03f) / 0.26f) +
            (target - 2 * PI.toFloat() * turns) * rSmooth(0.34f, 0.62f, t)
        val settle = rSmooth(0.50f, 0.80f, t) * 260f
        val last = ny - 1
        for (i in 0 until ny) {
            val up = if (i > 0) theta[i - 1] else theta[i]
            val dn = if (i < last) theta[i + 1] else drive
            omega[i] += DT * (C2 * (up - 2 * theta[i] + dn) - 7.5f * omega[i] + settle * (target - theta[i]) - settle * 0.12f * omega[i])
        }
        // The foot is held by the hand that turns it.
        omega[last] += DT * (4.0e4f * (drive - theta[last]) - 60f * omega[last])
        for (i in 0 until ny) theta[i] += DT * omega[i]
    }

    /** Puts the ribbon as it is [a] seconds in; [dx] slides it off (dp), [density] turns dp into px. */
    fun frame(a: Float, density: Float, dx: Float) {
        val t = a.coerceIn(0f, 1.4f)
        if (t < simT) { theta.fill(0f); omega.fill(0f); simT = 0f }
        while (simT + DT <= t) { step(simT); simT += DT }
        val done = rSmooth(0.74f, 0.88f, a)
        for (j in 0 until ny) {
            val v = j / (ny - 1f)
            val l = rSpring(a - 0.07f - (1 - v) * 0.085f, 0.93f, 12.5f)
            val bell = sin(PI.toFloat() * rClamp(l))
            val s = rLerp(1f, restScale, l)
            rowS[j] = s
            rowX[j] = rLerp(W / 2, restX, l) + 72.4f * bell
            rowY[j] = rLerp(H / 2, restY, l) - 15.2f * bell + (v - 0.5f) * H * s
            rowZ[j] = -99f * bell
            rowA[j] = rLerp(theta[j], target, done)
        }
        val depth = 990.5f
        for (j in 0 until ny) {
            val j0 = max(0, j - 1); val j1 = minOf(ny - 1, j + 1)
            var tx = rowX[j1] - rowX[j0]; var ty = rowY[j1] - rowY[j0]
            val tl = sqrt(tx * tx + ty * ty).let { if (it > 0f) it else 1f }
            tx /= tl; ty /= tl
            val c = cos(rowA[j]); val sn = sin(rowA[j])
            for (i in 0 until nx) {
                val k = j * nx + i
                val xo = (i / (nx - 1f) - 0.5f) * W * rowS[j]
                px[k] = rowX[j] + ty * xo * c
                py[k] = rowY[j] - tx * xo * c
                pz[k] = rowZ[j] - xo * sn
                val pk = depth / (depth + pz[k])
                points[k * 2] = (W / 2 + (px[k] - W / 2) * pk + dx) * density
                points[k * 2 + 1] = (H / 2 + (py[k] - H / 2) * pk) * density
                floor[k * 2] = (px[k] + 7f - 0.10f * pz[k] + dx) * density
                floor[k * 2 + 1] = (py[k] + 17.5f - 0.16f * pz[k]) * density
            }
        }
        for (j in 0 until ny) {
            val ja = max(0, j - 1); val jb = minOf(ny - 1, j + 1)
            val c = cos(rowA[j])
            val front = rSmooth(-0.06f, 0.06f, c)
            val tw = abs(sin(rowA[j]))
            for (i in 0 until nx) {
                val k = j * nx + i
                val ia = max(0, i - 1); val ib = minOf(nx - 1, i + 1)
                val ux = px[j * nx + ib] - px[j * nx + ia]; val uy = py[j * nx + ib] - py[j * nx + ia]; val uz = pz[j * nx + ib] - pz[j * nx + ia]
                val vx = px[jb * nx + i] - px[ja * nx + i]; val vy = py[jb * nx + i] - py[ja * nx + i]; val vz = pz[jb * nx + i] - pz[ja * nx + i]
                var qx = uy * vz - uz * vy; var qy = uz * vx - ux * vz; var qz = ux * vy - uy * vx
                val ql = sqrt(qx * qx + qy * qy + qz * qz).let { if (it > 0f) it else 1f }
                qx /= ql; qy /= ql; qz /= ql
                // Towards you is -z.
                if (qz > 0f) { qx = -qx; qy = -qy; qz = -qz }
                val ndl = max(0f, qx * L0 + qy * L1 + qz * L2)
                val ndh = max(0f, qx * H0 + qy * H1 + qz * H2)
                val specFace = ndh.pow(60) * 0.75f
                val specBack = ndh.pow(24) * 0.55f + ndh.pow(90) * 0.6f
                val edge = (1f - abs(qz)).pow(2.5f)
                lightA[k] = pack(ndl, specFace, front)
                lightB[k] = pack(edge, tw, specBack)
                lightC[k] = pack(rowS[j], 0f, 0f)
            }
        }
        // Far patches first, so the part of the spiral that comes toward you covers the part behind.
        for (m in 0 until quads) {
            val j = m / (nx - 1); val i = m % (nx - 1); val k = j * nx + i
            val far = pz[k] + pz[k + 1] + pz[k + nx] + pz[k + nx + 1]
            val key = (-far * 64f).roundToInt().coerceIn(-1_000_000, 1_000_000).toLong()
            order[m] = (key shl 20) or m.toLong()
        }
        order.sort()
        for (o in 0 until quads) {
            val m = (order[o] and 0xFFFFF).toInt()
            val j = m / (nx - 1); val i = m % (nx - 1); val k = j * nx + i
            val base = o * 6
            indices[base] = k.toShort(); indices[base + 1] = (k + 1).toShort(); indices[base + 2] = (k + nx + 1).toShort()
            indices[base + 3] = k.toShort(); indices[base + 4] = (k + nx + 1).toShort(); indices[base + 5] = (k + nx).toShort()
        }
    }

    private fun pack(r: Float, g: Float, b: Float): Int =
        (0xff shl 24) or ((r * 255f).roundToInt().coerceIn(0, 255) shl 16) or ((g * 255f).roundToInt().coerceIn(0, 255) shl 8) or (b * 255f).roundToInt().coerceIn(0, 255)

    private companion object {
        const val DT = 1f / 600f
        /** The twist crosses the ribbon's rows in 0.30 s. */
        val C2 = (TWIRL_NY / 0.30f).pow(2)
        // The light: from the top left, in front.
        val L0: Float; val L1: Float; val L2: Float
        val H0: Float; val H1: Float; val H2: Float

        init {
            val l = sqrt(0.45f * 0.45f + 0.6f * 0.6f + 0.66f * 0.66f)
            L0 = -0.45f / l; L1 = -0.6f / l; L2 = -0.66f / l
            val hx = L0; val hy = L1; val hz = L2 - 1f
            val hl = sqrt(hx * hx + hy * hy + hz * hz)
            H0 = hx / hl; H1 = hy / hl; H2 = hz / hl
        }
    }
}

/** The actions' glass beside the resting picture, as Trace and Aperture have it (set by roundFiveTray). */
internal const val ROUND_SIX_TRAY = """
uniform float4 uTray;
uniform float4 uTray2;
uniform float4 uRows;
uniform float4 uMisc;

float trayAt(float2 p) { return sdBox(p, uTray.xy, uTray.zw, uTray2.x); }
float2 nrmT(float2 p) {
  float e = 0.8;
  float2 gr = float2(trayAt(p + float2(e, 0.0)) - trayAt(p - float2(e, 0.0)), trayAt(p + float2(0.0, e)) - trayAt(p - float2(0.0, e)));
  return gr / max(length(gr), 0.0001);
}
float3 trayColour(float2 p, float dT, float3 cc) {
  float2 n = nrmT(p);
  float rim = clamp(1.0 + dT / 14.0, 0.0, 1.0);
  rim = rim * rim * rim;
  float3 tc = glassFloor(p - n * rim * 18.0, p, uTray.xy, uTray.zw, cc);
  tc = sat3(tc, 0.45) * 0.80;
  for (int i = 0; i < 4; i++) {
    float fi = float(i);
    if (fi < uMisc.x) {
      float2 rc = float2(uRows.x, uRows.y + 52.0 * fi);
      float dr = sdBox(p, rc, uRows.zw, 16.0);
      bool pr = abs(uTray2.z - fi) < 0.5;
      if (abs(uTray2.w - fi) < 0.5) {
        float3 lit = litBody(p, rc, uRows.zw, dr, mix(uPal0, uPal1, 0.35));
        if (pr) { lit *= 1.15; }
        tc = mix(tc, lit, cover(dr));
      } else if (pr) {
        tc += float3(0.10 * cover(dr));
      }
    }
  }
  return rimLight(tc, dT, n);
}
"""

/** Twirl's ground: the app dimmed while the ribbon flies, and the actions' glass. The ribbon is drawn over it. */
internal const val TWIRL_BG_AGSL = ROUND_SIX_TRAY + """
uniform float4 uFx;

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float3 cc = mix(uPal0, uPal1, 0.5);
  float k = 1.0 - uFx.x;
  float4 acc = float4(0.0);
  if (uTray2.y > 0.0) {
    float x0 = uTray.x - uTray.z;
    float xr = x0 + 2.0 * uTray.z * uTray2.y;
    float dT = max(trayAt(p), p.x - xr);
    k *= 1.0 - 0.24 * soft(max(trayAt(p - float2(0.0, 7.0)), p.x - xr - 10.0), 20.0);
    if (dT < 2.0 / uDp) {
      float3 tc = trayColour(p, trayAt(p), cc);
      tc += float3(0.75, 0.85, 1.0) * 0.5 * exp(-(xr - p.x) / 2.2) * step(uTray2.y, 0.999);
      acc = over(acc, tc, cover(dT));
    }
  }
  return outp(acc, k, 0.0, float3(0.0), float3(0.0));
}
"""

/**
 * Twirl's ribbon, drawn with Canvas.drawVertices: [xy] is the point of the flat screenshot each vertex
 * carries (screen px). The three light maps hold each ribbon point's light, read with bilinear filtering.
 */
internal const val TWIRL_RIBBON_AGSL = """
uniform shader shot;
uniform shader soft;
uniform shader far;
uniform shader la;
uniform shader lb;
uniform shader lc;
uniform float2 uGrid;
uniform float2 uSize;
uniform float4 uLook;
uniform float uAlpha;

float lum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }

half4 main(float2 xy) {
  float2 g = xy / uSize * uGrid + float2(0.5);
  float3 A = float3(la.eval(g).rgb);
  float3 B = float3(lb.eval(g).rgb);
  float s = float(lc.eval(g).r);
  float ndl = A.r;
  float front = A.b;
  float tw = B.g;
  float shine = uLook.x;
  float3 pic = float3(shot.eval(xy).rgb);
  float3 sf = float3(soft.eval(xy).rgb);
  float3 gl = float3(far.eval(xy).rgb);
  gl = gl / max(lum(gl), 0.08) * 0.34;
  // the face: the picture under a clear gloss
  float3 cf = pic * (0.78 + 0.335 * ndl) + float3(1.0, 0.98, 0.96) * A.g * shine + gl * B.r * 0.9 * shine;
  // the back: frosted glass holding the picture's colours, a broad satin light across it
  float3 cb = sf * 0.50 + gl * 0.22 + float3(0.035, 0.035, 0.05);
  cb *= 0.55 + 0.75 * ndl;
  cb += float3(1.0, 0.97, 0.95) * B.b * shine + gl * B.r * 1.1 * shine;
  float3 c = mix(cb, cf, front);
  // the glass's own edge catches light while it is turned
  float2 uv = xy / uSize;
  float e = min(uv.x, 1.0 - uv.x) * uSize.x * s / uLook.z;
  c += (float3(0.5) + gl * 1.2) * exp(-e / 1.0) * min(1.0, tw * 3.0) * shine;
  c *= 1.0 - 0.22 * tw * exp(-e / 10.0);
  // rounded corners, in the picture's own px
  float2 q = abs(xy - uSize * 0.5) - uSize * 0.5 + float2(uLook.y);
  float d = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - uLook.y;
  float cov = clamp(0.5 - d * s, 0.0, 1.0);
  return half4(half3(clamp(c, 0.0, 1.0) * cov * uAlpha), half(cov * uAlpha));
}
"""

/**
 * Aurora: uPic is the picture's box (dp), uPic2 its corner, how far it is light (0 to 1), the rays' length
 * (dp) and the afterglow; uFx the app's dim, the time, the curtain's sway and the rays' strength.
 */
internal const val SHOT_AURORA_AGSL = ROUND_SIX_TRAY + """
uniform float4 uPic;
uniform float4 uPic2;
uniform float4 uFx;

float h1(float x) { return fract(sin(x * 127.1) * 43758.5453); }
float n1(float x) { float i = floor(x); float f = fract(x); f = f * f * (3.0 - 2.0 * f); return mix(h1(i), h1(i + 1.0), f); }

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float3 cc = mix(uPal0, uPal1, 0.5);
  float k = 1.0 - uFx.x;
  float4 acc = float4(0.0);
  if (uTray2.y > 0.0) {
    float x0 = uTray.x - uTray.z;
    float xr = x0 + 2.0 * uTray.z * uTray2.y;
    float dT = max(trayAt(p), p.x - xr);
    k *= 1.0 - 0.24 * soft(max(trayAt(p - float2(0.0, 7.0)), p.x - xr - 10.0), 20.0);
    if (dT < 2.0 / uDp) {
      float3 tc = trayColour(p, trayAt(p), cc);
      tc += float3(0.75, 0.85, 1.0) * 0.5 * exp(-(xr - p.x) / 2.2) * step(uTray2.y, 0.999);
      acc = over(acc, tc, cover(dT));
    }
  }
  float amt = uPic2.y;
  float t = uFx.y;
  float2 hb = uPic.zw;
  float top = uPic.y - hb.y;
  float yn = (p.y - top) / (2.0 * hb.y);
  // the curtain hangs from its foot: the higher, the more it sways
  float hgt = clamp(1.0 - yn, 0.0, 2.2);
  float sway = amt * uFx.z * hb.x * (0.16 * sin(hgt * 2.3 - t * 6.5) + 0.07 * sin(hgt * 5.1 + t * 10.0 + 1.3)) * hgt;
  float un = (p.x - uPic.x - sway) / (2.0 * hb.x) + 0.5;
  // folds: where the curtain doubles back it is denser and brighter
  float fa = 0.055 * amt * uFx.z;
  float uf = un + fa * (sin(un * 11.0 + t * 4.0) + 0.6 * sin(un * 23.0 - t * 7.0 + 2.0));
  float dens = 1.0 / max(0.35, 1.0 + fa * (11.0 * cos(un * 11.0 + t * 4.0) + 13.8 * cos(un * 23.0 - t * 7.0 + 2.0)));
  float inX = ss(0.0, 0.012, uf) * (1.0 - ss(0.988, 1.0, uf));
  float body = sdBox(float2(uPic.x + (uf - 0.5) * 2.0 * hb.x, p.y), uPic.xy, hb, uPic2.x);
  float2 at = float2(clamp(uf, 0.0, 1.0), clamp(yn, 0.0, 1.0)) * uPhone;
  // rays: every point of the picture streams upward as pure coloured light
  float3 rays = float3(0.0);
  float glowOut = 0.0;
  if (amt > 0.001 && uf > -0.02 && uf < 1.02) {
    float len = uPic2.z / (2.0 * hb.y);
    float jit = fract(sin(dot(xy, float2(12.9898, 78.233))) * 43758.5453);
    float wsum = 0.0;
    for (int i = 0; i < 16; i++) {
      float f = (float(i) + jit) / 16.0;
      float v = yn + f * f * len;
      float w = exp(-f * 3.0);
      if (v >= 0.0 && v <= 1.0) {
        float3 s = blurLAt(float2(clamp(uf, 0.0, 1.0), v) * uPhone);
        float l = luma(s);
        float mx = max(s.r, max(s.g, s.b));
        float mn = min(s.r, min(s.g, s.b));
        float ch = (mx - mn) / max(mx, 0.04);
        s = sat3(s / max(l, 0.06) * 0.42, 1.5);
        rays += s * w * (0.25 + 0.75 * ss(0.10, 0.55, ch)) * ss(0.02, 0.16, l);
      }
      wsum += w;
    }
    rays /= wsum;
    float stri = 0.80 + 0.40 * n1(uf * 90.0 + n1(uf * 23.0) * 5.0 + t * 1.5);
    rays *= stri * min(dens, 1.7) * inX * amt * uFx.w;
    // light, never white: the brighter it gets the more it is held, keeping its colour
    rays /= 1.0 + 1.1 * luma(rays);
  }
  // the picture itself thins to a ghost while it is light, lifted off with its shadow under it
  k *= 1.0 - 0.40 * (1.0 - amt) * soft(sdBox(p - float2(0.0, 8.0), uPic.xy, hb, uPic2.x), 26.0) * ss(0.0, 0.3, 1.0 - hb.x / (uPhone.x * 0.5));
  float3 pic = mix(sharpAt(at), blurSAt(at) * 0.22, amt);
  float cv = cover(body);
  acc = over(acc, pic + rays, cv);
  // at rest: a breath of its own colours round the card
  float3 g = blurLAt(at);
  g = g / max(luma(g), 0.08) * 0.3;
  float3 glow = g * uPic2.w * exp(-max(body, 0.0) / 14.5) * step(0.0, body) + float3(exp(-abs(body + 0.6) / 0.6) * 0.14 * uPic2.w);
  return outp(acc, k, 0.0, float3(0.0), (rays + glow) * (1.0 - cv));
}
"""
