package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi

/** Each material compiles on its first draw and retains its shader and paint for subsequent frames. */
internal class NavPillGemLooks(private val density: Float) {
    fun isGem(style: NavPillStyle) = when (style) {
        NavPillStyle.PLAIN, NavPillStyle.TAFFY, NavPillStyle.AURORA,
        NavPillStyle.INK_TUBE, NavPillStyle.LANTERN -> false
        else -> true
    }

    fun draws(style: NavPillStyle) = Build.VERSION.SDK_INT >= 33 && isGem(style)

    private val renderers = mutableMapOf<NavPillStyle, Renderer>()

    fun draw(canvas: Canvas, look: NavPillLook, motion: NavPillMotion, cx: Float, cy: Float, alpha: Float, wallpaper: IntArray) {
        if (Build.VERSION.SDK_INT < 33) return
        val gem = renderers.getOrPut(look.style) { Renderer(look.style) }
        gem.draw(canvas, look, motion, cx, cy, alpha, wallpaper)
    }

    @RequiresApi(33)
    private inner class Renderer(style: NavPillStyle) {
        private val shader = RuntimeShader(gemSource(style))
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.shader = shader }

        fun draw(canvas: Canvas, look: NavPillLook, motion: NavPillMotion, cx: Float, cy: Float, alpha: Float, wallpaper: IntArray) {
            // The earlier five were calibrated with one extra pixel on each edge.
            val padding = if (look.style.ordinal <= NavPillStyle.OPAL.ordinal) 2f else 0f
            val width = look.widthDp * density + padding
            val height = look.thicknessDp * density + padding
            val react = look.react / 100f
            val pull = (motion.pull * react).coerceAtMost(1f)
            shader.setFloatUniform("uPxPerDp", density)
            shader.setFloatUniform("sizeDp", width / density, height / density)
            shader.setFloatUniform("press", (motion.press * react).coerceAtMost(1f))
            shader.setFloatUniform("pull", pull)
            shader.setFloatUniform("side", (motion.side * react).coerceIn(-1f, 1f))
            shader.setFloatUniform("time", motion.idleTime)
            val angle = if (look.style.ownColours) 0f else Math.toRadians((look.hue - look.style.hue).toDouble()).toFloat()
            shader.setFloatUniform("dials", angle, look.colour / 100f, look.brightness / 100f)
            setColour("primary", wallpaper[0])
            setColour("secondary", wallpaper[1])
            setColour("tertiary", wallpaper[2])

            val margin = maxOf(14f * density, height * 1.5f)
            val right = maxOf(width, height) / 2f + margin
            val bottom = height / 2f + margin
            val top = -bottom - pull * 10f * density
            val save = canvas.save()
            try {
                canvas.translate(cx, cy)
                if (alpha < 1f) canvas.saveLayerAlpha(-right, top, right, bottom, (alpha * 255f).toInt().coerceIn(0, 255))
                canvas.drawRect(-right, top, right, bottom, paint)
            } finally {
                canvas.restoreToCount(save)
            }
        }

        private fun setColour(name: String, argb: Int) {
            shader.setFloatUniform(name, Color.red(argb) / 255f, Color.green(argb) / 255f, Color.blue(argb) / 255f)
        }
    }
}

private fun gemSource(style: NavPillStyle): String {
    val material = when (style) {
        NavPillStyle.OPAL -> legacyMaterial(0, OPAL, OPAL_FIRE)
        NavPillStyle.EMERALD -> legacyMaterial(1, EMERALD)
        NavPillStyle.CHERRY -> legacyMaterial(2, CHERRY)
        NavPillStyle.GLASS -> legacyMaterial(3, GLASS)
        NavPillStyle.CATS_EYE -> legacyMaterial(5, CATS_EYE)
        NavPillStyle.STEP_CUT -> ROUND_FOUR + STEP_CUT
        NavPillStyle.CANDY -> ROUND_FOUR + CANDY
        NavPillStyle.NEBULA -> ROUND_FOUR + NEBULA
        NavPillStyle.TOURMALINE -> ROUND_FOUR + TOURMALINE
        NavPillStyle.ABALONE -> ROUND_FOUR + ABALONE
        else -> error("No gem shader for ${style.id}")
    }
    return PRELUDE + material + SAMPLE_MAIN
}

private fun legacyMaterial(type: Int, body: String, helpers: String = "") =
    "const float uPillType = $type.0;\n" + helpers + LEGACY_START + body + LEGACY_END

private const val PRELUDE = """
uniform float uPxPerDp;
uniform float2 sizeDp;
uniform float press;
uniform float pull;
uniform float side;
uniform float time;
uniform float3 dials;
uniform float3 primary;
uniform float3 secondary;
uniform float3 tertiary;

// Design coordinates use the same thickness-based scale on both axes.
float halfWidth(float scale) { return 0.5 * max(sizeDp.x, sizeDp.y) * scale; }
float repeatPeriod(float width, float designWidth) {
  return width / max(1.0, floor(width / designWidth + 0.5));
}

const float DP_W = 411.43;
const float DP_H = 918.1;
const float STRIP_MID = 18.1;

const float TAU = 6.28318530718;

// Introduce the moving light continuously from the approved resting exposure.
float idleLight() { return smoothstep(0.0, 1.15, time); }
float travelingLight(float u, float period) {
  float crest = 0.5 + 0.5 * cos(TAU * (u - fract(time / period)));
  return idleLight() * crest * crest * crest * crest;
}

float sq(float x) { return x*x; }
float ramp(float a, float b, float x) {
    float t = clamp((x-a)/(b-a), 0.0, 1.0);
    return t*t*(3.0-2.0*t);
}

float3 srgbToLin(float3 c) {
  return pow(max(c, float3(0.0)), float3(2.2));
}
float3 linToSrgb(float3 c) {
  return pow(max(c, float3(0.0)), float3(1.0 / 2.2));
}
float3 softTonemap(float3 c) {
  float3 x = max(c, float3(0.0));
  float3 hi = 0.80 + (x - 0.80) / (max(1.0 + (x - 0.80) * 1.25, float3(0.001)));
  return mix(x, hi, smoothstep(float3(0.72), float3(0.90), x));
}
float ign(float2 p) {
  return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715))));
}

float3 sampleBgBlurLin(float2 uv) {
    float3 sideColor = mix(primary, secondary, ramp(0.12, 0.88, uv.x + 0.30*(uv.y-0.35)));
    float3 light = mix(sideColor, secondary, 0.55*ramp(0.2, 0.68, uv.y));
    return srgbToLin(mix(tertiary * 0.32, light, ramp(0.0, 0.44, uv.y)));
}
float3 sampleBgLin(float2 dpCoord) { return sampleBgBlurLin(dpCoord / float2(DP_W, DP_H)); }
float sdRoundedBox(float2 p, float2 b, float r) {
  float2 q = abs(p) - b + r;
  return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}
void evalPill(float2 p, float halfW, float R, out float d2, out float3 N, out float rLoc, out float2 spineXY, out float uAlong) {
  float halfL = max(0.0, halfW - R);
  float qx = clamp(p.x, -halfL, halfL);
  spineXY = float2(qx, 0.0);
  rLoc = R;
  float2 v = p - spineXY;
  float rho = length(v);
  d2 = rho - R;
  float z = sqrt(max(0.0, R * R - rho * rho));
  N = normalize(float3(v, max(z, 1e-4)));
  uAlong = clamp(p.x / halfW, -1.0, 1.0);
}
void evalSoftboxStudio(float2 p, float3 N, float halfW, float rLoc, float pullIn, float softness,
                       out float broadWin, out float hotCore, out float lowerFill) {
  float u = p.x + N.x * rLoc * 1.55;
  float nyCurved = N.y + 0.18 * (N.x * N.x);

  float vCenter = 0.48;
  float vHalf   = 0.30;

  float boxHalfW = max(rLoc * 0.60, halfW - rLoc * pullIn);
  float boxHalfH = vHalf * rLoc * 1.15;
  float cornerR  = min(boxHalfW * 0.55, boxHalfH * 0.90);

  float2 qWin = float2(u, (nyCurved - vCenter) * rLoc * 1.15);
  float dWin = sdRoundedBox(qWin, float2(boxHalfW, boxHalfH), cornerR);

  float edgeFeather = rLoc * softness;
  float winMask = ramp(edgeFeather, -edgeFeather * 0.55, dWin);

  float vNorm = clamp((nyCurved - (vCenter - vHalf)) / (2.0 * vHalf), 0.0, 1.0);
  float gradDown = pow(ramp(0.0, 0.90, vNorm), 1.65);
  float topCrown = ramp(0.87, 0.68, N.y);
  float hGrad = 0.84 + 0.16 * exp(-sq((p.x + halfW * 0.18) / max(halfW * 0.62, 10.0)));

  broadWin = winMask * gradDown * topCrown * hGrad;

  float2 qCore = float2((u + boxHalfW * 0.16) / max(boxHalfW * 0.36, 5.5), (nyCurved - 0.63) / 0.11);
  hotCore = exp(-dot(qCore, qCore) * 1.55) * winMask * topCrown;

  float2 qLow = float2((u - boxHalfW * 0.28) / max(boxHalfW * 0.30, 6.0), (nyCurved + 0.55) / 0.13);
  lowerFill = exp(-dot(qLow, qLow) * 1.80) * ramp(0.12, 0.44, N.z);
}

float3 sampleStudioEnv(float3 Psurf, float3 R, float wallMix) {
  float3 ceilCol = float3(0.22,0.24,0.36);
  float3 midDark = float3(0.010,0.008,0.026);
  float3 floorCol = float3(0.045,0.024,0.095);
  float upT   = ramp(-0.04, 0.78, R.y);
  float downT = ramp(-0.04, -0.70, R.y);
  float3 env = mix(midDark, ceilCol, upT);
  env = mix(env, floorCol, downT);

  float horz = exp(-sq((R.y + 0.04) / 0.24));
  env *= mix(1.0, 0.20, horz);

  float2 bgUV = float2(
    clamp(0.5 + (Psurf.x / DP_W) * 1.1 + R.x * 0.26, 0.04, 0.96),
    clamp(0.28 + R.y * 0.20, 0.06, 0.78)
  );
  float3 wallCol = sampleBgBlurLin(bgUV);
  float l = dot(wallCol, float3(0.2126, 0.7152, 0.0722));
  wallCol = max(float3(0.0), mix(float3(l), wallCol, 1.45) * 1.45);
  env = mix(env, wallCol, wallMix * (0.28 + 0.72 * ramp(0.20, -0.56, R.y)));
  return env;
}

void refractCapsule(float2 p, float3 N, float rLoc, float2 spineXY, float ior, float focalBoost,
                    out float2 hitDp, out float pathNorm, out float tirAmt) {
  float3 V = float3(0.0, 0.0, 1.0);
  float3 T1 = refract(-V, N, 1.0 / ior);

  float capWeight = ramp(0.0, 0.15, abs(N.x));
  float2 nYZ = N.yz;
  float2 tYZ = T1.yz;
  float sCyl = -2.0 * rLoc * dot(nYZ, tYZ) / max(dot(tYZ, tYZ), 0.12);
  float sSph = -2.0 * rLoc * dot(N, T1);
  float sExit = clamp(mix(sCyl, sSph, capWeight), 0.0, 2.2 * rLoc);

  pathNorm = clamp(sExit / (2.0 * rLoc), 0.0, 1.0);

  float3 PexitRel = rLoc * N + sExit * T1;
  float3 Nback = normalize(float3(PexitRel.x * capWeight, PexitRel.y, PexitRel.z));

  float3 T2 = refract(T1, -Nback, ior);
  tirAmt = 0.0;
  if (dot(T2, T2) < 0.001) {
    tirAmt = 1.0;
    T2 = reflect(T1, -Nback);
  }

  float zAbove = max(0.0, rLoc + PexitRel.z) + focalBoost;
  float2 exitXY = spineXY + PexitRel.xy;
  float tz = max(0.22, -T2.z);
  float2 disp = T2.xy * (zAbove / tz);
  float dLen = length(disp);
  float maxDisp = rLoc * 8.0;
  if (dLen > maxDisp) disp *= maxDisp / dLen;

  float2 finalLocal = exitXY + disp;
  hitDp = float2(DP_W * 0.5 + finalLocal.x, STRIP_MID + finalLocal.y);
}
float3 sampleLensWallpaper(float2 p, float3 N, float rLoc, float2 spineXY, float ior, out float pathNorm, out float tirAmt) {
  float2 hitDp;
  refractCapsule(p, N, rLoc, spineXY, ior, 14.0, hitDp, pathNorm, tirAmt);
  float2 lowDp = float2(hitDp.x, clamp(hitDp.y, 2.0, 42.0));
  float3 nearBg = sampleBgLin(lowDp);

  float flipV = 0.34 - N.y * 0.25; // bottom of glass refracts upper magenta/blue; top refracts lower indigo
  float lensU = clamp(0.5 + (p.x / DP_W) * 1.40 - N.x * 0.26, 0.06, 0.94);
  float3 bokehA = sampleBgBlurLin(float2(lensU, clamp(flipV, 0.10, 0.64)));
  float3 bokehB = sampleBgBlurLin(float2(clamp(lensU - N.x * 0.14, 0.06, 0.94), clamp(flipV - N.y * 0.10, 0.08, 0.68)));
  float3 wallRefr = mix(bokehA, bokehB, 0.42);

  float l = dot(wallRefr, float3(0.2126, 0.7152, 0.0722));
  wallRefr = max(float3(0.0), mix(float3(l), wallRefr, 1.38) * 1.12);

  float flankBend = 0.28 + 0.72 * ramp(0.10, 0.88, abs(N.y));
  return mix(nearBg * 1.45 + wallRefr * 0.22, wallRefr, flankBend);
}

float3 adjustColour(float3 c) {
  float3 axis = float3(0.577350269);
  float angle = dials.x;
  float3 rotated = c*cos(angle) + cross(axis,c)*sin(angle) + axis*dot(axis,c)*(1.0-cos(angle));
  return max(float3(0.0), mix(float3(dot(c,float3(0.2126,0.7152,0.0722))), rotated, dials.y))*dials.z;
}
"""

