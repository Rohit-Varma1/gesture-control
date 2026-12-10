package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.sin

/**
 * Visual Recents' card looks with a body (2026-10-10): Moonstone, Glass blocks, Shadow box,
 * Labradorite and Floating, the five of six live drafts Rohit marked Build (he skipped Abalone),
 * and six glass looks in Slab's direction he asked for next ([isGlass]). Where Slab and Frost
 * are a still pane of glass behind the card, these answer the phone's tilt.
 *
 * As with the glass looks, nothing is drawn past the card's own edge (the pages clip there) and
 * the preview is never bent: it is only moved or drawn a little smaller, whole.
 *
 * A card is drawn in up to three passes, all from the code here, which the Settings previews
 * share: the pane behind the name and preview ([drawBodyPane]), and, inside the preview's own
 * clip, something under the picture and something over it ([drawBodyPreviewLayer]). The picture
 * itself stays the overlay's; [contentShift] and [floorShift] say where it rides.
 *
 * The programs work in the drafts' pixels (the Pixel's, 2.625 to a dp) so their numbers are the
 * drafts' numbers, and reach other screens through `uDp`.
 */
internal object BodyCards {
    fun isBody(look: RecentsCardLook): Boolean = when (look) {
        RecentsCardLook.CLASSIC, RecentsCardLook.SLAB, RecentsCardLook.FROST -> false
        else -> true
    }

    /**
     * The glass looks in Slab's direction (2026-10-10, later the same day). Rohit found the
     * first five's black "too much", said "basically love my slab" and marked all six glass
     * drafts Build: clear glass that shows the blurred screen through it, nothing black.
     */
    fun isGlass(look: RecentsCardLook): Boolean = when (look) {
        RecentsCardLook.LIQUID_SLAB, RecentsCardLook.TINTED_SLAB, RecentsCardLook.EDGE_LIT,
        RecentsCardLook.PRISM_BEVEL, RecentsCardLook.DOUBLE_PANE, RecentsCardLook.AURORA_GLASS,
        RecentsCardLook.GLOW_SLAB, RecentsCardLook.HALO, RecentsCardLook.LAMP,
        RecentsCardLook.HORIZON, RecentsCardLook.POOL, RecentsCardLook.RAIN,
        RecentsCardLook.AURA, RecentsCardLook.ISLAND,
        RecentsCardLook.ISLAND_ATOLL, RecentsCardLook.ISLAND_LIT,
        -> true
        else -> false
    }

    /**
     * Edge-lit's family (2026-10-11): Rohit runs Edge-lit and called it the minimum standard
     * ("look how pretty it is"), after having two flat paper looks removed as ugly. Of five
     * drafts shown beside it he marked these three Build and skipped Pebble and Skylight, then
     * asked for the next round to leave the lit glass behind. They have a Glow dial: how bright
     * the app's light is (it reaches the programs as uDark, which a glass look has no other use for).
     */
    fun hasGlow(look: RecentsCardLook): Boolean = feature(look) != null

    /**
     * A look's own dial, as its name and hint (100% is as made; it reaches the program as
     * uDark). Every new look names one: "whatever you think user can see or want more of or
     * less of, let's make it configurable even for future creations".
     */
    fun feature(look: RecentsCardLook): Pair<String, String>? = when (look) {
        RecentsCardLook.GLOW_SLAB, RecentsCardLook.HALO, RecentsCardLook.LAMP ->
            "Glow" to "How bright the app's light is in the glass. 100% is as it was made; at 0% the glass is clear."
        RecentsCardLook.HORIZON -> "Air" to "How bright the band of air and the sun on the world's edge are. 100% is as it was made; at 0% the edge is dark."
        RecentsCardLook.POOL -> "Light" to "How bright the net of sunlight on the pool's floor is. 100% is as it was made; at 0% the water is plain."
        RecentsCardLook.RAIN -> "Rain" to "How many drops stand on the pane. 100% is as it was made; at 0% it is only misted."
        RecentsCardLook.AURA -> "Glow" to "How bright the icon's colours are behind the glass. 100% is as it was made; at 0% the glass is dark and clear."
        RecentsCardLook.JEWEL_CASE -> "Sheen" to "How strongly the velvet catches the light in the app's colour. 100% is as it was made; at 0% it is plain dark velvet."
        RecentsCardLook.ISLAND_ATOLL -> "Glow" to "How bright the app's light is in the gap between the pill and the glass below, and on their rims. 100% is as it was made; at 0% the glass is clear."
        RecentsCardLook.ISLAND_LIT -> "Glow" to "How brightly the pill is lit from inside, and the line of light round the picture. 100% is as it was made; at 0% the glass is clear."
        RecentsCardLook.ISLAND -> "Glow" to "How strongly the app's colour lights the glass's rim and the neck under the name. 100% is as it was made; at 0% the glass is clear."
        else -> null
    }

    /** Where a look's dial is kept: each look its own. The first three share the one they shipped with. */
    fun featureKey(look: RecentsCardLook): String = when (look) {
        RecentsCardLook.GLOW_SLAB, RecentsCardLook.HALO, RecentsCardLook.LAMP -> GestureControlPreferences.KEY_RECENTS_CARD_GLOW
        else -> "visual_recents_card_${look.preferenceValue}_amount_percent"
    }

    /** Its glass takes the app's own colour, from the app's icon. */
    fun usesAppColour(look: RecentsCardLook): Boolean =
        look == RecentsCardLook.TINTED_SLAB || look == RecentsCardLook.EDGE_LIT || hasGlow(look)

    /** Where a card's name and preview sit in its pane, and its corners, in dp. */
    class Metrics(val side: Float, val top: Float, val bottom: Float, val paneCorner: Float, val previewCorner: Float)

    private val PLAIN = Metrics(side = 7f, top = 0f, bottom = 7f, paneCorner = 19.8f, previewCorner = 13.7f)
    // The top of a block, and a floating card, stand in from the card's own outline, and the
    // preview in from that; the name sits a little lower so the card keeps its height.
    private val BLOCK = Metrics(side = 11.3f, top = 5.3f, bottom = 12.3f, paneCorner = 19.8f, previewCorner = 11.4f)
    private val FLOAT = Metrics(side = 10.6f, top = 5f, bottom = 12f, paneCorner = 19.8f, previewCorner = 11.4f)

    fun metrics(look: RecentsCardLook): Metrics = when (look) {
        RecentsCardLook.GLASS_BLOCKS -> BLOCK
        RecentsCardLook.FLOATING -> FLOAT
        else -> PLAIN
    }

    private const val DRAFT_DENSITY = 2.625f
    // In the drafts' pixels: how far a block's top stands in from its foot, the room a floating
    // card keeps for its slide and shadow, and how deep the shadow box's floor lies.
    private const val BLOCK_INSET = 17f
    private const val FLOAT_ROOM = 17f
    private const val BOX_DEPTH = 21f

    /** The shadow box draws its picture this much smaller, as the floor of the box. */
    const val FLOOR_SCALE = 0.93f

    /** How high a floating card hovers (about 0.4 low to 1.1 high): each its own, bobbing slowly. */
    fun floatHeight(seed: Float, seconds: Float): Float = 0.45f + 0.55f * seed + 0.08f * sin(seconds * 0.5f + seed * 20f)

    /**
     * How far the name and preview ride with the tilt, in pixels: on a glass block's top face,
     * which slides inside the block's foot, or with a floating card. The programs move their
     * panes by the same rule.
     */
    fun contentShift(look: RecentsCardLook, tiltX: Float, tiltY: Float, seed: Float, seconds: Float, density: Float): Offset {
        val px = density / DRAFT_DENSITY
        return when (look) {
            RecentsCardLook.GLASS_BLOCKS -> Offset(
                (tiltX * 0.9f).coerceIn(-1f, 1f) * BLOCK_INSET * 0.8f * px,
                (tiltY * 0.7f - 0.35f).coerceIn(-1f, 1f) * BLOCK_INSET * 0.8f * px,
            )
            RecentsCardLook.FLOATING -> {
                val reach = FLOAT_ROOM * 0.62f * floatHeight(seed, seconds) * px
                Offset(tiltX.coerceIn(-1f, 1f) * reach, (tiltY * 0.8f).coerceIn(-1f, 1f) * reach)
            }
            else -> Offset.Zero
        }
    }

    /** How far the shadow box's floor (its picture) has slid behind the frame, in pixels. */
    fun floorShift(tiltX: Float, tiltY: Float, density: Float): Offset {
        val reach = BOX_DEPTH * 0.75f * density / DRAFT_DENSITY
        return Offset((tiltX * 0.9f).coerceIn(-1f, 1f) * reach, (tiltY * 0.7f).coerceIn(-1f, 1f) * reach)
    }

    /** Where a preview laid out at [laidOut] is really drawn this frame. */
    fun shownPreview(look: RecentsCardLook, laidOut: Rect, tiltX: Float, tiltY: Float, seed: Float, seconds: Float, density: Float): Rect =
        when (look) {
            RecentsCardLook.SHADOW_BOX -> {
                val centre = laidOut.center + floorShift(tiltX, tiltY, density)
                val halfWidth = laidOut.width * FLOOR_SCALE / 2f
                val halfHeight = laidOut.height * FLOOR_SCALE / 2f
                Rect(centre.x - halfWidth, centre.y - halfHeight, centre.x + halfWidth, centre.y + halfHeight)
            }
            else -> laidOut.translate(contentShift(look, tiltX, tiltY, seed, seconds, density))
        }

    /** A card's own number from 0 to 1, the same every time for the same task. */
    fun seedOf(taskId: Int): Float = ((taskId.toLong() * 2654435761L) and 0xFFFFL).toInt() / 65536f

    /** It has a Darkness dial: how black its frame or stone is. */
    fun hasDarkness(look: RecentsCardLook): Boolean =
        look == RecentsCardLook.SHADOW_BOX || look == RecentsCardLook.LABRADORITE

    /** Whether [look] draws something inside the preview's clip, under or over the picture. */
    fun hasPreviewLayer(look: RecentsCardLook, under: Boolean): Boolean = when (look) {
        RecentsCardLook.SHADOW_BOX -> true
        RecentsCardLook.MOONSTONE, RecentsCardLook.LABRADORITE, RecentsCardLook.GLASS_BLOCKS -> !under
        else -> false
    }

    private val panePrograms = HashMap<RecentsCardLook, RuntimeShader?>()
    private var previewProgram: RuntimeShader? = null
    private var previewProgramTried = false

