package com.rohitvarma.gesturecontrol

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

// The draft (vrm/ops/flip.js) is drawn on a 1080 px wide screen at 2.625 px a dp; its pixel
// numbers are kept here divided by that, so the menu is the same size in dp on any phone.
private const val DRAFT_PX = 2.625f
private const val OPEN_MS = 440
private const val CLOSE_MS = 300
private val BACK_W = (576f / DRAFT_PX).dp
private val BACK_H = (588f / DRAFT_PX).dp
private const val FLIP_MAX_TILES = 6

/** Rows of two tiles the back needs: two as drafted, three when there are five or six actions. */
internal fun flipTileRows(actionCount: Int): Int = if (actionCount > 4) 3 else 2

/** The back's height: the draft's for two rows, one more tile and gap (172 draft px) for a third. */
internal fun flipBackHeightDraftPx(actionCount: Int): Float = 588f + 172f * (flipTileRows(actionCount) - 2)

private fun flipBackHeight(actionCount: Int) = (flipBackHeightDraftPx(actionCount) / DRAFT_PX).dp
private const val REST_Y = 1050f / 2410f // the menu's centre, as a share of the screen's height
private const val CORNER_FRAC = 42f / 312f // corner radius over width, face and back alike
private const val DEPTH_FRAC = 0.042f // the slab's thickness over its width
private const val FOCAL_DRAFT_PX = 2400f // the draft's pinhole camera, in its own pixels

private val FlipRotEase = CubicBezierEasing(0.45f, 0f, 0.18f, 1f)
private val FlipPosEase = CubicBezierEasing(0.3f, 0f, 0.12f, 1f)
private val FlipBgEase = CubicBezierEasing(0.33f, 0f, 0.3f, 1f)

private fun clamp01(x: Float) = x.coerceIn(0f, 1f)

/** sin² over [t0, t1]: one small settle past the end and back. */
private fun bump(t: Float, t0: Float, t1: Float): Float {
    val v = sin(PI.toFloat() * clamp01((t - t0) / (t1 - t0)))
    return v * v
}

/** Slows the turn around edge-on, as the draft does. */
private fun linger(b: Float): Float = b + 0.4f * sin(2f * PI.toFloat() * b) / (2f * PI.toFloat())

/**
 * The draft's curves over the whole opening or closing, as easings an [Animatable] can run from
 * wherever an interrupted animation left it. [bounce] scales the settle past the end.
 */
private fun flipEasings(bounce: Float): Array<Easing> = arrayOf(
    Easing { x -> val t = x * OPEN_MS; linger(FlipRotEase.transform(clamp01(t / 390f))) + 0.018f * bounce * bump(t, 240f, 440f) },
    Easing { x -> val t = x * OPEN_MS; FlipPosEase.transform(clamp01(t / 380f)) + 0.010f * bounce * bump(t, 240f, 440f) },
    Easing { x -> FlipBgEase.transform(clamp01(x * OPEN_MS / 400f)) },
    Easing { x -> val t = x * CLOSE_MS; linger(FlipRotEase.transform(clamp01(t / 265f))) + 0.014f * bounce * bump(t, 170f, 300f) },
    Easing { x -> FlipPosEase.transform(clamp01(x * CLOSE_MS / 260f)) },
    Easing { x -> FlipBgEase.transform(clamp01(x * CLOSE_MS / 285f)) },
)

/** Per-frame scratch for the projected card, so a frame allocates nothing. */
private class FlipScratch {
    val points = FloatArray(8)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    val path = android.graphics.Path()
}

/**
 * Card flip: the card that was tapped lifts toward you, grows and turns over in real 3D, and its
 * back is the menu: smoked glass made from the app's own preview, a lit rim, the icon and name,
 * and the actions as four tiles set into the glass. The thickness of the slab shows as a lit
 * strip while it is edge-on. Closing turns it back to its face and lays it down in its slot.
 */
