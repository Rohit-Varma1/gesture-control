package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/** Opt-in copies of the already-kept source. Never takes a screenshot of the display. */
internal class UnlockPictureAudit(
    context: Context,
    private val handler: Handler,
    private val canWrite: () -> Boolean,
    private val released: (Bitmap) -> Unit,
) {
    private data class Job(val source: Bitmap, val sourceId: Long, val session: Long, val detail: String)
    private val plan = UnlockPictureAuditPlan()
    private var session = 0L
    private val pending = ArrayDeque<Job>()
    private var writing: Job? = null
    private val root = context.getExternalFilesDir(null)?.let { File(it, "unlock-picture-audit") }
    private val workerDelegate = lazy {
        Executors.newSingleThreadExecutor { task -> Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "UnlockPictureAudit").apply { isDaemon = true } }
    }
    private val worker by workerDelegate
    @Volatile private var lastWrite = "none"
    private val writeWhenIdle = Runnable { writeNext() }
    private val expiry = Runnable {
        stop()
        worker.execute { deleteExpired() }
    }

    init {
        // An install/crash can outlive a timer. Only this diagnostic's expired session folders.
        if (root?.isDirectory == true) worker.execute { deleteExpired() }
    }

    @Synchronized fun arm(): String {
        stop()
        session = System.currentTimeMillis()
        plan.arm(SystemClock.elapsedRealtime())
        lastWrite = "none"
        handler.postDelayed(expiry, RETENTION_MILLIS)
        return "Armed source-picture audit session=$session for 5 plays, expires in 10 minutes"
    }

    @Synchronized fun stop() {
        plan.stop()
        handler.removeCallbacks(writeWhenIdle)
        handler.removeCallbacks(expiry)
        val abandoned = pending.map { it.source }
        pending.clear()
        abandoned.forEach(released)
    }

    @Synchronized fun release() {
        stop()
        if (workerDelegate.isInitialized()) worker.shutdown()
    }

    @Synchronized fun holds(source: Bitmap): Boolean =
        writing?.source === source || pending.any { it.source === source }

    @Synchronized fun status(): String =
        "pictureAudit session=$session remaining=${plan.remaining} queued=${pending.size} " +
            "writing=${writing != null} expiresInMs=${(plan.deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)} lastWrite=[$lastWrite]"

    @Synchronized fun observe(source: Bitmap, sourceId: Long, keptAt: Long, settings: UnlockSettings) {
        val decision = plan.take(sourceId, SystemClock.elapsedRealtime())
        if (decision == UnlockPictureAuditPlan.Decision.OFF) return
        val detail = "session=$session source=$sourceId keptAt=$keptAt usedAt=${System.currentTimeMillis()} " +
            "look=${settings.look.storageValue} strength=${settings.strengthPercent} speed=${settings.speedPercent} " +
            "size=${source.width}x${source.height} config=${source.config} colorSpace=${source.colorSpace} " +
            "remaining=${plan.remaining} decision=$decision"
        Log.i(UNLOCK_TAG, "Source picture audit: $detail")
        // Retain the exact immutable source, without copying/reading pixels during a play.
        // UnlockStage consults holds() before recycling a replaced source.
        if (decision == UnlockPictureAuditPlan.Decision.SAVE) pending += Job(source, sourceId, session, detail)
    }

    @Synchronized fun afterPlay() {
        if (pending.isEmpty() || writing != null) return
        handler.removeCallbacks(writeWhenIdle)
        handler.postDelayed(writeWhenIdle, 900L)
    }

    @Synchronized private fun writeNext() {
        if (pending.isEmpty() || writing != null) return
        if (!canWrite()) { afterPlay(); return }
        val job = pending.removeFirst()
        writing = job
        worker.execute {
            var software: Bitmap? = null
            val started = SystemClock.uptimeMillis()
            runCatching {
                val base = root ?: error("External app files unavailable")
                val dir = File(base, job.session.toString()).apply { check(isDirectory || mkdirs()) }
                software = job.source.copy(Bitmap.Config.ARGB_8888, false) ?: error("Software copy failed")
                val file = File(dir, "source-${job.sourceId}.png")
                file.outputStream().use { check(software!!.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                val duration = SystemClock.uptimeMillis() - started
                File(dir, "source-${job.sourceId}.txt").writeText("${job.detail} writeMs=$duration\n")
                lastWrite = "source=${job.sourceId} saved=${file.absolutePath} writeMs=$duration"
                Log.i(UNLOCK_TAG, "Source picture audit: $lastWrite")
            }.onFailure {
                lastWrite = "source=${job.sourceId} save failed: ${it.javaClass.simpleName}"
                Log.w(UNLOCK_TAG, "Source picture audit: $lastWrite", it)
            }
            software?.recycle()
            handler.post {
                synchronized(this) { writing = null }
                released(job.source)
                afterPlay()
            }
        }
    }

    private fun deleteExpired() {
        val now = System.currentTimeMillis()
        root?.listFiles()?.forEach { directory ->
            val created = directory.name.toLongOrNull()
            if (directory.isDirectory && created != null && now - created >= RETENTION_MILLIS) directory.deleteRecursively()
        }
    }

    private companion object { const val RETENTION_MILLIS = 3_600_000L }
}
