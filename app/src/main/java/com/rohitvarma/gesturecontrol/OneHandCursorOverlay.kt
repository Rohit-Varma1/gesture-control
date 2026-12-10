package com.rohitvarma.gesturecontrol

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.VelocityTracker
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

internal class OneHandCursorOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val settings: GestureControlSettings,
    private val onTapRequested: (x: Float, y: Float, onFinished: () -> Unit) -> Unit,
    private val onDismissed: () -> Unit,
    /**
     * Finds the button under a screen point for the Morph cursor; called off the main thread.
     * Null, or a null answer, leaves Morph a plain dot.
     */
    private val findButtonAt: ((x: Int, y: Int) -> Rect?)? = null,
    /**
     * Takes a picture of the app under the cursor for the liquid cursors (Android 14 and later);
     * the answer arrives on the main thread, null when none could be taken.
     */
    private val captureScreen: ((onResult: (CursorScreenPicture?) -> Unit) -> Unit)? = null,
    /**
     * Runs an edge zone's action at the cursor's point; [keepCursor] asks the service to leave
     * the cursor open (an action that keeps you in the app, or "Close the cursor after" off).
     */
    private val onEdgeAction: ((binding: GestureBinding, x: Float, y: Float, keepCursor: Boolean) -> Unit)? = null,
) {
    companion object {
        private const val RESTORE_AFTER_TAP_DELAY_MILLIS = 70L
        private const val DISMISS_ANIMATION_DURATION_MILLIS = 110L
        private const val MORPH_LOOKUP_INTERVAL_MILLIS = 45L
        private const val MORPH_REFRESH_MILLIS = 450L
        /** How often a liquid cursor's picture of the screen is renewed while it shows. */
        private const val SCREEN_REFRESH_MILLIS = 700L
        /** After a tap the app may change: a new picture this soon after the cursor returns. */
        private const val SCREEN_AFTER_TAP_MILLIS = 300L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val useCompactWindows = shouldUseCompactCursorWindows(
        manufacturer = Build.MANUFACTURER,
        brand = Build.BRAND,
    )
    private var cursorView: OneHandCursorView? = null
    private var cursorDisplayView: View? = null
    private var cursorLayoutParams: WindowManager.LayoutParams? = null
    private var trackerTouchView: CursorTrackerTouchView? = null
    private var trackerLayoutParams: WindowManager.LayoutParams? = null
    @Volatile private var showing = false
    private var temporarilyHiddenForTap = false
    private var systemReceiverRegistered = false
    private var dismissAnimator: ValueAnimator? = null
    private val compactBounds = Rect()
    private var morphExecutor: java.util.concurrent.ExecutorService? = null
    private var morphLookupRunning = false
    private var morphLookupQueued = false
    private val refreshMorphTarget = Runnable { requestMorphTarget() }
    private val wantsScreen = settings.cursorIconStyle.usesScreenPicture && captureScreen != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    // Glass tab and Liquid lip bend the screen: a picture is taken as the cursor nears an edge.
    private val edgeWantsScreen = settings.cursorEdges.isNotEmpty() && settings.cursorEdgeLook.usesScreen &&
        captureScreen != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !useCompactWindows
    private var lastScreenAt = 0L
    private var screenCapturing = false
    private var screenPicture: CursorScreenPicture? = null
    private var olderScreenPicture: CursorScreenPicture? = null
    private val refreshScreen = Runnable { refreshScreenPicture() }

    private val systemDismissReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context?, intent: Intent?) {
            if (
                intent?.action == Intent.ACTION_SCREEN_OFF ||
                intent?.action == Intent.ACTION_CLOSE_SYSTEM_DIALOGS
            ) {
                dismiss()
            }
        }
    }

    val isShowing: Boolean
        get() = showing

    val keepOpenAcrossForegroundChanges: Boolean
        get() = settings.cursorStayOpenAfterClick

    fun show(side: HandleSide) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (showing) return

        val view = OneHandCursorView(
            context = context,
            initialSide = side,
            settings = settings,
            onTapRequested = ::performCursorTap,
            onDismissRequested = ::dismiss,
            onFlickDismissRequested = {
                trackerTouchView?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                dismissAnimated()
            },
            onEdgeFire = ::runEdgeAction,
            onEdgeApproach = ::requestEdgeScreen,
        )
        val displayView: View
        val displayWidth: Int
        val displayHeight: Int
        if (useCompactWindows) {
            val screenWidth = context.resources.displayMetrics.widthPixels
            val screenHeight = context.resources.displayMetrics.heightPixels
            view.initializeLogicalBounds(screenWidth, screenHeight)
            displayView = CursorGlyphWindowView(context, view::drawCompactCursor, view.drawsInHardware)
            view.cursorWindowBounds(compactBounds)
            displayWidth = compactBounds.width()
            displayHeight = compactBounds.height()
        } else {
            displayView = view
            displayWidth = WindowManager.LayoutParams.MATCH_PARENT
            displayHeight = WindowManager.LayoutParams.MATCH_PARENT
        }
        val params = WindowManager.LayoutParams(
            displayWidth,
            displayHeight,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            cursorDisplayWindowFlags(),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            windowAnimations = 0
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            title = "GestureControlOneHandCursor"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (useCompactWindows) {
            placeCompactCursorWindow(params, view)
        }
        view.onAnimationFrame = ::onCursorAnimationFrame
        if (view.isMorph && findButtonAt != null) {
            view.onCursorMoved = ::requestMorphTarget
        }

        windowManager.addView(displayView, params)
        cursorView = view
        cursorDisplayView = displayView
        cursorLayoutParams = params
        showing = true
        registerSystemDismissReceiver()
        displayView.post(::attachTrackerTouchWindow)
        displayView.post(::requestMorphTarget)
        if (wantsScreen || edgeWantsScreen) mainHandler.postDelayed(refreshScreen, 60L)
    }

    /** An edge zone fired: closes the cursor first for actions that leave the app (a switch). */
    private fun runEdgeAction(binding: GestureBinding, x: Float, y: Float) {
        val run = onEdgeAction ?: return
        val close = settings.cursorEdgeCloseAfter && binding.action.leavesApp()
        if (close) {
            mainHandler.post {
                dismiss()
                run(binding, x, y, false)
            }
        } else {
            mainHandler.post { run(binding, x, y, true) }
        }
    }

    /** The cursor started towards an edge: a fresh picture for the glass, unless one is recent. */
    private fun requestEdgeScreen() {
        if (!edgeWantsScreen || wantsScreen || screenCapturing) return
        if (android.os.SystemClock.uptimeMillis() - lastScreenAt < 500L) return
        mainHandler.removeCallbacks(refreshScreen)
        refreshScreenPicture()
    }

    /** Renews the liquid cursor's picture of the app under it, then again in a moment. */
    private fun refreshScreenPicture() {
        if (!showing || !(wantsScreen || edgeWantsScreen)) return
        if (temporarilyHiddenForTap || screenCapturing) {
            mainHandler.postDelayed(refreshScreen, 150L)
            return
        }
        val capture = captureScreen ?: return
        screenCapturing = true
        capture { picture ->
            screenCapturing = false
            if (!showing) {
                picture?.bitmap?.recycle()
                return@capture
            }
            if (picture != null) {
                val origin = IntArray(2)
                if (!useCompactWindows) cursorDisplayView?.getLocationOnScreen(origin)
                cursorView?.setScreenPicture(picture, origin[0].toFloat(), origin[1].toFloat())
                // The picture before last is no longer drawn by any frame.
                olderScreenPicture?.bitmap?.takeIf { it !== picture.bitmap }?.recycle()
                olderScreenPicture = screenPicture
                screenPicture = picture
                lastScreenAt = android.os.SystemClock.uptimeMillis()
            }
            mainHandler.removeCallbacks(refreshScreen)
            // Liquid cursors keep a fresh picture; edge looks ask again as the cursor nears an edge.
            if (wantsScreen) mainHandler.postDelayed(refreshScreen, SCREEN_REFRESH_MILLIS)
        }
    }

    private fun releaseScreenPictures() {
        mainHandler.removeCallbacks(refreshScreen)
        val pictures = listOfNotNull(screenPicture, olderScreenPicture)
        screenPicture = null
        olderScreenPicture = null
        // Recycled a moment later, once no frame can still be drawing them.
        if (pictures.isNotEmpty()) {
            mainHandler.postDelayed({ pictures.forEach { it.bitmap.recycle() } }, 500L)
        }
    }

    fun dismiss() {
        if (!showing) return
        val animator = dismissAnimator
        dismissAnimator = null
        animator?.cancel()
        showing = false
        temporarilyHiddenForTap = false
        unregisterSystemDismissReceiver()
        mainHandler.removeCallbacks(refreshMorphTarget)
        morphExecutor?.shutdownNow()
        morphExecutor = null
        cursorView?.release()
        releaseScreenPictures()
        trackerTouchView?.takeIf(View::isAttachedToWindow)?.let {
            runCatching { windowManager.removeViewImmediate(it) }
        }
        cursorDisplayView?.takeIf(View::isAttachedToWindow)?.let {
            runCatching { windowManager.removeViewImmediate(it) }
        }
        trackerTouchView = null
        trackerLayoutParams = null
        cursorDisplayView = null
        cursorView = null
        cursorLayoutParams = null
        onDismissed()
    }

    fun dismissAnimated() {
        if (!showing || dismissAnimator != null) return
        val view = cursorView ?: run {
            dismiss()
            return
        }
        if (temporarilyHiddenForTap) {
            dismiss()
            return
        }
        view.pauseForDismissAnimation()
        trackerTouchView?.isEnabled = false
        dismissAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DISMISS_ANIMATION_DURATION_MILLIS
            interpolator = DecelerateInterpolator()
            addUpdateListener { animation ->
                view.setDismissVisualProgress(animation.animatedValue as Float)
                cursorDisplayView?.invalidate()
                trackerTouchView?.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (dismissAnimator !== animation) return
                    dismissAnimator = null
                    dismiss()
                }
            })
            start()
        }
    }

    fun release() = dismiss()

    /**
     * The thumb of the swipe that brought the cursor up is at ([x], [y]) on screen and still down.
     * It moves the cursor as a drag on the tracker would, and the tracker sits under it, so
     * after the lift the next touch lands on the tracker. Points before the cursor is laid out
     * only mark where its movement starts from.
     */
    fun followThumb(x: Float, y: Float) {
        if (!showing || temporarilyHiddenForTap || dismissAnimator != null) return
        val view = cursorView ?: return
        if (view.followThumb(x, y, SystemClock.uptimeMillis())) {
            syncCursorDisplayWindow()
            syncTrackerTouchWindow()
        }
    }

    /** That thumb lifted: the cursor stays where it is, and taps nothing. */
    fun releaseThumb() {
        cursorView?.releaseThumb()
    }

    private fun performCursorTap(x: Float, y: Float) {
        if (!settings.cursorStayOpenAfterClick) {
            dismiss()
            onTapRequested(x, y, {})
            return
        }
        val view = cursorView
        val displayView = cursorDisplayView
        if (view == null || displayView == null || !displayView.isAttachedToWindow) {
            dismiss()
            onTapRequested(x, y, {})
            return
        }
        view.release()
        val tracker = trackerTouchView
        val trackerHidden = tracker == null || !tracker.isAttachedToWindow ||
            runCatching { windowManager.removeViewImmediate(tracker) }.isSuccess
        val cursorHidden = runCatching { windowManager.removeViewImmediate(displayView) }.isSuccess
        if (!trackerHidden || !cursorHidden) {
            dismiss()
            onTapRequested(x, y, {})
            return
        }
        temporarilyHiddenForTap = true
        onTapRequested(x, y, ::restoreAfterCursorTap)
    }

    private fun restoreAfterCursorTap() {
        mainHandler.postDelayed(
            {
                if (!showing || !temporarilyHiddenForTap) return@postDelayed
                val view = cursorView ?: return@postDelayed
                val displayView = cursorDisplayView ?: return@postDelayed
                val params = cursorLayoutParams ?: return@postDelayed
                temporarilyHiddenForTap = false
                runCatching {
                    windowManager.addView(displayView, params)
                    view.resumeAfterTap()
                    attachTrackerTouchWindow()
                    requestMorphTarget()
                    if (wantsScreen) {
                        mainHandler.removeCallbacks(refreshScreen)
                        mainHandler.postDelayed(refreshScreen, SCREEN_AFTER_TAP_MILLIS)
                    }
                }.onFailure {
                    dismiss()
                }
            },
            RESTORE_AFTER_TAP_DELAY_MILLIS,
        )
    }

    private fun attachTrackerTouchWindow() {
        if (!showing || temporarilyHiddenForTap) return
        val display = cursorView ?: return
        if (!display.positionsReady) {
            display.post(::attachTrackerTouchWindow)
            return
        }
        val tracker = trackerTouchView ?: CursorTrackerTouchView(
            context = context,
            onTrackerTouch = { event ->
                val handled = display.handleTrackerTouch(event)
                if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                    syncCursorDisplayWindow()
                    syncTrackerTouchWindow()
                }
                handled
            },
            drawTracker = (display::drawCompactTracker).takeIf { useCompactWindows },
        ).also { trackerTouchView = it }
        if (tracker.isAttachedToWindow) {
            syncTrackerTouchWindow()
            return
        }
        val touchSize = display.trackerTouchDiameterPixels
        val params = trackerLayoutParams ?: WindowManager.LayoutParams(
            touchSize,
            touchSize,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            cursorTrackerWindowFlags(),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            windowAnimations = 0
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            title = "GestureControlOneHandCursorTracker"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }.also { trackerLayoutParams = it }
        positionWindowParams(params, display.trackerCenter)
        runCatching { windowManager.addView(tracker, params) }
            .onFailure { dismiss() }
    }

    private fun syncCursorDisplayWindow() {
        if (!useCompactWindows) return
        val display = cursorView ?: return
        val cursor = cursorDisplayView ?: return
        val params = cursorLayoutParams ?: return
        val moved = placeCompactCursorWindow(params, display)
        cursor.invalidate()
        if (moved && cursor.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(cursor, params) }
                .onFailure { dismiss() }
        }
    }

    /**
     * Sizes and places the small cursor window (Oppo) around everything the cursor draws, and
     * tells the cursor where its window starts. Returns whether the window changed.
     */
    private fun placeCompactCursorWindow(params: WindowManager.LayoutParams, view: OneHandCursorView): Boolean {
        view.cursorWindowBounds(compactBounds)
        val changed = params.x != compactBounds.left || params.y != compactBounds.top ||
            params.width != compactBounds.width() || params.height != compactBounds.height()
        params.x = compactBounds.left
        params.y = compactBounds.top
        params.width = compactBounds.width()
        params.height = compactBounds.height()
        view.setCompactOrigin(compactBounds.left, compactBounds.top)
        return changed
    }

    /** A Living cursor or the Glass tracker moved on its own; redraw what shows it. */
    private fun onCursorAnimationFrame() {
        if (!showing || temporarilyHiddenForTap) return
        if (useCompactWindows) {
            syncCursorDisplayWindow()
            trackerTouchView?.invalidate()
        } else {
            cursorView?.invalidate()
        }
    }

    /**
     * Looks up the button under the Morph cursor off the main thread, at most one lookup at a
     * time and one every [MORPH_LOOKUP_INTERVAL_MILLIS]; a move during a lookup asks again after.
     */
    private fun requestMorphTarget() {
        val finder = findButtonAt ?: return
        val view = cursorView ?: return
        if (!showing || !view.isMorph) return
        mainHandler.removeCallbacks(refreshMorphTarget)
        if (morphLookupRunning) {
            morphLookupQueued = true
            return
        }
        morphLookupRunning = true
        morphLookupQueued = false
        val point = view.tapPoint
        val executor = morphExecutor ?: Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "GestureCursorMorph").apply { isDaemon = true }
        }.also { morphExecutor = it }
        runCatching {
            executor.execute {
                val bounds = runCatching { finder(point.x.roundToInt(), point.y.roundToInt()) }.getOrNull()
                mainHandler.post {
                    morphLookupRunning = false
                    if (!showing || cursorView !== view) return@post
                    view.setMorphTarget(bounds)
                    if (morphLookupQueued) {
                        mainHandler.postDelayed(::requestMorphTarget, MORPH_LOOKUP_INTERVAL_MILLIS)
                    } else {
                        // Content can scroll or change under a still cursor.
                        mainHandler.postDelayed(refreshMorphTarget, MORPH_REFRESH_MILLIS)
                    }
                }
            }
        }.onFailure { morphLookupRunning = false }
    }

    private fun syncTrackerTouchWindow() {
        val display = cursorView ?: return
        val tracker = trackerTouchView ?: return
        val params = trackerLayoutParams ?: return
        positionWindowParams(params, display.trackerCenter)
        tracker.invalidate()
        if (tracker.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(tracker, params) }
                .onFailure { dismiss() }
        }
    }

    private fun positionWindowParams(
        params: WindowManager.LayoutParams,
        center: CursorOverlayPoint,
    ) {
        params.x = (center.x - params.width / 2f).roundToInt()
        params.y = (center.y - params.height / 2f).roundToInt()
    }

    private fun registerSystemDismissReceiver() {
        if (systemReceiverRegistered) return
        ContextCompat.registerReceiver(
            context,
            systemDismissReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
        systemReceiverRegistered = true
    }

    private fun unregisterSystemDismissReceiver() {
        if (!systemReceiverRegistered) return
        runCatching { context.unregisterReceiver(systemDismissReceiver) }
        systemReceiverRegistered = false
    }
}