@Composable
internal fun CardFlipActions(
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
    val rot = remember { Animatable(0f) }
    val pos = remember { Animatable(0f) }
    val bg = remember { Animatable(0f) }
    val easings = remember(tuning) { flipEasings(tuning.fraction(AppActionsParam.BOUNCE)) }
    LaunchedEffect(visible) {
        if (visible) {
            val ms = tuning.millis(OPEN_MS).toInt().coerceAtLeast(1)
            launch { rot.animateTo(1f, tween(ms, easing = easings[0])) }
            launch { pos.animateTo(1f, tween(ms, easing = easings[1])) }
            launch { bg.animateTo(1f, tween(ms, easing = easings[2])) }
        } else {
            val ms = tuning.millis(CLOSE_MS).toInt().coerceAtLeast(1)
            launch { rot.animateTo(0f, tween(ms, easing = easings[3])) }
            launch { pos.animateTo(0f, tween(ms, easing = easings[4])) }
            launch { bg.animateTo(0f, tween(ms, easing = easings[5])) }
        }
    }
    LinkBackdrop(backdrop, 1f) { bg.value }
    val running = visible || abs(rot.value) > 0.002f || pos.value > 0.002f || bg.value > 0.002f
    if (!running) return
    val density = LocalDensity.current
    val tint = remember(icon) { dominantIconColor(icon) }
    val tintAmount = tuning.fraction(AppActionsParam.FLIP_TINT)
    val glow = tuning.fraction(AppActionsParam.GLOW)
    val turnDepth = tuning.fraction(AppActionsParam.FLIP_DEPTH)
    val scratch = remember { FlipScratch() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val px = density.density
        // The back at rest, kept inside the screen with a 16 dp margin either side.
        val backW = with(density) { BACK_W.toPx() }
        val backHeightDp = flipBackHeight(actions.size)
        val backH = with(density) { backHeightDp.toPx() }
        val restW = min(backW, width - 32f * px).coerceAtLeast(1f)
        val restH = restW * backH / backW
        val restCx = width / 2f
        val restCy = (height * REST_Y).coerceIn(restH / 2f, (height - restH / 2f).coerceAtLeast(restH / 2f))
        // The card as it sits in the grid: its name row and preview together.
        val faceRect = remember(sourceCard, sourceLabel, width, height) {
            cardFaceRect(sourceCard, sourceLabel, px) ?: Rect(Offset(restCx, restCy), restW * 0.27f)
        }
        val iconOnly = sourceCard == null || sourceLabel == null || sourceLabel == sourceCard
        val faceW = faceRect.width.coerceAtLeast(1f)
        val faceH = faceRect.height.coerceAtLeast(1f)

        val r = rot.value
        val a = pos.value.coerceIn(-0.05f, 1.05f)
        val rest = clamp01(pos.value)
        val theta = PI.toFloat() * r
        val lift = sin(PI.toFloat() * clamp01(r))
        val w = lerp(faceW, restW, a) * (1f + 0.05f * lift)
        val h = lerp(faceH, restH, a) * (1f + 0.05f * lift)
        val cx = lerp(faceRect.center.x, restCx, a)
        val cy = lerp(faceRect.center.y, restCy, a)
        val c = cos(theta)
        val sn = sin(theta)
        val frontShows = c >= 0f
        val screenScale = width / 1080f
        val focal = FOCAL_DRAFT_PX * screenScale / turnDepth.coerceAtLeast(0.02f)
        // A RenderNode's camera sits 72 times its camera distance away, in pixels.
        val cameraDistance = focal / 72f
        val degrees = 180f * r

        ActionsScrim(clamp01(bg.value), 0.5f, visible, onDismiss)

        // Shadow and the slab's lit thickness, under the face and back.
        Canvas(Modifier.fillMaxSize()) {
            drawFlipShadowAndWall(
                scratch, cx, cy, w, h, focal, c, sn,
                shadowAlpha = 0.72f * min(1f, clamp01(bg.value) * 1.2f + lift * 0.9f),
                shadowDrop = (14f + 26f * rest + 40f * lift) / DRAFT_PX * px,
                lift = lift,
            )
        }

        val turn = clamp01(r)
        val band = lerp(1.25f, -0.25f, turn)
        val sheen = 0.20f * sn
        val dark = 0.30f * (1f - abs(c))

        // The face: the card as it was, until it turns past edge-on.
        Box(
            Modifier
                .offset { IntOffset((cx - faceW / 2f).roundToInt(), (cy - faceH / 2f).roundToInt()) }
                .requiredSize(faceW.toDp(density), faceH.toDp(density))
                .graphicsLayer {
                    this.cameraDistance = cameraDistance
                    rotationY = -degrees
                    scaleX = w / faceW
                    scaleY = h / faceH
                    alpha = if (frontShows) 1f else 0f
                },
        ) {
            FlipFace(icon, label, thumbnail, iconOnly, faceW * CORNER_FRAC, band, sheen, dark, density)
        }

        // The back: the menu, drawn once the card has turned past edge-on.
        val backShows = !frontShows
        val tilesLive = visible && interactive && r > 0.9f
        Box(
            Modifier
                .offset { IntOffset((cx - backW / 2f).roundToInt(), (cy - backH / 2f).roundToInt()) }
                .requiredSize(BACK_W, backHeightDp)
                .graphicsLayer {
                    this.cameraDistance = cameraDistance
                    rotationY = 180f - degrees
                    scaleX = w / backW
                    scaleY = h / backH
                    alpha = if (backShows) 1f else 0f
                },
        ) {
            FlipBack(
                icon = icon,
                label = label,
                thumbnail = thumbnail,
                actions = actions,
                tint = tint,
                tintAmount = tintAmount,
                glow = glow,
                band = band,
                sheen = sheen,
                dark = dark,
                live = tilesLive && backShows,
                onOpen = onOpen,
            )
        }
    }
}

