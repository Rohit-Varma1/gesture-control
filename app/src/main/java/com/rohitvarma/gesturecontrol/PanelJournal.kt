package com.rohitvarma.gesturecontrol

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * A small journal of the panels' openings that outlives logcat (2026-10-28). Rohit saw Quick
 * Controls open at night with its bodies but none of its icons or names for 30 to 40 s; the
 * Pixel's log only reached back two hours by morning, so nothing showed why. Each opening, its
 * first frame, long gaps between frames and warm-ups are appended here with the time of day.
 * Read it with `adb shell cat /sdcard/Android/data/com.rohitvarma.gesturecontrol/files/panel-journal.txt`.
 * Kept under [MAX_BYTES] by dropping its older half; written on its own thread.
 */
internal object PanelJournal {
    private const val FILE_NAME = "panel-journal.txt"
    private const val MAX_BYTES = 256 * 1024L
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "panel-journal").apply { isDaemon = true } }
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    @Volatile
    private var lastScreenOnAt = 0L

    fun screenOn() {
        lastScreenOnAt = SystemClock.elapsedRealtime()
    }

    /** Seconds since the screen last came on, or "?" before the first screen-on this process saw. */
    fun sinceScreenOn(): String =
        if (lastScreenOnAt == 0L) "?" else "${(SystemClock.elapsedRealtime() - lastScreenOnAt) / 1000}s"

    /** When a panel last showed (elapsed realtime), for "since last opening"; 0 before the first. */
    @Volatile
    var lastOpeningAt = 0L

    fun note(context: Context, panel: String, line: String) {
        val app = context.applicationContext
        val stamp = synchronized(time) { time.format(Date()) }
        // Screenshot diagnostics also run on the first drawing frame: avoid a Binder call there.
        val saver = panel != "screenshot" && runCatching { app.getSystemService(PowerManager::class.java).isPowerSaveMode }.getOrDefault(false)
        val text = "$stamp $panel $line${if (saver) " [saver]" else ""}\n"
        writer.execute {
            runCatching {
                val dir = app.getExternalFilesDir(null) ?: return@runCatching
                // Keep rare screenshot failures out of the busy keyboard/panel ring buffer.
                val file = File(dir, if (panel == "screenshot") "screenshot-journal.txt" else FILE_NAME)
                if (file.length() > MAX_BYTES) {
                    val kept = file.readText().let { it.substring(it.length / 2) }
                    file.writeText(kept.substringAfter('\n'))
                }
                file.appendText(text)
            }.onFailure { Log.w("GesturePanelJournal", "Could not write the journal", it) }
        }
    }
}

/**
 * Watches the first [WATCH_MILLIS] after a panel is shown and writes one journal line about it
 * (2026-10-31). Rohit finds the Oppo's panels laggy for a while after it has not been used for long
 * or after a restart, and then fine; the first-frame time alone never showed that. The line says
 * how many frames came late on the main thread (a vsync callback more than [HITCH_MILLIS] after
 * the one before; these are main-thread callbacks, not frames shown, and they go on if the panel
 * is closed meanwhile), the longest of those gaps, how many major page faults the process took
 * meanwhile (code or data read back from storage or swap), how much of the process was in swap
 * before and after, and how long since the last opening, the phone's start and the process's.
 */
internal class OpeningProbe(private val context: Context) : Choreographer.FrameCallback {
    private val startedAt = SystemClock.uptimeMillis()
    private val sinceLastOpening = PanelJournal.lastOpeningAt.takeIf { it > 0L }
        ?.let { SystemClock.elapsedRealtime() - it }
    private val faultsBefore = ProcessStats.majorFaults()
    private val swapBefore = ProcessStats.swapKb()
    private val mainBefore = ProcessStats.thread(UiThreadPriority.mainThreadId())
    private val renderId = UiThreadPriority.renderThreadId()
    private val renderBefore = ProcessStats.thread(renderId)
    private var lastFrameNanos = 0L
    private var frames = 0
    private var late = 0
    private var worstGapMillis = 0L

    fun start() {
        PanelJournal.lastOpeningAt = SystemClock.elapsedRealtime()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (lastFrameNanos != 0L) {
            val gap = (frameTimeNanos - lastFrameNanos) / 1_000_000L
            if (gap > HITCH_MILLIS) late++
            if (gap > worstGapMillis) worstGapMillis = gap
        }
        lastFrameNanos = frameTimeNanos
        frames++
        if (SystemClock.uptimeMillis() - startedAt < WATCH_MILLIS) {
            Choreographer.getInstance().postFrameCallback(this)
        } else {
            finish()
        }
    }

