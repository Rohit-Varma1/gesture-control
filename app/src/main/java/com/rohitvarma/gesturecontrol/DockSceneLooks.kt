package com.rohitvarma.gesturecontrol

/**
 * The dock looks of rounds six to eight (2026-10-13), where something happens to the wallpaper or
 * changes with the hour: Horizon, Still water, Sky glass, Lit glass, Glass rod, Sunlit, Earthrise,
 * Window light, Pool light and Ribbon. Each is the drafts' program in the drafts' Pixel pixels
 * (toDraft), so it follows any phone and any dock height; the panel ones read the panel in those
 * units too. Wallpaper and Settings previews use the same sources.
 */
internal fun sceneDockSource(look: DockLook): String = SCENE_DOCK_SHARED + when (look) {
    DockLook.SHOWROOM -> ICONS_DOCK + SHOWROOM_DOCK
    DockLook.GLASS_SHELF -> ICONS_DOCK + GLASS_SHELF_DOCK
    DockLook.STUDIO -> ICONS_DOCK + STUDIO_DOCK
    DockLook.LANTERN -> ROUND_ELEVEN_DOCK + LANTERN_DOCK
    DockLook.VITRINE -> ICONS_DOCK + ROUND_ELEVEN_DOCK + VITRINE_DOCK
    DockLook.LIQUID_COLOUR -> ROUND_ELEVEN_DOCK + LIQUID_COLOUR_DOCK
    DockLook.HOVER_DECK -> ICONS_DOCK + ROUND_ELEVEN_DOCK + HOVER_DECK_DOCK
    DockLook.MERCURY -> ROUND_ELEVEN_DOCK + MERCURY_DOCK
    DockLook.NIGHT_CLOUD -> ROUND_ELEVEN_DOCK + NIGHT_CLOUD_DOCK
    DockLook.CELESTA, DockLook.SILK_DUO, DockLook.VESICA, DockLook.VELVET_BOLSTER,
    DockLook.SOMMERSO, DockLook.VELVET_STRATA, DockLook.STAR_CABOCHON, DockLook.ORBITAL -> ROUND_ELEVEN_DOCK + roundThirteenDockSource(look)

    DockLook.HORIZON -> HORIZON_DOCK
    DockLook.STILL_WATER -> STILL_WATER_DOCK
    DockLook.SKY_GLASS -> SKY_GLASS_DOCK
    DockLook.LIT_GLASS -> LIT_GLASS_DOCK
    DockLook.GLASS_ROD -> GLASS_ROD_DOCK
    DockLook.SUNLIT -> SUNLIT_DOCK
    DockLook.EARTHRISE -> EARTHRISE_DOCK
    DockLook.WINDOW_LIGHT -> WINDOW_LIGHT_DOCK
    DockLook.POOL_LIGHT -> POOL_LIGHT_DOCK
    DockLook.RIBBON -> RIBBON_DOCK
    else -> error("Not a scene dock: $look")
}

private const val SCENE_DOCK_SHARED = """
// Where the day stands, 0 at midnight and 0.5 at noon: the real hour, or a quick day at Day speed.
uniform float uDay;
float2 fromDraft(float2 q) { return float2(uCenter.x + (q.x - 540.0) * dpx(), uIconY + (q.y - 2021.5) * dpx()); }
// The wallpaper at a draft point, from sharp (0) through softly blurred (0.5) to deeply blurred (1).
float3 seeD(float2 q, float frost) {
    float2 r = fromDraft(q);
    float3 a = wallA(r);
    return frost < 0.5 ? mix(wallS(r), a, clamp(frost * 2.0, 0.0, 1.0)) : mix(a, wallB(r), clamp(frost * 2.0 - 1.0, 0.0, 1.0));
}
float3 screenOn(float3 a, float3 b) { return 1.0 - (1.0 - a) * (1.0 - clamp(b, 0.0, 1.0)); }
float2 pcD() { return toDraft(uPanelC); }
float2 phD() { return uPanelH / dpx(); }
float sdPD(float2 q) { return sdBox(q - pcD(), phD(), uPanelR / dpx()); }
float2 nPD(float2 q) {
    float2 e = float2(1.5, 0.0);
    float2 g = float2(sdPD(q + e.xy) - sdPD(q - e.xy), sdPD(q + e.yx) - sdPD(q - e.yx));
    return g / max(length(g), 0.0001);
}
// The soft shadow a level slab drops on the wallpaper.
float3 shadedD(float3 base, float2 q, float d, float k, float fw) {
    float s = (1.0 - smoothstep(-6.0, 30.0, sdPD(q - float2(0.0, 12.0)))) * k;
    return base * (1.0 - min(s, 0.95) * smoothstep(-fw, fw, d) * uAlpha);
}
// Light caught on a glass rim: a fine bright line, strongest toward the lamp at the upper left.
float rimLightD(float d, float2 g, float k, float fw) {
    float ang = -2.05 + 0.2 * sin(uTime * 0.31);
    float2 lamp = float2(cos(ang), sin(ang));
    float bright = pow(max(dot(g, lamp), 0.0), 1.5);
    float back = pow(max(dot(g, -lamp), 0.0), 2.0);
    float rim = 1.0 - smoothstep(0.0, 2.2 * fw + 1.0, -d);
    float soft = 1.0 - smoothstep(0.0, 14.0, -d);
    return (rim * (0.14 + 0.7 * bright + 0.3 * back) + soft * (0.14 * bright + 0.06 * back)) * k;
}
"""

// uS Atmosphere, uP: Sunrise, Shadow, Rim light, Night.
private const val HORIZON_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD(q);
    float3 outside = shadedD(base, q, d, 0.5 * min(uP.y, 2.0), fw);
    if (d > fw) return half4(half3(outside), 1.0);
    float2 g = nPD(q);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float R = 1900.0;
    float h = R - length(q - float2(pc.x, pc.y - 8.0 + R));
    float3 ac = iconTint(q.x, 165.0);
    ac = mix(float3(luma(ac)), ac, 1.15);
    float sx = mix(pc.x + ph.x * 0.66 * sin(uTime * 0.13), tq.x, uTouch.z);
    float sun = exp(-sq((q.x - sx) / 190.0)) * uP.x;
    float3 space = seeD(q, 1.0) * max(0.20 + 0.45 * (1.0 - uP.w), 0.0) + float3(0.012, 0.016, 0.034);
    float up = max(h, 0.0);
    float3 sky = space + ac * (exp(-up / 22.0) * 0.80 + exp(-up / 85.0) * 0.36) * (0.50 + sun) * uS;
    sky += float3(1.0, 0.96, 0.9) * exp(-up / 6.0) * sun * 0.55;
    float dn = max(-h, 0.0);
    float cloud = fbmD(float2(q.x / 210.0 + uTime * 0.012, dn / 34.0 + 5.0));
    float3 world = float3(0.010, 0.013, 0.026) + ac * exp(-dn / 26.0) * (0.10 + 0.34 * sun) * uS;
    world += ac * smoothstep(0.42, 0.72, cloud) * 0.07 * (0.3 + sun) * exp(-dn / 90.0) * uS;
    float3 c = mix(world, sky, smoothstep(-1.5 * fw, 1.5 * fw, h));
    c += rimLightD(d, g, 0.55 * uP.z, fw) * 0.6;
    c += 0.03 * (1.0 - clamp((q.y - (pc.y - ph.y)) / 90.0, 0.0, 1.0));
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(clamp(paneFinish(outside, base, c, inside, r), 0.0, 1.0)), 1.0);
}
"""

// uS Icon light, uP: Reflection, Darkness, Waterline, Ripples.
private const val STILL_WATER_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float2 tq = toDraft(uTouch.xy);
    float y0 = 2088.0;
    float dy = q.y - y0;
    if (dy < -60.0) return half4(half3(base), 1.0);
    float hx = smoothstep(0.0, 0.35, 1.0 - abs(q.x - 540.0) / 545.0);
    float depth = max(dy, 0.0);
    float td = length(q - tq);
    float ring = sin(td * 0.085 - uTime * 5.0) * exp(-td / 240.0) * uTouch.z;
    float n = fbmD(float2(q.x / 190.0 + uTime * 0.03, depth / 34.0 - uTime * 0.08));
    float w = sin(depth * 0.095 - uTime * 0.7 + 5.0 * n) + 2.2 * ring;
    float amp = (2.0 + depth * 0.05) * uP.w;
    float2 m = float2(q.x + w * amp, y0 - depth * 1.2 - 4.0 + w * amp * 0.5);
    float3 refl = seeD(m, 0.4);
    float keep = mix(1.0, 0.55, smoothstep(0.3, 0.9, luma(refl)));
    float3 water = refl * float3(0.70, 0.78, 0.86) * keep * uP.x * max(1.45 - 0.45 * uP.y, 0.0);
    water += float3(0.016, 0.026, 0.040) * (0.4 + 0.6 * exp(-depth / 160.0));
    float glint = smoothstep(0.30, 0.75, vnoise(float2(q.x / 46.0 + w * 0.6, depth / 7.0 - uTime * 0.35)));
    float3 paths = float3(0.0);
    float3 it = float3(0.0);
    float wsum = 0.0001;
    for (int i = 0; i < 8; i++) {
        if (float(i) < uIconN) {
            float ix = (uIconX[i] - uCenter.x) / dpx() + 540.0;
            float sx = q.x - ix + w * amp * 1.3;
            float tb = exp(-sq((ix - tq.x) / 120.0)) * uTouch.z;
            float wide = 40.0 + depth * 0.09;
            paths += uGlow[i] * exp(-sq(sx / wide)) * exp(-depth / 250.0) * (0.42 + 0.75 * glint) * (1.0 + 0.5 * tb);
            float k = exp(-sq((q.x - ix) / 150.0));
            it += uGlow[i] * k;
            wsum += k;
        }
    }
    it = it / wsum;
    water = screenOn(water, paths * 0.95 * uS);
    float a = smoothstep(-fw, fw, dy) * mix(0.55, 1.0, smoothstep(0.0, 70.0, depth));
    float3 col = mix(base, water, a);
    col += it * exp(-sq(dy / 2.6)) * 0.34 * hx * uP.z;
    col += it * exp(-max(-dy, 0.0) / 22.0) * (1.0 - smoothstep(-fw, fw, dy)) * 0.10 * hx * uP.z;
    return half4(half3(clamp(mix(base, col, uAlpha), 0.0, 1.0)), 1.0);
}
"""

