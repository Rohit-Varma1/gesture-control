package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.roundToInt

private const val SNAPSHOT_MAX_EDGE_PX = 480
private const val MAX_FALLBACK_BLUR_DP = 120f

internal data class TaskSwitcherBlurSize(val width: Int, val height: Int, val radius: Int)

internal fun taskSwitcherBlurSize(
    sourceWidth: Int,
    sourceHeight: Int,
    density: Float,
    strengthPercent: Int = GestureControlPreferences.DEFAULT_VISUAL_RECENTS_BATTERY_SAVER_BLUR_PERCENT,
): TaskSwitcherBlurSize {
    require(sourceWidth > 0 && sourceHeight > 0 && density.isFinite() && density > 0f)
    val scale = minOf(1f, SNAPSHOT_MAX_EDGE_PX.toFloat() / max(sourceWidth, sourceHeight))
    return TaskSwitcherBlurSize(
        width = (sourceWidth * scale).roundToInt().coerceAtLeast(1),
        height = (sourceHeight * scale).roundToInt().coerceAtLeast(1),
        radius = (MAX_FALLBACK_BLUR_DP * strengthPercent.coerceIn(0, 100) / 100f * density * scale)
            .roundToInt().coerceIn(0, SNAPSHOT_MAX_EDGE_PX),
    )
}

/**
 * A sharp, half-size copy of the background capture and the blur radius, in screen pixels, that
 * matches the pre-blurred snapshot. Visual Recents shrinks that blur to 0 as it closes, so the
 * screen behind comes into focus instead of a blurred picture fading into it.
 */
internal class TaskSwitcherFocusSnapshot(val bitmap: Bitmap, val blurRadiusPx: Float)

internal fun createTaskSwitcherFocusSnapshot(
    source: Bitmap,
    density: Float,
    strengthPercent: Int,
): TaskSwitcherFocusSnapshot {
    val half = Bitmap.createScaledBitmap(
        source,
        (source.width / 2).coerceAtLeast(1),
        (source.height / 2).coerceAtLeast(1),
        true,
    ).let { if (it === source) source.copy(Bitmap.Config.ARGB_8888, false) else it }
    return TaskSwitcherFocusSnapshot(
        bitmap = half,
        blurRadiusPx = MAX_FALLBACK_BLUR_DP * strengthPercent.coerceIn(0, 100) / 100f * density,
    )
}

/** Produces a small, opaque, already-blurred image; no runtime render effect is needed. */
internal fun createTaskSwitcherBlurredSnapshot(
    source: Bitmap,
    density: Float,
    strengthPercent: Int,
): Bitmap {
    val size = taskSwitcherBlurSize(source.width, source.height, density, strengthPercent)
    val scaled = Bitmap.createScaledBitmap(source, size.width, size.height, true)
    try {
        val pixels = IntArray(size.width * size.height)
        scaled.getPixels(pixels, 0, size.width, 0, 0, size.width, size.height)
        blurOpaqueSnapshotPixels(pixels, size.width, size.height, size.radius)
        return Bitmap.createBitmap(pixels, size.width, size.height, Bitmap.Config.ARGB_8888)
            .apply { setHasAlpha(false) }
    } finally {
        if (scaled !== source) scaled.recycle()
    }
}

/**
 * Keeps a crisp status-bar strip while the rest of the window stays end-to-end blurred. The
 * isolated SystemUI capture is transparent around the icons. Preserve that alpha so wallpaper
 * is never painted back over the blur. Legacy display crops still fade at the bottom edge.
 */
internal fun createTaskSwitcherStatusBarOverlay(
    source: Bitmap,
    featherFraction: Float = 0.36f,
    keyIcons: Boolean = false,
): Bitmap {
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val opaque = pixels.all { it ushr 24 == 255 }
    if (!(keyIcons && opaque && keyTaskSwitcherStatusBarIcons(pixels, width, height))) {
        prepareTaskSwitcherStatusBarPixels(pixels, width, height, featherFraction)
    }
    val overlay = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    overlay.setHasAlpha(true)
    return overlay
}

