package com.rohitvarma.gesturecontrol

/**
 * Mosaic's AGSL programs, ported from the draft's GLSL (mosaic.js SLAB_FS, BACK_FS). What changed
 * for AGSL: no mips (the app is read from levels made on a worker, mixed by lod; until they exist
 * the sharp picture, or a few taps of it for the blurred dark), no fwidth (one antialiasing width
 * per face, from its projected size), no varyings (a face is drawn under its exact perspective
 * matrix, so a cap gets its own local px; a wall is ray-cast per pixel from the shared camera), no
 * matrices (three rows), no computed array indexing (loops), and v*v instead of pow of a negative
 * base. The units are the draft's pixels times [MosaicScene.unit] (uU).
 */
internal object MosaicShaders {
    // Shared maths.
    private const val MATH = """
float sq(float x) { return x * x; }
float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
float sdRR(float2 p, float2 b, float r) {
  float2 q = abs(p) - b + r;
  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
// The rounded rect's outward normal, continuous (no switch between x and y along the diagonal).
float2 gRR(float2 p, float2 b, float r) {
  float2 q = abs(p) - b + r;
  float2 n = max(q, 0.0);
  float l = length(n);
  float2 m = l > 0.001 ? n / l : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
  return m * float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
}
"""

    // One tile in the shared camera: its rotation rows, centre, half thickness; the eye.
    private const val GEOM = """
uniform float3 uR0;
uniform float3 uR1;
uniform float3 uR2;
uniform float3 uC;
uniform float uHt;
uniform float3 uEye;
uniform float2 uSize;
uniform float uU;
uniform float uFine;
uniform float3 uL;
float3 rotN(float3 v) { return float3(dot(uR0, v), dot(uR1, v), dot(uR2, v)); }
float3 invRot(float3 v) { return uR0 * v.x + uR1 * v.y + uR2 * v.z; }
float3 worldAt(float2 loc, float z) { return uC + rotN(float3(loc, z)); }
float2 toScreen(float3 w) { return uEye.xy + (w.xy - uEye.xy) * (uEye.z / max(uEye.z - w.z, 1.0)); }
"""

    // The wallpaper picture behind (already blurred) as Visual Recents shows it: where the overlay
    // lays it (uBackRect: its left, top and 1 / its size, in window px) and darkened by the tint
    // over it (uBackGain), as the draft's backdrop already was.
    private const val BACK = """
uniform shader back;
uniform float2 uBackSize;
uniform float4 uBackRect;
uniform float uBackGain;
// [uv] is a place on the backdrop picture itself, 0 to 1 (the reflections' sky).
float3 backAt(float2 uv) {
  float2 p = clamp(uv * uBackSize, float2(0.5), uBackSize - float2(0.5));
  return float3(back.eval(p).rgb) * uBackGain;
}
// [su] is a place on the screen, 0 to 1 of the window (what lies behind a pixel).
float3 backAtScreen(float2 su) {
  return backAt(clamp((su * uSize - uBackRect.xy) * uBackRect.zw, 0.0, 1.0));
}
"""

    // The app picture and its mip-style levels (full, 1/4, 1/16, 1/64), read by lod in the draft's
    // texels (uLodShift turns them into this picture's).
    private const val APP = """
uniform shader app;
uniform shader app2;
uniform shader app4;
uniform shader app6;
uniform float4 uAppMap;
uniform float2 uAppSize;
uniform float2 uS2;
uniform float2 uS4;
uniform float2 uS6;
uniform float uLevels;
uniform float uLodShift;
float2 appQ(float2 p) { return clamp((p - uAppMap.xy) * uAppMap.zw, float2(0.5), uAppSize - float2(0.5)); }
float3 appLevels(float2 q, float l) {
  if (l < 2.0) return mix(float3(app.eval(q).rgb), float3(app2.eval(q * uS2).rgb), l * 0.5);
  if (l < 4.0) return mix(float3(app2.eval(q * uS2).rgb), float3(app4.eval(q * uS4).rgb), (l - 2.0) * 0.5);
  return mix(float3(app4.eval(q * uS4).rgb), float3(app6.eval(q * uS6).rgb), (l - 4.0) * 0.5);
}
// uLevels: 0 while the levels are being made (the sharp picture), then fading to 1 over a few frames.
float3 appAt(float2 p, float lod) {
  float2 q = appQ(p);
  if (uLevels <= 0.0) return float3(app.eval(q).rgb);
  float3 lv = appLevels(q, clamp(lod, 0.0, 6.0));
  if (uLevels >= 1.0) return lv;
  return mix(float3(app.eval(q).rgb), lv, uLevels);
}
// The app's own dark at a point: its blurred colour, never brighter than a dark app's background,
// so a closing seam reads as a dark line that shuts, never as a lit one.
float3 appDark(float2 p, float lod) {
  float l2 = lod + uLodShift;
  float3 a = float3(0.0);
  if (uLevels < 1.0) {
    float r = exp2(clamp(lod, 0.0, 6.0)) * 0.5 * uU;
    a = (float3(app.eval(appQ(p)).rgb) + float3(app.eval(appQ(p + float2(r, 0.0))).rgb)
      + float3(app.eval(appQ(p - float2(r, 0.0))).rgb) + float3(app.eval(appQ(p + float2(0.0, r))).rgb)
      + float3(app.eval(appQ(p - float2(0.0, r))).rgb)) * 0.2;
  }
  if (uLevels > 0.0) a = mix(a, appLevels(appQ(p), clamp(l2, 0.0, 6.0)), uLevels);
  float l = dot(a, float3(0.299, 0.587, 0.114));
  return a * min(1.0, 0.085 / max(l, 0.001));
}
"""

