package com.rohitvarma.gesturecontrol

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Long screenshots of apps that do not answer Android's scroll capture (Chrome among them):
 * scroll the app's biggest scrollable element by accessibility actions, take the app's own
 * window after each step (Android 14+; it never contains anything drawn over the app, such as
 * our cover), and join the pictures where their rows agree. Rows that stay put while the page
 * moves (a toolbar, a bottom bar) are found the same way and kept once. Afterwards the app is
 * scrolled back by as many actions.
 *
 * There is no finger: an earlier fallback dragged apps with nothing scrollable, and on Glassy
 * Widgets' water dialog the drag closed the dialog (2026-10-17). Such screens get the phone's
 * own screenshot ([findScrollable] is asked before anything is shown).
 *
 * Chrome's DevTools socket would give exact scroll positions, but SELinux lets only adbd connect
 * to an app's socket; the shell helper is refused (`connectto`, seen 2026-10-17).
 *
 * Runs on a worker thread; it waits for the main thread's captures and gestures.
 */
    /**
     * The window's biggest visible element that can scroll further down, if it covers much of
     * the window; null when nothing on screen scrolls (a dialog, a map, the end of a page).
     */
    internal fun findScrollable(service: AccessibilityService, windowId: Int, bounds: Rect, onRoot: ((String?, Int) -> Unit)? = null): AccessibilityNodeInfo? = runCatching {
        val root = service.windows.firstOrNull { it.id == windowId }?.root ?: return@runCatching null
        onRoot?.invoke(root.packageName?.toString(), root.windowId)
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var best: AccessibilityNodeInfo? = null
        var bestArea = bounds.width().toLong() * bounds.height() * 3 / 10
        var seen = 0
        val box = Rect()
        while (queue.isNotEmpty() && seen++ < 600) {
            val node = queue.removeFirst()
            if (node.isVisibleToUser && node.isScrollable &&
                node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }
            ) {
                node.getBoundsInScreen(box)
                val area = box.width().toLong() * box.height()
                if (area > bestArea) {
                    bestArea = area
                    best = node
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
        }
        best
    }.getOrNull()

@RequiresApi(34)
internal class WindowScrollCapture(
    private val service: AccessibilityService,
    private val handler: Handler,
) {
    companion object {
        private const val TAG = "GestureLongShot"
        private const val MIN_GAP_MILLIS = 340L
        private const val MAX_STEPS = 40
        /** After a scroll action: Chrome animates the scroll for about a quarter of a second. */
        private const val ACTION_SETTLE_MILLIS = 320L
        private const val ACTIONS_PER_STEP = 2
        private const val ACTION_GAP_MILLIS = 260L
    }

    private var lastCaptureAt = 0L
    private var restore: (() -> Unit)? = null

    /** Scrolls the app back to where it was; call once the picture is on its way. */
    fun restore() {
        restore?.invoke()
        restore = null
    }

    /** [bounds] is the app window on the screen, [screen] the display before anything was drawn over it. */
    fun capture(
        windowId: Int,
        bounds: Rect,
        screen: Bitmap,
        maxHeight: Int,
        stop: java.util.concurrent.atomic.AtomicBoolean,
        onStrip: (row: Int, strip: Bitmap) -> Unit,
        onProgress: (Int) -> Unit,
    ): LongPicture? {
        // No finger: the cover keeps the user's touches and Stop always works, nothing on the
        // page can be tapped by accident, and nothing flings or pulls to refresh.
        val scroller = findScrollable(service, windowId, bounds) ?: return null
        val first = window(windowId) ?: return null
        Log.i(TAG, "Window: scrolling ${scroller.className} ${Rect().also(scroller::getBoundsInScreen).toShortString()}")
        val height = first.height
        val expected = height
        var previous = first
        var previousRows = RowPrint(first)
        var picture: LongPicture? = null
        var fixedBottom = 0
        var body = 0
        var steps = 0
        var actionsDone = 0
        // One action first: a box inside a web page moves most of its height on one (the local time zone Blue
        // in Brave, 2026-11-21), and after two nothing of the last picture was left to join on.
        var actionsPerStep = 1
        try {
            while (steps < MAX_STEPS && body < maxHeight && !stop.get()) {
                // Chrome scrolls about a quarter of a screen per action; two still leave plenty of
                // overlap to join on.
                var moved = 0
                repeat(actionsPerStep) { i ->
                    // Chrome ignores a second scroll while the first still animates.
                    if (i > 0) SystemClock.sleep(ACTION_GAP_MILLIS)
                    if (scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) moved++
                }
                if (moved == 0) break
                actionsDone += moved
                SystemClock.sleep(ACTION_SETTLE_MILLIS)
                val current = window(windowId) ?: break
                val currentRows = RowPrint(current)
                val match = Match.find(previousRows, currentRows, expected)
                if (match == null) {
                    val changed = (0 until min(previousRows.height, currentRows.height)).count { previousRows.difference(it, currentRows, it) >= 1f }
                    Log.i(TAG, "Window: no shift found after step $steps (end of page or nothing matched): $moved actions taken, $changed rows changed")
                    current.recycle()
                    break
                }
                if (picture == null) {
                    fixedBottom = match.fixedBottom
                    picture = LongPicture(
                        screen,
                        bounds.left,
                        bounds.top + match.fixedTop,
                        min(first.width, screen.width - bounds.left),
                        height - match.fixedTop - fixedBottom,
                    )
                    picture.onStrip = onStrip
                    picture.add(first, match.fixedTop, height - fixedBottom)
                    body = height - match.fixedTop - fixedBottom
                }
                // Rows at the end of the last picture that no longer agree were something over
                // the page that has since gone (Chrome's toolbar hides on a scroll): drop them.
                picture.trimTail(match.staleTail)
                val newFrom = height - fixedBottom - match.shift - match.staleTail
                picture.add(current, max(newFrom, match.fixedTop), height - fixedBottom)
                body += height - fixedBottom - max(newFrom, match.fixedTop) - match.staleTail
                Log.i(
                    TAG,
                    "Window step $steps: shift ${match.shift}, fixed ${match.fixedTop}/${match.fixedBottom}, " +
                        "stale ${match.staleTail}, error ${"%.2f".format(match.error)}",
                )
                onProgress(picture.bodyHeight)
                if (previous !== first) previous.recycle()
                previous = current
                previousRows = currentRows
                steps++
                if (steps == 1 && match.shift < (height - match.fixedTop - fixedBottom) / 3) actionsPerStep = ACTIONS_PER_STEP
                if (match.shift < expected / 8) break
            }
        } finally {
            if (previous !== first) previous.recycle()
            first.recycle()
            // Scrolling back is left to [restore], so the picture can be shown first.
            val count = actionsDone
            restore = {
                repeat(count) {
                    scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                    SystemClock.sleep(ACTION_GAP_MILLIS)
                }
            }
        }
        Log.i(TAG, "Window capture: $steps steps, body $body px")
        return picture
    }

    private fun window(windowId: Int): Bitmap? {
        val wait = lastCaptureAt + MIN_GAP_MILLIS - SystemClock.uptimeMillis()
        if (wait > 0) SystemClock.sleep(wait)
        lastCaptureAt = SystemClock.uptimeMillis()
        val result = AtomicReference<Bitmap?>()
        val done = CountDownLatch(1)
        handler.post {
            runCatching {
                service.takeScreenshotOfWindow(windowId, service.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        val buffer = screenshot.hardwareBuffer
                        result.set(runCatching { Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace) }.getOrNull())
                        buffer.close()
                        done.countDown()
                    }

                    override fun onFailure(errorCode: Int) {
                        Log.w(TAG, "Window capture refused: $errorCode")
                        done.countDown()
                    }
                })
            }.onFailure {
                Log.w(TAG, "Window capture failed", it)
                done.countDown()
            }
        }
        if (!done.await(2, TimeUnit.SECONDS)) return null
        val hardware = result.get() ?: return null
        return hardware.copy(Bitmap.Config.ARGB_8888, false).also { hardware.recycle() }
    }
}