private const val OPAL_FIRE = """
// A continuous warp across the entire stone, including where adjacent fire patches overlap.
float mineralWarp(float2 p) {
  return 0.50 + 0.22*sin(dot(p,float2(1.51,0.82)))
              + 0.17*sin(dot(p,float2(-0.73,1.87))+1.2)
              + 0.11*sin(dot(p,float2(2.63,-1.28))+2.7);
}

float opalFootprint(float2 p, float3 T1, float depth, float2 center, float2 radii, float angle, float2 warp, out float hueT) {
  float2 q = p + T1.xy * depth + warp - center;
  float ca = cos(angle), sa = sin(angle);
  float2 rq = float2(q.x * ca - q.y * sa, q.x * sa + q.y * ca);
  float2 d = rq / radii;
  float contour = 0.18 * (mineralWarp(d * 1.35 + center * 0.17) - 0.5);
  float r = length(d) + contour;
  hueT = ramp(-0.95, 0.95, d.x * 0.85 + d.y * 0.45 + contour * 1.2);
  return ramp(1.22, 0.18, r) * exp(-r * r * 0.42);
}

// Advect two copies through the ends. At either end of the cycle only the original
// footprint contributes; both copies are fully visible during the handoff.
float opalPatch(float2 p, float3 T1, float depth, float2 center, float2 radii, float angle, float2 warp, out float hueT) {
  float phase = fract(time / (9.0 + depth * 1.4));
  float designWidth = 112.0 + 2.0 / uPxPerDp;
  float length = 2.0 * halfWidth((13.0 + 2.0 / uPxPerDp) / sizeDp.y);
  float width = repeatPeriod(length, designWidth);
  if (length > 1.5 * designWidth - 0.0001) {
    // Select a nearby patch. Its finite footprint dies before the cell boundary.
    float x = p.x - width * phase - center.x;
    float tile = floor(x / width + 0.5);
    float2 samplePoint = float2(x - tile * width + center.x, p.y + 0.8 * sin(p.x * 0.033));
    float weight = opalFootprint(samplePoint, T1, depth, center, radii, angle, warp, hueT);
    hueT = clamp(hueT + 0.32 * sin(TAU * fract(time / (12.0 + depth))), 0.0, 1.0);
    return weight * (1.0 - smoothstep(0.41, 0.5, abs(x / width - tile)));
  }
  float2 local = p - float2(phase * width, 0.0);
  float hueA, hueB;
  float a = opalFootprint(local, T1, depth, center, radii, angle, warp, hueA)
          * (1.0 - smoothstep(0.82, 1.0, phase));
  float b = opalFootprint(local + float2(width, 0.0), T1, depth, center, radii, angle, warp, hueB)
          * smoothstep(0.0, 0.18, phase);
  float weight = a + b;
  // A sole visible copy owns the hue even at the very faint edge of a patch.
  hueT = mix(hueA, hueB, b / (weight > 0.0 ? weight : 1.0));
  hueT = clamp(hueT + 0.32 * sin(TAU * fract(time / (12.0 + depth))), 0.0, 1.0);
  return weight;
}

float3 evalOpalFire(float2 p, float3 T1, float pathNorm) {
  float2 warpA = float2(
    mineralWarp(p * 0.042 + float2(1.7, 6.3)) - 0.5,
    mineralWarp(p * 0.052 + float2(8.4, 2.1)) - 0.5
  ) * 6.5;
  float2 warpB = float2(
    mineralWarp(p * 0.036 + float2(14.2, 3.8)) - 0.5,
    mineralWarp(p * 0.048 + float2(4.9, 11.6)) - 0.5
  ) * 5.2;

  float3 fire = float3(0.0);
  float ht;

  // 1. Broad sweeping emerald-to-aqua cloud spanning left-to-mid (depth 2.4, large 26 dp)
  {
    float w = opalPatch(p, T1, 2.4, float2(-32.0, -0.5), float2(15.5, 4.8), 0.12, warpA, ht);
    float3 c = mix(float3(0.01, 0.86, 0.36), float3(0.02, 0.78, 0.88), ht);
    fire += c * w * 0.88;
  }
  // 2. Deep indigo-violet veil tucked behind & overlapping left-center (depth 5.6, broad 22 dp)
  {
    float w = opalPatch(p, T1, 5.6, float2(-12.0, 1.4), float2(13.5, 4.6), -0.26, warpB, ht);
    float3 c = mix(float3(0.04, 0.48, 0.94), float3(0.42, 0.12, 0.98), ht);
    fire += c * w * 0.82;
  }
  // 3. Vivid warm ember red-orange flash nestled near center-right (shallow depth 1.5, 17 dp)
  {
    float w = opalPatch(p, T1, 1.5, float2(8.5, -0.8), float2(10.5, 4.1), -0.10, warpA * 0.75, ht);
    float3 c = mix(float3(1.00, 0.22, 0.03), float3(0.78, 0.06, 0.34), ht);
    fire += c * w * 0.96;
  }
  // 4. Luminous sea-emerald & cyan-mint broad flash across right-mid (depth 3.8, 24 dp)
  {
    float w = opalPatch(p, T1, 3.8, float2(27.5, 0.9), float2(14.0, 4.7), 0.19, warpB, ht);
    float3 c = mix(float3(0.01, 0.92, 0.48), float3(0.03, 0.82, 0.84), ht);
    fire += c * w * 0.88;
  }
  // 5. Smaller deep violet-to-crimson spark near far right cap (depth 2.9, 14 dp)
  {
    float w = opalPatch(p, T1, 2.9, float2(43.0, -1.1), float2(9.2, 3.8), -0.32, warpA * 0.8, ht);
    float3 c = mix(float3(0.34, 0.14, 0.96), float3(0.92, 0.16, 0.20), ht);
    fire += c * w * 0.78;
  }
  {
    float w = opalPatch(p, T1, 5.0, float2(-44.0, 1.6), float2(10.0, 3.7), 0.28, warpB * 0.9, ht);
    float3 c = mix(float3(0.02, 0.64, 0.88), float3(0.02, 0.88, 0.56), ht);
    fire += c * w * 0.72;
  }

  fire *= ramp(0.08, 0.50, pathNorm);
  return fire;
}
"""

private const val LEGACY_START = """
// Premultiplied ground light and coverage for compositing over the live app.
float4 groundLayer(float2 p, float halfW, float rAvg) {
  float hl = max(0.0, halfW-rAvg) + 2.0*pull;
  float2 q = p - float2(0.0,-rAvg*0.36-0.8);
  float dSh = length((q-float2(clamp(q.x,-hl,hl),0.0))*float2(1.0,1.24))-rAvg*(0.92+0.12*pull);

  float contactAO = exp(-pow(max(dSh,0.0)/1.8,1.6))*ramp(5.5,-2.0,dSh);
  float softDrop = exp(-pow(max(dSh+0.4,0.0)/4.8,1.6));
  float isGlass  = (uPillType > 2.5 && uPillType < 3.5) ? 1.0 : 0.0;
  float isCherry = (uPillType > 1.5 && uPillType < 2.5) ? 1.0 : 0.0;
  float isCat    = (uPillType > 4.5) ? 1.0 : 0.0;

  float shAmt = mix(0.78, 0.54, isGlass);
  shAmt = mix(shAmt, 0.90, max(isCherry, isCat));
  float mask = clamp((contactAO*0.70+softDrop*0.28)*shAmt,0.0,0.88);
  float3 light = float3(0.0);
  if (isCherry < 0.5 && isCat < 0.5) {
    float span = max(0.0,halfW-rAvg*1.15);
    float2 cv = float2(p.x-clamp(p.x,-span,span),p.y+rAvg+1.35);
    float ribbon = exp(-sq(cv.x/3.4)-sq(cv.y/(isGlass>0.5?1.25:1.85)));
    float footprint = ribbon*ramp(-rAvg+1.0,-rAvg-0.5,p.y);
    if (uPillType < 0.5 || isGlass > 0.5) {
      // Place the material's ribbon over the neutral shadow, independent of the wallpaper palette.
      float3 tint = isGlass > 0.5 ? float3(0.84,0.90,1.0) : float3(0.03,0.58,0.64);
      float opacity = footprint * (isGlass > 0.5 ? 0.14 : 0.09);
      float shadow = 1.0-pow(1.0-mask,1.0/2.2);
      float coverage = opacity + (1.0-opacity)*shadow;
      float3 rgb = linToSrgb(adjustColour(tint))*opacity/max(coverage,0.00001);
      return float4(srgbToLin(rgb)*coverage,coverage);
    }
    light = adjustColour(float3(0.03,0.88,0.38)*0.15)*footprint;
  }
  float coverage = max(1.0-pow(1.0-mask,1.0/2.2), max(max(light.r,light.g),light.b));
  // Encode the additive caustic over the palette's estimated ground, then let Android composite it.
  float3 bg = sampleBgLin(p + float2(DP_W*0.5,STRIP_MID));
  float3 contribution = max(float3(0.0),linToSrgb(bg*(1.0-mask)+light)-linToSrgb(bg)*(1.0-coverage));
  coverage = max(coverage,max(max(contribution.r,contribution.g),contribution.b));
  return float4(srgbToLin(contribution/max(coverage,0.00001))*coverage,coverage);
}

float4 shadeSample(float2 localDp) {
  float padding = 2.0 / uPxPerDp;
  float designHeight = ((uPillType == 1.0 || uPillType == 3.0) ? 15.0 : 13.0) + padding;
  float designWidth = (uPillType == 0.0 ? 112.0 : uPillType == 1.0 ? 92.0 :
                       uPillType == 2.0 ? 100.0 : uPillType == 3.0 ? 120.0 : 96.0) + padding;
  float scale = designHeight / sizeDp.y;
  float2 p = localDp * scale;
  float halfW = halfWidth(scale);
  float period = repeatPeriod(2.0 * halfW, designWidth);
  float rAvg = designHeight * 0.5;
  float4 ground = groundLayer(p,halfW,rAvg);
  p.y -= pull*10.0*scale;
  p.y /= 1.0 + 0.12*press*exp(-sq((p.x-side*halfW)/max(4.0,halfW*0.32)));
  if (abs(p.x) > halfW + 4.0 || abs(p.y) > rAvg + 4.0) {
    return ground;
  }

  float d2, rLoc, uAlong;
  float3 N;
  float2 spineXY;
  evalPill(p, halfW, rAvg, d2, N, rLoc, spineXY, uAlong);

  float aaWidth = 0.65 * scale / uPxPerDp;
  if (d2 > aaWidth * 1.5) {
    return ground;
  }

  float cov = ramp(aaWidth, -aaWidth, d2);
  float shift = side*3.0;
  float2 feature = p-float2(shift,0.0);
  float3 V = float3(0.0, 0.0, 1.0);
  float3 R = reflect(-V, N);
  float3 Psurf = float3(p, rLoc * N.z);
  float ndv = clamp(N.z, 0.0, 1.0);
  float fresBase = pow(max(1.0 - ndv, 0.0), 5.0);

  float broadWin, hotCore, lowerFill;
  evalSoftboxStudio(feature, N,halfW,rLoc,1.18,0.22,broadWin,hotCore,lowerFill);
  float endTaper  = pow(max(1.0 - abs(N.x) * 0.65, 0.0), 0.75);
  float cresInner = ramp(-0.24, -0.72, N.y) * ramp(-0.985, -0.78, N.y);
  float cresCore  = exp(-sq((N.y + 0.74) / 0.135)) * ramp(0.08, 0.36, ndv);
  float crescent  = (cresInner * 0.52 + cresCore * 0.92) * endTaper*(1.0+press*0.18);

  float rimBand  = pow(max(1.0 - ndv, 0.0), 3.4);
  float upperRim = ramp(-0.15, 0.85, N.y);

  float3 Lkey = normalize(float3(-0.10, 0.66, 0.74));
  float ndl = clamp(dot(N, Lkey), 0.0, 1.0);

  float3 pillLin = float3(0.0);
"""

private const val OPAL = """
    float2 refDp; float pathNorm, tirAmt;
    refractCapsule(p, N, rLoc, spineXY, 1.46, 10.0, refDp, pathNorm, tirAmt);
    float3 refrBg = mix(sampleBgLin(float2(refDp.x, clamp(refDp.y, 2.0, 42.0))), sampleBgBlurLin(refDp / float2(DP_W, DP_H)), 0.70);

    float3 sigma = float3(6.4, 3.2, 2.2);
    float3 trans = exp(-sigma * (0.65 + pathNorm * 1.55));

    float3 stoneDark = float3(0.0018, 0.0085, 0.017);
    float3 stoneMid  = float3(0.0045, 0.025,  0.042);
    float3 stoneLit  = float3(0.010,  0.052,  0.078);
    float3 stone = mix(stoneDark, stoneMid, ramp(0.05, 0.62, ndl));
    stone = mix(stone, stoneLit, ramp(0.55, 0.98, ndl) * 0.60);
    stone += float3(0.003, 0.024, 0.038) * (1.0 - pathNorm) * 0.50;

    float3 body = stone + refrBg * trans * 0.34;

    float3 T1 = refract(-V, N, 1.0 / 1.46);
    float3 fire = evalOpalFire(feature, T1, pathNorm);
    body += fire * (0.76 + 0.30 * ndl) * 1.02;

    body += float3(0.03, 0.44, 0.52) * crescent * 0.30;

    float F = 0.048 + 0.952 * fresBase;
    float3 env = sampleStudioEnv(Psurf, R, 0.38);
    pillLin = mix(body, env, clamp(F * 0.62, 0.0, 0.74));
    pillLin += float3(0.86, 0.94, 1.00) * broadWin * 0.33;
    pillLin += float3(1.00, 0.99, 1.00) * hotCore  * 0.64;
    pillLin += float3(0.45, 0.78, 0.88) * lowerFill * 0.09;

    float3 rimCol = mix(float3(0.015, 0.11, 0.16), float3(0.24, 0.62, 0.74), upperRim);
    pillLin = mix(pillLin, rimCol, rimBand * 0.44);
"""

