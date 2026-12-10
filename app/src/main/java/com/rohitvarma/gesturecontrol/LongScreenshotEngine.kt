package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SharedMemory
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.IScrollCaptureCallbacks
import android.view.IScrollCaptureConnection
import android.view.IScrollCaptureResponseListener
import android.view.IWindowManager
import android.view.ScrollCaptureResponse
import androidx.annotation.RequiresApi
import java.io.FileOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import rikka.shizuku.SystemServiceHelper

/**
 * Long screenshots, run in the shell helper. Two ways in, picked per app:
 *
 * - Android's own scroll capture (the API Pixel's "Capture more" is built on): the window
 *   manager connects us to the app's scrolling view, which draws its content strip by strip off
 *   screen. Nothing on screen moves and the strips are the app's own pixels, so there is no
 *   guessing where one ends and the next begins. Measured 2026-10-17 on the Pixel: Settings,
 *   Gmail, Play Store, Reddit, X, Teams, Outlook, LinkedIn and others, ~70-150 ms a strip.
 * - Apps that don't answer (Chrome on the Pixel; on the Fold it answers with empty strips) are
 *   left to the app side, which scrolls them and joins window pictures ([WindowScrollCapture]).
 *
 * Both are laid between the screen's own top and bottom (status bar, toolbars, navigation), taken
 * from the screenshot the app sends before it covers the screen ([LongPicture]).
 */
@RequiresApi(Build.VERSION_CODES.S)
internal object LongScreenshotEngine {
    private const val TAG = "GestureLongShot"
    const val KEY_SCREEN = "screen"
    const val KEY_SCREEN_WIDTH = "screenWidth"
    const val KEY_SCREEN_HEIGHT = "screenHeight"
    const val KEY_MAX_HEIGHT = "maxHeight"
    /** The cover's window: the app to capture is the one behind it. */
    const val KEY_BEHIND = "behind"
    const val KEY_ENGINE = "engine"
    const val KEY_HEIGHT = "height"
    const val KEY_TILES = "tiles"
    const val KEY_MILLIS = "millis"
    const val KEY_ERROR = "error"
    const val KEY_PACKAGE = "package"
    /** A ResultReceiver told the height so far after every strip. */
    const val KEY_PROGRESS = "progress"
    /** How wide the app wants each strip's small picture for its live view; 0 sends none. */
    const val KEY_PIECE_WIDTH = "pieceWidth"
    const val KEY_PIECE = "piece"
    const val KEY_PIECE_ROW = "pieceRow"
    const val PROGRESS_PIECE = 1
    const val ENGINE_SCROLL = "scroll"
    const val ENGINE_NONE = "none"
    private const val RESPONSE_TIMEOUT_MILLIS = 3_000L
    private const val TILE_TIMEOUT_MILLIS = 4_000L
    /** Mean grey difference above which a row shows something over the content. */
    private const val OVERLAY_DIFFERENCE = 3f
    // Rows that must agree in a row to end a band: the gap between a bar and a floating button
    // above it (X: about 16 dp) must not end it.
    private const val BAND_END_ROWS = 110

    /** Set by [stop]: the capture in progress ends with what it has. */
    @Volatile
    private var stopRequested = false
    @Volatile
    private var progress: android.os.ResultReceiver? = null
    @Volatile
    private var pieceWidth = 0

    fun stop() {
        stopRequested = true
    }

    /** Sends the app a small JPEG of a strip for its live view. */
    private fun sendPiece(row: Int, strip: Bitmap) {
        val receiver = progress ?: return
        val bytes = LongScreenshotPieces.encode(strip, pieceWidth) ?: return
        receiver.send(PROGRESS_PIECE, Bundle().apply {
            putInt(KEY_PIECE_ROW, row)
            putByteArray(KEY_PIECE, bytes)
        })
    }

    /** Tells the app how tall the picture is so far. */
    private fun report(height: Int) {
        progress?.send(0, Bundle().apply { putInt(KEY_HEIGHT, height) })
    }

