package com.rohitvarma.gesturecontrol

import android.graphics.Paint
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

private const val FOLIO_OPEN_MS = 560
private const val FOLIO_CLOSE_MS = 340
private const val FOLIO_FOCAL_DP = 990f
private val FolioOpenEase = CubicBezierEasing(0.18f, 0.88f, 0.24f, 1f)
private val FolioSwingEase = CubicBezierEasing(0.14f, 0.90f, 0.22f, 1f)
private val FolioCloseEase = CubicBezierEasing(0.32f, 0f, 0.2f, 1f)

internal data class FolioStageLayout(
    val spineX: Float,
    val spineY: Float,
    val leftW: Float,
    val rightW: Float,
    val leafH: Float,
    val spineGap: Float,
)

/** Closed-form responsive layout for Glass Folio on any screen width, height, and action count. */
internal fun computeFolioLayout(
    screenW: Float,
    screenH: Float,
    dp: Float,
    actionCount: Int,
): FolioStageLayout {
    val safeW = max(240f * dp, screenW - 28f * dp)
    val scale = min(1f, safeW / (348f * dp))
    val leftW = 149f * dp * scale
    val rightW = 187f * dp * scale
    val spineGap = 4f * dp * scale
    val baseH = if (actionCount <= 4) 254f * dp else (254f + (actionCount - 4) * 52f) * dp
    val maxH = (screenH - min(64f * dp, screenH * 0.14f)).coerceAtLeast(160f * dp)
    val leafH = min(baseH * scale, min(screenH * 0.78f, maxH))
    val totalW = leftW + rightW + spineGap * 2f
    val leftEdge = (screenW - totalW) * 0.5f
    val spineX = leftEdge + leftW + spineGap
    val spineY = screenH * 0.50f
    return FolioStageLayout(spineX, spineY, leftW, rightW, leafH, spineGap)
}

/** Right leaf 3D hinge angle (degrees). At [hingeDepth] = 0, opens completely flat (0°). */
internal fun folioRightLeafDegrees(hingeDepth: Float, swingE: Float, tiltX: Float): Float {
    val d = hingeDepth.coerceIn(0f, 1.8f)
    if (d <= 0.0001f) return 0f
    return lerp(108f * d, -7f * d + tiltX * 4.5f * d.coerceAtMost(1f), swingE)
}

/**
 * Glass Folio (draft "glass-folio", picked 2026-11-27): an architectural 3D glass diptych.
 * The tapped app card becomes the left leaf (with its live preview in true 4:3 aspect and an
 * Open app pill), hinged along a luminous vertical optical spine to a smoked-slate frosted glass
 * right leaf that swings smoothly open from behind the card to reveal deeply inlaid action bars.
 */
