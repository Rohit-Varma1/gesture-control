package com.rohitvarma.gesturecontrol

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Liquid capsule (draft "capsule", 2026-10-27): the app's name swells into a bead of clear
 * liquid glass, a neck pours down out of it and fills a tall glass capsule of actions under the
 * card, then pinches off; the bead stays on the card at rest. Closing drains the capsule back up
 * the neck into the name. One AGSL signed-distance body (bead, neck and capsule smooth-unioned):
 * a thick lit rim, a top-left highlight, an inner shadow on the far wall and a hint of the app's
 * colour, over Visual Recents sunk and blurred behind it. The header and rows are real Compose,
 * shown through the glass as it fills. Timings and sizes are the draft's (its screen pixels on a
 * 2.625 density phone; everything here scales them to dp).
 */

private const val OPEN_MS = 430f
private const val CLOSE_MS = 280f

/** Draft pixels per dp. */
private const val DRAFT_PX_PER_DP = 2.625f

// The capsule's inside, in draft px (divided into dp where used).
private const val CAP_W_PX = 761f
private const val CAP_R_PX = 118f
private const val CAP_GAP_PX = 30f // card bottom to capsule top
private const val PAD_PX = 34f
private const val HEAD_PX = 130f
private const val ROW_PX = 158f
private const val ICON_X_PX = 112f
private const val ICON_Y_PX = 96f
private const val ICON_PX = 88f
private const val NAME_X_PX = 186f
private const val DISC_X_PX = 112f
private const val DISC_PX = 108f
private const val LABEL_X_PX = 204f
private const val LINE_INSET_PX = 56f
private const val SEPARATOR_X_PX = 182f

private fun px(draft: Float): androidx.compose.ui.unit.Dp = (draft / DRAFT_PX_PER_DP).dp

private val EaseEmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val EaseStandard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val EaseAccelerate = CubicBezierEasing(0.3f, 0f, 1f, 1f)
private val EaseDecelerate = CubicBezierEasing(0f, 0f, 0f, 1f)
private val EaseInOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
private fun progress(t: Float, start: Float, duration: Float) = clamp01((t - start) / duration)
private fun smooth(a: Float, b: Float, x: Float): Float {
    val t = clamp01((x - a) / (b - a))
    return t * t * (3f - 2f * t)
}

/** A damped spring from 0 to 1 after [ms] (stiffness [k], damping ratio [z]), in closed form. */
private fun spring(ms: Float, k: Float, z: Float): Float {
    val t = max(0f, ms) / 1000f
    val w = sqrt(k)
    if (z < 1f) {
        val wd = w * sqrt(1f - z * z)
        return 1f - exp(-z * w * t) * (cos(wd * t) + (z * w / wd) * sin(wd * t))
    }
    return 1f - exp(-w * t) * (1f + w * t)
}

/** A spring that lands exactly on 1 by [end], blending out the last of its ringing from [blendFrom]. */
private fun landed(t: Float, start: Float, k: Float, z: Float, blendFrom: Float, end: Float): Float {
    if (t <= start) return 0f
    val s = spring(t - start, k, z)
    val w = smooth(blendFrom, end, t)
    return s * (1f - w) + w
}

/** Where everything sits, worked out once per layout: the bead's start and rest, the capsule's rest. */
private class CapsulePlan(
    val startCx: Float, val startHx: Float, val startHy: Float, val startR: Float,
    val restCx: Float, val restHx: Float, val restHy: Float, val restR: Float,
    val beadCy: Float,
    /** The capsule at rest: centre x, top, size, corner. */
    val capCx: Float, val capTop: Float, val capW: Float, val capH: Float, val capR: Float,
    /** True when the capsule hangs below the bead; false when there was no room and it sits above. */
    val down: Boolean,
    /** Device px per draft px. */
    val s: Float,
    /** True when the bead lies over a card's name row, which is then redrawn sharp inside it. */
    val overName: Boolean,
    val label: Rect,
) {
    val capBottom get() = capTop + capH
    /** The capsule's edge the neck pours into. */
    val capEdge get() = if (down) capTop else capBottom
    val dir get() = if (down) 1f else -1f
}