    /** One program for every card in [look]: each card sets its own numbers just before it draws. */
    fun paneProgram(look: RecentsCardLook): RuntimeShader? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !isBody(look)) return null
        return panePrograms.getOrPut(look) { runCatching { RuntimeShader(paneSource(look)) }.getOrNull() }
    }

    fun previewProgram(): RuntimeShader? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        if (!previewProgramTried) {
            previewProgramTried = true
            previewProgram = runCatching { RuntimeShader(previewSource()) }.getOrNull()
        }
        return previewProgram
    }

    internal fun paneSource(look: RecentsCardLook): String = BODY_PRELUDE + SHOWPIECE_NOISE + BODY_SHARED + when (look) {
        RecentsCardLook.MOONSTONE -> MOONSTONE_PANE
        RecentsCardLook.GLASS_BLOCKS -> BLOCK_PANE
        RecentsCardLook.SHADOW_BOX -> BOX_PANE
        RecentsCardLook.LABRADORITE -> LABRADORITE_PANE
        RecentsCardLook.FLOATING -> FLOAT_PANE
        RecentsCardLook.LIQUID_SLAB -> GLASS_SHARED + LIQUID_PANE
        RecentsCardLook.TINTED_SLAB -> GLASS_SHARED + TINTED_PANE
        RecentsCardLook.EDGE_LIT -> GLASS_SHARED + EDGE_LIT_PANE
        RecentsCardLook.PRISM_BEVEL -> GLASS_SHARED + PRISM_PANE
        RecentsCardLook.DOUBLE_PANE -> GLASS_SHARED + DOUBLE_PANE_PANE
        RecentsCardLook.AURORA_GLASS -> GLASS_SHARED + AURORA_PANE
        RecentsCardLook.GLOW_SLAB -> GLASS_SHARED + GLOW_SLAB_PANE
        RecentsCardLook.HALO -> GLASS_SHARED + HALO_PANE
        RecentsCardLook.LAMP -> GLASS_SHARED + LAMP_PANE
        RecentsCardLook.HORIZON -> GLASS_SHARED + SCENE_SHARED + HORIZON_PANE
        RecentsCardLook.POOL -> GLASS_SHARED + SCENE_SHARED + POOL_PANE
        RecentsCardLook.RAIN -> GLASS_SHARED + SCENE_SHARED + RAIN_PANE
        RecentsCardLook.AURA -> GLASS_SHARED + AURA_PANE
        RecentsCardLook.JEWEL_CASE -> GLASS_SHARED + JEWEL_PANE
        RecentsCardLook.ISLAND -> GLASS_SHARED + islandPane(0)
        RecentsCardLook.ISLAND_ATOLL -> GLASS_SHARED + islandPane(2)
        RecentsCardLook.ISLAND_LIT -> GLASS_SHARED + islandPane(3)
        else -> error("$look has no body")
    }

    internal fun previewSource(): String = BODY_PRELUDE + SHOWPIECE_NOISE + BODY_SHARED + PREVIEW_LAYER

    private const val BODY_PRELUDE = """
uniform shader back;
uniform float2 uBackScale;
uniform float uHasBack;
uniform float2 uScreenOrigin;   // where this drawing's top left is on the screen
uniform float2 uScreenSize;
uniform float2 uSize;
uniform float uDp;
uniform float uTime;
uniform float uSince;           // seconds since Visual Recents opened
uniform float2 uTilt;
uniform float3 uTint;
uniform float4 uPrev;           // the preview as laid out in this card: its centre and half size
uniform float uPrevR;
uniform float uSeed;
uniform float uPress;
uniform float uDark;            // 1: the drafts' black frame and stone; 0: as light as they go
uniform float3 uApp;            // the app's own colour, from its icon
uniform float4 uName;           // the icon and name as laid out in this card: their centre and half size (Island)
"""

    private const val BODY_SHARED = """
const float CARD_R = 52.0;
float sat(float x) { return clamp(x, 0.0, 1.0); }
float sq(float x) { return x * x; }
// Runs from 0 at a to 1 at b, whichever is the bigger.
float ss(float a, float b, float x) {
    float t = sat((x - a) / (b - a));
    return t * t * (3.0 - 2.0 * t);
}
float ease(float x) { x = sat(x); return 1.0 - pow(1.0 - x, 3.0); }
float sdRR(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}
// Which way is out of a rounded box.
float2 gradRR(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    float2 s = float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
    float2 m = max(q, float2(0.0));
    float l = length(m);
    float2 g = l > 0.00001 ? m / l : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    return g * s;
}
float fbm2(float2 p) { return 0.6 * vnoise(p) + 0.4 * vnoise(p * 2.03 + 17.1); }
// This point on the whole screen, in the drafts' unit (714 of their pixels) from its middle:
// what lies across the whole grid (a band of light, the stone's layers) is placed by it.
float2 onScreen(float2 p) { return (uScreenOrigin + p - uScreenSize * 0.5) / (714.0 * uDp / 2.625); }
// The blurred screen behind Visual Recents, as dim as the drafts had it.
float3 behind(float2 p) {
    if (uHasBack < 0.5) return float3(0.045, 0.05, 0.062);
    float2 s = clamp(uScreenOrigin + p, float2(0.0), uScreenSize);
    return float3(back.eval(s * uBackScale).rgb) * 0.62;
}
float3 lightOver() { return normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66)); }
float2 lightAcross() { return normalize(float2(-0.5, -0.72) + uTilt * 0.35); }
// A stone's face dips to the window the preview sits in, and the window's far lip catches light.
float3 windowIn(float3 stone, float2 p, float px, float3 Ld) {
    float2 pq = (p - uPrev.xy) / px;
    float2 ph = uPrev.zw / px;
    float pr = min(uPrevR / px, min(ph.x, ph.y));
    float dp = sdRR(pq, ph, pr);
    stone *= 1.0 - 0.45 * exp(-max(dp, 0.0) / 5.0);
    stone += float3(0.8, 0.9, 1.0) * 0.12 * exp(-max(dp, 0.0) / 2.2) * sat(dot(gradRR(pq, ph, pr), -Ld.xy) + 0.15);
    return stone;
}
"""

    // Moonstone: a tablet of polished stone. One band of soft light lies across the whole grid
    // and glides from card to card as the phone tilts; it sweeps in as Visual Recents opens.
    private const val MOONSTONE_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float2 sp = onScreen(p);
    float3 Ld = lightOver();
    float e = sat(-d / 13.0);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float3 n = normalize(float3(gradRR(q, hb, r) * (1.0 - e) / max(hz, 0.22), 1.0));
    float3 body = mix(uTint * 0.26, float3(0.026, 0.056, 0.125), 0.66);
    float3 stone = body * (0.55 + 1.15 * sat(dot(n, Ld)));
    float2 a = normalize(float2(0.82, 0.57));
    float x = dot(sp, a) + (uTilt.x * a.x + uTilt.y * a.y) * 0.9 - (1.0 - ease(uSince / 1.6)) * 1.6
        + 0.09 * (fbm2(sp * 1.4 + uTime * 0.03) - 0.5);
    x = (fract(x / 1.9 + 0.5) - 0.5) * 1.9;
    float band = exp(-sq(x / 0.22)) + 0.2 * exp(-sq((x - 0.5) / 0.12));
    float3 sheen = mix(uTint * 2.6, float3(0.30, 0.56, 1.0), 0.68);
    stone += sheen * (band * 0.55 + uPress * 0.25) * ss(0.0, 0.6, e) * (0.75 + 0.25 * fbm2(sp * 2.6 + 7.0));
    float3 H = normalize(Ld + float3(0.0, 0.0, 1.0));
    float nh = sat(dot(n, H));
    stone += float3(0.8, 0.9, 1.0) * (pow(nh, 40.0) * 0.30 + pow(nh, 6.0) * 0.04);
    stone *= mix(0.5, 1.0, ss(0.0, 0.5, e));
    stone = windowIn(stone, p, px, Ld) * (1.0 - 0.12 * uPress);
    float cover = sat(-d * px);
    return half4(half3(stone * cover), cover);
}
"""

    // Glass blocks: a thick block of smoked glass seen a little from the side. Its foot is the
    // card's own outline; its top face is smaller and slides inside that outline as the phone
    // tilts, so one wall widens as the other narrows. The name and preview ride on the top.
    private const val BLOCK_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float S = min(17.0, min(hb.x, hb.y) * 0.3);
    float2 slide = clamp(float2(uTilt.x * 0.9, uTilt.y * 0.7 - 0.35), float2(-1.0), float2(1.0)) * S * 0.8;
    float2 lxy = lightAcross();
    float2 tq = q - slide;
    float rTop = max(r - S * 0.5, 0.0);
    float dTop = sdRR(tq, hb - S, rTop);
    float3 white = float3(0.92, 1.0, 0.97);
    float3 smoke = uTint * 0.05 + 0.012;
    // the top face: smoked glass over the screen behind, a soft light sliding across it
    float3 face = behind(p) * 0.42 + smoke;
    face += float3(0.9, 1.0, 0.96) * 0.05 * exp(-sq((dot(onScreen(p), normalize(float2(0.5, 1.0))) - (0.1 + uTilt.y * 0.9 + uTilt.x * 0.5)) / 0.22));
    face += white * exp(-max(-dTop, 0.0) / 1.6) * (0.05 + 0.45 * sat(dot(gradRR(tq, hb - S, rTop), lxy)));
    // the walls: clearer glass, lit where they face the light, darker towards the foot
    float down = sat(dTop / (S * 1.8));
    float2 gFoot = gradRR(q, hb, r);
    float3 wall = (behind(p + gFoot * 10.0 * px) * 0.95 + smoke * 1.5) * (0.55 + 0.75 * sat(dot(gFoot, lxy) * 0.6 + 0.45)) * mix(1.1, 0.55, down);
    wall += white * 0.30 * exp(-max(dTop, 0.0) / 1.4);
    wall += white * 0.10 * exp(-max(-d, 0.0) / 1.4);
    float3 block = mix(wall, face, ss(0.86, -0.86, dTop)) * (1.0 - 0.12 * uPress);
    float cover = sat(-d * px);
    return half4(half3(block * cover), cover);
}
"""

    // Shadow box: the card is a dark frame with a shallow box in it. The opening is where the
    // preview is laid out; what is inside it (walls, the floor's picture, the glass over it) is
    // drawn in the preview's own clip.
    private const val BOX_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float2 lxy = lightAcross();
    float3 edge = float3(0.85, 0.95, 1.0);
    // black lacquer in the drafts; set lighter it is smoked glass, the screen behind showing
    float3 frame = mix(uTint * 0.06 + float3(0.020, 0.022, 0.026), behind(p) * 0.78 + uTint * 0.08 + 0.03, 1.0 - uDark);
    float2 g = gradRR(q, hb, r);
    frame *= 0.75 + 0.5 * sat(dot(g, lxy) * exp(-max(-d, 0.0) / 6.0) + 0.5);
    frame += edge * 0.16 * exp(-max(-d, 0.0) / 1.5) * sat(dot(g, lxy));
    float2 pq = (p - uPrev.xy) / px;
    float2 ph = uPrev.zw / px;
    float dp = sdRR(pq, ph, min(uPrevR / px, min(ph.x, ph.y)));
    frame += edge * 0.12 * exp(-max(dp, 0.0) / 1.6);                  // the opening's lip
    frame *= 1.0 - 0.12 * uPress;
    float cover = sat(-d * px);
    return half4(half3(frame * cover), cover);
}
"""

    // Labradorite: dark stone that flashes from inside. Its layers lie at a slowly changing
    // angle across the whole grid, with straight breaks where one crystal meets the next; where
    // they lie right for the tilt they flash blue, sea green, then gold at the flash's edge.
    private const val LABRADORITE_PANE = """