// uS Sky, uP: Sun and moon, Shadow, Rim light, Clouds; uDay.
private const val SKY_GLASS_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD(q);
    float3 outside = shadedD(base, q, d, 0.45 * min(uP.y, 2.0), fw);
    if (d > fw) return half4(half3(outside), 1.0);
    float2 g = nPD(q);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float alt = sin(6.2831853 * (uDay - 0.25));
    float day = smoothstep(-0.12, 0.40, alt);
    float twi = exp(-sq(alt / 0.26));
    float v = clamp((q.y - (pc.y - ph.y)) / (2.0 * ph.y), 0.0, 1.0);
    float3 night = mix(float3(0.022, 0.040, 0.130), float3(0.070, 0.130, 0.270), v);
    float3 noon = mix(float3(0.050, 0.180, 0.430), float3(0.240, 0.400, 0.580), v);
    float3 glowc = mix(float3(0.200, 0.160, 0.400), float3(0.960, 0.460, 0.260), v * v);
    float3 sky = mix(night, noon, day);
    sky = mix(sky, glowc, twi * 0.72);
    float df = fract(uDay * 2.0 - 0.5);
    float2 disc = float2(pc.x - ph.x * 0.88 * cos(3.14159265 * df), pc.y + ph.y * 0.65 - ph.y * 1.24 * sin(3.14159265 * df));
    disc.x += (tq.x - disc.x) * 0.25 * uTouch.z;
    float isSun = step(0.0, alt);
    float dd = length(q - disc);
    float3 dc = mix(float3(0.80, 0.86, 1.0), mix(float3(1.0, 0.62, 0.34), float3(1.0, 0.93, 0.78), smoothstep(0.0, 0.6, alt)), isSun);
    sky += dc * (exp(-sq(dd / mix(120.0, 140.0, isSun))) * mix(0.34, 0.42, isSun) + exp(-dd / 420.0) * 0.10 * isSun) * uP.x;
    float rad = mix(13.0, 19.0, isSun);
    sky += dc * (1.0 - smoothstep(rad - 2.0, rad + 2.0, dd)) * 0.75 * min(uP.x, 1.3);
    float cl = fbmD(float2(q.x / 300.0 + uTime * 0.02, q.y / 60.0 + 2.0));
    sky = mix(sky, mix(sky, dc, 0.35) * 1.15 + 0.03, smoothstep(0.50, 0.80, cl) * min(0.34 * uP.w, 0.9));
    float3 c = mix(seeD(q, 1.0) * 0.5, sky, clamp(0.86 * uS, 0.0, 1.0));
    c += rimLightD(d, g, 0.8 * uP.z, fw) * 0.8;
    c += 0.035 * (1.0 - clamp((q.y - (pc.y - ph.y)) / 100.0, 0.0, 1.0));
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(clamp(paneFinish(outside, base, c, inside, r), 0.0, 1.0)), 1.0);
}
"""

// uS Lamps, uP: Lens, Frost, Rim light, Lip light.
private const val LIT_GLASS_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD(q);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float3 it = iconTint(q.x, 115.0);
    float3 outside = shadedD(base, q, d, 0.42, fw);
    float low = smoothstep(-0.3, 1.0, (q.y - pc.y) / ph.y);
    outside += it * exp(-max(d, 0.0) / 34.0) * low * 0.20 * smoothstep(-fw, fw, d) * uP.w * uAlpha;
    if (d > fw) return half4(half3(clamp(outside, 0.0, 1.0)), 1.0);
    float2 g = nPD(q);
    float t = clamp(-d / 40.0, 0.0, 1.0);
    float2 disp = g * pow(1.0 - t, 1.8) * 80.0 * uP.x;
    float2 q0 = pc + (q - pc) * mix(1.0, 0.94, min(uP.x, 1.5));
    float3 refr = float3(seeD(q0 + disp, uP.y).r, seeD(q0 + disp * 1.08, uP.y).g, seeD(q0 + disp * 1.16, uP.y).b);
    float3 glass = refr * mix(0.74, 0.40, smoothstep(0.25, 0.85, luma(refr))) + 0.03;
    float3 lamp = float3(0.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) < uIconN) {
            float ix = (uIconX[i] - uCenter.x) / dpx() + 540.0;
            float2 v = q - float2(ix, 2031.5);
            float tb = exp(-sq((ix - tq.x) / 110.0)) * uTouch.z;
            float br = 0.86 + 0.14 * sin(uTime * 0.6 + float(i) * 1.7);
            lamp += uGlow[i] * exp(-dot(v, v) / sq(150.0)) * br * (1.0 + 0.7 * tb);
        }
    }
    float live = 0.78 + 0.9 * (fbmD(float2(q.x / 170.0 + uTime * 0.05, q.y / 90.0 - uTime * 0.035)) - 0.47);
    glass = screenOn(glass, lamp * 0.90 * live * uS);
    float lip = 1.0 - smoothstep(0.0, 17.0, -d);
    glass += it * lip * (0.16 + 0.62 * max(g.y, 0.0)) * uP.w;
    glass += rimLightD(d, g, uP.z, fw);
    glass += 0.05 * (1.0 - clamp((q.y - (pc.y - ph.y)) / 120.0, 0.0, 1.0));
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(clamp(paneFinish(outside, base, glass, inside, r), 0.0, 1.0)), 1.0);
}
"""