internal fun prepareTaskSwitcherStatusBarPixels(
    pixels: IntArray,
    width: Int,
    height: Int,
    featherFraction: Float,
) {
    require(width > 0 && height > 0 && pixels.size == width * height)
    require(featherFraction.isFinite() && featherFraction in 0f..1f)
    // SystemUI's isolated surface already has the right alpha, including antialiased icon edges.
    // Only old, fully opaque display crops need feathering to soften their wallpaper seam.
    if (pixels.any { it ushr 24 < 255 }) return
    val featherStart = (height * (1f - featherFraction)).toInt().coerceIn(0, (height - 1).coerceAtLeast(0))
    val featherSpan = (height - 1 - featherStart).coerceAtLeast(1)
    for (y in 0 until height) {
        val t = if (y <= featherStart) {
            1f
        } else {
            val u = (y - featherStart).toFloat() / featherSpan
            1f - u * u * (3f - 2f * u)
        }
        val rowStart = y * width
        for (x in 0 until width) {
            val index = rowStart + x
            val alpha = ((pixels[index] ushr 24) * t).toInt().coerceIn(0, 255)
            pixels[index] = (pixels[index] and 0x00FFFFFF) or (alpha shl 24)
        }
    }
}

/** Three separable box passes approximate a Gaussian, with clamped edges and bounded work. */
internal fun blurOpaqueSnapshotPixels(pixels: IntArray, width: Int, height: Int, radius: Int) {
    require(width > 0 && height > 0 && pixels.size == width * height)
    require(radius in 0..SNAPSHOT_MAX_EDGE_PX)
    // Composite transparent captures over black before filtering. Every output pixel must cover
    // the real launcher, including the edges, so its sharp icons cannot leak through the blur.
    for (index in pixels.indices) {
        val color = pixels[index]
        val alpha = color ushr 24
        val red = ((color ushr 16) and 255) * alpha / 255
        val green = ((color ushr 8) and 255) * alpha / 255
        val blue = (color and 255) * alpha / 255
        pixels[index] = (255 shl 24) or (red shl 16) or (green shl 8) or blue
    }
    if (radius == 0) return
    val scratch = IntArray(pixels.size)
    repeat(3) {
        boxBlurSnapshotPass(pixels, scratch, width, height, radius, horizontal = true)
        boxBlurSnapshotPass(scratch, pixels, width, height, radius, horizontal = false)
    }
}

private fun boxBlurSnapshotPass(
    source: IntArray,
    destination: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    horizontal: Boolean,
) {
    val lineLength = if (horizontal) width else height
    val lineCount = if (horizontal) height else width
    val stride = if (horizontal) 1 else width
    val divisor = radius * 2 + 1
    for (line in 0 until lineCount) {
        val start = if (horizontal) line * width else line
        var red = 0
        var green = 0
        var blue = 0
        for (offset in -radius..radius) {
            val color = source[start + offset.coerceIn(0, lineLength - 1) * stride]
            red += (color ushr 16) and 255
            green += (color ushr 8) and 255
            blue += color and 255
        }
        for (position in 0 until lineLength) {
            destination[start + position * stride] = (255 shl 24) or
                (((red + divisor / 2) / divisor) shl 16) or
                (((green + divisor / 2) / divisor) shl 8) or
                ((blue + divisor / 2) / divisor)
            val removed = source[start + (position - radius).coerceAtLeast(0) * stride]
            val added = source[start + (position + radius + 1).coerceAtMost(lineLength - 1) * stride]
            red += ((added ushr 16) and 255) - ((removed ushr 16) and 255)
            green += ((added ushr 8) and 255) - ((removed ushr 8) and 255)
            blue += (added and 255) - (removed and 255)
        }
    }
}

/**
 * Lifts the status icons out of a picture of the display's status-bar strip and keeps them in
 * white on a see-through ground, for Visual Recents over the Home wallpaper.
 *
 * Since the Pixel's October 2026 update (CD1A.261005.003) SystemUI's status-bar window can no
 * longer be captured by itself: the capture comes back the display's size and empty. The strip of
 * the display is all that is left, and drawn as it is it shows the app's own bar, a white band in
 * a light app (2026-10-21). The ground is read per column from the strip's top and bottom rows,
 * where no icon reaches (a running median over 41 columns keeps icons out of it), and blended down
 * the strip, so a plain bar, a gradient and the Home wallpaper are all keyed out. Specks smaller
 * than an icon's stroke (stars in a wallpaper) are dropped. Returns false, leaving [pixels] alone,
 * when the ground is too busy to key (a photo under the status bar).
 */
