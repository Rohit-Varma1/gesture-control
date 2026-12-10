package com.rohitvarma.gesturecontrol

/**
 * Dock round thirteen (2026-11-24): the eight looks Rohit marked Build on the board «Dock
 * backgrounds, round 13 (v2)» (Infinity well skipped). Each program is the draft's own shader from
 * work/dock-round13/board/<id>.html, turned from GLSL to AGSL word for word, in the drafts' Pixel
 * pixels (toDraft), so it follows any phone, any dock height and the real icon centres (uIconX,
 * uIconN). The helpers below are the drafts' exact versions where the shared dock ones differ by a
 * little (shadow offset, the colour read above the dock, screen blend clamp, radius clamp).
 *
 * Every look: uS its glow or lustre (Strength), uP: x its shape dial (Thickness), y Rim light,
 * z Colour shift, w Icon or Wallpaper colours (Tint).
 */
internal fun roundThirteenDockSource(look: DockLook): String = ROUND_THIRTEEN_SHARED + when (look) {
    DockLook.CELESTA -> CELESTA_DOCK
    DockLook.SILK_DUO -> SILK_DUO_DOCK
    DockLook.VESICA -> VESICA_DOCK
    DockLook.VELVET_BOLSTER -> VELVET_BOLSTER_DOCK
    DockLook.SOMMERSO -> SOMMERSO_DOCK
    DockLook.VELVET_STRATA -> VELVET_STRATA_DOCK
    DockLook.STAR_CABOCHON -> STAR_CABOCHON_DOCK
    DockLook.ORBITAL -> ORBITAL_DOCK
    else -> error("Not a round thirteen dock: $look")
}

internal val ROUND_THIRTEEN_LOOKS = setOf(
    DockLook.CELESTA, DockLook.SILK_DUO, DockLook.VESICA, DockLook.VELVET_BOLSTER,
    DockLook.SOMMERSO, DockLook.VELVET_STRATA, DockLook.STAR_CABOCHON, DockLook.ORBITAL,
)

private const val ROUND_THIRTEEN_SHARED = """
float3 screenOn13(float3 a, float3 b) { return 1.0 - (1.0 - clamp(a, 0.0, 1.0)) * (1.0 - clamp(b, 0.0, 1.0)); }
float smin13(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / max(k, 0.001), 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}
float sdPD13(float2 q) { return sdBox(q - pcD(), phD(), min(uPanelR / dpx(), phD().y)); }
float2 nPD13(float2 q) {
    float2 e = float2(1.5, 0.0);
    float2 g = float2(sdPD13(q + e.xy) - sdPD13(q - e.xy), sdPD13(q + e.yx) - sdPD13(q - e.yx));
    return g / max(length(g), 0.0001);
}
float3 shadedD13(float3 base, float2 q, float d, float k, float fw) {
    float s = (1.0 - smoothstep(-6.0, 30.0, sdPD13(q - float2(0.0, 13.0)))) * k;
    return base * (1.0 - min(s, 0.92) * smoothstep(-fw, fw, d) * uAlpha);
}
float3 tintAbove13(float2 r) {
    float3 c = wallB(float2(r.x, uIconY - 240.0 * dpx()));
    c = mix(float3(luma(c)), c, 1.8);
    return clamp(c / max(max(c.r, max(c.g, c.b)), 0.08), 0.0, 1.0);
}
"""

private const val CELESTA_DOCK = """
float celestaSd(float2 q, float2 pc, float2 ph, float rad, float scallop, float2 tq, float tz) {
    float sc = clamp(scallop, 0.0, 1.6);
    float waistH = ph.y * mix(1.0, 0.74, clamp(sc, 0.0, 1.15));
    float waistR = min(rad, waistH);
    float d = sdBox(q - pc, float2(ph.x, waistH), waistR);
    if (sc <= 0.01) return d;
    float domeR = ph.y * (0.94 + 0.11 * min(sc, 1.25));
    float domes = 1e5;
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        float swell = 6.0 * exp(-sq((cx - tq.x) / 115.0)) * tz;
        float di = length(q - float2(cx, 2021.5)) - (domeR + swell);
        domes = smin13(domes, di, 34.0);
    }
    float baseBox = sdBox(q - pc, ph, min(rad, ph.y));
    float sculpted = smin13(d, domes, 30.0);
    return ph.y > 140.0 ? min(sculpted, baseBox) : mix(baseBox, sculpted, clamp(sc, 0.0, 1.0));
}

float3 renderCelesta(float2 r, float3 base) {
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float2 pc = pcD();
    float2 ph = phD();
    float rad = min(uPanelR / dpx(), ph.y);
    float2 tq = toDraft(uTouch.xy);
    float sc = uP.x;
    float d = celestaSd(q, pc, ph, rad, sc, tq, uTouch.z);

    // Clean shadow beneath the scalloped crystal (no lopsided end leak!)
    float dSh = celestaSd(q - float2(0.0, 13.0), pc, ph, rad, sc, tq, uTouch.z);
    float sh = (1.0 - smoothstep(-6.0, 28.0, dSh)) * 0.60;
    float3 outside = base * (1.0 - sh * smoothstep(-fw, fw, d) * uAlpha);
    if (d > fw + 1.0) return clamp(outside, 0.0, 1.0);

    float across = clamp((q.x - (pc.x - ph.x)) / max(2.0 * ph.x, 1.0), 0.0, 1.0);
    float moving = smoothstep(0.0, 0.05, uMotion);
    float wave = 0.08 * sin(uTime * 0.26 + across * 3.2) * moving;

    // Deep mid-tone lagoon-teal to sapphire-indigo crystal palette (never pale!)
    float3 seaA = float3(0.10, 0.56, 0.58);
    float3 seaB = float3(0.14, 0.44, 0.76);
    float3 seaC = float3(0.28, 0.34, 0.78);
    float3 crystalHue = mix(seaA, seaB, smoothstep(0.05, 0.55, across + wave));
    crystalHue = mix(crystalHue, seaC, smoothstep(0.45, 0.95, across + wave));
    crystalHue = hueRound(crystalHue, uP.z * 6.2831853);

    // Continuous sculpted normal of the melted 5-dome glass (smooth pinched saddles, no hard vertical bars!)
    float2 e = float2(1.5, 0.0);
    float2 n = float2(
        celestaSd(q + e.xy, pc, ph, rad, sc, tq, uTouch.z) - celestaSd(q - e.xy, pc, ph, rad, sc, tq, uTouch.z),
        celestaSd(q + e.yx, pc, ph, rad, sc, tq, uTouch.z) - celestaSd(q - e.yx, pc, ph, rad, sc, tq, uTouch.z)
    );
    n /= max(length(n), 0.0001);

    // Soft subsurface icon pools (gentle ambient tint, no hard ring)
    float3 iconPools = float3(0.0);
    float iconCalm = 1.0;
    float R = max(uIconR / dpx(), 58.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        float ri = length(q - float2(cx, 2021.5));
        iconPools += uGlow[i] * exp(-sq(ri / 90.0)) * 0.16 * uP.w;
        iconCalm *= 1.0 - 0.25 * exp(-sq(ri / (R * 0.95)));
    }

    // Smooth optical lens refraction around the scalloped rim and hourglass saddles
    float edgeK = smoothstep(-34.0, 0.0, d);
    float2 tbVec = q - tq;
    float tb = exp(-sq(length(tbVec) / 150.0)) * uTouch.z;
    float2 bend = n * edgeK * edgeK * 44.0 - tbVec * 0.26 * tb;

    float3 refr = float3(
        seeD(q + bend * 0.88, 0.42).r,
        seeD(q + bend * 1.00, 0.42).g,
        seeD(q + bend * 1.14, 0.42).b
    );

    // Rich deep jewel crystal body (target p50 ~ 64, matching Lantern's calm richness)
    float vGrad = 1.0 - clamp((q.y - (pc.y - ph.y)) / max(2.0 * ph.y, 1.0), 0.0, 1.0);
    float wallGlow = 0.20 + 0.54 * exp(d / 22.0) + 0.18 * vGrad;
    float3 deepCore = crystalHue * 0.26 + float3(0.025, 0.045, 0.09);
    float3 body = mix(deepCore, crystalHue * 0.68, wallGlow * min(uS, 1.5)) * iconCalm;
    body += refr * 0.34 + tintAbove13(r) * 0.06 + iconPools * uS;

    // Broad gliding liquid sheen across the curved saddles
    float glintX = pc.x + (ph.x * 0.72) * sin(uTime * 0.19) * moving;
    float sheen = exp(-sq((q.x + (q.y - pc.y) * 0.8 - glintX) / 145.0)) * 0.10 * uP.y;
    body += mix(float3(0.85, 0.98, 1.0), crystalHue, 0.4) * (sheen + 0.26 * tb);

    // Crisp scalloped glass bevel & distinct top-of-dome specular crown so each dome reads as thick 3D glass!
    float topLit = clamp(-(n.x * 0.22 + n.y * 0.97), 0.0, 1.0);
    float botLit = clamp(n.x * 0.35 + n.y * 0.93, 0.0, 1.0);
    float rimLine = exp(-sq((d + 1.4) / 1.5)) * (0.30 + 0.95 * pow(max(topLit, 0.0001), 1.4));
    float topCrown = exp(-sq((d + 6.0) / 3.8)) * pow(max(topLit, 0.0001), 2.0) * 0.58;
    float innerCushion = exp(-sq((d + 8.5) / 4.0)) * botLit * botLit * 0.32;
    body = screenOn13(clamp(body, 0.0, 1.0), mix(float3(0.96, 1.0, 1.0), crystalHue, 0.20) * (rimLine + topCrown + innerCushion) * uP.y);

    float inside = 1.0 - smoothstep(-fw, fw, d);
    return clamp(paneFinish(outside, base, body, inside, r), 0.0, 1.0);
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    return half4(half3(renderCelesta(r, base)), 1.0);
}
"""

