package com.rohitvarma.gesturecontrol

/** The three complete-panel studies selected on 2026-10-30. Their construction is visible
 * immediately; no touch, tilt or running clock is needed to reveal it. All geometry is read
 * from the real panel, including auxiliary rows and every small control.
 *
 * Refined the same day after Rohit found the first versions lacking finesse ("weird coloring"):
 * Strata is slate with copper layers, its controls carved wells that fill with warm light;
 * Suspension's keys are glass a shade lighter than the backing, with a lit top edge, a side and
 * a soft shadow, over rounded metal rails; Facet is deep sapphire glass with broad planes, a
 * strong bevel round its edge and chamfered keys, without the streak that crossed the panel.
 * Units are dp (the card's 272 units = 272 dp). Light comes from the top left. */
internal fun sculptureCraftSource(kind: Int): String =
    "const int SC_KIND = $kind;\n" + SCULPTURE_AGSL

private const val SCULPTURE_AGSL = """
uniform float3 uPal[5]; // upper body, deep body, reflected light, off, on
uniform float4 uFx;     // edge light, shadows, construction (layers / rails / planes), reflection
uniform float uFeature; // depth
uniform float4 uSec[8];
uniform float uSecR[8];
uniform float4 uBtn[32];
uniform float2 uBtnInfo[32];

float scCover(float d, float aa) { return clamp(0.5 - d / max(aa, 0.0001), 0.0, 1.0); }
float scLine(float d, float w) { return exp(-sq(d / max(w, 0.15))); }
float4 scOver(float4 under, float3 colour, float alpha) {
    return float4(colour * alpha + under.rgb * (1.0 - alpha), alpha + under.a * (1.0 - alpha));
}
// Facet's outline: a box with its corners cut at 45 degrees.
float scChamfer(float2 q, float2 hb, float cut) {
    float2 v = abs(q) - hb;
    return max(max(v.x, v.y), (v.x + v.y + cut) * 0.7071068);
}
float scBody(float2 q, float2 hb) {
    if (SC_KIND == 2) return scChamfer(q, hb - float2(1.0), 18.0);
    if (SC_KIND == 1) return sdRR(q, hb - float2(5.0), 20.0);
    return sdRR(q, hb - float2(2.0), 24.0);
}
float2 scNormal(float2 q, float2 hb) {
    // Rounded boxes have an exact direction; only Facet's cut corners need sampling.
    if (SC_KIND == 1) return gradRR(q, hb - float2(5.0), 20.0);
    if (SC_KIND == 0) return gradRR(q, hb - float2(2.0), 24.0);
    float e = 0.6;
    float2 g = float2(scBody(q + float2(e, 0.0), hb) - scBody(q - float2(e, 0.0), hb),
                      scBody(q + float2(0.0, e), hb) - scBody(q - float2(0.0, e), hb));
    float l = length(g);
    return l > 0.0001 ? g / l : float2(0.0, -1.0);
}
// Which of Facet's three broad planes a point is on, as a brightness, with soft seams.
float scPlanes(float2 q, float2 hb) {
    float a = q.y + hb.y * 0.30 - q.x * 0.58;
    float b = q.y - hb.y * 0.38 + q.x * 0.34;
    float upper = ss(1.2, -1.2, a);
    float lower = ss(-1.2, 1.2, b);
    return 1.0 + 0.15 * upper - 0.12 * lower;
}

float4 scene(float2 p, float2 xy) {
    float2 q = p * 272.0;
    float2 hb = uHB * 272.0;
    float aa = uHB.x / max(uHalf.x, 1.0) * 272.0;
    float depth = clamp(uFeature, 0.0, 2.0);
    float shadows = min(uFx.y, 1.5);
    float2 light = normalize(float2(-0.55, -0.83));
    float d = scBody(q, hb);
    float2 uv = q / max(hb, float2(1.0));
    float2 n = scNormal(q, hb);
    float facing = dot(n, light);
    float4 result = float4(0.0);

    // The panel's own shadow on the screen behind it, down and a little right.
    float outer = scBody(q - float2(1.0, 4.0 + 3.0 * depth), hb);
    result.a = ss(14.0, -3.0, outer) * 0.36 * shadows;

    float3 body;
    if (SC_KIND == 0) {
        // Slate, lighter at the top. A few broad, slow layer bands cross the face; no grain.
        body = mix(uPal[0], uPal[1], sat(0.22 + uv.y * 0.30 + uv.x * 0.08));
        float bandY = q.y + 9.0 * sin(q.x / 74.0 + 0.7) + 3.0 * sin(q.x / 31.0 + 2.0);
        float band = sin(bandY / 21.0);
        body *= 1.0 + band * 0.06 * uFx.z;
        body = mix(body, uPal[2] * 0.62, ss(0.82, 1.0, band) * 0.14 * uFx.z);
        // The layered edge: three steps down towards the outside, each a little darker and
        // warmer, each with a lit lip where it faces the light and a shadow under the far side.
        for (int k = 1; k < 4; k++) {
            float e = d + 4.4 * float(k);
            float below = ss(-0.45, 0.45, e);
            body *= 1.0 - below * 0.09 * depth;
            body = mix(body, body * float3(1.16, 0.96, 0.80), below * 0.55 * uFx.z);
            body += uPal[2] * scLine(e + 0.5, 0.55) * (0.15 + max(facing, 0.0)) * 0.42 * uFx.x;
            body *= 1.0 - scLine(e - 1.0, 1.0) * (0.3 + max(-facing, 0.0)) * 0.32 * shadows * depth;
        }
        body += uPal[2] * scLine(d + 0.6, 0.55) * (0.25 + 0.5 * max(facing, 0.0)) * 0.35 * uFx.x;
        // One broad, soft reflection across the upper left.
        body += uPal[2] * exp(-sq((q.x * 0.6 + q.y * 0.8 + hb.y * 0.55) / (hb.y * 0.55))) * 0.045 * uFx.w;
        result = scOver(result, body, scCover(d, aa));
    } else if (SC_KIND == 1) {
        // Smoked blue glass backing, lighter at the top, one soft vertical sheen.
        body = mix(uPal[1], uPal[0], sat(0.62 - uv.y * 0.34 - uv.x * 0.06));
        body += uPal[2] * exp(-sq((q.x + hb.x * 0.42 - q.y * 0.18) / (hb.x * 0.30))) * 0.05 * uFx.w;
        result = scOver(result, body, scCover(d, aa));
        // A rounded metal frame round the edge: lit along the top and left, dark below.
        float t = (d + 1.6) / 1.6;
        float3 metal = mix(uPal[1], uPal[2], 0.32);
        float roundness = 0.55 + 0.45 * sat(1.0 - t * t);
        float3 frame = metal * roundness * (0.82 + 0.38 * facing);
        frame += uPal[2] * scLine(t + 0.45, 0.28) * (0.2 + 0.6 * max(facing, 0.0)) * 0.55 * uFx.x;
        result = scOver(result, frame, scCover(abs(d + 1.6) - 1.6, aa));
    } else {
        // Deep sapphire glass: three broad planes, lighter towards the top left.
        body = mix(uPal[1], uPal[0], sat(0.66 - uv.y * 0.30 - uv.x * 0.14));
        body *= mix(1.0, scPlanes(q, hb), min(uFx.z, 1.5));
        float seamA = q.y + hb.y * 0.30 - q.x * 0.58;
        float seamB = q.y - hb.y * 0.38 + q.x * 0.34;
        body += uPal[2] * (scLine(seamA, 0.45) + scLine(seamB, 0.45)) * 0.06 * uFx.z;
        body += uPal[2] * exp(-sq((q.x * 0.7 + q.y * 0.7 + hb.y * 0.75) / (hb.y * 0.45))) * 0.05 * uFx.w;
        // The bevel round the edge: a cut face lit by its direction, crisp lines at both ends.
        float bevelW = 7.0 + 3.0 * depth;
        float bevel = ss(-bevelW - 0.6, -bevelW + 0.6, d);
        float3 cut = mix(body, uPal[2] * 0.55 + body * 0.45, 0.22) * (0.78 + 0.62 * facing);
        body = mix(body, cut, bevel * min(depth, 1.0) * 0.9 + bevel * 0.1);
        body += uPal[2] * scLine(d + 0.55, 0.5) * (0.3 + 0.7 * max(facing, 0.0)) * 0.55 * uFx.x;
        body += uPal[2] * scLine(d + bevelW, 0.5) * max(facing, 0.0) * 0.35 * uFx.x;
        body *= 1.0 - scLine(d + bevelW + 0.8, 0.8) * max(-facing, 0.0) * 0.25 * shadows;
        result = scOver(result, body, scCover(d, aa));
    }

    // Light falls off down the panel and a little towards its edges, under everything.
    float falloff = (1.10 - 0.20 * sat(0.5 + uv.y * 0.5)) * (1.0 - 0.10 * sq(sat(max(abs(uv.x), abs(uv.y)) - 0.55) / 0.45));
    result.rgb *= mix(1.0, falloff, scCover(d, aa));

    // Find the local section and local key once. These are measured boxes, not positions
    // guessed from a fixed illustration.
    float2 at = p * uFieldMap.xy + uFieldMap.zw;
    float3 field = fieldAt(at);
    float3 nextX = fieldAt(at + float2(1.0, 0.0));
    float3 nextY = fieldAt(at + float2(0.0, 1.0));
    float4 section = float4(0.0, 0.0, 0.001, 0.001);
    float secD = 10000.0;
    float secR = 0.0;
    for (int i = 0; i < 8; i++) {
        if (uSec[i].z <= 0.0) continue;
        float4 b = uSec[i] * 272.0;
        b.zw = max(b.zw - float2(0.9), float2(1.0));
        float radius = uSecR[i] * 272.0;
        if (SC_KIND == 2) radius = min(radius, 9.0);
        float dist = sdRR(q - b.xy, b.zw, radius);
        if (dist < secD) { section = b; secD = dist; secR = radius; }
    }
    bool narrow = section.z < hb.x * 0.63;
    bool footer = section.y > hb.y * 0.70;
    bool group = narrow || footer || section.w < 32.0;
    float2 secUV = (q - section.xy) / max(section.zw, float2(0.001));
    float secFace = dot(gradRR(q - section.xy, section.zw, secR), light);
    float secWall = exp(-max(-secD, 0.0) / (2.0 + 2.0 * depth));
    if (SC_KIND == 0) {
        // Smaller groups are cut into the stone: darker floors, a shadow under the near wall,
        // light on the far lip. The main group is the unbroken face; its keys are the wells.
        if (group) {
            float3 floorC = mix(body, uPal[1], 0.42) * (1.02 - secUV.y * 0.05);
            floorC *= 1.0 - secWall * max(secFace, 0.0) * 0.50 * depth * shadows;
            floorC += uPal[2] * secWall * max(-secFace, 0.0) * 0.16 * uFx.x;
            result = scOver(result, floorC, scCover(secD, aa));
            result.rgb += uPal[2] * scLine(secD - 0.5, 0.45) * max(-secFace, 0.0) * 0.22 * uFx.x * result.a;
        }
    } else if (SC_KIND == 1) {
        // Smaller groups are raised plates: a soft shadow, a side, a lit top edge.
        if (narrow || footer) {
            float under = sdRR(q - section.xy - float2(0.6, 2.2 * depth), section.zw, secR);
            result = scOver(result, float3(0.0), ss(6.0, -1.0, under) * 0.30 * shadows);
            result = scOver(result, uPal[1] * 0.70, scCover(under, aa));
            float3 plate = mix(uPal[0], uPal[1], sat(0.30 + secUV.y * 0.32 + secUV.x * 0.10));
            plate += uPal[2] * scLine(secD + 0.6, 0.55) * max(secFace, 0.0) * 0.50 * uFx.x;
            plate *= 1.0 - scLine(secD + 0.7, 0.8) * max(-secFace, 0.0) * 0.18 * depth;
            result = scOver(result, plate, scCover(secD, aa));
        }
    } else {
        // Each group is a pane of slightly darker glass set into the body, bevelled at its edge.
        float3 pane = mix(body, uPal[1], 0.30) * mix(1.0, scPlanes(q, hb), 0.5 * min(uFx.z, 1.5));
        float paneBevel = ss(-3.4, -2.2, secD);
        pane = mix(pane, pane * (0.80 - 0.55 * secFace) + uPal[2] * 0.06, paneBevel * min(depth, 1.0));
        pane += uPal[2] * scLine(secD + 0.5, 0.45) * max(-secFace, 0.0) * 0.30 * uFx.x;
        result = scOver(result, pane, scCover(secD, aa));
    }

    // The nearest key and, for Suspension, the nearest row of keys (its rail).
    float keyD = 10000.0;
    float keyR = 0.0;
    float4 keyBox = float4(0.0, 0.0, 0.001, 0.001);
    float keyOn = 0.0;
    float railY = 10000.0;
    if (field.b < 0.05 || SC_KIND == 1) {
        for (int i = 0; i < 32; i++) {
            if (uBtn[i].z <= 0.0) continue;
            float4 b = uBtn[i] * 272.0;
            if (SC_KIND == 1 && abs(q.y - b.y) < abs(q.y - railY)) railY = b.y;
            // Inset the painted face only: glyphs, labels, hit targets and layout stay put.
            float inset = b.z < b.w * 1.25 ? 1.6 : 1.1;
            b.zw = max(b.zw - float2(inset), float2(1.0));
            float2 delta = abs(q - b.xy) - b.zw;
            if (max(delta.x, delta.y) > 14.0) continue;
            float radius = min(uBtnInfo[i].x * 272.0, min(b.z, b.w));
            if (SC_KIND == 2) radius = min(radius, b.z < b.w * 1.25 ? 6.0 : 9.0);
            float dist = sdRR(q - b.xy, b.zw, radius);
            if (dist < keyD) { keyD = dist; keyBox = b; keyR = radius; keyOn = uBtnInfo[i].y; }
        }
    }
    float on = sat(keyOn);
    if (SC_KIND == 1 && !footer && !narrow && railY < 9000.0) {
        // A rounded rod behind each row of keys, running the width of the group.
        float t = (q.y - railY) / 1.4;
        float rod = scCover(abs(q.y - railY) - 1.4, aa) * scCover(abs(q.x) - hb.x + 9.0, aa);
        float3 metal = mix(uPal[1], uPal[2], 0.30) * (0.50 + 0.50 * sat(1.0 - t * t));
        metal += uPal[2] * scLine(t + 0.45, 0.25) * 0.40 * uFx.x;
        result = scOver(result, float3(0.0), scCover(abs(q.y - railY - 1.8) - 1.6, aa) * 0.20 * shadows * min(uFx.z, 1.0));
        result = scOver(result, metal, rod * min(uFx.z, 1.0));
    }
    if (keyD < 14.0) {
        float2 keyUV = (q - keyBox.xy) / max(keyBox.zw, float2(0.001));
        float face = dot(gradRR(q - keyBox.xy, keyBox.zw, keyR), light);
        float rim = exp(-max(-keyD, 0.0) / (1.6 + depth));
        float sweep = sat(0.5 + keyUV.x * 0.18 + keyUV.y * 0.32);
        float core = exp(-dot(keyUV, keyUV) * 1.8);
        // A gloss band along the top of a raised key.
        float gloss = exp(-sq((keyUV.y + 0.70) / 0.17)) * sat(1.0 - sq(keyUV.x) * sq(keyUV.x));
        float3 colour;
        if (SC_KIND == 0) {
            // A well cut into the stone. Off: a dark floor, the near wall in shadow, the far
            // lip lit. On: the well holds warm light, brightest in the middle, and it spills
            // a little onto the stone round it.
            result.rgb += uPal[4] * exp(-max(keyD, 0.0) / 5.0) * 0.20 * on * result.a * (keyD > 0.0 ? 1.0 : 0.0);
            float3 off = uPal[3] * mix(0.86, 1.12, sweep);
            float3 lit = mix(uPal[4] * float3(0.62, 0.47, 0.36), uPal[4] * 1.10 + uPal[2] * 0.14, sat(core * 1.25));
            colour = mix(off, lit, on);
            colour *= 1.0 - rim * max(face, 0.0) * (0.55 - 0.30 * on) * depth * shadows;
            colour += uPal[2] * rim * max(-face, 0.0) * 0.20 * uFx.x;
            result = scOver(result, float3(0.0), scLine(keyD - 0.4, 0.5) * 0.35 * depth);
        } else if (SC_KIND == 1) {
            // A glass key floating over the backing: soft shadow, a visible side, a lit top edge.
            float2 offset = float2(0.6, 2.6) * depth;
            float under = sdRR(q - keyBox.xy - offset, keyBox.zw, keyR);
            result = scOver(result, float3(0.0), ss(6.0, -1.5, under) * ss(-0.5, 1.0, keyD) * 0.34 * shadows);
            result.rgb += uPal[4] * exp(-max(keyD, 0.0) / 6.0) * 0.22 * on * (keyD > 0.0 ? 1.0 : 0.0);
            float side = sdRR(q - keyBox.xy - float2(0.0, 1.6 * depth), keyBox.zw, keyR);
            float3 sideC = mix(uPal[3], uPal[4], on) * 0.58;
            result = scOver(result, sideC, scCover(side, aa) * ss(-0.5, 0.5, keyD));
            float3 off = uPal[3] * mix(1.16, 0.88, sweep);
            float3 lit = mix(uPal[4] * 0.60, uPal[4] * 1.06 + uPal[2] * 0.16, sat(core * 1.3)) * mix(1.04, 0.92, sweep);
            colour = mix(off, lit, on);
            colour += uPal[2] * scLine(keyD + 0.55, 0.55) * max(face, 0.0) * 0.55 * uFx.x;
            colour *= 1.0 - rim * max(-face, 0.0) * 0.16 * depth;
            colour += uPal[2] * gloss * (0.10 + 0.14 * on) * uFx.w;
        } else {
            // A chamfered crystal: a flat table and a bevel lit by its direction.
            float2 offset = float2(0.4, 1.6) * depth;
            float under = sdRR(q - keyBox.xy - offset, keyBox.zw, keyR);
            result = scOver(result, float3(0.0), ss(4.0, -1.0, under) * ss(-0.5, 1.0, keyD) * 0.32 * shadows);
            result.rgb += uPal[4] * exp(-max(keyD, 0.0) / 4.5) * 0.14 * on * (keyD > 0.0 ? 1.0 : 0.0);
            float diag = sat(0.5 + 0.32 * (keyUV.x + keyUV.y));
            float3 off = mix(uPal[3] * 1.22, uPal[3] * 0.80, diag);
            float3 lit = mix(uPal[4] * 0.98 + uPal[2] * 0.04, uPal[4] * 0.62, diag);
            colour = mix(off, lit, on);
            float bevel = ss(-2.8, -1.8, keyD);
            colour = mix(colour, colour * (0.80 + 0.60 * face) + uPal[2] * 0.05, bevel * min(depth, 1.0));
            colour += uPal[2] * scLine(keyD + 0.5, 0.45) * max(face, 0.0) * 0.45 * uFx.x;
            // The table's own soft highlight, in the top left corner.
            colour += uPal[2] * ss(-0.15, -0.75, keyUV.x + keyUV.y) * (1.0 - bevel) * (0.05 + 0.03 * on) * uFx.w;
        }
        result = scOver(result, colour, scCover(keyD, aa));
    }

    // The live slider channels and fills, in any level layout.
    float grooveD = field.g * 272.0;
    if (grooveD < 1.0) {
        float2 groG = outOf(field.g, nextX.g, nextY.g);
        float gFace = dot(groG, light);
        float3 channel = uPal[1] * 0.50;
        channel *= 1.0 - scLine(grooveD + 0.8, 0.9) * max(gFace, 0.0) * 0.35 * depth;
        channel += uPal[2] * scLine(grooveD + 0.6, 0.6) * max(-gFace, 0.0) * 0.16 * uFx.x;
        result = scOver(result, channel, scCover(grooveD, aa));
        float fillD = 10000.0;
        for (int i = 0; i < 4; i++) {
            if (uFill[i].z <= 0.0) continue;
            fillD = min(fillD, sdRR(p - uFill[i].xy, uFill[i].zw, uFillR[i]) * 272.0);
        }
        float3 fill = uPal[4] * (0.92 + 0.14 * scLine(grooveD + 1.6, 1.2));
        result = scOver(result, fill, scCover(fillD, aa));
    }
    return result;
}
"""
