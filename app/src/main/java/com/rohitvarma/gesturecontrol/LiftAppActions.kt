package com.rohitvarma.gesturecontrol

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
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

// Measured off the draft (screen px / 2.625).
private const val LIFT_SCALE = 1.25f
private const val LIFT_UP_DP = 19.8f // 52 px
private const val LIFT_ROW_DP = 52f
private const val LIFT_PAD_DP = 6f
private const val LIFT_MENU_W_DP = 240f
private const val LIFT_GAP_DP = 10f // 10 dp between the lifted card and the glass
private const val LIFT_MENU_R_DP = 22f
private const val LIFT_CARD_R_DP = 14.5f // 18 dp once lifted to 1.25x (the draft: 16 dp, 1.12x lifted)
private const val LIFT_FACE_INSET_DP = 6f
private val LiftStandard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val LiftInOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
private val LiftAccelerate = CubicBezierEasing(0.3f, 0f, 1f, 1f)
private val LiftRed = Color(0xFFFF9A90)

private fun smooth(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** An AGSL program, or null below Android 13 or if this GPU driver refuses it. */
@Composable
private fun rememberLiftProgram(source: String): RuntimeShader? = remember(source) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching { RuntimeShader(source) }.getOrNull() else null
}

/**
 * Lift: the tapped card rises off the grid toward you to 1.25x with a deep soft shadow,
 * Visual Recents sinks back into a dark blur lit by the app's colour round the card, and the
 * menu pours out of the card's bottom edge as one body of liquid glass: a tongue that widens
 * into the panel, joined to the card by a bridge, with a bright meniscus at its front. Its rows
 * appear as the glass passes over them. Closing drains the glass back into the card and sets
 * the card down.
 */
