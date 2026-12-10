package com.rohitvarma.gesturecontrol

import kotlin.math.abs

/**
 * Pure colour maths behind Wallpaper Glass, the panels' app glow, and the App feedback colour: picking an app's
 * signature colour from its icon pixels and a main and accent hue from the wallpaper.
 */
internal object ColorPick {
    private const val HUE_BUCKETS = 24
    private const val MIN_PIXEL_SATURATION = 0.28f
    private const val MIN_PIXEL_VALUE = 0.22f
    private const val MIN_WALLPAPER_SATURATION = 0.22f
    private const val MIN_WALLPAPER_VALUE = 0.15f
    private const val MIN_ACCENT_HUE_GAP = 35f
    private const val DEFAULT_ACCENT_HUE_SHIFT = 48f

    /** Hue, saturation, and value of [argb], as android.graphics.Color.colorToHSV reports them. */
    fun hsv(argb: Int): FloatArray {
        val r = (argb shr 16 and 0xFF) / 255f
        val g = (argb shr 8 and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val delta = max - minOf(r, g, b)
        val hue = when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * ((b - r) / delta + 2f)
            else -> 60f * ((r - g) / delta + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return floatArrayOf(hue, if (max == 0f) 0f else delta / max, max)
    }

    /** An opaque colour from hue (0..360), saturation, and value (0..1). */
    fun fromHsv(hue: Float, saturation: Float, value: Float): Int {
        val h = ((hue % 360f) + 360f) % 360f / 60f
        val c = value * saturation
        val x = c * (1f - abs(h % 2f - 1f))
        val (r, g, b) = when (h.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = value - c
        fun channel(v: Float) = ((v + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }

    /**
     * The most prominent vivid hue among [pixels], lifted to a bright, even tone that reads well
     * on dark glass, or null when too little of the image carries colour (grey, white, or black
     * icons such as X). [minWeight] is roughly how many fully vivid pixels that takes.
     */
    fun dominantVividColor(pixels: IntArray, minWeight: Float): Int? {
        val weights = FloatArray(HUE_BUCKETS)
        val hueSums = FloatArray(HUE_BUCKETS)
        val saturationSums = FloatArray(HUE_BUCKETS)
        for (pixel in pixels) {
            if ((pixel ushr 24) < 128) continue
            val (hue, saturation, value) = hsv(pixel)
            if (saturation < MIN_PIXEL_SATURATION || value < MIN_PIXEL_VALUE) continue
            val weight = saturation * value
            val bucket = (hue / (360f / HUE_BUCKETS)).toInt().coerceIn(0, HUE_BUCKETS - 1)
            weights[bucket] += weight
            hueSums[bucket] += hue * weight
            saturationSums[bucket] += saturation * weight
        }
        val best = weights.indices.maxByOrNull { weights[it] } ?: return null
        val weight = weights[best]
        if (weight < minWeight) return null
        return fromHsv(
            hueSums[best] / weight,
            (saturationSums[best] / weight).coerceIn(0.42f, 0.72f),
            0.93f,
        )
    }

    /** The wallpaper's main and accent hues, with the saturation each carries. */
    data class WallpaperHues(
        val mainHue: Float,
        val mainSaturation: Float,
        val accentHue: Float,
        val accentSaturation: Float,
    )

    /**
     * Picks the first of the wallpaper's colours (most prominent first) with real colour in it,
     * and an accent at least a little way round the colour wheel from it; a plain grey or black
     * wallpaper yields null. Without a distinct second colour the accent is a neighbouring hue.
     */
    fun wallpaperHues(candidates: List<Int>): WallpaperHues? {
        val colours = candidates.map(::hsv)
        val main = colours.firstOrNull {
            it[1] >= MIN_WALLPAPER_SATURATION && it[2] >= MIN_WALLPAPER_VALUE
        } ?: return null
        val second = colours.firstOrNull {
            it !== main && it[1] >= MIN_WALLPAPER_SATURATION &&
                hueDistance(it[0], main[0]) >= MIN_ACCENT_HUE_GAP
        }
        return WallpaperHues(
            mainHue = main[0],
            mainSaturation = main[1],
            accentHue = second?.get(0) ?: ((main[0] + DEFAULT_ACCENT_HUE_SHIFT) % 360f),
            accentSaturation = second?.get(1) ?: main[1],
        )
    }

    fun hueDistance(a: Float, b: Float): Float = abs(a - b).let { minOf(it, 360f - it) }
}
