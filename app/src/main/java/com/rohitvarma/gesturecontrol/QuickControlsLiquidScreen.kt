package com.rohitvarma.gesturecontrol

// Liquid deep · Icons and Liquid deep · Light (2026-11-12). Rohit, of Quick Apps' Liquid glass,
// deeper on his night-dunes wallpaper: "i just love this look so much... light refracting... i see
// pinkish, blueish", and of every Quick Controls try at it (Liquid glass, deeper 2 last): "noone
// makes me super happy". Deeper 2 painted fixed blue and pink bands; what he loves in Quick Apps is
// his own screen seen through the glass. These two are that glass itself: Quick Apps'
// LIQUID_DEEP_AGSL body over the real blurred screen (backSoft times 1.30 and its cool lift, the
// rim parting the picture into an edge of colour, the net of light, the far edge lit), with no
// trays, and every tile, pill and key a small piece of the same glass standing on it. He picked
// both from stills on his own Numbers panel (work/qc-glass-forever; a third, frosted white, he
// skipped: "not a fan of milk"). They differ in what is on:
//   0, Icons: a crisp white disc under its icon, the icon in colour, as his app icons sit on the
//      Quick Apps glass; a pill stays glass and only its icon's disc lights.
//   1, Light: the control fills with the colour of the screen behind it and glows.
// White writing lies only on lenses and on the rows of names, and both are held deep enough for
// it whatever is behind (lsDarkFor), so a bright app cannot wash it out.
//
// How bright (LS_BRIGHT) and how colourful (LS_CHROMA) the screen shows and how plump the glass
// and its lenses stand (LS_PLUMP). Run as bright and colourful as his Quick Apps glass measures he
// found it "too colorful... tacky"; three plumper, richer and deeper drafts (2 to 4) he called
// "really bad" and they were removed (2026-11-12). These two he is still thinking about.
// Four drafts that stood the glass 5 to 13 dp past the card with a curved edge, in place of a
// border, were removed the same day: "all you did is... kept on increasing the thickness".
//
// Drops (a draft of the tiles' glass alone, same day): every tile, pill and key is a clear drop
// (lsDrop) in place of the darkened pillow with a white rim line (lsLens).
// Drops 2 (LS_BLEED): the same with a little more of the screen's colour: parted wider at every
// rim, a touch richer inside each drop, and richer on the slab close round whatever stands on it.
// Drops 3 (LS_BLEED 2): as far as that goes while staying as deep as Drops: each drop's own colour
// runs out onto the slab round it, rims part like a prism, and the whole slab holds more colour.
// Only colourfulness rises; every hold on brightness (under writing, at rims) is Drops' own.
internal fun liquidScreenCraftSource(kind: Int, drops: Boolean = false, bleed: Int = 0): String {
    return MATERIAL_OWN + MATERIAL_BACK + MATERIAL_SPECK +
        "const float LS_KIND = $kind.0;\nconst float LS_DROPS = ${if (drops) 1 else 0}.0;\nconst float LS_BLEED = $bleed.0;\nconst float LS_BRIGHT = 0.62;\nconst float LS_CHROMA = 1.25;\nconst float LS_PLUMP = 1.0;\n" +
        LIQUID_SCREEN_PROGRAM
}