// uS Brightness, uP: Lens, Frost, Highlight, Shadow.
private const val GLASS_ROD_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD(q);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float3 outside = shadedD(base, q, d, 0.5 * min(uP.w, 2.0), fw);
    float below = q.y - (pc.y + ph.y);
    float hx = smoothstep(0.0, 0.25, 1.0 - abs(q.x - pc.x) / (ph.x + 8.0));
    outside += seeD(float2(q.x, pc.y), 1.0) * exp(-sq((below - 15.0) / 6.5)) * 1.5 * hx * smoothstep(-fw, fw, d) * uP.z * uAlpha;
    if (d > fw) return half4(half3(clamp(outside, 0.0, 1.0)), 1.0);
    float2 g = nPD(q);
    float H = ph.y;
    float rho = clamp((H + d) / H, 0.0, 1.0);
    float z = sqrt(max(1.0 - rho * rho, 0.0));
    float2 axis = q - g * (H + d);
    float bulge = exp(-sq((q.x - tq.x) / 150.0)) * uTouch.z;
    float turn = (3.4 * uP.x + 0.8 * bulge) * (2.0 * rho * z);
    float2 qa = axis - g * H * turn;
    float2 qb = axis - g * H * turn * 1.06;
    float3 c = float3(seeD(qa, uP.y).r, seeD(mix(qa, qb, 0.5), uP.y).g, seeD(qb, uP.y).b);
    c = (c * 1.5 * uS + seeD(q, 1.0) * 0.25) * mix(0.38, 1.0, smoothstep(0.0, 0.55, z)) + 0.012;
    float side = g.y * rho;
    float hl = 0.5 + 0.06 * sin(uTime * 0.25) + 0.1 * bulge;
    c += float3(1.0, 0.99, 0.96) * exp(-sq((side + hl) / 0.055)) * 0.62 * uP.z;
    c += float3(1.0) * exp(-sq((side + hl) / 0.20)) * 0.07 * uP.z;
    c += seeD(float2(q.x, pc.y - 240.0), 1.0) * exp(-sq((side - 0.74) / 0.07)) * 0.7 * uP.z;
    c += rimLightD(d, g, 0.5 * uP.z, fw) * 0.5;
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(clamp(paneFinish(outside, base, c, inside, r), 0.0, 1.0)), 1.0);
}
"""

// uS Sunlight, uP: Warmth, Shadow, Rim light, Window light.
private const val SUNLIT_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD(q);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float warmth = min(uP.x, 2.0);
    float3 outside = shadedD(base, q, d, 0.4 * min(uP.y, 2.0), fw);
    outside += mix(float3(1.0), float3(1.0, 0.74, 0.40), min(warmth, 1.0)) * exp(-max(d, 0.0) / 26.0) * 0.10 * smoothstep(-fw, fw, d) * min(uS, 1.5) * uAlpha;
    if (d > fw) return half4(half3(clamp(outside, 0.0, 1.0)), 1.0);
    float2 g = nPD(q);
    float t = clamp(-d / 30.0, 0.0, 1.0);
    float2 qq = pc + (q - pc) * 0.97 + g * pow(1.0 - t, 1.8) * 34.0;
    float3 w = mix(seeD(qq, 0.0), seeD(qq, 0.5), 0.25);
    float l = luma(w);
    float3 sun = pow(max(w, float3(0.0)), float3(0.50)) * mix(float3(1.0), float3(1.20, 1.02, 0.74), warmth);
    sun = mix(float3(luma(sun)), sun, 1.08);
    sun = mix(sun * 1.05, w * mix(float3(1.0), float3(1.08, 0.98, 0.84), warmth), smoothstep(0.35, 0.80, l));
    float tb = exp(-sq((q.x - tq.x) / 200.0)) * uTouch.z;
    float u = (q.x + (q.y - pc.y) * 1.1) / 210.0 - uTime * 0.045;
    float beam = smoothstep(0.15, 0.85, 0.5 + 0.5 * sin(u * 6.2831853 / 2.6));
    // On a dark picture the square of the lifted colour is the picture itself, so half of the lift is kept.
    float3 lit = mix(sun * sun * 1.35, sun * 1.05, 0.5) * (0.87 + (beam - 0.5) * 0.50 * uP.w + 0.3 * tb) + sun * 0.08;
    float3 c = mix(w, lit, clamp(uS, 0.0, 1.0)) * max(uS, 1.0);
    c += float3(1.0, 0.80, 0.50) * 0.05 * (1.0 - clamp((q.y - (pc.y - ph.y)) / 150.0, 0.0, 1.0));
    c += float3(1.0, 0.90, 0.72) * rimLightD(d, g, 0.9 * uP.z, fw);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(clamp(paneFinish(outside, base, c, inside, r), 0.0, 1.0)), 1.0);
}
"""

// uS Atmosphere, uP: Sunrise, Night, Height, Sun position (-1 left, 0 the dome's top, 1 right).
// The sunrise sways round its position; at Motion 0 its clock stops wherever it was, so it then
// stands exactly at the position instead.
private const val EARTHRISE_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float2 tq = toDraft(uTouch.xy);
    float R = 2700.0;
    float h = R - length(q - float2(540.0, 2021.5 - 63.5 * uP.z + R));
    if (h > 330.0) return half4(half3(base), 1.0);
    float3 ac = iconTint(q.x, 160.0);
    ac = mix(float3(luma(ac)), ac, 1.15);
    float sx = mix(540.0 + 460.0 * uP.w + 380.0 * smoothstep(0.0, 0.05, uMotion) * sin(uTime * 0.13), tq.x, uTouch.z);
    float sun = exp(-sq((q.x - sx) / 210.0)) * uP.x;
    float up = max(h, 0.0);
    float dn = max(-h, 0.0);
    float edge = 1.0 - smoothstep(250.0, 330.0, h);
    float3 col = base * (1.0 - min(0.80 * uP.y, 0.97) * smoothstep(-6.0, 150.0, dn)) * (1.0 - 0.22 * min(uP.y, 2.0) * exp(-up / 120.0) * edge);
    float3 air = ac * (exp(-up / 24.0) * 0.78 + exp(-up / 95.0) * 0.30 * edge) * (0.42 + sun) * uS;
    air += float3(1.0, 0.96, 0.9) * exp(-up / 6.5) * sun * 0.55;
    float cloud = fbmD(float2(q.x / 230.0 + uTime * 0.012, dn / 36.0 + 5.0));
    float3 night = ac * exp(-dn / 30.0) * (0.10 + 0.36 * sun) * uS + ac * smoothstep(0.44, 0.74, cloud) * 0.06 * (0.3 + sun) * exp(-dn / 110.0) * uS;
    col = screenOn(col, mix(night, air, smoothstep(-1.5 * fw, 1.5 * fw, h)));
    return half4(half3(clamp(mix(base, col, uAlpha), 0.0, 1.0)), 1.0);
}
"""

// uS Sunlight, uP: Warmth, Darken behind, Window bars.
private const val WINDOW_LIGHT_DOCK = """
float paneLight(float2 q, float drift) {
    float v = q.y - 2000.0;
    float u = q.x - 540.0 + v * 0.85 - drift;
    float per = 265.0;
    float bars = min(uP.z, 2.0);
    float k = abs(mod(u + per * 1.5, per) - per * 0.5);
    float across = 1.0 - smoothstep(per * 0.5 - 12.0 - 22.5 * bars, per * 0.5 + 12.0 - 22.5 * bars, k) * min(bars * 4.0, 1.0);
    across *= 1.0 - smoothstep(per * 1.5 - 24.0, per * 1.5, abs(u));
    float tall = smoothstep(-205.0, -175.0, v) * (1.0 - smoothstep(118.0, 150.0, v));
    tall *= 1.0 - (1.0 - smoothstep(10.0 * bars, 10.0 * bars + 14.0, abs(v + 28.0))) * 0.92 * min(bars * 4.0, 1.0);
    return across * tall;
}
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float2 tq = toDraft(uTouch.xy);
    float drift = 70.0 * sin(uTime * 0.09) + (tq.x - 540.0) * 0.35 * uTouch.z;
    float L = paneLight(q, drift);
    float zone = exp(-sq((q.y - 1990.0) / 260.0));
    float3 warm = mix(float3(1.0), float3(1.0, 0.84, 0.58), min(uP.x, 1.0)) * float3(1.0, 1.0 - 0.10 * max(uP.x - 1.0, 0.0), 1.0 - 0.25 * max(uP.x - 1.0, 0.0));
    float l = luma(base);
    float3 lifted = base / max(l, 0.02) * pow(max(l, 0.0001), 0.55);
    float3 col = base * (1.0 - min(0.40 * uP.y, 0.95) * zone);
    col += (lifted * warm * mix(1.9, 0.55, smoothstep(0.25, 0.8, l)) + warm * 0.035) * L * (0.92 + 0.08 * sin(uTime * 0.4)) * uS;
    col += warm * exp(-sq((q.y - 1990.0) / 300.0)) * 0.012 * uS;
    return half4(half3(clamp(mix(base, col, uAlpha), 0.0, 1.0)), 1.0);
}
"""

// uS Strength, uP: Net size, Darken behind, Height.
private const val POOL_LIGHT_DOCK = """
float poolNet(float2 pp, float t) {
    float2 i = pp;
    float c = 1.0;
    for (int n = 0; n < 4; n++) {
        float tt = t * (1.0 - 3.5 / float(n + 1));
        i = pp + float2(cos(tt - i.x) + sin(tt + i.y), sin(tt - i.y) + cos(tt + i.x));
        float sx = sin(i.x + tt);
        float cy = cos(i.y + tt);
        c += 1.0 / max(length(float2(pp.x * 0.005 / (abs(sx) + 0.00001), pp.y * 0.005 / (abs(cy) + 0.00001))), 0.00001);
    }
    c = 1.17 - pow(c / 4.0, 1.4);
    return pow(abs(c), 8.0);
}
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float2 tq = toDraft(uTouch.xy);
    float hx = smoothstep(0.0, 0.3, 1.0 - abs(q.x - 540.0) / 600.0);
    float tb = exp(-sq(length(q - tq) / 190.0)) * uTouch.z;
    float env = exp(-sq((q.y - 2015.0) / (150.0 * max(uP.z, 0.3) + 60.0 * tb))) * hx;
    if (env < 0.004) return half4(half3(base), 1.0);
    float2 v = q - tq;
    float2 pp = (q + v * 0.25 * tb) / (460.0 * max(uP.x, 0.3));
    pp = mod(pp * 6.2831853, 6.2831853) - 250.0;
    float n = min(poolNet(pp, uTime * 0.22) * 1.5, 1.0);
    float3 it = mix(iconTint(q.x, 135.0), float3(1.0), 0.22);
    float3 col = base * (1.0 - min(0.46 * uP.y, 0.95) * env);
    col = col * (1.0 + n * it * env * 6.0 * uS) + n * it * env * (0.80 + 0.3 * tb) * uS;
    col += it * env * env * 0.06 * uS;
    return half4(half3(clamp(mix(base, col, uAlpha), 0.0, 1.0)), 1.0);
}
"""

// uS Strength, uP: Width, Darken behind, Edge light, Swing.
private const val RIBBON_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float2 tq = toDraft(uTouch.xy);
    float x0 = 131.5;
    float gap = 204.0;
    for (int i = 0; i < 2; i++) {
        float ix = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        if (i == 0) { x0 = ix; } else if (uIconN > 1.5) { gap = max(ix - x0, 60.0); }
    }
    float hx = smoothstep(0.0, 0.16, 1.0 - abs(q.x - 540.0) / 560.0);
    float tb = exp(-sq((q.x - tq.x) / 190.0)) * uTouch.z;
    float yc = 2021.5 + 112.0 * uP.w * sin(3.14159265 * (q.x - x0) / gap + 1.5708 + 0.25 * sin(uTime * 0.21)) + 9.0 * sin(q.x / 83.0 - uTime * 0.3);
    yc = mix(yc, tq.y, 0.45 * tb);
    float th = q.x / 150.0 + uTime * 0.16 + 0.8 * sin(q.x / 310.0 + uTime * 0.07);
    float face = cos(th);
    float w = (58.0 * abs(face) + 7.0) * max(uP.x, 0.2);
    float dy = q.y - yc;
    float u = clamp(dy / w, -1.0, 1.0);
    float inside = (1.0 - smoothstep(w - fw, w + fw, abs(dy))) * hx;
    float3 it = iconTint(q.x, 140.0);
    it = mix(float3(luma(it)), it, 1.2);
    float front = step(0.0, face);
    float shade = 0.55 + 0.45 * (0.5 - 0.5 * u * sign(face));
    float3 rib = mix(it * 0.34 + tintAbove(r) * 0.10, it * 0.95 + 0.06, front) * shade * min(uS, 1.6);
    rib += float3(1.0) * pow(max(1.0 - abs(u + 0.35 * sign(face)), 0.0), 6.0) * 0.30 * front * uP.z;
    float3 col = base * (1.0 - min(0.48 * uP.y, 0.95) * exp(-sq((q.y - 2021.5) / 210.0)) * hx);
    col += it * exp(-max(abs(dy) - w, 0.0) / 42.0) * 0.34 * hx * (0.5 + 0.5 * abs(face)) * uS;
    col = mix(col, rib, min(inside * mix(0.80, 0.94, front) * uS, 1.0));
    col += (it * 0.6 + 0.4) * exp(-sq((abs(dy) - w) / 2.2)) * 0.38 * hx * uP.z;
    return half4(half3(clamp(mix(base, col, uAlpha), 0.0, 1.0)), 1.0);
}
"""