float lie(float2 p) {
    float o = fbm2(p * 0.9 + 3.0) + 0.16 * fbm2(p * 2.4 + 11.0);
    o += 0.22 * ss(-0.012, 0.012, dot(p, normalize(float2(0.55, 1.0))) - 0.2);
    o -= 0.18 * ss(-0.012, 0.012, dot(p, normalize(float2(1.0, -0.35))) + 0.3);
    o += 0.14 * ss(-0.012, 0.012, dot(p, normalize(float2(-0.7, 1.0))) + 0.55);
    return o;
}
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float2 sp = onScreen(p);
    float3 Ld = lightOver();
    float e = sat(-d / 13.0);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float3 n = normalize(float3(gradRR(q, hb, r) * (1.0 - e) / max(hz, 0.22), 1.0));
    // nearly black in the drafts; set lighter it is a grey-blue stone
    float3 base = mix(float3(0.022, 0.026, 0.030) + uTint * 0.02, float3(0.085, 0.105, 0.125) + uTint * 0.06, 1.0 - uDark);
    float3 stone = base * (0.7 + 0.5 * fbm2(sp * 3.0 + 2.0)) * (0.6 + 0.9 * sat(dot(n, Ld)));
    float o = lie(sp);
    float angle = (o - 0.66) * 3.4 + uTilt.x * 1.2 + uTilt.y * 0.85 + (1.0 - ease(uSince / 1.6)) * 1.2 + uPress * 0.3
        + 0.04 * sin(uTime * 0.3);
    float lobe = exp(-sq(angle / 0.44));
    float lines = 0.90 + 0.10 * sin(dot(sp, float2(0.5, 1.0)) * 150.0 + o * 30.0);     // the fine layers themselves
    float3 flash = mix(float3(0.03, 0.22, 0.85), float3(0.04, 0.62, 0.78), ss(0.10, 0.42, abs(angle)));
    flash = mix(flash, float3(0.85, 0.62, 0.20), ss(0.38, 0.62, abs(angle)));
    stone += flash * lobe * 0.80 * lines * ss(0.0, 0.6, e);
    float3 H = normalize(Ld + float3(0.0, 0.0, 1.0));
    float nh = sat(dot(n, H));
    stone += float3(0.85, 0.92, 1.0) * (pow(nh, 40.0) * 0.28 + pow(nh, 6.0) * 0.035);
    stone *= mix(0.5, 1.0, ss(0.0, 0.5, e));
    stone = windowIn(stone, p, px, Ld) * (1.0 - 0.12 * uPress);
    float cover = sat(-d * px);
    return half4(half3(stone * cover), cover);
}
"""

    // Floating: a dark glass card hovering over the screen. It draws a little inside the card's
    // own outline, over its own soft shadow, and slides as the phone tilts: further the higher
    // it hovers, and each card hovers at its own height.
    private const val FLOAT_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float M = min(17.0, min(hb.x, hb.y) * 0.3);
    float high = 0.45 + 0.55 * uSeed + 0.08 * sin(uTime * 0.5 + uSeed * 20.0);
    float2 slide = clamp(float2(uTilt.x, uTilt.y * 0.8), float2(-1.0), float2(1.0)) * M * 0.62 * high;
    float2 lxy = lightAcross();
    float2 cq = q - slide;
    float rCard = max(r - M * 0.5, 0.0);
    float dCard = sdRR(cq, hb - M, rCard);
    // its shadow, away from the light: softer and further the higher it hovers
    float dSh = sdRR(q + slide * 0.35 + lxy * M * 0.5 * high, hb - M, rCard);
    float shade = (1.0 - ss(-M * 0.25 * high, M * (0.25 + 0.5 * high), dSh)) * 0.55;
    float3 pane = behind(p) * 0.40 + uTint * 0.06 + 0.014;
    pane += float3(0.9, 1.0, 0.96) * 0.05 * exp(-sq((dot(onScreen(p), normalize(float2(0.5, 1.0))) - (0.1 + uTilt.y * 0.9 + uTilt.x * 0.5)) / 0.22));
    pane += float3(0.92, 1.0, 0.97) * exp(-max(-dCard, 0.0) / 1.5) * (0.06 + 0.42 * sat(dot(gradRR(cq, hb - M, rCard), lxy)));
    pane *= 1.0 - 0.12 * uPress;
    float on = ss(1.4, -1.4, dCard);
    float cover = sat(-d * px);
    return half4(half3(pane * on * cover), mix(shade, 1.0, on) * cover);
}
"""

    // What the glass looks share. Each ends with glassOut: the fine dark seam the preview sits
    // behind, the press, and the card's own edge.
    private const val GLASS_SHARED = """
// Clear glass over the blurred screen: lifted a little, so a card is never a black patch.
float3 clearGlass(float2 p) { return behind(p) * 0.98 + float3(0.040, 0.050, 0.060); }
float2 glassLight() { return normalize(float2(-0.5, -0.72) + uTilt * 0.6); }
// The app's colour held deep, as panels wear an app's colour: never pale, never neon.
float3 appDeep() { float l = dot(uApp, float3(0.3, 0.55, 0.15)); return uApp * (0.34 / max(l, 0.12)); }
half4 glassOut(float3 glass, float2 p, float px, float d) {
    float2 pq = (p - uPrev.xy) / px;
    float2 ph = uPrev.zw / px;
    float dp = sdRR(pq, ph, min(uPrevR / px, min(ph.x, ph.y)));
    glass *= 1.0 - 0.35 * exp(-max(dp, 0.0) / 3.0);
    glass *= 1.0 - 0.12 * uPress;
    float cover = sat(-d * px);
    return half4(half3(glass * cover), cover);
}
"""

    // Liquid slab: Slab with a fat liquid rim. The edge is a rounded lens that bends and
    // magnifies the screen behind and splits it into a hint of colour; a bright arc slides round
    // it as the phone tilts, and light gathers just inside the rim on the far side.
    private const val LIQUID_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float W = min(34.0, min(hb.x, hb.y) * 0.5);
    float2 g = gradRR(q, hb, r);
    float e = sat(-d / W);
    float c = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float steep = (e <= 0.0 || e >= 1.0) ? 0.0 : (1.0 - e) / max(c, 0.08);
    float3 n = normalize(float3(g * steep * 0.85, 1.0));
    float rim = 1.0 - ss(0.0, 1.0, e);                               // 1 at the edge, 0 on the flat
    // what is behind, pulled inward through the lens: each colour a little differently
    float2 off = -g * rim * rim * 46.0 * px;
    float3 seen = float3(behind(p + off * 1.12).r, behind(p + off).g, behind(p + off * 0.88).b);
    float3 glass = mix(clearGlass(p), seen * 1.35 + float3(0.045, 0.055, 0.065), rim);
    float2 lxy = glassLight();
    float3 H = normalize(float3(lxy * 0.75, 0.8));
    glass += float3(1.0) * pow(sat(dot(n, H)), 26.0) * 0.85 * rim;   // the arc of light on the near side
    glass += float3(0.9, 0.97, 1.0) * 0.28 * exp(-sq((-d - W * 0.78) / (W * 0.16))) * sat(dot(g, -lxy));   // light gathered inside the far rim
    glass += float3(1.0) * 0.20 * exp(-max(-d, 0.0) / 1.6);
    glass *= 1.0 - 0.16 * exp(-sq((-d - W) / (W * 0.22)));           // where the lens meets the flat
    return glassOut(glass, p, px, d);
}
"""

    // Tinted slab: the card's glass is dyed its own app's colour, deep, and deeper still where
    // the glass is thick at the bevel. One soft band of light crosses all the cards.
    private const val TINTED_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float3 dye = appDeep();
    float2 g = gradRR(q, hb, r);
    float e = -d;
    float kk = sat(1.0 - e / 24.0);
    float3 through = behind(p - g * kk * kk * 26.0 * px);
    float3 body = (through * 0.62 + 0.02) * mix(float3(1.0), dye * 2.5, 0.62) + dye * 0.16;   // the screen behind, seen through coloured glass
    float3 thick = (through * 0.5 + 0.02) * dye * 2.9 + dye * 0.34;                           // the bevel: more glass, more colour
    float3 glass = mix(body, thick, kk);
    float facing = max(dot(g, glassLight()), 0.0);
    glass += mix(float3(1.0), dye * 2.4, 0.45) * (facing * facing * kk * 0.42 + ss(3.7, 0.0, e) * (0.10 + 0.26 * facing));
    float band = exp(-sq((dot(onScreen(p), normalize(float2(0.5, 1.0))) - (0.1 + uTilt.y * 1.0 + uTilt.x * 0.6)) / 0.2));
    glass += mix(float3(1.0), dye * 2.2, 0.5) * 0.07 * band;
    return glassOut(glass, p, px, d);
}
"""

    // Edge-lit: a clear pane whose edge glows softly in the app's colour, like acrylic lit from
    // inside its rim. The glow gathers on the side the phone tilts towards and a little of it
    // bleeds into the pane. A soft glow, never a neon line.
    private const val EDGE_LIT_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float3 dye = appDeep();
    float3 lit = mix(dye * 2.7, float3(1.0), 0.16);
    float2 g = gradRR(q, hb, r);
    float e = -d;
    float3 glass = clearGlass(p);
    float toward = 0.42 + 0.58 * sat(dot(g, glassLight()) * 0.9 + 0.35);
    float breathe = 0.92 + 0.08 * sin(uTime * 0.7 + uSeed * 16.0);
    glass += lit * exp(-e / 3.4) * 0.42 * toward * breathe;          // the lit edge itself
    glass += lit * exp(-e / 20.0) * 0.30 * toward;                   // its glow in the glass
    glass += dye * exp(-e / 70.0) * 0.30;                            // and what bleeds into the pane
    glass += dye * 0.05;
    return glassOut(glass, p, px, d);
}
"""

    // Glow slab: Slab's thick glass with Edge-lit's light inside it. The bevel bends the screen
    // behind and is filled with the app's light; the side tilted towards takes a white gloss, the
    // far side lights along the line where bevel meets pane, and deep in the pane the lit rim
    // shows again, sliding as the phone tilts. Its light swings further than Edge-lit's.
    private const val GLOW_SLAB_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float glow = uDark;
    float3 dye = appDeep();
    float3 lit = mix(dye * 2.7, float3(1.0), 0.16) * glow;
    float2 g = gradRR(q, hb, r);
    float e = -d;
    float B = min(34.0, min(hb.x, hb.y) * 0.5);
    float kk = sat(1.0 - e / B);
    float bevel = kk * kk;
    float2 lxy = normalize(float2(-0.35, -0.6) + uTilt * 1.1);
    float face = dot(g, lxy);
    float toward = 0.45 + 0.55 * sat(face * 0.9 + 0.35);
    float3 glass = mix(clearGlass(p), behind(p - g * bevel * 44.0 * px) * 0.98 * 1.18 + float3(0.04, 0.05, 0.06), kk);
    glass *= 1.0 - 0.22 * kk * sat(-face + 0.1);                     // the far bevel is in its own shade
    float2 slide = clamp(uTilt, float2(-1.0), float2(1.0)) * 19.0;
    float dB = sdRR(q + slide, hb - 30.0, max(r - 16.0, 4.0));
    glass += dye * glow * exp(-abs(dB) / 9.0) * 0.36 * (1.0 - kk);  // the rim again, deep in the pane
    glass += lit * kk * (0.16 + 0.40 * bevel) * toward;              // light filling the bevel
    glass += lit * exp(-e / 3.0) * 0.36 * toward;                    // the lit edge
    glass += lit * exp(-sq((e - B) / 3.6)) * 0.24 * (0.35 + 0.65 * sat(-face + 0.3));
    glass += dye * glow * (exp(-e / 80.0) * 0.24 + 0.05);
    glass += float3(1.0, 0.98, 0.95) * sq(sat(face)) * kk * 0.34;    // gloss on the near bevel
    return glassOut(glass, p, px, d);
}
"""

    // Halo: clear glass with a lamp in the app's colour behind the preview. Its light blooms out
    // from the preview's edge into the glass, strongest in the name's row, and the card's own rim
    // catches what reaches it. The lamp is deep, so it slides behind the preview as the phone
    // tilts. No dark seam round the preview: that edge is where the light comes from.
    private const val HALO_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float glow = uDark;
    float3 dye = appDeep();
    float3 lit = mix(dye * 2.7, float3(1.0), 0.16) * glow;
    float2 g = gradRR(q, hb, r);
    float e = -d;
    float face = dot(g, lightAcross());
    float kk = sat(1.0 - e / 12.0);
    float3 glass = mix(clearGlass(p), behind(p - g * kk * kk * 14.0 * px) * 0.98 * 1.1 + 0.05, kk * 0.8);
    float2 pq = (p - uPrev.xy) / px;
    float2 ph = uPrev.zw / px;
    float pr = min(uPrevR / px, min(ph.x, ph.y));
    float2 sl = clamp(float2(uTilt.x, uTilt.y * 0.8), float2(-1.0), float2(1.0)) * 20.0;
    float dl = max(sdRR(pq + sl, ph - 10.0, pr), 0.0);
    float broad = exp(-dl / 46.0);
    float hot = exp(-dl / 12.0);
    glass += lit * broad * 0.44;
    glass += mix(lit, float3(glow), 0.12) * hot * 0.26;
    glass += lit * exp(-e / 2.6) * (0.18 + 0.45 * broad) * (0.6 + 0.4 * sat(face + 0.3));
    glass += float3(0.10) * exp(-e / 1.5) * sat(face);
    glass += dye * glow * 0.04;
    glass *= 1.0 - 0.12 * uPress;
    float cover = sat(-d * px);
    return half4(half3(glass * cover), cover);
}
"""

    // Lamp: the app's icon is the lamp. Its light pools in the glass round the icon and runs out
    // along the name's row; the far rim catches it from inside. The beam swings as the phone
    // tilts. The icon sits where the card lays it out: 24 dp wide, 9 dp in from the pane's side
    // and 7 dp down.
    private const val LAMP_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float glow = uDark;
    float3 dye = appDeep();
    float3 lit = mix(dye * 2.7, float3(1.0), 0.16) * glow;
    float2 g = gradRR(q, hb, r);
    float e = -d;
    float kk = sat(1.0 - e / 12.0);
    float3 glass = mix(clearGlass(p), behind(p - g * kk * kk * 14.0 * px) * 0.98 * 1.1 + 0.05, kk * 0.8);
    float2 v = (q - float2(-hb.x + 55.0, -hb.y + 50.0)) / 714.0;      // from the icon's middle, in the drafts' unit
    float far0 = length(v);
    float2 u = v / max(far0, 0.0001);
    float2 dir = normalize(float2(0.8, 0.2) + uTilt * float2(0.9, 1.3));
    float lobe = 0.5 + 0.5 * dot(u, dir);
    float pool = exp(-far0 / mix(0.08, 0.27, lobe * lobe));
    glass += lit * pool * 0.60;
    glass += mix(lit, float3(glow), 0.35) * exp(-far0 * 714.0 / 30.0) * 0.35;
    float hit = sat(dot(g, u));
    float reach = exp(-far0 / 0.5);
    glass += lit * exp(-e / 3.2) * (0.24 + 1.0 * hit * reach * (0.3 + 0.7 * lobe) + 0.5 * pool);
    glass += lit * exp(-e / 22.0) * 0.62 * hit * reach * (0.4 + 0.6 * lobe);
    glass += dye * glow * (exp(-e / 70.0) * 0.16 + 0.05);
    return glassOut(glass, p, px, d);
}
"""

    // Round two beside Edge-lit (2026-10-12), after "go easy on light glass... think more
    // creative, not essentially the same as Edge-lit": of five drafts where a card is a different
    // thing he marked Horizon, Pool and Rain Build (Ink and Paper got no pick). The card programs
    // have one picture of the screen behind, already blurred, so what the drafts showed sharp
    // (a pool's floor, a raindrop's lens) is shown brighter and shifted instead.
    private const val SCENE_SHARED = """
const float LAB = 0.140;      // the name's row, in the drafts' unit
float U(float draftPx) { return draftPx / 714.0; }
float3 behindBy(float2 p, float2 offUnits) { return behind(p + offUnits * 714.0 * uDp / 2.625); }
float scFbm(float2 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        s += a * vnoise(p);
        p = p * 2.03 + float2(17.1, 17.1);
        a *= 0.5;
    }
    return s;
}
"""

    // Horizon: each card looks down on a world from orbit. The world's edge curves across the
    // name's row, wearing a soft band of air in the app's colour that fades up into a dusk sky;
    // the sun sits just behind the edge and slides along it as the phone tilts.
    private const val HORIZON_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 qd = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(qd, hb, r);
    if (d > 0.0) return half4(0.0);
    // In the drafts' unit (714 of their pixels), as the drafts worked.
    float2 q = qd / 714.0;
    float2 cs = hb * 2.0 / 714.0;
    float e = -d / 714.0;
    float ki = uSeed * 12.0;
    float amount = uDark;
    float3 dye = appDeep();
    float3 lit = mix(dye * 2.7, float3(1.0), 0.16);
    float2 g = gradRR(qd, hb, r);
    float2 lxy = lightAcross();
    float top = q.y + cs.y * 0.5;
    float Rp = 0.78;
    float2 pc = float2(-uTilt.x * 0.05, -cs.y * 0.5 + LAB * (0.86 + 0.08 * uTilt.y) + Rp);
    float2 rv = q - pc;
    float h = length(rv) - Rp;
    float sunx = 0.03 + uTilt.x * 0.19;
    float2 sp = float2(sunx, pc.y - sqrt(max(Rp * Rp - sq(sunx - pc.x), 0.0)));
    float ds = length((q - sp) * float2(0.55, 1.0));
    float near = exp(-sq((q.x - sunx) / 0.085));
    float wide = exp(-sq((q.x - sunx) / 0.24));
    float3 dusk = mix(dye, float3(0.22, 0.19, 0.44), 0.40);
    float3 warm = mix(lit, float3(1.0, 0.80, 0.58), 0.40);
    float3 sky = dusk * mix(0.50, 0.78, sat(top / LAB));
    float2 sq0 = (q + uTilt * U(5.0)) / U(23.0) + ki * 5.0;
    float2 sid = floor(sq0);
    float sh = hash21(sid + 0.7);
    float2 so = fract(sq0) - 0.2 - 0.6 * float2(hash21(sid + 2.1), hash21(sid * 1.3 + 4.0));
    sky += float3(0.9, 0.95, 1.0) * step(0.74, sh) * ss(0.08, 0.02, length(so)) * 0.5 * (sh - 0.4) * sat(h / U(30.0));
    float hp = max(h, 0.0);
    // the air: how bright it is is the look's dial
    sky += lit * amount * exp(-hp / U(40.0)) * (0.16 + 0.26 * wide);
    sky += mix(lit, warm, near) * amount * exp(-hp / U(13.0)) * (0.14 + 0.36 * wide);
    sky += mix(lit, float3(1.0), 0.35) * amount * exp(-hp / U(3.4)) * (0.07 + 0.30 * near);
    sky += (warm * exp(-ds / U(15.0)) * 0.50 + float3(1.0, 0.97, 0.92) * exp(-ds / U(5.0)) * 0.55) * min(amount, 1.3);
    float hn = max(-h, 0.0);
    float swirl = scFbm(rv * float2(11.0, 30.0) + ki + float2(scFbm(rv * 20.0), 0.0));
    float3 land = (dye * (0.52 + 0.24 * swirl) + behind(p) * 0.32 + float3(0.02, 0.024, 0.034)) * mix(1.06, 0.66, sat(hn / cs.y * 1.2));
    land += lit * amount * exp(-hn / U(12.0)) * (0.07 + 0.26 * near);
    land += dye * exp(-hn / U(80.0)) * 0.30 * (0.4 + 0.6 * wide);
    float3 glass = mix(sky, land, ss(-U(1.6), U(1.6), -h));
    glass += float3(0.07) * exp(-e / U(1.6)) * sat(-g.y + 0.2);
    glass *= 1.0 - 0.16 * exp(-e / U(6.0)) * sat(g.y + 0.3);
    return glassOut(glass, p, px, d);
}
"""

    // Pool: each card is a shallow pool of water in the app's colour. Sunlight through the
    // ripples draws a slow net of light on its floor, and the screen behind wobbles through the
    // water. Tilt and the water runs to the low side: the net slides and the deep side darkens.
    private const val POOL_PANE = """
