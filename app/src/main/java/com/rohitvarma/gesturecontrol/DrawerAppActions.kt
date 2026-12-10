package com.rohitvarma.gesturecontrol

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Drawer (draft "drawer", picked 2026-10-27): the tapped card's face lifts and tilts back on a
 * hinge along its top edge, its lower edge catching the light, and a deep smoked green glass
 * drawer slides out from inside the card beneath it, 560 draft px wide, holding the actions as
 * keys pressed into its floor, revealed top row first as the face clears them. Closing slides
 * the drawer back in and lays the face down in its slot.
 *
 * Every length is the draft's (Pixel px, 1 dp = 2.625 px) times [DrawerGeometry.s].
 */

private const val DRAFT_PX_PER_DP = 2.625f
private const val DRAWER_HALF_WIDTH = 280f // tray half width at rest
private const val DRAWER_BACK = 70f // tray's back edge below the face's top
private const val DRAWER_REACH = 283f // tray front at rest below the face's bottom
private const val DRAWER_TUCK = 13f // tray front, hidden, above the face's bottom
private const val DRAWER_LIP = 24f
private const val DRAWER_CONTENT_FOLLOW = 0.2f
private const val KEY_HEIGHT = 170f
private const val KEY_ROW_STEP = 184f
private const val KEY_FLOOR_GAP = 42f
private const val FACE_LIFT = 66f
private const val FACE_TILT_DEGREES = 26f
private const val FACE_CAMERA = 9f
private const val MAX_KEYS = 6

private val Emphasized = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)
private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val DrawerRed = Color(0xFFFF8F86)

/**
 * Where everything is in one frame, in the menu's own pixels. Reused, never reallocated.
 * Lambdas that read it (offsets, clips) must read [frame] first: the Compose compiler keeps a
 * lambda whose only capture is this same object, so without a state read they would keep the
 * first frame's placement and clip (the keys' glyphs and names never showed, 2026-10-27).
 */
private class DrawerGeometry {
    val frame = mutableIntStateOf(0)
    var s = 1f
    var faceLeft = 0f; var faceTop = 0f; var faceWidth = 1f; var faceHeight = 1f
    var shiftX = 0f; var shiftY = 0f // where the face and drawer move to fit the screen, at rest
    var cx = 0f; var hw = 0f; var yt = 0f; var yf = 0f; var yc = 0f
    var faceBottom = 0f; var faceHalfWidth = 0f; var faceShownTop = 0f; var baseBottom = 0f
    var rows = 2
    val keys = FloatArray(MAX_KEYS * 4)

    /** The key rectangles, relative to (cx, yc), for [count] actions two to a row. */
    fun layoutKeys(count: Int) {
        rows = ((count + 1) / 2).coerceAtLeast(1)
        for (i in 0 until min(count, MAX_KEYS)) {
            val row = i / 2
            val fromBottom = rows - 1 - row
            val y1 = -KEY_FLOOR_GAP - fromBottom * KEY_ROW_STEP
            val alone = count % 2 == 1 && i == count - 1
            val x0 = if (alone) -120f else if (i % 2 == 0) -248f else 8f
            val x1 = if (alone) 120f else if (i % 2 == 0) -8f else 248f
            keys[i * 4] = x0 * s; keys[i * 4 + 1] = (y1 - KEY_HEIGHT) * s
            keys[i * 4 + 2] = x1 * s; keys[i * 4 + 3] = y1 * s
        }
    }

    /** The front's resting place below the face's bottom: two rows as drafted, more rows lower. */
    val restReach get() = (DRAWER_REACH + (rows - 2) * KEY_ROW_STEP) * s

