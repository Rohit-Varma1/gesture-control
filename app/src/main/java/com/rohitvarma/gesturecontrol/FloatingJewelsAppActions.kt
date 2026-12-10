package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

private const val JEWELS_OPEN_MS = 540
private const val JEWELS_CLOSE_MS = 320
private val JewelsOpenEase = CubicBezierEasing(0.18f, 0.88f, 0.24f, 1f)
private val JewelsWaveEase = CubicBezierEasing(0.22f, 0.82f, 0.28f, 1f)
private val JewelsCloseEase = CubicBezierEasing(0.32f, 0f, 0.2f, 1f)

internal data class FloatingJewelsLayout(
    val headCx: Float,
    val headCy: Float,
    val headHW: Float,
    val headHH: Float,
    val jewelHW: Float,
    val jewelHH: Float,
    val centers: List<Offset>,
)

/**
 * Closed-form layout for Floating Jewels: domed Island-DNA header capsule above a staggered
 * floating cluster of liquid-glass action cushions (2-6 actions, portrait or short landscape).
 */
internal fun computeFloatingJewelsLayout(
    screenW: Float,
    screenH: Float,
    dp: Float,
    actionCount: Int,
): FloatingJewelsLayout {
    val count = actionCount.coerceAtLeast(1)
    val safeW = max(240f * dp, screenW - 36f * dp)
    val scaleW = min(1f, safeW / (336f * dp))
    val rows = ceil(count / 2f).toInt().coerceAtLeast(1)
    val topMargin = min(52f * dp, screenH * 0.08f)
    val botMargin = min(48f * dp, screenH * 0.09f)
    val availH = (screenH - topMargin - botMargin).coerceAtLeast(160f * dp)

    val baseHeadHH = 40f * dp * scaleW
    val baseJewelHH = (if (count <= 4) 37f else 33f) * dp * scaleW
    val baseHeadGap = (if (count <= 4) 88f else 76f) * dp * scaleW
    val baseRowPitch = (if (count <= 4) 86f else 76f) * dp * scaleW
    val baseStagger = 14f * dp * scaleW
    val neededH = baseHeadHH + baseHeadGap + (rows - 1) * baseRowPitch + baseStagger + baseJewelHH
    val scaleH = if (neededH > availH) (availH / neededH).coerceIn(0.55f, 1f) else 1f
    val s = min(scaleW, scaleH)

    val stageX = screenW * 0.5f
    val headHW = 144f * dp * scaleW
    val headHH = 40f * dp * s
    val jewelHW = 78f * dp * scaleW
    val jewelHH = (if (count <= 4) 37f else 33f) * dp * s
    val dx = min(84f * dp * scaleW, (safeW - jewelHW * 2f) * 0.5f).coerceAtLeast(jewelHW + 4f * dp)
    val rowPitch = (if (count <= 4) 86f else 76f) * dp * s
    val headGap = (if (count <= 4) 88f else 76f) * dp * s
    val stagger = 14f * dp * s

    val totalSpan = headHH + headGap + (rows - 1) * rowPitch + stagger + jewelHH
    val headCy = (screenH * 0.5f - totalSpan * 0.5f + headHH).coerceIn(topMargin + headHH, screenH - botMargin - totalSpan + headHH)
    val startY = headCy + headGap

    val centers = List(count) { i ->
        val row = i / 2
        val col = i % 2
        val isLastOdd = (i == count - 1) && (count % 2 == 1)
        val cx = if (isLastOdd) stageX else stageX + if (col == 0) -dx else dx
        val yStagger = if (isLastOdd) 0f else if (col == 1) stagger else 0f
        Offset(cx, startY + row * rowPitch + yStagger)
    }
    return FloatingJewelsLayout(stageX, headCy, headHW, headHH, jewelHW, jewelHH, centers)
}

