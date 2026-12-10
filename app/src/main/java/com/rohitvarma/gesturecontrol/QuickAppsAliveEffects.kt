package com.rohitvarma.gesturecontrol

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Round 2's card effects (2026-10-07): how each one moves over time and how it is drawn. The
 * Quick Apps panel and the Settings preview both draw through these, so the preview is the real
 * thing. Times are seconds since the card started to open, already scaled by the panel's speed.
 * Nothing here uses blur filters: soft edges come from gradients and stacked translucent shapes.
 */
internal object AliveMotion {
    /** Every opening effect has finished by now; a panel opened with animations off starts here. */
    const val SETTLED_SECONDS = 1.6f

    // The light starts round the rim as the card lands, and laps it once.
    private const val RIM_RUN_START = 0.16f
    private const val RIM_RUN_SECONDS = 0.95f
    // The running light is this share of the rim's length.
    const val RIM_RUN_LENGTH = 0.17f

    /** How far round the rim the light has run (0 to 1), or null while it isn't running. */
    fun rimRun(seconds: Float): Float? {
        val fraction = (seconds - RIM_RUN_START) / RIM_RUN_SECONDS
        if (fraction <= 0f || fraction >= 1f) return null
        // Quick out of the thumb, easing as it comes home.
        return 1f - (1f - fraction) * (1f - fraction) * (1f - fraction) * 0.65f - (1f - fraction) * 0.35f
    }

    /** The running light's brightness: it fades in leaving the thumb and out arriving back. */
    fun rimRunAlpha(seconds: Float): Float {
        val fraction = (seconds - RIM_RUN_START) / RIM_RUN_SECONDS
        if (fraction <= 0f || fraction >= 1f) return 0f
        return minOf(fraction / 0.12f, (1f - fraction) / 0.18f, 1f)
    }

    /** The soft glow the run leaves on the rim, 0 to 1. */
    fun rimRest(seconds: Float): Float =
        ((seconds - RIM_RUN_START - RIM_RUN_SECONDS * 0.55f) / 0.45f).coerceIn(0f, 1f)

    // The glass lands, squashes against its arrival and wobbles once.
    private const val JELLY_START = 0.2f
    // At 70% the swings are about 7%, 3% and 1.5%, as in the draft (0.1 with a faster decay
    // measured 2-3% on the Pixel: too little to see).
    private const val JELLY_SQUASH = 0.15f
    private const val JELLY_HZ = 1.8f
    private const val JELLY_DECAY = 2.8f

    /**
     * How the landing glass is pressed in: positive presses it shorter (by [JELLY_KEEP_VOLUME]
     * times this), negative narrower; it never grows past its resting size ([revealScales]).
     */
    fun jellySquash(seconds: Float, jelly: Float): Float {
        if (jelly <= 0f || seconds <= JELLY_START) return 0f
        val t = seconds - JELLY_START
        if (t >= JELLY_SECONDS) return 0f
        // Faded to nothing over its last moments, so it never stops on a step.
        val tail = ((JELLY_SECONDS - t) / 0.3f).coerceIn(0f, 1f)
        return jelly * JELLY_SQUASH * tail * exp(-JELLY_DECAY * t) * sin(2f * PI.toFloat() * JELLY_HZ * t)
    }

    const val JELLY_KEEP_VOLUME = 0.85f
    private const val JELLY_SECONDS = 1.38f

    // Icons trailing the glass: a damped spring from "left behind" to in place.
    // Slow enough to be seen once the icons have faded in (at 12 rad/s it was over in 150 ms).
    private const val FLOAT_OMEGA = 7f
    private const val FLOAT_DAMPING = 0.45f
    const val FLOAT_DP = 40f

    /**
     * How far an icon still trails behind the glass, as a share of its full lag (1 at the start,
     * dipping a little past 0 as it overshoots, then 0).
     */
    fun floatLag(seconds: Float): Float {
        if (seconds <= 0f) return 1f
        if (seconds >= 1.55f) return 0f
        val damped = FLOAT_OMEGA * sqrt(1f - FLOAT_DAMPING * FLOAT_DAMPING)
        return exp(-FLOAT_DAMPING * FLOAT_OMEGA * seconds) * cos(damped * seconds)
    }

    /**
     * Icons further from the thumb's edge trail more (odd rows a touch more again); the column at
     * the edge hardly moves, so no icon is pushed against the card's rim and cut by it.
     */
    fun floatWeight(columnFromEdge: Int, row: Int): Float = 0.25f + columnFromEdge * 0.42f + (row % 2) * 0.08f

    /**
     * When an icon starts to pop in for Ripple open: later the further it is from the thumb, in
     * grid cells (the thumb sits just past the card's edge).
     */
    fun rippleDelayMillis(column: Int, row: Int, columns: Int, thumbRow: Float, fromLeft: Boolean, ripple: Float): Int {
        val thumbColumn = if (fromLeft) -1.3f else columns + 0.3f
        val distance = hypot(column - thumbColumn, row - thumbRow)
        val perCell = 30f + 30f * ripple
        return (40f + (distance - 1f).coerceAtLeast(0f) * perCell).roundToInt().coerceAtMost(RIPPLE_MAX_DELAY_MILLIS)
    }