float plCells(float2 u, float t) {
    float2 id = floor(u);
    float2 f = fract(u);
    float d = 9.0;
    for (int y = 0; y < 3; y++) {
        for (int x = 0; x < 3; x++) {
            float2 o = float2(float(x) - 1.0, float(y) - 1.0);
            float2 hh = float2(hash21(id + o + 0.3), hash21((id + o) * 1.7 + 5.1));
            float2 c = o + 0.5 + 0.42 * sin(t + hh * 6.2831);
            d = min(d, length(c - f));
        }
    }
    return d;
}
float plNet(float2 u, float t) {
    u += 0.30 * (float2(scFbm(u * 0.8 + t * 0.15), scFbm(u * 0.8 + 7.0 - t * 0.15)) - 0.47);
    float a = plCells(u, t);
    float b = plCells(u * 1.31 + 3.7, t * 1.3 + 2.0);
    return pow(min(a, b) * 1.42, 2.6);
}
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 qd = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(qd, hb, r);
    if (d > 0.0) return half4(0.0);
    // In the drafts' unit (714 of their pixels), as the drafts worked.
    float2 q = qd / 714.0;
    float2 cs = hb * 2.0 / 714.0;
    float e = -d / 714.0;
    float ki = uSeed * 12.0;
    float amount = uDark;
    float3 dye = appDeep();
    float3 lit = mix(dye * 2.7, float3(1.0), 0.16);
    float2 g = gradRR(qd, hb, r);
    float2 lxy = lightAcross();
    float t = uTime * 0.45 + ki * 1.7;
    float2 rip = float2(scFbm(q * 10.0 + float2(t * 0.2, ki)), scFbm(q * 10.0 + float2(4.0 + ki, t * 0.2))) - 0.47;
    float3 water = behindBy(p, rip * U(34.0)) * mix(float3(1.0), dye * 2.6, 0.62) * 1.35 + dye * 0.20 + float3(0.012, 0.03, 0.04);
    float low = sat(0.5 + dot(q / cs, uTilt) * 1.3);
    water *= mix(1.20, 0.74, low);
    float2 u = (q + rip * U(14.0) + uTilt * U(30.0)) * 12.5 + ki * 3.7;
    // the net of light: how bright it is is the look's dial
    water += mix(lit, float3(1.0), 0.22) * min(plNet(u, t), 1.2) * mix(0.40, 0.17, low) * amount;
    float toward = sat(dot(g, lxy) * 0.9 + 0.35);
    water *= 1.0 - 0.34 * exp(-e / U(9.0)) * toward;                 // the wall nearest the light throws shade
    water += float3(0.10) * exp(-e / U(1.7)) * (1.0 - toward);
    return glassOut(water, p, px, d);
}
"""

    // Rain: each card is a window misted over in the app's colour, with rain on it. Each drop
    // has run down the pane and left a clearer track through the mist, with a small lens at its
    // end; one swipe of a hand has wiped the mist thin behind the name. Tilt and the drops run
    // the way the phone leans. How much rain there is is the look's dial.
    private const val RAIN_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 qd = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(qd, hb, r);
    if (d > 0.0) return half4(0.0);
    // In the drafts' unit (714 of their pixels), as the drafts worked.
    float2 q = qd / 714.0;
    float2 cs = hb * 2.0 / 714.0;
    float e = -d / 714.0;
    float ki = uSeed * 12.0;
    float amount = uDark;
    float3 dye = appDeep();
    float3 lit = mix(dye * 2.7, float3(1.0), 0.16);
    float2 g = gradRR(qd, hb, r);
    float2 lxy = lightAcross();
    float top = q.y + cs.y * 0.5;
    float3 mist = behind(p) * 1.9 * mix(float3(1.0), dye * 2.9, 0.42) + dye * 0.20 + float3(0.085, 0.095, 0.105);
    mist *= (0.86 + 0.26 * scFbm(q * 7.0 + ki * 3.0)) * (0.975 + 0.05 * vnoise(q * 240.0)) * mix(1.10, 0.90, sat(top / cs.y));
    float3 clear = behind(p) * 1.15 + dye * 0.05 + float3(0.012, 0.016, 0.02);
    float2 w = q - float2(0.035, -cs.y * 0.5 + LAB * 0.50);
    float turn = -0.10 + (hash21(float2(ki, 3.0)) - 0.5) * 0.26;
    w = float2(cos(turn) * w.x - sin(turn) * w.y, sin(turn) * w.x + cos(turn) * w.y);
    float wy = w.y + sq(w.x) * 1.3;
    float wipe = ss(U(42.0), U(26.0), abs(wy)) * ss(0.215, 0.15, abs(w.x));
    wipe *= 0.72 + 0.28 * ss(0.2, 0.7, scFbm(float2(w.x * 5.0, wy * 110.0) + ki));
    float clr = wipe * 0.86;
    float2 grav = float2(uTilt.x * 0.85, 1.0 + uTilt.y * 0.55);
    float3 dcol = float3(0.0);
    float da = 0.0;
    float dsh = 0.0;
    float cell = U(70.0);
    float2 gq = q / cell + float2(ki * 7.3 + 11.0, ki * 3.1);
    float2 id0 = floor(gq);
    float keep = 0.72 * min(amount, 1.38);
    for (int j = 0; j < 4; j++) {
        for (int i = 0; i < 3; i++) {
            float2 id = id0 + float2(float(i) - 1.0, float(j) - 2.0);
            float h1 = hash21(id + 0.5);
            float h2 = hash21(id * 1.7 + 3.3);
            float h3 = hash21(id * 2.3 + 9.1);
            if (h3 > keep) continue;
            float R = cell * mix(0.13, 0.25, h1);
            float2 home = id + 0.25 + 0.5 * float2(h1, h2);
            float2 ba = grav * (0.35 + 0.95 * h2) * (0.4 + 0.6 * h1);
            float2 c = home + ba;
            // a drop keeps clear of the card's own edge
            if (-sdRR(q + (c - gq) * cell, cs * 0.5, CARD_R / 714.0) < R * 1.05) continue;
            float2 pa = gq - home;
            float t = sat(dot(pa, ba) / max(dot(ba, ba), 0.00001));
            float2 perp = normalize(float2(-ba.y, ba.x) + 0.00001);
            float wob = sin(t * 9.0 + h1 * 20.0) * 0.05 * (1.0 - t);
            float dseg = length(pa - ba * t - perp * wob) * cell;
            clr = max(clr, ss(R * 0.80, R * 0.42, dseg) * (0.38 + 0.50 * t));
            float2 v = (gq - c) * cell;
            v.y /= 1.12;
            float rr = length(v) / R;
            if (rr < 1.3) {
                float2 n = v / R;
                float3 through = behindBy(p, -v * 2.6) * 1.55 + dye * 0.10 + float3(0.04);
                float rimd = ss(0.5, 1.0, rr);
                float3 drop = through * (1.0 - 0.34 * rimd * sat(0.4 + 0.8 * dot(n, lxy)));
                drop += lit * 0.46 * rimd * sat(dot(n, -lxy) + 0.1);
                float2 hl = n - lxy * 0.46;
                drop += float3(0.62) * exp(-dot(hl, hl) / 0.028);
                float a = ss(1.0, 0.82, rr);
                dcol = mix(dcol, drop, a);
                da = max(da, a);
                dsh = max(dsh, ss(1.3, 1.0, rr) * (1.0 - a) * sat(dot(n, -lxy) + 0.35));
            }
        }
    }
    float3 glass = mix(mist, clear, sat(clr));
    glass *= 1.0 - 0.24 * dsh;
    glass = mix(glass, dcol, da);
    float toward = sat(dot(g, lxy) * 0.9 + 0.35);
    glass += float3(0.12) * exp(-e / U(1.8)) * toward;
    glass *= 1.0 - 0.18 * exp(-e / U(5.0)) * (1.0 - toward);
    return glassOut(glass, p, px, d);
}
"""

    // Prism bevel: cut crystal. The bevel is flat and crisp, one facet a side: it shifts the
    // screen behind inward and splits it into faint colour, and the facets light up in turn as
    // the phone tilts.
    private const val PRISM_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float B = min(27.0, min(hb.x, hb.y) * 0.4);
    float2 g = gradRR(q, hb, r);
    float e = -d;
    float onBevel = ss(B + 0.8, B - 0.8, e);
    // a flat facet bends everything behind it by the same amount, each colour a little differently
    float2 off = -g * 34.0 * px;
    float3 seen = float3(behind(p + off * 1.32).r, behind(p + off).g, behind(p + off * 0.68).b);
    float face = dot(g, glassLight());
    float3 facet = (seen * 1.2 + float3(0.04, 0.05, 0.06)) * (0.82 + 0.62 * sat(face)) + float3(0.9, 0.96, 1.0) * pow(sat(face), 3.0) * 0.34;
    facet *= 0.78 + 0.22 * sat(-face + 0.6);
    float3 glass = mix(clearGlass(p), facet, onBevel);
    glass += float3(1.0) * 0.34 * exp(-sq((e - B) / 1.3)) * (0.35 + 0.65 * sat(face + 0.3));   // the crisp line where bevel meets table
    glass += float3(1.0) * 0.24 * exp(-e / 1.4) * (0.3 + 0.7 * sat(face));                     // and the outer edge
    float band = exp(-sq((dot(onScreen(p), normalize(float2(0.5, 1.0))) - (0.1 + uTilt.y * 1.0 + uTilt.x * 0.6)) / 0.18));
    glass += float3(1.0) * 0.05 * band * (1.0 - onBevel);
    return glassOut(glass, p, px, d);
}
"""

    // Double pane: two panes of glass with a gap between them. The back pane is a little
    // smaller and slides behind the front one as the phone tilts, so its edge and its reflection
    // come out from behind. The name and preview are set in the front pane and stay put.
    private const val DOUBLE_PANE_PANE = """
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float2 lxy = glassLight();
    float G = min(15.0, min(hb.x, hb.y) * 0.25);                     // the room the back pane has to slide in
    float2 slide = clamp(float2(uTilt.x, uTilt.y * 0.8 + 0.25), float2(-1.0), float2(1.0)) * G * 0.8;
    float2 gF = gradRR(q, hb, r);
    float eF = -d;
    float2 bq = q - slide;
    float rB = max(r - G * 0.5, 0.0);
    float dB = sdRR(bq, hb - G, rB);
    float2 gB = gradRR(bq, hb - G, rB);
    float back = ss(0.86, -0.86, dB);
    // one pane of glass lifts the screen a little; where both lie, a little more
    float3 glass = behind(p) * mix(0.98, 0.9, back) + float3(0.030, 0.038, 0.046) * (1.0 + back);
    glass += float3(0.85, 0.93, 1.0) * exp(-abs(dB) / 1.5) * (0.10 + 0.34 * sat(dot(gB, lxy)));     // the back pane's edge
    glass *= 1.0 - 0.10 * back * exp(-max(-dB, 0.0) / 9.0);
    float2 sp = onScreen(p);
    float bandB = exp(-sq((dot(sp - slide / 714.0 * 2.2, normalize(float2(0.5, 1.0))) - (0.25 + uTilt.y * 0.5 + uTilt.x * 0.3)) / 0.11));
    glass += float3(0.85, 0.93, 1.0) * 0.055 * bandB * back;
    // the front pane: a thin bevel, a brighter rim, its own reflection moving faster
    float kk = sat(1.0 - eF / 11.0);
    glass = mix(glass, behind(p - gF * kk * kk * 14.0 * px) * 1.1 + 0.05, kk * 0.8);
    glass += float3(1.0) * (exp(-eF / 1.5) * (0.12 + 0.40 * sat(dot(gF, lxy))) + kk * kk * 0.12 * sat(dot(gF, lxy)));
    float bandF = exp(-sq((dot(sp, normalize(float2(0.5, 1.0))) - (0.05 + uTilt.y * 1.1 + uTilt.x * 0.65)) / 0.16));
    glass += float3(1.0) * 0.06 * bandF;
    return glassOut(glass, p, px, d);
}
"""

    // Aurora glass: a clear slab with slow northern light inside it. The light lies across the
    // whole grid, so it drifts through all the cards together, and shifts as the phone tilts.
    private const val AURORA_PANE = """