private class OneHandCursorView(
    context: Context,
    private val initialSide: HandleSide,
    settings: GestureControlSettings,
    private val onTapRequested: (x: Float, y: Float) -> Unit,
    private val onDismissRequested: () -> Unit,
    private val onFlickDismissRequested: () -> Unit,
    onEdgeFire: (GestureBinding, Float, Float) -> Unit = { _, _, _ -> },
    onEdgeApproach: () -> Unit = {},
) : View(context) {
    companion object {
        private const val MILLIS_PER_SECOND = 1_000L
        private const val FLICK_DISMISS_DISTANCE_DP = 28f
        private const val FLICK_DISMISS_VELOCITY_DP_PER_SECOND = 1_200f
        /** A touch longer than this is a drag of the cursor, however fast it ends. */
        private const val FLICK_DISMISS_MAX_MILLIS = 350L
    }

    private val density = resources.displayMetrics.density
    private val cursorRadius = settings.cursorSizeDp * density / 2f
    private val trackerRadius = settings.cursorTrackerSizeDp * density / 2f
    private val trackerTouchRadius = trackerRadius + 14f * density
    private val movementGain = cursorMovementGain(settings.cursorSpeedPercent)
    private val inactivityTimeoutMillis = settings.cursorTimeoutSeconds * MILLIS_PER_SECOND
    private val flickToDismiss = settings.cursorFlickToDismiss
    private val themePreset = settings.cursorThemePreset
    private val cursorIconStyle = settings.cursorIconStyle
    private val refinedIconRenderer = CursorIconRenderer(density)
    private val living: LivingCursor? = cursorIconStyle.livingLook?.let {
        LivingCursor(cursorIconStyle, settings.lookTuning, density, cursorRadius)
    }
    private val glassPuck: GlassPuck? = if (themePreset == CursorThemePreset.GLASS) {
        GlassPuck(
            density,
            livingCursorPalette(cursorIconStyle, settings.lookTuning[LookParam.CURSOR_COLOUR]),
            trackerRadius,
        )
    } else {
        null
    }
    private val livingBounds = RectF()
    private val edges: CursorEdgeActions? = CursorEdgeActions(
        context = context,
        settings = settings,
        density = resources.displayMetrics.density,
        onFire = onEdgeFire,
        onApproach = onEdgeApproach,
        haptic = { performHapticFeedback(it) },
    ).takeIf { !it.isEmpty }
    private var compactOriginX = 0
    private var compactOriginY = 0
    private var lastFrameNanos = 0L
    private var frameScheduled = false
    private var framesPaused = false
    private val frameCallback = Choreographer.FrameCallback { frameTimeNanos ->
        frameScheduled = false
        if (framesPaused) return@FrameCallback
        val dt = if (lastFrameNanos == 0L) 1f / 120f else (frameTimeNanos - lastFrameNanos) / 1_000_000_000f
        lastFrameNanos = frameTimeNanos
        living?.step(dt)
        glassPuck?.step(dt)
        val edgesMoving = edges?.step(dt) == true
        onAnimationFrame?.invoke() ?: invalidate()
        if (living?.needsFrames == true || glassPuck?.needsFrames == true || edgesMoving) {
            scheduleFrame()
        } else {
            lastFrameNanos = 0L
        }
    }

    /** Redraws the windows after a frame of Living cursor or Glass tracker motion. */
    var onAnimationFrame: (() -> Unit)? = null

    /** Called whenever the cursor's point moves, so Morph can look for the button under it. */
    var onCursorMoved: (() -> Unit)? = null

    val isMorph: Boolean
        get() = cursorIconStyle == CursorIconStyle.MORPH

    /** Living cursors and the Glass tracker draw through the GPU; shadow layers need Android 9. */
    val drawsInHardware: Boolean =
        (living != null || glassPuck != null) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    /** Where a tap lands, in this view's (screen) pixels. */
    val tapPoint: CursorOverlayPoint
        get() = CursorOverlayPoint(
            cursorX + cursorIconStyle.hotspotX * cursorRadius,
            cursorY + cursorIconStyle.hotspotY * cursorRadius,
        )
    private val edgePadding = 8f * density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dismissForInactivity = Runnable(onDismissRequested)

    private var cursorX = 0f
    private var cursorY = 0f
    private var trackerX = 0f
    private var trackerY = 0f
    private var positionsInitialized = false
    private var draggingTracker = false
    private var followingThumb = false
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var lastX = 0f
    private var lastY = 0f
    private var maximumTravel = 0f
    private var velocityTracker: VelocityTracker? = null
    private var dismissVisualProgress = 0f

    private val trackerHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorWithAlpha(themePreset.trackerOutlineColor, 0x26)
        style = Paint.Style.FILL
    }
    private val trackerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = themePreset.trackerFillColor
        style = Paint.Style.FILL
        setShadowLayer(8f * density, 0f, 3f * density, 0x66000000)
    }
    private val trackerOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = themePreset.trackerOutlineColor
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val trackerCenterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = themePreset.trackerOutlineColor
        style = Paint.Style.FILL
    }
    private val cursorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (cursorIconStyle.useAccentFill) {
            cursorIconStyle.accentColor
        } else {
            0xFFF7F8FA.toInt()
        }
        style = Paint.Style.FILL
        setShadowLayer(7f * density, 0f, 2f * density, 0x77000000)
    }
    private val cursorOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF17202A.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val cursorCrosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF123047.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.7f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val cursorAccentStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cursorIconStyle.accentColor
        style = Paint.Style.STROKE
        strokeWidth = 2.6f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val cursorCenterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (cursorIconStyle.useAccentFill) {
            0xFF17202A.toInt()
        } else {
            cursorIconStyle.accentColor
        }
        style = Paint.Style.FILL
    }

    val positionsReady: Boolean
        get() = positionsInitialized

    val trackerCenter: CursorOverlayPoint
        get() = CursorOverlayPoint(trackerX, trackerY)

    val cursorCenter: CursorOverlayPoint
        get() = CursorOverlayPoint(cursorX, cursorY)

    /** The screen area the cursor draws into, for the small cursor window (Oppo). */
    fun cursorWindowBounds(out: Rect) {
        val cursor = living
        if (cursor != null) {
            cursor.drawBounds(livingBounds)
            livingBounds.roundOut(out)
            return
        }
        val diameter = ((cursorRadius + 12f * density) * 2f).roundToInt()
        out.left = (cursorX - diameter / 2f).roundToInt()
        out.top = (cursorY - diameter / 2f).roundToInt()
        out.right = out.left + diameter
        out.bottom = out.top + diameter
    }

    fun setCompactOrigin(left: Int, top: Int) {
        compactOriginX = left
        compactOriginY = top
    }

    fun setMorphTarget(bounds: Rect?) {
        living?.setMorphTarget(bounds?.let(::RectF))
        scheduleFrame()
    }

    /** A new picture of the app under the cursor; ([originX], [originY]) is this view's place on screen. */
    fun setScreenPicture(picture: CursorScreenPicture?, originX: Float, originY: Float) {
        living?.setScreen(picture, originX, originY)
        edges?.setScreen(picture, originX, originY)
        scheduleFrame()
        invalidate()
    }

    private fun scheduleFrame() {
        if (frameScheduled || framesPaused) return
        if (living == null && glassPuck == null && edges == null) return
        frameScheduled = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun stopFrames() {
        if (frameScheduled) Choreographer.getInstance().removeFrameCallback(frameCallback)
        frameScheduled = false
        lastFrameNanos = 0L
    }

    val trackerTouchDiameterPixels: Int
        get() = (trackerTouchRadius * 2f).roundToInt()

    init {
        setLayerType(if (drawsInHardware) LAYER_TYPE_NONE else LAYER_TYPE_SOFTWARE, null)
    }

    fun initializeLogicalBounds(screenWidth: Int, screenHeight: Int) {
        measure(
            MeasureSpec.makeMeasureSpec(screenWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(screenHeight, MeasureSpec.EXACTLY),
        )
        layout(0, 0, screenWidth, screenHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        if (!positionsInitialized) {
            val positions = initialCursorOverlayPositions(initialSide, w.toFloat(), h.toFloat())
            cursorX = positions.cursor.x
            cursorY = positions.cursor.y
            trackerX = positions.tracker.x
            trackerY = positions.tracker.y
            positionsInitialized = true
            living?.snapTo(cursorX, cursorY)
            layoutEdges(w, h)
            scheduleFrame()
        } else {
            cursorX = cursorX.coerceIn(edgePadding + cursorRadius, w - edgePadding - cursorRadius)
            cursorY = cursorY.coerceIn(edgePadding + cursorRadius, h - edgePadding - cursorRadius)
            trackerX = trackerX.coerceIn(edgePadding + trackerRadius, w - edgePadding - trackerRadius)
            trackerY = trackerY.coerceIn(edgePadding + trackerRadius, h - edgePadding - trackerRadius)
            living?.moveTo(cursorX, cursorY)
            layoutEdges(w, h)
            scheduleFrame()
        }
        scheduleInactivityDismissal()
    }

    private fun layoutEdges(w: Int, h: Int) {
        val e = edges ?: return
        val statusTop = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                context.getSystemService(android.view.WindowManager::class.java).currentWindowMetrics.windowInsets
                    .getInsetsIgnoringVisibility(android.view.WindowInsets.Type.statusBars()).top.toFloat()
            }.getOrDefault(24f * density)
        } else {
            24f * density
        }
        e.layout(
            w.toFloat(), h.toFloat(),
            edgePadding + cursorRadius, w - edgePadding - cursorRadius,
            edgePadding + cursorRadius, h - edgePadding - cursorRadius,
            statusTop,
        )
        e.update(cursorX, cursorY)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!positionsInitialized) return

        drawTracker(canvas)
        val drawnX = living?.x ?: cursorX
        val drawnY = living?.y ?: cursorY
        edges?.draw(canvas, drawnX, drawnY, cursorRadius)
        drawCursor(canvas)
        edges?.drawOver(canvas, drawnX, drawnY, cursorRadius)
    }

    fun drawCompactCursor(canvas: Canvas) {
        val checkpoint = canvas.save()
        canvas.translate(-compactOriginX.toFloat(), -compactOriginY.toFloat())
        drawCursor(canvas)
        canvas.restoreToCount(checkpoint)
    }

    fun drawCompactTracker(canvas: Canvas) {
        val checkpoint = canvas.save()
        canvas.translate(canvas.width / 2f - trackerX, canvas.height / 2f - trackerY)
        drawTracker(canvas)
        canvas.restoreToCount(checkpoint)
    }

    private fun drawTracker(canvas: Canvas) {
        val checkpoint = beginDismissVisual(canvas, trackerX, trackerY)
        glassPuck?.let { puck ->
            puck.draw(canvas, trackerX, trackerY)
            canvas.restoreToCount(checkpoint)
            return
        }
        canvas.drawCircle(trackerX, trackerY, trackerRadius * 1.32f, trackerHaloPaint)
        canvas.drawCircle(trackerX, trackerY, trackerRadius, trackerFillPaint)
        canvas.drawCircle(trackerX, trackerY, trackerRadius, trackerOutlinePaint)
        canvas.drawCircle(trackerX, trackerY, 5f * density, trackerCenterPaint)
        canvas.restoreToCount(checkpoint)
    }

    private fun moveWithThumb(eventX: Float, eventY: Float, eventTime: Long) {
        val deltaX = eventX - lastX
        val deltaY = eventY - lastY
        val moved = moveCursorOverlayPoint(
            current = CursorOverlayPoint(cursorX, cursorY),
            deltaX = deltaX,
            deltaY = deltaY,
            gain = movementGain,
            minimumX = edgePadding + cursorRadius,
            maximumX = width - edgePadding - cursorRadius,
            minimumY = edgePadding + cursorRadius,
            maximumY = height - edgePadding - cursorRadius,
        )
        cursorX = moved.x
        cursorY = moved.y
        living?.moveTo(cursorX, cursorY)
        edges?.update(cursorX, cursorY)
        glassPuck?.onThumbMoved(deltaX, deltaY, eventTime)
        scheduleFrame()
        onCursorMoved?.invoke()
        trackerX = eventX.coerceIn(
            edgePadding + trackerRadius,
            width - edgePadding - trackerRadius,
        )
        trackerY = eventY.coerceIn(
            edgePadding + trackerRadius,
            height - edgePadding - trackerRadius,
        )
        lastX = eventX
        lastY = eventY
        invalidate()
    }

    /**
     * A swipe's thumb, still down after bringing the cursor up, moved to ([eventX], [eventY]).
     * The first point after the cursor is laid out is where its movement starts. Returns whether
     * the cursor or tracker moved.
     */
    fun followThumb(eventX: Float, eventY: Float, eventTime: Long): Boolean {
        if (!positionsInitialized || width <= 0 || height <= 0) return false
        mainHandler.removeCallbacks(dismissForInactivity)
        if (!followingThumb) {
            // The tracker moves under the thumb at once; the cursor moves from where it is.
            followingThumb = true
            lastX = eventX
            lastY = eventY
            trackerX = eventX.coerceIn(edgePadding + trackerRadius, width - edgePadding - trackerRadius)
            trackerY = eventY.coerceIn(edgePadding + trackerRadius, height - edgePadding - trackerRadius)
            invalidate()
            return true
        }
        if (eventX == lastX && eventY == lastY) return false
        moveWithThumb(eventX, eventY, eventTime)
        return true
    }

    fun releaseThumb() {
        if (!followingThumb) return
        followingThumb = false
        edges?.onLift()
        if (!draggingTracker) scheduleInactivityDismissal()
    }

    fun handleTrackerTouch(event: MotionEvent): Boolean {
        val eventX = event.rawX
        val eventY = event.rawY
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mainHandler.removeCallbacks(dismissForInactivity)
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { tracker ->
                    tracker.addRawMovement(event)
                }
                downX = eventX
                downY = eventY
                downTime = event.eventTime
                lastX = eventX
                lastY = eventY
                maximumTravel = 0f
                draggingTracker = true
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addRawMovement(event)
                maximumTravel = max(
                    maximumTravel,
                    hypot(eventX - downX, eventY - downY),
                )
                if (draggingTracker) {
                    moveWithThumb(eventX, eventY, event.eventTime)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                velocityTracker?.addRawMovement(event)
                velocityTracker?.computeCurrentVelocity(1_000)
                maximumTravel = max(
                    maximumTravel,
                    hypot(eventX - downX, eventY - downY),
                )
                val dismissForFlick = draggingTracker && flickToDismiss &&
                    isCursorFlick(
                        deltaX = eventX - downX,
                        deltaY = eventY - downY,
                        velocityX = velocityTracker?.xVelocity ?: 0f,
                        velocityY = velocityTracker?.yVelocity ?: 0f,
                        durationMillis = event.eventTime - downTime,
                        minimumDistance = FLICK_DISMISS_DISTANCE_DP * density,
                        minimumVelocity = FLICK_DISMISS_VELOCITY_DP_PER_SECOND * density,
                        maximumDurationMillis = FLICK_DISMISS_MAX_MILLIS,
                    )
                velocityTracker?.recycle()
                velocityTracker = null
                if (dismissForFlick) {
                    onFlickDismissRequested()
                } else if (draggingTracker && edges?.onLift() == true) {
                    // On release: the lift ran the edge zone the cursor was pushed into.
                    scheduleInactivityDismissal()
                } else if (draggingTracker && isCursorTrackerTap(maximumTravel, touchSlop)) {
                    // The press plays once the cursor shows again after the tap.
                    living?.tap()
                    // Pointer designs tap at their drawn tip rather than the icon center.
                    onTapRequested(
                        cursorX + cursorIconStyle.hotspotX * cursorRadius,
                        cursorY + cursorIconStyle.hotspotY * cursorRadius,
                    )
                } else {
                    scheduleInactivityDismissal()
                }
                draggingTracker = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.recycle()
                velocityTracker = null
                draggingTracker = false
                scheduleInactivityDismissal()
                return true
            }
        }
        return false
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    fun release() {
        velocityTracker?.recycle()
        velocityTracker = null
        mainHandler.removeCallbacks(dismissForInactivity)
        framesPaused = true
        stopFrames()
    }

    fun pauseForDismissAnimation() {
        draggingTracker = false
        velocityTracker?.recycle()
        velocityTracker = null
        mainHandler.removeCallbacks(dismissForInactivity)
    }

    fun setDismissVisualProgress(progress: Float) {
        dismissVisualProgress = progress.coerceIn(0f, 1f)
    }

    fun resumeAfterTap() {
        scheduleInactivityDismissal()
        framesPaused = false
        scheduleFrame()
        invalidate()
    }

    private fun drawCursor(canvas: Canvas) {
        living?.let { cursor ->
            val checkpoint = beginDismissVisual(canvas, cursor.x, cursor.y)
            cursor.draw(canvas)
            canvas.restoreToCount(checkpoint)
            return
        }
        val checkpoint = beginDismissVisual(canvas, cursorX, cursorY)
        if (refinedIconRenderer.draws(cursorIconStyle)) {
            refinedIconRenderer.draw(canvas, cursorIconStyle, cursorX, cursorY, cursorRadius)
            canvas.restoreToCount(checkpoint)
            return
        }
        when (cursorIconStyle) {
            CursorIconStyle.CROSSHAIR -> {
                canvas.drawCircle(cursorX, cursorY, cursorRadius, cursorFillPaint)
                canvas.drawCircle(cursorX, cursorY, cursorRadius, cursorOutlinePaint)
                val crosshairLength = cursorRadius * 0.46f
                cursorAccentStrokePaint.strokeWidth = 1.7f * density
                canvas.drawLine(
                    cursorX - crosshairLength,
                    cursorY,
                    cursorX + crosshairLength,
                    cursorY,
                    cursorAccentStrokePaint,
                )
                canvas.drawLine(
                    cursorX,
                    cursorY - crosshairLength,
                    cursorX,
                    cursorY + crosshairLength,
                    cursorAccentStrokePaint,
                )
                cursorAccentStrokePaint.strokeWidth = 2.6f * density
            }

            CursorIconStyle.DOT -> {
                canvas.drawCircle(cursorX, cursorY, cursorRadius, cursorOutlinePaint)
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.72f, cursorFillPaint)
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.28f, cursorCenterPaint)
            }

            CursorIconStyle.RING -> {
                cursorOutlinePaint.strokeWidth = 5.4f * density
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.84f, cursorOutlinePaint)
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.84f, cursorAccentStrokePaint)
                cursorOutlinePaint.strokeWidth = 2.2f * density
            }

            CursorIconStyle.TARGET -> {
                cursorOutlinePaint.strokeWidth = 5.2f * density
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.82f, cursorOutlinePaint)
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.82f, cursorAccentStrokePaint)
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.27f, cursorCenterPaint)
                cursorOutlinePaint.strokeWidth = 2.2f * density
            }

            CursorIconStyle.PLUS -> {
                val length = cursorRadius * 0.88f
                cursorOutlinePaint.strokeWidth = 6.2f * density
                canvas.drawLine(cursorX - length, cursorY, cursorX + length, cursorY, cursorOutlinePaint)
                canvas.drawLine(cursorX, cursorY - length, cursorX, cursorY + length, cursorOutlinePaint)
                cursorOutlinePaint.strokeWidth = 2.2f * density
                cursorAccentStrokePaint.strokeWidth = 3.2f * density
                canvas.drawLine(cursorX - length, cursorY, cursorX + length, cursorY, cursorAccentStrokePaint)
                canvas.drawLine(cursorX, cursorY - length, cursorX, cursorY + length, cursorAccentStrokePaint)
                cursorAccentStrokePaint.strokeWidth = 2.6f * density
            }

            CursorIconStyle.SCOPE -> {
                val ring = cursorRadius * 0.68f
                cursorOutlinePaint.strokeWidth = 4.8f * density
                canvas.drawCircle(cursorX, cursorY, ring, cursorOutlinePaint)
                cursorOutlinePaint.strokeWidth = 2.2f * density
                canvas.drawCircle(cursorX, cursorY, ring, cursorAccentStrokePaint)
                val inner = ring * 0.68f
                val outer = cursorRadius
                listOf(
                    floatArrayOf(cursorX - outer, cursorY, cursorX - inner, cursorY),
                    floatArrayOf(cursorX + inner, cursorY, cursorX + outer, cursorY),
                    floatArrayOf(cursorX, cursorY - outer, cursorX, cursorY - inner),
                    floatArrayOf(cursorX, cursorY + inner, cursorX, cursorY + outer),
                ).forEach { line ->
                    canvas.drawLine(line[0], line[1], line[2], line[3], cursorOutlinePaint)
                }
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.12f, cursorCenterPaint)
            }

            CursorIconStyle.FOCUS -> {
                val outer = cursorRadius
                val inner = cursorRadius * 0.43f
                val corners = Path().apply {
                    moveTo(cursorX - inner, cursorY - outer)
                    lineTo(cursorX - outer, cursorY - outer)
                    lineTo(cursorX - outer, cursorY - inner)
                    moveTo(cursorX + inner, cursorY - outer)
                    lineTo(cursorX + outer, cursorY - outer)
                    lineTo(cursorX + outer, cursorY - inner)
                    moveTo(cursorX - outer, cursorY + inner)
                    lineTo(cursorX - outer, cursorY + outer)
                    lineTo(cursorX - inner, cursorY + outer)
                    moveTo(cursorX + outer, cursorY + inner)
                    lineTo(cursorX + outer, cursorY + outer)
                    lineTo(cursorX + inner, cursorY + outer)
                }
                cursorOutlinePaint.strokeWidth = 6f * density
                canvas.drawPath(corners, cursorOutlinePaint)
                cursorOutlinePaint.strokeWidth = 2.2f * density
                cursorAccentStrokePaint.strokeWidth = 3f * density
                canvas.drawPath(corners, cursorAccentStrokePaint)
                cursorAccentStrokePaint.strokeWidth = 2.6f * density
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.13f, cursorCenterPaint)
            }

            CursorIconStyle.BULLSEYE -> {
                canvas.drawCircle(cursorX, cursorY, cursorRadius, cursorFillPaint)
                canvas.drawCircle(cursorX, cursorY, cursorRadius, cursorOutlinePaint)
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.62f, cursorOutlinePaint)
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.24f, cursorCenterPaint)
            }

            CursorIconStyle.ORBIT -> {
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.20f, cursorFillPaint)
                canvas.drawCircle(cursorX, cursorY, cursorRadius * 0.20f, cursorOutlinePaint)
                val orbitCheckpoint = canvas.save()
                canvas.rotate(-28f, cursorX, cursorY)
                val orbit = RectF(
                    cursorX - cursorRadius,
                    cursorY - cursorRadius * 0.52f,
                    cursorX + cursorRadius,
                    cursorY + cursorRadius * 0.52f,
                )
                cursorOutlinePaint.strokeWidth = 5f * density
                canvas.drawOval(orbit, cursorOutlinePaint)
                cursorOutlinePaint.strokeWidth = 2.2f * density
                canvas.drawOval(orbit, cursorAccentStrokePaint)
                canvas.drawCircle(
                    cursorX + cursorRadius * 0.76f,
                    cursorY,
                    cursorRadius * 0.16f,
                    cursorFillPaint,
                )
                canvas.drawCircle(
                    cursorX + cursorRadius * 0.76f,
                    cursorY,
                    cursorRadius * 0.16f,
                    cursorOutlinePaint,
                )
                canvas.restoreToCount(orbitCheckpoint)
            }

            CursorIconStyle.DIAMOND -> {
                val path = Path().apply {
                    moveTo(cursorX, cursorY - cursorRadius)
                    lineTo(cursorX + cursorRadius, cursorY)
                    lineTo(cursorX, cursorY + cursorRadius)
                    lineTo(cursorX - cursorRadius, cursorY)
                    close()
                }
                canvas.drawPath(path, cursorFillPaint)
                canvas.drawPath(path, cursorOutlinePaint)
            }

            CursorIconStyle.SPARK -> {
                val inner = cursorRadius * 0.34f
                val path = Path().apply {
                    moveTo(cursorX, cursorY - cursorRadius)
                    lineTo(cursorX + inner, cursorY - inner)
                    lineTo(cursorX + cursorRadius, cursorY)
                    lineTo(cursorX + inner, cursorY + inner)
                    lineTo(cursorX, cursorY + cursorRadius)
                    lineTo(cursorX - inner, cursorY + inner)
                    lineTo(cursorX - cursorRadius, cursorY)
                    lineTo(cursorX - inner, cursorY - inner)
                    close()
                }
                canvas.drawPath(path, cursorFillPaint)
                canvas.drawPath(path, cursorOutlinePaint)
            }

            CursorIconStyle.POINTER -> {
                val r = cursorRadius
                val path = Path().apply {
                    moveTo(cursorX - r * 0.76f, cursorY - r * 0.92f)
                    lineTo(cursorX - r * 0.55f, cursorY + r * 0.72f)
                    lineTo(cursorX - r * 0.12f, cursorY + r * 0.31f)
                    lineTo(cursorX + r * 0.20f, cursorY + r * 0.94f)
                    lineTo(cursorX + r * 0.62f, cursorY + r * 0.72f)
                    lineTo(cursorX + r * 0.30f, cursorY + r * 0.12f)
                    lineTo(cursorX + r * 0.82f, cursorY + r * 0.03f)
                    close()
                }
                canvas.drawPath(path, cursorFillPaint)
                canvas.drawPath(path, cursorOutlinePaint)
            }

            CursorIconStyle.ARROW_CLASSIC -> {
                val r = cursorRadius
                val path = Path().apply {
                    moveTo(cursorX - r * 0.78f, cursorY - r)
                    lineTo(cursorX - r * 0.62f, cursorY + r * 0.76f)
                    lineTo(cursorX - r * 0.18f, cursorY + r * 0.33f)
                    lineTo(cursorX + r * 0.16f, cursorY + r)
                    lineTo(cursorX + r * 0.57f, cursorY + r * 0.78f)
                    lineTo(cursorX + r * 0.22f, cursorY + r * 0.12f)
                    lineTo(cursorX + r * 0.82f, cursorY + r * 0.04f)
                    close()
                }
                canvas.drawPath(path, cursorFillPaint)
                canvas.drawPath(path, cursorOutlinePaint)
            }

            CursorIconStyle.ARROW_SLIM -> {
                val r = cursorRadius
                val path = Path().apply {
                    moveTo(cursorX - r * 0.58f, cursorY - r)
                    lineTo(cursorX - r * 0.38f, cursorY + r * 0.72f)
                    lineTo(cursorX - r * 0.06f, cursorY + r * 0.28f)
                    lineTo(cursorX + r * 0.22f, cursorY + r * 0.86f)
                    lineTo(cursorX + r * 0.49f, cursorY + r * 0.72f)
                    lineTo(cursorX + r * 0.20f, cursorY + r * 0.18f)
                    lineTo(cursorX + r * 0.72f, cursorY + r * 0.12f)
                    close()
                }
                canvas.drawPath(path, cursorFillPaint)
                canvas.drawPath(path, cursorOutlinePaint)
            }

            CursorIconStyle.ARROW_BOLD -> {
                val r = cursorRadius
                val path = Path().apply {
                    moveTo(cursorX - r * 0.92f, cursorY - r * 0.74f)
                    lineTo(cursorX - r * 0.35f, cursorY + r * 0.95f)
                    lineTo(cursorX + r * 0.04f, cursorY + r * 0.34f)
                    lineTo(cursorX + r * 0.50f, cursorY + r * 0.84f)
                    lineTo(cursorX + r * 0.86f, cursorY + r * 0.50f)
                    lineTo(cursorX + r * 0.34f, cursorY + r * 0.04f)
                    close()
                }
                canvas.drawPath(path, cursorFillPaint)
                canvas.drawPath(path, cursorOutlinePaint)
            }

            CursorIconStyle.ARROW_OUTLINE -> {
                val r = cursorRadius
                val path = Path().apply {
                    moveTo(cursorX - r * 0.82f, cursorY - r * 0.96f)
                    lineTo(cursorX - r * 0.58f, cursorY + r * 0.82f)
                    lineTo(cursorX - r * 0.13f, cursorY + r * 0.32f)
                    lineTo(cursorX + r * 0.18f, cursorY + r * 0.94f)
                    lineTo(cursorX + r * 0.56f, cursorY + r * 0.73f)
                    lineTo(cursorX + r * 0.24f, cursorY + r * 0.12f)
                    lineTo(cursorX + r * 0.82f, cursorY + r * 0.03f)
                    close()
                }
                cursorOutlinePaint.strokeWidth = 5.4f * density
                canvas.drawPath(path, cursorOutlinePaint)
                cursorOutlinePaint.strokeWidth = 2.2f * density
                cursorAccentStrokePaint.strokeWidth = 2.5f * density
                canvas.drawPath(path, cursorAccentStrokePaint)
                cursorAccentStrokePaint.strokeWidth = 2.6f * density
            }

            CursorIconStyle.CHEVRON -> {
                val r = cursorRadius
                val path = Path().apply {
                    moveTo(cursorX - r * 0.78f, cursorY + r * 0.56f)
                    lineTo(cursorX, cursorY - r * 0.78f)
                    lineTo(cursorX + r * 0.78f, cursorY + r * 0.56f)
                }
                cursorOutlinePaint.strokeWidth = 7f * density
                canvas.drawPath(path, cursorOutlinePaint)
                cursorOutlinePaint.strokeWidth = 2.2f * density
                cursorAccentStrokePaint.strokeWidth = 3.2f * density
                canvas.drawPath(path, cursorAccentStrokePaint)
                cursorAccentStrokePaint.strokeWidth = 2.6f * density
            }

            CursorIconStyle.PAPER_PLANE -> {
                val r = cursorRadius
                val path = Path().apply {
                    moveTo(cursorX - r, cursorY - r * 0.56f)
                    lineTo(cursorX + r, cursorY - r * 0.92f)
                    lineTo(cursorX + r * 0.30f, cursorY + r)
                    lineTo(cursorX - r * 0.06f, cursorY + r * 0.18f)
                    close()
                }
                canvas.drawPath(path, cursorFillPaint)
                canvas.drawPath(path, cursorOutlinePaint)
                canvas.drawLine(
                    cursorX - r * 0.06f,
                    cursorY + r * 0.18f,
                    cursorX + r,
                    cursorY - r * 0.92f,
                    cursorCrosshairPaint,
                )
            }

            CursorIconStyle.KITE -> {
                val r = cursorRadius
                val path = Path().apply {
                    moveTo(cursorX, cursorY - r)
                    lineTo(cursorX + r * 0.78f, cursorY - r * 0.10f)
                    lineTo(cursorX, cursorY + r * 0.62f)
                    lineTo(cursorX - r * 0.78f, cursorY - r * 0.10f)
                    close()
                }
                canvas.drawPath(path, cursorFillPaint)
                canvas.drawPath(path, cursorOutlinePaint)
                canvas.drawLine(
                    cursorX,
                    cursorY + r * 0.62f,
                    cursorX + r * 0.34f,
                    cursorY + r,
                    cursorOutlinePaint,
                )
            }

            CursorIconStyle.HAND -> {
                val r = cursorRadius
                val path = handCursorPath(cursorX, cursorY, r)
                canvas.drawPath(path, cursorFillPaint)
                canvas.drawPath(path, cursorOutlinePaint)
            }

            CursorIconStyle.HAND_OUTLINE -> {
                val path = handCursorPath(cursorX, cursorY, cursorRadius)
                cursorOutlinePaint.strokeWidth = 5.2f * density
                canvas.drawPath(path, cursorOutlinePaint)
                cursorOutlinePaint.strokeWidth = 2.2f * density
                cursorAccentStrokePaint.strokeWidth = 2.4f * density
                canvas.drawPath(path, cursorAccentStrokePaint)
                cursorAccentStrokePaint.strokeWidth = 2.6f * density
            }

            CursorIconStyle.TAP_FINGER -> {
                val r = cursorRadius
                val path = handCursorPath(cursorX, cursorY + r * 0.10f, r * 0.86f)
                canvas.drawPath(path, cursorFillPaint)
                canvas.drawPath(path, cursorOutlinePaint)
                val tipX = cursorX - r * 0.15f
                val tipY = cursorY - r * 0.78f
                canvas.drawCircle(tipX, tipY, r * 0.34f, cursorOutlinePaint)
                canvas.drawCircle(tipX, tipY, r * 0.22f, cursorAccentStrokePaint)
            }

            CursorIconStyle.MOUSE -> {
                val body = RectF(
                    cursorX - cursorRadius * 0.67f,
                    cursorY - cursorRadius,
                    cursorX + cursorRadius * 0.67f,
                    cursorY + cursorRadius,
                )
                canvas.drawRoundRect(body, cursorRadius * 0.62f, cursorRadius * 0.62f, cursorFillPaint)
                canvas.drawRoundRect(body, cursorRadius * 0.62f, cursorRadius * 0.62f, cursorOutlinePaint)
                cursorAccentStrokePaint.strokeWidth = 1.7f * density
                canvas.drawLine(
                    cursorX,
                    cursorY - cursorRadius * 0.95f,
                    cursorX,
                    cursorY - cursorRadius * 0.18f,
                    cursorAccentStrokePaint,
                )
                cursorAccentStrokePaint.strokeWidth = 2.6f * density
                canvas.drawCircle(
                    cursorX,
                    cursorY - cursorRadius * 0.46f,
                    cursorRadius * 0.09f,
                    cursorCenterPaint,
                )
            }

            CursorIconStyle.PIN -> {
                val r = cursorRadius
                val path = Path().apply {
                    moveTo(cursorX, cursorY + r)
                    cubicTo(
                        cursorX - r * 0.18f,
                        cursorY + r * 0.63f,
                        cursorX - r * 0.75f,
                        cursorY + r * 0.18f,
                        cursorX - r * 0.75f,
                        cursorY - r * 0.28f,
                    )
                    cubicTo(
                        cursorX - r * 0.75f,
                        cursorY - r * 0.75f,
                        cursorX - r * 0.42f,
                        cursorY - r,
                        cursorX,
                        cursorY - r,
                    )
                    cubicTo(
                        cursorX + r * 0.42f,
                        cursorY - r,
                        cursorX + r * 0.75f,
                        cursorY - r * 0.75f,
                        cursorX + r * 0.75f,
                        cursorY - r * 0.28f,
                    )
                    cubicTo(
                        cursorX + r * 0.75f,
                        cursorY + r * 0.18f,
                        cursorX + r * 0.18f,
                        cursorY + r * 0.63f,
                        cursorX,
                        cursorY + r,
                    )
                    close()
                }
                canvas.drawPath(path, cursorFillPaint)
                canvas.drawPath(path, cursorOutlinePaint)
                canvas.drawCircle(cursorX, cursorY - r * 0.28f, r * 0.23f, cursorCrosshairPaint)
            }

            else -> Unit
        }
        canvas.restoreToCount(checkpoint)
    }

    private fun beginDismissVisual(canvas: Canvas, centerX: Float, centerY: Float): Int {
        val alpha = ((1f - dismissVisualProgress) * 255f).roundToInt().coerceIn(0, 255)
        val checkpoint = canvas.saveLayerAlpha(null, alpha)
        val scale = 1f - dismissVisualProgress * 0.24f
        canvas.scale(scale, scale, centerX, centerY)
        return checkpoint
    }

    private fun scheduleInactivityDismissal() {
        mainHandler.removeCallbacks(dismissForInactivity)
        mainHandler.postDelayed(dismissForInactivity, inactivityTimeoutMillis)
    }
}

