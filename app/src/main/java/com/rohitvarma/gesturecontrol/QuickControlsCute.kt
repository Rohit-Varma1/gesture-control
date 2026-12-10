package com.rohitvarma.gesturecontrol

/**
 * Two looks from the "cute, cool, elegant" drafts (2026-11-05, work/qc-cute-looks), which Rohit
 * marked Build: Firefly and Pocket (Gumdrops and Stickers skipped). Ported from the drafts' GLSL;
 * nothing moves by itself, no tilt and no clock. Units are dp from the card's middle, y down.
 * Light comes from the top left.
 *
 * Firefly: frosted moss-green glass with every control a small frosted lens set in it. Whatever is
 * on has a little warm light resting on its top-left shoulder that glows into the frost round it;
 * on a slider the light sits at the tip of the level.
 *
 * Pocket: the panel is a see-through grape plastic shell, like a 90s handheld: the screen softly
 * through it, the backs of the buttons as shadows inside, four screw posts in its corners and a
 * thick moulded edge. What is off is a clear plastic bubble showing the screen behind it; what is on
 * is soft berry rubber with a tiny green light glowing in the plastic just above it.
 */
internal fun cuteCraftSource(kind: Int): String =
    "const int CT_KIND = $kind;\n" + (
        if (kind == 1) MATERIAL_OWN + MATERIAL_BACK + "float3 ctBehind(float2 xy, float2 off) { return backSoft(xy, off) / 0.54; }\n"
        else "float3 ctBehind(float2 xy, float2 off) { return float3(0.0); }\n"
    ) + CUTE_AGSL