/**
 * Where the card sits in Visual Recents: the name row above the preview with the card's 7 dp
 * sides and foot. In Quick Apps both rects are the tile itself.
 */
private fun cardFaceRect(card: Rect?, label: Rect?, density: Float): Rect? {
    if (card == null) return null
    if (label == null || label == card || label.top >= card.top) return card
    val side = 7f * density
    return Rect(
        min(card.left - side, label.left),
        label.top,
        max(card.right + side, label.right),
        card.bottom + side,
    )
}

/** Light sliding across the turning card, and the darkening as it nears edge-on. */
private fun DrawScope.turnLight(band: Float, sheen: Float, dark: Float, corner: Float) {
    if (dark > 0.002f) {
        drawRoundRect(Color.Black.copy(alpha = dark), cornerRadius = CornerRadius(corner))
    }
    if (sheen > 0.004f) {
        val stops = arrayOf(
            (band - 0.34f) to Color.Transparent,
            (band - 0.12f) to Color.White.copy(alpha = sheen * 0.6f),
            band to Color.White.copy(alpha = sheen),
            (band + 0.12f) to Color.White.copy(alpha = sheen * 0.6f),
            (band + 0.34f) to Color.Transparent,
        )
        drawRoundRect(
            Brush.horizontalGradient(*stops, startX = 0f, endX = size.width),
            cornerRadius = CornerRadius(corner),
            blendMode = BlendMode.Plus,
        )
    }
}

/** The card's face as it was in the grid: dark glass, the icon and name, the preview below. */
@Composable
private fun FlipFace(
    icon: ImageBitmap?,
    label: String,
    thumbnail: Painter?,
    iconOnly: Boolean,
    cornerPx: Float,
    band: Float,
    sheen: Float,
    dark: Float,
    density: Density,
) {
    val corner = cornerPx.toDp(density)
    val shape = RoundedCornerShape(corner)
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(Color(0xFF1B1E26))
            .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
            .drawWithContent {
                drawContent()
                turnLight(band, sheen, dark, cornerPx)
            },
    ) {
        if (iconOnly) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppIcon(icon, 44.dp) }
        } else {
            Column(Modifier.fillMaxSize().padding(start = 7.dp, end = 7.dp, bottom = 7.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(icon, 24.dp)
                    Spacer(Modifier.width(7.dp))
                    Text(
                        label,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.36f)),
                ) {
                    if (thumbnail != null) {
                        Image(thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                    }
                }
            }
        }
    }
}