private const val SILK_DUO_DOCK = """
float3 renderSilkDuo(float2 r, float3 base) {
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD13(q);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float moving = smoothstep(0.0, 0.05, uMotion);

    float3 outside = shadedD13(base, q, d, 0.62, fw);
    if (d > fw + 1.0) return outside;

    float nx = (q.x - pc.x) / max(ph.x, 1.0);
    float sw = clamp(uP.x, 0.0, 2.0);
    float phase1 = nx * 2.55 + 0.52 * sin(uTime * 0.22) * moving;
    float phase2 = nx * 4.20 - uTime * 0.15 * moving + 0.6;
    float tbX = exp(-sq((q.x - tq.x) / 155.0)) * uTouch.z;
    float pushDir = tq.y < pc.y ? 1.0 : -1.0;
    float fingerBow = pushDir * 30.0 * tbX;

    float ySeam = pc.y + (54.0 * sin(phase1) + 12.0 * cos(phase2)) * sw + fingerBow;
    float dyDx = ((54.0 * 2.55 * cos(phase1) - 12.0 * 4.20 * sin(phase2)) * sw) / max(ph.x, 1.0)
               - fingerBow * 2.0 * (q.x - tq.x) / sq(155.0);
    float ds = (q.y - ySeam) / sqrt(1.0 + sq(dyDx));

    // Deep luxury plum-wine / burgundy-amethyst & abyssal emerald-teal (not bright pink!)
    float3 wineDeep = float3(0.22, 0.06, 0.19);
    float3 wineGlow = float3(0.52, 0.15, 0.36);
    float3 tealDeep = float3(0.04, 0.17, 0.24);
    float3 tealGlow = float3(0.10, 0.44, 0.52);

    float rot = uP.z * 6.2831853;
    wineDeep = hueRound(wineDeep, rot);
    wineGlow = hueRound(wineGlow, rot);
    tealDeep = hueRound(tealDeep, rot);
    tealGlow = hueRound(tealGlow, rot);

    float useWall = clamp(uP.w, 0.0, 1.0);
    if (useWall > 0.001) {
        float3 wCol = tintAbove13(r);
        float3 wComp = hueRound(wCol, 2.45);
        wineDeep = mix(wineDeep, wCol * 0.26 + 0.03, useWall);
        wineGlow = mix(wineGlow, wCol * 0.58 + 0.06, useWall);
        tealDeep = mix(tealDeep, wComp * 0.24 + 0.03, useWall);
        tealGlow = mix(tealGlow, wComp * 0.54 + 0.06, useWall);
    }

    float nearSeam = exp(-abs(ds) / 36.0);
    float3 upperBody = mix(wineDeep, wineGlow, 0.22 + 0.62 * nearSeam * min(uS, 1.5));
    float3 lowerBody = mix(tealDeep, tealGlow, 0.22 + 0.62 * nearSeam * min(uS, 1.5));

    float side = smoothstep(-1.5 * fw, 1.5 * fw, ds);
    float3 enamel = mix(upperBody, lowerBody, side);

    float2 n = nPD13(q);
    float edgeT = clamp(-d / 40.0, 0.0, 1.0);
    float2 domeSlope = n * (1.0 - edgeT) * 1.15;
    float2 seamN = normalize(float2(-dyDx, 1.0));
    float2 meniscusSlope = seamN * (-ds / 7.5) * exp(-sq(ds / 9.0)) * 0.50;
    float3 n3 = normalize(float3(-(domeSlope + meniscusSlope), 1.0));

    float3 wSoft = seeD(q + n3.xy * 26.0, 0.88);
    float3 body = enamel * (0.80 + 0.20 * min(uS, 1.5)) + wSoft * 0.24;

    float iconCalm = 1.0;
    float R = max(uIconR / dpx(), 58.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        float ri = length(q - float2(cx, 2021.5));
        iconCalm *= 1.0 - 0.22 * exp(-sq(ri / (R * 0.90)));
    }

    // Soft floating subsurface sheen
    float2 sheenCenter = float2(pc.x + ph.x * 0.46 * sin(uTime * 0.18) * moving, pc.y - ph.y * 0.20);
    sheenCenter = mix(sheenCenter, tq, 0.55 * uTouch.z);
    float adular = exp(-sq((q.x - sheenCenter.x) / 210.0) - sq((q.y - sheenCenter.y) / 70.0));
    body += mix(float3(0.76, 0.84, 0.96), wineGlow + tealGlow, 0.45) * adular * 0.18 * uS * iconCalm;

    // Soft glowing opalescent light along the fused seam (clearly visible in the gaps between icons!)
    float opalPhase = nx * 1.7 + uTime * 0.14 * moving;
    float3 opalCol = 0.80 + 0.20 * cos(6.28318 * (opalPhase + float3(0.0, 0.33, 0.67)));
    float seamCore = exp(-sq(ds / 2.2)) * (0.44 + 0.34 * iconCalm);
    float seamHalo = exp(-abs(ds) / 16.0) * 0.24 * (0.65 + 0.35 * iconCalm);
    body = screenOn13(body, opalCol * (seamCore + seamHalo) * min(uS, 1.6));

    // Thin crisp glass rim highlight + subtle cabochon bevel
    float3 lamp = normalize(float3(-0.36 + 0.16 * sin(uTime * 0.20) * moving, -0.68, 0.84));
    float3 halfV = normalize(lamp + float3(0.0, 0.0, 1.0));
    float nh = max(dot(n3, halfV), 0.0);
    float cabSpec = pow(max(nh, 0.0001), 30.0) * 0.22 + exp(-sq((d + 10.0) / 3.8)) * clamp(-n.y, 0.0, 1.0) * 0.20;
    float topLit = clamp(-(n.x * 0.45 + n.y * 0.89), 0.0, 1.0);
    float lowLit = clamp(n.x * 0.35 + n.y * 0.93, 0.0, 1.0);
    float rim = exp(-sq((d + 1.3) / 1.35)) * (0.30 + 0.68 * topLit + 0.22 * lowLit);
    body = screenOn13(clamp(body, 0.0, 1.0), float3(0.95, 0.97, 1.0) * (cabSpec + rim) * uP.y);

    float inside = 1.0 - smoothstep(-fw, fw, d);
    return clamp(paneFinish(outside, base, body, inside, r), 0.0, 1.0);
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    return half4(half3(renderSilkDuo(r, base)), 1.0);
}
"""

