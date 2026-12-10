package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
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
import kotlin.math.cos
import kotlin.math.sin

/**
 * The glass card looks of Visual Recents (Slab, Frost), picked from the live drafts on
 * 2026-10-04. Each card is a glass pane exactly the card's size, with the app's name and preview
 * set inside it behind a glass border ([GlassCards.BORDER_DP]); the pane bends the blurred
 * screen behind it. AGSL on Android 13 and later, a painted pane below. The overlay and the
 * Settings previews share this code.
 *
 * The pane never draws outside the card: Visual Recents' pages clip at their edges, and a pane
 * or shadow reaching past the card was cut off flat on the outer columns (2026-10-04).
 */
internal object GlassCards {
    /** The glass border around the preview, on its sides and below it. */
    const val BORDER_DP = 7f
    /** The pane's corner: the preview's 18 dp plus the border, so the two curves run parallel. */
    const val PANE_CORNER_DP = 25f

    /** The light's direction at [seconds]: a slow orbit above the screen, upper left on average. */
    fun light(seconds: Float): Offset = Offset(
        cos(seconds * 0.35f) * 0.7f,
        -0.55f + sin(seconds * 0.5f) * 0.35f,
    )

    const val PANE_AGSL = """
uniform shader back;
uniform float2 uBackScale;
uniform float2 uScreenOrigin;
uniform float2 uScreenSize;
uniform float2 uSize;
uniform float uRadius;
uniform float uMode;
uniform float uTime;
uniform float2 uLight;
uniform float uBend;
uniform float uDp;
uniform float uHasBack;
uniform float uDark;

float sdBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
float hash(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}
float paneSd(float2 p) {
    float2 h = uSize * 0.5;
    return sdBox(p - h, h, uRadius);
}
half3 bg(float2 local) {
    if (uHasBack < 0.5) return half3(0.07, 0.08, 0.10) * mix(1.6, 1.0, uDark);
    float2 s = clamp(uScreenOrigin + local, float2(0.0), uScreenSize);
    // Slab's Darkness (uDark 1 is the drafts' look; Frost always 1) dims what shows through less.
    return back.eval(s * uBackScale).rgb * mix(0.95, 0.62, uDark);
}
half4 main(float2 p) {
    float d = paneSd(p);
    if (d > 0.0) return half4(0.0);
    float e = -d;
    float2 g = float2(paneSd(p + float2(1.0, 0.0)) - d, paneSd(p + float2(0.0, 1.0)) - d);
    g /= max(length(g), 1e-4);
    float2 L = normalize(uLight);
    // How much the rim faces the light: a broad, soft gradient around the edge, never a line.
    float facing = max(dot(g, L), 0.0);
    half3 c;
    if (uMode < 0.5) {
        // Slab: thick dark glass. Its bevel fills the border around the preview and bends the
        // screen behind it inward; the rim facing the light glows softly.
        float B = 9.0 * uDp;
        float k = clamp(1.0 - e / B, 0.0, 1.0);
        float bevel = k * k;
        half3 refr = bg(p - g * bevel * 10.0 * uDp * uBend);
        half3 tint = half3(0.03, 0.04, 0.06) * uDark;
        half3 body = bg(p) * mix(1.0, 0.7, uDark) + tint;
        c = mix(body, refr * 1.12 + tint, k);
        c += half3(0.75, 0.82, 0.95) * facing * facing * k * 0.30;
        c += half3(1.0) * smoothstep(1.4 * uDp, 0.0, e) * (0.10 + 0.22 * facing);
    } else {
        // Frost: a thin milky pane, evenly frosted, and one slow band of light across them all.
        half3 fr = half3(0.0);
        for (int i = 0; i < 8; i++) {
            float a = float(i) * 0.785;
            float r = (mod(float(i), 2.0) < 0.5 ? 6.0 : 12.0) * uDp * uBend;
            fr += bg(p + float2(cos(a), sin(a)) * r);
        }
        fr /= 8.0;
        c = fr * 1.05 + half3(0.11, 0.12, 0.14) + (hash(floor(p / (2.0 * uDp))) - 0.5) * 0.015;
        float2 sp = (uScreenOrigin + p) / uScreenSize;
        float band = dot(sp, normalize(float2(0.55, 1.0))) * 1.4 - fract(uTime * 0.06) * 2.2 + 0.4;
        float light = exp(-band * band * 18.0);
        c += half3(0.75, 0.8, 0.9) * light * 0.11;
        c += half3(1.0) * smoothstep(1.2 * uDp, 0.0, e) * (0.12 + 0.16 * facing + light * 0.3);
    }
    float a = clamp(e, 0.0, 1.0);
    return half4(c * a, a);
}
"""

