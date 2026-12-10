package com.rohitvarma.gesturecontrol

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/*
 * Round ten of the screenshot card looks (2026-12-05, drafts work/shots-round10): Swell, Beam and Mirror.
 * Rohit marked Swell and Beam Build on the draft board and skipped Melt; after trying them (Beam: "new love") he asked
 * for one more above Beam's level and marked Mirror Build.
 *
 * Both lean the screen in real perspective: the picture lies on a plane with its own axes ([LeanPose.c0],
 * [LeanPose.c1], [LeanPose.c2]), the eye is in front of the middle of the screen, and each program finds where
 * the eye's ray through a pixel meets that plane. The programs work in the drafts' units (the screen is 1080
 * wide whatever its dp width), so their numbers are the drafts' numbers.
 *
 * Swell: the plane is the surface of a sea, ray-marched: three trains of deep-water waves (each wavelength at the
 * speed real water gives it) roll toward the eye; the picture is in the water, bent by the slope, the far faces
 * take the sky's light, a soft sheen runs down toward the eye. Then it goes calm and stands up as the card.
 *
 * Beam: the plane is a thick pane of glass with a lamp behind it, swinging open like a door: the picture's own
 * colours come out through it as shafts of light (6 readings a pixel toward the lamp, jittered), its edge is lit from inside, a band of sheen crosses its face,
 * and its colours fall soft on the app behind.
 *
 * Mirror: the same thick pane, with no lamp, steps back and stands on a floor of black glass that runs to a far
 * horizon. Every pixel of floor asks where its mirrored ray meets the pane: the reflection is sharp at the pane's foot
 * and drawn out toward the eye in long soft streaks, the pane's colours lie on the floor as a pool of light, and a thin
 * line of them sits on the horizon. It glides away to the corner and the floor is gone as it lands.
 */

private fun r10Clamp(x: Float, a: Float = 0f, b: Float = 1f) = x.coerceIn(a, b)
private fun r10Lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun r10Smooth(a: Float, b: Float, x: Float): Float {
    val t = r10Clamp((x - a) / (b - a))
    return t * t * (3f - 2f * t)
}

/** A spring with no overshoot (critically damped), 0 at [t] = 0 and 1 in the end. */
private fun r10Glide(t: Float, omega: Float): Float = if (t <= 0f) 0f else 1f - exp(-omega * t) * (1f + omega * t)

/**
 * Where the leaning screen is at a moment: its middle and size on the screen (dp), and its own three axes as
 * seen from the front (x right, y down, z toward the eye). Flat and full size at the start; flat at the card's
 * place and size at the end, exactly.
 */
internal open class LeanPose(
    protected val W: Float,
    protected val H: Float,
    private val restX: Float,
    private val restY: Float,
    private val restScale: Float,
) {
    var cx = W / 2; protected set
    var cy = H / 2; protected set
    var scale = 1f; protected set
    var radius = 0f; protected set
    var live = 0f; protected set
    var lean = 0f; protected set
    var yaw = 0f; protected set
    var dim = 0f; protected set
    val c0 = FloatArray(3)
    val c1 = FloatArray(3)
    val c2 = FloatArray(3)

    /** One draft pixel (the drafts' screen is 1080 wide) in dp. */
    protected val u = W / 1080f

    /**
     * The glide to the corner starting at [start] s, the lean rising over [upEnd] s and gone between [downFrom]
     * and [downTo]; while it leans the screen steps back by [stepBack] of its size and is moved by ([backX], [backY]) draft px.
     */
    protected fun pose(
        t: Float, dx: Float, start: Float, upEnd: Float, downFrom: Float, downTo: Float,
        leanMax: Float, yawMax: Float, stepBack: Float, backX: Float, backY: Float, omega: Float = 9f,
    ) {
        var l = r10Glide(t - start, omega)
        // The spring never quite arrives: the last hundredth is taken up before the card counts as at rest.
        l = r10Lerp(l, 1f, r10Smooth(0.85f, 1.02f, t))
        live = r10Smooth(0f, upEnd, t) * (1f - r10Smooth(downFrom, downTo, t))
        val back = live * (1f - l)
        cx = r10Lerp(W / 2, restX, l) + backX * u * back + dx
        cy = r10Lerp(H / 2, restY, l) + backY * u * back
        scale = r10Lerp(1f, restScale, l) * (1f - stepBack * back)
        radius = 12f * r10Smooth(0.3f, 0.8f, t)
        lean = leanMax * live
        yaw = yawMax * live
        val c = cos(lean); val s = sin(lean); val cyw = cos(yaw); val syw = sin(yaw)
        c0[0] = cyw; c0[1] = 0f; c0[2] = -syw
        c1[0] = s * syw; c1[1] = c; c1[2] = s * cyw
        c2[0] = c * syw; c2[1] = -s; c2[2] = c * cyw
    }
}

