package com.rohitvarma.gesturecontrol

/**
 * Ripple's one full-screen program (the draft's fragment shader, ripple.js), run as a RenderEffect
 * over everything Visual Recents draws. Its input `grid` is that content as drawn this frame
 * (backdrop, the floating cards and their shadows, the pills); `app0` is the app you were in and
 * `atlas` the same picture at six levels of blur (made by [GlassSwellLevels], read as Glass swell
 * reads them).
 *
 * Per pixel: the distance to the centre of the rings and the three Gaussian crests there (height
 * and slope in closed form); the water carries what lies under each crest outward (inward on the
 * way back) by up to [RippleModel.CARRY] units, softens it a little and splits its colour slightly;
 * the app gives way to the grid across the main crest; the leading slope catches the light from the
 * top left and the trailing slope falls into shade. No loops but the few blur taps.
 *
 * Coordinates: window pixels in, the draft's units inside (1080 across). Colour is premultiplied:
 * where the grid is see-through, so is the water, and the light added is scaled by its alpha.
 *
 * AGSL changes from the draft's GLSL: textureLod becomes the app's blurred levels and, for the live
 * grid (no levels), four taps round a small disc (the draft blurred it at most about a level, 2 px);
 * the status bar's band is read unbent, as Glass swell reads it (the draft drew the status icons
 * over everything); a closing that goes away mid-opening fades the water out (uGone); the Light dial
 * scales every light and shade term, the Waves dial the crests' height (so the carry, softening,
 * colour split and slopes).
 */