/** One frame of the body, reused every frame (nothing allocated while it plays). */
private class CapsuleFrame {
    var pcx = 0f; var pcy = 0f; var phx = 0f; var phy = 0f; var pr = 0f
    var glass = 0f
    var ax = 0f; var ay = 0f; var bx = 0f; var by = 0f; var neckR = 0f; var pinch = 0f
    var hasCap = false; var ccx = 0f; var ccy = 0f; var chx = 0f; var chy = 0f
    var menu = 0f; var rows = 0f

    fun open(t: Float, plan: CapsulePlan, bounce: Float, liquid: Float) {
        val s = plan.s
        if (t >= OPEN_MS) {
            rest(plan)
            return
        }
        fun z(damping: Float) = if (bounce <= 1f) 1f + (damping - 1f) * bounce else damping - damping * 0.4f * (bounce - 1f)
        // 1. The name swells into a bead, with a little overshoot.
        val a = landed(t, 0f, 520f, z(0.62f).coerceIn(0.25f, 1f), 230f, 340f)
        pcx = lerp(plan.startCx, plan.restCx, a)
        pcy = plan.beadCy
        phx = lerp(plan.startHx, plan.restHx, a)
        phy = lerp(plan.startHy, plan.restHy, a)
        pr = lerp(plan.startR, plan.restR, a)
        glass = EaseDecelerate.transform(progress(t, 0f, 120f))
        // 2. It pours down a neck.
        val e = EaseEmphasizedDecelerate.transform(progress(t, 20f, 150f))
        ax = pcx
        ay = pcy + plan.dir * phy * 0.4f
        bx = lerp(ax, plan.capCx, e)
        by = lerp(ay, plan.capEdge + plan.dir * 34f * s, e)
        neckR = 30f * s * liquid * smooth(30f, 90f, t) * (1f - smooth(250f, 340f, t))
        pinch = 0.25f + 0.75f * smooth(190f, 320f, t)
        // 3. The capsule fills from the neck's tip, overshoots and settles.
        val gw = landed(t, 60f, 300f, z(0.68f).coerceIn(0.25f, 1f), 320f, 430f)
        val gh = landed(t, 70f, 280f, z(0.66f).coerceIn(0.25f, 1f), 330f, 430f)
        val cw = lerp(90f * s, plan.capW, gw)
        val ch = lerp(80f * s, plan.capH, gh)
        hasCap = t >= 60f
        ccx = bx
        // The body rides on the neck's tip until the tip arrives, so it is one pour, not a drip.
        ccy = if (plan.down) min(plan.capTop, by - 40f * s) + ch / 2f else max(plan.capBottom, by + 40f * s) - ch / 2f
        chx = cw / 2f
        chy = ch / 2f
        menu = EaseStandard.transform(progress(t, 0f, 320f))
        rows = smooth(0.5f, 0.85f, gw)
    }

    fun close(t: Float, plan: CapsulePlan, liquid: Float) {
        val s = plan.s
        val dr = EaseAccelerate.transform(progress(t, 0f, 170f)) // the capsule drains up
        val sw = EaseAccelerate.transform(progress(t, 30f, 170f))
        val up = EaseInOut.transform(progress(t, 120f, 110f)) // the last of it goes up the neck
        val ch = lerp(plan.capH, 60f * s, dr) * (1f - up)
        val cw = lerp(plan.capW, 66f * s, sw) * (1f - up)
        val pb = EaseStandard.transform(progress(t, 150f, 110f)) // the bead shrinks back into the name
        pcx = lerp(plan.restCx, plan.startCx, pb)
        pcy = plan.beadCy
        phx = lerp(plan.restHx, plan.startHx, pb)
        phy = lerp(plan.restHy, plan.startHy, pb)
        pr = lerp(plan.restR, plan.startR, pb)
        glass = 1f - EaseAccelerate.transform(progress(t, 170f, 90f))
        ax = pcx
        ay = pcy + plan.dir * phy * 0.4f
        bx = lerp(plan.capCx, ax, up)
        by = lerp(plan.capEdge + plan.dir * 30f * s, ay, up)
        neckR = 28f * s * liquid * smooth(0f, 50f, t) * (1f - smooth(170f, 230f, t))
        pinch = 0.15f
        hasCap = ch >= 2f
        ccx = lerp(plan.capCx, ax, up)
        val edge = lerp(plan.capEdge, ay, up)
        ccy = if (plan.down) edge + ch / 2f else edge - ch / 2f
        chx = cw / 2f
        chy = ch / 2f
        menu = 1f - EaseStandard.transform(progress(t, 40f, 220f))
        rows = 1f - progress(t, 30f, 110f)
    }