    private fun finish() {
        val faults = ProcessStats.majorFaults()?.let { after -> faultsBefore?.let { after - it } }
        val swapAfter = ProcessStats.swapKb()
        PanelJournal.note(
            context,
            "panel",
            "first ${WATCH_MILLIS}ms: main-thread callbacks=$frames late=$late worst gap=${worstGapMillis}ms, " +
                "major faults=${faults ?: "?"}, swap ${swapBefore ?: "?"}->${swapAfter ?: "?"} kB, " +
                "main ${threadLine(mainBefore, ProcessStats.thread(UiThreadPriority.mainThreadId()))}, " +
                "render ${threadLine(renderBefore, ProcessStats.thread(renderId))}, " +
                "since last opening ${sinceLastOpening?.let(::span) ?: "?"}, " +
                "phone up ${span(SystemClock.elapsedRealtime())}, " +
                "process up ${span(SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime())}",
        )
    }

    companion object {
        private const val WATCH_MILLIS = 1_500L
        /** Two frames at 120 Hz plus a little, one and a half at 60 Hz. */
        private const val HITCH_MILLIS = 25L

        /** What a thread did meanwhile: on a CPU, waiting for one, pages read back, its nice value. */
        fun threadLine(before: ProcessStats.ThreadStats?, after: ProcessStats.ThreadStats?): String {
            if (before == null || after == null) return "?"
            return "ran ${(after.ranNanos - before.ranNanos) / 1_000_000}ms " +
                "waited for a CPU ${(after.waitedNanos - before.waitedNanos) / 1_000_000}ms " +
                "major faults ${after.majorFaults - before.majorFaults} nice ${after.nice}"
        }

        fun span(millis: Long): String {
            val seconds = millis / 1000
            return when {
                seconds < 120 -> "${seconds}s"
                seconds < 2 * 3600 -> "${seconds / 60}m"
                seconds < 2 * 86_400 -> "${seconds / 3600}h${(seconds % 3600) / 60}m"
                else -> "${seconds / 86_400}d${(seconds % 86_400) / 3600}h"
            }
        }
    }
}

/**
 * What happened before [OpeningProbe] starts (2026-11-23): the probe begins only once the panel's
 * window is asked to show, after preparation and placement, where a slow first opening can stall.
 * Each opening gets its own [Opening], made at the very top of the panel's show() from the
 * [Trigger] whose action is running at that moment: a handle gesture bound to a panel, or a pull
 * down on the other panel; none for a tile or a test command. An action that is put off (Small
 * screen snapping back first) carries its trigger into the delayed run ([running], [resume]), so
 * no other opening can take it. The line has three intervals, each saying only what it measures:
 * touch-down to dispatch (finger travel, input delivery and gesture handling together; no thread
 * numbers), dispatch to show() (main thread only), show() to first pre-draw (main and RenderThread).
 * Main thread only.
 */
internal object OpeningTrace {
    class Trigger internal constructor(val what: String, val dispatchedAt: Long, val mainAtDispatch: ProcessStats.ThreadStats?) {
        internal var used = false
        internal var putOff = false
    }

    private var downAt = 0L
    private var worstTouchLagMillis = 0L
    private var running: Trigger? = null

    /** Replaced in unit tests, which have no Android clock or /proc. */
    internal var clock: () -> Long = { SystemClock.uptimeMillis() }
    internal var mainStats: () -> ProcessStats.ThreadStats? = { ProcessStats.thread(UiThreadPriority.mainThreadId()) }
    internal var renderStats: () -> ProcessStats.ThreadStats? = { ProcessStats.thread(UiThreadPriority.renderThreadId()) }

    /** Each touch event on a handle. A batched move waits for the next frame, so up to a frame is ordinary. */
    fun touch(event: android.view.MotionEvent) =
        touch(event.actionMasked == android.view.MotionEvent.ACTION_DOWN, event.eventTime)

    internal fun touch(down: Boolean, eventTime: Long) {
        val lag = clock() - eventTime
        if (down) {
            downAt = eventTime
            worstTouchLagMillis = lag
        } else if (lag > worstTouchLagMillis) {
            worstTouchLagMillis = lag
        }
    }

    /** The handle's touch is over (lift or cancel), after whatever it dispatched: its touch-down is spent. */
    fun touchEnded() {
        downAt = 0L
    }

