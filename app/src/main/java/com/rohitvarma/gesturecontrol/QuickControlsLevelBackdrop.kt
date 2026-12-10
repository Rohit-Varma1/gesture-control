package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Level backgrounds (2026-10-25): behind brightness, call volume and media, a background in that
 * slider's own colours, so the three levels pop on the tall panel. Rohit marked all six drafts
 * Build (design drafts). The colours are the colour style's
 * for that slider ([ColourStyleUniforms.fillA], [ColourStyleUniforms.fillB]); with the look's own
 * colours, the look's own colour for what is on. Nothing moves at rest: only the level changes it.
 */
internal enum class QuickControlLevelBackdrop(
    val storageValue: String,
    val displayName: String,
    val hint: String,
    /** The pass's mode (uLbMode): 0 draws nothing. */
    val mode: Int,
) {
    NONE("none", "None", "The levels as the look draws them.", 0),
    LIQUID("liquid", "Liquid level", "Each level holds coloured liquid up to its value, with a lit surface that curves up at the walls.", 1),
    SWEEP("sweep", "Sweep", "Colour sweeps in from the left to the level, ending in a soft edge of light.", 2),
    UNDERGLOW("underglow", "Underglow", "Light rises from the slider; the higher the level, the further and brighter it reaches.", 3),
    SIGNS("signs", "Signs", "A soft sign of what each level is: a sun behind brightness, rings behind call volume, a sound wave behind media. Each grows with the level.", 4),
    GLASS("glass", "Coloured glass", "Each level is deep coloured glass in its two colours with a glossy top, a little brighter the higher it is.", 5),
    RIM("rim", "Rim light", "A line of light runs round the inside of the edge as far as the level: from the bottom right, along the bottom and up the left side.", 6);

    companion object {
        fun fromStorage(value: String?): QuickControlLevelBackdrop = entries.firstOrNull { it.storageValue == value } ?: NONE
    }
}

/** What the panel wears: which background and how strongly (1 as drafted, 0 to 2). */
internal class LevelBackdropValues(val backdrop: QuickControlLevelBackdrop, val strength: Float)

internal object QuickControlLevelBackdropPreference {
    const val KEY = "quick_control_level_backdrop"
    const val KEY_STRENGTH = "quick_control_level_backdrop_strength_percent"
    const val DEFAULT_STRENGTH = 100

    fun readBackdrop(preferences: SharedPreferences): QuickControlLevelBackdrop =
        QuickControlLevelBackdrop.fromStorage(preferences.getString(KEY, null))

    fun readStrength(preferences: SharedPreferences): Int =
        preferences.getInt(KEY_STRENGTH, DEFAULT_STRENGTH).coerceIn(0, 200)

    /** What the panel wears, or null for none. */
    fun read(preferences: SharedPreferences): LevelBackdropValues? {
        val backdrop = readBackdrop(preferences)
        if (backdrop == QuickControlLevelBackdrop.NONE) return null
        return LevelBackdropValues(backdrop, readStrength(preferences) / 100f)
    }

    fun choose(preferences: SharedPreferences, backdrop: QuickControlLevelBackdrop) =
        preferences.edit { putString(KEY, backdrop.storageValue) }

    fun setStrength(preferences: SharedPreferences, percent: Int) =
        preferences.edit { putInt(KEY_STRENGTH, percent.coerceIn(0, 200)) }

    fun changed(preferences: SharedPreferences): Boolean = preferences.contains(KEY) || preferences.contains(KEY_STRENGTH)

    fun reset(preferences: SharedPreferences) = preferences.edit { remove(KEY); remove(KEY_STRENGTH) }
}

/**
 * The background's numbers for one frame, per slider: where it is drawn, its corner, the level,
 * which slider it is and what it is drawn over, and its two colours. A slider alone in a group
 * (a Numbers tile, a section of its own) gets the whole group; one that shares its group (Compact's
 * media module, a fader) gets its own channel, outside its fill. It makes nothing new per frame.
 */