private const val EMERALD = """
    float pathNorm, tirG, tTmp;
    float3 refrR = sampleLensWallpaper(feature, N, rLoc, spineXY, 1.56, tTmp, tirG);
    float3 refrG = sampleLensWallpaper(feature, N, rLoc, spineXY, 1.58, pathNorm, tirG);
    float3 refrB = sampleLensWallpaper(feature, N, rLoc, spineXY, 1.60, tTmp, tirG);
    float3 refrWall = float3(refrR.r, refrG.g, refrB.b);

    float3 sigma = float3(6.8, 0.88, 3.20);
    float3 trans = exp(-sigma * (0.25 + pathNorm * 1.85));

    float edgeThin = 1.0 - pathNorm;
    float3 deepBottle  = float3(0.0025, 0.064, 0.022); // sumptuous Colombian bottle-green core
    float3 midEmerald  = float3(0.007,  0.220, 0.078); // rich saturated emerald shoulder
    float3 brightEdge  = float3(0.028,  0.640, 0.220); // vivid luminous thin edges & rounded ends

    float coreBelt = exp(-sq((N.y + 0.04) / 0.40)) * ramp(0.28, 0.90, pathNorm);
    float3 gemBody = mix(deepBottle, midEmerald, ramp(0.05, 0.78, ndl * 0.76 + 0.24 * (0.5 + 0.5 * N.y)));
    gemBody = mix(gemBody, brightEdge, pow(edgeThin, 0.88) * 0.74);
    gemBody = mix(gemBody, deepBottle * 0.74, coreBelt * 0.72);

    float3 refrTinted = refrWall * trans * 1.15;
    float refrLum = dot(refrWall, float3(0.28, 0.52, 0.30));
    float3 body = gemBody * (0.70 + 0.65 * clamp(refrLum, 0.0, 1.25)) + refrTinted * 0.54;

    float3 cresCol = float3(0.06, 1.05, 0.38);
    float beam = travelingLight(feature.x / period - 0.10 * N.y, 10.0);
    body += float3(0.018, 0.20, 0.085) * beam * ndv;
    body += cresCol * crescent * (0.74 + beam * 0.78);
    float topInner = exp(-sq((N.y - 0.84) / 0.10)) * ramp(0.08, 0.35, ndv) * endTaper;
    body += float3(0.03, 0.48, 0.18) * topInner * 0.30;

    float F = 0.052 + 0.948 * fresBase;
    float3 env = sampleStudioEnv(Psurf, R, 0.30);
    pillLin = mix(body, env, clamp(F * 0.58, 0.0, 0.72));
    pillLin += float3(0.90, 1.00, 0.94) * broadWin * 0.44;
    pillLin += float3(0.98, 1.00, 0.99) * hotCore  * 0.80;
    pillLin += float3(0.35, 0.92, 0.56) * lowerFill * 0.12;

    float3 rimC = mix(float3(0.006, 0.14, 0.05), float3(0.24, 0.88, 0.44), upperRim);
    pillLin = mix(pillLin, rimC, rimBand * 0.48);
"""

private const val CHERRY = """
    float3 wineBlack  = float3(0.010, 0.0004, 0.0020);
    float3 cherryDeep = float3(0.140, 0.0030, 0.0105);
    float3 cherryRich = float3(0.420, 0.013,  0.030);

    float shoulderT = ramp(-0.20, 0.72, N.y * 0.78 + ndl * 0.35 - 0.08);
    float3 lacquer = mix(wineBlack, cherryDeep, ramp(-0.55, 0.16, N.y));
    lacquer = mix(lacquer, cherryRich, shoulderT);
    lacquer *= mix(0.58, 1.0, ramp(0.0, 0.60, ndv));
    lacquer *= mix(1.0, 0.65, ramp(0.76, 0.98, N.y));

    float coreBand = exp(-sq((N.y + 0.22) / 0.25));
    lacquer = mix(lacquer, wineBlack * 0.70, coreBand * 0.72);

    float2 wallUV = float2(
      clamp(0.5 + (p.x / DP_W) * 1.25 + R.x * 0.28, 0.05, 0.95),
      clamp(0.32 - N.y * 0.16, 0.10, 0.60)
    );
    float coat = travelingLight(feature.x / period - 0.08 * N.y, 8.0);
    wallUV.x += 0.55 * idleLight() * sin(TAU * (feature.x / period - fract(time / 8.0)));
    float3 wallRefl = sampleBgBlurLin(wallUV);
    float l = dot(wallRefl, float3(0.2126, 0.7152, 0.0722));
    wallRefl = max(float3(0.0), mix(float3(l), wallRefl, 1.50) * 1.55);
    float lowerFlank = exp(-sq((N.y + 0.72) / 0.11)) * ramp(0.08, 0.36, ndv) * endTaper;

    float F = 0.046 + 0.954 * fresBase;
    float3 env = sampleStudioEnv(Psurf, R, 0.55);
    pillLin = mix(lacquer, env, clamp(F * 0.58, 0.0, 0.72));
    pillLin += float3(0.37, 0.18, 0.21) * coat * exp(-sq((N.y + 0.13) / 0.40));
    pillLin += wallRefl * lowerFlank * (1.0+press*0.18) * (0.34/3.0);

    pillLin += float3(0.95, 0.74, 0.78) * broadWin * 0.42;
    pillLin += float3(1.00, 0.96, 0.97) * hotCore  * 0.80;
    pillLin += float3(0.80, 0.24, 0.34) * lowerFill * 0.14;

    float3 rimC = mix(float3(0.04, 0.002, 0.008), float3(0.72, 0.16, 0.24), upperRim);
    pillLin = mix(pillLin, rimC, rimBand * 0.44);
"""

private const val GLASS = """
    float pathNorm, tirG, tTmp;
    float u = feature.x / period;
    float phase = TAU * (u - fract(time / 9.0));
    float bend = 0.50 * idleLight() * sin(phase);
    float3 lensN = float3(N.x, N.y * cos(bend) - N.z * sin(bend),
                              N.y * sin(bend) + N.z * cos(bend));
    float3 refrR = sampleLensWallpaper(feature, lensN, rLoc, spineXY, 1.48, tTmp, tirG);
    float3 refrG = sampleLensWallpaper(feature, lensN, rLoc, spineXY, 1.52, pathNorm, tirG);
    float3 refrB = sampleLensWallpaper(feature, lensN, rLoc, spineXY, 1.56, tTmp, tirG);
    float3 body = float3(refrR.r, refrG.g, refrB.b);

    float2 flowingUV = float2(0.50 + 0.44 * cos(phase + 0.65 * lensN.y),
                              0.38 - 0.23 * lensN.y);
    float3 flowingWall = sampleBgBlurLin(flowingUV);
    body = mix(body, flowingWall * 1.40, idleLight() * 0.68);
    body *= exp(-float3(0.025, 0.018, 0.012) * pathNorm);

    float darkBevel = exp(-sq((ndv - 0.28) / 0.14));
    float l = dot(body, float3(0.2126, 0.7152, 0.0722));
    body = max(float3(0.0), mix(float3(l), body, 1.20 * 0.65) * 1.15) + float3(0.055);
    float glassCore = exp(-sq((N.y + 0.02) / 0.34)) * ramp(0.30, 0.90, ndv);
    body *= mix(1.0, 0.58, glassCore * 0.68);
    body = mix(body, body * 0.44, darkBevel * 0.42);
    float3 cresTint = mix(float3(0.78,0.88,1.00),normalize(body+float3(0.15))*1.30,0.35);
    body += cresTint * crescent * 0.58;
    float caustic = travelingLight(u - 0.09 * lensN.y, 9.0);
    body += cresTint * caustic * exp(-sq((N.y - bend + 0.12) / 0.45)) * 0.42;

    float F = 0.042 + 0.958 * fresBase;
    float3 env = sampleStudioEnv(Psurf, R, 0.58);
    pillLin = mix(body, env, clamp(F * 0.44, 0.0, 0.60));

    pillLin += float3(0.94, 0.97, 1.00) * broadWin * 0.46;
    pillLin += float3(1.00, 1.00, 1.00) * hotCore  * 0.84;
    pillLin += float3(0.84, 0.92, 1.00) * lowerFill * 0.14;

    float fineRim = pow(max(1.0 - ndv, 0.0), 4.4);
    float3 rimC = mix(float3(0.42, 0.56, 0.82), float3(0.96, 0.98, 1.00), upperRim);
    pillLin = mix(pillLin, rimC, fineRim * 0.82);
"""

private const val CATS_EYE = """
    float3 seaDeep = float3(0.0010, 0.013, 0.012);
    float3 seaMid  = float3(0.0045, 0.054, 0.047);
    float3 seaLit  = float3(0.012,  0.120, 0.102);

    float edgeDark = ramp(0.04, 0.78, ndv);
    float3 body = mix(seaDeep, seaMid, ramp(-0.55, 0.35, N.y) * 0.56 + edgeDark * 0.44);
    body = mix(body, seaLit, ramp(0.10, 0.85, ndl) * edgeDark * 0.62);
    float lowerDark = ramp(0.08, -0.78, N.y);
    body = mix(body, seaDeep * 0.70, lowerDark * 0.74);
    body *= mix(1.0, 0.52, ramp(0.60, 0.96, N.y));

    float halfSpine = max(0.0, halfW-rLoc);
    float eyeX = clamp((feature.x-clamp(feature.x,-halfSpine,halfSpine))/rLoc,-1.0,1.0);
    float bandCenterY = 0.11 - 0.24 * eyeX * eyeX
                      + 0.24 * idleLight() * sin(TAU * (feature.x / period - fract(time / 7.0)));
    float bandDelta = N.y - bandCenterY;

    float silkCore  = exp(-sq(bandDelta / 0.052)); // sharp luminous cat's-eye slit
    float silkHalo  = exp(-sq(bandDelta / 0.145)); // smooth silky falloff
    float silkSheen = exp(-sq(bandDelta / 0.360)); // broad velvety satin glow
    float tipTaper = ramp(0.99, 0.42, abs(eyeX));
    float lenRich = 0.84 + 0.16 * (1.0 - sq(clamp(feature.x/halfW,-1.0,1.0)));

    float3 sheenCol = float3(0.022, 0.20, 0.17);
    float3 haloCol  = float3(0.14,  0.64, 0.54);
    float3 coreCol  = float3(0.72,  0.99, 0.92);

    body += sheenCol * silkSheen * 0.40 * tipTaper * lenRich;
    body += haloCol  * silkHalo  * 0.58 * tipTaper * lenRich;
    float eyeNode = travelingLight(feature.x / period, 7.0);
    body += float3(0.48, 0.84, 0.70) * eyeNode * silkSheen * tipTaper;
    body += coreCol  * silkCore  * 0.92 * tipTaper * lenRich;

    body += float3(0.018, 0.18, 0.15) * crescent * 0.28;

    float F = 0.052 + 0.948 * fresBase;
    float3 env = sampleStudioEnv(Psurf, R, 0.32);
    pillLin = mix(body, env, clamp(F * 0.56, 0.0, 0.70));

    float catWin, catCore, catLow;
    evalSoftboxStudio(feature, N, halfW, rLoc, 1.55, 0.18, catWin, catCore, catLow);
    float upperCoatMask = ramp(0.32, 0.56, N.y);
    pillLin += float3(0.90, 0.99, 0.97) * catWin  * upperCoatMask * 0.42;
    pillLin += float3(1.00, 1.00, 1.00) * catCore * upperCoatMask * 0.74;
    pillLin += float3(0.36, 0.80, 0.72) * catLow  * 0.09;

    float3 rimC = mix(float3(0.006, 0.07, 0.06), float3(0.24, 0.68, 0.60), upperRim);
    pillLin = mix(pillLin, rimC, rimBand * 0.46);
"""

private const val LEGACY_END = """
  return mix(ground, float4(adjustColour(pillLin), 1.0), cov);
}
"""

private const val SAMPLE_MAIN = """
half4 main(float2 fragCoord) {
  float2 p = fragCoord*float2(1.0,-1.0);
  float4 sum = shadeSample((p+float2(-0.375,-0.125))/uPxPerDp)
             + shadeSample((p+float2(0.125,-0.375))/uPxPerDp)
             + shadeSample((p+float2(0.375,0.125))/uPxPerDp)
             + shadeSample((p+float2(-0.125,0.375))/uPxPerDp);
  float4 c = sum*0.25;
  float dither = (ign(p)-ign(p+float2(17.0,31.0)))*(0.75/255.0);
  float3 rgb = linToSrgb(softTonemap(c.rgb/max(c.a,0.00001)));
  return half4(clamp(rgb+dither,0.0,1.0)*c.a,c.a);
}
"""