/** Swell's sea at [a] seconds: the pose, how high the waves run and how much the app behind is dimmed. */
internal class SwellRig(W: Float, H: Float, restX: Float, restY: Float, restScale: Float) : LeanPose(W, H, restX, restY, restScale) {
    /** Wave height in draft px. */
    var height = 0f; private set

    fun frame(a: Float, dx: Float, swell: Float, leanDial: Float) {
        val t = a.coerceIn(0f, 1.6f)
        pose(t, dx, 0.34f, 0.22f, 0.46f, 0.82f, (57f * leanDial.coerceIn(0f, 1.3f)) * PI.toFloat() / 180f, -0.05f * leanDial.coerceIn(0f, 1.3f), 0.10f, 0f, 40f)
        height = 150f * swell.coerceIn(0f, 2f) * r10Smooth(0f, 0.16f, t) * (1f - r10Smooth(0.42f, 0.76f, t))
        dim = 0.55f * r10Smooth(0f, 0.18f, t) * (1f - r10Smooth(0.72f, 1.0f, t))
    }

    companion object {
        /** Gravity in draft px: with it the longest wave travels about a wavelength while the sea is up. */
        const val GRAVITY = 5200f
        const val EYE = 3400f
        /** The four wave trains' lengths in draft px, and their angular speeds: deep water, omega = sqrt(g * 2 pi / length). */
        val LENGTHS = floatArrayOf(1150f, 640f, 400f, 250f)
        val OMEGA = FloatArray(4) { kotlin.math.sqrt(GRAVITY * 2f * PI.toFloat() / LENGTHS[it]) }
    }
}

/** Beam's pane at [a] seconds: the pose, where the lamp stands (dp), how strong its light is, the pane's thickness and where the sheen is. */
internal class BeamRig(W: Float, H: Float, restX: Float, restY: Float, restScale: Float) : LeanPose(W, H, restX, restY, restScale) {
    var lampX = 0f; private set
    var lampY = 0f; private set
    var strength = 0f; private set
    /** Draft px. */
    var thick = 2f; private set
    var sheen = -400f; private set

    fun frame(a: Float, dx: Float, beams: Float, swing: Float, glass: Float) {
        val t = a.coerceIn(0f, 1.6f)
        val sw = swing.coerceIn(0f, 1.5f)
        pose(t, dx, 0.30f, 0.24f, 0.44f, 0.84f, 10f * sw * PI.toFloat() / 180f, 40f * sw * PI.toFloat() / 180f, 0.12f, 40f, 0f)
        // The lamp stands behind the pane's upper middle and goes with it.
        lampX = cx + (-90f - 260f * live) * scale * u
        lampY = cy - 520f * scale * u
        strength = beams.coerceIn(0f, 2f) * r10Smooth(0.02f, 0.2f, t) * (1f - r10Smooth(0.5f, 0.86f, t))
        thick = 2f + 34f * glass.coerceIn(0f, 2f) * live
        sheen = r10Lerp(-400f, 2200f, r10Smooth(0.02f, 0.6f, t))
        dim = 0.66f * r10Smooth(0f, 0.2f, t) * (1f - r10Smooth(0.72f, 1.0f, t))
    }

