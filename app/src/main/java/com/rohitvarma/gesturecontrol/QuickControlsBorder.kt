package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

/**
 * A border round Quick Controls' card when it wears a material or a crafted look (2026-10-11).
 * Rohit found that Deep glass "doesn't land a punch" without one, and "it's true for all". A
 * first set made of each look's own pale colour gave no separation ("light against light"), so
 * these six contrast with the plate and are each made of something else. One pass draws them
 * over whatever the look drew ([BORDER_SHARED], [MATERIAL_MAIN_BORDERED]), so every look gets
 * the same border; it is a band round the card that may reach a few dp outside it.
 */
internal enum class QuickControlBorder(val storageValue: String, val displayName: String, val hint: String) {
    CHROME("chrome", "Chrome", "A polished tube round the panel"),
    EMBER("ember", "Ember", "Dark iron with coals glowing in a groove"),
    AURORA("aurora", "Aurora", "A band of slow northern light"),
    LACQUER("lacquer", "Lacquer and brass", "A deep glossy frame with a line of brass in it"),
    ECLIPSE("eclipse", "Eclipse", "A thin dark rim with light behind the panel"),
    LIQUID_RIM("liquid_rim", "Liquid rim", "A fat rim of clear glass"),
    MARBLE("marble", "Marble", "Polished stone with soft veins running through it; choose the stone below"),
    LIGHT_PIPE("light_pipe", "Light pipe", "A frosted channel with a light running round it; choose its colour below"),
    // Round 24 (2026-10-24): Rohit marked these three Build from the border drafts drawn round his
    // own Candy paint panel, and skipped Meniscus and Diamond chamfer.
    SLAB("slab", "Slab edge", "The panel as a slab of glass with real thickness: its edge shows along the bottom and right"),
    CRYSTAL("crystal", "Cut crystal", "A bezel of smoked crystal cut in two flat facets; choose the crystal below"),
    DICHROIC("dichroic", "Dichroic", "Dichroic glass whose colour turns with the angle of its edge; choose the colours below");

    /** It shows the screen behind the panel, so the picture of it is taken as the panel opens. */
    val usesBackdrop: Boolean get() = this == LIQUID_RIM || this == SLAB || this == CRYSTAL || this == DICHROIC

    /** It throws light on the plate and on the screen outside. */
    val glows: Boolean get() = this == EMBER || this == AURORA || this == ECLIPSE || this == LIGHT_PIPE

    /** Its light drifts by itself. */
    val moves: Boolean get() = glows

    /** How far past the card it draws, in units: its band, and its glow where it has one. */
    val reach: Float
        get() = when (this) {
            ECLIPSE -> 0.17f
            // its edge face (up to 23 dp at Width 200%) and the contact shadow past it
            SLAB -> 0.16f
            EMBER, AURORA, LIGHT_PIPE -> 0.10f
            else -> 0.08f
        }

    companion object {
        fun fromStorage(value: String?): QuickControlBorder? = entries.firstOrNull { it.storageValue == value }

        /**
         * Melt's
         * edge has run: a band along the card's edge cut straight across its drips on the Pixel
         * (Rohit, 2026-10-21: "maybe I have to remove border"), so it keeps its own edge light.
         * One drop's rim is the look: a band would lie on it. So is Drop panel's (2026-10-24): its
         * thick rim of water runs 7 dp past the card and bends the screen there.
         */
        fun fits(craft: QuickControlCraft?): Boolean =
            craft != QuickControlCraft.MELT && craft != QuickControlCraft.DROP_PANEL
    }
}

internal object QuickControlBorderPreference {
    const val KEY = "quick_control_border"
    const val NONE = "none"

    fun read(preferences: SharedPreferences): QuickControlBorder? =
        QuickControlBorder.fromStorage(preferences.getString(KEY, NONE))
}

/** A border's own dials, kept for each border. */
internal object BorderTuning {
    enum class Dial(val suffix: String, val label: String, val hint: String, val range: IntRange) {
        WIDTH("width", "Width", "How thick the border is.", 50..200),
        STRENGTH("strength", "Strength", "How solid it is. 0% is no border at all.", 0..100),
        GLOW("glow", "Glow", "The light it throws on the panel and on the screen outside. 0% is none.", 0..200),
        MOTION("motion", "Motion", "How fast its light drifts. 0% holds it still.", 0..200),
        PANEL_COLOUR("panel_colour", "Panel colour", "0% is its own colours; 100% takes the panel's colour.", 0..100),
    }

    /** What reaches the program: 1 is as made; [kind] is the chosen one of [kinds]. */
    class Values(val width: Float, val strength: Float, val glow: Float, val motion: Float, val panelColour: Float, val kind: Int = 0)

    /**
     * A border's own kinds, where it has them (2026-10-16): Rohit "didn't love" the first marble,
     * "not digging yellowish specks", and asked if its type could change; and liked the light
     * pipe but asked for a light other than its yellowish one. Each reaches the program as
     * `uBorderKind`. The first is the default.
     */
    fun kinds(border: QuickControlBorder): List<Pair<String, String>> = when (border) {
        QuickControlBorder.MARBLE -> listOf(
            "Nero" to "Black stone with fine white veins",
            "Verde" to "Deep green stone with pale veins",
            "Lapis" to "Deep blue stone with silver veins",
            "Rosso" to "Dark red stone with pale veins",
            "Grigio" to "Smoky grey stone with white veins",
            "Gold vein" to "The first marble: grey-black with gold veins",
        )
        QuickControlBorder.LIGHT_PIPE -> listOf(
            "Ice" to "A cool white-blue light",
            "Warm" to "A warm amber light, as first made",
            "Mint" to "A soft green light",
            "Rose" to "A pink light",
            "Violet" to "A violet light",
            "Red" to "A deep red light",
        )
        QuickControlBorder.CRYSTAL -> listOf(
            "Violet" to "Smoked blue-violet crystal, as first made",
            "Smoke" to "Smoky grey crystal",
            "Sapphire" to "Deep blue crystal",
            "Emerald" to "Deep green crystal",
            "Amber" to "Warm amber crystal",
            "Ruby" to "Deep red crystal",
            "Champagne" to "Pale golden crystal with warm light on its facets",
            "Aquamarine" to "Clear sea-blue crystal",
            "Peridot" to "Yellow-green crystal",
            "Amethyst" to "Deep purple crystal with lilac light on its facets",
        )
        QuickControlBorder.DICHROIC -> listOf(
            "Teal and gold" to "Teal along the top, violet down the right, gold along the bottom, as first made",
            "Sunset" to "Rose along the top, purple down the right, orange along the bottom",
            "Glacier" to "Cyan along the top, blue down the right, silver-lilac along the bottom",
            "Forest" to "Green along the top, teal down the right, gold along the bottom",
            "Fire" to "Gold along the top, orange down the right, red along the bottom",
            "Aurora" to "Green along the top, violet down the right, blue along the bottom, magenta up the left",
            "Rose gold" to "Rose along the top, copper down the right, gold along the bottom, champagne up the left",
            "Midnight" to "Silver along the top, indigo down the right, navy along the bottom, plum up the left",
            "Amethyst" to "Lilac along the top, purple down the right, magenta along the bottom, indigo up the left",
        )
        else -> emptyList()
    }

