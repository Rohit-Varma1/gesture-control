package com.rohitvarma.gesturecontrol

import android.content.Context
import android.media.session.MediaSession
import androidx.compose.animation.AnimatedVisibility
import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.addOutline
import android.view.Choreographer
import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.snapshotFlow
import kotlin.math.roundToInt
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.DpSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.key
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.withFrameMillis
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.delay
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp

private const val QUICK_APPS_PERFORMANCE_TAG = "GestureQuickAppsPerf"
/** Long enough for every app menu look to finish folding away. */
private const val ACTIONS_CLOSE_MILLIS = 900L
/** Long enough for the hidden warm-up opening to play through at any panel speed. */
internal const val WARM_UP_MILLIS = 1_200L
// A pull down on the card that swaps Quick Apps for Quick Controls (as Quick Controls' pulls).
private const val PULL_SWITCH_RANGE_DP = 140
private const val PULL_SWITCH_COMMIT_DP = 64
private const val PULL_SWITCH_FLING_DP = 900
// How much more down than sideways a drag must be to be a pull (else a page turn).
private const val PULL_SWITCH_STEEPNESS = 1.4f
// A sideways swipe on the card steps setups: clearly sideways, and the card gives a little
// under the thumb (a fifth of a pull down's fold).
private const val SETUP_SWIPE_RATIO = 0.8f
private const val SETUP_SWIPE_GIVE = 0.2f
// Swipe up for the next page: how far the page follows the finger, how far it slides out, from
// how far below the next comes in (shares of the grid's height), how quickly it fades.
private const val PAGE_LIFT_GIVE = 0.35f
private const val PAGE_LIFT_OUT = 0.45f
private const val PAGE_LIFT_IN = 0.35f
private const val PAGE_LIFT_FADE = 0.45f
private const val PAGE_LIFT_OUT_MILLIS = 120

