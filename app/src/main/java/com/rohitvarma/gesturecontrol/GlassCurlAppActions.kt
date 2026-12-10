package com.rohitvarma.gesturecontrol

import android.graphics.Paint
import android.graphics.RenderEffect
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asComposeRenderEffect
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val CURL_OPEN_MS = 600
private const val CURL_CLOSE_MS = 360
private val CurlOpenEase = CubicBezierEasing(0.18f, 0.88f, 0.24f, 1f)
private val CurlRollEase = CubicBezierEasing(0.16f, 0.84f, 0.26f, 1f)
private val CurlCloseEase = CubicBezierEasing(0.32f, 0f, 0.2f, 1f)

internal data class GlassCurlLayout(
    val sheetW: Float,
    val sheetH: Float,
    val cardHW: Float,
    val cardHH: Float,
    val cardCy: Float,
    val sheetTop: Float,
    val rowH: Float,
)

/**
 * Closed-form layout for Glass Curl; adapts cleanly for 2-6 actions across portrait and short
 * landscape windows so the last row (Force stop) always stays above the navigation inset.
 */
internal fun computeGlassCurlLayout(
    screenW: Float,
    screenH: Float,
    dp: Float,
    actionCount: Int,
): GlassCurlLayout {
    val count = actionCount.coerceAtLeast(1)
    val safeW = max(240f * dp, screenW - 36f * dp)
    val sheetW = min(326f * dp, safeW)
    val cardHW = sheetW * 0.5f

    val topMargin = min(52f * dp, screenH * 0.06f)
    val bottomMargin = min(48f * dp, screenH * 0.08f)
    val availH = (screenH - topMargin - bottomMargin).coerceAtLeast(160f * dp)

    val targetCardHH = 56f * dp
    val targetRowH = if (count <= 4) 74f * dp else min(64f * dp, (screenH * 0.50f) / count)
    val gap = min(7f * dp, availH * 0.025f)
    val neededH = targetCardHH * 2f + gap + targetRowH * count
    val scaleH = if (neededH > availH) (availH / neededH).coerceIn(0.45f, 1f) else 1f

    val cardHH = (targetCardHH * scaleH).coerceAtLeast(min(34f * dp, availH * 0.18f))
    val maxRowH = ((availH - cardHH * 2f - gap) / count).coerceAtLeast(28f * dp)
    val rowH = min(targetRowH * scaleH, maxRowH)
    val sheetH = rowH * count
    val totalH = cardHH * 2f + gap + sheetH
    val topY = ((screenH - totalH) * 0.5f).coerceIn(topMargin, (screenH - bottomMargin - totalH).coerceAtLeast(topMargin))
    val cardCy = topY + cardHH
    val sheetTop = cardCy + cardHH + gap
    return GlassCurlLayout(sheetW, sheetH, cardHW, cardHH, cardCy, sheetTop, rowH)
}

/** True only once the rolling glass cylinder front [yFront] has unrolled past row [index]. */
internal fun isGlassCurlRowTappable(
    index: Int,
    sheetTop: Float,
    rowH: Float,
    yFront: Float,
    curlE: Float,
): Boolean {
    if (curlE <= 0.12f) return false
    val rowTop = sheetTop + index * rowH
    return yFront >= rowTop + rowH * 0.72f
}

/**
 * Glass Curl (draft "glass-curl", picked 2026-11-27): inspired by Rohit's Curl benchmark.
 * The app card elevates into a sleek horizontal crest with a crisp 4:3 live thumbnail while a
 * thick smoked pewter-vellum frosted-glass sheet physically unrolls downward via a rounded 3D
 * coiled glass cylinder. On Android 13+, the live Compose action rows are anchored at the top of
 * the sheet and optically mapped onto the curved 3D cylinder face via a RenderEffect RuntimeShader
 * so icons and lettering visibly wrap around the leading edge while unrolling and rolling closed.
 */
