package com.rohitvarma.gesturecontrol

import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/**
 * Quick Controls' screen recording, run inside the shell helper with Android's own
 * `screenrecord` (what `adb shell screenrecord` uses): no permission prompt, no sound, no time
 * limit. A SIGINT makes it finish the MP4 properly; files written under /sdcard are indexed by
 * Android on close, so they appear in Photos without a scan.
 *
 * The recording is written down in [stateFile], so a helper that is replaced (an update) or
 * restarted adopts a recording still running instead of leaving it to record forever.
 */
internal class ShellScreenRecorder(
    private val touches: TouchMarks = SettingsTouchMarks,
    private val stateFile: File = STATE_FILE,
) {
    private var process: java.lang.Process? = null
    private var pid = 0
    private var path: String? = null
    private var startedAt = 0L

    /**
     * Android's "Show taps" as it was before this recording switched it on ([TouchMarks.UNSET] when it
     * had no value), or null when this recording left it alone. Put back whenever the recording ends.
     */
    private var touchesBefore: String? = null

    /** Whether Show taps was really switched on for the running recording (kept apart from a put-back still pending). */
    private var touchesOn = false

    init {
        adopt()
    }

    @Synchronized
    fun start(target: String, showTouches: Boolean = false): Boolean {
        if (isRunning()) return false
        if (!isAllowedPath(target)) {
            logWarn("Refused to record to $target")
            return false
        }
        File(target).parentFile?.mkdirs()
        // Touches on before the recorder starts, so the first touch in the video already shows. The earlier
        // value is written down first, so whatever ends this helper, the next one puts it back.
        // A put-back that failed after the last recording is tried again first; while it is still pending, its
        // saved value stays the one to put back (reading now would take the leftover "on" for his setting).
        val pending = touchesBefore?.let { restoreTouches() }
        if (pending != null && showTouches) {
            if (touches.write("1")) {
                touchesOn = true
                logInfo("Show taps on for the recording (still to be put back to $pending)")
            } else {
                logWarn("Couldn't switch Show taps on; recording without touches")
            }
        } else if (showTouches) {
            val before = touches.read()
            when {
                before == null -> logWarn("Couldn't read Show taps; recording without touches")
                !writeState(target, touchesKept = before) -> logWarn("Couldn't save Show taps; recording without touches")
                touches.write("1") -> {
                    touchesBefore = before
                    touchesOn = true
                    logInfo("Show taps on for the recording (it was $before)")
                }
                else -> {
                    runCatching { stateFile.delete() }
                    logWarn("Couldn't switch Show taps on; recording without touches")
                }
            }
        }
        val started = runCatching {
            ProcessBuilder(
                "/system/bin/sh", "-c",
                "echo \$\$; exec /system/bin/screenrecord --time-limit 0 \"\$0\"",
                target,
            ).redirectErrorStream(true).start()
        }.getOrElse {
            logWarn("Couldn't start screenrecord", it)
            startFailed()
            return false
        }
        val reader = started.inputStream.bufferedReader()
        val shellPid = runCatching { reader.readLine()?.trim()?.toInt() }.getOrNull()
        if (shellPid == null) {
            started.destroy()
            startFailed()
            return false
        }
        // Written down before the start check: a helper ended in it still adopts (and can stop) this recorder.
        writeState(target, recorderPid = shellPid, touchesKept = touchesBefore)
        // An error (no encoder, no space) ends it at once; give it a moment to say so.
        if (started.waitFor(START_CHECK_MILLIS, TimeUnit.MILLISECONDS)) {
            logWarn("screenrecord ended at once: ${runCatching { reader.readText() }.getOrDefault("")}")
            startFailed()
            return false
        }
        // Drain its output so a full pipe never stalls the recorder.
        Thread({ runCatching { reader.forEachLine { } } }, "screen-record-output").start()
        process = started
        pid = shellPid
        path = target
        startedAt = SystemClock.elapsedRealtime()
        writeState(target, recorderPid = pid, started = startedAt, touchesKept = touchesBefore)
        // A recorder that ends by itself (storage full, encoder gone) puts the touches back at once.
        Thread({
            runCatching { started.waitFor() }
            synchronized(this) {
                if (process === started) {
                    logWarn("screenrecord ended by itself (exit ${runCatching { started.exitValue() }.getOrNull()})")
                    clear()
                }
            }
        }, "screen-record-watch").apply { isDaemon = true }.start()
        logInfo("Recording to $target (pid $pid)")
        return true
    }

    /** Whether the running recording has Show taps on (false when it was asked for but could not be). */
    @Synchronized
    fun showsTouches(): Boolean = isRunning() && touchesOn

    /** Stops the recording and waits for the file to be finished; its path, or null. */
    @Synchronized
    fun stop(): String? {
        val target = path ?: return null
        val signalledAt = SystemClock.elapsedRealtime()
        if (pid > 0) Process.sendSignal(pid, SIGINT)
        val owned = process
        val finished = waitForFinish(owned, pid, File(target), signalledAt)
        if (!finished) {
            logWarn("screenrecord didn't finish in time; ending it")
            owned?.destroy() ?: Process.killProcess(pid)
        }
        clear()
        val file = File(target)
        logInfo("Recording stopped: $target (${file.length()} bytes)")
        return target.takeIf { file.length() > 0 }
    }

    @Synchronized
    fun startedAt(): Long = if (isRunning()) startedAt else 0L

    private fun isRunning(): Boolean {
        if (path == null) return false
        val alive = process?.isAlive ?: isScreenRecord(pid)
        if (!alive) clear()
        return alive
    }

    private fun clear() {
        val target = path
        process = null
        pid = 0
        path = null
        startedAt = 0L
        forgetState(target)
    }

    /** Puts the touches back; the state file goes only once nothing is left to put back. */
    private fun forgetState(target: String?) {
        touchesOn = false
        val left = restoreTouches()
        if (left == null) {
            runCatching { stateFile.delete() }
        } else {
            // Kept for the next helper (or the next stop) to try again.
            writeState(target ?: "", touchesKept = left)
        }
    }

    /** Written whole or not at all (a new file renamed over the old). */
    private fun writeState(target: String, recorderPid: Int = 0, started: Long = 0L, touchesKept: String?): Boolean =
        runCatching {
            val next = File(stateFile.path + ".new")
            next.writeText(listOf("$recorderPid", target, "$started", touchesKept.orEmpty()).joinToString("\t"))
            check(next.renameTo(stateFile))
        }.isSuccess

    private fun startFailed() {
        forgetState(null)
    }

    /**
     * Puts Android's "Show taps" back as it was before this recording, if the recording changed it.
     * The value still to put back when that failed, else null.
     */
    private fun restoreTouches(): String? {
        val before = touchesBefore ?: return null
        return if (touches.write(before)) {
            touchesBefore = null
            logInfo("Show taps put back to $before")
            null
        } else {
            logWarn("Couldn't put Show taps back to $before; will try again")
            before
        }
    }

    /** Takes over a recording an earlier helper started and didn't stop. */
    private fun adopt() {
        val fields = runCatching { stateFile.readText().split('\t') }.getOrNull() ?: return
        val adoptedPid = fields.getOrNull(0)?.toIntOrNull()
        val adoptedPath = fields.getOrNull(1)
        val adoptedStart = fields.getOrNull(2)?.toLongOrNull()
        touchesBefore = fields.getOrNull(3)?.takeIf { TouchMarks.isValid(it) }
        if (adoptedPid == null || adoptedPath == null || adoptedStart == null || !isScreenRecord(adoptedPid)) {
            // The recording ended while no helper watched it: its touches go back now.
            forgetState(null)
            return
        }
        pid = adoptedPid
        path = adoptedPath
        touchesOn = touchesBefore != null
        // Adopted in its first moments (before its start was written): timed from now.
        startedAt = adoptedStart.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
        logInfo("Adopted a running recording to $adoptedPath (pid $adoptedPid)")
    }

    /**
     * Waits until the recorder has exited or its MP4 is complete, whichever comes first. Samsung's
     * `screenrecord` finishes the file within a few ms of the SIGINT and then waits 5 s for a Knox
     * service ("knoxztinternal") that isn't there before it exits (seen on the Fold, 2026-11-17):
     * waiting for the exit kept the chip up for 5 s and the taps in between were ignored. A file that
     * is complete on two reads in a row is finished; the recorder is then ended so a new recording
     * can start at once.
     */
    private fun waitForFinish(owned: java.lang.Process?, target: Int, file: File, signalledAt: Long): Boolean {
        val deadline = signalledAt + STOP_WAIT_MILLIS
        var completeReads = 0
        while (SystemClock.elapsedRealtime() < deadline) {
            val alive = owned?.isAlive ?: isScreenRecord(target)
            if (!alive) {
                logInfo("screenrecord exited ${SystemClock.elapsedRealtime() - signalledAt} ms after the stop signal")
                return true
            }
            completeReads = if (Mp4File.isComplete(file)) completeReads + 1 else 0
            if (completeReads >= 2) {
                logInfo("MP4 complete ${SystemClock.elapsedRealtime() - signalledAt} ms after the stop signal; " +
                    "screenrecord still running, ending it")
                owned?.destroy() ?: Process.killProcess(target)
                return true
            }
            SystemClock.sleep(POLL_MILLIS)
        }
        return false
    }

    companion object {
        private const val TAG = "GestureScreenRecord"

        // Safe in plain JVM unit tests, where android.util.Log is not there.
        private fun logInfo(message: String) {
            runCatching { Log.i(TAG, message) }
        }

        private fun logWarn(message: String, error: Throwable? = null) {
            runCatching { Log.w(TAG, message, error) }
        }
        private const val SIGINT = 2
        private const val START_CHECK_MILLIS = 400L
        private const val STOP_WAIT_MILLIS = 8_000L
        private const val POLL_MILLIS = 50L
        private val STATE_FILE = File("/data/local/tmp/gesture_control_screen_record")
        const val MOVIES_DIR = "/sdcard/Movies"

        /** Only MP4s directly in Movies: the helper runs as the shell and must not write elsewhere. */
        fun isAllowedPath(target: String): Boolean {
            val file = File(target)
            return file.parent == MOVIES_DIR && file.name.endsWith(".mp4") &&
                !file.name.startsWith(".") && "/" !in file.name
        }

        private fun isScreenRecord(target: Int): Boolean = target > 0 &&
            runCatching { File("/proc/$target/cmdline").readText() }.getOrDefault("").contains("screenrecord")
    }
}

