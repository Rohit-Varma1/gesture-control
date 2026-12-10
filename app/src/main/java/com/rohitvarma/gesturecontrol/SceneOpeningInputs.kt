package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.createBitmap
import kotlin.math.log2

/**
 * What the two scene openings (Evening stones and Night city, round thirteen, 2026-11-02) give their one
 * program besides the live grid: the app picture with its blurred levels, Visual Recents' backdrop, the
 * status strip's own ground and Recents' own status icons. Bound under the same names as Planetrise's, and
 * read through [SCENE_INPUTS_AGSL]. Main thread only.
 *
 * Both scenes draw the cards themselves from the grid as it is laid out (the cards' poses are the identity
 * while the scene plays), so a card's face is exactly the card, and when the scene has gone the grid is
 * left as it is.
 */
internal class SceneInputs {
    private val levels = GlassSwellLevels()
    private var appFor: Bitmap? = null
    private var appRectFor = Rect.Zero
    private var appShader: Shader? = null
    private var levelsFor: GlassSwellLevels.Made? = null
    private var atlasShader: Shader? = null
    private var backFor: Bitmap? = null
    private var backRectFor = Rect.Zero
    private var backShader: Shader? = null
    private var groundFor: Bitmap? = null
    private var groundRectFor = Rect.Zero
    private var groundShader: Shader? = null
    private var iconsFor: Bitmap? = null
    private var iconsWidthFor = 0f
    private var iconsShader: Shader? = null
    private var blank: Shader? = null
    private val matrix = Matrix()

    fun prepare(picture: Bitmap?) {
        if (picture == null || picture.isRecycled) levels.clear() else levels.start(picture)
    }

    fun release() {
        levels.clear()
        appFor = null
        appShader = null
        levelsFor = null
        atlasShader = null
        backFor = null
        backShader = null
        groundFor = null
        groundShader = null
        iconsFor = null
        iconsShader = null
    }

