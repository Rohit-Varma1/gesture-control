package com.rohitvarma.gesturecontrol

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A captured long screenshot as plain pixels: a 16-byte header ("GCLS", width, height, 0) and
 * then every row as RGBA. The helper writes it without encoding anything, the editor reads any
 * band of rows from it at once, and only what is saved is turned into a PNG.
 */
internal object LongScreenshotRaw {
    private const val MAGIC = 0x53_4C_43_47 // "GCLS" little-endian
    private const val HEADER = 16

    class Info(val width: Int, val height: Int)

    fun writeHeader(out: OutputStream, width: Int, height: Int) {
        val header = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(MAGIC).putInt(width).putInt(height).putInt(0)
        out.write(header.array())
    }

    /** Writes [bitmap]'s rows (ARGB_8888, [width] wide) after the header. */
    fun writeRows(out: OutputStream, bitmap: Bitmap) {
        val buffer = ByteBuffer.allocate(bitmap.byteCount)
        bitmap.copyPixelsToBuffer(buffer)
        out.write(buffer.array(), 0, buffer.position())
    }

    fun info(file: File): Info? = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(HEADER)
            raf.readFully(header)
            val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            if (buffer.int != MAGIC) return null
            val width = buffer.int
            val height = buffer.int
            if (width <= 0 || height <= 0 || raf.length() < HEADER + width.toLong() * height * 4) return null
            Info(width, height)
        }
    }.getOrNull()

    /** Rows [top, top + count) at full size. */
    fun rows(file: File, info: Info, top: Int, count: Int): Bitmap {
        val from = top.coerceIn(0, info.height - 1)
        val rows = count.coerceAtMost(info.height - from).coerceAtLeast(1)
        val bytes = ByteArray(info.width * 4 * rows)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(HEADER + from.toLong() * info.width * 4)
            raf.readFully(bytes)
        }
        return Bitmap.createBitmap(info.width, rows, Bitmap.Config.ARGB_8888).apply {
            copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
        }
    }

    /** The whole picture shrunk so it is at most [maxHeight] rows tall, one row in every few read. */
    fun preview(file: File, info: Info, maxHeight: Int): Bitmap {
        val step = maxOf(1, (info.height + maxHeight - 1) / maxHeight)
        val outHeight = (info.height + step - 1) / step
        val outWidth = maxOf(1, info.width / step)
        val result = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        val row = ByteArray(info.width * 4)
        val pixels = IntArray(outWidth)
        RandomAccessFile(file, "r").use { raf ->
            for (y in 0 until outHeight) {
                raf.seek(HEADER + (y * step).toLong() * info.width * 4)
                raf.readFully(row)
                for (x in 0 until outWidth) {
                    val i = x * step * 4
                    pixels[x] = (0xff shl 24) or ((row[i].toInt() and 0xff) shl 16) or
                        ((row[i + 1].toInt() and 0xff) shl 8) or (row[i + 2].toInt() and 0xff)
                }
                result.setPixels(pixels, 0, outWidth, 0, y, outWidth, 1)
            }
        }
        return result
    }

    /** Saves rows [top, bottom) where screenshots go and returns the new picture, or null. */
    fun save(
        context: Context,
        file: File,
        info: Info,
        top: Int,
        bottom: Int,
        /** Columns [left, right) are kept. */
        left: Int = 0,
        right: Int = info.width,
        /** Drawn into the picture first, in picture pixels. */
        marks: List<Mark> = emptyList(),
        suffix: String = "_long",
    ): Uri? {
        val from = top.coerceIn(0, info.height - 1)
        val to = bottom.coerceIn(from + 1, info.height)
        val l = left.coerceIn(0, info.width - 1)
        val r = right.coerceIn(l + 1, info.width)
        return insert(context, suffix) {
            val rows = rows(file, info, from, to - from)
            MarkPainter.burn(rows, from, info.width, marks)
            if (l == 0 && r == info.width) {
                rows
            } else {
                Bitmap.createBitmap(rows, l, 0, r - l, rows.height).also { if (it !== rows) rows.recycle() }
            }
        }
    }

    /** Saves a plain screenshot (the screen as it was) where screenshots go. */
    fun saveScreen(context: Context, bitmap: Bitmap): Uri? = insert(context, "", recycle = false) { bitmap }

    private fun insert(context: Context, suffix: String, recycle: Boolean = true, picture: () -> Bitmap): Uri? {
        val now = System.currentTimeMillis()
        val name = "Screenshot_${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now))}$suffix.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Screenshots")
            put(MediaStore.Images.Media.DATE_TAKEN, now)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: return null
        return try {
            val bitmap = picture()
            resolver.openOutputStream(uri, "w")!!.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (recycle) bitmap.recycle()
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
    }

    /** Where the last capture waits for the editor. */
    fun captureFile(context: Context): File = File(context.cacheDir, "long-screenshot").apply { mkdirs() }.let { File(it, "capture.raw") }
}
