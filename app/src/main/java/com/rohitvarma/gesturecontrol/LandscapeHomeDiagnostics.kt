package com.rohitvarma.gesturecontrol

import android.content.Context
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.io.PrintWriter
import java.time.Instant
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** No disk writes, unbounded queues, or waits on the gesture / Accessibility thread. */
internal object LandscapeHomeDiagnostics {
    const val DIRECTORY = "landscape-home-diagnostics"
    private val dropped = AtomicLong()
    private val writeFailures = AtomicLong()
    private val worker = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(256),
        { runnable -> Thread(runnable, "LandscapeHomeDiagnostics").apply { isDaemon = true } },
        { _, _ -> dropped.incrementAndGet() },
    )

    @Volatile private var journal: LandscapeHomeJournal? = null

    @Synchronized
    private fun journal(context: Context): LandscapeHomeJournal = journal
        ?: LandscapeHomeJournal(File(context.filesDir, DIRECTORY)).also { journal = it }

    fun record(context: Context, event: String, details: String) {
        val app = context.applicationContext
        val wallTime = System.currentTimeMillis()
        val uptime = SystemClock.uptimeMillis()
        val pid = Process.myPid()
        worker.execute {
            runCatching {
                val skipped = dropped.getAndSet(0)
                journal(app).append(
                    "${Instant.ofEpochMilli(wallTime)} uptimeMs=$uptime " +
                        "version=${BuildConfig.VERSION_NAME} pid=$pid event=$event " +
                        "dropped=$skipped $details",
                )
            }.onFailure { writeFailures.incrementAndGet() }
        }
    }

    fun dump(context: Context, writer: PrintWriter, limit: Int) {
        writer.println("LandscapeHome history: files/$DIRECTORY/{previous,current}.log (1 MiB maximum)")
        writer.println("LandscapeHome logging queued=${worker.queue.size} dropped=${dropped.get()} writeFailures=${writeFailures.get()}")
        runCatching { journal(context).recent(limit).forEach(writer::println) }
            .onFailure { writer.println("LandscapeHome history unavailable: ${it.javaClass.simpleName}") }
    }
}

/**
 * Keeps only the helper fields that describe the reader's state. `lastInputAgeMs` and the
 * cumulative `rawAttempts` counter change on every query, so leaving them in would make the
 * one-minute health check write a record every minute and rotate real gesture history out of the
 * bounded journal. `lastRaw` is omitted for the same reason; the raw strokes have their own records.
 */
internal fun landscapeMonitorHealthSignature(status: String): String = status
    .split(' ')
    .filter { field ->
        field.startsWith("monitoring=") ||
            field.startsWith("rotation=") ||
            field.startsWith("readers=") ||
            field.startsWith("callbackFailures=") ||
            field.startsWith("readerError=") ||
            field.startsWith("callbackError=") ||
            field.startsWith("queryError=") ||
            field == "helper=absent"
    }
    .joinToString(" ")
