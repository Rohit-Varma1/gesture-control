package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 0..1 from [from] to [to], clamped; for fading things in over part of an animation. */
internal fun Float.between(from: Float, to: Float): Float = ((this - from) / (to - from)).coerceIn(0f, 1f)

internal fun Rect.lerpTo(target: Rect, fraction: Float): Rect = Rect(
    lerp(left, target.left, fraction),
    lerp(top, target.top, fraction),
    lerp(right, target.right, fraction),
    lerp(bottom, target.bottom, fraction),
)

/**
 * A vivid colour from an app icon for glows and liquid: the most saturated hue family wins,
 * then it is lifted so dark or pastel icons still glow.
 */
internal fun dominantIconColor(icon: ImageBitmap?): Color {
    val fallback = Color(0xFF8AB4F8)
    if (icon == null) return fallback
    return runCatching {
        val source = icon.asAndroidBitmap().let {
            if (it.config == Bitmap.Config.HARDWARE) {
                it.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                it
            }
        }
        val small = Bitmap.createScaledBitmap(source, 24, 24, true)
        val pixels = IntArray(24 * 24)
        small.getPixels(pixels, 0, 24, 0, 0, 24, 24)
        pickVividColor(pixels)?.let(::Color) ?: fallback
    }.getOrDefault(fallback)
}

/** Groups opaque pixels into twelve hue bins weighted by saturation and brightness. */
internal fun pickVividColor(pixels: IntArray): Int? {
    val weights = FloatArray(12)
    val sums = Array(12) { FloatArray(3) }
    val hsv = FloatArray(3)
    for (pixel in pixels) {
        if (pixel ushr 24 < 200) continue
        android.graphics.Color.colorToHSV(pixel, hsv)
        val weight = hsv[1] * hsv[2]
        if (weight < 0.12f) continue
        val bin = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
        weights[bin] += weight
        sums[bin][0] += ((pixel shr 16) and 255) * weight
        sums[bin][1] += ((pixel shr 8) and 255) * weight
        sums[bin][2] += (pixel and 255) * weight
    }
    val best = weights.indices.maxByOrNull { weights[it] } ?: return null
    if (weights[best] < 1.5f) return null
    val color = android.graphics.Color.rgb(
        (sums[best][0] / weights[best]).roundToInt(),
        (sums[best][1] / weights[best]).roundToInt(),
        (sums[best][2] / weights[best]).roundToInt(),
    )
    android.graphics.Color.colorToHSV(color, hsv)
    hsv[1] = max(hsv[1], 0.55f)
    hsv[2] = max(hsv[2], 0.88f)
    return android.graphics.Color.HSVToColor(hsv)
}
