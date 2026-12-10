package com.rohitvarma.gesturecontrol

import android.graphics.Paint
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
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
import kotlinx.coroutines.launch

private const val JADE_OPEN_MS = 520
private const val JADE_CLOSE_MS = 320
private val JadeOpenEase = CubicBezierEasing(0.18f, 0.88f, 0.24f, 1f)
private val JadeTabsEase = CubicBezierEasing(0.14f, 0.90f, 0.22f, 1f)
private val JadeCloseEase = CubicBezierEasing(0.32f, 0f, 0.2f, 1f)

internal data class JadeBookendLayout(
    val dir: Float, // +1 extends right from card, -1 mirrors left for right-column cards
    val targetCardCx: Float,
    val targetCardCy: Float,
    val cardHW: Float,
    val cardHH: Float,
    val spineOffset: Float,
    val spineCy: Float,
    val spineH: Float,
    val tabH: Float,
    val pitch: Float,
    val tabWidths: List<Float>,
)

/** Closed-form layout for Jade Bookend: moves the card aside just enough for the tabs and mirrors on right-column cards. */
internal fun computeJadeBookendLayout(
    screenW: Float,
    screenH: Float,
    dp: Float,
    sourceCard: Rect?,
    actionCount: Int,
    hasThumbnail: Boolean,
): JadeBookendLayout {
    val count = actionCount.coerceAtLeast(1)
    val origCx = sourceCard?.center?.x ?: (screenW * 0.42f)
    val origCy = sourceCard?.center?.y ?: (screenH * 0.45f)
    // Right-third cards mirror the spine & staggered jade tabs to the left!
    val dir = if (origCx >= screenW * 0.62f) -1f else 1f

    val safeW = max(240f * dp, screenW - 28f * dp)
    val scaleW = min(1f, safeW / (346f * dp))
    val topMargin = min(56f * dp, screenH * 0.08f)
    val botMargin = min(48f * dp, screenH * 0.09f)
    val availH = (screenH - topMargin - botMargin).coerceAtLeast(160f * dp)
    val baseTabH = (if (count <= 4) 43f else 38f) * dp * scaleW
    val basePitch = (if (count <= 4) 50.5f else 44f) * dp * scaleW
    val baseTabsSpanH = (count - 1) * basePitch + baseTabH
    val scaleH = if (baseTabsSpanH > availH) (availH / baseTabsSpanH).coerceIn(0.55f, 1f) else 1f
    val scale = min(scaleW, scaleH)

    val tabH = (if (count <= 4) 43f else 38f) * dp * scale
    val pitch = (if (count <= 4) 50.5f else 44f) * dp * scale
    // Exact outer top-to-bottom span of the tab stack so the jade spine never pokes past the top or bottom tab.
    val tabsSpanH = (count - 1) * pitch + tabH
    val spineH = tabsSpanH

    val cardHW = 66f * dp * scaleW
    val cardHH = if (hasThumbnail) {
        (tabsSpanH * 0.5f).coerceIn(min(66f * dp * scale, availH * 0.45f), min(108f * dp * scale, availH * 0.5f))
    } else {
        (tabsSpanH * 0.5f).coerceIn(min(54f * dp * scale, availH * 0.45f), min(76f * dp * scale, availH * 0.5f))
    }
    val spineOffset = cardHW + 7.5f * dp * scaleW

    val maxTabW = 178f * dp * scaleW
    val margin = 14f * dp
    val targetCardCx = if (dir > 0f) {
        val minCx = margin + cardHW
        val maxCx = (screenW - margin - maxTabW - 10f * dp - spineOffset).coerceAtLeast(minCx)
        origCx.coerceIn(minCx, maxCx)
    } else {
        val maxCx = screenW - margin - cardHW
        val minCx = (margin + maxTabW + 10f * dp + spineOffset).coerceAtMost(maxCx)
        origCx.coerceIn(minCx, maxCx)
    }

    val groupHH = max(spineH * 0.5f, cardHH)
    val minSpineCy = topMargin + groupHH
    val maxSpineCy = (screenH - botMargin - groupHH).coerceAtLeast(minSpineCy)
    val spineCy = origCy.coerceIn(minSpineCy, maxSpineCy)
    val targetCardCy = spineCy

    val ratios = floatArrayOf(0.92f, 1.00f, 0.95f, 0.88f, 0.96f, 0.90f)
    val tabWidths = List(count) { i -> maxTabW * ratios[i % ratios.size] }

    return JadeBookendLayout(
        dir = dir,
        targetCardCx = targetCardCx,
        targetCardCy = targetCardCy,
        cardHW = cardHW,
        cardHH = cardHH,
        spineOffset = spineOffset,
        spineCy = spineCy,
        spineH = spineH,
        tabH = tabH,
        pitch = pitch,
        tabWidths = tabWidths,
    )
}