/**
 * Each row as a strip of grey levels averaged over 12-pixel cells, and whether the row has any
 * detail (blank rows match anything). Averages, not exact pixels: Chrome draws text a little
 * differently after a scroll, and exact rows never matched (2026-10-17).
 */
internal class RowPrint(val height: Int, val cells: Int) {
    val grey = FloatArray(height * cells)
    val detailed = BooleanArray(height)

    constructor(bitmap: Bitmap) : this(bitmap.height, bitmap.width / CELL) {
        val width = bitmap.width
        val row = IntArray(width)
        for (y in 0 until height) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            var low = 255f
            var high = 0f
            for (c in 0 until cells) {
                var sum = 0
                for (x in c * CELL until c * CELL + CELL) {
                    val p = row[x]
                    sum += ((p shr 16 and 0xff) * 3 + (p shr 8 and 0xff) * 6 + (p and 0xff)) / 10
                }
                val value = sum / CELL.toFloat()
                grey[y * cells + c] = value
                if (value < low) low = value
                if (value > high) high = value
            }
            detailed[y] = high - low > 20f
        }
    }

    /** Mean difference between this row [a] and [other]'s row [b]. */
    fun difference(a: Int, other: RowPrint, b: Int): Float {
        var sum = 0f
        val ia = a * cells
        val ib = b * other.cells
        for (c in 0 until min(cells, other.cells)) sum += abs(grey[ia + c] - other.grey[ib + c])
        return sum / cells
    }

    companion object {
        const val CELL = 12
    }
}

/**
 * How [current] lies on [previous]: content moved up by [shift] rows; [fixedTop] and [fixedBottom]
 * rows stayed where they were; the last [staleTail] rows of the previous body showed something
 * that is gone now. [error] is the mean grey difference of the rows that line up.
 *
 * Something that floats over the page and stays put while it scrolls (a round chat button) is
 * left out of the comparison: over the local time zone Blue's page in Brave it sat in the only rows two
 * pictures shared, and no shift was found (2026-11-21). When all of it lies in rows the next
 * picture shows again, [staleTail] reaches up to it, so those rows come from the next picture,
 * without it; it stays only where the page ends.
 */