@Composable
internal fun GlassCurlActions(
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
    val curlAnim = remember { Animatable(0f) }
    val running = visible || openAnim.value > 0.002f || curlAnim.value > 0.002f

    LaunchedEffect(visible, tuning) {
        if (visible) {
            val openMs = tuning.millis(CURL_OPEN_MS).toInt().coerceAtLeast(130)
            val useBounce = tuning.percent(AppActionsParam.BOUNCE) > 0
            launch {
                if (useBounce) {
                    openAnim.animateTo(1f, tuning.spring(0.84f, 250f))
                } else {
                    openAnim.animateTo(1f, tween((openMs * 0.78f).roundToInt(), easing = CurlOpenEase))
                }
            }
            launch {
                delay((openMs * 0.08f).roundToInt().toLong())
                if (useBounce) {
                    curlAnim.animateTo(1f, tuning.spring(0.86f, 190f))
                } else {
                    curlAnim.animateTo(1f, tween(openMs, easing = CurlRollEase))
                }
            }
        } else {
            val closeMs = tuning.millis(CURL_CLOSE_MS).toInt().coerceAtLeast(110)
            launch { curlAnim.animateTo(0f, tween((closeMs * 0.85f).roundToInt(), easing = CurlCloseEase)) }
            launch { openAnim.animateTo(0f, tween(closeMs, easing = CurlCloseEase)) }
        }
    }

    LinkBackdrop(backdrop, 0.74f) { openAnim.value.coerceIn(0f, 1f) }
    if (!running) return

    val tilt = rememberAppMenuTilt(running)
    val tint = remember(icon) { dominantIconColor(icon) }
    val density = LocalDensity.current
    val sheetShader = rememberMenuShader(GLASS_CURL_SHEET_AGSL)
    val contentCurlShader = rememberMenuShader(GLASS_CURL_CONTENT_AGSL)
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    val curlSize = tuning.fraction(AppActionsParam.CURL_RADIUS)
    val edgeGlow = tuning.fraction(AppActionsParam.CURL_EDGE_LIGHT)
    val glowDial = tuning.fraction(AppActionsParam.GLOW)

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            val dp = density.density
            val openRaw = openAnim.value.coerceAtLeast(0f)
            val openE = openRaw.coerceIn(0f, 1f)
            val curlE = curlAnim.value.coerceIn(0f, 1f)
            val alphaAll = menuSmoothstep(0f, 0.22f, openE)

            val layout = remember(w, h, dp, actions.size) { computeGlassCurlLayout(w, h, dp, actions.size) }
            val origin = sourceCard?.center ?: Offset(w * 0.5f, h * 0.44f)
            val stageX = w * 0.5f + tilt.x * 4.5f * dp * openE
            val cardCx = lerp(origin.x, stageX, openRaw)
            val cardCy = lerp(origin.y, layout.cardCy + tilt.y * 3f * dp * openE, openRaw)
            val cardHW = lerp(min((sourceCard?.width ?: 110f * dp) * 0.5f, layout.cardHW), layout.cardHW, openRaw).coerceAtLeast(40f * dp)
            val cardHH = lerp(min((sourceCard?.height ?: 110f * dp) * 0.5f, layout.cardHH), layout.cardHH, openRaw).coerceAtLeast(24f * dp)

            val sheetLeft = stageX - layout.sheetW * 0.5f
            val sheetTop = cardCy + cardHH + min(7f * dp, layout.sheetTop - (layout.cardCy + layout.cardHH)).coerceAtLeast(4f * dp)
            val sheetBottom = sheetTop + layout.sheetH
            val yFront = lerp(sheetTop + 3f * dp, sheetBottom + 1f * dp, curlE)
            val yLocalFront = (yFront - sheetTop).coerceIn(0f, layout.sheetH + 2f * dp)
            val rollRadius = if (curlSize <= 0.001f) {
                0f
            } else {
                lerp(48f * dp * curlSize.coerceIn(0.05f, 1.8f), 8f * dp, menuSmoothstep(0.86f, 1f, curlE))
            }
            val rollStrength = (1f - menuSmoothstep(0.90f, 1f, curlE)) * curlSize.coerceIn(0f, 1.6f)
            val rollVis = menuSmoothstep(0.01f, 0.14f, curlE)

            ActionsScrim(openE, 0.44f, visible, onDismiss)

            // ---- LAYER 1: CREST GLASS + FLAT UNROLLED SMOKED PEWTER-VELLUM SHEET ----
            Canvas(Modifier.fillMaxSize()) {
                if (sheetShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    sheetShader.setFloatUniform("uCard", cardCx, cardCy, cardHW, cardHH)
                    sheetShader.setFloatUniform("uSheet", stageX, sheetTop, layout.sheetW, layout.sheetH)
                    sheetShader.setFloatUniform("uCurl", yFront, rollStrength, actions.size.toFloat(), edgeGlow)
                    sheetShader.setFloatUniform("uProgress", openE, curlE, alphaAll, dp)
                    sheetShader.setFloatUniform("uTilt", tilt.x, tilt.y)
                    sheetShader.setFloatUniform("uGlow", glowDial)
                    sheetShader.setColorUniform("uTint", tint)
                    drawMenuShader(sheetShader, paint, Rect(0f, 0f, w, h))
                } else {
                    drawCurlSheetFallback(cardCx, cardCy, cardHW, cardHH, sheetLeft, sheetTop, layout.sheetW, yFront, openE, curlE, tint, dp)
                }
            }

            // ---- LAYER 2: TOP-ANCHORED ACTION ROWS WRAPPED OPTICALLY AROUND THE 3D GLASS CYLINDER ----
            val useCurlShader = contentCurlShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            if (curlE > 0.01f) {
                val extraBottomPx = if (useCurlShader && curlE < 0.996f) (rollRadius * 1.6f + 16f * dp) else 0f
                val boxH = if (useCurlShader) (layout.sheetH + extraBottomPx) else (yFront - sheetTop).coerceIn(0f, layout.sheetH)
                if (boxH > 2f * dp) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(sheetLeft.roundToInt(), sheetTop.roundToInt()) }
                            .requiredSize(layout.sheetW.toDp(density), boxH.toDp(density))
                            .graphicsLayer {
                                if (useCurlShader && curlE < 0.996f) {
                                    contentCurlShader.setFloatUniform("uSheet", layout.sheetW, layout.sheetH, yLocalFront, rollRadius)
                                    contentCurlShader.setFloatUniform("uRoll", rollStrength, rollVis, edgeGlow * glowDial.coerceIn(0f, 1.8f), dp)
                                    contentCurlShader.setFloatUniform("uTilt", tilt.x, tilt.y)
                                    contentCurlShader.setColorUniform("uTint", tint)
                                    renderEffect = RenderEffect.createRuntimeShaderEffect(contentCurlShader, "content").asComposeRenderEffect()
                                } else {
                                    renderEffect = null
                                }
                            }
                            .then(if (!useCurlShader) Modifier.clip(RoundedCornerShape(17.dp)).clipToBounds() else Modifier),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        Column(
                            Modifier.requiredSize(layout.sheetW.toDp(density), layout.sheetH.toDp(density)),
                        ) {
                            val compactRow = actions.size > 4 || layout.rowH < 56f * dp
                            actions.forEachIndexed { idx, action ->
                                val tappable = isGlassCurlRowTappable(idx, sheetTop, layout.rowH, yFront, curlE)
                                val danger = action.kind == RecentAppActionKind.FORCE_STOP
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(layout.rowH.toDp(density))
                                        .then(if (visible && interactive && tappable) Modifier.tap(onClick = action.onClick) else Modifier)
                                        .padding(horizontal = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    SculptedActionIconWell(
                                        action = action,
                                        wellSize = if (compactRow) 28.dp else 36.dp,
                                        iconSize = if (compactRow) 15.dp else 19.dp,
                                    )
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = action.title,
                                            color = if (danger) Color(0xFFFFA8A0) else Color(0xFFF8FAFF),
                                            fontSize = if (compactRow) 13.sp else 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = TextStyle(shadow = Shadow(Color(0x9900040E), Offset(0f, 1f), 6f)),
                                        )
                                        if (layout.rowH >= 42f * dp) {
                                            Text(
                                                text = action.subtitle,
                                                color = if (danger) Color(0xFFFFC0BA).copy(alpha = 0.74f) else Color(0xFFD6E2F8).copy(alpha = 0.68f),
                                                fontSize = if (compactRow) 9.5.sp else 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Icon(
                                        Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = if (danger) Color(0xFFFFA49C).copy(alpha = 0.50f) else Color(0xFFE6EEFF).copy(alpha = 0.36f),
                                        modifier = Modifier.size(if (compactRow) 17.dp else 20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Pre-Android 13 fallback roller bar (on Android 13+, the roller + wrapped rows render in GLASS_CURL_CONTENT_AGSL)
            if (!useCurlShader && rollStrength > 0.008f && curlE > 0.01f) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCurlRollFallback(sheetLeft, yFront, layout.sheetW, rollRadius, rollStrength, dp)
                }
            }

            // ---- LAYER 3: ELEVATED HORIZONTAL APP CREST CONTENT ----
            Box(
                Modifier
                    .offset { IntOffset((cardCx - cardHW).roundToInt(), (cardCy - cardHH).roundToInt()) }
                    .requiredSize((cardHW * 2f).toDp(density), (cardHH * 2f).toDp(density))
                    .graphicsLayer { alpha = alphaAll }
                    .clip(RoundedCornerShape(18.dp))
                    .then(if (visible && interactive && onOpen != null) Modifier.tap(onClick = onOpen) else Modifier)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                val compactCrest = cardHH < 46f * dp
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    val iconDp = min(lerp(28f, 48f, openE), (cardHH * 1.35f) / dp).coerceAtLeast(24f)
                    AppIcon(icon, size = iconDp.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(
                        Modifier
                            .weight(1f)
                            .graphicsLayer { alpha = menuSmoothstep(0.24f, 0.72f, openE) },
                    ) {
                        Text(
                            text = label,
                            color = Color(0xFFF8FAFF),
                            fontSize = if (compactCrest) 14.sp else 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Tap to open app",
                            color = Color(0xFFD4E2F8).copy(alpha = 0.68f),
                            fontSize = if (compactCrest) 10.sp else 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (thumbnail != null) {
                        val thumbAlpha = menuSmoothstep(0.26f, 0.75f, openE)
                        val thumbH = min(74f, (cardHH * 1.48f) / dp).coerceAtLeast(36f)
                        val thumbW = thumbH * (96f / 74f)
                        val thumbShape = RoundedCornerShape(11.dp)
                        Image(
                            painter = thumbnail,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .graphicsLayer { alpha = thumbAlpha }
                                .requiredSize(thumbW.dp, thumbH.dp)
                                .clip(thumbShape)
                                .border(1.dp, Color.White.copy(alpha = 0.24f), thumbShape),
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawCurlSheetFallback(
    cardCx: Float,
    cardCy: Float,
    cardHW: Float,
    cardHH: Float,
    sheetLeft: Float,
    sheetTop: Float,
    sheetW: Float,
    yFront: Float,
    openE: Float,
    curlE: Float,
    tint: Color,
    dp: Float,
) {
    val alpha = menuSmoothstep(0f, 0.25f, openE)
    val cRect = Rect(cardCx - cardHW, cardCy - cardHH, cardCx + cardHW, cardCy + cardHH)
    drawRoundRect(Color(0xD61F222E), cRect.topLeft, cRect.size, CornerRadius(18f * dp), alpha = alpha)
    drawRoundRect(tint.copy(alpha = 0.45f * alpha), cRect.topLeft, cRect.size, CornerRadius(18f * dp), style = Stroke(1.dp.toPx()))
    val h = (yFront - sheetTop).coerceAtLeast(0f)
    if (h > 4f && curlE > 0.02f) {
        drawRoundRect(Color(0xCC1E2028), Offset(sheetLeft, sheetTop), Size(sheetW, h), CornerRadius(17f * dp), alpha = curlE)
        drawRoundRect(Color.White.copy(alpha = 0.24f * curlE), Offset(sheetLeft, sheetTop), Size(sheetW, h), CornerRadius(17f * dp), style = Stroke(1.dp.toPx()))
    }
}

private fun DrawScope.drawCurlRollFallback(
    sheetLeft: Float,
    yFront: Float,
    sheetW: Float,
    radius: Float,
    strength: Float,
    dp: Float,
) {
    val h = (radius * 0.92f).coerceAtLeast(8f * dp)
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xCC4B5164), Color(0xE89AA4BC), Color(0xCC222634)), yFront, yFront + h),
        Offset(sheetLeft - 2f * dp, yFront),
        Size(sheetW + 4f * dp, h),
        CornerRadius(h * 0.48f),
        alpha = strength.coerceIn(0f, 1f),
    )
}

private const val GLASS_CURL_SHEET_AGSL = """
uniform float4 uCard;     // cx, cy, hw, hh
uniform float4 uSheet;    // stageX, sheetTop, sheetW, sheetH
uniform float4 uCurl;     // yFront, rollStrength, rowCount, edgeGlow
uniform float4 uProgress; // openE, curlE, alphaAll, dp
uniform float2 uTilt;
uniform float uGlow;
uniform float3 uTint;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 p) {
    float openE = uProgress.x;
    float curlE = uProgress.y;
    float alphaAll = uProgress.z;
    float dp = uProgress.w;
    float stageX = uSheet.x;
    float sheetTop = uSheet.y;
    float sheetW = uSheet.z;
    float sheetH = uSheet.w;
    float yFront = uCurl.x;
    float rollStrength = uCurl.y;
    float rowCount = max(uCurl.z, 1.0);
    float edgeGlow = uCurl.w * clamp(uGlow, 0.0, 2.0);

    float3 outRgb = float3(0.0);
    float outA = 0.0;

    // ---- FLAT UNROLLED SMOKED PEWTER-VELLUM SHEET ----
    if (curlE > 0.01) {
        float rollVis = smoothstep(0.01, 0.14, curlE);
        float xHalf = sheetW * 0.5;
        float flatH = clamp(yFront - sheetTop, 0.0, sheetH);
        if (flatH > 2.0) {
            float dSh = sdRoundBox(p - float2(stageX, sheetTop + flatH * 0.5 + 11.0 * dp), float2(xHalf + 2.0 * dp, flatH * 0.5), 17.0 * dp);
            float sh = exp(-max(dSh, 0.0) / (15.0 * dp)) * 0.42 * rollVis;
            outA = max(outA, sh);

            float dFlat = sdRoundBox(p - float2(stageX, sheetTop + sheetH * 0.5), float2(xHalf, sheetH * 0.5), 17.0 * dp);
            float clipY = smoothstep(yFront + 0.8 * dp, yFront - 0.8 * dp, p.y);
            float cov = smoothstep(1.1 * dp, -0.5 * dp, dFlat) * clipY * rollVis;
            if (cov > 0.001) {
                float3 glass = float3(0.125, 0.13, 0.155);
                // Luminous app-tinted vertical light rail along the left margin
                float leftEdge = clamp((p.x - (stageX - xHalf)) / (46.0 * dp), 0.0, 1.0);
                glass += mix(float3(0.86, 0.90, 0.96), uTint, 0.58) * exp(-leftEdge * 4.2) * 0.22 * edgeGlow;
                // Gentle gyro sheen across frosted vellum
                float shx = ((p.x - stageX) / (190.0 * dp) - uTilt.x * 0.65 - (p.y - sheetTop - sheetH * 0.5) / (340.0 * dp)) / 0.55;
                float sheen = exp(-shx * shx);
                glass += float3(0.96, 0.97, 0.99) * sheen * 0.11;
                // Horizontal etched glass flutes between rows
                float rn = (p.y - sheetTop) / max(sheetH, 1.0) * rowCount;
                float fr = fract(rn);
                if (rn > 0.18 && rn < rowCount - 0.18) {
                    float flute = exp(-abs(fr) * 30.0) + exp(-abs(fr - 1.0) * 30.0);
                    glass += float3(0.92, 0.94, 0.98) * flute * 0.12 * smoothstep(xHalf, xHalf - 34.0 * dp, abs(p.x - stageX));
                }
                // Crisp silver-glass bevel rim
                float rim = exp(-abs(dFlat + 1.0 * dp) / (1.4 * dp));
                glass += mix(float3(0.96, 0.97, 0.99), uTint, 0.22 * clamp(uGlow, 0.0, 1.5)) * rim * 0.52;
                // Ambient crease shadow directly above the rolling cylinder
                float nearRoll = exp(-max(yFront - p.y, 0.0) / (22.0 * dp)) * clamp(rollStrength, 0.0, 1.0);
                glass *= (1.0 - nearRoll * 0.34);

                float ga = clamp(0.78 + rim * 0.18, 0.0, 0.95) * cov;
                outRgb = mix(outRgb, glass, ga);
                outA = max(outA, ga);
            }
        }
    }

    // ---- ELEVATED HORIZONTAL APP CREST CARD ----
    {
        float2 cPos = uCard.xy;
        float2 cHS = uCard.zw;
        float dSh = sdRoundBox(p - cPos - float2(0.0, 10.0 * dp), cHS + 2.0 * dp, 19.0 * dp);
        float sh = exp(-max(dSh, 0.0) / (14.0 * dp)) * 0.42 * alphaAll;
        outA = max(outA, sh);

        float dC = sdRoundBox(p - cPos, cHS, 18.0 * dp);
        float covC = smoothstep(1.1 * dp, -0.5 * dp, dC) * alphaAll;
        if (covC > 0.001) {
            float bevel = smoothstep(11.0 * dp, 0.0, -dC);
            float3 crest = float3(0.115, 0.13, 0.18) + uTint * (0.10 + 0.18 * bevel) * edgeGlow;
            float rim = exp(-abs(dC + 1.1 * dp) / (1.5 * dp));
            crest += mix(float3(0.96, 0.98, 1.0), uTint, 0.42 * clamp(uGlow, 0.0, 1.5)) * rim * 0.60;
            float ca = clamp(0.82 + rim * 0.16, 0.0, 0.96) * covC;
            outRgb = mix(outRgb, crest, ca);
            outA = max(outA, ca);
        }
    }

    outRgb = clamp(outRgb, 0.0, 1.0);
    outA = clamp(outA, 0.0, 1.0);
    return half4(half3(outRgb * outA), half(outA));
}
"""

/**
 * RenderEffect RuntimeShader on the top-anchored action rows Column:
 * - Above yLocalFront: draws flat crisp rows 1:1.
 * - Across the 3D coiled glass cylinder: wraps the real Compose icons, titles, subtitles, and
 *   chevrons smoothly onto the curved cylinder arc with foreshortening, underside shade, and
 *   overhead glass specular highlight.
 * - Below the cylinder: soft grounded shadow only, hiding unrolled rows.
 */
private const val GLASS_CURL_CONTENT_AGSL = """
uniform shader content;
uniform float4 uSheet; // sheetW, sheetH, yLocalFront, rollRadius
uniform float4 uRoll;  // rollStrength, rollVis, edgeGlow, dp
uniform float2 uTilt;
uniform float3 uTint;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 p) {
    float sheetW = max(uSheet.x, 1.0);
    float sheetH = max(uSheet.y, 1.0);
    float yFront = uSheet.z;
    float R = uSheet.w;
    float rollStrength = clamp(uRoll.x, 0.0, 1.4);
    float rollVis = uRoll.y;
    float edgeGlow = uRoll.z;
    float dp = uRoll.w;

    float midX = sheetW * 0.5;
    float xHalf = sheetW * 0.5;
    float dy = p.y - yFront;

    // 1. Flat unrolled action rows above the cylinder front (1:1 crisp)
    float dFlat = sdRoundBox(p - float2(midX, sheetH * 0.5), float2(xHalf, sheetH * 0.5), 17.0 * dp);
    float flatMask = smoothstep(1.0 * dp, -0.5 * dp, dFlat) * smoothstep(yFront + 0.8 * dp, yFront - 0.8 * dp, p.y) * rollVis;
    half4 flatCol = half4(0.0);
    if (flatMask > 0.001 && p.y >= 0.0 && p.y <= sheetH) {
        half4 sampled = content.eval(p);
        float nearRoll = exp(-max(yFront - p.y, 0.0) / (18.0 * dp)) * min(rollStrength, 1.0);
        float shade = 1.0 - nearRoll * 0.24;
        flatCol = half4(sampled.rgb * half(shade * flatMask), sampled.a * half(flatMask));
    }

    // 2. No cylinder when Roll size == 0 or finished settling -> return clean flat clip
    if (rollStrength <= 0.008 || R <= 2.0) {
        return flatCol;
    }

    float nx = clamp((p.x - midX) / max(xHalf, 1.0), -1.0, 1.0);
    float effR = R * (1.0 - nx * nx * 0.06);
    float cylHalfH = effR * 0.54;
    float cylCenterY = yFront + effR * 0.44;

    // 3. Soft grounded shadow under the moving 3D glass cylinder
    float3 outRgb = float3(flatCol.rgb);
    float outA = float(flatCol.a);
    float xDist = abs(p.x - midX) - xHalf;
    if (dy > 0.0 && dy < effR * 1.85 && xDist < 24.0 * dp) {
        float csy = (dy - effR * 0.96) / max(effR * 0.62, 1.0);
        float cylSh = exp(-csy * csy) * smoothstep(24.0 * dp, -4.0 * dp, xDist) * 0.42 * min(rollStrength, 1.0) * rollVis;
        outA = max(outA, cylSh);
    }

    // 4. Rounded 3D coiled glass cylinder with real wrapped row lettering & icons
    float tubeD = sdRoundBox(p - float2(midX, cylCenterY), float2(xHalf + 2.0 * dp * min(rollStrength, 1.0), cylHalfH), effR * 0.44);
    float tubeCov = smoothstep(1.1 * dp, -0.6 * dp, tubeD);
    if (tubeCov > 0.001) {
        float sinA = clamp((p.y - cylCenterY) / max(cylHalfH, 1.0), -0.97, 0.97);
        float cosA = sqrt(max(0.03, 1.0 - sinA * sinA));
        float theta = asin(sinA); // -PI/2 at top seam -> 0 at front crest -> +PI/2 at curled bottom
        // Map curved cylinder face directly back to the sheet's unwrapped rows starting seamlessly at yFront!
        float arcLen = effR * (theta + 1.5707963) * 0.88;
        float srcY = yFront + arcLen;
        float srcX = midX + (p.x - midX) * (1.0 + 0.045 * (1.0 - cosA));

        half4 wrapped = half4(0.0);
        if (srcY >= 0.0 && srcY <= sheetH && srcX >= 0.0 && srcX <= sheetW) {
            wrapped = content.eval(float2(srcX, srcY));
        }

        // Cylindrical lighting & frosted glass base
        float3 N = normalize(float3(nx * 0.16, sinA, cosA));
        float3 L = normalize(float3(-0.28 + uTilt.x * 0.45, -0.52 + uTilt.y * 0.35, 0.80));
        float3 H = normalize(L + float3(0.0, 0.0, 1.0));
        float spec = pow(max(dot(N, H), 0.0), 20.0);
        float fresnel = pow(max(1.0 - cosA, 0.0), 2.0);
        float rbd = (sinA - 0.18) / 0.28;
        float ridgeBand = exp(-rbd * rbd);

        float3 cylBase = float3(0.145, 0.16, 0.205) * (0.56 + 0.56 * cosA);
        cylBase += uTint * (0.10 + 0.20 * fresnel) * edgeGlow;

        // Composite the real wrapped icon/title/subtitle/chevron directly onto the curved glass cylinder!
        float wA = clamp(float(wrapped.a), 0.0, 1.0);
        float3 wUnpre = wA > 0.002 ? (float3(wrapped.rgb) / wA) : float3(0.0);
        float textLight = 0.54 + 0.58 * cosA;
        float3 cyl = mix(cylBase, wUnpre * textLight, wA * (0.76 + 0.20 * cosA));

        // Glossy glass coat over the wrapped print (keeps lettering clearly legible while looking 3D curved)
        cyl += float3(0.98, 0.99, 1.0) * (spec * 0.46 + ridgeBand * 0.28);
        cyl += mix(float3(0.90, 0.94, 1.0), uTint, 0.30) * fresnel * 0.38;
        cyl += float3(0.96, 0.98, 1.0) * exp(-abs(tubeD + 1.0 * dp) / (1.5 * dp)) * 0.40;

        float topJoin = smoothstep(-effR * 0.14, 3.0 * dp, dy);
        float ca = tubeCov * topJoin * min(rollStrength, 1.0) * rollVis * clamp(0.88 + ridgeBand * 0.10, 0.0, 0.98);
        // Premultiplied src-over composite of cylinder over flat sheet seam
        float3 cylPre = clamp(cyl, 0.0, 1.0) * ca;
        outRgb = cylPre + outRgb * (1.0 - ca);
        outA = ca + outA * (1.0 - ca);
    }

    outRgb = clamp(outRgb, 0.0, 1.0);
    outA = clamp(outA, 0.0, 1.0);
    return half4(half3(outRgb), half(outA));
}
"""