/** A focus-free Quick Apps popup that leaves the current foreground activity resumed. */
internal class QuickAppsOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onDismissed: () -> Unit,
    private val onOpenEditor: (String?) -> Unit,
    private val onCreateShortcut: (String?) -> Unit,
    private val onLaunchSystemShortcut: (String, String) -> Unit,
    private val onLaunchWindowedApp: (OverlayQuickApp, RecentTaskWindowAction) -> Unit,
    private val onLaunchSplitApp: (OverlayQuickApp) -> Unit,
    private val onForceStopApp: (OverlayQuickApp) -> Unit,
    // A pull down on the card swaps it for Quick Controls (2026-10-28, Rohit's idea).
    private val onSwitchPanel: () -> Unit = {},
    private val recentAppsProvider: () -> List<RecentAppShortcut> = { emptyList() },
    // Called off the main thread while the panel is open.
    private val nowPlayingProvider: () -> List<MediaSession.Token> = { emptyList() },
    // Called once the panel has finished opening.
    private val onOpened: () -> Unit = {},
    // Takes a picture of what is on screen (and where it lies), for the materials that show
    // what is behind them; answers on the main thread, with nulls when it can't.
    private val captureBackdrop: ((android.graphics.Bitmap?, android.graphics.Rect?) -> Unit) -> Unit = { it(null, null) },
    /** The kept picture of Home, for an interior that is glass over Home whatever app is in front. */
    private val homeBackdrop: ((locked: Boolean) -> HomeGlassLoan?)? = null,
) {
    private var showNowPlaying by mutableStateOf(false)
    // The last track Now playing showed, so the next opening shows it from its first frame: the
    // pill folding in as the card opened made the card grow mid-opening (and the frost flicker).
    @Volatile
    private var lastNowPlaying: NowPlaying? = null
    // The same, as state, for the hidden panel to keep in place.
    private var lastNowPlayingShown by mutableStateOf<NowPlaying?>(null)
    private var tapHapticPercent = GestureControlPreferences.DEFAULT_PANEL_TAP_HAPTIC_PERCENT
    private var recentApps by mutableStateOf<List<RecentAppShortcut>>(emptyList())
    private var viewTreeOwners = OverlayViewTreeOwners()
    private val preferences = GestureControlPreferences.preferences(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    // An open app menu, edit mode or a drag keeps the panel up; the timer starts again after.
    private val dismissForInactivity = Runnable {
        if (actionsApp == null && !editing && dragKey == null && pendingRemovalUndo == null) {
            dismissAnimated()
        }
    }
    private val motion = OverlayMotion(context, gatedByReveal = true)
    private var placement = PanelPlacement(context, windowManager, anchor = null)
    private val exitFallback = Runnable { dismiss() }
    // Which folder the tile cascade last played for; entering another folder replays it.
    private var entranceFolderId: String? = null
    private var inactivityTimeoutMillis = 0L
    private val removalUndo = QuickAppsRemovalUndo(preferences)
    private var pendingRemovalUndo by mutableStateOf<QuickAppsRemovalUndo.Entry?>(null)
    private var quickApps by mutableStateOf<List<OverlayQuickApp>>(emptyList())
    private var quickShortcuts by mutableStateOf<List<OverlayQuickShortcut>>(emptyList())
    private var quickFolders by mutableStateOf<List<OverlayQuickFolder>>(emptyList())
    private var quickAppItemOrder by mutableStateOf<List<QuickAppItemRef>>(emptyList())
    private var activeFolderId by mutableStateOf<String?>(null)
    // One edit mode: remove badges, drag to rearrange or drop into a folder, and the edit bar.
    private var editing by mutableStateOf(false)
    // The tile being dragged in edit mode, by key, and the order shown while it moves.
    private var dragKey by mutableStateOf<String?>(null)
    private var dragOrder by mutableStateOf<List<QuickAppItemRef>?>(null)
    // Where the dragging finger is, in window pixels, and where it holds the tile.
    private var dragPoint by mutableStateOf(Offset.Unspecified)
    private var dragGrab = Offset.Zero
    // The folder a dragged app or shortcut will drop into if let go now.
    private var dropFolderKey by mutableStateOf<String?>(null)
    private var gridCoordinates: LayoutCoordinates? = null
    // Inlay and Carved cover the whole card, while their landings follow the real icon grid.
    private var interiorGridBounds by mutableStateOf<Rect?>(null)
    // The height of the main card's inside, so opening a folder never shrinks the card.
    private var mainCardHeightPx by mutableIntStateOf(0)
    // How much of the edit bar is showing, while it folds in and out.
    private var editBarHeightPx = 0
    // Frosted glass behind the card (Android 12+), shown once the card has opened.
    private var frost: PanelFrost? = null
    // The look chosen in Settings, read at each opening.
    private var glass by mutableStateOf(QuickAppsGlass())
    private var alive by mutableStateOf(QuickAppsAlive())
    private var interior by mutableStateOf(QuickAppsInterior.CLASSIC)
    private var surfaceAlive by mutableStateOf(QuickAppsAlive())
    // A material interior's body, its clock and where the finger has been; the dim layer draws it.
    private val materialStage = QuickAppsMaterialStage(context)
    // The reveal's value this frame, so the body can take the card's place as the dim layer draws.
    private var revealNow: (() -> Float)? = null
    private var materialTicking = false
    private var backdropGeneration = 0
    private var backdropPicture: MaterialBackdropPicture? = null
    // The screen as the panel opened, for a dim style drawn from it (Recede, Duotone, Relief).
    private var dimPicture: DimPicture? = null
    private val backdropExecutor by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "GestureMaterialBackdrop").apply { isDaemon = true } }
    }
    private val materialTick = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!showing || !materialStage.active || !materialStage.moving) {
                materialTicking = false
                return
            }
            if (materialStage.wantsFrame(SystemClock.uptimeMillis())) scrimView?.invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }
    /**
     * In a folder, a sculpted shape or a material ends the card's padding below its own grid rather
     * than at the held card's bottom (`quickAppsSculptedInterior`); card pixels, NaN when that
     * doesn't apply.
     */
    private val outlineFitBottom: Float
        get() {
            if ((!interior.sculpted && interior.material == null) || activeFolderId == null) return Float.NaN
            val grid = interiorGridBounds ?: return Float.NaN
            return grid.bottom + grid.left
        }
    // Tiles' shadows and glows reach past the icons; the grid leaves room so they aren't cut.
    // The last row's reflections hang below it and must fade out before the grid's edge.
    private val gridRoomDp: Int
        get() = when {
            alive.floor > 0f || alive.blocks > 0f -> FLOOR_ROOM_DP
            alive.needsRoom -> ALIVE_ROOM_DP
            else -> 0
        }
    // Icon size: how big each icon and its tile are drawn in its unchanged place (1 is 100%).
    private var iconScale by mutableFloatStateOf(1f)
    // Rows per page as set (2 to 6); [pageRows] is what the look in use can hold.
    private var rowsSetting by mutableIntStateOf(GestureControlPreferences.DEFAULT_QUICK_APPS_ROWS)
    private val pageRows: Int get() = rowsSetting.coerceAtMost(interior.maxRows)
    private val pageSize: Int get() = pageRows * 4
    // A tap on one of a folder's little icons opens that app ("Open apps from a folder's icons").
    private var folderTapOpensApp by mutableStateOf(false)
    // The look strip (edit mode > Look) and the saved setups, as Quick Controls has them.
    private var lookStripOpen by mutableStateOf(false)
    private var lookStripTab by mutableStateOf(QaLookTab.SAVED)
    private var setups by mutableStateOf(emptyList<PanelSetup>())
    private var activeSetup by mutableStateOf(-1L)
    private var deleteAsk by mutableStateOf<Long?>(null)
    private var lookStripStart: Pair<Long, Map<String, Any?>>? = null
    private var lookStripVersion by mutableIntStateOf(0)
    private var restyleTick by mutableIntStateOf(0)
    private var dotStyle by mutableStateOf(SetupDotStyle.FROSTED)
    private val setupDotAreas = HashMap<Long, Rect>()
    // A long-press on a dot: the setup asked about, and where its Delete chip is.
    private var dotDeleteAsk by mutableStateOf<Long?>(null)
    private var dotDeleteArea: Rect? = null
    private val endDotDeleteAsk = Runnable {
        dotDeleteAsk = null
        scheduleInactivityDismissal()
    }
    private var editSlotCoordinates: androidx.compose.ui.layout.LayoutCoordinates? = null
    // Seconds since the card started to open (scaled by the panel's speed), for the card effects
    // that play as it opens: the rim's running light, trailing icons, the jelly landing.
    private var openSeconds by mutableFloatStateOf(AliveMotion.SETTLED_SECONDS)
    // Breathing colour's slow clock; it ticks only while the panel is open.
    private var breathSeconds by mutableFloatStateOf(0f)
    // The tile a finger is on (pressed, or under a drag-to-pick), for Touch glow.
    private var touchGlowKey by mutableStateOf<String?>(null)
    private val rimPathCache = RimPathCache()
    // Soft blur of the screen around the panel, rising and falling with the card.
    private var backdropBlur: PanelFrost? = null
    private var backdropBlurOn = false
    // The frost window is placed for this opening and follows the growing card (Android 12+).
    private var frostTracking = false
    private var lastRevealProgress = 0f
    // Where the frost was shown on screen this frame and the one before; the card tops up to its
    // solid tint whatever lies outside both, so a frost a frame behind the card never shows sharp.
    private var frostShown: android.graphics.RectF? = null
    private var frostShownBefore: android.graphics.RectF? = null
    // Bumped when the frost follows the card outside the opening's frames, so the top-up redraws.
    private var frostFollowTick by mutableIntStateOf(0)
    // The dim over the status bar: the dim layer below it stops there (see statusStripParams).
    private var statusStripView: DimView? = null
    private var cardGlassCoordinates: LayoutCoordinates? = null
    // True while any frost shows; the card's fill goes solid the moment it is cut.
    private var frostOn by mutableStateOf(false)
    // The card is changing size (music starting or stopping): the frost steps out until it settles.
    private var frostPaused by mutableStateOf(false)
    private val resumeFrost = Runnable { frostPaused = false }
    private var frostedSize: IntSize? = null
    private var frostCutting = false
    private var closeAfterFrost = false
    // Closing: the card is easing back to solid before the frost is cut.
    private var frostFadingOut by mutableStateOf(false)
    // Cuts the frost and starts the close once the card is solid (or if that easing never ran).
    private val closeAfterFrostFade = Runnable {
        if (!frostFadingOut) return@Runnable
        frostFadingOut = false
        cutFrost {
            closeAfterFrost = false
            if (showing) dismissAnimated()
        }
    }
    private val afterFrostCut = mutableListOf<() -> Unit>()
    // Which side the panel opened from, so the edit bar keeps Done nearest the thumb.
    private var openedFromLeft by mutableStateOf(false)
    // An editor screen launched from the panel reopens it where it was, still editing.
    private var lastAnchor: PanelAnchor? = null
    private var resumeAfterEditor = false
    private var resumeEditing = false
    // Every displayed item by key while a drag runs.
    private var dragRefs: Map<String, QuickAppItemRef> = emptyMap()
    // The app whose long-press menu is open. Visual Recents' app menu draws it, in the look
    // chosen for that menu, in its own full-screen window above the panel.
    private var actionsApp by mutableStateOf<OverlayQuickApp?>(null)
    private var actionsSource by mutableStateOf<Rect?>(null)
    private var actionsLook by mutableStateOf(RecentAppActionsLook.AURORA)
    // How far the panel behind the menu has sunk out of focus, 0 to 1.
    private val actionsBackdrop = ActionsBackdrop()
    private var actionsView: ComposeView? = null
    // Every app tile's bounds in the panel window, so the menu can grow out of the pressed icon.
    private val tileBounds = mutableMapOf<String, Rect>()
    private val hideActionsWindow = Runnable {
        if (actionsApp == null) actionsView?.let { view ->
            runCatching { windowManager.updateViewLayout(view, hideKeptPanelWindow(fullScreenScrimParams())) }
        }
    }
    // Every tile's bounds in the panel window, by key: a long-press beside them starts editing,
    // and Touch glow lights the one a finger lands on.
    private val tileTargets = mutableMapOf<String, Rect>()
    private var cardCoordinates: LayoutCoordinates? = null
    // The grid of the page showing, which edit-mode dragging reads tiles from.
    private var gridState: LazyGridState? = null
    private var quickPageRequest by mutableStateOf<QuickPageRequest?>(null)
    // Swipe up for the next page (2026-11-13, Rohit: dots were "cumbersome"): how many pages the
    // grid showing has, how far a finger has pushed the page up, and what to do on letting go.
    private var quickPagesShown = 0
    private var pageLiftDrag by mutableStateOf<Float?>(null)
    private var pageLiftEnd by mutableStateOf<PageLiftEnd?>(null)
    // The panel's untransformed bounds.
    private var panelBounds: Rect? = null
    private var scrimView: DimView? = null
    private var panelView: ComposeView? = null
    @Volatile private var showing = false

    /** Its close has been asked for: the frost and dim over the screen (and the phone's pill) are on their way out. */
    @Volatile var closing = false
        private set

    val isShowing: Boolean
        get() = showing

    // The panel is built once and then kept, hidden, between opens: building it (creating its
    // window, composing it and laying out every tile) took about 100 ms, which every open used to
    // spend frozen before it could start to move.
    // True while the panel is open; hidden, it composes nothing that polls (Now playing).
    private var open by mutableStateOf(false)
    // Counts opens, so per-open state (the app glow, the tile cascade) starts fresh each time.
    private var openCount by mutableIntStateOf(0)

    /** Builds the panel hidden, so the first open does not have to. Safe to call repeatedly. */
    fun prebuild() {
        if (panelView != null || showing) return
        val settings = GestureControlPreferences.read(preferences)
        // Built with the interior it will open with. Built as Classic, the first opening swapped
        // the whole card on its first frame, and a sculpted one opened before its maps decoded.
        applySurface(settings)
        runCatching { attachHidden() }.onFailure { error ->
            Log.w(QUICK_APPS_PERFORMANCE_TAG, "Could not prebuild Quick Apps", error)
            release()
        }
        // Every saved setup's program, so the first switch to one from the dots does not stall.
        materialStage.warm(QuickAppsSetups.looks(preferences))
        if (settings.quickAppsShowNowPlaying) {
            // The media helper may still be starting; try again a little later if it isn't.
            prefetchNowPlaying()
            mainHandler.postDelayed({ if (!showing && lastNowPlaying == null) prefetchNowPlaying() }, NOW_PLAYING_RETRY_MILLIS)
        }
    }

    /**
     * Plays one opening while the panel stays hidden and untouchable. Left unused for hours
     * (overnight), Android reclaims the kept panel's memory and compiled code, and the first real
     * open then stuttered while pulling them back. Warmed after the screen comes on, that work is
     * done before the thumb gets there.
     */
    fun warmUp() {
        if (showing || warming) return
        val panel = panelView?.takeIf { it.isAttachedToWindow } ?: return
        warming = true
        placement.untrack()
        placement = PanelPlacement(context, windowManager, anchor = null)
        val settings = GestureControlPreferences.read(preferences)
        // An interior chosen in Settings since the last opening is composed and decoded here.
        applySurface(settings)
        motion.onShow(settings.quickAppsMotionPercent, prebuilt = true)
        viewTreeOwners.resume()
        panel.invalidate()
        mainHandler.postDelayed(finishWarmUp, WARM_UP_MILLIS)
        materialStage.warm(QuickAppsSetups.looks(preferences))
        if (settings.quickAppsShowNowPlaying) prefetchNowPlaying()
        Log.i(QUICK_APPS_PERFORMANCE_TAG, "Warming up the hidden panel")
        PanelJournal.note(context, "QA", "warm-up (screen on ${PanelJournal.sinceScreenOn()} ago)")
    }

    /**
     * Lets the hidden panel compose and measure once (its lifecycle is paused while hidden), so
     * the window already has the height it will open with and the opening needs no move.
     */
    private fun relayoutHidden() {
        if (showing || warming || panelView?.isAttachedToWindow != true) return
        viewTreeOwners.resume()
        panelView?.requestLayout()
        val choreographer = Choreographer.getInstance()
        choreographer.postFrameCallback {
            choreographer.postFrameCallback { if (!showing && !warming) viewTreeOwners.pause() }
        }
    }

    /**
     * Reads what is playing once, off the main thread, so the first opening after unlock shows
     * Now playing from its first frame. An empty answer (the helper still connecting) keeps the
     * last track.
     */
    private fun prefetchNowPlaying() {
        Thread {
            val tokens = runCatching(nowPlayingProvider).getOrDefault(emptyList())
            if (tokens.isEmpty()) return@Thread
            val snapshot = runCatching { nowPlayingSnapshot(context, tokens) }.getOrNull()
            lastNowPlaying = snapshot
            mainHandler.post {
                if (showing || lastNowPlayingShown?.title == snapshot?.title) return@post
                lastNowPlayingShown = snapshot
                relayoutHidden()
            }
        }.apply { name = "QuickAppsNowPlaying" }.start()
    }

    private var warming = false
    private val finishWarmUp = Runnable {
        warming = false
        if (!showing) viewTreeOwners.pause()
    }

    /** Removes the kept panel; the next open (or [prebuild]) builds a new one. */
    fun release() {
        if (showing) dismiss()
        placement.untrack()
        panelView?.let { runCatching { windowManager.removeView(it) } }
        scrimView?.let { runCatching { windowManager.removeView(it) } }
        statusStripView?.let { runCatching { windowManager.removeView(it) } }
        statusStripView = null
        actionsView?.let { runCatching { windowManager.removeView(it) } }
        frost?.release()
        frost = null
        backdropBlur?.release()
        backdropBlur = null
        backdropBlurOn = false
        frostOn = false
        cardGlassCoordinates = null
        mainHandler.removeCallbacks(hideActionsWindow)
        panelView = null
        scrimView = null
        actionsView = null
        tileBounds.clear()
        tileTargets.clear()
        panelBounds = null
        cardCoordinates = null
        gridCoordinates = null
        gridState = null
        viewTreeOwners.destroy()
        viewTreeOwners = OverlayViewTreeOwners()
    }

    private fun attachHidden() {
        val startedAt = SystemClock.elapsedRealtime()
        reloadQuickApps()
        val scrim = DimView(context).apply {
            setOnClickListener { dismissAnimated() }
            setOnTouchListener { _, event ->
                trackOverlayTouch(event)
                false
            }
        }
        val owners = viewTreeOwners
        val panel = ComposeView(context).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(owners)
            setViewTreeSavedStateRegistryOwner(owners)
            setViewTreeViewModelStoreOwner(owners)
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    // Touches on the app menu's window above are outside too; the menu owns them.
                    if (showing && actionsApp == null) dismissAnimated()
                    true
                } else {
                    false
                }
            }
            setContent {
                GestureControlTheme(fillWindow = false, panel = true, panelOpenKey = openCount, forceDark = interior.material != null) {
                    QuickAppsPanel()
                }
            }
        }
        val actions = ComposeView(context).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(owners)
            setViewTreeSavedStateRegistryOwner(owners)
            setViewTreeViewModelStoreOwner(owners)
            setContent {
                GestureControlTheme(fillWindow = false, panel = true, panelOpenKey = openCount) {
                    QuickAppActionsMenu()
                }
            }
        }
        scrimView = scrim
        panelView = panel
        actionsView = actions
        // The scrim goes in first so it stays beneath the panel for as long as both are kept.
        panel.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        windowManager.addView(scrim, hideKeptPanelWindow(fullScreenScrimParams()))
        val strip = DimView(context)
        statusStripView = strip
        windowManager.addView(strip, hideKeptPanelWindow(statusStripParams(1)))
        // Between the scrim and the panel, with the overlay token the scrim was given: the
        // background blur first, then the card's frost above it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val token = (scrim.layoutParams as? WindowManager.LayoutParams)?.token
            backdropBlur = PanelFrost(context, windowManager, cornerRadiusDp = 0f).also { it.attach(token) }
            frost = PanelFrost(context, windowManager, CARD_CORNER_DP - FROST_INSET_DP).also { it.attach(token) }
        }
        windowManager.addView(panel, hideKeptPanelWindow(panelParams()))
        windowManager.addView(actions, hideKeptPanelWindow(fullScreenScrimParams()))
        KeptPanelWindows.noteAdded()
        listOf(scrim, panel, actions).forEach { KeptPanelBuffers.register(it) { showing } }
        panel.doOnPreDraw {
            Log.i(QUICK_APPS_PERFORMANCE_TAG, "Built hidden in ${SystemClock.elapsedRealtime() - startedAt}ms")
        }
    }

    /** Test hook: the folders on the panel, as "id label" lines. */
    fun testFolders(): List<String> = quickFolders.map { "${it.id} ${it.label}" }

    // Test hook: copies of the first apps added after the main list, for the openings until it is
    // set to 0 (never saved; a copy's tap opens nothing). Lets a short list fill five or six rows.
    private var testExtraApps by mutableIntStateOf(0)

    /** Test hook: [count] stand-in apps after the main list (0 removes them). */
    fun testPadApps(count: Int) {
        testExtraApps = count.coerceIn(0, 40)
    }

    /** Test hook: turns the open panel to [page] (0 is the first). */
    fun testTurnPage(page: Int) {
        if (showing) quickPageRequest = QuickPageRequest(page)
    }

    fun show(anchor: PanelAnchor? = null, initialFolderId: String? = null) {
        // Before anything else, the windows' restore included: this opening's own record.
        val opening = if (showing) null else OpeningTrace.showAsked()
        KeptPanelBuffers.restore("Quick Apps opening")
        if (showing) return
        val showStartedAt = SystemClock.elapsedRealtime()
        mainHandler.removeCallbacks(finishWarmUp)
        warming = false
        val prebuilt = panelView?.isAttachedToWindow == true
        if (!prebuilt) release()
        // Back from an editor screen the panel launched (no gesture opened this): reopen where
        // it was, still editing.
        val resuming = anchor == null && resumeAfterEditor
        resumeAfterEditor = false
        val placedAt = if (resuming) lastAnchor else anchor
        lastAnchor = placedAt
        showing = true
        open = true
        openCount += 1
        activeFolderId = initialFolderId
        quickPageRequest = null
        editing = resuming && resumeEditing
        clearDrag()
        actionsApp = null
        openedFromLeft = placedAt?.side == HandleSide.LEFT
        // An Undo belongs to the opening it was made in; an old one is never offered again.
        removalUndo.dismiss()
        placement.untrack()
        placement = PanelPlacement(
            context,
            windowManager,
            placedAt,
            reserveBelow = ::editBarReservePx,
            belowCard = { editBarHeightPx },
        )
        val settings = GestureControlPreferences.read(preferences)
        motion.onShow(settings.quickAppsMotionPercent, prebuilt = prebuilt)
        recentApps = if (settings.quickAppsShowRecents) {
            runCatching(recentAppsProvider).getOrDefault(emptyList()).map { app ->
                themedRecentApp(app, settings.quickAppIconStyle)
            }
        } else {
            emptyList()
        }
        showNowPlaying = settings.quickAppsShowNowPlaying
        tapHapticPercent = settings.quickAppsTapHapticPercent
        iconScale = settings.quickAppsIconPercent / 100f
        entranceFolderId = activeFolderId
        lookStripOpen = false
        deleteAsk = null
        dotDeleteAsk = null
        // The dots under the card show the saved setups, each in the colours it was last seen in.
        refreshSetups()
        dotStyle = SetupDotStyle.read(preferences, SetupDotStyle.QUICK_APPS)
        // Read again on each opening while the dots show: the panel colour follows the app in front.
        if (setups.size >= 2 || setups.firstOrNull { it.id == activeSetup }?.lit == null) scheduleSwatch(QA_SWATCH_OPEN_DELAY_MILLIS)
        val preparedFromCache = reloadQuickApps()
        val contentReadyAt = SystemClock.elapsedRealtime()
        inactivityTimeoutMillis = GestureControlPreferences.quickAppsIdleDismissMillis(
            settings.quickAppsTimeoutSeconds,
        )

        runCatching {
            if (!prebuilt) attachHidden()
            val panel = checkNotNull(panelView)
            val scrim = checkNotNull(scrimView)
            scrim.animate().cancel()
            // The dim rises with the card, from nothing.
            scrim.alpha = 0f
            panel.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            viewTreeOwners.resume()
            windowManager.updateViewLayout(scrim, fullScreenScrimParams())
            showStatusStrip(scrim)
            applyLook(settings, scrim)
            placement.track(panel)
            windowManager.updateViewLayout(panel, panelParams().also { placement.apply(it, knownHeight = panel.height); PipComposition.apply(it, "Quick Apps") })
            panel.doOnPreDraw {
                Log.i(
                    QUICK_APPS_PERFORMANCE_TAG,
                    "First frame in ${SystemClock.elapsedRealtime() - showStartedAt}ms " +
                        "(content=${contentReadyAt - showStartedAt}ms, cacheHit=$preparedFromCache, " +
                        "prebuilt=$prebuilt)",
                )
                PanelJournal.note(
                    context, "QA",
                    "opened: first pre-draw ${SystemClock.elapsedRealtime() - showStartedAt}ms, prebuilt=$prebuilt, " +
                        "screen on ${PanelJournal.sinceScreenOn()} ago, ${opening?.firstPreDraw()}",
                )
            }
        }.onFailure {
            showing = false
            open = false
            release()
            onDismissed()
            throw it
        }
        scheduleInactivityDismissal()
    }

    /** Keeps this tile's bounds in [tileTargets] while it is laid out. */
    @Composable
    private fun Modifier.tileTarget(key: String): Modifier {
        DisposableEffect(key) {
            onDispose { tileTargets.remove(key) }
        }
        return onGloballyPositioned { tileTargets[key] = it.boundsInWindow() }
    }

    /** Closes with a short sink-and-fade; launching something uses [dismiss] instead. */
    fun dismissAnimated() {
        if (!showing || motion.exiting || closeAfterFrost) return
        closing = true
        // The frost covers the open card's rectangle, so it goes before the card starts to shrink:
        // the card eases back to its solid tint first (see QuickAppsPanel), then the frost is cut.
        if (frostOn || frostCutting) {
            closeAfterFrost = true
            frostFadingOut = true
            mainHandler.postDelayed(closeAfterFrostFade, CLEAR_OUT_MILLIS + FROST_FADE_GRACE_MILLIS)
            return
        }
        if (!motion.beginExit()) {
            dismiss()
            return
        }
        mainHandler.removeCallbacks(dismissForInactivity)
        mainHandler.postDelayed(exitFallback, motion.exitFallbackMillis)
    }

    /** Opens [app]'s menu, growing out of its icon in the panel. */
    private fun openActions(app: OverlayQuickApp, tileKey: String) {
        val view = actionsView ?: return
        val panel = panelView ?: return
        // The panel sinks behind the menu; the frost must not show around it.
        cutFrost()
        mainHandler.removeCallbacks(hideActionsWindow)
        mainHandler.removeCallbacks(dismissForInactivity)
        // The tile's bounds are in the panel window; the menu's window starts elsewhere on screen.
        val panelOrigin = IntArray(2).also(panel::getLocationOnScreen)
        val menuOrigin = IntArray(2).also(view::getLocationOnScreen)
        actionsSource = tileBounds[tileKey]?.translate(
            (panelOrigin[0] - menuOrigin[0]).toFloat(),
            (panelOrigin[1] - menuOrigin[1]).toFloat(),
        )
        actionsLook = GestureControlPreferences.read(preferences).recentAppActionsLook
        runCatching { windowManager.updateViewLayout(view, fullScreenScrimParams()) }
        actionsApp = app
    }

    /** Folds the menu away; its window stops taking touches at once and hides once it has played out. */
    private fun closeActions() {
        if (actionsApp == null) return
        actionsApp = null
        actionsView?.let { view ->
            runCatching {
                windowManager.updateViewLayout(
                    view,
                    fullScreenScrimParams().apply { flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE },
                )
            }
        }
        mainHandler.postDelayed(hideActionsWindow, ACTIONS_CLOSE_MILLIS)
        scheduleInactivityDismissal()
    }

    /** Closes at once. The panel stays built, hidden, for the next open. */
    fun dismiss() {
        if (!showing) return
        // Closing with the look strip open keeps the panel as it is; no saved setup changes.
        if (lookStripOpen) Log.i(QA_SETUPS_TAG, "Closed with the look strip open")
        lookStripOpen = false
        mainHandler.removeCallbacks(readSwatch)
        // Gone at once with the panel, so no order to keep.
        frostCutting = false
        closeAfterFrost = false
        frostFadingOut = false
        mainHandler.removeCallbacks(closeAfterFrostFade)
        frostOn = false
        frostTracking = false
        frostShown = null
        frostShownBefore = null
        frost?.setLevel(0f)
        backdropBlur?.setLevel(0f)
        mainHandler.removeCallbacks(resumeFrost)
        frostPaused = false
        frostedSize = null
        showing = false
        closing = false
        open = false
        // The body stops with the panel: its clock and its tilt sensor only run while it shows.
        materialStage.end()
        releaseMaterialBackdrop()
        releaseDimPicture()
        mainHandler.removeCallbacks(exitFallback)
        motion.onDismissed()
        mainHandler.removeCallbacks(dismissForInactivity)
        placement.untrack()
        // Paused while hidden: nothing recomposes or listens until the next open.
        viewTreeOwners.pause()
        val hidden = runCatching {
            scrimView?.let { windowManager.updateViewLayout(it, hideKeptPanelWindow(fullScreenScrimParams())) }
            statusStripView?.let { windowManager.updateViewLayout(it, hideKeptPanelWindow(statusStripParams(1))) }
            actionsView?.let { windowManager.updateViewLayout(it, hideKeptPanelWindow(fullScreenScrimParams())) }
            panelView?.let { panel ->
                val params = panel.layoutParams as? WindowManager.LayoutParams ?: panelParams()
                windowManager.updateViewLayout(panel, hideKeptPanelWindow(params))
            }
        }.isSuccess
        // Hidden, it must not be read out by a screen reader either.
        panelView?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        editing = false
        clearDrag()
        actionsApp = null
        actionsBackdrop.floatValue = 0f
        mainHandler.removeCallbacks(hideActionsWindow)
        // If it could not be hidden, take it down rather than leave it on screen.
        if (!hidden) release()
        onDismissed()
    }

    /**
     * The dim over the status bar, [height] tall from [top]. The dim layer below is laid out under
     * the status bar, and on ColorOS no window may cover 95% of the screen, so the status bar gets
     * its own strip (as Visual Recents' captured status bar does); upside down it is the cutout's
     * band at the bottom instead. Taps go through to the status bar.
     */
    private fun statusStripParams(height: Int, top: Int = 0) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        height.coerceAtLeast(1),
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        y = top
        windowAnimations = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setFitInsetsTypes(0)
    }

    /** Shows the status-bar dim over whatever the dim layer leaves bare; none if nothing is. */
    private fun showStatusStrip(scrim: View) {
        val strip = statusStripView ?: return
        val band = uncoveredBand(scrim)
        strip.alpha = 0f
        runCatching {
            windowManager.updateViewLayout(
                strip,
                if (band != null) statusStripParams(band.second, band.first) else hideKeptPanelWindow(statusStripParams(1)),
            )
        }
    }

    /**
     * The part of the screen the dim layer does not cover, as its top and height: the status
     * bar's band at the top or, with the phone upside down, the cutout's band at the bottom,
     * where Android keeps a window that is not allowed into the cutout (seen on the Pixel at
     * 180 degrees, 2026-10-22: the dim ended 172 px short and that band stayed bright).
     */
    private fun uncoveredBand(dim: View): Pair<Int, Int>? {
        val screenHeight = screenSizePx().second
        if (dim.height > 0) {
            val top = IntArray(2).also(dim::getLocationOnScreen)[1]
            val bottom = top + dim.height
            return when {
                top > 0 -> 0 to top
                bottom < screenHeight -> bottom to screenHeight - bottom
                else -> null
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = windowManager.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.displayCutout(),
            )
            return when {
                insets.top > 0 -> 0 to insets.top
                insets.bottom > 0 -> screenHeight - insets.bottom to insets.bottom
                else -> null
            }
        }
        return null
    }

    private fun fullScreenScrimParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        windowAnimations = 0
    }

    private fun panelParams(): WindowManager.LayoutParams {
        val screenWidth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.width()
        } else {
            @Suppress("DEPRECATION")
            context.resources.displayMetrics.widthPixels
        }
        // Panel size › Pixel size takes a little off the card's share of the screen too (Rohit, 2026-11-24:
        // with only the icons smaller it was "too big still"; at Quick Controls' scale "little too narrow").
        val sizeScale = (context as? QuickPanelSizeContext)?.scale ?: 1f
        val params = WindowManager.LayoutParams(
            minOf((screenWidth * quickAppsWidthShare(sizeScale)).toInt(), dp(360)),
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
            // Avoid cross-window blur so Pixel and Samsung preserve the same readable backdrop.
        }
        return params
    }

    @Composable
    private fun QuickAppsPanel() {
        val activeFolder = quickFolders.firstOrNull { it.id == activeFolderId }
        val displayedItems = displayedQuickItems(activeFolder)
        if (activeFolderId != entranceFolderId) {
            // Entering or leaving a folder replays the tile cascade for its contents.
            entranceFolderId = activeFolderId
            motion.restartEntrance()
        }
        val reveal = motion.reveal(
            ready = { placement.settled },
            onClosed = ::dismiss,
            onOpened = { if (showing) onOpened() },
        )
        revealNow = reveal
        val density = LocalDensity.current
        // How far the card shows its frost: 1 while open; a close eases it back to the solid tint
        // before the frost is cut and the card folds away.
        val clearLevel = remember(openCount) { Animatable(1f) }
        LaunchedEffect(frostFadingOut, clearLevel) {
            if (!frostFadingOut) return@LaunchedEffect
            clearLevel.animateTo(0f, tween(CLEAR_OUT_MILLIS.toInt(), easing = FastOutSlowInEasing))
            mainHandler.removeCallbacks(closeAfterFrostFade)
            closeAfterFrostFade.run()
        }
        val solidAlpha = QuickAppsGlass.SOLID_FILL_ALPHA
        val glassAlpha = when {
            // No frost chosen: the tint is all there is, from the start.
            glass.frostPercent == 0 -> glass.frostedFillAlpha
            frostOn -> solidAlpha + (glass.frostedFillAlpha - solidAlpha) * clearLevel.value
            else -> solidAlpha
        }
        // One band of light crosses the glass once the card has opened, each opening.
        val sweepProgress = remember(openCount) { Animatable(0f) }
        LaunchedEffect(openCount, alive.sweepPercent, interior) {
            if (interior.ownsOutline || alive.sweep <= 0f || !motion.animationsEnabled) return@LaunchedEffect
            snapshotFlow { reveal() >= SWEEP_START_REVEAL }.first { it }
            sweepProgress.animateTo(1f, tween(SWEEP_MILLIS, easing = FastOutSlowInEasing))
        }
        // The card effects that play as it opens run on one clock from the reveal's start.
        LaunchedEffect(openCount, alive.playsOnOpening) {
            if (!alive.playsOnOpening || !motion.animationsEnabled) {
                openSeconds = AliveMotion.SETTLED_SECONDS
                return@LaunchedEffect
            }
            openSeconds = 0f
            snapshotFlow { reveal() > 0f }.first { it }
            val speed = motion.speed.coerceAtLeast(0.1f)
            var last = withFrameNanos { it }
            while (openSeconds < AliveMotion.SETTLED_SECONDS) {
                val now = withFrameNanos { it }
                // A frame the main thread was too busy for pauses the motion instead of skipping it.
                openSeconds += ((now - last) / 1e9f).coerceAtMost(MAX_ALIVE_STEP_SECONDS) * speed
                last = now
            }
        }
        // Breathing colour drifts about 30 times a second while the panel is open, and holds
        // still with animations off or in Battery Saver.
        LaunchedEffect(open, alive.breathPercent, interior) {
            if (interior.ownsOutline || !open || alive.breath <= 0f || !motion.animationsEnabled) return@LaunchedEffect
            val power = context.getSystemService(android.os.PowerManager::class.java)
            if (power?.isPowerSaveMode == true) return@LaunchedEffect
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                if (now - last >= BREATH_FRAME_NANOS) {
                    breathSeconds += ((now - last) / 1e9f).coerceAtMost(MAX_ALIVE_STEP_SECONDS)
                    last = now
                }
            }
        }
        // The dim, the background blur and the card's frost all follow the card: the frost grows
        // with it out of the edge from the first frame, and they fold away with it.
        LaunchedEffect(openCount) {
            snapshotFlow {
                FrostInputs(
                    progress = reveal(),
                    paused = frostPaused,
                    covered = actionsApp != null || actionsBackdrop.floatValue >= 0.01f,
                    scrubbing = motion.scrubbing,
                    exiting = motion.exiting,
                    squash = jellySquash(),
                    fitBottom = outlineFitBottom,
                    restyled = restyleTick,
                )
            }.collect { inputs ->
                if (!showing) return@collect
                val shown = inputs.progress.coerceIn(0f, 1f)
                // The dim rises with the card, and styles that light the card follow its shape.
                // Kept inside the jelly's squash like the frost: the dim lands a frame or two late
                // and a lit card shape outside the springing card showed as a strip (2026-10-07).
                val card = visibleCardScreenRect(inputs.progress.coerceAtLeast(0.02f), forFrost = true)
                if (materialStage.active) followCardWithMaterial(inputs.progress)
                listOfNotNull(scrimView, statusStripView).forEach { dim ->
                    dim.reveal(shown, inputs.exiting)
                    if (card != null) dim.card = card
                    dim.invalidate()
                }
                if (backdropBlurOn) backdropBlur?.setLevel(shown)
                updateFrost(inputs)
            }
        }

        // The edit bar has its own fixed slot below the card, outside the card's reveal: the
        // window never changes height for it. Growing the window with the bar made every step
        // show the bar cut off by the old window, then squeezed into it (a shiver, 2026-10-05).
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { panelBounds = it.boundsInWindow() }
                    // The card grows out of the edge beside the thumb and folds back into it as it closes.
                    .panelReveal(
                        reveal,
                        placement,
                        exiting = { motion.exiting },
                        openingAlpha = 1f,
                        squash = ::jellySquash,
                        preserveOutline = interior.ownsOutline,
                    )
                    .onGloballyPositioned { cardCoordinates = it }
                    .pointerInput(Unit) {
                        // The initial pass sees every touch before the tiles claim it, so any touch
                        // postpones dismissal.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            mainHandler.removeCallbacks(dismissForInactivity)
                            materialTouch(down.position, landed = true)
                            // Touch glow starts as the finger lands: a tile's own press comes later
                            // inside the pages, and a tap opens the app at once.
                            if (!interior.ownsOutline && alive.touchGlow > 0f && !editing) {
                                touchGlowKey = cardCoordinates?.takeIf { it.isAttached }
                                    ?.localToWindow(down.position)
                                    ?.let { point -> tileTargets.entries.firstOrNull { it.value.contains(point) }?.key }
                            }
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                materialTouch(change.position, landed = false)
                                // A swipe turning the page is not a press on the tile it started on.
                                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                    touchGlowKey = null
                                }
                                if (!change.pressed) break
                            }
                            touchGlowKey = null
                            scheduleInactivityDismissal()
                        }
                    }
                    .pullDownToSwitch()
                    // The panel sinks out of focus behind an open app menu.
                    .recentsBackdropBlur(actionsBackdrop),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    PanelCard(
                        glassAlpha = glassAlpha,
                        reveal = reveal,
                        sweepProgress = { sweepProgress.value },
                        holdMainHeight = activeFolder != null,
                        interiorRows = ((displayedItems.size.coerceAtMost(pageSize) + 3) / 4).coerceAtLeast(1),
                        interiorFooter = if (displayedItems.size > pageSize ||
                            (activeFolder != null && quickApps.size + quickShortcuts.size + quickFolders.size > pageSize)
                        ) 10.dp else 0.dp,
                    ) {
                        if (activeFolder != null) {
                            FolderHeader(activeFolder)
                        } else {
                            // Edit mode keeps these in place, so the tiles below never move.
                            if (open && showNowPlaying) {
                                NowPlayingPill()
                            } else if (showNowPlaying) {
                                // Hidden, the last track stays in place (still, nothing polls), so
                                // the kept panel already has the height it opens with; a pill that
                                // appeared only on opening made the panel re-centre and jump.
                                lastNowPlayingShown?.let { NowPlayingContent(it) }
                            }
                            if (recentApps.isNotEmpty()) RecentAppsRow(recentApps)
                        }
                        if (displayedItems.isEmpty()) {
                            EmptyQuickApps(activeFolder)
                        } else {
                            QuickItemsGrid(displayedItems, activeFolder)
                        }
                    }
                }
            }
            EditBar(activeFolder, reveal)
        }
    }

    /** The items the card shows: the main list or the open folder's, in the order being dragged. */
    private fun displayedQuickItems(activeFolder: OverlayQuickFolder?): List<OverlayQuickItem> =
        orderedQuickItems(
            apps = activeFolder?.apps ?: quickApps,
            shortcuts = activeFolder?.shortcuts ?: quickShortcuts,
            folders = if (activeFolder == null) quickFolders else emptyList(),
            itemOrder = dragOrder ?: activeFolder?.itemOrder ?: quickAppItemOrder,
        ) + if (activeFolder != null || testExtraApps == 0 || quickApps.isEmpty()) emptyList() else {
            List(testExtraApps) { index ->
                val app = quickApps[index % quickApps.size]
                OverlayQuickItem.App(app.copy(packageName = "test.extra.$index", label = "${app.label} ${index + 1}"))
            }
        }

    /** The open folder's name; tapping anywhere on it goes back to Quick Apps. */
    @Composable
    private fun FolderHeader(folder: OverlayQuickFolder) {
        val view = LocalView.current
        val accent = MaterialTheme.colorScheme.primary
        val sculpted = interior.sculptedKind
        val backing = if (sculpted != null) {
            // No card behind it: a solid surface, so nothing on the screen shows through.
            panelTone(accent, 0xFF142A10)
        } else if (interior.material != null) {
            // On a material's body, which may be bright right here (Black mercury's reflection,
            // the cloud's lining): a dark glass pill keeps the name readable on all of them.
            panelTone(accent, 0xFF142A10).copy(alpha = 0.72f)
        } else {
            Color.White.copy(alpha = 0.07f * alive.layers)
        }
        // On a sculpted shape the header comes down onto its top edge, instead of floating over
        // the home screen above the map's transparent margin (the layout stays where it is).
        val drop = sculpted?.let {
            SculptedInteriorGeometry.folderHeaderDrop(
                bodyTop = it.bodyTop,
                firstRowCenter = gridRoomDp + 25f,
                inset = CARD_CONTENT_PADDING_DP,
                spacing = CARD_CONTENT_SPACING_DP,
                iconHalf = 21f * iconScale,
            )
        } ?: 0f
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .offset(y = drop.dp)
                // Layered sections: the folder's name sits raised above the grid.
                .aliveRaisedShadow(alive.layers, 20.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(backing)
                .aliveRaisedLight(alive.layers, 20.dp)
                .clickable {
                    view.panelTapHaptic(tapHapticPercent)
                    leaveFolder()
                }
                .semantics(mergeDescendants = true) {
                    contentDescription = "${folder.label}. Back to Quick Apps"
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                QuickGlyphIcon(
                    QuickGlyph.BACK,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                folder.label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    private fun EmptyQuickApps(activeFolder: OverlayQuickFolder?) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .longPressToEdit()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuickGlyphIcon(
                if (activeFolder != null) QuickGlyph.FOLDER else QuickGlyph.ADD_APPS,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
            Text(
                if (activeFolder != null) "This folder is empty" else "No Quick Apps yet",
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            if (!editing) {
                FilledTonalButton(onClick = { openEditor(activeFolder?.id) }) { Text("Add apps") }
            }
        }
    }

    @Composable
    private fun QuickItemsGrid(items: List<OverlayQuickItem>, activeFolder: OverlayQuickFolder?) {
        // Rows of four to a page (Rows per page, four unless set); more go on the next page.
        val rows = pageRows
        val pages = remember(items, rows) { items.chunked(rows * 4) }
        val latestPages by rememberUpdatedState(pages)
        val pager = rememberPagerState { latestPages.size }
        val visibleRows = if (pages.size > 1) rows else ((items.size + 3) / 4).coerceIn(1, rows)
        // Every opening, and every folder, starts on the first page.
        LaunchedEffect(openCount, activeFolder?.id) {
            if (pager.currentPage != 0) pager.scrollToPage(0)
        }
        if (dragKey != null) DragPageTurn(pager)
        SideEffect { quickPagesShown = pages.size }
        // Swipe up (see pullDownToSwitch): the page follows the finger up a little; let go and
        // it slides up and out, the next page (the first after the last) rising in from below.
        val lift = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            snapshotFlow { pageLiftDrag }.collect { drag -> if (drag != null) lift.snapTo(drag) }
        }
        LaunchedEffect(pageLiftEnd) {
            val end = pageLiftEnd ?: return@LaunchedEffect
            // A new swipe up while this one still plays cuts it short (snapTo cancels it): the
            // turn it was making still happens, so two quick swipes turn two pages.
            var turned = false
            try {
                val height = (gridCoordinates?.size?.height ?: 0).toFloat().coerceAtLeast(1f)
                if (end.turn && pages.size > 1) {
                    lift.animateTo(height * PAGE_LIFT_OUT, tween(PAGE_LIFT_OUT_MILLIS, easing = FastOutSlowInEasing))
                    turned = true
                    pager.scrollToPage((pager.currentPage + 1) % pages.size)
                    lift.snapTo(-height * PAGE_LIFT_IN)
                }
                lift.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 520f))
            } finally {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    if (end.turn && !turned && pages.size > 1) {
                        pager.scrollToPage((pager.currentPage + 1) % pages.size)
                    }
                    if (lift.value != 0f && pageLiftDrag == null) lift.snapTo(0f)
                }
                if (pageLiftEnd === end) pageLiftEnd = null
            }
        }
        val liftHeight = { (gridCoordinates?.size?.height ?: 0).toFloat().coerceAtLeast(1f) }
        // A body that casts the icons' shadows itself is told how many the page showing holds.
        // They stop casting while a page turns or a tile is dragged: its shadows can't follow.
        if (interior.material?.usesGrid == true) {
            LaunchedEffect(pager, pages, openCount) {
                snapshotFlow {
                    Triple(pager.currentPage, abs(pager.currentPageOffsetFraction) + abs(lift.value) / liftHeight(), dragKey != null)
                }
                    .collect { (page, offset, dragging) ->
                        materialStage.setGrid(
                            count = pages.getOrNull(page)?.size ?: 0,
                            cast = if (dragging) 0f else (1f - offset * 4f).coerceIn(0f, 1f),
                        )
                        materialStage.setHues(pages.getOrNull(page).orEmpty().map(::glowColourOf))
                        syncMaterialGrid()
                        scrimView?.invalidate()
                    }
            }
        }
        // A body that draws from the icons' own pictures (round 25) is given the page showing's,
        // made off the main thread when the page or what is on it changes.
        if (interior.material?.readsIcons == true) {
            val pageItems = pages.getOrNull(pager.currentPage).orEmpty()
            LaunchedEffect(pageItems) {
                val atlas = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    MaterialIconAtlas.obtain(pageItems) { pageItems.map(::pictureOf) }
                }
                materialStage.setIcons(atlas)
                scrimView?.invalidate()
            }
        }
        val latestItems by rememberUpdatedState(items)
        val room = gridRoomDp
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((visibleRows * 58 + room * 2).dp)
                    .aliveInner(surfaceAlive)
                    .onGloballyPositioned {
                        gridCoordinates = it
                        updateInteriorGridBounds()
                    }
                    .longPressToEdit()
                    .editDrag { latestItems },
            ) {
                HorizontalPager(
                    state = pager,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val moved = lift.value
                            translationY = -moved
                            alpha = (1f - abs(moved) / (liftHeight() * PAGE_LIFT_FADE)).coerceIn(0f, 1f)
                            clip = moved != 0f
                        },
                    // A dragged tile holds the pages still; holding it at the side turns them.
                    // With two setups or more a sideways swipe changes the setup instead; the
                    // dots below still turn pages.
                    userScrollEnabled = dragKey == null && (setups.size < 2 || editing),
                    beyondViewportPageCount = 1,
                ) { pageIndex ->
                    QuickItemsPage(
                        items = pages.getOrElse(pageIndex) { emptyList() },
                        current = pager.currentPage == pageIndex,
                        activeFolder = activeFolder,
                        room = room,
                        visibleRows = visibleRows,
                    )
                }
            }
            if (pages.size > 1) {
                QuickPageDots(
                    pageCount = pages.size,
                    currentPage = pager.currentPage,
                    onNextPage = {
                        quickPageRequest = QuickPageRequest((pager.targetPage + 1) % pages.size)
                    },
                )
                LaunchedEffect(quickPageRequest) {
                    val request = quickPageRequest ?: return@LaunchedEffect
                    // Done with once carried out (or cut short): left standing, it was carried
                    // out again whenever the dots came back (out of a one-page folder), and the
                    // panel jumped to page 2.
                    try {
                        pager.animateScrollToPage(request.page.coerceIn(0, pages.lastIndex))
                    } finally {
                        if (quickPageRequest === request) quickPageRequest = null
                    }
                }
            }
        }
    }

    /** One page of up to [pageSize] tiles. */
    @Composable
    private fun QuickItemsPage(
        items: List<OverlayQuickItem>,
        current: Boolean,
        activeFolder: OverlayQuickFolder?,
        room: Int,
        visibleRows: Int,
    ) {
        val quickGridState = rememberLazyGridState()
        // Edit-mode dragging reads the tiles of the page showing.
        SideEffect { if (current) gridState = quickGridState }
        val shelfAccent = MaterialTheme.colorScheme.primary
        LazyVerticalGrid(
            state = quickGridState,
            columns = GridCells.Fixed(4),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = room.dp),
            // A page never scrolls: past a page's rows, tiles go on the next page.
            userScrollEnabled = false,
            modifier = Modifier
                .fillMaxSize()
                .quickAppsInterior(
                    interior = if (interior.fullSurface) {
                        QuickAppsInterior.CLASSIC
                    } else interior,
                    accent = shelfAccent,
                    rows = visibleRows,
                    firstRowCenter = (room + 25).dp,
                    rowStep = 58.dp,
                    iconSize = 42.dp * iconScale,
                )
                // Glass shelves: one under each row, turning with the page.
                .drawBehind {
                    if (surfaceAlive.shelves <= 0f) return@drawBehind
                    val (standDp, gap) = shelfStandDp(surfaceAlive, iconHalfDp = 21f, tileHalfDp = 25f)
                    val stand = standDp.dp.toPx() * iconScale + gap.dp.toPx()
                    val inset = 2.dp.toPx()
                    val info = quickGridState.layoutInfo
                    info.visibleItemsInfo
                        .distinctBy { it.offset.y }
                        .forEach { item ->
                            // Item offsets start after the grid's top padding; drawing starts above it.
                            val y = item.offset.y - info.viewportStartOffset + item.size.height / 2f + stand
                            drawGlassShelf(surfaceAlive.shelves, shelfAccent, inset, size.width - inset, y)
                        }
                },
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(items, key = { _, item -> item.stableKey }) { index, item ->
                val dragged = item.stableKey == dragKey
                Box(
                    modifier = Modifier
                        .zIndex(if (dragged) 1f else 0f)
                        .animateItem(
                            fadeInSpec = null,
                            fadeOutSpec = null,
                            // The dragged tile follows the finger, never an animation.
                            placementSpec = if (dragged) {
                                null
                            } else {
                                spring(
                                    dampingRatio = 0.8f,
                                    stiffness = Spring.StiffnessMediumLow,
                                    visibilityThreshold = IntOffset.VisibilityThreshold,
                                )
                            },
                        )
                        .graphicsLayer {
                            if (!dragged) return@graphicsLayer
                            val slot = quickGridState.layoutInfo.visibleItemsInfo
                                .firstOrNull { it.key == item.stableKey }
                                ?: return@graphicsLayer
                            translationX = dragPoint.x - dragGrab.x - slot.offset.x
                            translationY = dragPoint.y - dragGrab.y - slot.offset.y
                            scaleX = DRAG_LIFT_SCALE
                            scaleY = DRAG_LIFT_SCALE
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val column = index % 4
                    val row = index / 4
                    // How much the icons move by themselves as the panel opens: a material may
                    // want less of it, or none (its "Icon motion" dial). On a body shaped round
                    // the icons none by default: with Floating icons on, the icons swam over
                    // their still keys for a second and a half (measured on the Pixel: the icon
                    // 51 px left of its place while its key was 32 px, the card's own bounce).
                    val iconMotion = interior.material?.let { MaterialTuning.values(preferences, it).iconPop } ?: 1f
                    val floating = alive.float * iconMotion
                    val ripple = alive.ripple * iconMotion
                    // Floating icons: they trail the glass toward the edge it came out of, then settle.
                    Box(
                        Modifier.graphicsLayer {
                            if (floating <= 0f) return@graphicsLayer
                            val towardEdge = if (openedFromLeft) -1f else 1f
                            val fromEdge = if (openedFromLeft) column else 3 - column
                            translationX = towardEdge * AliveMotion.FLOAT_DP.dp.toPx() * floating *
                                AliveMotion.floatWeight(fromEdge, row) * AliveMotion.floatLag(openSeconds)
                        },
                    ) {
                        if (ripple > 0f) {
                            // Ripple open: a wave of icons popping in from the thumb.
                            RippleEntrance(
                                motion = motion,
                                delayMillis = AliveMotion.rippleDelayMillis(
                                    column = column,
                                    row = row,
                                    columns = 4,
                                    thumbRow = placement.originFractionY * visibleRows - 0.5f,
                                    fromLeft = openedFromLeft,
                                    ripple = ripple,
                                ),
                                ripple = ripple,
                            ) {
                                QuickItemTile(item, activeFolder)
                            }
                        } else {
                            // Icons ripple in as a diagonal wave from the top-left.
                            val pop = iconMotion
                            Entrance(
                                motion = motion,
                                delayMillis = (50 + (index / 4) * 40 + (index % 4) * 18)
                                    .coerceAtMost(TILE_MAX_STAGGER_MILLIS),
                                rise = 10.dp * pop,
                                fromScale = 1f - 0.2f * pop,
                                fromAlpha = 1f - 0.75f * pop,
                            ) {
                                QuickItemTile(item, activeFolder)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun QuickItemTile(item: OverlayQuickItem, activeFolder: OverlayQuickFolder?) {
        when (item) {
            is OverlayQuickItem.App -> QuickAppTile(
                slideKey = item.stableKey,
                app = item.app,
                editing = editing,
                onClick = { if (!editing) launchQuickApp(item.app.packageName) },
                onLongClick = { if (!editing) openActions(item.app, item.stableKey) },
                onRemove = {
                    removeWithUndo("${item.label} removed") {
                        activeFolder?.let { folder ->
                            removeAppFromFolder(folder.id, item.app.packageName)
                        } ?: removeTopLevelApp(item.app.packageName)
                    }
                },
            )

            is OverlayQuickItem.Shortcut -> QuickShortcutTile(
                slideKey = item.stableKey,
                shortcut = item.shortcut,
                editing = editing,
                onClick = { if (!editing) launchQuickShortcut(item.shortcut) },
                onRemove = {
                    removeWithUndo("${item.label} removed") {
                        activeFolder?.let { folder ->
                            removeShortcutFromFolder(folder.id, item.shortcut.id)
                        } ?: removeTopLevelShortcut(item.shortcut.id)
                    }
                },
            )

            is OverlayQuickItem.Folder -> QuickFolderTile(
                slideKey = item.stableKey,
                folder = item.folder,
                editing = editing,
                dropTarget = dropFolderKey == item.stableKey,
                // Opening a folder while editing keeps editing inside it.
                onClick = { activeFolderId = item.folder.id },
                onOpenItem = { inside ->
                    when (inside) {
                        is OverlayQuickItem.App -> launchQuickApp(inside.app.packageName)
                        is OverlayQuickItem.Shortcut -> launchQuickShortcut(inside.shortcut)
                        is OverlayQuickItem.Folder -> activeFolderId = item.folder.id
                    }
                },
                onRemove = {
                    removeWithUndo("${item.label} removed") { removeFolder(item.folder.id) }
                },
            )
        }
    }

    /** In edit mode a tile follows the finger; others make room, and folders take what's dropped on them. */
    private fun Modifier.editDrag(items: () -> List<OverlayQuickItem>): Modifier = pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!editing || actionsApp != null) return@awaitEachGesture
            val state = gridState ?: return@awaitEachGesture
            val start = state.layoutInfo.visibleItemsInfo.firstOrNull { it.contains(down.position) }
                ?: return@awaitEachGesture
            val startKey = start.key as? String ?: return@awaitEachGesture
            var dragging = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    if (!dragging) {
                        if ((change.position - down.position).getDistance() <= viewConfiguration.touchSlop) {
                            continue
                        }
                        dragging = beginDrag(startKey, down.position - start.offset.toOffset(), items())
                        if (!dragging) break
                    }
                    // Taken before the grid scrolls or a badge or folder sees it.
                    change.consume()
                    dragPoint = change.position
                    updateDragHover()
                }
            } finally {
                if (dragging) endDrag()
            }
        }
    }

    /**
     * A pull down anywhere on the card (2026-10-28: Rohit's idea) folds it with the finger; let go
     * far enough, or fling, and it is swapped for Quick Controls, otherwise it springs back. Pages
     * turn sideways (or up, below) and tiles are tapped, so down is free; not while editing, dragging a tile or
     * with an app menu open. It reads the initial pass so a tile's press never wins a pull, and
     * takes the touch (so no tile opens) only once the drag is clearly downward.
     */
    private fun Modifier.pullDownToSwitch(): Modifier = pointerInput(Unit) {
        val range = PULL_SWITCH_RANGE_DP.dp.toPx()
        val commit = PULL_SWITCH_COMMIT_DP.dp.toPx()
        val flingSpeed = PULL_SWITCH_FLING_DP.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (editing || dragKey != null || actionsApp != null || motion.exiting || lookStripOpen) return@awaitEachGesture
            var dragging = false
            // Sideways (2026-11-04, Rohit: "swipe right means next in list, left the one before"):
            // the next or previous saved setup. With two setups or more the pages no longer turn
            // by a swipe (their dots turn them); with fewer, sideways still belongs to the pages.
            var sideways = false
            // Up (2026-11-13): the next page, the first after the last, when there are two or more.
            var upward = false
            var armed = false
            val velocity = androidx.compose.ui.input.pointer.util.VelocityTracker()
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val travel = change.position - down.position
                velocity.addPosition(change.uptimeMillis, change.position)
                if (!dragging) {
                    if (editing || dragKey != null) break
                    if (travel.getDistance() > viewConfiguration.touchSlop) {
                        val across = kotlin.math.abs(travel.x)
                        if (across >= travel.getDistance() * SETUP_SWIPE_RATIO) {
                            if (setups.size < 2 || dotDeleteAsk != null) break
                            sideways = true
                        } else if (travel.y < 0f && -travel.y >= across * PULL_SWITCH_STEEPNESS) {
                            if (quickPagesShown < 2) break
                            upward = true
                        } else if (travel.y <= 0f || travel.y < across * PULL_SWITCH_STEEPNESS) {
                            // Clearly downward, or it belongs to a tile.
                            break
                        }
                        dragging = true
                    }
                }
                if (dragging) {
                    change.consume()
                    if (upward) {
                        val distance = (-travel.y).coerceAtLeast(0f)
                        if (change.pressed) {
                            pageLiftDrag = distance * PAGE_LIFT_GIVE
                            val nowArmed = distance >= commit
                            if (nowArmed != armed) {
                                armed = nowArmed
                                panelView?.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                            }
                        } else {
                            val flung = -velocity.calculateVelocity().y > flingSpeed &&
                                distance > viewConfiguration.touchSlop * 2f
                            pageLiftDrag = null
                            pageLiftEnd = PageLiftEnd(turn = armed || flung)
                            if (armed || flung) Log.i("GestureQuickApps", "Swipe up: next page")
                        }
                        if (!change.pressed) break
                        continue
                    }
                    val distance = if (sideways) kotlin.math.abs(travel.x) else travel.y.coerceAtLeast(0f)
                    val dir = if (travel.x > 0f) 1 else -1
                    if (change.pressed) {
                        // Sideways the card only gives a little under the thumb; down folds it.
                        motion.scrubClose(if (sideways) distance * SETUP_SWIPE_GIVE else distance, range)
                        val nowArmed = distance >= commit && (!sideways || setupBeside(dir) != null)
                        if (nowArmed != armed) {
                            armed = nowArmed
                            panelView?.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        }
                    } else if (sideways) {
                        val flung = velocity.calculateVelocity().x * dir > flingSpeed &&
                            kotlin.math.abs(travel.x) > viewConfiguration.touchSlop * 2f
                        val target = setupBeside(dir)
                        motion.releaseScrub()
                        if (target != null && (armed || flung)) {
                            Log.i(QA_SETUPS_TAG, "Swipe ${if (dir > 0) "right: next" else "left: previous"} setup")
                            switchSetupFromDots(target)
                        }
                    } else {
                        val fling = velocity.calculateVelocity().y
                        if (armed || fling > flingSpeed) {
                            Log.i("GestureQuickApps", "Pull down: switching to Quick Controls")
                            onSwitchPanel()
                        } else {
                            motion.releaseScrub(fling, range)
                        }
                    }
                }
                if (!change.pressed) break
            }
            if (motion.scrubbing) motion.releaseScrub()
            if (pageLiftDrag != null) {
                // Cut short (the panel closing, a second finger): put the page back.
                pageLiftDrag = null
                pageLiftEnd = PageLiftEnd(turn = false)
            }
        }
    }

    /** Long-pressing an empty spot (not a tile) starts edit mode. */
    @Composable
    private fun Modifier.longPressToEdit(): Modifier {
        val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
        return this
            .onGloballyPositioned { coordinates[0] = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (editing || actionsApp != null || motion.exiting) return@awaitEachGesture
                    val windowPoint = coordinates[0]
                        ?.takeIf { it.isAttached }
                        ?.localToWindow(down.position)
                        ?: return@awaitEachGesture
                    // A tile's own long-press opens its menu.
                    if (tileTargets.values.any { it.contains(windowPoint) }) return@awaitEachGesture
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
                    if (released == null && showing && !editing) {
                        panelView?.longPressHaptic()
                        startEditing()
                    }
                }
            }
    }

    /**
     * Holding a dragged tile at the grid's left or right side for a moment turns to the page
     * beyond it and takes the tile along, to the row under the finger on that side.
     */
    @Composable
    private fun DragPageTurn(pager: PagerState) {
        val edge = with(LocalDensity.current) { PAGE_TURN_EDGE_DP.dp.toPx() }
        LaunchedEffect(pager) {
            var side = 0
            var since = 0L
            while (dragKey != null) {
                val now = withFrameMillis { it }
                val width = gridCoordinates?.size?.width?.toFloat() ?: 0f
                val point = dragPoint
                val at = when {
                    !point.isSpecified || width <= 0f -> 0
                    point.x < edge -> -1
                    point.x > width - edge -> 1
                    else -> 0
                }
                if (at != side) {
                    side = at
                    since = now
                }
                val target = pager.currentPage + side
                if (side != 0 && now - since >= PAGE_TURN_HOLD_MILLIS &&
                    !pager.isScrollInProgress && target in 0 until pager.pageCount
                ) {
                    moveDraggedToPage(target, side)
                    pager.animateScrollToPage(target)
                    // Still held there, it turns again after another pause.
                    since = withFrameMillis { it }
                    updateDragHover()
                }
            }
        }
    }

    /** Puts the dragged tile on [page], in the row under the finger, on the [side] it is held at. */
    private fun moveDraggedToPage(page: Int, side: Int) {
        val key = dragKey ?: return
        val order = dragOrder ?: return
        val dragged = dragRefs[key] ?: return
        setPendingReorder(null, 0L)
        setDropFolder(null)
        val height = gridCoordinates?.size?.height?.toFloat()?.takeIf { it > 0f } ?: return
        val rows = pageRows
        val row = (dragPoint.y / height * rows).toInt().coerceIn(0, rows - 1)
        val column = if (side > 0) 3 else 0
        val rest = order.toMutableList().apply { remove(dragged) }
        rest.add((page * rows * 4 + row * 4 + column).coerceIn(0, rest.size), dragged)
        dragOrder = rest
        panelView?.panelTapHaptic(tapHapticPercent)
    }

    /** Where you are among the pages; a tap goes to the next one. */
    @Composable
    private fun QuickPageDots(pageCount: Int, currentPage: Int, onNextPage: () -> Unit) {
        // Below an interior with its own outline the dots sat over the home screen, nearly
        // invisible: they get a dark pill, and on a sculpted shape move up to its bottom edge.
        val onPill = interior.ownsOutline && interior.material == null
        val lift = interior.sculptedKind?.let {
            val room = gridRoomDp.toFloat()
            SculptedInteriorGeometry.pageDotsLift(
                bodyBottom = it.bodyBottom,
                firstRowCenter = room + 25f,
                rowStep = 58f,
                gridHeight = pageRows * 58f + room * 2,
                dotsHeight = PAGE_DOTS_HEIGHT_DP.toFloat(),
                iconHalf = 21f * iconScale,
            )
        } ?: 0f
        val pill = panelTone(MaterialTheme.colorScheme.primary, 0xFF142A10)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(PAGE_DOTS_HEIGHT_DP.dp)
                .offset(y = lift.dp)
                .pointerInput(Unit) { detectTapGestures { onNextPage() } }
                .semantics { contentDescription = "Page ${currentPage + 1} of $pageCount" },
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onPill) {
                Row(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(pill)
                        .padding(horizontal = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { PageDots(pageCount, currentPage) }
            } else {
                PageDots(pageCount, currentPage)
            }
        }
    }

    @Composable
    private fun PageDots(pageCount: Int, currentPage: Int) {
        repeat(pageCount) { index ->
            Box(
                modifier = Modifier
                    .size(if (index == currentPage) 7.dp else 5.dp)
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

    /**
     * Below the card: Done and the add buttons while editing, or the last removal's Undo. It
     * folds out inside a slot the window always keeps, so neither the card nor the window moves
     * or resizes for it. It fades with the card's reveal as the panel opens and closes.
     */
    @Composable
    private fun EditBar(activeFolder: OverlayQuickFolder?, reveal: () -> Float) {
        val undo = pendingRemovalUndo
        val visible = editing || undo != null || lookStripOpen
        // What the bar showed last, so it keeps its content while it folds away.
        val shown = remember { arrayOfNulls<Any>(2) }
        if (visible) {
            shown[0] = editing
            shown[1] = undo
        }
        val shownEditing = shown[0] as? Boolean ?: false
        val shownUndo = shown[1] as? QuickAppsRemovalUndo.Entry
        // While editing, Undo stays until the next change or Done; otherwise it fades after a while.
        if (undo != null && !editing) {
            LaunchedEffect(undo) {
                delay(UNDO_VISIBLE_MILLIS)
                if (pendingRemovalUndo == undo) {
                    dismissRemovalUndo()
                    scheduleInactivityDismissal()
                }
            }
        }
        // Each opening starts the bar as it should be, never playing the last close's fold.
        key(openCount) {
            val barState = remember { MutableTransitionState(visible) }
            barState.targetState = visible
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (lookStripOpen) QA_LOOK_STRIP_SLOT_DP.dp else EDIT_BAR_SLOT_DP.dp)
                    .onSizeChanged { editBarHeightPx = it.height }
                    .onGloballyPositioned { editSlotCoordinates = it }
                    .pointerInput(Unit) {
                        // The empty slot is part of the window but not of the panel: a tap
                        // there closes it like a tap anywhere else outside the card. A tap on
                        // the setup dots switches setups instead.
                        detectTapGestures(
                            onLongPress = { at ->
                                if (editing || lookStripOpen || pendingRemovalUndo != null || !showing || setups.size < 2) return@detectTapGestures
                                // A long-press on a dot asks to delete that setup.
                                setupDotAreas.entries.firstOrNull { (id, box) -> setups.any { it.id == id } && box.inflate(4f).contains(at) }?.key?.let { id ->
                                    panelView?.panelTapHaptic(tapHapticPercent)
                                    mainHandler.removeCallbacks(dismissForInactivity)
                                    dotDeleteAsk = id
                                    mainHandler.removeCallbacks(endDotDeleteAsk)
                                    mainHandler.postDelayed(endDotDeleteAsk, QA_DOT_DELETE_ASK_MILLIS)
                                }
                            },
                            onTap = { at ->
                                if (editing || lookStripOpen || pendingRemovalUndo != null || !showing) return@detectTapGestures
                                val asking = dotDeleteAsk
                                if (asking != null) {
                                    dotDeleteAsk = null
                                    if (dotDeleteArea?.inflate(4f)?.contains(at) == true) {
                                        panelView?.panelTapHaptic(tapHapticPercent)
                                        deleteSetup(asking)
                                    }
                                    scheduleInactivityDismissal()
                                    return@detectTapGestures
                                }
                                val dot = setupDotAreas.entries.firstOrNull { (id, box) -> setups.any { it.id == id } && box.inflate(4f).contains(at) }?.key
                                if (dot != null && setups.size >= 2) switchSetupFromDots(dot) else dismissAnimated()
                            },
                        )
                    }
                    .slideAlongDots(
                        areas = setupDotAreas,
                        enabled = { !editing && !lookStripOpen && pendingRemovalUndo == null && showing && dotDeleteAsk == null && setups.size >= 2 },
                        order = { setups.map { it.id } },
                        active = { activeSetup },
                        onStep = { switchSetupFromDots(it) },
                    )
                    .graphicsLayer {
                        // Out with the card's first fold, in as it finishes opening.
                        alpha = ((reveal() - EDIT_BAR_FADE_FROM) / (1f - EDIT_BAR_FADE_FROM)).coerceIn(0f, 1f)
                    }
                    .recentsBackdropBlur(actionsBackdrop),
                contentAlignment = Alignment.TopCenter,
            ) {
                AnimatedVisibility(
                    visibleState = barState,
                    enter = expandVertically(
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(tween(160)),
                    exit = shrinkVertically(tween(180), shrinkTowards = Alignment.Top) + fadeOut(tween(120)),
                ) {
                    if (lookStripOpen) LookStrip() else EditBarContent(activeFolder, shownEditing, shownUndo)
                }
                val asking = dotDeleteAsk?.let { id -> setups.firstOrNull { it.id == id } }
                if (!visible && setups.size >= 2 && asking != null) {
                    DotDeleteAsk(asking.name, slot = { editSlotCoordinates }, onArea = { dotDeleteArea = it })
                } else if (!visible && setups.size >= 2) {
                    val fallback = MaterialTheme.colorScheme.primary
                    SetupDots(
                        style = dotStyle,
                        items = remember(setups, fallback) { dotItems(setups, fallback) },
                        active = activeSetup,
                        slot = { editSlotCoordinates },
                        areas = setupDotAreas,
                    )
                }
            }
        }
    }

    @Composable
    private fun EditBarContent(
        activeFolder: OverlayQuickFolder?,
        shownEditing: Boolean,
        shownUndo: QuickAppsRemovalUndo.Entry?,
    ) {
        val shape = RoundedCornerShape(22.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 5.dp, end = 5.dp, bottom = 5.dp)
                .height(EDIT_BAR_HEIGHT_DP.dp)
                .panelGlass(shape, alpha = EDIT_BAR_GLASS_ALPHA)
                .quickAppsRim(shape, glass.rimPercent, MaterialTheme.colorScheme.primary)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Done sits on the side the panel opened from, nearest the thumb.
            if (shownEditing && openedFromLeft) DoneButton()
            if (shownUndo != null) {
                UndoMessage(shownUndo.label, dismissible = !shownEditing)
            } else if (shownEditing) {
                EditBarButton(
                    glyph = QuickGlyph.ADD_APPS,
                    label = "Add apps",
                    description = if (activeFolder == null) "Choose Quick Apps" else "Choose apps for this folder",
                ) { openEditor(activeFolder?.id) }
                EditBarButton(
                    glyph = QuickGlyph.SHORTCUT,
                    label = "Shortcut",
                    description = if (activeFolder == null) "Add a shortcut" else "Add a shortcut to this folder",
                ) { createShortcut(activeFolder?.id) }
                if (activeFolder == null) {
                    EditBarButton(glyph = QuickGlyph.NEW_FOLDER, label = "Folder", description = "New folder") {
                        createFolder()
                    }
                } else {
                    // Folders don't nest; the empty slot keeps the other buttons in place.
                    Spacer(Modifier.weight(1f))
                }
                EditBarButton(glyph = QuickGlyph.LOOK, label = "Look", description = "Change the look and switch setups") {
                    openLookStrip()
                }
            }
            if (shownEditing && !openedFromLeft) DoneButton()
        }
    }

    @Composable
    private fun RowScope.DoneButton() {
        EditBarButton(
            glyph = QuickGlyph.DONE,
            label = "Done",
            description = "Finish editing",
            highlighted = true,
            onClick = ::finishEditing,
        )
    }

    @Composable
    private fun RowScope.EditBarButton(
        glyph: QuickGlyph,
        label: String,
        description: String,
        highlighted: Boolean = false,
        onClick: () -> Unit,
    ) {
        val view = LocalView.current
        val interactionSource = remember { MutableInteractionSource() }
        val pressScale by rememberPressScale(interactionSource)
        val colors = MaterialTheme.colorScheme
        Column(
            modifier = Modifier
                .weight(1f)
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
                    view.panelTapHaptic(tapHapticPercent)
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
                style = MaterialTheme.typography.labelSmall,
                color = if (highlighted) colors.onPrimaryContainer else colors.onSurface,
                maxLines = 1,
            )
        }
    }

    @Composable
    private fun RowScope.UndoMessage(message: String, dismissible: Boolean) {
        Text(
            text = message,
            modifier = Modifier
                .weight(3f)
                .padding(start = 10.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = ::undoRemoval) { Text("Undo") }
        if (dismissible) {
            IconButton(onClick = ::dismissRemovalUndo, modifier = Modifier.size(40.dp)) {
                QuickGlyphIcon(
                    QuickGlyph.CLOSE,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .semantics { contentDescription = "Dismiss Undo" },
                )
            }
        }
    }

    /** The last few apps you used, above your pinned Quick Apps. */
    /** What's playing, tinted by its artwork; it folds in when music starts and away when it ends. */
    @Composable
    private fun NowPlayingPill() {
        val current by rememberNowPlaying(context, nowPlayingProvider, initial = lastNowPlaying)
        // Keep showing the last track while the pill folds away.
        var shown by remember { mutableStateOf(lastNowPlaying) }
        current?.let { shown = it }
        SideEffect {
            lastNowPlaying = current
            if (lastNowPlayingShown !== current) lastNowPlayingShown = current
        }
        AnimatedVisibility(
            visible = current != null,
            enter = expandVertically(
                animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
                expandFrom = Alignment.Top,
            ) + fadeIn(tween(200)) + scaleIn(
                initialScale = 0.9f,
                animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
            ),
            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(tween(140)),
        ) {
            shown?.let { NowPlayingContent(it) }
        }
    }

    @Composable
    private fun NowPlayingContent(track: NowPlaying) {
        val colors = MaterialTheme.colorScheme
        val accent by animateColorAsState(
            targetValue = track.accent?.let { lerp(it, colors.primary, 0.25f) } ?: colors.primary,
            animationSpec = tween(400),
            label = "now-playing-accent",
        )
        val shape = RoundedCornerShape(20.dp)
        val view = LocalView.current
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Layered sections: Now playing sits raised above the grid.
                .aliveRaisedShadow(alive.layers, 20.dp)
                .clip(shape)
                .then(
                    if (interior.sculpted) Modifier.background(
                        panelTone(colors.primary, 0xFF142A10).copy(alpha = 0.92f),
                    ) else Modifier,
                )
                .background(
                    Brush.horizontalGradient(listOf(accent.copy(alpha = 0.34f), accent.copy(alpha = 0.10f))),
                )
                .aliveRaisedLight(alive.layers, 20.dp)
                .border(1.dp, accent.copy(alpha = 0.30f), shape),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 4.dp, top = 6.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            view.panelTapHaptic(tapHapticPercent)
                            launchQuickApp(track.packageName)
                        }
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Now playing ${track.title}. Open player"
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // The artwork breathes a little while the music plays.
                    val pulse by animateFloatAsState(
                        targetValue = if (track.playing) 1f else 0.94f,
                        animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessLow),
                        label = "now-playing-art",
                    )
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .graphicsLayer {
                                scaleX = pulse
                                scaleY = pulse
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val art = track.art
                        if (art != null) {
                            Image(
                                bitmap = art,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            QuickGlyphIcon(
                                QuickGlyph.MUSIC,
                                tint = readableThemeContentColor(accent),
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            track.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                        )
                        track.artist?.let { artist ->
                            Text(
                                artist,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                NowPlayingButton(QuickGlyph.PREVIOUS, "Previous") { track.previous() }
                val playInteraction = remember { MutableInteractionSource() }
                val playScale by rememberPressScale(playInteraction)
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .graphicsLayer {
                            scaleX = playScale
                            scaleY = playScale
                        }
                        .clip(CircleShape)
                        .background(accent)
                        .clickable(interactionSource = playInteraction, indication = ripple()) {
                            view.panelTapHaptic(tapHapticPercent)
                            track.playPause()
                        }
                        .semantics { contentDescription = if (track.playing) "Pause" else "Play" },
                    contentAlignment = Alignment.Center,
                ) {
                    // The triangle folds into the two bars and back.
                    val pause by animateFloatAsState(
                        targetValue = if (track.playing) 1f else 0f,
                        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                        label = "play-pause",
                    )
                    PlayPauseGlyph(
                        pause = pause,
                        tint = readableThemeContentColor(accent),
                        modifier = Modifier.size(22.dp),
                    )
                }
                NowPlayingButton(QuickGlyph.NEXT, "Next") { track.next() }
            }
            if (track.durationMillis > 0L) {
                var progress by remember { mutableFloatStateOf(0f) }
                LaunchedEffect(track) {
                    while (true) {
                        progress = track.positionMillis().toFloat() / track.durationMillis
                        delay(500L)
                    }
                }
                val shownProgress by animateFloatAsState(progress, tween(500, easing = LinearEasing), label = "progress")
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .padding(bottom = 5.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.onSurface.copy(alpha = 0.12f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(shownProgress.coerceIn(0f, 1f))
                            .background(accent),
                    )
                }
            }
        }
    }

    @Composable
    private fun NowPlayingButton(glyph: QuickGlyph, label: String, onClick: () -> Unit) {
        val view = LocalView.current
        val interaction = remember { MutableInteractionSource() }
        val scale by rememberPressScale(interaction)
        Box(
            modifier = Modifier
                .size(32.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .clickable(interactionSource = interaction, indication = ripple()) {
                    view.panelTapHaptic(tapHapticPercent)
                    onClick()
                }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            QuickGlyphIcon(glyph, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
        }
    }

    @Composable
    private fun RecentAppsRow(apps: List<RecentAppShortcut>) {
        // A softly tinted tray sets recent apps apart from the pinned grid below.
        val accent = MaterialTheme.colorScheme.primary
        val trayShape = RoundedCornerShape(20.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Not part of what edit mode changes, so it steps back while editing.
                .graphicsLayer { alpha = if (editing) 0.4f else 1f }
                .clip(trayShape)
                .then(
                    if (interior.sculpted) Modifier.background(
                        panelTone(accent, 0xFF142A10).copy(alpha = 0.92f),
                    ) else Modifier,
                )
                .background(
                    Brush.verticalGradient(
                        listOf(accent.copy(alpha = 0.13f), accent.copy(alpha = 0.05f)),
                    ),
                )
                // Layered sections: recent apps sit in a tray sunk into the glass.
                .aliveRecessed(alive.layers, 20.dp)
                .border(1.dp, accent.copy(alpha = 0.16f), trayShape)
                .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.padding(start = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                QuickGlyphIcon(
                    QuickGlyph.RECENT,
                    tint = accent.copy(alpha = 0.85f),
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = "Recent",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent.copy(alpha = 0.85f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                apps.forEachIndexed { index, app ->
                    Entrance(
                        motion = motion,
                        delayMillis = 40 + index * 18,
                        rise = 8.dp,
                        fromScale = 0.8f,
                        fromAlpha = 0.25f,
                    ) {
                        RecentAppTile(app)
                    }
                }
                repeat(RECENT_APPS_LIMIT - apps.size) { Spacer(Modifier.size(46.dp)) }
            }
        }
    }

    @Composable
    private fun RecentAppTile(app: RecentAppShortcut) {
        val view = LocalView.current
        val interactionSource = remember { MutableInteractionSource() }
        val pressScale by rememberPressScale(interactionSource)
        Box(
            modifier = Modifier
                .tileTarget("recent:${app.packageName}")
                .size(46.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(RoundedCornerShape(14.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    enabled = !editing,
                ) {
                    view.panelTapHaptic(tapHapticPercent)
                    launchRecentApp(app.packageName)
                }
                .semantics { contentDescription = "Recent: ${app.label}" },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = app.icon,
                contentDescription = null,
                modifier = Modifier.size(38.dp),
            )
        }
    }

    /** Recents come from the task switcher's cache; give them the Quick Apps icon style too. */
    private fun themedRecentApp(app: RecentAppShortcut, style: QuickAppIconStyle): RecentAppShortcut {
        if (style.source == QuickAppIconSource.SYSTEM) return app
        val icon = runCatching {
            QuickAppIcons.iconIfReady(context, style, app.packageName, null, dp(52)) {
                context.packageManager.getApplicationIcon(app.packageName)
            }
        }.getOrNull() ?: return app
        return app.copy(icon = icon.asImageBitmap())
    }

    /** Brings the app's existing window back as you left it, like Recents does. */
    private fun launchRecentApp(packageName: String) {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return
        dismiss()
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(launchIntent) }
    }

    /** The long-press menu, drawn by Visual Recents' app menu in the look chosen for it. */
    @Composable
    private fun QuickAppActionsMenu() {
        val pending = actionsApp
        // Kept while the menu folds away, so the look can play its close.
        val retained = remember { arrayOfNulls<OverlayQuickApp>(1) }
        if (pending != null) retained[0] = pending
        val app = retained[0] ?: return
        val windowAction = recentTaskWindowAction(Build.MANUFACTURER, Build.BRAND)
        val actions = remember(app, windowAction) {
            buildList {
                add(
                    RecentAppActionItem(
                        RecentAppActionKind.INFO, "App info", "App info", "App info",
                        "Open Android app settings",
                    ) { openAppInfo(app) },
                )
                if (windowAction != null) {
                    add(
                        RecentAppActionItem(
                            RecentAppActionKind.WINDOW, windowAction.menuTitle, windowAction.shortTitle,
                            windowAction.title, windowAction.subtitle,
                        ) {
                            dismiss()
                            onLaunchWindowedApp(app, windowAction)
                        },
                    )
                    add(
                        RecentAppActionItem(
                            RecentAppActionKind.SPLIT, "Split screen", "Split", "Open in split screen",
                            "Share the screen with your current app",
                        ) {
                            dismiss()
                            onLaunchSplitApp(app)
                        },
                    )
                }
                add(
                    RecentAppActionItem(
                        RecentAppActionKind.FORCE_STOP, "Force stop", "Force stop", "Force stop",
                        "Stop the app completely",
                    ) {
                        closeActions()
                        onForceStopApp(app)
                    },
                )
                // Quick Apps' own actions come last, so the shared ones keep their places.
                add(
                    RecentAppActionItem(
                        RecentAppActionKind.EDIT, "Edit Quick Apps", "Edit", "Edit Quick Apps",
                        "Rearrange, remove or add apps",
                    ) {
                        closeActions()
                        startEditing()
                    },
                )
                add(
                    RecentAppActionItem(
                        RecentAppActionKind.REMOVE, "Remove from Quick Apps", "Remove",
                        "Remove from Quick Apps", "Take it off this panel; Undo brings it back",
                    ) {
                        closeActions()
                        removeApp(app)
                    },
                )
            }
        }
        val bottomInset = remember(app) { navigationBarHeightDp().dp }
        RecentAppActions(
            look = actionsLook,
            visible = pending != null,
            icon = app.icon,
            label = app.label,
            caption = app.packageName,
            thumbnail = null,
            actions = actions,
            onDismiss = ::closeActions,
            onOpen = { launchQuickApp(app.packageName) },
            bottomInset = bottomInset,
            sourceCard = actionsSource,
            sourceLabel = actionsSource,
            backdrop = actionsBackdrop.also { syncActionsBackdropPicture() },
        )
    }

    /** Removes [app] from wherever the panel shows it now, the open folder or the main list. */
    private fun removeApp(app: OverlayQuickApp) {
        val folderId = activeFolderId
        removeWithUndo("${app.label} removed") {
            if (folderId != null) {
                removeAppFromFolder(folderId, app.packageName)
            } else {
                removeTopLevelApp(app.packageName)
            }
        }
    }

    private fun navigationBarHeightDp(): Float {
        val pixels = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.windowInsets
                .getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
        } else {
            0
        }
        return pixels / context.resources.displayMetrics.density
    }

    private fun openAppInfo(app: OverlayQuickApp) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", app.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        dismiss()
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "Could not open app info for ${app.label}", Toast.LENGTH_SHORT).show()
        }
    }

    @Composable
    private fun QuickAppTile(
        slideKey: String,
        app: OverlayQuickApp,
        editing: Boolean,
        onClick: () -> Unit,
        onLongClick: () -> Unit,
        onRemove: () -> Unit,
    ) {
        val view = LocalView.current
        val interactionSource = remember { MutableInteractionSource() }
        val pressScale by rememberPressScale(interactionSource)
        Box(
            modifier = Modifier
                .tileTarget(slideKey)
                .size(50.dp)
                .onGloballyPositioned { tileBounds[slideKey] = it.boundsInWindow() }
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .then(if (interior.material?.floatsIcons == false) Modifier.materialIconShadow(app.icon, 42.dp * iconScale) else Modifier)
                .aliveTile(
                    surfaceAlive, app.glowColour, app.icon,
                    lightFromLeft = openedFromLeft, artBottom = app.artBottom, scale = iconScale,
                    accent = MaterialTheme.colorScheme.primary,
                )
                .clipDrawing(ScaledTileShape(iconScale, 15.dp))
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    enabled = !editing,
                    onClick = {
                        view.panelTapHaptic(tapHapticPercent)
                        onClick()
                    },
                    onLongClickLabel = "App actions",
                    onLongClick = {
                        view.longPressHaptic()
                        onLongClick()
                    },
                )
                .semantics {
                    contentDescription = if (editing) {
                        "${app.label}, drag to move, remove button available"
                    } else {
                        app.label
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            QuickIcon(app.icon, app.glowColour, 42.dp * iconScale)
            if (editing) {
                RemoveBadge(
                    description = "Remove ${app.label}",
                    onClick = onRemove,
                )
            }
        }
    }

    /** An app's or shortcut's icon. */
    @Composable
    private fun QuickIcon(icon: ImageBitmap, colour: Int?, size: Dp) {
        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(size))
    }

    @Composable
    private fun QuickShortcutTile(
        slideKey: String,
        shortcut: OverlayQuickShortcut,
        editing: Boolean,
        onClick: () -> Unit,
        onRemove: () -> Unit,
    ) {
        val view = LocalView.current
        val interactionSource = remember { MutableInteractionSource() }
        val pressScale by rememberPressScale(interactionSource)
        Box(
            modifier = Modifier
                .tileTarget(slideKey)
                .size(50.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .then(if (interior.material?.floatsIcons == false) Modifier.materialIconShadow(shortcut.icon, 42.dp * iconScale) else Modifier)
                .aliveTile(
                    surfaceAlive, shortcut.glowColour, shortcut.icon,
                    lightFromLeft = openedFromLeft, artBottom = shortcut.artBottom, scale = iconScale,
                    accent = MaterialTheme.colorScheme.primary,
                )
                .clipDrawing(ScaledTileShape(iconScale, 15.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    enabled = !editing,
                ) {
                    view.panelTapHaptic(tapHapticPercent)
                    onClick()
                }
                .semantics {
                    contentDescription = if (editing) {
                        "${shortcut.label}, drag to move, remove button available"
                    } else {
                        shortcut.label
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            QuickIcon(shortcut.icon, shortcut.glowColour, 42.dp * iconScale)
            ShortcutBadgeGlyph(
                color = MaterialTheme.colorScheme.primary,
                ink = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(-badgeInset(50.dp), -badgeInset(50.dp))
                    .size(18.dp),
            )
            if (editing) {
                RemoveBadge(
                    description = "Remove ${shortcut.label}",
                    onClick = onRemove,
                )
            }
        }
    }

    @Composable
    private fun QuickFolderTile(
        slideKey: String,
        folder: OverlayQuickFolder,
        editing: Boolean,
        dropTarget: Boolean,
        onClick: () -> Unit,
        onOpenItem: (OverlayQuickItem) -> Unit,
        onRemove: () -> Unit,
    ) {
        val folderAccent = MaterialTheme.colorScheme.primary
        val view = LocalView.current
        val interactionSource = remember { MutableInteractionSource() }
        val pressScale by rememberPressScale(interactionSource)
        val shown = remember(folder) {
            orderedQuickItems(
                apps = folder.apps,
                shortcuts = folder.shortcuts,
                folders = emptyList(),
                itemOrder = folder.itemOrder,
            ).filter { it.icon != null }.take(4)
        }
        // Open apps from a folder's icons: the whole cell takes the touch, split into the 2 x 2 places
        // the little icons are drawn in, so each is as big as it can be; a long-press opens the folder.
        val tapsInto = folderTapOpensApp && !editing && shown.isNotEmpty()
        val downAt = remember { floatArrayOf(0f, 0f) }
        // A folder swells to take the app or shortcut held over it.
        val dropScale by animateFloatAsState(
            targetValue = if (dropTarget) FOLDER_DROP_SCALE else 1f,
            animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
            label = "folderDrop",
        )
        Box(
            modifier = Modifier
                .height(50.dp)
                .fillMaxWidth()
                .then(
                    if (tapsInto) {
                        Modifier
                            .tileTarget(slideKey)
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                    downAt[0] = down.position.x / size.width.coerceAtLeast(1)
                                    downAt[1] = down.position.y / size.height.coerceAtLeast(1)
                                }
                            }
                            .combinedClickable(
                                interactionSource = interactionSource,
                                indication = null,
                                onClick = {
                                    view.panelTapHaptic(tapHapticPercent)
                                    val place = folderIconPlace(downAt[0], downAt[1])
                                    // An empty place (a folder of one to three) opens the folder.
                                    shown.getOrNull(place)?.let(onOpenItem) ?: onClick()
                                },
                                onLongClickLabel = "Open ${folder.label}",
                                onLongClick = {
                                    view.longPressHaptic()
                                    onClick()
                                },
                            )
                            .semantics {
                                contentDescription = "${folder.label}: tap an app's icon to open it, hold to open the folder"
                            }
                    } else Modifier,
                )
                // Glass floor: a folder stands on the glass like the icons beside it.
                .drawBehind {
                    drawAliveFloorLine(
                        surfaceAlive.floor,
                        size.height / 2f + 24.5.dp.toPx() * iconScale,
                        size.width / 2f,
                        27.dp.toPx() * iconScale,
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            // The tap area keeps the folder's full size; Icon size scales only what is drawn.
            Box(
                modifier = Modifier
                    .then(if (tapsInto) Modifier else Modifier.tileTarget(slideKey))
                    .width(44.dp)
                    .height(46.dp)
                    .drawBehind {
                        scale(iconScale, pivot = center) {
                            if (surfaceAlive.wells > 0f) drawCarvedWell(surfaceAlive.wells, null, 0f)
                            if (surfaceAlive.blocks > 0f) drawBlockTile(surfaceAlive.blocks, folderAccent, 40.dp.toPx(), null)
                        }
                    }
                    .graphicsLayer {
                        scaleX = pressScale * dropScale
                        scaleY = pressScale * dropScale
                    }
                    .clipDrawing(ScaledTileShape(iconScale, 15.dp))
                    .then(
                        if (tapsInto) Modifier else Modifier.clickable(interactionSource = interactionSource, indication = ripple()) {
                            view.panelTapHaptic(tapHapticPercent)
                            onClick()
                        },
                    )
                    .semantics {
                        contentDescription = if (editing) {
                            "${folder.label}, drag to move, remove button available"
                        } else {
                            folder.label
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        }
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            if (dropTarget) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                            } else {
                                Color.White.copy(alpha = 0.18f)
                            },
                        )
                        .border(
                            width = if (dropTarget) 2.dp else 1.dp,
                            color = if (dropTarget) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.White.copy(alpha = 0.16f)
                            },
                            shape = RoundedCornerShape(15.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (folder.apps.isEmpty() && folder.shortcuts.isEmpty()) {
                        QuickGlyphIcon(
                            QuickGlyph.FOLDER,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(32.dp),
                        )
                    } else {
                        FolderItemPreview(icons = shown.mapNotNull(OverlayQuickItem::icon))
                    }
                }
                if (editing) {
                    RemoveBadge(
                        description = "Remove ${folder.label}",
                        onClick = onRemove,
                        badgeTileSize = 44.dp,
                    )
                }
            }
        }
    }

    @Composable
    private fun FolderItemPreview(icons: List<ImageBitmap>) {
        Column(
            modifier = Modifier.size(38.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            icons.chunked(2).forEach { rowIcons ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    rowIcons.forEach { icon -> QuickIcon(icon, null, 18.dp) }
                }
            }
        }
    }

    /** How far a smaller drawn tile's corner sits inside its full-size box ([iconScale]). */
    private fun badgeInset(boxSize: Dp): Dp = (boxSize * (1f - iconScale) / 2f).coerceAtLeast(0.dp)

    @Composable
    private fun BoxScope.RemoveBadge(
        description: String,
        onClick: () -> Unit,
        badgeTileSize: Dp = 50.dp,
    ) {
        // Android widens small touch targets to 48 dp, which let the badge take taps meant for
        // the middle of its tile (opening a folder removed it). Keep its reach close to it.
        val base = LocalViewConfiguration.current
        val badgeTouch = remember(base) { BadgeTouchConfiguration(base) }
        CompositionLocalProvider(LocalViewConfiguration provides badgeTouch) {
            RemoveBadgeGlyph(
                color = RemoveBadgeRed,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    // Stays on the corner of a smaller drawn tile (Icon size).
                    .offset(badgeInset(badgeTileSize), badgeInset(badgeTileSize))
                    .size(21.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClick)
                    .semantics { contentDescription = description },
            )
        }
    }

    @Composable
    private fun PanelCard(
        glassAlpha: Float,
        reveal: () -> Float,
        sweepProgress: () -> Float,
        // A folder is open: the card keeps the main card's height instead of shrinking to it.
        holdMainHeight: Boolean,
        interiorRows: Int,
        interiorFooter: Dp,
        modifier: Modifier = Modifier,
        content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
    ) {
        val holdHeight = with(LocalDensity.current) { mainCardHeightPx.toDp() }
        val ownsOutline = interior.ownsOutline
        // A complete interior keeps the held card's size, including the folder header and dots.
        val wholeSurface = interior.fullSurface
        val interiorRoom = gridRoomDp
        val fallbackGridOrigin = with(LocalDensity.current) { Offset(10.dp.toPx(), 10.dp.toPx()) }
        Card(
            modifier = modifier
                .fillMaxWidth()
                .padding(5.dp)
                .onGloballyPositioned { coordinates ->
                    cardGlassCoordinates = coordinates
                    updateInteriorGridBounds()
                    if (!frostOn) return@onGloballyPositioned
                    if (frostedSize != null && coordinates.size != frostedSize) {
                        if (frostStillCoversCard()) {
                            // Grown or shrunk inside the frost's window (Now playing folding in as
                            // the card opens): the frost follows the card. Cutting it here made
                            // the card turn solid for 260 ms and back, a flicker (2026-10-05).
                            frostedSize = coordinates.size
                            followCardForFrames()
                            return@onGloballyPositioned
                        }
                        // Past the frost's window: it is placed again once the card settles.
                        cutFrost()
                        frostPaused = true
                        mainHandler.removeCallbacks(resumeFrost)
                        mainHandler.postDelayed(resumeFrost, FROST_RESETTLE_MILLIS)
                    }
                }
                .then(
                    if (ownsOutline) Modifier else Modifier
                        .panelGlass(RoundedCornerShape(CARD_CORNER_DP.dp), alpha = glassAlpha)
                        .quickAppsRim(RoundedCornerShape(CARD_CORNER_DP.dp), glass.rimPercent, MaterialTheme.colorScheme.primary),
                ),
            shape = if (ownsOutline) RectangleShape else RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        ) {
            val accent = MaterialTheme.colorScheme.primary
            // Breathing colour: the panel colour and the two most vivid of the icons' colours.
            val breathColours = remember(quickApps, accent) {
                listOf(accent) + quickApps.mapNotNull { it.glowColour }.distinct().take(2).map(::Color)
            }
            val glowKey = touchGlowKey
            val touchProgress = remember { Animatable(0f) }
            val touchFade = remember { Animatable(0f) }
            val touchCentre = remember { mutableStateOf(Offset.Unspecified) }
            LaunchedEffect(glowKey) {
                val bounds = glowKey?.let { tileTargets[it] }
                val card = cardGlassCoordinates?.takeIf { it.isAttached }
                if (bounds == null || card == null || alive.touchGlow <= 0f) {
                    touchFade.animateTo(0f, tween(TOUCH_GLOW_FADE_MILLIS))
                    return@LaunchedEffect
                }
                touchCentre.value = card.windowToLocal(bounds.center)
                touchProgress.snapTo(0f)
                touchFade.snapTo(1f)
                touchProgress.animateTo(1f, tween(AliveMotion.TOUCH_GLOW_MILLIS, easing = LinearEasing))
            }
            Box(
                Modifier
                    // A folder opens inside the same card, which never shrinks for it. The height is
                    // held here, not on the Card: everything the card effects draw sits on this box,
                    // and held outside it they drew a smaller card inside the frosted one (2026-10-07).
                    .heightIn(
                        min = if (holdMainHeight) holdHeight else 0.dp,
                    )
                    .onSizeChanged { size -> if (!holdMainHeight) mainCardHeightPx = size.height }
                    .then(
                        if (wholeSurface) Modifier.quickAppsInterior(
                            interior = interior,
                            accent = accent,
                            rows = interiorRows,
                            firstRowCenter = (interiorRoom + 25).dp,
                            rowStep = 58.dp,
                            iconSize = 42.dp * iconScale,
                            footerInset = interiorFooter,
                            gridOrigin = { interiorGridBounds?.topLeft ?: fallbackGridOrigin },
                            gridBottom = { interiorGridBounds?.bottom ?: Float.NaN },
                            mirrored = openedFromLeft,
                        ) else Modifier,
                    )
                    // Depth and light under everything on the card; the sweep and the rim's light over it.
                    .drawWithContent {
                        // These interiors draw their own silhouette: no rectangular backing,
                        // edge light or depth frame may reappear behind them during the reveal.
                        if (ownsOutline) {
                            drawContent()
                            return@drawWithContent
                        }
                        val corner = CARD_CORNER_DP.dp.toPx()
                        drawAliveDepth(alive.depth, corner)
                        // The reveal's layer is the card with 5 dp round it; the thumb's height in the card.
                        val thumbY = placement.originFractionY * (size.height + 10.dp.toPx()) - 5.dp.toPx()
                        drawAliveThumbLight(alive.thumbLight, reveal(), openedFromLeft, thumbY, accent)
                        drawAliveBreath(alive.breath, breathSeconds, breathColours)
                        if (touchCentre.value.isSpecified) {
                            drawAliveTouchGlow(alive.touchGlow, touchCentre.value, touchProgress.value, touchFade.value, accent)
                        }
                        drawContent()
                        drawAliveSweep(alive.sweep, sweepProgress())
                        drawAliveLiquidRim(alive.liquidRim, corner)
                        drawAliveRimLight(
                            alive.rimLight,
                            openSeconds,
                            startPoint = Offset(if (openedFromLeft) 0f else size.width, thumbY),
                            fromLeft = openedFromLeft,
                            accent = accent,
                            cornerPx = corner,
                            cache = rimPathCache,
                        )
                    },
            ) {
                // While the bounce makes the card bigger than its frost, the band outside the frost
                // is topped up to the solid tint, so no sharp, unfrosted edge shows through.
                val solid = QuickAppsGlass.SOLID_FILL_ALPHA
                if (!wholeSurface && frostOn && glassAlpha < solid) {
                    val topUp = 1f - (1f - solid) / (1f - glassAlpha)
                    Box(
                        Modifier
                            .matchParentSize()
                            .drawWithContent {
                                frostFollowTick
                                // The jelly keeps moving the card after the reveal has settled.
                                if (alive.jelly > 0f) openSeconds
                                val frostRect = frostInCard(reveal())
                                if (frostRect == null) {
                                    // No frost under the card this frame: all of it stays solid.
                                    this@drawWithContent.drawContent()
                                    return@drawWithContent
                                }
                                val scale = revealScales(reveal(), placement.growOriginX, density, jellySquash()).scaleX
                                val corner = (CARD_CORNER_DP - FROST_INSET_DP).dp.toPx() / scale
                                val frostPath = Path().apply {
                                    addRoundRect(RoundRect(frostRect, CornerRadius(corner)))
                                }
                                clipPath(frostPath, ClipOp.Difference) { this@drawWithContent.drawContent() }
                            }
                            .panelGlass(RoundedCornerShape(CARD_CORNER_DP.dp), alpha = topUp),
                    )
                }
                Column(
                    modifier = Modifier.padding(CARD_CONTENT_PADDING_DP.dp),
                    verticalArrangement = Arrangement.spacedBy(CARD_CONTENT_SPACING_DP.dp),
                    content = content,
                )
            }
        }
    }

    private fun updateInteriorGridBounds() {
        val card = cardGlassCoordinates?.takeIf { it.isAttached } ?: return
        val grid = gridCoordinates?.takeIf { it.isAttached } ?: return
        val bounds = card.localBoundingBoxOf(grid, clipBounds = false)
        val before = interiorGridBounds
        // Ignore subpixel transform round-off as the whole card grows out of the edge.
        if (before == null || abs(bounds.left - before.left) > 0.5f ||
            abs(bounds.top - before.top) > 0.5f || abs(bounds.width - before.width) > 0.5f ||
            abs(bounds.height - before.height) > 0.5f
        ) {
            interiorGridBounds = bounds
            syncMaterialGrid()
        }
    }

    /**
     * Tells a body that casts the icons' shadows itself (the shadow box) where they sit: the
     * first icon's centre and the steps between them, in the body's units from the card's centre.
     */
    private fun syncMaterialGrid() {
        val frame = materialStage.frame
        if (!materialStage.active || !frame.material.usesGrid) return
        val card = cardGlassCoordinates?.takeIf { it.isAttached } ?: return
        val grid = interiorGridBounds ?: return
        val density = context.resources.displayMetrics.density
        // In a folder the body ends below its own rows (outlineFitBottom), and so does its centre.
        val fit = outlineFitBottom
        val bottom = if (!fit.isNaN() && fit < card.size.height) fit else card.size.height.toFloat()
        val step = grid.width / 4f
        frame.gridX = (grid.left + step / 2f - card.size.width / 2f) / frame.unit
        frame.gridY = (grid.top + (gridRoomDp + 29) * density - bottom / 2f) / frame.unit
        frame.gridStepX = step / frame.unit
        frame.gridStepY = 58f * density / frame.unit
        frame.iconHalf = 21f * iconScale * density / frame.unit
    }

    private fun launchQuickApp(packageName: String) {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return
        dismiss()
        launchIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
        )
        runCatching { context.startActivity(launchIntent) }
    }

    private fun launchQuickShortcut(shortcut: OverlayQuickShortcut) {
        val systemPackage = shortcut.systemShortcutPackage
        val systemId = shortcut.systemShortcutId
        if (!systemPackage.isNullOrBlank() && !systemId.isNullOrBlank()) {
            dismiss()
            onLaunchSystemShortcut(systemPackage, systemId)
            return
        }
        val launchIntent = runCatching {
            Intent.parseUri(shortcut.intentUri, Intent.URI_INTENT_SCHEME)
        }.getOrNull() ?: return
        dismiss()
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(launchIntent) }
            .onFailure {
                Toast.makeText(
                    context,
                    "${shortcut.label} is no longer available",
                    Toast.LENGTH_SHORT,
                ).show()
            }
    }

    private fun openEditor(folderId: String?) {
        rememberForEditor()
        dismiss()
        onOpenEditor(folderId)
    }

    private fun createShortcut(folderId: String?) {
        rememberForEditor()
        dismiss()
        onCreateShortcut(folderId)
    }

    /** The editor screens reopen the panel when they close: same place, same mode. */
    private fun rememberForEditor() {
        resumeAfterEditor = true
        resumeEditing = editing
    }

    private fun startEditing() {
        editing = true
        mainHandler.removeCallbacks(dismissForInactivity)
    }

    private fun finishEditing() {
        val stripWasOpen = lookStripOpen
        editing = false
        clearDrag()
        lookStripOpen = false
        deleteAsk = null
        lookStripStart = null
        if (stripWasOpen && showing) followWindow()
        scheduleInactivityDismissal()
    }

    private fun leaveFolder() {
        activeFolderId = null
    }

    private enum class QaLookTab(val label: String) {
        SAVED("Saved"), INTERIOR("Interior"), GLASS("Glass"), BACKGROUND("Background"), EFFECTS("Card effects"), DOTS("Dots"),
    }

    /**
     * The look strip, below the card while editing (Look in the edit bar), as Quick Controls has
     * it ([LookStripPanel]): the saved setups and every interior, glass, background and set of
     * card effects, applied to the open panel as they are tapped.
     */
    @Composable
    private fun LookStrip() {
        val view = LocalView.current
        val shape = RoundedCornerShape(22.dp)
        val version = lookStripVersion
        val choices = remember(lookStripTab, version, setups, activeSetup, deleteAsk, interior, dotStyle) { lookChoices(lookStripTab) }
        val changed = remember(version, activeSetup) { lookStripChanged() }
        val modified = remember(version, activeSetup) { QuickAppsSetups.isModified(preferences) }
        // The card's glass only shows on an interior that keeps it (Classic, Woven).
        val glassless = interior.fullSurface
        LookStripPanel(
            tabs = QaLookTab.entries.map { LookTab(it.name, it.label, dimmed = glassless && it == QaLookTab.GLASS) },
            selected = lookStripTab.name,
            onTab = { id ->
                deleteAsk = null
                lookStripTab = QaLookTab.valueOf(id)
            },
            choices = choices,
            note = if (glassless && lookStripTab == QaLookTab.GLASS) "Not on ${interior.displayName}: it draws its own surface. Pick Classic or Woven for the glass." else null,
            canUndo = changed,
            canSave = setups.size < QuickAppsSetups.MAX,
            fullLabel = "${QuickAppsSetups.MAX} of ${QuickAppsSetups.MAX}",
            doneOnLeft = openedFromLeft,
            onUndo = ::undoLookStrip,
            onSave = ::saveNewSetup,
            onDone = ::closeLookStrip,
            onUpdate = if (modified) ::updateSetup else null,
            haptic = { view.panelTapHaptic(tapHapticPercent) },
            height = (QA_LOOK_STRIP_SLOT_DP - 5).dp,
            surface = Modifier.panelGlass(shape, alpha = EDIT_BAR_GLASS_ALPHA).quickAppsRim(shape, glass.rimPercent, MaterialTheme.colorScheme.primary),
        )
    }

    private fun lookChoices(tab: QaLookTab): List<LookChoice> = when (tab) {
        QaLookTab.SAVED -> { val modified = QuickAppsSetups.isModified(preferences); setups.map { setup ->
            val asking = deleteAsk == setup.id
            LookChoice(
                key = "setup-${setup.id}",
                label = if (asking) "Delete ${setup.name}?" else if (setup.id == activeSetup && modified) "${setup.name} · changed" else setup.name,
                chosen = setup.id == activeSetup,
                onPick = { if (asking) deleteSetup(setup.id) else switchSetup(setup.id) },
                onLongPress = { deleteAsk = if (setups.size > 1) setup.id else null },
                asking = asking,
            )
        } }
        QaLookTab.INTERIOR -> QuickAppsInterior.entries.map { option ->
            LookChoice("interior-${option.storageValue}", option.displayName, option == interior, onPick = {
                preferences.edit().putString(KEY_QUICK_APPS_INTERIOR, option.storageValue).apply()
                onLookPicked()
            })
        }
        QaLookTab.GLASS -> {
            val now = QuickAppsLookPreferences.glass(preferences)
            QuickAppsGlass.Preset.entries.map { preset ->
                LookChoice("glass-${preset.storageValue}", preset.displayName, preset.glass.normalized() == now, onPick = {
                    QuickAppsLookPreferences.saveGlassPreset(preferences, preset)
                    onLookPicked()
                })
            }
        }
        QaLookTab.BACKGROUND -> {
            val now = QuickAppsLookPreferences.backdrop(preferences)
            fun pick(backdrop: QuickAppsBackdrop, style: DimStyle?) {
                QuickAppsLookPreferences.saveBackdrop(preferences, now.copy(backdrop = backdrop))
                style?.let { QuickAppsLookPreferences.saveDimStyle(preferences, it) }
                onLookPicked()
            }
            listOf(
                LookChoice("bg-sharp", QuickAppsBackdrop.SHARP.displayName, now.backdrop == QuickAppsBackdrop.SHARP, onPick = { pick(QuickAppsBackdrop.SHARP, null) }),
                LookChoice("bg-blur", QuickAppsBackdrop.BLUR.displayName, now.backdrop == QuickAppsBackdrop.BLUR, onPick = { pick(QuickAppsBackdrop.BLUR, null) }),
            ) + DimStyle.choices.map { style ->
                LookChoice("bg-dim-${style.storageValue}", "Dim · ${style.displayName}", now.backdrop == QuickAppsBackdrop.DIM && now.dimStyle == style, onPick = {
                    pick(QuickAppsBackdrop.DIM, style)
                })
            }
        }
        QaLookTab.DOTS -> {
            // The dots under the card, this panel's own; not part of a setup.
            val items = dotItems(setups, Color(0xFF8A7CFF))
                .let { if (it.size >= 2) it else it + DotItem(-1, "Next", Color(0xFF7FD3FF), Color(0xFF1E2A3C)) }
            SetupDotStyle.entries.map { style ->
                LookChoice(
                    "dots-${style.storageValue}", style.displayName, style == dotStyle,
                    onPick = {
                        SetupDotStyle.choose(preferences, SetupDotStyle.QUICK_APPS, style)
                        dotStyle = style
                        lookStripVersion++
                    },
                    preview = { DotStylePreview(style, items, activeSetup) },
                )
            }
        }
        QaLookTab.EFFECTS -> QuickAppsAlive.Preset.entries.map { preset ->
            LookChoice("effects-${preset.storageValue}", preset.displayName, preset.alive == alive, onPick = {
                QuickAppsAlivePreferences.save(preferences, preset.alive)
                onLookPicked()
            })
        }
    }

    private fun openLookStrip() {
        refreshSetups()
        lookStripStart = activeSetup to QuickAppsSetups.snapshot(preferences)
        lookStripTab = QaLookTab.SAVED
        deleteAsk = null
        // The panel shows as it is while the strip is open: no remove badges or dragging.
        editing = false
        clearDrag()
        lookStripOpen = true
        mainHandler.removeCallbacks(dismissForInactivity)
        followWindow()
        Log.i(QA_SETUPS_TAG, "Look strip open: ${setups.size} setups, active ${setups.firstOrNull { it.id == activeSetup }?.name}")
    }

    /** Done: the panel keeps what it wears; a saved setup changes only on Update or Save as new. */
    private fun closeLookStrip() {
        refreshSetups()
        Log.i(QA_SETUPS_TAG, "Look strip done: active ${setups.firstOrNull { it.id == activeSetup }?.name}")
        finishEditing()
    }

    private fun switchSetup(id: Long) {
        deleteAsk = null
        if (id == activeSetup) return
        if (!QuickAppsSetups.wear(preferences, id)) return
        refreshSetups()
        Log.i(QA_SETUPS_TAG, "Switched to ${setups.firstOrNull { it.id == id }?.name}")
        onLookPicked()
    }

    /** Update: what the panel wears now goes into the setup it is on. */
    private fun updateSetup() {
        deleteAsk = null
        QuickAppsSetups.updateActive(preferences)
        refreshSetups()
        lookStripStart = activeSetup to QuickAppsSetups.snapshot(preferences)
        lookStripVersion++
        val name = setups.firstOrNull { it.id == activeSetup }?.name
        Log.i(QA_SETUPS_TAG, "Updated $name")
    }

    /** The saved setup [dir] steps from the one worn (1 next, -1 before), or null at an end. */
    private fun setupBeside(dir: Int): Long? {
        val ids = setups.map { it.id }
        val at = ids.indexOf(activeSetup)
        if (at < 0) return null
        return ids.getOrNull(at + dir)
    }

    private fun switchSetupFromDots(id: Long) {
        if (id == activeSetup) return
        panelView?.panelTapHaptic(tapHapticPercent)
        switchSetup(id)
        scheduleInactivityDismissal()
    }

    private fun saveNewSetup() {
        deleteAsk = null
        val setup = QuickAppsSetups.saveNew(preferences) ?: return
        refreshSetups()
        scheduleSwatch()
        lookStripTab = QaLookTab.SAVED
        lookStripStart = setup.id to setup.values
        lookStripVersion++
        Log.i(QA_SETUPS_TAG, "Saved as new: ${setup.name}")
    }

    private fun deleteSetup(id: Long) {
        val name = setups.firstOrNull { it.id == id }?.name
        deleteAsk = null
        if (setups.size <= 1 || setups.none { it.id == id }) return
        val lookChanged = QuickAppsSetups.delete(preferences, id)
        refreshSetups()
        if (lookChanged) onLookPicked()
        // Undo never brings back a setup that is gone: it starts again from here.
        if (lookStripStart?.first == id) lookStripStart = activeSetup to QuickAppsSetups.snapshot(preferences)
        lookStripVersion++
        Log.i(QA_SETUPS_TAG, "Deleted $name")
    }

    private fun undoLookStrip() {
        val (id, values) = lookStripStart ?: return
        QuickAppsSetups.restore(preferences, values)
        preferences.edit().putLong(QuickAppsSetups.KEY_ACTIVE, id).apply()
        refreshSetups()
        Log.i(QA_SETUPS_TAG, "Undo in the look strip")
        onLookPicked()
    }

    private fun lookStripChanged(): Boolean {
        val (id, values) = lookStripStart ?: return false
        return id != activeSetup || values != QuickAppsSetups.snapshot(preferences)
    }

    private fun refreshSetups() {
        setups = QuickAppsSetups.ensure(preferences)
        activeSetup = QuickAppsSetups.active(preferences)
    }

    private fun onLookPicked() {
        deleteAsk = null
        lookStripVersion++
        restyleLive()
        scheduleSwatch()
    }

    /**
     * Wears what is stored now while the panel stays open, the way an opening reads it: the
     * interior, glass, background and card effects. The frost is placed anew for the new look.
     */
    private fun restyleLive() {
        val scrim = scrimView ?: return
        val settings = GestureControlPreferences.read(preferences)
        iconScale = settings.quickAppsIconPercent / 100f
        applyLook(settings, scrim, opening = false)
        if (frostTracking) cutFrost()
        followWindow()
        Log.i(
            QA_SETUPS_TAG,
            "Applied: interior ${interior.storageValue}, glass ${QuickAppsLookPreferences.glassPreset(preferences)?.storageValue ?: "own"}, " +
                "background ${settings.quickAppsBackdrop.backdrop.storageValue}/${settings.quickAppsBackdrop.dimStyle.storageValue}",
        )
    }

    private var followFrames = 0
    private var following = false
    private val windowFollow = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!showing) {
                following = false
                return
            }
            // The panel learns where the window server put it only at its next relayout: asked
            // again, unchanged, it catches up (Quick Controls read 108 px off without it).
            panelView?.let { panel ->
                if (followFrames % QA_FOLLOW_RELAYOUT_EVERY == 0) {
                    (panel.layoutParams as? WindowManager.LayoutParams)?.let { params ->
                        runCatching { windowManager.updateViewLayout(panel, params) }
                    }
                }
            }
            // The frost is placed once round the open card: one that no longer covers it goes,
            // and is placed again on the next follow.
            if (frostTracking && !frostCutting && !frostStillCoversCard()) cutFrost()
            restyleTick++
            if (--followFrames > 0) {
                Choreographer.getInstance().postFrameCallback(this)
            } else {
                following = false
            }
        }
    }

    /** The look or the window changed while open: the dim, body and frost follow for a moment. */
    private fun followWindow() {
        followFrames = QA_FOLLOW_FRAMES
        if (!following) {
            following = true
            Choreographer.getInstance().postFrameCallback(windowFollow)
        }
    }

    private val swatchExecutor by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "GestureSetupSwatch").apply { isDaemon = true } }
    }
    private val readSwatch = Runnable { readActiveSwatch() }

    /** The active setup's colours are read off the screen once its look has drawn. */
    private fun scheduleSwatch(delayMillis: Long = QA_SWATCH_DELAY_MILLIS) {
        mainHandler.removeCallbacks(readSwatch)
        mainHandler.postDelayed(readSwatch, delayMillis)
    }

    private fun readActiveSwatch() {
        if (!showing || motion.exiting) return
        val panel = panelView ?: return
        val card = cardGlassCoordinates?.takeIf { it.isAttached } ?: return
        val bounds = card.boundsInWindow()
        val origin = IntArray(2).also(panel::getLocationOnScreen)
        val inset = dp(4)
        val rect = android.graphics.Rect(
            origin[0] + bounds.left.roundToInt() + inset,
            origin[1] + bounds.top.roundToInt() + inset,
            origin[0] + bounds.right.roundToInt() - inset,
            origin[1] + bounds.bottom.roundToInt() - inset,
        )
        val id = activeSetup
        PanelSwatch.read(listOfNotNull(scrimView, panel), rect, swatchExecutor, ringPx = dp(QA_SWATCH_RING_DP), litFromBody = true) { lit, body ->
            mainHandler.post {
                if (id != activeSetup) return@post
                if (!QuickAppsSetups.noteSwatch(preferences, id, lit, body)) return@post
                refreshSetups()
                Log.i(QA_SETUPS_TAG, "Colours of ${setups.firstOrNull { it.id == id }?.name}: lit #%06X, body #%06X".format(lit and 0xFFFFFF, body and 0xFFFFFF))
            }
        }
    }


    /** The card effects and interior: composition state only, so the hidden panel can take them. */
    private fun applySurface(settings: GestureControlSettings) {
        alive = settings.quickAppsAlive
        interior = settings.quickAppsInterior
        rowsSetting = settings.quickAppsRowsPerPage
        folderTapOpensApp = settings.quickAppsFolderTapOpensApp
        surfaceAlive = alive.forInterior(interior)
    }

    /**
     * Applies the Glass and Background chosen in Settings for this opening. The background blur
     * covers exactly what the dim layer covers (below the status bar), never more: on ColorOS an
     * overlay reaching 95% of the screen gets Accessibility turned off.
     */
    private fun applyLook(settings: GestureControlSettings, scrim: View, opening: Boolean = true) {
        glass = settings.quickAppsGlass
        applySurface(settings)
        frost?.maxBlurDp = glass.frostBlurDp
        val backdrop = settings.quickAppsBackdrop
        val blur = backdropBlur?.takeIf { backdrop.blurDp > 0f && it.available }
        backdropBlurOn = blur != null
        // One picture across the dim layer and the status-bar strip, around the card.
        val look = backdrop.dimLook(blurOn = blur != null)
        // The same colour as the card's rim and buttons: the app's when panels glow with the app.
        val themeColour = panelColour(context, preferences)
        val screen = screenSizePx()
        listOfNotNull(scrimView, statusStripView).forEach { dim ->
            dim.look = look
            dim.themeColour = themeColour
            dim.fromRight = !openedFromLeft
            dim.cardShadow = if (interior.ownsOutline) 0f else alive.depth
            dim.cardColourShadow = if (interior.ownsOutline) 0f else alive.colourShadow
            dim.card = null
            dim.setScreenSize(screen.first, screen.second)
            dim.invalidate()
        }
        val material = interior.material
        scrimView?.material = materialStage.takeIf { material != null }
        if (material != null) {
            val power = context.getSystemService(android.os.PowerManager::class.java)
            materialStage.moving = motion.animationsEnabled
            materialStage.saving = power?.isPowerSaveMode == true
            materialStage.frame.unit = MATERIAL_UNIT_DP * context.resources.displayMetrics.density
            materialStage.frame.pinX = if (openedFromLeft) 0f else screen.first.toFloat()
            materialStage.begin(
                material,
                panelTone(Color(themeColour), 0xFF485839).toArgb(),
                fromLeft = openedFromLeft,
                thumbFraction = placement.originFractionY,
            )
            materialStage.tune(MaterialTuning.values(preferences, material))
            Log.i("GestureQuickMaterial", "Quick Apps wears ${material.name}")
            materialStage.beforeDraw = ::placeMaterialNow
            if (materialStage.moving && !materialTicking) {
                materialTicking = true
                Choreographer.getInstance().postFrameCallback(materialTick)
            }
        } else {
            materialStage.end()
        }
        // One picture of the screen serves both: Android refuses a second capture this soon.
        releaseMaterialBackdrop()
        // The dim's picture is taken only as the panel opens: taken while it is open, it would
        // hold the panel itself. A restyle keeps the picture it has.
        if (opening) releaseDimPicture()
        requestBackdrops(
            forMaterial = material?.usesBackdrop == true,
            forDim = opening && look.style.usesPicture,
            overHome = interior.overHome,
            hueTurn = interior.homeHueTurn,
            locked = !interior.followsWallpaper,
            opening = opening,
        )
        if (blur != null) {
            blur.maxBlurDp = backdrop.blurDp
            val origin = IntArray(2).also(scrim::getLocationOnScreen)
            // Over the status bar too, except on ColorOS, where no window may cover 95% of the screen.
            val top = if (isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)) origin[1] else 0
            blur.place(android.graphics.Rect(origin[0], top, origin[0] + scrim.width, origin[1] + scrim.height))
        }
        backdropBlur?.setLevel(0f)
    }

    private fun screenSizePx(): Pair<Int, Int> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        windowManager.currentWindowMetrics.bounds.let { it.width() to it.height() }
    } else {
        @Suppress("DEPRECATION")
        context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
    }

    /**
     * The part of the card the reveal shows at [progress], on screen, inset a little so the rim
     * covers the frost's edge. At 1 (open, no bounce) it is the card's own rectangle.
     */
    /** How the card is pressed in right now as it lands (Jelly landing, see [revealScales]). */
    private fun jellySquash(): Float =
        if (motion.exiting || motion.scrubbing) 0f else AliveMotion.jellySquash(openSeconds, alive.jelly)

    /**
     * The card's squash for the frost to follow, per axis: the narrowest width and the lowest
     * height the jelly gives the card a few frames either side of now. The frost window lands a
     * few frames after it is moved; following the card exactly left a blurred strip outside the
     * card's edge as it sprang back in (2026-10-07). Kept inside, the thin edge it misses gets
     * the solid tint like any part of the card the frost doesn't cover.
     */
    private fun frostSquash(): Pair<Float, Float> {
        if (motion.exiting || motion.scrubbing || alive.jelly <= 0f) return 0f to 0f
        val samples = (-FROST_LAG_STEPS..FROST_LAG_STEPS).map { step ->
            AliveMotion.jellySquash(openSeconds + step * FROST_LAG_STEP_SECONDS, alive.jelly)
        }
        // A negative squash narrows the card and a positive one lowers it.
        return samples.min() to samples.max()
    }

    /** [forFrost]: inside the jelly's squash a few frames either side, for windows that lag the card. */
    private fun visibleCardScreenRect(progress: Float, forFrost: Boolean = false): android.graphics.RectF? {
        val layer = cardCoordinates?.takeIf { it.isAttached } ?: return null
        val glass = cardGlassCoordinates?.takeIf { it.isAttached } ?: return null
        val box = panelBounds ?: return null
        val panel = panelView ?: return null
        val density = context.resources.displayMetrics.density
        val layerSize = Size(layer.size.width.toFloat(), layer.size.height.toFloat())
        // Both inside the reveal's layer, so this is the card's place before the reveal's scale.
        val offset = layer.localPositionOf(glass, Offset.Zero)
        val inset = FROST_INSET_DP * density
        var card = Rect(
            offset.x + inset,
            offset.y + inset,
            offset.x + glass.size.width - inset,
            offset.y + glass.size.height - inset,
        )
        // A sculpted folder's shape is shorter than the held card: the dim lights the shape, so
        // Spotlight doesn't leave the home screen bright in the empty card below it.
        val fit = outlineFitBottom
        if (!fit.isNaN() && offset.y + fit < card.bottom) card = card.copy(bottom = offset.y + fit)
        val settled = progress.coerceIn(0f, 1f)
        if (settled < 1f && !interior.ownsOutline) {
            card = card.intersect(
                revealClipRect(layerSize, settled, placement.growOriginX, placement.originFractionY, density),
            )
            if (card.width <= 0f || card.height <= 0f) return null
        }
        val scales = if (interior.ownsOutline) {
            outlineRevealScales(progress, placement.growOriginX, placement.originFractionY,
                layerSize, density, jellySquash())
        } else if (forFrost) {
            val (widthSquash, heightSquash) = frostSquash()
            revealScales(progress, placement.growOriginX, density, widthSquash)
                .copy(scaleY = revealScales(progress, placement.growOriginX, density, heightSquash).scaleY)
        } else {
            revealScales(progress, placement.growOriginX, density, jellySquash())
        }
        val origin = Offset(placement.growOriginX * layerSize.width, placement.originFractionY * layerSize.height)
        fun onScreen(point: Offset) =
            origin + Offset((point.x - origin.x) * scales.scaleX, (point.y - origin.y) * scales.scaleY) +
                Offset(scales.shiftX, 0f)
        val windowOrigin = IntArray(2).also(panel::getLocationOnScreen)
        val dx = windowOrigin[0] + box.left
        val dy = windowOrigin[1] + box.top
        val topLeft = onScreen(card.topLeft)
        val bottomRight = onScreen(card.bottomRight)
        return android.graphics.RectF(topLeft.x + dx, topLeft.y + dy, bottomRight.x + dx, bottomRight.y + dy)
    }

    /** The material's body takes the card's place on screen for this frame of the reveal. */
    private fun followCardWithMaterial(progress: Float) {
        // The rectangle is the card less the frost's 1 dp inset, which a body this size can ignore.
        val card = visibleCardScreenRect(progress.coerceAtLeast(0.02f)) ?: return
        val open = visibleCardScreenRect(1f) ?: return
        // Eased only once the reveal's spring has come to rest (a folder then changes the card's
        // size). The spring overshoots: easing from the moment it first passed 1 left the body
        // behind the card's bounce, and keys and seats slid under their icons for half a second.
        materialStage.place(card, open.width(), open.height(), settle = progress == 1f && !motion.exiting)
        materialStage.frame.thumbFraction = placement.originFractionY
        syncMaterialGrid()
        if (materialStage.moving && !materialTicking && showing) {
            materialTicking = true
            Choreographer.getInstance().postFrameCallback(materialTick)
        }
    }

    /**
     * As the dim layer draws: the body takes the card's place for this very frame. Placed only
     * when the reveal's value was collected, it drew a frame behind the card, and everything
     * shaped round the icons trailed them while the card grew.
     */
    private fun placeMaterialNow() {
        if (!showing) return
        followCardWithMaterial(revealNow?.invoke() ?: return)
    }

    /**
     * Asks for a picture of what is behind the panel. It arrives a few frames into the opening
     * (the capture, then a blurred copy made off the main thread) and the body eases to it.
     */
    private fun requestBackdrops(forMaterial: Boolean, forDim: Boolean, overHome: Boolean = false, opening: Boolean = true, hueTurn: Float = 0f, locked: Boolean = false) {
        if (!forMaterial && !forDim) return
        val generation = ++backdropGeneration
        val askedAt = android.os.SystemClock.uptimeMillis()
        // Glass over Home: the kept picture of Home at once, whatever app is in front. On Home
        // itself a fresh one is taken as well as the panel opens (never with the panel open: it
        // would hold the panel) and takes its place. With none kept yet the app in front shows.
        var forMaterial = forMaterial
        val home = if (forMaterial && overHome) homeBackdrop?.invoke(locked) else null
        if (home != null) {
            backdropExecutor.execute {
                val turned = hueTurned(home.bitmap, hueTurn)
                val picture = runCatching { MaterialBackdropPicture.make(turned, home.bounds, halved = true) }.getOrNull()
                if (picture == null) turned.recycle()
                mainHandler.post {
                    // A fresh picture that got here first stays.
                    if (picture != null && generation == backdropGeneration && materialStage.active && backdropPicture == null) {
                        backdropPicture = picture
                        materialStage.frame.backdrop = picture.backdrop
                        syncActionsBackdropPicture()
                        scrimView?.invalidate()
                    } else {
                        picture?.recycle()
                    }
                }
            }
            forMaterial = home.alsoCapture && opening
            Log.i("GestureHomeGlass", "Quick Apps looks through the ${if (locked) "locked" else "kept"} Home picture" + if (forMaterial) ", a fresh one on its way" else "")
            if (!forMaterial && !forDim) return
        } else if (forMaterial && overHome) {
            Log.w("GestureHomeGlass", "No Home picture kept yet: Quick Apps shows what is in front")
        }
        if (forDim) listOfNotNull(scrimView, statusStripView).forEach { it.expectPicture() }
        captureBackdrop { capture, bounds ->
            if (capture == null || bounds == null || bounds.isEmpty || generation != backdropGeneration) {
                capture?.recycle()
                if (forDim && generation == backdropGeneration) {
                    listOfNotNull(scrimView, statusStripView).forEach { it.pictureUnavailable() }
                    Log.w(QUICK_APPS_PERFORMANCE_TAG, "No picture of the screen for the dim style: a plain dim stands in")
                }
                return@captureBackdrop
            }
            backdropExecutor.execute {
                // The dim's picture copies the capture; the material's keeps it.
                val dimShot = if (forDim) {
                    runCatching { DimPicture.make(capture, bounds) }
                        .onFailure { Log.w(QUICK_APPS_PERFORMANCE_TAG, "Could not prepare the dim's picture", it) }
                        .getOrNull()
                } else null
                // A glass over Home in other colours turns the fresh picture as it turns the kept one.
                val capture = if (forMaterial && overHome) hueTurned(capture, hueTurn) else capture
                val picture = if (forMaterial) {
                    runCatching { MaterialBackdropPicture.make(capture, bounds) }
                        .onFailure { Log.w(QUICK_APPS_PERFORMANCE_TAG, "Could not prepare the material's backdrop", it) }
                        .getOrNull()
                } else null
                if (picture == null) capture.recycle()
                mainHandler.post {
                    if (generation != backdropGeneration) {
                        picture?.recycle()
                        dimShot?.recycle()
                        return@post
                    }
                    if (picture != null && materialStage.active) {
                        // The kept Home picture it replaces may still be in a frame being drawn: let go of it a moment later.
                        backdropPicture?.let { old -> mainHandler.postDelayed({ old.recycle() }, 600L) }
                        backdropPicture = picture
                        materialStage.frame.backdrop = picture.backdrop
                        syncActionsBackdropPicture()
                    } else {
                        picture?.recycle()
                    }
                    if (forDim && dimShot == null) listOfNotNull(scrimView, statusStripView).forEach { it.pictureUnavailable() }
                    if (dimShot != null) {
                        android.util.Log.i(QUICK_APPS_PERFORMANCE_TAG, "Dim picture ready ${android.os.SystemClock.uptimeMillis() - askedAt} ms after asking")
                        dimPicture = dimShot
                        syncActionsBackdropPicture()
                        listOfNotNull(scrimView, statusStripView).forEach { it.showPicture(dimShot) }
                    }
                    scrimView?.invalidate()
                }
            }
        }
    }

    /**
     * [bitmap] with every colour turned [degrees] round the wheel at the same brightness (the usual
     * hue-rotation matrix), as a new picture; [bitmap] is recycled. At 0, or if it cannot be made, [bitmap] itself.
     */
    private fun hueTurned(bitmap: android.graphics.Bitmap, degrees: Float): android.graphics.Bitmap {
        if (degrees == 0f) return bitmap
        return runCatching {
            val source = if (bitmap.config == android.graphics.Bitmap.Config.HARDWARE) bitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else bitmap
            val out = android.graphics.Bitmap.createBitmap(source.width, source.height, android.graphics.Bitmap.Config.ARGB_8888)
            val radians = Math.toRadians(degrees.toDouble())
            val c = kotlin.math.cos(radians).toFloat()
            val s = kotlin.math.sin(radians).toFloat()
            val r = 0.213f; val g = 0.715f; val b = 0.072f
            val matrix = android.graphics.ColorMatrix(
                floatArrayOf(
                    r + c * (1 - r) - s * r, g - c * g - s * g, b - c * b + s * (1 - b), 0f, 0f,
                    r - c * r + s * 0.143f, g + c * (1 - g) + s * 0.140f, b - c * b - s * 0.283f, 0f, 0f,
                    r - c * r - s * (1 - r), g - c * g + s * g, b + c * (1 - b) + s * b, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            android.graphics.Canvas(out).drawBitmap(source, 0f, 0f, android.graphics.Paint().apply { colorFilter = android.graphics.ColorMatrixColorFilter(matrix) })
            if (source !== bitmap) source.recycle()
            bitmap.recycle()
            out
        }.getOrElse { bitmap }
    }

    private fun syncActionsBackdropPicture() {
        actionsBackdrop.backdropPicture = (backdropPicture?.softBitmap ?: dimPicture?.actionBackdropBitmap)
            ?.takeIf { !it.isRecycled }
    }

    private fun releaseDimPicture() {
        listOfNotNull(scrimView, statusStripView).forEach { it.showPicture(null) }
        val releasing = dimPicture?.actionBackdropBitmap
        if (releasing != null && actionsBackdrop.backdropPicture === releasing) {
            actionsBackdrop.backdropPicture = backdropPicture?.softBitmap?.takeIf { !it.isRecycled }
        }
        dimPicture?.recycle()
        dimPicture = null
    }

    private fun releaseMaterialBackdrop() {
        backdropGeneration += 1
        materialStage.frame.backdrop = null
        materialStage.frame.backdropLevel = 0f
        val releasing = backdropPicture?.softBitmap
        if (releasing != null && actionsBackdrop.backdropPicture === releasing) {
            actionsBackdrop.backdropPicture = dimPicture?.actionBackdropBitmap?.takeIf { !it.isRecycled }
        }
        actionsBackdrop.opticalEffect = null
        backdropPicture?.recycle()
        backdropPicture = null
    }

    /** A touch on the card, for a material to ripple from or keep as a trail. */
    private fun materialTouch(position: Offset, landed: Boolean) {
        if (!materialStage.active) return
        val layer = cardCoordinates?.takeIf { it.isAttached } ?: return
        val glass = cardGlassCoordinates?.takeIf { it.isAttached } ?: return
        val local = glass.localPositionOf(layer, position)
        val unit = materialStage.frame.unit
        val x = (local.x - glass.size.width / 2f) / unit
        val y = (local.y - glass.size.height / 2f) / unit
        if (landed) materialStage.touchDown(x, y) else materialStage.touchMove(x, y)
    }

    /** Where the frost lies in the card's own drawing space at reveal [progress]. */
    private fun frostInCard(progress: Float): Rect? {
        val shown = frostShown ?: return null
        val region = android.graphics.RectF(shown)
        frostShownBefore?.let { before -> if (!region.intersect(before)) return null }
        val layer = cardCoordinates?.takeIf { it.isAttached } ?: return null
        val glass = cardGlassCoordinates?.takeIf { it.isAttached } ?: return null
        val box = panelBounds ?: return null
        val panel = panelView ?: return null
        val density = context.resources.displayMetrics.density
        val offset = layer.localPositionOf(glass, Offset.Zero)
        val scales = revealScales(progress, placement.growOriginX, density, jellySquash())
        val origin = Offset(
            placement.growOriginX * layer.size.width,
            placement.originFractionY * layer.size.height,
        )
        val windowOrigin = IntArray(2).also(panel::getLocationOnScreen)
        val dx = windowOrigin[0] + box.left
        val dy = windowOrigin[1] + box.top
        // Undo the reveal's scale about its origin and its shift: which part of the card is drawn
        // over the frost right now.
        fun inCard(x: Float, y: Float): Offset {
            val point = Offset(x - dx, y - dy) - Offset(scales.shiftX, 0f) - origin
            return origin + Offset(point.x / scales.scaleX, point.y / scales.scaleY) - offset
        }
        return Rect(inCard(region.left, region.top), inCard(region.right, region.bottom))
    }

    /**
     * Starts, moves or stops the card's frost for this frame. On the first frame of an opening its
     * window is placed around the open card (with room for the bounce and the slide out of the
     * edge); from then on only its blur region moves, frame by frame, with the card.
     */
    private fun updateFrost(inputs: FrostInputs) {
        lastRevealProgress = inputs.progress
        val frost = frost ?: return
        if (frostFadingOut || frostCutting || closeAfterFrost) return
        val wanted = !interior.fullSurface &&
            glass.frostPercent > 0 && frost.available && open && inputs.progress > 0f &&
            !inputs.exiting && !inputs.scrubbing && !inputs.covered && !inputs.paused
        if (!wanted) {
            if (frostTracking) cutFrost()
            return
        }
        if (!frostTracking) {
            val openRect = visibleCardScreenRect(1f) ?: return
            val margin = FROST_TRACK_MARGIN_DP * context.resources.displayMetrics.density
            frostTracking = true
            frostedSize = cardGlassCoordinates?.size
            frost.setLevel(0f)
            frost.place(
                android.graphics.Rect(
                    (openRect.left - margin).roundToInt(),
                    (openRect.top - margin).roundToInt(),
                    (openRect.right + margin).roundToInt(),
                    (openRect.bottom + margin).roundToInt(),
                ),
            )
            followCard(inputs.progress)
            // The window's move reaches the screen a frame or two after it is asked for; the blur
            // waits for it, while the card is still a small pill.
            val choreographer = Choreographer.getInstance()
            choreographer.postFrameCallback {
                choreographer.postFrameCallback {
                    if (!frostTracking || frostCutting || !showing) return@postFrameCallback
                    followCard(lastRevealProgress)
                    frost.setLevel(1f)
                    frostOn = true
                }
            }
            return
        }
        followCard(inputs.progress)
    }

    /** True while the open card still lies inside the frost window's place. */
    private fun frostStillCoversCard(): Boolean {
        val placed = frost?.placedBounds ?: return false
        val card = visibleCardScreenRect(1f) ?: return false
        return android.graphics.RectF(placed).contains(card)
    }

    /**
     * Follows the card now and on the next two frames (the frost lands a frame behind), with the
     * top-up redrawn each time, for a card that changed size after the opening's frames.
     */
    private fun followCardForFrames() {
        followCard(lastRevealProgress)
        frostFollowTick++
        val choreographer = Choreographer.getInstance()
        choreographer.postFrameCallback {
            if (!frostTracking || frostCutting) return@postFrameCallback
            followCard(lastRevealProgress)
            frostFollowTick++
            choreographer.postFrameCallback {
                if (!frostTracking || frostCutting) return@postFrameCallback
                followCard(lastRevealProgress)
                frostFollowTick++
            }
        }
    }

    private fun followCard(progress: Float) {
        val frost = frost ?: return
        val visible = visibleCardScreenRect(progress, forFrost = true)
        frostShownBefore = frostShown
        frostShown = visible
        val placed = frost.placedBounds
        frost.follow(
            visible ?: android.graphics.RectF(
                placed.left.toFloat(),
                placed.top.toFloat(),
                placed.left.toFloat(),
                placed.top.toFloat(),
            ),
        )
    }

    /**
     * Takes the frost away in the safe order: the card's fill turns solid first, and the frost
     * window goes two frames later, once that solid card is on screen. The two are separate
     * windows, so cutting both at once let one frame through with the card see-through. [then]
     * runs after the frost is gone (the close starts then).
     */
    private fun cutFrost(then: (() -> Unit)? = null) {
        if (then != null) afterFrostCut += then
        frostTracking = false
        if (frostCutting) return
        if (!frostOn) {
            frost?.setLevel(0f)
            runAfterFrostCut()
            return
        }
        frostOn = false
        frostCutting = true
        val choreographer = Choreographer.getInstance()
        choreographer.postFrameCallback {
            choreographer.postFrameCallback {
                if (!frostCutting) return@postFrameCallback
                frostCutting = false
                frost?.setLevel(0f)
                runAfterFrostCut()
            }
        }
    }

    private fun runAfterFrostCut() {
        val pending = afterFrostCut.toList()
        afterFrostCut.clear()
        pending.forEach { it() }
    }

    /** Room the edit bar still needs below the card, kept free while it is (partly) folded away. */
    private fun editBarReservePx(): Int = (dp(EDIT_BAR_SLOT_DP) - editBarHeightPx).coerceAtLeast(0)

    private fun beginDrag(key: String, grab: Offset, items: List<OverlayQuickItem>): Boolean {
        if (!editing || items.none { it.stableKey == key }) return false
        dragRefs = items.associate { it.stableKey to it.ref }
        dragOrder = items.map(OverlayQuickItem::ref)
        dragGrab = grab
        dropFolderKey = null
        dragKey = key
        panelView?.panelTapHaptic(tapHapticPercent)
        return true
    }

    /** Makes room where the dragged tile is held, or marks the folder it would drop into. */
    private fun updateDragHover() {
        val state = gridState ?: return
        val key = dragKey ?: return
        val order = dragOrder ?: return
        val dragged = dragRefs[key] ?: return
        val point = dragPoint
        if (!point.isSpecified) return
        val target = state.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key != key && it.contains(point) }
        val targetKey = target?.key as? String
        val targetRef = targetKey?.let(dragRefs::get)
        if (target == null || targetRef == null) {
            setDropFolder(null)
            setPendingReorder(null, 0L)
            return
        }
        val takesDrop = targetRef.kind == QuickAppItemKind.FOLDER && dragged.kind != QuickAppItemKind.FOLDER
        if (takesDrop) {
            // Over the middle of a folder it drops in.
            val reach = FOLDER_DROP_REACH_DP * context.resources.displayMetrics.density
            val centerX = target.offset.x + target.size.width / 2f
            val centerY = target.offset.y + target.size.height / 2f
            if (abs(point.x - centerX) <= reach && abs(point.y - centerY) <= reach) {
                setDropFolder(targetKey)
                setPendingReorder(null, 0L)
                return
            }
        }
        setDropFolder(null)
        // Tiles make room only once the finger rests over them, so passing over a folder's edge
        // on the way to its middle doesn't push the folder away first.
        setPendingReorder(targetRef, if (takesDrop) FOLDER_EDGE_DWELL_MILLIS else REORDER_DWELL_MILLIS)
    }

    private var pendingReorder: QuickAppItemRef? = null
    private val applyPendingReorder = Runnable {
        val target = pendingReorder ?: return@Runnable
        pendingReorder = null
        val state = gridState ?: return@Runnable
        val key = dragKey ?: return@Runnable
        val order = dragOrder ?: return@Runnable
        val dragged = dragRefs[key] ?: return@Runnable
        // Still over that tile now that the grid has settled?
        val targetKey = dragRefs.entries.firstOrNull { it.value == target }?.key
        val over = state.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == targetKey }
            ?.contains(dragPoint) == true
        if (!over) return@Runnable
        val from = order.indexOf(dragged)
        val to = order.indexOf(target)
        if (from < 0 || to < 0 || from == to) return@Runnable
        dragOrder = order.toMutableList().apply {
            removeAt(from)
            add(to, dragged)
        }
        panelView?.panelTapHaptic(tapHapticPercent)
    }

    private fun setPendingReorder(target: QuickAppItemRef?, dwellMillis: Long) {
        if (target == pendingReorder) return
        mainHandler.removeCallbacks(applyPendingReorder)
        pendingReorder = target
        if (target != null) mainHandler.postDelayed(applyPendingReorder, dwellMillis)
    }

    private fun setDropFolder(key: String?) {
        if (key == dropFolderKey) return
        dropFolderKey = key
        if (key != null) panelView?.panelTapHaptic(tapHapticPercent)
    }

    private fun endDrag() {
        val key = dragKey
        val order = dragOrder
        val dropFolder = dropFolderKey?.let(dragRefs::get)
            ?.let { ref -> quickFolders.firstOrNull { it.id == ref.id } }
        val dragged = key?.let(dragRefs::get)
        clearDrag()
        if (dragged == null || order == null) return
        if (dropFolder != null && activeFolderId == null) {
            moveIntoFolder(dragged, dropFolder)
        } else {
            saveDragOrder(order)
        }
    }

    private fun clearDrag() {
        mainHandler.removeCallbacks(applyPendingReorder)
        pendingReorder = null
        dragKey = null
        dragOrder = null
        dropFolderKey = null
        dragPoint = Offset.Unspecified
        dragRefs = emptyMap()
    }

    /** Stores the order a drag left behind, for the main list or the open folder. */
    private fun saveDragOrder(order: List<QuickAppItemRef>) {
        val settings = GestureControlPreferences.read(preferences)
        val folderId = activeFolderId
        if (folderId == null) {
            val stored = GestureControlPreferences.normalizeQuickAppItemOrder(
                itemOrder = settings.quickAppItemOrder,
                packageNames = settings.quickAppPackages,
                shortcutIds = settings.quickAppShortcuts.map(QuickAppShortcut::id),
                folderIds = settings.quickAppFolders.map(QuickAppFolder::id),
            )
            val reordered = GestureControlPreferences.reorderVisibleQuickAppItems(stored, order)
            if (reordered != stored) GestureControlPreferences.saveQuickAppItemOrder(preferences, reordered)
            quickAppItemOrder = reordered
            return
        }
        val storedFolder = settings.quickAppFolders.firstOrNull { it.id == folderId } ?: return
        val stored = GestureControlPreferences.normalizeQuickAppItemOrder(
            itemOrder = storedFolder.itemOrder,
            packageNames = storedFolder.packageNames,
            shortcutIds = storedFolder.shortcuts.map(QuickAppShortcut::id),
        )
        val reordered = GestureControlPreferences.reorderVisibleQuickAppItems(stored, order)
        if (reordered != stored) {
            GestureControlPreferences.saveQuickAppFolderItemOrder(preferences, folderId, reordered)
        }
        quickFolders = quickFolders.map { folder ->
            if (folder.id == folderId) folder.copy(itemOrder = reordered) else folder
        }
    }

    /** Drops a top-level app or shortcut into [folder], with an Undo. */
    private fun moveIntoFolder(ref: QuickAppItemRef, folder: OverlayQuickFolder) {
        val app = quickApps.firstOrNull { ref.kind == QuickAppItemKind.APP && it.packageName == ref.id }
        val shortcut = quickShortcuts.firstOrNull { ref.kind == QuickAppItemKind.SHORTCUT && it.id == ref.id }
        val label = app?.label ?: shortcut?.label ?: return
        var moved = false
        removeWithUndo("$label moved to ${folder.label}") {
            moved = GestureControlPreferences.moveQuickAppItemToFolder(preferences, ref, folder.id)
        }
        if (!moved) {
            reloadQuickApps()
            return
        }
        quickApps = quickApps.filterNot { it == app }
        quickShortcuts = quickShortcuts.filterNot { it == shortcut }
        quickAppItemOrder = quickAppItemOrder - ref
        quickFolders = quickFolders.map { current ->
            if (current.id != folder.id) return@map current
            current.copy(
                apps = if (app != null && current.apps.none { it.packageName == app.packageName }) {
                    current.apps + app
                } else {
                    current.apps
                },
                shortcuts = if (shortcut != null && current.shortcuts.none { it.id == shortcut.id }) {
                    current.shortcuts + shortcut
                } else {
                    current.shortcuts
                },
                itemOrder = if (ref in current.itemOrder) current.itemOrder else current.itemOrder + ref,
            )
        }
    }

    private fun createFolder() {
        dismissRemovalUndo()
        val folder = GestureControlPreferences.createQuickAppFolder(preferences)
        quickFolders = quickFolders + OverlayQuickFolder(
            id = folder.id,
            label = "Folder ${quickFolders.size + 1}",
            apps = emptyList(),
        )
        quickAppItemOrder = quickAppItemOrder +
            QuickAppItemRef(QuickAppItemKind.FOLDER, folder.id)
    }

    /** Makes a change to Quick Apps that Undo can take back; [message] says what happened. */
    private fun removeWithUndo(message: String, remove: () -> Unit) {
        pendingRemovalUndo = removalUndo.recordRemoval(message, remove)
    }

    private fun undoRemoval() {
        if (!removalUndo.undo()) {
            Toast.makeText(context, "Undo is no longer available", Toast.LENGTH_SHORT).show()
        }
        reloadQuickApps()
    }

    private fun dismissRemovalUndo() {
        removalUndo.dismiss()
        pendingRemovalUndo = null
    }

    private fun removeFolder(folderId: String) {
        GestureControlPreferences.removeQuickAppFolder(preferences, folderId)
        if (activeFolderId == folderId) activeFolderId = null
        quickFolders = quickFolders.filterNot { it.id == folderId }
        val removedItem = QuickAppItemRef(QuickAppItemKind.FOLDER, folderId)
        quickAppItemOrder = quickAppItemOrder.filterNot { it == removedItem }
    }

    private fun removeTopLevelApp(packageName: String) {
        val packages = GestureControlPreferences.read(preferences).quickAppPackages
            .filterNot { it == packageName }
        GestureControlPreferences.saveQuickApps(preferences, packages)
        quickApps = quickApps.filterNot { it.packageName == packageName }
        val removedItem = QuickAppItemRef(QuickAppItemKind.APP, packageName)
        quickAppItemOrder = quickAppItemOrder.filterNot { it == removedItem }
    }

    private fun removeTopLevelShortcut(shortcutId: String) {
        val shortcuts = GestureControlPreferences.read(preferences).quickAppShortcuts
            .filterNot { it.id == shortcutId }
        GestureControlPreferences.saveQuickAppShortcuts(preferences, shortcuts)
        quickShortcuts = quickShortcuts.filterNot { it.id == shortcutId }
        val removedItem = QuickAppItemRef(QuickAppItemKind.SHORTCUT, shortcutId)
        quickAppItemOrder = quickAppItemOrder.filterNot { it == removedItem }
    }

    private fun removeAppFromFolder(folderId: String, packageName: String) {
        val folder = GestureControlPreferences.read(preferences).quickAppFolders
            .firstOrNull { it.id == folderId }
            ?: return
        GestureControlPreferences.saveQuickAppFolderPackages(
            preferences,
            folderId,
            folder.packageNames.filterNot { it == packageName },
        )
        quickFolders = quickFolders.map { overlayFolder ->
            if (overlayFolder.id == folderId) {
                overlayFolder.copy(
                    apps = overlayFolder.apps.filterNot { it.packageName == packageName },
                    itemOrder = overlayFolder.itemOrder.filterNot {
                        it == QuickAppItemRef(QuickAppItemKind.APP, packageName)
                    },
                )
            } else {
                overlayFolder
            }
        }
    }

    private fun removeShortcutFromFolder(folderId: String, shortcutId: String) {
        val folder = GestureControlPreferences.read(preferences).quickAppFolders
            .firstOrNull { it.id == folderId }
            ?: return
        GestureControlPreferences.saveQuickAppFolderShortcuts(
            preferences,
            folderId,
            folder.shortcuts.filterNot { it.id == shortcutId },
        )
        quickFolders = quickFolders.map { overlayFolder ->
            if (overlayFolder.id == folderId) {
                overlayFolder.copy(
                    shortcuts = overlayFolder.shortcuts.filterNot { it.id == shortcutId },
                    itemOrder = overlayFolder.itemOrder.filterNot {
                        it == QuickAppItemRef(QuickAppItemKind.SHORTCUT, shortcutId)
                    },
                )
            } else {
                overlayFolder
            }
        }
    }

    private fun reloadQuickApps(): Boolean {
        pendingRemovalUndo = removalUndo.pending()
        val prepared = QuickAppsPreparedContentCache.contentFor(context, preferences)
        quickApps = prepared.content.quickApps
        quickShortcuts = prepared.content.quickShortcuts
        quickFolders = prepared.content.quickFolders
        quickAppItemOrder = prepared.content.itemOrder
        activeFolderId = activeFolderId?.takeIf { folderId ->
            quickFolders.any { it.id == folderId }
        }
        return prepared.cacheHit
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    /**
     * Touches on the dimmed backdrop behave like touches inside the popup: a press pauses the
     * inactivity dismissal and releasing the finger arms it again.
     */
    private fun trackOverlayTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> mainHandler.removeCallbacks(dismissForInactivity)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> scheduleInactivityDismissal()
        }
    }

    private fun scheduleInactivityDismissal() {
        mainHandler.removeCallbacks(dismissForInactivity)
        if (inactivityTimeoutMillis <= 0L) return
        // Never while the look strip is open: picking a look takes as long as it takes.
        if (lookStripOpen) return
        mainHandler.postDelayed(dismissForInactivity, inactivityTimeoutMillis)
    }
}

