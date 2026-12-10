package com.rohitvarma.gesturecontrol

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// The draft's numbers (lake.js), in its units: the card at rest is 680 x 650 draft px.
private const val LAKE_W = 680f
private const val LAKE_H = 650f
private const val LAKE_TOP = 556f / 2410f      // the card's top at rest, as a share of the screen
private const val LAKE_CORNER = 48f
private const val LAKE_ICON_Y = 92f
private const val LAKE_ICON = 100f            // icon's size at rest
private const val LAKE_NAME_Y = 176f
private const val LAKE_STONE_Y = 494f
private const val LAKE_CAPTION_Y = 592f
private const val LAKE_CAPTION_STAGGER = 38f // one caption line, in scene units
private const val LAKE_STONE_R = 58f
private const val LAKE_MOON_REST = 300f
private const val LAKE_OPEN_MS = 440f
private const val LAKE_CLOSE_MS = 260f
private const val LAKE_MAX_STONES = 6

private val LakeGrow = CubicBezierEasing(0.15f, 0.45f, 0.05f, 1f)
private val LakeDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val LakeClose = CubicBezierEasing(0.32f, 0f, 0.2f, 1f)
private val LakeCaption = Color(0xFFE4ECEE)
private val LakeCaptionDanger = Color(0xFFF6968C)
private val LakeGlyph = Color(0xFFEEF6F4)
private val LakeGlyphDanger = Color(0xFFF48A80)
private val LakeTextShadow = Shadow(Color(0xE6000410), Offset(0f, 1f), 12f)
private val LakeNameShadow = Shadow(Color(0x99000810), Offset(0f, 2f), 10f)

private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
private fun smooth(a: Float, b: Float, x: Float): Float {
    val t = clamp01((x - a) / (b - a))
    return t * t * (3f - 2f * t)
}

/** Places this content with its centre at a point given in the parent's pixels. */
private fun Modifier.centredAt(x: () -> Float, y: () -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.place((x() - placeable.width / 2f).roundToInt(), (y() - placeable.height / 2f).roundToInt())
    }
}

/** Where everything is in one frame; filled in place, so a frame allocates nothing. */
private class LakeFrame {
    var e = 0f
    var ey = 0f
    var k = 0f
    var srcA = 1f
    var moonY = LAKE_MOON_REST
    var settle = 0f
    var ring = 0f
    var nameE = 0f
    var nameA = 0f
    var iconE = 0f
    var textA = 1f
    val stones = FloatArray(LAKE_MAX_STONES)
}

private fun LakeFrame.open(t: Float) {
    val done = t >= LAKE_OPEN_MS
    e = if (done) 1f else LakeGrow.transform(clamp01(t / 400f))
    ey = if (done) 1f else LakeGrow.transform(clamp01((t - 16f) / 384f))
    k = if (done) 1f else LakeGrow.transform(clamp01(t / 340f))
    srcA = if (done) 0f else 1f - smooth(0f, 110f, t)
    moonY = LAKE_MOON_REST + 30f * (1f - LakeDecelerate.transform(clamp01(t / LAKE_OPEN_MS)))
    settle = if (done) 0f else (1f - clamp01(t / LAKE_OPEN_MS)).let { it * it }
    for (i in stones.indices) stones[i] = if (done) 1f else LakeDecelerate.transform(clamp01((t - 120f - 25f * i) / 220f))
    nameE = if (done) 1f else LakeGrow.transform(clamp01(t / 380f))
    nameA = if (done) 1f else smooth(55f, 125f, t)
    iconE = if (done) 1f else LakeGrow.transform(clamp01(t / 390f))
    textA = 1f
    ring = if (done) 1f else 0f
}

private fun LakeFrame.close(t: Float, held: FloatArray) {
    val c = clamp01(t / LAKE_CLOSE_MS)
    e = 1f - LakeClose.transform(c)
    ey = e
    k = 1f - LakeClose.transform(clamp01(t / (LAKE_CLOSE_MS - 20f)))
    moonY = LAKE_MOON_REST
    settle = 0f
    ring = 1f
    held.copyInto(stones)
    textA = 1f - smooth(0f, 110f, t)
    srcA = smooth(120f, 240f, t)
    nameE = e
    nameA = 1f - smooth(90f, 160f, t)
    iconE = e
}

/** The closing moment whose card size matches an opening cut short at [grown]. */
private fun closeStartFor(grown: Float): Float {
    var low = 0f
    var high = LAKE_CLOSE_MS
    repeat(18) {
        val mid = (low + high) / 2f
        if (1f - LakeClose.transform(mid / LAKE_CLOSE_MS) > grown) low = mid else high = mid
    }
    return (low + high) / 2f
}