    fun rest(plan: CapsulePlan) {
        pcx = plan.restCx; pcy = plan.beadCy; phx = plan.restHx; phy = plan.restHy; pr = plan.restR
        glass = 1f
        ax = pcx; ay = pcy; bx = pcx; by = pcy; neckR = 0f; pinch = 1f
        hasCap = true
        ccx = plan.capCx; ccy = plan.capTop + plan.capH / 2f; chx = plan.capW / 2f; chy = plan.capH / 2f
        menu = 1f; rows = 1f
    }
}

private fun planCapsule(
    width: Float,
    height: Float,
    card: Rect?,
    label: Rect?,
    actionCount: Int,
    density: Density,
): CapsulePlan = with(density) {
    val s = density.density / DRAFT_PX_PER_DP
    val margin = 16.dp.toPx()
    // A name row is short and wide; in Quick Apps the "label" is the whole tile.
    val overName = label != null && label != card && label.height < 60.dp.toPx() && label.width > label.height * 1.6f
    val restHy = 46f * s
    val bead: Rect = when {
        overName -> label!!
        label != null -> label
        card != null -> Rect(card.left, card.top - restHy, card.right, card.top + restHy)
        else -> Rect(width / 2f - 54.dp.toPx(), height * 0.3f - restHy, width / 2f + 54.dp.toPx(), height * 0.3f + restHy)
    }
    val beadCy = bead.center.y
    // The draft's bead runs from 4 dp inside the card's left edge to 6.5 dp inside its right.
    val restLeft = bead.left + 11f * s - if (overName) 0f else 4.dp.toPx()
    val restRight = bead.right - 17f * s + if (overName) 0f else 4.dp.toPx()
    val restHx = max((restRight - restLeft) / 2f, restHy)
    val restCx = (restLeft + restRight) / 2f
    val restHyNow = if (overName) restHy else max(restHy, bead.height / 2f + 4.dp.toPx())
    // It starts as the name itself: past the 24 dp icon, a thin pill.
    val startLeft = if (overName) bead.left + 33.dp.toPx() else bead.center.x - bead.width * 0.3f
    val startRight = if (overName) bead.right - 4.dp.toPx() else bead.center.x + bead.width * 0.3f
    val startHx = max((startRight - startLeft) / 2f, 12f * s)
    val startHy = 24f * s
    val capW = min(CAP_W_PX * s, width - margin * 2f)
    val capH = (PAD_PX * 2f + HEAD_PX + ROW_PX * actionCount) * s
    val anchor = card ?: bead
    val wantCx = anchor.center.x
    val capCx = wantCx.coerceIn(margin + capW / 2f, max(margin + capW / 2f, width - margin - capW / 2f))
    val top = 44.dp.toPx()
    val bottom = height - 24.dp.toPx()
    val below = anchor.bottom + CAP_GAP_PX * s
    val above = min(anchor.top, bead.top) - CAP_GAP_PX * s - capH
    val down: Boolean
    val capTop: Float
    if (below + capH <= bottom) {
        down = true; capTop = below
    } else if (above >= top) {
        down = false; capTop = above
    } else {
        capTop = (bottom - capH).coerceAtLeast(top)
        down = capTop + capH / 2f >= beadCy
    }
    CapsulePlan(
        startCx = (startLeft + startRight) / 2f, startHx = startHx, startHy = startHy, startR = startHy,
        restCx = restCx, restHx = restHx, restHy = restHyNow, restR = restHyNow,
        beadCy = beadCy,
        capCx = capCx, capTop = capTop, capW = capW, capH = capH, capR = CAP_R_PX * s,
        down = down, s = s, overName = overName, label = bead,
    )
}