private const val ROUND_FOUR = """
const float PI = 3.14159265359;

// The live window supplies the destination color. Compose the neutral shadow and the
// material's own colored ribbon into one premultiplied layer for the shared sampler.
float4 composeGround(float mask, float3 tint, float intensity) {
  float shadow = 1.0 - pow(1.0 - mask, 1.0 / 2.2);
  float coverage = intensity + (1.0 - intensity) * shadow;
  float3 rgb = linToSrgb(adjustColour(tint)) * intensity / max(coverage, 0.00001);
  return float4(srgbToLin(rgb) * coverage, coverage);
}

float4 capsuleGround(float2 p, float halfW, float R, float shAmt, float3 tint, float strength) {
  float hl = halfW - R;
  float2 q = p - float2(0.0, -R * 0.36 - 0.8);
  float dSh = length((q - float2(clamp(q.x, -hl, hl), 0.0)) * float2(1.0, 1.24)) - R * 0.92;
  float contact = exp(-pow(max(dSh, 0.0) / 1.8, 1.6)) * ramp(5.5, -2.0, dSh);
  float drop = exp(-pow(max(dSh + 0.4, 0.0) / 4.8, 1.6));
  float mask = clamp((contact * 0.70 + drop * 0.28) * shAmt, 0.0, 0.88);
  float span = max(0.0, halfW - R * 1.15);
  float2 cv = float2(p.x - clamp(p.x, -span, span), p.y + R + 1.35);
  float ribbon = exp(-sq(cv.x / 3.4) - sq(cv.y / 1.85)) * ramp(-R + 1.0, -R - 0.5, p.y);
  return composeGround(mask, tint, strength * ribbon);
}

float touchShift() { return side * 3.0; }

float2 moveBody(float2 p, float scale, float halfW) {
  p.y -= pull * 10.0 * scale;
  p.y /= 1.0 + 0.12 * press * exp(-sq((p.x - side * halfW) / max(4.0, halfW * 0.32)));
  return p;
}
float hash21(float2 p) {
  p = fract(p * float2(127.1, 311.7));
  p += dot(p, p + 34.23);
  return fract(p.x * p.y);
}
float vnoise(float2 p) {
  float2 i = floor(p);
  float2 f = fract(p);
  float2 u = f * f * (3.0 - 2.0 * f);
  return mix(
    mix(hash21(i + float2(0.0, 0.0)), hash21(i + float2(1.0, 0.0)), u.x),
    mix(hash21(i + float2(0.0, 1.0)), hash21(i + float2(1.0, 1.0)), u.x),
    u.y
  );
}
// Standard 3D capsule evaluation
void evalCapsule(float2 p, float halfW, float R, out float d2, out float3 N, out float2 spineXY, out float uAlong) {
  float halfL = halfW - R;
  float qx = clamp(p.x, -halfL, halfL);
  spineXY = float2(qx, 0.0);
  float2 v = p - spineXY;
  float rho = length(v);
  d2 = rho - R;
  float z = sqrt(max(0.0, R * R - rho * rho));
  N = normalize(float3(v, max(z, 1e-4)));
  uAlong = clamp(p.x / halfW, -1.0, 1.0);
}
"""