private const val VESICA_DOCK = """
float3 renderVesica(float2 r, float3 base) {
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float dOuter = sdPD13(q);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float moving = smoothstep(0.0, 0.05, uMotion);

    float3 outside = shadedD13(base, q, dOuter, 0.62, fw);
    if (dOuter > fw + 1.0) return outside;

    // Full-coverage lens radius (>= 146 px, so even with sway adjacent circles cover +-100 px > ph.y = 95.25 px: zero dark notches!)
    float lensR = 154.0 * clamp(0.95 + 0.11 * uP.x, 0.95, 1.22);
    float extraY = max(ph.y - 96.0, 0.0);
    float rot = uP.z * 6.2831853;
    float useWall = clamp(uP.w, 0.0, 1.0);
    float3 wCol = tintAbove13(r);

    float3 weightedCol = float3(0.0);
    float weightSum = 0.0001;
    float overlapCount = 0.0;
    float outsideAO = 1.0;
    float3 rimGlow = float3(0.0);
    float2 bend = float2(0.0);
    float iconCalm = 1.0;
    float R = max(uIconR / dpx(), 58.0);

    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float fi = float(i);
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        // Clearly visible breathing sway & magnetic finger focus
        float sway = 13.5 * sin(uTime * 0.44 + fi * 1.18) * moving;
        float pull = clamp((tq.x - cx) / 210.0, -1.0, 1.0) * 26.0 * exp(-sq((cx - tq.x) / 220.0)) * uTouch.z;
        float2 ci = float2(cx + sway + pull, pc.y);

        float di = sdBox(q - ci, float2(lensR, lensR + extraY), lensR);
        float inLens = 1.0 - smoothstep(-fw * 1.3, fw * 1.3, di);
        float2 dq = q - ci;
        float2 ni = dq / max(length(dq), 0.001);

        // Rich sommerso jewel domes: sea-emerald -> lagoon-teal -> cobalt-sapphire -> royal-orchid -> plum-berry
        float u = fi / max(uIconN - 1.0, 1.0);
        float3 hc = u < 0.5
            ? mix(float3(0.06, 0.36, 0.39), float3(0.13, 0.25, 0.55), smoothstep(0.0, 0.5, u))
            : mix(float3(0.13, 0.25, 0.55), float3(0.42, 0.13, 0.36), smoothstep(0.5, 1.0, u));
        hc = hueRound(hc, rot);
        if (useWall > 0.001) {
            hc = mix(hc, hueRound(wCol, (u - 0.5) * 1.15) * 0.44 + 0.04, useWall);
        }

        // Raised 3D glass dome shading (brighter upper-left dome slope + soft top-edge crown so each circle reads rounder!)
        float domeZ = sqrt(clamp(-di / 58.0, 0.04, 1.0));
        float domeTilt = clamp(-(ni.x * 0.35 + ni.y * 0.72) + 0.38, 0.0, 1.0);
        float topDomeLift = exp(-sq((q.y - (pc.y - ph.y + 9.0)) / 9.5)) * clamp(1.0 - sq(dq.x / 105.0), 0.0, 1.0) * 0.22;
        weightedCol += hc * (0.60 + 0.36 * domeZ + 0.18 * domeTilt + topDomeLift) * inLens;
        weightSum += inLens;
        overlapCount += inLens;

        // Subtle glass thickness shadow immediately outside each lens edge so the 5 overlapping circles step in real 3D depth!
        outsideAO *= 1.0 - 0.24 * exp(-sq((di - 3.2) / 4.8)) * step(0.0, di);

        float edgeK = smoothstep(-34.0, 0.0, di) * inLens;
        bend += ni * edgeK * edgeK * 26.0;

        // Crisp pearlescent glass rim along each circular lens edge (like Silk duo's seam — makes all 5 circles read unmistakably as glass, without filling the petal in neon!)
        float litRim = clamp(-(ni.x * 0.35 + ni.y * 0.68) + 0.42, 0.0, 1.0);
        float crispArc = exp(-sq((di + 1.4) / 1.55)) * (0.30 + 0.52 * litRim);
        float softBevel = exp(-sq((di + 5.2) / 4.6)) * (0.10 + 0.16 * litRim);
        float3 rimTint = mix(hc * 1.65 + float3(0.10), float3(0.92, 0.95, 1.0), 0.52);
        rimGlow += rimTint * (crispArc + softBevel);

        float ri = length(q - float2(cx, 2021.5));
        iconCalm *= 1.0 - 0.28 * exp(-sq(ri / (R * 0.92)));
    }

    float3 avgGlass = weightedCol / weightSum;
    float3 refr = seeD(q + bend, 0.76);
    float vGrad = 1.0 - clamp((q.y - (pc.y - ph.y)) / max(2.0 * ph.y, 1.0), 0.0, 1.0);

    // Sommerso overlap in the 4 gaps: richer 3D jewel petal (calm mid-tone body, never flat neon cyan!)
    float petal = smoothstep(1.08, 1.92, overlapCount);
    float3 singleTone = (avgGlass * (0.60 + 0.22 * vGrad * min(uS, 1.5)) + float3(0.025, 0.035, 0.07)) * outsideAO;
    float3 petalTone = avgGlass * (0.88 + 0.28 * vGrad * min(uS, 1.5)) + mix(avgGlass, float3(0.72, 0.80, 0.96), 0.24) * 0.10 * uS;
    float3 body = mix(singleTone, petalTone, petal) + refr * 0.24;

    // Fade inner circular glass rims smoothly near the outer capsule rim so the stadium border stays clean
    float innerMask = smoothstep(2.5, 15.0, -dOuter);
    body = screenOn13(body, rimGlow * innerMask * (0.48 + 0.52 * iconCalm) * min(uS, 1.45) * uP.y);

    float tb = exp(-sq(length(q - tq) / 145.0)) * uTouch.z;
    body += mix(avgGlass * 1.6, float3(0.90, 0.94, 1.0), 0.48) * 0.28 * tb;

    float2 n0 = nPD13(q);
    float top0 = clamp(-(n0.x * 0.45 + n0.y * 0.89), 0.0, 1.0);
    float low0 = clamp(n0.x * 0.35 + n0.y * 0.93, 0.0, 1.0);
    float outerRim = exp(-sq((dOuter + 1.4) / 1.45)) * (0.28 + 0.66 * top0 + 0.18 * low0);
    body = screenOn13(clamp(body, 0.0, 1.0), mix(float3(0.94, 0.97, 1.0), avgGlass * 1.4, 0.25) * outerRim * uP.y);

    float inside = 1.0 - smoothstep(-fw, fw, dOuter);
    return clamp(paneFinish(outside, base, body, inside, r), 0.0, 1.0);
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    return half4(half3(renderVesica(r, base)), 1.0);
}
"""

