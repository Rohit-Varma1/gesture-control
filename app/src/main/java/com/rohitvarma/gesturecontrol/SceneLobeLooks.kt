package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.math.abs

/**
 * The scene looks: Ridgeline, Cloud sea, Tide, Aurora veil and the Classic-outline scenes, each
 * painted by a small GPU program (AGSL, Android 13 and later). Aurora veil fills the Classic
 * lobe's exact outline ([draw]); the others draw their own silhouette over Classic's profile, low
 * along the edge with one big bulge at the thumb, reaching about twice as far ([drawFree]), the
 * way Aurora does, and like Aurora they are built from fine moving detail, a crisp bright edge and
 * a glow spilling past it. They ride Classic's springs and have no finale: as the lobe sinks back
 * after release the scene closes with it, and Finish length slows that sinking. Before Android
 * 13, or if a program fails to compile, Classic's outline is filled with a two-tone gradient.
 */
internal class SceneLooks(private val density: Float) {
    /** The lobe view's height and width; set on each draw. */
    var viewHeight = 0f
    var viewWidth = Float.MAX_VALUE
    private val fallbackPath = Path()

    private var programsTried = false
    private var programs: Any? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val hsv = FloatArray(3)

    /**
     * Paints a Classic-outline scene (Aurora veil, Dunes, Pine valley, Mirror lake, Lavender,
     * Starry swirl) inside [path], the outline whose nose is at [noseX], [noseY].
     */
    fun draw(canvas: Canvas, path: Path, t: LobeTargets, f: LobeView.DomeFrame, noseX: Float, noseY: Float, now: Long) {
        val depth = abs(noseX - f.edgeX)
        if (depth < density) return
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        val grow = (depth / (density * SCENE_FULL_AT_DP)).coerceIn(0f, 1f)
        val end = if (t.live) 0f else (1f - f.retract).coerceIn(0f, 1f)
        val long = longRise(t, now)
        val programs = programs(canvas)
        if (programs != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = programs.set(
                t.look, t.tuning, f.edgeX, noseX, noseY, f.inwardSign, depth, f.rootHalfHeight * domeHeight(t),
                density, (now % 3_600_000L) / 1000f, alpha, grow, end, long, 0f, palette(t), hueTurn(t),
            )
            if (shader != null) {
                paint.shader = shader
                paint.alpha = 255
                canvas.drawPath(path, paint)
                paint.shader = null
                return
            }
        }
        fillFallback(canvas, path, t, f, end, alpha)
    }

    /**
     * Paints a free-shape scene and returns how far it reaches from the edge, so the arrow can sit
     * inside its bulge.
     */
    fun drawFree(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long): Float {
        val reach = (f.shapeDepth * 0.36f * FREE_REACH).coerceAtMost(viewWidth * 0.42f)
        if (reach < density) return reach
        val half = f.rootHalfHeight * 1.1f * heightOf(t)
        val noseShift = f.lean * f.rootHalfHeight * 0.23f
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        val grow = (reach / (density * FREE_FULL_AT_DP)).coerceIn(0f, 1f)
        val end = if (t.live) 0f else (1f - f.retract).coerceIn(0f, 1f)
        val programs = programs(canvas)
        if (programs != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = programs.set(
                t.look, t.tuning, f.edgeX, f.edgeX + f.inwardSign * reach, f.center, f.inwardSign, reach, half,
                density, (now % 3_600_000L) / 1000f, alpha, grow, end, longRise(t, now), noseShift, palette(t), 0f,
            )
            if (shader != null) {
                // Room past the bulge for the glow and the moon or sun, and along the edge for the
                // low run of the shape.
                val outer = f.edgeX + f.inwardSign * (reach * 1.3f + density * 36f)
                paint.shader = shader
                paint.alpha = 255
                canvas.drawRect(
                    minOf(f.edgeX, outer), f.center - half * 2.4f - abs(noseShift),
                    maxOf(f.edgeX, outer), f.center + half * 2.4f + abs(noseShift), paint,
                )
                paint.shader = null
                return reach
            }
        }
        buildLobeInto(
            fallbackPath, viewHeight, density, f.edgeX, f.inwardSign, f.center - half, f.center + half,
            f.center + noseShift, reach / 0.36f, f.lean,
        )
        fillFallback(canvas, fallbackPath, t, f, end, alpha)
        return reach
    }

    /**
     * The Height (Curtain height for the veil) of a look drawn in the Classic outline, which the
     * lobe view applies to that outline along the edge.
     */
    fun domeHeight(t: LobeTargets): Float = t.tuning.fraction(
        when (t.look) {
            LobeLook.DUNES -> LookParam.DUNES_HEIGHT
            LobeLook.PINE_VALLEY -> LookParam.PINE_HEIGHT
            LobeLook.MIRROR_LAKE -> LookParam.LAKE_HEIGHT
            LobeLook.LAVENDER -> LookParam.LAV_HEIGHT
            LobeLook.STARRY_SWIRL -> LookParam.SWIRL_HEIGHT
            else -> LookParam.VEIL_HEIGHT
        },
    ).coerceIn(0.3f, 3f)

    /** The thin rim drawn around a look in the Classic outline. */
    fun rimColor(look: LobeLook): Int = if (look == LobeLook.AURORA_VEIL) {
        Color.argb(150, 120, 255, 200)
    } else {
        Color.argb(140, 255, 255, 255)
    }

    /**
     * For the Classic-outline scenes, how far (radians) the Feedback colour dial turns the scene's
     * hues toward the feedback colour.
     */
    private fun hueTurn(t: LobeTargets): Float {
        val (base, param) = when (t.look) {
            LobeLook.DUNES -> 28f to LookParam.DUNES_TINT
            LobeLook.PINE_VALLEY -> 175f to LookParam.PINE_TINT
            LobeLook.MIRROR_LAKE -> 225f to LookParam.LAKE_TINT
            LobeLook.LAVENDER -> 270f to LookParam.LAV_TINT
            LobeLook.STARRY_SWIRL -> 220f to LookParam.SWIRL_TINT
            else -> return 0f
        }
        val tint = t.tuning.fraction(param)
        Color.colorToHSV(t.fillColor, hsv)
        if (tint <= 0f || hsv[1] < 0.15f) return 0f
        val turn = (hsv[0] - base + 540f) % 360f - 180f
        return Math.toRadians((turn * tint).toDouble()).toFloat()
    }