    fun update(lift: Float, face: Float, drawer: Float, tilt: Float) {
        val baseLeft = faceLeft + shiftX * face
        val baseTop = faceTop + shiftY * face
        baseBottom = baseTop + faceHeight
        cx = baseLeft + faceWidth / 2f
        val widen = Standard.transform((drawer * 1.3f).coerceIn(0f, 1f))
        hw = lerp(faceWidth / 2f - 6f * s, DRAWER_HALF_WIDTH * s, widen)
        yt = baseTop + DRAWER_BACK * s
        val rest = baseBottom + restReach
        yf = lerp(baseBottom - DRAWER_TUCK * s, rest, drawer)
        yc = rest + (yf - rest) * DRAWER_CONTENT_FOLLOW
        // The face's lower edge as the GPU projects it: rotated about its top edge, camera at the pivot.
        val scale = 1f + 0.035f * lift
        val theta = Math.toRadians((FACE_TILT_DEGREES * face * tilt).toDouble())
        val pivotY = baseTop - FACE_LIFT * s * face
        val down = faceHeight * scale
        val camera = FACE_CAMERA * 72f * s
        val w = 1f + down * sin(theta).toFloat() / camera
        faceBottom = pivotY + down * cos(theta).toFloat() / w
        faceHalfWidth = faceWidth / 2f * scale / w
        faceShownTop = pivotY
        frame.intValue++
    }
}