    const val RIPPLE_MAX_DELAY_MILLIS = 300
    const val RIPPLE_MILLIS = 380

    /** An icon's scale as it pops in ([progress] 0 to 1): from small, a little past full size, back. */
    fun rippleScale(progress: Float, ripple: Float): Float {
        val from = 1f - 0.62f * ripple
        val p = progress.coerceIn(0f, 1f)
        // Ease out with an overshoot (an "ease out back" curve), stronger with the dial.
        val back = 1.2f + 1.4f * ripple
        val q = p - 1f
        val eased = 1f + (back + 1f) * q * q * q + back * q * q
        return from + (1f - from) * eased
    }

    fun rippleAlpha(progress: Float): Float = (progress / 0.35f).coerceIn(0f, 1f)

    // The breathing colours drift on slow, unrelated cycles.
    private val BREATH_PERIODS = floatArrayOf(22f, 26f, 18f)

    /** Where breathing blob [index] is at [seconds], as a fraction of the card, and its size. */
    fun breathBlob(index: Int, seconds: Float): Triple<Float, Float, Float> {
        val phase = 2f * PI.toFloat() * seconds / BREATH_PERIODS[index]
        // Smooth back and forth, like the drafts' alternating drifts.
        val swing = (1f - cos(phase)) / 2f
        return when (index) {
            0 -> Triple(0.70f - 0.25f * swing, 0.10f + 0.30f * swing, 0.55f + 0.08f * swing)
            1 -> Triple(0.15f + 0.30f * swing, 0.60f - 0.20f * swing, 0.60f - 0.08f * swing)
            else -> Triple(0.80f - 0.30f * swing, 0.85f - 0.25f * swing, 0.50f + 0.08f * swing)
        }
    }

    const val TOUCH_GLOW_MILLIS = 420
}

/** Ripple open's pop-in for one icon: small to a little past full size and back, fading in. */
@Composable
internal fun RippleEntrance(motion: OverlayMotion, delayMillis: Int, ripple: Float, content: @Composable () -> Unit) {
    // Linear time: the pop's own curve does the easing.
    val progress = motion.entrance(delayMillis, AliveMotion.RIPPLE_MILLIS, easing = LinearEasing)
    Box(
        Modifier.graphicsLayer {
            val p = progress.value
            val scale = AliveMotion.rippleScale(p, ripple)
            scaleX = scale
            scaleY = scale
            alpha = AliveMotion.rippleAlpha(p)
        },
    ) {
        content()
    }
}

/**
 * The rim's running light and the soft glow it leaves. [startPoint] is where the thumb is, on the
 * card's edge; the light runs down from it first on either side.
 */
