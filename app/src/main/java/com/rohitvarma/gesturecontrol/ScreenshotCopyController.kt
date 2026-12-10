package com.rohitvarma.gesturecontrol

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

/**
 * Copies every new screenshot to the clipboard as soon as it is saved, on any phone. It watches
 * the Screenshots folders in MediaStore rather than a screenshot toolbar, so captures from the
 * phone's own gestures and buttons count (Oppo's three-finger swipe, Samsung's keys) as well as
 * ours. It shows nothing itself: no button and no toast.
 *
 * A plain copy makes Pixel's SystemUI open its clipboard preview, which looks like the screenshot
 * toolbar, sits in the same corner and pushed the screenshot's own toolbar (with Delete) away.
 * SystemUI skips that preview only for a clip from the shell that asks it to, so the copy goes
 * through the Visual Recents Shiiki helper (shell); without Shiiki it falls back to a plain copy.
 */
internal class ScreenshotCopyController(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val resolver = context.contentResolver
    private var enabled = false
    private var generation = 0
    private var observed = false
    private var queryRunning = false
    private var queryAgain = false
    /** The newest screenshot already dealt with; anything at or below it is never copied. */
    private var floorId = -1L
    private var pendingSince = 0L
    private val helperBinding = ShizukuHelperBinding(taskSwitcherControlServiceArgs(context.packageName), handler)
    private val helper = helperBinding.connection(beforeBind = ::shiikiReady) { state ->
        if (state == HelperConnection.State.READY) flushWaitingCopy()
    }
    /** A screenshot waiting for the helper to connect, copied plainly if it doesn't in time. */
    private var waitingCopy: Uri? = null
    private val waitingTimeout = Runnable { waitingCopy?.let { waitingCopy = null; copy(it, quietly = false) } }
    private val check = Runnable { scan() }
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            if (!enabled) return
            // MediaStore sends a burst while a screenshot is written; one query after it settles.
            handler.removeCallbacks(check)
            handler.postDelayed(check, SETTLE_MILLIS)
        }
    }

    fun sync(settings: GestureControlSettings) {
        val wanted = settings.masterEnabled && settings.screenshotCopyEnabled && hasAccess(context)
        if (wanted == enabled) return
        enabled = wanted
        generation++
        floorId = -1L
        pendingSince = 0L
        handler.removeCallbacks(check)
        handler.removeCallbacks(waitingTimeout)
        waitingCopy = null
        if (observed) {
            resolver.unregisterContentObserver(observer)
            observed = false
        }
        if (!enabled) helper.stop() else if (shiikiReady()) helper.connect()
        if (enabled) {
            runCatching {
                resolver.registerContentObserver(ScreenshotDeleteController.COLLECTION, true, observer)
                observed = true
                scan()
            }.onFailure { Log.w(TAG, "Could not watch screenshots", it) }
        }
        Log.i(TAG, "enabled=$enabled")
    }

    fun destroy() {
        enabled = false
        generation++
        handler.removeCallbacksAndMessages(null)
        waitingCopy = null
        helper.stop()
        if (observed) resolver.unregisterContentObserver(observer)
        observed = false
        worker.shutdown()
    }

    private fun scan() {
        if (!enabled) return
        if (queryRunning) {
            queryAgain = true
            return
        }
        queryRunning = true
        val revision = generation
        worker.execute {
            val result = runCatching { ScreenshotDeleteController.queryLatest(resolver) }
            handler.post {
                queryRunning = false
                if (!enabled || revision != generation) return@post
                result.onSuccess { row -> handle(row) }.onFailure { Log.w(TAG, "Screenshot query failed", it) }
                if (queryAgain) {
                    queryAgain = false
                    scan()
                }
            }
        }
    }

    private fun handle(row: ScreenshotDeleteTarget?) {
        if (floorId < 0L) {
            // The first look only sets the baseline: screenshots from before are never copied.
            floorId = row?.id ?: 0L
            Log.i(TAG, "armed after id=$floorId")
            return
        }
        if (row == null || row.id <= floorId) return
        val nowSeconds = System.currentTimeMillis() / 1_000L
        if (row.pending) {
            // Still being written: look again shortly, but give up on a write that never finishes.
            val now = System.currentTimeMillis()
            if (pendingSince == 0L) pendingSince = now
            if (now - pendingSince < PENDING_GIVE_UP_MILLIS) handler.postDelayed(check, PENDING_RETRY_MILLIS)
            return
        }
        pendingSince = 0L
        floorId = row.id
        // An old picture arriving now (restored, synced or moved in) is not a new screenshot.
        if (nowSeconds - row.addedSeconds > FRESH_SECONDS) {
            Log.i(TAG, "skipped old id=${row.id}")
            return
        }
        val uri = ContentUris.withAppendedId(ScreenshotDeleteController.COLLECTION, row.id)
        Log.i(TAG, "new screenshot id=${row.id} owner=${row.owner}")
        if (helper.service != null) {
            copy(uri, quietly = true)
        } else if (shiikiReady()) {
            waitingCopy = uri
            helper.connect()
            handler.removeCallbacks(waitingTimeout)
            handler.postDelayed(waitingTimeout, HELPER_WAIT_MILLIS)
        } else {
            copy(uri, quietly = false)
        }
    }

    private fun flushWaitingCopy() {
        val uri = waitingCopy ?: return
        waitingCopy = null
        handler.removeCallbacks(waitingTimeout)
        copy(uri, quietly = true)
    }

    /** Copies off the main thread: the helper call is a binder round trip. */
    private fun copy(uri: Uri, quietly: Boolean) {
        if (!enabled) return
        val service = if (quietly) helper.service else null
        worker.execute {
            val mime = runCatching { resolver.getType(uri) }.getOrNull() ?: "image/png"
            val quiet = service != null && runCatching { service.setClipQuietly("Screenshot", mime, uri.toString()) }
                .onFailure { Log.w(TAG, "Quiet copy failed", it) }
                .getOrDefault(false)
            if (quiet) {
                Log.i(TAG, "copied quietly $uri")
                return@execute
            }
            runCatching {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard.setPrimaryClip(ClipData.newUri(resolver, "Screenshot", uri))
            }.onSuccess { Log.i(TAG, "copied $uri (with the clipboard preview)") }
                .onFailure { Log.w(TAG, "Could not copy $uri", it) }
        }
    }

    private fun shiikiReady(): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    companion object {
        private const val TAG = "GestureScreenshotCopy"
        private const val SETTLE_MILLIS = 150L
        private const val PENDING_RETRY_MILLIS = 250L
        private const val PENDING_GIVE_UP_MILLIS = 15_000L
        private const val FRESH_SECONDS = 30L
        private const val HELPER_WAIT_MILLIS = 1_500L

        /** Needs Android 13's photo permission; the screenshot query also needs Android 11+. */
        fun supported(): Boolean = Build.VERSION.SDK_INT >= 33

        fun hasAccess(context: Context): Boolean = supported() &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) ==
            PackageManager.PERMISSION_GRANTED
    }
}