@Composable
internal fun DrawerActions(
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
    val dim = remember { Animatable(0f) } // k: the screen behind sinks and dims
    val lift = remember { Animatable(0f) }
    val face = remember { Animatable(0f) } // pf: the face's lift and tilt
    val drawer = remember { Animatable(0f) } // pd: the drawer sliding out
    LaunchedEffect(visible) {
        if (visible) {
            launch { dim.animateTo(1f, tween(tuning.millis(300).toInt(), easing = EmphasizedDecelerate)) }
            launch { lift.animateTo(1f, tween(tuning.millis(110).toInt(), easing = EmphasizedDecelerate)) }
            launch { face.animateTo(1f, tuning.spring(0.86f, 420f)) }
            launch {
                delay(tuning.millis(8))
                drawer.animateTo(1f, tuning.spring(0.8f, 330f))
            }
        } else {
            launch { drawer.animateTo(0f, tween(tuning.millis(230).toInt(), easing = Emphasized)) }
            launch { dim.animateTo(0f, tween(tuning.millis(280).toInt(), easing = Standard)) }
            launch { face.animateTo(0f, tween(tuning.millis(255).toInt(), tuning.millis(15).toInt(), Standard)) }
            launch { lift.animateTo(0f, tween(tuning.millis(240).toInt(), tuning.millis(40).toInt(), Standard)) }
        }
    }
    LinkBackdrop(backdrop, 1f) { dim.value }
    val running = visible || dim.value > 0.002f || face.value > 0.002f || drawer.value > 0.002f || lift.value > 0.002f
    if (!running) return
    val density = LocalDensity.current
    val tilt = tuning.fraction(AppActionsParam.DRAWER_TILT)
    val depth = tuning.fraction(AppActionsParam.DRAWER_DEPTH)
    val program = rememberDrawerProgram()
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val g = remember { DrawerGeometry() }
    val shown = actions.take(MAX_KEYS)
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = constraints.maxWidth.toFloat()
            val height = constraints.maxHeight.toFloat()
            val s = density.density / DRAFT_PX_PER_DP
            g.s = s
            g.layoutKeys(shown.size)
            // The card's whole face: its name above the preview, as the grid shows it.
            val minWidth = 104.dp.value * density.density
            val pad = 6.dp.value * density.density
            val card = sourceCard
            val name = sourceLabel?.takeIf { card != null && it != card && it.bottom <= card.top + pad && it.top > card.top - 64.dp.value * density.density }
            var faceRect = when {
                card == null -> Rect(Offset(width / 2f - 156f * s, height * 0.3f), Size(312f * s, 323f * s))
                name != null -> Rect(min(card.left, name.left) - pad, name.top - pad, max(card.right, name.right) + pad, card.bottom + pad)
                else -> card
            }
            var drawnFromCard = card != null
            if (faceRect.width < minWidth) {
                // A Quick Apps tile: a face of the draft's size, centred on it.
                faceRect = Rect(faceRect.center - Offset(156f * s, 161f * s), Size(312f * s, 323f * s))
                drawnFromCard = false
            }
            g.faceLeft = faceRect.left
            g.faceTop = faceRect.top
            g.faceWidth = faceRect.width
            g.faceHeight = faceRect.height
            // Fit the open drawer on screen: slide the whole thing in only when it would not fit.
            val margin = 12.dp.value * density.density
            val half = DRAWER_HALF_WIDTH * s
            val wantCx = faceRect.center.x.coerceIn(min(half + margin, width / 2f), max(width - half - margin, width / 2f))
            g.shiftX = wantCx - faceRect.center.x
            val restBottom = faceRect.bottom + g.restReach
            val bottomLimit = height - 24.dp.value * density.density
            val topLimit = 56.dp.value * density.density + FACE_LIFT * s
            var dy = min(0f, bottomLimit - restBottom)
            dy = max(dy, topLimit - faceRect.top)
            g.shiftY = dy

            val k = dim.value
            val pf = face.value
            val pd = drawer.value.coerceAtLeast(0f)
            val pl = lift.value
            g.update(pl, pf, pd, tilt)
            val show = pd.between(0.3f, 0.62f)

            ActionsScrim(k, 0.5f, visible, onDismiss)
            Canvas(Modifier.fillMaxSize()) {
                g.frame.intValue
                if (program != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    setDrawerUniforms(program, g, k, pl, pf, pd, show, depth, shown)
                    // The shadow reaches 70 draft px past the box and drops 26 below it.
                    val reach = 100f * s
                    val boxBottom = max(g.yf, g.baseBottom)
                    paint.shader = program
                    drawIntoCanvas {
                        it.nativeCanvas.drawRect(
                            g.cx - max(g.hw, g.faceWidth / 2f) - reach,
                            g.faceShownTop - reach,
                            g.cx + max(g.hw, g.faceWidth / 2f) + reach,
                            boxBottom + reach,
                            paint,
                        )
                    }
                } else {
                    drawDrawerFallback(g, pl, pf, pd, show, depth, shown)
                }
            }
            // The keys' glyphs and names, in the drawer's own frame, hidden under the face.
            val keySize = Size(240f * s, KEY_HEIGHT * s)
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = show }
                    .drawWithContent {
                        g.frame.intValue
                        val lip = DRAWER_LIP * s
                        val wall = 16f * s
                        val top = max(g.yt, g.faceBottom - 8f * s)
                        val bottom = g.yf - lip
                        if (bottom > top) clipRect(g.cx - g.hw + wall, top, g.cx + g.hw - wall, bottom) { this@drawWithContent.drawContent() }
                    },
            ) {
                shown.forEachIndexed { index, action ->
                    val keyWidth = g.keys[index * 4 + 2] - g.keys[index * 4]
                    DrawerKey(
                        action,
                        enabled = visible && interactive && pd > 0.85f,
                        modifier = Modifier
                            .offset {
                                g.frame.intValue
                                IntOffset(
                                    (g.cx + g.keys[index * 4]).roundToInt(),
                                    (g.yc + g.keys[index * 4 + 1]).roundToInt(),
                                )
                            }
                            .requiredSize(keyWidth.toDp(density), keySize.height.toDp(density)),
                        scale = s,
                    )
                }
            }
            // The card's face on its hinge.
            Box(
                Modifier
                    .offset {
                        g.frame.intValue
                        IntOffset(g.faceLeft.roundToInt(), g.faceTop.roundToInt())
                    }
                    .requiredSize(g.faceWidth.toDp(density), g.faceHeight.toDp(density))
                    .graphicsLayer {
                        g.frame.intValue
                        val scale = 1f + 0.035f * lift.value
                        val f = face.value
                        translationX = g.shiftX * f
                        translationY = g.shiftY * f - FACE_LIFT * s * f
                        scaleX = scale
                        scaleY = scale
                        rotationX = -FACE_TILT_DEGREES * f * tilt
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        cameraDistance = FACE_CAMERA * s
                    },
            ) {
                DrawerFace(
                    faceRect = faceRect,
                    card = card?.takeIf { drawnFromCard },
                    name = name?.takeIf { drawnFromCard },
                    icon = icon,
                    label = label,
                    thumbnail = thumbnail,
                    lit = pf.coerceIn(0f, 1.2f),
                    onOpen = if (visible && interactive && onOpen != null) onOpen else null,
                )
            }
        }
    }
}