    companion object {
        const val EYE = 3600f
        const val REACH = 0.92f
    }
}

/**
 * Mirror's pane at [a] seconds: the pose, the floor it stands on (the world height of its foot, dp, and how much of
 * the floor is there), its thickness and where the sheen is.
 */
internal class MirrorRig(W: Float, H: Float, restX: Float, restY: Float, restScale: Float) : LeanPose(W, H, restX, restY, restScale) {
    var floorY = H; private set
    var floor = 0f; private set
    /** Draft px. */
    var thick = 2f; private set
    var sheen = -400f; private set

    fun frame(a: Float, dx: Float, floorDial: Float, glass: Float) {
        val t = a.coerceIn(0f, 1.6f)
        pose(t, dx, 0.32f, 0.26f, 0.50f, 0.86f, 0f, -16f * PI.toFloat() / 180f, 0.36f, 0f, -190f, omega = 8.6f)
        // The pane stands on the floor: the floor is wherever its foot is.
        floorY = cy + H / 2 * scale
        floor = floorDial.coerceIn(0f, 1f) * r10Smooth(0.04f, 0.24f, t) * (1f - r10Smooth(0.60f, 0.90f, t))
        thick = 2f + 30f * glass.coerceIn(0f, 2f) * live
        sheen = r10Lerp(-400f, 2200f, r10Smooth(0.02f, 0.62f, t))
        dim = 0.84f * r10Smooth(0f, 0.2f, t) * (1f - r10Smooth(0.74f, 1.0f, t))
    }

    companion object {
        const val EYE = 3600f
    }
}

/** What both programs share: the leaning plane in the drafts' units, and the actions' tray. */
private const val LEAN_AGSL = ROUND_SIX_TRAY + """
uniform float4 uPose;   // middle x, y (dp), scale, corner radius (dp)
uniform float3 uC0;     // the leaning screen's own x axis as seen from the front
uniform float3 uC1;     // its y axis
uniform float3 uC2;     // its outward axis
uniform float4 uEye;    // eye distance (draft px), app dim, live, shadow dial

// One draft pixel in dp: the programs below work on a screen 1080 wide.
float unit() { return uPhone.x / 1080.0; }
float2 full() { return uPhone / unit(); }
float3 picAt(float2 q, float s) {
  float2 at = clamp(q, float2(0.0), full()) * unit();
  return mix(sharpAt(at), sharpQ(at), clamp((0.68 - s) / 0.36, 0.0, 1.0));
}
float3 softAt(float2 q) { return blurSAt(clamp(q, float2(0.0), full()) * unit()); }
float3 wideAt(float2 q) { return blurLAt(clamp(q, float2(0.0), full()) * unit()); }
float3 toLocal(float3 v) { return float3(dot(v, uC0), dot(v, uC1), dot(v, uC2)); }
// The eye's ray through screen point P (draft px), in the leaning screen's own space: origin and direction.
float3 eyeO() { float2 S = full(); return toLocal(float3(S * 0.5, uEye.x) - float3(uPose.xy / unit(), 0.0)) / uPose.z; }
float3 eyeD(float2 P) { float2 S = full(); return toLocal(float3(P, 0.0) - float3(S * 0.5, uEye.x)) / uPose.z; }
float boxS(float2 q) { float2 S = full(); return sdBox(q, S * 0.5, S * 0.5, uPose.w / unit() / uPose.z) * uPose.z; }
// The actions' glass, laid first; returns what it leaves of the app's light.
float4 layTray(float2 p, inout float k) {
  float4 acc = float4(0.0);
  if (uTray2.y > 0.0) {
    float3 cc = mix(uPal0, uPal1, 0.5);
    float x0 = uTray.x - uTray.z;
    float xr = x0 + 2.0 * uTray.z * uTray2.y;
    float dT = max(trayAt(p), p.x - xr);
    k *= 1.0 - 0.24 * soft(max(trayAt(p - float2(0.0, 7.0)), p.x - xr - 10.0), 20.0);
    if (dT < 2.0 / uDp) {
      float3 tc = trayColour(p, trayAt(p), cc);
      tc += float3(0.78, 0.88, 1.0) * 0.5 * exp(-(xr - p.x) / 2.2) * step(uTray2.y, 0.999);
      acc = over(acc, tc, cover(dT));
    }
  }
  return acc;
}
"""