    fun paneProgram(): RuntimeShader? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(PANE_AGSL) }.getOrNull()
        } else {
            null
        }
}

/**
 * What a glass pane samples behind it: the blurred picture of the screen ([bitmap], null for a
 * plain dark glass) and how big the screen is.
 */
internal class GlassBackdrop(val bitmap: Bitmap?, val screenSize: Size) {
    val shader: BitmapShader? = bitmap?.takeIf { !it.isRecycled }?.let {
        BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
}

/**
 * Draws a Slab or Frost pane filling this draw scope (the whole card); [screenOrigin] is where the
 * card's top left sits on the screen. Nothing is drawn outside the card.
 */
internal fun DrawScope.drawGlassPane(
    look: RecentsCardLook,
    program: RuntimeShader?,
    paint: Paint,
    backdrop: GlassBackdrop,
    screenOrigin: Offset,
    seconds: Float,
    bend: Float,
    // Slab only: 1 is the drafts' dark glass, 0 lets the screen behind show through almost fully.
    darkness: Float = 1f,
) {
    val corner = GlassCards.PANE_CORNER_DP * density
    val dark = if (look == RecentsCardLook.SLAB) darkness.coerceIn(0f, 1f) else 1f
    if (program != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        drawPaneProgram(look, program, paint, backdrop, screenOrigin, seconds, bend, corner, dark)
        return
    }
    // Painted pane below Android 13: a tinted pane with a lit rim.
    val pane = Rect(Offset.Zero, size)
    when (look) {
        RecentsCardLook.SLAB -> drawRoundRect(
            Color(0xFF121620).copy(alpha = 0.31f + 0.5f * dark),
            pane.topLeft,
            pane.size,
            CornerRadius(corner),
        )
        else -> drawRoundRect(Color(0x30D8E0F0), pane.topLeft, pane.size, CornerRadius(corner))
    }
    val stroke = (if (look == RecentsCardLook.SLAB) 1.6f else 1f) * density
    drawRoundRect(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.32f), Color.White.copy(alpha = 0.05f)), 0f, size.height),
        Offset(stroke / 2f, stroke / 2f),
        Size(size.width - stroke, size.height - stroke),
        CornerRadius(corner),
        style = Stroke(width = stroke),
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawPaneProgram(
    look: RecentsCardLook,
    program: RuntimeShader,
    paint: Paint,
    backdrop: GlassBackdrop,
    screenOrigin: Offset,
    seconds: Float,
    bend: Float,
    corner: Float,
    dark: Float,
) {
    val back = backdrop.shader
    val bitmap = backdrop.bitmap
    if (back != null && bitmap != null && !bitmap.isRecycled) {
        program.setInputShader("back", back)
        program.setFloatUniform(
            "uBackScale",
            bitmap.width / backdrop.screenSize.width.coerceAtLeast(1f),
            bitmap.height / backdrop.screenSize.height.coerceAtLeast(1f),
        )
        program.setFloatUniform("uHasBack", 1f)
    } else {
        program.setInputShader("back", PLAIN_BACK)
        program.setFloatUniform("uBackScale", 1f, 1f)
        program.setFloatUniform("uHasBack", 0f)
    }
    program.setFloatUniform("uScreenOrigin", screenOrigin.x, screenOrigin.y)
    program.setFloatUniform("uScreenSize", backdrop.screenSize.width, backdrop.screenSize.height)
    program.setFloatUniform("uSize", size.width, size.height)
    program.setFloatUniform("uRadius", corner)
    program.setFloatUniform("uMode", if (look == RecentsCardLook.SLAB) 0f else 1f)
    program.setFloatUniform("uTime", seconds)
    val light = GlassCards.light(seconds)
    program.setFloatUniform("uLight", light.x, light.y)
    program.setFloatUniform("uBend", bend)
    program.setFloatUniform("uDp", density)
    program.setFloatUniform("uDark", dark)
    paint.shader = program
    drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
}

private val PLAIN_BACK: Shader by lazy {
    BitmapShader(
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
        Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP,
    )
}
