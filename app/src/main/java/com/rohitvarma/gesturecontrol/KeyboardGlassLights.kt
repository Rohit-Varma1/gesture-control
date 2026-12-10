package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.math.abs
import kotlin.math.max

/**
 * Ink, Caustics and Crystal (2026-11-16): three lights that lie under the keys and are seen through their glass, over
 * the whole board, where the lights before them draw in the gaps or on single keys. Rohit asked for three "very
 * different, very unique, very mesmerizing" lights; of four live drafts on his own keyboard
 * (work/keyboard-lights-20261116, whose site/light.js holds these programs in GLSL) he marked these three Build and
 * skipped Marble (rings of ink that push each other aside). Each is its own small program, as Swell and Streamer are.
 *
 * What the keys' glass does to a light under it is the same for all three ([GLASS_LIGHT_MAIN]): within 9 px of a key's
 * edge the light is seen bent outward and gathered; a key's face lets only part of it through; Gboard's letters get
 * none on their strokes (the map of the keys, [KeyboardKeyMap], made with its softer corner); and a face is never lit
 * past where white letters keep about 4.5 : 1, eased toward that limit instead of cut at it, so what the light draws on
 * a face keeps its shape there.
 *
 * What drafting on his Nebula (Background 200%) showed: broad pale fills turn to grey fog on the faces and violet or
 * pink light is lost on a violet board, so each light has saturated colours of its own (aqua, mint, rose, ice) and its
 * character is in crisp lines and edges. His notes with the marks: every light keeps all its controls, starts at medium
 * to low brightness, and Caustics ("too busy heavy") starts very faint ([KeyboardLightStyle.defaultStrength]).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal abstract class KeyboardGlassLightRenderer(
    private val keyMap: KeyboardKeyMap, private val name: String, source: String, private val max: Int,
    /** How much of the light a key's face lets through. */
    private val face: Float,
) {
    protected val shader = runCatching { RuntimeShader(source) }
        .onFailure { Log.e(KeyboardLightView.TAG, "$name program did not compile", it) }.getOrNull()
    private val paint = Paint().apply { shader = this@KeyboardGlassLightRenderer.shader }
    private val noBoard by lazy { androidx.core.graphics.createBitmap(1, 1) }
    private var boardShader: Pair<Bitmap, BitmapShader>? = null
    private val points = FloatArray(max * 4)
    private val rects = FloatArray(max * 4)

    /** The light's own uniforms. */
    protected abstract fun own(shader: RuntimeShader, settings: KeyboardLightSettings, now: Long)

    fun draw(
        canvas: Canvas, width: Int, height: Int, now: Long, plates: KeyboardPlates, glyphs: List<KeyboardThemeArt.Cover>?,
        settings: KeyboardLightSettings, presses: List<KeyboardPress>, density: Float, backdrop: Bitmap?,
    ) {
        val shader = shader ?: return
        val m = keyMap.shaderFor(width, height, plates, glyphs, density, softCorner = true) ?: return
        points.fill(0f); rects.fill(0f)
        // the newest presses only, so fast typing never multiplies the work
        val from = max(0, presses.size - max)
        var n = 0
        for (i in from until presses.size) {
            val p = presses[i]
            val box = plateUnder(plates, p.x, p.y) ?: continue
            points[n * 4] = p.x; points[n * 4 + 1] = p.y; points[n * 4 + 2] = (p.atMillis - now) / 1000f; points[n * 4 + 3] = 1f
            rects[n * 4] = box.left; rects[n * 4 + 1] = box.top; rects[n * 4 + 2] = box.right; rects[n * 4 + 3] = box.bottom
            n++
        }
        if (n == 0) return
        bindGlass(shader, m, width, height, density, backdrop, settings)
        shader.setFloatUniform("uP", points)
        shader.setFloatUniform("uR", rects)
        shader.setFloatUniform("uN", n.toFloat())
        own(shader, settings, now)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    /** What every glass light's program takes: the map of the keys, the theme's page under it, sizes and the shared dials. */
    protected fun bindGlass(
        shader: RuntimeShader, map: BitmapShader, width: Int, height: Int, density: Float, backdrop: Bitmap?,
        settings: KeyboardLightSettings,
    ) {
        val board = backdrop ?: noBoard
        val bs = boardShader?.takeIf { it.first === board }?.second
            ?: BitmapShader(board, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { boardShader = board to it }
        shader.setInputShader("uGeo", map)
        shader.setInputShader("uBoard", bs)
        shader.setFloatUniform("uHasBoard", if (backdrop != null) 1f else 0f)
        shader.setFloatUniform("uAdds", if (KeyboardThemeArt.screenAddsLight) 1f else 0f)
        shader.setFloatUniform("uSize", width.toFloat(), height.toFloat())
        shader.setFloatUniform("uGeoScale", KeyboardSwellRenderer.SCALE)
        shader.setFloatUniform("uDp", density)
        shader.setFloatUniform("uStrength", settings.strengthPercent / 100f)
        shader.setFloatUniform("uLength", settings.lengthPercent / 100f)
        shader.setFloatUniform("uReach", settings.sizePercent / 100f)
        shader.setFloatUniform("uFace", face)
    }

    open fun release() {
        boardShader = null
    }

    companion object {
        /** The plate under a press, else the nearest one. */
        fun plateUnder(plates: KeyboardPlates, x: Float, y: Float): PlateBox? =
            plates.plates.firstOrNull { x >= it.left && x <= it.right && y >= it.top && y <= it.bottom }
                ?: plates.plates.minByOrNull { abs((it.left + it.right) / 2f - x) + abs((it.top + it.bottom) / 2f - y) }

        /** A colour of that hue, as full as the lights' One colour is ([KeyboardLightRenderer.hueColour]), turned by [turn] degrees. */
        fun hueTurned(hue: Int, turn: Int, saturation: Float = 0.72f): FloatArray {
            val rgb = Color.HSVToColor(floatArrayOf(((hue + turn) % 360 + 360) % 360f, saturation, 0.96f))
            return floatArrayOf(Color.red(rgb) / 255f, Color.green(rgb) / 255f, Color.blue(rgb) / 255f)
        }
    }
}

/**
 * Caustics: the keyboard lies under shallow water. A press sets the water moving: the net of light a pool throws on its
 * floor spreads out from the key, bends as the ripple passes through it, and stills. The net is the classic folded-wave
 * pattern (four turns of a sine warp), read three times a little apart for a hint of colour at its lines; it is drawn
 * only inside the pools the presses open, which spread and fade (gone by 2.6 s at Length 100%). Its own dials: Net size,
 * Ripple (how much the passing ripple bends the net) and Drift (how fast the net itself moves; 0 holds it still).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class KeyboardCausticsRenderer(keyMap: KeyboardKeyMap) :
    KeyboardGlassLightRenderer(keyMap, "Caustics", CAUSTICS_AGSL, CAUSTICS_PRESSES, face = 0.45f) {

    override fun own(shader: RuntimeShader, settings: KeyboardLightSettings, now: Long) {
        // seconds on a clock that wraps every 1000 s (small numbers keep the float exact), as Mood's
        shader.setFloatUniform("uT", (now % 1_000_000L) / 1000f)
        shader.setFloatUniform("uNet", settings.dial(KeyboardLightDial.CAUSTICS_NET))
        shader.setFloatUniform("uRipple", settings.dial(KeyboardLightDial.CAUSTICS_RIPPLE))
        shader.setFloatUniform("uDrift", settings.dial(KeyboardLightDial.CAUSTICS_DRIFT))
        val tint = if (settings.usesOneColour) hueTurned(settings.hue, 0, 0.55f) else OWN
        shader.setFloatUniform("uTint", tint[0], tint[1], tint[2])
    }

    companion object {
        const val LIFE_SECONDS = 2.65f
        /** Pool light: pale aqua. */
        val OWN = floatArrayOf(0.60f, 0.95f, 1.0f)
    }
}