float3 auroraCol(float h) {
    return mix(mix(float3(0.10, 0.85, 0.55), float3(0.12, 0.62, 0.85), ss(0.2, 0.6, h)), float3(0.50, 0.32, 0.92), ss(0.55, 1.0, h));
}
float curtain(float2 q, float t) {
    float warp = fbm2(float2(q.x * 1.3, q.y * 0.5 - t * 0.03) + 3.0) - 0.5;
    float x = q.x + warp * 0.5 + 0.05 * sin(q.y * 3.0 + t * 0.25);
    float folds = fbm2(float2(x * 3.2, t * 0.05 + 9.0));
    return ss(0.25, 0.8, folds) * (0.6 + 0.4 * vnoise(float2(x * 13.0, q.y * 0.7 - t * 0.15)));
}
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float2 g = gradRR(q, hb, r);
    float e = -d;
    float kk = sat(1.0 - e / 22.0);
    float3 glass = mix(clearGlass(p), behind(p - g * kk * kk * 24.0 * px) * 1.1 + 0.05, kk);
    float2 sp = onScreen(p);
    float2 deep = sp - uTilt * 0.09;                                 // the light is a little way inside the glass
    float a = curtain(deep, uTime);
    float h = sat(0.5 - sp.y / 3.2 + uTilt.y * 0.15);
    float3 light = auroraCol(h + 0.12 * sin(sp.x * 2.0 + uTime * 0.1));
    glass += light * a * (0.30 + 0.16 * kk);
    glass += light * 0.05;
    float facing = max(dot(g, glassLight()), 0.0);
    glass += mix(float3(1.0), light, 0.4) * (facing * facing * kk * 0.30 + ss(3.7, 0.0, e) * (0.10 + 0.22 * facing));
    return glassOut(glass, p, px, d);
}
"""

    // Round five (2026-10-27, design drafts): Rohit
    // marked Aura and Jewel case Build and skipped Titanium and Pocket. Ported from the drafts'
    // GLSL, in their unit (the Pixel's pixels, as every look here).
    //
    // Aura: the app's icon is the light. Behind dark glass the icon's own colours bloom from where
    // it sits (its middle at 55, 50, as Lamp's), at two depths that slide apart with the tilt; at
    // most two of its colours, white and black parts left out, held deep so the name reads. The
    // colours come from two small maps made from the icon ([AuraMaps]): each point the average
    // colour round it, weighted by how colourful the icon is there, and how much colour that is.
    private const val AURA_PANE = """