    // A cap's lighting (the draft's uKind 0 and 1 share it): bevel, rim line, Fresnel gloss of the
    // bright horizon with one narrow streak, and the wallpaper through the dark parts of the glass.
    private const val CAP = """
uniform float2 uHalf;
uniform float uRad;
uniform float uGlass;
uniform float uRim;
uniform float2 uTileC;
float3 capLight(float3 c, float ca, float2 loc, float fs, float d, float rimW) {
  float3 vW = worldAt(loc, uHt * fs);
  float2 su = toScreen(vW) / uSize;
  float3 V = normalize(uEye - vW);
  float3 H = normalize(uL + V);
  float3 nF = normalize(rotN(float3(0.0, 0.0, fs)));
  float cv = abs(dot(nF, V));
  // The bevel: the last few px of the glass lean outward; light only on the edges facing the light.
  float e = clamp(1.0 + d / (10.0 * uU), 0.0, 1.0);
  float ang = e * e * 1.25;
  float2 gn = gRR(loc, uHalf, uRad);
  float3 nB = normalize(rotN(float3(gn * sin(ang), fs * cos(ang))));
  float lit = dot(nB, uL) - dot(nF, uL);
  float spec = pow(max(dot(nB, H), 0.0), 60.0);
  float line = ss(-3.0 * uFine, -0.8 * uFine, d) * (1.0 - ss(-0.8 * uFine, 0.6 * uFine, d));
  float3 col = c;
  col += rimW * ca * (e * e * (spec * 1.1 + max(lit, 0.0) * 0.38) + line * max(lit, 0.0) * 0.9);
  col *= 1.0 - rimW * e * e * max(-lit, 0.0) * 0.35;
  // A faint lit outline on every edge of a slab in flight, so a dark slab reads against the sky.
  col += uRim * ca * line * 0.22;
  if (uGlass > 0.0) {
    float3 Rf = reflect(-V, nF);
    // cv can round a hair past 1, and pow of a negative base is NaN on some GPUs.
    float fr = 0.03 + 0.97 * pow(max(1.0 - cv, 0.0), 5.0);
    float3 env = backAt(clamp(float2(su.x + Rf.x * 0.22, 0.47 + Rf.y * 0.30), 0.0, 1.0));
    float3 gloss = env * fr * 0.95 + fr * float3(0.10, 0.11, 0.15);
    if (Rf.z > 0.05) {
      float2 hp = vW.xy + Rf.xy * ((1400.0 * uU - vW.z) / Rf.z);
      float dp = dot(hp - uTileC, float2(-0.7071, -0.7071));
      gloss += exp(-sq((dp - 1150.0 * uU) / (90.0 * uU))) * (0.05 + 0.55 * fr) * mix(float3(1.0), env * 1.8 + 0.15, 0.6);
    }
    col += uGlass * ca * gloss;
    // The app is printed on glass: where it is dark, the wallpaper shows through, bent by the tilt,
    // and a turned slab is smoked glass catching the sky, never a black body.
    float lum = dot(c, float3(0.299, 0.587, 0.114));
    float sn = sqrt(max(0.0, 1.0 - cv * cv));
    col += uGlass * ca * sq(1.0 - lum) * backAtScreen(clamp(su - nF.xy * 0.035, 0.0, 1.0)) * (0.17 + 0.16 * sn);
    col += uGlass * ca * sq(1.0 - lum) * sn * float3(0.075, 0.080, 0.100);
  }
  return col;
}
"""