/**
 * The draft's smoked glass as a colour matrix on the blurred preview:
 * mix(luminance, colour, 0.55) * 0.42 plus a deep green-grey and a hint of the app's colour.
 */
private fun glassMatrix(tint: Color, tintAmount: Float): ColorMatrix {
    val lr = 0.2126f * 0.45f
    val lg = 0.7152f * 0.45f
    val lb = 0.0722f * 0.45f
    val k = 0.42f
    val hint = 0.030f * tintAmount
    val o = floatArrayOf(0.040f + tint.red * hint, 0.058f + tint.green * hint, 0.052f + tint.blue * hint).map { it * 255f }
    return ColorMatrix(
        floatArrayOf(
            k * (lr + 0.55f), k * lg, k * lb, 0f, o[0],
            k * lr, k * (lg + 0.55f), k * lb, 0f, o[1],
            k * lr, k * lg, k * (lb + 0.55f), 0f, o[2],
            0f, 0f, 0f, 1f, 0f,
        ),
    )
}

@Composable
private fun FlipBack(
    icon: ImageBitmap?,
    label: String,
    thumbnail: Painter?,
    actions: List<RecentAppActionItem>,
    tint: Color,
    tintAmount: Float,
    glow: Float,
    band: Float,
    sheen: Float,
    dark: Float,
    live: Boolean,
    onOpen: (() -> Unit)?,
) {
    val density = LocalDensity.current
    val cornerPx = with(density) { BACK_W.toPx() } * CORNER_FRAC
    val shape = RoundedCornerShape(cornerPx.toDp(density))
    val matrix = remember(tint, tintAmount) { glassMatrix(tint, tintAmount) }
    val plain = remember(tint, tintAmount) {
        // The same glass over a mid-grey preview, for when there is no picture to frost.
        val m = matrix.values
        Color(
            red = ((0.2f * (m[0] + m[1] + m[2]) * 255f + m[4]) / 255f).coerceIn(0f, 1f),
            green = ((0.2f * (m[5] + m[6] + m[7]) * 255f + m[9]) / 255f).coerceIn(0f, 1f),
            blue = ((0.2f * (m[10] + m[11] + m[12]) * 255f + m[14]) / 255f).coerceIn(0f, 1f),
        )
    }
    val frosted = thumbnail != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(plain)
            .then(if (live) Modifier.tap(ripple = false) {} else Modifier),
    ) {
        if (frosted) {
            Image(
                thumbnail,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().blur(24.dp, BlurredEdgeTreatment.Rectangle),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                colorFilter = ColorFilter.colorMatrix(matrix),
            )
        }
        Canvas(Modifier.fillMaxSize()) { drawGlassLight(tint, tintAmount, glow, cornerPx) }
        BackContent(icon, label, actions, live, onOpen)
        Canvas(Modifier.fillMaxSize()) {
            drawGlassRim(cornerPx)
            turnLight(band, sheen, dark, cornerPx)
        }
    }
}