@Composable
internal fun LiquidCapsuleActions(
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
    // Draft milliseconds along the opening and the closing.
    val openT = remember { Animatable(0f) }
    val closeT = remember { Animatable(CLOSE_MS) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            if (closing) {
                // Reopened mid-close: pick the opening up about as far along as the close had left it.
                val left = 1f - closeT.value / CLOSE_MS
                closeT.snapTo(CLOSE_MS)
                openT.snapTo(OPEN_MS * 0.5f * left)
                closing = false
            }
            val remaining = (OPEN_MS - openT.value).coerceAtLeast(0f)
            openT.animateTo(OPEN_MS, tween(tuning.millis(remaining.roundToInt()).toInt(), easing = LinearEasing))
        } else {
            if (closing || openT.value <= 0f) return@LaunchedEffect
            if (openT.value < OPEN_MS * 0.85f) {
                // Still pouring: pour it back the way it came.
                openT.animateTo(0f, tween(tuning.millis(openT.value.roundToInt()).toInt(), easing = LinearEasing))
            } else {
                closeT.snapTo(0f)
                closing = true
                openT.snapTo(0f)
                closeT.animateTo(CLOSE_MS, tween(tuning.millis(CLOSE_MS.toInt()).toInt(), easing = LinearEasing))
            }
        }
    }
    val running = visible || (if (closing) closeT.value < CLOSE_MS else openT.value > 0f)
    val frame = remember { CapsuleFrame() }
    LinkBackdrop(backdrop, 0.7f) {
        if (closing) {
            1f - EaseStandard.transform(progress(closeT.value, 40f, 220f))
        } else {
            EaseStandard.transform(progress(openT.value, 0f, 320f))
        }
    }
    if (!running) return

    val density = LocalDensity.current
    val bounce = tuning.fraction(AppActionsParam.BOUNCE)
    val liquid = tuning.fraction(AppActionsParam.LIQUID_CAPSULE_LIQUID)
    val tintAmount = 0.10f * tuning.fraction(AppActionsParam.LIQUID_CAPSULE_TINT)
    val band = tuning.fraction(AppActionsParam.GLOW)
    val tint = remember(icon) { dominantIconColor(icon) }
    val program = rememberCapsuleProgram()
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val clip = remember { android.graphics.Path() }
    val fallbackPath = remember { android.graphics.Path() }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = constraints.maxWidth.toFloat()
            val height = constraints.maxHeight.toFloat()
            val plan = remember(width, height, sourceCard, sourceLabel, actions.size, density) {
                planCapsule(width, height, sourceCard, sourceLabel, actions.size, density)
            }
            // Works out this frame from the timelines. Every draw and layer block below calls it
            // itself, so each reads the animation's state where it draws: those blocks capture only
            // objects that never change, so Compose keeps them and would otherwise never redraw
            // them (on the Pixel the rows' layer stayed at its first frame's alpha of 0).
            val sync = {
                if (closing) frame.close(closeT.value, plan, liquid) else frame.open(openT.value, plan, bounce, liquid)
            }
            sync()
            val s = plan.s
            val f = frame

            ActionsScrim(f.menu, 0.36f, visible, onDismiss)

            // The name, redrawn sharp under the bead's clear glass (Recents behind is blurred), a
            // touch magnified as the lens forms.
            if (plan.overName) {
                val lab = plan.label
                Row(
                    Modifier
                        .offset { IntOffset(lab.left.roundToInt(), lab.top.roundToInt()) }
                        .requiredSize(lab.width.toDp(density), lab.height.toDp(density))
                        .graphicsLayer {
                            sync()
                            alpha = f.menu
                            val lens = 1f + 0.05f * f.glass
                            scaleX = lens
                            scaleY = lens
                            transformOrigin = TransformOrigin(
                                ((f.pcx - lab.left) / lab.width).coerceIn(0f, 1f),
                                ((f.pcy - lab.top) / lab.height).coerceIn(0f, 1f),
                            )
                        }
                        .clip(RoundedCornerShape(12.dp))
                        .then(if (visible && interactive && onOpen != null) Modifier.tap(onClick = onOpen) else Modifier)
                        .padding(horizontal = 2.dp),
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
            }

            Canvas(Modifier.fillMaxSize()) {
                sync()
                if (program != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    drawCapsuleProgram(program, paint, f, plan, tint, tintAmount, band, liquid)
                } else {
                    drawCapsuleFallback(fallbackPath, paint, f, plan, tint, tintAmount, band)
                }
            }

            // The capsule's inside: real rows at their resting places, shown only where the glass
            // has filled (clipped to the body as it grows, a little in from its rim).
            val capLeft = plan.capCx - plan.capW / 2f
            val capWidthDp = plan.capW.toDp(density)
            val capHeightDp = plan.capH.toDp(density)
            Box(
                Modifier
                    .offset { IntOffset(capLeft.roundToInt(), plan.capTop.roundToInt()) }
                    .requiredSize(capWidthDp, capHeightDp)
                    .drawWithContent {
                        sync()
                        if (!f.hasCap || f.rows <= 0.004f) return@drawWithContent
                        val inset = 5.dp.toPx()
                        val l = f.ccx - f.chx + inset - capLeft
                        val t = f.ccy - f.chy + inset - plan.capTop
                        val r = f.ccx + f.chx - inset - capLeft
                        val b = f.ccy + f.chy - inset - plan.capTop
                        if (r <= l || b <= t) return@drawWithContent
                        val corner = max(0f, min(plan.capR, min(f.chx, f.chy)) - inset)
                        clip.reset()
                        clip.addRoundRect(l, t, r, b, corner, corner, android.graphics.Path.Direction.CW)
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.save()
                            canvas.nativeCanvas.clipPath(clip)
                        }
                        drawContent()
                        drawIntoCanvas { it.nativeCanvas.restore() }
                    }
                    .graphicsLayer {
                        sync()
                        alpha = f.rows
                    }
                    .then(if (visible && interactive) Modifier.tap(ripple = false) {} else Modifier),
            ) {
                CapsuleInside(plan, icon, label, actions, tint, enabled = visible && interactive && f.rows > 0.85f, onOpen)
            }
        }
    }
}