private const val STEP_CUT = """
// Exact softly-cut emerald-cut octagon SDF (flat sides + 45-deg chamfers + smooth tiny corner fillet)
float sdEmeraldCut(float2 p, float hx, float hy, float ch, float rf) {
  float2 q = abs(p);
  float a = hx - rf;
  float b = hy - rf;
  float dDiag = (a + b) - (ch - rf * 0.5857864);
  // Distance to convex octagon shrunk by rf (exact Minkowski rounded octagon!)
  float dx = q.x - a;
  float dy = q.y - b;
  float dd = (q.x + q.y - dDiag) * 0.70710678;

  // Exact Voronoi outside distance for 3-edge convex polygon in first quadrant
  float2 v1 = float2(a, dDiag - a); // top of east vertical edge
  float2 v2 = float2(dDiag - b, b); // right of north horizontal edge
  float dOut;
  if (q.x > a && q.y <= v1.y) {
    dOut = dx;
  } else if (q.y > b && q.x <= v2.x) {
    dOut = dy;
  } else if (dd > 0.0) {
    // Project onto chamfer segment v1..v2
    float2 seg = v2 - v1;
    float t = clamp(dot(q - v1, seg) / max(dot(seg, seg), 1e-5), 0.0, 1.0);
    dOut = length(q - (v1 + seg * t));
  } else {
    dOut = max(max(dx, dy), dd);
  }
  return dOut - rf;
}

// Helper: update minimum height z of convex crown polyhedron + track 2nd-lowest z for crisp facet seams
void crownPlane(float zCand, float3 nCand, float idCand,
                inout float zMin, inout float zSec, inout float3 nWin, inout float idWin) {
  if (zCand < zMin) {
    zSec = zMin;
    zMin = zCand;
    nWin = nCand;
    idWin = idCand;
  } else if (zCand < zSec) {
    zSec = zCand;
  }
}

// Helper: exact ray-plane intersection against a convex pavilion half-space (dot(P, Np) <= dPlane)
void pavPlane(float3 ro, float3 rd, float3 Np, float dPlane,
              inout float tMin, inout float3 nHit, inout float idHit, float idCand) {
  float denom = dot(rd, Np);
  if (denom > 1e-4) {
    float t = (dPlane - dot(ro, Np)) / denom;
    if (t > 0.01 && t < tMin) {
      tMin = t;
      nHit = Np;
      idHit = idCand;
    }
  }
}

// Ray-trace into the 3-step faceted pavilion (hall of mirrors TIR flashes!)
float3 tracePavilion(float3 Pcrown, float3 T1, float3 N_crown, float facetId, float2 p) {
  bool isLight = false;
  bool isApp   = false;

  // Pavilion planes: outward-pointing normals (pointing DOWN/OUT of pavilion)
  // Step P1 (upper pavilion at 38 deg below girdle: Np = (sin38*dir, -cos38))
  // Step P2 (lower pavilion at 50 deg: deeper, sharper TIR angles!)
  // Culet keel plane at z = -5.4
  float gX = halfWidth(16.0 / sizeDp.y) - 1.35;
  const float gY = 6.65;
  float gD = (gX + gY - 3.15) * 0.70710678;

  float tHit = 1e4;
  float3 nPav = float3(0.0, 0.0, -1.0);
  float pavId = 0.0;

  // Upper pavilion step (slope 38 deg from horizontal -> normal (0.616, -0.788))
  float s1 = 0.6157, c1 = 0.7880;
  pavPlane(Pcrown, T1, float3( 0.0,  s1, -c1), gY * s1, tHit, nPav, pavId, 1.0);
  pavPlane(Pcrown, T1, float3( 0.0, -s1, -c1), gY * s1, tHit, nPav, pavId, 2.0);
  pavPlane(Pcrown, T1, float3(  s1, 0.0, -c1), gX * s1, tHit, nPav, pavId, 3.0);
  pavPlane(Pcrown, T1, float3( -s1, 0.0, -c1), gX * s1, tHit, nPav, pavId, 4.0);
  float s1d = s1 * 0.70710678;
  pavPlane(Pcrown, T1, float3( s1d,  s1d, -c1), gD * s1, tHit, nPav, pavId, 5.0);
  pavPlane(Pcrown, T1, float3(-s1d,  s1d, -c1), gD * s1, tHit, nPav, pavId, 6.0);
  pavPlane(Pcrown, T1, float3( s1d, -s1d, -c1), gD * s1, tHit, nPav, pavId, 7.0);
  pavPlane(Pcrown, T1, float3(-s1d, -s1d, -c1), gD * s1, tHit, nPav, pavId, 8.0);

  // Lower pavilion step (slope 49 deg -> normal (0.755, -0.656), starts ~1.8 dp down)
  float s2 = 0.7547, c2 = 0.6561;
  float dY2 = (gY - 1.9) * s2 + 1.5 * c2;
  float dX2 = (gX - 2.2) * s2 + 1.5 * c2;
  float dD2 = (gD - 2.0) * s2 + 1.5 * c2;
  pavPlane(Pcrown, T1, float3( 0.0,  s2, -c2), dY2, tHit, nPav, pavId, 11.0);
  pavPlane(Pcrown, T1, float3( 0.0, -s2, -c2), dY2, tHit, nPav, pavId, 12.0);
  pavPlane(Pcrown, T1, float3(  s2, 0.0, -c2), dX2, tHit, nPav, pavId, 13.0);
  pavPlane(Pcrown, T1, float3( -s2, 0.0, -c2), dX2, tHit, nPav, pavId, 14.0);
  float s2d = s2 * 0.70710678;
  pavPlane(Pcrown, T1, float3( s2d,  s2d, -c2), dD2, tHit, nPav, pavId, 15.0);
  pavPlane(Pcrown, T1, float3(-s2d,  s2d, -c2), dD2, tHit, nPav, pavId, 16.0);
  pavPlane(Pcrown, T1, float3( s2d, -s2d, -c2), dD2, tHit, nPav, pavId, 17.0);
  pavPlane(Pcrown, T1, float3(-s2d, -s2d, -c2), dD2, tHit, nPav, pavId, 18.0);

  // Deep pavilion keel / culet step
  pavPlane(Pcrown, T1, float3(0.0, 0.0, -1.0), 5.6, tHit, nPav, pavId, 20.0);

  float3 Phit = Pcrown + T1 * tHit;
  float totalPath = tHit;

  // Check Total Internal Reflection at the hit pavilion facet (IOR 1.62 Paraiba tourmaline)
  float3 T2 = refract(T1, -nPav, 1.62);
  bool isTIR = (dot(T2, T2) < 0.001);

  // Paraiba aqua-teal Beer-Lambert absorption (deep lagoon teal in long paths, electric Paraiba cyan in clean bounces!)
  float3 sigma = float3(5.6, 0.42, 0.56);

  float3 lightReturned = float3(0.0);
  if (isTIR) {
    // Real internal total reflection bounce!
    float3 Rint = reflect(T1, -nPav);
    // Second pavilion bounce if ray is still travelling horizontally/downward
    if (Rint.z < 0.15) {
      float t2 = 1e4;
      float3 n2 = float3(0.0, 0.0, -1.0);
      float id2 = 0.0;
      pavPlane(Phit, Rint, float3(0.0,  s1, -c1), gY * s1, t2, n2, id2, 1.0);
      pavPlane(Phit, Rint, float3(0.0, -s1, -c1), gY * s1, t2, n2, id2, 2.0);
      pavPlane(Phit, Rint, float3( s1, 0.0, -c1), gX * s1, t2, n2, id2, 3.0);
      pavPlane(Phit, Rint, float3(-s1, 0.0, -c1), gX * s1, t2, n2, id2, 4.0);
      if (t2 < 25.0) {
        totalPath += t2;
        Rint = reflect(Rint, -n2);
      }
    }
    // Hall-of-mirrors stepped pavilion brightness: distinct planar flashes!
    float3 envBounce = sampleStudioEnv(Phit, normalize(Rint), 0.25);
    // Overhead studio softbox caught through internal mirror bounce!
    float intSoftbox = ramp(0.18, 0.72, Rint.z) * ramp(-0.35, 0.65, Rint.y);
    float pavFlash = 0.24 + 0.95 * intSoftbox + 0.35 * max(0.0, dot(normalize(Rint), normalize(float3(-0.22, 0.55, 0.80))));
    // Crisp hall-of-mirrors contrast between adjacent pavilion steps
    float stepContrast = (pavId > 10.5) ? 1.18 : 0.76;
    if (pavId == 2.0 || pavId == 12.0) stepContrast *= 1.32; // south pavilion tilts upward toward overhead light!
    if (pavId == 1.0 || pavId == 11.0) stepContrast *= 0.62; // north pavilion creates deep lush teal contrast bar!

    float3 paraibaGlow = float3(0.02, 0.92, 0.84) * pavFlash * stepContrast + envBounce * float3(0.12, 1.0, 0.92) * 0.55;
    float3 trans = exp(-sigma * clamp(totalPath * 0.14, 0.25, 2.6));
    lightReturned = paraibaGlow * trans * 1.18;
  } else {
    // Transmitted through pavilion (window / culet zone) — rich deep lagoon teal with real background refraction!
    float2 bgHit = float2(DP_W * 0.5 + Phit.x + T2.x * 10.0, STRIP_MID + Phit.y + T2.y * 10.0);
    float3 bgRefr = isLight ? sampleBgLin(bgHit) : mix(sampleBgLin(float2(bgHit.x, clamp(bgHit.y, 2.0, 44.0))), sampleBgBlurLin(bgHit / float2(DP_W, DP_H)), 0.65);
    float3 trans = exp(-sigma * clamp(totalPath * 0.22, 0.45, 2.8));
    // Even in the table center, real step-cut Paraiba glows richly with internal lateral bounce!
    float lateralBand = 0.5 + 0.5 * cos(Phit.y * 0.92);
    float3 deepParaiba = mix(float3(0.004, 0.11, 0.12), float3(0.014, 0.42, 0.40), lateralBand * 0.65 + (pavId == 20.0 ? 0.15 : 0.45));
    lightReturned = deepParaiba * (isApp ? 1.10 : 1.0) + bgRefr * trans * (isLight ? 0.68 : 1.10);
  }
  return lightReturned;
}

float4 shadeSample(float2 localDp) {
  float scale = 16.0 / sizeDp.y;
  float2 p = localDp * scale;
  float halfW = halfWidth(scale);
  bool isLight = false;

  // Ground contact shadow + tight Paraiba aqua-teal caustic for emerald-cut outline
  float dSh = sdEmeraldCut(p - float2(0.0, -2.8), halfW - 1.0, 7.2, 3.6, 1.1);
  float contactAO = exp(-pow(max(dSh, 0.0) / 1.7, 1.6)) * ramp(5.5, -2.0, dSh);
  float softDrop  = exp(-pow(max(dSh + 0.4, 0.0) / 4.6, 1.6));
  float darkMask  = clamp((contactAO * 0.72 + softDrop * 0.28) * 0.84 * (isLight ? 0.62 : 1.0), 0.0, 0.88);

  // Tight focused Paraiba caustic just below bottom straight edge
  float2 cp = p - float2(0.0, -9.35);
  float cqx = clamp(cp.x, 8.0 - halfW, halfW - 8.0);
  float2 cv = cp - float2(cqx, 0.0);
  float tightC = exp(-sq(cv.x / 3.4) - sq(cv.y / 1.7)) * ramp(-7.0, -8.5, p.y);
  float3 caustCol = float3(0.03, 0.92, 0.88);
  float4 ground = composeGround(darkMask, caustCol, tightC * 0.16);
  p = moveBody(p, scale, halfW);

  if (abs(p.x) > halfW + 4.0 || abs(p.y) > 12.0) return ground;

  // Outer slim dark polished chrome bezel (100 x 16 dp) & inner gem seat (97.3 x 13.3 dp -> 1.35 dp rim!)
  float dOuter = sdEmeraldCut(p, halfW, 8.0, 3.85, 0.95);
  float aaWidth = 0.65 * scale / uPxPerDp;
  if (dOuter > aaWidth * 1.5) return ground;
  float covOuter = ramp(aaWidth, -aaWidth, dOuter);

  float dGem = sdEmeraldCut(p, halfW - 1.35, 6.65, 3.15, 0.50);
  float covGem = ramp(aaWidth * 0.85, -aaWidth * 0.85, dGem);

  float3 V = float3(0.0, 0.0, 1.0);
  float3 Lkey = normalize(float3(-0.14, 0.68, 0.72));

  // ---- 1. Slim Dark Polished Chrome Bezel Shading ----
  float3 bezelCol = float3(0.0);
  if (covGem < 0.999) {
    // Compute exact outward gradient of dOuter for curved metallic rim normal
    float e = 0.12;
    float2 gOut = normalize(float2(
      sdEmeraldCut(p + float2(e, 0.0), halfW, 8.0, 3.85, 0.95) - sdEmeraldCut(p - float2(e, 0.0), halfW, 8.0, 3.85, 0.95),
      sdEmeraldCut(p + float2(0.0, e), halfW, 8.0, 3.85, 0.95) - sdEmeraldCut(p - float2(0.0, e), halfW, 8.0, 3.85, 0.95)
    ) + float2(1e-5));
    // Cross-section across the 1.35 dp bezel rim: 0 at inner gem edge -> 1 at outer rim
    float rimT = clamp(dGem / 1.35, 0.0, 1.0);
    // Plump domed/bevelled dark chrome collar profile
    float slope = (rimT - 0.42) * 1.65;
    float3 Nbez = normalize(float3(gOut * slope, sqrt(max(0.08, 1.0 - min(0.92, slope * slope)))));
    float3 Rbez = reflect(-V, Nbez);

    // Dark polished gunmetal-chrome anisotropic environment
    float envBand = ramp(-0.25, 0.75, Rbez.y);
    float horzDark = exp(-sq((Rbez.y + 0.06) / 0.22));
    float3 chromeBase = mix(float3(0.025, 0.032, 0.042), float3(0.24, 0.29, 0.36), envBand);
    chromeBase *= mix(1.0, 0.22, horzDark);

    // Crisp tiny metallic highlights along the upper bevel and 45-deg chamfer corners!
    float3 H1 = normalize(Lkey + V);
    float specSharp = pow(max(dot(Nbez, H1), 0.0), 48.0);
    float specBroad = pow(max(dot(Nbez, H1), 0.0), 10.0);
    // Secondary crisp pinpoint glint on opposite lower-right bevel
    float3 H2 = normalize(normalize(float3(0.45, -0.58, 0.68)) + V);
    float specRim2 = pow(max(dot(Nbez, H2), 0.0), 42.0);
    // Subtle Paraiba teal reflection on the inner wall of the metal bezel where it hugs the gem!
    float innerGrip = ramp(0.45, 0.0, rimT);

    bezelCol = chromeBase
      + float3(0.75, 0.84, 0.92) * specBroad * 0.36
      + float3(0.96, 0.99, 1.00) * specSharp * 0.92
      + float3(0.56, 0.72, 0.82) * specRim2  * 0.38
      + float3(0.02, 0.36, 0.38) * innerGrip * 0.26;

    // Crisp dark micro-groove right where the bezel meets the stone (makes the stone look truly SET in metal!)
    float groove = exp(-sq(rimT / 0.14));
    bezelCol *= (1.0 - 0.58 * groove);
    // Subtle outer edge definition on Light background
    if (isLight) {
      bezelCol *= mix(1.0, 0.45, ramp(0.78, 1.0, rimT));
    }
  }

  // ---- 2. Ray-Traced 3-Step Emerald-Cut Crown + Pavilion Gem ----
  float3 gemCol = float3(0.0);
  if (covGem > 0.001) {
    // Exact convex polyhedron of 3 concentric crown levels:
    // Level 0: Table (top flat plane, z = 2.62)
    // Level 1: Inner step (8 flat planes at 24 deg -> slope 0.445, from table hx=42.2, hy=2.55, ch=1.30)
    // Level 2: Outer step (8 flat planes at 45 deg -> slope 1.000, from step1 hx=45.4, hy=4.55, ch=2.22)
    float zMin = 1e5;
    float zSec = 1e5;
    float3 Nwin = float3(0.0, 0.0, 1.0);
    float idWin = 0.0;

    // Table (id 0): microscopically tilted so it catches serene planar gradient
    crownPlane(2.62, normalize(float3(-0.012, 0.018, 1.0)), 0.0, zMin, zSec, Nwin, idWin);

    // Step 1 (ids 1..8, 24 deg slope -> sin=0.4067, cos=0.9135, tan=0.4452)
    const float t1 = 0.4452, s1 = 0.4067, c1 = 0.9135;
    float tx = halfW - 7.9, ty = 2.55, td = (tx + 2.55 - 1.35) * 0.70710678;
    crownPlane(2.62 - t1 * ( p.y - ty), float3( 0.0,  s1, c1), 1.0, zMin, zSec, Nwin, idWin); // North step 1
    crownPlane(2.62 - t1 * (-p.y - ty), float3( 0.0, -s1, c1), 2.0, zMin, zSec, Nwin, idWin); // South step 1
    crownPlane(2.62 - t1 * ( p.x - tx), float3(  s1, 0.0, c1), 3.0, zMin, zSec, Nwin, idWin); // East step 1
    crownPlane(2.62 - t1 * (-p.x - tx), float3( -s1, 0.0, c1), 4.0, zMin, zSec, Nwin, idWin); // West step 1
    float dNE = ( p.x + p.y) * 0.70710678 - td;
    float dNW = (-p.x + p.y) * 0.70710678 - td;
    float dSE = ( p.x - p.y) * 0.70710678 - td;
    float dSW = (-p.x - p.y) * 0.70710678 - td;
    float s1d = s1 * 0.70710678;
    crownPlane(2.62 - t1 * dNE, float3( s1d,  s1d, c1), 5.0, zMin, zSec, Nwin, idWin);
    crownPlane(2.62 - t1 * dNW, float3(-s1d,  s1d, c1), 6.0, zMin, zSec, Nwin, idWin);
    crownPlane(2.62 - t1 * dSE, float3( s1d, -s1d, c1), 7.0, zMin, zSec, Nwin, idWin);
    crownPlane(2.62 - t1 * dSW, float3(-s1d, -s1d, c1), 8.0, zMin, zSec, Nwin, idWin);

    // Step 2 (ids 11..18, 45 deg slope -> sin=0.7071, cos=0.7071, tan=1.000)
    // Meets Step 1 at z = 2.62 - 0.4452 * 2.0 = 1.73 at boundary (45.3, 4.55)
    const float zStep2 = 1.73;
    const float t2 = 1.000, s2 = 0.7071, c2 = 0.7071;
    float sx = halfW - 4.7, sy = 4.55, sd = (sx + 4.55 - 2.25) * 0.70710678;
    crownPlane(zStep2 - t2 * ( p.y - sy), float3( 0.0,  s2, c2), 11.0, zMin, zSec, Nwin, idWin); // North step 2
    crownPlane(zStep2 - t2 * (-p.y - sy), float3( 0.0, -s2, c2), 12.0, zMin, zSec, Nwin, idWin); // South step 2
    crownPlane(zStep2 - t2 * ( p.x - sx), float3(  s2, 0.0, c2), 13.0, zMin, zSec, Nwin, idWin); // East step 2
    crownPlane(zStep2 - t2 * (-p.x - sx), float3( -s2, 0.0, c2), 14.0, zMin, zSec, Nwin, idWin); // West step 2
    float dNE2 = ( p.x + p.y) * 0.70710678 - sd;
    float dNW2 = (-p.x + p.y) * 0.70710678 - sd;
    float dSE2 = ( p.x - p.y) * 0.70710678 - sd;
    float dSW2 = (-p.x - p.y) * 0.70710678 - sd;
    float s2d = s2 * 0.70710678;
    crownPlane(zStep2 - t2 * dNE2, float3( s2d,  s2d, c2), 15.0, zMin, zSec, Nwin, idWin);
    crownPlane(zStep2 - t2 * dNW2, float3(-s2d,  s2d, c2), 16.0, zMin, zSec, Nwin, idWin);
    crownPlane(zStep2 - t2 * dSE2, float3( s2d, -s2d, c2), 17.0, zMin, zSec, Nwin, idWin);
    crownPlane(zStep2 - t2 * dSW2, float3(-s2d, -s2d, c2), 18.0, zMin, zSec, Nwin, idWin);

    float3 Pcrown = float3(p, zMin);
    float3 Rfacet = reflect(-V, Nwin);
    float3 T1 = refract(-V, Nwin, 1.0 / 1.62);

    // Trace refracted ray down into the 3-step faceted pavilion!
    float3 pavCol = tracePavilion(Pcrown, T1, Nwin, idWin, p);

    // Distinct planar brightness per crown facet (gives unmistakable architectural step-cut geometry!)
    float facetTone = 1.0;
    if (idWin < 0.5)       facetTone = 0.86; // Table: deep clear window into hall of mirrors
    else if (idWin == 1.0) facetTone = 1.18; // North Step 1: catches studio softbox!
    else if (idWin == 2.0) facetTone = 1.08; // South Step 1: bright luminous aqua return
    else if (idWin == 3.0) facetTone = 0.78; // East Step 1
    else if (idWin == 4.0) facetTone = 1.12; // West Step 1 (key light from slight left)
    else if (idWin == 5.0 || idWin == 6.0) facetTone = 1.24; // Upper chamfer facets
    else if (idWin == 7.0 || idWin == 8.0) facetTone = 0.90; // Lower chamfer facets
    else if (idWin == 11.0) facetTone = 0.72; // North Step 2 (steep crown bevel)
    else if (idWin == 12.0) facetTone = 1.28; // South Step 2 (bright lower internal return crescent!)
    else if (idWin == 13.0) facetTone = 0.68;
    else if (idWin == 14.0) facetTone = 1.06;
    else                    facetTone = 0.88;

    // Subtle linear gradient across each flat plane so planes feel polished in a real studio room
    facetTone *= 1.0 + 0.075 * (sin(idWin + touchShift() * 0.65) - sin(idWin));
    float planarGrad = 0.90 + 0.16 * clamp((p.x / -48.0) * 0.5 + 0.5, 0.0, 1.0);
    float facetLight = travelingLight(p.x / repeatPeriod(2.0 * halfW, 100.0) + 0.06 * Nwin.x + 0.10 * Nwin.y, 6.0);
    float3 body = pavCol * facetTone * planarGrad
                + float3(0.20, 0.54, 0.50) * facetLight * (0.45 + abs(Nwin.y));

    // Fresnel planar reflection on each flat facet
    float ndv = clamp(dot(Nwin, V), 0.0, 1.0);
    float F = 0.056 + 0.944 * pow(1.0 - ndv, 5.0);
    float3 env = sampleStudioEnv(Pcrown, Rfacet, 0.30);
    gemCol = mix(body, env, clamp(F * 0.65, 0.0, 0.78));

    // STUDIO SOFTBOX CAUGHT FULLY ON NORTH STEP 1 (idWin == 1.0) + subtle crisp grazing catch on NW corner (idWin == 6.0)!
    if (idWin == 1.0) {
      float boxX = ramp(halfW - 4.0, halfW - 18.0, abs(p.x + 4.0 - touchShift()));
      float boxGrad = 0.74 + 0.26 * ramp(2.55, 4.55, p.y);
      gemCol += float3(0.84, 1.00, 0.99) * (0.46 * boxX * boxGrad);
      // Crisp bright studio window hot panel toward upper-left of North Step 1
      float hotPanel = ramp(24.0, 8.0, abs(p.x + 11.0 - touchShift())) * ramp(2.7, 3.8, p.y);
      gemCol += float3(0.98, 1.00, 1.00) * (0.34 * hotPanel);
    } else if (idWin == 6.0) {
      gemCol += float3(0.86, 1.00, 0.99) * 0.34;
    } else if (idWin < 0.5) {
      // Very subtle planar glass sheen across the left half of the flat Table
      float tabSheen = ramp(22.0, -36.0, p.x) * ramp(-2.4, 2.4, p.y);
      gemCol += float3(0.80, 0.98, 0.98) * 0.085 * tabSheen;
    }

    // Crisp luminous South Step 2 internal brilliance strip (acts as step-cut's crisp lower crescent!)
    if (idWin == 12.0) {
      float s2Flash = ramp(halfW - 4.0, halfW - 22.0, abs(p.x));
      gemCol += float3(0.08, 0.96, 0.92) * 0.38 * s2Flash;
    }

    // Crisp micro-chamfer facet seam lines (zSec - zMin -> 0 right along every facet ridge!)
    float ridgeDist = zSec - zMin;
    float ridgeLine = exp(-ridgeDist / 0.085);
    float3 ridgeCol = (Nwin.y > 0.1 || idWin < 0.5) ? float3(0.76, 1.00, 0.99) : float3(0.18, 0.88, 0.86);
    gemCol += ridgeCol * ridgeLine * 0.36;
  }

  // Rotate the stone's hue while keeping the chrome neutral. Both follow Colour and Brightness.
  float bezelLuma = dot(bezelCol, float3(0.2126, 0.7152, 0.0722));
  float3 chrome = mix(float3(bezelLuma), bezelCol, dials.y) * dials.z;
  float3 objLin = mix(chrome, adjustColour(gemCol), covGem);
  return mix(ground, float4(objLin, 1.0), covOuter);
}
"""