internal fun DrawScope.drawAliveRimLight(
    strength: Float,
    seconds: Float,
    startPoint: Offset,
    fromLeft: Boolean,
    accent: Color,
    cornerPx: Float,
    cache: RimPathCache,
) {
    if (strength <= 0f) return
    val rest = AliveMotion.rimRest(seconds)
    if (rest > 0f) {
        val rim = RoundRect(Rect(Offset.Zero, size), CornerRadius(cornerPx))
        val path = Path().apply { addRoundRect(rim) }
        // A soft glow hugging the rim, inside the card (the card clips anything outside it).
        listOf(7f to 0.06f, 4.5f to 0.09f, 2.5f to 0.14f).forEach { (widthDp, alpha) ->
            drawPath(path, accent.copy(alpha = alpha * strength * rest), style = Stroke(width = widthDp.dp.toPx() * 2f))
        }
        drawPath(
            path,
            lerp(accent, Color.White, 0.35f).copy(alpha = 0.55f * strength * rest),
            style = Stroke(width = 1.2.dp.toPx() * 2f),
        )
    }
    val run = AliveMotion.rimRun(seconds) ?: return
    val alpha = AliveMotion.rimRunAlpha(seconds) * strength
    if (alpha <= 0f) return
    val measure = cache.measure(size, cornerPx)
    val length = measure.length
    if (length <= 0f) return
    val start = cache.distanceAt(startPoint) * length
    // Clockwise is down the right edge; on the left the light runs the other way, also down.
    val direction = if (fromLeft) -1f else 1f
    val head = start + direction * run * length
    val tail = head - direction * AliveMotion.RIM_RUN_LENGTH * length
    val pieces = 10
    for (piece in 0 until pieces) {
        // Tail to head, each piece brighter: a comet of light along the rim.
        val from = tail + (head - tail) * piece / pieces
        val to = tail + (head - tail) * (piece + 1) / pieces
        val fade = (piece + 1f) / pieces
        val segment = cache.segment(minOf(from, to), maxOf(from, to))
        // The card clips everything outside its rim, so only the inner half of each stroke shows.
        val glow = lerp(accent, Color.White, 0.3f)
        drawPath(segment, glow.copy(alpha = 0.16f * alpha * fade), style = Stroke(width = 18.dp.toPx(), cap = StrokeCap.Round))
        drawPath(segment, glow.copy(alpha = 0.30f * alpha * fade), style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round))
        drawPath(segment, lerp(accent, Color.White, 0.6f).copy(alpha = 0.6f * alpha * fade), style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round))
        drawPath(
            segment,
            Color.White.copy(alpha = alpha * fade * fade),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

/** The card's rim as a measured path, rebuilt only when the card's size changes. */
internal class RimPathCache {
    private val measure = PathMeasure()
    private val segmentPath = Path()
    private var builtFor: Pair<Size, Float>? = null
    private var samples = FloatArray(0)
    var lengthPx = 0f
        private set

    fun measure(size: Size, cornerPx: Float): RimPathCache {
        if (builtFor != size to cornerPx) {
            builtFor = size to cornerPx
            // Clockwise, so "forward" is down the right edge (Compose's default is counter-clockwise).
            val path = Path().apply {
                addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(cornerPx)), Path.Direction.Clockwise)
            }
            measure.setPath(path, forceClosed = true)
            lengthPx = measure.length
            // Points round the rim, so the thumb's spot can be found on it.
            samples = FloatArray(SAMPLES * 2)
            for (i in 0 until SAMPLES) {
                val point = measure.getPosition(lengthPx * i / SAMPLES)
                samples[i * 2] = point.x
                samples[i * 2 + 1] = point.y
            }
        }
        return this
    }

    val length: Float get() = lengthPx

    /** The share of the rim's length (0 to 1) at the rim point nearest [point]. */
    fun distanceAt(point: Offset): Float {
        var best = 0
        var bestDistance = Float.MAX_VALUE
        for (i in 0 until SAMPLES) {
            val d = hypot(samples[i * 2] - point.x, samples[i * 2 + 1] - point.y)
            if (d < bestDistance) {
                bestDistance = d
                best = i
            }
        }
        return best / SAMPLES.toFloat()
    }

    /** The rim from [from] to [to] (pixels along it, either may wrap past the start). */
    fun segment(from: Float, to: Float): Path {
        segmentPath.reset()
        val length = lengthPx
        if (length <= 0f) return segmentPath
        var a = from % length
        if (a < 0f) a += length
        val span = (to - from).coerceIn(0f, length)
        val b = a + span
        if (b <= length) {
            measure.getSegment(a, b, segmentPath, startWithMoveTo = true)
        } else {
            measure.getSegment(a, length, segmentPath, startWithMoveTo = true)
            measure.getSegment(0f, b - length, segmentPath, startWithMoveTo = false)
        }
        return segmentPath
    }

    private companion object {
        const val SAMPLES = 240
    }
}

/** A warm pool of the panel colour at the thumb's edge, [appear] 0 to 1 as the card opens. */
internal fun DrawScope.drawAliveThumbLight(strength: Float, appear: Float, fromLeft: Boolean, thumbY: Float, accent: Color) {
    val level = strength * appear.coerceIn(0f, 1f)
    if (level <= 0f) return
    val centre = Offset(if (fromLeft) -size.width * 0.18f else size.width * 1.18f, thumbY.coerceIn(0f, size.height))
    val radius = size.width * 1.05f
    val bright = lerp(accent, Color.White, 0.45f)
    drawRect(
        Brush.radialGradient(
            0f to bright.copy(alpha = 0.85f * level),
            0.2f to bright.copy(alpha = 0.46f * level),
            0.42f to accent.copy(alpha = 0.20f * level),
            0.62f to accent.copy(alpha = 0.05f * level),
            0.75f to Color.Transparent,
            center = centre,
            radius = radius,
        ),
    )
}

/**
 * A thick glass edge: a bright curve along the top-left, a softer one bottom-right, the glass's
 * thickness lit just inside them, and a faint colour fringe a little further in.
 */
