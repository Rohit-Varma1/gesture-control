package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences

/**
 * Quick Controls wears the Quick Apps materials in a slim form. Rohit skipped the first drafts,
 * which put the Quick Apps bodies on it unchanged ("fat and plumpy": 27 to 52 dp of rolled or
 * cushioned edge on a card packed edge to edge with controls), and marked all fourteen Build once
 * they were redrawn as flat slabs: the card's own size and 26 dp corner, an edge about 8 dp
 * deep, nothing past the card and nothing that wobbles its outline.
 */
internal object QuickControlMaterialPreference {
    const val KEY = "quick_control_material"
    const val NONE = "none"

    /** The material Quick Controls wears, or null for its own glass. Stored as the interior's name. */
    fun read(preferences: SharedPreferences): QuickAppsMaterial? = fromStorage(preferences.getString(KEY, NONE))

    fun fromStorage(value: String?): QuickAppsMaterial? =
        QuickAppsInterior.entries.firstOrNull { it.material?.wornByQuickControls == true && it.storageValue == value }?.material

    fun storageValue(material: QuickAppsMaterial?): String =
        QuickAppsInterior.entries.firstOrNull { it.material != null && it.material == material }?.storageValue ?: NONE

    /** The crafted look Quick Controls wears instead of a material, or null. Stored under the same key. */
    fun readCraft(preferences: SharedPreferences): QuickControlCraft? =
        QuickControlCraft.fromStorage(preferences.getString(KEY, NONE))

    /**
     * How black the newest crafted looks are (Moonstone, Glass keys, Abalone), 0 to 1: 1 is the
     * drafts' black plate, where only what is on shows the material. Rohit found that "too much
     * black lessens the effect", so it starts well below.
     */
    const val KEY_CRAFT_DARKNESS = "quick_control_craft_darkness_percent"
    const val DEFAULT_CRAFT_DARKNESS = 35

    /**
     * Milk glass keeps a Darkness of its own. On the three before it 0% means the least black,
     * and Rohit's phone has that at 0; on Milk glass 0% is its palest, nearly white, and he
     * marked it at 35%.
     */
    const val KEY_MILK_DARKNESS = "quick_control_craft_milk_darkness_percent"

    fun craftDarknessKey(craft: QuickControlCraft?): String =
        if (craft == QuickControlCraft.MILK_GLASS) KEY_MILK_DARKNESS else KEY_CRAFT_DARKNESS

    fun readCraftDarkness(preferences: SharedPreferences, craft: QuickControlCraft?): Float =
        preferences.getInt(craftDarknessKey(craft), DEFAULT_CRAFT_DARKNESS).coerceIn(0, 100) / 100f

    /**
     * How much of the panel colour a crafted look made in greys takes (Milk glass), 0 to 1. The
     * drafts stood at 15% when Rohit marked it.
     */
    const val KEY_CRAFT_COLOUR = "quick_control_craft_colour_percent"
    const val DEFAULT_CRAFT_COLOUR = 15

    fun readCraftColour(preferences: SharedPreferences): Float =
        preferences.getInt(KEY_CRAFT_COLOUR, DEFAULT_CRAFT_COLOUR).coerceIn(0, 100) / 100f

    /**
     * How much the controls glide in by themselves as the panel opens over a material, 0 to 100.
     * Off by default: Rohit saw the panel "come up in one stage, then expand" on every look with
     * a body of its own.
     */
    const val KEY_ENTRANCE = "quick_control_material_entrance_percent"
    const val DEFAULT_ENTRANCE = 0

    /**
     * The share of the opening cascade the panel plays in what it wears: all of it on its own
     * glass, the dial's on a material, and none on a crafted look, whose controls' bodies are
     * drawn in place by the dim layer and cannot glide with their icons.
     */
    fun entranceAmount(preferences: SharedPreferences, material: QuickAppsMaterial?, craft: QuickControlCraft?): Float =
        entranceAmount(preferences.getInt(KEY_ENTRANCE, DEFAULT_ENTRANCE), material, craft)

    fun entranceAmount(percent: Int, material: QuickAppsMaterial?, craft: QuickControlCraft?): Float = when {
        craft != null -> 0f
        material != null -> percent.coerceIn(0, 100) / 100f
        else -> 1f
    }

    /** The interior that names [material] in Quick Apps, for its display name. */
    fun interior(material: QuickAppsMaterial): QuickAppsInterior =
        QuickAppsInterior.entries.first { it.material == material }
}

// 26 dp, Quick Controls' card corner, in the materials' unit (272 dp).
private const val R = "0.0956"

/**
 * [base] (a material's Quick Apps program body) made slim. Two are written out; the rest are the
 * Quick Apps body with its sizes changed, and every change must find its text exactly once.
 * Liquid glass, Velvet, Silk, Prism block, Shadow box, Black ice and Ink in glass had slim forms
 * too until 2026-10-19, when Quick Controls stopped wearing them.
 */