internal class LevelBackdropUniforms {
    val box = FloatArray(CRAFT_SLIDERS * 4)
    /** Per slider: the region's corner, the level, which slider (0 to 2), and what it is over (0 none, 1 its group, 2 its channel). */
    val info = FloatArray(CRAFT_SLIDERS * 4)
    val a = FloatArray(CRAFT_SLIDERS * 4)
    val b = FloatArray(CRAFT_SLIDERS * 4)

    /** From [shapes], in the colour style's colours ([styled], already filled this frame) or the look's own [lookOn]. */
    fun fill(shapes: CraftShapes, styled: ColourStyleUniforms?, lookOn: Int, partnerTurn: Float = PARTNER_TURN) {
        for (i in 0 until CRAFT_SLIDERS) {
            val g = i * 4
            info.fill(0f, g, g + 4)
            val gx = shapes.grooves[g]
            val gy = shapes.grooves[g + 1]
            if (shapes.grooves[g + 2] <= 0f || gx > 50f) continue
            val section = ownSection(shapes, i)
            if (section >= 0) {
                for (k in 0 until 4) box[g + k] = shapes.sections[section * 4 + k]
                info[g] = shapes.sectionRadii[section]
                info[g + 3] = 1f
            } else {
                for (k in 0 until 4) box[g + k] = shapes.grooves[g + k]
                info[g] = shapes.grooveRadii[i]
                info[g + 3] = 2f
            }
            info[g + 1] = shapes.levels[i]
            info[g + 2] = shapes.sliderTags[i].coerceIn(0, 2).toFloat()
            val first: Int
            val second: Int
            if (styled != null) {
                first = rgbAt(styled.fillA, i * 3)
                second = rgbAt(styled.fillB, i * 3)
            } else {
                first = lookOn
                second = lookOn
            }
            put(a, g, first)
            put(b, g, if (first == second) partner(first, partnerTurn) else second)
        }
    }

    // The smallest group holding this slider and no other slider; -1 when it shares one.
    private fun ownSection(shapes: CraftShapes, slider: Int): Int {
        var best = -1
        var bestArea = Float.MAX_VALUE
        for (s in 0 until CRAFT_SECTIONS) {
            if (shapes.sections[s * 4 + 2] <= 0f) continue
            if (!ColourStyleUniforms.inSection(shapes, s, shapes.grooves, slider)) continue
            var alone = true
            for (other in 0 until CRAFT_SLIDERS) {
                if (other != slider && ColourStyleUniforms.inSection(shapes, s, shapes.grooves, other)) {
                    alone = false
                    break
                }
            }
            if (!alone) continue
            val area = shapes.sections[s * 4 + 2] * shapes.sections[s * 4 + 3]
            if (area < bestArea) {
                bestArea = area
                best = s
            }
        }
        return best
    }

    companion object {
        /** How far round the colour wheel (degrees) a one-colour slider's second colour lies, as the drafts drew it. */
        const val PARTNER_TURN = -38f

        private val hsv = FloatArray(3)

        private fun rgbAt(from: FloatArray, at: Int): Int =
            csRgb((from[at] * 255f).toInt(), (from[at + 1] * 255f).toInt(), (from[at + 2] * 255f).toInt())

        /** A one-colour slider's second colour: a deeper neighbour hue, as the drafts drew it. */
        internal fun partner(colour: Int, turn: Float = PARTNER_TURN): Int {
            csToHsv(colour, hsv)
            hsv[0] = (hsv[0] + turn + 360f) % 360f
            hsv[2] *= 0.82f
            return csFromHsv(hsv)
        }

        private fun put(into: FloatArray, at: Int, colour: Int) {
            into[at] = csRed(colour) / 255f
            into[at + 1] = csGreen(colour) / 255f
            into[at + 2] = csBlue(colour) / 255f
            into[at + 3] = 1f
        }
    }
}

