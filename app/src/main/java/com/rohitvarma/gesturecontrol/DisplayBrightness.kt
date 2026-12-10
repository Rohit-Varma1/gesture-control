package com.rohitvarma.gesturecontrol

import kotlin.math.ln
import kotlin.math.sqrt

private const val GAMMA_BREAKPOINT = 0.5f
private const val GAMMA_A = 0.17883277f
private const val GAMMA_B = 0.28466892f
private const val GAMMA_C = 0.5599107f
private const val LINEAR_SCALE = 12f

/** Converts the perceptual position used by Android brightness sliders to linear panel output. */
internal fun gammaSliderToLinearFraction(level: Float): Float {
    val slider = level.coerceIn(0f, 1f)
    val linearValue = if (slider <= GAMMA_BREAKPOINT) {
        val normalized = slider / GAMMA_BREAKPOINT
        normalized * normalized
    } else {
        Math.exp(((slider - GAMMA_C) / GAMMA_A).toDouble()).toFloat() + GAMMA_B
    }
    return (linearValue / LINEAR_SCALE).coerceIn(0f, 1f)
}

/** Inverse of [gammaSliderToLinearFraction], used to put the thumb back where the user left it. */
internal fun linearFractionToGammaSlider(level: Float): Float {
    val linearValue = level.coerceIn(0f, 1f) * LINEAR_SCALE
    val slider = if (linearValue <= 1f) {
        GAMMA_BREAKPOINT * sqrt(linearValue)
    } else {
        GAMMA_C + GAMMA_A * ln((linearValue - GAMMA_B).coerceAtLeast(0.0001f))
    }
    return slider.coerceIn(0f, 1f)
}

/** ColorOS multi-bit sliders already expose their raw brightness range linearly. */
internal fun rawBrightnessForSlider(level: Float, minimum: Int, maximum: Int): Float {
    val safeMaximum = maximum.coerceAtLeast(minimum + 1)
    return minimum + level.coerceIn(0f, 1f) * (safeMaximum - minimum)
}

internal fun sliderPercentageForRawBrightness(
    brightness: Float,
    minimum: Int,
    maximum: Int,
): Int {
    val safeMaximum = maximum.coerceAtLeast(minimum + 1)
    val sliderFraction = ((brightness - minimum) / (safeMaximum - minimum)).coerceIn(0f, 1f)
    return (sliderFraction * 100f).toInt().coerceIn(0, 100)
}