    /** The front cap: the tile's piece of the app (drawn under the face's own perspective matrix). */
    val FRONT = MATH + GEOM + BACK + APP + CAP + """
uniform float uAA;
uniform float uSeal;
uniform float4 uEdge;
uniform float4 uCut;
uniform float2 uPc;
uniform float uPscale;
uniform float uLodBase;
uniform float uAlpha;
uniform float2 uStatus;
half4 main(float2 loc) {
  float3 vW = worldAt(loc, uHt);
  float3 V = normalize(uEye - vW);
  float3 nF = normalize(rotN(float3(0.0, 0.0, 1.0)));
  float cv = abs(dot(nF, V));
  // Grazing faces blur a little more, so text never breaks into streaks.
  float bias = clamp(0.75 * log2(1.0 / max(cv, 0.06)), 0.0, 2.2) * step(0.001, uGlass + uRim);
  float2 ap = uPc + loc / uPscale;
  float3 c = appAt(ap, uLodBase + max(bias + uLodShift, 0.0));
  // The status strip at the top of the picture (uStatus.x its bottom): its icons stay where they
  // are on the screen, as the draft's do, and the strip's own ground goes with the sheet; where the
  // sheet has gone, the overlay's own icons beneath show in the very same place.
  if (uStatus.y > 0.5 && ap.y < uStatus.x + 2.0 * uU) {
    float2 sp = toScreen(vW);
    float3 ground = appAt(float2(ap.x, uStatus.x - 8.0 * uU), 2.5 + uLodShift);
    float3 pinned = sp.y < uStatus.x ? appAt(sp, 0.0) : ground;
    c = mix(pinned, c, ss(uStatus.x - 6.0 * uU, uStatus.x + 2.0 * uU, ap.y));
  }
  float d = sdRR(loc, uHalf, uRad);
  float mask = 1.0 - ss(-uAA, uAA, d - uSeal * 3.0 * uU);
  if (mask <= 0.0) return half4(0.0);
  float2 gn = gRR(loc, uHalf, uRad);
  // A seam is a cut through glass: the last few px of each cut face are dark.
  float cutW = max(max(-gn.x * uCut.x, gn.x * uCut.y), max(-gn.y * uCut.z, gn.y * uCut.w));
  float3 cc = c * (1.0 - 0.80 * cutW * ss(-9.0 * uU, -0.5 * uFine, d));
  // The sheet's own outer edges and the seams are glass edges from the first frame they open.
  float rimW = max(uRim, max(max(-gn.x * uEdge.x, gn.x * uEdge.y), max(-gn.y * uEdge.z, gn.y * uEdge.w)));
  float3 col = capLight(cc, 1.0, loc, 1.0, d, rimW);
  return half4(half3(col), 1.0) * half(mask * uAlpha);
}
"""

    /**
     * The back cap, as a RenderEffect over the card's own recorded look (its coordinates are the
     * card's px): the same light as the front, on the card.
     */
    val BACK_CAP = MATH + GEOM + BACK + CAP + """
uniform shader card;
uniform float2 uCard;
uniform float uSig;
half4 main(float2 xy) {
  float2 loc = float2(uSig * (0.5 - xy.y / uCard.y) * 2.0 * uHalf.x, uSig * (0.5 - xy.x / uCard.x) * 2.0 * uHalf.y);
  // Grazing faces blur a little (the draft's mip bias), so the card's text never breaks into streaks.
  float3 vW0 = worldAt(loc, -uHt);
  float cv0 = abs(dot(normalize(rotN(float3(0.0, 0.0, -1.0))), normalize(uEye - vW0)));
  float bias = clamp(0.75 * log2(1.0 / max(cv0, 0.06)), 0.0, 2.2) * step(0.001, uGlass + uRim);
  half4 ch = card.eval(xy);
  if (bias > 0.05) {
    float r = exp2(bias) / 3.0;
    half4 sum = half4(0.0);
    for (int i = -1; i <= 1; i++) {
      for (int j = -1; j <= 1; j++) {
        sum += card.eval(xy + float2(float(i), float(j)) * r);
      }
    }
    ch = sum / 9.0;
  }
  float ca = float(ch.a);
  if (ca <= 0.0) return half4(0.0);
  float d = sdRR(loc, uHalf, uRad);
  float3 col = capLight(float3(ch.rgb), ca, loc, -1.0, d, uRim);
  return half4(half3(col), half(ca));
}
"""