internal fun DrawScope.drawAliveLiquidRim(strength: Float, cornerPx: Float) {
    if (strength <= 0f) return
    fun rimPath(inset: Float) = Path().apply {
        addRoundRect(
            RoundRect(
                Rect(inset, inset, size.width - inset, size.height - inset),
                CornerRadius((cornerPx - inset).coerceAtLeast(0f)),
            ),
        )
    }
    val diagonal = Offset(size.width, size.height)
    fun edgeLight(alphaStart: Float, alphaEnd: Float) = Brush.linearGradient(
        0f to Color.White.copy(alpha = alphaStart * strength),
        0.16f to Color.White.copy(alpha = alphaStart * 0.26f * strength),
        0.32f to Color.Transparent,
        0.7f to Color.Transparent,
        0.86f to Color.White.copy(alpha = alphaEnd * 0.3f * strength),
        1f to Color.White.copy(alpha = alphaEnd * strength),
        start = Offset.Zero,
        end = diagonal,
    )
    // The glass's thickness: light falling off smoothly inward from the edge, from many faint
    // strokes laid on each other (one wide band; separate strokes read as stacked lines).
    val band = 7.dp.toPx()
    val steps = 14
    for (step in 1..steps) {
        val width = band * 2f * step / steps
        drawPath(rimPath(0f), edgeLight(0.05f, 0.03f), style = Stroke(width = width))
    }
    // The bright curve where the edge catches the light, right at the rim.
    drawPath(rimPath(1.dp.toPx()), edgeLight(0.95f, 0.6f), style = Stroke(width = 2.dp.toPx()))
    // The colour fringe, as light splits in thick glass.
    drawPath(
        rimPath(3.dp.toPx()),
        Brush.linearGradient(
            0f to Color(0xFF7FD8FF).copy(alpha = 0.24f * strength),
            0.3f to Color.Transparent,
            0.5f to Color(0xFFFF9AD0).copy(alpha = 0.18f * strength),
            0.7f to Color.Transparent,
            1f to Color(0xFFFFE08A).copy(alpha = 0.18f * strength),
            start = Offset(0f, size.height),
            end = Offset(size.width, 0f),
        ),
        style = Stroke(width = 1.dp.toPx()),
    )
}

/** Colour drifting slowly under the frost: the panel colour and two of the icons' colours. */
internal fun DrawScope.drawAliveBreath(strength: Float, seconds: Float, colours: List<Color>, appear: Float = 1f) {
    val level = strength * appear.coerceIn(0f, 1f)
    if (level <= 0f || colours.isEmpty()) return
    val reach = maxOf(size.width, size.height)
    for (index in 0 until 3) {
        val colour = colours[index % colours.size]
        val (x, y, r) = AliveMotion.breathBlob(index, seconds)
        val radius = reach * r
        val centre = Offset(size.width * x, size.height * y)
        drawCircle(
            Brush.radialGradient(
                0f to colour.copy(alpha = 0.34f * level),
                0.45f to colour.copy(alpha = 0.16f * level),
                1f to Color.Transparent,
                center = centre,
                radius = radius,
            ),
            radius = radius,
            center = centre,
        )
    }
}

/** Light swelling through the glass from the touched icon at [centre], [progress] 0 to 1. */
internal fun DrawScope.drawAliveTouchGlow(strength: Float, centre: Offset, progress: Float, fade: Float, accent: Color) {
    val level = strength * fade.coerceIn(0f, 1f)
    if (level <= 0f || progress <= 0f) return
    val eased = 1f - (1f - progress) * (1f - progress) * (1f - progress)
    val radius = 22.dp.toPx() + (size.width * 1.05f - 22.dp.toPx()) * eased
    // Brightest as it starts, settling as it spreads.
    val bloom = 1f - 0.35f * eased
    drawCircle(
        Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.70f * level * bloom),
            0.10f to lerp(accent, Color.White, 0.5f).copy(alpha = 0.52f * level * bloom),
            0.28f to lerp(accent, Color.White, 0.2f).copy(alpha = 0.30f * level * bloom),
            0.5f to accent.copy(alpha = 0.10f * level * bloom),
            0.72f to Color.Transparent,
            center = centre,
            radius = radius,
        ),
        radius = radius,
        center = centre,
    )
}

/**
 * Behind one icon (drawn in its 50 dp tile, [icon] centred at [iconSizePx]): its shade cast away
 * from the thumb's light with a lit edge toward it (Thumb light), and its reflection in the glass
 * below it (Glass floor).
 */
internal fun DrawScope.drawAliveIconExtras(
    alive: QuickAppsAlive,
    icon: ImageBitmap?,
    iconSizePx: Float,
    lightFromLeft: Boolean,
    artBottom: Float = 1f,
) {
    if (icon == null || (alive.thumbLight <= 0f && alive.floor <= 0f)) return
    val left = (size.width - iconSizePx) / 2f
    val top = (size.height - iconSizePx) / 2f
    val dstSize = IntSize(iconSizePx.roundToInt(), iconSizePx.roundToInt())
    fun drawIconAt(dx: Float, dy: Float, alpha: Float, tint: Color) = drawImage(
        icon,
        dstOffset = IntOffset((left + dx).roundToInt(), (top + dy).roundToInt()),
        dstSize = dstSize,
        alpha = alpha.coerceIn(0f, 1f),
        colorFilter = ColorFilter.tint(tint),
    )
    // On a glass tile the icon stands on the tile, so its reflection starts below the tile.
    if (alive.floor > 0f) {
        drawIconReflection(alive.floor, icon, left, top, dstSize, artBottom, standOn = if (alive.tiles > 0f) size.height else null)
    }
    if (alive.thumbLight > 0f) {
        val away = if (lightFromLeft) 1f else -1f
        val k = alive.thumbLight
        // The shade: the icon's own silhouette, offset away from the light, softened in steps.
        listOf(1f to 0.20f, 2f to 0.13f, 3.2f to 0.08f).forEach { (stepDp, alpha) ->
            drawIconAt(away * stepDp.dp.toPx(), stepDp.dp.toPx() * 0.6f, alpha * k, Color.Black)
        }
        // A sliver of light along the icon's edge facing the thumb.
        drawIconAt(-away * 1.1.dp.toPx(), 0f, 0.55f * k, Color(0xFFFFE3EA))
    }
}