internal const val SHOT_SWELL_AGSL = LEAN_AGSL + """
uniform float4 uSea;    // wave height (draft px), time (s), 0, light dial
uniform float4 uOm;     // each wave train's angular speed: sqrt(gravity * wave number)

float wave1(float2 q, float2 d, float kk, float w, float a, float ph) {
  // A cosine made without sin (the sea is read many times a pixel): a smoothed triangle wave, within 2% of it.
  float x = fract((kk * dot(q, d) - w * uSea.y * 6.0 + ph) * 0.1591549 + 0.25);
  float tr = abs(2.0 * x - 1.0);
  float s = 1.0 - tr * tr * (3.0 - 2.0 * tr);
  // A sharper crest and a broad trough (close to s to the power 1.5).
  return a * (2.0 * s * (0.42 + 0.58 * s) - 1.0);
}
float sea(float2 q) {
  float2 S = full();
  // Three trains: direction, wave number 2 pi / length (1150, 640 and 400 draft px), and its own speed from the phone.
  // (The draft had a fourth, 250 px long and 3.5% of the height; it cost a quarter of the work and could not be seen.)
  float h = wave1(q, float2(0.11915, 0.99288), 0.0054636, uOm.x, 0.50, 0.6) + wave1(q, float2(-0.26963, 0.96296), 0.0098175, uOm.y, 0.26, 2.1)
    + wave1(q, float2(0.38723, 0.92199), 0.0157080, uOm.z, 0.125, 4.2);
  // Held flat along the picture's edge, as water is by the wall of a tank.
  float e = min(min(q.x, S.x - q.x), min(q.y, S.y - q.y));
  return h * uSea.x * ss(0.0, 150.0, e);
}

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float un = unit();
  float2 P = p / un;
  float2 S = full();
  float sc = max(uPose.z, 0.05);
  float live = uEye.z;
  float k = 1.0 - uEye.y;
  float4 acc = layTray(p, k);

  float3 ol = eyeO();
  float3 dl = eyeD(P);
  float hit = 0.0;
  float Hm = uSea.x * 1.05 + 1.0;
  if (dl.z < 0.0) {
    float t0 = max((Hm - ol.z) / dl.z, 0.0);
    float t1 = (-Hm - ol.z) / dl.z;
    float t = (0.0 - ol.z) / dl.z;
    // Only rays that pass near the picture meet the sea; the rest of the screen is the app.
    float near = boxS((ol + dl * t).xy + S * 0.5);
    if (near > (uSea.x * 3.5 + 30.0) * sc) {
      t = -1.0;
    } else if (uSea.x > 0.5) {
      // Six steps down through the layer the waves live in find the two points the surface lies between; then
      // the crossing is found by straight-line guesses (twice, then once more), which lands far closer than halving.
      float ta = t0;
      float3 c0 = ol + dl * ta;
      float fa = c0.z - sea(c0.xy + S * 0.5);
      float tb = ta;
      float fb = fa;
      float found = 0.0;
      float dt = (t1 - t0) / 6.0;
      for (int i = 0; i < 6; i++) {
        tb = ta + dt;
        float3 c = ol + dl * tb;
        fb = c.z - sea(c.xy + S * 0.5);
        if (fb < 0.0) { found = 1.0; break; }
        ta = tb;
        fa = fb;
      }
      if (found > 0.5) {
        for (int i = 0; i < 2; i++) {
          float tm = ta + (tb - ta) * fa / max(fa - fb, 0.0001);
          float3 c = ol + dl * tm;
          float fm = c.z - sea(c.xy + S * 0.5);
          if (fm < 0.0) { tb = tm; fb = fm; } else { ta = tm; fa = fm; }
        }
        t = ta + (tb - ta) * fa / max(fa - fb, 0.0001);
      } else {
        t = t1;
      }
    }
    float3 pos = ol + dl * t;
    float2 q = pos.xy + S * 0.5;
    float d = boxS(q);
    float al = t < 0.0 ? 0.0 : 1.0 - ss(-1.2, 1.2, d);
    if (al > 0.0) {
      float e = 6.0;
      float hc = sea(q);
      float2 g = float2(sea(q + float2(e, 0.0)) - hc, sea(q + float2(0.0, e)) - hc) / e;
      float3 n = normalize(float3(-g, 1.0));
      float3 v = normalize(-dl);
      // The picture is in the water: seen through the surface it is bent by the slope.
      float2 qq = q - n.xy * (30.0 + 0.2 * uSea.x) * live;
      float3 pic = picAt(qq, sc);
      float up = clamp(hc / max(uSea.x, 1.0), -1.0, 1.0);
      float3 wide = wideAt(qq);
      // Crests are thin and let light through; troughs are deep.
      float3 c2 = pic * (1.0 + 0.22 * live * up);
      c2 = mix(c2, sat3(pic, 1.3) * 1.15 + sat3(wide, 1.5) * 0.10, 0.35 * live * ss(0.2, 1.0, up));
      c2 *= 1.0 - 0.30 * live * ss(0.0, 1.0, -up);
      // Sky: the far, upper light of the picture itself, soft.
      float3 sky = sat3(wideAt(float2(540.0, 260.0) + n.xy * 900.0), 1.35) * 1.25 + float3(0.05, 0.07, 0.12);
      // A pale screen must not make a white sky: its light is held to a mid tone.
      sky *= min(1.0, 0.50 / max(luma(sky), 0.05));
      float fr = pow(1.0 - max(dot(n, v), 0.0), 3.0) * live;
      float facing = ss(0.05, 0.7, dot(n.xy, float2(0.0, -1.0)) * 2.2 + fr * 2.0);
      c2 = mix(c2, sky, clamp(fr * 0.9 + 0.16 * facing * live, 0.0, 0.8) * min(uSea.w, 1.5));
      // A moon low over the far edge: its light runs down the sea toward you, soft, never a sparkle.
      float3 L = normalize(float3(0.10, -0.80, 0.59));
      float nh = max(dot(n, normalize(L + v)), 0.0);
      c2 += (float3(1.0, 0.97, 0.92) * pow(nh, 70.0) * 0.55 + (sat3(sky, 1.2) + float3(0.25)) * pow(nh, 22.0) * 0.34) * live * uSea.w;
      // Far water fades a little into the dark.
      float depth = (pos.x * uC0.z + pos.y * uC1.z) * sc;
      c2 *= 1.0 - 0.34 * live * clamp(-depth / 1100.0, -0.2, 1.0);
      // At rest: a hair of light on the card's edge.
      c2 += float3(0.8, 0.9, 1.0) * 0.20 * (1.0 - live) * step(0.01, 1.0 - sc) * exp(-abs(d + 1.5) / 1.5) * step(d, 0.5);
      acc = over(acc, c2, al);
      hit = al;
    }
  }
  if (hit < 1.0) {
    // The standing-off screen's shadow on the app.
    float3 Ls = normalize(float3(-0.3, -0.36, 0.88));
    float3 o2 = toLocal(float3(P, -150.0 * live - 1.0) - float3(uPose.xy / un, 0.0)) / sc;
    float3 d2 = toLocal(Ls) / sc;
    float tt = -o2.z / d2.z;
    if (tt > 0.0) {
      float dd = boxS((o2 + d2 * tt).xy + S * 0.5);
      k *= 1.0 - 0.5 * uEye.w * (1.0 - ss(-60.0, 80.0, dd)) * ss(0.0, 0.25, live + 0.2 * step(0.01, 1.0 - sc));
    }
  }
  return outp(acc, k, 0.0, float3(0.0), float3(0.0));
}
"""