internal data class OverlayQuickApp(
    val packageName: String,
    val className: String,
    val label: String,
    val icon: ImageBitmap,
    // The icon's own colour, for its glow.
    val glowColour: Int? = null,
    // Where the icon's artwork ends, as a share of its height from the top (Glass floor).
    val artBottom: Float = 1f,
)

internal data class OverlayQuickShortcut(
    val id: String,
    val label: String,
    val intentUri: String,
    val systemShortcutPackage: String?,
    val systemShortcutId: String?,
    val icon: ImageBitmap,
    val glowColour: Int? = null,
    // Where the icon's artwork ends, as a share of its height from the top (Glass floor).
    val artBottom: Float = 1f,
)

internal data class OverlayQuickFolder(
    val id: String,
    val label: String,
    val apps: List<OverlayQuickApp>,
    val shortcuts: List<OverlayQuickShortcut> = emptyList(),
    val itemOrder: List<QuickAppItemRef> = emptyList(),
)

private sealed interface OverlayQuickItem {
    val ref: QuickAppItemRef
    val label: String
    val icon: ImageBitmap?
    val stableKey: String
        get() = "${ref.kind.preferenceValue}:${ref.id}"

    data class App(val app: OverlayQuickApp) : OverlayQuickItem {
        override val ref = QuickAppItemRef(QuickAppItemKind.APP, app.packageName)
        override val label: String = app.label
        override val icon: ImageBitmap = app.icon
    }