internal class Match(val shift: Int, val fixedTop: Int, val fixedBottom: Int, val staleTail: Int, val error: Float) {
    companion object {
        private const val SAME = 1f
        private const val GOOD = 3f
        private const val STALE = 8f
        /** How far a cell that stayed put must be from its row's usual grey to count as floating. */
        private const val FLOATING_CONTRAST = 12f
        /** A row belongs to something floating from this many such cells side by side (about 48 px). */
        private const val FLOATING_CELLS = 4
        /** Rows taken above where it was found: its thin top edge and its shadow (a sliver of the button's rim was left without). */
        private const val FLOATING_MARGIN = 24

        /**
         * The body's cells that are the same in both pictures although the page moved, and are
         * not just the page's ground: something floating over it.
         */
        private fun floating(previous: RowPrint, current: RowPrint, from: Int, to: Int): BooleanArray {
            val cells = min(previous.cells, current.cells)
            val stuck = BooleanArray(current.height * current.cells)
            val row = FloatArray(cells)
            for (y in from until to) {
                current.grey.copyInto(row, 0, y * current.cells, y * current.cells + cells)
                row.sort()
                val ground = row[cells / 2]
                for (c in 0 until cells) {
                    val value = current.grey[y * current.cells + c]
                    if (abs(value - ground) > FLOATING_CONTRAST && abs(value - previous.grey[y * previous.cells + c]) < SAME) {
                        stuck[y * current.cells + c] = true
                    }
                }
            }
            return stuck
        }

        /** [expected] is about how far one step should have moved it; the search stays near that. */
        fun find(previous: RowPrint, current: RowPrint, expected: Int): Match? {
            val height = min(previous.height, current.height)
            val limit = height / 3
            var fixedTop = 0
            while (fixedTop < limit && previous.difference(fixedTop, current, fixedTop) < SAME) fixedTop++
            var fixedBottom = 0
            while (fixedBottom < limit && previous.difference(height - 1 - fixedBottom, current, height - 1 - fixedBottom) < SAME) fixedBottom++
            if (fixedTop >= limit && fixedBottom >= limit) return null
            val bodyEnd = height - fixedBottom
            val cells = min(previous.cells, current.cells)
            val stuck = floating(previous, current, fixedTop, bodyEnd)
            // Row [a] of the current picture against row [b] of the previous one, without the
            // cells where something floats in either row.
            fun difference(a: Int, b: Int): Float {
                var sum = 0f
                var count = 0
                for (c in 0 until cells) {
                    if (stuck[a * current.cells + c] || stuck[b * current.cells + c]) continue
                    sum += abs(current.grey[a * current.cells + c] - previous.grey[b * previous.cells + c])
                    count++
                }
                return if (count == 0) 0f else sum / count
            }
            var best = -1
            var bestError = Float.MAX_VALUE
            // From a few rows: at the end of a page the last step moves it only a little.
            val from = 8
            val to = min(bodyEnd - fixedTop - 48, expected * 3 / 2)
            val rows = FloatArray(height / 3 + 1)
            for (shift in from..to) {
                var count = 0
                var i = fixedTop
                val end = bodyEnd - shift
                while (i < end) {
                    if (current.detailed[i]) rows[count++] = difference(i, i + shift)
                    i += 3
                }
                if (count < 12) continue
                // The worst quarter is left out: the shadows a fixed header and footer throw on
                // the page lie on different content in each picture.
                rows.sort(0, count)
                val kept = count - count / 4
                var sum = 0f
                for (k in 0 until kept) sum += rows[k]
                if (sum / kept < bestError) {
                    bestError = sum / kept
                    best = shift
                }
            }
            if (best < 0 || bestError > GOOD) return null
            // Rows at the end of the previous body that disagree with what is under them now.
            var stale = 0
            var p = bodyEnd - 1
            while (p - best >= fixedTop && stale < height / 4) {
                if (difference(p - best, p) < STALE) break
                stale++
                p--
            }
            // Something floating that lies wholly in the rows the current picture shows again:
            // it begins below their first row (one that begins on it reaches up out of them).
            val shared = fixedTop + best
            var floatingTop = -1
            for (y in shared until bodyEnd) {
                var run = 0
                for (c in 0 until cells) {
                    run = if (stuck[y * current.cells + c]) run + 1 else 0
                    if (run >= FLOATING_CELLS) break
                }
                if (run >= FLOATING_CELLS) {
                    floatingTop = y
                    break
                }
            }
            if (floatingTop > shared) stale = max(stale, bodyEnd - max(shared, floatingTop - FLOATING_MARGIN))
            return Match(best, fixedTop, fixedBottom, stale, bestError)
        }
    }
}
