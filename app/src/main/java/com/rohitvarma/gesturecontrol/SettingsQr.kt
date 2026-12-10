package com.rohitvarma.gesturecontrol

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.Result
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.DecoderResult
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.Decoder
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.multi.qrcode.QRCodeMultiReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/**
 * Settings → Backup as QR codes: the same settings and shortcut icons as the backup file, compressed
 * and cut into numbered parts. On screen the parts play one after another as an animated QR code
 * (no single QR code holds them: the Pixel's settings alone are ~5 KB compressed, the biggest code
 * ~2.9 KB). Saved as a picture, they are laid out side by side in bigger codes.
 *
 * Each code is one frame: "GC", the frame format, a transfer id (from the payload's CRC, so a
 * frame from another export is never mixed in), the number of parts, this part's index, then its
 * slice of the payload. The payload is a format byte and a zlib stream (its checksum catches a bad
 * read) of the settings JSON [SettingsBackup.encodeSettings] writes, then the icons.
 */
internal object SettingsQr {
    private const val PAYLOAD_VERSION: Byte = 1
    private const val FRAME_VERSION: Byte = 1
    private const val MAGIC_0 = 'G'.code.toByte()
    private const val MAGIC_1 = 'C'.code.toByte()
    internal const val HEADER_BYTES = 7
    private const val MAX_FRAMES = 255
    private const val MAX_PAYLOAD_BYTES = 8 * 1024 * 1024

    /**
     * Version 20 (97 × 97 squares) at error correction M, 666 bytes: read easily off another
     * phone's screen. The saved picture uses the same codes: ZXing misplaces the squares of bigger
     * ones (versions 30 and 40 failed to read, even cut out cleanly, from a picture shrunk to 98%).
     */
    const val QR_VERSION = 20
    const val FRAME_BYTES = 666
    const val PICTURE_MODULE_PX = 5
    const val PICTURE_COLUMNS = 4

    /** Quick Apps draws shortcut icons at 52 dp (137 px on the Pixel); stored ones are 168 px. */
    const val ICON_EDGE_PX = 136

    /** White squares around each code, as the QR standard asks. */
    const val QUIET_ZONE = 4

    /** A saved picture's cell, in squares: the code, its quiet zone and [CELL_PAD] more white. */
    private const val CELL_PAD = 18
    private const val CELL_MODULES = 17 + 4 * QR_VERSION + 2 * (QUIET_ZONE + CELL_PAD)

    fun encodePayload(
        source: SettingsBackupSource,
        values: Map<String, *>,
        shortcutIcons: Map<String, ByteArray>,
    ): ByteArray {
        val settings = SettingsBackup.encodeSettings(source, values).toString().toByteArray(Charsets.UTF_8)
        val icons = shortcutIcons.filterKeys(SettingsBackup::isSafeFileName)
        val compressed = ByteArrayOutputStream()
        compressed.write(PAYLOAD_VERSION.toInt())
        DataOutputStream(DeflaterOutputStream(compressed, Deflater(Deflater.BEST_COMPRESSION))).use { data ->
            data.writeInt(settings.size)
            data.write(settings)
            data.writeShort(icons.size)
            icons.forEach { (name, bytes) ->
                data.writeUTF(name)
                data.writeInt(bytes.size)
                data.write(bytes)
            }
        }
        return compressed.toByteArray()
    }

    fun decodePayload(payload: ByteArray): SettingsBackupContents {
        if (payload.isEmpty()) throw SettingsBackupException("That QR code is empty.")
        if (payload[0] > PAYLOAD_VERSION) {
            throw SettingsBackupException("This QR code is from a newer Gesture Control. Update this phone first.")
        }
        if (payload[0] != PAYLOAD_VERSION) throw SettingsBackupException("That isn't a Gesture Control code.")
        val stream = InflaterInputStream(ByteArrayInputStream(payload, 1, payload.size - 1))
        val raw = runCatching { stream.use { it.readLimited() } }
            .getOrElse { throw SettingsBackupException("The code was read wrong. Scan it again.") }
        return runCatching {
            DataInputStream(ByteArrayInputStream(raw)).use { data ->
                val settings = ByteArray(data.readInt()).also(data::readFully)
                val (source, values) = SettingsBackup.decodeSettings(
                    org.json.JSONObject(settings.toString(Charsets.UTF_8)),
                )
                val icons = buildMap {
                    repeat(data.readUnsignedShort()) {
                        val name = data.readUTF()
                        val bytes = ByteArray(data.readInt()).also(data::readFully)
                        if (SettingsBackup.isSafeFileName(name)) put(name, bytes)
                    }
                }
                SettingsBackupContents(source, values, icons)
            }
        }.getOrElse {
            throw it as? SettingsBackupException ?: SettingsBackupException("This code's settings are damaged.")
        }
    }

