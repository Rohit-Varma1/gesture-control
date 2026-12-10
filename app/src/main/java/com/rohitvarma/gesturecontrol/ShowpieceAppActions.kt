package com.rohitvarma.gesturecontrol

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** An AGSL program, or null below Android 13 or if this GPU driver refuses it. */
@Composable
private fun rememberProgram(source: String): RuntimeShader? = remember(source) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching { RuntimeShader(source) }.getOrNull() else null
}

private fun RuntimeShader.color(name: String, color: Color) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setFloatUniform(name, color.red, color.green, color.blue)
}

/** Fills [rect] with [program]; its fragment coordinates are this canvas's own pixels. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawProgram(program: RuntimeShader, paint: android.graphics.Paint, rect: Rect) {
    paint.shader = program
    drawIntoCanvas { it.nativeCanvas.drawRect(rect.left, rect.top, rect.right, rect.bottom, paint) }
}

/** Calls [onFrame] with each frame's seconds while [running]; a closed menu costs nothing. */
@Composable
private fun FrameLoop(running: Boolean, onFrame: (dt: Float) -> Unit) {
    val latest = rememberUpdatedState(onFrame)
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                latest.value(((now - last) / 1_000_000_000f).coerceIn(0f, 1f / 30f))
                last = now
            }
        }
    }
}

/** A round action button with its caption under it, as the dark-glass looks share. */
@Composable
private fun RoundActionButton(action: RecentAppActionItem, enabled: Boolean, modifier: Modifier = Modifier, lower: Boolean? = null) {
    val danger = action.kind == RecentAppActionKind.FORCE_STOP
    Column(
        modifier
            // A crowded row's captions run past their own slot, so nothing may clip them there.
            .then(if (lower == null) Modifier.clip(RoundedCornerShape(18.dp)) else Modifier)
            .then(if (enabled) Modifier.tap(ripple = lower == null, onClick = action.onClick) else Modifier)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(50.dp)
                .clip(CircleShape)
                .background(if (danger) RecentsSoftRed.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f))
                .border(0.8.dp, Color.White.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { ActionGlyph(action) }
        Spacer(Modifier.height(7.dp))
        ActionCaption(action, lower = lower)
    }
}


/**
 * Aurora: a dark card grows out of the icon like a window onto a night sky. Aurora curtains
 * in the app's colour rise slowly over a mountain ridge and keep drifting; the actions sit on
 * the dark ground below the ridge. Calm: no sparkle, just slow light. Closing lowers the
 * curtains and the card shrinks back into the icon.
 */