/**
 * Crystal: the keyboard as the face of a cut stone. A press turns the stone under a light: its flat facets catch the
 * light one after another as the glint travels out from the key (760 px a second on the Pixel), each a plane lit from
 * one edge with a line of light along its edges, and go quiet (gone by 1.9 s at Length 100%). The facets are the cells
 * of a jittered grid (each point's nearest site, among its nine neighbours), the same on every press. Its own dials:
 * Facet size and Edge light.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class KeyboardCrystalRenderer(keyMap: KeyboardKeyMap) :
    KeyboardGlassLightRenderer(keyMap, "Crystal", CRYSTAL_AGSL, CRYSTAL_PRESSES, face = 0.70f) {
    private var tonesKey: Pair<Boolean, Int>? = null
    private var tones = OWN

    override fun own(shader: RuntimeShader, settings: KeyboardLightSettings, now: Long) {
        shader.setFloatUniform("uFacet", settings.dial(KeyboardLightDial.CRYSTAL_FACETS))
        shader.setFloatUniform("uEdges", settings.dial(KeyboardLightDial.CRYSTAL_EDGES))
        val key = settings.usesOneColour to settings.hue
        if (tonesKey != key) {
            // one colour: that colour, a pale tone of it and its neighbour on the wheel
            tones = if (settings.usesOneColour) arrayOf(hueTurned(settings.hue, 0), hueTurned(settings.hue, 0, 0.22f), hueTurned(settings.hue, 32))
                else OWN
            tonesKey = key
        }
        shader.setFloatUniform("uToneA", tones[0][0], tones[0][1], tones[0][2])
        shader.setFloatUniform("uToneB", tones[1][0], tones[1][1], tones[1][2])
        shader.setFloatUniform("uToneC", tones[2][0], tones[2][1], tones[2][2])
    }

    companion object {
        const val LIFE_SECONDS = 1.95f
        /** The stone's own tones: aqua, ice and rose. */
        val OWN = arrayOf(floatArrayOf(0.16f, 0.86f, 1.0f), floatArrayOf(0.78f, 0.90f, 1.0f), floatArrayOf(1.0f, 0.36f, 0.72f))
    }
}