private const val CUTE_AGSL = """
// Firefly: upper glass, deep glass, the firefly's light, off lens, the glow it lends the frost.
// Pocket: shell, indicator light, the rim light of a clear bubble that is off, rubber on.
uniform float3 uPal[5];
uniform float4 uFx;     // Firefly: light, glow, edge light, shadows. Pocket: see-through, parts inside, indicator lights, edge.
uniform float uFeature; // Firefly: how big and bright the fireflies are. Pocket: how soft and round the buttons stand.
uniform float4 uSec[8];
uniform float uSecR[8];
uniform float4 uBtn[32];
uniform float2 uBtnInfo[32];

float ctLum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
float ctCover(float d, float aa) { return clamp(0.5 - d / max(aa, 0.0001), 0.0, 1.0); }
float4 ctOver(float4 under, float3 colour, float alpha) {
    return float4(colour * alpha + under.rgb * (1.0 - alpha), alpha + under.a * (1.0 - alpha));
}
// The rubber's dome over a key d inside its edge (R its rounding): how high, and how it tilts.
float3 ctDome(float2 v, float2 hb, float r, float rise, float R) {
    float d = sdRR(v, hb, r);
    float t = sat(-d / max(R, 0.5));
    float u = 1.0 - t;
    float h = sqrt(max(1.0 - u * u, 0.0));
    float dh = u / max(sqrt(max(1.0 - u * u, 0.0)), 0.08);
    // A squircle's direction, not the box's: the box's turns sharply along its diagonals and
    // drew a crease from corner to corner on a wide pill.
    float2 a = abs(v) / max(hb, float2(0.5));
    float2 g = float2(pow(a.x, 4.0) * sign(v.x) / max(hb.x, 0.5), pow(a.y, 4.0) * sign(v.y) / max(hb.y, 0.5));
    g = g / max(length(g), 0.00001);
    float2 gz = rise * dh * (-1.0 / max(R, 0.5)) * g * min(hb.x, hb.y);
    float3 n = normalize(float3(-gz, 1.0));
    return float3(n.x, n.y, h);
}

float4 scene(float2 p, float2 xy) {
    float2 q = p * 272.0;
    float2 hb = uHB * 272.0;
    float aa = uHB.x / max(uHalf.x, 1.0) * 272.0;
    float feature = clamp(uFeature, 0.0, 2.0);
    float3 light = normalize(float3(-0.45, -0.62, 0.64));
    float d = sdRR(q, hb, 26.0);
    float t = sat((q.y + hb.y) / max(2.0 * hb.y, 1.0));
    float4 result = float4(0.0);

    // The panel's own soft shadow on the screen.
    result.a = ss(12.0, -3.0, sdRR(q - float2(0.0, 5.0), hb, 26.0)) * 0.34;

    float3 body;
    if (CT_KIND == 0) {
        body = mix(uPal[0], uPal[1], t);
        body += uPal[0] * 0.45 * exp(-sq((q.x + hb.x - 40.0) / 140.0) - sq((q.y + hb.y - 60.0) / 160.0));
    } else {
        // Grape plastic: the screen softly through it, lighter towards the top.
        float3 behind = ctBehind(xy, float2(0.0));
        body = behind * uPal[0] * 1.55 * uFx.x + uPal[0] * 0.30 + float3(0.02, 0.0, 0.04);
        body *= mix(1.06, 0.86, t);
    }

    // The nearest group.
    float secD = 10000.0;
    float4 sec = float4(0.0, 0.0, 0.001, 0.001);
    float secR = 0.0;
    for (int i = 0; i < 8; i++) {
        if (uSec[i].z <= 0.0) continue;
        float4 b = uSec[i] * 272.0;
        float radius = uSecR[i] * 272.0;
        float dist = sdRR(q - b.xy, b.zw, radius);
        if (dist < secD) { secD = dist; sec = b; secR = radius; }
    }

    // Every key at once: the nearest, its shadow, the parts seen inside the plastic, and lights.
    float keyD = 10000.0;
    float4 keyBox = float4(0.0, 0.0, 0.001, 0.001);
    float keyR = 0.0;
    float keyOn = 0.0;
    float contact = 0.0;
    float inner = 0.0;
    float3 glow = float3(0.0);
    for (int i = 0; i < 32; i++) {
        if (uBtn[i].z <= 0.0) continue;
        float4 b = uBtn[i] * 272.0;
        float2 v = q - b.xy;
        float2 far = abs(v) - b.zw;
        if (max(far.x, far.y) > 60.0) continue;
        float radius = min(uBtnInfo[i].x * 272.0, min(b.z, b.w));
        float on = sat(uBtnInfo[i].y);
        float dist = sdRR(v, b.zw, radius);
        if (dist < keyD) { keyD = dist; keyBox = b; keyR = radius; keyOn = on; }
        if (CT_KIND == 0) {
            contact = max(contact, 1.0 - ss(-1.2, 2.5, sdRR(v - float2(0.0, 1.5), b.zw, radius)));
            if (on > 0.01) {
                // The firefly rests on the shoulder: on a rounded corner's arc, top left.
                float2 corner = b.xy - b.zw + radius;
                float2 at = corner + radius * float2(-0.62, -0.62);
                float od = length(q - at);
                float inside = ss(0.6, -0.6, dist);
                float k = (0.7 + 0.3 * feature) * on;
                glow += uPal[4] * exp(-od / 22.0) * 0.48 * inside * k * uFx.y;
                glow += uPal[4] * exp(-od / 6.5) * 0.30 * (1.0 - inside) * k * uFx.y;
                glow += uPal[4] * exp(-od / 26.0) * 0.09 * k * uFx.y;
                float core = 3.0 * (0.6 + 0.4 * feature);
                glow += uPal[2] * exp(-od / (3.4 * (0.6 + 0.4 * feature))) * 0.85 * k * uFx.x;
                // the little body of light, drawn over everything below
                glow += float3(1.0, 1.0, 0.86) * ss(core, core * 0.7, od) * k * min(uFx.x, 1.0);
            }
        } else {
            contact = max(contact, 1.0 - ss(-1.25, 2.5, sdRR(v - float2(0.0, 1.6), b.zw, radius)));
            inner = max(inner, 1.0 - ss(-2.5, 5.0, sdRR(v - float2(3.0, 5.0), b.zw, radius)));
            if (on > 0.01) {
                // Above a pill or a media key; on a round key's top-right shoulder, where a row of
                // names lies above it.
                bool roundKey = radius >= b.w - 0.5 && b.z < b.w * 1.25;
                float2 at = roundKey ? b.xy + b.w * float2(0.74, -0.74) : float2(b.x, b.y - b.w - 2.4);
                float od = length(q - at);
                glow += (float3(0.75, 1.0, 0.78) * ss(2.3, 1.5, od) + uPal[1] * exp(-od / 3.6) * 0.65 + uPal[1] * 0.75 * exp(-od / 11.0) * 0.27) * on * uFx.z;
            }
        }
    }

    // Slider fills (and the firefly at each fill's tip).
    float fillD = 10000.0;
    float4 fillBox = float4(0.0, 0.0, 0.001, 0.001);
    float fillR = 0.0;
    float fillUp = 0.0;
    for (int i = 0; i < 4; i++) {
        if (uFill[i].z <= 0.0) continue;
        float4 b = uFill[i] * 272.0;
        float radius = uFillR[i] * 272.0;
        float dist = sdRR(q - b.xy, b.zw, radius);
        if (dist < fillD) { fillD = dist; fillBox = b; fillR = radius; fillUp = uFillAxis[i]; }
        if (CT_KIND == 0) {
            bool up = uFillAxis[i] > 1.5;
            float2 at = up ? float2(b.x, b.y - b.w + b.z * 0.9) : float2(b.x + b.z - b.w * 0.9, b.y);
            float od = length(q - at);
            float k = 0.7 + 0.3 * feature;
            glow += uPal[2] * exp(-od / (3.4 * (0.6 + 0.4 * feature))) * 0.85 * k * uFx.x;
            glow += uPal[4] * exp(-od / 9.0) * 0.20 * k * uFx.y;
            glow += float3(1.0, 1.0, 0.86) * ss(3.0 * (0.6 + 0.4 * feature), 2.1 * (0.6 + 0.4 * feature), od) * k * min(uFx.x, 1.0);
        }
    }

    float2 at = p * uFieldMap.xy + uFieldMap.zw;
    float grooveD = fieldAt(at).g * 272.0;

    // Groups: a tray a little deeper, a shadow in under its top edge, a lip of light below.
    float2 sg = gradRR(q - sec.xy, sec.zw, secR);
    float inTray = ss(0.6, -0.6, secD);
    float e = exp(min(secD, 0.0) / (CT_KIND == 0 ? 2.0 : 1.4)) * inTray;
    body = mix(body, body * (CT_KIND == 0 ? 0.86 : 0.84), inTray);
    body *= 1.0 - 0.45 * e * max(-sg.y, 0.0) * uFx.w;
    body += float3(0.10) * e * max(sg.y, 0.0) * (CT_KIND == 0 ? uFx.z : uFx.w);
    if (CT_KIND == 0) body += uPal[2] * 0.22 * exp(-abs(secD) / 0.5) * max(-sg.y, 0.0) * 0.6 * uFx.z;

    if (CT_KIND == 1) {
        // The backs of the buttons, seen inside the plastic.
        body *= 1.0 - 0.42 * inner * uFx.y;
        // Screw posts in the corners.
        for (int k = 0; k < 4; k++) {
            float2 post = float2(k == 0 || k == 2 ? -hb.x + 17.0 : hb.x - 17.0, k < 2 ? -hb.y + 17.0 : hb.y - 17.0);
            float pd = length(q - post);
            body *= 1.0 - 0.45 * ss(5.2, 4.2, pd) * uFx.y;
            body += uPal[0] * 0.30 * ss(4.2, 3.2, pd) * ss(1.6, 2.6, pd) * uFx.y;
            body *= 1.0 - 0.5 * ss(1.4, 0.7, pd) * uFx.y;
        }
    }

    // Contact shadows round every key.
    body *= 1.0 - (CT_KIND == 0 ? 0.30 : 0.40) * contact * step(0.0, keyD) * uFx.w;

    // The key under this point.
    if (keyD < 1.0) {
        float2 v = q - keyBox.xy;
        float2 g = gradRR(v, keyBox.zw, keyR);
        float3 face;
        if (CT_KIND == 0) {
            // A frosted lens: a shade lighter, its rim lit on the far side from the light.
            face = body * 0.92 + uPal[3] * 0.25;
            float ke = exp(min(keyD, 0.0) / 1.6);
            face += uPal[2] * 0.30 * ke * max(dot(-g, normalize(float2(0.6, 0.8))), 0.0) * 0.7 * uFx.z;
        } else {
            float R = min(keyBox.z, keyBox.w) * 0.55;
            float3 dm = ctDome(v, keyBox.zw, keyR, 0.30 * feature, R);
            float3 n = float3(dm.xy, sqrt(max(1.0 - dot(dm.xy, dm.xy), 0.0)));
            // On: berry rubber. Off: a clear moulded bubble in the shell (Rohit picked it on
            // 2026-11-05 after charcoal, grey and six solid colours all missed): the screen
            // behind shows through it a little magnified, with a soft lit rim and no glint
            // ("removed shiny light pls").
            float3 rubber = uPal[3] * (0.62 + 0.38 * dot(n, light));
            float3 hv = normalize(light + float3(0.0, 0.0, 1.0));
            rubber += float3(1.0) * pow(max(dot(n, hv), 0.0), 14.0) * 0.16;
            rubber *= 0.80 + 0.20 * ss(0.0, 0.6, dm.z);
            float2 lensOff = (keyBox.xy - q) * 0.18 / 272.0;
            float3 seen = ctBehind(xy, lensOff) * uPal[0] * 1.55 * uFx.x + uPal[0] * 0.30 + float3(0.02, 0.0, 0.04);
            float3 clear = seen * mix(1.06, 0.86, t) * 1.35 + float3(0.10, 0.07, 0.15);
            // Held in the shell's own violet and darker than the berry of what is on: over the
            // Pixel's pink wallpaper the bubbles first glowed brighter than the keys that were on.
            float3 grape = uPal[0] / max(ctLum(uPal[0]), 0.001);
            clear = mix(clear, ctLum(clear) * grape, 0.45);
            float cl = ctLum(clear);
            float knee = ctLum(uPal[3]) * 0.62;
            if (cl > knee) clear *= (knee + (cl - knee) * 0.20) / cl;
            float rim = pow(1.0 - n.z, 1.4);
            float2 nd = n.xy / max(length(n.xy), 0.0001);
            float2 ld = normalize(light.xy);
            float3 rimLight = min(uPal[2] * 1.6 + float3(0.08), float3(1.0));
            clear += rimLight * rim * max(dot(nd, ld), 0.0) * 0.75;
            clear *= 1.0 - 0.40 * rim * max(dot(nd, -ld), 0.0);
            clear += rimLight * rim * 0.35;
            face = mix(clear, rubber, keyOn);
        }
        body = mix(body, face, ss(0.6, -0.6, keyD));
    }

    // Slider channels and their fills.
    if (grooveD < 1.0) {
        float3 channel = body * (CT_KIND == 0 ? 0.62 : 0.50);
        body = mix(body, channel, ss(0.6, -0.6, grooveD));
        if (fillD < 1.0) {
            float3 fill;
            if (CT_KIND == 0) {
                float along = fillUp > 1.5 ? sat((fillBox.y + fillBox.w - q.y) / max(2.0 * fillBox.w, 0.5)) : sat((q.x - (fillBox.x - fillBox.z)) / max(2.0 * fillBox.z, 0.5));
                fill = body / 0.62 * 0.95 + uPal[3] * 0.15 + uPal[4] * 0.45 * along * uFx.y;
            } else {
                float R = min(fillBox.z, fillBox.w) * 0.55;
                float3 dm = ctDome(q - fillBox.xy, fillBox.zw, fillR, 0.30 * feature, R);
                float3 n = float3(dm.xy, sqrt(max(1.0 - dot(dm.xy, dm.xy), 0.0)));
                fill = uPal[3] * (0.62 + 0.38 * dot(n, light));
                fill += float3(1.0) * pow(max(dot(n, normalize(light + float3(0.0, 0.0, 1.0))), 0.0), 14.0) * 0.16;
            }
            body = mix(body, fill, ss(0.6, -0.6, fillD));
        }
    }

    // The panel's own edge.
    if (CT_KIND == 0) {
        body += uPal[2] * 0.30 * exp(d / 1.4) * 0.7 * (1.0 - t * 0.7) * uFx.z;
    } else {
        float edge = ss(-6.0, -1.0, d) * uFx.w;
        body = mix(body, body * 1.35 + uPal[0] * 0.10, edge * 0.55);
        body += (uPal[0] * 0.5 + float3(0.12)) * exp(d / 1.2) * 0.8 * (1.0 - t * 0.6) * uFx.w;
        body *= 1.0 - 0.25 * ss(-7.0, -5.5, d) * ss(-4.5, -5.5, d) * uFx.w;
    }

    body += glow;
    return ctOver(result, body, ctCover(d, aa));
}
"""