    /** What its kinds are called above their chips. */
    fun kindLabel(border: QuickControlBorder): String = when (border) {
        QuickControlBorder.MARBLE -> "Stone"
        QuickControlBorder.CRYSTAL -> "Crystal"
        QuickControlBorder.DICHROIC -> "Colours"
        else -> "Light"
    }

    fun kindKey(border: QuickControlBorder): String = "quick_control_border_${border.storageValue}_kind"

    fun kind(preferences: SharedPreferences, border: QuickControlBorder): Int =
        preferences.getInt(kindKey(border), 0).coerceIn(0, maxOf(kinds(border).size - 1, 0))

    /** Only the dials that change something in [border]'s program. */
    fun dials(border: QuickControlBorder): List<Dial> = Dial.entries.filter {
        when (it) {
            Dial.GLOW -> border.glows
            Dial.MOTION -> border.moves
            else -> true
        }
    }

    fun default(border: QuickControlBorder, dial: Dial): Int = when (dial) {
        // Plain silver sat apart from the panel in the drafts; a little of its colour ties it in.
        Dial.PANEL_COLOUR -> if (border == QuickControlBorder.CHROME) 20 else 0
        else -> 100
    }

    fun key(border: QuickControlBorder, dial: Dial): String = "quick_control_border_${border.storageValue}_${dial.suffix}_percent"

    fun percent(preferences: SharedPreferences, border: QuickControlBorder, dial: Dial): Int =
        preferences.getInt(key(border, dial), default(border, dial)).coerceIn(dial.range.first, dial.range.last)

    fun values(preferences: SharedPreferences, border: QuickControlBorder): Values = Values(
        width = percent(preferences, border, Dial.WIDTH) / 100f,
        strength = percent(preferences, border, Dial.STRENGTH) / 100f,
        glow = percent(preferences, border, Dial.GLOW) / 100f,
        motion = percent(preferences, border, Dial.MOTION) / 100f,
        panelColour = percent(preferences, border, Dial.PANEL_COLOUR) / 100f,
        kind = kind(preferences, border),
    )

    fun changed(preferences: SharedPreferences, border: QuickControlBorder): Boolean =
        dials(border).any { percent(preferences, border, it) != default(border, it) } || kind(preferences, border) != 0

    fun reset(preferences: SharedPreferences, border: QuickControlBorder) {
        preferences.edit {
            dials(border).forEach { remove(key(border, it)) }
            remove(kindKey(border))
        }
    }
}

/** [border]'s dials and the way back to its defaults; [onChanged] runs after any of them moves. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun BorderTuningDials(border: QuickControlBorder, preferences: SharedPreferences, onChanged: () -> Unit) {
    // The values live in the preferences; this counts their changes so the sliders redraw.
    var changes by remember { mutableIntStateOf(0) }
    val kinds = BorderTuning.kinds(border)
    if (kinds.isNotEmpty()) {
        val chosen = remember(border, changes) { BorderTuning.kind(preferences, border) }
        androidx.compose.material3.Text(
            BorderTuning.kindLabel(border),
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        )
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        ) {
            kinds.forEachIndexed { index, (name, _) ->
                androidx.compose.material3.FilterChip(
                    selected = chosen == index,
                    onClick = {
                        preferences.edit { putInt(BorderTuning.kindKey(border), index) }
                        changes++
                        onChanged()
                    },
                    label = { androidx.compose.material3.Text(name) },
                )
            }
        }
        androidx.compose.material3.Text(
            kinds[chosen].second,
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    for (dial in BorderTuning.dials(border)) {
        val percent = remember(border, dial, changes) { BorderTuning.percent(preferences, border, dial) }
        SettingSlider(
            label = dial.label,
            valueLabel = "$percent%",
            value = percent,
            range = dial.range,
            increment = 5,
            manualEntryUnit = "%",
            hint = dial.hint,
            onValueChanged = {
                preferences.edit { putInt(BorderTuning.key(border, dial), it) }
                changes++
                onChanged()
            },
        )
    }
    RestoreDefaultsButton(name = border.displayName, changed = remember(border, changes) { BorderTuning.changed(preferences, border) }) {
        BorderTuning.reset(preferences, border)
        changes++
        onChanged()
    }
}

/** The program text a look gets when it wears [border]: after its own body, before its main. */
internal fun borderSource(border: QuickControlBorder): String = BORDER_SHARED + when (border) {
    QuickControlBorder.CHROME -> BORDER_CHROME_AGSL
    QuickControlBorder.EMBER -> BORDER_EMBER_AGSL
    QuickControlBorder.AURORA -> BORDER_AURORA_AGSL
    QuickControlBorder.LACQUER -> BORDER_LACQUER_AGSL
    QuickControlBorder.ECLIPSE -> BORDER_ECLIPSE_AGSL
    QuickControlBorder.LIQUID_RIM -> BORDER_LIQUID_RIM_AGSL
    QuickControlBorder.MARBLE -> BORDER_MARBLE_AGSL
    QuickControlBorder.LIGHT_PIPE -> BORDER_LIGHT_PIPE_AGSL
    QuickControlBorder.SLAB -> BORDER_SLAB_AGSL
    QuickControlBorder.CRYSTAL -> BORDER_CRYSTAL_AGSL
    QuickControlBorder.DICHROIC -> BORDER_DICHROIC_AGSL
}

private const val MAIN_END = "    return half4(c);\n"

/**
 * [MATERIAL_MAIN] with the border laid over the graded look. The border fades out with the
 * drawing's own edge, as the look does, and Strength takes it away altogether.
 */
internal val MATERIAL_MAIN_BORDERED: String = MATERIAL_MAIN.replace(
    MAIN_END,
    """    float4 framed = bdFrame(c, p, xy);
    c = mix(c, framed, (1.0 - ss(uFade.y * 0.72, uFade.y, far)) * uBorder.y);
$MAIN_END""",
)