/** One key: the glyph and its name, centred where the draft puts them. The key itself is the program's. */
@Composable
private fun DrawerKey(action: RecentAppActionItem, enabled: Boolean, modifier: Modifier, scale: Float) {
    val danger = action.kind == RecentAppActionKind.FORCE_STOP
    val ink = if (danger) DrawerRed else Color.White.copy(alpha = 0.94f)
    val density = LocalDensity.current
    Box(
        modifier
            .clip(RoundedCornerShape((30f * scale).toDp(density)))
            .then(if (enabled) Modifier.tap(onClick = action.onClick) else Modifier),
    ) {
        Icon(
            action.kind.outlinedIcon(),
            contentDescription = null,
            tint = ink,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (36f * scale).toDp(density))
                .requiredSize((62f * scale).toDp(density)),
        )
        Text(
            action.shortTitle,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .offset(y = (106f * scale).toDp(density))
                .padding(horizontal = 6.dp),
            style = TextStyle(
                color = ink,
                // "Unrestricted" is wider than a key at the draft's size.
                fontSize = if (action.shortTitle.length > 11) 12.5.sp else 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                shadow = Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 2f), 10f),
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The card's face, drawn again from what the grid shows (the real card stays in the blurred
 * grid behind): dark glass, the icon and name on top, the preview below, darkening down its
 * length and catching the light along its lower edge as it tilts back.
 */
@Composable
private fun DrawerFace(
    faceRect: Rect,
    card: Rect?,
    name: Rect?,
    icon: ImageBitmap?,
    label: String,
    thumbnail: Painter?,
    lit: Float,
    onOpen: (() -> Unit)?,
) {
    val density = LocalDensity.current
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF262C3A), Color(0xFF161B25))))
            .border(0.8.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f))), shape)
            .then(if (onOpen != null) Modifier.tap(onClick = onOpen) else Modifier),
    ) {
        val rowTop = name?.let { it.top - faceRect.top } ?: (6.dp.value * density.density)
        val rowHeight = (name?.height ?: (26.dp.value * density.density)).coerceIn(18.dp.value * density.density, 34.dp.value * density.density)
        val iconSize = (rowHeight * 0.82f).coerceAtMost(22.dp.value * density.density)
        Box(
            Modifier
                .offset { IntOffset((8.dp.toPx()).roundToInt(), (rowTop + (rowHeight - iconSize) / 2f).roundToInt()) }
                .requiredSize(iconSize.toDp(density)),
        ) { AppIcon(icon, iconSize.toDp(density)) }
        val textLeft = 8.dp.value * density.density + iconSize + 6.dp.value * density.density
        Box(
            Modifier
                .offset { IntOffset(textLeft.roundToInt(), rowTop.roundToInt()) }
                .requiredSize((faceRect.width - textLeft - 8.dp.value * density.density).coerceAtLeast(1f).toDp(density), rowHeight.toDp(density)),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                label,
                style = TextStyle(color = RecentsTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val previewTop = card?.let { it.top - faceRect.top } ?: (rowTop + rowHeight + 4.dp.value * density.density)
        val previewLeft = card?.let { it.left - faceRect.left } ?: (6.dp.value * density.density)
        val previewWidth = card?.width ?: (faceRect.width - 12.dp.value * density.density)
        val previewHeight = card?.height ?: (faceRect.height - previewTop - 6.dp.value * density.density)
        if (previewWidth > 1f && previewHeight > 1f) {
            Box(
                Modifier
                    .offset { IntOffset(previewLeft.roundToInt(), previewTop.roundToInt()) }
                    .requiredSize(previewWidth.toDp(density), previewHeight.toDp(density))
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0E1118)),
                contentAlignment = Alignment.Center,
            ) {
                if (thumbnail != null) {
                    Image(thumbnail, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
                } else {
                    AppIcon(icon, (min(previewWidth, previewHeight) * 0.42f).toDp(density))
                }
            }
        }
        // Darker down its length, and a band of light along its lower edge as it tilts back.
        Canvas(Modifier.fillMaxSize()) {
            if (lit <= 0.001f) return@Canvas
            val h = size.height
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = (0.2f * lit).coerceAtMost(0.3f)), startY = 0f, endY = h))
            drawRect(
                Brush.verticalGradient(
                    0.78f to Color.Transparent,
                    0.96f to Color.White.copy(alpha = (0.14f * lit).coerceAtMost(0.2f)),
                    0.965f to Color.White.copy(alpha = (0.14f * lit).coerceAtMost(0.2f)),
                    1f to Color.White.copy(alpha = (0.52f * lit).coerceAtMost(0.62f)),
                    startY = 0f,
                    endY = h,
                ),
            )
        }
    }
}