    private fun heightOf(t: LobeTargets): Float = t.tuning.fraction(
        when (t.look) {
            LobeLook.RIDGELINE -> LookParam.RIDGE_HEIGHT
            LobeLook.CLOUD_SEA -> LookParam.CLOUD_HEIGHT
            LobeLook.TIDE -> LookParam.TIDE_HEIGHT
            else -> LookParam.VEIL_HEIGHT
        },
    ).coerceIn(0.3f, 3f)

    private fun longRise(t: LobeTargets, now: Long): Float =
        if (t.longStartedAtMillis > 0L) ((now - t.longStartedAtMillis) / LONG_RISE_MILLIS).coerceIn(0f, 1f) else 0f

    private fun fillFallback(canvas: Canvas, path: Path, t: LobeTargets, f: LobeView.DomeFrame, end: Float, alpha: Float) {
        val (near, far) = fallbackColors(t.look)
        paint.shader = LinearGradient(f.edgeX, f.center - f.rootHalfHeight, f.edgeX, f.center + f.rootHalfHeight, far, near, Shader.TileMode.CLAMP)
        paint.alpha = (255f * alpha * (1f - end * 0.5f)).toInt().coerceIn(0, 255)
        canvas.drawPath(path, paint)
        paint.shader = null
    }

    /**
     * Each scene's three colours, turned toward the feedback colour by its Feedback colour dial
     * (the veil's come from its Colour spread instead).
     */
    private fun palette(t: LobeTargets): IntArray {
        if (t.look in DOME_SCENES) return DOME_COLORS
        if (t.look == LobeLook.AURORA_VEIL) {
            val spread = t.tuning[LookParam.VEIL_SPREAD].toFloat()
            return intArrayOf(
                Color.HSVToColor(floatArrayOf(VEIL_BASE_HUE, 0.75f, 1f)),
                Color.HSVToColor(floatArrayOf((VEIL_BASE_HUE + spread * 0.35f) % 360f, 0.72f, 0.95f)),
                Color.HSVToColor(floatArrayOf((VEIL_BASE_HUE + spread) % 360f, 0.65f, 0.92f)),
            )
        }
        val (natural, tintParam) = when (t.look) {
            LobeLook.RIDGELINE -> RIDGE_COLORS to LookParam.RIDGE_TINT
            LobeLook.CLOUD_SEA -> CLOUD_COLORS to LookParam.CLOUD_TINT
            else -> TIDE_COLORS to LookParam.TIDE_TINT
        }
        val tint = t.tuning.fraction(tintParam)
        Color.colorToHSV(t.fillColor, hsv)
        if (tint <= 0f || hsv[1] < 0.15f) return natural
        val target = hsv[0]
        Color.colorToHSV(natural[0], hsv)
        var turn = (target - hsv[0] + 540f) % 360f - 180f
        turn *= tint
        return IntArray(natural.size) { i ->
            Color.colorToHSV(natural[i], hsv)
            hsv[0] = (hsv[0] + turn + 360f) % 360f
            Color.HSVToColor(hsv)
        }
    }

    private fun fallbackColors(look: LobeLook): Pair<Int, Int> = when (look) {
        LobeLook.RIDGELINE -> Color.rgb(10, 10, 24) to Color.rgb(140, 80, 140)
        LobeLook.CLOUD_SEA -> Color.rgb(20, 12, 34) to Color.rgb(200, 130, 90)
        LobeLook.TIDE -> Color.rgb(4, 10, 28) to Color.rgb(40, 200, 180)
        LobeLook.AURORA_VEIL -> Color.rgb(10, 12, 30) to Color.rgb(60, 200, 150)
        LobeLook.DUNES -> Color.rgb(160, 90, 90) to Color.rgb(240, 170, 130)
        LobeLook.PINE_VALLEY -> Color.rgb(35, 66, 68) to Color.rgb(200, 210, 200)
        LobeLook.MIRROR_LAKE -> Color.rgb(30, 40, 80) to Color.rgb(90, 200, 170)
        LobeLook.LAVENDER -> Color.rgb(120, 90, 180) to Color.rgb(250, 200, 140)
        LobeLook.STARRY_SWIRL -> Color.rgb(35, 60, 130) to Color.rgb(250, 215, 100)
        else -> Color.rgb(60, 58, 56) to Color.rgb(205, 190, 165)
    }