// The dock apps' icons, each in its own square of a strip, for the looks that mirror them.
private const val ICONS_DOCK = """
uniform shader uIcons;
uniform float uIconPx;
// Icon i's picture at a point of its square (0 to 1 each way), premultiplied; nothing outside it.
half4 iconAt(int i, float2 uv) {
    if (uIconPx < 1.0 || uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) return half4(0.0);
    return uIcons.eval(float2((float(i) + uv.x) * uIconPx, uv.y * uIconPx));
}
"""

// Showroom. uS Gloss, uP: Icon reflection, Floor darkness, Seam light. The floor is a dark polished
// plane whose far edge lies a third of an icon above the icons' middle; it mirrors the blurred
// picture about that edge, shortened as a floor seen at a slant, and the icons about their feet.
private const val SHOWROOM_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float2 tq = toDraft(uTouch.xy);
    float R = max(uIconR / dpx(), 20.0);
    float yh = 2021.5 - 0.30 * R;
    float yc = 2021.5 + R * 0.96;
    float dy = q.y - yh;
    if (dy < -44.0 * (uDp / dpx())) return half4(half3(base), 1.0);
    float depth = max(dy, 0.0);
    float3 it = iconTint(q.x, 220.0);
    // The floor: deep, in the picture's own colour, never black; the blurred picture mirrored
    // about the far edge and shortened, strongest near that edge as on a real gloss floor.
    float3 tone = wallB(fromDraft(float2(q.x, yh - 70.0)));
    float3 floorC = mix(tone * 0.42 + float3(0.02, 0.025, 0.04), float3(0.055, 0.06, 0.09), 0.5);
    float3 refl = seeD(float2(q.x, yh - depth / 0.72), 0.6);
    float fres = 0.9 - 0.55 * smoothstep(0.0, 320.0, depth);
    float3 floorLit = floorC + refl * fres * 0.5 * uS;
    float3 col = mix(base * 0.9 + refl * fres * 0.25 * uS, floorLit, clamp(uP.y, 0.0, 1.0));
    col = mix(col, floorLit * 0.75, clamp(uP.y - 1.0, 0.0, 1.0));
    // The icons mirrored in the floor at their feet, shortened and fading with depth, and the
    // contact shadow each one stands in.
    float shade = 0.0;
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        float u = (q.x - cx) / (2.0 * R) + 0.5;
        float ym = yc - (q.y - yc) / 0.88;
        float v = (ym - (2021.5 - R)) / (2.0 * R);
        half4 ic = iconAt(i, float2(u, v));
        float fade = exp(-max(q.y - yc, 0.0) / (1.25 * R)) * smoothstep(yc - 2.0, yc + 2.0, q.y) * uP.x * 0.7;
        col = col * (1.0 - float(ic.a) * fade) + float3(ic.rgb) * fade * 0.9;
        shade += exp(-sq((q.x - cx) / (0.95 * R)) - sq((q.y - yc + 2.0) / (0.30 * R)));
    }
    col *= 1.0 - 0.5 * min(shade, 1.0) * smoothstep(yc - 0.5 * R, yc, q.y);
    // A sheen crossing the floor slowly, and the pool of light the floor shows under a finger.
    float sx = 540.0 + 760.0 * sin(uTime * 0.07 * uMotion + 1.0);
    col += float3(0.9, 0.93, 1.0) * exp(-sq((q.x - sx) / 300.0)) * exp(-depth / 260.0) * 0.05 * smoothstep(0.0, 0.05, uMotion);
    float tb = exp(-sq(length(q - tq) / 150.0)) * uTouch.z;
    col += (float3(0.85, 0.9, 1.0) * 0.10 + refl * 0.3) * tb;
    // The seam: the floor's far edge catches the light in the icons' colours.
    float seam = exp(-sq(dy / 2.4));
    float glow = exp(-abs(dy) / 16.0) * 0.30 + exp(-max(-dy, 0.0) / 60.0) * (1.0 - step(0.0, dy)) * 0.07;
    float3 seamC = mix(float3(1.0), it, 0.6);
    float3 above = base + seamC * glow * 0.7 * uP.z;
    col += seamC * (seam * 0.38 + glow * 0.45) * uP.z;
    float inside = smoothstep(-fw, fw, dy);
    float3 outc = mix(above, col, inside);
    return half4(half3(clamp(mix(base, outc, uAlpha), 0.0, 1.0)), 1.0);
}
"""

// Glass shelf. uS Glass, uP: Icon reflection, Thickness, Edge light, Shadow. A slab of clear glass
// under the icons seen from a little above: its top face from a third of an icon below their
// middle to 16 dp below their feet (the picture through it, their reflections on it, a sheen),
// its lit front face below that, and its shadow on the picture under it.
private const val GLASS_SHELF_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float2 tq = toDraft(uTouch.xy);
    float dpu = uDp / dpx();
    float R = max(uIconR / dpx(), 20.0);
    float minX = 1e5;
    float maxX = -1e5;
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        minX = min(minX, cx);
        maxX = max(maxX, cx);
    }
    float yc = 2021.5 + R * 0.96;
    float yBack = 2021.5 + 0.35 * R;
    float yFront = yc + 16.0 * dpu;
    float th = 10.0 * dpu * uP.y;
    float yBottom = yFront + th;
    float2 fc = float2((minX + maxX) * 0.5, (yBack + yFront) * 0.5);
    float2 fh = float2((maxX - minX) * 0.5 + 1.55 * R, (yFront - yBack) * 0.5);
    float dTop = sdBox(q - fc, fh, fh.y);
    float dFront = sdBox(q - float2(fc.x, (yFront + yBottom) * 0.5), float2(fh.x - fh.y * 0.35, th * 0.5), 3.0 * dpu);
    float3 col = base;
    // The slab's shadow on the picture below it.
    float dsh = sdBox(q - float2(fc.x, yBottom + 8.0 * dpu), float2(fh.x - 6.0 * dpu, 4.0 * dpu), 4.0 * dpu);
    col *= 1.0 - (1.0 - smoothstep(0.0, 40.0 * dpu, max(dsh, 0.0))) * 0.45 * min(uP.w, 1.5) * smoothstep(yFront - 2.0, yFront + 2.0, q.y);
    // The top face.
    if (dTop < fw) {
        float3 g = seeD(q - float2(0.0, 3.0 * dpu), 0.25);
        g = g * (1.0 + 0.08 * uS) + float3(0.035, 0.04, 0.05) * uS;
        for (int i = 0; i < 8; i++) {
            if (float(i) >= uIconN) break;
            float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
            float u = (q.x - cx) / (2.0 * R) + 0.5;
            float ym = yc - (q.y - yc) / 0.6;
            float v = (ym - (2021.5 - R)) / (2.0 * R);
            half4 ic = iconAt(i, float2(u, v));
            float fade = exp(-max(q.y - yc, 0.0) / (0.55 * R)) * smoothstep(yc - 2.0, yc + 2.0, q.y) * uP.x * 0.6;
            g = g * (1.0 - float(ic.a) * fade) + float3(ic.rgb) * fade * 0.9;
            g *= 1.0 - 0.35 * exp(-sq((q.x - cx) / (0.9 * R)) - sq((q.y - yc + 1.0) / (0.22 * R))) * smoothstep(yc - 0.3 * R, yc, q.y);
        }
        // A sheen along the back of the face, a slow one crossing it, light under a finger.
        g += float3(0.9, 0.94, 1.0) * exp(-sq((q.y - yBack - 7.0 * dpu) / (9.0 * dpu))) * 0.16 * uS;
        float sx = 540.0 + 700.0 * sin(uTime * 0.08 * uMotion + 0.6);
        g += float3(1.0) * exp(-sq((q.x - sx) / 240.0)) * 0.06 * uS * smoothstep(0.0, 0.05, uMotion);
        g += float3(0.9, 0.94, 1.0) * exp(-sq(length(q - tq) / 120.0)) * uTouch.z * 0.16;
        col = mix(col, g, smoothstep(fw, -fw, dTop));
        // The back edge, a fine line of light.
        col += float3(0.9, 0.95, 1.0) * exp(-sq((dTop + 1.0) / 1.5)) * (1.0 - smoothstep(yBack + 6.0, yBack + 14.0, q.y)) * 0.4 * uP.z;
    }
    // The front face: the slab's thickness, lit along its top edge, the picture compressed inside it.
    if (dFront < fw) {
        float t = clamp((q.y - yFront) / max(th, 1.0), 0.0, 1.0);
        float3 f = seeD(float2(q.x, yFront + t * 50.0 * dpu), 0.5) * 0.85 + float3(0.07, 0.08, 0.11);
        f += float3(0.95, 0.97, 1.0) * (1.0 - smoothstep(0.0, 0.4, t)) * 0.4 * uP.z;
        f += float3(0.9, 0.93, 1.0) * smoothstep(0.7, 1.0, t) * 0.14 * uP.z;
        f += float3(0.9, 0.94, 1.0) * exp(-sq((q.x - tq.x) / 120.0)) * uTouch.z * 0.12;
        col = mix(col, f, smoothstep(fw, -fw, dFront));
    }
    return half4(half3(clamp(mix(base, col, uAlpha), 0.0, 1.0)), 1.0);
}
"""