    fun capture(request: Bundle, out: ParcelFileDescriptor): Bundle {
        val started = SystemClock.uptimeMillis()
        stopRequested = false
        @Suppress("DEPRECATION")
        progress = request.getParcelable(KEY_PROGRESS)
        pieceWidth = request.getInt(KEY_PIECE_WIDTH)
        val answer = Bundle()
        fun fail(engine: String, error: String, packageName: String? = null): Bundle = answer.apply {
            putString(KEY_ENGINE, engine)
            putString(KEY_ERROR, error)
            putString(KEY_PACKAGE, packageName)
            putLong(KEY_MILLIS, SystemClock.uptimeMillis() - started)
            Log.i(TAG, "No long screenshot ($engine): $error")
        }
        val screen = readScreen(request) ?: return fail(ENGINE_NONE, "no screen picture")
        val maxHeight = request.getInt(KEY_MAX_HEIGHT, 20_000).coerceIn(2_000, 60_000)
        val response = requestScrollCapture(request.getBinder(KEY_BEHIND)) ?: return fail(ENGINE_NONE, "window manager gave no answer")
        val packageName = response.packageName
        val picture: LongPicture? = try {
            when {
                response.isConnected -> {
                    answer.putString(KEY_ENGINE, ENGINE_SCROLL)
                    scrollCapture(response, screen, maxHeight)
                }
                else -> return fail(ENGINE_NONE, response.description ?: "not scrollable", packageName)
            }
        } catch (error: Throwable) {
            Log.w(TAG, "Long screenshot failed", error)
            return fail(answer.getString(KEY_ENGINE) ?: ENGINE_NONE, error.toString(), packageName)
        } finally {
            runCatching { response.connection?.close() }
            runCatching { response.close() }
        }
        if (picture == null || picture.bodyHeight <= 0) {
            return fail(answer.getString(KEY_ENGINE) ?: ENGINE_NONE, "nothing captured", packageName)
        }
        val captured = SystemClock.uptimeMillis()
        val height = FileOutputStream(out.fileDescriptor).use { picture.writeRaw(it) }
        Log.i(
            TAG,
            "Long screenshot of $packageName (${answer.getString(KEY_ENGINE)}): ${picture.tiles} tiles, " +
                "${screen.width}x$height, captured in ${captured - started} ms, " +
                "written in ${SystemClock.uptimeMillis() - captured} ms",
        )
        return answer.apply {
            putString(KEY_PACKAGE, packageName)
            putInt(KEY_HEIGHT, height)
            putInt(KEY_TILES, picture.tiles)
            putLong(KEY_MILLIS, SystemClock.uptimeMillis() - started)
        }
    }