/** The icon mirrored in polished glass below it, fading away, with a fine line where it stands. */
private fun DrawScope.drawIconReflection(
    strength: Float,
    icon: ImageBitmap,
    left: Float,
    top: Float,
    dstSize: IntSize,
    artBottom: Float,
    standOn: Float?,
) {
    val gap = 1.5.dp.toPx()
    val artHeight = dstSize.height * artBottom
    // The line the icon's art (or its tile) stands on; the reflection hangs below it. On a tile
    // the art is mirrored as if it stood on the tile's foot.
    val floor = standOn?.let { maxOf(it, top + artHeight) } ?: (top + artHeight)
    val depth = (if (standOn != null) 11f else 13f).dp.toPx()
    val area = Rect(left, floor + gap, left + dstSize.width, floor + gap + depth)
    val bitmap = icon.asAndroidBitmap()
    // The icon mirrored about the floor, faded out with depth in one shader: a destination-in
    // blend over a saved layer left the reflection unfaded on the emulator.
    val mirror = android.graphics.Matrix().apply {
        setScale(dstSize.width / bitmap.width.toFloat(), -dstSize.height / bitmap.height.toFloat())
        postTranslate(left, floor + gap + artHeight)
    }
    val picture = android.graphics.BitmapShader(bitmap, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
        .apply { setLocalMatrix(mirror) }
    // Fading faster near the top, the way a reflection in glass dies away.
    val fade = android.graphics.LinearGradient(
        0f, area.top, 0f, area.bottom,
        intArrayOf(android.graphics.Color.WHITE, 0x99FFFFFF.toInt(), 0x40FFFFFF, android.graphics.Color.TRANSPARENT),
        floatArrayOf(0f, 0.35f, 0.7f, 1f),
        android.graphics.Shader.TileMode.CLAMP,
    )
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
        shader = android.graphics.ComposeShader(picture, fade, android.graphics.PorterDuff.Mode.DST_IN)
        alpha = (255 * 0.7f * strength).roundToInt().coerceIn(0, 255)
    }
    drawIntoCanvas { it.nativeCanvas.drawRect(area.left, area.top, area.right, area.bottom, paint) }
    drawAliveFloorLine(strength, floor + gap / 2f, left + dstSize.width / 2f, dstSize.width * 0.62f)
}

/** Glass floor's fine line of light where something stands, [spread] each side of [centreX]. */
internal fun DrawScope.drawAliveFloorLine(strength: Float, y: Float, centreX: Float, spread: Float) {
    if (strength <= 0f) return
    drawLine(
        Brush.horizontalGradient(
            0f to Color.Transparent,
            0.5f to Color.White.copy(alpha = 0.40f * strength),
            1f to Color.Transparent,
            startX = centreX - spread,
            endX = centreX + spread,
        ),
        start = Offset(centreX - spread, y),
        end = Offset(centreX + spread, y),
        strokeWidth = 1.dp.toPx(),
    )
}

/**
 * The card's shadow in the panel colour, as light through tinted glass casts: widening, fainter
 * layers around and below the card. [draw] gets each layer's rectangle, corner radius and colour,
 * so the panel's dim layer (an Android canvas) and the Settings preview share it.
 */
internal inline fun colourShadowLayers(
    strength: Float,
    card: Rect,
    density: Float,
    colour: Int,
    draw: (Rect, Float, Int) -> Unit,
) {
    if (strength <= 0f) return
    val red = android.graphics.Color.red(colour)
    val green = android.graphics.Color.green(colour)
    val blue = android.graphics.Color.blue(colour)
    // A halo all round.
    for (layer in 0 until 5) {
        val grow = (4f + layer * 6f) * density
        val alpha = 0.055f * strength * (1f - layer / 5f)
        draw(
            Rect(card.left - grow, card.top - grow, card.right + grow, card.bottom + grow),
            26f * density + grow,
            android.graphics.Color.argb((255 * alpha).roundToInt(), red, green, blue),
        )
    }
    // The shadow proper: falling below the card.
    for (layer in 0 until 7) {
        val grow = (2f + layer * 5f) * density
        val alpha = 0.075f * strength * (1f - layer / 7f)
        draw(
            Rect(card.left - grow, card.top + 10f * density - grow * 0.3f, card.right + grow, card.bottom + 14f * density + grow),
            26f * density + grow,
            android.graphics.Color.argb((255 * alpha).roundToInt(), red, green, blue),
        )
    }
}