/**
 * Floating Jewels (draft "floating-jewels", picked 2026-11-27): containerless floating liquid-glass
 * action cushions hovering beneath a domed Island-DNA header capsule. Refractions bend the live
 * backdrop picture through every cushion with RGB chromatic dispersion, and the opening optical
 * swell ripple displaces both the backdrop and the live cards behind.
 */
@Composable
internal fun FloatingJewelsActions(
    visible: Boolean,
    sourceCard: Rect?,
    @Suppress("UNUSED_PARAMETER") sourceLabel: Rect?,
    icon: ImageBitmap?,
    label: String,
    thumbnail: Painter?,
    actions: List<RecentAppActionItem>,
    backdrop: ActionsBackdrop?,
    onDismiss: () -> Unit,
    onOpen: (() -> Unit)?,
) {
    val tuning = LocalAppActionsTuning.current
    val interactive = !LocalPreviewOnly.current
    val openAnim = remember { Animatable(0f) }
    val waveAnim = remember { Animatable(0f) }
    val running = visible || openAnim.value > 0.002f || waveAnim.value > 0.002f

    LaunchedEffect(visible, tuning) {
        if (visible) {
            val openMs = tuning.millis(JEWELS_OPEN_MS).toInt().coerceAtLeast(120)
            val useBounce = tuning.percent(AppActionsParam.BOUNCE) > 0
            launch {
                if (useBounce) {
                    openAnim.animateTo(1f, tuning.spring(0.82f, 230f))
                } else {
                    openAnim.animateTo(1f, tween(openMs, easing = JewelsOpenEase))
                }
            }
            launch { waveAnim.animateTo(1f, tween((openMs * 1.05f).roundToInt(), easing = JewelsWaveEase)) }
        } else {
            val closeMs = tuning.millis(JEWELS_CLOSE_MS).toInt().coerceAtLeast(100)
            launch { waveAnim.animateTo(0f, tween(closeMs, easing = JewelsCloseEase)) }
            launch { openAnim.animateTo(0f, tween(closeMs, easing = JewelsCloseEase)) }
        }
    }

    LinkBackdrop(backdrop, 0.72f) { openAnim.value.coerceIn(0f, 1f) }
    DisposableEffect(backdrop) {
        onDispose { backdrop?.opticalEffect = null }
    }
    if (!running) {
        backdrop?.opticalEffect = null
        return
    }

    val tilt = rememberAppMenuTilt(running)
    val seconds = rememberSeconds(running)
    val tint = remember(icon) { dominantIconColor(icon) }
    val density = LocalDensity.current
    val rippleShader = rememberMenuShader(FLOATING_JEWELS_RIPPLE_AGSL)
    val liveRippleShader = rememberMenuShader(FLOATING_JEWELS_LIVE_RIPPLE_AGSL)
    val cushionShader = rememberMenuShader(FLOATING_JEWELS_CUSHION_AGSL)
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    val bgBitmap = backdrop?.backdropPicture?.takeIf { !it.isRecycled }
    val blankBitmap = remember { Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888) }
    val bgShader = remember(bgBitmap) {
        val target = bgBitmap ?: blankBitmap
        BitmapShader(target, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
        }
    }
    val hasBg = if (bgBitmap != null) 1f else 0f
    val bgW = (bgBitmap?.width ?: 2).toFloat()
    val bgH = (bgBitmap?.height ?: 2).toFloat()

    val rippleStrength = tuning.fraction(AppActionsParam.JEWELS_RIPPLE)
    val glassDepth = tuning.fraction(AppActionsParam.JEWELS_DEPTH)
    val glowDial = tuning.fraction(AppActionsParam.GLOW)

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            val dp = density.density
            val openRaw = openAnim.value.coerceAtLeast(0f)
            val openE = openRaw.coerceIn(0f, 1f)
            val waveE = waveAnim.value.coerceIn(0f, 1f)
            val alphaAll = menuSmoothstep(0f, 0.22f, openE)

            val layout = remember(w, h, dp, actions.size) {
                computeFloatingJewelsLayout(w, h, dp, actions.size)
            }
            val origin = sourceCard?.center ?: Offset(w * 0.5f, h * 0.45f)

            // Displace the live Visual Recents cards / Quick Apps tiles behind the menu as the optical ripple expands.
            if (backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (liveRippleShader != null && rippleStrength > 0.01f && waveE > 0.005f && waveE < 0.995f) {
                    liveRippleShader.setFloatUniform("uOrigin", origin.x, origin.y)
                    liveRippleShader.setFloatUniform("uWave", waveE, max(w, h) * 0.78f, rippleStrength, dp)
                    backdrop.opticalEffect = RenderEffect.createRuntimeShaderEffect(liveRippleShader, "content")
                } else if (backdrop.opticalEffect != null) {
                    backdrop.opticalEffect = null
                }
            }

            ActionsScrim(openE, 0.36f, visible, onDismiss)

            // ---- LAYER 1: OPTICAL SWELL RIPPLE RING (DISPLACES LIVE WALLPAPER + CHROMATIC EDGE) ----
            if (rippleStrength > 0.01f && waveE > 0.005f && waveE < 0.995f) {
                Canvas(Modifier.fillMaxSize()) {
                    if (rippleShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        rippleShader.setInputShader("uBg", bgShader)
                        rippleShader.setFloatUniform("uOrigin", origin.x, origin.y)
                        rippleShader.setFloatUniform("uWave", waveE, max(w, h) * 0.78f, rippleStrength, dp)
                        rippleShader.setFloatUniform("uBgInfo", bgW, bgH, w, h)
                        rippleShader.setFloatUniform("uFlags", hasBg, glowDial)
                        rippleShader.setColorUniform("uTint", tint)
                        drawMenuShader(rippleShader, paint, Rect(0f, 0f, w, h))
                    } else {
                        val r = lerp(16f * dp, max(w, h) * 0.72f, waveE)
                        val a = sin(waveE * Math.PI).toFloat() * 0.24f * rippleStrength
                        drawCircle(tint.copy(alpha = a.coerceIn(0f, 0.6f)), r, origin, style = Stroke(8f * dp))
                    }
                }
            }

            // ---- LAYER 2: DOMED ISLAND-DNA APP HEADER CAPSULE (REFRACTS REAL WALLPAPER) ----
            val headCx = lerp(origin.x, layout.headCx + tilt.x * 5.5f * dp * openE, openRaw)
            val headCy = lerp(origin.y, layout.headCy + tilt.y * 3.8f * dp * openE, openRaw)
            val headHW = lerp(min((sourceCard?.width ?: 110f * dp) * 0.5f, layout.headHW), layout.headHW, openRaw).coerceAtLeast(24f * dp)
            val headHH = lerp(min((sourceCard?.height ?: 88f * dp) * 0.5f, layout.headHH), layout.headHH, openRaw).coerceAtLeast(20f * dp)
            val headLeft = headCx - headHW
            val headTop = headCy - headHH

            Box(
                Modifier
                    .offset { IntOffset(headLeft.roundToInt(), headTop.roundToInt()) }
                    .requiredSize((headHW * 2f).toDp(density), (headHH * 2f).toDp(density))
                    .clip(RoundedCornerShape(percent = 50))
                    .then(if (visible && interactive && onOpen != null) Modifier.tap(onClick = onOpen) else Modifier),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    if (cushionShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        cushionShader.setInputShader("uBg", bgShader)
                        cushionShader.setFloatUniform("uSize", size.width, size.height, dp, alphaAll)
                        cushionShader.setFloatUniform("uScreen", headLeft, headTop, w, h)
                        cushionShader.setFloatUniform("uBgSize", bgW, bgH, hasBg, glowDial)
                        cushionShader.setFloatUniform("uMotion", seconds.floatValue, tilt.x, tilt.y, glassDepth)
                        cushionShader.setColorUniform("uTint", tint)
                        cushionShader.setColorUniform("uAccent", tint)
                        cushionShader.setFloatUniform("uDanger", 0f)
                        drawMenuShader(cushionShader, paint, Rect(0f, 0f, size.width, size.height))
                    } else {
                        drawJewelFallback(size, tint, danger = false, alpha = alphaAll)
                    }
                }
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val iconDp = min(lerp(26f, 46f, openE), (headHH * 1.45f) / dp).coerceAtLeast(22f)
                    AppIcon(icon, size = iconDp.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(
                        Modifier
                            .weight(1f)
                            .graphicsLayer { alpha = menuSmoothstep(0.26f, 0.72f, openE) },
                    ) {
                        Text(
                            text = label,
                            color = Color(0xFFF8FAFF),
                            fontSize = if (headHH < 34f * dp) 14.sp else 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(shadow = Shadow(Color(0x9900040E), Offset(0f, 1f), 6f)),
                        )
                        Text(
                            text = "Tap to open app",
                            color = Color(0xFFD8E4FA).copy(alpha = 0.72f),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (thumbnail != null) {
                        val miniA = menuSmoothstep(0.28f, 0.76f, openE)
                        val miniH = min(54f, (headHH * 1.50f) / dp).coerceAtLeast(30f)
                        val miniW = miniH * (70f / 54f)
                        val miniShape = RoundedCornerShape(12.dp)
                        Image(
                            painter = thumbnail,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .graphicsLayer { alpha = miniA }
                                .requiredSize(miniW.dp, miniH.dp)
                                .clip(miniShape)
                                .border(1.dp, Color.White.copy(alpha = 0.28f), miniShape),
                        )
                    }
                }
            }

            // ---- LAYER 3: CONTAINERLESS STAGGERED LIQUID-GLASS JEWEL CUSHIONS ----
            actions.forEachIndexed { idx, action ->
                val lag = (idx * 0.055f).coerceAtMost(0.26f)
                val jRaw = ((openRaw - (0.06f + lag)) / (0.70f)).coerceAtLeast(0f)
                val jE = menuSmoothstep(0.06f + lag, (0.76f + lag).coerceAtMost(1f), openE)
                val jSpring = if (openRaw > 1f) 1f + (openRaw - 1f) * 0.85f else jE
                val itemA = menuSmoothstep(0.24f, 0.78f, jE)
                if (jRaw <= 0.005f && jE <= 0.01f) return@forEachIndexed

                val target = layout.centers[idx]
                val bob = sin(seconds.floatValue * 0.9f + idx * 1.55f) * 1.8f * dp * jE
                val jTargetX = target.x + tilt.x * (6.5f + (idx % 2) * 2f) * dp * jE
                val jTargetY = target.y + bob + tilt.y * 4.5f * dp * jE
                val jx = lerp(lerp(origin.x, jTargetX, 0.55f), jTargetX, jSpring)
                val jy = lerp(lerp(origin.y, jTargetY, 0.55f) + 28f * dp, jTargetY, jSpring)
                val sc = lerp(0.74f, 1f, jSpring).coerceAtLeast(0.4f)
                val jW = layout.jewelHW * 2f * sc
                val jH = layout.jewelHH * 2f * sc
                val jLeft = jx - jW * 0.5f
                val jTop = jy - jH * 0.5f
                val danger = action.kind == RecentAppActionKind.FORCE_STOP

                Box(
                    Modifier
                        .offset { IntOffset(jLeft.roundToInt(), jTop.roundToInt()) }
                        .requiredSize(jW.toDp(density), jH.toDp(density))
                        .clip(RoundedCornerShape(percent = 50))
                        .then(if (visible && interactive && itemA > 0.60f) Modifier.tap(onClick = action.onClick) else Modifier),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val cov = menuSmoothstep(0.01f, 0.24f, jE)
                        if (cushionShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            cushionShader.setInputShader("uBg", bgShader)
                            cushionShader.setFloatUniform("uSize", size.width, size.height, dp, cov)
                            cushionShader.setFloatUniform("uScreen", jLeft, jTop, w, h)
                            cushionShader.setFloatUniform("uBgSize", bgW, bgH, hasBg, glowDial)
                            cushionShader.setFloatUniform("uMotion", seconds.floatValue + idx * 0.7f, tilt.x, tilt.y, glassDepth)
                            cushionShader.setColorUniform("uTint", tint)
                            cushionShader.setColorUniform("uAccent", action.kind.tint)
                            cushionShader.setFloatUniform("uDanger", if (danger) 1f else 0f)
                            drawMenuShader(cushionShader, paint, Rect(0f, 0f, size.width, size.height))
                        } else {
                            drawJewelFallback(size, action.kind.tint, danger = danger, alpha = cov)
                        }
                    }
                    if (itemA > 0.01f) {
                        Row(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = itemA }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val compact = actions.size > 4 || layout.jewelHH < 32f * dp
                            SculptedActionIconWell(
                                action = action,
                                wellSize = if (compact) 28.dp else 36.dp,
                                iconSize = if (compact) 15.dp else 19.dp,
                            )
                            Spacer(Modifier.width(9.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = action.shortTitle,
                                    color = if (danger) Color(0xFFFFA8A0) else Color(0xFFF8FAFF),
                                    fontSize = if (compact) 12.sp else 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(shadow = Shadow(Color(0xAA00040E), Offset(0f, 1f), 6f)),
                                )
                                Text(
                                    text = action.cueText(),
                                    color = if (danger) Color(0xFFFFC4BE).copy(alpha = 0.78f) else Color(0xFFD8E4FA).copy(alpha = 0.74f),
                                    fontSize = if (compact) 8.5.sp else 9.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawJewelFallback(size: Size, accent: Color, danger: Boolean, alpha: Float) {
    val r = CornerRadius(size.height * 0.5f)
    val bg = if (danger) Color(0xCC3C1620) else Color(0xC41A1F30)
    drawRoundRect(bg, Offset.Zero, size, r, alpha = alpha)
    drawRoundRect(accent.copy(alpha = 0.45f * alpha), Offset.Zero, size, r, style = Stroke(1.2.dp.toPx()))
}

/** Displaces the live Visual Recents cards / Quick Apps tiles behind the menu along the expanding optical ripple. */
private const val FLOATING_JEWELS_LIVE_RIPPLE_AGSL = """
uniform shader content;
uniform float2 uOrigin;
uniform float4 uWave;  // waveE, maxR, strength, dp

half4 main(float2 p) {
    float waveE = uWave.x;
    float maxR = uWave.y;
    float strength = uWave.z;
    float dp = uWave.w;
    float2 delta = p - uOrigin;
    float dist = length(delta);
    float rad = waveE * maxR;
    float bw = (dist - rad) / (54.0 * dp);
    float env = exp(-bw * bw) * sin(clamp(waveE, 0.0, 1.0) * 3.14159265);
    if (env <= 0.002) return content.eval(p);
    float2 dir = delta / max(dist, 1.0);
    float disp = env * 18.0 * dp * strength;
    half4 r = content.eval(p - dir * disp * 1.15);
    half4 g = content.eval(p - dir * disp);
    half4 b = content.eval(p - dir * disp * 0.85);
    return half4(r.r, g.g, b.b, g.a);
}
"""

/** Expanding optical swell ring over the wallpaper backdrop with real chromatic refraction. */
private const val FLOATING_JEWELS_RIPPLE_AGSL = """
uniform shader uBg;
uniform float2 uOrigin;
uniform float4 uWave;   // waveE, maxR, strength, dp
uniform float4 uBgInfo; // bgW, bgH, screenW, screenH
uniform float2 uFlags;  // hasBg, glowDial
uniform float3 uTint;

half4 main(float2 p) {
    float waveE = uWave.x;
    float maxR = uWave.y;
    float strength = uWave.z;
    float dp = uWave.w;
    float2 delta = p - uOrigin;
    float dist = length(delta);
    float rad = waveE * maxR;
    float bw = (dist - rad) / (54.0 * dp);
    float band = exp(-bw * bw) * sin(clamp(waveE, 0.0, 1.0) * 3.14159265);
    if (band <= 0.003) return half4(0.0);

    float2 dir = delta / max(dist, 1.0);
    float glow = uFlags.y;
    float3 col = mix(float3(0.86, 0.94, 1.0), uTint, 0.45 * clamp(glow, 0.0, 1.5));
    if (uFlags.x > 0.5) {
        float2 uvScale = uBgInfo.xy / max(uBgInfo.zw, float2(1.0));
        float disp = band * 26.0 * dp * strength;
        float r = float(uBg.eval((p - dir * disp * 1.24) * uvScale).r);
        float g = float(uBg.eval((p - dir * disp) * uvScale).g);
        float b = float(uBg.eval((p - dir * disp * 0.76) * uvScale).b);
        float3 refCol = float3(r, g, b) * 1.55;
        col = mix(refCol, col, 0.34);
    }
    float a = clamp(band * 0.42 * strength, 0.0, 0.68);
    return half4(half3(clamp(col, 0.0, 1.0) * a), half(a));
}
"""

/** Liquid-glass cushion shader: bends the live wallpaper bitmap through a domed refractive lens with RGB dispersion. */
private const val FLOATING_JEWELS_CUSHION_AGSL = """
uniform shader uBg;
uniform float4 uSize;   // w, h, dp, alpha
uniform float4 uScreen; // boxLeft, boxTop, screenW, screenH
uniform float4 uBgSize; // bgW, bgH, hasBg, glowDial
uniform float4 uMotion; // time, tiltX, tiltY, glassDepth
uniform float3 uTint;
uniform float3 uAccent;
uniform float uDanger;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 p) {
    float w = max(uSize.x, 1.0);
    float h = max(uSize.y, 1.0);
    float dp = uSize.z;
    float aVis = uSize.w;
    float time = uMotion.x;
    float2 tilt = uMotion.yz;
    float depth = uMotion.w;
    float hasBg = uBgSize.z;
    float glow = uBgSize.w;

    float2 hs = float2(w * 0.5, h * 0.5);
    float r = hs.y;
    float d = sdRoundBox(p - hs, hs, r);
    float cov = smoothstep(0.9 * dp, -0.5 * dp, d) * aVis;
    if (cov <= 0.001) return half4(0.0);

    // Analytic SDF gradient for curved glass dome refraction normal
    float eps = max(1.0 * dp, 1.0);
    float gx = sdRoundBox(p + float2(eps, 0.0) - hs, hs, r) - sdRoundBox(p - float2(eps, 0.0) - hs, hs, r);
    float gy = sdRoundBox(p + float2(0.0, eps) - hs, hs, r) - sdRoundBox(p - float2(0.0, eps) - hs, hs, r);
    float2 grad = normalize(float2(gx, gy) + float2(1e-5));

    float edgeT = clamp(-d / (20.0 * dp), 0.0, 1.0);
    float rimCurve = (1.0 - edgeT) * (1.0 - edgeT);
    float2 local = (p - hs) / max(hs, float2(1.0));

    float3 N = normalize(float3(
        local * 0.28 + grad * rimCurve * 0.92 * clamp(depth, 0.0, 1.8),
        sqrt(max(0.08, 1.0 - rimCurve * rimCurve * 0.66))
    ));

    // Base smoked interior (neutral dark glass when depth=0, vivid refracted liquid glass when depth>0)
    float3 core = mix(float3(0.095, 0.115, 0.18), float3(0.24, 0.068, 0.095), uDanger * 0.72);
    if (hasBg > 0.5) {
        float2 screenP = uScreen.xy + p;
        float2 uvScale = uBgSize.xy / max(uScreen.zw, float2(1.0));
        // Domed center magnification + strong bevel rim bending + RGB chromatic dispersion
        float2 lensOff = -N.xy * (34.0 * dp * (0.26 + 0.74 * rimCurve) * depth) + tilt * (12.0 * dp * depth);
        float rr = float(uBg.eval((screenP + lensOff * 1.24) * uvScale).r);
        float gg = float(uBg.eval((screenP + lensOff * 1.00) * uvScale).g);
        float bb = float(uBg.eval((screenP + lensOff * 0.76) * uvScale).b);
        float3 refCol = float3(rr, gg, bb);
        float lum = dot(refCol, float3(0.299, 0.587, 0.114));
        // Bend rich wallpaper hues through dark-muted smoked glass (vivid at the curved bevel rim, crisp contrast inside)
        refCol = mix(float3(lum), refCol, 1.45) * 1.12 + float3(0.025, 0.03, 0.055);
        // Subtle danger ruby wash for Force stop while still letting refracted wallpaper glow through
        refCol = mix(refCol, float3(0.32, 0.08, 0.11) + refCol * 0.42, uDanger * 0.58);
        float refMix = clamp(0.32 + 0.28 * clamp(depth, 0.0, 1.4) + 0.24 * rimCurve, 0.0, 0.84);
        core = mix(core, refCol, refMix);
    }

    float2 causticOff = float2(tilt.x * 0.35 + sin(time * 0.6) * 0.12, 0.44 + tilt.y * 0.25);
    float innerCaustic = exp(-length(local - causticOff) * 1.85) * 0.24 * depth * clamp(glow, 0.0, 1.6);
    core += mix(uTint, uAccent, 0.60) * (innerCaustic + rimCurve * 0.24 * depth * clamp(glow, 0.0, 1.6));

    // Liquid glass meniscus specular crescents (overhead cool white + lower opposite caustic)
    float3 L1 = normalize(float3(-0.48 + tilt.x * 0.6, -0.72 + tilt.y * 0.45, 0.56));
    float3 L2 = normalize(float3(0.50 - tilt.x * 0.45, 0.62 - tilt.y * 0.4, 0.50));
    float3 H1 = normalize(L1 + float3(0.0, 0.0, 1.0));
    float3 H2 = normalize(L2 + float3(0.0, 0.0, 1.0));
    float spec1 = pow(max(dot(N, H1), 0.0), 26.0) * (0.16 + 0.88 * rimCurve);
    float spec2 = pow(max(dot(N, H2), 0.0), 14.0) * (0.08 + 0.48 * rimCurve);

    float outerRim = exp(-abs(d + 1.0 * dp) / (1.5 * dp));
    float innerMeniscus = exp(-abs(d + 6.5 * dp) / (2.4 * dp)) * max(0.0, -local.y * 0.7 - local.x * 0.4 + 0.35);

    float3 col = core;
    col += float3(0.96, 0.98, 1.0) * spec1 * 0.82 * depth;
    col += mix(float3(0.92, 0.96, 1.0), uAccent, 0.55 * clamp(glow, 0.0, 1.2)) * spec2 * 0.48 * depth;
    col += mix(float3(0.92, 0.96, 1.0), uAccent, 0.56 * clamp(glow, 0.0, 1.4)) * outerRim * (0.38 + 0.28 * clamp(glow, 0.0, 1.5));
    col += float3(1.0) * innerMeniscus * 0.24 * depth;

    float outA = clamp(0.80 + rimCurve * 0.14 + outerRim * 0.16 + spec1 * 0.14, 0.0, 0.97) * cov;
    col = clamp(col, 0.0, 1.0);
    return half4(half3(col * outA), half(outA));
}
"""