/**
 * Jade Bookend (draft "jade-bookend", picked 2026-11-27): moves the tapped card aside just enough
 * to make room, settles a calm emerald-jade spine flush against its inward edge, and glides
 * staggered deep smoked-jade glass index tabs sideways (auto-mirroring left on right-column cards).
 * Lettering reveals only once each tab is wide enough to hold its title without clipping.
 */
@Composable
internal fun JadeBookendActions(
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
    val tabsAnim = remember { Animatable(0f) }
    val running = visible || openAnim.value > 0.002f || tabsAnim.value > 0.002f

    LaunchedEffect(visible, tuning) {
        if (visible) {
            val openMs = tuning.millis(JADE_OPEN_MS).toInt().coerceAtLeast(120)
            val useBounce = tuning.percent(AppActionsParam.BOUNCE) > 0
            launch {
                if (useBounce) {
                    openAnim.animateTo(1f, tuning.spring(0.84f, 250f))
                } else {
                    openAnim.animateTo(1f, tween(openMs, easing = JadeOpenEase))
                }
            }
            launch {
                kotlinx.coroutines.delay((openMs * 0.08f).roundToInt().toLong())
                if (useBounce) {
                    tabsAnim.animateTo(1f, tuning.spring(0.80f, 220f))
                } else {
                    tabsAnim.animateTo(1f, tween(openMs, easing = JadeTabsEase))
                }
            }
        } else {
            val closeMs = tuning.millis(JADE_CLOSE_MS).toInt().coerceAtLeast(100)
            launch { tabsAnim.animateTo(0f, tween((closeMs * 0.80f).roundToInt(), easing = JadeCloseEase)) }
            launch { openAnim.animateTo(0f, tween(closeMs, easing = JadeCloseEase)) }
        }
    }

    LinkBackdrop(backdrop, 0.70f) { openAnim.value.coerceIn(0f, 1f) }
    if (!running) return

    val tilt = rememberAppMenuTilt(running)
    val seconds = rememberSeconds(running)
    val tint = remember(icon) { dominantIconColor(icon) }
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val cardSpineShader = rememberMenuShader(JADE_CARD_SPINE_AGSL)
    val tabShader = rememberMenuShader(JADE_TAB_AGSL)
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    val jadeRichness = tuning.fraction(AppActionsParam.JADE_RICHNESS)
    val spineGlow = tuning.fraction(AppActionsParam.JADE_SPINE)
    val glowDial = tuning.fraction(AppActionsParam.GLOW)

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            val dp = density.density
            val openRaw = openAnim.value.coerceAtLeast(0f)
            val tabsRaw = tabsAnim.value.coerceAtLeast(0f)
            val openE = openRaw.coerceIn(0f, 1f)
            val tabsE = tabsRaw.coerceIn(0f, 1f)
            val alphaAll = menuSmoothstep(0f, 0.22f, openE)

            val layout = remember(w, h, dp, sourceCard, actions.size, thumbnail != null) {
                computeJadeBookendLayout(w, h, dp, sourceCard, actions.size, thumbnail != null)
            }
            val origCx = sourceCard?.center?.x ?: (w * 0.42f)
            val origCy = sourceCard?.center?.y ?: (h * 0.45f)
            val cardCx = lerp(origCx, layout.targetCardCx + tilt.x * 3.5f * dp, openRaw)
            val cardCy = lerp(origCy, layout.targetCardCy + tilt.y * 2.5f * dp, openRaw)
            val cardHW = lerp(min((sourceCard?.width ?: 110f * dp) * 0.5f, layout.cardHW), layout.cardHW, openRaw).coerceAtLeast(36f * dp)
            val cardHH = lerp(min((sourceCard?.height ?: 110f * dp) * 0.5f, layout.cardHH), layout.cardHH, openRaw).coerceAtLeast(36f * dp)

            val spineX = cardCx + layout.dir * (cardHW + 7.5f * dp)
            val spineCy = layout.spineCy + tilt.y * 2.5f * dp * openE
            val topTabCy = spineCy - (actions.size - 1) * 0.5f * layout.pitch

            ActionsScrim(openE, 0.42f, visible, onDismiss)

            // ---- LAYER 1: STAGGERED SMOKED-JADE INDEX TABS (GPU SHADER + CRISP CONTENT) ----
            actions.forEachIndexed { idx, action ->
                val lag = (idx * 0.06f).coerceAtMost(0.28f)
                val tE = menuSmoothstep(lag, (0.74f + lag).coerceAtMost(1f), tabsE)
                val tSpring = if (tabsRaw > 1f) 1f + (tabsRaw - 1f) * 0.80f else tE
                if (tE <= 0.01f) return@forEachIndexed
                val curW = (layout.tabWidths[idx] * tSpring).coerceAtLeast(10f * dp)
                val cy = topTabCy + idx * layout.pitch
                val cx = spineX + layout.dir * (curW * 0.5f + 4f * dp)
                val xLeft = cx - curW * 0.5f
                val yTop = cy - layout.tabH * 0.5f
                val danger = action.kind == RecentAppActionKind.FORCE_STOP
                // Reveal lettering ONLY once tab is wide enough to hold the title cleanly (no mid-slide clip)
                val textA = menuSmoothstep(0.68f, 0.94f, tE)

                Box(
                    Modifier
                        .offset { IntOffset(xLeft.roundToInt(), yTop.roundToInt()) }
                        .requiredSize(curW.toDp(density), layout.tabH.toDp(density))
                        .clip(RoundedCornerShape(13.dp))
                        .clipToBounds()
                        .then(if (visible && interactive && textA > 0.60f) Modifier.tap(onClick = action.onClick) else Modifier),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        if (tabShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            tabShader.setFloatUniform("uSize", size.width, size.height, dp, layout.dir)
                            tabShader.setFloatUniform("uParams", if (danger) 1f else 0f, jadeRichness, tilt.x, menuSmoothstep(0.01f, 0.22f, tE))
                            tabShader.setFloatUniform("uGlow", glowDial)
                            drawMenuShader(tabShader, paint, Rect(0f, 0f, size.width, size.height))
                        } else {
                            drawJadeTabFallback(size, danger, dp, menuSmoothstep(0.01f, 0.22f, tE))
                        }
                    }
                    if (textA > 0.01f) {
                        Row(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = textA }
                                .padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SculptedActionIconWell(
                                action = action,
                                wellSize = if (actions.size > 4) 24.dp else 28.dp,
                                iconSize = if (actions.size > 4) 14.dp else 16.dp,
                                jadeStyle = true,
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                val compact = actions.size > 4
                                val titleStyle = TextStyle(
                                    fontSize = if (compact) 12.sp else 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    shadow = Shadow(Color(0xBF000606), Offset(0f, 1f), 6f),
                                )
                                val reservedWidth = if (compact) 50.dp else 54.dp
                                val label = remember(action, layout.tabWidths[idx], titleStyle, density, textMeasurer) {
                                    val available = layout.tabWidths[idx] - with(density) { reservedWidth.toPx() }
                                    if (textMeasurer.measure(action.title, titleStyle, softWrap = false).size.width <= available)
                                        action.title else action.shortTitle
                                }
                                Text(
                                    text = label,
                                    color = if (danger) Color(0xFFFFCAC4) else Color(0xFFF6FFFC),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = titleStyle,
                                )
                                Text(
                                    text = action.cueText(),
                                    style = TextStyle.Default,
                                    color = if (danger) Color(0xFFFFD6D2).copy(alpha = 0.82f) else Color(0xFFD0F2E8).copy(alpha = 0.78f),
                                    fontSize = if (actions.size > 4) 8.5.sp else 9.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // ---- LAYER 2: EMERALD-JADE SPINE + LIFTED APP CARD GLASS FRAME ----
            Canvas(Modifier.fillMaxSize()) {
                val time = seconds.floatValue
                if (cardSpineShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    cardSpineShader.setFloatUniform("uCard", cardCx, cardCy, cardHW, cardHH)
                    cardSpineShader.setFloatUniform("uSpine", spineX, spineCy, layout.spineH * 0.5f * lerp(0.35f, 1f, openE), dp)
                    cardSpineShader.setFloatUniform("uParams", openE, alphaAll, spineGlow * glowDial.coerceIn(0f, 1.8f), jadeRichness)
                    cardSpineShader.setFloatUniform("uMotion", time, tilt.x, tilt.y)
                    cardSpineShader.setColorUniform("uTint", tint)
                    drawMenuShader(cardSpineShader, paint, Rect(0f, 0f, w, h))
                } else {
                    drawJadeCardSpineFallback(cardCx, cardCy, cardHW, cardHH, spineX, spineCy, layout.spineH * 0.5f, openE, dp)
                }
            }

            // ---- LAYER 3: LIFTED APP CARD CONTENT ----
            Box(
                Modifier
                    .offset { IntOffset((cardCx - cardHW).roundToInt(), (cardCy - cardHH).roundToInt()) }
                    .requiredSize((cardHW * 2f).toDp(density), (cardHH * 2f).toDp(density))
                    .graphicsLayer { alpha = alphaAll }
                    .clip(RoundedCornerShape(16.dp))
                    .then(if (visible && interactive && onOpen != null) Modifier.tap(onClick = onOpen) else Modifier)
                    .padding(horizontal = 8.dp, vertical = 9.dp),
            ) {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(icon, size = lerp(22f, 28f, openE).dp)
                        Spacer(Modifier.width(6.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = label,
                                color = Color(0xFFF8FCFA),
                                fontSize = lerp(10f, 12.5f, openE).sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Tap to open",
                                color = Color(0xFFC3EBDE).copy(alpha = 0.74f),
                                fontSize = lerp(7.5f, 9f, openE).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (thumbnail != null) {
                        Spacer(Modifier.height(7.dp))
                        val previewShape = RoundedCornerShape(10.dp)
                        Image(
                            painter = thumbnail,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(previewShape)
                                .border(1.dp, Color(0xFFC8F8E8).copy(alpha = 0.24f), previewShape),
                        )
                    } else {
                        Spacer(Modifier.height(4.dp))
                        AppIcon(icon, size = 46.dp)
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawJadeTabFallback(size: Size, danger: Boolean, dp: Float, alpha: Float) {
    val bg = if (danger) Color(0xDC3E151D) else Color(0xDC102B28)
    val rim = if (danger) Color(0xFFFFA8A0) else Color(0xFF9DF0DA)
    drawRoundRect(bg, Offset.Zero, size, CornerRadius(13f * dp), alpha = alpha)
    drawRoundRect(rim.copy(alpha = 0.44f * alpha), Offset.Zero, size, CornerRadius(13f * dp), style = Stroke(1.dp.toPx()))
}

private fun DrawScope.drawJadeCardSpineFallback(
    cardCx: Float,
    cardCy: Float,
    cardHW: Float,
    cardHH: Float,
    spineX: Float,
    spineCy: Float,
    spineHH: Float,
    openE: Float,
    dp: Float,
) {
    val alpha = menuSmoothstep(0f, 0.25f, openE)
    drawRoundRect(
        Color(0xFF3CC4A2).copy(alpha = 0.78f * alpha),
        Offset(spineX - 2.5f * dp, spineCy - spineHH * lerp(0.35f, 1f, openE)),
        Size(5f * dp, spineHH * 2f * lerp(0.35f, 1f, openE)),
        CornerRadius(2.5f * dp),
    )
    val cRect = Rect(cardCx - cardHW, cardCy - cardHH, cardCx + cardHW, cardCy + cardHH)
    drawRoundRect(Color(0xD8152028), cRect.topLeft, cRect.size, CornerRadius(16f * dp), alpha = alpha)
    drawRoundRect(Color(0xFF9DF0DA).copy(alpha = 0.50f * alpha), cRect.topLeft, cRect.size, CornerRadius(16f * dp), style = Stroke(1.dp.toPx()))
}

private const val JADE_TAB_AGSL = """
uniform float4 uSize;   // w, h, dp, dir
uniform float4 uParams; // danger (0/1), jadeRichness, tiltX, alpha
uniform float uGlow;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 p) {
    float w = max(uSize.x, 1.0);
    float h = max(uSize.y, 1.0);
    float dp = uSize.z;
    float dir = uSize.w;
    float danger = uParams.x;
    float rich = uParams.y;
    float tiltX = uParams.z;
    float aVis = uParams.w;
    float glowScale = clamp(uGlow, 0.0, 2.0);

    float2 hs = float2(w * 0.5, h * 0.5);
    float2 local = (p - hs) / max(hs, float2(1.0));
    float d = sdRoundBox(p - hs, hs, 13.0 * dp);
    float cov = smoothstep(0.9 * dp, -0.5 * dp, d) * aVis;
    if (cov <= 0.001) return half4(0.0);

    float fromSpine = dir > 0.0 ? (p.x / w) : (1.0 - p.x / w);
    float3 base = mix(float3(0.055, 0.145, 0.130), float3(0.16, 0.06, 0.085), danger);
    float3 glow = mix(float3(0.22, 0.72, 0.58), float3(0.84, 0.34, 0.38), danger);
    float3 rimCol = mix(float3(0.70, 0.96, 0.88), float3(0.98, 0.68, 0.66), danger);

    float3 col = base + glow * (0.09 + 0.16 * exp(-fromSpine * 3.0)) * rich * (0.45 + 0.55 * glowScale);
    float specX = fromSpine - 0.35 - tiltX * 0.35 * dir;
    float spec = exp(-specX * specX * 6.5) * (0.08 + 0.16 * max(0.0, -local.y));
    col += mix(float3(0.96, 1.0, 0.98), rimCol, 0.40 * clamp(glowScale, 0.0, 1.0)) * spec;

    float rim = exp(-abs(d + 1.0 * dp) / (1.3 * dp));
    float topLight = exp(-abs(local.y + 1.0) * 7.0) * 0.15;
    col += mix(float3(0.92, 0.95, 0.96), rimCol, clamp(glowScale, 0.0, 1.0)) * (rim * (0.28 + 0.16 * glowScale) + topLight);

    float outA = clamp(0.84 + rim * 0.14, 0.0, 0.96) * cov;
    col = clamp(col, 0.0, 1.0);
    return half4(half3(col * outA), half(outA));
}
"""

private const val JADE_CARD_SPINE_AGSL = """
uniform float4 uCard;   // cx, cy, hw, hh
uniform float4 uSpine;  // spineX, spineCy, spineHH, dp
uniform float4 uParams; // openE, alphaAll, spineGlow, jadeRichness
uniform float3 uMotion; // time, tiltX, tiltY
uniform float3 uTint;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 p) {
    float openE = uParams.x;
    float alphaAll = uParams.y;
    float spineGlow = uParams.z;
    float rich = uParams.w;
    float dp = uSpine.w;
    float time = uMotion.x;
    float tiltY = uMotion.z;

    float3 jadeDeep = float3(0.055, 0.14, 0.125);
    float3 jadeGlow = float3(0.24, 0.78, 0.64);
    float3 jadeRim  = float3(0.68, 0.96, 0.88);

    float3 outRgb = float3(0.0);
    float outA = 0.0;

    // ---- CALM SCULPTURAL EMERALD-JADE SPINE ----
    {
        float2 spPos = uSpine.xy;
        float2 spHS = float2(4.8 * dp, max(uSpine.z, 8.0 * dp));
        float dHalo = sdRoundBox(p - spPos, spHS + 1.5 * dp, 4.8 * dp);
        float halo = exp(-max(dHalo, 0.0) / (14.0 * dp)) * 0.22 * spineGlow * openE;
        outRgb += jadeGlow * halo;
        outA = max(outA, halo * 0.78);

        float dSp = sdRoundBox(p - spPos, spHS, 4.8 * dp);
        float covSp = smoothstep(1.0 * dp, -0.5 * dp, dSp) * alphaAll;
        if (covSp > 0.001) {
            float lx = clamp((p.x - spPos.x) / (4.8 * dp), -1.0, 1.0);
            float cyl = sqrt(max(0.0, 1.0 - lx * lx));
            float sy = (p.y - spPos.y + tiltY * 60.0 * dp + sin(time * 0.7) * 34.0 * dp) / (56.0 * dp);
            float sheen = exp(-sy * sy);
            float3 spCol = mix(jadeDeep * 1.25, jadeGlow * 0.82 * rich, 0.36 + 0.32 * cyl);
            spCol += jadeRim * (cyl * cyl * cyl * 0.32 + sheen * 0.28) * spineGlow;
            float sa = covSp * 0.94;
            outRgb = mix(outRgb, spCol, sa);
            outA = max(outA, sa);
        }
    }

    // ---- LIFTED APP CARD GLASS FRAME ----
    {
        float2 cPos = uCard.xy;
        float2 cHS = uCard.zw;
        float dSh = sdRoundBox(p - cPos - float2(0.0, 10.0 * dp), cHS + 2.0 * dp, 17.0 * dp);
        float sh = exp(-max(dSh, 0.0) / (14.0 * dp)) * 0.44 * alphaAll;
        outA = max(outA, sh);

        float dC = sdRoundBox(p - cPos, cHS, 16.0 * dp);
        float covC = smoothstep(1.1 * dp, -0.5 * dp, dC) * alphaAll;
        if (covC > 0.001) {
            float bevel = smoothstep(10.0 * dp, 0.0, -dC);
            float3 frame = float3(0.085, 0.115, 0.15) + mix(uTint, jadeGlow, 0.34 * rich) * (0.13 + 0.19 * bevel);
            float rim = exp(-abs(dC + 1.0 * dp) / (1.4 * dp));
            frame += mix(float3(0.95, 0.99, 0.98), jadeRim, 0.48) * rim * 0.60;
            float ca = clamp(0.84 + rim * 0.14, 0.0, 0.96) * covC;
            outRgb = mix(outRgb, frame, ca);
            outA = max(outA, ca);
        }
    }

    outRgb = clamp(outRgb, 0.0, 1.0);
    outA = clamp(outA, 0.0, 1.0);
    return half4(half3(outRgb * outA), half(outA));
}
"""