internal const val RIPPLE_OPENING_AGSL = """
uniform shader grid;
uniform shader app0;
uniform shader atlas;

uniform float2 uSizePx;
uniform float uU;
uniform float2 uC;
uniform float4 uW1;
uniform float4 uW2;
uniform float4 uW3;
uniform float uLead;
uniform float uGridOn;
uniform float uFadeIn;
uniform float uCarry;
uniform float uBlur;
uniform float uSplit;
uniform float uLight;
uniform float2 uSbar;
uniform float2 uBar;
uniform float uAppLod;
uniform float uGridLod;
uniform float uHasBlur;
uniform float uNoApp;
uniform float uGone;
uniform float4 uAppMap;
uniform float uAppPx;
uniform float4 uLv1;
uniform float4 uLv2;
uniform float4 uLv3;
uniform float4 uLv4;
uniform float4 uLv5;
uniform float4 uLv6;

const float2 LDIR = float2(-0.5145, -0.8575);

float2 toPx(float2 q) {
    return clamp(q * uU, float2(0.5), uSizePx - float2(0.5));
}

// A blur level asked in the draft's units, as a level of a picture whose own pixels are [off]
// levels finer: lod 0 is a sharp read on any screen, so the offset comes in over the first level.
float levelFor(float lod, float off) {
    return lod + off * clamp(lod, 0.0, 1.0);
}

// The live grid has no levels: a sharp read, or four taps round a small disc about the size the
// draft's level would have blurred it (at most a level or two, where a crest is tallest).
float4 gridAt(float2 q, float lod) {
    float2 p = toPx(q);
    float4 c = float4(grid.eval(p));
    float l = max(levelFor(lod, uGridLod), 0.0);
    if (l < 0.25) return c;
    float r = 0.6 * exp2(min(l, 3.5));
    float4 s = float4(grid.eval(clamp(p + float2(r, r * 0.4), float2(0.5), uSizePx - float2(0.5))));
    s += float4(grid.eval(clamp(p + float2(-r * 0.4, r), float2(0.5), uSizePx - float2(0.5))));
    s += float4(grid.eval(clamp(p + float2(-r, -r * 0.4), float2(0.5), uSizePx - float2(0.5))));
    s += float4(grid.eval(clamp(p + float2(r * 0.4, -r), float2(0.5), uSizePx - float2(0.5))));
    return mix(c, 0.2 * c + 0.2 * s, smoothstep(0.25, 0.75, l));
}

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

// The app at a blur level (the draft's textureLod): two neighbouring levels, mixed. Until the levels
// are made (the first frames of a show) the sharp picture is read through four taps instead.
float4 appAt(float2 q, float lod) {
    if (uNoApp > 0.5) return gridAt(q, lod);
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
            float r = 0.6 * exp2(min(l, 3.5)) * uAppPx;
            float4 s = float4(app0.eval(p + float2(r, r * 0.4)));
            s += float4(app0.eval(p + float2(-r * 0.4, r)));
            s += float4(app0.eval(p + float2(-r, -r * 0.4)));
            s += float4(app0.eval(p + float2(r * 0.4, -r)));
            d = mix(d, 0.2 * d + 0.2 * s, smoothstep(0.25, 0.75, l));
        }
        c = mix(d, c, uHasBlur);
    }
    return c;
}

// What shows at q: the app, the grid, or the two mixed across the main crest.
float4 under(float2 q, float lod, float m) {
    if (m <= 0.0) return appAt(q, lod);
    if (m >= 1.0) return gridAt(q, lod);
    return mix(appAt(q, lod), gridAt(q, lod), m);
}

// Height (x) and slope per sigma along the outward direction (y) of one crest.
float2 crest(float r, float4 w) {
    float x = (r - w.x) / w.y;
    float e = w.z * exp(-x * x);
    return float2(e, -2.0 * x * e);
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord / uU;
    float2 v = p - uC;
    float r = length(v);
    float2 n = v / max(r, 1e-3);
    float centre = smoothstep(0.0, 60.0, r);
    float2 c1 = crest(r, uW1);
    float2 c2 = crest(r, uW2);
    float2 c3 = crest(r, uW3);
    float H = c1.x + c2.x + c3.x;
    float S = c1.y + c2.y + c3.y;
    // The status bar's band is read unbent (its icons hand over where the app becomes the grid).
    float keep = smoothstep(uBar.x, uBar.y, p.y);
    float Hk = H * keep;
    // The water carries what lies under each crest along with it.
    float2 q = p - n * uLead * centre * uCarry * Hk;
    float lod = uBlur * Hk;
    // The app gives way to the grid across the main crest: the grid comes up on its trailing side.
    float s1 = uW1.y;
    float d1 = r - uW1.x;
    float m = (1.0 - smoothstep(-0.75 * s1, 0.75 * s1, d1 + 0.2 * s1 * uLead)) * uGridOn;
    m = mix(1.0, m, uFadeIn);
    if (uNoApp > 0.5) m = 1.0;
    float4 col;
    float cs = uSplit * Hk;
    if (cs > 0.05) {
        float2 o2 = n * cs;
        float4 mid = under(q, lod, m);
        col = float4(under(q + o2, lod, m).r, mid.g, under(q - o2, lod, m).b, mid.a);
    } else {
        col = under(q, lod, m);
    }
    float a = col.a;
    float3 c = col.rgb;
    float lum = dot(c, float3(0.3, 0.55, 0.15)) / max(a, 1e-3);
    float sb = 0.35 + 0.65 * smoothstep(uSbar.x, uSbar.y, p.y);
    float lf = 0.6 + 0.4 * dot(n * uLead, LDIR);
    float Sk = S * keep;
    float lit = max(-Sk * uLead, 0.0) * uLight;
    float shade = max(Sk * uLead, 0.0) * uLight;
    // Trailing slopes fall into shade, leading slopes catch the light; broad, so it reads as water.
    c *= max(1.0 - 0.36 * shade, 0.0);
    c *= 1.0 + 0.30 * lit * lf;
    float glint = max(-Sk * uLead, 0.0);
    c += a * float3(0.78, 0.85, 1.0) * glint * lit * lf * sb * (0.07 + 0.20 * (1.0 - smoothstep(0.05, 0.5, lum)));
    // The crests' bodies catch a little sky.
    c = mix(c, a * float3(0.62, 0.70, 0.86), clamp(0.08 * Hk * lf * sb * uLight, 0.0, 1.0));
    col = float4(c, a);
    // A closing that goes away while the water still moves: it settles into Recents.
    if (uGone > 0.0) col = mix(col, gridAt(p, 0.0), uGone);
    return half4(col);
}
"""