    data class Shortcut(val shortcut: OverlayQuickShortcut) : OverlayQuickItem {
        override val ref = QuickAppItemRef(QuickAppItemKind.SHORTCUT, shortcut.id)
        override val label: String = shortcut.label
        override val icon: ImageBitmap = shortcut.icon
    }

    data class Folder(val folder: OverlayQuickFolder) : OverlayQuickItem {
        override val ref = QuickAppItemRef(QuickAppItemKind.FOLDER, folder.id)
        override val label: String = folder.label
        override val icon: ImageBitmap? = null
    }
}

/** An item's main colour, as its tile's glow takes it; a folder has none. */
private fun glowColourOf(item: OverlayQuickItem): Int? = when (item) {
    is OverlayQuickItem.App -> item.app.glowColour
    is OverlayQuickItem.Shortcut -> item.shortcut.glowColour
    is OverlayQuickItem.Folder -> null
}

/** What stands in an item's place, for a body that draws from the icons' pictures ([MaterialIconAtlas]). */
private fun pictureOf(item: OverlayQuickItem): android.graphics.Bitmap? = when (item) {
    is OverlayQuickItem.App -> item.app.icon.asAndroidBitmap()
    is OverlayQuickItem.Shortcut -> item.shortcut.icon.asAndroidBitmap()
    is OverlayQuickItem.Folder -> MaterialIconAtlas.folderPicture(
        orderedQuickItems(
            apps = item.folder.apps,
            shortcuts = item.folder.shortcuts,
            folders = emptyList(),
            itemOrder = item.folder.itemOrder,
        ).mapNotNull { it.icon?.asAndroidBitmap() }.take(4),
    )
}