internal fun slimMaterialBody(material: QuickAppsMaterial, base: String): String = when (material) {
    QuickAppsMaterial.MERCURY -> SLIM_MERCURY_AGSL
    QuickAppsMaterial.BUBBLE -> SLIM_BUBBLE_AGSL
    else -> slimEdits(material).fold(base) { body, (old, new) ->
        check(body.split(old).size == 2) { "$material: the slim form expected exactly one \"$old\"" }
        body.replace(old, new)
    }
}

internal fun slimEdits(material: QuickAppsMaterial): List<Pair<String, String>> = when (material) {
    QuickAppsMaterial.GEM -> listOf(
        // corner cuts that sit where the card's round corner would be, and slim facets
        "const float CH = 0.1;" to "const float CH = 0.056;",
        "const float BW = 0.052;" to "const float BW = 0.024;",
        // On a panel this tall the lights filled it: "too bright" (2026-10-26). About 70%, in the
        // middle and in the facets alike; the Lights dial (100%) is this.
        "aurora(p, t, rise) * 0.85 * lit" to "aurora(p, t, rise) * 0.60 * lit",
        "aurora(pm, t, rise) * (0.34 + 0.3 * sat(face)) * lit" to "aurora(pm, t, rise) * (0.25 + 0.22 * sat(face)) * lit",
    )
    QuickAppsMaterial.CLOUD -> listOf(
        // kept to the card: a soft edge only a few dp deep
        "float cloudBase(float2 p) { return sdRR(p, uHB - float2(0.04, 0.035), 0.21); }" to "float cloudBase(float2 p) { return sdRR(p, uHB - 0.012, $R); }",
        "return cloudBase(p) - puffLow(puffAt(p, t)) * 0.16 + 0.028 + (1.0 - form) * 0.09;" to "return cloudBase(p) - puffLow(puffAt(p, t)) * 0.045 + 0.008 + (1.0 - form) * 0.05;",
        "if (base > 0.3) return float4(0.0);" to "if (base > 0.1) return float4(0.0);",
        "float fine = vnoise(q3) * 0.02 + vnoise(rot(p, 0.4) * 7.5 + float2(-t * 0.045, t * 0.02)) * 0.03;" to "float fine = vnoise(q3) * 0.006 + vnoise(rot(p, 0.4) * 7.5 + float2(-t * 0.045, t * 0.02)) * 0.01;",
        "float d = base - low * 0.16 - fine + 0.05 + (1.0 - form) * 0.09;" to "float d = base - low * 0.045 - fine + 0.014 + (1.0 - form) * 0.05;",
        "float body = ss(0.03, -0.035, d);" to "float body = ss(0.012, -0.014, d);",
        "float haze = ss(0.1, -0.02, d) * 0.12;" to "float haze = ss(0.035, -0.01, d) * 0.12;",
        "float2 e = float2(0.014, 0.0);" to "float2 e = float2(0.008, 0.0);",
        "float thick = sat(-d / 0.2);" to "float thick = sat(-d / 0.1);",
        "g = gradRR(p, uHB - float2(0.04, 0.035), 0.21)" to "g = gradRR(p, uHB - 0.012, $R)",
        "puffLow(puffAt(p + e.yx, t)) - low) / e.x * 0.16;" to "puffLow(puffAt(p + e.yx, t)) - low) / e.x * 0.045;",
        "if (d > -0.34) through = sat(-cloudLow(p + L.xy * 0.13, t, form) / 0.2);" to "if (d > -0.2) through = sat(-cloudLow(p + L.xy * 0.07, t, form) / 0.1);",
        "* 0.6 * ss(-0.075, -0.005, d)" to "* 0.32 * ss(-0.03, -0.003, d)",
    )
    QuickAppsMaterial.NEBULA -> listOf(
        "float2 b = uHB + 0.004;" to "float2 b = uHB;",
        "float d = sdRR(p, b, 0.13);" to "float d = sdRR(p, b, $R);",
        "float2 g = gradRR(p, b, 0.13);" to "float2 g = gradRR(p, b, $R);",
    )
    else -> emptyList()
}