    private fun programs(canvas: Canvas): ScenePrograms? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !canvas.isHardwareAccelerated) return null
        if (!programsTried) {
            programsTried = true
            programs = runCatching { ScenePrograms() }
                .onFailure { Log.w(TAG, "Scene looks fall back to painted versions", it) }
                .getOrNull()
        }
        return programs as? ScenePrograms
    }

    private companion object {
        const val TAG = "GestureSceneLooks"
        /** How far Aurora veil's nose must reach for it to be fully open. */
        const val SCENE_FULL_AT_DP = 80f
        const val LONG_RISE_MILLIS = 700f
        const val VEIL_BASE_HUE = 150f
        /** The free shapes reach about twice as far as Classic's nose, as Aurora does. */
        const val FREE_REACH = 1.9f
        const val FREE_FULL_AT_DP = 150f

        /** The looks drawn inside the Classic outline, besides Aurora veil. */
        val DOME_SCENES = setOf(LobeLook.DUNES, LobeLook.PINE_VALLEY, LobeLook.MIRROR_LAKE, LobeLook.LAVENDER, LobeLook.STARRY_SWIRL)

        fun rgb(r: Float, g: Float, b: Float): Int = Color.rgb((r * 255).toInt(), (g * 255).toInt(), (b * 255).toInt())

        /** Far, middle and near ranges: violet-blue, rose, gold. */
        val RIDGE_COLORS = intArrayOf(rgb(0.42f, 0.46f, 1f), rgb(0.95f, 0.42f, 0.70f), rgb(1f, 0.72f, 0.38f))
        val CLOUD_COLORS = intArrayOf(rgb(1f, 0.74f, 0.36f), rgb(1f, 0.42f, 0.55f), rgb(0.55f, 0.40f, 1f))
        val TIDE_COLORS = intArrayOf(rgb(0.20f, 1f, 0.85f), rgb(0.25f, 0.55f, 1f), rgb(0.55f, 0.40f, 1f))
        /** Unused by the Classic-outline scenes, which keep their own colours. */
        val DOME_COLORS = intArrayOf(rgb(0.86f, 0.22f, 0.14f), rgb(0.86f, 0.22f, 0.14f), rgb(0.86f, 0.22f, 0.14f))
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class ScenePrograms {
    private val ridgeline = RuntimeShader(SCENE_PRELUDE + RIDGELINE_SKSL)
    private val cloudSea = RuntimeShader(SCENE_PRELUDE + CLOUD_SEA_SKSL)
    private val tide = RuntimeShader(SCENE_PRELUDE + TIDE_SKSL)
    private val veil = RuntimeShader(SCENE_PRELUDE + VEIL_SKSL)
    private val dunes = RuntimeShader(SCENE_PRELUDE + DUNES_SKSL)
    private val pines = RuntimeShader(SCENE_PRELUDE + PINE_SKSL)
    private val lake = RuntimeShader(SCENE_PRELUDE + LAKE_SKSL)
    private val lavender = RuntimeShader(SCENE_PRELUDE + LAVENDER_SKSL)
    private val swirl = RuntimeShader(SCENE_PRELUDE + SWIRL_SKSL)

    fun set(
        look: LobeLook, tune: LookTuning, edgeX: Float, noseX: Float, noseY: Float, inward: Float, depth: Float,
        half: Float, dp: Float, time: Float, alpha: Float, grow: Float, end: Float, long: Float,
        noseShift: Float, palette: IntArray, turn: Float,
    ): Shader? = runCatching {
        val shader = when (look) {
            LobeLook.RIDGELINE -> ridgeline.apply {
                setFloatUniform("uLayers", tune[LookParam.RIDGE_LAYERS].toFloat())
                setFloatUniform("uLines", tune.fraction(LookParam.RIDGE_LINES))
                setFloatUniform("uMist", tune.fraction(LookParam.RIDGE_MIST))
                setFloatUniform("uMoon", tune.fraction(LookParam.RIDGE_MOON))
                setFloatUniform("uGlow", tune.fraction(LookParam.RIDGE_GLOW))
                setFloatUniform("uFlow", tune.fraction(LookParam.RIDGE_FLOW))
            }
            LobeLook.CLOUD_SEA -> cloudSea.apply {
                setFloatUniform("uLayers", tune[LookParam.CLOUD_LAYERS].toFloat())
                setFloatUniform("uLining", tune.fraction(LookParam.CLOUD_LINING))
                setFloatUniform("uRays", tune.fraction(LookParam.CLOUD_RAYS))
                setFloatUniform("uGlow", tune.fraction(LookParam.CLOUD_GLOW))
                setFloatUniform("uFlow", tune.fraction(LookParam.CLOUD_FLOW))
            }
            LobeLook.TIDE -> tide.apply {
                setFloatUniform("uWaves", tune.fraction(LookParam.TIDE_WAVES))
                setFloatUniform("uCrest", tune.fraction(LookParam.TIDE_CREST))
                setFloatUniform("uCaustics", tune.fraction(LookParam.TIDE_CAUSTICS))
                setFloatUniform("uGlow", tune.fraction(LookParam.TIDE_GLOW))
                setFloatUniform("uFlow", tune.fraction(LookParam.TIDE_FLOW))
            }
            LobeLook.AURORA_VEIL -> veil.apply {
                setFloatUniform("uFolds", tune[LookParam.VEIL_FOLDS].toFloat())
                setFloatUniform("uFlow", tune.fraction(LookParam.VEIL_FLOW))
                setFloatUniform("uBright", tune.fraction(LookParam.VEIL_BRIGHT))
                color("uHem", palette[0])
                color("uMid", palette[1])
                color("uTop", palette[2])
            }
            LobeLook.DUNES -> dunes.apply {
                setFloatUniform("uCount", tune[LookParam.DUNES_COUNT].toFloat())
                setFloatUniform("uRipples", tune.fraction(LookParam.DUNES_RIPPLES))
                setFloatUniform("uSun", tune.fraction(LookParam.DUNES_SUN))
                setFloatUniform("uGlow", tune.fraction(LookParam.DUNES_GLOW))
                setFloatUniform("uFlow", tune.fraction(LookParam.DUNES_FLOW))
            }
            LobeLook.PINE_VALLEY -> pines.apply {
                setFloatUniform("uRidges", tune[LookParam.PINE_RIDGES].toFloat())
                setFloatUniform("uMist", tune.fraction(LookParam.PINE_MIST))
                setFloatUniform("uRays", tune.fraction(LookParam.PINE_RAYS))
                setFloatUniform("uFlow", tune.fraction(LookParam.PINE_FLOW))
            }
            LobeLook.MIRROR_LAKE -> lake.apply {
                setFloatUniform("uAurora", tune.fraction(LookParam.LAKE_AURORA))
                setFloatUniform("uRipples", tune.fraction(LookParam.LAKE_RIPPLES))
                setFloatUniform("uMountains", tune.fraction(LookParam.LAKE_MOUNTAINS))
                setFloatUniform("uFlow", tune.fraction(LookParam.LAKE_FLOW))
            }
            LobeLook.LAVENDER -> lavender.apply {
                setFloatUniform("uRows", tune.fraction(LookParam.LAV_ROWS))
                setFloatUniform("uBreeze", tune.fraction(LookParam.LAV_BREEZE))
                setFloatUniform("uSun", tune.fraction(LookParam.LAV_SUN))
                setFloatUniform("uFlow", tune.fraction(LookParam.LAV_FLOW))
            }
            LobeLook.STARRY_SWIRL -> swirl.apply {
                setFloatUniform("uSwirl", tune.fraction(LookParam.SWIRL_AMOUNT))
                setFloatUniform("uStars", tune.fraction(LookParam.SWIRL_STARS))
                setFloatUniform("uStrokes", tune.fraction(LookParam.SWIRL_STROKES))
                setFloatUniform("uFlow", tune.fraction(LookParam.SWIRL_FLOW))
            }
            else -> return@runCatching null
        }
        shader.maybe("uTurn", turn)
        if (look != LobeLook.AURORA_VEIL) {
            shader.color("uC1", palette[0])
            shader.color("uC2", palette[1])
            shader.color("uC3", palette[2])
        }
        // Shared inputs a scene doesn't read may be compiled away, so each is set on its own.
        shader.maybe("uEdgeX", edgeX)
        shader.maybe("uNose", noseX, noseY)
        shader.maybe("uInward", inward)
        shader.maybe("uDepth", depth)
        shader.maybe("uHalf", half)
        shader.maybe("uDp", dp)
        shader.maybe("uTime", time)
        shader.maybe("uAlpha", alpha)
        shader.maybe("uGrow", grow)
        shader.maybe("uEnd", end)
        shader.maybe("uLong", long)
        shader.maybe("uShift", depth / dp, 0f)
        shader.maybe("uNoseShift", noseShift)
        shader
    }.getOrNull()

    private fun RuntimeShader.maybe(name: String, vararg values: Float) {
        runCatching { setFloatUniform(name, values) }
    }

    private fun RuntimeShader.color(name: String, color: Int) {
        runCatching { setFloatUniform(name, Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f) }
    }
}

private const val SCENE_PRELUDE = """
uniform float uEdgeX;
uniform float2 uNose;
uniform float uInward;
uniform float uDepth;
uniform float uHalf;
uniform float uDp;
uniform float uTime;
uniform float uAlpha;
uniform float uGrow;
uniform float uEnd;
uniform float uLong;
uniform float2 uShift;
uniform half3 uC1;
uniform half3 uC2;
uniform half3 uC3;

float hash21(float2 p) {
    p = fract(p * float2(234.34, 435.345));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    // Corners go through floor before hashing so neighbouring cells hash the same number; the
    // GPU compiler rewriting (i + 1) * k left hard steps along cell edges (see ShowpieceLobeLooks).
    float a = hash21(floor(i + float2(0.5, 0.5)));
    float b = hash21(floor(i + float2(1.5, 0.5)));
    float c = hash21(floor(i + float2(0.5, 1.5)));
    float d = hash21(floor(i + float2(1.5, 1.5)));
    float2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm3(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        v += a * vnoise(p);
        p = float2(0.8 * p.x - 0.6 * p.y, 0.6 * p.x + 0.8 * p.y) * 2.03 + float2(17.1, 9.2);
        a *= 0.5;
    }
    return v / 0.875;
}

float fbm2(float2 p) {
    return (vnoise(p) * 0.5 + vnoise(p * 2.03 + float2(17.1, 9.2)) * 0.25) / 0.75;
}

float sceneX(float2 fc) { return (fc.x - uEdgeX) * uInward / uDp; }
float sceneY(float2 fc) { return (fc.y - uNose.y) / uDp; }
float sceneU(float2 fc) { return (fc.x - uEdgeX) * uInward / max(uDepth, 1.0); }
float sceneV(float2 fc) { return (fc.y - uNose.y) / max(uHalf, 1.0); }

// The free-shape scenes (all but the veil) draw their own outline over Classic's profile: low
// along the edge, one big bulge at the thumb. uDepth is their reach, uNose.y the lobe centre.
uniform float uNoseShift;
uniform float uTurn;

float freeAcross(float2 fc, float x) { return (fc.y - uNose.y) - uNoseShift * clamp(x, 0.0, 1.0); }

float3 tone(float3 c) { return 1.0 - exp(-c * 1.35); }

// Turns a colour's hue by [a] radians around the grey axis, keeping its brightness.
float3 hueRotate(float3 c, float a) {
    float3 k = float3(0.57735);
    float ca = cos(a);
    return c * ca + cross(k, c) * sin(a) + k * dot(k, c) * (1.0 - ca);
}

float tanhApprox(float x) {
    float e = exp(2.0 * clamp(x, -10.0, 10.0));
    return (e - 1.0) / (e + 1.0);
}

float profile(float an) {
    return (0.14 + 0.86 * exp(-an * an * 1.5)) * (1.0 - smoothstep(1.1, 2.3, abs(an)));
}
"""

private const val RIDGELINE_SKSL = """
uniform float uLayers;
uniform float uLines;
uniform float uMist;
uniform float uMoon;
uniform float uGlow;
uniform float uFlow;

half4 main(float2 fc) {
    float along = (fc.x - uEdgeX) * uInward;
    if (along < -2.0 * uDp) return half4(0.0);
    float x = along / max(uDepth, 1.0);
    float across = freeAcross(fc, x);
    float an = across / max(uHalf, 1.0);
    float s = across / uDp;
    float A = along / uDp;
    float rDp = uDepth / uDp;
    float H = uHalf / uDp;
    float P = profile(an);
    float t = uTime * uFlow;
    float3 farC = float3(uC1);
    float3 midC = float3(uC2);
    float3 nearC = float3(uC3);
    float3 light = float3(0.0);
    float a = 0.0;
    float outer = 0.0;
    // Mountain ranges grow out of the edge, far ones tallest, each drawn in fine glowing
    // contour lines that drift slowly down toward the edge under a crisp bright crest.
    for (int i = 0; i < 6; i++) {
        float fi = float(i);
        if (fi < uLayers) {
            float d = fi / max(uLayers - 1.0, 1.0);
            float crest = rDp * P * (1.0 - 0.36 * d) * (0.62 + 0.38 * fbm2(float2((s + fi * 37.0) * (0.014 + 0.008 * d), fi * 2.3)));
            if (i == 0) outer = crest;
            float depthIn = crest - A;
            float inside = smoothstep(-0.5, 0.5, depthIn);
            float3 c = d < 0.5 ? mix(farC, midC, d * 2.0) : mix(midC, nearC, (d - 0.5) * 2.0);
            float3 body = float3(0.02, 0.02, 0.05) + c * 0.06 * exp(-max(depthIn, 0.0) / 10.0);
            float spacing = 2.6 + 0.8 * d;
            float ph = (depthIn + t * 0.9 + 2.5 * fbm2(float2(s * 0.03, fi))) / spacing;
            float lines = pow(0.5 + 0.5 * cos(ph * 6.2831853), 14.0) * exp(-max(depthIn, 0.0) / (14.0 + 10.0 * (1.0 - d))) * 0.7;
            float hem = exp(-pow(depthIn / 0.55, 2.0)) * 1.3 + exp(-pow(depthIn / 2.5, 2.0)) * 0.25;
            float3 layer = body + c * (lines + hem) * uLines;
            light = mix(light, layer, inside);
            a = max(a, inside);
            // Mist glowing in the valley at the foot of each range.
            float drift = fbm2(float2(s * 0.025 - t * 0.06 * (1.0 + d), A * 0.05 + fi));
            float band = exp(-pow((depthIn - crest * 0.5) / (5.0 + 5.0 * d), 2.0)) * inside * uMist * (0.3 + 0.7 * drift) * 0.35;
            light += c * band;
        }
    }
    // Dusk glow spilling past the outer range, and the moon rising in it.
    float spill = exp(min(outer - A, 0.0) / (8.0 + 16.0 * uGlow)) * (1.0 - a) * uGlow * 0.55 * exp(-abs(an) * 0.6);
    float rise = clamp(uGrow * 0.7 + uLong * 0.3, 0.0, 1.0);
    float md = length(float2(A - (rDp * (0.95 + 0.05 * rise) + 4.0), s + (0.25 + 0.15 * rise) * H));
    float mR = 3.5 + 2.5 * uMoon;
    float vis = uMoon * smoothstep(0.1, 0.5, rise) * (1.0 - a);
    float moon = smoothstep(mR + 0.5, mR - 0.5, md) * vis;
    float mhalo = exp(-max(md - mR, 0.0) / 5.0) * 0.5 * vis;
    float3 col = tone(light) * a + mix(midC, farC, 0.35) * spill * 0.8 + float3(1.0, 0.95, 0.88) * moon + float3(0.9, 0.9, 1.0) * mhalo * 0.6;
    float alpha = clamp(a + (spill * 0.6 + moon + mhalo * 0.5) * (1.0 - a), 0.0, 1.0);
    float endF = (1.0 - smoothstep(0.6, 1.0, uEnd)) * uAlpha;
    return half4(half3(col * endF), half(alpha * endF));
}
"""

private const val CLOUD_SEA_SKSL = """
uniform float uLayers;
uniform float uLining;
uniform float uRays;
uniform float uGlow;
uniform float uFlow;

half4 main(float2 fc) {
    float along = (fc.x - uEdgeX) * uInward;
    if (along < -2.0 * uDp) return half4(0.0);
    float x = along / max(uDepth, 1.0);
    float across = freeAcross(fc, x);
    float an = across / max(uHalf, 1.0);
    float s = across / uDp;
    float A = along / uDp;
    float rDp = uDepth / uDp;
    float P = profile(an);
    float t = uTime * uFlow;
    float3 gold = float3(uC1);
    float3 rose = float3(uC2);
    float3 violet = float3(uC3);
    float2 sun = float2(rDp * 0.8, 0.0);
    float sd = length(float2(A, s) - sun);
    float3 light = float3(0.0);
    float a = 0.0;
    // Banks of billows, the front one gold, the ones behind rose and violet, each with a bright
    // silver lining and wisps lying along it, lit by a sun hidden behind them at the thumb.
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        if (fi < uLayers) {
            float q = fi / max(uLayers - 1.0, 1.0);
            float sc = 0.92 - 0.4 * q;
            float puff = pow(abs(sin(s * (0.085 + 0.02 * fi) + fi * 1.7 + fbm2(float2(s * 0.02, t * 0.05 + fi)) * 3.0 + t * 0.12)), 0.55) * 0.075;
            float xb = P * sc * (0.86 + puff + (fbm2(float2(s * 0.022 + t * 0.04 + fi * 5.0, 2.0 + fi)) - 0.5) * 0.16);
            float dIn = (xb - x) * rDp;
            float inside = smoothstep(-0.6, 0.6, dIn);
            float3 c = q < 0.5 ? mix(gold, rose, q) : mix(rose, violet, (q - 0.5) * 1.2);
            float near = exp(-sd / (30.0 + 30.0 * uGlow));
            float wisp = smoothstep(0.35, 0.9, fbm3(float2(s * 0.04 + t * 0.05 + fi * 9.0, dIn * 0.55))) * exp(-max(dIn, 0.0) / 16.0) * 0.55;
            float lining = exp(-max(dIn, 0.0) / 0.8) * (0.6 + 0.9 * near);
            float3 body = float3(0.05, 0.03, 0.09) + c * (0.05 + 0.08 * exp(-max(dIn, 0.0) / 12.0));
            float3 layer = body + c * (wisp + lining) * uLining;
            light = mix(light, layer, inside);
            a = max(a, inside);
        }
    }
    float ang = atan(s - sun.y, A - sun.x);
    float rays = smoothstep(0.45, 0.95, fbm2(float2(ang * 14.0 + t * 0.04, 3.0))) * exp(-max(sd - 6.0, 0.0) / (30.0 + 50.0 * uGlow)) * uRays;
    float core = exp(-sd / (9.0 + 9.0 * uGlow)) * uGlow;
    float glow = (core * 0.9 + rays * 0.8) * (1.0 - a);
    float3 col = tone(light) * a + mix(gold, rose, 0.3) * glow;
    float alpha = clamp(a + glow * 0.6 * (1.0 - a), 0.0, 1.0);
    float endF = (1.0 - smoothstep(0.65, 1.0, uEnd)) * uAlpha;
    return half4(half3(col * endF), half(alpha * endF));
}
"""

private const val TIDE_SKSL = """
uniform float uWaves;
uniform float uCrest;
uniform float uCaustics;
uniform float uGlow;
uniform float uFlow;

half4 main(float2 fc) {
    float along = (fc.x - uEdgeX) * uInward;
    if (along < -2.0 * uDp) return half4(0.0);
    float x = along / max(uDepth, 1.0);
    float across = freeAcross(fc, x);
    float an = across / max(uHalf, 1.0);
    float s = across / uDp;
    float rDp = uDepth / uDp;
    float t = uTime * uFlow;
    float wave = (sin(s * 0.05 + t * 1.1) * 0.025 + sin(s * 0.11 - t * 0.8) * 0.012) * uWaves;
    // Letting go, the swell drains back into the edge.
    float xb = profile(an) * (0.92 + wave) * (1.0 - 0.35 * uEnd);
    float dIn = (xb - x) * rDp;
    float inside = smoothstep(-0.5, 0.5, dIn);
    float3 c = mix(mix(float3(uC1), float3(uC2), smoothstep(0.0, 18.0, dIn)), float3(uC3), smoothstep(14.0, 40.0, dIn) * 0.6);
    // Fine lines of water running down the face of the swell, under a foaming, glowing crest.
    float ph = (dIn + 4.0 * fbm2(float2(s * 0.05, t * 0.1)) + t * 1.6) / 2.4;
    float lines = pow(0.5 + 0.5 * cos(ph * 6.2831853), 10.0) * (0.25 + 0.75 * exp(-max(dIn, 0.0) / (26.0 + 18.0 * uCrest))) * 0.8;
    float foam = smoothstep(0.4, 0.8, fbm3(float2(s * 0.5 - t * 0.3, dIn * 0.4))) * exp(-max(dIn, 0.0) / 2.2) * 0.8;
    float hem = exp(-pow(dIn / 0.55, 2.0)) * 1.3;
    float pulse = 0.75 + 0.25 * sin(s * 0.05 - t * 1.3);
    float2 p = float2(x * rDp, s) * 0.09;
    float c1 = 1.0 - abs(fbm2(p + float2(t * 0.15, t * 0.1)) * 2.0 - 1.0);
    float c2 = 1.0 - abs(fbm2(p * 1.3 - float2(t * 0.12, -t * 0.07) + 5.0) * 2.0 - 1.0);
    float caus = pow(c1 * c2, 6.0) * 0.6 * uCaustics * smoothstep(8.0, 30.0, dIn);
    float3 light = float3(0.005, 0.02, 0.06) + c * 0.05 + c * ((lines + foam + hem) * pulse * uCrest + caus * 0.25);
    float spill = exp(min(dIn, 0.0) / (5.0 + 10.0 * uGlow)) * (1.0 - inside) * uGlow * 0.55 * pulse;
    float3 col = tone(light) * inside + float3(uC1) * spill * 0.7;
    float alpha = clamp(inside * 0.95 + spill * 0.5 * (1.0 - inside), 0.0, 1.0);
    float endF = (1.0 - smoothstep(0.8, 1.0, uEnd)) * uAlpha;
    return half4(half3(col * endF), half(alpha * endF));
}
"""

private const val VEIL_SKSL = """
uniform float uFolds;
uniform float uFlow;
uniform float uBright;
uniform half3 uHem;
uniform half3 uMid;
uniform half3 uTop;

half4 main(float2 fc) {
    float X = sceneX(fc);
    float Y = sceneY(fc);
    float u = sceneU(fc);
    float v = sceneV(fc);
    float H = uHalf / uDp;
    float t = uTime * uFlow;
    float3 light = float3(0.0);
    // Three curtains stacked down the window, each a bright wavy hem with rays rising above it.
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float hemY = (-0.35 + 0.45 * fi) * H
            + sin(X * 0.03 * uFolds + t * (0.5 + 0.15 * fi) + fi * 2.0) * 0.03 * H
            + (fbm3(float2(X * 0.022 + fi * 5.0, t * 0.1)) - 0.5) * 0.2 * H;
        float above = hemY - Y;
        float rays = 0.4 + 0.6 * smoothstep(0.3, 0.85, fbm3(float2(X * 0.32 + fi * 11.0 + t * 0.08, Y * 0.015 - t * 0.05)));
        float fold = 0.55 + 0.45 * sin(X * 0.06 * uFolds - t * 0.7 + fi * 1.3);
        float curtain = above > 0.0 ? exp(-above / (0.32 * H)) * rays * fold : exp(above / 1.6) * 0.6;
        float hem = exp(-pow(above / 2.2, 2.0)) * (0.45 + 0.55 * fold);
        float3 c = mix(float3(uHem), float3(uMid), smoothstep(0.0, 0.18 * H, above));
        c = mix(c, float3(uTop), smoothstep(0.15 * H, 0.45 * H, above));
        light += (c * curtain * 1.3 + float3(uHem) * hem * 0.7) * (1.0 - 0.2 * fi);
    }
    // Letting go, the light goes out from the bottom up.
    float fromTop = (1.0 - v) * 0.5;
    float lit = smoothstep(uEnd * 1.3 - 0.25, uEnd * 1.3 - 0.05, fromTop);
    light *= uBright * lit;
    float3 night = mix(float3(0.02, 0.03, 0.09), float3(0.07, 0.05, 0.16), clamp(-v * 0.5 + 0.5, 0.0, 1.0));
    float3 col = 1.0 - exp(-(night + light) * 1.3);
    float a = uAlpha * 0.92 * (1.0 - smoothstep(0.85, 1.0, uEnd));
    return half4(half3(col * a), half(a));
}
"""

private const val DUNES_SKSL = """
uniform float uCount;
uniform float uRipples;
uniform float uSun;
uniform float uGlow;
uniform float uFlow;

float duneTop(float X, float fi, float d, float H, float horizon) {
    float base = horizon + 0.04 * H + d * 0.62 * H;
    return base - (0.07 + 0.07 * d) * H * (sin(X * (0.035 - 0.012 * d) + fi * 2.1) * 0.5 + 0.5)
        - (fbm2(float2(X * 0.018 + fi * 7.0, fi * 1.3)) - 0.5) * 0.12 * H;
}

half4 main(float2 fc) {
    float X = sceneX(fc);
    float Y = sceneY(fc);
    float H = uHalf / uDp;
    float D = uDepth / uDp;
    float t = uTime * uFlow;
    float horizon = -0.18 * H;
    float hz = clamp((Y + H) / (horizon + H), 0.0, 1.0);
    float3 sky = mix(float3(0.46, 0.40, 0.66), float3(0.96, 0.66, 0.52), pow(hz, 1.3));
    float sd = length(float2(X - 0.62 * D, Y - (horizon - 0.06 * H)));
    sky += float3(1.0, 0.82, 0.55) * (exp(-sd * sd / 500.0) * 0.5 * uGlow + smoothstep(6.5, 5.5, sd) * 0.7 * uSun);
    float3 col = sky;
    // Dunes one behind another: faces toward the low sun glow warm, lee sides fall into rose
    // shadow, and fine wind ripples drift across the sand.
    for (int i = 0; i < 5; i++) {
        float fi = float(i);
        if (fi < uCount) {
            float d = fi / max(uCount - 1.0, 1.0);
            float top = duneTop(X, fi, d, H, horizon);
            float slope = duneTop(X + 0.5, fi, d, H, horizon) - duneTop(X - 0.5, fi, d, H, horizon);
            float inside = smoothstep(top - 0.5, top + 0.5, Y);
            float side = 0.5 + 0.5 * tanhApprox(slope * 5.0);
            float3 lit = mix(float3(0.98, 0.70, 0.44), float3(0.92, 0.58, 0.42), d);
            float3 shade = mix(float3(0.70, 0.46, 0.50), float3(0.52, 0.32, 0.38), d);
            float depthIn = max(Y - top, 0.0);
            float3 face = mix(shade, lit, side * (0.6 + 0.4 * exp(-depthIn / 14.0)));
            float rip = pow(0.5 + 0.5 * sin(depthIn * 1.4 + X * 0.18 + 3.0 * fbm2(float2(X * 0.05, Y * 0.05)) - t * 0.8), 6.0) * exp(-depthIn / 24.0);
            face = face * (1.0 - 0.16 * rip * uRipples) + float3(1.0, 0.86, 0.66) * rip * 0.14 * uRipples * side;
            face += float3(1.0, 0.9, 0.72) * exp(-pow((Y - top) / 0.8, 2.0)) * 0.4 * side;
            face = mix(face, sky, 0.35 * (1.0 - d) * exp(-depthIn / 12.0));
            col = mix(col, face, inside);
        }
    }
    col = mix(col, float3(0.96, 0.70, 0.55), uEnd * 0.7);
    col = hueRotate(col, uTurn);
    float a = 0.97 * (1.0 - smoothstep(0.75, 1.0, uEnd)) * uAlpha;
    return half4(half3(clamp(col, 0.0, 1.0) * a), half(a));
}
"""

private const val PINE_SKSL = """
uniform float uRidges;
uniform float uMist;
uniform float uRays;
uniform float uFlow;

half4 main(float2 fc) {
    float X = sceneX(fc);
    float Y = sceneY(fc);
    float H = uHalf / uDp;
    float D = uDepth / uDp;
    float t = uTime * uFlow;
    float horizon = -0.25 * H;
    float hz = clamp((Y + H) / (horizon + 0.3 * H + H), 0.0, 1.0);
    float3 col = mix(float3(0.50, 0.66, 0.72), float3(0.90, 0.88, 0.80), pow(hz, 1.2));
    // Forested ridges fading into the morning haze, a fringe of soft pines along each crest and
    // mist drifting in the valleys between them.
    for (int i = 0; i < 5; i++) {
        float fi = float(i);
        if (fi < uRidges) {
            float d = fi / max(uRidges - 1.0, 1.0);
            float base = horizon + d * 0.62 * H;
            float ridge = base - (0.08 + 0.1 * d) * H * fbm2(float2(X * (0.02 + 0.01 * d) + fi * 5.0, fi * 2.0));
            float cell = X / (2.2 + 1.6 * d);
            float ci = floor(cell);
            float f = cell - ci - 0.5;
            float hgt = (0.5 + 0.5 * hash21(float2(ci + fi * 13.0, 7.0))) * (3.0 + 5.0 * d);
            float top = min(ridge, ridge - hgt * pow(max(1.0 - abs(f) * 2.2, 0.0), 1.3));
            float inside = smoothstep(top - 0.4, top + 0.4, Y);
            float3 c = mix(float3(0.48, 0.62, 0.66), float3(0.13, 0.26, 0.27), pow(d, 0.8));
            c = mix(c, float3(0.80, 0.88, 0.82), 0.12 * (1.0 - d) * exp(-max(Y - top, 0.0) / 8.0));
            col = mix(col, c, inside);
            float mist = exp(-pow((Y - (base + 0.06 * H)) / (4.0 + 4.0 * d), 2.0)) * uMist
                * (0.35 + 0.65 * fbm2(float2(X * 0.03 - t * 0.06 * (1.0 + d), Y * 0.05 + fi))) * (1.0 - 0.4 * d);
            col = mix(col, float3(0.88, 0.92, 0.90), clamp(mist * 0.8, 0.0, 1.0));
        }
    }
    float ang = atan(Y + 1.3 * H, X + 0.4 * D);
    float rays = smoothstep(0.55, 0.95, fbm2(float2(ang * 18.0, t * 0.05))) * uRays * 0.22 * clamp(1.0 - (Y + H) / (2.0 * H), 0.0, 1.0);
    col += float3(1.0, 0.96, 0.82) * rays;
    col = mix(col, float3(0.88, 0.92, 0.90), uEnd * 0.75);
    col = hueRotate(col, uTurn);
    float a = 0.97 * (1.0 - smoothstep(0.75, 1.0, uEnd)) * uAlpha;
    return half4(half3(clamp(col, 0.0, 1.0) * a), half(a));
}
"""

private const val LAKE_SKSL = """
uniform float uAurora;
uniform float uRipples;
uniform float uMountains;
uniform float uFlow;

float3 lakeSky(float Xs, float Ys, float H, float horizon, float t) {
    float hz = clamp((Ys + H) / (horizon + H), 0.0, 1.0);
    float3 c = mix(float3(0.16, 0.20, 0.40), float3(0.42, 0.46, 0.66), pow(hz, 1.4));
    float bandY = -0.45 * H + sin(Xs * 0.05 + t * 0.4) * 0.06 * H + (fbm2(float2(Xs * 0.03, t * 0.1)) - 0.5) * 0.12 * H;
    float band = exp(-pow((Ys - bandY) / (0.07 * H), 2.0));
    float rays = 0.6 + 0.4 * smoothstep(0.3, 0.8, fbm3(float2(Xs * 0.3, Ys * 0.02 - t * 0.05)));
    c += float3(0.35, 0.95, 0.70) * band * rays * uAurora * 0.8;
    c += float3(0.6, 0.45, 1.0) * exp(-pow((Ys + 0.62 * H) / (0.1 * H), 2.0)) * rays * uAurora * 0.35;
    float mt = horizon - (0.06 + 0.14 * fbm2(float2(Xs * 0.03, 2.0))) * H * uMountains;
    if (Ys > mt) {
        c = float3(0.10, 0.12, 0.24) + float3(0.3, 0.5, 0.6) * exp(-(Ys - mt) / 2.0) * 0.25;
    }
    return c;
}

half4 main(float2 fc) {
    float X = sceneX(fc);
    float Y = sceneY(fc);
    float H = uHalf / uDp;
    float D = uDepth / uDp;
    float t = uTime * uFlow;
    float horizon = 0.05 * H;
    float3 col;
    if (Y < horizon) {
        col = lakeSky(X, Y, H, horizon, t);
    } else {
        // The sky mirrored in the lake, broken by slow ripples and a ring now and then.
        float wob = sin(Y * 0.9 - t * 1.2) * 0.6 * uRipples + (fbm2(float2(X * 0.1, Y * 0.3 - t * 0.4)) - 0.5) * 1.5 * uRipples;
        col = lakeSky(X + wob, 2.0 * horizon - Y, H, horizon, t) * 0.72 + float3(0.02, 0.04, 0.08);
        float ph = fract(t * 0.25);
        float rc = length(float2(X - 0.45 * D, (Y - (horizon + 0.35 * H)) * 2.2));
        col += float3(0.6, 0.8, 0.9) * exp(-pow((rc - ph * 40.0) / 1.2, 2.0)) * (1.0 - ph) * 0.5 * uRipples;
    }
    col += float3(0.7, 0.8, 1.0) * exp(-pow((Y - horizon) / 0.6, 2.0)) * 0.25;
    col = mix(col, float3(0.30, 0.34, 0.52), uEnd * 0.7);
    col = hueRotate(col, uTurn);
    float a = 0.97 * (1.0 - smoothstep(0.75, 1.0, uEnd)) * uAlpha;
    return half4(half3(clamp(col, 0.0, 1.0) * a), half(a));
}
"""

private const val LAVENDER_SKSL = """
uniform float uRows;
uniform float uBreeze;
uniform float uSun;
uniform float uFlow;

half4 main(float2 fc) {
    float X = sceneX(fc);
    float Y = sceneY(fc);
    float H = uHalf / uDp;
    float D = uDepth / uDp;
    float t = uTime * uFlow;
    float horizon = -0.22 * H;
    float hz = clamp((Y + H) / (horizon + H), 0.0, 1.0);
    float3 sky = mix(float3(0.60, 0.52, 0.78), float3(0.99, 0.78, 0.55), pow(hz, 1.5));
    float sd = length(float2(X - 0.55 * D, Y - horizon));
    sky += float3(1.0, 0.86, 0.6) * (exp(-sd * sd / 600.0) * 0.55 * uSun + smoothstep(6.0, 5.0, sd) * 0.6 * uSun);
    float3 col = sky;
    if (Y > horizon) {
        // Rows running to the horizon, a breeze rippling through them, blossoms near the front.
        float depth = max(Y - horizon, 0.3);
        float sway = sin(depth * 0.25 - t * 1.6 + X * 0.05) * 0.25 * uBreeze * exp(-depth / 40.0);
        float stripe = 0.5 + 0.5 * cos(((X - 0.55 * D) / depth * uRows + sway) * 6.2831853);
        float flower = smoothstep(0.35, 0.8, stripe);
        float3 lav = mix(float3(0.55, 0.42, 0.82), float3(0.70, 0.52, 0.92), fbm2(float2(X * 0.4, Y * 0.4)));
        float3 field = mix(float3(0.22, 0.30, 0.22), lav, flower);
        float speck = smoothstep(0.6, 0.85, vnoise(float2(X * 1.5 + sway * 4.0, Y * 1.5))) * flower * smoothstep(10.0, 40.0, depth);
        field += float3(0.85, 0.7, 1.0) * speck * 0.35;
        col = mix(field, float3(0.95, 0.75, 0.70), exp(-depth / 10.0) * 0.7);
    }
    col = mix(col, float3(0.95, 0.78, 0.70), uEnd * 0.7);
    col = hueRotate(col, uTurn);
    float a = 0.97 * (1.0 - smoothstep(0.75, 1.0, uEnd)) * uAlpha;
    return half4(half3(clamp(col, 0.0, 1.0) * a), half(a));
}
"""

private const val SWIRL_SKSL = """
uniform float uSwirl;
uniform float uStars;
uniform float uStrokes;
uniform float uFlow;

float3 star(float3 col, float r, float t) {
    float core = smoothstep(2.6, 1.8, r) * 0.9;
    float glow = exp(-r / (3.5 + 2.5 * uStars)) * 0.7;
    float rings = pow(0.5 + 0.5 * cos(r * 1.4 - t * 1.2), 4.0) * exp(-r / 9.0) * 0.45;
    return mix(col, float3(1.0, 0.84, 0.38), clamp((core + glow * 0.8 + rings * 0.6) * uStars, 0.0, 1.0));
}

half4 main(float2 fc) {
    float X = sceneX(fc);
    float Y = sceneY(fc);
    float H = uHalf / uDp;
    float D = uDepth / uDp;
    float t = uTime * uFlow;
    // A current running along the edge, wound into whirls around two stars; the strokes follow
    // its stream lines and break into short dabs of paint.
    float2 c1 = float2(0.55 * D, -0.28 * H);
    float2 c2 = float2(0.32 * D, 0.32 * H);
    float psi = Y * 0.35 + (fbm2(float2(X * 0.03 + t * 0.04, Y * 0.03)) - 0.5) * 10.0;
    float r1 = length(float2(X, Y) - c1) + 0.5;
    float r2 = length(float2(X, Y) - c2) + 0.5;
    psi += uSwirl * 14.0 * log(r1) * exp(-r1 / 38.0);
    psi -= 0.8 * uSwirl * 14.0 * log(r2) * exp(-r2 / 38.0);
    float bands = 0.5 + 0.5 * sin(psi * 1.3 - t * 0.6);
    float dab = smoothstep(0.25, 0.75, vnoise(float2(psi * 2.5, (X + Y) * 0.35)));
    float3 col = mix(float3(0.14, 0.24, 0.52), float3(0.30, 0.48, 0.80), bands);
    col = mix(col, float3(0.62, 0.76, 0.95), smoothstep(0.75, 1.0, bands) * dab * 0.6 * uStrokes);
    col *= 0.9 + 0.1 * dab;
    col = star(col, r1 - 0.5, t);
    col = star(col, r2 - 0.5, t);
    col = star(col, length(float2(X - 0.78 * D, Y - 0.02 * H)), t);
    col = star(col, length(float2(X - 0.2 * D, Y + 0.6 * H)), t);
    col = star(col, length(float2(X - 0.7 * D, Y - 0.55 * H)), t);
    col = mix(col, float3(0.30, 0.40, 0.65), uEnd * 0.7);
    col = hueRotate(col, uTurn);
    float a = 0.97 * (1.0 - smoothstep(0.75, 1.0, uEnd)) * uAlpha;
    return half4(half3(clamp(col, 0.0, 1.0) * a), half(a));
}
"""