/** Light inside the slab: brighter top, a soft patch top-left, light caught along the edge. */
private fun DrawScope.drawGlassLight(tint: Color, tintAmount: Float, glow: Float, cornerPx: Float) {
    val u = size.width / 576f // draft pixels on the back
    drawRect(
        Brush.verticalGradient(listOf(Color(0.030f, 0.040f, 0.036f), Color.Black)),
        blendMode = BlendMode.Plus,
    )
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.11f))))
    withTransform({ scale(1f, 170f / 360f, Offset(140f * u, 30f * u)) }) {
        drawCircle(
            Brush.radialGradient(
                0f to Color(0.030f, 0.045f, 0.040f),
                0.333f to Color(0.023f, 0.035f, 0.031f),
                0.667f to Color(0.011f, 0.017f, 0.015f),
                1f to Color.Black,
                center = Offset(140f * u, 30f * u),
                radius = 360f * u * 1.5f,
            ),
            radius = 360f * u * 1.5f,
            center = Offset(140f * u, 30f * u),
            blendMode = BlendMode.Plus,
        )
    }
    // Light caught inside the slab along its edge, a little of the app's colour in it.
    val t = tint.copy(alpha = 1f)
    val edge = Color(
        red = lerp(0.10f, t.red * 0.22f, 0.45f * clamp01(tintAmount)) * 0.55f * glow,
        green = lerp(0.16f, t.green * 0.22f, 0.45f * clamp01(tintAmount)) * 0.55f * glow,
        blue = lerp(0.14f, t.blue * 0.22f, 0.45f * clamp01(tintAmount)) * 0.55f * glow,
    )
    val step = 6f * u
    for (i in 0 until 10) {
        val inset = step * (i + 0.5f)
        val k = kotlin.math.exp(-inset / (34f * u))
        drawRoundRect(
            Color((edge.red * k).coerceIn(0f, 1f), (edge.green * k).coerceIn(0f, 1f), (edge.blue * k).coerceIn(0f, 1f)),
            topLeft = Offset(inset, inset),
            size = Size(size.width - 2f * inset, size.height - 2f * inset),
            cornerRadius = CornerRadius((cornerPx - inset).coerceAtLeast(2f * u)),
            style = Stroke(step),
            blendMode = BlendMode.Plus,
        )
    }
    // A soft halo of the app's colour round its icon.
    val halo = 0.07f * glow * tintAmount
    if (halo > 0.001f) {
        val center = Offset(size.width / 2f, 100f * u)
        val reach = (49f + 90f) * u
        drawCircle(
            Brush.radialGradient(
                0f to Color(t.red * halo, t.green * halo, t.blue * halo),
                49f / 139f to Color(t.red * halo, t.green * halo, t.blue * halo),
                (49f + 44f) / 139f to Color(t.red * halo * 0.37f, t.green * halo * 0.37f, t.blue * halo * 0.37f),
                1f to Color.Black,
                center = center,
                radius = reach,
            ),
            radius = reach,
            center = center,
            blendMode = BlendMode.Plus,
        )
    }
}

/** The slab's glass rim: a crisp inner line, brightest at the top left, a darker lower edge. */
private fun DrawScope.drawGlassRim(cornerPx: Float) {
    val u = size.width / 576f
    drawRoundRect(
        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.18f)), startY = size.height * 0.55f, endY = size.height),
        topLeft = Offset(u * 1.5f, u * 1.5f),
        size = Size(size.width - 3f * u, size.height - 3f * u),
        cornerRadius = CornerRadius(cornerPx),
        style = Stroke(9f * u),
    )
    drawRoundRect(
        Brush.linearGradient(
            0f to Color(0.82f, 1f, 0.92f, 0.66f),
            0.45f to Color(0.82f, 1f, 0.92f, 0.32f),
            1f to Color(0.82f, 1f, 0.92f, 0.16f),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        ),
        topLeft = Offset(1.3f * u, 1.3f * u),
        size = Size(size.width - 2.6f * u, size.height - 2.6f * u),
        cornerRadius = CornerRadius(cornerPx - 1.3f * u),
        style = Stroke(1.8f * u),
    )
}