// Black mercury, slim: a flat plate with a calm skin and a thin rolled edge.
private const val SLIM_MERCURY_AGSL = """
float surf(float2 p, float t) {
    float e = sat(-sdRR(p, uHB, $R) / 0.03);
    float h = 0.018 * sqrt(1.0 - (1.0 - e) * (1.0 - e));
    h += 0.009 * sin(dot(p, float2(2.3, 1.5)) + t * 0.4) + 0.006 * sin(dot(p, float2(-3.2, 2.4)) - t * 0.33)
       + 0.003 * sin(dot(p, float2(4.9, -4.1)) + t * 0.5);
    float r = length(p - uTouch.xy);
    float a = uTouch.z;
    h += uTouch.w * 0.008 * sin(46.0 * (r - a * 0.5)) * exp(-r * 3.4) * exp(-a * 1.4) * ss(0.0, 0.08, a);
    float r2 = length(p - uThumb);
    float a2 = uSince;
    h += 0.009 * sin(30.0 * (r2 - a2 * 0.75)) * exp(-r2 * 1.5) * exp(-a2 * 1.5) * ss(0.0, 0.1, a2);
    return h;
}
float3 studio(float2 r) {
    r += uTilt * float2(0.22, 0.16);
    float3 c = float3(0.006, 0.009, 0.008) + uTint * 0.035;
    c += uTint * 0.2 * ss(0.1, 0.9, r.y);
    float3 white = mix(uTint * 2.2, float3(1.0), 0.72);
    float wide = ss(1.1, 0.5, abs(r.x + 0.1));
    c += white * wide * (exp(-sq((r.y + 0.15) / 0.07)) * 0.8 + exp(-sq((r.y + 0.5) / 0.22)) * 0.45);
    c += mix(uTint * 2.6, float3(0.8, 1.0, 0.92), 0.35) * exp(-sq((r.x - 0.24) / 0.06)) * ss(0.8, 0.2, abs(r.y)) * 0.3;
    return c;
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float d = sdRR(p, uHB, $R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 26.0) * 0.6);
    float2 e = float2(0.005, 0.0);
    float h0 = surf(p, t);
    float3 n = normalize(float3(-(surf(p + e.xy, t) - h0) / e.x, -(surf(p + e.yx, t) - h0) / e.x, 1.0));
    float3 R3 = reflect(float3(0.0, 0.0, -1.0), n);
    float3 col = studio(R3.xy / max(R3.z, 0.25));
    col += mix(uTint * 2.0, float3(1.0), 0.5) * pow(1.0 - sat(n.z), 3.0) * 0.12;
    float a = ss(0.004, -0.004, d);
    return float4(col * a, a);
}
"""

// Square bubble, slim: the soap film stretched flat on the card's outline. Its colours drift and
// shift with a tilt; nothing wobbles.
private const val SLIM_BUBBLE_AGSL = """
float3 film(float th) {
    float3 c = 0.5 + 0.5 * cos(6.2832 * (th * float3(1.0, 1.1, 1.22) + float3(0.0, 0.33, 0.67)));
    return mix(float3(dot(c, float3(0.333))), c, 0.5) * float3(1.0, 0.96, 0.9);
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float ang = atan(p.y, p.x);
    float d = sdRR(p, uHB, $R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 34.0) * 0.3);
    float rim = pow(1.0 - sat(-d / 0.07), 2.0);
    float2 g = gradRR(p, uHB, $R);
    float2 w = p * 1.6 + float2(fbm4(p * 1.3 + t * 0.05), fbm4(p * 1.3 - t * 0.04 + 5.0)) * 1.2;
    float th = fbm4(w + float2(0.0, -t * 0.035)) * 1.3 + rim * 0.8 + p.y * 0.28 + dot(uTilt, p) * 0.5
             + 0.3 * sin(ang * 2.0 + t * 0.15) + 0.16 * sin(ang * 5.0 - t * 0.1);
    float r = length(p - uTouch.xy);
    th += uTouch.w * 0.16 * sin(34.0 * (r - uTouch.z * 0.45)) * exp(-r * 4.0) * exp(-uTouch.z * 1.8);
    float3 irid = film(th);
    float3 smoke = float3(0.012, 0.02, 0.018) + uTint * 0.05;
    float3 light = irid * (0.06 + 0.32 * rim) * (0.65 + 0.35 * sat(dot(g, float2(-0.6, -0.8))));
    float hl = ss(0.6, 0.95, dot(g, float2(-0.6, -0.8))) * ss(0.045, 0.022, -d) * ss(0.006, 0.014, -d);
    float hl2 = ss(0.72, 0.97, dot(g, float2(0.64, 0.77))) * ss(0.035, 0.018, -d) * ss(0.005, 0.011, -d);
    light += float3(1.0) * (hl * 0.45 + hl2 * 0.2);
    light += mix(irid, float3(1.0), 0.55) * 0.5 * ss(0.007, 0.0015, -d);    // the film's edge
    float3 frost = softAt(xy) * 0.3 + smoke;
    float through = mix(0.84, 1.0, uHasBehind);
    float3 body = mix(smoke, frost, uHasBehind);
    float a = ss(0.003, -0.003, d);
    return float4((body * through + light) * a, through * a);
}
"""