/**
 * Which of a folder's little icons a touch is on, from where it landed across ([x]) and down ([y])
 * the folder's cell, each 0 to 1: the icons are drawn two to a row, so 0 top left, 1 top right,
 * 2 bottom left, 3 bottom right.
 */
internal fun folderIconPlace(x: Float, y: Float): Int = (if (y >= 0.5f) 2 else 0) + (if (x >= 0.5f) 1 else 0)

private fun orderedQuickItems(
    apps: List<OverlayQuickApp>,
    shortcuts: List<OverlayQuickShortcut>,
    folders: List<OverlayQuickFolder>,
    itemOrder: List<QuickAppItemRef>,
): List<OverlayQuickItem> {
    val appsByPackage = apps.associateBy(OverlayQuickApp::packageName)
    val shortcutsById = shortcuts.associateBy(OverlayQuickShortcut::id)
    val foldersById = folders.associateBy(OverlayQuickFolder::id)
    return itemOrder.mapNotNull { item ->
        when (item.kind) {
            QuickAppItemKind.APP -> appsByPackage[item.id]?.let(OverlayQuickItem::App)
            QuickAppItemKind.SHORTCUT ->
                shortcutsById[item.id]?.let(OverlayQuickItem::Shortcut)
            QuickAppItemKind.FOLDER -> foldersById[item.id]?.let(OverlayQuickItem::Folder)
        }
    }
}