/**
 * Show taps held on for a recording the helper doesn't run itself (the Oppo's screen capture). Each start
 * request holds it with its own token: on at the first [hold], back to its earlier value when the last
 * holder lets go ([release] with its token), when every holder's app dies, or at [release] of all.
 * The earlier value is written down before the change, so a helper that ends still gets it put back by
 * the next one.
 */
internal class TouchHold(
    private val touches: TouchMarks = SettingsTouchMarks,
    private val stateFile: File = File("/data/local/tmp/gesture_control_touch_hold"),
    private val clock: () -> Long = { System.currentTimeMillis() },
    // Test seam: runs right after the earlier value is saved, before Show taps changes.
    private val afterSave: () -> Unit = {},
    // What the held setting is called in the log ("Screen-share protection off" for the Oppo's second hold).
    private val name: String = "Show taps",
    // Runs a put-back retry later (test seam).
    private val retryLater: (Long, () -> Unit) -> Unit = { delay, run ->
        Thread { runCatching { Thread.sleep(delay) }; run() }.apply { isDaemon = true }.start()
    },
) {
    companion object {
        const val DROPPED_KEEP_MILLIS = 60_000L
        const val PUT_BACK_RETRY_MILLIS = 2_000L
        const val PUT_BACK_RETRIES = 15
    }

    private var before: String? = null
    private val holders = LinkedHashMap<android.os.IBinder, android.os.IBinder.DeathRecipient>()
    // Tokens that already let go (their request ended, maybe before its hold arrived): never held again. Added
    // without waiting for the lock, so a hold still on its way sees it before it writes. Each is kept for
    // DROPPED_KEEP_MILLIS (longer than any hold can take), then forgotten.
    private val dropped = java.util.concurrent.ConcurrentHashMap<android.os.IBinder, Long>()

    private fun isDropped(holder: android.os.IBinder?): Boolean = holder != null && dropped.containsKey(holder)

    private fun forgetOldDropped() {
        val now = clock()
        dropped.entries.removeIf { now - it.value > DROPPED_KEEP_MILLIS }
    }

    @Synchronized
    fun droppedCount(): Int = dropped.size

    @Synchronized
    fun hold(holder: android.os.IBinder?): Boolean {
        forgetOldDropped()
        if (isDropped(holder)) {
            log("$name not held: its request already ended")
            return false
        }
        if (before == null) {
            putBackLeftover()
            // A value an earlier helper could not put back stays the one to put back (reading now would take
            // the leftover "on" for his setting).
            val left = leftover()
            if (left != null) {
                if (isDropped(holder)) return false
                if (!touches.write("1")) return false
                before = left
                log("$name held on (still to be put back to $left)")
            } else {
                val now = touches.read() ?: return false
                if (isDropped(holder)) {
                    log("$name not held: its request ended while reading it")
                    return false
                }
                if (!runCatching { stateFile.writeText(now) }.isSuccess) return false
                afterSave()
                // Checked again right before the change: a cancel that came while saving wins.
                if (isDropped(holder)) {
                    runCatching { stateFile.delete() }
                    log("$name not held: its request ended while saving it")
                    return false
                }
                if (!touches.write("1")) {
                    runCatching { stateFile.delete() }
                    return false
                }
                before = now
                log("$name held on (it was $now)")
            }
        } else if (isDropped(holder)) {
            return false
        } else if (!touches.write("1")) {
            return false
        }
        if (holder != null && holder !in holders) {
            val death = android.os.IBinder.DeathRecipient { release(holder, "the app holding it ended") }
            if (runCatching { holder.linkToDeath(death, 0) }.isFailure) {
                // The app ended while asking: nobody would let go of this one.
                if (holders.isEmpty()) putBack("the app holding it ended while asking")
                return false
            }
            holders[holder] = death
            log("$name holders: ${holders.size}")
        }
        return true
    }

    /** One holder lets go; Show taps goes back only when no holder is left. */
    fun release(holder: android.os.IBinder, why: String) {
        dropped[holder] = clock()
        releaseLocked(holder, why)
    }

    @Synchronized
    private fun releaseLocked(holder: android.os.IBinder, why: String) {
        holders.remove(holder)?.let { runCatching { holder.unlinkToDeath(it, 0) } }
        forgetOldDropped()
        if (holders.isEmpty()) putBack(why) else log("$name kept on for ${holders.size} other holder(s) ($why)")
    }

    /** Every holder lets go. */
    @Synchronized
    fun release(why: String) {
        for ((holder, death) in holders) runCatching { holder.unlinkToDeath(death, 0) }
        holders.clear()
        putBack(why)
    }

    private fun putBack(why: String) {
        val earlier = before ?: return
        if (touches.write(earlier)) {
            before = null
            runCatching { stateFile.delete() }
            log("$name put back to $earlier ($why)")
        } else {
            log("Couldn't put $name back to $earlier ($why); trying again")
            retryPutBack(earlier, 1)
        }
    }

    // A failed put-back is tried again (every 2 s, 15 times) while nobody holds it; the next helper still puts
    // a leftover back after that.
    private fun retryPutBack(earlier: String, attempt: Int) {
        if (attempt > PUT_BACK_RETRIES) return
        retryLater(PUT_BACK_RETRY_MILLIS) {
            synchronized(this) {
                if (before != earlier || holders.isNotEmpty()) return@synchronized
                if (touches.write(earlier)) {
                    before = null
                    runCatching { stateFile.delete() }
                    log("$name put back to $earlier (try ${attempt + 1})")
                } else {
                    retryPutBack(earlier, attempt + 1)
                }
            }
        }
    }

    /** A value left by an earlier helper (or a failed put-back) goes back now. */
    @Synchronized
    fun putBackLeftover() {
        if (before != null) return
        val left = leftover()
        if (left == null) {
            runCatching { stateFile.delete() }
            return
        }
        if (touches.write(left)) {
            runCatching { stateFile.delete() }
            log("$name put back to $left (left by an earlier helper)")
        } else {
            log("Couldn't put $name back to $left (left by an earlier helper); trying again")
            retryLeftover(left, 1)
        }
    }

    // A leftover that couldn't be put back is tried again while nobody holds it (a hold takes it over).
    private fun retryLeftover(left: String, attempt: Int) {
        if (attempt > PUT_BACK_RETRIES) return
        retryLater(PUT_BACK_RETRY_MILLIS) {
            synchronized(this) {
                if (before != null || leftover() != left) return@synchronized
                if (touches.write(left)) {
                    runCatching { stateFile.delete() }
                    log("$name put back to $left (left by an earlier helper, try ${attempt + 1})")
                } else {
                    retryLeftover(left, attempt + 1)
                }
            }
        }
    }

    @Synchronized
    fun holding(): Boolean = before != null

    @Synchronized
    fun holderCount(): Int = holders.size

    private fun leftover(): String? =
        runCatching { stateFile.readText().trim() }.getOrNull()?.takeIf { TouchMarks.isValid(it) }

    private fun log(message: String) {
        runCatching { Log.i("GestureScreenRecord", message) }
    }
}