uniform shader auraNear;
uniform shader auraFar;
uniform float2 uAuraNear;   // the near map's border and the size the icon takes in it, in pixels
uniform float2 uAuraFar;
float4 auraNearAt(float2 q, float2 c, float scale) {
    float2 uv = (q - c) / scale + 0.5;
    half4 w = auraNear.eval(float2(uAuraNear.x) + clamp(uv, -0.2, 1.2) * uAuraNear.y);
    return float4(float3(w.rgb) / max(float(w.a), 0.0001), float(w.a));
}
float4 auraFarAt(float2 q, float2 c, float scale) {
    float2 uv = (q - c) / scale + 0.5;
    half4 w = auraFar.eval(float2(uAuraFar.x) + clamp(uv, -0.2, 1.2) * uAuraFar.y);
    return float4(float3(w.rgb) / max(float(w.a), 0.0001), float(w.a));
}
float lumOf(float3 c) { return dot(c, float3(0.3, 0.55, 0.15)); }
float3 midTone(float3 c, float l) { return min(c * (l / max(lumOf(c), 0.03)), float3(1.0)); }
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float glow = uDark;
    float2 g = gradRR(q, hb, r);
    float e = -d;
    float2 L = glassLight();
    float3 dye = appDeep();
    float2 icon = float2(-hb.x + 55.0, -hb.y + 50.0);
    float2 src = icon + float2(22.0, 26.0);
    float4 near = auraNearAt(q, src - uTilt * 30.0, 280.0);
    float4 far = auraFarAt(q, src + float2(40.0, 60.0) - uTilt * 70.0, 560.0);
    float3 first = mix(dye, far.rgb, sat(far.a * 10.0));
    float3 second = mix(first, near.rgb, sat((near.a * 8.0 - 0.5) * 2.0) * 0.7);
    float rr = length(q - src);
    float fall = exp(-rr / 85.0);
    float halo = exp(-rr / 210.0);
    float3 light = (midTone(second, 0.26) * 1.25 * fall + midTone(first, 0.22) * 0.55 * halo) * glow;
    float3 glass = behind(p) * 0.40 + float3(0.016, 0.018, 0.026) + light;
    glass += midTone(second, 0.30) * 0.40 * glow * exp(-max(length(q - icon) - 31.0, 0.0) / 12.0);
    glass += float3(1.0) * exp(-e / 1.1) * 0.30 * sat(dot(g, L) * 0.8 + 0.35);
    glass *= 1.0 - 0.45 * exp(-sq((e - 1.6) / 1.0)) * sat(-dot(g, L) + 0.15);
    return glassOut(glass, p, px, d);
}
"""

    // Jewel case: deep velvet, nearly the same for every app, under a glass lid, with one line of
    // polished gold at the rim (a banded studio reflection, not one soft light). The preview sits
    // in the velvet with a dark gold seam; the app's colour is only in the velvet's sheen where it
    // curves up to the walls and in its broad crushed folds. The lid's crisp reflection crosses
    // the case as the phone tilts. Its dial (uDark) is how strong the sheen is.
    // Island (round six, 2026-11-15): no box round the card. The icon and name float in a pill
    // of liquid glass that pours down through a neck into the glass round the preview (one
    // shape: the two rounded boxes joined by a smooth minimum). Its rim bends the screen behind
    // like a lens and takes the app's colour; the app's light gathers in the neck.
    // Its family (2026-11-19) shares the program: IS is 0 Island (as released), 2 Atoll, 3 Lit.
    // Pour (one bell, the pill on broad shoulders) was built and removed the same day: "Pour I don't like".
    private fun islandPane(kind: Int): String = "const float IS = $kind.0;\n" + ISLAND_PANE

    private const val ISLAND_PANE = """