private const val LIQUID_SCREEN_PROGRAM = """
uniform float3 uPal[7];      // Icons: disc, then the three colours its icons are written in
uniform float4 uNameRow[6];  // each row of named round keys: where its names lie (middle, half size)
uniform float4 uTile[6];     // each group that is one tile (a level, a row of writing): middle, half size
uniform float uTileR[6];     // its corner
uniform float4 uDisc[16];    // Icons: the disc under each lit control's icon: middle, radius, how far on
uniform float4 uFx;          // colour edge, rim light, thrown light, glow: each 1 as made, 0 gone
uniform float uFx5;          // how bright the screen shows through the glass: 1 as made
uniform float uFx6;          // how colourful: 1 as made
uniform float uFx7;          // thickness: how deep the rim is and how plump the lenses stand: 1 as made
uniform float uFeature;      // how strong the net of light is: 1 as made
// As Quick Apps' glass: a rim 41 dp deep.
const float LS_BEV = 0.15;
// His word on deeper 2's first shine: "all that light shine is getting to my eyes".
const float LS_SHINE = 0.55;
// How deep a lens is held for the white writing on it (c times c).
const float LS_LENS_MOST = 0.085;
const float LS_NAME_MOST = 0.055;
float lsDp(float dp) { return dp / 272.0; }
// A number for each of Drops, Drops 2 and Drops 3.
float lsB(float asDrops, float two, float three) { return LS_BLEED > 1.5 ? three : (LS_BLEED > 0.5 ? two : asDrops); }
float lsWave(float2 p) {
    if (uTouch.w <= 0.0 || uTouch.z > 4.0) return 0.0;
    float rr = length(p - uTouch.xy);
    return uTouch.w * sin((rr - uTouch.z * 0.50) * 30.0) * exp(-sq((rr - uTouch.z * 0.50) / 0.11)) * exp(-uTouch.z * 1.1);
}
float lsNet(float2 p, float t) {
    float a = spSoft(p * 2.6 + float2(t * 0.07, 0.0));
    float b = spSoft(p * 2.6 + 7.3 - float2(0.0, t * 0.06));
    return pow(sat(1.0 - abs(a - b) * 3.2), 1.6) * uFeature * LS_SHINE;
}
// What the glass shows off units from here: the blurred screen, as Quick Apps' glass shows it.
// How bright and how colourful the screen shows through (uFx5 and uFx6, each a dial). His Quick
// Apps glass, at his own dials there, measures about 1.7 times as bright as the blurred picture and
// twice as colourful; started at that, this tall panel was "too colourful"
// (2026-11-12). So it starts calm, a little above the screen's own colour, as the first captures
// he called good did, and the dials reach the rest. Whatever is brighter than a mid tone is held
// back, so the glass never turns pale over a light app.
float3 lsSeenK(float2 xy, float2 off, float kb, float kc) {
    float3 c = mix(float3(0.10), softAt(behindAt(xy, off)) * LS_BRIGHT * kb * clamp(uFx5, 0.0, 2.0), uHasBehind);
    float l = lum(c);
    c = max(float3(l) + (c - float3(l)) * LS_CHROMA * kc * clamp(uFx6, 0.0, 2.0), float3(0.0));
    c = c * 1.30 + float3(0.034, 0.046, 0.060);
    // Colour may stand at a mid tone; what is bright and grey (white icons and labels behind) is
    // held deeper, in the glass's own blue: left as it came it lay in the glass as pale grey fog.
    float l2 = lum(c);
    float vivid = sat(length(c - float3(l2)) / max(l2, 0.02) * 1.6);
    float knee = mix(0.15, 0.34, vivid);
    if (l2 > knee) {
        c *= (knee + 0.15 * (1.0 - exp(-(l2 - knee) / 0.30))) / l2;
        c = mix(c * float3(0.74, 0.92, 1.30), c, vivid);
    }
    return c;
}
float3 lsSeen(float2 xy, float2 off) { return lsSeenK(xy, off, 1.0, 1.0); }
float lsLin(float3 c) { return dot(c * c, float3(0.2126, 0.7152, 0.0722)); }
// Brought down to [most], keeping its colour.
float3 lsDarkFor(float3 c, float most) {
    float l = lsLin(c);
    return l > most ? c * sqrt(most / l) : c;
}
float lsHoldForNames(float2 p) {
    float hold = 0.0;
    for (int i = 0; i < 6; i++) {
        float4 r = uNameRow[i];
        if (r.z <= 0.0) continue;
        float2 q = abs(p - r.xy) - r.zw;
        float dist = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0);
        hold = max(hold, 1.0 - ss(0.0, lsDp(22.0), dist));
    }
    return hold;
}
// The nearest tile: how far, and which way is out of it.
float3 lsTile(float2 p) {
    float3 til = float3(FAR, 0.0, 0.0);
    for (int i = 0; i < 6; i++) {
        if (uTile[i].z <= 0.0) continue;
        float3 r = sdg(p, uTile[i], uTileR[i]);
        if (r.x < til.x) til = r;
    }
    return til;
}
// The colour the screen behind gives a control that is on: its own hue, at one strength and one
// depth whatever its brightness, so white writing reads on every one.
float3 lsGathered(float2 xy, float2 off) {
    float3 w = backWide(xy, off);
    float l = max(lum(w), 0.02);
    float3 chroma = w - float3(l);
    float cl = length(chroma);
    // Its hue at one strength; a grey or black screen gives the glass's own blue.
    float grey = 1.0 - ss(0.05, 0.22, cl / l);
    float3 dir = normalize(mix(chroma / max(cl, 0.0001), float3(-0.45, -0.10, 0.88), grey) + float3(0.00001));
    float3 c = max(float3(0.36) + dir * 0.40, float3(0.02));
    return c * sqrt(0.105 / max(lsLin(c), 0.0004));
}
// A piece of the same glass standing on the slab, [sd] from its edge with [cg] the way out of it:
// what the slab shows there drawn in at its rim, held deep for writing, lit along its far rim.
float3 lsLens(float2 xy, float2 bend, float sd, float2 cg, float bev, float tone, float3 Ld, float2 lxy, float edge, float lightAmt) {
    float thick = clamp(uFx7, 0.0, 2.0) * LS_PLUMP;
    float xx = sat(-sd / (bev * (0.55 + 0.45 * thick)));
    float dm = sqrt(max(1.0 - sq(1.0 - xx), 0.0));
    float sl = (1.0 - xx) / max(dm, 0.2);
    float2 m2 = cg * min(sl, 2.5);
    float3 c = lsSeen(xy, bend - m2 * lsDp(8.0) * edge * thick) * tone;
    // Darker only where it turns away at its near rim, full at its crown. What is off is clear
    // glass as bright as the slab round it: darker than the slab it read as a "dark greyish
    // undertone" under every control that was off (2026-11-12).
    float deep = 0.16 + 0.10 * (LS_PLUMP - 1.0) / 0.45;
    c = lsDarkFor(c, LS_LENS_MOST) * (1.0 - deep + (deep + 0.06) * dm);
    float3 nn = normalize(float3(m2 * 0.8, 1.0));
    float sp = pow(sat(dot(nn, normalize(Ld + float3(0.0, 0.0, 1.0)))), 22.0);
    float rimL = exp(-sq((xx - 0.13) / 0.15)) * sat(dot(cg, -lxy) - 0.05);
    c += float3(0.80, 0.93, 1.0) * (rimL * 0.50 + pow(1.0 - dm, 3.0) * 0.07) * lightAmt;
    c += float3(1.0) * sp * 0.30 * lightAmt;
    // a pillow's shoulder: a soft line of light just inside the rim that faces the light
    c += float3(0.86, 0.93, 1.0) * exp(-sq((xx - 0.16) / 0.12)) * sq(sat(dot(cg, lxy))) * 0.26 * lightAmt * (0.4 + 0.6 * thick);
    return c * (1.0 - 0.16 * exp(-xx / 0.06));
}
// A clear drop of water standing on the slab. No line is drawn round it: its edge is where the
// screen behind suddenly bends. Its rim shows what lies far across it, squeezed, each colour bent
// a little differently; inside, the wallpaper's colour gathers richer than on the slab; light
// pools, in that colour, along the inner rim away from the light.
// Drops 3: glass carries colour through itself. The hue of what lies across the panel from here,
// at a weight of one (c times c): worked out once a pixel, from one reading of the blurred screen
// (lsGathered's four, and a second copy of this in the program, cost the look over 2 ms a frame).
float3 lsFarHue(float2 xy, float2 bend, float2 p) {
    float3 far = backSoft(xy, bend - p * 1.7);
    float l = max(lum(far), 0.02);
    float3 chroma = far - float3(l);
    float cl = length(chroma);
    float grey = 1.0 - ss(0.05, 0.22, cl / l);
    float3 farC = max(float3(0.36) + normalize(mix(chroma / max(cl, 0.0001), float3(-0.45, -0.10, 0.88), grey) + float3(0.00001)) * 0.40, float3(0.02));
    return farC / sqrt(max(lsLin(farC), 0.0004));
}
// That hue laid into [c] by [w], as deep as [c] is.
float3 lsCarried(float3 c, float3 farHue, float w) { return mix(c, farHue * sqrt(max(lsLin(c), 0.0004)) * 1.45, w); }
float3 lsDrop(float2 xy, float3 farHue, float2 bend, float sd, float2 cg, float bev, float2 lxy, float edge, float lightAmt) {
    float thick = clamp(uFx7, 0.0, 2.0);
    float xx = sat(-sd / bev);
    float dm = sqrt(max(1.0 - sq(1.0 - xx), 0.0));
    float sl = min((1.0 - xx) / max(dm, 0.2), 3.0);
    float2 pull = -cg * sl * lsDp(24.0) * edge * thick;
    float2 off = bend + pull - lxy * lsDp(10.0) * dm;
    float kc = lsB(1.45, 1.58, 2.05);
    float3 c = lsSeenK(xy, off, 1.22, kc);
    float part = lsB(0.20, 0.32, 0.46) * (1.0 - dm) * edge;
    if (part > 0.02 * lsB(1.0, 1.0, 2.3)) {
        c.r = lsSeenK(xy, off + pull * part, 1.22, kc).r;
        c.b = lsSeenK(xy, off - pull * part, 1.22, kc).b;
    }
    // Drops 3: its rim also carries the colour from across the panel, as thick glass does.
    if (LS_BLEED > 1.5) c = lsCarried(c, farHue, (0.18 + 0.46 * exp(-sq((xx - 0.24) / 0.22))) * min(edge, 1.5));
    // White writing lies on its crown; its rim may be as bright as what it shows.
    c = mix(c, lsDarkFor(c, 0.105), ss(0.10, 0.55, xx));
    float away = sat(dot(cg, -lxy));
    float toward = sat(dot(cg, lxy));
    // Pooled light is soft and never a neon line: at 1.25 and unheld, a red or pink screen drew a
    // hot line round every pill and key.
    float band = exp(-sq((xx - 0.30) / 0.24));
    c *= 1.0 + lsB(0.55, 0.66, 0.95) * band * away * lightAmt / 0.55;
    c += float3(0.80, 0.93, 1.0) * 0.03 * band * away * lightAmt;
    c = lsDarkFor(c, 0.20);
    // A pure red or pink has little weight however bright: no channel past 0.60 either.
    c *= min(1.0, lsB(0.60, 0.60, 0.74) / max(max(c.r, c.g), max(c.b, 0.001)));
    c *= 1.0 - 0.14 * exp(-sq((xx - 0.20) / 0.22)) * toward;
    // A little gloss ("try to look a little bit shiny, but not... eye popping", 2026-11-12): one
    // soft crescent of light inside the rim that faces the light, broad and low, never a line.
    c += float3(0.86, 0.94, 1.0) * 0.135 * exp(-sq((xx - 0.34) / 0.20)) * toward * toward * lightAmt / 0.55;
    return c * (1.0 - 0.34 * exp(-xx / 0.045));
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    // The card's own size, as every other look: 5 dp past it the panel read wider than the others,
    // and its left edge, which had no shadow, "floaty" (2026-11-12). The plump edge is inside it.
    float2 hb = uHB + lsDp(2.0 * (LS_PLUMP - 1.0) / 0.45);
    float rr0 = lsDp(30.0);
    float thick = clamp(uFx7, 0.0, 2.0) * mix(1.0, LS_PLUMP, 0.5);
    float d = sdRR(p, hb, rr0);
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float2 lxy = normalize(Ld.xy);
    float2 g = gradRR(p, hb, rr0);
    float3 light = float3(0.80, 0.93, 1.0);
    float edge = clamp(uFx.x, 0.0, 2.0);
    float lightAmt = clamp(uFx.y, 0.0, 2.0) * LS_SHINE;
    float shA = clamp(uFx.z, 0.0, 2.0);
    float glowA = clamp(uFx.w, 0.0, 2.0);
    if (d > 0.0) {
        // One even shadow all round and nothing else. With a shadow falling down and to the right
        // and light thrown on that side only, the right read "heavy" and the panel "crooked", though
        // its outline measures straight (2026-11-12).
        float sh = exp(-d * 32.0) * 0.46 * min(shA, 1.5);
        return float4(float3(0.0), sh);
    }
    float e = sat(-d / (LS_BEV * (0.55 + 0.45 * thick)));
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float slope = (1.0 - e) / max(hz, 0.16);
    float2 ex = float2(0.006, 0.0);
    float2 gw = float2(lsWave(p + ex.xy) - lsWave(p - ex.xy), lsWave(p + ex.yx) - lsWave(p - ex.yx)) / 0.012;
    float3 n = normalize(float3(g * slope - gw * 0.05, 1.0));
    float2 bend = -g * slope * 0.055 * edge * thick - p * 0.07 * hz - gw * 0.012;
    // each colour bends a little differently: a thin parted edge at the rim
    float part = lsB(0.16, 0.24, 0.34) * (1.0 - hz) * edge;
$CRAFT_SCAN_SECTIONS
    float3 fil = float3(FAR, 0.0, 0.0);
    float filR = 0.0;
    for (int i = 0; i < 4; i++) {
        float3 r = sdg(p, uFill[i], uFillR[i]);
        if (r.x < fil.x) { fil = r; filR = uFillR[i]; }
    }
$CRAFT_SCAN_LIT_OUT
    float3 til = lsTile(p);
    float sd = min(btn.x, gro.x);
    float3 farHue = LS_BLEED > 1.5 ? lsFarHue(xy, bend, p) : float3(0.0);
    // The slab. Deep inside a lens it is covered: not worked out there.
    float3 col = float3(0.0);
    if (min(sd, til.x) > -lsDp(1.5)) {
        // Drops 2: close round whatever stands on it the slab shows the screen's colour richer, as
        // if each drop let a little of its colour run onto the glass.
        float nearD = max(min(sd, til.x), 0.0);
        float bleed = min(LS_BLEED, 1.0) * exp(-nearD / lsDp(lsB(11.0, 11.0, 16.0)));
        float kb = lsB(1.0, 1.0, 1.08) + 0.06 * bleed;
        float kc = lsB(1.0, 1.0, 1.70) + lsB(0.0, 0.80, 1.70) * bleed;
        float3 seen = lsSeenK(xy, bend, kb, kc);
        // Drops 3 parts no further in than Drops, however wide: each parted pixel reads the screen twice more.
        float parted = ss(0.010, 0.030, part * lsB(1.0, 1.0, 0.47));
        if (parted > 0.0) {
            seen = mix(seen, float3(lsSeenK(xy, bend * (1.0 + part), kb, kc).r, seen.g, lsSeenK(xy, bend * (1.0 - part), kb, kc).b), parted);
        }
        if (LS_BLEED > 1.5) {
            // ... and a breath of the colour from across the panel everywhere, so no part of the
            // slab is left one colour; then nothing vivid may be bright (a pure red glows loud).
            seen = lsCarried(seen, farHue, 0.26 * min(edge, 1.5));
            seen *= min(1.0, 0.86 / max(max(seen.r, seen.g), max(seen.b, 0.001)));
        }
        col = seen * (0.74 + 0.32 * hz);
        // The same edge on every side: the soft band of light just inside the rim at one strength
        // all round (it lit only the side away from the light), the broad highlight and the rim's
        // glint low, and near its edge the glass never as dark as a black screen behind it, where
        // its outline vanished and the panel seemed to pinch in.
        col += light * lsNet(p + uTilt * 0.05, t) * (0.035 + 0.11 * exp(-sq((e - 0.22) / 0.16)) * 0.6);
        col += light * 0.55 * exp(-sq((e - 0.13) / 0.09)) * 0.22 * lightAmt;
        float2 hl = (p + lxy * (hb * 0.66) - uTilt * 0.03) * float2(1.6, 3.2);
        col += float3(0.12) * exp(-dot(hl, hl) / 0.012) * lightAmt;
        col += float3(1.0) * pow(sat(dot(n, normalize(Ld + float3(0.0, 0.0, 1.0)))), 24.0) * 0.08 * lightAmt;
        col += float3(0.83, 0.97, 1.80) * max(0.10 - dot(col, float3(0.2126, 0.7152, 0.0722)), 0.0) * exp(d / lsDp(23.0));
        col *= 1.0 - 0.12 * exp(-e / 0.03);
        // Under a round key's name, deep enough for white writing (only where it is brighter).
        if (lsLin(col) > LS_NAME_MOST) {
            float hold = lsHoldForNames(p);
            if (hold > 0.0) col = mix(col, lsDarkFor(col, LS_NAME_MOST), hold);
        }
        // What stands on it darkens it just below and to the right.
        float2 pS = p - float2(lsDp(2.2), lsDp(4.0)) * LS_PLUMP;
        float3 fS = fieldAt(pS * uFieldMap.xy + uFieldMap.zw);
        float sdS = min(min(fS.g, fS.b), lsTile(pS).x);
        // Light and close: at 0.52 over 8.5 dp the shadows of neighbours met, and every row of small
        // controls sat in one dark band (part of the "dark greyish undertone", 2026-11-12).
        col *= 1.0 - min(0.26 * LS_PLUMP, 0.72) * ss(lsDp(5.5) * LS_PLUMP, -lsDp(1.0), sdS) * min(shA, 1.5);
        // Its rim: the outer 4 dp are one tone all the way round, whatever is behind (a hint of its
        // colour stays). Even with the same light on every side the sides still differed, a pink
        // glow reaching the right edge and black behind the left, and that read as crooked.
        // Drawn after the shadows of what stands on the slab, which fall down and to the right and
        // would darken the rim on those two sides only.
        float rimK = ss(lsDp(6.0), lsDp(3.6), -d);
        if (rimK > 0.0) {
            float3 lw = float3(0.2126, 0.7152, 0.0722);
            float3 rimC = mix(float3(dot(col, lw)), col, lsB(0.45, 0.62, 0.82));
            rimC *= 0.21 / max(dot(rimC, lw), 0.03);
            rimC = mix(rimC, float3(0.83, 0.97, 1.80) * 0.21, 0.40);
            rimC *= 0.80 + 0.42 * exp(-sq((-d / lsDp(4.8) - 0.5) / 0.30));
            // Drops 3 keeps most of the colour behind in its rim: a pure red at the rim's tone is a hot line.
            if (LS_BLEED > 1.5) rimC *= min(1.0, 0.86 / max(max(rimC.r, rimC.g), max(rimC.b, 0.001)));
            col = mix(col, rimC, rimK * 0.92);
        }
    }
    // A tile: a level with its number, a row of writing.
    if (til.x < lsDp(1.5)) {
        float3 lensT = LS_DROPS > 0.5
            ? lsDrop(xy, farHue, bend, til.x, til.yz, lsDp(17.0), lxy, edge, lightAmt)
            : lsLens(xy, bend, til.x, til.yz, lsDp(15.0), 1.0, Ld, lxy, edge, lightAmt);
        col = mix(col, lensT, ss(lsDp(0.5), -lsDp(0.5), til.x));
    }
    // Every control: a lens of its own.
    bool isBtn = btn.x < gro.x;
    if (sd < lsDp(1.5)) {
        float2 cg = isBtn ? btn.yz : gro.yz;
        float3 lensC = (LS_DROPS > 0.5 && isBtn)
            ? lsDrop(xy, farHue, bend, sd, cg, lsDp(14.0), lxy, edge, lightAmt)
            : lsLens(xy, bend, sd, cg, lsDp(isBtn ? 13.0 : 3.5 / LS_PLUMP), isBtn ? 1.04 : 0.82, Ld, lxy, edge, lightAmt);
        col = mix(col, lensC, ss(lsDp(0.5), -lsDp(0.5), sd));
    }
    // What is on.
    float dIn = isBtn ? max(btn.x, lit.x) : fil.x;
    float2 gIn = isBtn ? lit.yz : fil.yz;
    if (LS_KIND < 0.5) {
        // Icons. A level's fill is white light in its channel.
        float onF = ss(lsDp(0.4), -lsDp(0.4), fil.x);
        col += uPal[0] * exp(-max(fil.x, 0.0) / lsDp(5.0)) * 0.10 * glowA * step(0.0, fil.x);
        col = mix(col, uPal[0] * (0.97 - 0.07 * sat(0.5 - 0.5 * dot(fil.yz, lxy))), onF);
        // A lit control: a crisp white disc under its icon, on its own small shadow.
        if (lit.x < lsDp(6.0)) {
            float dd = FAR;
            float ds = FAR;
            float2 dc = p;
            float2 pD = p - float2(lsDp(1.1), lsDp(2.2));
            for (int i = 0; i < 16; i++) {
                float4 k = uDisc[i];
                if (k.z <= 0.0) continue;
                float r = k.z * sqrt(sat(k.w));
                float di = length(p - k.xy) - r;
                if (di < dd) { dd = di; dc = k.xy; }
                ds = min(ds, length(pD - k.xy) - r);
            }
            col *= 1.0 - 0.42 * ss(lsDp(4.0), -lsDp(1.5), ds) * min(shA, 1.5);
            col += uPal[0] * exp(-max(dd, 0.0) / lsDp(7.0)) * 0.07 * glowA * step(0.0, dd);
            float2 out2 = normalize(p - dc + float2(0.00001, 0.0));
            float away = sat(0.5 - 0.5 * dot(out2, lxy) * sat(1.0 + dd / lsDp(14.0)));
            float3 face = uPal[0] * (0.985 - 0.085 * away);
            face *= 1.0 - 0.10 * exp(-sq((dd + lsDp(0.7)) / lsDp(0.6))) * away;
            col = mix(col, face, ss(lsDp(0.45), -lsDp(0.45), dd));
        }
    } else {
        // Light: it fills with the colour of the screen behind it, deep at its edge, rising to its
        // heart, a lit rim; and that light reaches the glass round it.
        float3 gc = lsGathered(xy, bend);
        col += gc * exp(-max(dIn, 0.0) / lsDp(9.0)) * 0.55 * glowA * step(0.0, dIn);
        float onA = ss(lsDp(0.4), -lsDp(0.4), dIn);
        if (onA > 0.001) {
            float dpn = sat(-dIn / lsDp(isBtn ? 17.0 : 6.0));
            float3 litC = gc * (0.80 + 0.46 * ss(0.0, 0.6, dpn));
            float ring = exp(-sq((dIn + lsDp(0.9)) / lsDp(0.75)));
            litC += gc * 2.4 * ring * (0.35 + 0.65 * max(dot(gIn, lxy), 0.0)) * lightAmt;
            litC += light * 0.20 * exp(-sq((dpn - 0.10) / 0.10)) * sat(dot(gIn, -lxy) - 0.05) * lightAmt;
            // A thin level's line carries no writing: it can be bright.
            if (!isBtn) litC = mix(litC, gc * 2.6 + float3(0.10), 0.85 * ss(lsDp(7.0), lsDp(3.0), filR));
            col = mix(col, litC, onA);
        }
    }
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""

/**
 * What the two Liquid deep looks are told about the panel beyond the two field pictures: which
 * groups are single tiles (they stand on the glass as lenses; a group of many controls gets no
 * tray), and for Icons where the disc under each lit control's icon lies. Worked out here, a few
 * boxes a frame: a loop over every button in the program cost deeper 2 two to four milliseconds.
 */
internal object LiquidScreenShapes {
    const val TILES = 6
    const val DISCS = 16
    private const val DP = 1f / 272f

    /**
     * A group is a tile when it holds one level and nothing else, or no level and at most one
     * button (the ADB row, the battery's line). Fills [boxes] (TILES x 4) and [radii]; unused
     * places have a half width of 0. Allocates nothing.
     */
    fun tiles(shapes: CraftShapes, boxes: FloatArray, radii: FloatArray) {
        boxes.fill(0f)
        radii.fill(0f)
        var count = 0
        for (s in 0 until CRAFT_SECTIONS) {
            if (count >= TILES) break
            if (shapes.sections[s * 4 + 2] <= 0f) continue
            var sliders = 0
            for (i in 0 until CRAFT_SLIDERS) if (ColourStyleUniforms.inSection(shapes, s, shapes.grooves, i)) sliders++
            var buttons = 0
            for (i in 0 until CRAFT_BUTTONS) if (ColourStyleUniforms.inSection(shapes, s, shapes.buttons, i)) buttons++
            val tile = (sliders == 1 && buttons == 0) || (sliders == 0 && buttons <= 1)
            if (!tile) continue
            for (k in 0 until 4) boxes[count * 4 + k] = shapes.sections[s * 4 + k]
            radii[count] = shapes.sectionRadii[s]
            count++
        }
    }

    /**
     * The disc under each lit control's icon (DISCS x 4: middle, radius, how far on): a round key
     * is its own disc; a pill's icon sits in a box as tall as the pill at its left end
     * ([QuickControlBigTileFace]); a square key's icon sits a little above its middle, over its name.
     */
    fun discs(shapes: CraftShapes, out: FloatArray) {
        out.fill(0f)
        val b = shapes.buttons
        var count = 0
        for (i in 0 until CRAFT_BUTTONS) {
            if (count >= DISCS) break
            val halfWidth = b[i * 4 + 2]
            val halfHeight = b[i * 4 + 3]
            val on = shapes.buttonInfo[i * 2 + 1]
            if (halfWidth <= 0f || halfHeight <= 0f || on <= 0.01f) continue
            val least = minOf(halfWidth, halfHeight)
            val round = shapes.buttonInfo[i * 2] >= 0.85f * least && kotlin.math.abs(halfWidth - halfHeight) < 6f * DP
            val at = count * 4
            when {
                round -> {
                    out[at] = b[i * 4]
                    out[at + 1] = b[i * 4 + 1]
                    out[at + 2] = least - 1.2f * DP
                }
                halfWidth > 1.6f * halfHeight -> {
                    out[at] = b[i * 4] - halfWidth + halfHeight
                    out[at + 1] = b[i * 4 + 1]
                    out[at + 2] = halfHeight - 5f * DP
                }
                else -> {
                    out[at] = b[i * 4]
                    out[at + 1] = b[i * 4 + 1] - 6.5f * DP
                    out[at + 2] = minOf(halfWidth - 3f * DP, halfHeight - 9f * DP, 13.5f * DP).coerceAtLeast(6f * DP)
                }
            }
            out[at + 3] = on
            count++
        }
    }
}