// Everything here is named bd..., clear of whatever a look's own program calls its things. c is
// the look's picture at this pixel (premultiplied), p is in units from the card's centre and d
// is how far the pixel is outside the card's edge (negative inside). A border is a band from O
// outside the edge to I inside it; x runs across it, -1 on its outer side and 1 on its inner.
internal const val BORDER_SHARED = """
uniform float4 uBorder;       // width (1 as made), strength, glow, how far it takes the panel colour
uniform float uBorderTime;
const float BD_R = 0.0956;    // the card's 26 dp corner
const float BD_DP = 0.003676; // one dp
float bdLum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
// The panel colour at weight 1, a little stronger than it comes.
float3 bdTint() {
    float3 t = uTint / max(bdLum(uTint), 0.001);
    t = max(mix(float3(1.0), t, 1.9), float3(0.0));
    return t / max(bdLum(t), 0.001);
}
// One of the border's own colours, turned towards the panel colour as far as its dial says.
float3 bdOwn(float3 c) { return mix(c, bdTint() * bdLum(c), uBorder.w); }
float3 bdLamp() { return normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66)); }
// A broad bar of light lying across the panel, which slides as the phone tilts.
float bdBar(float2 p) { return exp(-sq((dot(p, normalize(float2(0.5, 1.0))) - (uTilt.y * 0.7 + uTilt.x * 0.4 - 0.05)) / 0.15)); }
// Round the panel: 0.25 at the middle of the top, 0.5 at the middle of the right side.
float bdAround(float2 p) { return atan(p.y / uHB.y, p.x / uHB.x) / 6.2832 + 0.5; }
float bdNoise(float2 p) { return 0.6 * vnoise(p) + 0.4 * vnoise(p * 2.03 + float2(17.1, 17.1)); }
float4 bdLay(float4 top, float4 under) { return top + under * (1.0 - top.a); }
// How far a band reaches inside the card and outside it, from its two widths as made (in dp) and
// the Width dial. The groups start 7.6 dp in, so past 6.5 dp inside it grows outwards instead.
float bdIn(float i) { return min(i * BD_DP * uBorder.x, 6.5 * BD_DP); }
float bdOut(float o, float i) { return o * BD_DP * uBorder.x + max(i * BD_DP * uBorder.x - 6.5 * BD_DP, 0.0); }
float bdX(float d, float o, float i) { return (-d - (i - o) * 0.5) / ((i + o) * 0.5); }
float bdOn(float x, float halfWidth) { return ss(1.0, 1.0 - 0.0013 / halfWidth, abs(x)); }
"""

// Chrome: a polished tube. Across it lie a bright shoulder on the lamp's side, a dark line and a
// second, fainter reflection, and a glint slides along it with a tilt. (The drafts' first chrome
// mirrored a sky over ground; its horizon broke into a black wedge at two corners.)
private const val BORDER_CHROME_AGSL = """
// Across the tube, from its lit shoulder (-1) to its far one (1): a bright shoulder, a dark line
// and a second, fainter reflection.
float bdChrome(float x) {
    return 0.72 * exp(-sq((x + 0.45) / 0.22)) - 0.22 * exp(-sq((x - 0.10) / 0.15)) + 0.22 * exp(-sq((x - 0.60) / 0.15));
}
float4 bdFrame(float4 c, float2 p, float2 xy) {
    float d = sdRR(p, uHB, BD_R);
    float O = bdOut(3.0, 4.5);
    float I = bdIn(4.5);
    float w = -d;
    if (d > O + 0.004 || w > I + 0.06) return c;
    float2 g = gradRR(p, uHB, BD_R);
    float lit = dot(g, normalize(bdLamp().xy));
    if (w > I) {
        // its shadow on the plate
        c.rgb *= 1.0 - 0.36 * exp(-(w - I) / 0.008) * sat(lit * 0.7 + 0.4);
        return c;
    }
    float hw = (I + O) * 0.5;
    float x = bdX(d, O, I);
    if (abs(x) >= 1.0) return c;
    float hz = sqrt(1.0 - x * x);
    // The bright shoulder is the one that faces the lamp: the outer one along the top and left, the
    // inner one along the bottom and right. Round the two corners between, one fades as the other
    // comes up (squeezing one pattern across to the other side pinched the tube there).
    float outerLit = ss(-0.35, 0.35, lit);
    float v = 0.20 + 0.30 * hz + mix(bdChrome(-x), bdChrome(x), outerLit);
    v += 0.30 * bdBar(p) * mix(exp(-sq((0.45 - x) / 0.30)), exp(-sq((x + 0.45) / 0.30)), outerLit);
    float3 m = bdOwn(clamp(v, 0.04, 1.0) * float3(0.93, 0.97, 1.04));
    // its sides turn away
    m *= 0.45 + 0.55 * ss(0.0, 0.45, hz);
    return bdLay(float4(m, 1.0) * bdOn(x, hw), c);
}
"""

// Ember: a band of dark iron with a groove down its middle and coals in the groove: dull red in
// places, bright in others, drifting slowly. Their light falls on the plate and the screen.
private const val BORDER_EMBER_AGSL = """
float4 bdFrame(float4 c, float2 p, float2 xy) {
    float d = sdRR(p, uHB, BD_R);
    float O = bdOut(2.0, 5.5);
    float I = bdIn(5.5);
    float w = -d;
    if (d > O + 0.06 || w > I + 0.07) return c;
    float2 g = gradRR(p, uHB, BD_R);
    float heat = sat(0.55 + 1.15 * (bdNoise(p * 5.0 + uBorderTime * float2(0.05, -0.03)) - 0.5) + 0.20 * dot(g, uTilt));
    float3 hot = bdOwn(mix(float3(0.80, 0.13, 0.03), float3(1.0, 0.78, 0.34), heat) * (0.40 + 0.78 * heat));
    if (d > O) return c + float4(hot * 0.15 * exp(-(d - O) / 0.010) * uBorder.z, 0.0);
    if (w > I) {
        c.rgb += hot * c.a * 0.20 * exp(-(w - I) / 0.011) * uBorder.z;
        return c;
    }
    float hw = (I + O) * 0.5;
    float x = bdX(d, O, I);
    float lit = dot(g, normalize(bdLamp().xy));
    float3 iron = float3(0.105, 0.088, 0.078) * (0.85 + 0.35 * bdBar(p));
    // its two arrises
    iron += float3(0.15) * exp(-(1.0 - abs(x)) / 0.09) * sat(-sign(x) * lit + 0.2);
    // the groove's walls
    iron *= mix(0.50, 1.0, ss(0.30, 0.52, abs(x)));
    float3 col = iron + hot * (1.15 * exp(-sq(x / 0.21)) + 0.42 * exp(-abs(x) / 0.42));
    return bdLay(float4(col, 1.0) * bdOn(x, hw), c);
}
"""