/** The icon, the name and the four actions as tiles set into the glass, laid out as drafted. */
@Composable
private fun BackContent(
    icon: ImageBitmap?,
    label: String,
    actions: List<RecentAppActionItem>,
    live: Boolean,
    onOpen: (() -> Unit)?,
) {
    val unit = BACK_W / 576f // one draft pixel
    val iconSize = unit * 98f
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .offset(x = BACK_W / 2 - iconSize / 2, y = unit * 100f - iconSize / 2)
                .size(iconSize)
                .clip(CircleShape)
                .then(if (live && onOpen != null) Modifier.tap(onClick = onOpen) else Modifier),
        ) { AppIcon(icon, iconSize) }
        Box(
            Modifier.fillMaxWidth().offset(y = unit * 192f - 13.dp).height(26.dp).padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                color = Color(0xFFF4FAF6),
                style = TextStyle(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 2f), 8f),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
        val pad = unit * 26f
        val gap = unit * 16f
        val top = unit * 234f
        val tileW = (BACK_W - pad * 2 - gap) / 2
        // Tiles keep the draft's size; a third row makes the back taller instead (see flipBackHeight).
        val tileH = (BACK_H - top - pad - gap) / 2
        actions.take(FLIP_MAX_TILES).forEachIndexed { index, action ->
            val col = index % 2
            val row = index / 2
            FlipTile(
                action,
                live,
                Modifier
                    .offset(x = pad + (tileW + gap) * col, y = top + (tileH + gap) * row)
                    .size(tileW, tileH),
                unit,
            )
        }
    }
}

/** One action: a darker inset pressed into the glass, its glyph in a deeper well. */
@Composable
private fun FlipTile(action: RecentAppActionItem, live: Boolean, modifier: Modifier, unit: androidx.compose.ui.unit.Dp) {
    val danger = action.kind == RecentAppActionKind.FORCE_STOP
    val tileShape = RoundedCornerShape(unit * 30f)
    val rim = if (danger) Color(0.55f, 0.32f, 0.30f) else Color(0.45f, 0.62f, 0.55f)
    Box(
        modifier
            .clip(tileShape)
            .background(if (danger) Color(0x6B080102) else Color(0x61000201))
            .drawWithContent {
                // Shadowed under its top edge.
                drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.22f), Color.Transparent), endY = 16f * unit.toPx()))
                drawContent()
            }
            .border(
                unit * 1.5f,
                Brush.verticalGradient(
                    0f to rim.copy(alpha = 0.05f),
                    0.45f to rim.copy(alpha = 0.06f),
                    1f to rim.copy(alpha = 0.30f),
                ),
                tileShape,
            )
            .then(if (live) Modifier.tap(onClick = action.onClick) else Modifier),
    ) {
        val well = unit * 92f
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset(y = unit * 62f - well / 2)
                .size(well)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        if (danger) {
                            listOf(Color(0.060f, 0.015f, 0.018f), Color(0.102f, 0.026f, 0.031f))
                        } else {
                            listOf(Color(0.014f, 0.032f, 0.025f), Color(0.024f, 0.055f, 0.043f))
                        },
                    ),
                )
                .border(
                    unit * 1.5f,
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.4f to Color.Transparent,
                        1f to (if (danger) Color(0.50f, 0.20f, 0.18f) else Color(0.25f, 0.45f, 0.36f)).copy(alpha = 0.45f),
                    ),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                action.kind.outlinedIcon(),
                contentDescription = null,
                tint = if (danger) Color(0xFFFF9286) else Color(0xFFE2F6EA),
                modifier = Modifier.size(unit * 56f),
            )
        }
        Box(
            Modifier.fillMaxWidth().align(Alignment.TopCenter).offset(y = unit * 132f - 10.dp).height(20.dp).padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                action.shortTitle,
                color = if (danger) Color(0xFFFF968A) else Color(0xFFE6F0EA),
                style = TextStyle(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 2f), 7f),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * The soft shadow the lifted card throws on the grid, and the slab's thickness as a lit strip
 * on its near edge. Both are projected with the camera the face and back layers turn under: a
 * RenderNode's rotationY with its camera [focal] pixels away (checked against RenderNode's own
 * matrix under Robolectric: camera distance d puts the camera 72 d pixels away, and a positive
 * rotationY brings the left edge forward, so the layers turn by minus the draft's angle).
 */
