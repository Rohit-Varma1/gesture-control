package com.rohitvarma.gesturecontrol

/**
 * Night lake's scene, one AGSL program over the card and its shadow: sky, moon and halo, three
 * ridges, the lake mirroring them with a slow ripple and a wavering moon column, and the action
 * stones (dark glass discs) with their reflections and landing rings. Ported from the draft
 * (`lake.js`) in its own units: the card at rest is 680 x 650 draft px, [uS] screen px each.
 */
internal const val NIGHT_LAKE_SKSL = """
uniform float4 uBox;      // the card now: centre x, y and half width, height (px)
uniform float uRad;       // its corner (px)
uniform float uS;         // screen px per scene unit
uniform float uPx;        // screen px per draft screen px (density / 2.625)
uniform float uT;         // water clock, seconds
uniform float uSettle;    // 1 as it opens, 0 once the water has settled
uniform float uMoonY;     // the moon's centre, scene units
uniform float uRingT;     // 1 once landed: no rings
uniform float uP;         // how far the card has grown
uniform float uN;         // how many stones
uniform float uX0;        // first stone's x, scene units
uniform float uDX;        // between stones
uniform float uR0;        // a stone's radius at rest
uniform float uSt[6];     // each stone's landing, 0 to 1
uniform float uDng[6];    // 1 for Force stop
uniform float uGlow;      // Moon glow dial
uniform float uShim;      // Shimmer dial (ripple amplitude)
uniform float uRim;       // Glow dial: the card's lit edge

const float CW = 680.0;
const float CH = 650.0;
const float K = 0.7296;
const float SY = 376.0;
const float MX = 340.0;
const float MR = 45.0;
const float STONE_Y = 494.0;
const float3 GLOW = float3(0.62, 0.88, 0.72);

float sq(float x) { return x * x; }
float h21(float2 p) { p = fract(p * float2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float vn(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = h21(floor(i + float2(0.5, 0.5)));
    float b = h21(floor(i + float2(1.5, 0.5)));
    float c = h21(floor(i + float2(0.5, 1.5)));
    float d = h21(floor(i + float2(1.5, 1.5)));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}
float sdRR(float2 p, float2 h, float r) {
    float2 q = abs(p) - h + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
float4 over(float4 top, float4 under) { return top + under * (1.0 - top.a); }

// The ridges, drawn at 932 px wide and scaled to the card.
float ridge1(float X) {
    float x = X / K;
    float h = 478.0 - 34.0 * (0.5 + 0.5 * sin(x * 0.0062 + 1.3)) - 9.0 * sin(x * 0.017 + 0.4) - 4.0 * sin(x * 0.041 + 2.0);
    return K * (h + 24.0 * exp(-sq((x - 466.0) / 170.0)));
}
float ridge2(float X) {
    float x = X / K;
    float a = abs(x - 466.0) / 466.0;
    return K * (512.0 - 14.0 * (0.5 + 0.5 * sin(x * 0.0081 + 4.0)) - 6.0 * sin(x * 0.023 + 1.0) - 38.0 * a * a);
}
float ridge3(float X) {
    float x = X / K;
    float a = abs(x - 466.0) / 466.0;
    return K * (536.0 - 5.0 * sin(x * 0.011 + 2.2) - 3.0 * sin(x * 0.029) - 46.0 * pow(a, 2.6));
}

float3 land(float2 q, float aa, float moonK) {
    float ty = clamp(q.y / SY, 0.0, 1.0);
    float3 col = mix(float3(0.045, 0.085, 0.150), float3(0.120, 0.200, 0.265), smoothstep(0.0, 0.85, ty));
    col = mix(col, float3(0.285, 0.275, 0.265), 0.55 * smoothstep(0.62, 1.0, ty));
    float2 M = float2(MX, uMoonY);
    float dm = length(q - M);
    col += GLOW * (0.16 * exp(-max(dm - MR, 0.0) / 22.0) + 0.05 * exp(-dm / 220.0)) * uGlow;
    float disc = 1.0 - smoothstep(MR - 1.2 - aa, MR + 1.2 + aa, dm);
    float mu = sqrt(max(0.0, 1.0 - dm * dm / (MR * MR)));
    float2 mp = (q - M) / MR;
    float shade = 0.55 * vn(mp * 1.6 + float2(3.1, 1.7)) + 0.30 * vn(mp * 3.3 + float2(8.0, 2.0)) + 0.15 * vn(mp * 6.5 + 1.0);
    float3 mc = float3(0.66, 0.72, 0.66) * (0.80 + 0.20 * mu) * (1.0 - 0.13 * smoothstep(0.38, 0.75, shade))
        * (0.96 + 0.06 * dot(mp, float2(-0.6, -0.8)));
    col = mix(col, mix(col, mc, moonK), disc);
    float h1 = ridge1(q.x);
    float h2 = ridge2(q.x);
    float h3 = ridge3(q.x);
    float lit = exp(-sq((q.x - MX) / 180.0));
    float3 farC = float3(0.090, 0.140, 0.200) + GLOW * 0.05 * lit;
    farC = mix(farC, float3(0.20, 0.22, 0.24), 0.5 * smoothstep(h1 + 3.0, h2 + 3.0, q.y));
    farC += GLOW * 0.10 * lit * exp(-max(q.y - h1, 0.0) / 2.2);
    col = mix(col, farC, smoothstep(h1 - aa, h1 + aa, q.y));
    float3 midC = float3(0.060, 0.098, 0.145);
    midC = mix(midC, float3(0.15, 0.17, 0.20), 0.45 * smoothstep(h2 + 4.0, h3 + 4.0, q.y));
    col = mix(col, midC, smoothstep(h2 - aa, h2 + aa, q.y));
    float3 nearC = float3(0.040, 0.068, 0.100);
    nearC = mix(nearC, float3(0.10, 0.12, 0.15), 0.35 * smoothstep(h3 + 1.5, SY, q.y));
    col = mix(col, nearC, smoothstep(h3 - aa, h3 + aa, q.y));
    return col;
}

float ripX(float2 q, float d) {
    float a = (0.8 + d * 0.010) * (1.0 + 7.0 * uSettle) * uShim;
    return a * (0.6 * sin(d * 0.15 - uT * 1.0 + 2.0 * sin(q.x * 0.006 + uT * 0.15)) + 0.4 * sin(d * 0.065 + uT * 0.6 + q.x * 0.0033));
}

float3 water(float2 q, float aa) {
    float d = max(q.y - SY, 0.0);
    float dx = ripX(q, d);
    float2 rq = float2(q.x + dx, SY - d - 1.0 + 0.4 * sin(d * 0.11 - uT * 0.7) * (1.0 + 4.0 * uSettle) * uShim);
    float3 refl = land(rq, aa * 2.0 + 3.0, 0.0);
    float f = mix(0.62, 0.42, clamp(d / 260.0, 0.0, 1.0));
    float3 col = mix(float3(0.035, 0.070, 0.105), refl * float3(0.86, 0.95, 1.0), f);
    // The moon's reflection: a soft wavering column of light, faintly green.
    float px = q.x - MX - dx * 1.8 - 3.0 * sin(d * 0.045 - uT * 0.5) * uShim;
    float w = MR * 0.75 + d * 0.10;
    float column = exp(-px * px / (2.0 * w * w));
    float bands = 0.70 + 0.30 * vn(float2(d * 0.045 - uT * 0.25, px * 0.015 + uT * 0.04));
    float reach = exp(-max(d - (SY - uMoonY) * 0.9, 0.0) / 170.0);
    col += float3(0.42, 0.80, 0.56) * column * bands * 0.26 * reach * smoothstep(0.0, 14.0, d) * uGlow;
    col += float3(0.30, 0.60, 0.45) * 0.035 * exp(-sq(px / (w * 3.0))) * uGlow;
    col += float3(0.35, 0.42, 0.40) * 0.22 * exp(-d / 2.0) * (0.5 + 0.5 * exp(-sq((q.x - MX) / 200.0)));
    return col;
}

float3 stoneTint(float danger) { return mix(float3(0.050, 0.100, 0.095), float3(0.135, 0.050, 0.058), danger); }

float4 stone(float2 q, float2 v, float R, float aa, float danger) {
    float dd = length(v);
    float2 n = v / R;
    float z = sqrt(max(0.0, 1.0 - min(dot(n, n), 1.0)));
    float3 refr = water(q + n * R * 0.55 * (1.0 - z), aa);
    float3 col = stoneTint(danger) + refr * 0.40;
    float edge = pow(1.0 - z, 2.2);
    col += float3(0.20, 0.27, 0.27) * edge * (0.25 + 0.75 * max(0.0, -n.y));
    float2 hl = n - float2(-0.22, -0.55);
    col += float3(0.80, 0.95, 0.86) * 0.10 * exp(-dot(hl, hl) / 0.07);
    col += float3(0.05, 0.10, 0.10) * max(0.0, n.y) * 0.6;
    float rim = smoothstep(R - 3.0, R - 1.0, dd) * (1.0 - smoothstep(R - 1.0, R + aa, dd));
    col += float3(0.55, 0.75, 0.70) * rim * 0.22 * (0.35 + 0.65 * max(0.0, -n.y));
    float cov = 1.0 - smoothstep(R - aa, R + aa, dd);
    return float4(col, cov);
}

float3 stoneCol(float2 v, float R, float danger) {
    float2 n = v / R;
    float z = sqrt(max(0.0, 1.0 - min(dot(n, n), 1.0)));
    return stoneTint(danger) + float3(0.03, 0.06, 0.07)
        + float3(0.20, 0.27, 0.27) * pow(1.0 - z, 2.2) * (0.25 + 0.75 * max(0.0, -n.y));
}

half4 main(float2 p) {
    float2 C = uBox.xy;
    float2 H = uBox.zw;
    float paa = 0.7;
    float sd = sdRR(p - C, H, uRad);
    float shA = 0.42 * exp(-max(sd, 0.0) / (30.0 * uPx)) * smoothstep(-2.0 * uPx, 6.0 * uPx, sd) * uP;
    float4 outc = float4(0.0, 0.0, 0.0, shA);
    float cov = 1.0 - smoothstep(-paa, paa, sd);
    if (cov > 0.0) {
        float2 q = (p - C) / uS + float2(CW, CH) * 0.5;
        float aa = paa / uS;
        float3 col = q.y < SY ? land(q, aa, 1.0) : water(q, aa);

        // The nearest stone along x.
        float best = 1e9;
        float bx = 0.0;
        float ps = 0.0;
        float danger = 0.0;
        for (int i = 0; i < 6; i++) {
            float sx = uX0 + float(i) * uDX;
            float dxs = abs(q.x - sx);
            if (float(i) < uN && dxs < best) {
                best = dxs;
                bx = sx;
                ps = uSt[i];
                danger = uDng[i];
            }
        }
        float R = uR0 * (0.85 + 0.15 * ps);
        float2 sc = float2(bx, STONE_Y + (1.0 - ps) * 22.0);
        float2 v = q - sc;
        float a = smoothstep(0.0, 0.35, ps);
        float shadow = exp(-(sq(v.x / (R * 1.15)) + sq((v.y - R * 0.82) / (R * 0.30))));
        col *= 1.0 - 0.45 * shadow * a;
        float rp = clamp((ps - 0.45) / 0.55, 0.0, 1.0) * (1.0 - step(0.999, uRingT));
        float ringR = R * (1.05 + 1.0 * rp);
        float re = length(float2(v.x, (v.y - R * 0.80) * 2.6));
        float ring = exp(-sq((re - ringR) / 6.0)) * 0.07 * (1.0 - rp) * (1.0 - rp) * step(0.001, rp);
        col += float3(0.5, 0.78, 0.62) * ring;
        float wl = R * 0.90;
        if (v.y > wl && abs(v.x) < R + 6.0) {
            float dd = v.y - wl;
            float2 rv = float2(v.x + 0.8 * sin(dd * 0.2 - uT * 1.0) * (1.0 + 5.0 * uSettle) * uShim, wl - dd * 1.8);
            float rc = 1.0 - smoothstep(R - 3.0 * aa - 2.0, R + 3.0 * aa + 2.0, length(rv));
            float rf = 0.5 * (1.0 - smoothstep(0.0, R * 0.9, dd)) * a;
            col = mix(col, stoneCol(rv, R, danger) * 0.85, rc * rf);
        }
        if (length(v) < R + 3.0) {
            float4 st = stone(q, v, R, aa, danger);
            col = mix(col, st.rgb, st.a * a);
        }
        col += (h21(p + fract(uT)) - 0.5) / 255.0;
        outc = over(float4(col * cov, cov), outc);
    }
    float top = 1.0 - smoothstep(C.y - H.y, C.y + H.y, p.y);
    float rimL = exp(-sq(sd / uPx + 0.8) / 1.2) * 0.20 * (0.4 + 0.6 * top) * uP * uRim;
    outc.rgb += float3(0.55, 0.75, 0.78) * rimL;
    return half4(outc);
}
"""