private const val VELVET_BOLSTER_DOCK = """
float bolsterSd(float2 q, float2 pc, float2 ph, float rad, float tuft, float moving, float2 tq, float tz) {
    float pinch = 0.0;
    float prevCx = -10000.0;
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float fi = float(i);
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        if (i > 0) {
            float breathe = 7.5 * sin(uTime * 0.44 + fi * 1.35) * moving;
            float fingerPush = clamp((cx - tq.x) / 150.0, -1.0, 1.0) * 14.0 * exp(-sq((0.5 * (prevCx + cx) - tq.x) / 150.0)) * tz;
            float sx = 0.5 * (prevCx + cx) + breathe + fingerPush;
            pinch += exp(-sq((q.x - sx) / 22.0));
        }
        prevCx = cx;
    }
    // Finger also presses the bolster edge inward right where you touch
    float fingerDip = 9.5 * exp(-sq((q.x - tq.x) / 85.0)) * tz;
    float dip = 8.5 * clamp(tuft, 0.0, 1.7) * pinch + fingerDip;
    float hhLocal = max(28.0, ph.y - dip);
    return sdBox(q - pc, float2(ph.x, hhLocal), min(rad, hhLocal));
}

float3 renderVelvetBolster(float2 r, float3 base) {
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float2 pc = pcD();
    float2 ph = phD();
    float rad = min(uPanelR / dpx(), ph.y);
    float2 tq = toDraft(uTouch.xy);
    float moving = smoothstep(0.0, 0.05, uMotion);
    float tuft = clamp(uP.x, 0.2, 1.8);

    float dOuter = bolsterSd(q, pc, ph, rad, tuft, moving, tq, uTouch.z);
    float dSh = bolsterSd(q - float2(0.0, 13.0), pc, ph, rad, tuft, moving, tq, uTouch.z);
    float sh = (1.0 - smoothstep(-6.0, 28.0, dSh)) * 0.62;
    float3 outside = base * (1.0 - sh * smoothstep(-fw, fw, dOuter) * uAlpha);
    if (dOuter > fw + 1.0) return clamp(outside, 0.0, 1.0);

    float minSeam = 1e5;
    float signedSeam = 1e5;
    float prevCx = -10000.0;
    float bestDx = 1e5;
    float bayIdx = 0.0;
    float bayCx = 540.0;
    float iconCalm = 1.0;
    float R = max(uIconR / dpx(), 58.0);

    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float fi = float(i);
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        if (i > 0) {
            float breathe = 7.5 * sin(uTime * 0.44 + fi * 1.35) * moving;
            float fingerPush = clamp((cx - tq.x) / 150.0, -1.0, 1.0) * 14.0 * exp(-sq((0.5 * (prevCx + cx) - tq.x) / 150.0)) * uTouch.z;
            float sx = 0.5 * (prevCx + cx) + breathe + fingerPush;
            float sdx = q.x - sx;
            if (abs(sdx) < minSeam) {
                minSeam = abs(sdx);
                signedSeam = sdx;
            }
        }
        float adx = abs(q.x - cx);
        if (adx < bestDx) {
            bestDx = adx;
            bayIdx = fi;
            bayCx = cx;
        }
        float ri = length(q - float2(cx, 2021.5));
        iconCalm *= 1.0 - 0.26 * exp(-sq(ri / (R * 0.92)));
        prevCx = cx;
    }

    float dWall = max(0.0, -dOuter);
    float seamScale = 0.78 + 0.38 * clamp(tuft, 0.0, 1.6);
    float ix = max(0.0, smin13(dWall, minSeam * seamScale, 16.0));

    float thumbDist = length(q - tq);
    float press = exp(-sq(thumbDist / 115.0)) * uTouch.z;
    float tDome = clamp(ix / 34.0, 0.0, 1.0);
    float domeZ = sqrt(max(0.0, 1.0 - sq(1.0 - tDome))) * (1.0 - 0.42 * press);

    float uPillow = clamp((q.x - bayCx) / 102.0, -1.0, 1.0);
    float vPillow = clamp((q.y - pc.y) / max(ph.y, 1.0), -1.0, 1.0);

    // Cohesive, muted luxury two-tone weave: alternating deep plum-wine and muted slate-sapphire cushions (no candy pink!)
    float alt = 0.5 - 0.5 * cos(bayIdx * 3.14159265);
    float across = clamp((q.x - (pc.x - ph.x)) / max(2.0 * ph.x, 1.0), 0.0, 1.0);
    float rot = uP.z * 6.2831853;

    float3 plumBody = float3(0.23, 0.09, 0.21);
    float3 amethBody = float3(0.12, 0.17, 0.29);
    float3 plumSheen = float3(0.48, 0.23, 0.43);
    float3 amethSheen = float3(0.30, 0.46, 0.66);

    float3 bodyCol = mix(plumBody, amethBody, clamp(alt * 0.78 + across * 0.22, 0.0, 1.0));
    float3 sheenCol = mix(plumSheen, amethSheen, clamp(alt * 0.78 + across * 0.22, 0.0, 1.0));
    bodyCol = hueRound(bodyCol, rot);
    sheenCol = hueRound(sheenCol, rot);

    float useWall = clamp(uP.w, 0.0, 1.0);
    if (useWall > 0.001) {
        float3 wCol = tintAbove13(r);
        float3 wAlt = hueRound(wCol, 0.85);
        bodyCol = mix(bodyCol, mix(wCol, wAlt, alt) * 0.34 + float3(0.04, 0.03, 0.07), useWall);
        sheenCol = mix(sheenCol, mix(mix(wCol, wAlt, alt), float3(0.86, 0.88, 0.98), 0.35), useWall);
    }

    float shoulderSlope = (signedSeam > 0.0 ? -1.0 : 1.0) * exp(-minSeam / 22.0);
    float3 refr = seeD(q + float2(shoulderSlope * 20.0, -vPillow * 18.0), 0.86);

    // Deep velvet quilted tuck valley right down each gap, rising smoothly into broad plush satin domes (NO thin neon seam lines!)
    float valley = 1.0 - (0.54 * clamp(tuft, 0.3, 1.5)) * exp(-sq(minSeam / 5.5)) * smoothstep(0.0, 7.0, dWall);
    float tuckShade = (0.46 + 0.68 * domeZ) * valley;
    float3 body = bodyCol * tuckShade * (0.88 + 0.26 * min(uS, 1.5)) + refr * 0.22;

    // Broad gliding satin pillow sheen (travels visibly across the cushions when Motion plays or finger presses!)
    float sheenX = 0.68 * sin(uTime * 0.42 + bayIdx * 0.55) * moving;
    float lightCrown = clamp(-(uPillow - sheenX) * 0.55 - vPillow * 0.68 + 0.42, 0.0, 1.0);
    float softRoll = smoothstep(4.0, 26.0, minSeam) * smoothstep(3.0, 16.0, dWall);
    float pillowLustre = domeZ * lightCrown * (0.42 + 0.22 * softRoll);
    // Warm soft cushion-tone shoulder roll (broad 14 px satin curve in the cushion's own tone, zero sharp neon edge!)
    float broadShoulder = exp(-sq((signedSeam - 16.0) / 14.0)) * smoothstep(5.0, 20.0, dWall) * 0.24 * (0.7 + 0.3 * lightCrown);
    float thumbGlow = exp(-sq((thumbDist - 28.0) / 36.0)) * press * 0.42;

    float3 satinLight = mix(bodyCol * 2.1, sheenCol, 0.48) * (pillowLustre + broadShoulder + thumbGlow) * min(uS, 1.6) * (0.65 + 0.35 * iconCalm);
    body = screenOn13(body, satinLight);

    // Soft tailored outer satin-glass piping
    float2 e = float2(1.5, 0.0);
    float2 n = float2(
        bolsterSd(q + e.xy, pc, ph, rad, tuft, moving, tq, uTouch.z) - bolsterSd(q - e.xy, pc, ph, rad, tuft, moving, tq, uTouch.z),
        bolsterSd(q + e.yx, pc, ph, rad, tuft, moving, tq, uTouch.z) - bolsterSd(q - e.yx, pc, ph, rad, tuft, moving, tq, uTouch.z)
    );
    n /= max(length(n), 0.0001);
    float topLit = clamp(-(n.x * 0.38 + n.y * 0.92), 0.0, 1.0);
    float lowLit = clamp(n.x * 0.32 + n.y * 0.94, 0.0, 1.0);
    float outerRim = exp(-sq((dOuter + 1.5) / 1.55)) * (0.24 + 0.60 * topLit + 0.18 * lowLit);
    body = screenOn13(clamp(body, 0.0, 1.0), mix(float3(0.92, 0.93, 0.98), sheenCol, 0.38) * outerRim * uP.y);

    float inside = 1.0 - smoothstep(-fw, fw, dOuter);
    return clamp(paneFinish(outside, base, body, inside, r), 0.0, 1.0);
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    return half4(half3(renderVelvetBolster(r, base)), 1.0);
}
"""