// Studio. uS Light, uP: Icon shadows, Icon reflection, Floor darkness, Warmth. A photographer's
// cove: the picture sweeps down over a soft fold behind the icons into a matte floor in its own
// colours, lit from above so it is brightest just past the fold; the icons throw soft shadows to
// the lower right and the faintest reflections.
private const val STUDIO_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float2 tq = toDraft(uTouch.xy);
    float dpu = uDp / dpx();
    float R = max(uIconR / dpx(), 20.0);
    float yf = 2021.5 - 0.15 * R;
    float yc = 2021.5 + R * 0.96;
    float dy = q.y - yf;
    if (dy < -72.0 * dpu) return half4(half3(base), 1.0);
    float depth = max(dy, 0.0);
    float breathe = 1.0 + 0.04 * sin(uTime * 0.5) * smoothstep(0.0, 0.05, uMotion);
    // The floor: the backdrop's colour swept down, matte, under a softbox that falls off with depth.
    float3 refl = seeD(float2(q.x, yf - depth * 0.45), 1.0);
    float3 tone = mix(refl, float3(luma(refl)), 0.2);
    float3 warm = mix(float3(1.0), float3(1.0, 0.9, 0.78), 0.5 * min(uP.w, 2.0));
    float light = (0.62 + 0.9 * exp(-depth / (170.0 * dpu))) * uS * breathe;
    float3 floorC = (tone * 1.1 + float3(0.07, 0.075, 0.095)) * light * warm;
    float dark = clamp(uP.z, 0.0, 2.0);
    floorC *= mix(1.5, 0.55, dark * 0.5);
    // The backdrop shades softly into the fold; no seam.
    float3 above = base * (1.0 - 0.22 * exp(-max(-dy, 0.0) / (34.0 * dpu)) * dark);
    float3 col = mix(above, floorC, smoothstep(-8.0 * dpu, 12.0 * dpu, dy));
    // Each icon's soft shadow (light from the upper left) and its faint matte reflection.
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        float sh = exp(-sq((q.x - cx - 9.0 * dpu) / (1.15 * R)) - sq((q.y - yc - 5.0 * dpu) / (0.45 * R)));
        col *= 1.0 - 0.5 * sh * min(uP.x, 1.5) * smoothstep(yc - 0.6 * R, yc, q.y);
        float u = (q.x - cx) / (2.0 * R) + 0.5;
        float v = ((yc - (q.y - yc) / 0.7) - (2021.5 - R)) / (2.0 * R);
        half4 ic = iconAt(i, float2(u, v));
        float fade = exp(-max(q.y - yc, 0.0) / (0.7 * R)) * smoothstep(yc - 2.0, yc + 2.0, q.y) * uP.y * 0.22;
        col = col * (1.0 - float(ic.a) * fade) + float3(ic.rgb) * fade;
    }
    // A spot of the softbox's light under a finger.
    col += warm * exp(-sq(length(q - tq) / 170.0)) * uTouch.z * 0.12 * step(0.0, dy);
    return half4(half3(clamp(mix(base, col, uAlpha), 0.0, 1.0)), 1.0);
}
"""

// Round eleven (2026-11-12), from six stills on Rohit's Home (work/dock-round11): Lantern, Vitrine,
// Liquid colour and Hover deck. Written in the stills' Pixel pixels, as the looks above.
private const val ROUND_ELEVEN_DOCK = """
// A colour turned round the colour wheel by an angle, its brightness kept.
float3 hueRound(float3 c, float a) {
    float3 k = float3(0.57735);
    float ca = cos(a);
    return c * ca + cross(k, c) * sin(a) + k * dot(k, c) * (1.0 - ca);
}
// Rose, magenta, violet, blue: the run of light Lantern and Hover deck carry from left to right.
float3 duskRun(float t) {
    t = clamp(t, 0.0, 1.0) * 3.0;
    float3 a = float3(1.0, 0.36, 0.62);
    float3 b = float3(0.93, 0.30, 0.86);
    float3 c = float3(0.62, 0.36, 1.0);
    float3 e = float3(0.36, 0.46, 1.0);
    return t < 1.0 ? mix(a, b, t) : (t < 2.0 ? mix(b, c, t - 1.0) : mix(c, e, t - 2.0));
}
float2 boxNormal(float2 v, float2 b, float rr) {
    float2 e = float2(1.5, 0.0);
    float2 g = float2(sdBox(v + e.xy, b, rr) - sdBox(v - e.xy, b, rr), sdBox(v + e.yx, b, rr) - sdBox(v - e.yx, b, rr));
    return g / max(length(g), 0.0001);
}
"""

// Lantern. uS Glow, uP: Spill, Rim light, Colour shift, Icon colours. A frosted body lit from inside:
// brightest in its walls and low down, calm behind each icon, its light falling on the wallpaper
// round it and fading out by 330 px.
private const val LANTERN_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD(q);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float moving = smoothstep(0.0, 0.05, uMotion);
    float t = (q.x - (pc.x - ph.x)) / (2.0 * ph.x) + 0.05 * sin(uTime * 0.11) * moving;
    float3 g = hueRound(duskRun(t), uP.z * 6.2831853);
    float3 it = iconTint(q.x, 150.0);
    g = clamp(mix(g, mix(float3(luma(it)), it, 1.15), clamp(uP.w, 0.0, 1.0)), 0.0, 1.0);
    float breathe = 1.0 + 0.06 * sin(uTime * 0.45 + q.x / 260.0) * moving;
    float tb = exp(-sq(length(q - tq) / 150.0)) * uTouch.z;
    float dd = max(d, 0.0);
    float low = 0.42 + 0.30 * smoothstep(-40.0, 80.0, q.y - pc.y);
    float spill = (exp(-dd / 46.0) * low + exp(-dd / 150.0) * 0.10) * (1.0 - smoothstep(200.0, 330.0, dd));
    float3 outside = screenOn(base, g * spill * uP.x * min(uS, 1.6) * breathe * (1.0 + 0.5 * tb) * smoothstep(-fw, fw, d));
    outside = mix(base, outside, uAlpha);
    if (d > fw) return half4(half3(clamp(outside, 0.0, 1.0)), 1.0);
    float L = 0.20 + 0.62 * exp(d / 24.0) + 0.16 * smoothstep(-0.2, 1.0, (q.y - pc.y) / ph.y);
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        L *= 1.0 - 0.30 * exp(-sq((q.x - cx) / 92.0) - sq((q.y - 2021.5) / 86.0));
    }
    L = L * breathe + 0.35 * tb;
    float grain = (vnoise(q / 2.2) - 0.5) * 0.035;
    float3 body = g * (L * uS + grain) * 0.86 + seeD(q, 1.0) * 0.35 + float3(0.05, 0.04, 0.10);
    float2 n = nPD(q);
    float lit = clamp(-(n.x * 0.45 + n.y * 0.9), 0.0, 1.0);
    float rim = exp(-sq((d + 1.5) / 1.6));
    body += (g * 0.5 + 0.35) * rim * (0.35 + 0.6 * lit) * uP.y;
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(clamp(paneFinish(outside, base, clamp(body, 0.0, 1.0), inside, r), 0.0, 1.0)), 1.0);
}
"""