private fun setDrawerUniforms(
    program: RuntimeShader,
    g: DrawerGeometry,
    dim: Float,
    lift: Float,
    face: Float,
    drawer: Float,
    show: Float,
    depth: Float,
    actions: List<RecentAppActionItem>,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    program.setFloatUniform("uS", g.s)
    program.setFloatUniform("uCx", g.cx)
    program.setFloatUniform("uHw", g.hw)
    program.setFloatUniform("uYt", g.yt)
    program.setFloatUniform("uYf", g.yf)
    program.setFloatUniform("uYc", g.yc)
    program.setFloatUniform("uP", face.coerceIn(0f, 1f))
    program.setFloatUniform("uDrawer", drawer)
    program.setFloatUniform("uShow", show)
    program.setFloatUniform("uLift", lift.coerceIn(0f, 1f))
    program.setFloatUniform("uFaceBot", g.faceBottom)
    program.setFloatUniform("uFaceHw", g.faceHalfWidth)
    program.setFloatUniform("uDepth", depth)
    val boxLeft = g.cx - max(g.hw, g.faceWidth / 2f)
    val boxRight = g.cx + max(g.hw, g.faceWidth / 2f)
    // As drafted: from the face's top edge to the drawer's front, or the card's own bottom.
    val boxBottom = if (drawer > 0.001f) max(g.yf, g.baseBottom) else g.baseBottom
    program.setFloatUniform("uBox", boxLeft, g.faceShownTop, boxRight, boxBottom)
    var danger = -1f
    for (i in 0 until MAX_KEYS) {
        val on = i < actions.size
        if (on && actions[i].kind == RecentAppActionKind.FORCE_STOP) danger = i.toFloat()
        program.setFloatUniform(
            KEY_UNIFORMS[i],
            if (on) g.cx + g.keys[i * 4] else 0f,
            if (on) g.yc + g.keys[i * 4 + 1] else 0f,
            if (on) g.cx + g.keys[i * 4 + 2] else 0f,
            if (on) g.yc + g.keys[i * 4 + 3] else 0f,
        )
    }
    program.setFloatUniform("uKeyCount", min(actions.size, MAX_KEYS).toFloat())
    program.setFloatUniform("uDanger", danger)
}

private val KEY_UNIFORMS = arrayOf("uK0", "uK1", "uK2", "uK3", "uK4", "uK5")

@Composable
private fun rememberDrawerProgram(): RuntimeShader? = remember {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching { RuntimeShader(DRAWER_ACTIONS_SKSL) }.getOrNull() else null
}