/**
 * The pass, run over whatever a crafted look drew after its colour style ([CRAFT_MAIN]). Inside a
 * slider's region it lays the background under what the look drew there: the slider's channel and
 * fill and any button keep the look's own pixels, and so does the region's rim, so its bevel
 * stays. Ported from the drafts' GLSL in dp ([LB_DP] a unit). Everything here is named lb...
 */
internal const val LEVEL_BACKDROP_AGSL = """
uniform float uLbMode;
uniform float uLbAmt;
uniform float4 uLbBox[4];
uniform float4 uLbInfo[4];
uniform float4 uLbA[4];
uniform float4 uLbB[4];
uniform float4 uLbGroove[4];
const float LB_DP = 272.0;
const float LB_PI = 3.14159265;

float lbLum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
float3 lbHold(float3 c, float m) { float l = lbLum(c); return l > m ? c * (m / l) : c; }

// The background at u (0 to 1 across the region, y down), q (dp from its top left) in a region W
// by H dp; sdp how far inside its edge (dp, negative inside); the level and the fill's end.
float3 lbEffect(float3 base, float2 u, float2 q, float W, float H, float sdp, float lv, float3 A, float3 B,
        float kind, float fillEndU, float x0, float x1, float barY) {
    float on = step(0.001, lv);
    if (uLbMode < 1.5) {
        float s = 1.0 - (0.07 + 0.84 * lv);
        float sm = s - 0.035 * (exp(-q.x / 5.0) + exp(-(W - q.x) / 5.0)) * on;
        float t = sat((u.y - sm) / max(1.0 - sm, 0.05));
        float3 liq = mix(A, B, t) * 0.52 * (1.0 - 0.45 * t) * (0.78 + 0.22 * sin(LB_PI * u.x));
        float below = ss(-0.25, 0.25, (u.y - sm) * H);
        float3 c = mix(base + A * 0.07 * exp(-max(sm - u.y, 0.0) * H / 9.0) * on, base * 0.35 + lbHold(liq, 0.15), below);
        c += mix(A, float3(1.0), 0.25) * 0.26 * exp(-max(u.y - sm, 0.0) * H / 3.0) * below * on;
        c += mix(A, float3(1.0), 0.45) * 0.55 * exp(-sq((u.y - sm) * H / 0.55)) * on;
        return c;
    }
    if (uLbMode < 2.5) {
        float xs = mix(fillEndU, 1.0, ss(0.85, 1.0, lv));
        float left = ss(0.2, -0.2, (u.x - xs) * W) * ss(0.0, 0.03, lv);
        float3 f = mix(A, B, u.x) * 0.48 * (1.08 - 0.32 * u.y) + float3(0.05) * ss(0.35, 0.0, u.y);
        float3 c = mix(base, base * 0.3 + lbHold(f, 0.16), left);
        float3 e = mix(A, B, xs);
        if (lv > 0.001 && lv < 0.98) {
            float up = 0.2 + 0.8 * ss(0.1, 0.95, u.y);
            c += mix(e, float3(1.0), 0.18) * 0.42 * exp(-sq((u.x - xs) * W / 2.2)) * up;
            c += e * 0.20 * exp(-abs(u.x - xs) * W / 8.0) * up;
        }
        return c;
    }
    if (uLbMode < 3.5) {
        float dx = max(0.0, max(x0 - q.x, q.x - x1));
        float dy = barY - q.y;
        float R = 12.0 + 34.0 * lv;
        float g = exp(-max(dy, 0.0) / R) * exp(-dx / 9.0) * (dy > 0.0 ? 1.0 : exp(dy / 3.0));
        float wide = exp(-max(dy, 0.0) / (R * 1.2)) * 0.18;
        float3 col = mix(A, B, sat(dy / R));
        return base + col * (0.22 + 0.62 * lv) * (g + wide) * on;
    }
    if (uLbMode < 4.5) {
        float2 cn = float2(0.5 * W, 0.47 * H);
        if (kind < 0.5) {
            float2 r2 = q - cn;
            float r = length(r2);
            float a = atan(r2.y, r2.x);
            float core = exp(-r / (7.0 + 12.0 * lv));
            float rays = pow(0.5 + 0.5 * cos(a * 8.0), 1.6) * exp(-r / (13.0 + 30.0 * lv)) * ss(4.0, 14.0, r);
            return base + mix(A, B, sat(r / 40.0)) * (0.42 * core + 0.40 * rays) * (0.4 + 0.6 * lv);
        }
        if (kind < 1.5) {
            float2 ci = float2(0.5 * W, 0.15 * H);
            float r = length(q - ci);
            float ring = pow(0.5 + 0.5 * cos(r * 2.0 * LB_PI / 11.0), 3.0) * exp(-r / (12.0 + 36.0 * lv)) * ss(4.0, 10.0, r);
            return base + mix(A, B, sat(r / 50.0)) * (0.46 * ring + 0.16 * exp(-r / 9.0)) * (0.4 + 0.6 * lv);
        }
        float x = u.x;
        float env = sin(LB_PI * x);
        float amp = (0.03 + 0.11 * lv) * env;
        float yw = 0.50 + amp * (0.55 * sin(x * 12.1 + 0.7) + 0.3 * sin(x * 23.3 + 2.1) + 0.4 * sin(x * 5.7));
        float dd = (u.y - yw) * H;
        float3 col = mix(A, B, x);
        return base + col * (0.42 * exp(-max(dd, 0.0) / 14.0) * ss(-0.8, 0.8, dd) + 0.34 * exp(-sq(dd / 1.4))) * (0.45 + 0.55 * lv);
    }
    if (uLbMode < 5.5) {
        float t = sat(dot(u, float2(0.55, 0.45)));
        float3 c = mix(A, B, t) * 0.5 * (0.78 + 0.22 * lv) * (1.12 - 0.4 * u.y);
        c = lbHold(c, 0.15);
        c += float3(0.10) * ss(0.4, 0.05, u.y) * ss(0.0, 0.08, u.y);
        c += mix(A, float3(1.0), 0.5) * 0.28 * exp(sdp / 2.2);
        return c;
    }
    float2 r2 = q - float2(0.5 * W, 0.5 * H);
    float a = atan(r2.x, r2.y);
    float t = fract(-a / (2.0 * LB_PI) + 0.125);
    float lit = ss(0.0, 0.025, t) * ss(0.02, -0.02, t - lv) * on;
    float head = exp(-sq((t - lv) / 0.03)) * on * ss(0.0, 0.03, t);
    float edge = exp((sdp + 1.15) / 2.0);
    float inner = exp((sdp + 1.15) / 5.0);
    float3 col = mix(A, B, t);
    return base + col * (lit * (1.05 * edge + 0.22 * inner) + head * (0.7 * edge + 0.2 * inner)) + A * 0.04 * lv;
}

float4 lbBack(float4 c, float2 p) {
    if (uLbMode < 0.5 || c.a < 0.01) return c;
    float3 own = c.rgb / c.a;
    float3 col = own;
    float buttons = fieldAt(p * uFieldMap.xy + uFieldMap.zw).b;
    for (int i = 0; i < 4; i++) {
        float4 info = uLbInfo[i];
        if (info.w < 0.5) continue;
        float4 bx = uLbBox[i];
        float sd = sdRR(p - bx.xy, bx.zw, info.x);
        if (sd >= 0.0) continue;
        float4 gr = uLbGroove[i];
        float fd = sdg(p, uFill[i], uFillR[i]).x;
        // The look's own slider (its channel over a group, its fill in a channel) and buttons stay.
        float keep = info.w < 1.5 ? ss(0.0, 0.003, sdRR(p - gr.xy, gr.zw, min(gr.z, gr.w))) : ss(0.0, 0.003, fd);
        keep *= ss(0.0, 0.003, buttons);
        float rim = info.w < 1.5 ? ss(-0.0028, -0.011, sd) : ss(-0.0015, -0.0055, sd);
        float m = rim * keep;
        if (m <= 0.0) continue;
        float2 tl = bx.xy - bx.zw;
        float2 size = 2.0 * bx.zw;
        float2 u = (p - tl) / size;
        float2 q = (p - tl) * LB_DP;
        float W = size.x * LB_DP;
        float H = size.y * LB_DP;
        float4 f = uFill[i];
        float fillEndU = sat((f.x + f.z - tl.x) / size.x);
        float x0 = (f.x - f.z - tl.x) * LB_DP;
        float x1 = (f.x + f.z - tl.x) * LB_DP;
        float barY = (gr.y - tl.y) * LB_DP;
        float3 bg = lbEffect(own, u, q, W, H, sd * LB_DP, info.y, uLbA[i].rgb, uLbB[i].rgb, info.z, fillEndU, x0, x1, barY);
        col = mix(col, max(own + (bg - own) * uLbAmt, float3(0.0)), m);
    }
    return float4(min(col, float3(1.0)) * c.a, c.a);
}
"""