@Composable
internal fun AuroraActions(
    visible: Boolean,
    source: Rect?,
    icon: ImageBitmap?,
    label: String,
    actions: List<RecentAppActionItem>,
    backdrop: ActionsBackdrop?,
    onDismiss: () -> Unit,
    onOpen: (() -> Unit)?,
) {
    val tuning = LocalAppActionsTuning.current
    val interactive = !LocalPreviewOnly.current
    val grow = remember { Animatable(0f) }
    val rise = remember { Animatable(0f) }
    val items = remember(actions.size) { List(actions.size) { Animatable(0f) } }
    val running = visible || grow.value > 0.002f || rise.value > 0.002f
    val flow = tuning.fraction(AppActionsParam.AURORA_FLOW)
    val length = tuning.fraction(AppActionsParam.LENGTH).coerceAtLeast(0.2f)
    val phase = remember { floatArrayOf(0f) }
    val frame = remember { mutableIntStateOf(0) }
    LaunchedEffect(visible) {
        if (visible) {
            launch { grow.animateTo(1f, tuning.spring(0.86f, 200f)) }
            launch {
                delay(tuning.millis(140))
                rise.animateTo(1f, tuning.spring(1f, 40f))
            }
            items.forEachIndexed { index, item ->
                launch {
                    delay(tuning.millis(260 + index * 60))
                    item.animateTo(1f, tuning.spring(0.7f, 260f))
                }
            }
        } else {
            items.forEach { launch { it.animateTo(0f, tuning.settle(600f)) } }
            launch { rise.animateTo(0f, tuning.settle(260f)) }
            delay(tuning.millis(90))
            grow.animateTo(0f, tuning.settle(280f))
        }
    }
    FrameLoop(running) { dt ->
        phase[0] += dt * flow / length
        frame.intValue++
    }
    LinkBackdrop(backdrop, 0.6f) { grow.value }
    if (!running && items.all { it.value <= 0.002f }) return
    val tint = remember(icon) { dominantIconColor(icon) }
    val density = LocalDensity.current
    val glow = tuning.fraction(AppActionsParam.GLOW)
    val curtain = tuning.fraction(AppActionsParam.AURORA_HEIGHT)
    val program = rememberProgram(SHOWPIECE_NOISE + AURORA_ACTIONS_SKSL)
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = constraints.maxWidth.toFloat()
            val height = constraints.maxHeight.toFloat()
            val g = grow.value
            val shown = g.coerceIn(0f, 1f)
            val cardWidth = min(width - with(density) { 32.dp.toPx() }, with(density) { 360.dp.toPx() })
            val cardHeight = with(density) { 340.dp.toPx() }
            val card = Rect(Offset((width - cardWidth) / 2f, height * 0.19f), Size(cardWidth, cardHeight))
            val start = source ?: Rect(card.center, cardWidth * 0.1f)
            val now = start.lerpTo(card, g)
            val corner = lerp(start.minDimension * 0.29f, with(density) { 30.dp.toPx() }, g)
            val ground = with(density) { 100.dp.toPx() }
            val ridge = card.bottom - ground
            val iconSize = with(density) { 56.dp.toPx() }
            val iconHome = Offset(card.center.x, card.top + with(density) { 66.dp.toPx() })
            val iconCenter = Offset(lerp(start.center.x, iconHome.x, g), lerp(start.center.y, iconHome.y, g))
            val iconNow = lerp(start.minDimension, iconSize, g).coerceAtLeast(1f)
            ActionsScrim(shown, 0.46f, visible, onDismiss)
            Canvas(Modifier.fillMaxSize()) {
                frame.intValue
                if (glow > 0f) {
                    val halo = cardWidth * 0.85f
                    val middle = Offset(now.center.x, now.center.y - now.height * 0.1f)
                    drawCircle(
                        Brush.radialGradient(listOf(tint.copy(alpha = (0.22f * glow * shown).coerceAtMost(0.7f)), Color.Transparent), middle, halo),
                        halo,
                        middle,
                    )
                }
                if (program != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    program.setFloatUniform("uRect", now.left, now.top, now.right, now.bottom)
                    program.setFloatUniform("uCorner", corner)
                    program.setFloatUniform("uRidge", lerp(now.bottom, ridge, g.coerceIn(0f, 1f)))
                    program.setFloatUniform("uRise", rise.value.coerceIn(0f, 1.1f))
                    program.setFloatUniform("uTime", phase[0])
                    program.color("uTint", tint)
                    program.setFloatUniform("uHeight", with(density) { 190.dp.toPx() } * curtain)
                    program.setFloatUniform("uDp", density.density)
                    program.setFloatUniform("uAlpha", g.between(0f, 0.3f))
                    drawProgram(program, paint, now.inflate(2f))
                } else {
                    drawAuroraFallback(now, corner, ridge, rise.value, phase[0], tint, curtain, g.between(0f, 0.3f))
                }
            }
            Box(
                Modifier
                    .offset { IntOffset((iconCenter.x - iconNow / 2f).roundToInt(), (iconCenter.y - iconNow / 2f).roundToInt()) }
                    .requiredSize(iconNow.toDp(density))
                    .clip(RoundedCornerShape(iconNow.toDp(density) * 0.29f))
                    .then(if (visible && interactive && onOpen != null) Modifier.tap(onClick = onOpen) else Modifier),
            ) { AppIcon(icon, iconNow.toDp(density)) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, (iconCenter.y + iconNow / 2f + 10.dp.toPx()).roundToInt()) }
                    .graphicsLayer { alpha = g.between(0.6f, 1f) },
                contentAlignment = Alignment.TopCenter,
            ) {
                AppName(label, Modifier.padding(horizontal = 40.dp), align = TextAlign.Center)
            }
            Row(
                Modifier
                    .offset { IntOffset(card.left.roundToInt(), (ridge + 4.dp.toPx()).roundToInt()) }
                    .width(cardWidth.toDp(density))
                    .padding(horizontal = 10.dp),
            ) {
                actions.forEachIndexed { index, action ->
                    val item = items[index].value
                    RoundActionButton(
                        action,
                        visible && item > 0.6f,
                        Modifier.weight(1f).graphicsLayer {
                            alpha = item.between(0f, 0.6f)
                            translationY = (1f - item) * 14.dp.toPx()
                        },
                        lower = if (actions.size > 4) captionSitsLower(index, actions.size) else null,
                    )
                }
            }
        }
    }
}

