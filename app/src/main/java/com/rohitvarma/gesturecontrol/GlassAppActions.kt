package com.rohitvarma.gesturecontrol

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val GlassDeep = Color(0xFF151A28)
internal val GlassDeeper = Color(0xFF080A12)

/** Seconds since this look started moving; ticks only while [running], so a closed menu costs nothing. */
@Composable
internal fun rememberSeconds(running: Boolean): MutableFloatState {
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val base = seconds.floatValue
        val start = withFrameNanos { it }
        while (true) withFrameNanos { seconds.floatValue = base + (it - start) / 1_000_000_000f }
    }
    return seconds
}

/** Sinks the screen behind by [amount] (0 to 1) times [depth] and the Background blur dial. */
@Composable
internal fun LinkBackdrop(backdrop: ActionsBackdrop?, depth: Float, amount: () -> Float) {
    val tuning = LocalAppActionsTuning.current
    LaunchedEffect(backdrop, tuning) {
        snapshotFlow(amount).collect {
            backdrop?.floatValue = it.coerceIn(0f, 1f) * depth * tuning.fraction(AppActionsParam.BLUR)
        }
    }
    DisposableEffect(backdrop) {
        onDispose {
            backdrop?.floatValue = 0f
        }
    }
}

@Composable
internal fun ActionsScrim(shown: Float, base: Float, visible: Boolean, onDismiss: () -> Unit) {
    val darkness = LocalAppActionsTuning.current.fraction(AppActionsParam.DARKNESS)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = (base * shown * darkness).coerceIn(0f, 0.85f)))
            .then(if (visible) Modifier.tap(ripple = false, onClick = onDismiss) else Modifier),
    )
}

@Composable
internal fun ActionCaption(action: RecentAppActionItem, modifier: Modifier = Modifier, lower: Boolean? = null) {
    val danger = action.kind == RecentAppActionKind.FORCE_STOP
    Text(
        action.shortTitle,
        // In a crowded row (lower != null) a caption may run past its own slot; every second one sits a line lower.
        modifier = if (lower == null) modifier else modifier
            .wrapContentWidth(unbounded = true)
            .offset(y = if (lower) 15.dp else (-2).dp),
        color = if (danger) RecentsSoftRed else Color.White.copy(alpha = 0.88f),
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
    )
}

@Composable
internal fun ActionGlyph(action: RecentAppActionItem, size: Dp = 22.dp) {
    val danger = action.kind == RecentAppActionKind.FORCE_STOP
    Icon(
        action.kind.outlinedIcon(),
        contentDescription = null,
        tint = if (danger) Color(0xFFFFB4AB) else RecentsTextPrimary,
        modifier = Modifier.size(size),
    )
}

internal fun Float.toDp(density: androidx.compose.ui.unit.Density): Dp = with(density) { this@toDp.toDp() }

// ---------------------------------------------------------------------------------------------
// Glass balls, shared by Orb's ball and beads and Jelly's bubbles.
// ---------------------------------------------------------------------------------------------