// Aurora: a band of slow northern light, green running to teal, violet and rose, drifting round
// the panel. Deep at its two edges, brightest along its middle.
private const val BORDER_AURORA_AGSL = """
float3 bdAurora(float t) {
    float3 a = float3(0.20, 0.92, 0.55);
    float3 b = float3(0.16, 0.70, 0.95);
    float3 v = float3(0.58, 0.40, 1.0);
    float3 r = float3(1.0, 0.46, 0.70);
    t = fract(t) * 4.0;
    if (t < 1.0) return mix(a, b, ss(0.0, 1.0, t));
    if (t < 2.0) return mix(b, v, ss(0.0, 1.0, t - 1.0));
    if (t < 3.0) return mix(v, r, ss(0.0, 1.0, t - 2.0));
    return mix(r, a, ss(0.0, 1.0, t - 3.0));
}
float4 bdFrame(float4 c, float2 p, float2 xy) {
    float d = sdRR(p, uHB, BD_R);
    float O = bdOut(2.5, 4.5);
    float I = bdIn(4.5);
    float w = -d;
    if (d > O + 0.07 || w > I + 0.06) return c;
    float a = bdAround(p);
    float t = a + uBorderTime * 0.025 + uTilt.x * 0.18 + uTilt.y * 0.12 + 0.12 * (bdNoise(p * 3.0 + float2(uBorderTime * 0.03)) - 0.5);
    float3 au = bdOwn(bdAurora(t));
    if (d > O) return c + float4(au * 0.11 * exp(-(d - O) / 0.012) * uBorder.z, 0.0);
    if (w > I) {
        c.rgb += au * c.a * 0.10 * exp(-(w - I) / 0.010) * uBorder.z;
        return c;
    }
    float hw = (I + O) * 0.5;
    float x = bdX(d, O, I);
    float hz = sqrt(max(1.0 - x * x, 0.0));
    float curtain = 0.62 + 0.38 * bdNoise(float2(a * 26.0 - uBorderTime * 0.10, uBorderTime * 0.05));
    float3 col = au * (0.13 + 0.92 * hz * hz * curtain) + float3(0.28) * exp(-sq(x / 0.16)) * curtain;
    return bdLay(float4(col, 1.0) * bdOn(x, hw), c);
}
"""

// Lacquer: a deep, glossy frame in the panel colour with a line of brass let into its middle.
private const val BORDER_LACQUER_AGSL = """
float4 bdFrame(float4 c, float2 p, float2 xy) {
    float d = sdRR(p, uHB, BD_R);
    float O = bdOut(3.0, 6.0);
    float I = bdIn(6.0);
    float w = -d;
    if (d > O + 0.004 || w > I + 0.07) return c;
    float2 g = gradRR(p, uHB, BD_R);
    float3 Ld = bdLamp();
    float lit = dot(g, normalize(Ld.xy));
    if (w > I) {
        c.rgb *= 1.0 - 0.40 * exp(-(w - I) / 0.010) * sat(lit * 0.7 + 0.4);
        return c;
    }
    float hw = (I + O) * 0.5;
    float x = bdX(d, O, I);
    if (abs(x) >= 1.0) return c;
    // a soft reflection lies across it
    float3 lac = (bdTint() * 0.060 + float3(0.012, 0.016, 0.014)) * (1.0 + 1.1 * bdBar(p));
    // softly rounded shoulders
    lac *= 0.70 + 0.30 * ss(0.0, 0.35, 1.0 - abs(x));
    lac += float3(0.17) * exp(-(1.0 - abs(x)) / 0.07) * sat(-sign(x) * lit + 0.15);
    float bx = x / 0.19;
    if (abs(bx) < 1.0) {
        float3 bn = normalize(float3(g * -bx, sqrt(1.0 - bx * bx) + 0.2));
        float3 brass = mix(float3(0.34, 0.23, 0.08), float3(1.0, 0.85, 0.50), sat(dot(bn, Ld) * 0.85 + 0.20));
        float3 H = normalize(Ld + float3(0.0, 0.0, 1.0));
        brass += float3(1.0, 0.95, 0.8) * pow(sat(dot(bn, H)), 30.0) * (0.35 + 0.65 * bdBar(p));
        lac = mix(lac, bdOwn(brass), ss(1.0, 0.8, abs(bx)));
    }
    return bdLay(float4(lac, 1.0) * bdOn(x, hw), c);
}
"""

// Eclipse: a thin rim of deep ink with light behind the panel: a hair of it along the rim, a
// corona spreading out over the screen (broad streamers only: fine ones read as spikes), and one
// bright bead that slides along the top as the phone tilts.
private const val BORDER_ECLIPSE_AGSL = """
float4 bdFrame(float4 c, float2 p, float2 xy) {
    float d = sdRR(p, uHB, BD_R);
    float I = bdIn(3.2);
    float w = -d;
    if (d > 0.16 || w > I + 0.004) return c;
    float2 g = gradRR(p, uHB, BD_R);
    float a = bdAround(p);
    float side = 0.70 + 0.30 * dot(g, normalize(float2(uTilt.x, uTilt.y - 0.45)));
    float rays = 0.72 + 0.28 * bdNoise(float2(a * 14.0, uBorderTime * 0.04));
    float3 lc = bdOwn(mix(float3(1.0, 0.96, 0.90), bdTint(), 0.28));
    float bead = exp(-sq((a - (0.25 + uTilt.x * 0.10)) / 0.030));
    if (d > 0.0) {
        float corona = (0.55 * exp(-d / 0.006) + 0.34 * exp(-d / 0.022) * rays + 0.10 * exp(-d / 0.07)) * side;
        return c + float4(lc * (corona + 1.3 * bead * exp(-d / 0.014)) * uBorder.z, 0.0);
    }
    float3 col = c.rgb / max(c.a, 0.001);
    float3 rim = float3(0.035, 0.04, 0.055) + bdTint() * 0.012;
    rim += lc * (0.9 * side + 1.2 * bead) * exp(-w / 0.0017) * (0.35 + 0.65 * min(uBorder.z, 1.0));
    rim += float3(0.12) * exp(-(I - w) / 0.0015);
    col = mix(col, rim, ss(I + 0.0012, I - 0.0012, w));
    return float4(col * c.a, c.a);
}
"""