float smin(float a, float b, float k) { float h = sat(0.5 + 0.5 * (b - a) / k); return mix(b, a, h) - k * h * (1.0 - h); }
float smax(float a, float b, float k) { return -smin(-a, -b, k); }
// The pill round the icon and name: its distance, and its middle and half size in xy / zw.
float4 pillBox(float2 hb) {
    float2 nc = (uName.xy - uSize * 0.5) / (uDp / 2.625);
    float2 nh = min(uName.zw / (uDp / 2.625) + float2(24.0, 10.0), float2(hb.x, 46.0));
    return float4(nc, nh);
}
float pillD(float2 q, float2 hb) {
    float4 pb = pillBox(hb);
    return sdRR(q - pb.xy, pb.zw, pb.w);
}
float frameTop(float2 hb) {
    float2 pc = (uPrev.xy - uSize * 0.5) / (uDp / 2.625);
    float2 ph = uPrev.zw / (uDp / 2.625);
    return pc.y - ph.y - 6.0;
}
float islandD(float2 q, float2 hb) {
    float top = frameTop(hb);
    float dPill = pillD(q, hb);
    float card = sdRR(q, hb, min(CARD_R, min(hb.x, hb.y)));
    if (IS == 2.0) {
        // Atoll: the pill floats free, and the glass below dips away under it.
        float2 fc = float2(0.0, (top + hb.y) * 0.5);
        float2 fh = float2(hb.x, (hb.y - top) * 0.5);
        float dFrame = sdRR(q - fc, fh, min(CARD_R, min(fh.x, fh.y)));
        dFrame = smax(dFrame, -(dPill - 15.0), 9.0);
        return max(min(dPill, dFrame), card);
    }
    float2 fc = float2(0.0, (top + hb.y) * 0.5);
    float2 fh = float2(hb.x, (hb.y - top) * 0.5);
    float dFrame = sdRR(q - fc, fh, min(CARD_R, min(fh.x, fh.y)));
    float d = smin(dPill, dFrame, 32.0);
    return max(d, card);
}
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float d = islandD(q, hb);
    float3 dye = appDeep();
    float glow = uDark;
    float4 pb = pillBox(hb);
    float dPill = pillD(q, hb);
    if (IS == 2.0 && d > 0.0) {
        // Atoll: the app's light glows in the gap between the pill and the dip under it.
        float inCard = sat(-sdRR(q, hb, min(CARD_R, min(hb.x, hb.y))) / 2.0);
        // strongest straight under the pill, tapering to nothing round its ends
        float under = ss(0.30, 0.92, (q.y - pb.y) / (pb.w + max(dPill, 0.0)));
        float moat = (1.0 - ss(4.0, 14.0, dPill)) * under * inCard;
        float mid = exp(-sq((dPill - 6.5) / 3.6));
        float3 water = mix(dye * 3.0, float3(1.0), 0.20) * (0.30 + 0.95 * mid) * glow;
        float a = moat * (0.22 + 0.50 * mid) * sat(glow);
        if (moat > 0.0) return half4(half3(water * moat), a);
    }
    if (d > 0.0) return half4(0.0);
    float2 g = float2(islandD(q + float2(1.5, 0.0), hb) - islandD(q - float2(1.5, 0.0), hb),
                      islandD(q + float2(0.0, 1.5), hb) - islandD(q - float2(0.0, 1.5), hb));
    g = length(g) > 0.0001 ? normalize(g) : float2(0.0, -1.0);
    float W = 24.0;
    float e = sat(-d / W);
    float c = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float steep = (e <= 0.0 || e >= 1.0) ? 0.0 : (1.0 - e) / max(c, 0.08);
    float3 n = normalize(float3(g * steep * 0.85, 1.0));
    float rim = 1.0 - ss(0.0, 1.0, e);
    // what is behind, pulled inward through the liquid rim, each colour a little differently
    float2 off = -g * rim * rim * 40.0 * px;
    float3 seen = float3(behind(p + off * 1.12).r, behind(p + off).g, behind(p + off * 0.88).b);
    float3 glass = clearGlass(p) * 0.80 + dye * 0.18 * glow;
    glass = mix(glass, seen * 1.3 + float3(0.04, 0.045, 0.055) + dye * 0.24 * glow, rim);
    float2 lxy = glassLight();
    float3 H = normalize(float3(lxy * 0.75, 0.8));
    glass += float3(1.0) * pow(sat(dot(n, H)), 26.0) * 0.8 * rim;          // the bright arc on the near side
    float3 lit = mix(dye * 2.9, float3(1.0), 0.16);
    float inPill = ss(2.0, -6.0, dPill);
    if (IS == 3.0) {
        // Lit: the pill glows from its middle, a white hair of a rim, and one line of light inside the glass.
        float core = sat(-dPill / max(pb.w, 1.0));
        float lamp = core * core;
        float3 fill = dye * (0.40 + 0.50 * core) + mix(dye * 2.2, float3(1.0), 0.22) * 0.34 * lamp;
        fill += float3(1.0) * 0.07 * ss(0.15, -0.9, (q.y - pb.y) / max(pb.w, 1.0)) * core;   // a soft gloss over its top half
        glass = mix(glass, fill + seen * 0.20, inPill * sat(glow));
        glass += float3(1.0) * exp(d / 1.5) * 0.42;
        glass += lit * exp(d / 5.0) * 0.20 * glow;
        float line = exp(-sq((-d - 7.5) / 1.7)) * (1.0 - inPill);
        glass += lit * line * 0.85 * glow;
    } else {
        glass += lit * exp(d / 3.4) * 0.46 * glow;                              // the rim itself, in the app's colour
        if (IS == 2.0) {
            // Atoll: the dip's rim and the pill's underside catch the light in the gap.
            float nearGap = (1.0 - ss(14.0, 34.0, dPill)) * ss(0.10, 0.85, (q.y - pb.y) / (pb.w + max(dPill, 0.0)));
            glass += lit * exp(d / 4.5) * 0.55 * glow * nearGap;
        }
        glass += lit * 0.36 * glow * exp(-sq((-d - W * 0.75) / (W * 0.22))) * sat(dot(g, -lxy) + 0.25);   // light gathered inside the far rim
    }
    // the neck: where the pill pours into the glass below, the app's light gathers
    float2 nc = (uName.xy - uSize * 0.5) / px;
    float top = (uPrev.y - uPrev.w - uSize.y * 0.5) / px - 6.0;
    float neck = exp(-sq((q.y - top) / 16.0)) * exp(-sq((q.x - nc.x) / max(uName.z / px + 24.0, 20.0)));
    float neckK = IS == 3.0 ? 0.95 : (IS == 2.0 ? 0.0 : 0.55);
    glass += dye * neck * neckK * glow * (1.0 - 0.4 * e);
    glass += float3(1.0) * 0.16 * exp(d / 1.6);
    return glassOut(glass, p, px, d);
}
"""

    private const val JEWEL_PANE = """
float3 goldAt(float3 n) {
    float3 Ld = normalize(float3(glassLight() * 0.8, 0.62));
    float rl = dot(n, Ld);
    float bands = ss(0.55, 0.75, rl) * 0.82 + ss(0.92, 0.98, rl) * 0.18;
    return mix(float3(0.16, 0.10, 0.04), float3(1.0, 0.90, 0.68), bands);
}
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 hb = uSize * 0.5 / px;
    float2 q = (p - uSize * 0.5) / px;
    float r = min(CARD_R, min(hb.x, hb.y));
    float d = sdRR(q, hb, r);
    if (d > 0.0) return half4(0.0);
    float2 g = gradRR(q, hb, r);
    float e = -d;
    float2 L = glassLight();
    float3 dye = appDeep();
    float3 col;
    const float RIM = 4.0;
    if (e < RIM) {
        float t = e / RIM;
        float dh = cos(t * 3.14159) * 3.14159 / RIM;
        col = goldAt(normalize(float3(g * dh * 3.0, 1.0)));
    } else {
        float w = e - RIM;
        float2 u = q + hb;
        float3 velvet = mix(float3(0.125, 0.10, 0.15), dye * 0.8, 0.16);
        float fold = vnoise(u / 70.0 + uSeed * 13.0) * 0.65 + vnoise(u / 31.0 + 4.0) * 0.35;
        float nap = vnoise(u * 1.1 + uSeed * 30.0);
        float toward = sat(0.5 + 0.5 * dot(-g, L));
        float graze = exp(-w / 16.0) * (0.25 + 1.15 * toward) + 0.55 * sq(fold) * (0.6 + 0.4 * sat(dot(normalize(q + 0.001), -L) + 0.5));
        float3 sheen = mix(dye * 2.4, float3(0.9), 0.18);
        col = velvet * (0.9 + 0.08 * (nap - 0.5)) + sheen * 0.42 * graze * uDark;
        col *= 1.0 - 0.80 * exp(-w / 2.6);
    }
    float2 pq = (p - uPrev.xy) / px;
    float2 ph = uPrev.zw / px;
    float pr = min(uPrevR / px, min(ph.x, ph.y));
    float dp = sdRR(pq, ph, pr);
    float2 pg = gradRR(pq, ph, pr);
    if (dp > -0.5 && dp < 1.5) col = mix(float3(0.30, 0.21, 0.09), float3(0.75, 0.58, 0.30), sat(dot(-pg, L) * 0.8 + 0.3) * 0.6);
    else if (dp >= 1.5) col *= 1.0 - 0.65 * exp(-(dp - 1.5) / 3.0) * sat(0.45 + dot(pg, -L));
    // the lid: a crisp band of reflection and a faint second line, never over the preview or icon
    float s = dot(q / (hb * 2.0), normalize(float2(1.0, 0.7)));
    float x = s - (-0.24 + uTilt.x * 0.40 + uTilt.y * 0.28);
    float band = (1.0 - ss(0.035, 0.045, abs(x))) + 0.35 * (1.0 - ss(0.008, 0.014, abs(x - 0.075)));
    float keep = sat(dp - 1.0) * sat(length(q - float2(-hb.x + 55.0, -hb.y + 50.0)) - 32.0);
    col += float3(1.0) * 0.14 * band * keep;
    col *= 1.0 - 0.12 * uPress;
    float cover = sat(-d * px);
    return half4(half3(col * cover), cover);
}
"""

    // Inside the preview's clip. uMode 0: a stone's window, whose near edge shades the picture.
    // 1: the shadow box, with uUnder 1 for its inner walls (under the picture) and 0 for what
    // lies over it: the walls' shade on the floor's edge and a reflection on the glass.
    // 2: a glass block, whose picture is shaded a little all round.
    private const val PREVIEW_LAYER = """