/** [colourShadowLayers] around this drawing's own bounds, for the Settings preview. */
internal fun DrawScope.drawColourShadow(strength: Float, colour: Color, cornerPx: Float) {
    val argb = android.graphics.Color.argb(
        255,
        (colour.red * 255).roundToInt(),
        (colour.green * 255).roundToInt(),
        (colour.blue * 255).roundToInt(),
    )
    val card = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(cornerPx))) }
    // Only around the card: under its see-through glass the colour would tint the card.
    clipPath(card, ClipOp.Difference) {
        colourShadowLayers(strength, Rect(Offset.Zero, size), density, argb) { rect, radius, layerColour ->
            drawRoundRect(Color(layerColour), topLeft = rect.topLeft, size = rect.size, cornerRadius = CornerRadius(radius))
        }
    }
}

/**
 * Carved wells: a pocket pressed into the glass under one icon tile (drawn in its box, a little
 * past it): darker inside, a shadow along the inside of its top edge, a lit lip at the bottom,
 * and the icon's own shade falling into it.
 */
internal fun DrawScope.drawCarvedWell(strength: Float, icon: ImageBitmap?, iconSizePx: Float) {
    if (strength <= 0f) return
    val grow = WELL_GROW_DP.dp.toPx()
    val well = Rect(-grow, -grow, size.width + grow, size.height + grow)
    val radius = well.width * 0.28f
    val path = Path().apply { addRoundRect(RoundRect(well, CornerRadius(radius))) }
    // The lit lower rim outside the pocket, where the glass turns down into it.
    clipPath(path, ClipOp.Difference) {
        translate(0f, 0.8.dp.toPx()) {
            drawPath(path, Color(0xFFFFD2DC).copy(alpha = 0.20f * strength), style = Stroke(width = 1.dp.toPx()))
        }
    }
    clipPath(path) {
        drawRect(Color(0xFF0A0206).copy(alpha = 0.36f * strength), topLeft = well.topLeft, size = well.size)
        // The pocket's top wall in shadow: the rim drawn lower, so only its top shows inside.
        translate(0f, 3.dp.toPx()) {
            drawPath(path, Color.Black.copy(alpha = 0.40f * strength), style = Stroke(width = 9.dp.toPx()))
        }
        translate(0f, 1.5.dp.toPx()) {
            drawPath(path, Color.Black.copy(alpha = 0.35f * strength), style = Stroke(width = 4.dp.toPx()))
        }
        // Light catching the pocket's lower lip.
        translate(0f, -1.dp.toPx()) {
            drawPath(path, Color(0xFFFFD2DC).copy(alpha = 0.34f * strength), style = Stroke(width = 1.5.dp.toPx()))
        }
        // The icon's shade falling onto the floor of the pocket.
        if (icon != null) {
            val left = (size.width - iconSizePx) / 2f
            val top = (size.height - iconSizePx) / 2f
            val dst = IntSize(iconSizePx.roundToInt(), iconSizePx.roundToInt())
            listOf(1.5f to 0.22f, 3f to 0.14f).forEach { (dyDp, alpha) ->
                drawImage(
                    icon,
                    dstOffset = IntOffset(left.roundToInt(), (top + dyDp.dp.toPx()).roundToInt()),
                    dstSize = dst,
                    alpha = alpha * strength,
                    colorFilter = ColorFilter.tint(Color.Black),
                )
            }
        }
    }
}

/**
 * Glass shelves, as in the draft: the icon's own small shadow below it and a soft dark oval
 * where its art meets the shelf.
 */
internal fun DrawScope.drawShelfContactShadow(strength: Float, iconSizePx: Float, artBottom: Float, icon: ImageBitmap?) {
    if (strength <= 0f) return
    val top = (size.height - iconSizePx) / 2f
    val left = (size.width - iconSizePx) / 2f
    if (icon != null) {
        val dst = IntSize(iconSizePx.roundToInt(), iconSizePx.roundToInt())
        listOf(1.4f to 0.30f, 2.2f to 0.16f).forEach { (dyDp, alpha) ->
            drawImage(
                icon,
                dstOffset = IntOffset(left.roundToInt(), (top + dyDp.dp.toPx()).roundToInt()),
                dstSize = dst,
                alpha = alpha * strength,
                colorFilter = ColorFilter.tint(Color.Black),
            )
        }
    }
    val centre = Offset(size.width / 2f, top + iconSizePx * artBottom + 1.2.dp.toPx())
    val halfWidth = iconSizePx * 0.42f
    val halfHeight = 2.5.dp.toPx()
    drawOval(
        Brush.radialGradient(
            0f to Color.Black.copy(alpha = 0.60f * strength),
            1f to Color.Transparent,
            center = centre,
            radius = halfWidth,
        ),
        topLeft = Offset(centre.x - halfWidth, centre.y - halfHeight),
        size = Size(halfWidth * 2f, halfHeight * 2f),
    )
}