/** Android's "Show taps" (Settings.System show_touches), read and written as the shell helper. */
internal interface TouchMarks {
    /** "0", "1" or [UNSET]; null when it could not be read. */
    fun read(): String?

    /** "0", "1" or [UNSET] (deletes the value); whether it was written. */
    fun write(value: String): Boolean

    companion object {
        const val UNSET = "unset"

        fun isValid(value: String): Boolean = value == "0" || value == "1" || value == UNSET
    }
}

internal object SettingsTouchMarks : TouchMarks by SettingsSwitchMarks("system", "show_touches")

/** A 0/1 setting (or unset) in one of Android's settings tables, read and written as the shell helper. */
internal class SettingsSwitchMarks(private val table: String, private val key: String) : TouchMarks {

    override fun read(): String? {
        val (exit, output) = settings("get", table, key) ?: return null
        if (exit != 0) return null
        return when (val value = output.trim()) {
            "null", "" -> TouchMarks.UNSET
            "0", "1" -> value
            // Anything else is not understood: treated as unreadable, so it is never overwritten.
            else -> null
        }
    }

    override fun write(value: String): Boolean {
        if (!TouchMarks.isValid(value)) return false
        val result = if (value == TouchMarks.UNSET) {
            settings("delete", table, key)
        } else {
            settings("put", table, key, value)
        }
        return result?.first == 0
    }