internal data class QuickAppsContentRevision(
    val packageList: String?,
    val shortcuts: String?,
    val folders: String?,
    val itemOrder: String?,
    val iconStyle: QuickAppIconStyle,
    val densityDpi: Int,
    val localeTags: String,
    val nightMode: Int,
)

internal data class QuickAppsPreparedContent(
    val quickApps: List<OverlayQuickApp>,
    val quickShortcuts: List<OverlayQuickShortcut>,
    val quickFolders: List<OverlayQuickFolder>,
    val itemOrder: List<QuickAppItemRef>,
)

internal data class QuickAppsPreparedLookup(
    val content: QuickAppsPreparedContent,
    val cacheHit: Boolean,
)

/**
 * Keeps the expensive PackageManager/icon preparation warm without keeping an overlay window
 * attached. Visible views remain gesture-created and are still removed completely on dismissal.
 */
internal object QuickAppsPreparedContentCache {
    private data class Snapshot(
        val revision: QuickAppsContentRevision,
        val content: QuickAppsPreparedContent,
    )

    private val lock = Any()
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "GestureQuickAppsPrewarm").apply { isDaemon = true }
    }

    @Volatile
    private var snapshot: Snapshot? = null

    @Volatile
    private var warmingRevision: QuickAppsContentRevision? = null

    private var generation = 0L

    fun contentFor(
        context: Context,
        preferences: SharedPreferences,
    ): QuickAppsPreparedLookup {
        val revision = currentRevision(context, preferences)
        snapshot?.takeIf { it.revision == revision }?.let { cached ->
            Log.d(QUICK_APPS_PERFORMANCE_TAG, "Prepared content cache hit")
            return QuickAppsPreparedLookup(cached.content, cacheHit = true)
        }

        val startedAt = SystemClock.elapsedRealtime()
        val content = loadContent(
            context = context.applicationContext,
            settings = GestureControlPreferences.read(preferences),
        )
        synchronized(lock) {
            if (currentRevision(context, preferences) == revision) {
                snapshot = Snapshot(revision, content)
            }
        }
        Log.i(
            QUICK_APPS_PERFORMANCE_TAG,
            "Prepared content synchronously in ${SystemClock.elapsedRealtime() - startedAt}ms",
        )
        return QuickAppsPreparedLookup(content, cacheHit = false)
    }

    fun prewarm(context: Context) {
        val appContext = context.applicationContext
        val preferences = GestureControlPreferences.preferences(appContext)
        val revision = currentRevision(appContext, preferences)
        val scheduledGeneration = synchronized(lock) {
            if (snapshot?.revision == revision || warmingRevision == revision) return
            warmingRevision = revision
            generation
        }
        executor.execute {
            val startedAt = SystemClock.elapsedRealtime()
            val result = runCatching {
                loadContent(
                    context = appContext,
                    settings = GestureControlPreferences.read(preferences),
                )
            }
            synchronized(lock) {
                if (warmingRevision == revision) warmingRevision = null
                if (
                    result.isSuccess &&
                    generation == scheduledGeneration &&
                    currentRevision(appContext, preferences) == revision
                ) {
                    snapshot = Snapshot(revision, result.getOrThrow())
                }
            }
            result.onSuccess {
                Log.i(
                    QUICK_APPS_PERFORMANCE_TAG,
                    "Prewarmed content in ${SystemClock.elapsedRealtime() - startedAt}ms",
                )
            }.onFailure { error ->
                Log.w(QUICK_APPS_PERFORMANCE_TAG, "Could not prewarm Quick Apps", error)
            }
        }
    }

    fun invalidate() {
        synchronized(lock) {
            generation += 1L
            snapshot = null
            warmingRevision = null
        }
    }

    internal fun currentRevision(
        context: Context,
        preferences: SharedPreferences,
    ): QuickAppsContentRevision {
        val configuration = context.resources.configuration
        return QuickAppsContentRevision(
            packageList = preferences.getString(
                GestureControlPreferences.KEY_QUICK_APP_PACKAGES,
                null,
            ),
            shortcuts = preferences.getString(
                GestureControlPreferences.KEY_QUICK_APP_SHORTCUTS,
                null,
            ),
            folders = preferences.getString(
                GestureControlPreferences.KEY_QUICK_APP_FOLDERS,
                null,
            ),
            itemOrder = preferences.getString(
                GestureControlPreferences.KEY_QUICK_APP_ITEM_ORDER,
                null,
            ),
            iconStyle = GestureControlPreferences.read(preferences).quickAppIconStyle,
            densityDpi = configuration.densityDpi,
            localeTags = configuration.locales.toLanguageTags(),
            nightMode = configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK,
        )
    }

    private fun loadContent(
        context: Context,
        settings: GestureControlSettings,
    ): QuickAppsPreparedContent {
        val allPackages = buildList {
            addAll(settings.quickAppPackages)
            settings.quickAppFolders.forEach { folder -> addAll(folder.packageNames) }
        }.distinct()
        val appsByPackage = loadQuickApps(context, allPackages, settings.quickAppIconStyle)
            .associateBy(OverlayQuickApp::packageName)

        val allShortcuts = buildList {
            addAll(settings.quickAppShortcuts)
            settings.quickAppFolders.forEach { folder -> addAll(folder.shortcuts) }
        }.distinct()
        val shortcutsByDefinition = allShortcuts.associateWith { shortcut ->
            loadQuickShortcut(context, shortcut)
        }

        return QuickAppsPreparedContent(
            quickApps = settings.quickAppPackages.mapNotNull(appsByPackage::get),
            quickShortcuts = settings.quickAppShortcuts.mapNotNull(shortcutsByDefinition::get),
            quickFolders = settings.quickAppFolders.mapIndexed { index, folder ->
                OverlayQuickFolder(
                    id = folder.id,
                    label = "Folder ${index + 1}",
                    apps = folder.packageNames.mapNotNull(appsByPackage::get),
                    shortcuts = folder.shortcuts.mapNotNull(shortcutsByDefinition::get),
                    itemOrder = GestureControlPreferences.normalizeQuickAppItemOrder(
                        itemOrder = folder.itemOrder,
                        packageNames = folder.packageNames,
                        shortcutIds = folder.shortcuts.map(QuickAppShortcut::id),
                    ),
                )
            },
            itemOrder = GestureControlPreferences.normalizeQuickAppItemOrder(
                itemOrder = settings.quickAppItemOrder,
                packageNames = settings.quickAppPackages,
                shortcutIds = settings.quickAppShortcuts.map(QuickAppShortcut::id),
                folderIds = settings.quickAppFolders.map(QuickAppFolder::id),
            ),
        )
    }

    @Suppress("DEPRECATION")
    private fun loadQuickApps(
        context: Context,
        packageNames: List<String>,
        iconStyle: QuickAppIconStyle,
    ): List<OverlayQuickApp> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launcherActivities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.queryIntentActivities(
                launcherIntent,
                PackageManager.ResolveInfoFlags.of(0L),
            )
        } else {
            context.packageManager.queryIntentActivities(launcherIntent, 0)
        }
        val launcherByPackage = launcherActivities.associateBy { it.activityInfo.packageName }
        return packageNames.mapNotNull { packageName ->
            val launcherActivity = launcherByPackage[packageName] ?: return@mapNotNull null
            runCatching {
                val icon = QuickAppIcons.icon(
                    context = context,
                    style = iconStyle,
                    packageName = packageName,
                    className = launcherActivity.activityInfo.name,
                    sizePx = dp(context, 52),
                ) { launcherActivity.loadIcon(context.packageManager) }
                OverlayQuickApp(
                    packageName = packageName,
                    className = launcherActivity.activityInfo.name,
                    label = launcherActivity.loadLabel(context.packageManager).toString().ifBlank {
                        packageName
                    },
                    icon = icon.asImageBitmap(),
                    glowColour = iconGlowColour(icon),
                    artBottom = iconArtBottom(icon),
                )
            }.getOrNull()
        }
    }

    private fun loadQuickShortcut(
        context: Context,
        shortcut: QuickAppShortcut,
    ): OverlayQuickShortcut {
        val icon = loadShortcutIcon(context, shortcut)
        return OverlayQuickShortcut(
            id = shortcut.id,
            label = shortcut.label,
            intentUri = shortcut.intentUri,
            systemShortcutPackage = shortcut.systemShortcutPackage,
            systemShortcutId = shortcut.systemShortcutId,
            icon = icon,
            glowColour = runCatching { iconGlowColour(icon.asAndroidBitmap()) }.getOrNull(),
            artBottom = runCatching { iconArtBottom(icon.asAndroidBitmap()) }.getOrDefault(1f),
        )
    }

    private fun loadShortcutIcon(
        context: Context,
        shortcut: QuickAppShortcut,
    ): ImageBitmap {
        val savedIcon = shortcut.iconFileName
            ?.let { fileName ->
                java.io.File(
                    java.io.File(context.filesDir, QUICK_APP_SHORTCUT_ICON_DIRECTORY),
                    fileName,
                )
            }
            ?.takeIf { it.isFile }
            ?.let { file -> BitmapFactory.decodeFile(file.absolutePath) }
        if (savedIcon != null) return savedIcon.asImageBitmap()
        return runCatching {
            shortcut.packageName?.let(context.packageManager::getApplicationIcon)
                ?: context.applicationInfo.loadIcon(context.packageManager)
        }.getOrElse {
            context.applicationInfo.loadIcon(context.packageManager)
        }.let { drawable ->
            drawable
                .toBitmap(width = dp(context, 52), height = dp(context, 52))
                .asImageBitmap()
        }
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}