private const val CANDY = """
float smax(float a, float b, float k) {
  float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
  return mix(a, b, h) + k * h * (1.0 - h);
}

float2 mapCandyHelix(float3 P) {
  float halfW = halfWidth(16.0 / sizeDp.y);
  const float pitch = 0.162;
  // Gently converge helix inward near the rounded hemispherical ends like real pulled Venetian glass cane!
  float endTuck = ramp(halfW - 14.0, halfW - 4.0, abs(P.x));
  float rHelix = 4.48 - 0.68 * endTuck;

  float rCyl = length(P.yz);
  float theta = atan(P.y, P.z);

  float phi = P.x * pitch - theta - touchShift() * pitch - TAU * fract(time / 5.0);
  float dPhiMint = atan(sin(phi), cos(phi));
  float dPhiRasp = atan(sin(phi - PI), cos(phi - PI));

  float cosTilt = 1.0 / sqrt(1.0 + (pitch * rHelix) * (pitch * rHelix));
  float arcMint = dPhiMint * rHelix * cosTilt;
  float arcRasp = dPhiRasp * rHelix * cosTilt;

  float dr = rCyl - rHelix;

  float wRib = 2.18 * (1.0 - 0.16 * endTuck);
  float tRib = 1.32 * (1.0 - 0.14 * endTuck);

  float dMint = (length(float2(arcMint / wRib, dr / tRib)) - 1.0) * tRib;
  float dRasp = (length(float2(arcRasp / wRib, dr / tRib)) - 1.0) * tRib;

  float span = max(0.0, halfW - 8.6);
  float qx = clamp(P.x, -span, span);
  float dInnerCap = length(P - float3(qx, 0.0, 0.0)) - 6.00;
  dMint = smax(dMint, dInnerCap, 1.25);
  dRasp = smax(dRasp, dInnerCap, 1.25);

  if (dMint < dRasp) return float2(dMint, 0.0);
  return float2(dRasp, 1.0);
}

float3 calcStrandNormal(float3 P) {
  float e = 0.055;
  return normalize(float3(
    mapCandyHelix(P + float3(e, 0.0, 0.0)).x - mapCandyHelix(P - float3(e, 0.0, 0.0)).x,
    mapCandyHelix(P + float3(0.0, e, 0.0)).x - mapCandyHelix(P - float3(0.0, e, 0.0)).x,
    mapCandyHelix(P + float3(0.0, 0.0, e)).x - mapCandyHelix(P - float3(0.0, 0.0, e)).x
  ));
}

// Juicy translucent pulled-sugar ribbon shading (glossy edible sugar-glass, never matte plastic!)
float3 shadeStrand(float3 P, float3 Ns, float3 T1, float strandId, float depthT, bool isLight) {
  float3 Lkey  = normalize(float3(-0.14, 0.74, 0.66));
  float3 Lback = normalize(float3( 0.18, -0.62, 0.76));
  float ndl = clamp(dot(Ns, Lkey), 0.0, 1.0);
  float ndlUnder = clamp(-dot(Ns, Lkey), 0.0, 1.0);
  float ndvS = clamp(dot(Ns, -T1), 0.0, 1.0);

  float3 cDeep, cMid, cTop, cSSS, cSpec;
  if (strandId < 0.5) {
    cDeep = float3(0.0016, 0.115, 0.058);
    cMid  = float3(0.010,  0.560, 0.300);
    cTop  = float3(0.100,  0.960, 0.580);
    cSSS  = float3(0.045,  1.000, 0.520);
    cSpec = float3(0.760,  1.000, 0.900);
  } else {
    cDeep = float3(0.145, 0.0016, 0.036);
    cMid  = float3(0.700, 0.010,  0.175);
    cTop  = float3(1.000, 0.130,  0.410);
    cSSS  = float3(1.000, 0.085,  0.360);
    cSpec = float3(1.000, 0.760,  0.860);
  }

  // Rounded 3D strand lighting + juicy backlit pulled-sugar translucency
  float wrapNdl = clamp((dot(Ns, Lkey) + 0.18) / 1.18, 0.0, 1.0);
  float3 col = mix(cDeep, cMid, ramp(0.04, 0.68, wrapNdl));
  col = mix(col, cTop, pow(ndl, 2.3) * 0.70);
  float edgeSSS = pow(1.0 - ndvS, 1.65) * (0.48 + 0.52 * clamp(dot(Ns, Lback), 0.0, 1.0));
  col += cSSS * edgeSSS * (isLight ? 0.38 : 0.56);
  col *= mix(1.0, 0.56, ndlUnder * 0.65);

  float3 H = normalize(Lkey - T1);
  float spec = pow(max(dot(Ns, H), 0.0), 32.0);
  col += cSpec * spec * 0.46;

  // Richer deeper chroma on Light background so ribbons stay juicy, never pale pastel!
  if (isLight) col *= 0.88;

  float depthDim = mix(1.0, 0.46, ramp(0.28, 0.78, depthT));
  return col * depthDim;
}

float4 shadeSample(float2 localDp) {
  float scale = 16.0 / sizeDp.y;
  float2 p = localDp * scale;
  float halfW = halfWidth(scale);
  const float R = 8.0;
  bool isLight = false;

  float cPhase = 0.5 + 0.5 * cos((p.x - touchShift()) * 0.162 + 0.55 - TAU * fract(time / 5.0));
  float3 caustC  = mix(float3(0.95, 0.14, 0.42), float3(0.06, 0.92, 0.54), cPhase);
  float4 ground = capsuleGround(p, halfW, R, 0.74, caustC, 0.14);
  p = moveBody(p, scale, halfW);

  if (abs(p.x) > halfW + 3.5 || abs(p.y) > R + 3.5) return ground;

  float d2, uAlong;
  float3 N;
  float2 spineXY;
  evalCapsule(p, halfW, R, d2, N, spineXY, uAlong);

  float aaWidth = 0.65 * scale / uPxPerDp;
  if (d2 > aaWidth * 1.5) return ground;
  float cov = ramp(aaWidth, -aaWidth, d2);

  float3 V = float3(0.0, 0.0, 1.0);
  float3 Rref = reflect(-V, N);
  float3 Psurf = float3(p, R * N.z);
  float ndv = clamp(N.z, 0.0, 1.0);
  float fresBase = pow(max(1.0 - ndv, 0.0), 5.0);

  float pathNorm, tirG;
  float3 refrWall = sampleLensWallpaper(p, N, R, spineXY, 1.52, pathNorm, tirG);
  float3 T1 = refract(-V, N, 1.0 / 1.52);

  float capW = ramp(0.0, 0.15, abs(N.x));
  float sCyl = -2.0 * R * dot(N.yz, T1.yz) / max(dot(T1.yz, T1.yz), 0.12);
  float sSph = -2.0 * R * dot(N, T1);
  float sExit = clamp(mix(sCyl, sSph, capW), 0.2, 2.1 * R);

  // Solid clear sugar-glass backdrop with authentic optical depth on Light too!
  float3 clearGlass;
  if (isLight) {
    float3 glassAbs = exp(-float3(0.24, 0.16, 0.18) * (0.45 + pathNorm * 1.15));
    clearGlass = refrWall * glassAbs;
    float coreCool = exp(-sq((N.y + 0.06) / 0.38)) * ramp(0.24, 0.90, ndv);
    clearGlass = mix(clearGlass, float3(0.46, 0.56, 0.60), coreCool * 0.34);
  } else {
    clearGlass = refrWall * 0.86 + float3(0.014, 0.022, 0.032);
  }
  float axisCore = exp(-sq(p.y / 3.4)) * ramp(halfW - 3.0, halfW - 24.0, abs(p.x));
  float3 coreTint = mix(float3(0.20, 0.025, 0.085), float3(0.015, 0.17, 0.11), cPhase);
  clearGlass += coreTint * axisCore * (isLight ? 0.16 : 0.30);

  float t = 0.15;
  bool hitStrand = false;
  float3 hitPos = Psurf;
  float hitId = 0.0;
  float minDistSeen = 10.0;
  for (int i = 0; i < 24; i++) {
    if (t > sExit - 0.12) break;
    float3 Pcur = Psurf + T1 * t;
    float2 res = mapCandyHelix(Pcur);
    minDistSeen = min(minDistSeen, res.x);
    if (res.x < 0.03) {
      hitStrand = true;
      hitPos = Pcur;
      hitId = res.y;
      break;
    }
    t += clamp(res.x * 0.90, 0.12, 1.70);
  }

  float3 body = clearGlass;
  float3 localTint = caustC;
  if (hitStrand) {
    float3 Ns = calcStrandNormal(hitPos);
    float depthT = clamp(t / max(sExit, 1.0), 0.0, 1.0);
    float3 strandCol = shadeStrand(hitPos, Ns, T1, hitId, depthT, isLight);
    float edgeTrans = ramp(0.0, 0.32, abs(dot(Ns, -T1)));
    float glassVeil = mix(0.95, 0.78, ramp(0.35, 0.78, depthT));
    body = mix(clearGlass, strandCol, clamp(edgeTrans * glassVeil, 0.0, 0.96));
    localTint = (hitId < 0.5) ? float3(0.06, 0.96, 0.56) : float3(0.98, 0.14, 0.44);
  } else {
    float nearGlow = exp(-sq(max(minDistSeen, 0.0) / 1.0));
    body += caustC * nearGlow * (isLight ? 0.14 : 0.18);
  }

  float rindBevel = exp(-sq((ndv - 0.25) / 0.12));
  if (isLight) {
    body = mix(body, float3(0.12, 0.15, 0.21), rindBevel * 0.64);
  } else {
    body = mix(body, body * 0.46, rindBevel * 0.48);
  }

  float endTaper  = pow(max(1.0 - abs(N.x) * 0.65, 0.0), 0.75);
  float cresInner = ramp(-0.24, -0.72, N.y) * ramp(-0.985, -0.78, N.y);
  float cresCore  = exp(-sq((N.y + 0.74) / 0.135)) * ramp(0.08, 0.36, ndv);
  float crescent  = (cresInner * 0.48 + cresCore * 0.94) * endTaper;
  float3 cresTint = mix(caustC, localTint * 1.25, 0.55);
  body += cresTint * crescent * (isLight ? 0.40 : 0.62);

  float broadWin, hotCore, lowerFill;
  evalSoftboxStudio(p - float2(touchShift(), 0.0), N, halfW, R, 1.14, 0.19, broadWin, hotCore, lowerFill);

  float F = 0.048 + 0.952 * fresBase;
  float3 env = sampleStudioEnv(Psurf, Rref, 0.38);
  float3 pillLin = mix(body, env, clamp(F * 0.52, 0.0, 0.68));
  pillLin += float3(0.98, 0.99, 1.00) * broadWin * (isLight ? 0.46 : 0.50);
  pillLin += float3(1.00, 1.00, 1.00) * hotCore  * (isLight ? 0.76 : 0.90);
  pillLin += cresTint * lowerFill * 0.15;

  float fineRim = pow(max(1.0 - ndv, 0.0), 4.4);
  float upperRim = ramp(-0.15, 0.85, N.y);
  if (isLight) {
    pillLin = mix(pillLin, float3(0.06, 0.08, 0.13), fineRim * 0.80);
  } else {
    float3 rimC = mix(cresTint * 0.52, float3(0.96, 0.98, 1.00), upperRim);
    pillLin = mix(pillLin, rimC, fineRim * 0.78);
  }

  return mix(ground, float4(adjustColour(pillLin), 1.0), cov);
}
"""