/**
 * Media backgrounds (2026-10-25): the group holding the media keys lit in the media slider's
 * colours, more while music plays. From design drafts Rohit
 * built Stage light, Equaliser, Coloured glass and Key halos, and skipped Sound wave and Volume fill.
 */
internal enum class QuickControlMediaBackdrop(
    val storageValue: String,
    val displayName: String,
    val hint: String,
    /** The pass's mode (uMbMode): 0 draws nothing. */
    val mode: Int,
) {
    NONE("none", "None", "The media keys as the look draws them.", 0),
    STAGE("stage", "Stage light", "A pool of light behind Play that spreads along the row, brighter while music plays.", 1),
    EQUALISER("equaliser", "Equaliser", "Soft columns of light rise behind the keys like an equaliser, held still; taller with the media volume.", 2),
    GLASS("glass", "Coloured glass", "The media keys sit on deep coloured glass in the media colours, with a glossy top.", 3),
    HALOS("halos", "Key halos", "Each key sits in its own soft ring of light, stepping through the colours; Play's is the largest.", 4);

    companion object {
        fun fromStorage(value: String?): QuickControlMediaBackdrop = entries.firstOrNull { it.storageValue == value } ?: NONE
    }
}

internal class MediaBackdropValues(val backdrop: QuickControlMediaBackdrop, val strength: Float)