// Liquid rim: a fat rim of clear glass, like the edge of the Slab cards. It shows the screen
// behind it turned over and squeezed (the blurred picture: the sharp one puts the home screen's
// icons in it as coloured specks), dark where it meets the plate, with a line of light along it.
private const val BORDER_LIQUID_RIM_AGSL = """
float4 bdFrame(float4 c, float2 p, float2 xy) {
    float d = sdRR(p, uHB, BD_R);
    float O = bdOut(4.0, 5.0);
    float I = bdIn(5.0);
    float w = -d;
    if (d > O + 0.004 || w > I + 0.05) return c;
    if (w > I) {
        c.rgb *= 1.0 - 0.24 * exp(-(w - I) / 0.007);
        return c;
    }
    float2 g = gradRR(p, uHB, BD_R);
    float3 Ld = bdLamp();
    float2 lxy = normalize(Ld.xy);
    float hw = (I + O) * 0.5;
    float x = bdX(d, O, I);
    if (abs(x) >= 1.0) return c;
    float hz = sqrt(1.0 - x * x);
    float3 n = normalize(float3(g * -x, hz + 0.08));
    // Smoked until the picture of what is behind arrives. (The drafts' picture was already dimmed
    // by the panel's backdrop; at their 1.7 the rim came out pale on the phone.)
    float3 thru = mix(float3(0.10, 0.12, 0.13), softAt(behindAt(xy, g * x * 0.060 + uTilt * 0.012)) * 0.95, uHasBehind);
    float3 gl = thru * (0.50 + 0.50 * hz) + bdOwn(bdTint()) * 0.035;
    gl *= 0.55 + 0.65 * sat(dot(n, Ld));
    // light gathered on its far side
    gl += thru * 1.2 * pow(sat(dot(-n.xy, lxy)), 1.5) * hz * 0.6;
    float3 H = normalize(Ld + float3(0.0, 0.0, 1.0));
    gl += float3(1.0) * (pow(sat(dot(n, H)), 40.0) * 1.2 + pow(sat(dot(n, H)), 5.0) * 0.16) * (0.55 + 0.45 * bdBar(p));
    // a dark line where it meets the plate and the air
    gl *= 1.0 - 0.55 * exp(-(1.0 - abs(x)) / 0.10);
    return bdLay(float4(gl, 1.0) * bdOn(x, hw), c);
}
"""

// Black marble (2026-10-16, from the third round of border drafts; Rohit marked it and Light pipe
// Build): polished grey-black stone, clouded, with soft white veins and a few of gold, a polished
// edge on both sides and the light bar lying across it. The draft's first stone was near black
// and showed only its gold veins over his dark home screen, which read as cracks.
private const val BORDER_MARBLE_AGSL = """
uniform float uBorderKind;
float4 bdFrame(float4 c, float2 p, float2 xy) {
    float d = sdRR(p, uHB, BD_R);
    float O = bdOut(3.0, 5.0);
    float I = bdIn(5.0);
    float w = -d;
    if (d > O + 0.004 || w > I + 0.06) return c;
    float2 g = gradRR(p, uHB, BD_R);
    float lit = dot(g, normalize(bdLamp().xy));
    if (w > I) {
        c.rgb *= 1.0 - 0.32 * exp(-(w - I) / 0.008) * sat(lit * 0.7 + 0.4);
        return c;
    }
    float hw = (I + O) * 0.5;
    float x = bdX(d, O, I);
    if (abs(x) >= 1.0) return c;
    // the drafts' stone, in their pixels: q = css px * 0.03
    float2 q = p * 8.16;
    float warp = fbm4(q * 1.4 + float2(3.0, 3.0));
    float vein = abs(fbm4(q + float2(warp * 1.6)) - 0.47);
    float vein2 = abs(fbm4(q * 2.3 + float2(9.0 + warp, 9.0 + warp)) - 0.47);
    float cloud = fbm4(p * 13.6 + float2(warp, warp));
    // Nero, Verde, Lapis, Rosso, Grigio, and the first gold-veined stone
    float3 lo = float3(0.035, 0.035, 0.040);
    float3 hi = float3(0.12, 0.12, 0.13);
    float3 vc = float3(0.86, 0.86, 0.88);
    float3 v2c = float3(0.55, 0.56, 0.58);
    if (uBorderKind > 0.5) { lo = float3(0.020, 0.075, 0.050); hi = float3(0.060, 0.200, 0.135); vc = float3(0.80, 0.90, 0.84); v2c = float3(0.30, 0.50, 0.40); }
    if (uBorderKind > 1.5) { lo = float3(0.025, 0.040, 0.120); hi = float3(0.070, 0.120, 0.330); vc = float3(0.82, 0.86, 0.95); v2c = float3(0.40, 0.48, 0.72); }
    if (uBorderKind > 2.5) { lo = float3(0.110, 0.020, 0.025); hi = float3(0.300, 0.060, 0.070); vc = float3(0.92, 0.82, 0.80); v2c = float3(0.62, 0.38, 0.38); }
    if (uBorderKind > 3.5) { lo = float3(0.120, 0.125, 0.135); hi = float3(0.300, 0.305, 0.320); vc = float3(0.94, 0.94, 0.95); v2c = float3(0.62, 0.63, 0.66); }
    if (uBorderKind > 4.5) { lo = float3(0.10, 0.10, 0.115); hi = float3(0.24, 0.24, 0.26); vc = float3(0.86, 0.68, 0.34); v2c = float3(0.78, 0.78, 0.80); }
    float3 st = mix(lo, hi, ss(0.33, 0.70, cloud));
    st = mix(st, v2c, (1.0 - ss(0.01, 0.06, vein2)) * 0.45);
    st = mix(st, bdOwn(vc), (1.0 - ss(0.006, 0.03, vein)) * (uBorderKind > 4.5 ? 0.60 : 0.50));
    // its polished edges, and the light bar across it
    st += float3(0.45) * exp(-(1.0 - abs(x)) / 0.16) * sat(-sign(x) * lit * 0.6 + 0.4);
    st += float3(0.20) * bdBar(p);
    return bdLay(float4(st, 1.0) * bdOn(x, hw), c);
}
"""