    /** The screen as the app saw it, sent as plain pixels in shared memory. */
    private fun readScreen(request: Bundle): Bitmap? {
        @Suppress("DEPRECATION")
        val memory = request.getParcelable<SharedMemory>(KEY_SCREEN) ?: return null
        val width = request.getInt(KEY_SCREEN_WIDTH)
        val height = request.getInt(KEY_SCREEN_HEIGHT)
        if (width <= 0 || height <= 0) return null
        return memory.use {
            val buffer = it.mapReadOnly()
            try {
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(buffer) }
            } finally {
                SharedMemory.unmap(buffer)
            }
        }
    }

    private fun requestScrollCapture(behind: IBinder?): ScrollCaptureResponse? {
        val binder = SystemServiceHelper.getSystemService("window") ?: return null
        val windowManager = IWindowManager.Stub.asInterface(binder)
        val answers = LinkedBlockingQueue<ScrollCaptureResponse>()
        windowManager.requestScrollCapture(
            Display.DEFAULT_DISPLAY,
            behind,
            -1,
            object : IScrollCaptureResponseListener.Stub() {
                override fun onScrollCaptureResponse(response: ScrollCaptureResponse) {
                    answers.add(response)
                }
            },
        )
        return answers.poll(RESPONSE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
    }

    private sealed interface Event {
        data object Started : Event
        data class Strip(val captured: Rect?) : Event
        data object Ended : Event
    }

    /**
     * Strips from the scrolling view's current place downward. The second strip is asked for half
     * a screen down, which tells where the app keeps things that do not scroll inside the view
     * (a bottom bar, a floating header): rows that stay the same while the content under them
     * moved are kept only at the top of the first strip and the bottom of the last.
     */
    private fun scrollCapture(response: ScrollCaptureResponse, screen: Bitmap, maxHeight: Int): LongPicture? {
        val window = response.windowBounds ?: return null
        val inWindow = response.boundsInWindow ?: return null
        val left = window.left + inWindow.left
        val top = window.top + inWindow.top
        // A view may reach below the screen (Gmail's list does); only what shows is asked for.
        val tileHeight = min(inWindow.height(), min(window.bottom, screen.height) - top)
        val width = min(inWindow.width(), screen.width - left)
        if (tileHeight < 64 || width < 64) return null
        val connection: IScrollCaptureConnection = response.connection ?: return null
        val events = LinkedBlockingQueue<Event>()
        val reader = ImageReader.newInstance(
            width,
            tileHeight,
            PixelFormat.RGBA_8888,
            2,
            HardwareBuffer.USAGE_CPU_READ_OFTEN or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE,
        )
        val callbacks = object : IScrollCaptureCallbacks.Stub() {
            override fun onCaptureStarted() { events.add(Event.Started) }
            override fun onImageRequestCompleted(flags: Int, capturedArea: Rect?) { events.add(Event.Strip(capturedArea)) }
            override fun onCaptureEnded() { events.add(Event.Ended) }
        }
        try {
            connection.startCapture(reader.surface, callbacks)
            if (events.poll(TILE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS) != Event.Started) return null
            fun tile(at: Int): Tile? {
                connection.requestImage(Rect(0, at, width, at + tileHeight))
                val event = events.poll(TILE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS) as? Event.Strip ?: return null
                val captured = event.captured?.takeIf { !it.isEmpty } ?: return null
                var image: Image? = null
                val until = SystemClock.uptimeMillis() + TILE_TIMEOUT_MILLIS
                while (image == null && SystemClock.uptimeMillis() < until) {
                    image = reader.acquireLatestImage()
                    if (image == null) SystemClock.sleep(4)
                }
                return image?.use { Tile(captured, it.toBitmap(captured.top - at, captured.height())) }
            }
            val picture = LongPicture(screen, left, top, width, tileHeight)
            picture.onStrip = ::sendPiece
            val first = tile(0) ?: return null
            // The first screen is taken from the screen itself, not from the app's off-screen
            // drawing: that leaves out whatever the app shows in a layer of its own (the car
            // app's car came out as an empty white area, 2026-10-17).
            val shown = onScreen(screen, left, top, width, first.captured.height()) ?: first.bitmap
            val probe = tile(tileHeight / 2)
            if (probe == null || probe.captured.bottom < tileHeight) {
                // Less than a screen and a half: no room to tell fixed bars from content.
                picture.add(shown, 0, first.captured.height())
                probe?.let { picture.addContent(it, from = first.captured.bottom, keepBottom = true) }
                return picture
            }
            val (fixedTop, fixedBottom) = fixedBands(first.bitmap, probe.bitmap, probe.captured.top, tileHeight / 4)
            // Below the view the screen may show more of the same list (Settings draws it on
            // under the navigation bar): that is content, not a footer to end the picture with.
            if (continuesBelow(screen, probe, left, top + tileHeight, tileHeight - probe.captured.top)) {
                picture.footer = false
            }
            picture.add(shown, 0, first.captured.height() - fixedBottom)
            report(picture.bodyHeight)
            var previous: Tile = probe
            var end = first.captured.bottom - fixedBottom
            while (true) {
                report(picture.bodyHeight)
                if (end - first.captured.top >= maxHeight || stopRequested) {
                    picture.addContent(previous, from = max(end, previous.captured.top + fixedTop), keepBottom = true)
                    break
                }
                end = picture.addContent(previous, from = max(end, previous.captured.top + fixedTop), trimBottom = fixedBottom)
                val next = tile(previous.captured.bottom - fixedBottom - fixedTop)
                if (next == null || next.captured.bottom <= previous.captured.bottom) {
                    // The end: the last strip keeps its fixed bottom bar, as the screen shows it there.
                    picture.addContent(previous, from = end, keepBottom = true)
                    break
                }
                previous.bitmap.recycle()
                previous = next
            }
            Log.i(TAG, "Scroll capture: fixed top $fixedTop px, bottom $fixedBottom px, ${picture.tiles} strips")
            return picture
        } finally {
            runCatching { connection.endCapture() }
            events.poll(1_000, TimeUnit.MILLISECONDS)
            reader.close()
        }
    }

    /** The screen's own pixels for the content area's first [rows] rows, if they lie on it. */
    private fun onScreen(screen: Bitmap, left: Int, top: Int, width: Int, rows: Int): Bitmap? {
        if (left < 0 || top < 0 || left + width > screen.width || top + rows > screen.height || rows <= 0) return null
        return Bitmap.createBitmap(screen, left, top, width, rows)
    }

    /** Whether the screen's rows from [screenTop] down show [tile]'s content from its row [tileRow] on. */
    private fun continuesBelow(screen: Bitmap, tile: Tile, left: Int, screenTop: Int, tileRow: Int): Boolean {
        val rows = min(screen.height - screenTop, tile.bitmap.height - tileRow)
        if (rows <= 0) return false
        val width = min(tile.bitmap.width, screen.width - left)
        val a = IntArray(width)
        val b = IntArray(width)
        var matching = 0
        var looked = 0
        for (i in 0 until rows step max(1, rows / 24)) {
            screen.getPixels(a, 0, width, left, screenTop + i, width, 1)
            tile.bitmap.getPixels(b, 0, width, 0, tileRow + i, width, 1)
            var different = 0
            for (x in 0 until width) if (a[x] != b[x]) different++
            if (different <= width / 25) matching++
            looked++
        }
        return looked > 0 && matching * 10 >= looked * 8
    }

    /**
     * Bands at the top and bottom of every strip covered by something that doesn't scroll (a bar,
     * a floating button, a see-through blurred bar): where [a] and [b] (half a strip further down)
     * show the same content, their rows disagree only under such things. Rows of [a] near its
     * bottom that disagree with [b] are [a]'s bottom band; rows of [b] near its top that disagree
     * are its top band. Up to [limit] rows each, and a run of agreeing rows ends a band.
     */
    private fun fixedBands(a: Bitmap, b: Bitmap, shift: Int, limit: Int): Pair<Int, Int> {
        val rowsA = RowPrint(a)
        val rowsB = RowPrint(b)
        fun differs(rowA: Int) = rowsA.difference(rowA, rowsB, rowA - shift) > OVERLAY_DIFFERENCE
        fun band(rows: IntProgression): Int {
            var band = 0
            var agreeing = 0
            var seen = 0
            for (row in rows) {
                if (seen++ >= limit) break
                if (differs(row)) {
                    band = seen
                    agreeing = 0
                } else if (++agreeing >= BAND_END_ROWS) {
                    break
                }
            }
            return band
        }
        val overlapEnd = min(a.height, b.height + shift)
        val fixedBottom = band(overlapEnd - 1 downTo shift)
        val fixedTop = band(shift until overlapEnd)
        return fixedTop to fixedBottom
    }

    private fun Image.toBitmap(offset: Int, rows: Int): Bitmap {
        val plane = planes[0]
        val stride = plane.rowStride / plane.pixelStride
        val wide = Bitmap.createBitmap(stride, height, Bitmap.Config.ARGB_8888)
        wide.copyPixelsFromBuffer(plane.buffer)
        val y = offset.coerceIn(0, height - 1)
        val result = Bitmap.createBitmap(wide, 0, y, width, min(rows, height - y))
        if (result !== wide) wide.recycle()
        return result
    }
}