internal object QuickControlMediaBackdropPreference {
    const val KEY = "quick_control_media_backdrop"
    const val KEY_STRENGTH = "quick_control_media_backdrop_strength_percent"
    const val DEFAULT_STRENGTH = 100

    fun readBackdrop(preferences: SharedPreferences): QuickControlMediaBackdrop =
        QuickControlMediaBackdrop.fromStorage(preferences.getString(KEY, null))

    fun readStrength(preferences: SharedPreferences): Int =
        preferences.getInt(KEY_STRENGTH, DEFAULT_STRENGTH).coerceIn(0, 200)

    fun read(preferences: SharedPreferences): MediaBackdropValues? {
        val backdrop = readBackdrop(preferences)
        if (backdrop == QuickControlMediaBackdrop.NONE) return null
        return MediaBackdropValues(backdrop, readStrength(preferences) / 100f)
    }

    fun choose(preferences: SharedPreferences, backdrop: QuickControlMediaBackdrop) =
        preferences.edit { putString(KEY, backdrop.storageValue) }

    fun setStrength(preferences: SharedPreferences, percent: Int) =
        preferences.edit { putInt(KEY_STRENGTH, percent.coerceIn(0, 200)) }

    fun changed(preferences: SharedPreferences): Boolean = preferences.contains(KEY) || preferences.contains(KEY_STRENGTH)

