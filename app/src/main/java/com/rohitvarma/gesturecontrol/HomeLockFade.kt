package com.rohitvarma.gesturecontrol

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.SurfaceControl
import android.view.View
import android.view.WindowManager
import androidx.annotation.RequiresApi
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Two pre-filled black buffers, composed by SurfaceFlinger. No window attachment or Canvas work
 * on the touch path, and no main/shared RenderThread frames during the fade. The body is a child
 * of the existing lobe window; only the small status strip has a separate input-less window.
 * Owns these parents' screen-off visibility so KeptPanelBuffers cannot uncover a still-lit app.
 */
@RequiresApi(33)
internal class HomeLockFade(
    private val context: Context,
    private val wm: WindowManager,
    private val handler: Handler,
    private val body: View,
    private val allowed: () -> Boolean,
) {
    private val gate = ReentrantLock()
    private val samsung = Build.MANUFACTURER.equals("samsung", true) || Build.BRAND.equals("samsung", true)
    // Samsung took up to 556ms from the lock request to reported screen-off in the baseline.
    // Keep OPPO's accepted 600ms unchanged; Samsung gets margin within the same 1500ms hard cap.
    private val state = HomeLockFadeState(if (samsung) 1_000L else HomeLockFadeState.AFTER_REQUEST_MS)
    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private val powerManager = context.getSystemService(PowerManager::class.java)
    private val strip = View(context)
    private var stripAdded = false
    private var stopped = false
    private var bodyLayer: SurfaceControl? = null
    private var stripLayer: SurfaceControl? = null
    private var stripRequired = true
    private var lastAlpha = 0f
    private var geometry = "not ready"
    private var prepareAttempts = 0
    private var surfaceEpoch = 0L
    private var bodyCommitted = -1L
    private var stripCommitted = -1L
    private var blackBuffer: Bitmap? = null
    private var lastDisplayState = Display.STATE_UNKNOWN
    @Volatile var active = false
        private set

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, 1,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = "Gesture home lock strip"
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        setFitInsetsTypes(0)
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) { if (displayId == Display.DEFAULT_DISPLAY) clear("display removed") }
        override fun onDisplayChanged(displayId: Int) { if (displayId == Display.DEFAULT_DISPLAY) syncDisplay() }
    }
    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // A delayed SCREEN_ON/USER_PRESENT must not erase a new post-wake gesture. Clear
            // only candidates that predate a sleep we actually observed. A stale SCREEN_OFF
            // delivered after wake must likewise not move the sleep boundary into a fresh tap.
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                if (!powerManager.isInteractive) state.noteSleep(SystemClock.elapsedRealtime())
            } else clearCarriedCover("${intent?.action}")
            syncDisplay()
        }
    }
    private val layoutListener = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
        if (l != ol || t != ot || r != or || b != ob) {
            dropLayers("layout changed")
            awaitParentFrame(body)
            awaitParentFrame(strip)
            schedulePrepare()
        }
    }
    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            awaitParentFrame(body)
            awaitParentFrame(strip)
            schedulePrepare()
        }
        override fun onViewDetachedFromWindow(v: View) { dropLayers("parent detached") }
    }
    private val prepare: Runnable = Runnable { prepareLayers() }
    private val frame: Runnable = object : Runnable {
        override fun run(): Unit = gate.withLock {
            if (stopped) return@withLock
            if (displayState() != Display.STATE_ON || !allowed()) {
                clear("display or authorization changed")
                if (!powerManager.isInteractive) syncDisplay()
                return@withLock
            }
            val token = state.id
            if (state.observeInteractive(powerManager.isInteractive, SystemClock.elapsedRealtime())) {
                Log.i(TAG, "Fade $token cleared: interactive again after lock request")
            }
            paint(state.alpha(SystemClock.elapsedRealtime()))
            // Confirmation/cancellation can now close the state while a transaction is in flight.
            // Never stop the loop with an old nonzero alpha left on screen.
            if (state.alpha(SystemClock.elapsedRealtime()) == 0f) paint(0f)
            active = state.id != 0L
            if (active) handler.postDelayed(this, 16L)
            else {
                if (token != 0L) Log.i(TAG, "Fade $token expired; transparent")
                if (!powerManager.isInteractive) syncDisplay()
            }
        }
    }

    init {
        try {
        body.addOnAttachStateChangeListener(attachListener)
        body.addOnLayoutChangeListener(layoutListener)
        strip.addOnAttachStateChangeListener(attachListener)
        strip.addOnLayoutChangeListener(layoutListener)
        wm.addView(strip, params)
        stripAdded = true
        if (Build.VERSION.SDK_INT >= 36) {
            displayManager.registerDisplayListener({ handler.post(it) },
                DisplayManager.EVENT_TYPE_DISPLAY_STATE or DisplayManager.EVENT_TYPE_DISPLAY_CHANGED or
                    DisplayManager.EVENT_TYPE_DISPLAY_REMOVED, displayListener)
        } else displayManager.registerDisplayListener(displayListener, handler)
        context.registerReceiver(wakeReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }, null, handler, Context.RECEIVER_NOT_EXPORTED)
        syncDisplay()
        awaitParentFrame(body)
        awaitParentFrame(strip)
        schedulePrepare()
        } catch (failure: Throwable) {
            release()
            throw failure
        }
    }

    /** Called inline on the ordered, urgent Binder callback. */
    fun begin(id: Long, downAt: Long, confirmed: Boolean = false): Boolean {
        state.rememberAttempt(id, downAt, SystemClock.elapsedRealtime())
        // Skip feedback rather than hold the helper's input reader behind a compositor stall.
        if (!gate.tryLock()) {
            Log.i(TAG, "Fade $id skipped: compositor busy")
            return false
        }
        try {
            val now = SystemClock.elapsedRealtime()
            val rejection = unavailableReason()
            if (rejection != null || !state.begin(id, downAt, now, confirmed)) {
                Log.i(TAG, "Fade $id skipped: ${rejection ?: "stale/cancelled state"}; epoch=$surfaceEpoch")
                return false
            }
            return paintStarted(id, now, now - downAt, recovered = false)
        } finally { gate.unlock() }
    }

    /** Bookkeeping only: never put a compositor transaction before the lock API. */
    fun prepareRequest(previewId: Long): Long {
        if (previewId != 0L) return previewId
        val id = System.nanoTime()
        val now = SystemClock.elapsedRealtime()
        state.rememberAttempt(id, now, now)
        return id
    }

    private fun unavailableReason(): String? = when {
        stopped -> "controller stopped"
        !layersReady() -> "layers not ready: $geometry"
        displayState() != Display.STATE_ON -> "display not ON"
        !powerManager.isInteractive -> "phone not interactive"
        !allowed() -> "feature/panel guard"
        else -> null
    }

    private fun paintStarted(id: Long, now: Long, downAge: Long, recovered: Boolean): Boolean {
        active = true
        val painted = paint(state.alpha(now))
        handler.removeCallbacks(frame)
        if (state.alpha(SystemClock.elapsedRealtime()) == 0f) paint(0f)
        active = state.id != 0L
        if (painted && active) handler.post(frame) else if (!painted) clear("transaction failed")
        Log.i(TAG, "Fade $id begin painted=$painted downToAlphaMs=$downAge recovered=$recovered $geometry")
        return painted && active
    }

    // Lock callback bookkeeping must never wait behind a compositor
    // transaction: a real OPPO run included a 288ms callback stall and a dropped lock.
    // State has its own short monitor; all graphics work remains ordered on the render gate.
    fun confirm(id: Long) {
        state.confirm(id, SystemClock.elapsedRealtime())
        clearExpiredState()
    }
    fun requested(id: Long, requestedAt: Long, recoverMissing: Boolean = true) {
        state.requested(id, requestedAt)
        state.observeInteractive(powerManager.isInteractive, SystemClock.elapsedRealtime())
        if (!recoverMissing && state.hasPending(id)) state.cancel(id)
        if (recoverMissing && state.hasPending(id)) handler.postAtFrontOfQueue {
            // Best-effort late cover only. It must not delay sleep, wait for drawing, appear on
            // a sleeping phone, or revive a cancelled/pre-wake candidate after a queued callback.
            if (!gate.tryLock()) {
                state.cancel(id)
                Log.i(TAG, "Fade $id recovery skipped: compositor busy")
                return@postAtFrontOfQueue
            }
            try {
                val now = SystemClock.elapsedRealtime()
                val rejection = unavailableReason()
                if (now - requestedAt !in 0L..100L || rejection != null || !state.recover(id, now)) {
                    state.cancel(id)
                    Log.i(TAG, "Fade $id recovery skipped: ${rejection ?: "late/cancelled state"}")
                } else {
                    state.requested(id, requestedAt)
                    paintStarted(id, now, -1L, recovered = true)
                }
            } finally { gate.unlock() }
        } else clearExpiredState()
    }

    private fun clearExpiredState() {
        if (state.id != 0L) return
        handler.postAtFrontOfQueue {
            gate.withLock {
                if (stopped) return@withLock
                // A newer preview may have started since this clear was queued.
                if (state.id == 0L) {
                    handler.removeCallbacks(frame)
                    paint(0f)
                    active = false
                    if (!powerManager.isInteractive) syncDisplay()
                }
            }
        }
    }

    fun restoreOnTouch() { handler.post { if (!stopped) syncDisplay() } }

    fun cancel(id: Long) {
        state.cancel(id)
        clearExpiredState()
    }

    fun clear(reason: String): Unit = gate.withLock {
        val old = state.id
        state.clear(SystemClock.elapsedRealtime())
        handler.removeCallbacks(frame)
        paint(0f)
        active = false
        if (old != 0L) Log.i(TAG, "Fade $old cleared: $reason")
    }

    private fun clearCarriedCover(reason: String) {
        val old = state.id
        val interactive = powerManager.isInteractive
        val cleared = state.wakeNotice(interactive)
        clearExpiredState()
        Log.i(TAG, "Wake notice $reason atElapsedMs=${SystemClock.elapsedRealtime()} " +
            "interactive=$interactive carriedCoverCleared=$cleared previousId=$old currentId=${state.id}")
    }

    fun status(): String = gate.withLock {
        "ready=${layersReady()} active=$active " +
            "id=${state.id} alpha=$lastAlpha display=${displayState()} epoch=$surfaceEpoch " +
            "committed=$bodyCommitted/$stripCommitted $geometry"
    }

    private fun layersReady(): Boolean = bodyLayer?.isValid == true &&
        (!stripRequired || stripLayer?.isValid == true)

    /** Handler thread only. Clear before a parent disappears or reappears, never on a later draw. */
    private fun syncDisplay() {
        if (stopped) return
        val displayState = displayState()
        val interactive = powerManager.isInteractive
        if (state.observeInteractive(interactive, SystemClock.elapsedRealtime())) {
            gate.withLock { if (state.id == 0L) { paint(0f); active = false } }
        }
        // ColorOS can report STATE_ON throughout a short physical sleep. Keep a live fade
        // through that transition. Once clear, retain the hidden layers and transparent parents:
        // rebuilding them after wake took 1.4s on the OPPO and missed the next icon double tap.
        // This deliberately retains graphics buffers while the feature is enabled; no idle loop.
        val on = displayState == Display.STATE_ON && (interactive || active)
        if (on && lastDisplayState != Display.STATE_ON) clearCarriedCover("display became ON")
        lastDisplayState = displayState
        if (!on) {
            state.noteSleep(SystemClock.elapsedRealtime())
            clear("display=$displayState interactive=$interactive; layers retained hidden")
            return
        }
        if (body.visibility != View.VISIBLE || strip.visibility != View.VISIBLE) {
            dropLayers("new display surface")
            body.visibility = View.VISIBLE
            strip.visibility = View.VISIBLE
            awaitParentFrame(body)
            awaitParentFrame(strip)
        }
        schedulePrepare()
    }

    /** A new ViewRoot surface is usable only after its first submitted frame, not merely attach. */
    private fun awaitParentFrame(parent: View) {
        if (stopped || !parent.isAttachedToWindow) return
        val epoch = surfaceEpoch
        parent.viewTreeObserver.registerFrameCommitCallback {
            handler.post {
                gate.withLock {
                    if (!stopped && epoch == surfaceEpoch) {
                        if (parent === body) bodyCommitted = epoch else stripCommitted = epoch
                        schedulePrepare()
                    }
                }
            }
        }
        parent.invalidate()
    }

    private fun displayState(): Int = displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.state ?: Display.STATE_UNKNOWN

    private fun schedulePrepare() {
        if (stopped) return
        handler.removeCallbacks(prepare)
        prepareAttempts = 0
        handler.post(prepare)
    }

    private fun prepareLayers(): Unit = gate.withLock {
        if (stopped || displayState() != Display.STATE_ON || (!powerManager.isInteractive && !active)) return@withLock
        if (layersReady()) return@withLock
        val display = wm.maximumWindowMetrics.bounds
        val xy = IntArray(2).also(body::getLocationOnScreen)
        val top = xy[1]
        val stripHeight = homeLockFadeStripHeight(
            display.width(), display.height(), xy[0], top, body.width, body.height, samsung,
        )
        if (stripHeight == null || body.rootSurfaceControl == null || bodyCommitted != surfaceEpoch) {
            geometry = "unprepared body=${body.width}x${body.height} top=$top display=$display"
            if (++prepareAttempts < 24) handler.postDelayed(prepare, 32L)
            else Log.i(TAG, "Fade unavailable; original lock remains: $geometry")
            return@withLock
        }
        // A full-height body needs no second black layer. Leave the input-less parent at 1px
        // and transparent, rather than drawing a twice-dimmed seam at the top of the screen.
        stripRequired = stripHeight > 0
        if (params.height != stripHeight.coerceAtLeast(1)) {
            params.height = stripHeight.coerceAtLeast(1)
            wm.updateViewLayout(strip, params)
            handler.postDelayed(prepare, 32L)
            return@withLock
        }
        val stripXY = IntArray(2).also(strip::getLocationOnScreen)
        if (stripRequired && (strip.width != display.width() || strip.height != stripHeight ||
            stripXY[0] != 0 || stripXY[1] != 0 || strip.rootSurfaceControl == null || stripCommitted != surfaceEpoch)) {
            if (++prepareAttempts < 24) handler.postDelayed(prepare, 32L)
            return@withLock
        }
        runCatching {
            bodyLayer = createLayer(body, "Gesture home lock body")
            stripLayer = if (stripRequired) createLayer(strip, "Gesture home lock top") else null
            geometry = "body=${body.width}x${body.height} top=$top stripHeight=$stripHeight display=$display epoch=$surfaceEpoch"
            Log.i(TAG, "Fade layers prepared $geometry")
        }.onFailure {
            dropLayers("prepare failed: ${it.javaClass.simpleName}")
            Log.w(TAG, "Could not prepare fade layers; original lock stays available", it)
        }
    }

    private fun createLayer(parent: View, name: String): SurfaceControl {
        val layer = SurfaceControl.Builder().setName(name).setBufferSize(1, 1)
            .setFormat(PixelFormat.RGBA_8888).setOpaque(true).build()
        try {
            val black = blackBuffer ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).let { source ->
                source.eraseColor(Color.BLACK)
                checkNotNull(source.copy(Bitmap.Config.HARDWARE, false)).also { source.recycle(); blackBuffer = it }
            }
            val root = checkNotNull(parent.rootSurfaceControl)
            checkNotNull(black.hardwareBuffer).use { buffer ->
                checkNotNull(root.buildReparentTransaction(layer)).use { transaction ->
                    transaction.setBuffer(layer, buffer).setScale(layer, parent.width.toFloat(), parent.height.toFloat())
                        .setLayer(layer, 1_000_000).setAlpha(layer, 0f).setVisibility(layer, false).apply()
                }
            }
            return layer
        } catch (failure: Throwable) {
            layer.release()
            throw failure
        }
    }

    private fun paint(alpha: Float): Boolean {
        if (alpha == lastAlpha) return true
        val body = bodyLayer ?: return false
        val top = stripLayer
        if (stripRequired && top == null) return false
        val paintedId = state.id
        val startedAt = SystemClock.uptimeMillis()
        return runCatching {
            SurfaceControl.Transaction().use {
                it.setAlpha(body, alpha).setVisibility(body, alpha > 0f)
                if (top != null) it.setAlpha(top, alpha).setVisibility(top, alpha > 0f)
                it.apply()
            }
            lastAlpha = alpha
            val appliedAt = SystemClock.uptimeMillis()
            handler.post {
                Log.i(TAG, "Fade alpha=$alpha id=$paintedId applyMs=${appliedAt - startedAt} atUptimeMs=$appliedAt")
            }
            true
        }.onFailure { Log.w(TAG, "Fade transaction failed", it) }.getOrDefault(false)
    }

    private fun dropLayers(reason: String): Unit = gate.withLock {
        clear(reason)
        if (bodyLayer != null || stripLayer != null) Log.i(TAG, "Fade layers released: $reason")
        listOfNotNull(bodyLayer, stripLayer).forEach { layer ->
            runCatching { SurfaceControl.Transaction().use { it.reparent(layer, null).apply() } }
            layer.release()
        }
        bodyLayer = null
        stripLayer = null
        lastAlpha = 0f
        surfaceEpoch++
        bodyCommitted = -1L
        stripCommitted = -1L
    }

    fun release() {
        gate.withLock { stopped = true; dropLayers("service/feature stopped") }
        handler.removeCallbacks(prepare)
        displayManager.unregisterDisplayListener(displayListener)
        runCatching { context.unregisterReceiver(wakeReceiver) }
        body.removeOnLayoutChangeListener(layoutListener)
        body.removeOnAttachStateChangeListener(attachListener)
        strip.removeOnLayoutChangeListener(layoutListener)
        strip.removeOnAttachStateChangeListener(attachListener)
        if (stripAdded) runCatching { wm.removeViewImmediate(strip) }
        stripAdded = false
        blackBuffer?.recycle()
        blackBuffer = null
        body.visibility = View.VISIBLE // Transparent; ownership returns to KeptPanelBuffers.
    }

    private companion object { const val TAG = "GestureHomeFade" }
}