private const val TILE_MAX_STAGGER_MILLIS = 210
internal const val EDIT_BAR_HEIGHT_DP = 54
// The bar and its 5 dp below: the slot the window always keeps for it under the card.
private const val EDIT_BAR_SLOT_DP = EDIT_BAR_HEIGHT_DP + 5
// The edit bar is invisible below this much of the card's reveal.
private const val EDIT_BAR_FADE_FROM = 0.6f
// Room above and below the icon grid for tiles' shadows and glows.
private const val ALIVE_ROOM_DP = 10
// The card's padding round its content and the gap between its parts (header, rows, grid).
private const val CARD_CONTENT_PADDING_DP = 10f
private const val CARD_CONTENT_SPACING_DP = 8f
private const val FLOOR_ROOM_DP = 16
private const val MAX_ALIVE_STEP_SECONDS = 0.05f
private const val BREATH_FRAME_NANOS = 30_000_000L
private const val TOUCH_GLOW_FADE_MILLIS = 220
// How far either side of now the frost keeps inside the jelly's squash: four frames at 60 Hz.
private const val FROST_LAG_STEPS = 4
private const val FROST_LAG_STEP_SECONDS = 1f / 60f
private const val SWEEP_MILLIS = 900
// The sweep starts as the card first reaches its open size.
private const val SWEEP_START_REVEAL = 0.97f
private const val CARD_CORNER_DP = 26f
private const val EDIT_BAR_GLASS_ALPHA = 0.97f
// The look strip (tabs, a row of choices, Undo · Save as new · Done) takes a taller slot while open.
private const val QA_LOOK_STRIP_SLOT_DP = 150
private const val QA_SETUPS_TAG = "GestureQuickSetups"
private const val QA_DOT_DELETE_ASK_MILLIS = 4_000L
private const val QA_SWATCH_DELAY_MILLIS = 700L
private const val QA_SWATCH_OPEN_DELAY_MILLIS = 1_100L
// Quick Apps' colours are read in this band inside the card's edge, clear of the app icons.
private const val QA_SWATCH_RING_DP = 12
private const val QA_FOLLOW_FRAMES = 36
private const val QA_FOLLOW_RELAYOUT_EVERY = 6
// Room around the open card for the frost's window: the bounce and the slide out of the edge.
private const val FROST_TRACK_MARGIN_DP = 64f
// Closing, the card eases back to solid this fast before it folds away.
private const val CLEAR_OUT_MILLIS = 90L
private const val FROST_FADE_GRACE_MILLIS = 120L
// The frost sits this far inside the card's edge, under the rim.
private const val FROST_INSET_DP = 1f
private const val FROST_RESETTLE_MILLIS = 260L
private const val UNDO_VISIBLE_MILLIS = 6_000L
private const val DRAG_LIFT_SCALE = 1.14f
private const val FOLDER_DROP_SCALE = 1.18f
// How close to a folder's middle a dragged tile must be held to drop into it.
private const val FOLDER_DROP_REACH_DP = 22f
// How long a dragged tile rests over another before it makes room; longer at a folder's edge.
private const val REORDER_DWELL_MILLIS = 140L
private const val FOLDER_EDGE_DWELL_MILLIS = 420L
// Tiles on one Quick Apps page; the rest go on the next.
// How near the grid's side, and how long, a dragged tile is held to turn the page.
private const val PAGE_TURN_EDGE_DP = 28f
private const val PAGE_TURN_HOLD_MILLIS = 450L
private const val PAGE_DOTS_HEIGHT_DP = 14
private const val RECENT_APPS_LIMIT = 4