/** Below Android 13: the drawer painted with plain shapes and gradients. */
private fun DrawScope.drawDrawerFallback(
    g: DrawerGeometry,
    lift: Float,
    face: Float,
    drawer: Float,
    show: Float,
    depth: Float,
    actions: List<RecentAppActionItem>,
) {
    val s = g.s
    if (lift > 0.01f) {
        val left = g.cx - max(g.hw, g.faceWidth / 2f)
        val bottom = if (drawer > 0.001f) max(g.yf, g.baseBottom) else g.baseBottom
        for (i in 0 until 4) {
            val grow = (12f + i * 18f) * s
            drawRoundRect(
                Color.Black.copy(alpha = 0.10f * lift),
                Offset(left - grow, g.faceShownTop - grow + 26f * s * lift),
                Size(2f * max(g.hw, g.faceWidth / 2f) + 2f * grow, bottom - g.faceShownTop + 2f * grow),
                CornerRadius(50f * s + grow),
            )
        }
    }
    if (drawer <= 0.001f || g.yf - g.yt < 2f) return
    val left = g.cx - g.hw
    val outer = Size(2f * g.hw, g.yf - g.yt)
    drawRoundRect(Color(0xFF1C2622).copy(alpha = 0.78f), Offset(left, g.yt), outer, CornerRadius(44f * s))
    val wall = 16f * s
    val lip = DRAWER_LIP * s
    val wellTop = g.yt
    val wellBottom = g.yf - lip
    if (wellBottom > wellTop) {
        drawRoundRect(
            Brush.verticalGradient(listOf(Color(0xFF0B110E).copy(alpha = 0.55f + 0.2f * depth.coerceAtMost(1f)), Color(0xFF16221C).copy(alpha = 0.5f)), wellTop, wellBottom),
            Offset(left + wall, wellTop),
            Size(outer.width - 2f * wall, wellBottom - wellTop),
            CornerRadius(30f * s),
        )
        val revealTop = max(wellTop, g.faceBottom - 8f * s)
        clipRect(left + wall, revealTop, left + outer.width - wall, wellBottom) {
            for (i in 0 until min(actions.size, MAX_KEYS)) {
                val danger = actions[i].kind == RecentAppActionKind.FORCE_STOP
                val x0 = g.cx + g.keys[i * 4]
                val y0 = g.yc + g.keys[i * 4 + 1]
                val keySize = Size(g.keys[i * 4 + 2] - g.keys[i * 4], g.keys[i * 4 + 3] - g.keys[i * 4 + 1])
                val base = if (danger) Color(0xFF2E1414) else Color(0xFF1B2620)
                drawRoundRect(
                    Brush.verticalGradient(listOf(base.copy(alpha = 0.9f * show), base.copy(alpha = 0.75f * show)), y0, y0 + keySize.height),
                    Offset(x0, y0),
                    keySize,
                    CornerRadius(30f * s),
                )
                drawRoundRect(
                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f * depth.coerceAtMost(1.5f) * show), Color.Transparent, Color.White.copy(alpha = 0.12f * show)), y0, y0 + keySize.height),
                    Offset(x0, y0),
                    keySize,
                    CornerRadius(30f * s),
                    style = Stroke(3f * s),
                )
            }
        }
    }
    // The front, with a lit line along its top.
    val lipY = g.yf - lip
    drawRect(
        Brush.verticalGradient(listOf(Color(0xFF2A3A33).copy(alpha = 0.9f), Color(0xFF0C1310).copy(alpha = 0.9f)), lipY, g.yf),
        Offset(left + 20f * s, lipY),
        Size(outer.width - 40f * s, lip - 6f * s),
    )
    drawLine(Color(0xFFC8E0D4).copy(alpha = 0.8f), Offset(left + 30f * s, lipY + 1f * s), Offset(left + outer.width - 30f * s, lipY + 1f * s), 2.5f * s)
    drawRoundRect(Color(0xFF9FD6BC).copy(alpha = 0.35f), Offset(left, g.yt), outer, CornerRadius(44f * s), style = Stroke(1.5f * s))
    if (face > 0.01f) {
        // The face's shadow falling on the drawer under its lower edge.
        drawRect(
            Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.5f * face * depth.coerceAtMost(1.5f)), Color.Transparent), g.faceBottom, g.faceBottom + 40f * s),
            Offset(g.cx - g.faceHalfWidth, g.faceBottom),
            Size(2f * g.faceHalfWidth, 40f * s),
        )
    }
}

/*
 * The drawer and the lifted assembly's soft shadow, ported from the draft's GLSL. The screen
 * behind is not a picture here: it shows through (already blurred and dimmed by the backdrop
 * and scrim), so each surface is a colour added over it with how much of it it hides, the
 * draft's "behind * k + colour" turned into (add, cover). [mulc] darkens a surface and what
 * shows through it alike.
 */
