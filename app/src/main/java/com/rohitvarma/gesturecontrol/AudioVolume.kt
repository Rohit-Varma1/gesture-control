package com.rohitvarma.gesturecontrol

import android.media.AudioManager
import android.os.Build

internal fun normalizedVolumeLevel(current: Int, minimum: Int, maximum: Int): Float {
    val safeMaximum = maximum.coerceAtLeast(minimum)
    val range = safeMaximum - minimum
    if (range == 0) return 0f
    return ((current.coerceIn(minimum, safeMaximum) - minimum).toFloat() / range)
        .coerceIn(0f, 1f)
}

internal fun volumeIndexForLevel(level: Float, minimum: Int, maximum: Int): Int {
    val safeMaximum = maximum.coerceAtLeast(minimum)
    val range = safeMaximum - minimum
    return (minimum + level.coerceIn(0f, 1f) * range)
        .toInt()
        .coerceIn(minimum, safeMaximum)
}

internal fun AudioManager.normalizedStreamVolume(streamType: Int): Float {
    val minimum = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        getStreamMinVolume(streamType)
    } else {
        0
    }
    return normalizedVolumeLevel(
        current = getStreamVolume(streamType),
        minimum = minimum,
        maximum = getStreamMaxVolume(streamType),
    )
}

internal fun AudioManager.setNormalizedStreamVolume(streamType: Int, level: Float) {
    val minimum = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        getStreamMinVolume(streamType)
    } else {
        0
    }
    setStreamVolume(
        streamType,
        volumeIndexForLevel(
            level = level,
            minimum = minimum,
            maximum = getStreamMaxVolume(streamType),
        ),
        0,
    )
}