@Composable
private fun CapsuleInside(
    plan: CapsulePlan,
    icon: ImageBitmap?,
    label: String,
    actions: List<RecentAppActionItem>,
    tint: Color,
    enabled: Boolean,
    onOpen: (() -> Unit)?,
) {
    val density = LocalDensity.current
    val capW = plan.capW.toDp(density)
    val textShadow = with(density) { Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, (2f / DRAFT_PX_PER_DP).dp.toPx()), (8f / DRAFT_PX_PER_DP).dp.toPx()) }
    val discInner = remember(tint) { lerp(Color.Black, tint, 0.36f).copy(alpha = 0.96f) }
    val discOuter = remember(tint) { lerp(Color.Black, tint, 0.15f).copy(alpha = 0.96f) }
    val discRing = remember(tint) { lerp(tint, Color.White, 0.25f).copy(alpha = 0.30f) }
    val dangerInner = Color(0xF55C2222)
    val dangerOuter = Color(0xF5301012)
    val dangerRing = Color(0x4DFF8C82)
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val inset = px(LINE_INSET_PX).toPx()
                val line = (2f / DRAFT_PX_PER_DP).dp.toPx()
                val headY = px(PAD_PX + HEAD_PX).toPx()
                drawRect(Color.White.copy(alpha = 0.14f), Offset(inset, headY - line / 2f), androidx.compose.ui.geometry.Size(size.width - inset * 2f, line))
                val sepLeft = px(SEPARATOR_X_PX).toPx()
                for (i in 1 until actions.size) {
                    val y = px(PAD_PX + HEAD_PX + ROW_PX * i).toPx()
                    drawRect(Color.White.copy(alpha = 0.075f), Offset(sepLeft, y - line / 2f), androidx.compose.ui.geometry.Size(size.width - sepLeft - inset, line))
                }
            },
    ) {
        // Header: the icon and the name; a tap opens the app.
        Row(
            Modifier
                .offset(y = px(PAD_PX))
                .requiredSize(capW, px(HEAD_PX))
                .clip(RoundedCornerShape(px(HEAD_PX) / 2))
                .then(if (enabled && onOpen != null) Modifier.tap(onClick = onOpen) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(px(ICON_X_PX - ICON_PX / 2f)))
            Box(Modifier.size(px(ICON_PX))) { AppIcon(icon, px(ICON_PX)) }
            Spacer(Modifier.width(px(NAME_X_PX - ICON_X_PX - ICON_PX / 2f)))
            Text(
                label,
                modifier = Modifier.padding(end = 16.dp),
                color = Color.White,
                style = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, shadow = textShadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        actions.forEachIndexed { index, action ->
            val danger = action.kind == RecentAppActionKind.FORCE_STOP
            Row(
                Modifier
                    .offset(y = px(PAD_PX + HEAD_PX + ROW_PX * index))
                    .padding(horizontal = 6.dp)
                    .requiredSize(capW - 12.dp, px(ROW_PX))
                    .clip(RoundedCornerShape(22.dp))
                    .then(if (enabled) Modifier.tap(onClick = action.onClick) else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.width(px(DISC_X_PX - DISC_PX / 2f) - 6.dp))
                Box(
                    Modifier
                        .size(px(DISC_PX))
                        .drawBehind {
                            val r = size.minDimension / 2f
                            val c = Offset(size.width / 2f, size.height / 2f)
                            drawCircle(Color.Black.copy(alpha = 0.22f), r, c + Offset(0f, 1.2.dp.toPx()))
                            drawCircle(
                                Brush.radialGradient(
                                    listOf(if (danger) dangerInner else discInner, if (danger) dangerOuter else discOuter),
                                    c + Offset(-r * 0.26f, -r * 0.33f),
                                    r * 1.04f,
                                ),
                                r,
                                c,
                            )
                            drawCircle(if (danger) dangerRing else discRing, r - 0.4.dp.toPx(), c, style = Stroke(0.76.dp.toPx()))
                        },
                    contentAlignment = Alignment.Center,
                ) { ActionGlyph(action, 19.dp) }
                Spacer(Modifier.width(px(LABEL_X_PX - DISC_X_PX - DISC_PX / 2f)))
                Text(
                    action.title,
                    modifier = Modifier.padding(end = 12.dp),
                    color = if (danger) RecentsSoftRed else Color.White,
                    style = TextStyle(fontSize = 17.5.sp, fontWeight = FontWeight.Medium, shadow = textShadow),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun rememberCapsuleProgram(): RuntimeShader? = remember {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching { RuntimeShader(LIQUID_CAPSULE_ACTIONS_SKSL) }.getOrNull() else null
}

/** The body's bounds plus room for its shadow, so the program only runs where it can draw. */
private inline fun bodyBounds(f: CapsuleFrame, room: Float, block: (Float, Float, Float, Float) -> Unit) {
    var l = min(f.pcx - f.phx, min(f.ax, f.bx) - f.neckR)
    var t = min(f.pcy - f.phy, min(f.ay, f.by) - f.neckR)
    var r = max(f.pcx + f.phx, max(f.ax, f.bx) + f.neckR)
    var b = max(f.pcy + f.phy, max(f.ay, f.by) + f.neckR)
    if (f.hasCap) {
        l = min(l, f.ccx - f.chx); t = min(t, f.ccy - f.chy)
        r = max(r, f.ccx + f.chx); b = max(b, f.ccy + f.chy)
    }
    block(l - room, t - room, r + room, b + room)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawCapsuleProgram(
    program: RuntimeShader,
    paint: android.graphics.Paint,
    f: CapsuleFrame,
    plan: CapsulePlan,
    tint: Color,
    tintAmount: Float,
    band: Float,
    liquid: Float,
) {
    if (f.glass <= 0.002f && !f.hasCap) return
    val s = plan.s
    program.setFloatUniform("uPillC", f.pcx, f.pcy)
    program.setFloatUniform("uPillH", f.phx, f.phy)
    program.setFloatUniform("uPillR", f.pr)
    program.setFloatUniform("uNeckA", f.ax, f.ay)
    program.setFloatUniform("uNeckB", f.bx, f.by)
    program.setFloatUniform("uNeckR", f.neckR)
    program.setFloatUniform("uPinch", f.pinch)
    program.setFloatUniform("uCapC", f.ccx, f.ccy)
    program.setFloatUniform("uCapH", if (f.hasCap) f.chx else 0f, if (f.hasCap) f.chy else 0f)
    program.setFloatUniform("uCapR", plan.capR)
    program.setFloatUniform("uGlass", f.glass.coerceIn(0f, 1f))
    program.setFloatUniform("uK", max(1f, 58f * s * liquid.coerceAtMost(1.6f)))
    program.setFloatUniform("uS", s)
    program.setFloatUniform("uTint", tint.red, tint.green, tint.blue)
    program.setFloatUniform("uTintAmt", tintAmount)
    program.setFloatUniform("uBand", band)
    paint.shader = program
    bodyBounds(f, 80f * s) { l, t, r, b ->
        drawIntoCanvas { it.nativeCanvas.drawRect(max(0f, l), max(0f, t), min(size.width, r), min(size.height, b), paint) }
    }
}

/** Below Android 13: the bead, neck and capsule painted as one dark glass path with a lit rim. */
private fun DrawScope.drawCapsuleFallback(
    path: android.graphics.Path,
    paint: android.graphics.Paint,
    f: CapsuleFrame,
    plan: CapsulePlan,
    tint: Color,
    tintAmount: Float,
    band: Float,
) {
    if (f.glass <= 0.002f && !f.hasCap) return
    path.reset()
    path.addRoundRect(f.pcx - f.phx, f.pcy - f.phy, f.pcx + f.phx, f.pcy + f.phy, f.pr, f.pr, android.graphics.Path.Direction.CW)
    if (f.neckR > 0.5f) {
        val dx = f.bx - f.ax
        val dy = f.by - f.ay
        val len = sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
        val nx = -dy / len * f.neckR
        val ny = dx / len * f.neckR
        path.moveTo(f.ax + nx, f.ay + ny)
        path.lineTo(f.bx + nx, f.by + ny)
        path.lineTo(f.bx - nx, f.by - ny)
        path.lineTo(f.ax - nx, f.ay - ny)
        path.close()
    }
    if (f.hasCap) {
        val r = min(plan.capR, min(f.chx, f.chy))
        path.addRoundRect(f.ccx - f.chx, f.ccy - f.chy, f.ccx + f.chx, f.ccy + f.chy, r, r, android.graphics.Path.Direction.CW)
    }
    path.fillType = android.graphics.Path.FillType.WINDING
    val body = lerp(Color(0xFF0B0E10), tint.copy(alpha = 1f), tintAmount * 0.42f)
    paint.shader = null
    paint.style = android.graphics.Paint.Style.FILL
    paint.color = android.graphics.Color.argb((0.5f * f.glass * 255f).roundToInt().coerceIn(0, 255), (body.red * 255).roundToInt(), (body.green * 255).roundToInt(), (body.blue * 255).roundToInt())
    drawIntoCanvas { it.nativeCanvas.drawPath(path, paint) }
    paint.style = android.graphics.Paint.Style.STROKE
    paint.strokeWidth = 1.2f * density
    paint.color = android.graphics.Color.argb((0.28f * f.glass * band.coerceIn(0f, 2f).coerceAtLeast(0.4f) * 255f).roundToInt().coerceIn(0, 255), 255, 255, 255)
    drawIntoCanvas { it.nativeCanvas.drawPath(path, paint) }
    paint.style = android.graphics.Paint.Style.FILL
}

/**
 * The glass body. Coordinates are the canvas's pixels; sizes from the draft are scaled by uS
 * (device px per draft px). Output is premultiplied: a see-through tinted glass over the sunk,
 * blurred screen, its lit rim and highlights added as light, and a soft drop shadow below.
 */
private const val LIQUID_CAPSULE_ACTIONS_SKSL = """
uniform float2 uPillC;
uniform float2 uPillH;
uniform float uPillR;
uniform float2 uNeckA;
uniform float2 uNeckB;
uniform float uNeckR;
uniform float uPinch;
uniform float2 uCapC;
uniform float2 uCapH;
uniform float uCapR;
uniform float uGlass;
uniform float uK;
uniform float uS;
uniform float3 uTint;
uniform float uTintAmt;
uniform float uBand;

float sdRound(float2 p, float2 h, float r) {
    float2 q = abs(p) - h + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}
float neckSD(float2 p) {
    if (uNeckR <= 0.5) return 10000.0;
    float2 pa = p - uNeckA;
    float2 ba = uNeckB - uNeckA;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 0.001), 0.0, 1.0);
    float r = uNeckR * (1.0 - uPinch * sin(3.14159 * h));
    return length(pa - ba * h) - r;
}
float pillSD(float2 p) { return sdRound(p - uPillC, uPillH, min(uPillR, min(uPillH.x, uPillH.y))); }
float capSD(float2 p) {
    if (uCapH.y < 1.0) return 10000.0;
    return sdRound(p - uCapC, uCapH, min(uCapR, min(uCapH.x, uCapH.y)));
}
float scene(float2 p) { return smin(smin(pillSD(p), neckSD(p), uK), capSD(p), uK); }

half4 main(float2 p) {
    float s = uS;
    float d = scene(p);
    if (d > 90.0 * s) return half4(0.0);
    float aa = 0.8;
    float inside = 1.0 - smoothstep(-aa, aa, d);

    // A soft drop shadow under the glass.
    float ds = scene(p - float2(0.0, 22.0 * s));
    float shadow = 0.32 * uGlass * exp(-max(ds, 0.0) / (46.0 * s)) * (1.0 - inside) * smoothstep(-30.0 * s, 10.0 * s, ds);
    if (inside <= 0.0) return half4(0.0, 0.0, 0.0, shadow);

    float e = 5.0 * s;
    float2 n = float2(scene(p + float2(e, 0.0)) - scene(p - float2(e, 0.0)),
                      scene(p + float2(0.0, e)) - scene(p - float2(0.0, e)));
    float ln = length(n);
    n = ln > 0.0001 ? n / ln : float2(0.0, -1.0); // points outward
    float depth = max(-d, 0.0);

    // Clear lens over the name, frosted body in the capsule.
    float frost = smoothstep(-60.0 * s, 60.0 * s, pillSD(p) - capSD(p));
    float thick = mix(20.0, 72.0, frost) * s; // thick rim (thin on the small bead)
    float rim = 1.0 - smoothstep(0.0, thick, depth);
    rim *= rim;

    // The body: a deep smoked glass in the capsule, lighter and clearer through the thick rim;
    // nearly clear in the bead.
    float3 deep = float3(0.040, 0.050, 0.055);
    float3 edge = float3(0.115, 0.125, 0.135);
    float3 frosted = mix(deep, edge, rim * 0.85);
    float frostedA = mix(0.42, 0.24, rim * 0.85);
    float3 clearC = float3(0.85, 0.90, 0.95);
    float clearA = 0.035 + 0.07 * rim;
    float3 gc = mix(clearC, frosted, frost);
    float ga = mix(clearA, frostedA, frost);
    gc = mix(gc, uTint * 0.42, clamp(uTintAmt, 0.0, 0.3) * frost); // a hint of the app's colour
    ga *= uGlass;
    float3 pc = gc * ga;

    // An inner shadow on the far (bottom-right) wall.
    float wall = 1.0 - smoothstep(0.0, 34.0 * s, depth);
    float dk = 0.30 * wall * max(dot(n, normalize(float2(0.6, 1.0))), 0.0) * uGlass;
    pc *= 1.0 - dk;
    ga = ga + (1.0 - ga) * dk;

    // Light: a crisp highlight on the top-left lip, a faint one opposite, a sheen through the
    // rim, a hairline edge and a lit band all round the thick edge.
    float2 L = normalize(float2(-0.55, -1.0));
    float facing = max(dot(n, L), 0.0);
    float lip = 1.0 - smoothstep(1.5 * s, 9.0 * s, depth);
    float spec = pow(facing, 5.0) * lip;
    float spec2 = pow(max(dot(n, -L), 0.0), 6.0) * lip * 0.30;
    float sheen = pow(facing, 2.0) * rim * 0.10;
    float hair = 0.06 * (1.0 - smoothstep(0.0, 2.5 * s, depth));
    float bandL = (1.0 - smoothstep(0.0, 16.0 * s, depth)) * smoothstep(0.0, 3.0 * s, depth);
    float lit = bandL * (0.07 + 0.22 * facing) * mix(0.6, 1.0, frost) * uBand;
    float light = (spec * 0.85 + spec2 + sheen + hair + lit) * uGlass;
    pc += float3(light);
    ga = clamp(ga + light, 0.0, 1.0);
    pc = min(pc, float3(ga));

    float a = mix(shadow, ga, inside);
    float3 c = pc * inside;
    return half4(half3(c), half(a));
}
"""