@Composable
internal fun GlassFolioActions(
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
    val swingAnim = remember { Animatable(0f) }
    val running = visible || openAnim.value > 0.002f || swingAnim.value > 0.002f

    LaunchedEffect(visible, tuning) {
        if (visible) {
            val openMs = tuning.millis(FOLIO_OPEN_MS).toInt().coerceAtLeast(120)
            val useBounce = tuning.percent(AppActionsParam.BOUNCE) > 0
            launch {
                if (useBounce) {
                    openAnim.animateTo(1f, tuning.spring(0.84f, 240f))
                } else {
                    openAnim.animateTo(1f, tween(openMs, easing = FolioOpenEase))
                }
            }
            launch {
                kotlinx.coroutines.delay((openMs * 0.10f).roundToInt().toLong())
                if (useBounce) {
                    swingAnim.animateTo(1f, tuning.spring(0.80f, 210f))
                } else {
                    swingAnim.animateTo(1f, tween(openMs, easing = FolioSwingEase))
                }
            }
        } else {
            val closeMs = tuning.millis(FOLIO_CLOSE_MS).toInt().coerceAtLeast(100)
            launch { swingAnim.animateTo(0f, tween((closeMs * 0.82f).roundToInt(), easing = FolioCloseEase)) }
            launch { openAnim.animateTo(0f, tween(closeMs, easing = FolioCloseEase)) }
        }
    }

    LinkBackdrop(backdrop, 0.72f) { openAnim.value }
    if (!running) return

    val tilt = rememberAppMenuTilt(running)
    val seconds = rememberSeconds(running)
    val tint = remember(icon) { dominantIconColor(icon) }
    val density = LocalDensity.current
    val shader = rememberMenuShader(GLASS_FOLIO_AGSL)
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    val hingeDepth = tuning.fraction(AppActionsParam.FOLIO_HINGE)
    val spineGlow = tuning.fraction(AppActionsParam.FOLIO_SPINE)
    val glowDial = tuning.fraction(AppActionsParam.GLOW)

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            val dp = density.density
            val openRaw = openAnim.value.coerceAtLeast(0f)
            val swingRaw = swingAnim.value.coerceAtLeast(0f)
            val openE = openRaw.coerceIn(0f, 1f)
            val swingE = swingRaw.coerceIn(0f, 1f)
            val alphaAll = menuSmoothstep(0f, 0.22f, openE)

            val layout = remember(w, h, dp, actions.size) { computeFolioLayout(w, h, dp, actions.size) }
            val origin = sourceCard?.center ?: Offset(w * 0.5f, h * 0.44f)
            val startSpineX = (origin.x + 54f * dp).coerceIn(84f * dp, w - 84f * dp)
            val spineX = lerp(startSpineX, layout.spineX + tilt.x * 5f * dp * openE, openRaw)
            val spineY = lerp(origin.y, layout.spineY + tilt.y * 3.5f * dp * openE, openRaw)

            val leafH = lerp(min(sourceCard?.height ?: 120f * dp, layout.leafH), layout.leafH, openRaw).coerceAtLeast(40f * dp)
            val leftW = lerp(min(sourceCard?.width ?: 118f * dp, layout.leftW), layout.leftW, openRaw).coerceAtLeast(40f * dp)
            val flatReveal = if (hingeDepth <= 0.001f) swingRaw.coerceIn(0.05f, 1.08f) else 1f
            val rightW = (lerp(min(sourceCard?.width ?: 118f * dp, layout.rightW), layout.rightW, openRaw) * flatReveal).coerceAtLeast(16f * dp)
            val gap = layout.spineGap * openE

            // Subtle V-diptych perspective angles scaled by Hinge depth dial.
            // At Hinge angle = 0%, leftDeg = 0° and rightDeg = 0° (opens completely flat).
            val d = hingeDepth.coerceIn(0f, 1.8f)
            val leftDeg = if (d <= 0.0001f) 0f else (8f * d + tilt.x * 4f * d.coerceAtMost(1f)) * openRaw
            val rightDeg = folioRightLeafDegrees(d, swingRaw, tilt.x)
            val rightThetaRad = Math.toRadians(-rightDeg.toDouble()).toFloat()
            val leftThetaRad = Math.toRadians(leftDeg.toDouble()).toFloat()

            ActionsScrim(openE, 0.42f, visible, onDismiss)

            // ---- AGSL GPU GLASS LAYER (right leaf, left leaf frame, shadows, luminous spine) ----
            Canvas(Modifier.fillMaxSize()) {
                val time = seconds.floatValue
                if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    shader.setFloatUniform("uRes", w, h)
                    shader.setFloatUniform("uSpine", spineX, spineY)
                    shader.setFloatUniform("uSizes", leftW, rightW, leafH, gap)
                    shader.setFloatUniform("uAngles", leftThetaRad, rightThetaRad, FOLIO_FOCAL_DP * dp)
                    shader.setFloatUniform("uProgress", openE, swingE, time, alphaAll)
                    shader.setFloatUniform("uControls", spineGlow, glowDial, tilt.x, tilt.y)
                    shader.setFloatUniform("uDp", dp)
                    shader.setColorUniform("uTint", tint)
                    drawMenuShader(shader, paint, Rect(0f, 0f, w, h))
                } else {
                    drawFolioFallback(spineX, spineY, leftW, rightW, leafH, gap, openE, swingE, tint, spineGlow, dp)
                }
            }

            // ---- RIGHT LEAF ACTION ROWS (true 3D Compose rotationY hinged at left edge = spine) ----
            val rightFront = menuSmoothstep(82f, 32f, rightDeg)
            if (rightFront > 0.01f) {
                val rightLeftPx = spineX + gap
                val rightTopPx = spineY - leafH * 0.5f
                val padX = 11.dp
                val padY = 12.dp
                val barCorner = 12.dp
                val rowGap = 7.dp

                Box(
                    Modifier
                        .offset { IntOffset(rightLeftPx.roundToInt(), rightTopPx.roundToInt()) }
                        .requiredSize(rightW.toDp(density), leafH.toDp(density))
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0f, 0.5f)
                            rotationY = rightDeg
                            cameraDistance = 12f * density.density
                            alpha = rightFront * alphaAll
                        }
                        .padding(horizontal = padX, vertical = padY),
                ) {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(rowGap),
                    ) {
                        actions.forEachIndexed { index, action ->
                            val rowA = menuSmoothstep(0.24f + index * 0.06f, 0.76f + index * 0.05f, swingE)
                            val danger = action.kind == RecentAppActionKind.FORCE_STOP
                            val rowShape = RoundedCornerShape(barCorner)
                            val rowBg = if (danger) {
                                Color(0xFF3E1920).copy(alpha = 0.68f)
                            } else {
                                Color(0xFF151925).copy(alpha = 0.58f)
                            }
                            val rowBorder = if (danger) {
                                Color(0xFFFF8E86).copy(alpha = 0.42f)
                            } else {
                                Color.White.copy(alpha = 0.16f)
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .graphicsLayer { alpha = rowA }
                                    .clip(rowShape)
                                    .background(rowBg)
                                    .border(0.8.dp, rowBorder, rowShape)
                                    .then(if (visible && interactive && rowA > 0.65f) Modifier.tap(onClick = action.onClick) else Modifier)
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SculptedActionIconWell(
                                    action = action,
                                    wellSize = if (actions.size > 4) 28.dp else 32.dp,
                                    iconSize = if (actions.size > 4) 16.dp else 18.dp,
                                )
                                Spacer(Modifier.width(9.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        // The line under it names a switch row ("Battery use"), so its short state fits.
                                        text = if (action.kind.isSwitch) action.shortTitle else action.title,
                                        color = if (danger) Color(0xFFFFAEA6) else Color(0xFFF6F9FF),
                                        fontSize = if (actions.size > 4) 12.5.sp else 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = TextStyle(shadow = Shadow(Color(0x9900040E), Offset(0f, 1f), 6f)),
                                    )
                                    Text(
                                        text = action.cueText(),
                                        color = if (danger) Color(0xFFFFC8C2).copy(alpha = 0.74f) else Color(0xFFD6E2F8).copy(alpha = 0.66f),
                                        fontSize = if (actions.size > 4) 9.5.sp else 10.sp,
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

            // ---- LEFT LEAF CONTENT (app icon, title, true 4:3 live preview, and Open app pill) ----
            val leftLeftPx = spineX - gap - leftW
            val leftTopPx = spineY - leafH * 0.5f
            Box(
                Modifier
                    .offset { IntOffset(leftLeftPx.roundToInt(), leftTopPx.roundToInt()) }
                    .requiredSize(leftW.toDp(density), leafH.toDp(density))
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(1f, 0.5f)
                        rotationY = leftDeg
                        cameraDistance = 12f * density.density
                        alpha = alphaAll
                    }
                    .clip(RoundedCornerShape(16.dp))
                    .then(if (visible && interactive && onOpen != null) Modifier.tap(onClick = onOpen) else Modifier)
                    .padding(horizontal = 10.dp, vertical = 12.dp),
            ) {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(icon, size = lerp(24f, 34f, openE).dp)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = label,
                                color = Color(0xFFF8FAFF),
                                fontSize = lerp(11f, 14f, openE).sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (thumbnail != null) "Active window" else "Quick App",
                                color = Color(0xFFD2DEF6).copy(alpha = 0.68f),
                                fontSize = lerp(8.5f, 10f, openE).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (thumbnail != null) {
                        val previewShape = RoundedCornerShape(12.dp)
                        // True 4:3 landscape preview matching the Visual Recents card crop (never clips sides!)
                        val prevW = (leftW - 20f * dp).coerceAtLeast(40f * dp)
                        val prevH = min(prevW * 0.78f, (leafH - 112f * dp).coerceAtLeast(42f * dp))
                        Image(
                            painter = thumbnail,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .requiredSize(prevW.toDp(density), prevH.toDp(density))
                                .clip(previewShape)
                                .border(1.dp, Color.White.copy(alpha = 0.22f), previewShape),
                        )
                    } else {
                        // Quick Apps (no preview): elevated frosted icon crest in the heart of the left leaf
                        Box(
                            Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(tint.copy(alpha = 0.16f))
                                .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(20.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon(icon, size = 48.dp)
                        }
                    }

                    val pillAlpha = menuSmoothstep(0.35f, 0.85f, openE)
                    Box(
                        Modifier
                            .graphicsLayer { alpha = pillAlpha }
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.11f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 16.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Open app",
                            color = Color(0xFFF2F6FF),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawFolioFallback(
    spineX: Float,
    spineY: Float,
    leftW: Float,
    rightW: Float,
    leafH: Float,
    gap: Float,
    openE: Float,
    swingE: Float,
    tint: Color,
    spineGlow: Float,
    dp: Float,
) {
    val corner = CornerRadius(16f * dp)
    val alpha = menuSmoothstep(0f, 0.25f, openE)
    if (swingE > 0.15f) {
        val rw = rightW * swingE
        val rRect = Rect(spineX + gap, spineY - leafH * 0.5f, spineX + gap + rw, spineY + leafH * 0.5f)
        drawRoundRect(
            Brush.verticalGradient(listOf(Color(0xCC212533), Color(0xCC161924)), rRect.top, rRect.bottom),
            rRect.topLeft, rRect.size, corner, alpha = alpha,
        )
        drawRoundRect(Color.White.copy(alpha = 0.28f * alpha), rRect.topLeft, rRect.size, corner, style = Stroke(1.dp.toPx()))
    }
    val lRect = Rect(spineX - gap - leftW, spineY - leafH * 0.5f, spineX - gap, spineY + leafH * 0.5f)
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xD423293A), Color(0xD4141824)), lRect.top, lRect.bottom),
        lRect.topLeft, lRect.size, corner, alpha = alpha,
    )
    drawRoundRect(tint.copy(alpha = 0.45f * alpha), lRect.topLeft, lRect.size, corner, style = Stroke(1.2.dp.toPx()))
    val spW = 4f * dp
    drawRoundRect(
        tint.copy(alpha = (0.65f * spineGlow * swingE * alpha).coerceIn(0f, 1f)),
        Offset(spineX - spW * 0.5f, spineY - leafH * 0.43f),
        Size(spW, leafH * 0.86f),
        CornerRadius(spW * 0.5f),
    )
}

private const val GLASS_FOLIO_AGSL = """
uniform float2 uRes;
uniform float2 uSpine;
uniform float4 uSizes;     // leftW, rightW, leafH, gap
uniform float3 uAngles;    // leftTheta, rightTheta, focal
uniform float4 uProgress;  // openE, swingE, time, alphaAll
uniform float4 uControls;  // spineGlow, glowDial, tiltX, tiltY
uniform float uDp;
uniform float3 uTint;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float unprojectLeaf(float2 p, float2 spine, float theta, float leafDir, float focal, out float2 uv) {
    float2 cam = uRes * 0.5;
    float3 ro = float3(cam, focal);
    float3 rd = normalize(float3(p - cam, -focal));
    float3 T = float3(leafDir * cos(theta), 0.0, sin(theta));
    float3 B = float3(0.0, 1.0, 0.0);
    float3 N = normalize(cross(T, B)) * (-leafDir);
    float denom = dot(rd, N);
    if (abs(denom) < 0.02) { uv = float2(0.0); return 0.0; }
    float tHit = dot(float3(spine, 0.0) - ro, N) / denom;
    if (tHit <= 0.0) { uv = float2(0.0); return 0.0; }
    float3 rel = ro + rd * tHit - float3(spine, 0.0);
    uv = float2(dot(rel, T), dot(rel, B));
    return 1.0;
}

half4 main(float2 p) {
    float leftW = uSizes.x;
    float rightW = uSizes.y;
    float leafH = uSizes.z;
    float gap = uSizes.w;
    float leftTheta = uAngles.x;
    float rightTheta = uAngles.y;
    float focal = uAngles.z;
    float openE = uProgress.x;
    float swingE = uProgress.y;
    float time = uProgress.z;
    float alphaAll = uProgress.w;
    float spineGlow = uControls.x;
    float glowDial = uControls.y;
    float2 tilt = uControls.zw;
    float corner = 16.0 * uDp;

    float3 outRgb = float3(0.0);
    float outA = 0.0;

    // Soft app-coloured ambient glow behind the open book
    if (glowDial > 0.01) {
        float dAmb = length((p - float2(uSpine.x + (rightW - leftW) * 0.25, uSpine.y)) / float2(240.0 * uDp, 240.0 * uDp));
        float amb = exp(-dAmb * dAmb * 1.6) * 0.20 * glowDial * openE;
        outRgb += uTint * amb;
        outA = max(outA, amb * 0.65);
    }

    // ---- RIGHT ARCHITECTURAL SMOKED-SLATE GLASS LEAF ----
    float rFront = smoothstep(-1.55, -1.10, rightTheta);
    if (rFront > 0.005) {
        float2 rUV;
        if (unprojectLeaf(p, uSpine + float2(gap, 0.0), rightTheta, 1.0, focal, rUV) > 0.5) {
            float2 q = rUV - float2(rightW * 0.5, 0.0);
            float d = sdRoundBox(q, float2(rightW * 0.5, leafH * 0.5), corner);
            // Soft outer shadow
            float sh = exp(-max(d, 0.0) / (15.0 * uDp)) * smoothstep(32.0 * uDp, -2.0 * uDp, d) * 0.36 * rFront * alphaAll;
            outA = max(outA, sh);

            float cov = smoothstep(1.2 * uDp, -0.6 * uDp, d) * rFront * alphaAll;
            if (cov > 0.001) {
                float3 page = float3(0.11, 0.12, 0.155);
                float spWash = exp(-max(rUV.x, 0.0) / (68.0 * uDp));
                page += uTint * spWash * 0.24 * spineGlow;
                float sweepX = mix(-0.15, 1.15, swingE) * rightW + tilt.x * 46.0 * uDp;
                float swDx = (rUV.x - sweepX) / (62.0 * uDp);
                float sweep = exp(-swDx * swDx);
                page += mix(float3(0.92, 0.96, 1.0), uTint, 0.25) * sweep * (0.16 + 0.18 * (1.0 - swingE));
                float rim = exp(-abs(d + 1.0 * uDp) / (1.5 * uDp));
                float topEdge = exp(-abs(q.y + leafH * 0.5) / (3.0 * uDp)) * 0.20;
                page += mix(float3(0.94, 0.97, 1.0), uTint, 0.30) * (rim * 0.55 + topEdge);
                float glassA = clamp(0.76 + rim * 0.20 + sweep * 0.08, 0.0, 0.96) * cov;
                outRgb = mix(outRgb, page, glassA);
                outA = max(outA, glassA);
            }
        }
    }

    // ---- LEFT LIVE APP CARD GLASS LEAF ----
    {
        float2 lUV;
        if (unprojectLeaf(p, uSpine - float2(gap, 0.0), leftTheta, -1.0, focal, lUV) > 0.5) {
            float2 q = lUV - float2(leftW * 0.5, 0.0);
            float d = sdRoundBox(q, float2(leftW * 0.5, leafH * 0.5), corner);
            float sh = exp(-max(d, 0.0) / (15.0 * uDp)) * smoothstep(32.0 * uDp, -2.0 * uDp, d) * 0.40 * alphaAll;
            outA = max(outA, sh);

            float cov = smoothstep(1.2 * uDp, -0.6 * uDp, d) * alphaAll;
            if (cov > 0.001) {
                float3 slab = float3(0.10, 0.115, 0.165);
                float spWash = exp(-max(lUV.x, 0.0) / (58.0 * uDp));
                slab += uTint * (0.12 + 0.22 * spWash * spineGlow);
                float rim = exp(-abs(d + 1.1 * uDp) / (1.6 * uDp));
                slab += mix(float3(0.96, 0.98, 1.0), uTint, 0.44) * rim * 0.62;
                float glassA = clamp(0.80 + rim * 0.18, 0.0, 0.96) * cov;
                outRgb = mix(outRgb, slab, glassA);
                outA = max(outA, glassA);
            }
        }
    }

    // ---- LUMINOUS VERTICAL OPTICAL HINGE SPINE ----
    if (spineGlow > 0.01) {
        float2 spQ = p - uSpine;
        float dSp = sdRoundBox(spQ, float2(2.8 * uDp, leafH * 0.43), 2.8 * uDp);
        float halo = exp(-max(dSp, 0.0) / (11.0 * uDp)) * 0.36 * spineGlow * swingE * alphaAll;
        outRgb += mix(uTint, float3(0.90, 0.95, 1.0), 0.40) * halo;
        outA = max(outA, halo * 0.80);

        float core = smoothstep(1.0 * uDp, -0.5 * uDp, dSp) * smoothstep(0.08, 0.40, swingE) * alphaAll;
        if (core > 0.001) {
            float gDy = (spQ.y + sin(time * 0.8) * 44.0 * uDp - tilt.y * 62.0 * uDp) / (60.0 * uDp);
            float gloss = exp(-gDy * gDy);
            float3 sCol = mix(uTint * 0.78 + float3(0.24), float3(0.97, 0.99, 1.0), 0.42 + 0.46 * gloss);
            float sa = core * clamp(0.75 * spineGlow + 0.15, 0.0, 0.95);
            outRgb = mix(outRgb, sCol, sa);
            outA = max(outA, sa);
        }
    }

    outRgb = clamp(outRgb, 0.0, 1.0);
    outA = clamp(outA, 0.0, 1.0);
    return half4(half3(outRgb * outA), half(outA));
}
"""