/** One strip: where it lies in the content and its pixels (row 0 is [captured]'s top). */
internal class Tile(val captured: Rect, val bitmap: Bitmap)

/**
 * The screen's own top (status bar, toolbars) and bottom (navigation), with the content between.
 * [left], [top], [width] and [contentHeight] place the content area on the screen.
 */
internal class LongPicture(
    private val screen: Bitmap,
    private val left: Int,
    private val top: Int,
    private val width: Int,
    private val contentHeight: Int,
) {
    private val strips = mutableListOf<Bitmap>()
    /**
     * What see-through parts of a strip are laid on: the colour most of the content area had on
     * screen. An app drawing its list off screen leaves out its window's background, and those
     * parts came out black or white (the car app, 2026-10-17).
     */
    private val background = dominantColour(screen, left, top, width, contentHeight)
    var bodyHeight = 0
        private set
    var tiles = 0
        private set
    /** Told of every strip as it is added: its first row in the whole picture, and the strip. */
    var onStrip: ((row: Int, strip: Bitmap) -> Unit)? = null
    /** Whether the screen's rows below the content end the picture. */
    var footer = true

    /** Rows [from, to) of [bitmap]. */
    fun add(bitmap: Bitmap, from: Int, to: Int) {
        val end = min(to, bitmap.height)
        if (end <= from) return
        val stripWidth = min(width, bitmap.width)
        val strip = Bitmap.createBitmap(stripWidth, end - from, Bitmap.Config.ARGB_8888)
        Canvas(strip).apply {
            drawColor(background)
            drawBitmap(bitmap, Rect(0, from, stripWidth, end), Rect(0, 0, stripWidth, end - from), null)
        }
        onStrip?.let { runCatching { it(top + bodyHeight, strip) } }
        strips += strip
        bodyHeight += end - from
        tiles++
    }

    /** Drops the last [rows] rows added. */
    fun trimTail(rows: Int) {
        var left = rows
        while (left > 0 && strips.isNotEmpty()) {
            val last = strips.removeAt(strips.lastIndex)
            bodyHeight -= last.height
            if (last.height > left) {
                val kept = Bitmap.createBitmap(last, 0, 0, last.width, last.height - left)
                strips += kept
                bodyHeight += kept.height
                left = 0
            } else {
                left -= last.height
            }
            if (strips.lastOrNull() !== last) last.recycle()
        }
    }

    /**
     * The part of [tile] from content row [from] on, without its last [trimBottom] rows unless
     * [keepBottom]. Returns the content row it ends at.
     */
    fun addContent(tile: Tile, from: Int, trimBottom: Int = 0, keepBottom: Boolean = false): Int {
        val to = if (keepBottom) tile.captured.bottom else tile.captured.bottom - trimBottom
        add(tile.bitmap, from - tile.captured.top, to - tile.captured.top)
        return max(from, to)
    }

    /** Writes the picture as [LongScreenshotRaw] and returns its height. */
    fun writeRaw(out: java.io.OutputStream): Int {
        val footerTop = if (footer) min(screen.height, top + contentHeight) else screen.height
        val height = top + bodyHeight + (screen.height - footerTop)
        val stream = java.io.BufferedOutputStream(out, 1 shl 20)
        LongScreenshotRaw.writeHeader(stream, screen.width, height)
        fun band(from: Int, to: Int) {
            if (to <= from) return
            val part = Bitmap.createBitmap(screen, 0, from, screen.width, to - from)
            LongScreenshotRaw.writeRows(stream, part)
            if (part !== screen) part.recycle()
        }
        band(0, top)
        val narrow = left > 0 || left + width < screen.width
        val edge = (top - 1).coerceAtLeast(0)
        for (strip in strips) {
            if (narrow || strip.width != screen.width) {
                // Beside a content area narrower than the screen, the screen's own row just above it.
                val full = Bitmap.createBitmap(screen.width, strip.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(full)
                canvas.drawBitmap(screen, Rect(0, edge, screen.width, edge + 1), Rect(0, 0, screen.width, strip.height), null)
                canvas.drawBitmap(strip, left.toFloat(), 0f, null)
                LongScreenshotRaw.writeRows(stream, full)
                full.recycle()
            } else {
                LongScreenshotRaw.writeRows(stream, strip)
            }
            strip.recycle()
        }
        strips.clear()
        band(footerTop, screen.height)
        stream.flush()
        return height
    }
}

/** The commonest opaque colour in a part of [screen], by 4-bit buckets; dark grey if none. */
private fun dominantColour(screen: Bitmap, left: Int, top: Int, width: Int, height: Int): Int {
    val x0 = left.coerceIn(0, screen.width - 1)
    val y0 = top.coerceIn(0, screen.height - 1)
    val x1 = (left + width).coerceIn(x0 + 1, screen.width)
    val y1 = (top + height).coerceIn(y0 + 1, screen.height)
    val counts = HashMap<Int, IntArray>()
    for (j in 0 until 60) {
        val y = y0 + (y1 - y0) * j / 60
        for (i in 0 until 30) {
            val p = screen.getPixel(x0 + (x1 - x0) * i / 30, y)
            if (p ushr 24 < 250) continue
            val key = (p shr 4 and 0x0F0F0F)
            val entry = counts.getOrPut(key) { IntArray(4) }
            entry[0]++
            entry[1] += p shr 16 and 0xff
            entry[2] += p shr 8 and 0xff
            entry[3] += p and 0xff
        }
    }
    val best = counts.values.maxByOrNull { it[0] } ?: return 0xFF202124.toInt()
    return (0xff shl 24) or ((best[1] / best[0]) shl 16) or ((best[2] / best[0]) shl 8) or (best[3] / best[0])
}