/**
 * How many of the newest presses each program sees (outside the renderers, which need Android 13: the programs' text is
 * put together on any Android). Caustics twelve: a press only opens a pool, so more cost little. Crystal eight.
 */
internal const val CAUSTICS_PRESSES = 12
internal const val CRYSTAL_PRESSES = 8

/**
 * What every glass light's program starts with ([max] presses): its inputs, the theme's page under the light, and how
 * the light reaches this phone's screen (as KEYBOARD_LIGHT_AGSL: added as drawn on Google's phones, plain see-through
 * pixels elsewhere).
 */
internal fun glassLightPrelude(max: Int) = """
uniform shader uGeo;
uniform shader uBoard;
uniform float uHasBoard;
uniform float uAdds;
uniform float2 uSize;
uniform float uGeoScale;
uniform float uDp;
uniform float4 uP[$max];
uniform float4 uR[$max];
uniform float uN;
uniform float uStrength;
uniform float uLength;
uniform float uReach;
uniform float uFace;

float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
float lum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }

// the theme's page under the light as the screen shows it (over Gboard's plain picture)
float3 under(float2 xy) {
    float4 b = uBoard.eval(xy);
    return clamp(b.rgb + float3(16.0, 19.0, 28.0) / 255.0 * (1.0 - b.a), float3(0.0), float3(1.0));
}

half4 lit(float3 light, float2 xy) {
    if (uAdds > 0.5) return half4(half3(light), 0.0);
    float3 u = uHasBoard > 0.5 ? under(xy) : float3(0.0);
    float3 target = min(u + light, float3(1.0));
    float3 need = (target - u) / max(float3(1.0) - u, float3(0.001));
    float a = clamp(max(need.r, max(need.g, need.b)), 0.0, 1.0);
    return half4(half3(clamp(target - u * (1.0 - a), float3(0.0), float3(a))), half(a));
}
"""

/**
 * What the keys' glass does to the light under it (lightAt, defined by each light before this): the draft's underGlass,
 * line for line. Two changes, as Streamer's: the map is read at half size with its premultiplied colour undone, and a
 * pixel with no light at all returns at once.
 */