private const val DRAWER_ACTIONS_SKSL = """
uniform float uS;
uniform float uCx;
uniform float uHw;
uniform float uYt;
uniform float uYf;
uniform float uYc;
uniform float uP;
uniform float uDrawer;
uniform float uShow;
uniform float uLift;
uniform float uFaceBot;
uniform float uFaceHw;
uniform float uDepth;
uniform float4 uBox;
uniform float4 uK0;
uniform float4 uK1;
uniform float4 uK2;
uniform float4 uK3;
uniform float4 uK4;
uniform float4 uK5;
uniform float uKeyCount;
uniform float uDanger;

const float3 TINT = float3(0.1451, 0.8275, 0.4);

float sdRR(float2 p, float2 h, float r) {
    float2 q = abs(p) - h + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
float aa(float d) { return clamp(0.5 - d, 0.0, 1.0); }
float ss(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}
// A surface: rgb added over the screen, a = how much of the screen it hides.
float4 mulc(float4 c, float m) { return float4(c.rgb * m, 1.0 - (1.0 - c.a) * m); }
float4 keyAt(int i) {
    if (i == 0) return uK0;
    if (i == 1) return uK1;
    if (i == 2) return uK2;
    if (i == 3) return uK3;
    if (i == 4) return uK4;
    return uK5;
}

half4 main(float2 p) {
    float s = uS;
    // The soft drop shadow under the lifted face and drawer.
    float2 bc = (uBox.xy + uBox.zw) * 0.5 + float2(0.0, 26.0 * s * uLift);
    float2 bh = max((uBox.zw - uBox.xy) * 0.5, float2(1.0));
    float dsh = sdRR(p - bc, bh, 50.0 * s);
    float sh = (1.0 - ss(-30.0 * s, 70.0 * s, dsh)) * 0.55 * uLift;
    half4 shadow = half4(0.0, 0.0, 0.0, sh);
    if (uDrawer <= 0.001) return shadow;
    float2 c = float2(uCx, (uYt + uYf) * 0.5);
    float2 h = float2(uHw, max((uYf - uYt) * 0.5, 1.0));
    float dOut = sdRR(p - c, h, 44.0 * s);
    if (dOut > 1.0) return shadow;
    float inside = aa(dOut);
    float lip = 24.0 * s;
    float wall = 16.0 * s;
    float depth = uDepth;

    // Well: inside the side walls, above the lip.
    float2 wc = float2(uCx, (uYt + uYf - lip) * 0.5);
    float2 wh = float2(uHw - wall, max((uYf - lip - uYt) * 0.5, 1.0));
    float dW = sdRR(p - wc, wh, 30.0 * s);

    // Casing (the walls' top): smoked green glass, its outer rim lit.
    float4 casing = float4(TINT * 0.06 + float3(0.07, 0.085, 0.08), 0.42);
    casing.rgb += float3(0.20) * ss(-3.0, 0.0, dOut) * (0.5 + 0.5 * ss(uYt + 60.0 * s, uYf, p.y));

    // Floor: deep smoked glass over the blurred screen, with a soft diagonal sheen.
    float4 floorC = float4(TINT * 0.10 + float3(0.06, 0.075, 0.07), 0.22);
    float across = abs((p.x - uCx) / uHw - 0.35 * ((p.y - uYt) / max(uYf - uYt, 1.0)) + 0.1);
    floorC.rgb += float3(0.06, 0.07, 0.065) * (1.0 - ss(0.0, 0.6, across)) * 0.6;
    // Depth: shade along the inner walls, darker towards the back, under the face.
    float ao = ss(-46.0 * s, 0.0, dW);
    floorC = mulc(floorC, 1.0 - clamp(0.45 * depth, 0.0, 0.9) * ao);
    floorC = mulc(floorC, mix(1.0 - clamp(0.3 * depth, 0.0, 0.6), 1.0, ss(uYt + 40.0 * s, uYt + 260.0 * s, p.y)));
    // Inner side walls: the left catches the light, the right is in shade.
    float wallBand = ss(-14.0 * s, -1.0 * s, dW);
    float side = clamp((p.x - uCx) / uHw, -1.0, 1.0);
    float4 wallC = float4(mix(float3(0.16, 0.20, 0.18), float3(0.05, 0.065, 0.06), side * 0.5 + 0.5), 0.82);
    floorC = mix(floorC, wallC, wallBand * 0.8 * clamp(depth, 0.0, 1.25) * ss(0.95, 0.6, abs(side)));

    // Keys pressed into the floor, shown once the face has cleared them.
    float4 bare = floorC;
    float reveal = ss(uFaceBot - 8.0 * s, uFaceBot + 22.0 * s, p.y);
    for (int i = 0; i < 6; i++) {
        if (float(i) < uKeyCount) {
        float4 r = keyAt(i);
        float2 kc = (r.xy + r.zw) * 0.5;
        float2 kh = (r.zw - r.xy) * 0.5;
        float dk = sdRR(p - kc, kh, 30.0 * s);
        float danger = 1.0 - step(0.5, abs(float(i) - uDanger));
        float3 base = mix(float3(0.10, 0.135, 0.12), float3(0.17, 0.065, 0.065), danger);
        float rel = clamp((p.y - (kc.y - kh.y)) / (2.0 * kh.y), 0.0, 1.0);
        float4 kcol = float4(base * (0.86 + 0.22 * rel), 0.86);
        // Pressed in: shade along the top edge, light along the bottom edge.
        float rim = ss(-16.0 * s, 0.0, dk);
        kcol = mulc(kcol, 1.0 - clamp(rim * 0.55 * depth, 0.0, 0.9) * (1.0 - rel));
        kcol.rgb += float3(0.16, 0.20, 0.18) * ss(-3.0 * s, 0.0, dk) * ss(0.55, 1.0, rel);
        // A soft halo where the key meets the floor.
        floorC = mulc(floorC, 1.0 - 0.25 * clamp(depth, 0.0, 1.6) * (1.0 - ss(0.0, 10.0 * s, dk)) * step(0.0, dk));
        floorC = mix(floorC, kcol, aa(dk));
        }
    }
    floorC = mix(bare, floorC, reveal * uShow);
    float4 col = mix(casing, floorC, aa(dW));

    // Drawer front: a lit lip along its top, the slab darkening downwards.
    float lipY = uYf - lip;
    float lipT = clamp((p.y - lipY) / lip, 0.0, 1.0);
    float4 front = float4(mix(float3(0.13, 0.165, 0.15), float3(0.045, 0.06, 0.055), lipT) + TINT * 0.04, 0.72);
    front.rgb += float3(0.30, 0.36, 0.33) * (1.0 - ss(0.0, 9.0 * s, p.y - lipY)) * step(lipY, p.y);
    front.rgb += float3(0.32, 0.42, 0.38) * (1.0 - ss(0.0, 3.0 * s, abs(dOut + 2.0 * s))) * ss(uYf - 30.0 * s, uYf - 8.0 * s, p.y);
    front.rgb += float3(0.75, 0.85, 0.80) * (1.0 - ss(0.0, 2.5 * s, abs(p.y - lipY - 1.0 * s)))
        * ss(10.0 * s, -20.0 * s, dOut) * (1.0 - ss(uHw - 60.0 * s, uHw, abs(p.x - uCx)) * 0.7);
    col = mix(col, front, ss(lipY - 0.5, lipY + 0.5, p.y));

    // The lifted face's shadow falling on the drawer.
    float fs = ss(uFaceBot + 70.0 * s, uFaceBot - 6.0 * s, p.y) * (1.0 - ss(uFaceHw - 10.0 * s, uFaceHw + 60.0 * s, abs(p.x - uCx)));
    col = mulc(col, 1.0 - clamp(0.45 * fs * uP * depth, 0.0, 0.9));
    float under = (p.y > uFaceBot) ? exp(-(p.y - uFaceBot) / (14.0 * s)) : 0.0;
    col = mulc(col, 1.0 - clamp(0.6 * under * uP * depth, 0.0, 0.95) * (1.0 - ss(uFaceHw - 20.0 * s, uFaceHw + 10.0 * s, abs(p.x - uCx))));

    half4 tray = half4(col.rgb * inside, col.a * inside);
    return tray + shadow * (1.0 - tray.a);
}
"""