// Light pipe: a fine frosted channel round the edge with warm light in it. One slow pulse
// travels round the panel (a fainter one opposite), lighting the frost as it passes and throwing
// its light on the plate and the screen outside. Its colour takes the panel colour by its dial.
private const val BORDER_LIGHT_PIPE_AGSL = """
uniform float uBorderKind;
// Ice, Warm, Mint, Rose, Violet, Red
float3 bdPipeLight() {
    if (uBorderKind < 0.5) return float3(0.62, 0.84, 1.00);
    if (uBorderKind < 1.5) return float3(1.00, 0.70, 0.42);
    if (uBorderKind < 2.5) return float3(0.50, 1.00, 0.76);
    if (uBorderKind < 3.5) return float3(1.00, 0.52, 0.76);
    if (uBorderKind < 4.5) return float3(0.70, 0.55, 1.00);
    return float3(1.00, 0.30, 0.28);
}
float4 bdFrame(float4 c, float2 p, float2 xy) {
    float d = sdRR(p, uHB, BD_R);
    float O = bdOut(2.0, 4.0);
    float I = bdIn(4.0);
    float w = -d;
    if (d > O + 0.08 || w > I + 0.10) return c;
    float a = bdAround(p);
    float pos = fract(uBorderTime * 0.144);
    float d1 = abs(a - pos);
    d1 = min(d1, 1.0 - d1);
    float d2 = abs(a - fract(pos + 0.5));
    d2 = min(d2, 1.0 - d2);
    float pulse = exp(-sq(d1 / 0.075)) + 0.35 * exp(-sq(d2 / 0.062));
    float3 warm = bdOwn(bdPipeLight());
    if (d > O) return c + float4(warm * 0.55 * pulse * exp(-(d - O) / 0.026) * uBorder.z, 0.0);
    if (w > I) {
        c.rgb += warm * c.a * 0.30 * pulse * exp(-(w - I) / 0.033) * uBorder.z;
        return c;
    }
    float hw = (I + O) * 0.5;
    float x = bdX(d, O, I);
    if (abs(x) >= 1.0) return c;
    float tube = sqrt(max(1.0 - x * x, 0.0));
    float3 frost = float3(0.80, 0.85, 0.92) * (0.10 + 0.06 * bdNoise(p * 326.0));
    float3 col = frost + warm * (0.18 + 1.25 * pulse * min(uBorder.z, 2.0)) * (0.35 + 0.65 * tube);
    col += float3(1.0) * 0.30 * exp(-(1.0 - abs(x)) / 0.12);
    float al = (0.55 + 0.45 * tube + 0.30 * pulse) * bdOn(x, hw);
    return bdLay(float4(col * al, min(al, 1.0)), c);
}
"""

// What the round-24 glass borders share. A pixel's own edge over a pixel or so, in units. And the
// look itself at q (units from the card's centre), graded as the frame grades it: a glass edge or
// facet shows the panel a few dp further in, which the frame's own pixel c cannot. It runs the
// look's scene() again, only for the pixels of a thin band.
private const val BORDER_GLASS_SHARED = """
float bdAa(float s) { return sat(0.5 - s / 0.00142); }
float3 bdLookAt(float2 q) {
    float4 s = scene(q, uC + q / uHB * uHalf);
    float3 own = s.rgb / max(s.a, 0.001);
    float grey = dot(own, float3(0.2126, 0.7152, 0.0722));
    return max(mix(float3(grey), own, uGrade.x), float3(0.0));
}
// The screen behind, blurred, at off units from this pixel: smoked until its picture arrives.
float3 bdBehind(float2 xy, float2 off) { return mix(float3(0.10, 0.11, 0.13), softAt(behindAt(xy, off)), uHasBehind); }
"""

// Slab edge (round 24, 2026-10-24): the panel becomes a slab of glass with real thickness, seen a
// little from the upper left. Its edge face shows along the bottom and right outside the card: the
// panel's own colour and the screen squeezed into the glass, deeper and bluer, a crisp bright line
// along its front, darkening towards its back, and a short contact shadow where the back meets the
// screen. The top and left get only a thin polished line. As drafted: the back sits 6.5 dp right
// and 9.5 dp down from the front; Width scales that depth.
private const val BORDER_SLAB_AGSL = BORDER_GLASS_SHARED + """
float4 bdFrame(float4 c, float2 p, float2 xy) {
    float d = sdRR(p, uHB, BD_R);
    float I = bdIn(1.5);
    float2 V = float2(6.5, 9.5) * bdOut(1.0, 0.0);
    float lenV = length(V);
    // (its soft shadow is under 1% by 16 dp past the back)
    if (d > lenV + 0.06 || -d > I + 0.004) return c;
    float2 L2 = normalize(bdLamp().xy);
    // The card swept along V is the slab's outline; tHit is how far back along it this point's
    // wall lies, from the front edge (0) to the back (1).
    float sw = d;
    float tHit = -1.0;
    float prev = d;
    float tMin = 0.0;
    for (int i = 1; i <= 28; i++) {
        float t = float(i) / 28.0;
        float dd = sdRR(p - V * t, uHB, BD_R);
        if (dd < sw) { sw = dd; tMin = t; }
        if (dd <= 0.0 && tHit < 0.0) {
            float t0 = float(i - 1) / 28.0;
            tHit = t0 + (t - t0) * prev / max(prev - dd, 0.0000004);
        }
        prev = dd;
    }
    float outside = 1.0 - bdAa(d);
    // a short contact shadow where the back of the slab meets the screen, and a soft one past it
    float sb = sdRR(p - V, uHB, BD_R);
    float contact = 0.45 * exp(-max(sw, 0.0) / (1.6 * BD_DP)) * ss(-2.0 * BD_DP, 3.0 * BD_DP, sb) * ss(0.0, 2.0 * BD_DP, 3.0 * BD_DP - sb);
    float soft = 0.25 * exp(-max(sw, 0.0) / (4.5 * BD_DP)) * ss(0.0, 6.0 * BD_DP, d);
    c = bdLay(float4(0.0, 0.0, 0.0, (1.0 - (1.0 - contact) * (1.0 - soft)) * outside), c);
    if (sw < 1.5 * BD_DP && d > -1.5 * BD_DP) {
        float t = tHit < 0.0 ? tMin : sat(tHit);
        float2 q = p - V * t;
        float2 n = gradRR(q, uHB, BD_R);
        // what the glass edge shows: the panel's own colour, and the screen squeezed in
        float3 plate = bdLookAt(q - n * 9.0 * BD_DP);
        float3 scr = bdBehind(xy, q + n * (2.0 + t * 16.0) * BD_DP - p);
        float3 face = plate * 0.55 + scr * 0.30;
        // thick glass reads deeper and bluer
        face = max(mix(float3(bdLum(face)), face, 1.4), float3(0.0)) * bdOwn(float3(0.78, 0.86, 1.12));
        float ny = sat(n.y);
        float td = t * lenV / BD_DP;
        float bk = (1.0 - t) * lenV / BD_DP;
        // light inside the glass fades towards the back; the bottom wall is seen more face-on
        face *= mix(1.55, 0.32, pow(t, 0.75));
        face *= 0.70 + 0.30 * ny;
        face += float3(1.0, 0.98, 1.0) * exp(-td / 0.42) * 0.85;
        face += float3(0.75, 0.82, 1.0) * exp(-td / 1.8) * 0.16;
        face += float3(0.85, 0.90, 1.0) * exp(-sq((t - 0.38) / 0.10)) * 0.10 * (0.4 + 0.6 * ny);
        face += float3(0.90, 0.92, 1.0) * exp(-bk / 0.40) * 0.10;
        // a dark hairline where its back edge meets the screen
        face *= 1.0 - 0.5 * ss(0.9 * BD_DP, 0.0, -sw) * ss(0.85, 1.0, t);
        c = bdLay(float4(face, 1.0) * (bdAa(sw) * outside), c);
    }
    // the top face is the panel: a thin polished line round it, stronger towards the light
    if (d < 0.0) {
        float lit = max(dot(gradRR(p, uHB, BD_R), L2), 0.0);
        float arris = exp(-sq((d / BD_DP + 0.55) / 0.5));
        c.rgb += float3(1.0, 0.98, 1.0) * arris * (0.12 + 0.55 * lit * lit) * c.a;
    }
    return c;
}
"""