internal const val SHOT_BEAM_AGSL = LEAN_AGSL + """
uniform float4 uLamp;   // lamp on screen x, y (dp), strength, reach
uniform float4 uPane;   // thickness (draft px), sheen position, glass dial, 0

// Where the eye's ray through P meets the pane's face at height th: xy in picture px, z the distance to its edge, w inside.
float4 pane(float2 P, float th) {
  float3 ol = eyeO();
  float3 dl = eyeD(P);
  float t = (th - ol.z) / dl.z;
  float2 q = (ol + dl * t).xy + full() * 0.5;
  return float4(q, boxS(q), step(0.0, t));
}

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float un = unit();
  float2 P = p / un;
  float2 S = full();
  float sc = max(uPose.z, 0.05);
  float live = uEye.z;
  float k = 1.0 - uEye.y;
  float4 acc = layTray(p, k);

  // Darker, greyer screens get more light, so the shafts are there on every screen.
  float mean = (luma(wideAt(S * float2(0.3, 0.22))) + luma(wideAt(S * float2(0.6, 0.5))) + luma(wideAt(S * float2(0.4, 0.8)))) / 3.0;
  float ex = clamp(0.26 / max(mean, 0.04), 0.45, 2.6);

  float4 qf = pane(P, uPane.x);
  float4 q = pane(P, 0.0);
  float af = (1.0 - ss(-1.2, 1.2, qf.z)) * qf.w;
  float ab = (1.0 - ss(-1.2, 1.2, q.z)) * q.w;
  float al = max(af, ab);
  // Only one face is met: this is the pane's side wall.
  float side = al * (1.0 - min(af, ab));
  float3 pic = picAt(q.xy, sc);
  // Lit from behind: bright glass blooms, dark glass stays deep.
  float3 glow = softAt(q.xy);
  // What is already bright takes little more light, so pale things keep their detail.
  float room = 1.0 - ss(0.35, 0.9, luma(pic));
  float3 glass = pic * (1.0 + 0.12 * live * room) + sat3(glow, 1.5) * luma(glow) * 0.34 * live * room;
  float3 wallc = sat3(wideAt(clamp(q.xy, float2(20.0), S - float2(20.0))), 1.5) * (1.1 + 1.2 * live) * ex + float3(0.10, 0.12, 0.16);
  glass = mix(glass, wallc, side);
  // Sheen on the front face: one broad band that crosses the pane as it turns.
  float band1 = exp(-sq((qf.x * 0.55 + qf.y * 0.32 - uPane.y) / 260.0));
  glass += float3(0.75, 0.85, 1.0) * band1 * 0.16 * af * live * uPane.z;
  float edge = exp(-abs(qf.z + 2.5) / 2.2) * step(qf.z, 0.5);
  glass += float3(0.85, 0.92, 1.0) * edge * (0.2 + 0.5 * live * uPane.z);

  // Shafts: the pane's own light, gathered along the line from here back to the lamp.
  float3 shaft = float3(0.0);
  float3 proj = float3(0.0);
  if (uLamp.z > 0.0) {
    float2 lamp = uLamp.xy / un;
    float2 dir = lamp - P;
    // The readings start a little apart from pixel to pixel in a fine even pattern (never white noise, which shows as grain).
    float jit = fract(52.9829189 * fract(dot(xy, float2(0.06711056, 0.00583715))));
    float wsum = 0.0;
    float3 ol = eyeO();
    float2 half1 = S * 0.5;
    for (int i = 0; i < 6; i++) {
      float f = (float(i) + jit) / 6.0 * uLamp.w;
      float3 dl = eyeD(P + dir * f);
      float2 sq1 = (ol - dl * (ol.z / dl.z)).xy;
      float2 inside = half1 - abs(sq1);
      float in1 = clamp(min(inside.x, inside.y) * sc * 0.5, 0.0, 1.0) * step(dl.z, 0.0);
      float w = sq(1.0 - f) * sqrt(1.0 - f);
      if (in1 > 0.0) {
        // Near the pane the shafts keep each bright thing's own shape; farther along they come from the wider, softer picture.
        float3 c = mix(softAt(sq1 + half1), wideAt(sq1 + half1), 0.55);
        float chroma = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
        shaft += sat3(c, 1.5) * ss(0.10, 0.55, luma(c) + 0.35 * chroma) * in1 * w;
      }
      wsum += w;
    }
    shaft /= max(wsum, 0.001);
    // The lamp throws the pane's colours, large and soft, onto the app behind it.
    float4 pr = pane(lamp + (P - lamp) / 1.55, 0.0);
    proj = sat3(wideAt(pr.xy), 1.5) * (1.0 - ss(-200.0, 120.0, pr.z)) * pr.w;
    float far = length(P - lamp);
    // The app's soft picture is blurrier than the draft's, so more of it passes as bright: 0.78 brings the shafts to the draft's strength.
    shaft *= 0.78 * ex * uLamp.z * (1.0 + 0.25 * (1.0 - ss(0.0, 900.0, far)));
    proj *= uLamp.z * 0.42 * ex;
  }
  // The pane's shadow on the app.
  float4 s2 = pane(P + float2(26.0, 40.0) * (0.4 + live), 0.0);
  k *= 1.0 - 0.42 * uEye.w * (1.0 - ss(-40.0, 60.0, s2.z)) * s2.w * ss(0.0, 0.3, live + 0.3 * step(0.01, 1.0 - sc));

  if (al > 0.0) { acc = over(acc, glass + shaft * 0.55 * mix(1.0, room, 1.0 - side), al); }
  // The shafts light the air in front of everything; over the app they and the thrown colours are added light.
  return outp(acc, k, 0.0, float3(0.0), shaft * 1.9 + proj);
}
"""