    /** Binds every input and the uniforms [SCENE_INPUTS_AGSL] reads, for [f]. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun bind(shader: RuntimeShader, f: SpectacleFrame) {
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        val u = f.size.width / 1080f
        shader.setFloatUniform("uSizePx", f.size.width, f.size.height)
        shader.setFloatUniform("uU", u)
        val appLod = bindApp(shader, picture, f.appRect, u)
        bindBack(shader, f)
        val barEnd = if (picture != null && f.statusBarPx > 0f && f.appRect.height > 0f) {
            f.appRect.top + f.statusBarPx * f.appRect.height / picture.height
        } else {
            -1f
        }
        bindGround(shader, f, barEnd)
        bindIcons(shader, f)
        shader.setFloatUniform("uBandEnd", barEnd)
        shader.setFloatUniform("uAppBox", f.appRect.left, f.appRect.top, f.appRect.right, f.appRect.bottom)
        shader.setFloatUniform("uAppLod", appLod)
        shader.setFloatUniform("uHasBlur", if (picture != null) levels.fade() else 0f)
        shader.setFloatUniform("uNoApp", if (picture == null) 1f else 0f)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun unbind(shader: RuntimeShader) {
        val none = blankShader()
        for (name in CHILDREN) runCatching { shader.setInputShader(name, none) }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindApp(shader: RuntimeShader, picture: Bitmap?, rect: Rect, u: Float): Float {
        if (picture == null || rect.width <= 0f || rect.height <= 0f) {
            val none = blankShader()
            shader.setInputShader("app0", none)
            shader.setInputShader("atlas", none)
            shader.setFloatUniform("uAppMap", 0f, 0f, 1f, 1f)
            shader.setFloatUniform("uAppPx", 1f)
            for (k in 0 until GlassSwellLevels.LEVELS) shader.setFloatUniform(LEVEL_UNIFORMS[k], 0f, 0f, 1f, 1f)
            return 0f
        }
        levels.start(picture)
        if (picture !== appFor || rect != appRectFor) {
            appShader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
                matrix.setScale(rect.width / picture.width, rect.height / picture.height)
                matrix.postTranslate(rect.left, rect.top)
                setLocalMatrix(matrix)
            }
            appFor = picture
            appRectFor = rect
        }
        val made = levels.levels
        if (made !== levelsFor) {
            atlasShader = made?.let {
                BitmapShader(it.atlas, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    filterMode = BitmapShader.FILTER_MODE_LINEAR
                }
            }
            levelsFor = made
        }
        shader.setInputShader("app0", appShader!!)
        shader.setInputShader("atlas", atlasShader ?: blankShader())
        shader.setFloatUniform("uAppMap", rect.left, rect.top, 1f / rect.width, 1f / rect.height)
        shader.setFloatUniform("uAppPx", rect.width / picture.width)
        val cells = made?.cells
        for (k in 0 until GlassSwellLevels.LEVELS) {
            if (cells != null) {
                shader.setFloatUniform(LEVEL_UNIFORMS[k], cells[k * 4], cells[k * 4 + 1], cells[k * 4 + 2], cells[k * 4 + 3])
            } else {
                shader.setFloatUniform(LEVEL_UNIFORMS[k], 0f, 0f, 1f, 1f)
            }
        }
        return log2(u * picture.width / rect.width)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindBack(shader: RuntimeShader, f: SpectacleFrame) {
        val bitmap = f.backdrop?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (bitmap == null) {
            shader.setInputShader("back", blankShader())
            shader.setFloatUniform("uNoBack", 1f)
            shader.setFloatUniform("uShade", 0f)
            return
        }
        val rect = if (f.backdropRect.width > 0f && f.backdropRect.height > 0f) f.backdropRect else Rect(Offset.Zero, f.size)
        if (bitmap !== backFor || rect != backRectFor) {
            backShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
                matrix.setScale(rect.width / bitmap.width, rect.height / bitmap.height)
                matrix.postTranslate(rect.left, rect.top)
                setLocalMatrix(matrix)
            }
            backFor = bitmap
            backRectFor = rect
        }
        shader.setInputShader("back", backShader!!)
        shader.setFloatUniform("uNoBack", 0f)
        shader.setFloatUniform("uShade", f.backdropShade.coerceIn(0f, 1f))
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindGround(shader: RuntimeShader, f: SpectacleFrame, barEnd: Float) {
        val bitmap = f.stripGround?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (bitmap == null || barEnd <= f.appRect.top) {
            shader.setInputShader("ground", blankShader())
            shader.setFloatUniform("uHasGround", 0f)
            return
        }
        val rect = Rect(f.appRect.left, f.appRect.top, f.appRect.right, barEnd)
        if (bitmap !== groundFor || rect != groundRectFor) {
            groundShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
                matrix.setScale(rect.width / bitmap.width, rect.height / bitmap.height)
                matrix.postTranslate(rect.left, rect.top)
                setLocalMatrix(matrix)
            }
            groundFor = bitmap
            groundRectFor = rect
        }
        shader.setInputShader("ground", groundShader!!)
        shader.setFloatUniform("uHasGround", 1f)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindIcons(shader: RuntimeShader, f: SpectacleFrame) {
        val bitmap = f.statusIcons?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (bitmap == null || bitmap.width <= 0) {
            shader.setInputShader("icons", blankShader())
            shader.setFloatUniform("uIconsH", 0f)
            return
        }
        if (bitmap !== iconsFor || f.size.width != iconsWidthFor) {
            iconsShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
                matrix.setScale(f.size.width / bitmap.width, 1f)
                setLocalMatrix(matrix)
            }
            iconsFor = bitmap
            iconsWidthFor = f.size.width
        }
        shader.setInputShader("icons", iconsShader!!)
        shader.setFloatUniform("uIconsH", bitmap.height.toFloat())
    }

    private fun blankShader(): Shader = blank ?: BitmapShader(
        createBitmap(1, 1),
        Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP,
    ).also { blank = it }

    companion object {
        val CHILDREN = arrayOf("app0", "atlas", "back", "ground", "icons")
        private val LEVEL_UNIFORMS = arrayOf("uLv1", "uLv2", "uLv3", "uLv4", "uLv5", "uLv6")
    }
}

/**
 * The opening page's card places for a scene: the grid's own once it has been laid out, before that (its
 * first frames can come before the cards have composed) the usual Grid on this width (3 across, 4 down),
 * so the app is on screen from the first frame instead of the bare backdrop.
 */
internal fun sceneSlots(f: SpectacleFrame, out: ArrayList<Rect>): List<Rect> {
    if (f.slots.any { it.width > 0f }) return f.slots
    if (out.isEmpty() || out[0].width != 312f * f.size.width / 1080f) {
        out.clear()
        val u = f.size.width / 1080f
        for (i in 0 until 12) {
            val x = (36f + (i % 3) * 346f) * u
            val y = (722f + (i / 3) * 360f) * u
            out.add(Rect(x, y, x + 312f * u, y + 322f * u))
        }
    }
    return out
}

/** The colour each card on the opening page gives off (its app's icon colour), for the scenes' light. */
internal fun sceneCardColours(f: SpectacleFrame, out: FloatArray, count: Int, fallback: Int) {
    for (i in 0 until count) {
        val c = if (i < f.cardColours.size && f.cardColours[i] != 0) f.cardColours[i] else fallback
        var r = android.graphics.Color.red(c) / 255f
        var g = android.graphics.Color.green(c) / 255f
        var b = android.graphics.Color.blue(c) / 255f
        // As the drafts made them from the cards: a little more colourful, brightest channel at 0.85.
        val l = 0.3f * r + 0.59f * g + 0.11f * b
        r = l + (r - l) * 1.5f
        g = l + (g - l) * 1.5f
        b = l + (b - l) * 1.5f
        val k = 0.85f / maxOf(0.3f, r, g, b)
        out[i * 4] = (r * k).coerceIn(0f, 1f)
        out[i * 4 + 1] = (g * k).coerceIn(0f, 1f)
        out[i * 4 + 2] = (b * k).coerceIn(0f, 1f)
    }
}

/** Noise and a filmic curve, shared by the scene programs. */
internal const val SCENE_NOISE_AGSL = """
float hash12(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

// Each cell corner hashed from a rounded corner (the Pixel's compiler reorders sums otherwise).
float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 w = f * f * (3.0 - 2.0 * f);
    float a = hash12(floor(i + float2(0.5, 0.5)));
    float b = hash12(floor(i + float2(1.5, 0.5)));
    float c = hash12(floor(i + float2(0.5, 1.5)));
    float d = hash12(floor(i + float2(1.5, 1.5)));
    return mix(mix(a, b, w.x), mix(c, d, w.x), w.y);
}

float fbm3(float2 p) {
    float a = 0.5;
    float s = 0.0;
    for (int k = 0; k < 3; k++) {
        s += a * vnoise(p);
        p = p * 2.03 + float2(17.1, 9.3);
        a *= 0.5;
    }
    return s / 0.875;
}

float fbm5(float2 p) {
    float a = 0.5;
    float s = 0.0;
    for (int k = 0; k < 5; k++) {
        s += a * vnoise(p);
        p = p * 2.03 + float2(17.1, 9.3);
        a *= 0.5;
    }
    return s / 0.96875;
}

float3 filmic(float3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}
"""

/**
 * What both scene programs share: the inputs [SceneInputs] binds, the app picture at a blur level (as
 * Planetrise reads it: the status strip always its own ground, Recents' icons laid on top), noise, and
 * a filmic curve. Window pixels, y down.
 */
internal const val SCENE_INPUTS_AGSL = SCENE_NOISE_AGSL + """
uniform shader grid;
uniform shader app0;
uniform shader atlas;
uniform shader back;
uniform shader ground;
uniform shader icons;

uniform float2 uSizePx;
uniform float uU;
uniform float uBandEnd;
uniform float4 uAppBox;
uniform float uShade;
uniform float uNoBack;
uniform float uHasGround;
uniform float uIconsH;
uniform float uAppLod;
uniform float uHasBlur;
uniform float uNoApp;
uniform float4 uAppMap;
uniform float uAppPx;
uniform float4 uLv1;
uniform float4 uLv2;
uniform float4 uLv3;
uniform float4 uLv4;
uniform float4 uLv5;
uniform float4 uLv6;

float2 inside(float2 p) {
    return clamp(p, float2(0.5), uSizePx - float2(0.5));
}

float sdRR(float2 p, float2 c, float2 hs, float r) {
    r = min(r, min(hs.x, hs.y));
    float2 q = abs(p - c) - hs + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

float3 backAt(float2 p) {
    if (uNoBack > 0.5) return float4(grid.eval(inside(p))).rgb;
    return float4(back.eval(p)).rgb * (1.0 - uShade);
}

float4 levelAt(float4 L, float2 p) {
    float2 c = (p - uAppMap.xy) * uAppMap.zw * L.zw;
    return float4(atlas.eval(L.xy + clamp(c, float2(0.5), L.zw - float2(0.5))));
}

float4 appLevel(float k, float2 p) {
    if (k < 1.5) return levelAt(uLv1, p);
    if (k < 2.5) return levelAt(uLv2, p);
    if (k < 3.5) return levelAt(uLv3, p);
    if (k < 4.5) return levelAt(uLv4, p);
    if (k < 5.5) return levelAt(uLv5, p);
    return levelAt(uLv6, p);
}

// The app you were in at a blur level (0 sharp), in window pixels; Visual Recents' backdrop outside it.
float3 appAt(float2 p, float lod) {
    if (uNoApp > 0.5) return backAt(inside(p)) * 0.55;
    if (p.x < uAppBox.x || p.x > uAppBox.z || p.y < uAppBox.y || p.y > uAppBox.w) return backAt(p);
    if (uHasGround > 0.5 && p.y < uBandEnd + 2.0) return float4(ground.eval(p)).rgb;
    float l = clamp(lod + uAppLod * clamp(lod, 0.0, 1.0), 0.0, 6.0);
    float4 c = float4(app0.eval(p));
    if (l < 0.05) return c.rgb;
    float4 b = c;
    if (uHasBlur > 0.0) {
        float k = floor(l);
        float f = l - k;
        float4 lo = k < 0.5 ? c : appLevel(k, p);
        b = f > 0.002 ? mix(lo, appLevel(k + 1.0, p), f) : lo;
    }
    if (uHasBlur < 1.0) {
        float r = 0.6 * exp2(min(l, 3.5)) * uAppPx;
        float4 s = float4(app0.eval(p + float2(r, r * 0.4)));
        s += float4(app0.eval(p + float2(-r * 0.4, r)));
        s += float4(app0.eval(p + float2(-r, -r * 0.4)));
        s += float4(app0.eval(p + float2(r * 0.4, -r)));
        float4 d = mix(c, 0.2 * c + 0.2 * s, smoothstep(0.25, 0.75, l));
        b = mix(d, b, uHasBlur);
    }
    return b.rgb;
}

// A card exactly as the grid lays it out (the cards rest while a scene plays), at uv over its slot;
// softened a little when it is small on screen so its writing does not shimmer.
float3 cardAt(float4 slot, float2 uv, float lod) {
    float2 q = slot.xy + clamp(uv, float2(0.0), float2(1.0)) * slot.zw;
    float3 c = float4(grid.eval(q)).rgb;
    if (lod > 0.7) {
        float r = 0.5 * exp2(min(lod, 3.0));
        float3 s = float4(grid.eval(q + float2(r, r * 0.4))).rgb;
        s += float4(grid.eval(q + float2(-r * 0.4, r))).rgb;
        s += float4(grid.eval(q + float2(-r, -r * 0.4))).rgb;
        s += float4(grid.eval(q + float2(r * 0.4, -r))).rgb;
        c = mix(c, 0.2 * c + 0.2 * s, smoothstep(0.7, 1.6, lod));
    }
    return c;
}

// Recents' own status icons over everything, as the status bar is over everything.
float3 iconsOver(float3 col, float2 p) {
    if (uIconsH > 0.0 && p.y < uIconsH) {
        float4 ic = float4(icons.eval(p));
        col = ic.rgb + col * (1.0 - ic.a);
    }
    return col;
}

"""

