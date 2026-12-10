package com.rohitvarma.gesturecontrol

/**
 * The pearl and titanium dock materials. Wallpaper and Settings use exactly the same sources. Shapes are
 * measured in dp around dockPanel's measured icon bounds; they never move the launcher content.
 * Shared helpers in DockLookRenderer supply the real sharp/blurred wallpaper and stable noise.
 */
internal fun sculptedDockSource(look: DockLook): String = SCULPTED_DOCK_LIGHT + when (look) {
    DockLook.PEARL_SWEEP -> PEARL_SWEEP_DOCK
    DockLook.FOLDED_TITANIUM -> FOLDED_TITANIUM_DOCK
    else -> error("Not a sculpted dock: $look")
}

private const val SCULPTED_DOCK_LIGHT = """
float dsat(float v) { return clamp(v, 0.0, 1.0); }
float2 dockPoint(float2 r) { return (r - uPanelC) / uDp; }
float2 dockHalf() { return uPanelH / uDp; }
float dockRadius() { return uPanelR / uDp; }
float3 dockLamp() {
    float finger = (uTouch.x - uPanelC.x) / max(uPanelH.x, 1.0) * uTouch.z;
    return normalize(float3(-0.44 + 0.18 * sin(uTime * 0.23) + finger * 0.32, -0.65, 0.82));
}
// Broad softboxes, as in Liquid chrome's environment; no point sparkles or travelling dots.
float3 dockStudio(float3 n, float x) {
    float3 reflected = reflect(float3(0.0, 0.0, -1.0), n);
    float shift = 0.22 * sin(uTime * 0.27) + 0.12 * uTouch.z * (uTouch.x - uPanelC.x) / max(uPanelH.x, 1.0);
    float a = exp(-sq((reflected.x + reflected.y * 0.58 + x * 0.0018 - shift) / 0.19));
    float b = exp(-sq((reflected.x - reflected.y * 0.45 + 0.57 + shift * 0.4) / 0.10));
    return float3(0.10, 0.13, 0.15) + float3(0.55, 0.56, 0.53) * a + float3(0.13, 0.20, 0.23) * b;
}
float3 dockFinish(float3 outside, float3 base, float3 body, float d, float2 r) {
    float inside = 1.0 - smoothstep(-uFw / uDp, uFw / uDp, d);
    return clamp(paneFinish(outside, base, body, inside, r), 0.0, 1.0);
}
"""

private const val PEARL_SWEEP_DOCK = """
float shellSd(float2 q) {
    float2 b = dockHalf();
    // Straight parallel edges and matching ends; the lustre supplies the sweep, not the body.
    return sdBox(q, b, min(dockRadius(), b.y * 0.90));
}
float2 shellGradient(float2 q) {
    float2 g = float2(shellSd(q + float2(0.4, 0.0)) - shellSd(q - float2(0.4, 0.0)),
                      shellSd(q + float2(0.0, 0.4)) - shellSd(q - float2(0.0, 0.4)));
    return g / max(length(g), 0.001);
}
float shellLayer(float2 q) {
    float2 v = float2(q.x * 0.62 + 73.0, (q.y - 60.0) * 1.25);
    return length(v) * 0.060 + 0.72 * vnoise(q * 0.027 + 3.0) + 0.18 * vnoise(q * 0.091 + 11.0);
}
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = dockPoint(r);
    float d = shellSd(q);
    float shadow = exp(-max(shellSd(q - float2(0.0, 3.0)), 0.0) / 3.0) * 0.35 * min(uP.y, 2.0);
    float3 outside = base * (1.0 - shadow * uAlpha);
    if (d > uFw / uDp) return half4(half3(outside), 1.0);
    float2 g = shellGradient(q);
    float lip = min(dockHalf().y * 0.22, 2.0 + 2.5 * uP.x);
    float e = dsat(-d / lip);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float layer = shellLayer(q);
    float phase = layer * 0.63 + uTime * 0.035;
    float tr = length(r - uTouch.xy) / uDp;
    phase += exp(-sq(tr / 34.0)) * uTouch.z * 0.22;
    float2 grooves = float2(shellLayer(q + float2(0.6, 0.0)), shellLayer(q + float2(0.0, 0.6))) - layer;
    float2 slope = g * (1.0 - e) / max(hz, 0.25) - grooves * sin(layer * 5.1) * 0.55;
    float3 n = normalize(float3(slope, 1.0));
    float3 lamp = dockLamp();
    float sheen = 0.5 + 0.5 * cos(phase * 6.2831853);
    float3 body = float3(0.48, 0.455, 0.425) * (0.79 + sheen * 0.37 * min(uS, 2.0));
    float3 iridescent = 0.5 + 0.5 * cos(phase * 3.1415926 + float3(0.0, 2.1, 4.2));
    body += (iridescent - 0.5) * (0.025 + 0.22 * uP.w);
    body += sin(layer * 12.0) * 0.009 + sin(layer * 27.0) * 0.004;
    float3 c = body * (0.68 + 0.44 * dsat(dot(n, lamp)));
    c += dockStudio(n, q.x) * 0.13 * uP.z;
    float nh = dsat(dot(n, normalize(lamp + float3(0.0, 0.0, 1.0))));
    c += (pow(nh, 34.0) * 0.23 + pow(nh, 6.0) * 0.04) * uP.z;
    c *= mix(0.62, 1.0, smoothstep(0.0, 0.6, e));
    float front = exp(-sq((d + lip * 0.62) / 1.6)) * dsat(g.y);
    c += float3(0.16, 0.145, 0.115) * front * uP.z;
    c += exp(-abs(d + 0.7) / (0.4 + uFw / uDp)) * (0.08 + dsat(dot(g, lamp.xy)) * 0.27) * uP.z;
    return half4(half3(dockFinish(outside, base, c, d, r)), 1.0);
}
"""