    /**
     * The sides, clear glass: drawn as the slab's projected outline (a path) and ray-cast per pixel
     * into the rounded prism, so each pixel knows exactly where on the wall it is. They bend the
     * wallpaper behind them, a thin rim of light where they meet each face, a filament of light along
     * the middle that flares as the tile passes edge-on, and a wall facing a nearly shut seam turns
     * the app's own dark.
     */
    val WALL = MATH + GEOM + BACK + APP + """
uniform float2 uHalf;
uniform float uRad;
uniform float uThick;
uniform float uEdgeOn;
uniform float4 uWall;
uniform float2 uPc;
uniform float uPscale;
uniform float uHasApp;
uniform float uAlpha;
half4 main(float2 S) {
  float3 qo = invRot(float3(S, 0.0) - uC);
  float3 qd = invRot(float3((uEye.xy - S) / uEye.z, 1.0));
  float2 A = qo.xy;
  float2 B = qd.xy;
  float2 b = uHalf;
  // The ray from the eye enters the prism at the largest parameter inside it.
  float t0 = -1.0e9;
  float t1 = 1.0e9;
  if (abs(B.x) > 1.0e-6) {
    float ta = (-b.x - A.x) / B.x;
    float tb = (b.x - A.x) / B.x;
    t0 = max(t0, min(ta, tb));
    t1 = min(t1, max(ta, tb));
  }
  if (abs(B.y) > 1.0e-6) {
    float ta = (-b.y - A.y) / B.y;
    float tb = (b.y - A.y) / B.y;
    t0 = max(t0, min(ta, tb));
    t1 = min(t1, max(ta, tb));
  }
  if (t1 > 1.0e8) return half4(0.0);
  float t = t0 <= t1 ? t1 : 0.5 * (t0 + t1);
  float2 Q = A + t * B;
  float2 cc = b - float2(uRad);
  if (uRad > 0.0 && abs(Q.x) > cc.x && abs(Q.y) > cc.y) {
    float2 cen = float2(Q.x < 0.0 ? -cc.x : cc.x, Q.y < 0.0 ? -cc.y : cc.y);
    float2 ac = A - cen;
    float qa = max(dot(B, B), 1.0e-9);
    float hb = dot(B, ac);
    float qc = dot(ac, ac) - uRad * uRad;
    float disc = hb * hb - qa * qc;
    t = disc >= 0.0 ? (-hb + sqrt(disc)) / qa : -hb / qa;
    Q = A + t * B;
  }
  float z = qo.z + t * qd.z;
  // Under a cap: the cap draws there (a little overlap so its antialiased edge has wall under it).
  if (abs(z) > uHt + 2.0 * uFine) return half4(0.0);
  z = clamp(z, -uHt, uHt);
  float2 n2 = gRR(Q, b, uRad);
  float3 N = normalize(rotN(float3(n2, 0.0)));
  float s = clamp((uHt - z) / max(2.0 * uHt, 0.001), 0.0, 1.0);
  float3 vW = worldAt(Q, z);
  float2 su = S / uSize;
  float3 V = normalize(uEye - vW);
  float3 H = normalize(uL + V);
  float2 off = N.xy / uSize * uThick * 1.6;
  float3 refr = float3(backAtScreen(su - off * 1.15).r, backAtScreen(su - off).g, backAtScreen(su - off * 0.85).b);
  float3 col = mix(refr * float3(0.92, 0.97, 1.06), float3(0.30, 0.32, 0.38), 0.38);
  float dl = dot(N, uL);
  col *= 0.78 + 0.32 * dl;
  float nv = max(dot(N, V), 0.0);
  col += pow(max(dot(N, H), 0.0), 36.0) * 0.55;
  col += (exp(-sq(s / 0.07)) + exp(-sq((1.0 - s) / 0.07))) * (0.10 + 0.32 * max(dl, 0.0));
  col += exp(-sq((s - 0.5) / 0.10)) * uEdgeOn * nv * float3(0.80, 0.86, 0.95) * 0.85;
  col += (1.0 - nv) * 0.10;
  // Glass catches a little cool light even over the night sky.
  col += float3(0.035, 0.040, 0.055);
  float wd = clamp(max(max(-n2.x * uWall.x, n2.x * uWall.y), max(-n2.y * uWall.z, n2.y * uWall.w)), 0.0, 1.0);
  if (wd > 0.0 && uHasApp > 0.5) col = mix(col, appDark(uPc + Q / uPscale, 5.0), wd);
  return half4(half3(col), 1.0) * half(uAlpha);
}
"""