internal fun keyTaskSwitcherStatusBarIcons(pixels: IntArray, width: Int, height: Int): Boolean {
    require(width > 0 && height > 0 && pixels.size == width * height)
    if (height < 8) return false
    fun lum(color: Int): Float =
        (0.2126f * ((color ushr 16) and 255) + 0.7152f * ((color ushr 8) and 255) +
            0.0722f * (color and 255)) / 255f
    val band = max(2, height / 10)
    fun bandMean(fromRow: Int): FloatArray = FloatArray(width) { x ->
        var sum = 0f
        for (y in fromRow until fromRow + band) sum += lum(pixels[y * width + x])
        sum / band
    }
    fun runningMedian(values: FloatArray): FloatArray {
        val reach = 20
        val window = FloatArray(reach * 2 + 1)
        return FloatArray(width) { x ->
            val from = (x - reach).coerceAtLeast(0)
            val to = (x + reach).coerceAtMost(width - 1)
            val count = to - from + 1
            System.arraycopy(values, from, window, 0, count)
            window.sort(0, count)
            window[count / 2]
        }
    }
    val top = runningMedian(bandMean(0))
    val bottom = runningMedian(bandMean(height - band))
    fun ground(x: Int, y: Int): Float {
        val t = y.toFloat() / (height - 1)
        return top[x] * (1f - t) + bottom[x] * t
    }
    // A ground that does not follow the top and bottom rows is a picture, not a bar.
    var off = 0
    for (y in (0 until band) + (height - band until height)) {
        for (x in 0 until width) {
            if (kotlin.math.abs(lum(pixels[y * width + x]) - ground(x, y)) > 0.08f) off++
        }
    }
    if (off > 0.10f * band * 2 * width) return false
    // SystemUI draws white icons on a dark bar and dark ones on a light bar.
    val whiteInk = (top.average() + bottom.average()) / 2 < 0.5
    val ratio = FloatArray(width * height)
    var inked = 0
    for (y in 0 until height) {
        for (x in 0 until width) {
            val index = y * width + x
            val l = lum(pixels[index])
            val g = ground(x, y)
            val r = if (whiteInk) (l - g) / max(1f - g, 0.05f) else (g - l) / max(g, 0.05f)
            ratio[index] = r
            if (r > 0.15f) inked++
        }
    }
    // Dark icons are translucent black, so full ink is measured, not assumed.
    val full = if (inked > 20) {
        val strong = FloatArray(inked)
        var n = 0
        for (r in ratio) if (r > 0.15f) strong[n++] = r
        strong.sort()
        strong[((inked - 1) * 0.98f).toInt()]
    } else {
        1f
    }
    val span = max(full - 0.04f, 0.2f)
    val alpha = FloatArray(width * height) { ((ratio[it] - 0.04f) / span).coerceIn(0f, 1f) }
    // Keep only ink with enough ink around it (9 x 9): icon strokes, not wallpaper stars.
    val stride = width + 1
    val sums = IntArray(stride * (height + 1))
    for (y in 0 until height) {
        var row = 0
        for (x in 0 until width) {
            if (alpha[y * width + x] > 0.3f) row++
            sums[(y + 1) * stride + x + 1] = sums[y * stride + x + 1] + row
        }
    }
    for (y in 0 until height) {
        val y0 = (y - 4).coerceAtLeast(0)
        val y1 = (y + 5).coerceAtMost(height)
        for (x in 0 until width) {
            val index = y * width + x
            if (alpha[index] == 0f) {
                pixels[index] = 0x00FFFFFF
                continue
            }
            val x0 = (x - 4).coerceAtLeast(0)
            val x1 = (x + 5).coerceAtMost(width)
            val near = sums[y1 * stride + x1] - sums[y0 * stride + x1] -
                sums[y1 * stride + x0] + sums[y0 * stride + x0]
            val a = if (near < 14) 0 else (alpha[index] * 255f).roundToInt()
            pixels[index] = (a shl 24) or 0x00FFFFFF
        }
    }
    return true
}