    /**
     * A handle gesture was recognised and its action is about to run. Nothing is read or kept for a
     * gesture whose action is not a panel. The touch-down is used once: a gesture that reaches here
     * without one of its own (a swipe recovered at the screen's very edge) says its timing is not known.
     */
    fun gestureDispatched(opensPanel: Boolean) {
        val began = downAt
        downAt = 0L
        if (!opensPanel) {
            running = null
            return
        }
        val now = clock()
        val swipe = if (began == 0L || now - began > OWN_TOUCH_WINDOW_MILLIS) {
            "handle swipe, its touch timing not known"
        } else {
            "handle swipe, touch-down to dispatch ${now - began}ms (finger travel, input delivery and gesture " +
                "handling together), its touches handled up to ${worstTouchLagMillis}ms late"
        }
        running = Trigger(swipe, now, mainStats())
    }

    /** A pull down on one panel is about to open the other. */
    fun panelSwitchDispatched() {
        running = Trigger(
            "pull down on the other panel",
            clock(),
            mainStats(),
        )
    }

    /** The trigger whose action is running now, to hand to a delayed run of that action. */
    fun running(): Trigger? = running

    /** A delayed run of [trigger]'s action is starting. */
    fun resume(trigger: Trigger?) {
        trigger?.putOff = true
        running = trigger
    }

    /** The trigger's action (or its delayed run) has returned. */
    fun dispatchDone() {
        running = null
    }

    /** At the very top of a panel's show(): this opening's own record. */
    fun showAsked(): Opening {
        val trigger = running?.takeIf { !it.used }
        trigger?.used = true
        return Opening(trigger, clock())
    }

    class Opening internal constructor(private val trigger: Trigger?, private val showAt: Long) {
        private val mainAtShow = mainStats()
        private val renderAtShow = renderStats()

        /** At the panel's first pre-draw: the piece added to its "opened" journal line. */
        fun firstPreDraw(): String {
            val before = if (trigger == null) {
                "trigger: not a handle swipe or panel pull (a tile, a test command or other)"
            } else {
                "trigger: ${trigger.what}${if (trigger.putOff) " (action put off, then run)" else ""}; " +
                    "dispatch to show() ${showAt - trigger.dispatchedAt}ms, " +
                    "main ${OpeningProbe.threadLine(trigger.mainAtDispatch, mainAtShow)}"
            }
            return "$before; show() to first pre-draw ${clock() - showAt}ms, " +
                "main ${OpeningProbe.threadLine(mainAtShow, mainStats())}, " +
                "render ${OpeningProbe.threadLine(renderAtShow, renderStats())}"
        }
    }

    /** A handle gesture is dispatched at the lift or at its hold; a touch-down older than this is not its own. */
    private const val OWN_TOUCH_WINDOW_MILLIS = 3_000L
}

/** This process's own counters from /proc/self, or null where they cannot be read. */
internal object ProcessStats {
    /** Major page faults so far: pages the process had to read back from storage or swap. */
    fun majorFaults(): Long? = runCatching {
        // Field 12 of /proc/self/stat; the fields after the command name's ")" start at field 3.
        val stat = File("/proc/self/stat").readText()
        stat.substringAfterLast(')').trim().split(' ')[9].toLong()
    }.getOrNull()

    /** One thread's time on a CPU, time runnable but waiting for one, major faults and nice value. */
    class ThreadStats(val ranNanos: Long, val waitedNanos: Long, val majorFaults: Long, val nice: Int)

    /** /proc/self/task/<id>/schedstat (run, wait) and stat (field 12 major faults, field 19 nice). */
    fun thread(threadId: Int): ThreadStats? = runCatching {
        val sched = File("/proc/self/task/$threadId/schedstat").readText().trim().split(' ')
        val stat = File("/proc/self/task/$threadId/stat").readText().substringAfterLast(')').trim().split(' ')
        ThreadStats(sched[0].toLong(), sched[1].toLong(), stat[9].toLong(), stat[16].toInt())
    }.getOrNull()

    /** How much of the process is in swap, in kB (VmSwap in /proc/self/status). */
    fun swapKb(): Long? = runCatching {
        File("/proc/self/status").useLines { lines ->
            lines.firstOrNull { it.startsWith("VmSwap:") }
                ?.substringAfter(':')?.trim()?.substringBefore(' ')?.toLong()
        }
    }.getOrNull()
}