/** A tap on the page dots; a new object each time, so the same page asked twice still turns. */
private class QuickPageRequest(val page: Int)

/** Letting go of a swipe up on the grid: turn to the next page, or put the page back. */
private class PageLiftEnd(val turn: Boolean)

/** What decides, frame by frame, whether the card's frost shows and where. */
private data class FrostInputs(
    val progress: Float,
    val paused: Boolean,
    val covered: Boolean,
    val scrubbing: Boolean,
    val exiting: Boolean,
    // The jelly landing keeps squashing the card after the reveal has settled.
    val squash: Float = 0f,
    // A sculpted folder's shape ends above the held card's bottom (see outlineFitBottom).
    val fitBottom: Float = Float.NaN,
    // Bumped when the look changed or the window moved while open: everything follows again.
    val restyled: Int = 0,
)

/** Limits how far Android widens a tile's remove badge for touch. */
internal class BadgeTouchConfiguration(base: ViewConfiguration) : ViewConfiguration by base {
    override val minimumTouchTargetSize: DpSize = DpSize(BADGE_TOUCH_DP.dp, BADGE_TOUCH_DP.dp)
}

internal const val BADGE_TOUCH_DP = 28f

/** A deep, slightly muted red that keeps the white bar readable in light and dark themes. */
internal val RemoveBadgeRed = Color(0xFFD9474B)

private fun LazyGridItemInfo.contains(point: Offset): Boolean =
    point.x >= offset.x && point.x < offset.x + size.width &&
        point.y >= offset.y && point.y < offset.y + size.height

// A second look for what is playing after the panel is built, once the media helper is up.
private const val NOW_PLAYING_RETRY_MILLIS = 4_000L

/**
 * Clips what is drawn (the tile and its press ripple) to [shape] but not where taps land:
 * `Modifier.clip` also clips hit testing, which shrank a tile's tap area to its drawn size.
 */
private fun Modifier.clipDrawing(shape: Shape): Modifier = drawWithCache {
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    onDrawWithContent { clipPath(path) { this@onDrawWithContent.drawContent() } }
}

/**
 * A rounded tile drawn at [scale] of its box, centred: Icon size shrinks or grows what is drawn
 * (and where a press's ripple shows) while the box, and so the tap area, keeps its size.
 */
internal class ScaledTileShape(private val scale: Float, private val corner: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val width = size.width * scale
        val height = size.height * scale
        val left = (size.width - width) / 2f
        val top = (size.height - height) / 2f
        val radius = with(density) { corner.toPx() } * scale
        return Outline.Rounded(RoundRect(left, top, left + width, top + height, CornerRadius(radius)))
    }

    override fun equals(other: Any?) = other is ScaledTileShape && other.scale == scale && other.corner == corner

    override fun hashCode() = 31 * scale.hashCode() + corner.hashCode()
}