@Composable
internal fun LiftActions(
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
    val lift = remember { Animatable(0f) }
    val recede = remember { Animatable(0f) }
    val pour = remember { Animatable(0f) }
    val flow = remember { Animatable(1f) }
    LaunchedEffect(visible) {
        if (visible) {
            launch { lift.animateTo(1f, tuning.spring(0.86f, 300f)) }
            launch { recede.animateTo(1f, tween(tuning.millis(190).toInt(), easing = LiftInOut)) }
            launch {
                delay(tuning.millis(40))
                pour.animateTo(1f, tuning.spring(0.82f, 320f))
            }
            launch {
                flow.snapTo(1f)
                delay(tuning.millis(250))
                flow.animateTo(0f, tween(tuning.millis(150).toInt(), easing = LiftInOut))
            }
        } else {
            launch { flow.animateTo(1f, tween(tuning.millis(60).toInt())) }
            launch { pour.animateTo(0f, tween(tuning.millis(170).toInt(), easing = LiftAccelerate)) }
            launch { recede.animateTo(0f, tween(tuning.millis(250).toInt(), easing = LiftInOut)) }
            lift.animateTo(0f, tween(tuning.millis(250).toInt(), easing = LiftStandard))
        }
    }
    // Recents behind sinks to about 0.91x and blurs about 38 dp, as the draft's 100 px blur.
    LinkBackdrop(backdrop, 1.75f) { recede.value }
    val running = visible || lift.value > 0.002f || recede.value > 0.002f || pour.value > 0.002f
    if (!running) return

    val density = LocalDensity.current
    val tint = remember(icon) { dominantIconColor(icon) }
    val darkness = tuning.fraction(AppActionsParam.DARKNESS)
    val glow = tuning.fraction(AppActionsParam.GLOW)
    val pourDial = tuning.fraction(AppActionsParam.LIFT_POUR)
    val shadowDial = tuning.fraction(AppActionsParam.LIFT_SHADOW)
    val glass = rememberLiftProgram(LIFT_GLASS_SKSL)
    val cardShadow = rememberLiftProgram(LIFT_SHADOW_SKSL)
    val menuShadow = rememberLiftProgram(LIFT_SHADOW_SKSL)
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val fallbackPath = remember { Path() }
    val revealGradient = remember {
        LinearGradient(0f, 0f, 0f, 1f, android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Shader.TileMode.CLAMP)
    }
    val revealPaint = remember {
        android.graphics.Paint().apply {
            shader = revealGradient
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
    }
    val revealMatrix = remember { Matrix() }
    // The app's light falling on the receding screen, and the pool of light the card's shadow falls on.
    val washBrush = remember(tint) { gaussianBrush(tint.copy(alpha = 1f), 1f) }
    val poolBrush = remember { gaussianBrush(Color(0xFF1A201D), 1f) }
    val cornerBrush = remember {
        Brush.radialGradient(
            0f to Color.Transparent, 0.333f to Color.Transparent, 0.55f to Color.Black.copy(alpha = 0.03f),
            0.78f to Color.Black.copy(alpha = 0.07f), 1f to Color.Black.copy(alpha = 0.10f),
            center = Offset.Zero, radius = 1f,
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val dp = density.density
        val rows = actions.size
        val menuW = min(LIFT_MENU_W_DP * dp, width - 32f * dp)
        val menuH = (LIFT_PAD_DP * 2 + LIFT_ROW_DP * rows) * dp
        val gap = LIFT_GAP_DP * dp

        // The card face as it sits in the grid: its name row and preview, inside a thin glass frame.
        val hasRow = sourceLabel != null && sourceCard != null && sourceLabel != sourceCard && sourceLabel.bottom <= sourceCard.top + 2f
        val face = when {
            sourceCard == null -> {
                val w = 150f * dp
                val h = 160f * dp
                Rect(Offset((width - w) / 2f, (height - h) / 2f - 60f * dp), Size(w, h))
            }
            hasRow -> {
                val inset = LIFT_FACE_INSET_DP * dp
                Rect(
                    min(sourceCard.left, sourceLabel!!.left) - inset,
                    sourceLabel.top,
                    max(sourceCard.right, sourceLabel.right) + inset,
                    sourceCard.bottom + inset,
                )
            }
            else -> sourceCard
        }
        val labelHeight = if (hasRow) sourceLabel!!.height else if (sourceCard == null) 38f * dp else 0f
        // Where the lifted card goes: up toward you, and up further if the poured glass would
        // run off the bottom of the screen.
        val liftedH = face.height * LIFT_SCALE
        val restCy = face.center.y - LIFT_UP_DP * dp
        val bottomRoom = height - 24f * dp
        val excess = (restCy + liftedH / 2f + gap + menuH - bottomRoom).coerceAtLeast(0f)
        val topLimit = 40f * dp + liftedH / 2f
        val liftedCy = max(restCy - excess, min(topLimit, restCy))
        val half = face.width * LIFT_SCALE / 2f
        val cardCx = if (half * 2f > width - 16f * dp) width / 2f else face.center.x.coerceIn(half + 8f * dp, width - half - 8f * dp)

        val l = lift.value
        val bg = recede.value.coerceIn(0f, 1f)
        val s = lerp(1f, LIFT_SCALE, l)
        val cx = lerp(face.center.x, cardCx, l.coerceIn(0f, 1f))
        val cy = lerp(face.center.y, liftedCy, l)
        val rcW = face.width * s
        val rcH = face.height * s
        val rcLeft = cx - rcW / 2f
        val rcTop = cy - rcH / 2f
        val rcR = LIFT_CARD_R_DP * dp * s
        val menuTop = rcTop + rcH + gap
        val menuLeft = rcLeft.coerceIn(16f * dp, max(16f * dp, width - 16f * dp - menuW))
        val f = pour.value
        val revealed = f > 0.85f && visible && interactive

        // Dim, the app's light and the gentle far falloff, over Recents receding behind; a tap closes.
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val dim = (0.42f * bg * darkness).coerceIn(0f, 0.85f)
                    if (dim > 0f) drawRect(Color(0.179f, 0.202f, 0.214f, dim))
                    val centre = Offset(cx, cy)
                    if (bg > 0f) {
                        translate(centre.x, centre.y) {
                            val far = 1500f / 2.625f * dp
                            drawContext.canvas.save()
                            drawContext.transform.scale(far, far, Offset.Zero)
                            drawCircle(cornerBrush, 1f, Offset.Zero, alpha = (bg * darkness).coerceIn(0f, 1f))
                            drawContext.canvas.restore()
                        }
                    }
                    val wash = bg * glow
                    if (wash > 0f) {
                        drawGaussian(washBrush, centre, 720f / 2.625f * dp, (0.11f * wash).coerceAtMost(0.4f), 1f, 0.8f)
                        drawGaussian(poolBrush, centre, 520f / 2.625f * dp, wash.coerceAtMost(1f), 1f, 0.8f)
                    }
                }
                .then(if (visible) Modifier.tap(ripple = false, onClick = onDismiss) else Modifier),
        )

        // Pouring glass geometry (screen px).
        val pourAmount = pourDial.coerceIn(0f, 2f)
        val startFrac = if (pourAmount <= 1f) lerp(1f, 0.40f, pourAmount) else 0.40f - 0.15f * (pourAmount - 1f)
        val fw = LiftInOut.transform(((f - 0.12f) / 0.78f).coerceIn(0f, 1f))
        val tongueL = rcLeft + rcW * (0.5f - startFrac / 2f)
        val tongueR = rcLeft + rcW * (0.5f + startFrac / 2f)
        val x0 = lerp(min(tongueL, menuLeft + menuW), menuLeft, fw)
        val x1 = lerp(max(tongueR, menuLeft), menuLeft + menuW, fw)
        val front = menuTop + menuH * f
        val rLead = lerp((x1 - x0) / 2f, LIFT_MENU_R_DP * dp, smooth(0.55f, 1f, f))
        val neck = (1f - smooth(0.55f, 0.95f, f)).coerceIn(0f, 1f) * smooth(0f, 0.12f, f) * min(pourAmount, 2f)
        val neckW = (tongueR - tongueL) * 0.75f * min(neck, 1f)
        val neckCx = (x0 + x1) / 2f
        val meniscus = flow.value * min(pourAmount, 1.5f)
        val shadowL = l.coerceIn(0f, 1f) * shadowDial

        Canvas(Modifier.fillMaxSize()) {
            // The card's shadow: a tight key shadow and a large ambient one, both growing with the lift.
            if (shadowL > 0.001f) {
                val key = floatArrayOf(lerp(2f, 16f, l) * dp, lerp(3f, 18f, l) * dp, lerp(4f, 26f, l) * dp, lerp(6f, 60f, l) * dp)
                drawShadow(cardShadow, paint, rcLeft, rcTop, rcLeft + rcW, rcTop + rcH, rcR, key, 0.55f * shadowL, 0.85f * shadowL)
            }
            if (f > 0.002f) {
                val grow = smooth(0f, 0.3f, f) * shadowDial
                if (grow > 0f) {
                    val key = floatArrayOf(10f * dp, 14f * dp, 24f * dp, 34f * dp)
                    drawShadow(menuShadow, paint, x0, menuTop, x1, front, LIFT_MENU_R_DP * dp, key, 0.32f * grow, 0.38f * grow)
                }
                if (glass != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    glass.setFloatUniform("uBlob", x0, menuTop, x1, front)
                    glass.setFloatUniform("uRad", LIFT_MENU_R_DP * dp, rLead)
                    glass.setFloatUniform("uNeck", neckCx - neckW / 2f, rcTop + rcH - 15.2f * dp, neckCx + neckW / 2f, menuTop + 15.2f * dp)
                    glass.setFloatUniform("uNeckK", if (neck > 0.01f) neck else 0f)
                    glass.setFloatUniform("uCard", rcLeft, rcTop, rcLeft + rcW, rcTop + rcH)
                    glass.setFloatUniform("uCardRad", rcR)
                    glass.setFloatUniform("uMenuH", menuH)
                    glass.setFloatUniform("uFlow", meniscus)
                    glass.setFloatUniform("uDp", dp)
                    glass.setFloatUniform("uTint", tint.red, tint.green, tint.blue)
                    val reach = 40f * dp
                    paint.shader = glass
                    drawIntoCanvas {
                        it.nativeCanvas.drawRect(
                            min(x0, rcLeft) - reach, rcTop - 2f, max(x1, rcLeft + rcW) + reach, front + reach, paint,
                        )
                    }
                } else {
                    drawLiftGlassFallback(fallbackPath, x0, menuTop, x1, front, rLead, tint)
                }
            }
        }

        // The lifted card: the face redrawn from the card's own parts, rising to 1.25x.
        val faceCorner = LIFT_CARD_R_DP.dp
        Box(
            Modifier
                .offset { IntOffset(face.left.roundToInt(), face.top.roundToInt()) }
                .requiredSize(face.width.toDp(density), face.height.toDp(density))
                .graphicsLayer {
                    scaleX = s
                    scaleY = s
                    translationX = cx - face.center.x
                    translationY = cy - face.center.y
                }
                .clip(RoundedCornerShape(faceCorner))
                .background(Brush.verticalGradient(listOf(Color(0xFF232833), Color(0xFF14181F))))
                .then(if (visible && interactive && onOpen != null && l > 0.6f) Modifier.tap(onClick = onOpen) else Modifier)
                .drawWithContent {
                    drawContent()
                    // A fine rim, lit along the top, and a faint sheen as the card comes up toward the light.
                    val lit = l.coerceIn(0f, 1f)
                    drawRoundRect(
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.10f + 0.34f * lit),
                            0.6f to Color.White.copy(alpha = 0.08f + 0.06f * lit),
                            1f to Color.White.copy(alpha = 0.06f),
                        ),
                        cornerRadius = CornerRadius(faceCorner.toPx()),
                        style = Stroke(0.9.dp.toPx()),
                    )
                    if (lit > 0f) {
                        drawRect(
                            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.035f * lit), Color.Transparent), 0f, size.height * 0.35f),
                        )
                    }
                },
        ) {
            if (sourceCard != null && !hasRow) {
                // A Quick Apps tile: just the app's icon.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AppIcon(icon, (min(face.width, face.height) * 0.7f).toDp(density))
                }
            } else {
                Column(Modifier.fillMaxSize().padding(start = LIFT_FACE_INSET_DP.dp, end = LIFT_FACE_INSET_DP.dp, bottom = LIFT_FACE_INSET_DP.dp)) {
                    Row(
                        Modifier.fillMaxWidth().height(labelHeight.toDp(density)).padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(icon, 24.dp)
                        Spacer(Modifier.width(7.dp))
                        Text(
                            label,
                            color = Color.White,
                            fontSize = 14.sp,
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
                            .background(Color(0xFF0B0E13)),
                    ) {
                        if (thumbnail != null) {
                            Image(
                                thumbnail,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                alignment = Alignment.TopCenter,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }

        // The rows, revealed as the glass's front passes over them.
        if (f > 0.002f) {
            Box(
                Modifier
                    .offset { IntOffset(menuLeft.roundToInt(), menuTop.roundToInt()) }
                    .requiredSize(menuW.toDp(density), menuH.toDp(density))
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        val ink = 4.dp.toPx() * meniscus
                        clipRect(x0 - menuLeft + ink, -1f, x1 - menuLeft - ink, front - menuTop) {
                            this@drawWithContent.drawContent()
                        }
                        // Fully shown 70 px above the front, gone 18 px above it.
                        val start = front - menuTop - 70f / 2.625f * dp
                        val span = 52f / 2.625f * dp
                        revealMatrix.setScale(1f, span)
                        revealMatrix.postTranslate(0f, start)
                        revealGradient.setLocalMatrix(revealMatrix)
                        drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, revealPaint) }
                    },
            ) {
                Column(Modifier.fillMaxSize().padding(vertical = LIFT_PAD_DP.dp)) {
                    actions.forEachIndexed { index, action ->
                        LiftRow(action, last = index == actions.lastIndex, tint = tint, enabled = revealed)
                    }
                }
            }
        }
    }
}