    /**
     * The underlay: the sheet's plane without its seams, under the pieces, showing the app's own dark
     * only in seams that are narrow or healing, so a seam always closes dark, never as a lit line.
     */
    val UNDER = MATH + """
uniform float uU;
""" + APP + """
uniform float2 uSV[24];
uniform float2 uSH[24];
uniform float uCols;
uniform float uRows;
uniform float2 uPiece;
half4 main(float2 p) {
  float r = clamp(floor(p.y / uPiece.y), 0.0, uRows - 1.0);
  float c = clamp(floor(p.x / uPiece.x), 0.0, uCols - 1.0);
  float jj = clamp(floor(p.x / uPiece.x + 0.5) - 1.0, 0.0, max(uCols - 2.0, 0.0));
  float dv = abs(p.x - (jj + 1.0) * uPiece.x);
  float ii = clamp(floor(p.y / uPiece.y + 0.5) - 1.0, 0.0, max(uRows - 2.0, 0.0));
  float dh = abs(p.y - (ii + 1.0) * uPiece.y);
  float iv = r * (uCols - 1.0) + jj;
  float ih = c * (uRows - 1.0) + ii;
  float2 sv = float2(0.0);
  float2 sh = float2(0.0);
  for (int k = 0; k < 24; k++) {
    float fk = float(k);
    if (fk == iv) sv = uSV[k];
    if (fk == ih) sh = uSH[k];
  }
  if (uCols < 1.5) { sv = float2(0.0); dv = 1.0e4; }
  if (uRows < 1.5) { sh = float2(0.0); dh = 1.0e4; }
  // Each dark band stops where an open crossing seam begins (unless that one is healing too).
  float av = sv.y * (1.0 - ss(26.0 * uU, 44.0 * uU, dv)) * max(ss(sh.x * 0.5 - 3.0 * uU, sh.x * 0.5 + 3.0 * uU, dh), sh.y);
  float ah = sh.y * (1.0 - ss(26.0 * uU, 44.0 * uU, dh)) * max(ss(sv.x * 0.5 - 3.0 * uU, sv.x * 0.5 + 3.0 * uU, dv), sv.y);
  float a = max(av, ah);
  if (a <= 0.0) return half4(0.0);
  return half4(half3(appDark(p, 3.5)), 1.0) * half(a);
}
"""

    /**
     * The shadows, as a RenderEffect over the blurred outlines: each darkens the wallpaper in its
     * own deep violet and only about 60% as much over a bright part, so a sun stays a sun. The node
     * is composited with MULTIPLY: out = b(1 - a k (0.80, 0.95, 0.86)).
     */
    val SHADOW = MATH + """
uniform shader mask;
uniform shader back;
uniform float2 uBackSize;
uniform float4 uBackRect;
uniform float uBackGain;
uniform float uToWin;
half4 main(float2 p) {
  float a = float(mask.eval(p).a);
  if (a <= 0.0) return half4(0.0);
  // The backdrop under this point as it shows (laid where the overlay lays it, under its tint).
  float2 uv = clamp((p * uToWin - uBackRect.xy) * uBackRect.zw, 0.0, 1.0);
  float3 b = float3(back.eval(clamp(uv * uBackSize, float2(0.5), uBackSize - float2(0.5))).rgb) * uBackGain;
  float lum = dot(b, float3(0.299, 0.587, 0.114));
  float k = mix(1.0, 0.6, ss(0.45, 0.8, lum));
  float ak = clamp(a * k, 0.0, 1.0);
  return half4(half3(ak * float3(0.20, 0.05, 0.14)), half(ak));
}
"""

    /** Every program, for the compile check. */
    val ALL: List<Pair<String, String>> get() = listOf(
        "front" to FRONT,
        "back" to BACK_CAP,
        "wall" to WALL,
        "under" to UNDER,
        "shadow" to SHADOW,
    )
}