    fun reset(preferences: SharedPreferences) = preferences.edit { remove(KEY); remove(KEY_STRENGTH) }
}

/**
 * The media background's numbers for one frame: the group holding Play (the smallest), its keys
 * (Play and the keys beside it in that group, six at most), the media volume, whether music
 * plays, and the media slider's colours.
 */
internal class MediaBackdropUniforms {
    val box = FloatArray(4)
    /** The group's corner, whether music plays (0 to 1), how many keys, the media volume. */
    val info = FloatArray(4)
    /** Per key: its centre, radius, and 1 for Play. */
    val keys = FloatArray(MEDIA_KEYS * 4)
    val a = FloatArray(4)
    val b = FloatArray(4)

    /** False when the panel shows no Play inside a group. */
    fun fill(shapes: CraftShapes, styled: ColourStyleUniforms?, lookOn: Int, playing: Float, partnerTurn: Float = LevelBackdropUniforms.PARTNER_TURN): Boolean {
        val play = (0 until CRAFT_BUTTONS).firstOrNull { shapes.buttonTags[it] == QuickControlItem.MEDIA.ordinal && shapes.buttons[it * 4 + 2] > 0f }
            ?: return false
        var section = -1
        var bestArea = Float.MAX_VALUE
        for (s in 0 until CRAFT_SECTIONS) {
            if (shapes.sections[s * 4 + 2] <= 0f) continue
            if (!ColourStyleUniforms.inSection(shapes, s, shapes.buttons, play)) continue
            val area = shapes.sections[s * 4 + 2] * shapes.sections[s * 4 + 3]
            if (area < bestArea) {
                bestArea = area
                section = s
            }
        }
        if (section < 0) return false
        for (k in 0 until 4) box[k] = shapes.sections[section * 4 + k]
        info[0] = shapes.sectionRadii[section]
        info[1] = playing
        keys.fill(0f)
        var count = 0
        for (i in 0 until CRAFT_BUTTONS) {
            if (count >= MEDIA_KEYS) break
            val isPlay = i == play
            if (!isPlay && shapes.buttonTags[i] != -1) continue
            if (shapes.buttons[i * 4 + 2] <= 0f || !ColourStyleUniforms.inSection(shapes, section, shapes.buttons, i)) continue
            keys[count * 4] = shapes.buttons[i * 4]
            keys[count * 4 + 1] = shapes.buttons[i * 4 + 1]
            keys[count * 4 + 2] = minOf(shapes.buttons[i * 4 + 2], shapes.buttons[i * 4 + 3])
            keys[count * 4 + 3] = if (isPlay) 1f else 0f
            count++
        }
        info[2] = count.toFloat()
        // A group that also holds switches or a slider (Mixer's pills, Favourites' top row, Paired's
        // levels): the background lies only round the media keys, never over the rest of the group.
        if (sharesGroup(shapes, section, play)) {
            var left = Float.MAX_VALUE
            var top = Float.MAX_VALUE
            var right = -Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            for (k in 0 until count) {
                val r = keys[k * 4 + 2]
                left = minOf(left, keys[k * 4] - r)
                right = maxOf(right, keys[k * 4] + r)
                top = minOf(top, keys[k * 4 + 1] - r)
                bottom = maxOf(bottom, keys[k * 4 + 1] + r)
            }
            val pad = MEDIA_ROW_PAD_DP / MATERIAL_UNIT_DP
            val sLeft = box[0] - box[2]
            val sRight = box[0] + box[2]
            val sTop = box[1] - box[3]
            val sBottom = box[1] + box[3]
            left = maxOf(left - pad, sLeft)
            right = minOf(right + pad, sRight)
            top = maxOf(top - pad, sTop)
            bottom = minOf(bottom + pad, sBottom)
            box[0] = (left + right) / 2f
            box[1] = (top + bottom) / 2f
            box[2] = (right - left) / 2f
            box[3] = (bottom - top) / 2f
            info[0] = box[3]
        }
        val media = (0 until CRAFT_SLIDERS).firstOrNull { shapes.sliderTags[it] == CRAFT_SLIDER_MEDIA }
        info[3] = media?.let { shapes.levels[it] } ?: 0.6f
        var first = lookOn
        var second = lookOn
        if (styled != null && media != null) {
            first = csRgb((styled.fillA[media * 3] * 255f).toInt(), (styled.fillA[media * 3 + 1] * 255f).toInt(), (styled.fillA[media * 3 + 2] * 255f).toInt())
            second = csRgb((styled.fillB[media * 3] * 255f).toInt(), (styled.fillB[media * 3 + 1] * 255f).toInt(), (styled.fillB[media * 3 + 2] * 255f).toInt())
        } else if (styled != null) {
            first = csRgb((styled.a[play * 4] * 255f).toInt(), (styled.a[play * 4 + 1] * 255f).toInt(), (styled.a[play * 4 + 2] * 255f).toInt())
            second = first
        }
        putColour(a, first)
        putColour(b, if (first == second) LevelBackdropUniforms.partner(first, partnerTurn) else second)
        return true
    }