/** Below Android 13: the night card, three soft curtains and the ridge, painted. */
private fun DrawScope.drawAuroraFallback(
    rect: Rect,
    corner: Float,
    ridge: Float,
    rise: Float,
    phase: Float,
    tint: Color,
    curtain: Float,
    alpha: Float,
) {
    if (alpha <= 0f || rect.width < 2f) return
    val clip = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(rect, CornerRadius(corner))) }
    clipPath(clip) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF05060F), Color(0xFF0D1222)), rect.top, rect.bottom), rect.topLeft, rect.size, alpha = alpha)
        val green = lerp(Color(0xFF26D99E), tint, 0.45f)
        val reach = 150.dp.toPx() * curtain * rise.coerceIn(0f, 1f)
        for (k in 0 until 3) {
            val x = rect.left + rect.width * (0.25f + 0.25f * k) + sin(phase * 0.4f + k * 2.1f) * 18.dp.toPx()
            val w = rect.width * 0.32f
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, green.copy(alpha = 0.32f * alpha)), ridge - reach, ridge),
                Offset(x - w / 2f, ridge - reach),
                Size(w, reach),
            )
        }
        val hills = Path().apply {
            moveTo(rect.left, rect.bottom)
            lineTo(rect.left, ridge - 10.dp.toPx())
            cubicTo(rect.left + rect.width * 0.3f, ridge - 40.dp.toPx(), rect.left + rect.width * 0.55f, ridge + 6.dp.toPx(), rect.right, ridge - 24.dp.toPx())
            lineTo(rect.right, rect.bottom)
            close()
        }
        drawPath(hills, Color(0xFF04050B).copy(alpha = alpha))
    }
    drawRoundRect(Color.White.copy(alpha = 0.14f * alpha), rect.topLeft, rect.size, CornerRadius(corner), style = Stroke(1.dp.toPx()))
}

private const val AURORA_ACTIONS_SKSL = """
uniform float4 uRect;
uniform float uCorner;
uniform float uRidge;
uniform float uRise;
uniform float uTime;
uniform float3 uTint;
uniform float uHeight;
uniform float uDp;
uniform float uAlpha;

float roundRect(float2 p, float4 r, float c) {
    float2 center = (r.xy + r.zw) * 0.5;
    float2 extent = (r.zw - r.xy) * 0.5;
    float2 q = abs(p - center) - extent + c;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - c;
}

half4 main(float2 p) {
    float d = roundRect(p, uRect, uCorner);
    if (d > 1.0) return half4(0.0);
    float cov = clamp(0.5 - d, 0.0, 1.0);
    float u = (p.x - uRect.x) / uDp;
    float v = (p.y - uRect.y) / uDp;
    float k = clamp((p.y - uRect.y) / max(uRect.w - uRect.y, 1.0), 0.0, 1.0);
    float3 col = mix(float3(0.018, 0.022, 0.055), float3(0.045, 0.06, 0.115), k);

    float t = uTime;
    // The ridge, then the curtain's lower hem above it, rolling slowly along.
    float ridge = uRidge - (12.0 + 26.0 * fbm3(float2(u * 0.011, 3.1)) + 7.0 * vnoise(float2(u * 0.05, 7.0))) * uDp;
    float hem = ridge - (16.0 + 22.0 * fbm3(float2(u * 0.007 + t * 0.035, t * 0.02))) * uDp;
    float fold = fbm3(float2(u * 0.009 - t * 0.05, t * 0.03 + 4.0));
    float above = hem - p.y;
    float h = max(uHeight * clamp(uRise, 0.0, 1.0) * (0.65 + 0.7 * fold), 1.0);
    float body = smoothstep(-5.0 * uDp, 3.0 * uDp, above) * exp(-max(above, 0.0) / (h * 0.55));
    // Fine vertical rays drifting through the folds.
    float rays = 0.5 + 0.5 * vnoise(float2(u * 0.11 + fold * 7.0 + t * 0.06, v * 0.004));
    float3 low = mix(float3(0.14, 0.82, 0.6), uTint, 0.45);
    float3 high = mix(float3(0.42, 0.26, 0.82), uTint, 0.3);
    float3 aurora = mix(low, high, smoothstep(0.0, h * 0.9, above));
    float strength = body * (0.3 + 0.7 * rays * rays) * clamp(uRise, 0.0, 1.0);
    // A dimmer second curtain further back.
    float hem2 = ridge - (70.0 + 30.0 * fbm3(float2(u * 0.005 - t * 0.025, 9.0 + t * 0.015))) * uDp;
    float above2 = hem2 - p.y;
    float back = smoothstep(-8.0 * uDp, 6.0 * uDp, above2) * exp(-max(above2, 0.0) / (h * 0.5)) * 0.35 * clamp(uRise, 0.0, 1.0);
    col += aurora * strength * 0.7 + high * back * 0.5;

    float land = smoothstep(-0.8 * uDp, 0.8 * uDp, p.y - ridge);
    float3 groundCol = mix(float3(0.022, 0.026, 0.045), float3(0.01, 0.012, 0.022), clamp((p.y - ridge) / (70.0 * uDp), 0.0, 1.0));
    // Aurora light caught along the top of the ridge.
    float rim = exp(-abs(p.y - ridge) / (1.4 * uDp)) * 0.22 * clamp(uRise, 0.0, 1.0);
    col = mix(col, groundCol, land) + low * rim;
    // The card's glass edge.
    col += exp(-abs(d) / (1.0 * uDp)) * 0.10;
    col = clamp(col, 0.0, 1.0);
    return half4(half3(col * cov * uAlpha), half(cov * uAlpha));
}
"""