    /** Cuts [payload] into frames of at most [FRAME_BYTES] each. */
    fun frames(payload: ByteArray): List<ByteArray> {
        val slice = FRAME_BYTES - HEADER_BYTES
        val count = (payload.size + slice - 1) / slice
        if (count > MAX_FRAMES) {
            throw SettingsBackupException("Too much to fit in QR codes. Use Export settings instead.")
        }
        val id = (CRC32().apply { update(payload) }.value and 0xFFFF).toInt()
        return List(count) { index ->
            val start = index * slice
            val end = minOf(payload.size, start + slice)
            byteArrayOf(
                MAGIC_0, MAGIC_1, FRAME_VERSION,
                (id shr 8).toByte(), id.toByte(),
                count.toByte(), index.toByte(),
            ) + payload.copyOfRange(start, end)
        }
    }

    /**
     * One frame as a QR code, quiet zone included: 1 in the matrix is a dark square. Byte mode
     * without a character set, so every byte goes in as it is.
     */
    fun encodeFrame(frame: ByteArray, version: Int = QR_VERSION): BitMatrix = QRCodeWriter().encode(
        String(frame, Charsets.ISO_8859_1),
        BarcodeFormat.QR_CODE,
        0,
        0,
        mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.QR_VERSION to version,
            EncodeHintType.MARGIN to QUIET_ZONE,
        ),
    )

    /** Reads one QR code in a camera frame's brightness plane; null if there is none. */
    fun readCameraFrame(luminance: ByteArray, rowStride: Int, width: Int, height: Int): ByteArray? {
        val source = PlanarYUVLuminanceSource(luminance, rowStride, height, 0, 0, width, height, false)
        return try {
            QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), CAMERA_HINTS).bytes()
        } catch (_: ReaderException) {
            null
        }
    }

    /** A saved picture: a white caption band on top, then the codes in square cells. */
    class PictureLayout(val pixels: IntArray, val width: Int, val height: Int, val captionHeight: Int)

    /**
     * Lays the codes out [PICTURE_COLUMNS] across, as 0xFF000000 / 0xFFFFFFFF pixels, each in a
     * square cell of [CELL_MODULES] squares: the code, its quiet zone and [CELL_PAD] more squares
     * of white, so one code can be looked at without parts of its neighbours. The caption band is a
     * third of a cell, so [readPicture] can tell the layout from the picture's width alone.
     */
    fun picturePixels(codes: List<BitMatrix>): PictureLayout {
        val cell = CELL_MODULES * PICTURE_MODULE_PX
        val inset = CELL_PAD * PICTURE_MODULE_PX
        val columns = minOf(PICTURE_COLUMNS, codes.size)
        val rows = (codes.size + columns - 1) / columns
        val captionHeight = cell / 3
        val width = cell * columns
        val height = captionHeight + cell * rows
        val pixels = IntArray(width * height) { WHITE }
        codes.forEachIndexed { index, code ->
            val left = (index % columns) * cell + inset
            val top = captionHeight + (index / columns) * cell + inset
            for (y in 0 until code.height) for (x in 0 until code.width) {
                if (!code[x, y]) continue
                for (dy in 0 until PICTURE_MODULE_PX) {
                    val row = (top + y * PICTURE_MODULE_PX + dy) * width + left + x * PICTURE_MODULE_PX
                    pixels.fill(BLACK, row, row + PICTURE_MODULE_PX)
                }
            }
        }
        return PictureLayout(pixels, width, height, captionHeight)
    }

    /**
     * Finds every Gesture Control code in a still picture and feeds it to [collector], stopping
     * once it is complete. A picture [picturePixels] made, even shrunk or saved as JPEG by a
     * messenger, is read square by square from its known layout ([readLaidOut]). Anything else (a
     * photo of it, a crop) goes to ZXing's finder, which misreads every code at some sizes (all 17
     * failed at 4.6 px a square, while 4.5 and 4.7 read), so codes still missing are looked for
     * again in the picture shrunk to [RETRY_SCALES].
     */
    fun readPicture(luminance: ByteArray, width: Int, height: Int, collector: SettingsQrCollector) {
        readLaidOut(luminance, width, height, collector)
        if (collector.isComplete) return
        for (scale in RETRY_SCALES) {
            if (scale == 1f) {
                readPictureAtSize(luminance, width, height, collector)
            } else {
                val scaledWidth = (width * scale).toInt()
                val scaledHeight = (height * scale).toInt()
                if (scaledWidth < 100 || scaledHeight < 100) continue
                readPictureAtSize(shrink(luminance, width, height, scaledWidth, scaledHeight), scaledWidth, scaledHeight, collector)
            }
            if (collector.isComplete) return
        }
    }

    /**
     * The whole picture is searched first; codes that are missed (several codes in one picture
     * confuse the finder) are searched for in overlapping squares the size of one cell of
     * [picturePixels], for pictures 1 to 4 cells across.
     */
    private fun readPictureAtSize(luminance: ByteArray, width: Int, height: Int, collector: SettingsQrCollector) {
        val whole = PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false)
        try {
            QRCodeMultiReader().decodeMultiple(BinaryBitmap(HybridBinarizer(whole)), PICTURE_HINTS)
                .forEach { result -> result.bytes()?.let(collector::add) }
        } catch (_: ReaderException) {
        }
        if (collector.isComplete) return
        val reader = QRCodeReader()
        for (columns in 1..4) {
            // A sixth of a cell apart, less than the white between two codes, so one square holds
            // each code whole and nothing of its neighbours, wherever the cells fall.
            val size = minOf(width, height, width / columns)
            val step = maxOf(1, size / 6)
            var top = 0
            while (top + size <= height) {
                var left = 0
                while (left + size <= width) {
                    val square = PlanarYUVLuminanceSource(luminance, width, height, left, top, size, size, false)
                    try {
                        reader.decode(BinaryBitmap(HybridBinarizer(square)), PICTURE_HINTS).bytes()
                            ?.let(collector::add)
                    } catch (_: ReaderException) {
                    } finally {
                        reader.reset()
                    }
                    if (collector.isComplete) return
                    left = if (left + size == width) width else minOf(left + step, width - size)
                }
                top = if (top + size == height) height else minOf(top + step, height - size)
            }
        }
    }

    /**
     * Reads a picture laid out by [picturePixels], scaled by any amount: its width gives the cell
     * size for 1 to 4 columns, the rows sit at the bottom under the caption, and each square is
     * sampled at its centre and handed to ZXing's decoder without its finder.
     */
    private fun readLaidOut(luminance: ByteArray, width: Int, height: Int, collector: SettingsQrCollector) {
        val symbol = 17 + 4 * QR_VERSION
        val decoder = Decoder()
        for (columns in 1..PICTURE_COLUMNS) {
            val cell = width.toFloat() / columns
            val module = cell / CELL_MODULES
            if (module < 1.2f) return
            val rows = (height / cell).toInt()
            if (rows < 1) continue
            val gridTop = height - rows * cell
            val reach = (module / 4).toInt()
            val matrix = BitMatrix(symbol)
            val samples = IntArray(symbol * symbol)
            for (row in 0 until rows) for (column in 0 until columns) {
                val left = column * cell + (CELL_PAD + QUIET_ZONE) * module
                val top = gridTop + row * cell + (CELL_PAD + QUIET_ZONE) * module
                var darkest = 255
                var lightest = 0
                for (y in 0 until symbol) for (x in 0 until symbol) {
                    val centreX = (left + (x + 0.5f) * module).toInt()
                    val centreY = (top + (y + 0.5f) * module).toInt()
                    var sum = 0
                    var count = 0
                    for (sy in maxOf(0, centreY - reach)..minOf(height - 1, centreY + reach)) {
                        for (sx in maxOf(0, centreX - reach)..minOf(width - 1, centreX + reach)) {
                            sum += luminance[sy * width + sx].toInt() and 0xFF
                            count++
                        }
                    }
                    val value = if (count == 0) 255 else sum / count
                    samples[y * symbol + x] = value
                    darkest = minOf(darkest, value)
                    lightest = maxOf(lightest, value)
                }
                if (lightest - darkest < 64) continue
                val threshold = (darkest + lightest) / 2
                matrix.clear()
                for (index in samples.indices) {
                    if (samples[index] < threshold) matrix.set(index % symbol, index / symbol)
                }
                try {
                    decoder.decode(matrix, PICTURE_HINTS).bytes()?.let(collector::add)
                } catch (_: ReaderException) {
                }
                if (collector.isComplete) return
            }
        }
    }

    /** Shrinks a brightness plane by averaging the source pixels under each new one. */
    private fun shrink(luminance: ByteArray, width: Int, height: Int, newWidth: Int, newHeight: Int): ByteArray {
        val out = ByteArray(newWidth * newHeight)
        val xRatio = width.toFloat() / newWidth
        val yRatio = height.toFloat() / newHeight
        for (y in 0 until newHeight) {
            val top = (y * yRatio).toInt()
            val bottom = maxOf(top + 1, ((y + 1) * yRatio).toInt()).coerceAtMost(height)
            for (x in 0 until newWidth) {
                val left = (x * xRatio).toInt()
                val right = maxOf(left + 1, ((x + 1) * xRatio).toInt()).coerceAtMost(width)
                var sum = 0
                for (sy in top until bottom) {
                    val row = sy * width
                    for (sx in left until right) sum += luminance[row + sx].toInt() and 0xFF
                }
                out[y * newWidth + x] = (sum / ((bottom - top) * (right - left))).toByte()
            }
        }
        return out
    }

    /** A frame's header, or null for a QR code that isn't one of ours. */
    internal fun header(frame: ByteArray): FrameHeader? {
        if (frame.size <= HEADER_BYTES || frame[0] != MAGIC_0 || frame[1] != MAGIC_1) return null
        if (frame[2] != FRAME_VERSION) return null
        val id = ((frame[3].toInt() and 0xFF) shl 8) or (frame[4].toInt() and 0xFF)
        val count = frame[5].toInt() and 0xFF
        val index = frame[6].toInt() and 0xFF
        if (count == 0 || index >= count) return null
        return FrameHeader(id, count, index)
    }

    internal data class FrameHeader(val id: Int, val count: Int, val index: Int)

    private fun DecoderResult.bytes(): ByteArray? = byteSegments?.takeIf { it.isNotEmpty() }
        ?.fold(ByteArray(0)) { all, segment -> all + segment }

    private fun Result.bytes(): ByteArray? {
        @Suppress("UNCHECKED_CAST")
        val segments = resultMetadata?.get(ResultMetadataType.BYTE_SEGMENTS) as? List<ByteArray>
        return segments?.takeIf { it.isNotEmpty() }
            ?.fold(ByteArray(0)) { all, segment -> all + segment }
            ?: text?.toByteArray(Charsets.ISO_8859_1)
    }

    private fun InflaterInputStream.readLimited(): ByteArray {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val read = read(chunk)
            if (read < 0) break
            buffer.write(chunk, 0, read)
            if (buffer.size() > MAX_PAYLOAD_BYTES) throw SettingsBackupException("This code is too large.")
        }
        return buffer.toByteArray()
    }

    private val RETRY_SCALES = floatArrayOf(1f, 0.85f, 0.7f)
    private val CAMERA_HINTS = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))
    private val PICTURE_HINTS = CAMERA_HINTS + (DecodeHintType.TRY_HARDER to true)
    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
}

/**
 * Gathers the parts of one export, in any order. A part from a different export (the other phone
 * exported again) starts over with that one.
 */
internal class SettingsQrCollector {
    enum class Added { NOT_OURS, AGAIN, NEW }

    private var id = -1
    private val parts = sortedMapOf<Int, ByteArray>()

    var total = 0
        private set
    val received: Set<Int> get() = parts.keys
    val isComplete: Boolean get() = total > 0 && parts.size == total

    fun add(frame: ByteArray): Added {
        val header = SettingsQr.header(frame) ?: return Added.NOT_OURS
        if (header.id != id || header.count != total) {
            id = header.id
            total = header.count
            parts.clear()
        }
        if (header.index in parts) return Added.AGAIN
        parts[header.index] = frame.copyOfRange(SettingsQr.HEADER_BYTES, frame.size)
        return Added.NEW
    }

    /** The whole payload once every part is in. */
    fun payload(): ByteArray? = if (isComplete) {
        parts.values.fold(ByteArrayOutputStream()) { out, part -> out.apply { write(part) } }.toByteArray()
    } else {
        null
    }

    fun reset() {
        id = -1
        total = 0
        parts.clear()
    }
}