private const val SOMMERSO_DOCK = """
float3 renderSommerso(float2 r, float3 base) {
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD13(q);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float moving = smoothstep(0.0, 0.05, uMotion);

    float3 outside = shadedD13(base, q, d, 0.62, fw);
    if (d > fw + 1.0) return outside;

    float ny = clamp((q.y - pc.y) / max(ph.y, 1.0), -1.0, 1.0);
    float slant = 0.82 * clamp(uP.x, 0.25, 1.85);
    float invNorm = 1.0 / sqrt(1.0 + sq(slant));

    // Finger push: bends the nearest slanted glass pour smoothly like heavy molten crystal
    float tb1 = exp(-sq(length(q - tq) / 185.0)) * uTouch.z;
    float fingerBow = clamp((tq.x - pc.x) / max(ph.x, 1.0), -1.0, 1.0) * 56.0 * tb1;

    // Two sweeping slanted S-curved Murano sommerso walls cutting diagonally across the icon gaps (x ~ 295 and x ~ 785):
    // Left pour (Phone + Gap 1 + left of Messages), Centre pour (Messages + Gap 2 + Chrome + Gap 3), Right pour (Gap 3/4 + Camera + Photos)
    float curve1 = 26.0 * sin(ny * 2.0 + 0.4 + uTime * 0.42 * moving);
    float curve2 = -26.0 * sin(ny * 2.0 - 0.5 - uTime * 0.38 * moving);
    float drift1 = 44.0 * sin(uTime * 0.34) * moving;
    float drift2 = -40.0 * cos(uTime * 0.30) * moving;

    float xWall1 = (pc.x - ph.x * 0.36) - (q.y - pc.y) * slant + curve1 + drift1 + fingerBow;
    float xWall2 = (pc.x + ph.x * 0.34) - (q.y - pc.y) * slant + curve2 + drift2 + fingerBow;

    float ds1 = (q.x - xWall1) * invNorm;
    float ds2 = (q.x - xWall2) * invNorm;

    // Three luxury Murano sommerso jewel pours (0% brown/amber: ruby-watermelon keeps blue > green!)
    float rot = uP.z * 6.2831853;
    float3 emDeep = hueRound(float3(0.04, 0.22, 0.25), rot);
    float3 emGlow = hueRound(float3(0.12, 0.56, 0.56), rot);
    float3 saDeep = hueRound(float3(0.08, 0.12, 0.34), rot);
    float3 saGlow = hueRound(float3(0.24, 0.34, 0.78), rot);
    float3 ruDeep = hueRound(float3(0.28, 0.07, 0.20), rot);
    float3 ruGlow = hueRound(float3(0.70, 0.20, 0.48), rot);

    float useWall = clamp(uP.w, 0.0, 1.0);
    if (useWall > 0.001) {
        float3 wCol = tintAbove13(r);
        float3 wL = hueRound(wCol, -1.65);
        float3 wR = hueRound(wCol, 1.55);
        emDeep = mix(emDeep, wL * 0.24 + 0.03, useWall);
        emGlow = mix(emGlow, wL * 0.58 + 0.06, useWall);
        saDeep = mix(saDeep, wCol * 0.24 + 0.03, useWall);
        saGlow = mix(saGlow, wCol * 0.58 + 0.06, useWall);
        ruDeep = mix(ruDeep, wR * 0.26 + 0.03, useWall);
        ruGlow = mix(ruGlow, wR * 0.60 + 0.06, useWall);
    }

    float iconCalm = 1.0;
    float R = max(uIconR / dpx(), 58.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        float ri = length(q - float2(cx, 2021.5));
        iconCalm *= 1.0 - 0.24 * exp(-sq(ri / (R * 0.92)));
    }

    // Internal thickness illumination: each glass block glows richer near its slanted sommerso wall & lower caustic belly
    float belly = 0.35 + 0.65 * smoothstep(-0.85, 0.95, ny);
    float near1 = exp(-abs(ds1) / 48.0);
    float near2 = exp(-abs(ds2) / 48.0);

    float3 blockL = mix(emDeep, emGlow, (0.24 + 0.58 * max(near1, belly * 0.55)) * min(uS, 1.5));
    float3 blockM = mix(saDeep, saGlow, (0.24 + 0.58 * max(max(near1, near2), belly * 0.50)) * min(uS, 1.5));
    float3 blockR = mix(ruDeep, ruGlow, (0.26 + 0.60 * max(near2, belly * 0.55)) * min(uS, 1.5));

    // Thick 24 px sommerso glass overlap (one block pours obliquely over the next, casting a soft under-shadow + 3D glass face)
    float mix1 = smoothstep(-14.0, 14.0, ds1);
    float shadow1 = 1.0 - 0.32 * exp(-sq((ds1 + 7.0) / 9.0));
    float3 body = mix(blockL * shadow1, blockM, mix1);

    float mix2 = smoothstep(-14.0, 14.0, ds2);
    float shadow2 = 1.0 - 0.32 * exp(-sq((ds2 + 7.0) / 9.0));
    body = mix(body * shadow2, blockR, mix2);

    // Optical refraction bending across the outer capsule rim AND both slanted internal glass faces
    float2 n = nPD13(q);
    float edgeK = smoothstep(-34.0, 0.0, d);
    float2 wallDir = normalize(float2(1.0, slant));
    float2 internalBend = wallDir * (exp(-sq(ds1 / 14.0)) - exp(-sq(ds2 / 14.0))) * 22.0;
    float3 refr = seeD(q + n * edgeK * edgeK * 36.0 + internalBend, 0.80);
    body += refr * 0.24;

    // Soft, wide 3D bevelled sheen along the two slanted internal glass walls (heft, never thin neon wires!)
    float innerFade = smoothstep(2.0, 14.0, -d);
    float face1 = (exp(-sq((ds1 - 2.5) / 5.5)) * 0.34 + exp(-abs(ds1) / 20.0) * 0.14) * innerFade;
    float face2 = (exp(-sq((ds2 - 2.5) / 5.5)) * 0.36 + exp(-abs(ds2) / 20.0) * 0.14) * innerFade;
    float3 sheen1 = mix(emGlow + saGlow, float3(0.88, 0.95, 1.0), 0.42) * face1;
    float3 sheen2 = mix(saGlow + ruGlow, float3(0.96, 0.90, 0.98), 0.40) * face2;
    body = screenOn13(body, (sheen1 + sheen2) * (0.58 + 0.42 * iconCalm) * min(uS, 1.5) * uP.y);

    // Wet upper-left cabochon crown + finger glow + crisp outer crystal rim
    float topCrown = exp(-sq((d + 8.0) / 4.2)) * clamp(-(n.x * 0.35 + n.y * 0.94), 0.0, 1.0) * 0.24;
    body += float3(0.90, 0.94, 1.0) * (topCrown + 0.22 * tb1);

    float topLit = clamp(-(n.x * 0.45 + n.y * 0.89), 0.0, 1.0);
    float lowLit = clamp(n.x * 0.35 + n.y * 0.93, 0.0, 1.0);
    float rim = exp(-sq((d + 1.4) / 1.45)) * (0.28 + 0.68 * topLit + 0.20 * lowLit);
    body = screenOn13(clamp(body, 0.0, 1.0), float3(0.95, 0.97, 1.0) * rim * uP.y);

    float inside = 1.0 - smoothstep(-fw, fw, d);
    return clamp(paneFinish(outside, base, body, inside, r), 0.0, 1.0);
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    return half4(half3(renderSommerso(r, base)), 1.0);
}
"""