// Vitrine. uS Light, uP: Icon reflection, Icon glow, Frame light, Wallpaper colour. A glass case
// set into the screen, 8 px taller than the panel at the bottom so the floor has room: a slim
// frame, a back wall washed by a light hidden under the top lip, a polished floor that starts
// behind the icons' feet and mirrors them, and a glass front with a slow sheen.
private const val VITRINE_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float2 tq = toDraft(uTouch.xy);
    float R = max(uIconR / dpx(), 20.0);
    float2 pc = pcD() + float2(0.0, 4.0);
    float2 ph = phD() + float2(0.0, 4.0);
    float rad = min(uPanelR / dpx(), ph.y);
    float d = sdBox(q - pc, ph, rad);
    float sh = exp(-max(sdBox(q - pc - float2(0.0, 14.0), ph, rad), 0.0) / 26.0) * 0.6;
    float3 outside = base * (1.0 - sh * smoothstep(-fw, fw, d) * uAlpha);
    if (d > fw) return half4(half3(outside), 1.0);
    float inner = sdBox(q - pc, ph - 9.0, max(rad - 8.0, 4.0));
    float top = pc.y - ph.y + 9.0;
    float yc = 2021.5 + R * 0.96;
    float floorY = yc - 14.0;
    float own = clamp(uP.w, 0.0, 1.0);
    float3 tint = tintAbove(r);
    float3 W0 = mix(float3(0.20, 0.17, 0.42), tint * 0.36 + 0.03, own);
    float3 coveC = mix(float3(0.62, 0.52, 1.0), mix(float3(1.0), tint, 0.55), own);
    float moving = smoothstep(0.0, 0.05, uMotion);
    float t = (q.y - top) / max(floorY - top, 1.0);
    float3 wallc = W0 * (0.55 + 0.25 * (1.0 - t));
    float cove = exp(-max(q.y - top - 7.0, 0.0) / 46.0) * smoothstep(0.0, 9.0, q.y - top);
    wallc += coveC * 0.55 * cove * uS * (1.0 + 0.03 * sin(uTime * 0.5) * moving);
    float ends = smoothstep(ph.x - 150.0, ph.x - 10.0, abs(q.x - pc.x));
    float ft = clamp((q.y - floorY) / 34.0, 0.0, 1.0);
    float mirT = clamp((floorY - (q.y - floorY) * 2.2 - top) / max(floorY - top, 1.0), 0.0, 1.0);
    float3 floorc = W0 * 0.5 + W0 * 1.75 * 0.30 * (1.0 - mirT) * (1.0 - 0.5 * ft) * min(uS, 1.6);
    float shade = 0.0;
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        wallc += uGlow[i] * 0.20 * exp(-sq((q.x - cx) / 105.0) - sq((q.y - 2021.5) / 80.0)) * uP.y;
        float u = (q.x - cx) / (2.0 * R) + 0.5;
        float v = ((yc - (q.y - yc) / 0.55) - (2021.5 - R)) / (2.0 * R);
        half4 ic = iconAt(i, float2(u, v));
        float fade = clamp(1.0 - (q.y - yc) / 30.0, 0.0, 1.0) * smoothstep(yc - 1.5, yc + 1.5, q.y) * 0.42 * min(uP.x, 2.0);
        floorc = floorc * (1.0 - float(ic.a) * fade) + float3(ic.rgb) * fade * 0.8;
        shade += exp(-sq((q.x - cx) / 58.0) - sq((q.y - yc) / 7.0));
    }
    floorc *= 1.0 - 0.55 * min(shade, 1.0);
    wallc *= 1.0 - 0.45 * ends;
    floorc *= 1.0 - 0.4 * ends;
    float3 body = mix(wallc, floorc, smoothstep(floorY - 0.7, floorY + 0.7, q.y));
    body += float3(0.55, 0.5, 0.95) * 0.10 * exp(-sq((q.y - floorY) / 1.6));
    body += coveC * 0.25 * exp(-sq(length(q - tq) / 120.0)) * uTouch.z;
    // The lip's shadow inside, and the glass front: two slanted sheens that cross slowly.
    body *= 1.0 - 0.45 * exp(inner / 16.0);
    float u2 = (q.x - pc.x) + (q.y - pc.y) * 1.6 - 420.0 * sin(uTime * 0.06) * moving;
    body += (exp(-sq((u2 + 250.0) / 60.0)) * 0.055 + exp(-sq((u2 + 120.0) / 22.0)) * 0.035) * (1.0 - 0.5 * ft);
    // The frame: slim, dark, its upper edge lit.
    float2 n = boxNormal(q - pc, ph, rad);
    float lit = clamp(-(n.x * 0.5 + n.y * 0.86), 0.0, 1.0);
    float lowL = clamp(n.x * 0.4 + n.y * 0.9, 0.0, 1.0);
    float3 framec = float3(0.11, 0.10, 0.20) + float3(0.75, 0.70, 1.0) * 0.55 * lit * lit * uP.z + float3(0.45, 0.25, 0.75) * 0.22 * lowL * lowL * uP.z;
    float3 c = mix(framec, body, 1.0 - smoothstep(-fw, fw, inner));
    c = screenOn(c, float3(0.9, 0.88, 1.0) * exp(-sq((d + 0.8) / 0.9)) * (0.25 + 0.6 * lit) * 0.6 * uP.z);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(clamp(paneFinish(outside, base, clamp(c, 0.0, 1.0), inside, r), 0.0, 1.0)), 1.0);
}
"""

// Liquid colour. uS Colour, uP: Lens, Rim light, Colour shift, Shadow. Thick clear glass holding
// colour: each icon's own (warm and green ones, which go muddy in glass, take rose instead) and
// four of the look's between and beyond them, carried about by a slow warp so they mix in soft
// shapes; a streak of rose through the middle; the rim bends the wallpaper outward, colours parted.
private const val LIQUID_COLOUR_DOCK = """
float3 lqField(float2 q) {
    float tm = uTime * 0.02;
    float wx = (fbmD(float2(q.x / 420.0 + tm, q.y / 420.0 + 3.1)) - 0.47) * 300.0;
    float minX = 1e5;
    float maxX = -1e5;
    float3 c = float3(0.0);
    float w = 0.0001;
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        minX = min(minX, cx);
        maxX = max(maxX, cx);
        float3 ic = uGlow[i];
        ic = mix(float3(luma(ic)), ic, 1.3) * 0.78;
        if (ic.b <= min(ic.r, ic.g) + 0.02) ic = float3(0.78, 0.17, 0.60);
        float k = exp(-sq((q.x + wx - cx) / 84.0)) * (0.5 + vnoise(q / 130.0 + float(i) * 7.3 + tm));
        c += clamp(ic, 0.0, 1.0) * k;
        w += k;
    }
    float gap = (maxX - minX) / max(uIconN - 1.0, 1.0);
    for (int j = 0; j < 4; j++) {
        float fx = j == 0 ? minX - 0.94 * gap : (j == 1 ? maxX + 0.94 * gap : (j == 2 ? minX + 1.5 * gap : minX + 3.5 * gap));
        float3 ec = j == 0 ? float3(0.80, 0.16, 0.62) : (j == 1 ? float3(0.42, 0.20, 0.86) : (j == 2 ? float3(0.70, 0.18, 0.70) : float3(0.10, 0.52, 0.74)));
        float k = exp(-sq((q.x + wx - fx) / 84.0)) * (0.5 + vnoise(q / 130.0 + 40.0 + float(j) * 5.1 - tm));
        c += ec * k;
        w += k;
    }
    c /= w;
    float wy = (fbmD(float2(q.x / 240.0 - tm, q.y / 240.0 + 9.7)) - 0.47) * 150.0;
    float st = exp(-sq((q.y + wy - 2033.5) / 30.0)) * smoothstep(0.42, 0.75, fbmD(float2(q.x / 420.0 + 17.0 + tm, q.y / 420.0)));
    c = mix(c, float3(0.86, 0.22, 0.56), 0.55 * st);
    return hueRound(c, uP.z * 6.2831853);
}
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD(q);
    float3 outside = shadedD(base, q, d, 0.5 * min(uP.w, 2.0), fw);
    if (d > 90.0) return half4(half3(outside), 1.0);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float tb = exp(-sq(length(q - tq) / 160.0)) * uTouch.z;
    float3 field = clamp(lqField(q + (q - tq) * 0.3 * tb), 0.0, 1.0);
    float under = exp(-max(d, 0.0) / 26.0) * 0.20 * smoothstep(0.0, 70.0, q.y - pc.y) * smoothstep(-fw, fw, d);
    outside = mix(outside, screenOn(outside, field * under * min(uP.w, 2.0) * min(uS, 1.5)), uAlpha);
    if (d > fw) return half4(half3(clamp(outside, 0.0, 1.0)), 1.0);
    float top = pc.y - ph.y;
    float depth = 0.50 + 0.38 * exp(d / 40.0) + 0.10 * (1.0 - (q.y - top) / (2.0 * ph.y));
    float3 body = field * depth * 0.74 * uS + seeD(q, 1.0) * 0.5;
    body += 0.07 * exp(-sq((q.y - top - 30.0) / 22.0)) * (1.0 - smoothstep(-60.0, -24.0, d));
    float2 n = nPD(q);
    float k = smoothstep(-26.0, 0.0, d);
    float2 bend = n * k * uP.x;
    float3 rimc = float3(seeD(q + bend * 46.0, 0.12).r, seeD(q + bend * 56.0, 0.12).g, seeD(q + bend * 68.0, 0.12).b);
    rimc = rimc * 1.5 + field * 0.45 * min(uS, 1.5) + 0.03;
    body = mix(body, rimc, k);
    float lit = clamp(-(n.x * 0.5 + n.y * 0.86), 0.0, 1.0);
    float lowL = clamp(n.x * 0.4 + n.y * 0.9, 0.0, 1.0);
    float hl = exp(-sq((d + 1.6) / 1.5)) * (0.20 + 0.75 * lit * sqrt(lit)) + exp(-sq((d + 7.0) / 3.0)) * 0.30 * lowL * lowL;
    hl += exp(-sq((d + 13.0) / 3.2)) * smoothstep(0.5, 0.95, lit) * 0.35;
    body = screenOn(clamp(body, 0.0, 1.0), float3(hl * uP.y + 0.10 * tb));
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(clamp(paneFinish(outside, base, body, inside, r), 0.0, 1.0)), 1.0);
}
"""

// Hover deck. uS Underglow, uP: Icon reflection, Thickness, Edge light, Colour shift. A deck of
// smoked glass seen from a little above, narrower at its far edge, floating: its top face from
// behind the icons' feet to 33 px in front of them (their reflections on it), a lit front face,
// and its light on the wallpaper beneath.
private const val HOVER_DECK_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float2 tq = toDraft(uTouch.xy);
    float R = max(uIconR / dpx(), 20.0);
    float minX = 1e5;
    float maxX = -1e5;
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        minX = min(minX, cx);
        maxX = max(maxX, cx);
    }
    float yc = 2021.5 + R * 0.96;
    float back = yc - 42.0;
    float front = yc + 38.0;
    float thick = 13.0 * uP.y;
    float mid = (minX + maxX) * 0.5;
    float hwF = (maxX - minX) * 0.5 + 1.42 * R;
    float hwB = hwF - 54.0;
    float cy = (back + front) * 0.5;
    float hh = (front - back) * 0.5;
    float tt = clamp((q.y - back) / (front - back), -0.5, 1.5);
    float dTop = sdBox(float2((q.x - mid) * hwF / mix(hwB, hwF, tt), q.y - cy), float2(hwF, hh), hh);
    float tl = clamp((q.y - thick - back) / (front - back), -0.5, 1.5);
    float dLow = sdBox(float2((q.x - mid) * hwF / mix(hwB, hwF, tl), q.y - cy - thick), float2(hwF, hh), hh);
    if (dLow > 420.0) return half4(half3(base), 1.0);
    float moving = smoothstep(0.0, 0.05, uMotion);
    float gx = (q.x - (mid - hwF)) / (2.0 * hwF) + 0.05 * sin(uTime * 0.10) * moving;
    float3 g = hueRound(duskRun(gx), uP.w * 6.2831853);
    float breathe = 1.0 + 0.07 * sin(uTime * 0.5 + q.x / 300.0) * moving;
    float tb = exp(-sq((q.x - tq.x) / 170.0)) * uTouch.z;
    // Its light on the wallpaper beneath, and the dark just under it.
    float dn = max(dLow, 0.0);
    float glow = (exp(-dn / 44.0) * 0.60 * smoothstep(-45.0, 50.0, q.y - cy) + exp(-dn / 130.0) * 0.10) * (1.0 - smoothstep(280.0, 420.0, dn));
    float3 col = base * (1.0 - 0.35 * exp(-dn / 12.0) * step(front, q.y));
    col = screenOn(col, g * glow * min(uS, 1.6) * breathe * (1.0 + 0.6 * tb));
    // The front face: the lit edge.
    float3 facec = (g * 0.95 + 0.12) * (0.75 + 0.25 * exp(-sq((q.y - front - 3.0) / 5.0)));
    facec = mix(float3(0.07, 0.07, 0.13), facec, clamp(uP.z, 0.0, 1.0)) * max(1.0, min(uP.z, 1.5));
    col = mix(col, clamp(facec, 0.0, 1.0), 1.0 - smoothstep(-fw, fw, dLow));
    // The top face: smoked glass, lighter toward its far edge, mirroring the icons.
    if (dTop < fw) {
        float tc = clamp(tt, 0.0, 1.0);
        float farK = 1.0 - tc;
        float3 topc = float3(0.12, 0.115, 0.25) + seeD(q, 1.0) * 0.5 + g * 0.24 * farK * sqrt(farK);
        float shade = 0.0;
        for (int i = 0; i < 8; i++) {
            if (float(i) >= uIconN) break;
            float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
            float u = (q.x - cx) / (2.0 * R) + 0.5;
            float v = ((yc - (q.y - yc) / 0.42) - (2021.5 - R)) / (2.0 * R);
            half4 ic = iconAt(i, float2(u, v));
            float fade = clamp(1.0 - (q.y - yc) / 30.0, 0.0, 1.0) * smoothstep(yc - 1.5, yc + 1.5, q.y) * 0.50 * min(uP.x, 2.0);
            topc = topc * (1.0 - float(ic.a) * fade) + float3(ic.rgb) * fade * 0.8;
            shade += exp(-sq((q.x - cx) / 56.0) - sq((q.y - yc) / 6.0));
        }
        topc *= 1.0 - 0.55 * min(shade, 1.0);
        float sx = 480.0 * sin(uTime * 0.07) * moving;
        topc += exp(-sq(((q.x - mid) + (q.y - cy) * 3.0 + 180.0 - sx) / 90.0)) * 0.05;
        topc += g * 0.20 * exp(-sq(length(q - tq) / 130.0)) * uTouch.z;
        col = mix(col, clamp(topc, 0.0, 1.0), 1.0 - smoothstep(-fw, fw, dTop));
        col = screenOn(col, (g * 0.6 + 0.4) * exp(-sq((dTop + 1.0) / 1.1)) * (0.25 + 0.55 * smoothstep(0.3, 1.0, tt)) * min(uP.z, 1.5));
    }
    return half4(half3(clamp(mix(base, col, uAlpha), 0.0, 1.0)), 1.0);
}
"""