private const val NEBULA = """
// Smooth harmonics on a two-dimensional torus, with no lattice or cell lookup.
// Integer wave vectors give both input axes an exact four-unit period.
float cloudNoise(float2 p) {
  float2 a = p * (TAU / 4.0);
  return 0.50 + 0.21 * sin(a.x + a.y + 0.63)
              + 0.15 * cos(a.x - 2.0 * a.y + 2.18)
              + 0.09 * sin(2.0 * a.x + a.y - 1.37)
              + 0.05 * cos(3.0 * a.x - a.y + 0.84);
}
// Sculpted deep-space nebula cloud with dark dust-lane carving, luminous core & soft organic edges
void evalNebulaCloud(float2 q, float2 center, float2 radii, float angle, float2 seed,
                     out float halo, out float core) {
  float2 d = q - center;
  float ca = cos(angle), sa = sin(angle);
  float2 rd = float2(d.x * ca - d.y * sa, d.x * sa + d.y * ca);
  rd.y += 1.5 * sin(rd.x * 0.15 + seed.x);
  float2 warp = float2(
    cloudNoise(rd * 0.09 + seed) - 0.5,
    cloudNoise(rd * 0.10 + seed + float2(6.4, 3.7)) - 0.5
  ) * 3.6;
  float2 u = (rd + warp) / radii;
  float r2 = dot(u, u);
  float structN = cloudNoise(u * 1.7 + seed * 1.4);
  float dustCarve = 0.24 + 0.76 * ramp(0.17, 0.89, structN);
  halo = exp(-r2 * 1.85) * dustCarve;
  core = exp(-r2 * 5.20) * ramp(0.28, 0.85, structN);
}

// cloud.xy carries diffuse gas and core; cloud.z carries its offset, softer heart.
float3 cloudSample(float2 q, float2 center, float2 radii, float angle, float2 seed,
                   float2 heartCenter, float2 heartSize, float4 heartProfile) {
  float halo, core;
  evalNebulaCloud(q, center, radii, angle, seed, halo, core);
  float2 h = (q - heartCenter) / heartSize;
  float d = dot(h, h);
  float heart = exp(-d * heartProfile.x) * heartProfile.y + exp(-d * heartProfile.z) * heartProfile.w;
  return float3(halo, core, heart);
}

float3 movingCloud(float2 q, float period, float2 center, float2 radii, float angle, float2 seed,
                   float2 heartCenter, float2 heartSize, float4 heartProfile) {
  float phase = fract(time / period);
  float width = 2.0 * halfWidth(16.0 / sizeDp.y);
  float spacing = repeatPeriod(width, 116.0);
  if (width >= 174.0) {
    // Repeat each cloud separately. Fade its diffuse tail to zero on both cell edges.
    q.y += 0.7 * sin(q.x * 0.037 + seed.x);
    float x = q.x - spacing * phase - center.x;
    float tile = floor(x / spacing + 0.5);
    q.x = x - tile * spacing + center.x;
    q.y += 0.95 * sin(TAU * phase) * cos((q.x - center.x) * 0.09);
    float3 cloud = cloudSample(q, center, radii, angle, seed, heartCenter, heartSize, heartProfile);
    cloud.z *= 0.72 + 0.28 * cos(TAU * phase);
    return cloud * (1.0 - smoothstep(0.4, 0.5, abs(x / spacing - tile)));
  }
  q.x -= spacing * phase;
  float2 next = q + float2(spacing, 0.0);
  float warp = 0.95 * sin(TAU * phase);
  q.y += warp * cos((q.x - center.x) * 0.09);
  next.y += warp * cos((next.x - center.x) * 0.09);
  float3 a = cloudSample(q, center, radii, angle, seed, heartCenter, heartSize, heartProfile);
  float3 b = cloudSample(next, center, radii, angle, seed, heartCenter, heartSize, heartProfile);
  float3 cloud = a * (1.0 - smoothstep(0.82, 1.0, phase)) + b * smoothstep(0.0, 0.18, phase);
  cloud.z *= 0.72 + 0.28 * cos(TAU * phase);
  return cloud;
}

float4 shadeSample(float2 localDp) {
  float scale = 16.0 / sizeDp.y;
  float2 p = localDp * scale;
  float halfW = halfWidth(scale);
  const float R = 8.0;
  bool isLight = false;

  float cxU = ramp(-28.0, 28.0, p.x);
  float3 caustC = mix(float3(0.76, 0.14, 0.58), float3(0.04, 0.68, 0.74), cxU);
  float4 ground = capsuleGround(p, halfW, R, 0.84, caustC, 0.09);
  p = moveBody(p, scale, halfW);

  if (abs(p.x) > halfW + 3.5 || abs(p.y) > R + 3.5) return ground;

  float d2, uAlong;
  float3 N;
  float2 spineXY;
  evalCapsule(p, halfW, R, d2, N, spineXY, uAlong);

  float aaWidth = 0.65 * scale / uPxPerDp;
  if (d2 > aaWidth * 1.5) return ground;
  float cov = ramp(aaWidth, -aaWidth, d2);

  float3 V = float3(0.0, 0.0, 1.0);
  float3 Rref = reflect(-V, N);
  float3 Psurf = float3(p, R * N.z);
  float ndv = clamp(N.z, 0.0, 1.0);
  float fresBase = pow(max(1.0 - ndv, 0.0), 5.0);

  float3 T1 = refract(-V, N, 1.0 / 1.50);

  // Deep dark near-black midnight indigo space interior
  float bgVar = cloudNoise(p * 0.048 + T1.xy * 5.0);
  float3 spaceCol = mix(float3(0.0018, 0.0020, 0.011), float3(0.0065, 0.0045, 0.025), bgVar);

  // ---- 4 Distinct Parallax Depth Layers ----

  // Depth 4 (deepest, d = 12.2): Deep cosmic violet-indigo veil far left
  float2 q4 = p + (T1.xy - float2(touchShift() * 0.08, 0.0)) * 12.2;
  float3 layer4 = movingCloud(q4, 27.0, float2(-32.0, 1.2), float2(15.5, 3.8), 0.22, float2(1.4, 3.7),
                              float2(0.0), float2(1.0), float4(0.0));
  spaceCol += float3(0.28, 0.020, 0.42) * layer4.x * 0.64 + float3(0.74, 0.12, 0.68) * layer4.y * 0.56;

  // Depth 3 (deep-mid, d = 7.8): Sculpted MAGENTA nebula cloud left-of-center
  float2 q3 = p + (T1.xy - float2(touchShift() * 0.08, 0.0)) * 7.8;
  float3 layer3 = movingCloud(q3, 21.0, float2(-13.5, -0.5), float2(14.2, 3.2), -0.24, float2(4.9, 9.2),
                              float2(-15.5, -0.9), float2(2.6, 1.9), float4(1.1, 0.24, 3.0, 0.32));
  spaceCol = spaceCol * (1.0 - 0.36 * layer3.x) + float3(0.58, 0.020, 0.36) * layer3.x * 0.88 + float3(1.00, 0.20, 0.66) * layer3.y * 0.90;

  // Depth 2 (mid-shallow, d = 4.6): Sculpted SEA-TEAL ionization ribbon curving right-of-center
  float2 q2 = p + (T1.xy - float2(touchShift() * 0.08, 0.0)) * 4.6;
  float3 layer2 = movingCloud(q2, 16.0, float2(14.5, 0.6), float2(15.5, 3.1), 0.18, float2(14.3, 2.2),
                              float2(16.5, 0.9), float2(2.4, 1.8), float4(1.2, 0.26, 3.2, 0.32));
  spaceCol = spaceCol * (1.0 - 0.44 * layer2.x) + float3(0.010, 0.42, 0.48) * layer2.x * 0.92 + float3(0.12, 0.94, 0.98) * layer2.y * 0.92;

  // Depth 1 (shallowest, d = 2.3): Delicate luminous ROSE wisp tucked right-lower
  float2 q1 = p + (T1.xy - float2(touchShift() * 0.08, 0.0)) * 2.3;
  float3 layer1 = movingCloud(q1, 12.0, float2(36.0, -1.0), float2(10.8, 2.6), -0.20, float2(19.2, 7.6),
                              float2(36.8, -1.1), float2(2.1, 1.5), float4(1.2, 0.22, 3.4, 0.28));
  spaceCol = spaceCol * (1.0 - 0.32 * layer1.x) + float3(0.64, 0.045, 0.26) * layer1.x * 0.74 + float3(0.98, 0.24, 0.50) * layer1.y * 0.76;

  // Three soft, gaseous, glowing nebula hearts at staggered depths & heights (no hard beads/dots!)
  spaceCol += float3(1.00, 0.42, 0.76) * layer3.z;
  spaceCol += float3(0.24, 0.96, 1.00) * layer2.z;
  spaceCol += float3(1.00, 0.38, 0.62) * layer1.z;

  // ---- Distinct Clear Glass Shell Enclosing the Dark Space Cavity ----
  float cavityMask = ramp(0.24, 0.54, ndv);
  float glassWallDark = exp(-sq((ndv - 0.32) / 0.10));
  float3 glassWallCol = isLight ? float3(0.012, 0.015, 0.042) : float3(0.005, 0.007, 0.022);
  float3 body = mix(glassWallCol, spaceCol, cavityMask);
  body *= (1.0 - 0.58 * glassWallDark);

  // Refined, crisp, glassy lower inner crescent (tight & optical)
  float endTaper  = pow(max(1.0 - abs(N.x) * 0.68, 0.0), 0.80);
  float cresInner = ramp(-0.42, -0.78, N.y) * ramp(-0.985, -0.82, N.y);
  float cresCore  = exp(-sq((N.y + 0.79) / 0.095)) * ramp(0.10, 0.38, ndv);
  float crescent  = (cresInner * 0.32 + cresCore * 0.92) * endTaper;
  float3 cresTint = mix(float3(0.84, 0.24, 0.70), float3(0.16, 0.88, 0.94), ramp(-28.0, 28.0, p.x));
  body += cresTint * crescent * (isLight ? 0.34 : 0.46);

  // Clean glass shell coat & broad softbox sitting clearly OVER the deep space interior
  float broadWin, hotCore, lowerFill;
  evalSoftboxStudio(p - float2(touchShift(), 0.0), N, halfW, R, 1.15, 0.17, broadWin, hotCore, lowerFill);

  float F = 0.032 + 0.968 * fresBase;
  float3 env = sampleStudioEnv(Psurf, Rref, 0.26);
  float3 pillLin = mix(body, env, clamp(F * 0.46, 0.0, 0.62));
  pillLin += float3(0.92, 0.96, 1.00) * broadWin * (isLight ? 0.40 : 0.44);
  pillLin += float3(1.00, 1.00, 1.00) * hotCore  * (isLight ? 0.72 : 0.86);
  pillLin += cresTint * lowerFill * 0.12;

  // Thin crisp bright glass rim clearly delineating the clear capsule shell!
  float thinRim = pow(max(1.0 - ndv, 0.0), 6.4);
  float upperRim = ramp(-0.18, 0.82, N.y);
  if (isLight) {
    float3 rimC = mix(float3(0.012, 0.016, 0.048), float3(0.24, 0.28, 0.44), upperRim * 0.55);
    pillLin = mix(pillLin, rimC, thinRim * 0.88);
  } else {
    float3 rimC = mix(float3(0.24, 0.30, 0.58), float3(0.95, 0.98, 1.00), upperRim);
    pillLin = mix(pillLin, rimC, thinRim * 0.90);
  }

  return mix(ground, float4(adjustColour(pillLin), 1.0), cov);
}
"""