/**
 * Glass shelves, as drawn in the draft Rohit picked: a 6 dp shelf of the panel colour turned
 * to glass (pale at its top edge, clearer below), with a soft shadow falling 7 dp under it.
 */
internal fun DrawScope.drawGlassShelf(strength: Float, accent: Color, left: Float, right: Float, y: Float) {
    if (strength <= 0f) return
    val thick = SHELF_THICK_DP.dp.toPx()
    val width = right - left
    val corner = 2.dp.toPx()
    // The draft's shadow (0 7 dp 9 dp, 55%): the shelf moved down 7 dp and blurred, from many faint
    // widening layers, and like a CSS shadow never under the see-through shelf itself.
    val drop = 6.6.dp.toPx()
    val shelf = Path().apply { addRoundRect(RoundRect(Rect(left, y, right, y + thick), CornerRadius(corner))) }
    clipPath(shelf, ClipOp.Difference) {
        for (layer in 0 until SHELF_SHADOW_LAYERS) {
            val grow = (layer - SHELF_SHADOW_LAYERS / 2f) * 0.9.dp.toPx()
            drawRoundRect(
                Color.Black.copy(alpha = 0.075f * strength),
                topLeft = Offset(left - grow, y + drop - grow),
                size = Size(width + grow * 2f, thick + grow * 2f),
                cornerRadius = CornerRadius((corner + grow).coerceAtLeast(0f)),
            )
        }
    }
    // The draft's glass: pale and nearly white at the top edge, nearly clear below, in the hue
    // of the panel colour (pink at home, green in WhatsApp).
    fun glass(base: Long, alpha: Float) = panelTone(accent, base).copy(alpha = alpha * strength)
    drawRoundRect(
        Brush.verticalGradient(
            // A crisp pale front edge, then clear glass: the draft's top band is a single bright
            // line at its small size, which a smooth fade over 6 dp washed out on the phone.
            0f to glass(0xFFFFE1EB, 0.62f),
            0.16f to glass(0xFFFFE1EB, 0.55f),
            0.34f to glass(0xFFFFBED2, 0.20f),
            1f to glass(0xFFFFAAC8, 0.09f),
            startY = y,
            endY = y + thick,
        ),
        topLeft = Offset(left, y),
        size = Size(width, thick),
        cornerRadius = CornerRadius(corner),
    )
    drawLine(
        Color.White.copy(alpha = 0.12f * strength),
        start = Offset(left + corner, y + thick - 0.5f),
        end = Offset(right - corner, y + thick - 0.5f),
        strokeWidth = 1f,
    )
}

/**
 * Block tiles, as in the draft: the icon set on a thick block of the panel colour, its top face
 * a little lighter at the top-left, two lower faces stepping darker below it like the side of a
 * key, and a soft shadow under the whole block.
 */
internal fun DrawScope.drawBlockTile(strength: Float, accent: Color, iconSizePx: Float, icon: ImageBitmap?) {
    if (strength <= 0f) return
    val side = iconSizePx + 2f * BLOCK_MARGIN_DP.dp.toPx()
    val left = (size.width - side) / 2f
    val top = (size.height - side) / 2f
    val radius = CornerRadius(BLOCK_CORNER_DP.dp.toPx())
    // The draft's block, in the hue of the panel colour: plum at home, green in WhatsApp.
    fun tone(argb: Long) = panelTone(accent, argb)
    // The shadow under the block (the draft's 0 9 dp 6 dp).
    for (layer in 0 until 6) {
        val grow = layer * 1.1.dp.toPx()
        drawRoundRect(
            Color.Black.copy(alpha = 0.11f * strength),
            topLeft = Offset(left - grow * 0.5f, top + 8.8.dp.toPx() - grow),
            size = Size(side + grow, side + grow * 1.6f),
            cornerRadius = CornerRadius(radius.x + grow),
        )
    }
    // The block's lower faces, darker the further down.
    listOf(4.8f to 0xFF381020, 2.4f to 0xFF541C30).forEach { (dyDp, argb) ->
        drawRoundRect(
            tone(argb).copy(alpha = strength),
            topLeft = Offset(left, top + dyDp.dp.toPx()),
            size = Size(side, side),
            cornerRadius = radius,
        )
    }
    // The top face: a 160° gradient as in the draft.
    drawRoundRect(
        Brush.linearGradient(
            0f to tone(0xFFAA5270).copy(alpha = 0.9f * strength),
            1f to tone(0xFF6E2842).copy(alpha = 0.9f * strength),
            start = Offset(left + side * 0.33f, top),
            end = Offset(left + side * 0.67f, top + side),
        ),
        topLeft = Offset(left, top),
        size = Size(side, side),
        cornerRadius = radius,
    )
    // The icon's small shadow on the block's face.
    if (icon != null) {
        val iconLeft = (size.width - iconSizePx) / 2f
        val iconTop = (size.height - iconSizePx) / 2f
        drawImage(
            icon,
            dstOffset = IntOffset(iconLeft.roundToInt(), (iconTop + 1.2.dp.toPx()).roundToInt()),
            dstSize = IntSize(iconSizePx.roundToInt(), iconSizePx.roundToInt()),
            alpha = 0.4f * strength,
            colorFilter = ColorFilter.tint(Color.Black),
        )
    }
}

