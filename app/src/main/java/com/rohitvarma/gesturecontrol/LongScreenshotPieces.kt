package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/** Small JPEGs of the strips for the live ribbon; a few dozen KB each, well under Binder's limit. */
internal object LongScreenshotPieces {
    fun encode(strip: Bitmap, width: Int): ByteArray? {
        if (width <= 0 || strip.width <= 0 || strip.height <= 0) return null
        val scale = width.toFloat() / strip.width
        val small = Bitmap.createScaledBitmap(strip, width, (strip.height * scale).roundToInt().coerceAtLeast(1), true)
        return ByteArrayOutputStream().use { out ->
            small.compress(Bitmap.CompressFormat.JPEG, 82, out)
            if (small !== strip) small.recycle()
            out.toByteArray()
        }
    }

    fun decode(bytes: ByteArray): Bitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}