private const val VELVET_STRATA_DOCK = """
float3 renderVelvetStrata(float2 r, float3 base) {
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD13(q);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float moving = smoothstep(0.0, 0.05, uMotion);
    float tb = exp(-sq(length(q - tq) / 160.0)) * uTouch.z;

    float3 outside = shadedD13(base, q, d, 0.62, fw);
    if (d > fw + 1.0) return outside;

    float ux = (q.x - pc.x) / max(ph.x, 1.0);
    float sw = clamp(uP.x, 0.3, 2.0);
    float R = max(uIconR / dpx(), 58.0);
    float iconCalm = 1.0;
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        float ri = length(q - float2(cx, 2021.5));
        iconCalm *= 1.0 - 0.30 * exp(-sq(ri / (R * 0.92)));
    }
    float3 it = iconTint(q.x, 150.0);

    // Base top layer: deep smoked plum-obsidian glass
    float3 body = hueRound(float3(0.11, 0.07, 0.19), uP.z * 6.2831853) + seeD(q, 0.88) * 0.30;

    // Three broad, weighty, non-crossing overlapping 3D glass wave-terraces stepping from top to bottom!
    for (int k = 0; k < 3; k++) {
        float fk = float(k);
        // Non-crossing harmonic horizons spaced cleanly across the capsule's height (-34, +4, +42)
        float yBase = pc.y + (-34.0 + fk * 38.0) * (ph.y / 98.0);
        float wave = (14.0 - 2.0 * fk) * sw * sin(ux * (2.2 + 0.4 * fk) + fk * 1.15 + uTime * (0.22 + 0.05 * fk) * moving);
        wave += 5.0 * sw * cos(ux * 3.8 - uTime * 0.16 * moving + fk * 2.0);
        float fingerLift = (tq.y - yBase) * 0.28 * exp(-sq((q.x - tq.x) / 160.0)) * uTouch.z;

        float yCrest = yBase + wave + fingerLift;
        float slope = ((14.0 - 2.0 * fk) * sw * (2.2 + 0.4 * fk) * cos(ux * (2.2 + 0.4 * fk) + fk * 1.15 + uTime * (0.22 + 0.05 * fk) * moving)) / max(ph.x, 1.0);
        float dy = (q.y - yCrest) / sqrt(1.0 + sq(slope));

        // Cast soft drop-shadow above/behind the overlapping glass wave lip
        float shadowAbove = exp(-sq((dy + 5.0) / 7.5)) * 0.38 * step(dy, 2.0);
        body *= 1.0 - shadowAbove;

        float3 layerDeep = k == 0 ? float3(0.32, 0.08, 0.22) : (k == 1 ? float3(0.20, 0.12, 0.42) : float3(0.07, 0.28, 0.44));
        float3 layerCrest = k == 0 ? float3(0.76, 0.22, 0.46) : (k == 1 ? float3(0.56, 0.34, 0.86) : float3(0.18, 0.66, 0.84));
        layerDeep = hueRound(layerDeep, uP.z * 6.2831853);
        layerCrest = hueRound(layerCrest, uP.z * 6.2831853);
        if (uP.w > 0.001) {
            layerCrest = mix(layerCrest, it * 0.85 + 0.10, clamp(uP.w, 0.0, 1.0) * 0.75);
        }

        // Thick shaded glass slab body below yCrest (broad volume & heft, never a thin wire!)
        float crestGlow = exp(-max(dy, 0.0) / 26.0);
        float3 slab = mix(layerDeep, layerCrest, (0.24 + 0.66 * crestGlow) * min(uS, 1.5));
        slab += seeD(q + float2(0.0, -8.0 * fk), 0.85) * 0.22;
        // Soft 4.5 px bevelled glass lip along the wave crest
        float softBevel = exp(-sq((dy - 1.8) / 3.6)) * (0.32 + 0.28 * iconCalm) * min(uS, 1.6);
        slab += mix(layerCrest, float3(0.96, 0.94, 1.0), 0.45) * softBevel;

        float overWave = smoothstep(-1.4 * fw, 1.4 * fw, dy);
        body = mix(body, slab, overWave);
    }

    body += float3(0.85, 0.90, 1.0) * 0.20 * tb;

    float2 n = nPD13(q);
    float topLit = clamp(-(n.x * 0.46 + n.y * 0.89), 0.0, 1.0);
    float rim = exp(-sq((d + 1.4) / 1.45)) * (0.28 + 0.68 * topLit);
    body = screenOn13(clamp(body, 0.0, 1.0), float3(0.95, 0.96, 1.0) * rim * uP.y);

    float inside = 1.0 - smoothstep(-fw, fw, d);
    return clamp(paneFinish(outside, base, body, inside, r), 0.0, 1.0);
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    return half4(half3(renderVelvetStrata(r, base)), 1.0);
}
"""