/** Layered sections: the soft shadow a raised slab casts on the card; goes before its clip. */
internal fun Modifier.aliveRaisedShadow(strength: Float, corner: Dp): Modifier {
    if (strength <= 0f) return this
    return drawBehind {
        val radius = corner.toPx()
        for (layer in 0 until 6) {
            val grow = layer * 2.dp.toPx()
            drawRoundRect(
                Color.Black.copy(alpha = 0.10f * strength * (1f - layer / 6f)),
                topLeft = Offset(-grow * 0.5f, 4.dp.toPx() - grow * 0.2f),
                size = Size(size.width + grow, size.height + grow * 1.2f),
                cornerRadius = CornerRadius(radius + grow),
            )
        }
    }
}

/** Layered sections: a raised slab's lit top and edge; goes after its clip and background. */
internal fun Modifier.aliveRaisedLight(strength: Float, corner: Dp): Modifier {
    if (strength <= 0f) return this
    return drawBehind {
        drawRect(
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.14f * strength),
                0.5f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.18f * strength),
            ),
        )
        val inset = corner.toPx() * 0.7f
        drawLine(
            Brush.horizontalGradient(
                0f to Color.Transparent,
                0.5f to Color.White.copy(alpha = 0.75f * strength),
                1f to Color.Transparent,
                startX = inset,
                endX = size.width - inset,
            ),
            start = Offset(inset, 0.8.dp.toPx()),
            end = Offset(size.width - inset, 0.8.dp.toPx()),
            strokeWidth = 1.2.dp.toPx(),
        )
    }
}

/** Layered sections: a tray sunk into the glass; goes after its clip and background. */
internal fun Modifier.aliveRecessed(strength: Float, corner: Dp): Modifier {
    if (strength <= 0f) return this
    return drawBehind {
        val path = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(corner.toPx()))) }
        drawRect(Color(0xFF080205).copy(alpha = 0.40f * strength))
        translate(0f, 3.5.dp.toPx()) {
            drawPath(path, Color.Black.copy(alpha = 0.45f * strength), style = Stroke(width = 10.dp.toPx()))
        }
        translate(0f, -1.dp.toPx()) {
            drawPath(path, Color(0xFFFFC8D7).copy(alpha = 0.26f * strength), style = Stroke(width = 1.5.dp.toPx()))
        }
    }
}

/**
 * Where a row's shelf goes below the row's centre, in dp: the part that scales with Icon size
 * (what the icons stand on: the art, a tile, a pocket or a block) and the fixed gap under it.
 */
internal fun shelfStandDp(alive: QuickAppsAlive, iconHalfDp: Float, tileHalfDp: Float): Pair<Float, Float> = when {
    alive.blocks > 0f -> (iconHalfDp + BLOCK_MARGIN_DP + BLOCK_DEPTH_DP) to -0.5f
    alive.wells > 0f -> (tileHalfDp + WELL_GROW_DP) to -1f
    alive.tiles > 0f -> tileHalfDp to -1f
    // Bare icons stand just above it, as in the draft.
    else -> iconHalfDp to SHELF_GAP_DP
}

internal const val WELL_GROW_DP = 2f
internal const val SHELF_GAP_DP = 0.8f
internal const val SHELF_THICK_DP = 6.2f
private const val SHELF_SHADOW_LAYERS = 10
internal const val BLOCK_MARGIN_DP = 4.9f
internal const val BLOCK_CORNER_DP = 14f
// How far a block's lower faces reach below its top face.
internal const val BLOCK_DEPTH_DP = 4.8f

/**
 * The draft's colour [draftArgb] (drawn for Rohit's pink panel) moved to the hue of [accent],
 * the panel colour, keeping the draft's saturation and brightness: the same look in any app's
 * colour. Near-grey accents keep the draft's own hue's saturation scaled down with them.
 */
internal fun panelTone(accent: Color, draftArgb: Long): Color {
    val draft = FloatArray(3)
    android.graphics.Color.colorToHSV(draftArgb.toInt(), draft)
    val panel = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(), panel)
    // A barely coloured panel (grey themes) gives a barely coloured block.
    val saturation = draft[1] * (panel[1] / DRAFT_PANEL_SATURATION).coerceIn(0f, 1f)
    return Color(android.graphics.Color.HSVToColor(floatArrayOf(panel[0], saturation, draft[2])))
}

// The saturation of the panel colour the drafts were drawn for (#FF7A93).
private const val DRAFT_PANEL_SATURATION = 0.52f