/**
 * Night lake: the tapped card grows into a window on a still mountain lake at night. A soft
 * moon rises a little over three dark ridges, the lake mirrors them and holds the moon's light
 * as a slow wavering column, and the actions are round stones of dark glass that land on the
 * water one after another, each with a faint ring and its own reflection. Closing shrinks the
 * window back into the card.
 */
@Composable
internal fun NightLakeActions(
    visible: Boolean,
    sourceCard: Rect?,
    sourceLabel: Rect?,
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
    // Draft milliseconds: the opening runs 0 to 440, the closing 0 to 260, each stretched by Length.
    val openClock = remember { Animatable(0f) }
    val closeClock = remember { Animatable(LAKE_CLOSE_MS) }
    var closing by remember { mutableStateOf(true) }
    val held = remember { FloatArray(LAKE_MAX_STONES) }
    val frame = remember { LakeFrame() }
    LaunchedEffect(visible) {
        if (visible) {
            closing = false
            closeClock.snapTo(LAKE_CLOSE_MS)
            openClock.snapTo(0f)
            openClock.animateTo(LAKE_OPEN_MS, tween(tuning.millis(LAKE_OPEN_MS.toInt()).toInt(), easing = LinearEasing))
        } else {
            if (closing) return@LaunchedEffect
            // Close from wherever the opening got to.
            frame.open(openClock.value)
            frame.stones.copyInto(held)
            val start = if (openClock.value >= LAKE_OPEN_MS) 0f else closeStartFor(min(frame.e, frame.ey))
            closeClock.snapTo(start)
            closing = true
            closeClock.animateTo(
                LAKE_CLOSE_MS,
                tween(tuning.millis((LAKE_CLOSE_MS - start).toInt()).toInt().coerceAtLeast(1), easing = LinearEasing),
            )
        }
    }
    val running = !closing || closeClock.value < LAKE_CLOSE_MS
    if (!closing) frame.open(openClock.value) else frame.close(closeClock.value, held)

    // The water's clock runs at the Shimmer dial's pace; at 0 the lake is a still mirror.
    val shimmer = tuning.fraction(AppActionsParam.LAKE_SHIMMER)
    val waterClock = remember { floatArrayOf(4f) }
    val tick = remember { mutableIntStateOf(0) }
    val latestShimmer = rememberUpdatedState(shimmer)
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                waterClock[0] += ((now - last) / 1_000_000_000f).coerceIn(0f, 1f / 30f) * latestShimmer.value
                last = now
                tick.intValue++
            }
        }
    }
    val sinking = rememberUpdatedState(frame.k)
    LinkBackdrop(backdrop, 0.6f) { sinking.value }
    if (!running) return

    val density = LocalDensity.current
    val moonGlow = tuning.fraction(AppActionsParam.LAKE_MOON)
    val rimGlow = tuning.fraction(AppActionsParam.GLOW)
    val program = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching { RuntimeShader(NIGHT_LAKE_SKSL) }.getOrNull() else null
    }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val stoneUniform = remember { FloatArray(LAKE_MAX_STONES) }
    val dangerUniform = remember(actions) {
        FloatArray(LAKE_MAX_STONES) { i -> if (actions.getOrNull(i)?.kind == RecentAppActionKind.FORCE_STOP) 1f else 0f }
    }
    var nameWidth by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        // Screen px per draft unit: the draft's own size on the Pixel, narrower only where it must be.
        val pixelUnit = density.density / 2.625f
        val unit = min((width - with(density) { 32.dp.toPx() }) / LAKE_W, pixelUnit).coerceAtLeast(0.01f)
        val cardW = LAKE_W * unit
        val cardH = LAKE_H * unit
        val rest = Rect(Offset((width - cardW) / 2f, height * LAKE_TOP), Size(cardW, cardH))
        // The tapped card: its preview and the name row above it.
        val labelRow = sourceLabel != null && sourceLabel != sourceCard &&
            sourceLabel.height < with(density) { 40.dp.toPx() }
        val source = when {
            sourceCard != null && labelRow -> sourceCard.copy(top = min(sourceCard.top, sourceLabel!!.top))
            sourceCard != null -> sourceCard
            else -> Rect(Offset(width / 2f, height / 2f), cardW * 0.1f)
        }
        val f = frame
        val centre = Offset(lerp(source.center.x, rest.center.x, f.e), lerp(source.center.y, rest.center.y, f.ey))
        val half = Offset(lerp(source.width / 2f, cardW / 2f, f.e), lerp(source.height / 2f, cardH / 2f, f.ey))
        val now = Rect(centre - half, centre + half)
        val corner = lerp(with(density) { 16.dp.toPx() }, LAKE_CORNER * unit, min(f.e, f.ey))
        val scale = half.x / (LAKE_W / 2f)      // screen px per scene unit now
        val grown = min(f.e, f.ey)
        fun sceneX(x: Float) = centre.x + (x - LAKE_W / 2f) * scale
        fun sceneY(y: Float) = centre.y + (y - LAKE_H / 2f) * scale

        // The stones: the draft's four across the card; more get closer and a little smaller.
        val count = actions.size.coerceAtMost(LAKE_MAX_STONES)
        val step = if (count <= 4) 158f else 472f / (count - 1).coerceAtLeast(1)
        val firstX = LAKE_W / 2f - step * (count - 1) / 2f
        val radius = min(LAKE_STONE_R, step * 0.40f)
        for (i in 0 until LAKE_MAX_STONES) stoneUniform[i] = if (i < count) f.stones[i] else 0f

        ActionsScrim(f.k, 0.55f, visible, onDismiss)
        Canvas(Modifier.fillMaxSize()) {
            tick.intValue
            if (program != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                program.setFloatUniform("uBox", centre.x, centre.y, half.x, half.y)
                program.setFloatUniform("uRad", corner)
                program.setFloatUniform("uS", scale.coerceAtLeast(0.001f))
                program.setFloatUniform("uPx", pixelUnit)
                program.setFloatUniform("uT", waterClock[0])
                program.setFloatUniform("uSettle", f.settle)
                program.setFloatUniform("uMoonY", f.moonY)
                program.setFloatUniform("uRingT", f.ring)
                program.setFloatUniform("uP", grown)
                program.setFloatUniform("uN", count.toFloat())
                program.setFloatUniform("uX0", firstX)
                program.setFloatUniform("uDX", step)
                program.setFloatUniform("uR0", radius)
                program.setFloatUniform("uSt", stoneUniform)
                program.setFloatUniform("uDng", dangerUniform)
                program.setFloatUniform("uGlow", moonGlow)
                program.setFloatUniform("uShim", shimmer)
                program.setFloatUniform("uRim", rimGlow)
                paint.shader = program
                val reach = 46.dp.toPx()
                drawIntoCanvas {
                    it.nativeCanvas.drawRect(now.left - reach, now.top - reach, now.right + reach, now.bottom + reach, paint)
                }
            } else {
                drawLakeFallback(now, corner, scale, f, moonGlow, count, firstX, step, radius, dangerUniform)
            }
            // The tapped card's own face, fading into the scene as it grows (and back as it closes).
            if (f.srcA > 0.01f) drawCardFace(now, corner, source, sourceCard, thumbnail, f.srcA)
            // The icon's soft shadow at rest.
            val iconShadow = 0.35f * smooth(0.05f, 1f, f.iconE)
            if (iconShadow > 0.01f) {
                val r = LAKE_ICON / 2f * unit
                val c = Offset(lerp(iconStartX(source, sourceLabel, labelRow, density.density), rest.center.x, f.iconE),
                    lerp(iconStartY(source, sourceLabel, labelRow), rest.top + LAKE_ICON_Y * unit, f.iconE) + r * 0.18f)
                drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = iconShadow), Color.Transparent), c, r * 1.25f), r * 1.25f, c)
            }
        }

        // The app's icon and name, flying from the card's name row to the top of the window.
        val iconFrom = if (labelRow) with(density) { 24.dp.toPx() } else min(source.width, source.height) * 0.6f
        val iconSize = lerp(iconFrom, LAKE_ICON * unit, f.iconE).coerceAtLeast(1f)
        val iconDp = iconSize.toDp(density)
        Box(
            Modifier
                .centredAt(
                    { lerp(iconStartX(source, sourceLabel, labelRow, density.density), rest.center.x, f.iconE) },
                    { lerp(iconStartY(source, sourceLabel, labelRow), rest.top + LAKE_ICON_Y * unit, f.iconE) },
                )
                .requiredSize(iconDp)
                .clip(RoundedCornerShape(iconDp * 0.29f))
                .then(if (visible && interactive && onOpen != null) Modifier.tap(onClick = onOpen) else Modifier),
        ) { AppIcon(icon, iconDp) }

        val nameFromScale = if (labelRow) 14f / 16f else 0.6f
        val nameScale = lerp(nameFromScale, 1f, f.nameE)
        val nameFromX = if (labelRow) sourceLabel!!.left + with(density) { 33.dp.toPx() } + nameWidth * nameFromScale / 2f else source.center.x
        val nameFromY = if (labelRow) sourceLabel!!.center.y else source.center.y
        Text(
            label,
            modifier = Modifier
                .centredAt(
                    { lerp(nameFromX, rest.center.x, f.nameE) },
                    { lerp(nameFromY, rest.top + LAKE_NAME_Y * unit, f.nameE) },
                )
                .widthIn(max = (cardW - with(density) { 32.dp.toPx() }).toDp(density))
                .onSizeChanged { nameWidth = it.width.toFloat() }
                .graphicsLayer {
                    alpha = f.nameA
                    scaleX = nameScale
                    scaleY = nameScale
                },
            color = RecentsTextPrimary,
            style = MaterialTheme.typography.titleMedium.copy(shadow = LakeNameShadow),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )

        // The stones' glyphs, captions and tap targets, moving with each stone as it lands.
        val slot = (step * unit).toDp(density)
        actions.take(count).forEachIndexed { index, action ->
            val ps = f.stones[index]
            val shown = smooth(0f, 0.35f, ps) * f.textA
            if (shown <= 0.003f) return@forEachIndexed
            val danger = action.kind == RecentAppActionKind.FORCE_STOP
            val sx = firstX + step * index
            val stoneScale = 0.85f + 0.15f * ps
            val stoneY = LAKE_STONE_Y + (1f - ps) * 22f
            val r = radius * stoneScale
            // Captions belong to the card: they grow with it, from the draft's size on the Pixel.
            val captionScale = stoneScale * scale / pixelUnit
            // More than four stones: every second caption sits a line lower, so each has two slots of width.
            val captionDrop = if (count <= 4) 0f else if (captionSitsLower(index, count)) LAKE_CAPTION_STAGGER - 14f else -14f
            Icon(
                action.kind.outlinedIcon(),
                contentDescription = null,
                tint = if (danger) LakeGlyphDanger else LakeGlyph,
                modifier = Modifier
                    .centredAt({ sceneX(sx) }, { sceneY(stoneY) })
                    .requiredSize((52f * (radius / LAKE_STONE_R) * scale * stoneScale).toDp(density))
                    .graphicsLayer { alpha = shown },
            )
            Text(
                action.shortTitle,
                modifier = Modifier
                    .centredAt({ sceneX(sx) }, { sceneY(LAKE_CAPTION_Y + captionDrop + (stoneY - LAKE_STONE_Y)) })
                    .wrapContentWidth(unbounded = true)
                    .graphicsLayer {
                        alpha = shown
                        scaleX = captionScale
                        scaleY = captionScale
                    },
                color = if (danger) LakeCaptionDanger else LakeCaption,
                style = MaterialTheme.typography.labelLarge.copy(shadow = LakeTextShadow),
                fontSize = if (count <= 4) 13.5.sp else 12.5.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
                textAlign = TextAlign.Center,
            )
            val enabled = visible && interactive && !closing && ps > 0.6f
            if (enabled) {
                val top = sceneY(stoneY) - r * scale - with(density) { 4.dp.toPx() }
                val bottom = sceneY(LAKE_CAPTION_Y + captionDrop) + with(density) { 12.dp.toPx() }
                val targetW = max(slot.value, 48f).dp
                val targetH = max(bottom - top, with(density) { 48.dp.toPx() })
                Box(
                    Modifier
                        .centredAt({ sceneX(sx) }, { (top + bottom) / 2f })
                        .requiredSize(targetW, targetH.toDp(density))
                        .clip(RoundedCornerShape(18.dp))
                        .tap(onClick = action.onClick),
                )
            }
        }
    }
}