private class CursorTrackerTouchView(
    context: Context,
    private val onTrackerTouch: (MotionEvent) -> Boolean,
    private val drawTracker: ((Canvas) -> Unit)? = null,
) : View(context) {
    init {
        isClickable = true
        setBackgroundColor(Color.TRANSPARENT)
        if (drawTracker != null) setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawTracker?.invoke(canvas)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val handled = onTrackerTouch(event)
        if (handled && event.actionMasked == MotionEvent.ACTION_UP) {
            performClick()
        }
        return handled
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

private class CursorGlyphWindowView(
    context: Context,
    private val drawCursor: (Canvas) -> Unit,
    hardware: Boolean,
) : View(context) {
    init {
        setLayerType(if (hardware) LAYER_TYPE_NONE else LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawCursor(canvas)
    }
}

internal data class CursorOverlayPoint(
    val x: Float,
    val y: Float,
)

internal data class CursorOverlayPositions(
    val cursor: CursorOverlayPoint,
    val tracker: CursorOverlayPoint,
)

private fun handCursorPath(centerX: Float, centerY: Float, radius: Float): Path = Path().apply {
    moveTo(centerX - radius * 0.18f, centerY - radius * 0.96f)
    cubicTo(
        centerX - radius * 0.38f,
        centerY - radius * 0.96f,
        centerX - radius * 0.42f,
        centerY - radius * 0.73f,
        centerX - radius * 0.34f,
        centerY - radius * 0.53f,
    )
    lineTo(centerX - radius * 0.15f, centerY - radius * 0.08f)
    lineTo(centerX - radius * 0.48f, centerY - radius * 0.28f)
    cubicTo(
        centerX - radius * 0.67f,
        centerY - radius * 0.39f,
        centerX - radius * 0.86f,
        centerY - radius * 0.18f,
        centerX - radius * 0.76f,
        centerY + radius * 0.04f,
    )
    lineTo(centerX - radius * 0.42f, centerY + radius * 0.72f)
    cubicTo(
        centerX - radius * 0.31f,
        centerY + radius * 0.95f,
        centerX - radius * 0.08f,
        centerY + radius,
        centerX + radius * 0.15f,
        centerY + radius * 0.91f,
    )
    lineTo(centerX + radius * 0.58f, centerY + radius * 0.72f)
    cubicTo(
        centerX + radius * 0.75f,
        centerY + radius * 0.62f,
        centerX + radius * 0.82f,
        centerY + radius * 0.41f,
        centerX + radius * 0.76f,
        centerY + radius * 0.21f,
    )
    lineTo(centerX + radius * 0.63f, centerY - radius * 0.20f)
    cubicTo(
        centerX + radius * 0.57f,
        centerY - radius * 0.39f,
        centerX + radius * 0.34f,
        centerY - radius * 0.40f,
        centerX + radius * 0.26f,
        centerY - radius * 0.23f,
    )
    lineTo(centerX + radius * 0.18f, centerY - radius * 0.76f)
    cubicTo(
        centerX + radius * 0.15f,
        centerY - radius * 0.91f,
        centerX,
        centerY - radius * 0.98f,
        centerX - radius * 0.18f,
        centerY - radius * 0.96f,
    )
    close()
}

internal fun initialCursorOverlayPositions(
    side: HandleSide,
    width: Float,
    height: Float,
): CursorOverlayPositions {
    val isLeft = side == HandleSide.LEFT
    return CursorOverlayPositions(
        cursor = CursorOverlayPoint(
            x = width * if (isLeft) 0.30f else 0.70f,
            y = height * 0.30f,
        ),
        tracker = CursorOverlayPoint(
            x = width * if (isLeft) 0.18f else 0.82f,
            y = height * 0.74f,
        ),
    )
}

internal fun moveCursorOverlayPoint(
    current: CursorOverlayPoint,
    deltaX: Float,
    deltaY: Float,
    gain: Float,
    minimumX: Float,
    maximumX: Float,
    minimumY: Float,
    maximumY: Float,
): CursorOverlayPoint = CursorOverlayPoint(
    x = (current.x + deltaX * gain).coerceIn(minimumX, maximumX),
    y = (current.y + deltaY * gain).coerceIn(minimumY, maximumY),
)

internal fun isCursorTrackerTap(maximumTravel: Float, touchSlop: Float): Boolean =
    maximumTravel <= touchSlop

/**
 * A fast flick of the tracker in any direction closes the cursor (Rohit, 2026-10-20: "flick should
 * work wherever... fast flick should close it"). It must go far enough, still be fast as the thumb
 * lifts, and be a short touch: a longer drag of the cursor that happens to end fast is not one.
 */
internal fun isCursorFlick(
    deltaX: Float,
    deltaY: Float,
    velocityX: Float,
    velocityY: Float,
    durationMillis: Long,
    minimumDistance: Float,
    minimumVelocity: Float,
    maximumDurationMillis: Long,
): Boolean = hypot(deltaX, deltaY) >= minimumDistance &&
    hypot(velocityX, velocityY) >= minimumVelocity &&
    durationMillis <= maximumDurationMillis

private fun VelocityTracker.addRawMovement(event: MotionEvent) {
    val rawEvent = MotionEvent.obtain(event)
    rawEvent.setLocation(event.rawX, event.rawY)
    addMovement(rawEvent)
    rawEvent.recycle()
}

internal fun cursorDisplayWindowFlags(): Int =
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

internal fun cursorTrackerWindowFlags(): Int =
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

internal fun shouldUseCompactCursorWindows(
    manufacturer: String,
    brand: String,
): Boolean = isOplusFamilyDevice(manufacturer, brand)

internal fun cursorMovementGain(speedPercent: Int): Float =
    0.25f + speedPercent.coerceIn(
        GestureControlPreferences.MIN_CURSOR_SPEED_PERCENT,
        GestureControlPreferences.MAX_CURSOR_SPEED_PERCENT,
    ) * 0.02f

private fun colorWithAlpha(color: Int, alpha: Int): Int =
    (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