internal const val SHOT_MIRROR_AGSL = LEAN_AGSL + """
uniform float4 uFloor;  // the floor's world height (dp), how much floor, reflection dial, light dial
uniform float4 uPane;   // thickness (draft px), sheen position, glass dial, 0

// Where a ray (origin O, direction d, both in the screen's world, draft px) meets the pane's face at height th:
// xy in picture px, z the distance to its edge, w how far along the ray (0 or less: behind).
float4 meet(float3 O, float3 d, float th) {
  float3 ol = toLocal(O - float3(uPose.xy / unit(), 0.0)) / uPose.z;
  float3 dl = toLocal(d) / uPose.z;
  float t = (th - ol.z) / dl.z;
  float2 q = (ol + dl * t).xy + full() * 0.5;
  return float4(q, boxS(q), t);
}

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float un = unit();
  float2 P = p / un;
  float2 S = full();
  float sc = max(uPose.z, 0.05);
  float live = uEye.z;
  float k = 1.0 - uEye.y;
  float4 acc = layTray(p, k);

  float mean = (luma(wideAt(S * float2(0.3, 0.22))) + luma(wideAt(S * float2(0.6, 0.5))) + luma(wideAt(S * float2(0.4, 0.8)))) / 3.0;
  float ex = clamp(0.26 / max(mean, 0.04), 0.6, 2.4);

  float3 E = float3(S * 0.5, uEye.x);
  float3 rd = normalize(float3(P, 0.0) - E);
  float4 qf = meet(E, rd, uPane.x);
  float4 q = meet(E, rd, 0.0);
  float af = (1.0 - ss(-1.2, 1.2, qf.z)) * step(0.0001, qf.w);
  float ab = (1.0 - ss(-1.2, 1.2, q.z)) * step(0.0001, q.w);
  float al = max(af, ab);
  float side = al * (1.0 - min(af, ab));
  float3 pic = picAt(q.xy, sc);
  float3 wallc = sat3(wideAt(clamp(q.xy, float2(20.0), S - float2(20.0))), 1.5) * (1.0 + 1.0 * live) * ex + float3(0.10, 0.12, 0.16);
  float3 glass = mix(pic, wallc, side);
  float band1 = exp(-sq((qf.x * 0.55 + qf.y * 0.32 - uPane.y) / 260.0));
  glass += float3(0.75, 0.85, 1.0) * band1 * 0.14 * af * live * uPane.z;
  float edge = exp(-abs(qf.z + 2.5) / 2.2) * step(qf.z, 0.5);
  glass += float3(0.85, 0.92, 1.0) * edge * (0.2 + 0.45 * live * uPane.z);

  float3 g = float3(0.0);
  // The floor: everything below the horizon, as far as the eye's ray meets it.
  float Yf = uFloor.x / un;
  if (uFloor.y > 0.0 && rd.y > 0.0005) {
    float tf = (Yf - E.y) / rd.y;
    float3 F = E + rd * tf;
    // The horizon is soft: the floor comes out of the dark.
    float fl = uFloor.y * ss(S.y * 0.5, S.y * 0.5 + 70.0, P.y);
    // Black glass: the app behind is nearly gone under it.
    k *= 1.0 - 0.965 * fl;
    // The mirrored ray.
    float4 m = meet(F, float3(rd.x, -rd.y, rd.z), 0.0);
    float dist = max(m.w, 0.0);
    float inr = (1.0 - ss(-30.0, 30.0, m.z)) * step(0.0001, m.w);
    float3 fcol = float3(0.0);
    if (inr > 0.0) {
      // A wet floor draws the reflection out toward you: read it at five heights, farther apart the farther it travelled.
      float spread = (4.0 + dist * 0.17) / sc;
      float far = clamp(dist / 1100.0, 0.0, 1.0);
      float3 refl = float3(0.0);
      float ws = 0.0;
      for (int i = 0; i < 5; i++) {
        float fi = float(i) - 2.0;
        float w = exp(-fi * fi * 0.32);
        float2 uu = m.xy + float2(0.0, fi * spread);
        float inside = step(0.0, uu.y) * step(uu.y, S.y) * step(0.0, uu.x) * step(uu.x, S.x);
        // (The app's widest blur is far softer than the draft's far reading and lost the icons: the soft picture keeps them.)
        refl += mix(sharpQ(clamp(uu, float2(0.0), S) * un), softAt(uu), far) * w * inside;
        ws += w;
      }
      refl /= ws;
      // A glancing floor mirrors more; the reflection dies away with the way the light travelled.
      float fres = mix(1.0, 0.62, clamp(rd.y * 3.2, 0.0, 1.0));
      fcol = sat3(refl, 1.3) * fres * exp(-dist / 2600.0) * inr * 1.5 * uFloor.z;
    }
    // The pool of light the pane lays on the floor, in front of it and behind it.
    float3 Fl = toLocal(F - float3(uPose.xy / un, 0.0)) / sc;
    float along = clamp(Fl.x + S.x * 0.5, 0.0, S.x);
    float off = abs(Fl.z) * sc;
    float beyond = max(abs(Fl.x) - S.x * 0.5, 0.0) * sc;
    float3 pool = sat3(wideAt(float2(along, S.y * 0.79)), 1.5) * 0.55 + sat3(wideAt(float2(along, S.y * 0.415)), 1.5) * 0.45;
    float fall = exp(-beyond / 420.0) / (1.0 + sq(off / 330.0));
    fcol += pool * fall * 0.85 * ex * mix(1.0, 0.7, step(Fl.z, 0.0)) * uFloor.w;
    // Where the pane stands: a dark line, then its brightest light.
    fcol *= 1.0 - 0.6 * exp(-off / 9.0) * step(beyond, 1.0);
    g += fcol * fl * live;
    // Far away the floor meets a thin dawn of the screen's own colour.
    g += sat3(wideAt(S * 0.5), 1.6) * 0.42 * ex * uFloor.y * live * uFloor.w * exp(-sq((P.y - (S.y * 0.5 + 7.0)) / 30.0));
  }
  // Soft light in the air round the pane.
  g += sat3(wideAt(q.xy), 1.5) * 0.16 * ex * live * exp(-max(q.z, 0.0) / 190.0) * step(0.0001, q.w);

  if (al > 0.0) { acc = over(acc, glass, al); }
  return outp(acc, k, 0.0, float3(0.0), g);
}
"""