    private fun putColour(into: FloatArray, colour: Int) {
        into[0] = csRed(colour) / 255f
        into[1] = csGreen(colour) / 255f
        into[2] = csBlue(colour) / 255f
        into[3] = 1f
    }

    companion object {
        const val MEDIA_KEYS = 6
        // How far the background reaches past the media keys when it cannot take the whole group.
        const val MEDIA_ROW_PAD_DP = 6f

        /**
         * Whether Play's group also holds a switch (a button with a control's tag). Sliders don't
         * count: the pass already keeps their channels (Compact's group of sliders and media keys
         * keeps its whole-group background, as accepted).
         */
        fun sharesGroup(shapes: CraftShapes, section: Int, play: Int): Boolean {
            for (i in 0 until CRAFT_BUTTONS) {
                if (i == play || shapes.buttonTags[i] == -1 || shapes.buttons[i * 4 + 2] <= 0f) continue
                if (ColourStyleUniforms.inSection(shapes, section, shapes.buttons, i)) return true
            }
            return false
        }
    }
}

/**
 * The media background's pass, after the level backgrounds'. Inside the group holding Play it lays
 * the background under the keys: the keys, any slider and the group's rim keep the look's pixels.
 * Everything here is named mb...
 */
internal const val MEDIA_BACKDROP_AGSL = """
uniform float uMbMode;
uniform float uMbAmt;
uniform float4 uMbBox;
uniform float4 uMbInfo;
uniform float4 uMbKey[6];
uniform float4 uMbA;
uniform float4 uMbB;

float mbHash(float n) { return fract(sin(n * 12.9898) * 43758.5453); }

float3 mbEffect(float3 base, float2 u, float2 q, float W, float H, float sdp, float mv, float play,
        float3 A, float3 B, float kd, float2 pc, float pd) {
    float3 g = mix(A, B, u.x);
    if (uMbMode < 1.5) {
        float2 r = q - pc;
        float core = exp(-length(r) / (16.0 + 8.0 * play));
        float spread = exp(-length(r * float2(1.0, 2.4)) / (34.0 + 30.0 * play));
        return base + mix(A, B, sat(abs(r.x) / (W * 0.5))) * (0.55 * core + 0.50 * spread) * (0.5 + 0.5 * play);
    }
    if (uMbMode < 2.5) {
        float n = 15.0;
        float i = floor(u.x * n);
        float fx = (fract(u.x * n) - 0.5) * (W / n);
        float hh = min((0.40 + 0.55 * (0.5 + 0.5 * sin(i * 0.62 + 0.8)) * (0.65 + 0.35 * mbHash(i + 1.0))) * (0.55 + 0.45 * mv) * (0.7 + 0.3 * sin(LB_PI * (i + 0.5) / n)), 0.9);
        float top = (1.0 - hh) * H;
        float w = W / n * 0.30;
        float bar = sdRR(float2(fx, q.y) - float2(0.0, (top + H) * 0.5 + 2.0), float2(w, (H - top) * 0.5 + 2.0), w);
        float body = ss(1.2, -1.2, bar);
        float glow = exp(-max(bar, 0.0) / 3.0) * 0.5;
        float3 c = mix(A, B, sat(1.0 - u.y));
        float fade = 0.7 + 0.3 * ss(top / H - 0.05, 1.0, u.y);
        return base + c * (0.36 * body * fade + 0.16 * glow + 0.22 * exp(-sq((q.y - top - w) / 1.4)) * body) * (0.5 + 0.5 * play);
    }
    if (uMbMode < 3.5) {
        float3 c = g * 0.5 * (0.82 + 0.18 * play) * (1.12 - 0.4 * u.y);
        c = lbHold(c, 0.15);
        c += float3(0.10) * ss(0.45, 0.05, u.y) * ss(0.0, 0.1, u.y);
        c += mix(A, float3(1.0), 0.5) * 0.28 * exp(sdp / 2.2);
        return c;
    }
    float ring = exp(-max(kd, 0.0) / (3.0 + 2.0 * play)) * ss(-1.0, 0.8, kd);
    float big = exp(-max(pd, 0.0) / (6.0 + 4.0 * play));
    return base + g * (0.55 * ring * (0.5 + 0.5 * play)) + mix(A, B, 0.5) * 0.35 * big * (0.5 + 0.5 * play) + A * 0.03;
}

float4 mbBack(float4 c, float2 p) {
    if (uMbMode < 0.5 || c.a < 0.01) return c;
    float sd = sdRR(p - uMbBox.xy, uMbBox.zw, uMbInfo.x);
    if (sd >= 0.0) return c;
    float3 own = c.rgb / c.a;
    float kd = 1.0;
    float pd = 1.0;
    float2 pcU = uMbBox.xy;
    for (int i = 0; i < 6; i++) {
        float4 k = uMbKey[i];
        if (k.z <= 0.0) continue;
        float d = length(p - k.xy) - k.z;
        kd = min(kd, d);
        if (k.w > 0.5) { pd = d; pcU = k.xy; }
    }
    float keep = ss(0.0, 0.003, kd);
    // Every button keeps the look's pixels, not only the media keys: a switch in the same group is never covered.
    keep *= ss(0.0, 0.003, fieldAt(p * uFieldMap.xy + uFieldMap.zw).b);
    for (int i = 0; i < 4; i++) keep *= ss(0.0, 0.003, sdRR(p - uLbGroove[i].xy, uLbGroove[i].zw, min(uLbGroove[i].z, uLbGroove[i].w)));
    float m = ss(-0.0028, -0.011, sd) * keep;
    if (m <= 0.0) return c;
    float2 tl = uMbBox.xy - uMbBox.zw;
    float2 size = 2.0 * uMbBox.zw;
    float2 u = (p - tl) / size;
    float2 q = (p - tl) * LB_DP;
    float3 bg = mbEffect(own, u, q, size.x * LB_DP, size.y * LB_DP, sd * LB_DP, uMbInfo.w, uMbInfo.y,
        uMbA.rgb, uMbB.rgb, kd * LB_DP, (pcU - tl) * LB_DP, pd * LB_DP);
    float3 col = mix(own, max(own + (bg - own) * uMbAmt, float3(0.0)), m);
    return float4(min(col, float3(1.0)) * c.a, c.a);
}
"""