internal const val GLASS_LIGHT_MAIN = """
half4 main(float2 xy) {
    float4 g = uGeo.eval(xy * uGeoScale);
    if (g.a < 0.004) return half4(0.0);
    float3 dm = g.rgb / g.a;
    float k = uDp / 2.625;
    float2 uv = (dm.rg - 0.5) * 3.2;                  // where on the nearest key: -1 to 1 across it
    float sd = (dm.b - 0.5) * 96.0 * k;               // distance to its edge, inside < 0
    float inside = 1.0 - ss(-1.0 * k, 1.5 * k, sd);
    float2 au = abs(uv);
    float2 n = normalize(float2(uv.x * au.x * au.x / 46.0, uv.y * au.y * au.y / 58.0) + float2(0.0, 0.00001));
    // the glass: within 9 px of a key's edge the light under it is seen bent outward from the edge
    float e = max(-sd, 0.0); float bw = 9.0 * k;
    float2 at = xy;
    if (inside > 0.0 && e < bw) { float tt = 1.0 - e / bw; at = xy + n * tt * tt * 18.0 * k; }
    float3 light = lightAt(at);
    if (light.r + light.g + light.b <= 0.0) return half4(0.0);
    float face = inside * (1.0 - ss(-7.0 * k, -2.0 * k, sd));
    float bevel = inside * (1.0 - face);
    light *= 1.0 - (1.0 - uFace) * face;              // a key's face lets part of it through
    light *= 1.0 + 0.35 * bevel;                      // its bevel gathers it
    // never so bright on a face that Gboard's white letters drop under about 4.5 : 1: eased toward that limit, never
    // past it, so what the light draws on a face keeps its shape there
    float below = uHasBoard > 0.5 ? lum(under(xy)) : 0.0;
    float room = max(0.36 - below, 0.0);
    float have = lum(light);
    float keep = have > 0.0001 ? room * (1.0 - exp(-have / max(room, 0.0001))) / have : 1.0;
    light *= mix(1.0, keep, inside * (1.0 - ss(-6.0 * k, -2.0 * k, sd)));
    return lit(min(light, float3(1.0)) * g.a, xy);
}
"""

/** Caustics' program: the draft's causticAt (work/keyboard-lights-20261116/site/light.js). */
internal val CAUSTICS_AGSL = glassLightPrelude(CAUSTICS_PRESSES) + """
uniform float uT;
uniform float uNet;
uniform float uRipple;
uniform float uDrift;
uniform float3 uTint;

// The net of light on a pool's floor: a point is carried four times by a sine warp, and light gathers where the warp
// folds. (Each term is |sx * cy| / length(p.x * inten * cy, p.y * inten * sx): the usual 1 / length(p.x / (sx / inten),
// p.y / (cy / inten)) with no division by a sine that may be 0.)
float caus(float2 p, float time) {
    float2 i = p; float c = 1.0; float inten = 0.005;
    for (int n = 0; n < 4; n++) {
        float tt = time * (1.0 - (3.5 / float(n + 1)));
        i = p + float2(cos(tt - i.x) + sin(tt + i.y), sin(tt - i.y) + cos(tt + i.x));
        float sx = sin(i.x + tt); float cy = cos(i.y + tt);
        float ax = p.x * inten * cy; float ay = p.y * inten * sx;
        c += abs(sx * cy) / sqrt(ax * ax + ay * ay + 0.000000000001);
    }
    c /= 4.0; c = 1.17 - pow(max(c, 0.0), 1.4);
    float c2 = c * c; float c4 = c2 * c2;
    return c4 * c4;
}

float3 lightAt(float2 xy) {
    float k = uDp / 2.625;
    float env = 0.0; float2 disp = float2(0.0); float crest = 0.0;
    for (int i = 0; i < ${CAUSTICS_PRESSES}; i++) {
        if (float(i) >= uN) break;
        float4 p = uP[i];
        float t = -p.z / uLength;
        if (t < 0.0 || t > 2.6) continue;
        float2 d = xy - p.xy; float r = length(d);
        // the pool a press opens: it spreads from the key and fades
        float R = (130.0 * k + 700.0 * k * (1.0 - exp(-t * 1.9))) * uReach;
        float pool = 1.0 - ss(R * 0.40, R, r);
        float fade = ss(0.0, 0.06, t) * (1.0 - ss(0.9, 2.6, t));
        env = 1.0 - (1.0 - env) * (1.0 - pool * fade);
        // the ripple: a short train of waves running out from the key, which bends the net as it passes
        float front = 620.0 * k * t;
        float e = (r - front) / (140.0 * k);
        float pack = exp(-e * e) * exp(-t * 1.3);
        float wave = sin((r - front) / (30.0 * k)) * pack;
        disp += d / max(r, 1.0) * wave * 20.0 * k * uRipple;
        crest = max(crest, pack * (0.5 + 0.5 * wave) * pool * min(uRipple, 1.0));
    }
    if (env <= 0.0) return float3(0.0);
    float2 q = (xy + disp) / (215.0 * k * uNet) * 6.2832 - 250.0;
    float tm = uT * 0.50 * uDrift;
    float cr = caus(q + float2(0.06, 0.0), tm); float cg = caus(q, tm); float cb = caus(q - float2(0.06, 0.03), tm);
    float3 net = float3(cr, cg, cb) * uTint + cg * float3(0.22, 0.10, 0.28);
    float3 water = uTint * float3(0.17, 0.36, 0.48) * 0.20;
    float3 light = (net * 1.25 + water + uTint * float3(0.50, 0.79, 0.95) * crest * 0.40) * env;
    return 1.0 - exp(-light * 1.9 * uStrength);
}
""" + GLASS_LIGHT_MAIN

