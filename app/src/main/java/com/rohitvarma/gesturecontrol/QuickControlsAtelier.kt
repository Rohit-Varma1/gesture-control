package com.rohitvarma.gesturecontrol

/**
 * Lightwell and Lacquer, selected from the corrected Numbers-layout drafts (2026-10-29).
 * Geometry comes only from CraftField and the live slider fills: no illustrative layout or
 * reduced set of controls. Both draw the full body, all groups, every key and the ADB row.
 * The parameter changes the material construction: Lightwell has raised glass and pooled
 * light; Lacquer has glossy enamel wells and pressed champagne insets. Neither runs a clock
 * at rest. Distances below are dp, as in the drafts, not physical display pixels.
 */
internal fun atelierCraftSource(lacquer: Boolean): String =
    "const float AT_LACQUER = ${if (lacquer) "1.0" else "0.0"};\n" + ATELIER_AGSL

private const val ATELIER_AGSL = """
uniform float3 uPal[5]; // upper body, lower body, reflected light, off, on
uniform float4 uFx;    // edge light, shadows, light pools / clear coat, broad reflection
uniform float uFeature;
uniform float4 uSec[8];
uniform float uSecR[8];
uniform float4 uBtn[32];
uniform float2 uBtnInfo[32];

float4 atSection(float2 p) {
    float best = 1e5;
    float4 box = float4(p, 0.001, 0.001);
    for (int j = 0; j < 8; j++) {
        if (uSec[j].z <= 0.0) continue;
        float dj = sdRR(p - uSec[j].xy, uSec[j].zw, uSecR[j]);
        if (dj < best) { best = dj; box = uSec[j]; }
    }
    return box;
}
float2 atKeyUV(float2 p) {
    for (int j = 0; j < 32; j++) {
        float4 b = uBtn[j];
        if (b.z <= 0.0) continue;
        float2 v = abs(p - b.xy) - b.zw;
        if (max(v.x, v.y) <= 0.004) return (p - b.xy) / max(b.zw, float2(0.001));
    }
    return float2(0.0);
}

float atDp(float dp) { return dp / 272.0; }
float atCover(float d, float aa) { return clamp(0.5 - d / max(aa, 0.00001), 0.0, 1.0); }
float atEdge(float d, float width) { return exp(-sq(d / max(width, 0.15))); }

// Smooth, broad highlight over a coloured body, its steep rim kept out of the writing area.
float3 atButton(float d, float2 g, float lit, float press, float2 light, float2 uv) {
    float depth = clamp(uFeature, 0.0, 2.0);
    float inward = max(-d, 0.0);
    float rim = exp(-inward / (2.1 + 1.6 * depth));
    float facing = dot(g, light);
    float3 off = uPal[3] * (0.93 + 0.15 * max(facing, 0.0) * rim);
    float sweep = sat(0.50 + uv.x * 0.22 + uv.y * 0.28);
    off *= mix(1.32, 0.76, sweep);
    float3 on = mix(uPal[4] * 1.10 + uPal[2] * 0.07,
        uPal[4] * mix(float3(0.55, 0.73, 0.79), float3(0.88, 0.74, 0.70), AT_LACQUER), sweep);
    float bloom = exp(-sq((uv.x + 0.35) / 0.9) - sq((uv.y + 0.62) / 0.8));
    on += uPal[2] * bloom * 0.08 * uFx.z;
    // Enamel keeps a broad champagne face. Glass darkens only at its rounded lens edge.
    float edgeShade = mix(0.27, 0.14, AT_LACQUER) * rim * max(-facing, 0.0);
    on *= 1.0 - edgeShade;
    on = mix(on, uPal[2], rim * max(facing, 0.0) * 0.22 * uFx.x);
    float3 c = mix(off, on, lit);
    // A narrow highlight and a heavier lower edge describe real thickness without outlining
    // the glyph. Pressing compresses this bevel continuously instead of adding a second effect.
    c += uPal[2] * atEdge(d + 0.85, 0.8) * max(facing, 0.0) * 0.24 * uFx.x * (1.0 - 0.65 * press);
    c *= 1.0 - atEdge(d + 1.7, 1.5) * max(-facing, 0.0) * 0.30 * depth * (1.0 - 0.65 * press);
    c *= 1.0 - press * 0.10;
    return c;
}

float4 scene(float2 p, float2 xy) {
    float2 q = p * 272.0;
    float2 hb = uHB * 272.0;
    float aa = uHB.x / max(uHalf.x, 1.0) * 272.0;
    float d = sdRR(q, hb, 26.0);
    float depth = clamp(uFeature, 0.0, 2.0);
    float shadow = min(uFx.y, 1.5);
    float cover = atCover(d, aa);
    float outside = ss(17.0, -2.0, sdRR(q - float2(1.5, 5.0), hb, 26.0)) * 0.34 * shadow;
    if (cover <= 0.0) return float4(0.0, 0.0, 0.0, outside);

    float2 at = p * uFieldMap.xy + uFieldMap.zw;
    float3 f = fieldAt(at);
    float3 fx = fieldAt(at + float2(1.0, 0.0));
    float3 fy = fieldAt(at + float2(0.0, 1.0));
    float3 sec = float3(f.r * 272.0, outOf(f.r, fx.r, fy.r));
    float3 gro = float3(f.g * 272.0, outOf(f.g, fx.g, fy.g));
    float3 btn = float3(f.b * 272.0, outOf(f.b, fx.b, fy.b));
    float3 fill = float3(FAR, 0.0, 0.0);
    for (int i = 0; i < 4; i++) {
        float3 v = sdg(p, uFill[i], uFillR[i]);
        if (v.x < fill.x) fill = v;
    }
    fill.x *= 272.0;
    float litDistance = litAt(at) * 272.0;
    float on = atCover(litDistance, aa);
    float press = uTouch.w * exp(-max(uTouch.z, 0.0) * 5.5)
        * exp(-sq(length(p - uTouch.xy) / atDp(28.0)));
    press = clamp(press, 0.0, 1.0);
    float2 light = normalize(float2(-0.55 + uTilt.x * 0.12, -0.83 + uTilt.y * 0.10));
    float2 uv = q / max(hb, float2(1.0));
    float gradient = sat(0.48 + uv.x * 0.18 + uv.y * 0.27);
    float3 c = mix(uPal[0], uPal[1], gradient);

    // Groups are cut into the plate, with a soft dark upper lip and light along the lower lip.
    float inSection = atCover(sec.x, aa);
    float sEdge = exp(-max(-sec.x, 0.0) / (2.0 + depth * 2.0));
    float sFacing = dot(sec.yz, light);
    float3 group = c * (1.0 - 0.19 * depth);
    group *= 1.0 - max(sFacing, 0.0) * sEdge * 0.36 * depth * shadow;
    group += uPal[2] * max(-sFacing, 0.0) * atEdge(sec.x + 0.9, 0.75) * 0.18 * uFx.x;
    // A broad upper gloss belongs to the enamel; the glass has restrained light within it.
    group += uPal[2] * max(sFacing, 0.0) * exp(-max(-sec.x, 0.0) / 13.0)
        * mix(0.025, 0.075, AT_LACQUER) * uFx.z;
    // Narrow sections are the real number/fader tiles, raised above the surrounding wells.
    float4 sectionBox = atSection(p);
    float raised = sectionBox.z < uHB.x * 0.63 ? 1.0 : 0.0;
    float2 sectionUV = (p - sectionBox.xy) / max(sectionBox.zw, float2(0.001));
    float tileSweep = sat(0.45 + sectionUV.x * 0.22 + sectionUV.y * 0.33);
    float3 tile = mix(uPal[0] * 1.12, uPal[1] * 0.76, tileSweep);
    tile += uPal[2] * atEdge(sec.x + 0.9, 0.9) * max(sFacing, 0.0) * 0.26 * uFx.x;
    tile *= 1.0 - exp(-max(-sec.x, 0.0) / 3.0) * max(-sFacing, 0.0) * 0.35 * depth;
    float level = 0.0;
    for (int i = 0; i < 4; i++) {
        if (abs(uFill[i].x - sectionBox.x) < sectionBox.z && abs(uFill[i].y - sectionBox.y) < sectionBox.w)
            level = max(level, sat(uFill[i].z / max(sectionBox.z - atDp(10.0), 0.001)));
    }
    float poolHeight = ss(1.0 - max(level, 0.001) * 1.8, 1.0, sectionUV.y) * step(0.001, level);
    tile += uPal[4] * poolHeight * 0.12 * uFx.z * (1.0 - AT_LACQUER);
    group = mix(group, tile, raised);
    float raisedShadow = ss(5.0, -2.0, sec.x - 2.0) * ss(-0.5, 1.0, sec.x) * raised;
    c *= 1.0 - raisedShadow * 0.30 * shadow;
    c = mix(c, group, inSection);

    // Buttons cast a soft shadow onto their own group. Its offset shrinks under a touch.
    float2 offset = float2(1.0, mix(4.0, 2.5, AT_LACQUER)) * depth * (1.0 - 0.6 * press);
    float behindButton = fieldAt((p - offset / 272.0) * uFieldMap.xy + uFieldMap.zw).b * 272.0;
    float castShadow = ss(6.0, -2.0, behindButton) * ss(-0.4, 1.0, btn.x);
    c *= 1.0 - castShadow * mix(0.38, 0.30, AT_LACQUER) * shadow;
    // Lightwell's lit lenses throw a small, local pool. Enamel keeps the glaze quiet.
    float pool = exp(-max(litDistance, 0.0) / 8.0) * ss(-0.3, 2.0, btn.x);
    c += uPal[4] * pool * 0.065 * uFx.z * (1.0 - AT_LACQUER);
    if (btn.x < 1.0) {
        float3 key = atButton(btn.x, btn.yz, on, press, light, atKeyUV(p));
        c = mix(c, key, atCover(btn.x, aa));
    }

    // Sliders use the same material, including Numbers' short bars and vertical layouts.
    if (gro.x < 1.0) {
        float3 channel = uPal[1] * 0.49;
        channel += uPal[2] * atEdge(gro.x + 0.6, 0.6) * max(-dot(gro.yz, light), 0.0) * 0.10 * uFx.x;
        c = mix(c, channel, atCover(gro.x, aa));
        float3 fillColour = uPal[4] * (0.90 + 0.09 * max(dot(fill.yz, light), 0.0));
        fillColour += uPal[2] * atEdge(fill.x + 0.55, 0.55) * 0.11 * uFx.x;
        c = mix(c, fillColour, atCover(fill.x, aa));
    }

    // One coherent reflection over the coat, strongest in the upper-left and at the plate rim.
    float sheen = exp(-sq((q.x * 0.74 + q.y * 0.48 + hb.y * 0.40 - uTilt.x * 8.0 - press * 5.0) / 48.0));
    c += uPal[2] * sheen * mix(0.022, 0.045, AT_LACQUER) * uFx.w;
    float2 outward = gradRR(p, uHB, 26.0 / 272.0);
    float edgeLight = max(dot(outward, light), 0.0);
    c += uPal[2] * atEdge(d + 0.85, 0.75) * (0.06 + 0.27 * edgeLight) * uFx.x;
    c *= 1.0 - atEdge(d + 2.4, 1.8) * max(-dot(outward, light), 0.0) * 0.24 * depth;
    return float4(max(c, float3(0.0)) * cover, cover) + float4(0.0, 0.0, 0.0, outside * (1.0 - cover));
}
"""