uniform float uMode;
uniform float uUnder;
half4 main(float2 p) {
    float px = uDp / 2.625;
    float2 ph = uSize * 0.5 / px;
    float2 pq = (p - uSize * 0.5) / px;
    float pr = min(uPrevR / px, min(ph.x, ph.y));
    float dp = sdRR(pq, ph, pr);
    if (dp > 0.0) return half4(0.0);
    float2 gp = gradRR(pq, ph, pr);
    if (uMode < 0.5) {
        float3 Ld = lightOver();
        return half4(0.0, 0.0, 0.0, 0.34 * exp(-max(-dp, 0.0) / 7.0) * sat(dot(gp, Ld.xy) * 0.7 + 0.45));
    }
    if (uMode > 1.5) return half4(0.0, 0.0, 0.0, 0.25 * exp(-max(-dp, 0.0) / 5.0));
    float2 lxy = lightAcross();
    if (uUnder > 0.5) {
        float downWall = sat(-dp / (21.0 * 1.2));
        float3 glass = mix(uTint * 0.10 + float3(0.03, 0.034, 0.04), behind(p) * 0.95 + uTint * 0.10 + 0.05, 1.0 - uDark);
        float3 wall = glass * (0.35 + 1.1 * sat(dot(-gp, lxy) * 0.7 + 0.35)) * mix(1.15, 0.6, downWall);
        return half4(half3(wall), 1.0);
    }
    float2 view = clamp(float2(uTilt.x * 0.9, uTilt.y * 0.7), float2(-1.0), float2(1.0)) * 21.0 * 0.75;
    float2 fq = (pq - view) / $FLOOR_SCALE;
    float dFloor = sdRR(fq, ph, pr) * $FLOOR_SCALE;
    float shade = dFloor < 0.0 ? 0.40 * exp(-max(-dFloor, 0.0) / 9.0) * sat(dot(gradRR(fq, ph, pr), lxy) * 0.6 + 0.5) : 0.0;
    float band = exp(-sq((dot(onScreen(p), normalize(float2(0.6, 1.0))) - (0.15 + uTilt.y * 1.0 + uTilt.x * 0.6)) / 0.16));
    // light added over the picture: the reflection on the glass
    return half4(half3(float3(0.85, 0.95, 1.0) * (0.07 * band + 0.02)), shade);
}
"""
}

/** What one frame of a body card needs beyond where it is. */
internal class BodyCardState(
    val seconds: Float,
    val since: Float,
    val tiltX: Float,
    val tiltY: Float,
    val tint: Color,
    val seed: Float,
    val press: Float,
    /** How black the look is, 0 to 1, for those with that dial ([BodyCards.hasDarkness]). */
    val dark: Float = DEFAULT_RECENTS_CARD_DARKNESS / 100f,
    /** The app's own colour, for the looks that take it ([BodyCards.usesAppColour]). */
    val app: Color = tint,
    /** Aura's colour maps of the app's icon ([AuraMaps]). */
    val aura: AuraMaps? = null,
    /** Where the icon and name are laid out in the card (Island's pill sits round them). */
    val label: Rect? = null,
)

/**
 * Aura's two maps of an app's icon: each point the average colour round it, weighted by how
 * colourful the icon is there (white and black count for almost nothing), with how much colour
 * that is as its alpha. [near] is 24 px across with a 4 px clear border, [far] 12 px with a 2 px
 * border, both blurred, so the shader's linear sampling makes them soft blooms.
 */
internal class AuraMaps private constructor(val near: android.graphics.BitmapShader, val far: android.graphics.BitmapShader) {
    companion object {
        const val NEAR_CORE = 24
        const val NEAR_PAD = 4
        const val FAR_CORE = 12
        const val FAR_PAD = 2

        fun of(icon: android.graphics.Bitmap): AuraMaps? = runCatching {
            AuraMaps(shader(map(icon, NEAR_CORE, NEAR_PAD, 2)), shader(map(icon, FAR_CORE, FAR_PAD, 1)))
        }.getOrNull()

        /** A stand-in icon in two colours for Settings' previews, which have no real apps. */
        fun ofColours(first: Int, second: Int): AuraMaps? = runCatching {
            val icon = android.graphics.Bitmap.createBitmap(48, 48, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(icon)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            paint.color = first
            canvas.drawCircle(24f, 24f, 23f, paint)
            paint.color = second
            canvas.drawArc(1f, 1f, 47f, 47f, 20f, 160f, true, paint)
            of(icon).also { icon.recycle() }
        }.getOrNull()

        private fun shader(bitmap: android.graphics.Bitmap) = android.graphics.BitmapShader(
            bitmap, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP,
        ).also { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) it.filterMode = android.graphics.BitmapShader.FILTER_MODE_LINEAR }

        private fun map(icon: android.graphics.Bitmap, core: Int, pad: Int, blur: Int): android.graphics.Bitmap {
            val source = icon.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
            val small = android.graphics.Bitmap.createScaledBitmap(source, core, core, true)
            val pixels = IntArray(core * core)
            small.getPixels(pixels, 0, core, 0, 0, core, core)
            val size = core + pad * 2
            val r = FloatArray(size * size); val g = FloatArray(size * size); val b = FloatArray(size * size); val w = FloatArray(size * size)
            for (y in 0 until core) for (x in 0 until core) {
                val c = pixels[y * core + x]
                val a = (c ushr 24) / 255f
                val cr = ((c shr 16) and 255) / 255f; val cg = ((c shr 8) and 255) / 255f; val cb = (c and 255) / 255f
                val chroma = maxOf(cr, cg, cb) - minOf(cr, cg, cb)
                val weight = (0.04f + Math.pow(chroma.toDouble(), 1.2).toFloat()) * a
                val i = (y + pad) * size + (x + pad)
                r[i] = cr * weight; g[i] = cg * weight; b[i] = cb * weight; w[i] = weight
            }
            repeat(2) { for (channel in listOf(r, g, b, w)) boxBlur(channel, size, blur) }
            // Colour ints are unpremultiplied: the average colour, with how much colour as alpha.
            val out = IntArray(size * size) { i ->
                val a = w[i].coerceIn(0f, 1f)
                fun ch(v: Float) = if (w[i] > 0.00001f) (v / w[i] * 255f).toInt().coerceIn(0, 255) else 0
                ((a * 255f).toInt() shl 24) or (ch(r[i]) shl 16) or (ch(g[i]) shl 8) or ch(b[i])
            }
            if (small !== source) small.recycle()
            source.recycle()
            return android.graphics.Bitmap.createBitmap(out, size, size, android.graphics.Bitmap.Config.ARGB_8888)
        }

        private fun boxBlur(v: FloatArray, size: Int, radius: Int) {
            if (radius <= 0) return
            val tmp = FloatArray(v.size)
            for (y in 0 until size) for (x in 0 until size) {
                var sum = 0f; var n = 0
                for (k in -radius..radius) { val xx = x + k; if (xx in 0 until size) { sum += v[y * size + xx]; n++ } }
                tmp[y * size + x] = sum / n
            }
            for (y in 0 until size) for (x in 0 until size) {
                var sum = 0f; var n = 0
                for (k in -radius..radius) { val yy = y + k; if (yy in 0 until size) { sum += tmp[yy * size + x]; n++ } }
                v[y * size + x] = sum / n
            }
        }
    }
}

/**
 * Draws [look]'s pane filling this draw scope (the whole card). [screenOrigin] is where the
 * card's top left sits on the screen, [preview] where its preview is laid out in the card.
 * Nothing is drawn outside the card.
 */
internal fun DrawScope.drawBodyPane(
    look: RecentsCardLook,
    paint: Paint,
    backdrop: GlassBackdrop,
    screenOrigin: Offset,
    preview: Rect,
    state: BodyCardState,
) {
    val metrics = BodyCards.metrics(look)
    val program = BodyCards.paneProgram(look)
    if (program != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        program.setBody(this, backdrop, screenOrigin, state)
        program.maybe("uPrev", preview.center.x, preview.center.y, preview.width / 2f, preview.height / 2f)
        program.maybe("uPrevR", metrics.previewCorner * density)
        if (look.isIsland) {
            // Until the name is laid out, a pill of a typical name's size, centred above the preview.
            val label = state.label ?: Rect(
                Offset(size.width * 0.22f, (preview.top - 38f * density) + 7f * density),
                Size(size.width * 0.56f, 24f * density),
            )
            program.maybe("uName", label.center.x, label.center.y, label.width / 2f, label.height / 2f)
        }
        if (look == RecentsCardLook.AURA) {
            val aura = state.aura
            runCatching { program.setInputShader("auraNear", aura?.near ?: PLAIN_BODY_BACK) }
            runCatching { program.setInputShader("auraFar", aura?.far ?: PLAIN_BODY_BACK) }
            program.maybe("uAuraNear", AuraMaps.NEAR_PAD.toFloat(), AuraMaps.NEAR_CORE.toFloat())
            program.maybe("uAuraFar", AuraMaps.FAR_PAD.toFloat(), AuraMaps.FAR_CORE.toFloat())
        }
        paint.shader = program
        drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
        paint.shader = null
        return
    }
    // Painted below Android 13: a dark pane with a lit rim, and nothing moves.
    val corner = CornerRadius(metrics.paneCorner * density)
    drawRoundRect(Color(0xFF10141C).copy(alpha = 0.86f), Offset.Zero, size, corner)
    val stroke = 1.2f * density
    drawRoundRect(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.04f)), 0f, size.height),
        Offset(stroke / 2f, stroke / 2f),
        Size(size.width - stroke, size.height - stroke),
        corner,
        style = Stroke(width = stroke),
    )
}

/**
 * Draws what [look] puts inside the preview's clip, filling this draw scope (the preview as laid
 * out): [under] the picture or over it. [screenOrigin] is where the preview's top left sits.
 */
internal fun DrawScope.drawBodyPreviewLayer(
    look: RecentsCardLook,
    under: Boolean,
    paint: Paint,
    backdrop: GlassBackdrop,
    screenOrigin: Offset,
    state: BodyCardState,
) {
    if (!BodyCards.hasPreviewLayer(look, under) || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val program = BodyCards.previewProgram() ?: return
    program.setBody(this, backdrop, screenOrigin, state)
    program.maybe("uPrevR", BodyCards.metrics(look).previewCorner * density)
    program.maybe(
        "uMode",
        when (look) {
            RecentsCardLook.SHADOW_BOX -> 1f
            RecentsCardLook.GLASS_BLOCKS -> 2f
            else -> 0f
        },
    )
    program.maybe("uUnder", if (under) 1f else 0f)
    paint.shader = program
    drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
    paint.shader = null
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun RuntimeShader.setBody(scope: DrawScope, backdrop: GlassBackdrop, screenOrigin: Offset, state: BodyCardState) {
    val back = backdrop.shader
    val bitmap = backdrop.bitmap
    if (back != null && bitmap != null && !bitmap.isRecycled) {
        runCatching { setInputShader("back", back) }
        maybe(
            "uBackScale",
            bitmap.width / backdrop.screenSize.width.coerceAtLeast(1f),
            bitmap.height / backdrop.screenSize.height.coerceAtLeast(1f),
        )
        maybe("uHasBack", 1f)
    } else {
        runCatching { setInputShader("back", PLAIN_BODY_BACK) }
        maybe("uBackScale", 1f, 1f)
        maybe("uHasBack", 0f)
    }
    maybe("uScreenOrigin", screenOrigin.x, screenOrigin.y)
    maybe("uScreenSize", backdrop.screenSize.width, backdrop.screenSize.height)
    maybe("uSize", scope.size.width, scope.size.height)
    maybe("uDp", scope.density)
    maybe("uTime", state.seconds)
    maybe("uSince", state.since)
    maybe("uTilt", state.tiltX, state.tiltY)
    maybe("uTint", state.tint.red, state.tint.green, state.tint.blue)
    maybe("uSeed", state.seed)
    maybe("uPress", state.press)
    maybe("uDark", state.dark)
    maybe("uApp", state.app.red, state.app.green, state.app.blue)
}

// A uniform or child a program never reads is compiled away, and setting it throws.
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun RuntimeShader.maybe(name: String, vararg values: Float) {
    runCatching { setFloatUniform(name, values) }
}

private val PLAIN_BODY_BACK: android.graphics.Shader by lazy {
    android.graphics.BitmapShader(
        android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888),
        android.graphics.Shader.TileMode.CLAMP,
        android.graphics.Shader.TileMode.CLAMP,
    )
}

/**
 * How the phone is tilted, for the body cards: measured from how it was held as Visual Recents
 * opened, eased a frame at a time. It listens only between [start] and [stop].
 */
internal class CardTilt(context: Context) {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val gravity = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private var listening = false
    private var restX = Float.NaN
    private var restY = Float.NaN
    private var wantedX = 0f
    private var wantedY = 0f

    var x = 0f
        private set
    var y = 0f
        private set

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val gx = event.values[0] / SensorManager.GRAVITY_EARTH
            val gy = event.values[1] / SensorManager.GRAVITY_EARTH
            if (restX.isNaN()) {
                restX = gx
                restY = gy
            }
            wantedX = (-(gx - restX) * GAIN).coerceIn(-1f, 1f)
            wantedY = ((gy - restY) * GAIN).coerceIn(-1f, 1f)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun start() {
        restX = Float.NaN
        restY = Float.NaN
        wantedX = 0f
        wantedY = 0f
        x = 0f
        y = 0f
        if (!listening && gravity != null) {
            listening = sensors?.registerListener(listener, gravity, SensorManager.SENSOR_DELAY_GAME) == true
        }
    }

    fun stop() {
        if (listening) sensors?.unregisterListener(listener)
        listening = false
    }

    /** One frame nearer to how the phone is held now; [strength] 0 holds everything level. */
    fun advance(strength: Float) {
        x += (wantedX * strength - x) * EASE
        y += (wantedY * strength - y) * EASE
    }

    private companion object {
        const val GAIN = 3.6f
        const val EASE = 0.14f
    }
}
