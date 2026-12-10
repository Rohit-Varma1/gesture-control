package com.rohitvarma.gesturecontrol

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.SizeF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.key
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import kotlin.math.abs

/**
 * Samsung-inspired floating widget host shown directly in GestureControl's accessibility layer.
 * The underlying app stays in the foreground while real AppWidgetHostViews remain interactive.
 *
 * Like Quick Apps and Quick Controls it is built once and kept, hidden, between opens (building
 * the windows and every widget used to cost each open), opens out of the edge beside the thumb,
 * and sits on the shared frosted glass and background ([PanelBackdrop]).
 */
internal class WidgetPanelOverlay(
    private val context: GestureOverlayService,
    private val windowManager: WindowManager,
    private val onDismissed: () -> Unit,
    private val onAddWidget: (pageIndex: Int) -> Unit,
    private val onOpenWidgetSettings: (appWidgetId: Int) -> Unit,
    // Called once the panel has finished opening.
    private val onOpened: () -> Unit = {},
) {
    private enum class BarMode { BUTTONS, SIZE }

    /**
     * A pager position to move to (see [WidgetPageRing]); compared by identity, so every request
     * counts.
     */
    private class PageRequest(val position: Int)

    /** The last removal, until it is undone or made final; [page] is where Undo shows it again. */
    private class Removal(
        val message: String,
        val widgetIds: List<Int>,
        val page: Int,
        val restore: (WidgetPanelState) -> WidgetPanelState,
    )

    private val appWidgetManager = AppWidgetManager.getInstance(context)
    private val appWidgetHost = WidgetPanelAppWidgetHost(context) { appWidgetId ->
        // Android removed it for good (its app was uninstalled).
        mainHandler.post {
            hostViews.remove(appWidgetId)
            panelState = WidgetPanelStore.read(context)
        }
    }
    private val hostViews = linkedMapOf<Int, AppWidgetHostView>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val motion = OverlayMotion(context, gatedByReveal = true)
    private val backdrop = PanelBackdrop(context, windowManager, mainHandler, CARD_CORNER_DP)
    private var placement = PanelPlacement(context, windowManager, anchor = null)
    private val exitFallback = Runnable { dismiss() }
    private val weatherRefresh = WidgetWeatherRefresh(context, mainHandler)
    // Every page canvas composed now, so each opening can replay their widgets' glide.
    private val canvases = mutableSetOf<WidgetCanvasLayout>()
    // The real page each canvas was last bound to, and how far each page was scrolled when its
    // widgets went to another copy of it (the pages going round); forgotten at each opening.
    private val canvasPages = mutableMapOf<WidgetCanvasLayout, Int>()
    private val pageScroll = mutableMapOf<Int, Int>()

    private var viewTreeOwners: OverlayViewTreeOwners? = null
    private var panelView: ComposeView? = null
    @Volatile private var showing = false
    private var listening = false
    private var warming = false
    private var systemDismissReceiverRegistered = false
    // Counts opens, so per-open state (the app glow, the widgets' glide) starts fresh each time.
    private var openCount by mutableIntStateOf(0)
    private var storedPanelState by mutableStateOf(WidgetPanelStore.read(context))
    // The pages go round (WidgetPageRing): the pager runs over a million positions, and the origin
    // says which real page each one shows. Kept here, not in the composition, so a rebuilt window
    // and every change to the pages keep the page in view.
    private val pagerState = PagerState(currentPage = WidgetPageRing.START, pageCount = { WidgetPageRing.PAGES })
    private var ringOrigin by mutableIntStateOf(
        WidgetPageRing.originFor(WidgetPageRing.START, storedPanelState.currentPage.coerceIn(0, storedPanelState.pages.lastIndex)),
    )
    // Every change of the pages goes through here, so a page added or removed keeps the page in
    // view where it is (or the last page, if it was the one removed).
    private var panelState: WidgetPanelState
        get() = storedPanelState
        set(value) {
            val oldCount = storedPanelState.pages.size
            if (value.pages.size != oldCount) {
                ringOrigin = WidgetPageRing.rebase(pagerState.currentPage, ringOrigin, oldCount, value.pages.size)
            }
            storedPanelState = value
        }
    private var cardSize by mutableStateOf(DpSize.Zero)
    // Page turn and widget effects, read on each opening (Settings › Quick panels › Widgets).
    private var look by mutableStateOf(WidgetPanelLook())
    private var currentPageIndex by mutableIntStateOf(panelState.currentPage)
    // A page the pager should move to (after adding, removing or restoring one).
    private var pageRequest by mutableStateOf<PageRequest?>(null)
    // One edit mode for the whole panel, from a long-press on an empty spot or the dots.
    private var editing by mutableStateOf(false)
    private var barMode by mutableStateOf(BarMode.BUTTONS)
    private var removal by mutableStateOf<Removal?>(null)
    private var widgetDragActive by mutableStateOf(false)
    // Labels already saved for widgets whose apps were around, so placeholders can name them.
    private val labelled = mutableSetOf<Int>()
    // A screen the panel launched (the widget picker, a widget's settings) reopens it where it was.
    private var lastAnchor: PanelAnchor? = null
    private var resumeAfterEditor = false
    private var resumeEditing = false
    private var openedFromLeft by mutableStateOf(false)
    // Where the card and its reveal layer are, for the frost that follows the card.
    private var layerBounds: Rect? = null
    private var layerCoordinates: LayoutCoordinates? = null
    private var cardGlassCoordinates: LayoutCoordinates? = null
    private var editSlotPx = 0

    private val systemDismissReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: android.content.Context?, intent: Intent?) {
            if (!shouldDismissFloatingPanelForSystemBroadcast(intent?.action)) return
            Log.i(WIDGET_PANEL_TAG, "Closing for ${intent?.action} (${intent?.getStringExtra("reason")})")
            // Home folds it away; screen off removes it at once, so it never waits on the lock screen.
            mainHandler.post {
                if (intent?.action == Intent.ACTION_SCREEN_OFF) dismiss() else dismissAnimated()
            }
        }
    }

    /** Its close has been asked for: the frost and dim over the screen (and the phone's pill) are on their way out. */
    @Volatile var closing = false
        private set

    val isShowing: Boolean get() = showing

    /** Builds the panel hidden, so the first open does not have to. Safe to call repeatedly. */
    fun prebuild() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (panelView != null || showing) return
        runCatching { attachHidden() }.onFailure { error ->
            Log.w(WIDGET_PANEL_PERFORMANCE_TAG, "Could not prebuild the Widgets panel", error)
            releaseWindows()
        }
    }

    private fun attachHidden() {
        val startedAt = SystemClock.elapsedRealtime()
        panelState = WidgetPanelStore.read(context)
        cardSize = cardSizeFor(panelState.panelSize)
        look = WidgetPanelLookPreferences.read(context)
        val owners = OverlayViewTreeOwners().also { viewTreeOwners = it }
        val scrim = backdrop.createScrim(::dismissAnimated)
        backdrop.geometry = PanelBackdrop.Geometry(
            layer = { layerCoordinates },
            card = { cardGlassCoordinates },
            layerBounds = { layerBounds },
            panelView = { panelView },
            placement = { placement },
        )
        val panel = ComposeView(context).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(owners)
            setViewTreeSavedStateRegistryOwner(owners)
            setViewTreeViewModelStoreOwner(owners)
            setOnTouchListener(::handleOutsideTouch)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setContent {
                GestureControlTheme(fillWindow = false, panel = true, panelOpenKey = openCount) {
                    WidgetPanel()
                }
            }
        }
        panelView = panel
        // The scrim goes in first so it stays beneath the panel for as long as both are kept, then
        // the status-bar strip, the background blur and the card's frost, then the panel.
        windowManager.addView(scrim, hideKeptPanelWindow(backdrop.fullScreenScrimParams()))
        backdrop.attachAboveScrim()
        windowManager.addView(panel, hideKeptPanelWindow(panelParams()))
        KeptPanelWindows.noteAdded()
        listOf(scrim, panel).forEach { KeptPanelBuffers.register(it) { showing } }
        panel.doOnPreDraw {
            Log.i(WIDGET_PANEL_PERFORMANCE_TAG, "Built hidden in ${SystemClock.elapsedRealtime() - startedAt}ms")
        }
    }

    /**
     * Plays one opening while the panel stays hidden and untouchable, so memory and compiled code
     * Android reclaimed overnight are back before the first real open (see Quick Apps' warm-up).
     */
    fun warmUp() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (showing || warming) return
        val panel = panelView?.takeIf { it.isAttachedToWindow } ?: return
        warming = true
        placement.untrack()
        placement = PanelPlacement(context, windowManager, anchor = null, belowCard = { editSlotPx })
        motion.onShow(GestureControlPreferences.read(context).widgetPanelMotionPercent, prebuilt = true)
        setWidgetsShown(true)
        viewTreeOwners?.resume()
        panel.invalidate()
        mainHandler.postDelayed(finishWarmUp, WARM_UP_MILLIS)
        Log.i(WIDGET_PANEL_PERFORMANCE_TAG, "Warming up the hidden panel")
    }

    private val finishWarmUp = Runnable {
        warming = false
        if (!showing) {
            setWidgetsShown(false)
            viewTreeOwners?.pause()
        }
    }

    /** Drops the kept panel (after a configuration change); the next open builds a new one. */
    fun releaseForRebuild() {
        if (!showing) releaseWindows()
    }

    /** Removes the kept panel; the next open (or [prebuild]) builds a new one. */
    private fun releaseWindows() {
        placement.untrack()
        panelView?.let { runCatching { windowManager.removeView(it) } }
        backdrop.release()
        panelView = null
        layerBounds = null
        layerCoordinates = null
        cardGlassCoordinates = null
        canvases.clear()
        canvasPages.clear()
        pageScroll.clear()
        // Widgets are inflated again for the new window (a new size, density or theme).
        hostViews.values.forEach { hostView -> (hostView.parent as? ViewGroup)?.removeView(hostView) }
        hostViews.clear()
        viewTreeOwners?.destroy()
        viewTreeOwners = null
    }

    fun show(anchor: PanelAnchor? = null) {
        KeptPanelBuffers.restore("Widgets opening")
        check(Looper.myLooper() == Looper.getMainLooper())
        if (showing) return
        val showStartedAt = SystemClock.elapsedRealtime()
        mainHandler.removeCallbacks(finishWarmUp)
        warming = false
        val prebuilt = panelView?.isAttachedToWindow == true
        if (!prebuilt) releaseWindows()
        // Back from a screen the panel launched (no gesture opened this): reopen where it was.
        val resuming = anchor == null && resumeAfterEditor
        resumeAfterEditor = false
        val placedAt = if (resuming) lastAnchor else anchor
        lastAnchor = placedAt
        showing = true
        openCount += 1
        openedFromLeft = placedAt?.side == HandleSide.LEFT
        placement.untrack()
        placement = PanelPlacement(context, windowManager, placedAt, belowCard = { editSlotPx })
        val settings = GestureControlPreferences.read(context)
        look = WidgetPanelLookPreferences.read(context)
        motion.onShow(settings.widgetPanelMotionPercent, prebuilt = prebuilt)
        editing = resuming && resumeEditing
        resumeEditing = false
        barMode = BarMode.BUTTONS
        widgetDragActive = false
        panelState = WidgetPanelStore.read(context)
        cardSize = cardSizeFor(panelState.panelSize)
        currentPageIndex = panelState.currentPage
        updateAlarmySessionOptions(visible = true)
        startListening()
        registerSystemDismissReceiver()

        runCatching {
            if (!prebuilt) attachHidden()
            val panel = checkNotNull(panelView)
            val scrim = checkNotNull(backdrop.scrim)
            panel.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            // Every opening starts at the top of a page that scrolls (unless back from the picker).
            if (!resuming) {
                canvases.forEach(WidgetCanvasLayout::scrollToTop)
                pageScroll.clear()
            }
            setWidgetsShown(true)
            viewTreeOwners?.resume()
            windowManager.updateViewLayout(scrim, backdrop.fullScreenScrimParams())
            backdrop.prepareOpening(settings.quickAppsGlass, settings.quickAppsBackdrop, fromRight = !openedFromLeft)
            placement.track(panel)
            windowManager.updateViewLayout(panel, panelParams().also { placement.apply(it, knownHeight = panel.height) })
            panel.doOnPreDraw {
                Log.i(
                    WIDGET_PANEL_PERFORMANCE_TAG,
                    "First frame in ${SystemClock.elapsedRealtime() - showStartedAt}ms (prebuilt=$prebuilt)",
                )
            }
        }.onFailure {
            showing = false
            unregisterSystemDismissReceiver()
            stopListening()
            releaseWindows()
            onDismissed()
            throw it
        }
    }

    /** Closes by folding back into the edge; other callers that need it gone at once use [dismiss]. */
    fun dismissAnimated() {
        if (!showing || motion.exiting) return
        closing = true
        // The frost covers the open card, so it goes first: the card eases back to solid, the
        // frost is cut, and then the card folds away (the dim falls with it).
        if (backdrop.deferClose(::dismissAnimated)) return
        if (!motion.beginExit()) {
            dismiss()
            return
        }
        mainHandler.postDelayed(exitFallback, motion.exitFallbackMillis)
    }

    fun dismiss() {
        if (!showing) return
        showing = false
        closing = false
        mainHandler.removeCallbacks(exitFallback)
        motion.onDismissed()
        // Leaving the panel ends editing, and an offered Undo with it.
        finishEditing()
        canvases.forEach { it.editing = false }
        unregisterSystemDismissReceiver()
        weatherRefresh.onClosed()
        stopListening()
        updateAlarmySessionOptions(visible = false)
        // Kept for the next open, hidden and paused, unless it cannot be hidden.
        placement.untrack()
        setWidgetsShown(false)
        viewTreeOwners?.pause()
        panelView?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        backdrop.onDismissed()
        val hidden = runCatching {
            panelView?.let { panel ->
                val params = panel.layoutParams as? WindowManager.LayoutParams ?: panelParams()
                windowManager.updateViewLayout(panel, hideKeptPanelWindow(params))
            }
        }.isSuccess
        if (!hidden) releaseWindows()
        onDismissed()
    }

    /** Removes everything for good (the service is going away or Gesture Control is off). */
    fun release() {
        dismiss()
        releaseWindows()
        mainHandler.removeCallbacksAndMessages(null)
    }

    /**
     * Widgets on a hidden panel stop drawing: a clock or a spinner inside one would otherwise keep
     * redrawing an invisible window. Their layout and inflated views are kept.
     */
    private fun setWidgetsShown(shown: Boolean) {
        canvases.forEach { it.visibility = if (shown) View.VISIBLE else View.INVISIBLE }
    }

    private fun handleOutsideTouch(view: View, event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_OUTSIDE) return false
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val bounds = Rect(
            left = location[0].toFloat(),
            top = location[1].toFloat(),
            right = (location[0] + view.width).toFloat(),
            bottom = (location[1] + view.height).toFloat(),
        )
        if (!shouldDismissQuickControlsForOutsideTouch(event.actionMasked, event.rawX, event.rawY, bounds)) {
            return false
        }
        dismissAnimated()
        return true
    }

    private fun registerSystemDismissReceiver() {
        if (systemDismissReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                context,
                systemDismissReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
                },
                ContextCompat.RECEIVER_EXPORTED,
            )
            systemDismissReceiverRegistered = true
        }
    }

    private fun unregisterSystemDismissReceiver() {
        if (!systemDismissReceiverRegistered) return
        runCatching { context.unregisterReceiver(systemDismissReceiver) }
        systemDismissReceiverRegistered = false
    }

    private fun updateAlarmySessionOptions(visible: Boolean) {
        // A provider may hold card positions while the panel is open. End that visit when the
        // panel closes, allowing the next visit to start with a fresh chronological list.
        panelState.pages.flatten().forEach { widgetId ->
            val provider = appWidgetManager.getAppWidgetInfo(widgetId)?.provider
            if (provider?.packageName == "com.rohitvarma.alarmy") {
                runCatching {
                    appWidgetManager.updateAppWidgetOptions(widgetId, Bundle().apply {
                        putLong("com.rohitvarma.alarmy.option.WIDGET_SESSION_ID", System.nanoTime())
                        putBoolean("com.rohitvarma.alarmy.option.WIDGET_HOST_VISIBLE", visible)
                    })
                }
            }
        }
    }

    /** The opening has landed (never a warm-up): fresh weather is asked for now, so it costs the opening nothing. */
    private fun onOpeningLanded() {
        if (!showing) return
        onOpened()
        if (!look.refreshWeather || closing) return
        weatherRefresh.onOpened(
            panelState.pages.flatten().filter { id ->
                appWidgetManager.getAppWidgetInfo(id)?.provider?.packageName == PIXEL_WEATHER_PACKAGE
            },
            hostViews::get,
        )
    }

    /** Test hook: the weather refresh's last result, and the weather widgets' views. */
    fun dumpWeather(writer: java.io.PrintWriter) {
        writer.println("Widgets panel showing=$showing page=$currentPageIndex")
        weatherRefresh.dump(
            writer,
            hostViews.values.filter { it.appWidgetInfo?.provider?.packageName == PIXEL_WEATHER_PACKAGE },
        )
    }

    private fun startListening() {
        if (listening) return
        runCatching { appWidgetHost.startListening() }
            .onSuccess { listening = true }
    }

    private fun stopListening() {
        if (!listening) return
        runCatching { appWidgetHost.stopListening() }
        listening = false
    }

    /** The card's size for [size]: steady dp, made smaller only where the screen has no room. */
    private fun cardSizeFor(size: WidgetPanelSize): DpSize {
        val (width, height) = widgetPanelCardSizeDp(context, size)
        return DpSize(width.dp, height.dp)
    }

    // The window's width is set, not wrapped: Android first lays a wrapped overlay out at dialog
    // width (about 320 dp), and a fixed-size card then silently shrank to fit it.
    private fun panelParams() = WindowManager.LayoutParams(
        ((cardSize.width.value + 2f * CARD_PADDING_DP) * context.resources.displayMetrics.density).roundToInt(),
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.CENTER
        windowAnimations = 0
    }

    private fun startEditing() {
        if (editing || !showing) return
        editing = true
        barMode = BarMode.BUTTONS
    }

    private fun finishEditing() {
        editing = false
        barMode = BarMode.BUTTONS
        widgetDragActive = false
        makeRemovalFinal()
    }

    /** The last removal can no longer be undone: its widgets are deleted for good. */
    private fun makeRemovalFinal() {
        val done = removal ?: return
        removal = null
        done.widgetIds.forEach { appWidgetId ->
            hostViews.remove(appWidgetId)?.let { hostView -> (hostView.parent as? ViewGroup)?.removeView(hostView) }
            runCatching { appWidgetHost.deleteAppWidgetId(appWidgetId) }
        }
    }

    private fun updatePanelSize(panelSize: WidgetPanelSize) {
        panelState = WidgetPanelStore.savePanelSize(context, panelSize)
        cardSize = cardSizeFor(panelSize)
        panelView?.let { panel ->
            val params = panel.layoutParams as? WindowManager.LayoutParams
            if (params != null) {
                params.width = panelParams().width
                runCatching { windowManager.updateViewLayout(panel, params) }
            }
        }
    }

    /** The real page the pager shows at [position]. */
    private fun realPageAt(position: Int): Int =
        WidgetPageRing.realPage(position, ringOrigin, panelState.pages.size)

    /** A move to real page [page] the short way round, from the page the pager is heading to. */
    private fun requestPage(page: Int) {
        val target = page.coerceIn(0, panelState.pages.lastIndex)
        pageRequest = PageRequest(
            WidgetPageRing.nearestPosition(pagerState.targetPage, ringOrigin, panelState.pages.size, target),
        )
    }

    /** Takes a widget off its page; it stays restorable (Undo) until the next removal or Done. */
    private fun removeWidget(appWidgetId: Int) {
        val pageIndex = panelState.pages.indexOfFirst { appWidgetId in it }
        if (pageIndex < 0) return
        makeRemovalFinal()
        val position = panelState.pages[pageIndex].indexOf(appWidgetId)
        val frame = panelState.widgetFrames[appWidgetId]
        val label = widgetLabel(appWidgetId)
        panelState = WidgetPanelStore.removeWidget(context, appWidgetId)
        removal = Removal("$label removed", listOf(appWidgetId), pageIndex) { state ->
            state.withWidgetRestored(pageIndex, position, appWidgetId, frame)
        }
    }

    /** Removes the page on screen with its widgets, restorable the same way. */
    private fun removeCurrentPage() {
        if (panelState.pages.size <= 1) return
        makeRemovalFinal()
        val index = currentPageIndex.coerceIn(0, panelState.pages.lastIndex)
        val widgetIds = panelState.pages[index]
        val frames = panelState.widgetFrames.filterKeys(widgetIds::contains)
        panelState = WidgetPanelStore.removePage(context, index)
        removal = Removal(
            when (widgetIds.size) {
                0 -> "Page removed"
                1 -> "Page and its widget removed"
                else -> "Page and its ${widgetIds.size} widgets removed"
            },
            widgetIds,
            index,
        ) { state -> state.withPageRestored(index, widgetIds, frames) }
        requestPage(panelState.currentPage)
    }

    private fun undoRemoval() {
        val undone = removal ?: return
        removal = null
        panelState = WidgetPanelStore.update(context, undone.restore)
        requestPage(undone.page)
    }

    /**
     * A widget let go against the page's side moves to the page before or after (a new page past
     * the last), into the nearest free spot there at its size.
     */
    private fun moveWidgetToPage(appWidgetId: Int, direction: Int, frame: WidgetPanelFrame) {
        val fromPage = panelState.pages.indexOfFirst { appWidgetId in it }
        if (fromPage < 0) return
        val targetPage = fromPage + direction
        if (targetPage < 0) {
            panelView?.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.REJECT
                } else {
                    HapticFeedbackConstants.LONG_PRESS
                },
            )
            return
        }
        // A widget alone on the last page has nowhere new to go.
        if (targetPage == panelState.pages.size && panelState.pages[fromPage].size <= 1) return
        val (pageWidth, pageHeight) = widgetPageSizeDp(cardSize.width.value, cardSize.height.value)
        val existing = panelState.pages.getOrNull(targetPage).orEmpty().mapNotNull(panelState.widgetFrames::get)
        val spot = freeSpotNear(frame.fitIn(pageWidth, pageHeight), existing, pageWidth, pageHeight)
            ?: placeWidgetFrame(existing, frame, pageWidth, pageHeight)
        panelState = WidgetPanelStore.update(context) { state ->
            state.withWidgetMovedToPage(appWidgetId, targetPage, spot)
        }
        requestPage(targetPage)
    }

    private fun addPage() {
        panelState = WidgetPanelStore.addPage(context)
        requestPage(panelState.pages.lastIndex)
    }

    private fun addWidget(pageIndex: Int) {
        // The picker reopens the panel where it was when it is done, still editing if it was.
        resumeAfterEditor = true
        resumeEditing = editing
        onAddWidget(pageIndex)
    }

    private fun openWidgetSettings(appWidgetId: Int) {
        resumeAfterEditor = true
        resumeEditing = editing
        onOpenWidgetSettings(appWidgetId)
    }

    @Composable
    private fun WidgetPanel() {
        val reveal = motion.reveal(ready = { placement.settled }, onClosed = ::dismiss, onOpened = ::onOpeningLanded)
        // How far the card shows its frost: 1 while open; a close eases it back to the solid tint
        // before the frost is cut and the card folds away.
        val clearLevel = remember(openCount) { Animatable(1f) }
        LaunchedEffect(backdrop.frostFadingOut, clearLevel) {
            if (!backdrop.frostFadingOut) return@LaunchedEffect
            clearLevel.animateTo(0f, tween(PanelBackdrop.CLEAR_OUT_MILLIS.toInt(), easing = FastOutSlowInEasing))
            backdrop.finishFadeOut()
        }
        val glassAlpha = backdrop.glassAlpha(clearLevel.value)
        // The dim, the background blur and the card's frost all follow the card as it grows out
        // of the edge, and fold away with it.
        LaunchedEffect(openCount) {
            snapshotFlow {
                PanelBackdrop.Frame(
                    progress = reveal(),
                    open = true,
                    scrubbing = motion.scrubbing,
                    exiting = motion.exiting,
                )
            }.collect { frame -> if (showing) backdrop.onRevealFrame(frame) }
        }
        // Once the card starts to grow, the widgets glide up into place one after another.
        LaunchedEffect(openCount) {
            if (openCount == 0) return@LaunchedEffect
            snapshotFlow { reveal() > 0f }.first { it }
            if (!showing) return@LaunchedEffect
            val speed = if (motion.animationsEnabled) motion.speed else 0f
            canvases.forEach { it.playEntrance(speed) }
        }
        // The edit bar has its own slot below the card, outside the card's reveal, so the window
        // never changes height for it (growing a window frame by frame makes its content shiver).
        Column {
            Box(
                modifier = Modifier
                    .onGloballyPositioned { layerBounds = it.boundsInWindow() }
                    // Outside the reveal's layer, so it runs on every frame of it: the frost
                    // follows the progress each frame was really drawn with.
                    .drawWithContent {
                        drawContent()
                        val drawn = reveal()
                        if (showing) backdrop.onCardDrawn(drawn)
                    }
                    // The card grows out of the edge beside the thumb and folds back into it as it closes.
                    .panelReveal(
                        reveal,
                        placement,
                        exiting = { motion.exiting },
                        openingAlpha = if (backdrop.opensOpaque) 1f else 0.85f,
                    )
                    .onGloballyPositioned { layerCoordinates = it }
                    .pointerInput(Unit) { dragToClose() },
            ) {
                WidgetCard(glassAlpha, reveal)
            }
            EditSlot(reveal)
        }
    }

    /**
     * Pulling the card down folds it away with the finger; letting go far enough (or flinging)
     * closes it, otherwise it springs back open. Sideways belongs to the pages, and a widget that
     * takes the touch (a list, a button) keeps it.
     */
    private suspend fun PointerInputScope.dragToClose() {
        val closeRange = DRAG_CLOSE_RANGE_DP.dp.toPx()
        val commitDistance = DRAG_CLOSE_COMMIT_DP.dp.toPx()
        val flingSpeed = DRAG_CLOSE_FLING_DP.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var dragging = false
            var armed = false
            val velocity = VelocityTracker()
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!dragging) {
                    if (change.isConsumed || motion.exiting || editing) break
                    val travel = change.position - down.position
                    if (travel.getDistance() > viewConfiguration.touchSlop) {
                        if (travel.y < travel.getDistance() * DRAG_CLOSE_DOWN_RATIO) break
                        dragging = true
                        // The card follows the finger once its frost is gone.
                        backdrop.cutFrost()
                    }
                }
                velocity.addPosition(change.uptimeMillis, change.position)
                if (dragging) {
                    change.consume()
                    val distance = (change.position - down.position).y.coerceAtLeast(0f)
                    if (change.pressed) {
                        if (!backdrop.frostBusy) motion.scrubClose(distance, closeRange)
                        val nowArmed = distance >= commitDistance
                        if (nowArmed != armed) {
                            armed = nowArmed
                            panelView?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    } else {
                        val fling = velocity.calculateVelocity().y
                        if (armed || fling > flingSpeed) {
                            motion.setReleaseVelocity(fling.coerceAtLeast(0f), closeRange)
                            dismissAnimated()
                        } else {
                            motion.releaseScrub(fling, closeRange)
                        }
                    }
                }
                if (!change.pressed) break
            }
            if (motion.scrubbing) motion.releaseScrub()
        }
    }

    /**
     * The room below the card the window always keeps. While editing, the edit bar folds out in
     * it (so nothing moves or resizes for it); otherwise a tap there closes the panel like any tap
     * outside the card. It fades with the card's reveal as the panel opens and closes.
     */
    @Composable
    private fun EditSlot(reveal: () -> Float) {
        Box(
            modifier = Modifier
                .width(cardSize.width + (CARD_PADDING_DP * 2).dp)
                .height(EDIT_SLOT_DP.dp)
                .onSizeChanged { editSlotPx = it.height }
                .pointerInput(Unit) { detectTapGestures { if (!editing && showing) dismissAnimated() } }
                .graphicsLayer {
                    alpha = ((reveal() - EDIT_BAR_FADE_FROM) / (1f - EDIT_BAR_FADE_FROM)).coerceIn(0f, 1f)
                },
            contentAlignment = Alignment.TopCenter,
        ) {
            // Each opening starts the bar as it should be, never replaying the last close's fold.
            key(openCount) {
                val barState = remember { MutableTransitionState(editing) }
                barState.targetState = editing
                AnimatedVisibility(
                    visibleState = barState,
                    enter = expandVertically(
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(tween(160)),
                    exit = shrinkVertically(tween(180), shrinkTowards = Alignment.Top) + fadeOut(tween(120)),
                ) {
                    EditBarContent()
                }
            }
        }
    }

    @Composable
    private fun WidgetCard(glassAlpha: Float, reveal: () -> Float) {
        val shape = RoundedCornerShape(CARD_CORNER_DP.dp)
        val pageCount = panelState.pages.size

        // Each opening shows the page it was left on (the picker may have added one meanwhile).
        LaunchedEffect(openCount) {
            val page = panelState.currentPage.coerceIn(0, panelState.pages.lastIndex)
            if (realPageAt(pagerState.currentPage) != page || pagerState.currentPageOffsetFraction != 0f) {
                pagerState.scrollToPage(
                    WidgetPageRing.nearestPosition(pagerState.currentPage, ringOrigin, panelState.pages.size, page),
                )
            }
        }
        // Each request is a new object, so asking for the same page twice still moves there.
        LaunchedEffect(pageRequest) {
            val request = pageRequest ?: return@LaunchedEffect
            // Let the new pages compose first.
            delay(30L)
            pagerState.animateScrollToPage(request.position)
        }
        // Cascade moves each page's widgets as the pages turn; the page itself stays put.
        LaunchedEffect(pagerState, look.pageTurn) {
            if (look.pageTurn != WidgetPageTurn.CASCADE) {
                canvases.forEach { it.setCascade(0f, leaving = false) }
                return@LaunchedEffect
            }
            // In whole pages first: a Float can't hold a turn's fraction at a million.
            var last = pagerState.currentPage.toDouble() + pagerState.currentPageOffsetFraction
            var direction = 1f
            snapshotFlow { pagerState.currentPage.toDouble() + pagerState.currentPageOffsetFraction }.collect { position ->
                if (position != last) direction = if (position > last) 1f else -1f
                last = position
                canvases.forEach { canvas ->
                    val d = (canvas.pageIndex - position).toFloat()
                    val near = abs(d) < 1.5f && abs(d) > 0.0005f
                    canvas.setCascade(if (near) d else 0f, WidgetPageTurnMotion.isLeaving(d, direction))
                }
            }
        }
        // Also when a page is added or removed: the pager may not move, but the page it shows
        // has a new number (removing the last page leaves it on the new last one).
        LaunchedEffect(pagerState.currentPage, pagerState.isScrollInProgress, ringOrigin, pageCount) {
            if (!pagerState.isScrollInProgress && showing) {
                currentPageIndex = realPageAt(pagerState.currentPage)
                WidgetPanelStore.saveCurrentPage(context, currentPageIndex)
                // A page two or more away is built only once it is near.
                weatherRefresh.retry(hostViews::get)
            }
        }

        Box(
            modifier = Modifier
                .padding(CARD_PADDING_DP.dp)
                .size(cardSize)
                .onGloballyPositioned { coordinates ->
                    cardGlassCoordinates = coordinates
                    backdrop.onCardPositioned(coordinates)
                }
                .longPressToEdit()
                .panelGlass(shape, alpha = glassAlpha)
                .quickAppsRim(shape, backdrop.glass.rimPercent, MaterialTheme.colorScheme.primary)
                .clip(shape),
        ) {
            backdrop.FrostTopUp(glassAlpha, reveal, Modifier.matchParentSize())
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                // A widget being moved or resized holds the pages still; one page has nowhere to go.
                userScrollEnabled = !widgetDragActive && pageCount > 1,
                key = { it },
            ) { position ->
                val pageIndex = realPageAt(position)
                // Only the nearest copy of a page holds its live widgets (see WidgetPageRing).
                val live by remember(position) {
                    derivedStateOf {
                        WidgetPageRing.owns(
                            WidgetPageRing.distance(position, pagerState.currentPage, pagerState.currentPageOffsetFraction),
                            panelState.pages.size,
                        )
                    }
                }
                val hasWidgets = panelState.pages.getOrNull(pageIndex)?.isNotEmpty() == true
                Box(Modifier.fillMaxSize().pageTurn(position, pagerState, look.pageTurn, hasWidgets)) {
                    WidgetPage(position, pageIndex, live)
                }
            }
            PageDots(
                pageCount = pageCount,
                currentPage = realPageAt(pagerState.currentPage),
                onNextPage = {
                    if (panelState.pages.size > 1) {
                        // From the page it is heading to, so quick taps each move one page on, and
                        // the last page's next is the first, one page on.
                        pageRequest = PageRequest(pagerState.targetPage + 1)
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(34.dp),
            )
        }
    }

    /**
     * Real page [pageIndex] at pager [position]. A copy that is not [live] keeps its canvas but
     * holds no widgets: the live copy has them (a widget can be in only one place).
     */
    @Composable
    private fun WidgetPage(position: Int, pageIndex: Int, live: Boolean) {
        val pageIds = panelState.pages.getOrNull(pageIndex) ?: return
        if (pageIds.isEmpty()) {
            EmptyPage(pageIndex)
            return
        }
        val accent = MaterialTheme.colorScheme.primary.toArgb()
        AndroidView(
            factory = { pageContext ->
                WidgetCanvasLayout(pageContext).also { canvas ->
                    canvas.visibility = if (showing || warming) View.VISIBLE else View.INVISIBLE
                    canvases += canvas
                }
            },
            update = { canvas ->
                val widgetIds = if (live) pageIds else emptyList()
                // The page keeps its scroll when its widgets move to the copy on the other side.
                val heldBefore = canvas.holdsWidgets
                val heldPage = canvasPages[canvas]
                if (!live && heldBefore && heldPage != null) pageScroll[heldPage] = canvas.scrollY
                val carriedScroll = if (live && !heldBefore) {
                    canvases.firstOrNull { other ->
                        other !== canvas && other.holdsWidgets && canvasPages[other] == pageIndex
                    }?.scrollY ?: pageScroll[pageIndex]
                } else {
                    null
                }
                canvasPages[canvas] = pageIndex
                canvas.editing = editing
                // Its pager position: Cascade measures each page's turn from it.
                canvas.pageIndex = position
                canvas.glassTiles = look.glassTiles
                canvas.rimLight = look.rimLight
                canvas.accentColor = accent
                canvas.onFramesCommitted = { frames ->
                    panelState = WidgetPanelStore.saveWidgetFrames(context, frames)
                }
                canvas.onMoveToPage = ::moveWidgetToPage
                canvas.onWidgetSizeChanged = ::updateWidgetSizeWhenLaidOut
                canvas.onRemoveWidget = ::removeWidget
                canvas.onOpenWidgetSettings = ::openWidgetSettings
                canvas.onDragActiveChanged = { active -> widgetDragActive = active }
                // Read once here, not on every frame the edit badges are drawn.
                val withSettings = widgetIds.filter(::hasWidgetSettings).toSet()
                canvas.hasWidgetSettings = withSettings::contains
                canvas.bind(
                    widgetIds = widgetIds,
                    widgetFrames = panelState.widgetFrames,
                    providerInfoFor = appWidgetManager::getAppWidgetInfo,
                    hostViewFor = ::hostViewFor,
                    placeholderLabelFor = { appWidgetId -> WidgetPanelStore.label(context, appWidgetId) },
                )
                if (carriedScroll != null && carriedScroll > 0) canvas.takeUpScroll(carriedScroll)
            },
            onRelease = { canvas ->
                canvases -= canvas
                canvasPages -= canvas
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = WIDGET_PAGE_SIDE_DP.dp,
                    top = WIDGET_PAGE_TOP_DP.dp,
                    end = WIDGET_PAGE_SIDE_DP.dp,
                    bottom = WIDGET_PAGE_BOTTOM_DP.dp,
                ),
        )
    }

    /** A page with no widgets: what to do here, and a way to add one. */
    @Composable
    private fun EmptyPage(pageIndex: Int) {
        val colors = MaterialTheme.colorScheme
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 24.dp, end = 24.dp, bottom = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                "No widgets on this page",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = { addWidget(pageIndex) }) { Text("Add widget") }
            Spacer(Modifier.height(10.dp))
            Text(
                if (editing) "Remove page takes this page away" else "Long-press anywhere to edit",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }

    /** Where you are among the pages; a tap goes to the next one. */
    @Composable
    private fun PageDots(
        pageCount: Int,
        currentPage: Int,
        onNextPage: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        Row(
            modifier = modifier
                .pointerInput(Unit) { detectTapGestures { onNextPage() } }
                .semantics {
                    contentDescription = "Page ${currentPage + 1} of $pageCount. Long-press to edit widgets"
                },
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(pageCount) { index ->
                Box(
                    modifier = Modifier
                        .size(if (index == currentPage) 8.dp else 6.dp)
                        .clip(CircleShape)
                        .background(
                            if (index == currentPage) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.34f)
                            },
                        ),
                )
            }
        }
    }

    /**
     * A long-press anywhere on the card starts edit mode: on a widget, an empty spot, an empty
     * page or the dots (Rohit, 2026-12-09: on a full page the only empty spot was the strip at
     * the very bottom). Android widgets cannot act on a long-press themselves, so nothing of
     * theirs is taken; the widget under the finger gets a cancel, so its button does not fire.
     * A touch that moves past the slop (a scroll, a page turn, a pull down) is not a long-press.
     */
    private fun Modifier.longPressToEdit(): Modifier = pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (editing || motion.exiting || !showing) return@awaitEachGesture
            val windowPoint = cardGlassCoordinates
                ?.takeIf { it.isAttached }
                ?.localToWindow(down.position)
                ?: return@awaitEachGesture
            val onWidget = canvases.any { it.hasWidgetAtWindowPoint(windowPoint.x, windowPoint.y) }
            val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes
                        .firstOrNull { it.id == down.id }
                        ?: break
                    if (!change.pressed || change.isConsumed) break
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                true
            }
            if (released != null || editing || !showing) return@awaitEachGesture
            // Until 0.39.36 a press that any page's canvas placed on a widget was left alone; the
            // claims are logged so a dead spot can be traced to the page that claimed it.
            Log.i(
                "GestureWidgetPanel",
                "Long-press starts edit mode: onWidget=$onWidget page=$currentPageIndex claims=" +
                    canvases.filter { it.hasWidgetAtWindowPoint(windowPoint.x, windowPoint.y) }.map { canvasPages[it] },
            )
            panelView?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            startEditing()
            // The rest of this touch belongs to the long-press: nothing under it taps or scrolls.
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
                if (event.changes.none { it.pressed }) break
            }
        }
    }

    private fun hostViewFor(appWidgetId: Int): AppWidgetHostView? {
        val providerInfo = appWidgetManager.getAppWidgetInfo(appWidgetId) ?: return null
        if (labelled.add(appWidgetId)) {
            providerInfo.loadLabel(context.packageManager)?.toString()?.takeIf { it.isNotBlank() }?.let { label ->
                WidgetPanelStore.saveLabel(context, appWidgetId, label)
            }
        }
        return hostViews.getOrPut(appWidgetId) {
            appWidgetHost.createView(context, appWidgetId, providerInfo).apply {
                setPadding(0, 0, 0, 0)
            }
        }
    }

    private fun updateWidgetSizeWhenLaidOut(hostView: AppWidgetHostView) {
        hostView.post {
            if (hostView.width <= 0 || hostView.height <= 0) return@post
            val density = context.resources.displayMetrics.density
            val widthDp = (hostView.width / density).coerceAtLeast(1f)
            val heightDp = (hostView.height / density).coerceAtLeast(1f)
            val widthDpInt = widthDp.roundToInt()
            val heightDpInt = heightDp.roundToInt()
            val existingOptions = appWidgetManager.getAppWidgetOptions(hostView.appWidgetId)
            val freeformHostAlreadyReported = existingOptions.getBoolean(
                WIDGET_PANEL_FREEFORM_HOST_OPTION,
                false,
            )
            val sizeAlreadyReported = freeformHostAlreadyReported &&
                existingOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) == widthDpInt &&
                existingOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH) == widthDpInt &&
                existingOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) == heightDpInt &&
                existingOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) == heightDpInt
            if (sizeAlreadyReported) return@post
            val options = Bundle().apply {
                putBoolean(WIDGET_PANEL_FREEFORM_HOST_OPTION, true)
            }
            runCatching {
                if (!freeformHostAlreadyReported) {
                    // Android's API 31+ size helper returns before merging new options when its
                    // SizeF list is unchanged. Existing widgets can therefore keep the right size
                    // while silently missing our host-mode flag. Send that flag explicitly once.
                    hostView.updateAppWidgetOptions(options)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    hostView.updateAppWidgetSize(
                        options,
                        listOf(SizeF(widthDp, heightDp)),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    hostView.updateAppWidgetSize(
                        options,
                        widthDpInt,
                        heightDpInt,
                        widthDpInt,
                        heightDpInt,
                    )
                }
            }
        }
    }

    /**
     * Below the card while editing: Done on the thumb's side, Add widget, Add page, Size and
     * Remove page; Size turns the bar into the three sizes. After a removal it offers Undo.
     */
    @Composable
    private fun EditBarContent() {
        val shape = RoundedCornerShape(22.dp)
        val colors = MaterialTheme.colorScheme
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 5.dp, end = 5.dp, bottom = 5.dp)
                .height(EDIT_BAR_HEIGHT_DP.dp)
                .panelGlass(shape, alpha = EDIT_BAR_GLASS_ALPHA)
                .quickAppsRim(shape, backdrop.glass.rimPercent, colors.primary)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Done sits on the side the panel opened from, nearest the thumb.
            if (openedFromLeft) DoneButton()
            val pending = removal
            when {
                pending != null -> {
                    Text(
                        text = pending.message,
                        modifier = Modifier
                            .weight(3f)
                            .padding(start = 10.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = ::undoRemoval) { Text("Undo") }
                    IconButton(onClick = ::makeRemovalFinal, modifier = Modifier.size(40.dp)) {
                        QuickGlyphIcon(
                            QuickGlyph.CLOSE,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier
                                .size(18.dp)
                                .semantics { contentDescription = "Dismiss Undo" },
                        )
                    }
                }
                barMode == BarMode.SIZE -> {
                    EditBarButton(QuickGlyph.BACK, "Back", "Back to the edit buttons") { barMode = BarMode.BUTTONS }
                    WidgetPanelSize.entries.forEach { size -> SizeChoice(size) }
                }
                else -> {
                    EditBarButton(QuickGlyph.ADD_WIDGET, "Add widget", "Add a widget to this page") {
                        addWidget(currentPageIndex)
                    }
                    EditBarButton(QuickGlyph.ADD_PAGE, "Add page", "Add a widget page") { addPage() }
                    EditBarButton(QuickGlyph.RESIZE, "Size", "Change the panel's size") { barMode = BarMode.SIZE }
                    if (panelState.pages.size > 1) {
                        EditBarButton(
                            QuickGlyph.REMOVE_PAGE,
                            "Remove page",
                            "Remove this page and its widgets",
                            weight = REMOVE_PAGE_WEIGHT,
                        ) {
                            removeCurrentPage()
                        }
                    }
                }
            }
            if (!openedFromLeft) DoneButton()
        }
    }

    @Composable
    private fun RowScope.DoneButton() {
        EditBarButton(
            glyph = QuickGlyph.DONE,
            label = "Done",
            description = "Finish editing",
            highlighted = true,
            weight = DONE_WEIGHT,
            onClick = ::finishEditing,
        )
    }

    @Composable
    private fun RowScope.EditBarButton(
        glyph: QuickGlyph,
        label: String,
        description: String,
        highlighted: Boolean = false,
        weight: Float = 1f,
        onClick: () -> Unit,
    ) {
        val view = LocalView.current
        val interactionSource = remember { MutableInteractionSource() }
        val pressScale by rememberPressScale(interactionSource)
        val colors = MaterialTheme.colorScheme
        Column(
            modifier = Modifier
                .weight(weight)
                .fillMaxHeight()
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(RoundedCornerShape(18.dp))
                .then(
                    if (highlighted) Modifier.background(colors.primaryContainer.copy(alpha = 0.78f)) else Modifier,
                )
                .clickable(interactionSource = interactionSource, indication = ripple()) {
                    view.tapHaptic()
                    onClick()
                }
                .semantics(mergeDescendants = true) { contentDescription = description },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            QuickGlyphIcon(
                glyph,
                tint = colors.primary,
                contrast = if (highlighted) colors.onPrimary else GlyphInk,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                label,
                // Tighter than labelSmall's tracking, and a little smaller on Compact's narrower
                // bar, so "Remove page" fits its share of the bar.
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 0.sp,
                    fontSize = if (cardSize.width < NARROW_BAR_DP.dp) 10.sp else 11.sp,
                ),
                color = if (highlighted) colors.onPrimaryContainer else colors.onSurface,
                maxLines = 1,
            )
        }
    }

    /** One of the three sizes, drawn to scale; the chosen one is lit. */
    @Composable
    private fun RowScope.SizeChoice(size: WidgetPanelSize) {
        val view = LocalView.current
        val colors = MaterialTheme.colorScheme
        val selected = panelState.panelSize == size
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(18.dp))
                .then(if (selected) Modifier.background(colors.primary.copy(alpha = 0.16f)) else Modifier)
                .clickable {
                    view.tapHaptic()
                    updatePanelSize(size)
                }
                .semantics(mergeDescendants = true) {
                    contentDescription = "${size.displayName} size" + if (selected) ", chosen" else ""
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Canvas(Modifier.size(24.dp)) {
                val largest = WidgetPanelSize.entries.maxOf { it.heightDp }.toFloat()
                val h = this.size.height * size.heightDp / largest
                val w = h * size.widthDp / size.heightDp.toFloat()
                val topLeft = Offset((this.size.width - w) / 2f, (this.size.height - h) / 2f)
                val corner = CornerRadius(2.5.dp.toPx())
                if (selected) {
                    drawRoundRect(colors.primary, topLeft, Size(w, h), corner)
                } else {
                    drawRoundRect(colors.onSurfaceVariant, topLeft, Size(w, h), corner, style = Stroke(1.5.dp.toPx()))
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                size.displayName,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) colors.primary else colors.onSurface,
                maxLines = 1,
            )
        }
    }

    /** Widgets that declare a settings screen they can reopen, as the launcher's Customize requires. */
    private fun hasWidgetSettings(appWidgetId: Int): Boolean {
        val info = appWidgetManager.getAppWidgetInfo(appWidgetId) ?: return false
        if (info.configure == null) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.P ||
            info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
    }

    private fun widgetLabel(appWidgetId: Int): String = appWidgetManager
        .getAppWidgetInfo(appWidgetId)
        ?.loadLabel(context.packageManager)
        ?.toString()
        ?.takeIf { it.isNotBlank() }
        ?: WidgetPanelStore.label(context, appWidgetId)
        ?: "Widget"

    /**
     * A page's pose as the pages turn ([WidgetPageTurnMotion], shared with the Settings
     * previews). Cascade needs widgets to move, so an empty page simply slides. Shade darkens
     * only what is drawn (the widgets), never the empty glass around them.
     */
    private fun Modifier.pageTurn(
        page: Int,
        state: androidx.compose.foundation.pager.PagerState,
        turn: WidgetPageTurn,
        hasWidgets: Boolean,
    ): Modifier {
        val shown = if (turn == WidgetPageTurn.CASCADE && !hasWidgets) WidgetPageTurn.SLIDE else turn
        if (shown == WidgetPageTurn.SLIDE) return this
        fun pose(): WidgetPagePose =
            WidgetPageTurnMotion.pose(
                shown,
                WidgetPageRing.distance(page, state.currentPage, state.currentPageOffsetFraction),
            )
        return this
            .graphicsLayer {
                val pose = pose()
                translationX = pose.shiftFraction * size.width
                scaleX = pose.scale
                scaleY = pose.scale
                alpha = pose.alpha
                rotationY = pose.rotationY
                transformOrigin = TransformOrigin(pose.pivotX, 0.5f)
                cameraDistance = PAGE_CAMERA_DISTANCE * density
                compositingStrategy = if (pose.alpha < 1f || pose.shade > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            }
            .drawWithContent {
                drawContent()
                val shade = pose().shade
                if (shade > 0f) drawRect(Color.Black.copy(alpha = shade), blendMode = BlendMode.SrcAtop)
            }
    }

    private companion object {
        const val WIDGET_PANEL_PERFORMANCE_TAG = "GestureWidgetPanelPerf"
        const val WIDGET_PANEL_TAG = "GestureWidgetPanel"
        const val CARD_CORNER_DP = 28f
        // Room between the window's edge and the card, for the rim's halo.
        const val CARD_PADDING_DP = WIDGET_CARD_PADDING_DP
        // The edit bar folds out below the card, in a slot the window always keeps for it.
        const val EDIT_BAR_HEIGHT_DP = 54
        const val EDIT_SLOT_DP = EDIT_BAR_HEIGHT_DP + 5
        const val EDIT_BAR_FADE_FROM = 0.6f
        const val EDIT_BAR_GLASS_ALPHA = 0.97f
        const val DONE_WEIGHT = 0.85f
        // The longest label gets a little more of the bar.
        const val REMOVE_PAGE_WEIGHT = 1.2f
        const val NARROW_BAR_DP = 360
        // How far the camera sits from a turning page (Cube), in dp: far enough that the turn
        // stays gentle at the panel's size.
        const val PAGE_CAMERA_DISTANCE = 28f
        const val DRAG_CLOSE_RANGE_DP = 140
        const val DRAG_CLOSE_COMMIT_DP = 64
        const val DRAG_CLOSE_FLING_DP = 900
        // Only a pull within about 50 degrees of straight down folds the card; sideways turns pages.
        const val DRAG_CLOSE_DOWN_RATIO = 0.6f
    }
}