private const val STAR_CABOCHON_DOCK = """
float3 renderStarCabochon(float2 r, float3 base) {
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD13(q);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float moving = smoothstep(0.0, 0.05, uMotion);

    float3 outside = shadedD13(base, q, d, 0.64, fw);
    if (d > fw + 1.0) return outside;

    // 3D domed gemstone profile across the whole stadium pill
    float2 n = nPD13(q);
    float rimFrac = clamp(1.0 + d / max(ph.y * 0.92, 1.0), 0.0, 1.0);
    float domeZ = sqrt(max(1.0 - sq(rimFrac), 0.04));
    float2 slope = n * (rimFrac / max(domeZ, 0.22)) * 0.65;
    slope.y += ((q.y - pc.y) / max(ph.y, 1.0)) * 0.28;

    // Moving light source (rolls with idle drift and leans strongly toward finger!)
    float lightSpin = 0.52 * sin(uTime * 0.21) * moving;
    float fingerX = clamp((tq.x - pc.x) / max(ph.x, 1.0), -1.0, 1.0) * 0.72 * uTouch.z;
    float fingerY = clamp((tq.y - pc.y) / max(ph.y, 1.0), -1.0, 1.0) * 0.45 * uTouch.z;
    float rayCenter = pc.x + (lightSpin + fingerX) * (ph.x * 0.56);

    // Chatoyant silk band (cat's-eye sheen perpendicular to internal mineral silk fibres!)
    // Curves naturally with the cabochon's 3D dome curvature!
    float curveX = (q.x - rayCenter) + (q.y - pc.y) * (0.42 - 0.20 * lightSpin) + slope.x * 38.0;
    float catEye = exp(-sq(curveX / (64.0 * clamp(uP.x, 0.4, 2.0))));
    float catCore = exp(-sq(curveX / (16.0 * clamp(uP.x, 0.4, 2.0))));
    // Subtle secondary cross-silk ray (star-sapphire asterism!)
    float crossY = (q.y - (pc.y + fingerY * 32.0)) - (q.x - rayCenter) * 0.16 + slope.y * 22.0;
    float starCross = exp(-sq(crossY / 20.0)) * exp(-sq((q.x - rayCenter) / 170.0));

    float iconCalm = 1.0;
    float3 iconGems = float3(0.0);
    float R = max(uIconR / dpx(), 58.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        float ri = length(q - float2(cx, 2021.5));
        iconCalm *= 1.0 - 0.28 * exp(-sq(ri / (R * 0.92)));
        iconGems += uGlow[i] * exp(-sq(ri / 92.0)) * 0.15;
    }

    // Deep midnight-sapphire & velvet-indigo gemstone body
    float3 stoneDeep = hueRound(float3(0.08, 0.11, 0.26), uP.z * 6.2831853);
    float3 stoneMid  = hueRound(float3(0.16, 0.24, 0.52), uP.z * 6.2831853);
    float3 silkHue   = hueRound(float3(0.46, 0.80, 1.00), uP.z * 6.2831853);

    float useWall = clamp(uP.w, 0.0, 1.0);
    if (useWall > 0.001) {
        float3 wCol = tintAbove13(r);
        stoneDeep = mix(stoneDeep, wCol * 0.22 + 0.03, useWall);
        stoneMid  = mix(stoneMid, wCol * 0.48 + 0.06, useWall);
        silkHue   = mix(silkHue, mix(wCol, float3(0.88, 0.95, 1.0), 0.45), useWall);
    }

    float3 refr = seeD(q - slope * 32.0, 0.85);
    float3 body = mix(stoneDeep, stoneMid, domeZ * 0.85) + refr * 0.24 + iconGems;

    // Subsurface chatoyant silk sheen + star core
    float3 chatoyance = silkHue * (catEye * 0.42 + starCross * 0.28) * uS;
    chatoyance += mix(silkHue, float3(1.0), 0.55) * (catCore * 0.38 + catCore * starCross * 0.42) * min(uS, 1.6) * iconCalm;
    body = screenOn13(body, chatoyance * domeZ);

    // Lower internal cabochon caustic cushion (light focused at the bottom of a cabochon gem!)
    float botLit = clamp(n.x * 0.25 + n.y * 0.96, 0.0, 1.0);
    float causticLip = exp(-sq((d + 9.0) / 4.5)) * botLit * botLit * 0.36 * uS;
    body += silkHue * causticLip;

    // Crisp polished crystal bezel highlight
    float topLit = clamp(-(n.x * 0.44 + n.y * 0.90), 0.0, 1.0);
    float rim = exp(-sq((d + 1.4) / 1.45)) * (0.28 + 0.68 * topLit);
    body = screenOn13(clamp(body, 0.0, 1.0), mix(float3(0.95, 0.98, 1.0), silkHue, 0.25) * rim * uP.y);

    float inside = 1.0 - smoothstep(-fw, fw, d);
    return clamp(paneFinish(outside, base, body, inside, r), 0.0, 1.0);
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    return half4(half3(renderStarCabochon(r, base)), 1.0);
}
"""