// Cut crystal (round 24, 2026-10-24): a bezel of dark smoked crystal cut in two flat facets, 3.4 dp
// outside the card's edge and 4.3 dp inside it, meeting at a ridge. Facets facing the light are
// bright and those facing away dark, so light and shade swap facet by facet round the panel, with
// one soft highlight at the upper-left corner. The outer facet shows the screen behind bent, the
// inner one the panel itself a little further in; a soft shadow falls past it on the far sides.
private const val BORDER_CRYSTAL_AGSL = BORDER_GLASS_SHARED + """
uniform float uBorderKind;
// Violet, Smoke, Sapphire, Emerald, Amber, Ruby, then Champagne, Aquamarine, Peridot, Amethyst
// (2026-10-24): the crystal, and the light its lit facets catch.
float3 bdCrystal() {
    if (uBorderKind < 0.5) return float3(0.115, 0.105, 0.27);
    if (uBorderKind < 1.5) return float3(0.11, 0.11, 0.12);
    if (uBorderKind < 2.5) return float3(0.04, 0.09, 0.30);
    if (uBorderKind < 3.5) return float3(0.03, 0.17, 0.11);
    if (uBorderKind < 4.5) return float3(0.26, 0.14, 0.03);
    if (uBorderKind < 5.5) return float3(0.25, 0.04, 0.08);
    if (uBorderKind < 6.5) return float3(0.22, 0.17, 0.09);
    if (uBorderKind < 7.5) return float3(0.04, 0.17, 0.22);
    if (uBorderKind < 8.5) return float3(0.11, 0.17, 0.03);
    return float3(0.19, 0.05, 0.25);
}
float3 bdCrystalLit() {
    if (uBorderKind < 0.5) return float3(0.74, 0.74, 0.92);
    if (uBorderKind < 1.5) return float3(0.80, 0.80, 0.83);
    if (uBorderKind < 2.5) return float3(0.62, 0.76, 0.98);
    if (uBorderKind < 3.5) return float3(0.62, 0.92, 0.76);
    if (uBorderKind < 4.5) return float3(0.98, 0.82, 0.56);
    if (uBorderKind < 5.5) return float3(0.98, 0.64, 0.70);
    if (uBorderKind < 6.5) return float3(0.98, 0.90, 0.72);
    if (uBorderKind < 7.5) return float3(0.70, 0.94, 0.98);
    if (uBorderKind < 8.5) return float3(0.84, 0.96, 0.56);
    return float3(0.88, 0.68, 0.98);
}
float4 bdFrame(float4 c, float2 p, float2 xy) {
    float d = sdRR(p, uHB, BD_R);
    float O = bdOut(3.4, 4.3);
    float I = bdIn(4.3);
    if (d > O + 0.03 || -d > I + 0.004) return c;
    float2 n = gradRR(p, uHB, BD_R);
    float lit = dot(n, normalize(bdLamp().xy));
    // the ridge where the two facets meet, at the middle of the band
    float ridge = (O - I) * 0.5;
    // a soft shadow past the bezel on the sides away from the light
    float shade = 0.4 * exp(-max(d - O, 0.0) / (2.0 * BD_DP)) * ss(O - 0.5 * BD_DP, O + 0.5 * BD_DP, d) * ss(-0.2, 0.6, -lit);
    c = bdLay(float4(0.0, 0.0, 0.0, shade), c);
    float outerM = bdAa(d - O) * bdAa(ridge - d);
    float innerM = bdAa(d - ridge) * bdAa(-I - d);
    float m = outerM + innerM;
    if (m < 0.001) return c;
    float3 glass = bdOwn(bdCrystal());
    float3 litC = bdOwn(bdCrystalLit());
    // the outer facet tips outwards, the inner one inwards
    float fo = lit;
    float fi = -lit;
    float corner = exp(-sq(acos(clamp(lit, -1.0, 1.0)) / 0.42));
    float3 seenO = bdBehind(xy, n * (7.0 + 4.0 * fo) * BD_DP);
    float3 seenI = bdLookAt(p - n * (9.0 + 3.0 * fi) * BD_DP);
    float ko = ss(-0.55, 0.95, fo);
    float ki = ss(-0.55, 0.95, fi);
    float3 outer = glass * (0.45 + 1.1 * ko) + seenO * (0.16 + 0.22 * ko);
    outer = mix(outer, litC + seenO * 0.25, pow(max(fo, 0.0), 1.3) * 0.72);
    outer += float3(0.92, 0.90, 1.0) * corner * 0.18;
    float3 inner = glass * (0.45 + 1.1 * ki) + seenI * (0.16 + 0.18 * ki);
    inner = mix(inner, litC * 0.9 + seenI * 0.25, pow(max(fi, 0.0), 1.3) * 0.60);
    // within a flat facet the light is even; a hair of fall-off towards its edges keeps it glassy
    float uo = (d - ridge) / max(O - ridge, 0.0001);
    float ui = (ridge - d) / max(I + ridge, 0.0001);
    outer *= 0.92 + 0.08 * ss(1.0, 0.3, uo);
    inner *= 0.92 + 0.08 * ss(1.0, 0.3, ui);
    float3 b = (outer * outerM + inner * innerM) / max(m, 0.0001);
    // crisp lines: the ridge, the outer edge on the lit sides, a dark seam where it meets the panel
    float3 line = min(litC * 1.15, float3(1.0));
    b += line * exp(-sq((d - ridge) / (0.32 * BD_DP))) * (0.10 + 0.22 * abs(lit));
    b += line * exp(-sq((d - O + 0.35 * BD_DP) / (0.32 * BD_DP))) * 0.35 * max(lit, 0.0);
    b *= 1.0 - 0.55 * exp(-sq((d + I - 0.3 * BD_DP) / (0.35 * BD_DP)));
    return bdLay(float4(b, 1.0) * min(m, 1.0), c);
}
"""