    private fun settings(vararg args: String): Pair<Int, String>? = runCatching {
        val process = ProcessBuilder(listOf("/system/bin/settings") + args).redirectErrorStream(true).start()
        // Waited for first (its answer is a few bytes, far under a pipe's size), so a hung command can't stall a start or stop.
        if (!process.waitFor(5, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return null
        }
        process.exitValue() to process.inputStream.bufferedReader().readText()
    }.getOrNull()
}

/**
 * Whether an MP4 is finished: its top-level boxes tile the file exactly and one of them is the
 * index (moov). While it is being written the moov is missing, and until the writer trims its
 * preallocated tail, zero bytes follow the last box.
 */
internal object Mp4File {
    fun isComplete(file: File): Boolean = runCatching {
        RandomAccessFile(file, "r").use { isComplete(it.length()) { at, buffer -> it.seek(at); it.readFully(buffer) } }
    }.getOrDefault(false)

    fun isComplete(length: Long, read: (Long, ByteArray) -> Unit): Boolean {
        if (length < 16) return false
        val header = ByteArray(16)
        var at = 0L
        var sawIndex = false
        while (at < length) {
            if (length - at < 8) return false
            val wanted = if (length - at >= 16) 16 else 8
            val part = if (wanted == 16) header else header.copyOf(8)
            read(at, part)
            var size = u32(part, 0)
            val type = String(part, 4, 4, Charsets.ISO_8859_1)
            if (type.any { it.code !in 0x20..0x7E }) return false
            if (size == 1L) {
                if (wanted < 16) return false
                size = (u32(part, 8) shl 32) or u32(part, 12)
            }
            if (size < 8) return false
            if (type == "moov") sawIndex = true
            at += size
        }
        return at == length && sawIndex
    }

    private fun u32(bytes: ByteArray, at: Int): Long =
        ((bytes[at].toLong() and 0xFF) shl 24) or ((bytes[at + 1].toLong() and 0xFF) shl 16) or
            ((bytes[at + 2].toLong() and 0xFF) shl 8) or (bytes[at + 3].toLong() and 0xFF)
}