private const val ORBITAL_DOCK = """
float3 renderOrbital(float2 r, float3 base) {
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD13(q);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float moving = smoothstep(0.0, 0.05, uMotion);

    float3 outside = shadedD13(base, q, d, 0.62, fw);
    if (d > fw + 1.0) return outside;

    float iconCalm = 1.0;
    float R = max(uIconR / dpx(), 58.0);
    float3 iconPools = float3(0.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        float ri = length(q - float2(cx, 2021.5));
        iconCalm *= 1.0 - 0.28 * exp(-sq(ri / (R * 0.92)));
        iconPools += uGlow[i] * exp(-sq(ri / 88.0)) * 0.14 * uP.w;
    }

    // Deep twilight-indigo & amethyst refractive crystal capsule (clean unbroken pill outline!)
    float2 n = nPD13(q);
    float edgeK = smoothstep(-32.0, 0.0, d);
    float3 refr = seeD(q + n * edgeK * edgeK * 38.0, 0.78);
    float3 crystalBase = hueRound(float3(0.11, 0.10, 0.25), uP.z * 6.2831853);
    float3 body = crystalBase + refr * 0.30 + iconPools;

    // Broad, weighty 3D tilted volumetric aurora torus suspended INSIDE the crystal pill!
    float tiltK = clamp(uP.x, 0.3, 2.0);
    float roll = 0.068 * tiltK + 0.022 * sin(uTime * 0.22) * moving
               + clamp((tq.x - pc.x) / max(ph.x, 1.0), -1.0, 1.0) * 0.055 * uTouch.z;
    float2 v = q - pc;
    float ca = cos(roll);
    float sa = sin(roll);
    float ur = v.x * ca + v.y * sa;
    float vr = -v.x * sa + v.y * ca;

    float Rx = max(ph.x - 24.0, 120.0);
    float Ry = max(ph.y * 0.68, 28.0);
    float2 ec = float2(ur / Rx, vr / Ry);
    float rLen = length(ec);
    float2 grad = float2(ur / (Rx * Rx), vr / (Ry * Ry));
    float dTorus = abs(rLen - 1.0) / max(length(grad), 0.0001);

    // zDepth: -1 on back upper half (deeply frosted), +1 on front lower half (sculpted glass tube)
    float zDepth = clamp(vr / Ry, -1.0, 1.0);
    float ang = atan(ec.y, ec.x);
    float travel = 0.65 + 0.45 * sin(ang - uTime * 0.36 * moving);

    float3 torusA = hueRound(float3(0.22, 0.80, 0.94), uP.z * 6.2831853);
    float3 torusB = hueRound(float3(0.84, 0.32, 0.76), uP.z * 6.2831853);
    float3 torusCol = mix(torusA, torusB, 0.5 + 0.5 * cos(ang + 0.7));

    // Broad 22 px volumetric tube body (heft, not a thin wire!)
    float tubeWidth = mix(26.0, 15.0, 0.5 + 0.5 * zDepth);
    float tubeVol = exp(-sq(dTorus / tubeWidth)) * (0.42 + 0.30 * (0.5 + 0.5 * zDepth));
    // Soft specular spine along the front half of the glass torus
    float frontSpine = exp(-sq(dTorus / 4.2)) * smoothstep(-0.2, 0.7, zDepth) * (0.34 + 0.28 * iconCalm);

    float3 ringLight = torusCol * tubeVol * travel * uS
                   + mix(torusCol, float3(0.96, 0.98, 1.0), 0.45) * frontSpine * travel * min(uS, 1.5);
    // Keep ring smoothly contained inside the pill's inner glass wall
    float innerFade = smoothstep(-2.0, -14.0, d);
    body = screenOn13(body, ringLight * innerFade);

    float tb = exp(-sq(length(q - tq) / 150.0)) * uTouch.z;
    body += mix(torusA, torusB, 0.5) * 0.24 * tb;

    float topLit = clamp(-(n.x * 0.45 + n.y * 0.89), 0.0, 1.0);
    float lowLit = clamp(n.x * 0.35 + n.y * 0.93, 0.0, 1.0);
    float rim = exp(-sq((d + 1.4) / 1.45)) * (0.28 + 0.68 * topLit + 0.20 * lowLit);
    body = screenOn13(clamp(body, 0.0, 1.0), mix(float3(0.95, 0.98, 1.0), torusA, 0.22) * rim * uP.y);

    float inside = 1.0 - smoothstep(-fw, fw, d);
    return clamp(paneFinish(outside, base, body, inside, r), 0.0, 1.0);
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    return half4(half3(renderOrbital(r, base)), 1.0);
}
"""
