package com.rohitvarma.gesturecontrol

import android.Manifest
import android.animation.ValueAnimator
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlin.math.abs

/** Opt-in Pixel prototype. Resolves only visible screenshot controls inside a SystemUI system window. */
internal class ScreenshotDeleteController(private val service: AccessibilityService) {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val wm = service.getSystemService(WindowManager::class.java)
    private val resolver = service.contentResolver
    val obstructsHomePicture: Boolean get() = button != null || bridge != null || screenshotWindowId != null

    private var enabled = false
    private var generation = 0
    private var queryRunning = false
    private var baselineReady = false
    private var floorId = Long.MAX_VALUE
    private var latest: ScreenshotDeleteTarget? = null
    private var sessionStart = 0L
    private var screenshotWindowId: Int? = null
    private var lastWindowGone = 0L
    private var scheduledAt = Long.MAX_VALUE
    private var refreshAfterQuery = false
    private var mediaRevision = 0L
    private var validatedMediaRevision = -1L
    private var lastReadyId: Long? = null
    private var windowSeenAt = 0L
    private var button: TrashButton? = null
    private var bridge: ToolbarBridge? = null
    private var entranceAnimator: ValueAnimator? = null
    private var measuredPlacement: ToolbarPlacement? = null
    private var acceptedPlacement: ToolbarPlacement? = null
    private var placementStableSince = 0L
    private data class ToolbarPlacement(
        val x: Int, val y: Int, val size: Int, val padding: Int, val join: BridgeGeometry?,
    ) {
        fun nearlyEquals(other: ToolbarPlacement): Boolean =
            abs(x - other.x) <= 1 && abs(y - other.y) <= 1 && abs(size - other.size) <= 1 &&
                padding == other.padding && when {
                    join == null -> other.join == null
                    other.join == null -> false
                    else -> abs(join.x - other.join.x) <= 1 && abs(join.y - other.join.y) <= 1 &&
                        abs(join.width - other.join.width) <= 1 && abs(join.height - other.join.height) <= 1 &&
                        abs(join.radius - other.join.radius) <= 1
                }
    }
    private data class BridgeGeometry(val x: Int, val y: Int, val width: Int, val height: Int, val radius: Float)
    private var offered: ScreenshotDeleteTarget? = null
    private data class QueuedDelete(val windowId: Int, val started: Long, val targetId: Long?, val deadline: Long)
    private var queuedDelete: QueuedDelete? = null
    private var deleting = false
    private var observed = false
    private val tick = Runnable { scheduledAt = Long.MAX_VALUE; refresh() }
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            if (!enabled) return
            // Keep the toolbar extension visible, but invalidate the actionable image until
            // the observer query completes. Indexing notifications must not restart a debounce.
            mediaRevision++
            offered = null
            // A tap while indexing is queued for this capture, never discarded.
            scan(refreshAfter = true)
            schedule(0)
        }
    }

    fun sync(settings: GestureControlSettings) {
        val wanted = settings.masterEnabled && settings.screenshotDeleteEnabled &&
            android.os.Build.VERSION.SDK_INT >= 34 &&
            isGooglePixelDevice(android.os.Build.MANUFACTURER, android.os.Build.BRAND) &&
            ContextCompat.checkSelfPermission(service, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
        if (wanted == enabled) return
        enabled = wanted
        generation++
        baselineReady = false
        mediaRevision++
        deleting = false
        queuedDelete = null
        latest = null
        screenshotWindowId = null
        hide()
        handler.removeCallbacks(tick)
        scheduledAt = Long.MAX_VALUE
        if (observed) { resolver.unregisterContentObserver(observer); observed = false }
        if (enabled) {
            runCatching {
                resolver.registerContentObserver(COLLECTION, true, observer)
                observed = true
                scan()
            }.onFailure { fail(it) }
        }
        Log.i(TAG, "enabled=$enabled")
    }

    fun onAccessibilityEvent() {
        if (!enabled) return
        // Window events also cover captures from hardware keys, Quick Tap and three fingers.
        schedule(0)
    }

    fun onConfigurationChanged() {
        retire()
        if (enabled) schedule(200)
    }

    fun destroy() {
        enabled = false
        generation++
        handler.removeCallbacksAndMessages(null)
        if (observed) resolver.unregisterContentObserver(observer)
        observed = false
        hide()
        worker.shutdown()
    }

    private fun schedule(delay: Long) {
        val due = SystemClock.uptimeMillis() + delay
        // A later event must never postpone an already scheduled refresh.
        if (due >= scheduledAt) return
        handler.removeCallbacks(tick)
        scheduledAt = due
        handler.postAtTime(tick, due)
    }

    private fun retire() {
        queuedDelete = null
        deleting = false
        latest?.let { floorId = maxOf(floorId, it.id) }
        latest = null
        screenshotWindowId = null
        lastWindowGone = System.currentTimeMillis()
        hide()
    }

    private fun hide(resetPlacement: Boolean = true) {
        entranceAnimator?.cancel()
        entranceAnimator = null
        if (resetPlacement) {
            measuredPlacement = null
            acceptedPlacement = null
        }
        button?.let { runCatching { wm.removeViewImmediate(it) } }
        button = null
        bridge?.let { runCatching { wm.removeViewImmediate(it) } }
        bridge = null
        offered = null
    }

    private fun refresh() {
        if (!enabled || Build.VERSION.SDK_INT < 30) return
        if (service.getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            retire()
            return
        }
        val window = findScreenshotWindow()
        if (window == null) {
            if (screenshotWindowId != null) retire() else hide()
            return
        }
        if (screenshotWindowId != window.id) {
            screenshotWindowId = window.id
            sessionStart = maxOf(System.currentTimeMillis() - 500, lastWindowGone)
            windowSeenAt = SystemClock.uptimeMillis()
            Log.i(TAG, "screenshot window=${window.id}")
        }
        schedule(80)
        if (!baselineReady || latest == null || latest?.pending == true ||
            validatedMediaRevision != mediaRevision) scan()
        if (deleting) { hide(); return }
        // Rendering does not wait for the file to finish saving. An unfinished capture is
        // represented by the same button; early taps wait for this exact capture to save.
        val target = latest?.takeIf { baselineReady && validatedMediaRevision == mediaRevision &&
            it.eligible(floorId, sessionStart) }
        queuedDelete?.let { request ->
            val expired = SystemClock.uptimeMillis() > request.deadline
            val changed = request.windowId != window.id || request.started != sessionStart ||
                (request.targetId != null && latest != null && request.targetId != latest?.id)
            if (expired || changed) {
                queuedDelete = null
                Log.i(TAG, "queued tap cancelled expired=$expired changed=$changed")
                Toast.makeText(service, "Screenshot changed or is still saving · tap Delete again", Toast.LENGTH_SHORT).show()
            } else if (target != null) {
                queuedDelete = null
                deleteOffered(target)
                return
            }
        }
        val root = window.root ?: return
        try {
            if (root.packageName?.toString() != "com.android.systemui") return
            val bar = bounds(root, "actions_container_background") ?: return
            val actions = bounds(root, "actions_container") ?: return
            val preview = bounds(root, "screenshot_preview") ?: return
            val frame = wm.currentWindowMetrics.bounds
            val density = service.resources.displayMetrics.density
            // The entering row is initially clipped by the bottom of the display. Do not
            // mistake that sliver for the button diameter and flash a miniature control.
            if (actions.height() < (46 * density).roundToInt()) return
            val diameter = maxOf(actions.height(), (48 * density).roundToInt())
            val padding = (8 * density).roundToInt()
            val size = diameter + padding * 2
            val gap = (12 * density).roundToInt()
            // Continue the existing 12dp icon spacing. The non-touchable bridge fills the
            // old rounded end without intercepting or repainting the last native button.
            var x = actions.right + gap - padding
            var y = actions.top - padding
            var join: BridgeGeometry? = null
            if (x + size <= frame.width() - padding) {
                val bridgeX = actions.right - diameter / 2
                join = BridgeGeometry(bridgeX, y, x - bridgeX, size, diameter / 2f)
            } else {
                x = (preview.right + gap).coerceAtMost(frame.width() - size - padding)
                y = bar.top - size - padding
            }
            x = x.coerceAtLeast(padding)
            y = y.coerceIn(0, (frame.height() - size).coerceAtLeast(0))
            val placement = settledPlacement(ToolbarPlacement(x, y, size, padding, join)) ?: return
            show(target, placement.x, placement.y, placement.size, placement.padding, placement.join)
        } finally { root.recycle() }
    }

    private fun settledPlacement(next: ToolbarPlacement): ToolbarPlacement? {
        val now = SystemClock.uptimeMillis()
        val previous = measuredPlacement
        if (previous == null || !previous.nearlyEquals(next)) {
            measuredPlacement = next
            placementStableSince = now
            // Accessibility bounds are sampled, not native animation frames. Never move a
            // visible extension through those coarse samples; rejoin only when the row rests.
            acceptedPlacement = null
            if (button != null || bridge != null) hide(resetPlacement = false)
            return null
        }
        if (now - placementStableSince < 64L) return null
        return acceptedPlacement ?: previous.also { acceptedPlacement = it }
    }

    private fun fadeInToolbar(view: TrashButton) {
        val decoration = bridge
        entranceAnimator?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = 1f
            decoration?.alpha = 1f
            return
        }
        view.alpha = 0f
        decoration?.alpha = 0f
        entranceAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 120L
            addUpdateListener {
                val opacity = it.animatedValue as Float
                view.alpha = opacity
                decoration?.alpha = opacity
            }
            start()
        }
    }

    // SystemUI can retain the visible preview while focus changes during a tap.
    // Scope by its system window, package and visible screenshot resource instead.
    private fun findScreenshotWindow(): android.view.accessibility.AccessibilityWindowInfo? =
        service.windows.firstOrNull { window ->
            if (window.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM) {
                false
            } else {
                val root = window.root
                if (root == null) false else try {
                    root.packageName?.toString() == "com.android.systemui" &&
                        bounds(root, "screenshot_preview") != null
                } finally { root.recycle() }
            }
        }

    private fun bounds(root: AccessibilityNodeInfo, id: String): Rect? {
        val nodes = root.findAccessibilityNodeInfosByViewId("com.android.systemui:id/$id")
        try {
            return nodes.firstOrNull { it.isVisibleToUser }?.let { node ->
                Rect().also(node::getBoundsInScreen).takeUnless { it.isEmpty }
            }
        } finally { nodes.forEach { it.recycle() } }
    }

    private fun show(target: ScreenshotDeleteTarget?, x: Int, y: Int, size: Int, padding: Int, join: BridgeGeometry?) {
        if (Build.VERSION.SDK_INT < 30) return
        offered = target
        if (target != null && target.id != lastReadyId) {
            lastReadyId = target.id
            Log.i(TAG, "button ready id=${target.id} afterWindowMs=${SystemClock.uptimeMillis() - windowSeenAt}")
        }
        val existing = button
        val params = WindowManager.LayoutParams(size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = x; this.y = y
            setFitInsetsTypes(0)
            title = "Screenshot delete shortcut"
        }
        syncBridge(join)
        if (existing != null) {
            existing.isEnabled = true
            existing.contentDescription = if (target == null) "Saving screenshot" else "Delete screenshot"
            existing.setJoined(join != null)
            existing.visibility = View.VISIBLE
            val old = existing.layoutParams as WindowManager.LayoutParams
            if (old.x != x || old.y != y || old.width != size) wm.updateViewLayout(existing, params)
            return
        }
        val view = TrashButton(padding).apply {
            setJoined(join != null)
            isEnabled = true
            contentDescription = if (target == null) "Saving screenshot" else "Delete screenshot"
            setOnClickListener { requestDelete() }
        }
        runCatching { wm.addView(view, params); button = view }
            .onSuccess {
                fadeInToolbar(view)
                Log.i(TAG, "button shown id=${target?.id} afterWindowMs=${SystemClock.uptimeMillis() - windowSeenAt} x=$x y=$y size=$size")
            }
            .onFailure { hide(); Log.w(TAG, "Could not show shortcut", it) }
    }

    private fun scan(refreshAfter: Boolean = false) {
        refreshAfterQuery = refreshAfterQuery || refreshAfter
        if (queryRunning || !enabled) return
        queryRunning = true
        val queryMediaRevision = mediaRevision
        val revision = generation
        worker.execute {
            val result = runCatching { queryLatest(resolver) }
            handler.post {
                queryRunning = false
                if (!enabled || revision != generation) { if (enabled) scan(); return@post }
                if (queryMediaRevision != mediaRevision) {
                    // A write happened during this query. Do not re-enable a stale image.
                    scan(refreshAfter = true)
                    return@post
                }
                var needsRefresh = refreshAfterQuery
                refreshAfterQuery = false
                result.onSuccess { row ->
                    validatedMediaRevision = queryMediaRevision
                    if (!baselineReady) {
                        floorId = row?.id ?: 0L
                        baselineReady = true
                        needsRefresh = true
                        Log.i(TAG, "armed after id=$floorId")
                    } else {
                        val next = row?.takeIf { it.id > floorId }
                        if (next != latest) {
                            needsRefresh = true
                            if (next != null) Log.i(TAG, "capture id=${next.id} pending=${next.pending}")
                            latest = next
                        }
                    }
                    if (needsRefresh) schedule(0)
                }.onFailure { fail(it) }
            }
        }
    }

    private fun requestDelete() {
        if (deleting || queuedDelete != null) return
        val windowId = screenshotWindowId ?: return
        val target = offered
        Log.i(TAG, "delete tap window=$windowId offered=${target?.id} latest=${latest?.id} pending=${latest?.pending}")
        if (target != null) {
            deleteOffered(target)
        } else {
            queuedDelete = QueuedDelete(windowId, sessionStart, latest?.id,
                SystemClock.uptimeMillis() + 3000)
            scan(refreshAfter = true)
            schedule(0)
        }
    }

    private fun deleteOffered(target: ScreenshotDeleteTarget) {
        if (deleting) return
        deleting = true
        val revision = generation
        val windowId = screenshotWindowId
        button?.isEnabled = false
        worker.execute {
            // Re-query on tap: never delete the previous capture after a rapid second screenshot.
            val checked = runCatching { queryLatest(resolver) }
            handler.post {
                deleting = false
                if (!enabled || revision != generation) return@post
                val current = checked.getOrNull()
                val visible = findScreenshotWindow()?.id == windowId
                if (!visible || current != target || !target.eligible(floorId, sessionStart)) {
                    Log.w(TAG, "delete rejected id=${target.id} visible=$visible current=${current?.id} floor=$floorId", checked.exceptionOrNull())
                    hide()
                    Toast.makeText(service, "Screenshot changed · tap its new delete button", Toast.LENGTH_SHORT).show()
                    schedule(100)
                    return@post
                }
                deleting = true
                floorId = target.id
                hide()
                val uri = ContentUris.withAppendedId(COLLECTION, target.id)
                dismissPreview(windowId, target, revision) {
                    handler.postDelayed({
                        if (!enabled || revision != generation) return@postDelayed
                        // Its own affinity-free temporary task keeps MainActivity in the background.
                        Log.i(TAG, "launch trash id=${target.id}")
                        ScreenshotDeleteActivity.pendingUri = uri
                        runCatching {
                            service.startActivity(Intent(service, ScreenshotDeleteActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                                    Intent.FLAG_ACTIVITY_NO_ANIMATION))
                        }.onFailure { ScreenshotDeleteActivity.pendingUri = null; fail(it) }
                    }, 200)
                }
            }
        }
    }

    private fun dismissPreview(windowId: Int?, target: ScreenshotDeleteTarget, revision: Int,
        attempt: Int = 1, onDismissed: () -> Unit) {
        if (!enabled || revision != generation) return
        val window = findScreenshotWindow()?.takeIf { it.id == windowId }
        val root = window?.root
        val preview = if (root == null) null else try {
            bounds(root, "screenshot_preview")
        } finally { root.recycle() }
        if (preview == null) { onDismissed(); return }
        // Never gesture at a newer capture, including SystemUI reusing the same window.
        worker.execute {
            val current = runCatching { queryLatest(resolver) }.getOrNull()
            handler.post {
                if (!enabled || revision != generation) return@post
                if (current != target || findScreenshotWindow()?.id != windowId) {
                    Log.i(TAG, "skip dismissal id=${target.id}: capture/window changed")
                    onDismissed()
                    return@post
                }
                val path = Path().apply {
                    moveTo(preview.right - 12 * service.resources.displayMetrics.density, preview.exactCenterY())
                    lineTo(1f, preview.exactCenterY())
                }
                val gesture = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0, 140)).build()
                var finished = false
                fun check(result: String) {
                    if (finished) return
                    finished = true
                    handler.postDelayed({
                        if (!enabled || revision != generation) return@postDelayed
                        val remains = findScreenshotWindow()?.id == windowId
                        Log.i(TAG, "dismiss id=${target.id} attempt=$attempt result=$result remains=$remains")
                        if (remains && attempt < 3) {
                            dismissPreview(windowId, target, revision, attempt + 1, onDismissed)
                        } else {
                            // File deletion must still run if SystemUI refuses the gesture.
                            onDismissed()
                        }
                    }, 180)
                }
                val started = service.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) = check("completed")
                    override fun onCancelled(gestureDescription: GestureDescription?) = check("cancelled")
                }, handler)
                if (!started) check("rejected")
                // A missing callback must not prevent the accepted Trash request.
                handler.postDelayed({ check("timeout") }, 500)
            }
        }
    }

    private fun fail(error: Throwable) {
        hide()
        Log.w(TAG, "Screenshot access unavailable", error)
    }

    private fun syncBridge(geometry: BridgeGeometry?) {
        if (Build.VERSION.SDK_INT < 30) return
        if (geometry == null) {
            bridge?.let { runCatching { wm.removeViewImmediate(it) } }
            bridge = null
            return
        }
        val params = WindowManager.LayoutParams(geometry.width, geometry.height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = geometry.x; y = geometry.y
            setFitInsetsTypes(0)
            title = "Screenshot toolbar extension"
        }
        val existing = bridge
        if (existing == null) {
            val view = ToolbarBridge(geometry.radius)
            runCatching { wm.addView(view, params); bridge = view }
                .onFailure { Log.w(TAG, "Could not join toolbar", it) }
        } else {
            existing.visibility = View.VISIBLE
            val old = existing.layoutParams as WindowManager.LayoutParams
            if (old.x != params.x || old.y != params.y || old.width != params.width || old.height != params.height) {
                existing.previousRadius = geometry.radius
                wm.updateViewLayout(existing, params)
                existing.invalidate()
            }
        }
    }

    private inner class ToolbarBridge(var previousRadius: Float) : View(service) {
        private val cutout = Path()
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(canvas: Canvas) {
            // Leave the previous icon and its circular background entirely native.
            cutout.reset()
            cutout.addCircle(-0.5f, height / 2f, previousRadius + 0.5f, Path.Direction.CW)
            canvas.save()
            canvas.clipOutPath(cutout)
            canvas.drawColor(Color.rgb(57, 57, 57))
            canvas.restore()
        }
    }

    private inner class TrashButton(private val inset: Int) : View(service) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var joinedState: Boolean? = null
        private val binBounds = RectF(6f, 6f, 18f, 21f)
        init {
            contentDescription = "Delete screenshot"
            isClickable = true
            isFocusable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        fun setJoined(joined: Boolean) {
            if (joinedState == joined) return
            joinedState = joined
            val radius = 32 * resources.displayMetrics.density
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.rgb(57, 57, 57))
                cornerRadii = if (joined) floatArrayOf(0f, 0f, radius, radius, radius, radius, 0f, 0f)
                    else FloatArray(8) { radius }
            }
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            paint.style = Paint.Style.FILL
            paint.color = if (isPressed) Color.rgb(180, 180, 180) else Color.rgb(198, 198, 198)
            canvas.drawCircle(width / 2f, height / 2f, width / 2f - inset, paint)
            canvas.save()
            val unit = (width - 2f * inset) / 48f
            canvas.translate(width / 2f - 12 * unit, height / 2f - 12 * unit)
            canvas.scale(unit, unit)
            paint.color = if (isEnabled) Color.rgb(27, 27, 27) else Color.rgb(110, 110, 110)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            canvas.drawLine(4f, 6f, 20f, 6f, paint)
            canvas.drawLine(9f, 3f, 15f, 3f, paint)
            canvas.drawRoundRect(binBounds, 2f, 2f, paint)
            canvas.drawLine(10f, 10f, 10f, 17f, paint)
            canvas.drawLine(14f, 10f, 14f, 17f, paint)
            canvas.restore()
        }
        override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    }

    companion object {
        private const val TAG = "GestureScreenshotDelete"
        val COLLECTION = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        fun queryLatest(resolver: ContentResolver): ScreenshotDeleteTarget? {
            val args = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION,
                    "relative_path IN (?, ?) AND is_trashed = 0")
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                    arrayOf("Pictures/Screenshots/", "DCIM/Screenshots/"))
                putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf("_id"))
                putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
                putInt(ContentResolver.QUERY_ARG_LIMIT, 1)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            }
            return resolver.query(COLLECTION,
                arrayOf("_id", "date_added", "is_pending", "owner_package_name", "relative_path"), args, null)?.use {
                if (!it.moveToFirst()) null else ScreenshotDeleteTarget(
                    it.getLong(0), it.getLong(1), it.getInt(2) != 0, it.getString(3), it.getString(4))
            }
        }
    }
}
