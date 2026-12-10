package com.rohitvarma.gesturecontrol

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Smooth gravity-sensor tilt (-1..1) for open app menus; costs nothing while closed or in Settings previews. */
@Stable
internal class AppMenuTiltState {
    var x by mutableFloatStateOf(0f)
    var y by mutableFloatStateOf(0f)
}

@Composable
internal fun rememberAppMenuTilt(running: Boolean): AppMenuTiltState {
    val preview = LocalPreviewOnly.current
    val context = LocalContext.current
    val state = remember { AppMenuTiltState() }
    val tilt = remember(context, preview) { if (preview) null else CardTilt(context) }

    DisposableEffect(running, tilt) {
        if (running) tilt?.start() else tilt?.stop()
        onDispose { tilt?.stop() }
    }

    LaunchedEffect(running, tilt) {
        if (!running || tilt == null) {
            state.x = 0f
            state.y = 0f
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos {
                tilt.advance(1f)
                state.x = tilt.x
                state.y = tilt.y
            }
        }
    }
    return state
}

@Composable
internal fun rememberMenuShader(source: String): RuntimeShader? = remember(source) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        runCatching { RuntimeShader(source) }
            .onFailure { android.util.Log.w("GestureTaskSwitcher", "App menu AGSL compile failed", it) }
            .getOrNull()
    } else {
        null
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun RuntimeShader.setColorUniform(name: String, color: Color) {
    setFloatUniform(name, color.red, color.green, color.blue)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun DrawScope.drawMenuShader(shader: RuntimeShader, paint: Paint, rect: Rect) {
    paint.shader = shader
    drawIntoCanvas { canvas ->
        canvas.nativeCanvas.drawRect(rect.left, rect.top, rect.right, rect.bottom, paint)
    }
}

internal fun RecentAppActionKind.shortCue(): String = when (this) {
    RecentAppActionKind.INFO -> "App settings"
    RecentAppActionKind.WINDOW -> "Float window"
    RecentAppActionKind.SPLIT -> "Side by side"
    RecentAppActionKind.FORCE_STOP -> "Close app"
    RecentAppActionKind.BATTERY -> "Battery use"
    RecentAppActionKind.UNUSED -> "Manage if unused"
    RecentAppActionKind.EDIT -> "Arrange apps"
    RecentAppActionKind.REMOVE -> "Take off panel"
}

@Composable
internal fun SculptedActionIconWell(
    action: RecentAppActionItem,
    wellSize: Dp,
    iconSize: Dp,
    jadeStyle: Boolean = false,
) {
    val danger = action.kind == RecentAppActionKind.FORCE_STOP
    val bg = when {
        danger -> Color(0xFFFF7070).copy(alpha = 0.20f)
        jadeStyle -> Color(0xFF82F0D0).copy(alpha = 0.14f)
        else -> Color.White.copy(alpha = 0.11f)
    }
    val border = when {
        danger -> Color(0xFFFFA8A0).copy(alpha = 0.54f)
        jadeStyle -> Color(0xFFB0F6E2).copy(alpha = 0.36f)
        else -> Color.White.copy(alpha = 0.24f)
    }
    val tint = when {
        danger -> Color(0xFFFFB2AA)
        jadeStyle -> Color(0xFFECFFF9)
        else -> Color(0xFFF4F8FF)
    }
    Box(
        Modifier
            .size(wellSize)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            action.kind.outlinedIcon(),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

internal fun menuSmoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}