// Round twelve (2026-11-12), from the stills in work/dock-round11/render2.py: Mercury and Night cloud.

// Mercury. uS Reflection, uP: Swell, Rim light, Icon colours, Shadow. Liquid metal in a tray: its
// surface climbs the rim, dips under every icon and carries two slow swells (sines, whose slopes
// are worked out directly: noise shows its grid in a mirror). It mirrors the blurred wallpaper far
// above the dock, swung by the surface's slope, so the sky slides in it as the swells pass.
private const val MERCURY_DOCK = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD(q);
    float3 outside = shadedD(base, q, d, 0.6 * min(uP.w, 2.0), fw);
    if (d > fw) return half4(half3(outside), 1.0);
    float2 pc = pcD();
    float2 ph = phD();
    float2 n = nPD(q);
    float2 g = n * (26.0 / 16.0) * exp(d / 16.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        float2 v = float2(q.x - cx, q.y - 2021.5);
        g += 30.0 * exp(-sq(v.x / 76.0) - sq(v.y / 70.0)) * float2(v.x / 5776.0, v.y / 4900.0);
    }
    float sw = min(uP.x, 2.0);
    float inY = q.y / 90.0 + uTime * 0.6;
    float a1 = q.x / 150.0 + 0.6 * sin(inY) + uTime * 0.45;
    float a2 = q.x / 83.0 - q.y / 120.0 - uTime * 0.33 + 1.7;
    g += sw * 7.0 * cos(a1) * float2(1.0 / 150.0, 0.6 * cos(inY) / 90.0);
    g += sw * 3.5 * cos(a2) * float2(1.0 / 83.0, -1.0 / 120.0);
    // Under a finger: a dent, and rings running out from it.
    float2 tv = q - toDraft(uTouch.xy);
    float tr = length(tv);
    g += 44.0 * exp(-sq(tr / 120.0)) * uTouch.z * tv / 14400.0;
    // The rings begin a little way out: at the finger's point their direction turns over, which
    // showed as a dot there.
    g += (tv / max(tr, 1.0)) * 5.0 * cos(tr / 16.0 - uTime * 5.0) / 16.0 * exp(-tr / 170.0) * smoothstep(6.0, 46.0, tr) * uTouch.z;
    // The slope is eased toward its limit as one vector, and the mirrored height likewise: clamped
    // by parts, the pill's ends and lower edge stood as flat wedges with hard edges on the Pixel.
    float2 sl = -g * 4.0;
    sl *= 1.2 / sqrt(1.44 + dot(sl, sl));
    float nx = sl.x;
    float ny = sl.y;
    float tv0 = (-ny * 0.9 - 0.10 * (q.y - pc.y) / ph.y) * 2.0;
    float t = 0.5 + 0.5 * tv0 / sqrt(1.0 + tv0 * tv0);
    // Sideways the mirrored point is eased toward the screen's edges, never clamped: a clamp
    // showed as a flat wedge in the pill's ends.
    float ux = (q.x + nx * 520.0 - 540.0) / 540.0;
    float3 env = seeD(float2(540.0 + 540.0 * ux / sqrt(1.0 + ux * ux), 1650.0 - t * 1050.0), 1.0);
    env = clamp(env * 1.7 * uS, 0.0, 0.9) + float3(0.035, 0.04, 0.075);
    float3 body = env * (0.38 + 0.62 * t);
    float lit = clamp(-(nx * 0.5 + ny * 0.86), 0.0, 1.2);
    body += float3(0.92, 0.94, 1.0) * sq(clamp(lit - 0.55, 0.0, 0.6)) * 1.3 * uP.y;
    body += float3(0.55, 0.42, 0.95) * clamp(ny - 0.35, 0.0, 1.0) * 0.35;
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        body += uGlow[i] * 0.16 * uP.z * exp(-sq((q.x - cx) / 60.0) - sq((q.y - 2021.5 - 62.0) / 16.0));
    }
    body = screenOn(clamp(body, 0.0, 1.0), float3(0.9, 0.92, 1.0) * exp(-sq((d + 1.4) / 1.4)) * 0.35 * uP.y);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(clamp(paneFinish(outside, base, body, inside, r), 0.0, 1.0)), 1.0);
}
"""

// Night cloud. uS Cloud, uP: Moonlight, Colour shift, Shadow, Wallpaper colour. A cloud at night
// in a rounded pane: billows from two slow layers of broad noise drifting sideways, lit from the upper
// left by a moon that also catches the pane's edge, calm behind each icon.
private const val NIGHT_CLOUD_DOCK = """
// Value noise eased with a quintic, so its slope has no crease at the cell edges: the billows are
// lit from their slope, and vnoise's creases stood as faint upright lines on the Pixel.
float ncNoise(float2 p) {
    float2 i = floor(p);
    float2 f = clamp(p - i, 0.0, 1.0);
    float a = hash21(floor(i + float2(0.5, 0.5)));
    float b = hash21(floor(i + float2(1.5, 0.5)));
    float c = hash21(floor(i + float2(0.5, 1.5)));
    float e = hash21(floor(i + float2(1.5, 1.5)));
    float2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    return mix(mix(a, b, u.x), mix(c, e, u.x), u.y);
}
float ncBillow(float2 q, float tm) {
    // Two broad octaves only, turned off the screen's axes: finer ones read as grain once lit.
    float2 w = float2(q.x * 0.88 - q.y * 0.47, q.x * 0.47 + q.y * 0.88);
    float2 a = float2(w.x / 135.0 + tm, w.y / 135.0 + 11.0 + tm * 0.35);
    float dens = 0.62 * ncNoise(a) + 0.38 * ncNoise(a * 1.9 + 7.1);
    float big = ncNoise(float2(w.x / 330.0 + tm * 0.6 + 23.0, w.y / 330.0));
    return smoothstep(0.34, 0.66, dens * 0.65 + big * 0.5);
}
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float fw = uFw / dpx();
    float d = sdPD(q);
    float2 n = nPD(q);
    float moon = clamp(-(n.x * 0.5 + n.y * 0.86), 0.0, 1.0);
    float3 outside = shadedD(base, q, d, 0.5 * min(uP.z, 2.0), fw);
    float halo = exp(-max(d, 0.0) / 40.0) * 0.10 * moon * uP.x * smoothstep(-fw, fw, d);
    outside = mix(outside, screenOn(outside, float3(0.6, 0.7, 1.0) * halo), uAlpha);
    if (d > fw) return half4(half3(clamp(outside, 0.0, 1.0)), 1.0);
    float2 pc = pcD();
    float2 ph = phD();
    float2 tq = toDraft(uTouch.xy);
    float tb = exp(-sq(length(q - tq) / 150.0)) * uTouch.z;
    float tm = uTime * 0.075;
    float2 qq = q + (q - tq) * 0.6 * tb;
    // A slow warp bends the billows: unbent, value noise lit from its slope showed straight ridges.
    qq += (float2(ncNoise(qq / 210.0 + float2(tm * 0.5 + 3.1, 0.0)), ncNoise(qq / 210.0 + float2(9.2, -tm * 0.4))) - 0.5) * 120.0;
    float b = ncBillow(qq, tm);
    float gx = (ncBillow(qq + float2(14.0, 0.0), tm) - b) * 60.0 / 14.0;
    float gy = (ncBillow(qq + float2(0.0, 14.0), tm) - b) * 60.0 / 14.0;
    float cl = min(uS, 2.0);
    float lit = clamp(-(gx * 0.55 + gy * 0.83) * 1.5 * cl, -1.0, 1.0);
    float3 body = mix(float3(0.075, 0.095, 0.24), float3(0.25, 0.30, 0.52), clamp(0.5 + (b - 0.5) * cl, 0.0, 1.0));
    body += float3(0.66, 0.74, 1.0) * clamp(lit, 0.0, 1.0) * 0.52 * uP.x;
    body -= float3(0.07, 0.08, 0.13) * clamp(-lit, 0.0, 1.0) * 0.8;
    body += float3(0.55, 0.30, 0.70) * 0.10 * smoothstep(0.2, 1.0, (q.y - pc.y) / ph.y);
    for (int i = 0; i < 8; i++) {
        if (float(i) >= uIconN) break;
        float cx = (uIconX[i] - uCenter.x) / dpx() + 540.0;
        body *= 1.0 - 0.22 * exp(-sq((q.x - cx) / 88.0) - sq((q.y - 2021.5) / 84.0));
    }
    body += float3(0.75, 0.82, 1.0) * exp(d / 9.0) * (0.10 + 0.55 * moon * sqrt(moon)) * uP.x;
    body += float3(0.62, 0.70, 1.0) * 0.42 * tb;
    // Colour shift turns it from night blue through violet to rose, a third of the wheel: further
    // round, the cloud went olive and brown.
    body = hueRound(max(body, 0.0), clamp(uP.y, 0.0, 1.0) * 2.0) + seeD(q, 1.0) * 0.22 * min(uP.w, 2.0);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(clamp(paneFinish(outside, base, clamp(body, 0.0, 1.0), inside, r), 0.0, 1.0)), 1.0);
}
"""