private const val FOLDED_TITANIUM_DOCK = """
float metalSd(float2 q) {
    float2 b = dockHalf();
    return sdBox(q, b, min(dockRadius(), b.y * 0.62));
}
float metalFoldWidth() {
    return min(dockHalf().y * 0.25, 2.0 + 2.5 * uP.x);
}
float metalHeight(float2 q) {
    float2 b = dockHalf();
    float foldWidth = metalFoldWidth();
    float fold = exp(-sq((q.y - b.y + foldWidth) / foldWidth));
    // Flat face with a narrow fold of equal depth across its entire width.
    return fold * 1.8 * uP.x;
}
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = dockPoint(r);
    float d = metalSd(q);
    float shadow = exp(-max(metalSd(q - float2(0.0, 3.2)), 0.0) / 3.0) * 0.40 * min(uP.y, 2.0);
    float3 outside = base * (1.0 - shadow * uAlpha);
    if (d > uFw / uDp) return half4(half3(outside), 1.0);
    float h = metalHeight(q);
    float2 slope = (h - float2(metalHeight(q + float2(0.45, 0.0)), metalHeight(q + float2(0.0, 0.45)))) / 0.45;
    float3 n = normalize(float3(slope, 1.0));
    float3 lamp = dockLamp();
    float3 reflected = dockStudio(n, q.x);
    float drift = sin(uTime * 0.25) * 45.0 + uTouch.z * (uTouch.x - uPanelC.x) / uDp * 0.23;
    float band = exp(-sq((q.x + q.y * 0.7 - drift) / 42.0));
    float darkBand = exp(-sq((q.x + q.y * 0.6 - drift - 67.0) / 28.0));
    float3 tint = mix(float3(0.36, 0.39, 0.415), float3(0.425, 0.37, 0.29), dsat(uP.w));
    float3 c = tint * (0.76 + 0.32 * dsat(dot(n, lamp))) + reflected * (0.12 + 0.17 * uS);
    c += band * float3(0.18, 0.17, 0.15) * uS - darkBand * 0.10 * min(uS, 1.7);
    float brush = vnoise(float2(q.x * 0.025, q.y * 4.0)) - 0.5;
    c += brush * 0.018;
    float foldWidth = metalFoldWidth();
    float foldY = q.y - dockHalf().y + foldWidth;
    float under = smoothstep(1.0, foldWidth * 0.65 + 1.5, foldY);
    c *= 1.0 - under * 0.43;
    c += float3(0.23, 0.20, 0.15) * exp(-sq((foldY + 1.1) / 0.95)) * uP.z;
    c += pow(dsat(dot(n, normalize(lamp + float3(0.0, 0.0, 1.0)))), 28.0) * 0.15 * uP.z;
    c += exp(-abs(d + 0.7) / (0.4 + uFw / uDp)) * 0.16 * uP.z;
    return half4(half3(dockFinish(outside, base, c, d, r)), 1.0);
}
"""