// Dichroic (round 24, 2026-10-24): a rounded band of dichroic glass, 3.6 dp outside the card's
// edge and 2 dp inside, whose colour comes from the angle of its edge: as made teal along the top,
// violet down the right, gold along the bottom and blue-violet up the left, changing only round the
// corners, where the glass also reflects the next colour round. Deep jewel tones, glossy, a soft
// white highlight on the edges facing the light, the screen faintly through it, its own edges
// darker so it stands apart from the panel and the screen.
private const val BORDER_DICHROIC_AGSL = BORDER_GLASS_SHARED + """
uniform float uBorderKind;
// Its colour along the top, the right side, the bottom and the left, by the edge's direction n:
// Teal and gold, Sunset, Glacier, Forest, Fire, then Aurora, Rose gold, Midnight, Amethyst (2026-10-24).
float3 bdTone(float2 n) {
    float3 t = float3(0.03, 0.37, 0.41);
    float3 r = float3(0.31, 0.10, 0.54);
    float3 b = float3(0.56, 0.36, 0.09);
    float3 l = float3(0.12, 0.20, 0.52);
    if (uBorderKind > 0.5) { t = float3(0.50, 0.10, 0.32); r = float3(0.32, 0.10, 0.50); b = float3(0.62, 0.28, 0.06); l = float3(0.45, 0.06, 0.12); }
    if (uBorderKind > 1.5) { t = float3(0.10, 0.42, 0.55); r = float3(0.10, 0.18, 0.55); b = float3(0.40, 0.38, 0.55); l = float3(0.04, 0.36, 0.38); }
    if (uBorderKind > 2.5) { t = float3(0.10, 0.42, 0.18); r = float3(0.03, 0.33, 0.36); b = float3(0.52, 0.40, 0.08); l = float3(0.30, 0.34, 0.06); }
    if (uBorderKind > 3.5) { t = float3(0.62, 0.42, 0.06); r = float3(0.62, 0.22, 0.04); b = float3(0.52, 0.05, 0.06); l = float3(0.42, 0.06, 0.30); }
    if (uBorderKind > 4.5) { t = float3(0.10, 0.50, 0.30); r = float3(0.36, 0.12, 0.58); b = float3(0.10, 0.22, 0.60); l = float3(0.48, 0.10, 0.42); }
    if (uBorderKind > 5.5) { t = float3(0.62, 0.32, 0.32); r = float3(0.58, 0.28, 0.12); b = float3(0.62, 0.46, 0.18); l = float3(0.52, 0.38, 0.30); }
    if (uBorderKind > 6.5) { t = float3(0.52, 0.56, 0.66); r = float3(0.20, 0.14, 0.48); b = float3(0.06, 0.10, 0.36); l = float3(0.30, 0.12, 0.38); }
    if (uBorderKind > 7.5) { t = float3(0.52, 0.36, 0.70); r = float3(0.36, 0.10, 0.52); b = float3(0.52, 0.10, 0.40); l = float3(0.20, 0.12, 0.50); }
    float wt = sq(max(-n.y, 0.0));
    float wr = sq(max(n.x, 0.0));
    float wb = sq(max(n.y, 0.0));
    float wl = sq(max(-n.x, 0.0));
    return bdOwn((t * wt + r * wr + b * wb + l * wl) / max(wt + wr + wb + wl, 0.0001));
}
float4 bdFrame(float4 c, float2 p, float2 xy) {
    float d = sdRR(p, uHB, BD_R);
    float O = bdOut(3.6, 2.0);
    float I = bdIn(2.0);
    if (d > O + 0.025 || -d > I + 0.004) return c;
    float2 n = gradRR(p, uHB, BD_R);
    float3 Ld = bdLamp();
    float lit = dot(n, normalize(Ld.xy));
    // a soft shadow past it on the sides away from the light
    float shade = 0.35 * exp(-max(d - O, 0.0) / (1.8 * BD_DP)) * ss(O - 0.4 * BD_DP, O + 0.4 * BD_DP, d) * ss(-0.2, 0.7, -lit);
    c = bdLay(float4(0.0, 0.0, 0.0, shade), c);
    float m = bdAa(d - O) * bdAa(-I - d);
    if (m < 0.001) return c;
    // across the band from its inner edge (0) to its outer one (1), a rounded bead of glass
    float u = sat((d + I) / (I + O));
    float s = 2.0 * u - 1.0;
    float h = sqrt(max(1.0 - s * s, 0.0));
    float3 N = normalize(float3(n * s, h + 0.05));
    float3 base = bdTone(n);
    // at grazing angles near both edges the glass reflects the next colour round
    float2 n2 = float2(n.x * 0.766 - n.y * 0.643, n.x * 0.643 + n.y * 0.766);
    base = mix(base, bdTone(n2) * 1.15, pow(1.0 - h, 1.6) * 0.55);
    float diff = 0.45 + 0.75 * max(dot(N, Ld), 0.0);
    float3 col = base * diff * 1.25 + softAt(behindAt(xy, n * s * 6.0 * BD_DP)) * uHasBehind * 0.14;
    col += float3(1.0, 0.99, 0.97) * pow(max(dot(N, normalize(Ld + float3(0.0, 0.0, 1.0))), 0.0), 46.0) * 0.55;
    col += float3(0.95, 0.96, 1.0) * pow(max(dot(N, Ld), 0.0), 9.0) * 0.10;
    // its own edges read darker, so the band stands apart from the panel and the screen
    col *= 0.55 + 0.45 * ss(0.0, 0.16, u) * ss(1.0, 0.84, u);
    return bdLay(float4(col, 1.0) * m, c);
}
"""