/** Crystal's program: the draft's crystalAt (work/keyboard-lights-20261116/site/light.js). */
internal val CRYSTAL_AGSL = glassLightPrelude(CRYSTAL_PRESSES) + """
uniform float uFacet;
uniform float uEdges;
uniform float3 uToneA;
uniform float3 uToneB;
uniform float3 uToneC;

float2 hash22(float2 p) {
    float3 p3 = fract(float3(p.x, p.y, p.x) * float3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.xx + p3.yz) * p3.zy);
}

float3 lightAt(float2 xy) {
    float k = uDp / 2.625;
    float S = 150.0 * k * uFacet;
    float2 g = xy / S; float2 gi = floor(g);
    // the facet a point lies in: the nearest of the sites of a jittered grid (d2: the next nearest, for its edge)
    float d1 = 1000000000.0; float d2 = 1000000000.0; float2 site = float2(0.0); float2 id = float2(0.0);
    for (int dy = -1; dy <= 1; dy++) {
        for (int dx = -1; dx <= 1; dx++) {
            float2 c = gi + float2(float(dx), float(dy));
            float2 s = (c + 0.12 + 0.76 * hash22(c + 0.5)) * S;
            float d = distance(xy, s);
            if (d < d1) { d2 = d1; d1 = d; site = s; id = c; } else if (d < d2) { d2 = d; }
        }
    }
    float2 h = hash22(id + 17.5);
    float phi = h.x * 6.2832;
    float caught = 0.0;
    for (int i = 0; i < ${CRYSTAL_PRESSES}; i++) {
        if (float(i) >= uN) break;
        float4 p = uP[i];
        float t = -p.z / uLength;
        if (t < 0.0 || t > 1.9) continue;
        float2 v = site - p.xy; float dc = length(v);
        // the glint reaches a facet when it has travelled to it: the whole facet lights at once, then goes quiet
        float tau = t - dc / (760.0 * k);
        if (tau < 0.0) continue;
        float glint = ss(0.0, 0.11, tau) * exp(-tau / 0.48) * (1.0 - ss(1.2, 1.9, t));
        // a facet turned toward the light catches more of it, and that turns as the glint passes
        float facing = 0.5 + 0.5 * cos(phi - atan(v.y, v.x + 0.0001) + 2.4 * tau);
        float fall = exp(-dc / (520.0 * k * uReach));
        caught += glint * (0.34 + 0.66 * facing * facing) * fall;
    }
    if (caught <= 0.002) return float3(0.0);
    float2 n = float2(cos(phi), sin(phi));
    float across = dot(n, (xy - site) / S);                          // a facet is a tilted plane: lit from one edge
    float slope = ss(-0.75, 0.75, across);
    float seam = exp(-(d2 - d1) / (2.0 * k)) * uEdges;               // its edges catch a line of light
    float3 tone = h.y < 0.34 ? uToneA : (h.y < 0.67 ? uToneB : uToneC);
    float3 light = tone * caught * (0.22 + 1.05 * slope * slope) + mix(tone, float3(1.0), 0.6) * caught * seam;
    return 1.0 - exp(-light * 3.6 * uStrength);
}
""" + GLASS_LIGHT_MAIN