private fun DrawScope.drawFlipShadowAndWall(
    s: FlipScratch,
    cx: Float,
    cy: Float,
    w: Float,
    h: Float,
    focal: Float,
    c: Float,
    sn: Float,
    shadowAlpha: Float,
    shadowDrop: Float,
    lift: Float,
) {
    val p = s.points
    // The draft's convention: local (lx, ly, lz) -> x = lx c - lz sn, toward the viewer z = lx sn + lz c.
    fun project(index: Int, lx: Float, ly: Float, lz: Float) {
        val x = lx * c - lz * sn
        val z = lx * sn + lz * c
        val k = focal / max(focal - z, 1f)
        p[index] = cx + x * k
        p[index + 1] = cy + ly * k
    }
    if (shadowAlpha > 0.003f) {
        project(0, -w / 2f, -h / 2f, 0f)
        project(2, w / 2f, -h / 2f, 0f)
        project(4, -w / 2f, h / 2f, 0f)
        project(6, w / 2f, h / 2f, 0f)
        val minX = min(min(p[0], p[2]), min(p[4], p[6]))
        val maxX = max(max(p[0], p[2]), max(p[4], p[6]))
        val minY = min(min(p[1], p[3]), min(p[5], p[7]))
        val maxY = max(max(p[1], p[3]), max(p[5], p[7]))
        val grow = 1f + 0.06f * lift
        val sw = (maxX - minX) * grow
        val sh = (maxY - minY) * grow
        val scx = (minX + maxX) / 2f
        val scy = (minY + maxY) / 2f + shadowDrop
        val corner = min(sw, sh) * 0.16f
        // Stacked translucent shapes, wider and fainter, never a blur filter.
        val layers = 9
        val spread = 26f / 160f * max(sw, sh) * 0.5f
        for (i in 0 until layers) {
            val k = i / (layers - 1f)
            val inflate = lerp(-spread * 0.6f, spread * 1.2f, k)
            drawRoundRect(
                Color.Black.copy(alpha = shadowAlpha / layers * 1.1f),
                topLeft = Offset(scx - sw / 2f - inflate, scy - sh / 2f - inflate),
                size = Size((sw + 2f * inflate).coerceAtLeast(1f), (sh + 2f * inflate).coerceAtLeast(1f)),
                cornerRadius = CornerRadius(corner + inflate.coerceAtLeast(0f)),
            )
        }
    }

    if (sn <= 0.004f) return
    // While the card turns (0 to 180 degrees) the wall on its local right side faces the viewer.
    val depth = w * DEPTH_FRAC
    val half = h / 2f - w * CORNER_FRAC * 0.3f
    // Light from the upper left, toward the viewer (the draft's L), on the wall's outward normal (c, 0, sn).
    val lam = max(0f, c * -0.4205f + sn * 0.7209f)
    val shade = 0.45f + 0.9f * lam
    val add = 0.10f * lam.pow(6)
    val rimAdd = 0.22f + 0.45f * lam
    val base = Color(
        (44f / 255f * shade + add + 0.03f).coerceIn(0f, 1f),
        (70f / 255f * shade + add + 0.03f).coerceIn(0f, 1f),
        (60f / 255f * shade + add + 0.03f).coerceIn(0f, 1f),
    )
    val rim = Color(
        (44f / 255f * shade + rimAdd).coerceIn(0f, 1f),
        (70f / 255f * shade + rimAdd).coerceIn(0f, 1f),
        (60f / 255f * shade + rimAdd).coerceIn(0f, 1f),
    )
    val rimW = min(3.2f * size.width / 1080f, depth * 0.22f)
    val path = s.path
    val paint = s.paint
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        // The deep part, then the polished rim along the face's side (local +z).
        for (pass in 0..1) {
            val z0 = if (pass == 0) -depth / 2f else depth / 2f - rimW
            project(0, w / 2f, -half, z0)
            project(2, w / 2f, -half, depth / 2f)
            project(4, w / 2f, half, depth / 2f)
            project(6, w / 2f, half, z0)
            path.reset()
            path.moveTo(p[0], p[1])
            path.lineTo(p[2], p[3])
            path.lineTo(p[4], p[5])
            path.lineTo(p[6], p[7])
            path.close()
            paint.color = (if (pass == 0) base else rim).toArgb()
            native.drawPath(path, paint)
        }
    }
}