private fun iconStartX(source: Rect, label: Rect?, labelRow: Boolean, density: Float): Float =
    if (labelRow && label != null) label.left + 14f * density else source.center.x

private fun iconStartY(source: Rect, label: Rect?, labelRow: Boolean): Float =
    if (labelRow && label != null) label.center.y else source.center.y

/** The card as it sits in the grid: dark glass with its preview, stretched to [now]. */
private fun DrawScope.drawCardFace(now: Rect, corner: Float, source: Rect, preview: Rect?, thumbnail: Painter?, alpha: Float) {
    val clip = Path().apply { addRoundRect(RoundRect(now, CornerRadius(corner))) }
    clipPath(clip) {
        drawRect(Color(0xFF1B1E26), now.topLeft, now.size, alpha = alpha)
        if (thumbnail != null && source.width > 0f && source.height > 0f) {
            val p = preview ?: source
            val sx = now.width / source.width
            val sy = now.height / source.height
            val left = now.left + (p.left - source.left) * sx
            val top = now.top + (p.top - source.top) * sy
            translate(left, top) {
                with(thumbnail) { draw(Size(p.width * sx, p.height * sy), alpha = alpha) }
            }
        }
    }
}

/** Below Android 13: the lake painted, without its ripples. */
private fun DrawScope.drawLakeFallback(
    now: Rect,
    corner: Float,
    scale: Float,
    f: LakeFrame,
    moonGlow: Float,
    count: Int,
    firstX: Float,
    step: Float,
    radius: Float,
    danger: FloatArray,
) {
    if (now.width < 2f) return
    val grown = min(f.e, f.ey)
    fun x(u: Float) = now.left + u * scale
    fun y(v: Float) = now.top + v * scale + (now.height - LAKE_H * scale) / 2f
    val horizon = y(376f)
    // A soft shadow round the card.
    val shadow = 14.dp.toPx()
    drawRoundRect(Color.Black.copy(alpha = 0.25f * grown), now.topLeft - Offset(shadow / 2f, -shadow / 4f),
        Size(now.width + shadow, now.height + shadow), CornerRadius(corner + shadow / 2f))
    val clip = Path().apply { addRoundRect(RoundRect(now, CornerRadius(corner))) }
    clipPath(clip) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF0B1626), Color(0xFF1F3344), Color(0xFF3A3F43)), now.top, horizon),
            now.topLeft, Size(now.width, horizon - now.top))
        drawRect(Brush.verticalGradient(listOf(Color(0xFF1A2836), Color(0xFF09121B)), horizon, now.bottom),
            Offset(now.left, horizon), Size(now.width, now.bottom - horizon))
        val moon = Offset(x(340f), y(f.moonY))
        val mr = 45f * scale
        if (moonGlow > 0f) {
            drawCircle(Brush.radialGradient(listOf(Color(0xFF9EE0B8).copy(alpha = 0.22f * moonGlow), Color.Transparent), moon, mr * 2.6f), mr * 2.6f, moon)
            val column = Brush.horizontalGradient(
                listOf(Color.Transparent, Color(0xFF6BCC8F).copy(alpha = 0.22f * moonGlow), Color.Transparent),
                moon.x - mr, moon.x + mr,
            )
            drawRect(column, Offset(moon.x - mr, horizon), Size(mr * 2f, y(560f) - horizon))
        }
        drawCircle(Color(0xFFA8B8A8), mr, moon)
        for ((i, tone) in listOf(Color(0xFF17232F), Color(0xFF0F1925), Color(0xFF0A111A)).withIndex()) {
            val base = horizon - (3 - i) * 7f * scale
            val ridge = Path().apply {
                moveTo(now.left, horizon)
                lineTo(now.left, base - 8f * scale)
                cubicTo(x(200f), base - (30f - i * 8f) * scale, x(420f), base + 6f * scale, now.right, base - (14f + i * 4f) * scale)
                lineTo(now.right, horizon)
                close()
            }
            drawPath(ridge, tone)
        }
        for (i in 0 until count) {
            val ps = f.stones[i]
            val a = smooth(0f, 0.35f, ps)
            if (a <= 0f) continue
            val r = radius * (0.85f + 0.15f * ps) * scale
            val c = Offset(x(firstX + step * i), y(LAKE_STONE_Y + (1f - ps) * 22f))
            val tint = if (danger[i] > 0.5f) Color(0xFF35141A) else Color(0xFF142A2A)
            drawOval(Color.Black.copy(alpha = 0.3f * a), Offset(c.x - r * 1.1f, c.y + r * 0.6f), Size(r * 2.2f, r * 0.6f))
            drawCircle(tint.copy(alpha = 0.92f * a), r, c)
            drawCircle(Color(0xFF8CBFB3).copy(alpha = 0.25f * a), r, c, style = Stroke(1.dp.toPx()))
        }
    }
    drawRoundRect(Color.White.copy(alpha = 0.12f * grown), now.topLeft, now.size, CornerRadius(corner), style = Stroke(1.dp.toPx()))
}