private const val TOURMALINE = """
float4 shadeSample(float2 localDp) {
  float scale = 15.0 / sizeDp.y;
  float2 p = localDp * scale;
  float halfW = halfWidth(scale);
  const float R = 7.5;
  bool isLight = false;

  float gxZone = ramp(-10.0, 14.0, p.x);
  float3 caustC  = mix(float3(0.03, 0.90, 0.42), float3(0.95, 0.10, 0.36), gxZone);
  float4 ground = capsuleGround(p, halfW, R, 0.78, caustC, 0.14);
  p = moveBody(p, scale, halfW);

  if (abs(p.x) > halfW + 3.5 || abs(p.y) > R + 3.5) return ground;

  float d2, uAlong;
  float3 N;
  float2 spineXY;
  evalCapsule(p, halfW, R, d2, N, spineXY, uAlong);

  float aaWidth = 0.65 * scale / uPxPerDp;
  if (d2 > aaWidth * 1.5) return ground;
  float cov = ramp(aaWidth, -aaWidth, d2);

  float3 V = float3(0.0, 0.0, 1.0);
  float3 Rref = reflect(-V, N);
  float3 Psurf = float3(p, R * N.z);
  float ndv = clamp(N.z, 0.0, 1.0);
  float fresBase = pow(max(1.0 - ndv, 0.0), 5.0);
  float3 Lkey = normalize(float3(-0.10, 0.66, 0.74));
  float ndl = clamp(dot(N, Lkey), 0.0, 1.0);

  // Higher tourmaline IOR (~1.62) chromatic refraction
  float pathNorm, tirG, tTmp, unusedTir;
  float3 refrR = sampleLensWallpaper(p, N, R, spineXY, 1.60, tTmp, unusedTir);
  float3 refrG = sampleLensWallpaper(p, N, R, spineXY, 1.62, pathNorm, tirG);
  float3 refrB = sampleLensWallpaper(p, N, R, spineXY, 1.65, tTmp, unusedTir);
  float3 refrWall = float3(refrR.r, refrG.g, refrB.b);

  // 3D volumetric crystal zoning coordinate along refracted internal ray (slanted natural growth front!)
  float3 T1 = refract(-V, N, 1.0 / 1.62);
  float3 Pmid = Psurf + T1 * (R * 0.78);
  float zoneCoord = (Pmid.x + Pmid.y * 0.42 + (Pmid.z - 2.0) * 0.30) / 52.0;
  zoneCoord -= 0.15 * sin(TAU * fract(time / 16.0));
  zoneCoord += 0.022 * sin(Pmid.y * 0.44 + 0.5) + 0.016 * (vnoise(Pmid.xy * 0.14) - 0.5);

  float gW = ramp( 0.14, -0.22, zoneCoord);
  float rW = ramp(-0.14,  0.22, zoneCoord);
  float clearWaist = exp(-sq(zoneCoord / 0.125)); // real achroite clear-crystal transition zone!

  // Sumptuous deep tourmaline colours (ZERO mud at waist!)
  float3 gDeep = float3(0.0022, 0.056, 0.024);
  float3 gMid  = float3(0.006,  0.215, 0.095);
  float3 gEdge = float3(0.025,  0.640, 0.275);

  float3 rDeep = float3(0.095, 0.003, 0.025);
  float3 rMid  = float3(0.360, 0.014, 0.098);
  float3 rEdge = float3(0.880, 0.055, 0.275);

  // Achroite clear crystal transition zone (pale crystal mint-rose light, luminous & clean!)
  float3 wDeep = float3(0.045, 0.068, 0.066);
  float3 wMid  = float3(0.180, 0.240, 0.230);
  float3 wEdge = float3(0.560, 0.720, 0.680);

  float sideMix = ramp(-0.18, 0.18, zoneCoord);
  float3 cDeep = mix(gDeep, rDeep, sideMix);
  float3 cMid  = mix(gMid,  rMid,  sideMix);
  float3 cEdge = mix(gEdge, rEdge, sideMix);
  cDeep = mix(cDeep, wDeep, clearWaist * 0.52);
  cMid  = mix(cMid,  wMid,  clearWaist * 0.58);
  cEdge = mix(cEdge, wEdge, clearWaist * 0.52);

  // Beer-Lambert transmission drops smoothly at the clear achroite zone so light shines right through
  float3 sigG = float3(6.6, 0.80, 2.90);
  float3 sigR = float3(0.76, 5.60, 2.10);
  float3 sigW = float3(0.75, 0.72, 0.76);
  float3 sigma = mix(sigG, sigR, sideMix);
  sigma = mix(sigma, sigW, clearWaist * 0.78);
  float3 trans = exp(-sigma * (0.24 + pathNorm * 1.80));

  float edgeThin = 1.0 - pathNorm;
  float coreBelt = exp(-sq((N.y + 0.04) / 0.40)) * ramp(0.28, 0.90, pathNorm);
  float3 gemBody = mix(cDeep, cMid, ramp(0.05, 0.78, ndl * 0.76 + 0.24 * (0.5 + 0.5 * N.y)));
  gemBody = mix(gemBody, cEdge, pow(edgeThin, 0.88) * 0.74);
  gemBody = mix(gemBody, cDeep * 0.74, coreBelt * (0.72 - 0.30 * clearWaist));

  // Fine parallel longitudinal tourmaline c-axis growth lines at 2 parallax depths inside the crystal!
  float yIn1 = p.y + (T1.y - touchShift() * 0.035) * 3.2;
  float yIn2 = p.y + (T1.y - touchShift() * 0.035) * 6.4;
  float str1 = 0.5 + 0.5 * sin(yIn1 * 4.5 + 0.25 * sin(p.x * 0.045));
  float str2 = 0.5 + 0.5 * sin(yIn2 * 7.6 + 1.35 + 0.20 * sin(p.x * 0.06));
  float str3 = 0.5 + 0.5 * sin(yIn1 * 11.4 + 2.7);
  float striation = (str1 * 0.50 + str2 * 0.34 + str3 * 0.16);
  float coreVis = ramp(0.20, 0.68, ndv) * ramp(0.95, 0.35, abs(uAlong));
  // Modulate internal depth + very subtle silk sheen along crystal growth lines (completely calm!)
  gemBody *= mix(1.0, 0.88 + 0.26 * striation, coreVis * 0.75);
  float3 silkTint = mix(float3(0.06, 0.58, 0.28), float3(0.75, 0.12, 0.32), sideMix);
  silkTint = mix(silkTint, float3(0.78, 0.90, 0.88), clearWaist * 0.65);
  gemBody += silkTint * pow(striation, 3.0) * coreVis * (0.09 + 0.08 * clearWaist);

  float3 refrTinted = refrWall * trans * (isLight ? 0.62 : 1.18);
  float refrLum = dot(refrWall, float3(0.28, 0.52, 0.30));
  float3 body = gemBody * (0.70 + 0.65 * clamp(refrLum, 0.0, 1.25)) + refrTinted * (0.56 + 0.22 * clearWaist);

  float glow = travelingLight(p.x / repeatPeriod(2.0 * halfW, 104.0) - 0.09 * N.y, 11.0);
  body += cEdge * glow * ndv * 0.28;

  // Strong bi-colour luminous inner crescent tucked along the lower interior curve
  float endTaper  = pow(max(1.0 - abs(N.x) * 0.65, 0.0), 0.75);
  float cresInner = ramp(-0.24, -0.72, N.y) * ramp(-0.985, -0.78, N.y);
  float cresCore  = exp(-sq((N.y + 0.74) / 0.135)) * ramp(0.08, 0.36, ndv);
  float crescent  = (cresInner * 0.52 + cresCore * 0.92) * endTaper;

  float3 cresCol = mix(float3(0.06, 1.05, 0.44), float3(1.05, 0.12, 0.42), sideMix);
  cresCol = mix(cresCol, float3(0.88, 0.98, 0.94), clearWaist * 0.60);
  body += cresCol * crescent * (isLight ? 0.52 : 0.74);

  float topInner = exp(-sq((N.y - 0.84) / 0.10)) * ramp(0.08, 0.35, ndv) * endTaper;
  body += mix(float3(0.03, 0.48, 0.20), float3(0.62, 0.06, 0.20), sideMix) * topInner * 0.30;

  // Studio softbox & Fresnel reflection
  float broadWin, hotCore, lowerFill;
  evalSoftboxStudio(p - float2(touchShift(), 0.0), N, halfW, R, 1.18, 0.21, broadWin, hotCore, lowerFill);

  float F = 0.056 + 0.944 * fresBase;
  float3 env = sampleStudioEnv(Psurf, Rref, 0.32);
  float3 pillLin = mix(body, env, clamp(F * 0.58, 0.0, 0.72));
  pillLin += mix(float3(0.90, 1.00, 0.95), float3(1.00, 0.90, 0.94), sideMix) * broadWin * (isLight ? 0.40 : 0.45);
  pillLin += float3(0.99, 1.00, 1.00) * hotCore  * (isLight ? 0.70 : 0.82);
  pillLin += mix(float3(0.30, 0.92, 0.56), float3(0.92, 0.25, 0.48), sideMix) * lowerFill * 0.12;

  float rimBand  = pow(max(1.0 - ndv, 0.0), 3.4);
  float upperRim = ramp(-0.15, 0.85, N.y);
  if (isLight) {
    float3 rimL = mix(float3(0.003, 0.09, 0.04), float3(0.11, 0.008, 0.03), sideMix);
    pillLin = mix(pillLin, rimL, rimBand * 0.62);
  } else {
    float3 rimDark = mix(float3(0.006, 0.14, 0.06), float3(0.16, 0.01, 0.04), sideMix);
    float3 rimLit  = mix(float3(0.24, 0.88, 0.48), float3(0.92, 0.22, 0.46), sideMix);
    pillLin = mix(pillLin, mix(rimDark, rimLit, upperRim), rimBand * 0.48);
  }

  return mix(ground, float4(adjustColour(pillLin), 1.0), cov);
}
"""

private const val ABALONE = """
// Three band cycles and one palette cycle per shell length. The bends and their
// derivatives repeat after 112 design dp, including across a moving band boundary.
float shellBend(float2 q, out float2 direction) {
  float period = repeatPeriod(2.0 * halfWidth(14.0 / sizeDp.y), 112.0);
  float k = TAU / period;
  float a = k * q.x + 0.090 * q.y - 0.55;
  float b = k * q.x - 0.144 * q.y + 0.80;
  float c = 2.0 * k * q.x + 0.074 * q.y + 1.64;
  float2 gradient = float2(3.0 / period, 0.033)
                  + 0.67 * cos(a) * float2(k, 0.090)
                  - 0.37 * sin(b) * float2(k, -0.144)
                  + 0.07 * cos(c) * float2(2.0 * k, 0.074);
  // Where bands flatten, fade their directional sheen instead of amplifying a tiny slope.
  direction = gradient / sqrt(dot(gradient, gradient) + 0.0004);
  return 0.033 * q.y + 0.67 * sin(a) + 0.37 * cos(b) + 0.07 * sin(c);
}

// Lush, jewel-saturated, harmonious paua nacre palette (deep peacock teal, emerald sea-green, lapis blue-violet, silky rose)
float3 pauaSilkColor(float t) {
  float f = fract(t);
  float3 cDeepTeal   = float3(0.004, 0.215, 0.275);
  float3 cSeaGreen   = float3(0.008, 0.335, 0.165);
  float3 cPeacock    = float3(0.006, 0.260, 0.345);
  float3 cBlueViolet = float3(0.055, 0.055, 0.355);
  float3 cRoseNacre  = float3(0.320, 0.032, 0.220);

  if (f < 0.25) return mix(cDeepTeal,   cSeaGreen,   ramp(0.00, 0.25, f));
  if (f < 0.50) return mix(cSeaGreen,   cPeacock,    ramp(0.25, 0.50, f));
  if (f < 0.74) return mix(cPeacock,    cBlueViolet, ramp(0.50, 0.74, f));
  if (f < 0.88) return mix(cBlueViolet, cRoseNacre,  ramp(0.74, 0.88, f));
  return               mix(cRoseNacre,  cDeepTeal,   ramp(0.88, 1.00, f));
}

float4 shadeSample(float2 localDp) {
  float scale = 14.0 / sizeDp.y;
  float2 p = localDp * scale;
  float halfW = halfWidth(scale);
  const float R = 7.0;
  bool isLight = false;

  float4 ground = capsuleGround(p, halfW, R, 0.82, float3(0.025, 0.58, 0.54), 0.10);
  p = moveBody(p, scale, halfW);

  if (abs(p.x) > halfW + 3.5 || abs(p.y) > R + 3.5) return ground;

  float d2, uAlong;
  float3 N;
  float2 spineXY;
  evalCapsule(p, halfW, R, d2, N, spineXY, uAlong);

  float aaWidth = 0.65 * scale / uPxPerDp;
  if (d2 > aaWidth * 1.5) return ground;
  float cov = ramp(aaWidth, -aaWidth, d2);

  float3 V = float3(0.0, 0.0, 1.0);
  float3 Rref = reflect(-V, N);
  float3 Psurf = float3(p, R * N.z);
  float ndv = clamp(N.z, 0.0, 1.0);
  float fresBase = pow(max(1.0 - ndv, 0.0), 5.0);
  float3 Lkey = normalize(float3(-0.10, 0.66, 0.74));
  float ndl = clamp(dot(N, Lkey), 0.0, 1.0);

  // Refract through clear crystal dome (IOR 1.54) onto the curved paua nacre bed
  float3 T1 = refract(-V, N, 1.0 / 1.54);
  float domeDepth = 2.6 + (1.0 - ndv) * 1.8;
  float2 qNacre = p + T1.xy * domeDepth;

  float2 gradF;
  float bend = shellBend(qNacre, gradF);
  float period = repeatPeriod(2.0 * halfW, 112.0);
  float along = qNacre.x / period;
  float bandPhase = 3.0 * along + bend - fract(time / 5.0);
  float trough = 0.5 - 0.5 * cos(TAU * bandPhase);
  float viewShift = touchShift() * 0.024 + (1.0 - ndv) * 0.18 + dot(T1.xy, gradF) * 0.12;
  float3 nacreCol = pauaSilkColor(along + bend * 0.34 - fract(time / 15.0) + viewShift + 0.06);

  // A rounded trough has finite slope through both sides of each band boundary.
  float bandSilkWave = 0.52 + 0.68 * (sqrt(0.04 + trough) - 0.20) / (sqrt(1.04) - 0.20);
  float2 silkDir = normalize(float2(-0.22, 0.94));
  float plateletSheen = 0.72 + 0.42 * pow(0.5 + 0.5 * dot(gradF, silkDir), 1.6);
  float lineMod = 0.72 + 0.18 * cos(TAU * along + 0.15 * qNacre.y + 1.9);
  float growthLine = exp(-trough * 22.0) * lineMod;
  float3 deepGrowthTeal = float3(0.004, 0.038, 0.052);

  float sheen = travelingLight(p.x / period + 0.12 * bend, 9.0);
  float3 shellCol = nacreCol * bandSilkWave * (plateletSheen + sheen * 0.65);
  shellCol = mix(shellCol, deepGrowthTeal, growthLine * 0.52);

  // Rich sculptural cabochon depth under the clear crystal dome
  float domeShade = ramp(0.05, 0.84, ndv) * (0.56 + 0.54 * ndl);
  float midBelly  = exp(-sq((N.y + 0.06) / 0.42));
  shellCol *= (0.36 + 0.88 * domeShade);
  shellCol *= mix(1.0, 0.74, midBelly * 0.42);

  // Subtle dark internal glass bezel line where clear crystal cap meets shell edge
  float edgeBevel = exp(-sq((ndv - 0.22) / 0.12));
  shellCol = mix(shellCol, float3(0.003, 0.028, 0.040), edgeBevel * 0.45);

  // Luminous lower inner crescent inside the clear dome (picks up rich local paua colour!)
  float endTaper  = pow(max(1.0 - abs(N.x) * 0.65, 0.0), 0.75);
  float cresInner = ramp(-0.26, -0.74, N.y) * ramp(-0.985, -0.78, N.y);
  float cresCore  = exp(-sq((N.y + 0.75) / 0.125)) * ramp(0.08, 0.36, ndv);
  float crescent  = (cresInner * 0.46 + cresCore * 0.94) * endTaper;
  float3 cresTint = mix(float3(0.03, 0.56, 0.58), nacreCol * 2.25, 0.65);
  float3 body = shellCol + cresTint * crescent * (isLight ? 0.34 : 0.50);

  // Clear crystal dome clearcoat + broad curved softbox reflection (cleanly tucked below crown!)
  float broadWin, hotCore, lowerFill;
  evalSoftboxStudio(p - float2(touchShift(), 0.0), N, halfW, R, 1.18, 0.19, broadWin, hotCore, lowerFill);

  float F = 0.046 + 0.954 * fresBase;
  float3 env = sampleStudioEnv(Psurf, Rref, 0.32);
  float3 pillLin = mix(body, env, clamp(F * 0.54, 0.0, 0.68));
  pillLin += float3(0.88, 0.98, 1.00) * broadWin * (isLight ? 0.34 : 0.38);
  pillLin += float3(1.00, 1.00, 1.00) * hotCore  * (isLight ? 0.62 : 0.76);
  pillLin += nacreCol * lowerFill * 0.22;

  float rimBand  = pow(max(1.0 - ndv, 0.0), 3.8);
  float upperRim = ramp(-0.15, 0.85, N.y);
  if (isLight) {
    pillLin = mix(pillLin, float3(0.006, 0.042, 0.058), rimBand * 0.64);
  } else {
    float3 rimC = mix(float3(0.008, 0.08, 0.10), float3(0.22, 0.68, 0.72), upperRim);
    pillLin = mix(pillLin, rimC, rimBand * 0.48);
  }

  return mix(ground, float4(adjustColour(pillLin), 1.0), cov);
}
"""