@Composable
private fun LiftRow(action: RecentAppActionItem, last: Boolean, tint: Color, enabled: Boolean) {
    val danger = action.kind == RecentAppActionKind.FORCE_STOP
    Row(
        Modifier
            .fillMaxWidth()
            .height(LIFT_ROW_DP.dp)
            .then(if (enabled) Modifier.tap(onClick = action.onClick) else Modifier)
            .drawBehind {
                if (!last) {
                    val line = 2f / 2.625f * density
                    drawRect(Color.White.copy(alpha = 0.10f), Offset(62.dp.toPx(), size.height - line), Size(size.width - 62.dp.toPx(), line))
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(16.dp))
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) { drawLiftDisc(action.kind, tint) }
            if (!action.kind.hasLiftGlyph()) {
                Icon(action.kind.outlinedIcon(), contentDescription = null, tint = Color.White.copy(alpha = 0.96f), modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            // A switch row's full title ("Battery: Unrestricted") is wider than the menu; its icon says which it is.
            if (action.kind.isSwitch) action.shortTitle else action.title,
            color = if (danger) LiftRed else Color(0xF7F4F8F6),
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
    }
}

private fun RecentAppActionKind.hasLiftGlyph(): Boolean = when (this) {
    RecentAppActionKind.INFO, RecentAppActionKind.WINDOW, RecentAppActionKind.SPLIT, RecentAppActionKind.FORCE_STOP -> true
    else -> false
}

/** The row's dark disc, tinted by the app (or red for Force stop), and its stroked glyph, as drafted. */
private fun DrawScope.drawLiftDisc(kind: RecentAppActionKind, tint: Color) {
    val danger = kind == RecentAppActionKind.FORCE_STOP
    val r = size.minDimension / 2f
    val c = center
    val top = if (danger) Color(0xF25C282A) else lerp(Color(0xFF1A1E22), tint, 0.25f).copy(alpha = 0.95f)
    val bottom = if (danger) Color(0xF23A161A) else lerp(Color(0xFF0C1014), tint, 0.14f).copy(alpha = 0.95f)
    drawCircle(Brush.verticalGradient(listOf(top, bottom), c.y - r, c.y + r), r, c)
    drawCircle(
        if (danger) Color(0x38FFAAA0) else Color(0x33AAFFCD),
        r - 0.8f / 2.625f * density,
        c,
        style = Stroke(1.6f / 2.625f * density),
    )
    if (!kind.hasLiftGlyph()) return
    val u = 1.dp.toPx()
    val ink = if (danger) LiftRed else Color(0xF5F0FAF4)
    val stroke = Stroke(2.1f * u, cap = StrokeCap.Round)
    when (kind) {
        RecentAppActionKind.INFO -> {
            drawCircle(ink, 9.5f * u, c, style = stroke)
            drawLine(ink, Offset(c.x, c.y - 0.5f * u), Offset(c.x, c.y + 4.5f * u), 2.1f * u, StrokeCap.Round)
            drawCircle(ink, 1.35f * u, Offset(c.x, c.y - 4.4f * u))
        }
        RecentAppActionKind.WINDOW -> {
            drawRoundRect(ink, Offset(c.x - 10f * u, c.y - 8f * u), Size(20f * u, 16f * u), CornerRadius(3f * u), style = stroke)
            drawRoundRect(ink, Offset(c.x + 0.5f * u, c.y + 0.2f * u), Size(6.5f * u, 4.8f * u), CornerRadius(1.2f * u))
        }
        RecentAppActionKind.SPLIT -> {
            drawRoundRect(ink, Offset(c.x - 7.5f * u, c.y - 10f * u), Size(15f * u, 8.6f * u), CornerRadius(2.4f * u), style = stroke)
            drawRoundRect(ink, Offset(c.x - 7.5f * u, c.y + 1.4f * u), Size(15f * u, 8.6f * u), CornerRadius(2.4f * u), style = stroke)
        }
        else -> {
            val arcR = 8.8f * u
            val start = -90f + Math.toDegrees(0.75).toFloat()
            drawArc(
                ink, start, 360f - 2f * Math.toDegrees(0.75).toFloat(), false,
                Offset(c.x - arcR, c.y + 0.8f * u - arcR), Size(arcR * 2f, arcR * 2f), style = stroke,
            )
            drawLine(ink, Offset(c.x, c.y - 10f * u), Offset(c.x, c.y - 1.5f * u), 2.1f * u, StrokeCap.Round)
        }
    }
}

/** A gaussian falloff exp(-x^2) as a radial gradient of unit radius 2.5 (in units of R). */
private fun gaussianBrush(color: Color, peak: Float): Brush {
    val xs = floatArrayOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f, 1.2f, 1.4f, 1.6f, 1.8f, 2f, 2.5f)
    val stops = xs.map { x -> (x / 2.5f) to color.copy(alpha = peak * kotlin.math.exp(-x * x).let { if (x >= 2.5f) 0f else it }) }
    return Brush.radialGradient(*stops.toTypedArray(), center = Offset.Zero, radius = 1f)
}

/** Adds [brush] (a unit gaussian) at [centre], R = [radius], squashed vertically by [yScale] as drafted. */
private fun DrawScope.drawGaussian(brush: Brush, centre: Offset, radius: Float, alpha: Float, xScale: Float, yScale: Float) {
    if (alpha <= 0f) return
    val reach = radius * 2.5f
    translate(centre.x, centre.y) {
        drawContext.canvas.save()
        // exp(-|(dx, 0.8 dy)|^2 / R^2): wider along y by 1 / 0.8.
        drawContext.transform.scale(reach * xScale, reach / yScale, Offset.Zero)
        drawCircle(brush, 1f, Offset.Zero, alpha = alpha.coerceIn(0f, 1f), blendMode = BlendMode.Plus)
        drawContext.canvas.restore()
    }
}

private fun DrawScope.drawShadow(
    program: RuntimeShader?,
    paint: android.graphics.Paint,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    corner: Float,
    a: FloatArray,
    keyAlpha: Float,
    ambientAlpha: Float,
) {
    if (right - left < 1f || bottom - top < 1f) return
    if (program != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        drawShadowProgram(program, paint, left, top, right, bottom, corner, a, keyAlpha, ambientAlpha)
        return
    }
    // Below Android 13: stacked translucent rounded rects, no blur filters.
    for (layer in 0 until 6) {
        val k = layer / 5f
        val off = lerp(a[0], a[2], k)
        val spread = lerp(a[1], a[3], k) * 0.6f
        val alpha = lerp(keyAlpha, ambientAlpha, k) * 0.12f
        drawRoundRect(
            Color.Black.copy(alpha = alpha.coerceIn(0f, 1f)),
            Offset(left - spread, top - spread + off),
            Size(right - left + spread * 2f, bottom - top + spread * 2f),
            CornerRadius(corner + spread),
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawShadowProgram(
    program: RuntimeShader,
    paint: android.graphics.Paint,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    corner: Float,
    a: FloatArray,
    keyAlpha: Float,
    ambientAlpha: Float,
) {
    program.setFloatUniform("uRect", left, top, right, bottom)
    program.setFloatUniform("uR", corner)
    program.setFloatUniform("uA", a[0], a[1], a[2], a[3])
    program.setFloatUniform("uK", keyAlpha.coerceIn(0f, 1f), ambientAlpha.coerceIn(0f, 1f))
    paint.shader = program
    val reach = max(a[1], a[3]) + max(a[0], a[2])
    drawIntoCanvas { it.nativeCanvas.drawRect(left - reach, top - reach, right + reach, bottom + reach, paint) }
}

/** Below Android 13: the panel as a lit glass body, no bridge or refraction. */
private fun DrawScope.drawLiftGlassFallback(path: Path, x0: Float, top: Float, x1: Float, front: Float, rLead: Float, tint: Color) {
    if (x1 - x0 < 1f || front - top < 1f) return
    val rTop = min(LIFT_MENU_R_DP.dp.toPx(), min((x1 - x0) / 2f, (front - top) / 2f))
    val rBottom = min(rLead, min((x1 - x0) / 2f, (front - top) / 2f))
    path.reset()
    path.addRoundRect(
        RoundRect(
            x0, top, x1, front,
            topLeftCornerRadius = CornerRadius(rTop), topRightCornerRadius = CornerRadius(rTop),
            bottomRightCornerRadius = CornerRadius(rBottom), bottomLeftCornerRadius = CornerRadius(rBottom),
        ),
    )
    val body = lerp(Color(0xFF14171A), tint, 0.04f)
    drawPath(path, body.copy(alpha = 0.6f))
    drawPath(
        path,
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.06f)), top, top + rTop * 2f),
        style = Stroke(1.dp.toPx()),
    )
}

private const val LIFT_SHADOW_SKSL = """
uniform float4 uRect;
uniform float uR;
uniform float4 uA; // key offset, key blur, ambient offset, ambient blur
uniform float2 uK; // key alpha, ambient alpha

float sdRR(float2 p, float2 h, float r) {
    r = min(r, min(h.x, h.y));
    float2 q = abs(p) - h + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float soft(float2 p, float off, float blur) {
    blur = max(blur, 0.5);
    float2 h = (uRect.zw - uRect.xy) * 0.5;
    float2 c = uRect.xy + h + float2(0.0, off);
    float d = sdRR(p - c, max(h - float2(blur * 0.25), float2(1.0)), uR);
    return 1.0 - smoothstep(-blur, blur, d);
}

half4 main(float2 p) {
    float a = soft(p, uA.x, uA.y) * uK.x;
    float b = soft(p, uA.z, uA.w) * uK.y;
    float s = 1.0 - (1.0 - a) * (1.0 - b);
    return half4(0.0, 0.0, 0.0, half(s));
}
"""

// The pouring glass: a rounded body whose leading corners start as a tongue, smooth-unioned
// with a bridge to the card and the card itself, over the receding screen at 60% opacity (the
// draft's b * 0.40 + glass), a lit top rim and a bright meniscus along the front while it pours.
private const val LIFT_GLASS_SKSL = """
uniform float4 uBlob;   // x0, top, x1, front
uniform float2 uRad;    // top corner radius, leading-edge radius
uniform float4 uNeck;   // x0, y0, x1, y1 of the bridge from the card
uniform float uNeckK;   // 0 = no bridge
uniform float4 uCard;   // the lifted card: left, top, right, bottom
uniform float uCardRad;
uniform float uMenuH;
uniform float uFlow;    // 1 while pouring, 0 at rest
uniform float uDp;
uniform float3 uTint;

float sdRR(float2 p, float2 h, float r) {
    r = min(r, min(h.x, h.y));
    float2 q = abs(p) - h + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float smin(float a, float b, float k) {
    if (k <= 0.0) return min(a, b);
    float h = max(k - abs(a - b), 0.0) / k;
    return min(a, b) - h * h * k * 0.25;
}

float sdBlob(float2 p) {
    float2 h = float2(uBlob.z - uBlob.x, uBlob.w - uBlob.y) * 0.5;
    float2 c = uBlob.xy + h;
    float r = p.y < c.y ? uRad.x : uRad.y;
    return sdRR(p - c, h, r);
}

float sdAll(float2 p) {
    float d = sdBlob(p);
    if (uNeckK > 0.0) {
        float2 nh = float2(uNeck.z - uNeck.x, uNeck.w - uNeck.y) * 0.5;
        float dn = sdRR(p - uNeck.xy - nh, max(nh, float2(0.5)), min(nh.x, 11.4 * uDp));
        float2 ch = (uCard.zw - uCard.xy) * 0.5;
        float dc = sdRR(p - uCard.xy - ch, ch, uCardRad);
        d = smin(d, dn, 26.7 * uDp * uNeckK);
        d = smin(d, dc, 19.0 * uDp * uNeckK);
    }
    return d;
}

half4 main(float2 p) {
    float d = sdAll(p);
    float cov = 1.0 - smoothstep(-0.5, 0.5, d);
    if (cov <= 0.0) return half4(0.0);
    float inside = -d;
    float2 n = float2(0.0, 0.0);
    if (inside < 40.0 * uDp) {
        float e = 0.76 * uDp;
        n = float2(sdAll(p + float2(e, 0.0)) - sdAll(p - float2(e, 0.0)), sdAll(p + float2(0.0, e)) - sdAll(p - float2(0.0, e)));
        n = n / max(length(n), 1e-5);
    }
    float y = clamp((p.y - uBlob.y) / max(uMenuH, 1.0), 0.0, 1.0);
    float3 col = float3(0.08, 0.092, 0.09) + uTint * 0.025 + float3(0.03) * (1.0 - y);
    // A lit top edge, a quiet hairline elsewhere, a bright meniscus along the front while it pours.
    float rimAll = 1.0 - smoothstep(0.0, 1.6, inside);
    float topLit = (1.0 - smoothstep(0.0, uRad.x * 1.4, p.y - uBlob.y)) * step(n.y, 0.0);
    float lead = max(n.y, 0.0) * smoothstep(uBlob.w - 34.0 * uDp, uBlob.w, p.y);
    col += rimAll * (0.05 + 0.32 * topLit);
    col += (1.0 - smoothstep(0.0, 3.4 * uDp, inside)) * lead * 0.22 * uFlow;
    col -= smoothstep(2.3 * uDp, 6.1 * uDp, inside) * (1.0 - smoothstep(6.1 * uDp, 13.0 * uDp, inside)) * lead * 0.05 * uFlow;
    // The rim of thick glass catches a little more light than its middle.
    col += (1.0 - smoothstep(0.0, 13.0 * uDp, inside)) * 0.02;
    col = clamp(col, 0.0, 1.0);
    float a = 0.60 * cov;
    return half4(half3(col * cov), half(a));
}
"""
