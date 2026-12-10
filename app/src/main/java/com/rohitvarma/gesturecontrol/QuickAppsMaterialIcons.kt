package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The pictures of the icons on the page showing, for a material whose program draws from them
 * ([QuickAppsMaterial.readsIcons], round 25): Candy gloss mirrors them in its clear coat, Clear
 * icons bends the screen inside each one's own outline, Deep pool casts their shadows and lets
 * the water climb their outlines. Four to a row in place order, each icon filling [FILL] of its
 * [CELL]-pixel cell (the rest is room for the blur), and a blurred copy at half the size.
 */
internal class MaterialIconAtlas private constructor(val sharp: Shader, val soft: Shader, private val key: Any) {
    companion object {
        const val CELL = 128
        const val SOFT_CELL = 64
        const val FILL = 0.72f
        private const val SOFT_BLUR_PX = 4

        // The last pictures made, shared by the panel and the Settings previews of the same icons.
        @Volatile private var last: MaterialIconAtlas? = null

        /** The atlas for [key], made from [pictures] (up to sixteen, in place order) unless it is the last one made. Any thread. */
        fun obtain(key: Any, pictures: () -> List<Bitmap?>): MaterialIconAtlas {
            last?.takeIf { it.key == key }?.let { return it }
            return make(pictures(), key).also { last = it }
        }

        private fun make(pictures: List<Bitmap?>, key: Any): MaterialIconAtlas {
            val sharp = Bitmap.createBitmap(CELL * 4, CELL * 4, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(sharp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val inset = CELL * (1f - FILL) / 2f
            pictures.take(16).forEachIndexed { index, picture ->
                val icon = picture?.let(::software) ?: return@forEachIndexed
                val left = index % 4 * CELL.toFloat()
                val top = index / 4 * CELL.toFloat()
                canvas.drawBitmap(icon, null, RectF(left + inset, top + inset, left + CELL - inset, top + CELL - inset), paint)
            }
            val small = Bitmap.createScaledBitmap(sharp, SOFT_CELL * 4, SOFT_CELL * 4, true)
            blurPremultiplied(small, SOFT_BLUR_PX)
            return MaterialIconAtlas(shaderOf(sharp), shaderOf(small), key)
        }

        private fun shaderOf(bitmap: Bitmap): Shader =
            BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
            }

        /**
         * A folder's picture for its place: the frosted plate the panel draws for it, with up to
         * four of its icons, as the Settings preview draws a folder.
         */
        fun folderPicture(minis: List<Bitmap>): Bitmap {
            val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            // Firmer than the panel's 18% plate: the bodies take its outline from this.
            paint.color = 0x80FFFFFF.toInt()
            canvas.drawRoundRect(RectF(1f, 1f, 95f, 95f), 34f, 34f, paint)
            paint.color = android.graphics.Color.WHITE
            minis.take(4).forEachIndexed { index, icon ->
                val left = 8f + index % 2 * 41f
                val top = 8f + index / 2 * 41f
                canvas.drawBitmap(software(icon), null, RectF(left, top, left + 39f, top + 39f), paint)
            }
            return bitmap
        }
    }
}

/** A copy that a software canvas can read: hardware bitmaps can't be drawn there. */
internal fun software(bitmap: Bitmap): Bitmap =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
        bitmap.copy(Bitmap.Config.ARGB_8888, false)
    } else bitmap

/** Blurs [bitmap] in place by three box passes of [radius] each way, colours weighted by cover. */
private fun blurPremultiplied(bitmap: Bitmap, radius: Int) {
    val w = bitmap.width
    val h = bitmap.height
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    val a = FloatArray(w * h)
    val r = FloatArray(w * h)
    val g = FloatArray(w * h)
    val b = FloatArray(w * h)
    for (i in pixels.indices) {
        val c = pixels[i]
        val alpha = (c ushr 24) / 255f
        a[i] = alpha
        r[i] = ((c shr 16) and 0xFF) / 255f * alpha
        g[i] = ((c shr 8) and 0xFF) / 255f * alpha
        b[i] = (c and 0xFF) / 255f * alpha
    }
    val scratch = FloatArray(max(w, h))
    repeat(3) {
        for (channel in arrayOf(a, r, g, b)) {
            boxPass(channel, w, h, radius, horizontal = true, scratch)
            boxPass(channel, w, h, radius, horizontal = false, scratch)
        }
    }
    for (i in pixels.indices) {
        val alpha = a[i].coerceIn(0f, 1f)
        if (alpha < 0.002f) {
            pixels[i] = 0
            continue
        }
        val red = (r[i] / alpha * 255f).roundToInt().coerceIn(0, 255)
        val green = (g[i] / alpha * 255f).roundToInt().coerceIn(0, 255)
        val blue = (b[i] / alpha * 255f).roundToInt().coerceIn(0, 255)
        pixels[i] = ((alpha * 255f).roundToInt() shl 24) or (red shl 16) or (green shl 8) or blue
    }
    bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
}

private fun boxPass(values: FloatArray, w: Int, h: Int, radius: Int, horizontal: Boolean, scratch: FloatArray) {
    val lines = if (horizontal) h else w
    val length = if (horizontal) w else h
    val span = 2 * radius + 1
    for (line in 0 until lines) {
        fun at(i: Int): Int = if (horizontal) line * w + i else i * w + line
        var sum = 0f
        for (i in -radius..radius) sum += values[at(i.coerceIn(0, length - 1))]
        for (i in 0 until length) {
            scratch[i] = sum / span
            sum += values[at((i + radius + 1).coerceAtMost(length - 1))] - values[at((i - radius).coerceAtLeast(0))]
        }
        for (i in 0 until length) values[at(i)] = scratch[i]
    }
}
