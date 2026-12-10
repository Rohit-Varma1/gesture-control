package com.rohitvarma.gesturecontrol

import android.media.session.MediaSession
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.accessibilityservice.AccessibilityService
import android.view.RoundedCorner
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.zIndex
import androidx.compose.foundation.lazy.items as lazyListItems
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.content.edit
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.Canvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.util.function.Consumer
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A focus-free, Shiiki-backed view of the user's actual Android recent tasks. */
internal enum class TaskSwitcherStyle {
    LIST,
    VISUAL_GRID,
}

internal fun taskSwitcherVisibleTaskLimit(style: TaskSwitcherStyle): Int = when (style) {
    TaskSwitcherStyle.LIST -> 10
    TaskSwitcherStyle.VISUAL_GRID -> 24
}

internal fun shouldRefreshTaskThumbnail(
    refreshAllThumbnails: Boolean,
    taskIndex: Int,
    hasCachedThumbnail: Boolean,
): Boolean = refreshAllThumbnails || taskIndex == 0 || !hasCachedThumbnail

internal class TaskSwitcherOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    val style: TaskSwitcherStyle,
) {
    /**
     * Called once when this show's opening has played out (its clock reached the end), so the
     * service can put the gesture layer back on top without re-adding windows mid-opening.
     */
    var onOpened: (() -> Unit)? = null
    /** Called on the main thread each time the task helper is bound and ready. */
    var onTaskHelperReady: (() -> Unit)? = null
    private var openedReported = false
    private var openingClockRun by mutableIntStateOf(0)

    private fun reportOpened() {
        if (openedReported) return
        openedReported = true
        // a picture handed over while the opening still played goes in now, not into its last frames
        mainHandler.post { installReturnPicture("the opening landed") }
        onOpened?.invoke()
    }

    // A picture of the app (or Home) under Visual Recents, taken after it opened without one (opened by Pixel's
    // own Recents gesture): the closing plays back into it, as it does after a handle's opening.
    private var returnPicture: Bitmap? = null
    private var returnBounds: android.graphics.Rect? = null
    private var returnUnder: Bitmap? = null
    private var openingTaskIsFront = false

    /**
     * Asked at a tap outside that came before that picture: how long to wait for it (ms), 0 when none is coming.
     * A tap before the service has left Pixel's Recents makes it leave now, so the wait covers that too.
     */
    var returnPictureComing: (() -> Long)? = null
    private var exitHeld = false
    private val heldExitTimeout = Runnable { finishHeldExit("it did not come in time") }

    private fun finishHeldExit(why: String) {
        if (!exitHeld) return
        exitHeld = false
        exitWaited = true
        mainHandler.removeCallbacks(heldExitTimeout)
        Log.i(TAG, "Tap outside waited ${SystemClock.uptimeMillis() - exitHeldAtUptime} ms for the picture to close back into: $why")
        if (showing && launchFlight == null && !clearing) startAnimatedExit("user")
    }
    private var exitHeldAtUptime = 0L
    private var exitWaited = false

    /** Whether this show still has no picture of the app to close back into. */
    val wantsReturnPicture: Boolean
        get() = showing && !exiting && launchFlight == null && !clearing && openingPicture == null &&
            spectaclePicture == null && returnPicture == null &&
            (spectacle != null || (motion.growsFromApp && openingTaskIsFront))

    /** Takes [app] (its window, at [bounds] on screen; from Home with Home's photo [under], which the caller keeps). */
    fun adoptReturnPicture(app: Bitmap, bounds: android.graphics.Rect, under: Bitmap?) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (!wantsReturnPicture) {
            app.takeIf { !it.isRecycled }?.recycle()
            return
        }
        returnPicture = app
        returnBounds = android.graphics.Rect(bounds)
        returnUnder = under
        if (exitHeld) finishHeldExit("it arrived")
        else if (openedReported) installReturnPicture("it arrived")
    }

    private fun installReturnPicture(why: String) {
        val app = returnPicture ?: return
        val bounds = returnBounds
        val under = returnUnder?.takeIf { !it.isRecycled }
        returnPicture = null
        returnBounds = null
        returnUnder = null
        if (!showing || launchFlight != null || clearing || bounds == null || app.isRecycled ||
            openingPicture != null || spectaclePicture != null
        ) {
            app.takeIf { !it.isRecycled }?.recycle()
            return
        }
        val opening = spectacle
        if (opening == null) {
            openingPictureBitmap = app
            openingPicture = app.asImageBitmap()
            openingPictureScreenRect = androidx.compose.ui.geometry.Rect(
                bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(),
            )
        } else {
            val strip = statusBarSnapshot
            val composed = composeSpectaclePicture(app, bounds, strip, under)
            if (composed != null) {
                app.takeIf { !it.isRecycled }?.recycle()
                spectacleStatusBarPx = strip?.takeIf { !it.isRecycled }?.height?.toFloat() ?: 0f
                spectaclePictureBitmap = composed
                spectaclePictureRect = androidx.compose.ui.geometry.Rect(0f, 0f, composed.width.toFloat(), composed.height.toFloat())
            } else if (under != null) {
                app.takeIf { !it.isRecycled }?.recycle()
                return
            } else {
                spectaclePictureBitmap = app
                spectaclePictureRect = androidx.compose.ui.geometry.Rect(
                    bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(),
                )
            }
            spectaclePicture = spectaclePictureBitmap?.asImageBitmap()
            val windowSize = Size(
                currentScreenWidthPixels().toFloat(),
                (currentScreenHeightPixels() - panelWindowTop).coerceAtLeast(dp(320)).toFloat(),
            )
            if (animationsEnabled() && fillSpectacleFrame(windowSize, forPrepare = true)) opening.prepare(spectacleFrame)
        }
        Log.i(TAG, "Picture to close back into taken up ($why): ${motion.preferenceValue} spectacle=${opening != null}")
    }

    /** Whether this show's opening is still playing on its clock (set from [show]). */
    private val openingClockLimit: Float
        get() = maxOf(VisualRecentsMotion.OPENING_CLOCK_MILLIS, spectacle?.openMillis ?: 0f)

    val openingRestackDelayMillis: Long
        get() = maxOf(1_500L, (openingClockLimit / motionSpeed.coerceAtLeast(0.1f)).toLong() + 500L)

    val openingOnClock: Boolean
        get() = showing && !exiting && openClock.floatValue < openingClockLimit

    /**
     * Its close has begun, or a card's app is flying open: the screen under it (and the phone's pill) is coming
     * back into view. The flight counts too: waiting for the windows to go bared the white pill for 4 frames.
     */
    val closing: Boolean
        get() = exitAnimationRunning

    /** Window re-stacking must wait for every way this panel animates away. */
    val exitAnimationRunning: Boolean
        get() = showing && (exiting || launchFlight != null || clearing)

    companion object {
        private const val TAG = "GestureTaskSwitcher"
        private const val SHIZUKU_PERMISSION_REQUEST = 45
        private const val RECENT_TASK_QUERY_SIZE = 32
        private const val HIDDEN_CACHE_REFRESH_DELAY_MILLIS = 180L
        private const val ENTRANCE_WINDOW_MILLIS = 500L
        private const val ENTRANCE_CARD_MILLIS = 420
        private const val EXIT_CONTENT_SHARE = 0.6f
        // The pre-blurred snapshot's box blur reads about this much of its radius as a render
        // effect blur, so the hand-over between the two pictures does not jump.
        private const val FOCUS_BLUR_MATCH = 0.9f
        private const val EXIT_FALLBACK_GRACE_MILLIS = 240L
        /** The longest a tap outside waits for the picture to close back into, once Back has left Pixel's Recents. */
        const val RETURN_PICTURE_WAIT_MILLIS = 550L
        /** A held last frame releases after this even if the live screen never confirms back. */
        private const val HELD_FRAME_MAX_MILLIS = 1_500L
        /** Short dissolve from the held destination cover onto the settled live screen. */
        private const val HELD_FRAME_FADE_MILLIS = 100L
        /**
         * The same over a Home that stands still under it, with touches already going through: the picture and Home
         * differ only in what moves by itself (a dock look's light, a clock widget), which a slower fade blends.
         */
        private const val HELD_FRAME_REST_FADE_MILLIS = 240L
        private const val ENTRANCE_ROW_STAGGER_MILLIS = 40
        private const val ENTRANCE_COLUMN_STAGGER_MILLIS = 16
        private const val ENTRANCE_MAX_STAGGER_MILLIS = 180
        // The first two frames of a presentation are heavy (thumbnail uploads) whether or not it
        // animates. Starting visible keeps the cards arriving as early as they did before; they
        // then brighten and settle into place instead of fading up from nothing.
        private const val ENTRANCE_START_ALPHA = 0.4f
        // Eases in and out, so a card glides rather than jumping and then crawling to a stop.
        private val EntranceEasing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var viewTreeOwners: OverlayViewTreeOwners? = null
    private var scrimView: View? = null
    private var panelView: ComposeView? = null
    @Volatile private var showing = false
    // When this presentation first composed; set once per show() by the first entrance.
    private var entranceAnchorUptimeMillis = 0L
        // True while the in-window closing animation runs; the window is removed when it ends.
    private var exiting by mutableStateOf(false)
    /** Kept true when closing into a cached/pre-fetched picture until the live screen under it settles. */
    private var holdLastFrame = false
    private var closedIntoKept = false
    private var frameHeld by mutableStateOf(false)
    private var fadingHeldFrame by mutableStateOf(false)
    private var frameHeldAtUptime = 0L
    private val heldFrameTimeout = Runnable { releaseHeldFrame("timed out") }
    /** The screen under a held cover may be touched (Pixel's launcher has left its Recents): asked, and done. */
    private var heldFramePassAsked = false
    private var heldFramePassing = false
    private var exitBlurRadius = -1
    private val exitFallback = Runnable { finishAnimatedExit() }
    // Frame time of the first entrance frame, so every element shares one timeline.
    private var entranceFrameAnchorMillis = 0L
    private var statusBarSnapshot by mutableStateOf<Bitmap?>(null)
    private var statusBarOverlay by mutableStateOf<Bitmap?>(null)
    private var backgroundSnapshot by mutableStateOf<Bitmap?>(null)
    private var backdrop by mutableStateOf(TaskSwitcherBackdrop.DIM)
    // ColorOS turns Accessibility off when one overlay covers 95% of both screen dimensions, so
    // its captured status bar gets a separate small window above the unchanged panel.
    private val oplusDevice = isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)
    private var statusBarStripView: ComposeView? = null
    private var statusBarStripOwners: OverlayViewTreeOwners? = null
    private var statusBarStripHeight = 0
    private var snapshotScreenHeight = 0
    // Shared by the panel and the status-bar strip so both close on one timeline.
    private val exitProgress = mutableFloatStateOf(0f)
    // Sharp copy of the screen behind (Pixel, ColorOS), brought into focus while closing.
    private var focusSnapshot: TaskSwitcherFocusSnapshot? = null
    private var appearance by mutableStateOf(taskSwitcherAppearance(
        GestureControlSettings(), Build.MANUFACTURER, Build.BRAND,
    ))
    private fun systemBlurRadius() = dp((56f * appearance.blurPercent / 50f).roundToInt())
    var lastBackdropDescription = "not opened"
        private set
    private val preferSnapshotBackground = prefersTaskSwitcherSnapshotBackground(
        Build.MANUFACTURER,
        Build.BRAND,
    )
    private val deviceRenderEffectSnapshot = usesTaskSwitcherRenderEffectSnapshot(
        Build.MANUFACTURER,
        Build.BRAND,
    )
    // This opening's background is the Home wallpaper picture rather than a capture of the screen.
    private var wallpaperBackground = false
    // Samsung blurs its screen capture as it draws; the wallpaper picture comes blurred already.
    private val useRenderEffectSnapshot: Boolean
        get() = deviceRenderEffectSnapshot && !wallpaperBackground
    private val wallpaperBackdropHolder = lazy { RecentsWallpaperBackdrop(context) { privilegedService } }
    private val wallpaperBackdrop by wallpaperBackdropHolder
    private var blurEnabledListener: Consumer<Boolean>? = null
    private var screenReceiverRegistered = false
    private var listenersRegistered = false
    // The task helper, through the same connection every other helper uses: a bind that never
    // replies times out and is retried with backoff for as long as Shiiki runs and allows it.
    // Its own flag-and-three-retries binding could wait forever on a bind Shiiki never answered,
    // and Visual Recents stayed on "Connecting to Shiiki…" for an hour on the Oppo (2026-09-29).
    private val helperBinding by lazy { ShizukuHelperBinding(privilegedServiceArgs, mainHandler) }
    private val taskConnection by lazy {
        helperBinding.connection(
            beforeBind = ::canBindTaskService,
            onStateChanged = ::onTaskHelperStateChanged,
        )
    }
    /**
     * Test hook: saves each recent app's whole screen, sharp, as a PNG named by its package
     * (in [dir]), for drafting layouts with real pictures. Runs on its own thread.
     */
    fun dumpRecentScreens(dir: java.io.File, report: (String) -> Unit) {
        val service = privilegedService ?: return report("No helper bound yet: open Visual Recents once")
        Thread {
            dir.mkdirs()
            val tasks = runCatching { service.getRecentTasks(20) }.getOrNull().orEmpty()
                .mapNotNull(::parseRecentTaskDescriptor)
            var saved = 0
            for (task in tasks) {
                val bytes = runCatching { service.getRecentTaskScreen(task.taskId, 1080, 2410) }.getOrNull()
                if (bytes == null || bytes.isEmpty()) continue
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
                runCatching {
                    java.io.File(dir, "${task.packageName}.png").outputStream().use {
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                    }
                    saved++
                }
                bitmap.recycle()
            }
            Log.i(TAG, "Recent screens dumped: $saved of ${tasks.size} to $dir")
        }.start()
        report("Dumping ${dir.path}")
    }

    private val privilegedService: IPrivilegedControlService?
        get() = taskConnection.service
    /** The task helper once bound (after the first opening), for the service's own Home photo. */
    internal val taskHelper: IPrivilegedControlService?
        get() = privilegedService
    private val privilegedServiceBinding: Boolean
        get() = taskConnection.state == HelperConnection.State.CONNECTING ||
            taskConnection.state == HelperConnection.State.RETRYING

    private var tasks by mutableStateOf<List<RecentTaskApp>>(emptyList())

    /** Media sessions from the task helper, the playing one first; empty until it connects. */
    fun activeMediaSessions(): List<MediaSession.Token> {
        val service = privilegedService ?: return emptyList()
        return mediaSessionTokens(
            runCatching { service.activeMediaSessions }
                .onFailure { Log.w(TAG, "Media sessions unavailable from the task helper", it) }
                .getOrNull(),
        )
    }

    /** The most recent apps in the prepared cache, newest first, one entry per app. */
    fun recentApps(limit: Int, excludedPackages: Set<String>): List<RecentAppShortcut> =
        tasks.asSequence()
            .filter { it.packageName !in excludedPackages }
            .distinctBy { it.packageName }
            .take(limit)
            .map { RecentAppShortcut(it.packageName, it.label, it.icon) }
            .toList()
    private var presentedVisualTasks by mutableStateOf<List<RecentTaskApp>?>(null)
    private var presentedPendingThumbnailTaskIds by mutableStateOf<Set<Int>>(emptySet())
    private var loading by mutableStateOf(true)
    private var statusMessage by mutableStateOf("Connecting to Shiiki…")
    private var canRequestPermission by mutableStateOf(false)
    private var busyTaskIds by mutableStateOf<Set<Int>>(emptySet())
    private var pendingAppActionsTask by mutableStateOf<RecentTaskApp?>(null)
    // The app menu's two switches (battery mode, manage if unused) for the app it is open on; null while
    // being read, and stays null when the helper cannot read them (the rows then say "Checking…").
    private var appBackgroundState by mutableStateOf<Pair<String, AppBackgroundState>?>(null)
    private var appBackgroundBusy = false
    private var appActionsLook by mutableStateOf(RecentAppActionsLook.AURORA)
    // How this presentation opens and closes, and how fast (1 is normal).
    private var motion by mutableStateOf(RecentsMotion.CASCADE)
    private var motionSpeed = 1f
    /** This show's own speed on top of Opening speed and Pace: opening and closing alike. */
    private var showSpeedScale = 1f
    private var motionStrength = 1f
    // How the apps are laid out, and whether the cached previews are upright whole screens (for
    // the Tall and Fan layouts) or the grid's landscape crops.
    private var layout by mutableStateOf(RecentsLayout.GRID)
    private var thumbnailsPortrait = false
    // Milliseconds (at normal speed) into the chosen opening; past the end once
    // settled.
    private val openClock = mutableFloatStateOf(Float.MAX_VALUE)
    // Where each card sits when settled, and the panel's size, for cards that fly in from
    // somewhere else. Filled by layout; a card not placed yet stays hidden for that frame.
    private val cardSlots = HashMap<Int, androidx.compose.ui.geometry.Rect>()
    private var rootSize = IntSize.Zero
    // Apps running foreground services (Android's "Active apps"); null until the helper answers.
    private var activeApps by mutableStateOf<List<ActiveApp>?>(null)
    private var showActiveApps by mutableStateOf(false)
    private var stoppingActiveApps by mutableStateOf<Set<String>>(emptySet())
    private var activeAppsGeneration = 0
    private val activeAppIcons = mutableMapOf<String, ImageBitmap?>()
    // Where each card and name sit on screen, so Spotlight and Liquid can grow out of them.
    private val taskCardBounds = HashMap<Int, androidx.compose.ui.geometry.Rect>()
    private val taskLabelBounds = HashMap<Int, androidx.compose.ui.geometry.Rect>()
    private val actionsBackdrop = ActionsBackdrop()
    private var pendingThumbnailTaskIds by mutableStateOf<Set<Int>>(emptySet())
    // Opening an app from its card ([RecentsLaunch]) and its dials.
    private var launch = RecentsLaunch.FLIGHT
    // The card look (plain or glass), its dials and its light's clock in seconds.
    private var cardLook by mutableStateOf(RecentsCardLook.CLASSIC)
    // Saved setups and the look strip (2026-10-27), as Quick Controls and Quick Apps have them:
    // a long-press on an empty spot opens the strip at the bottom, and dots in the header switch
    // between setups (tap, or slide along them).
    private var setups by mutableStateOf<List<PanelSetup>>(emptyList())
    private var activeSetup by mutableLongStateOf(-1L)
    private var lookStripOpen by mutableStateOf(false)
    private var lookStripTab by mutableStateOf(VrLookTab.SAVED)
    private var lookStripVersion by mutableIntStateOf(0)
    private var lookStripStart: Pair<Long, Map<String, Any?>>? = null
    private var deleteAsk by mutableStateOf<Long?>(null)
    private var dotDeleteAsk by mutableStateOf<Long?>(null)
    private var dotDeleteArea: androidx.compose.ui.geometry.Rect? = null
    private val endDotDeleteAsk = Runnable { dotDeleteAsk = null }
    private val setupDotAreas = HashMap<Long, androidx.compose.ui.geometry.Rect>()
    private var dotSlotCoordinates: LayoutCoordinates? = null
    private var dotStyle by mutableStateOf(SetupDotStyle.FROSTED)
    // Bumped when a look's dials change without the look itself, so the cards draw again.
    private var styleVersion by mutableIntStateOf(0)
    // One line over the strip: what a pick does that cannot show until the next opening.
    private var stripNote by mutableStateOf<String?>(null)
    private val endStripNote = Runnable { stripNote = null }
    private var glassLightSpeed = 1f
    private var glassBend = 1f
    private var glassDarkness = 1f
    private val glassClock = mutableFloatStateOf(0f)
    private var glassBackdrop = GlassBackdrop(null, Size(1f, 1f))
    // The card looks with a body ([BodyCards]): seconds since this presentation began (each
    // frame's tick for them), how the phone is tilted and how strongly they answer it.
    private val bodyClock = mutableFloatStateOf(0f)
    private val cardTilt = CardTilt(context)
    private var cardTiltStrength = 1f
    private var cardDarkness = DEFAULT_RECENTS_CARD_DARKNESS / 100f
    // False holds them still: animations are off.
    private var bodyMoves = true
    private var launchSpeed = 1f
    private var launchLift = 0.5f
    private var launchSink = 1f
    private var launchFlight by mutableStateOf<LaunchFlight?>(null)
    // The app Visual Recents opened over. Bringing it back changes no window, so Android sends
    // no event to say it is up; the move itself is the signal.
    private var foregroundPackageAtOpen: String? = null
    // Shrink-in openings: the app's card, its fresh picture and where its window was on screen.
    private var openingTaskId: Int? = null
    private var openingPicture by mutableStateOf<ImageBitmap?>(null)
    private var openingPictureBitmap: Bitmap? = null
    private var openingPictureScreenRect = androidx.compose.ui.geometry.Rect.Zero
    // Whether this closing grows the app's card back into the app.
    private var exitReturnsToApp = false
    private val appPictureFrame = VisualRecentsMotion.AppPicture()
    // Milliseconds (at normal speed) into the flight, and the final fade that reveals the app.
    private val launchClock = mutableFloatStateOf(0f)
    private val handoffFade = mutableFloatStateOf(0f)
    // Clear all: where its button sits, how the cards leave, and the running sweep.
    private var clearAllPlace by mutableStateOf(RecentsClearAllPlace.BOTTOM)
    private var clearSweep = RecentsClearSweep.RISE
    private var clearSweepSpeed = 1f
    private var clearing by mutableStateOf(false)
    private val clearClock = mutableFloatStateOf(0f)
    private var clearResult: Boolean? = null
    private var clearAllBounds: androidx.compose.ui.geometry.Rect? = null
    // Each swept card's turn and row, fixed when Clear all is tapped; cards off screen just hide.
    private val sweepTurns = HashMap<Int, Pair<Int, Int>>()
    private var sweepCount = 0
    // Whether the grid's rows leave room below them for the Clear all button; if not, it sits in
    // the header so no row of apps is lost.
    private var gridLeavesBottomRoom by mutableStateOf(true)
    // Where the panel window starts below the top of the screen (the status bar on some phones).
    private var panelWindowTop = 0
    // The spectacle openings (RecentsSpectacles.kt): the one in charge this show, if any, the
    // picture it starts from (the app, or the home screen, with the real status bar drawn into its
    // top), and the frame handed to it each time it draws.
    private var spectacle: RecentsSpectacle? = null
    private var spectaclePicture by mutableStateOf<ImageBitmap?>(null)
    private var spectaclePictureBitmap: Bitmap? = null
    private var spectaclePictureRect = androidx.compose.ui.geometry.Rect.Zero
    private var spectacleThumb: PanelAnchor? = null
    private var spectacleDials: Map<OpeningDial, Float> = emptyMap()
    private var spectacleBackdrop: ImageBitmap? = null
    // How tall the display's status strip drawn into the spectacle picture is (0: none drawn in).
    private var spectacleStatusBarPx = 0f
    // The strip's ground with no icons in it (Home's photo and the launcher, or the app's own top),
    // as tall as the strip: what the openings lay over the part of a pane the strip leaves behind.
    private var spectacleStripGround by mutableStateOf<ImageBitmap?>(null)
    // The backdrop tint's darkness as last drawn (0 none, 1 black), for the spectacles' glass.
    private var spectacleBackdropShade = 0f
    // Whether the grid shows the page Visual Recents opened on (a closing back into the app
    // flies the opening page's cards back, so it is only offered there).
    private var openingPageShowing = true
    // A tap on a card or Clear all held while Mosaic's tiles are still landing.
    private var heldTap: Runnable? = null
    /** A held tap was logged (a tap waiting a frame at a time logs once). */
    private var tapHoldLogged = false
    private val spectacleFrame = SpectacleFrame()
    private val cardIndexOnOpeningPage = HashMap<Int, Int>()
    private val cardLayers = HashMap<Int, androidx.compose.ui.graphics.layer.GraphicsLayer>()
    private var gridColumns = 3
    private val launchFallback = Runnable {
        if (launchFlight != null && showing) {
            Log.w(TAG, "Launch flight never finished; closing")
            completeDismiss(immediate = true)
        }
    }
    private var pendingAppShortcut: Pair<String, String>? = null
    /** A Quick Apps menu action waiting for the Shiiki helper to connect. */
    private var pendingQuickAppAction: (() -> Unit)? = null
    private var pendingPreviousAppRequest = false
    private var pendingPreviousAppCurrentPackage: String? = null
    private var refreshGeneration = 0
    private val refreshHiddenVisualCache = Runnable {
        if (
            style != TaskSwitcherStyle.VISUAL_GRID ||
            showing ||
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        ) {
            return@Runnable
        }
        if (privilegedService != null) {
            refreshTasks(refreshAllThumbnails = false)
        } else {
            registerShizuku()
        }
    }

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> runOnMain(::dismiss)
                Intent.ACTION_CLOSE_SYSTEM_DIALOGS -> runOnMain {
                    dismissAnimated("close_system_dialogs reason=${intent.getStringExtra("reason")}")
                }
            }
        }
    }

    val isShowing: Boolean
        get() = showing

    /** A card's app is flying open, or Clear all is sweeping: the app coming to the front belongs to that. */
    val launching: Boolean
        get() = launchFlight != null || clearing

    /** Why the last animated close began ("user": a tap outside), and when. */
    var lastExitReason: String? = null
        private set
    var lastExitAtUptime = 0L
        private set

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        runOnMain { connectIfAvailable() }
    }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        runOnMain {
            taskConnection.stop()
            loading = false
            canRequestPermission = false
            statusMessage = "Start Shiiki to view recent apps"
        }
    }
    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener {
            requestCode,
            grantResult,
        ->
        if (requestCode != SHIZUKU_PERMISSION_REQUEST) return@OnRequestPermissionResultListener
        runOnMain {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                canRequestPermission = false
                statusMessage = "Connecting to Shiiki…"
                taskConnection.connect()
            } else {
                loading = false
                canRequestPermission = true
                statusMessage = "Shiiki permission is needed for recent apps"
            }
        }
    }
    private fun onTaskHelperStateChanged(state: HelperConnection.State) {
        Log.i(TAG, "Task helper $state")
        when (state) {
            HelperConnection.State.READY -> {
                refreshTasks()
                refreshWallpaperBackground()
                onTaskHelperReady?.invoke()
                pendingAppShortcut?.also { (packageName, shortcutId) ->
                    pendingAppShortcut = null
                    dispatchAppShortcut(packageName, shortcutId)
                }
                pendingQuickAppAction?.also { action ->
                    pendingQuickAppAction = null
                    action()
                }
                if (pendingPreviousAppRequest) {
                    val currentPackageName = pendingPreviousAppCurrentPackage
                    pendingPreviousAppRequest = false
                    pendingPreviousAppCurrentPackage = null
                    dispatchPreviousApp(currentPackageName)
                }
            }
            HelperConnection.State.CONNECTING,
            HelperConnection.State.RETRYING -> {
                loading = tasks.isEmpty()
                statusMessage = when {
                    tasks.isNotEmpty() -> ""
                    state == HelperConnection.State.CONNECTING -> "Connecting to Shiiki…"
                    else -> "Reconnecting to Shiiki…"
                }
            }
            HelperConnection.State.IDLE -> Unit
        }
    }

    /** Checked before every bind, retries included: never keep retrying a stopped or denied Shiiki. */
    private fun canBindTaskService(): Boolean {
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = running && runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!listenersRegistered || !granted) {
            taskConnection.stop()
            loading = false
            statusMessage = if (running) "Shiiki permission is needed for recent apps" else "Start Shiiki to view recent apps"
            return false
        }
        return true
    }

    private val privilegedServiceArgs by lazy { taskSwitcherControlServiceArgs(context.packageName) }

    /**
     * Connects and fills the recent-task cache without putting any window on screen.
     * GestureOverlayService calls this as soon as Accessibility is ready so opening the panel
     * normally starts with cached apps instead of exposing our privileged binding latency.
     */
    fun prepare() {
        check(Looper.myLooper() == Looper.getMainLooper())
        registerShizuku()
    }

    /**
     * Prepares the Home wallpaper background ahead of the next opening, if that is the chosen
     * background and Home's photo or the Blur dial changed since the last one.
     */
    fun refreshWallpaperBackground() {
        val blur = wallpaperBackgroundBlurPercent() ?: return
        wallpaperBackdrop.refresh(blur, currentScreenWidthPixels(), currentScreenHeightPixels())
    }

    /** Whether the next opening will use the Home wallpaper, so no capture of the screen is needed. */
    fun wallpaperBackgroundReady(): Boolean {
        val blur = wallpaperBackgroundBlurPercent() ?: return false
        return wallpaperBackdrop.ready(blur, currentScreenWidthPixels(), currentScreenHeightPixels())
    }

    /** The Blur dial when the Home wallpaper is the chosen background; null otherwise. Cheap. */
    private fun wallpaperBackgroundBlurPercent(): Int? {
        if (style != TaskSwitcherStyle.VISUAL_GRID || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val preferences = GestureControlPreferences.preferences(context)
        val background = RecentsBackground.fromPreference(
            preferences.getString(GestureControlPreferences.KEY_RECENTS_BACKGROUND, null),
        )
        if (background != RecentsBackground.WALLPAPER) return null
        val blur = if (preferences.contains(GestureControlPreferences.KEY_VISUAL_RECENTS_BLUR)) {
            preferences.getInt(GestureControlPreferences.KEY_VISUAL_RECENTS_BLUR, 50)
        } else {
            null
        }
        return taskSwitcherAppearance(
            GestureControlSettings(visualRecentsBlurPercent = blur), Build.MANUFACTURER, Build.BRAND,
        ).blurPercent
    }

    /**
     * Keeps the next visual opening current without mutating a grid that is already visible.
     * Foreground changes are naturally bursty, so a short debounce also lets Android finish
     * updating its recent-task order before we read it.
     */
    fun refreshCacheAfterForegroundChange() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (style != TaskSwitcherStyle.VISUAL_GRID) return
        refreshWallpaperBackground()
        mainHandler.removeCallbacks(refreshHiddenVisualCache)
        mainHandler.postDelayed(
            refreshHiddenVisualCache,
            HIDDEN_CACHE_REFRESH_DELAY_MILLIS,
        )
    }

    fun launchAppShortcut(packageName: String, shortcutId: String) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (packageName.isBlank() || shortcutId.isBlank()) return
        if (privilegedService != null) {
            dispatchAppShortcut(packageName, shortcutId)
            return
        }
        pendingAppShortcut = packageName to shortcutId
        registerShizuku()
        if (privilegedService == null && !privilegedServiceBinding && canRequestPermission) {
            Toast.makeText(
                context,
                "Allow Gesture Control in Shiiki to launch this shortcut",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    fun launchQuickAppWindow(
        app: OverlayQuickApp,
        action: RecentTaskWindowAction,
    ) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (action != recentTaskWindowAction(Build.MANUFACTURER, Build.BRAND)) {
            Toast.makeText(
                context,
                "Floating apps are not available on this device",
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        runQuickAppAction(action.title.lowercase()) { dispatchQuickAppWindow(app, action) }
    }

    /** Opens a Quick Apps app in split screen beside the app under the panel. */
    fun launchQuickAppInSplitScreen(app: OverlayQuickApp) {
        check(Looper.myLooper() == Looper.getMainLooper())
        runQuickAppAction("open split screen") {
            val service = privilegedService ?: return@runQuickAppAction
            Thread {
                val succeeded = runCatching {
                    service.launchAppInSplitScreen(app.packageName)
                }.getOrDefault(false)
                if (!succeeded) {
                    runOnMain {
                        Toast.makeText(context, "Could not open split screen", Toast.LENGTH_SHORT).show()
                    }
                }
            }.start()
        }
    }

    /** Force stops a Quick Apps app, as Visual Recents' menu does. */
    fun forceStopQuickApp(app: OverlayQuickApp) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (app.packageName == context.packageName) {
            Toast.makeText(context, "Gesture Control cannot force stop itself", Toast.LENGTH_SHORT).show()
            return
        }
        runQuickAppAction("force stop apps") {
            val service = privilegedService ?: return@runQuickAppAction
            Thread {
                val succeeded = runCatching {
                    service.forceStopPackage(app.packageName)
                }.getOrDefault(false)
                runOnMain {
                    Toast.makeText(
                        context,
                        if (succeeded) "${app.label} stopped" else "Could not force stop ${app.label}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }.start()
        }
    }

    /** Runs [action] now if the Shiiki helper is up, or once it connects. */
    private fun runQuickAppAction(purpose: String, action: () -> Unit) {
        if (privilegedService != null) {
            action()
            return
        }
        pendingQuickAppAction = action
        registerShizuku()
        if (privilegedService == null && !privilegedServiceBinding) {
            pendingQuickAppAction = null
            Toast.makeText(
                context,
                "Start Shiiki and allow Gesture Control to $purpose",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    /**
     * Switches without showing either task-switcher UI. The already-warm Shiiki backend normally
     * executes immediately; a request made during a transient reconnect is retained until bind.
     */
    fun switchToPreviousApp(currentPackageName: String?): Boolean {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (privilegedService != null) {
            dispatchPreviousApp(currentPackageName)
            return true
        }
        pendingPreviousAppRequest = true
        pendingPreviousAppCurrentPackage = currentPackageName
        registerShizuku()
        if (privilegedService != null || privilegedServiceBinding) return true
        pendingPreviousAppRequest = false
        pendingPreviousAppCurrentPackage = null
        Toast.makeText(
            context,
            "Start Shiiki and allow Gesture Control to switch apps",
            Toast.LENGTH_SHORT,
        ).show()
        return false
    }

    private fun dispatchPreviousApp(currentPackageName: String?) {
        val service = privilegedService ?: return
        Thread {
            val authoritativeCurrentPackage = runCatching {
                service.topResumedPackageName
            }.getOrNull()?.takeIf(String::isNotBlank) ?: currentPackageName
            val target = runCatching {
                selectPreviousRecentTask(
                    rawTasks = service.getRecentTasks(12),
                    currentPackageName = authoritativeCurrentPackage,
                    excludedPackageNames = setOf(context.packageName),
                    gestureAppPackageName = currentPackageName,
                )
            }.getOrNull()
            Log.i(
                "GesturePreviousApp",
                "top=$authoritativeCurrentPackage gestureApp=$currentPackageName " +
                    "target=${target?.packageName}",
            )
            val succeeded = target != null && runCatching {
                service.moveRecentTaskToFront(target.taskId)
            }.getOrDefault(false)
            if (!succeeded) {
                runOnMain {
                    Toast.makeText(
                        context,
                        "No previous app is available",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }.start()
    }

    private fun dispatchAppShortcut(packageName: String, shortcutId: String) {
        val service = privilegedService ?: return
        Thread {
            val launched = runCatching {
                service.launchAppShortcut(packageName, shortcutId)
            }.getOrDefault(false)
            if (!launched) {
                runOnMain {
                    Toast.makeText(
                        context,
                        "That app shortcut is no longer available",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }.start()
    }

    private fun dispatchQuickAppWindow(
        app: OverlayQuickApp,
        action: RecentTaskWindowAction,
    ) {
        val service = privilegedService ?: return
        if (action == RecentTaskWindowAction.PIXEL_APP_BUBBLE) {
            PixelAppBubbleLauncher.ensureChannel(context)
            Thread {
                val allowed = runCatching {
                    service.allowGestureControlAppBubbles(PixelAppBubbleLauncher.CHANNEL_ID)
                }.getOrDefault(false)
                runOnMain {
                    val succeeded = allowed && PixelAppBubbleLauncher.show(
                        context = context,
                        packageName = app.packageName,
                        className = app.className,
                        label = app.label,
                        icon = app.icon.asAndroidBitmap(),
                    )
                    if (!succeeded) {
                        Toast.makeText(context, action.failureMessage, Toast.LENGTH_SHORT).show()
                    }
                }
            }.start()
            return
        }
        val (topInset, bottomInset) = currentSystemBarInsets()
        val bounds = recentTaskFloatingBounds(
            screenWidthPixels = currentScreenWidthPixels(),
            screenHeightPixels = currentScreenHeightPixels(),
            topInsetPixels = topInset,
            bottomInsetPixels = bottomInset,
        )
        Thread {
            val succeeded = runCatching {
                service.launchAppInFloatingWindow(
                    app.packageName,
                    bounds.left,
                    bounds.top,
                    bounds.right,
                    bounds.bottom,
                )
            }.getOrDefault(false)
            if (!succeeded) {
                runOnMain {
                    Toast.makeText(context, action.failureMessage, Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    fun show(
        statusBarSnapshot: Bitmap? = null,
        backgroundSnapshot: Bitmap? = null,
        focusSnapshot: TaskSwitcherFocusSnapshot? = null,
        foregroundPackage: String? = null,
        appPicture: Bitmap? = null,
        appPictureBounds: android.graphics.Rect? = null,
        // From Home: Home's photo, to go under the launcher's window (the caller keeps it).
        appPictureUnder: Bitmap? = null,
        thumb: PanelAnchor? = null,
        motionOverride: RecentsMotion? = null,
        // Opened by Pixel's own Recents gesture: its own speed, on top of Opening speed (1 otherwise).
        speedScale: Float = 1f,
    ) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (showing || context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) {
            appPicture?.takeIf { !it.isRecycled }?.recycle()
            statusBarSnapshot?.takeIf { !it.isRecycled }?.recycle()
            backgroundSnapshot?.takeIf { !it.isRecycled }?.recycle()
            focusSnapshot?.bitmap?.takeIf { !it.isRecycled }?.recycle()
            return
        }
        val settings = GestureControlPreferences.read(context)
        appearance = taskSwitcherAppearance(settings, Build.MANUFACTURER, Build.BRAND)
        if (style == TaskSwitcherStyle.VISUAL_GRID) {
            refreshSetups()
            dotStyle = SetupDotStyle.read(GestureControlPreferences.preferences(context), SetupDotStyle.VISUAL_RECENTS)
        }
        lookStripOpen = false
        deleteAsk = null
        dotDeleteAsk = null
        stripNote = null
        // The Home wallpaper background replaces the capture of the screen behind, and closing
        // fades it rather than bringing that capture into focus.
        val wallpaper = if (
            style == TaskSwitcherStyle.VISUAL_GRID &&
            settings.recentsBackground == RecentsBackground.WALLPAPER &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        ) {
            wallpaperBackdrop.take(appearance.blurPercent, currentScreenWidthPixels(), currentScreenHeightPixels())
        } else {
            null
        }
        wallpaperBackground = wallpaper != null
        val focusSnapshot = if (wallpaper != null) {
            focusSnapshot?.bitmap?.takeIf { !it.isRecycled }?.recycle()
            null
        } else {
            focusSnapshot
        }
        val backgroundSnapshot = if (wallpaper != null) {
            backgroundSnapshot?.takeIf { !it.isRecycled }?.recycle()
            wallpaper
        } else {
            backgroundSnapshot
        }
        this.focusSnapshot?.bitmap?.takeIf { it !== focusSnapshot?.bitmap && !it.isRecycled }?.recycle()
        this.focusSnapshot = focusSnapshot
        appActionsLook = settings.recentAppActionsLook
        motion = if (style == TaskSwitcherStyle.VISUAL_GRID) motionOverride ?: settings.recentsMotion else RecentsMotion.CASCADE
        // The spectacle openings' own Pace runs on top of Speed (1 for every other opening).
        showSpeedScale = speedScale.coerceIn(0.25f, 4f)
        motionSpeed = settings.recentsMotionSpeedPercent / 100f *
            OpeningDial.pace(motion, settings.recentsMotionDials) * showSpeedScale
        motionStrength = settings.recentsMotionStrengthPercent / 100f
        layout = if (style == TaskSwitcherStyle.VISUAL_GRID) settings.recentsLayout else RecentsLayout.GRID
        launch = settings.recentsLaunch
        cardLook = if (style == TaskSwitcherStyle.VISUAL_GRID) settings.recentsCardLook else RecentsCardLook.CLASSIC
        glassLightSpeed = settings.recentsGlassLightPercent / 100f
        glassBend = settings.recentsGlassBendPercent / 100f
        glassDarkness = settings.recentsGlassDarknessPercent / 100f
        glassBackdrop = GlassBackdrop(
            backgroundSnapshot?.takeIf { !it.isRecycled },
            Size(currentScreenWidthPixels().toFloat(), currentScreenHeightPixels().toFloat()),
        )
        cardTiltStrength = settings.recentsCardTiltPercent / 100f
        cardDarkness = (if (BodyCards.hasGlow(cardLook)) settings.recentsCardGlowPercent else settings.recentsCardDarknessPercent) / 100f
        bodyMoves = animationsEnabled()
        bodyClock.floatValue = 0f
        launchSpeed = settings.recentsLaunchSpeedPercent / 100f
        launchLift = settings.recentsLaunchLiftPercent / 100f
        launchSink = settings.recentsLaunchSinkPercent / 100f
        clearAllPlace = settings.recentsClearAllPlace
        clearSweep = settings.recentsClearSweep
        clearSweepSpeed = settings.recentsClearSweepSpeedPercent / 100f
        foregroundPackageAtOpen = foregroundPackage
        launchFlight = null
        launchClock.floatValue = 0f
        handoffFade.floatValue = 0f
        clearing = false
        clearResult = null
        clearAllBounds = null
        sweepTurns.clear()
        this.statusBarSnapshot?.takeIf { it !== statusBarSnapshot && !it.isRecycled }?.recycle()
        this.statusBarSnapshot = statusBarSnapshot
        this.backgroundSnapshot
            ?.takeIf { it !== backgroundSnapshot && !it.isRecycled }
            ?.recycle()
        this.backgroundSnapshot = backgroundSnapshot
        this.statusBarOverlay?.takeIf { !it.isRecycled }?.recycle()
        this.statusBarOverlay = if (style == TaskSwitcherStyle.VISUAL_GRID) {
            statusBarSnapshot?.takeIf { !it.isRecycled }?.let {
                // Over the Home wallpaper a plain strip of the display would show the app's own
                // bar as a band, so its icons are lifted out of it (see
                // keyTaskSwitcherStatusBarIcons). SystemUI's own see-through capture, when
                // Android gives one, is used as it is.
                val startedAt = SystemClock.uptimeMillis()
                runCatching { createTaskSwitcherStatusBarOverlay(it, keyIcons = wallpaper != null && !oplusDevice) }
                    .onSuccess { overlay ->
                        Log.d(
                            TAG,
                            "Status-bar overlay ${overlay.width}x${overlay.height} " +
                                "keyIcons=${wallpaper != null && !oplusDevice} " +
                                "in ${SystemClock.uptimeMillis() - startedAt}ms",
                        )
                    }
                    .onFailure { error -> Log.w(TAG, "Could not prepare status-bar overlay", error) }
                    .getOrNull()
            }
        } else {
            null
        }
        if (style == TaskSwitcherStyle.VISUAL_GRID) {
            val systemBlurEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                runCatching { windowManager.isCrossWindowBlurEnabled }.getOrDefault(false)
            backdrop = selectBackdrop(systemBlurEnabled)
        }
        statusBarStripHeight = 0
        snapshotScreenHeight = currentScreenHeightPixels()
        if (oplusDevice && style == TaskSwitcherStyle.VISUAL_GRID) {
            val stripHeight = currentSystemBarInsets().first
            if (
                this.statusBarOverlay != null && stripHeight > 0 &&
                backdrop == TaskSwitcherBackdrop.SNAPSHOT_BLUR
            ) {
                statusBarStripHeight = stripHeight
            } else {
                // Without the strip, ColorOS keeps its native status bar above the panel.
                this.statusBarSnapshot?.takeIf { !it.isRecycled }?.recycle()
                this.statusBarSnapshot = null
                this.statusBarOverlay?.takeIf { !it.isRecycled }?.recycle()
                this.statusBarOverlay = null
            }
        }
        if (
            style == TaskSwitcherStyle.VISUAL_GRID && tasks.isNotEmpty() &&
            layout.portraitPreviews == thumbnailsPortrait
        ) {
            // The visual switcher must arrive as one settled frame. The live cache may refresh
            // behind it, but this presentation changes only for an explicit user action. (Right
            // after switching between landscape and upright previews it shows the live list, so
            // the new previews appear as they load.)
            presentedVisualTasks = tasks
            presentedPendingThumbnailTaskIds = pendingThumbnailTaskIds
        } else {
            presentedVisualTasks = null
            presentedPendingThumbnailTaskIds = emptySet()
        }
        // A shrink-in opening turns the app you were in into its own card, using a fresh picture
        // of its window; that picture is also the card's preview this time.
        val openingList = presentedVisualTasks ?: tasks
        val pictureTask = foregroundPackage?.let { pkg -> openingList.firstOrNull { it.packageName == pkg } }
        openingTaskId = (pictureTask ?: openingList.firstOrNull())?.taskId
        openingTaskIsFront = pictureTask != null
        releaseOpeningPicture()
        spectacle = RecentsSpectacle.of(motion)?.takeIf {
            style == TaskSwitcherStyle.VISUAL_GRID && layout == RecentsLayout.GRID
        }
        spectacleThumb = thumb
        spectacleDials = OpeningDial.fractions(motion, settings.recentsMotionDials)
        cardIndexOnOpeningPage.clear()
        cardLayers.clear()
        if (motion.growsFromApp && pictureTask != null && appPicture != null && appPictureBounds != null) {
            openingPictureBitmap = appPicture
            openingPicture = appPicture.asImageBitmap()
            openingPictureScreenRect = androidx.compose.ui.geometry.Rect(
                appPictureBounds.left.toFloat(), appPictureBounds.top.toFloat(),
                appPictureBounds.right.toFloat(), appPictureBounds.bottom.toFloat(),
            )
        } else if (spectacle != null && appPicture != null && appPictureBounds != null) {
            // The window capture has no status icons; the display's own strip goes into its top,
            // so the icons stay put while the app turns into Recents (and the keyed overlay under
            // it shows only where the app has gone). From Home, Home's photo goes under it too.
            val composed = composeSpectaclePicture(appPicture, appPictureBounds, statusBarSnapshot, appPictureUnder)
            if (composed != null) {
                appPicture.takeIf { !it.isRecycled }?.recycle()
                spectacleStatusBarPx = statusBarSnapshot?.takeIf { !it.isRecycled }?.height?.toFloat() ?: 0f
                spectaclePictureBitmap = composed
                spectaclePictureRect = androidx.compose.ui.geometry.Rect(
                    0f, 0f, composed.width.toFloat(), composed.height.toFloat(),
                )
            } else if (appPictureUnder != null) {
                // The launcher's window alone is see-through where the wallpaper should be.
                Log.w(TAG, "Home picture could not be made; the opening goes without one")
                appPicture.takeIf { !it.isRecycled }?.recycle()
            } else {
                spectaclePictureBitmap = appPicture
                spectaclePictureRect = androidx.compose.ui.geometry.Rect(
                    appPictureBounds.left.toFloat(), appPictureBounds.top.toFloat(),
                    appPictureBounds.right.toFloat(), appPictureBounds.bottom.toFloat(),
                )
            }
            spectaclePicture = spectaclePictureBitmap?.asImageBitmap()
        } else {
            appPicture?.takeIf { !it.isRecycled }?.recycle()
        }
        spectacleBackdrop = backgroundSnapshot?.takeIf { !it.isRecycled }?.asImageBitmap()
        spectacle?.let { opening ->
            Log.d(TAG, "Spectacle opening ${motion.preferenceValue}: picture=${spectaclePicture != null} thumb=$thumb speed=${settings.recentsMotionSpeedPercent}% pace=${(OpeningDial.pace(motion, settings.recentsMotionDials) * 100).toInt()}% gesture=${(showSpeedScale * 100).roundToInt()}% clock=${"%.2f".format(motionSpeed)}x")
            // This show's window top, by the same rule as panelParams (it is set there again).
            val top = if (statusBarSnapshot?.isRecycled == false && !oplusDevice) 0 else currentSystemBarInsets().first
            panelWindowTop = top
            val windowSize = Size(
                currentScreenWidthPixels().toFloat(),
                (currentScreenHeightPixels() - top).coerceAtLeast(dp(320)).toFloat(),
            )
            if (animationsEnabled() && fillSpectacleFrame(windowSize, forPrepare = true)) {
                opening.prepare(spectacleFrame)
            }
        }
        exitReturnsToApp = false
        openingPageShowing = true
        cardSlots.clear()
        openClock.floatValue = if (motion != RecentsMotion.CASCADE && animationsEnabled()) 0f else Float.MAX_VALUE
        openedReported = false
        showing = true
        entranceAnchorUptimeMillis = 0L
        entranceFrameAnchorMillis = 0L
        exiting = false
        exitBlurRadius = -1
        exitProgress.floatValue = 0f
        actionsBackdrop.floatValue = 0f
        actionsBackdrop.opticalEffect = null

        val owners = OverlayViewTreeOwners().also { viewTreeOwners = it }

        val scrim = if (style == TaskSwitcherStyle.LIST) {
            View(context).apply {
                setBackgroundColor(0x24000000)
                setOnClickListener { dismiss() }
            }
        } else {
            null
        }
        val panel = ComposeView(context).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(owners)
            setViewTreeSavedStateRegistryOwner(owners)
            setViewTreeViewModelStoreOwner(owners)
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    dismissAnimated()
                    true
                } else {
                    false
                }
            }
            setContent {
                GestureControlTheme(fillWindow = false, panel = true) {
                    when (style) {
                        TaskSwitcherStyle.LIST -> CompactTaskSwitcherPanel()
                        TaskSwitcherStyle.VISUAL_GRID -> VisualTaskSwitcherScreen()
                    }
                }
            }
        }
        val stripOwners = if (statusBarStripHeight > 0) OverlayViewTreeOwners() else null
        val strip = stripOwners?.let { stripViewOwners ->
            ComposeView(context).apply {
                setBackgroundColor(AndroidColor.TRANSPARENT)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setViewTreeLifecycleOwner(stripViewOwners)
                setViewTreeSavedStateRegistryOwner(stripViewOwners)
                setViewTreeViewModelStoreOwner(stripViewOwners)
                setContent { StatusBarStrip() }
            }
        }
        scrimView = scrim
        panelView = panel
        statusBarStripView = strip
        statusBarStripOwners = stripOwners

        runCatching {
            scrim?.let { windowManager.addView(it, fullScreenScrimParams()) }
            windowManager.addView(panel, panelParams())
            strip?.let { windowManager.addView(it, statusBarStripParams()) }
        }.onFailure {
            Log.e(TAG, "Could not add task switcher windows", it)
            runCatching { windowManager.removeView(panel) }
            scrim?.let { runCatching { windowManager.removeView(it) } }
            strip?.let { runCatching { windowManager.removeView(it) } }
            scrimView = null
            panelView = null
            statusBarStripView = null
            showing = false
            owners.destroy()
            viewTreeOwners = null
            stripOwners?.destroy()
            statusBarStripOwners = null
            this.statusBarSnapshot?.takeIf { !it.isRecycled }?.recycle()
            this.statusBarSnapshot = null
            this.statusBarOverlay?.takeIf { !it.isRecycled }?.recycle()
            this.statusBarOverlay = null
            this.backgroundSnapshot?.takeIf { !it.isRecycled }?.recycle()
            this.backgroundSnapshot = null
            this.focusSnapshot?.bitmap?.takeIf { !it.isRecycled }?.recycle()
            this.focusSnapshot = null
            throw it
        }
        owners.resume()
        stripOwners?.resume()
        if (style == TaskSwitcherStyle.VISUAL_GRID) {
            recordBackdropDescription(panel)
        }
        registerBlurEnabledListener(panel)
        registerScreenStateReceiver()
        registerShizuku()
    }

    fun dismiss() {
        if (!showing) return
        Log.d(TAG, "Immediate task-switcher dismissal")
        completeDismiss(immediate = true)
    }

    fun dismissAnimated(reason: String = "user") {
        if (!showing) return
        val flight = launchFlight
        if (flight != null) {
            // The app coming to the front is what ends a flight, not a close.
            if (
                flight.appShownAtUptime < 0L &&
                (reason.startsWith("windows_changed") || reason.startsWith("foreground"))
            ) {
                flight.appShownAtUptime = SystemClock.uptimeMillis()
                Log.d(TAG, "Launch flight: app is up ($reason)")
            }
            return
        }
        if (clearing) return
        startAnimatedExit(reason)
    }

    fun renewHeldExitWait(waitMillis: Long) {
        if (!exitHeld) return
        mainHandler.removeCallbacks(heldExitTimeout)
        mainHandler.postDelayed(heldExitTimeout, waitMillis)
    }

    private fun startAnimatedExit(reason: String) {
        if (style != TaskSwitcherStyle.VISUAL_GRID) {
            dismiss()
            return
        }
        if (exiting) return
        if (reason == "user") {
            if (exitHeld) return
            val wait = if (!exitWaited && wantsReturnPicture) returnPictureComing?.invoke() ?: 0L else 0L
            if (wait > 0L) {
                // the closing plays back into that picture: a short wait, not a plain close (which would bare
                // Pixel's own Recents, or play no closing at all)
                exitHeld = true
                exitHeldAtUptime = SystemClock.uptimeMillis()
                mainHandler.postDelayed(heldExitTimeout, wait)
                return
            }
        } else if (exitHeld) {
            exitHeld = false
            mainHandler.removeCallbacks(heldExitTimeout)
        }
        Log.i(TAG, "Animated task-switcher dismissal: $reason")
        lastExitReason = reason
        lastExitAtUptime = SystemClock.uptimeMillis()
        if (reason == "user") installReturnPicture("closing") else dropReturnPicture()
        // Tapping outside goes back to the app you were in, so its card grows back into it.
        val originSlot = openingTaskId?.let { cardSlots[it] }
        exitReturnsToApp = (
            motion.growsFromApp && openingPicture != null && reason == "user" &&
                originSlot != null && rootSize != IntSize.Zero &&
                originSlot.overlaps(androidx.compose.ui.geometry.Rect(0f, 0f, rootSize.width.toFloat(), rootSize.height.toFloat()))
            ) || (spectacle != null && spectaclePicture != null && reason == "user" && launchFlight == null && openingPageShowing)
        heldTap?.let(mainHandler::removeCallbacks)
        heldTap = null
        // Fade the content, tint, and blur out inside the window first, then remove the empty
        // window. The fallback removes it even if no frame is drawn (for example, screen off).
        exiting = true
        dropWindowExitAnimations()
        mainHandler.postDelayed(exitFallback, exitDurationMillis() + EXIT_FALLBACK_GRACE_MILLIS)
    }

    /**
     * The closing animation empties the windows itself, so Android's own window exit animation
     * (fade, shrink to 92%, slide down) must not play when they are removed: it animated whatever
     * was left, the captured status bar, which dropped down the screen as a ghost under the real
     * one (2026-10-08). Set as the closing starts, so the change has reached the window manager
     * long before the windows are removed.
     */
    private fun dropWindowExitAnimations() {
        listOfNotNull(panelView, statusBarStripView).forEach { window ->
            val current = window.layoutParams as? WindowManager.LayoutParams ?: return@forEach
            if (current.windowAnimations == 0) return@forEach
            val params = WindowManager.LayoutParams().apply {
                copyFrom(current)
                windowAnimations = 0
            }
            runCatching { windowManager.updateViewLayout(window, params) }
                .onFailure { Log.w(TAG, "Could not drop the window exit animation", it) }
        }
    }

    private fun exitDurationMillis(): Long =
        (VisualRecentsMotion.exitMillis(motion) / motionSpeed).roundToLong()

    private fun animationsEnabled(): Boolean = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }.getOrDefault(true)

    /** Whether this close is holding (or will hold) an opaque cover until the live screen settles underneath. */
    val waitsForLiveScreen: Boolean
        get() = showing && exiting && (holdLastFrame || frameHeld)

    /** A tap outside is waiting for the picture to close back into (nothing has moved yet). */
    val tapWaitsForPicture: Boolean
        get() = showing && exitHeld

    /** A held cover is up and touches go through it to the screen underneath. */
    val heldFramePassesTouches: Boolean
        get() = showing && exiting && heldFramePassing

    /**
     * The screen under the closing's cover is safe to touch again (Pixel's launcher has left its Recents) though
     * the cover stays until that screen stands still: from the last frame of the closing on, touches go through.
     */
    fun passTouchesUnderHeldFrame() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (!showing) return
        heldFramePassAsked = true
        applyHeldFramePass()
    }

    private fun applyHeldFramePass() {
        if (!heldFramePassAsked || heldFramePassing || !frameHeld) return
        heldFramePassing = true
        listOfNotNull(panelView, statusBarStripView).forEach { view ->
            val current = view.layoutParams as? WindowManager.LayoutParams ?: return@forEach
            if (current.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0) return@forEach
            val params = WindowManager.LayoutParams().apply {
                copyFrom(current)
                flags = current.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            }
            runCatching { windowManager.updateViewLayout(view, params) }
                .onFailure { Log.w(TAG, "Could not let touches through the held cover", it) }
        }
        Log.i(TAG, "Closing's last frame lets touches through ${SystemClock.uptimeMillis() - frameHeldAtUptime} ms after it was held")
    }

    /** Something new starts under a held cover (another Recents swipe, an app opened under it): it goes at once. */
    fun dropHeldFrame(why: String): Boolean {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (!showing || !exiting || !(frameHeld || fadingHeldFrame)) return false
        val heldFor = SystemClock.uptimeMillis() - frameHeldAtUptime
        completeDismiss(immediate = true)
        Log.i(TAG, "Closing's last frame dropped after $heldFor ms: $why")
        return true
    }

    /** Marks the upcoming close as using a cached/pre-fetched picture, holding an opaque cover if needed. */
    fun markClosingIntoKept(holdUntilLive: Boolean) {
        closedIntoKept = true
        holdLastFrame = holdUntilLive
    }

    /**
     * Pre-fetches the full-screen TaskSnapshot for [packageName] in the background (for Pixel's
     * native Recents gesture opened over an app, so an early empty-space tap can roll immediately).
     */
    fun prefetchOpeningAppPicture(packageName: String, onReady: (Bitmap, android.graphics.Rect) -> Unit) {
        val service = privilegedService ?: return
        val list = presentedVisualTasks ?: tasks
        val task = list.firstOrNull { it.packageName == packageName }
            ?: openingTaskId?.let { id -> list.firstOrNull { it.taskId == id } }
            ?: return
        val screenW = currentScreenWidthPixels()
        val screenH = currentScreenHeightPixels()
        if (screenW <= 0 || screenH <= 0) return
        val taskId = task.taskId
        Thread {
            val started = SystemClock.uptimeMillis()
            val bytes = runCatching {
                service.getRecentTaskScreen(taskId, screenW, screenH)
            }.getOrNull()
            if (bytes == null || bytes.isEmpty()) return@Thread
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@Thread
            val scaled = if (decoded.width == screenW && decoded.height == screenH) {
                decoded
            } else {
                val out = Bitmap.createScaledBitmap(decoded, screenW, screenH, true)
                if (out !== decoded) decoded.recycle()
                out
            }
            val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching { scaled.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()?.also {
                    scaled.recycle()
                } ?: scaled
            } else {
                scaled
            }
            Log.d(TAG, "Pre-fetched app return picture for $packageName (${bitmap.width}x${bitmap.height}) in ${SystemClock.uptimeMillis() - started}ms")
            mainHandler.post {
                if (showing && !exiting) {
                    onReady(bitmap, android.graphics.Rect(0, 0, screenW, screenH))
                } else {
                    bitmap.takeIf { !it.isRecycled }?.recycle()
                }
            }
        }.start()
    }

    /** The live screen underneath is settled: dissolve any held cover onto it. */
    fun releaseHeldFrame(why: String) {
        check(Looper.myLooper() == Looper.getMainLooper())
        holdLastFrame = false
        if (!frameHeld || fadingHeldFrame) return
        mainHandler.removeCallbacks(heldFrameTimeout)
        val heldFor = SystemClock.uptimeMillis() - frameHeldAtUptime
        Log.i(TAG, "Closing's last frame held $heldFor ms: $why")
        fadeOutHeldFrame(why)
    }

    private fun fadeOutHeldFrame(why: String) {
        if (!showing || !exiting || fadingHeldFrame) return
        fadingHeldFrame = true
        frameHeld = true
        val views = listOfNotNull(panelView, statusBarStripView)
        if (views.isEmpty() || !animationsEnabled()) {
            completeDismiss(immediate = true)
            Log.i(TAG, "Closed ${SystemClock.uptimeMillis() - lastExitAtUptime} ms after the tap ($why)")
            return
        }
        views.forEachIndexed { index, view ->
            view.animate().alpha(0f).setDuration(if (heldFramePassing) HELD_FRAME_REST_FADE_MILLIS else HELD_FRAME_FADE_MILLIS).apply {
                if (index == 0) withEndAction {
                    if (showing && exiting) {
                        val total = SystemClock.uptimeMillis() - lastExitAtUptime
                        completeDismiss(immediate = true)
                        Log.i(TAG, "Closed $total ms after the tap ($why)")
                    }
                }
            }.start()
        }
    }

    private fun finishAnimatedExit() {
        mainHandler.removeCallbacks(exitFallback)
        if (!showing || !exiting) return
        if (frameHeld || fadingHeldFrame) return
        if (holdLastFrame) {
            frameHeld = true
            frameHeldAtUptime = SystemClock.uptimeMillis()
            mainHandler.postDelayed(heldFrameTimeout, HELD_FRAME_MAX_MILLIS)
            Log.i(TAG, "Closing's last frame held ${frameHeldAtUptime - lastExitAtUptime} ms after the tap, until the screen under it is back")
            applyHeldFramePass()
            return
        }
        if (closedIntoKept) {
            fadeOutHeldFrame("live screen arrived during roll")
            return
        }
        completeDismiss(immediate = true)
    }

    // ...then the screen behind comes into focus: the cards leave first, and the blur and tint
    // hold until about half of them have gone, so the app underneath never shows sharp behind
    // cards that are still on screen.
    private fun exitContentProgress(fraction: Float): Float =
        EntranceEasing.transform((fraction / EXIT_CONTENT_SHARE).coerceIn(0f, 1f))

    private fun exitBackdropProgress(fraction: Float): Float {
        // Closing back into the app, Mosaic draws the app over the backdrop until the window goes:
        // the screen behind must not come back under it (the live app would show in every seam).
        if (exitReturnsToApp && spectacle === MosaicOpening && MosaicOpening.holdsBackdropReturning()) return 0f
        // Fan likewise: the app's card grows back over the backdrop until the window goes.
        if (exitReturnsToApp && spectacle === FanOpening && FanOpening.holdsBackdropReturning()) return 0f
        // Time stack likewise: its stack stands over the wallpaper until the front pane is the app.
        if (exitReturnsToApp && spectacle === TimeStackOpening && TimeStackOpening.holdsBackdropReturning()) return 0f
        // Crane down likewise: its panes stand over the wallpaper until the front pane is the app.
        if (exitReturnsToApp && spectacle === CraneOpening && CraneOpening.holdsBackdropReturning()) return 0f
        // Corridor likewise: its hallway covers the wallpaper until the pane is the app.
        if (exitReturnsToApp && spectacle === CorridorOpening && CorridorOpening.holdsBackdropReturning()) return 0f
        if (exitReturnsToApp && spectacle is ContinuousOpening && (spectacle as ContinuousOpening).holdsBackdropReturning()) return 0f
        if (exitReturnsToApp && spectacle is GalleryOpening && (spectacle as GalleryOpening).holdsBackdropReturning()) return 0f
        return EntranceEasing.transform(VisualRecentsMotion.backdropExit(motion, fraction, focusPulls()))
    }

    /**
     * Whether the screen behind comes back by losing its blur (a focus pull) rather than by a
     * blurred picture fading out. A focus pull reads well behind the departing cards, so it starts
     * earlier.
     */
    private fun focusPulls(): Boolean = when (backdrop) {
        TaskSwitcherBackdrop.SYSTEM_BLUR -> true
        TaskSwitcherBackdrop.SNAPSHOT_BLUR -> useRenderEffectSnapshot || usableFocusSnapshot() != null
        TaskSwitcherBackdrop.DIM -> false
    }

    private fun usableFocusSnapshot(): TaskSwitcherFocusSnapshot? =
        focusSnapshot?.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !it.bitmap.isRecycled }

    /** Unwinds the system blur behind the window in step with the closing animation. */
    private fun applyExitBlur(progress: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (backdrop != TaskSwitcherBackdrop.SYSTEM_BLUR) return
        val panel = panelView ?: return
        val currentParams = panel.layoutParams as? WindowManager.LayoutParams ?: return
        val radius = (systemBlurRadius() * (1f - progress)).roundToInt()
        if (radius == exitBlurRadius) return
        exitBlurRadius = radius
        val params = WindowManager.LayoutParams().apply {
            // Only change blur, exactly as updateBackdrop() does, and skip the window exit
            // animation: the content is already gone by the time the window is removed.
            copyFrom(currentParams)
            setBlurBehindRadius(radius)
            windowAnimations = 0
        }
        runCatching { windowManager.updateViewLayout(panel, params) }
            .onFailure { Log.w(TAG, "Could not update closing blur", it) }
    }

    private fun completeDismiss(immediate: Boolean) {
        // Closing with the strip open keeps Visual Recents as it is; no saved setup changes.
        if (lookStripOpen) lookStripOpen = false
        mainHandler.removeCallbacks(endDotDeleteAsk)
        mainHandler.removeCallbacks(endStripNote)
        showing = false
        exitHeld = false
        exitWaited = false
        holdLastFrame = false
        closedIntoKept = false
        frameHeld = false
        fadingHeldFrame = false
        heldFramePassAsked = false
        heldFramePassing = false
        mainHandler.removeCallbacks(heldFrameTimeout)
        listOfNotNull(panelView, statusBarStripView).forEach { view ->
            view.animate().cancel()
            view.alpha = 1f
        }
        mainHandler.removeCallbacks(heldExitTimeout)
        mainHandler.removeCallbacks(exitFallback)
        mainHandler.removeCallbacks(launchFallback)
        heldTap?.let(mainHandler::removeCallbacks)
        heldTap = null
        launchFlight = null
        clearing = false
        releaseOpeningPicture()
        exitReturnsToApp = false
        exiting = false
        unregisterBlurEnabledListener()
        unregisterScreenStateReceiver()
        panelView?.let { panel ->
            runCatching {
                if (immediate) windowManager.removeViewImmediate(panel)
                else windowManager.removeView(panel)
            }
        }
        scrimView?.let { scrim ->
            runCatching {
                if (immediate) windowManager.removeViewImmediate(scrim)
                else windowManager.removeView(scrim)
            }
        }
        statusBarStripView?.let { strip ->
            runCatching {
                if (immediate) windowManager.removeViewImmediate(strip)
                else windowManager.removeView(strip)
            }
        }
        panelView = null
        scrimView = null
        statusBarStripView = null
        viewTreeOwners?.destroy()
        viewTreeOwners = null
        statusBarStripOwners?.destroy()
        statusBarStripOwners = null
        statusBarSnapshot?.takeIf { !it.isRecycled }?.recycle()
        statusBarSnapshot = null
        statusBarOverlay?.takeIf { !it.isRecycled }?.recycle()
        statusBarOverlay = null
        backgroundSnapshot?.takeIf { !it.isRecycled }?.recycle()
        backgroundSnapshot = null
        focusSnapshot?.bitmap?.takeIf { !it.isRecycled }?.recycle()
        focusSnapshot = null
        presentedVisualTasks = null
        presentedPendingThumbnailTaskIds = emptySet()
        pendingAppActionsTask = null
        showActiveApps = false
        refreshCacheAfterForegroundChange()
    }

    fun release(removePrivilegedService: Boolean = false) {
        dismiss()
        if (wallpaperBackdropHolder.isInitialized()) wallpaperBackdrop.release()
        unregisterBlurEnabledListener()
        unregisterScreenStateReceiver()
        unregisterShizuku(removePrivilegedService)
    }

    @Composable
    private fun CompactTaskSwitcherPanel() {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp)
                .shadow(18.dp, RoundedCornerShape(26.dp), clip = false)
                .panelGlass(RoundedCornerShape(26.dp), alpha = 0.94f)
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
                    RoundedCornerShape(26.dp),
                ),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                when {
                    loading -> LoadingContent()
                    tasks.isEmpty() -> EmptyContent()
                    else -> TaskList()
                }
            }
        }
    }

    /**
     * Entrance progress (0 to 1) for content composed while Visual Recents is opening. It only
     * changes how already-laid-out content is drawn; the window, blur, and snapshots arrive exactly
     * as before. Content composed later (such as swiping to another page) starts settled.
     */
    @Composable
    private fun rememberEntranceProgress(delayMillis: Int, durationMillis: Int): State<Float> {
        val animate = remember {
            val now = SystemClock.uptimeMillis()
            if (entranceAnchorUptimeMillis == 0L) entranceAnchorUptimeMillis = now
            now - entranceAnchorUptimeMillis < ENTRANCE_WINDOW_MILLIS && animationsEnabled()
        }
        val progress = remember { mutableFloatStateOf(if (animate) 0f else 1f) }
        if (animate) {
            LaunchedEffect(Unit) {
                // Every element shares the first frame's time as its zero, so the stagger stays
                // exact even if later elements compose a frame late.
                val firstFrame = withFrameMillis { it }
                if (entranceFrameAnchorMillis == 0L) entranceFrameAnchorMillis = firstFrame
                val startAt = entranceFrameAnchorMillis + (delayMillis / motionSpeed).roundToLong()
                val duration = durationMillis / motionSpeed
                while (true) {
                    val frame = withFrameMillis { it }
                    val fraction = ((frame - startAt).toFloat() / duration).coerceIn(0f, 1f)
                    progress.floatValue = EntranceEasing.transform(fraction)
                    if (fraction >= 1f) break
                }
            }
        }
        return progress
    }

    @Composable
    private fun VisualTaskSwitcherScreen() {
        val visualTasks = presentedVisualTasks ?: tasks
        var pagerIndicator by remember { mutableStateOf(TaskPagerIndicator()) }
        val screenWidthDp =
            currentScreenWidthPixels() / context.resources.displayMetrics.density
        val screenHeightDp =
            currentScreenHeightPixels() / context.resources.displayMetrics.density
        // The upright layouts use the whole height; the grids keep their roomy top.
        val topSpacerWeight = if (layout.portraitPreviews) {
            0.04f
        } else {
            taskSwitcherTopSpacerWeight(screenWidthDp, screenHeightDp)
        }
        val contentWeight = 1f - topSpacerWeight
        val backdropEntrance by rememberEntranceProgress(delayMillis = 0, durationMillis = 320)
        val headerEntrance by rememberEntranceProgress(delayMillis = 0, durationMillis = 380)
        // Keep frame-clock reads out of composition: the draw layers consume the clock
        // without rebuilding the whole screen on every opening frame.
        LaunchedEffect(motion, openingClockRun) {
            if (openClock.floatValue < openingClockLimit) {
                var last = withFrameMillis { it }
                var elapsed = 0f
                while (true) {
                    val frame = withFrameMillis { it }
                    elapsed += (frame - last).toFloat().coerceAtMost(VisualRecentsMotion.MAX_FRAME_STEP_MILLIS) * motionSpeed
                    last = frame
                    if (elapsed >= openingClockLimit) {
                        openClock.floatValue = Float.MAX_VALUE
                        reportOpened()
                        break
                    }
                    openClock.floatValue = elapsed
                    // A spectacle has landed well before the clock ends (busyFor knows its Pace).
                    val landed = spectacle
                    if (landed != null && landed.busyFor(elapsed, spectacleDials, spectaclePicture != null) <= 0f) reportOpened()
                }
            }
        }
        if (exiting) {
            LaunchedEffect(Unit) {
                val exitMillis = exitDurationMillis().toFloat()
                val start = withFrameMillis { it }
                while (true) {
                    val frame = withFrameMillis { it }
                    val fraction = ((frame - start).toFloat() / exitMillis).coerceIn(0f, 1f)
                    exitProgress.floatValue = fraction
                    applyExitBlur(exitBackdropProgress(fraction))
                    if (fraction >= 1f) break
                }
                finishAnimatedExit()
            }
        }
        launchFlight?.let { flight -> LaunchFlightClock(flight) }
        if (clearing) ClearSweepClock()
        if ((cardLook == RecentsCardLook.SLAB || cardLook == RecentsCardLook.FROST) && glassLightSpeed > 0f) {
            LaunchedEffect(Unit) {
                var last = withFrameMillis { it }
                while (true) {
                    val frame = withFrameMillis { it }
                    glassClock.floatValue += (frame - last).coerceAtMost(50L) / 1000f * glassLightSpeed
                    last = frame
                }
            }
        }
        if (bodyCardsLive() && bodyMoves) {
            // The body looks follow the phone's tilt, so they draw every frame while this shows.
            DisposableEffect(Unit) {
                cardTilt.start()
                onDispose { cardTilt.stop() }
            }
            LaunchedEffect(Unit) {
                var last = withFrameMillis { it }
                while (true) {
                    val frame = withFrameMillis { it }
                    cardTilt.advance(cardTiltStrength)
                    bodyClock.floatValue += (frame - last).coerceAtMost(50L) / 1000f
                    last = frame
                }
            }
        }
        val clearAll = clearAllPlacement(visualTasks)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { rootSize = it }
                .graphicsLayer { alpha = 1f - handoffFade.floatValue },
        ) {
          // Everything Recents draws of its own (backdrop, cards, pills) sits in one layer, so a
          // spectacle opening's effect (Glass swell's lens) can bend all of it at once.
          Box(
              modifier = Modifier
                  .fillMaxSize()
                  .pointerInput(Unit) {
                      // Only watches: where each touch lands, for a tap on a card body mid-opening.
                      awaitPointerEventScope {
                          while (true) {
                              val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                              event.changes.firstOrNull { it.pressed && !it.previousPressed }?.let { lastDownPoint = it.position }
                          }
                      }
                  }
                  .graphicsLayer { applySpectacleEffect() },
          ) {
            val sliceModifier = if (wallpaperBackground) {
                // The wallpaper picture is the whole screen; show the part under this window.
                Modifier.screenSlice(panelWindowTop, snapshotScreenHeight)
            } else if (statusBarStripHeight > 0) {
                Modifier.screenSlice(statusBarStripHeight, snapshotScreenHeight)
            } else {
                Modifier
            }
            val focus = usableFocusSnapshot()?.takeIf {
                backdrop == TaskSwitcherBackdrop.SNAPSHOT_BLUR && !useRenderEffectSnapshot
            }
            val closing by remember { derivedStateOf { exitProgress.floatValue > 0f } }
            if (focus != null && closing) {
                // Under the blurred picture: the same screen, sharp, with a blur that shrinks to
                // nothing. The picture above hands over to it, then it comes into focus.
                Image(
                    bitmap = remember(focus) { focus.bitmap.asImageBitmap() },
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().then(sliceModifier).graphicsLayer {
                        val pulled = exitBackdropProgress(exitProgress.floatValue)
                        alpha = 1f - ((pulled - 0.86f) / 0.14f).coerceIn(0f, 1f)
                        val radius = focus.blurRadiusPx * FOCUS_BLUR_MATCH * (1f - pulled)
                        renderEffect = if (radius > 0.5f) BlurEffect(radius, radius, TileMode.Clamp) else null
                    },
                    contentScale = ContentScale.FillBounds,
                )
            }
            backgroundSnapshot?.takeIf {
                backdrop == TaskSwitcherBackdrop.SNAPSHOT_BLUR && !it.isRecycled
            }?.let { snapshot ->
                Image(
                    bitmap = snapshot.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().then(sliceModifier).graphicsLayer {
                        val pulled = exitBackdropProgress(exitProgress.floatValue)
                        alpha = when {
                            focus != null -> 1f - (pulled / 0.22f).coerceIn(0f, 1f)
                            useRenderEffectSnapshot -> 1f - ((pulled - 0.86f) / 0.14f).coerceIn(0f, 1f)
                            else -> 1f - pulled
                        }
                        if (useRenderEffectSnapshot) {
                            // Samsung blurs this picture as it draws, so closing simply lets the
                            // blur go and the slight zoom that hides its soft edges settle.
                            val scale = 1f + 0.10f * (1f - pulled)
                            scaleX = scale
                            scaleY = scale
                            val radius = (32f * appearance.blurPercent / 50f).dp.toPx() * (1f - pulled)
                            renderEffect = if (radius > 0.5f) BlurEffect(radius, radius, TileMode.Clamp) else null
                        }
                    },
                    contentScale = ContentScale.FillBounds,
                )
            }
            val tintDarkness = when {
                backdrop == TaskSwitcherBackdrop.DIM -> 0.78f
                else -> appearance.darknessPercent / 100f
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    // The snapshot backdrop is drawn fully from the first frame; only its tint
                    // deepens, starting halfway so no frame shows cards over a sharp screen.
                    .graphicsLayer {
                        alpha = (if (spectacle === GlassSwellOpening) 1f else 0.5f + 0.5f * backdropEntrance) *
                            (1f - exitBackdropProgress(exitProgress.floatValue))
                        spectacleBackdropShade = alpha * tintDarkness
                    }
                    .background(Color.Black.copy(alpha = tintDarkness)),
            )
            // Keep the original status-icon brightness above the backdrop tint. Transparent
            // SystemUI pixels let the same blurred, tinted wallpaper continue right to the top.
            statusBarOverlay?.takeIf { !it.isRecycled && statusBarStripHeight == 0 }?.let { overlay ->
                Image(
                    bitmap = overlay.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((overlay.height / context.resources.displayMetrics.density).dp)
                        .align(Alignment.TopCenter),
                    contentScale = ContentScale.FillBounds,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .emptySpotTaps(),
            )
            if (motion == RecentsMotion.WARP) {
                Canvas(Modifier.fillMaxSize()) {
                    with(VisualRecentsMotion) {
                        drawWarpStreaks(
                            opening = !exiting,
                            time = openClock.floatValue,
                            exit = exitProgress.floatValue,
                            strokeDp = 1.6f,
                        )
                    }
                }
            }
            if (motion == RecentsMotion.DEVELOP) {
                // Its band of light, behind the cards: it shows between them and through the
                // ones still coming into focus.
                Canvas(Modifier.fillMaxSize()) {
                    with(VisualRecentsMotion) { drawDevelopBand(opening = !exiting, time = openClock.floatValue) }
                }
            }
            if (motion == RecentsMotion.DROPLETS) {
                // The drops the cards come out of, as one body of goo behind them.
                Canvas(Modifier.fillMaxSize()) {
                    val opening = !exiting
                    val time = openClock.floatValue
                    val exit = exitProgress.floatValue
                    if (opening && time >= openingClockLimit) return@Canvas
                    if (!opening && exit >= 1f) return@Canvas
                    val m = VisualRecentsMotion
                    val drops = RecentsGoo.drops
                    drops.fill(0f)
                    m.dropletPool(gooDrop, size, density, opening, time, exit)
                    drops[0] = gooDrop.x; drops[1] = gooDrop.y; drops[2] = gooDrop.radius; drops[3] = gooDrop.weight
                    var n = 1
                    for (slot in cardSlots.values) {
                        if (n >= RecentsGoo.MAX_DROPS) break
                        m.droplet(gooDrop, slot, size, density, opening, time, exit * m.exitMillis(motion), flip = n % 2 == 0)
                        drops[n * 4] = gooDrop.x; drops[n * 4 + 1] = gooDrop.y; drops[n * 4 + 2] = gooDrop.radius; drops[n * 4 + 3] = gooDrop.weight
                        n++
                    }
                    with(RecentsGoo) { drawGoo() }
                }
            }
            spectacle?.let { opening ->
                // A spectacle opening's shadows on the wallpaper, behind the cards.
                Canvas(Modifier.fillMaxSize()) {
                    if (fillSpectacleFrame(size)) with(opening) { drawUnder(spectacleFrame) }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (motion != RecentsMotion.CASCADE) return@graphicsLayer
                        // Closing mirrors opening: the grid softly sinks and fades first...
                        val exit = exitContentProgress(exitProgress.floatValue)
                        alpha = 1f - exit
                        val scale = 1f - 0.06f * exit
                        scaleX = scale
                        scaleY = scale
                        translationY = exit * 20.dp.toPx()
                    }
                    .recentsBackdropBlur(actionsBackdrop)
                    .padding(horizontal = 14.dp, vertical = 16.dp),
            ) {
                Spacer(Modifier.weight(topSpacerWeight))
                Box(
                    modifier = Modifier.spectacleChromeTransform().graphicsLayer {
                        if (motion == RecentsMotion.CASCADE) {
                            alpha = ENTRANCE_START_ALPHA + (1f - ENTRANCE_START_ALPHA) * headerEntrance
                            translationY = (1f - headerEntrance) * 8.dp.toPx()
                        } else if (spectacle != null) {
                            alpha = spectacleChromeAlpha()
                            translationY = spectacleChromeLiftDp().dp.toPx()
                        } else {
                            applyHeaderMotion()
                        }
                        alpha *= chromeAlpha()
                    },
                ) {
                    VisualTaskSwitcherHeader(pagerIndicator, clearAllInHeader = clearAll == RecentsClearAllPlace.TOP)
                }
                Spacer(Modifier.height(12.dp))
                when {
                    presentedVisualTasks == null && loading ->
                        LoadingContent(Modifier.weight(contentWeight))
                    visualTasks.isEmpty() -> EmptyContent(Modifier.weight(contentWeight))
                    else -> when (layout) {
                        RecentsLayout.GRID, RecentsLayout.SPOTLIGHT -> TaskGrid(
                            visualTasks = visualTasks,
                            modifier = Modifier.weight(contentWeight),
                            spotlight = layout == RecentsLayout.SPOTLIGHT,
                            onPagerStateChanged = { pageCount, currentPage ->
                                val nextIndicator = TaskPagerIndicator(pageCount, currentPage)
                                if (pagerIndicator != nextIndicator) pagerIndicator = nextIndicator
                            },
                        )
                        RecentsLayout.TALL -> TallTaskGrid(visualTasks, Modifier.weight(contentWeight))
                        RecentsLayout.FAN -> TaskFan(visualTasks, Modifier.weight(contentWeight))
                    }
                }
            }
            if (motion.growsFromApp && openingPicture != null) OpeningAppPicture()
            if (lookStripOpen) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = navigationInsetDp().dp + 6.dp, start = 8.dp, end = 8.dp),
                ) { VisualRecentsLookStrip() }
            } else if (clearAll == RecentsClearAllPlace.BOTTOM) {
                ClearAllButton(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = navigationInsetDp().dp + CLEAR_ALL_BOTTOM_GAP_DP.dp),
                )
            }
            spectacle?.let { opening ->
                // A spectacle opening's own body over the grid: the app as slabs.
                Canvas(Modifier.fillMaxSize()) {
                    if (fillSpectacleFrame(size)) with(opening) { drawOver(spectacleFrame) }
                }
            }
          }
            // Explicit opaque destination cover for immediate close into a cached/pre-fetched picture:
            // stays 100% solid past exitProgress == 1f while Pixel's own Recents finishes leaving underneath
            // (fixing build 653's empty held frame that let Pixel's left-slide show through), and absorbs touches.
            val holdCover = (spectaclePicture ?: openingPicture)?.takeIf {
                frameHeld || fadingHeldFrame || (exiting && (holdLastFrame || closedIntoKept) && exitProgress.floatValue >= 0.985f)
            }
            if (holdCover != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                        },
                ) {
                    Image(
                        bitmap = holdCover,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.FillBounds,
                    )
                }
            } else if (exiting) {
                // Consume taps while the closing roll is already playing so a double-tap cannot launch a card.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                        },
                )
            }
            launchFlight?.let { flight -> LaunchPicture(flight) }
            AppActionsMenu()
            ActiveAppsPanel(
                visible = showActiveApps,
                apps = activeApps,
                stopping = stoppingActiveApps,
                nowElapsed = remember(showActiveApps, activeApps) { SystemClock.elapsedRealtime() },
                onStop = ::stopActiveApp,
                onOpen = ::openActiveApp,
                onOpenSystemView = ::openSystemActiveApps,
                onDismiss = { showActiveApps = false },
            )
        }
    }

    private val cardPose = CardPose()
    private val gooDrop = VisualRecentsMotion.Droplet()

    /** One card's place in the chosen opening or closing. */
    private fun GraphicsLayerScope.applyCardMotion(
        taskId: Int,
        index: Int,
        count: Int,
        columns: Int,
        openingPage: Boolean,
        currentPage: Boolean,
    ) {
        val closing = exiting
        if (closing && !currentPage) return
        val clock = openClock.floatValue
        if (!closing && (!openingPage || clock >= openingClockLimit)) return
        val slot = cardSlots[taskId]
        if (slot == null || rootSize == IntSize.Zero) {
            if (!closing) alpha = 0f
            return
        }
        val safeColumns = columns.coerceAtLeast(1)
        val originId = openingTaskId
        VisualRecentsMotion.pose(
            origin = originId?.let { cardSlots[it] },
            originPreview = originId?.let { shownCardBounds(it) },
            isOrigin = taskId == originId,
            returning = exitReturnsToApp,
            pictureShown = if (spectacle != null) spectaclePicture != null else !closing && appPictureShown(),
            pose = cardPose,
            motion = motion,
            opening = !closing,
            time = clock,
            exit = exitProgress.floatValue,
            slot = slot,
            index = index,
            count = count,
            row = index / safeColumns,
            column = index % safeColumns,
            rows = (count + safeColumns - 1) / safeColumns,
            bounds = Size(rootSize.width.toFloat(), rootSize.height.toFloat()),
            density = density,
            strength = motionStrength,
            thumb = if (spectacle != null) spectacleThumbPoint(Size(rootSize.width.toFloat(), rootSize.height.toFloat())) else null,
            dials = spectacleDials,
        )
        translationX = cardPose.translationX
        translationY = cardPose.translationY
        scaleX = cardPose.scaleX
        scaleY = cardPose.scaleY
        rotationZ = cardPose.rotationZ
        rotationX = cardPose.rotationX
        rotationY = cardPose.rotationY
        alpha = cardPose.alpha
        if (cardPose.rotationY != 0f || cardPose.rotationX != 0f) {
            cameraDistance = if (spectacle === GlassSwellOpening) {
                GlassSwellOpening.CAMERA_DISTANCE
            } else if (spectacle === RippleOpening) {
                RippleOpening.CAMERA_DISTANCE
            } else {
                VisualRecentsMotion.FLIP_CAMERA_DISTANCE
            }
        }
        transformOrigin = TransformOrigin(0.5f, cardPose.pivotY)
        // Develop: out of focus until the band has passed it.
        val blur = cardPose.blur * density
        renderEffect = if (blur > 0.5f) androidx.compose.ui.graphics.BlurEffect(blur, blur, androidx.compose.ui.graphics.TileMode.Decal) else null
    }

    private fun GraphicsLayerScope.applyHeaderMotion() {
        val m = VisualRecentsMotion
        if (exiting) {
            alpha = 1f - m.fraction(exitProgress.floatValue, 0f, 0.35f)
            return
        }
        val shown = m.EmphasizedDecelerate.transform(
            m.fraction(openClock.floatValue, m.HEADER_DELAY_MILLIS, m.HEADER_MILLIS),
        )
        alpha = shown
        translationY = (1f - shown) * 8.dp.toPx()
    }

    /**
     * ColorOS's status bar: the top slice of the panel's blurred backdrop, the same tint, and
     * SystemUI's captured icons, in a window only as tall as the status bar.
     */
    @Composable
    private fun StatusBarStrip() {
        val backdropEntrance by rememberEntranceProgress(delayMillis = 0, durationMillis = 320)
        Box(
            modifier = Modifier
                .fillMaxSize()
                // While an app opens, the real status bar shows through as its picture grows.
                .graphicsLayer {
                    alpha = if (launchFlight != null) {
                        1f - RecentsLaunchMotion.progress(launch, launchClock.floatValue)
                    } else {
                        1f
                    }
                }
                .emptySpotTaps(),
        ) {
            backgroundSnapshot?.takeIf { !it.isRecycled }?.let { snapshot ->
                Image(
                    bitmap = snapshot.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .screenSlice(0, snapshotScreenHeight)
                        .graphicsLayer {
                            alpha = 1f - exitBackdropProgress(exitProgress.floatValue)
                        },
                    contentScale = ContentScale.FillBounds,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = (if (spectacle === GlassSwellOpening) 1f else 0.5f + 0.5f * backdropEntrance) *
                            (1f - exitBackdropProgress(exitProgress.floatValue))
                    }
                    .background(Color.Black.copy(alpha = appearance.darknessPercent / 100f)),
            )
            statusBarOverlay?.takeIf { !it.isRecycled }?.let { overlay ->
                Image(
                    bitmap = overlay.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((overlay.height / context.resources.displayMetrics.density).dp)
                        .align(Alignment.TopCenter),
                    contentScale = ContentScale.FillBounds,
                )
            }
        }
    }

    /** Test hook: opens an app menu on the [taskIndex]-th visible card in [look] without changing Settings. */
    fun openTestAppActionsMenu(look: RecentAppActionsLook?, taskIndex: Int): Boolean {
        val visibleTasks = presentedVisualTasks ?: tasks
        val task = visibleTasks.getOrNull(taskIndex.coerceAtLeast(0)) ?: run {
            // On an emulator without Shiiki, synthesize one sample task with a real app icon and
            // 4:3 preview so the full-screen native AGSL menu can still be inspected visually.
            val iconBmp = runCatching {
                context.packageManager.getApplicationIcon(context.packageName).toBitmap(144, 144).asImageBitmap()
            }.getOrNull() ?: return false
            val thumbBmp = android.graphics.Bitmap.createBitmap(400, 300, android.graphics.Bitmap.Config.ARGB_8888).apply {
                val c = android.graphics.Canvas(this)
                c.drawColor(0xFF1A2234.toInt())
                val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                p.color = 0xFF334768.toInt()
                c.drawRoundRect(28f, 26f, 240f, 64f, 14f, 14f, p)
                p.color = 0xFF28344B.toInt()
                for (r in 0 until 3) c.drawRoundRect(28f, 88f + r * 66f, 372f, 138f + r * 66f, 18f, 18f, p)
            }.asImageBitmap()
            val syntheticId = -900 - taskIndex.coerceIn(0, 11)
            val col = taskIndex.coerceAtLeast(0) % 3
            val left = 37f + col * 346f
            taskCardBounds[syntheticId] = androidx.compose.ui.geometry.Rect(left, 729f, left + 313f, 1044f)
            RecentTaskApp(
                taskId = syntheticId,
                packageName = context.packageName,
                className = "MainActivity",
                label = if (col == 2) "Google Play" else "YT Music",
                icon = iconBmp,
                thumbnail = thumbBmp,
            )
        }
        if (look != null) appActionsLook = look
        pendingAppActionsTask = task
        return true
    }

    /** Test hook: closes an open app menu cleanly. */
    fun closeTestAppActionsMenu() {
        pendingAppActionsTask = null
    }

    /** The menu for the app whose name was tapped; it stays composed while it animates away. */
    @Composable
    private fun AppActionsMenu() {
        val pending = pendingAppActionsTask
        val retained = remember { arrayOfNulls<RecentTaskApp>(1) }
        if (pending != null) retained[0] = pending
        val task = retained[0] ?: return
        val windowAction = recentTaskWindowAction(Build.MANUFACTURER, Build.BRAND)
        // The two switches are read each time the menu opens on an app, so a change made in Settings shows.
        val showSwitches = appMenuShowsSwitches(task.packageName, context.packageName, privilegedService != null)
        LaunchedEffect(task.packageName, pending != null) {
            if (pending != null && showSwitches) readAppBackgroundState(task.packageName)
        }
        val switches = appBackgroundState?.takeIf { it.first == task.packageName }?.second
        val actions = remember(task, windowAction, showSwitches, switches) {
            buildList {
                add(
                    RecentAppActionItem(
                        RecentAppActionKind.INFO, "App info", "App info", "App info",
                        "Open Android app settings",
                    ) { openAppInfo(task) },
                )
                if (windowAction != null) {
                    add(
                        RecentAppActionItem(
                            RecentAppActionKind.WINDOW, windowAction.menuTitle, windowAction.shortTitle,
                            windowAction.title, windowAction.subtitle,
                        ) {
                            pendingAppActionsTask = null
                            openRecentTaskWindow(task, windowAction)
                        },
                    )
                    add(
                        RecentAppActionItem(
                            RecentAppActionKind.SPLIT, "Split screen", "Split", "Open in split screen",
                            "Share the screen with your current app",
                        ) {
                            pendingAppActionsTask = null
                            openRecentTaskInSplitScreen(task)
                        },
                    )
                }
                if (showSwitches) {
                    // These two flip in place: the menu stays open and the row shows the new state.
                    val battery = batteryRowWording(switches)
                    add(
                        RecentAppActionItem(
                            RecentAppActionKind.BATTERY, battery.title, battery.shortTitle, battery.title,
                            battery.subtitle, battery.cue,
                        ) { toggleAppBattery(task.packageName) },
                    )
                    val unused = unusedRowWording(switches)
                    add(
                        RecentAppActionItem(
                            RecentAppActionKind.UNUSED, unused.title, unused.shortTitle, unused.title,
                            unused.subtitle, unused.cue,
                        ) { toggleAppManagedIfUnused(task.packageName) },
                    )
                }
                add(
                    RecentAppActionItem(
                        RecentAppActionKind.FORCE_STOP, "Force stop", "Force stop", "Force stop",
                        "Stop the app completely",
                    ) {
                        pendingAppActionsTask = null
                        forceStopRecentTask(task)
                    },
                )
            }
        }
        val thumbnail = remember(task.thumbnail) { task.thumbnail?.let(::BitmapPainter) }
        val bottomInset = (currentSystemBarInsets().second / context.resources.displayMetrics.density).dp
        RecentAppActions(
            look = appActionsLook,
            visible = pending != null,
            icon = task.icon,
            label = task.label,
            caption = task.packageName,
            thumbnail = thumbnail,
            actions = actions,
            onDismiss = { pendingAppActionsTask = null },
            onOpen = {
                pendingAppActionsTask = null
                activateTask(task.taskId)
            },
            bottomInset = bottomInset,
            sourceCard = shownCardBounds(task.taskId),
            sourceLabel = shownLabelBounds(task.taskId),
            backdrop = actionsBackdrop.also {
                it.backdropPicture = backgroundSnapshot?.takeIf { bmp -> !bmp.isRecycled }
            },
        )
    }

    @Composable
    private fun VisualTaskSwitcherHeader(pagerIndicator: TaskPagerIndicator, clearAllInHeader: Boolean) {
        val visualTasks = presentedVisualTasks ?: tasks
        val active = activeApps
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black.copy(alpha = 0.30f))
                    .border(
                        1.dp,
                        Color.White.copy(alpha = 0.46f),
                        RoundedCornerShape(18.dp),
                    )
                    .clickable(onClick = ::openActiveApps)
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (active != null) {
                    LiveDot()
                } else {
                    Icon(
                        Icons.Rounded.Apps,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    active?.let { activeAppCountLabel(it.size) } ?: recentTaskCountLabel(visualTasks.size),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.weight(1f))
            if (style == TaskSwitcherStyle.VISUAL_GRID && setups.size >= 2 && !lookStripOpen) {
                VisualRecentsSetupDots()
                Spacer(Modifier.weight(1f))
            }
            if (pagerIndicator.pageCount > 1) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black.copy(alpha = 0.30f))
                        .border(
                            1.dp,
                            Color.White.copy(alpha = 0.32f),
                            RoundedCornerShape(18.dp),
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(pagerIndicator.pageCount) { pageIndex ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .size(
                                    if (pagerIndicator.currentPage == pageIndex) 7.dp else 6.dp,
                                )
                                .clip(CircleShape)
                                .background(
                                    Color.White.copy(
                                        alpha = if (pagerIndicator.currentPage == pageIndex) {
                                            0.94f
                                        } else {
                                            0.34f
                                        },
                                    ),
                                ),
                        )
                    }
                }
            }
            if (clearAllInHeader) {
                Spacer(Modifier.width(8.dp))
                ClearAllButton(inHeader = true)
            }
        }
    }

    @Composable
    private fun LoadingContent(modifier: Modifier = Modifier) {
        val contentColor = if (style == TaskSwitcherStyle.VISUAL_GRID) {
            Color.White
        } else {
            MaterialTheme.colorScheme.onSurface
        }
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = contentColor,
                strokeWidth = 2.5.dp,
            )
            Text(
                statusMessage,
                color = contentColor.copy(alpha = 0.86f),
            )
        }
    }

    @Composable
    private fun EmptyContent(modifier: Modifier = Modifier) {
        val contentColor = if (style == TaskSwitcherStyle.VISUAL_GRID) {
            Color.White
        } else {
            MaterialTheme.colorScheme.onSurface
        }
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                Icons.Rounded.Apps,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(40.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                statusMessage.ifBlank { "No recent apps" },
                color = contentColor.copy(alpha = 0.86f),
            )
            Spacer(Modifier.height(8.dp))
            if (canRequestPermission) {
                Button(onClick = ::requestShizukuPermission) {
                    Text("Allow in Shiiki")
                }
            } else if (privilegedService != null) {
                TextButton(onClick = ::refreshTasks) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Refresh")
                }
            }
        }
    }

    @Composable
    private fun TaskList() {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp),
        ) {
            lazyListItems(tasks, key = RecentTaskApp::taskId) { task ->
                RecentTaskRow(task)
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.58f),
                )
            }
        }
        if (statusMessage.isNotBlank()) {
            Text(
                statusMessage,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
            )
        }
    }

    @Composable
    private fun RecentTaskRow(task: RecentTaskApp) {
        val busy = task.taskId in busyTaskIds
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(enabled = !busy) { activateTask(task.taskId) }
                .padding(start = 10.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                bitmap = task.icon,
                contentDescription = null,
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                task.label,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(horizontal = 11.dp)
                        .size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Spacer(Modifier.width(42.dp))
            }
        }
    }

    @Composable
    private fun TaskGrid(
        visualTasks: List<RecentTaskApp>,
        modifier: Modifier = Modifier,
        spotlight: Boolean = false,
        onPagerStateChanged: (pageCount: Int, currentPage: Int) -> Unit,
    ) {
        val screenWidthDp = currentScreenWidthPixels() / context.resources.displayMetrics.density
        val screenHeightDp = currentScreenHeightPixels() / context.resources.displayMetrics.density
        val columnCount = taskSwitcherColumnCount(screenWidthDp, screenHeightDp)
        // A short screen's smaller cards keep to 4 rows, so its top stays open.
        val maxRows = if (taskSwitcherHeightLed(screenWidthDp, screenHeightDp)) {
            taskSwitcherShortScreenRows(screenWidthDp, screenHeightDp)
        } else {
            Int.MAX_VALUE
        }

        Column(
            modifier = modifier.fillMaxWidth(),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                val previewAspectRatio = taskSwitcherPreviewAspectRatio(maxWidth.value)
                val pageCapacity = taskSwitcherPageCapacity(
                    gridWidthDp = maxWidth.value,
                    gridHeightDp = maxHeight.value,
                    columnCount = columnCount,
                    maxRows = maxRows,
                )
                // The Clear all button goes under the rows only if no row is lost for it.
                val leavesBottomRoom = taskSwitcherPageCapacity(
                    gridWidthDp = maxWidth.value,
                    gridHeightDp = maxHeight.value - clearAllBottomReserveDp(evenInGrid = true),
                    columnCount = columnCount,
                    maxRows = maxRows,
                ) == pageCapacity
                SideEffect { gridLeavesBottomRoom = leavesBottomRoom }
                // Spotlight's big card takes the room of four, so its page holds three fewer.
                val spotlightPage = spotlight && columnCount == 3 && pageCapacity >= 6
                val pages = remember(visualTasks, pageCapacity, spotlightPage) {
                    // Match Samsung's horizontal recents chronology: the newest page opens on
                    // the right, with progressively older pages arranged to its left.
                    val firstPage = if (spotlightPage) pageCapacity - 3 else pageCapacity
                    (listOf(visualTasks.take(firstPage)) + visualTasks.drop(firstPage).chunked(pageCapacity))
                        .filter { it.isNotEmpty() }
                        .ifEmpty { listOf(emptyList()) }
                        .asReversed()
                }
                val pagerState = rememberPagerState(
                    initialPage = pages.lastIndex.coerceAtLeast(0),
                    pageCount = { pages.size.coerceAtLeast(1) },
                )
                LaunchedEffect(pages.size) {
                    val lastPage = pages.lastIndex.coerceAtLeast(0)
                    if (pagerState.currentPage > lastPage) pagerState.scrollToPage(lastPage)
                }
                LaunchedEffect(pages.size, pagerState.currentPage) {
                    onPagerStateChanged(pages.size.coerceAtLeast(1), pagerState.currentPage)
                    openingPageShowing = pagerState.currentPage == pages.lastIndex.coerceAtLeast(0)
                }
                val cardWidth = (maxWidth - 12.dp * (columnCount - 1)) / columnCount
                SideEffect { gridColumns = columnCount }
                // The pager clips its pages at its own edges, 14 dp in from the screen's: a
                // spectacle's cards lift and lean past them, so for those it reaches the screen's
                // edges and pads its pages back to the same place.
                val wideClip = spectacle != null

                HorizontalPager(
                    state = pagerState,
                    modifier = if (wideClip) {
                        Modifier.fillMaxSize().layout { measurable, constraints ->
                            val extra = 14.dp.roundToPx()
                            val wide = constraints.maxWidth + 2 * extra
                            val placeable = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
                            layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
                        }
                    } else {
                        Modifier.fillMaxSize()
                    },
                    contentPadding = if (wideClip) PaddingValues(horizontal = 14.dp) else PaddingValues(0.dp),
                    pageSpacing = 16.dp,
                    beyondViewportPageCount = 1,
                ) { pageIndex ->
                    val pageTasks = pages.getOrElse(pageIndex) { emptyList() }
                    // Zoom out and Deal move the cards of the page Visual Recents opened on, and
                    // of whichever page is showing when it closes.
                    val openingPage = pageIndex == pages.lastIndex.coerceAtLeast(0)
                    val currentPage = pageIndex == pagerState.currentPage
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .emptySpotTaps(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            val bento = spotlightPage && openingPage && pageTasks.size > 3
                            if (bento) {
                                SpotlightTop(
                                    pageTasks = pageTasks,
                                    cardWidth = cardWidth,
                                    previewAspectRatio = previewAspectRatio,
                                    currentPage = currentPage,
                                )
                            }
                            val rowStart = if (bento) 3 else 0
                            pageTasks.drop(rowStart).chunked(columnCount).forEachIndexed { rowIndex, taskRow ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    taskRow.forEachIndexed { columnIndex, task ->
                                        key(task.taskId) {
                                            // A soft diagonal wave: rows overlap instead of
                                            // arriving one block at a time.
                                            val waveRow = rowIndex + if (bento) 2 else 0
                                            MotionCard(
                                                task = task,
                                                index = rowStart + rowIndex * columnCount + columnIndex,
                                                count = pageTasks.size,
                                                columns = columnCount,
                                                openingPage = openingPage,
                                                currentPage = currentPage,
                                                cascadeDelayMillis = waveRow * ENTRANCE_ROW_STAGGER_MILLIS +
                                                    columnIndex * ENTRANCE_COLUMN_STAGGER_MILLIS,
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                RecentTaskCard(task, previewAspectRatio)
                                            }
                                        }
                                    }
                                    repeat(columnCount - taskRow.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (statusMessage.isNotBlank()) {
                Text(
                    statusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.84f),
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
    }

    /**
     * Spotlight's first two rows: the app you were just in as one big card the size of four, and
     * the next two stacked beside it.
     */
    @Composable
    private fun SpotlightTop(
        pageTasks: List<RecentTaskApp>,
        cardWidth: androidx.compose.ui.unit.Dp,
        previewAspectRatio: Float,
        currentPage: Boolean,
    ) {
        val smallHeight = TASK_CARD_HEADER_HEIGHT_DP.dp + cardWidth / previewAspectRatio
        val bigWidth = cardWidth * 2 + 12.dp
        val bigPreviewHeight = smallHeight * 2 + 14.dp - TASK_CARD_HEADER_HEIGHT_DP.dp
        Row(verticalAlignment = Alignment.Top) {
            key(pageTasks[0].taskId) {
                MotionCard(
                    task = pageTasks[0],
                    index = 0,
                    count = pageTasks.size,
                    columns = 3,
                    openingPage = true,
                    currentPage = currentPage,
                    cascadeDelayMillis = 0,
                    modifier = Modifier.width(bigWidth),
                ) {
                    RecentTaskCard(pageTasks[0], bigWidth / bigPreviewHeight)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.width(cardWidth),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                for (index in 1..2) {
                    key(pageTasks[index].taskId) {
                        MotionCard(
                            task = pageTasks[index],
                            index = index,
                            count = pageTasks.size,
                            columns = 3,
                            openingPage = true,
                            currentPage = currentPage,
                            cascadeDelayMillis = (index - 1) * ENTRANCE_ROW_STAGGER_MILLIS +
                                2 * ENTRANCE_COLUMN_STAGGER_MILLIS,
                        ) {
                            RecentTaskCard(pageTasks[index], previewAspectRatio)
                        }
                    }
                }
            }
        }
    }

    /**
     * A card in any layout. It records where it settles (for cards that fly in from somewhere
     * else) and plays this presentation's opening and closing on it: Cascade's wave after
     * [cascadeDelayMillis], or the chosen motion.
     */
    @Composable
    private fun MotionCard(
        task: RecentTaskApp,
        index: Int,
        count: Int,
        columns: Int,
        openingPage: Boolean,
        currentPage: Boolean,
        cascadeDelayMillis: Int,
        modifier: Modifier = Modifier,
        content: @Composable () -> Unit,
    ) {
        val entrance by rememberEntranceProgress(
            delayMillis = cascadeDelayMillis.coerceAtMost(ENTRANCE_MAX_STAGGER_MILLIS),
            durationMillis = ENTRANCE_CARD_MILLIS,
        )
        DisposableEffect(task.taskId) {
            onDispose {
                cardSlots.remove(task.taskId)
                cardLayers.remove(task.taskId)
                cardIndexOnOpeningPage.remove(task.taskId)
            }
        }
        // Mosaic's tiles show the real cards: each card's look is recorded as it draws.
        val cardLayer = if (spectacle?.needsCardLayers == true) rememberGraphicsLayer() else null
        SideEffect {
            if (openingPage) cardIndexOnOpeningPage[task.taskId] = index else cardIndexOnOpeningPage.remove(task.taskId)
            if (cardLayer != null) cardLayers[task.taskId] = cardLayer
        }
        Box(modifier = modifier.onGloballyPositioned { cardSlots[task.taskId] = it.boundsInRoot() }) {
            Box(
                modifier = Modifier.graphicsLayer {
                    val flight = launchFlight
                    if (flight != null) {
                        applyLaunchMotion(task.taskId, flight)
                        return@graphicsLayer
                    }
                    if (clearing) {
                        applySweepMotion(task.taskId)
                        return@graphicsLayer
                    }
                    if (motion == RecentsMotion.CASCADE) {
                        alpha = ENTRANCE_START_ALPHA + (1f - ENTRANCE_START_ALPHA) * entrance
                        val scale = 0.95f + 0.05f * entrance
                        scaleX = scale
                        scaleY = scale
                        translationY = (1f - entrance) * 14.dp.toPx()
                    } else {
                        applyCardMotion(task.taskId, index, count, columns, openingPage, currentPage)
                    }
                },
            ) {
                if (cardLayer != null) {
                    Box(
                        Modifier.drawWithContent {
                            cardLayer.record { this@drawWithContent.drawContent() }
                            drawLayer(cardLayer)
                        },
                    ) { content() }
                } else {
                    content()
                }
            }
        }
    }

    /** Tall: two across, upright whole-screen previews showing each app's top, scrolling. */
    @Composable
    private fun TallTaskGrid(visualTasks: List<RecentTaskApp>, modifier: Modifier) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = modifier
                .fillMaxWidth()
                .emptySpotTaps(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 24.dp + clearAllBottomReserveDp().dp),
        ) {
            itemsIndexed(visualTasks, key = { _, task -> task.taskId }) { index, task ->
                MotionCard(
                    task = task,
                    index = index,
                    count = visualTasks.size,
                    columns = 2,
                    openingPage = true,
                    currentPage = true,
                    cascadeDelayMillis = (index / 2) * ENTRANCE_ROW_STAGGER_MILLIS +
                        (index % 2) * ENTRANCE_COLUMN_STAGGER_MILLIS,
                ) {
                    RecentTaskCard(
                        task,
                        TALL_PREVIEW_RATIO,
                        previewAlignment = Alignment.TopCenter,
                        dismissSideways = true,
                    )
                }
            }
        }
    }

    /**
     * Fan: the apps held like a hand of playing cards, turning about a point far below the
     * screen. The newest is in front, raised, right of centre; older ones fan out to its left,
     * each showing its corner (icon and name) like a card's index. Swipe right to turn the fan
     * through older ones; it settles on the nearest card. Swipe a card up to remove it.
     */
    @Composable
    private fun TaskFan(visualTasks: List<RecentTaskApp>, modifier: Modifier) {
        val scope = rememberCoroutineScope()
        val focus = remember { androidx.compose.animation.core.Animatable(0f) }
        val lastIndex = (visualTasks.size - 1).coerceAtLeast(0)
        LaunchedEffect(lastIndex) {
            if (focus.value > lastIndex) focus.snapTo(lastIndex.toFloat())
        }
        BoxWithConstraints(
            modifier = modifier
                .fillMaxWidth()
                .emptySpotTaps(),
        ) {
            val cardWidth = minOf(maxWidth * 0.54f, 260.dp)
            val previewHeight = cardWidth / FAN_PREVIEW_RATIO
            val cardHeight = previewHeight + TASK_CARD_HEADER_HEIGHT_DP.dp + 7.dp
            val density = LocalDensity.current
            val pivotBelowPx = with(density) { (maxHeight * 0.9f).toPx() }
            val cardHeightPx = with(density) { cardHeight.toPx() }
            val raisePx = with(density) { 22.dp.toPx() }
            // The card being looked at sits right of centre, so the older ones fan out across the
            // screen to its left; a swipe moves the fan as far as its cards are apart.
            val anchorPx = with(density) { (maxWidth * (FAN_ANCHOR - 0.5f)).toPx() }
            val stepPx = (pivotBelowPx + cardHeightPx / 2f) *
                kotlin.math.sin(Math.toRadians(FAN_STEP_DEGREES.toDouble())).toFloat()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(lastIndex) {
                        val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                        detectHorizontalDragGestures(
                            onDragStart = {
                                tracker.resetTracking()
                                scope.launch { focus.stop() }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                tracker.addPosition(change.uptimeMillis, change.position)
                                val next = (focus.value + dragAmount / stepPx)
                                    .coerceIn(-0.45f, lastIndex + 0.45f)
                                scope.launch { focus.snapTo(next) }
                            },
                            onDragEnd = {
                                val velocity = tracker.calculateVelocity().x
                                val target = (focus.value + velocity / stepPx * 0.22f)
                                    .roundToInt()
                                    .coerceIn(0, lastIndex)
                                scope.launch {
                                    focus.animateTo(
                                        target.toFloat(),
                                        androidx.compose.animation.core.spring(
                                            dampingRatio = 0.78f,
                                            stiffness = 320f,
                                        ),
                                    )
                                }
                            },
                            onDragCancel = {
                                scope.launch { focus.animateTo(focus.value.roundToInt().toFloat()) }
                            },
                        )
                    },
            ) {
                visualTasks.forEachIndexed { index, task ->
                    // Older cards (positive) fan out to the left; newer ones slip away right.
                    val away = index - focus.value
                    if (away < -1f || away > FAN_VISIBLE_SPREAD) return@forEachIndexed
                    key(task.taskId) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .width(cardWidth)
                                .zIndex(-kotlin.math.abs(away))
                                .graphicsLayer {
                                    val offset = index - focus.value
                                    val near = (1f - kotlin.math.abs(offset)).coerceIn(0f, 1f)
                                    rotationZ = -offset * FAN_STEP_DEGREES
                                    transformOrigin = TransformOrigin(0.5f, 1f + pivotBelowPx / cardHeightPx)
                                    translationX = anchorPx
                                    translationY = -raisePx * near
                                    val scale = 0.94f + 0.06f * near
                                    scaleX = scale
                                    scaleY = scale
                                    // Newer cards turned past on the right slip away; far ones fade in.
                                    alpha = if (offset < 0f) {
                                        (1f + offset * 1.4f).coerceIn(0f, 1f)
                                    } else {
                                        (FAN_VISIBLE_SPREAD - offset).coerceIn(0f, 1f)
                                    }
                                },
                        ) {
                            MotionCard(
                                task = task,
                                index = index,
                                count = visualTasks.size,
                                columns = 3,
                                openingPage = true,
                                currentPage = true,
                                cascadeDelayMillis = index * 45,
                            ) {
                                RecentTaskCard(
                                    task,
                                    FAN_PREVIEW_RATIO,
                                    previewAlignment = Alignment.TopCenter,
                                    framed = true,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * One app: its name (tap for the app's actions) over its preview (tap to open). Swiping it up
     * removes it, or sideways in layouts that scroll up and down ([dismissSideways]).
     * [previewAlignment] picks which part of a cropped preview shows. A [framed] card is a solid
     * card of its own, for layouts where cards overlap.
     */
    @Composable
    private fun RecentTaskCard(
        task: RecentTaskApp,
        previewAspectRatio: Float,
        previewAlignment: Alignment = Alignment.Center,
        dismissSideways: Boolean = false,
        framed: Boolean = false,
    ) {
        val busy = task.taskId in busyTaskIds
        // Read so a look's dials changed from the strip draw again.
        @Suppress("UNUSED_VARIABLE") val restyled = styleVersion
        val density = LocalDensity.current
        val glass = cardLook == RecentsCardLook.SLAB || cardLook == RecentsCardLook.FROST
        val paneProgram = remember(glass) { if (glass) GlassCards.paneProgram() else null }
        val panePaint = remember { android.graphics.Paint() }
        // Where this card sits on the screen, for the pane to sample the screen behind it.
        val screenOrigin = remember { floatArrayOf(0f, 0f) }
        // A look with a body ([BodyCards]): its pane also needs where the preview is laid out in
        // the card (the card's and the preview's coordinates, kept from layout), and its name and
        // preview may ride with the tilt.
        val body = BodyCards.isBody(cardLook)
        val bodyLive = body && bodyCardsLive()
        val bodyMetrics = BodyCards.metrics(cardLook)
        val bodyTint = panelTone(MaterialTheme.colorScheme.primary, 0xFF485839)
        val bodySeed = BodyCards.seedOf(task.taskId)
        // The app's own colour, for the looks whose glass takes it: from its icon, as the tiles' glow.
        val appColour = remember(task.taskId, cardLook) {
            if (BodyCards.usesAppColour(cardLook)) {
                runCatching { Color(iconGlowColour(task.icon.asAndroidBitmap())) }.getOrNull()
            } else {
                null
            }
        }
        // Aura's colour maps of the app's icon, made once per card.
        val auraMaps = remember(task.taskId, cardLook) {
            if (cardLook == RecentsCardLook.AURA) AuraMaps.of(task.icon.asAndroidBitmap()) else null
        }
        val bodyPress = remember(task.taskId) { Animatable(0f) }
        // The card, its preview and (Island) the icon and name together.
        val bodyCoordinates = remember { arrayOfNulls<LayoutCoordinates>(3) }
        val previewPaint = remember { android.graphics.Paint() }
        // The icon and name in the card's own space: Island's pill of glass sits round them.
        fun labelInCard(): androidx.compose.ui.geometry.Rect? {
            val card = bodyCoordinates[0]?.takeIf { it.isAttached } ?: return null
            val label = bodyCoordinates[2]?.takeIf { it.isAttached } ?: return null
            return card.localBoundingBoxOf(label, clipBounds = false)
        }
        fun bodyState() = BodyCardState(
            seconds = bodyClock.floatValue,
            since = if (bodyMoves) bodyClock.floatValue else 99f,
            tiltX = cardTilt.x,
            tiltY = cardTilt.y,
            tint = bodyTint,
            seed = bodySeed,
            press = bodyPress.value,
            dark = cardDarkness,
            app = appColour ?: bodyTint,
            aura = auraMaps,
            label = if (cardLook.isIsland) labelInCard() else null,
        )
        // The preview in the card's own space, whatever the opening is doing to the card.
        fun previewInCard(): androidx.compose.ui.geometry.Rect? {
            val card = bodyCoordinates[0]?.takeIf { it.isAttached } ?: return null
            val preview = bodyCoordinates[1]?.takeIf { it.isAttached } ?: return null
            return card.localBoundingBoxOf(preview, clipBounds = false)
        }
        val rides = bodyLive && (cardLook == RecentsCardLook.GLASS_BLOCKS || cardLook == RecentsCardLook.FLOATING)
        val rideLayer = if (rides) {
            Modifier.graphicsLayer {
                val shift = BodyCards.contentShift(cardLook, cardTilt.x, cardTilt.y, bodySeed, bodyClock.floatValue, this.density)
                translationX = shift.x
                translationY = shift.y
            }
        } else {
            Modifier
        }
        val scope = rememberCoroutineScope()
        val dismissThresholdPx = with(density) { (if (dismissSideways) 96.dp else 72.dp).toPx() }
        val dismissExitPx = with(density) { (if (dismissSideways) 480.dp else 260.dp).toPx() }
        // Upward (negative) for a swipe up; either way for a sideways swipe.
        var dragOffset by remember(task.taskId) { mutableFloatStateOf(0f) }
        var dismissing by remember(task.taskId) { mutableStateOf(false) }
        val dragProgress = (
            (if (dismissSideways) kotlin.math.abs(dragOffset) else -dragOffset) / dismissThresholdPx
            ).coerceIn(0f, 1f)

        fun animateCardTo(target: Float, durationMillis: Int, onFinished: () -> Unit = {}) {
            scope.launch {
                animate(
                    initialValue = dragOffset,
                    targetValue = target,
                    animationSpec = tween(durationMillis = durationMillis),
                ) { value, _ -> dragOffset = value }
                onFinished()
            }
        }

        fun endDrag() {
            val dismiss = if (dismissSideways) {
                kotlin.math.abs(dragOffset) >= dismissThresholdPx
            } else {
                shouldDismissRecentTaskCard(dragOffset, dismissThresholdPx)
            }
            if (dismiss) {
                dismissing = true
                val exit = if (dismissSideways && dragOffset > 0f) dismissExitPx else -dismissExitPx
                animateCardTo(target = exit, durationMillis = 135) {
                    removeRecentTask(task.taskId) { succeeded ->
                        if (!succeeded) {
                            animateCardTo(target = 0f, durationMillis = 180) {
                                dismissing = false
                            }
                        }
                    }
                }
            } else {
                animateCardTo(target = 0f, durationMillis = 150)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    if (dismissSideways) {
                        translationX = dragOffset
                        rotationZ = dragOffset / dismissExitPx * 10f
                    } else {
                        translationY = dragOffset
                    }
                    alpha = (1f - dragProgress * 0.42f) * if (busy) 0.82f else 1f
                    val scale = (1f - dragProgress * 0.035f) * (1f - 0.04f * bodyPress.value)
                    scaleX = scale
                    scaleY = scale
                }
                .then(
                    if (bodyLive) {
                        // A body card presses in a little under a finger; nothing is consumed.
                        Modifier.pointerInput(task.taskId) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                scope.launch { bodyPress.animateTo(1f, tween(60)) }
                                waitForUpOrCancellation(PointerEventPass.Initial)
                                scope.launch { bodyPress.animateTo(0f, tween(220)) }
                            }
                        }
                    } else {
                        Modifier
                    },
                )
                .pointerInput(task.taskId, busy, dismissing, dismissSideways) {
                    if (busy || dismissing) return@pointerInput
                    if (dismissSideways) {
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                dragOffset += dragAmount
                            },
                            onDragCancel = { animateCardTo(target = 0f, durationMillis = 150) },
                            onDragEnd = ::endDrag,
                        )
                        return@pointerInput
                    }
                    detectVerticalDragGestures(
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            dragOffset = (dragOffset + dragAmount).coerceAtMost(0f)
                        },
                        onDragCancel = {
                            animateCardTo(target = 0f, durationMillis = 150)
                        },
                        onDragEnd = ::endDrag,
                    )
                }
                .then(
                    if (body) {
                        Modifier
                            .onGloballyPositioned {
                                val position = it.positionInRoot()
                                screenOrigin[0] = position.x
                                screenOrigin[1] = position.y + panelWindowTop
                                bodyCoordinates[0] = it
                            }
                            .drawBehind {
                                val dp = this.density
                                val laidOut = previewInCard() ?: androidx.compose.ui.geometry.Rect(
                                    bodyMetrics.side * dp,
                                    size.height - bodyMetrics.bottom * dp - (size.width - 2f * bodyMetrics.side * dp) / previewAspectRatio,
                                    size.width - bodyMetrics.side * dp,
                                    size.height - bodyMetrics.bottom * dp,
                                )
                                drawBodyPane(
                                    look = cardLook,
                                    paint = panePaint,
                                    backdrop = glassBackdrop,
                                    screenOrigin = Offset(screenOrigin[0], screenOrigin[1]),
                                    preview = laidOut,
                                    state = bodyState(),
                                )
                            }
                    } else if (glass) {
                        Modifier
                            .onGloballyPositioned {
                                val position = it.positionInRoot()
                                screenOrigin[0] = position.x
                                screenOrigin[1] = position.y + panelWindowTop
                            }
                            .drawBehind {
                                drawGlassPane(
                                    look = cardLook,
                                    program = paneProgram,
                                    paint = panePaint,
                                    backdrop = glassBackdrop,
                                    screenOrigin = Offset(screenOrigin[0], screenOrigin[1]),
                                    seconds = glassClock.floatValue,
                                    bend = glassBend,
                                    darkness = glassDarkness,
                                )
                            }
                    } else {
                        Modifier
                    },
                )
                .then(
                    if (body) {
                        // The name and preview sit inside the body, where its drafts had them.
                        Modifier.padding(
                            start = bodyMetrics.side.dp,
                            end = bodyMetrics.side.dp,
                            top = bodyMetrics.top.dp,
                            bottom = bodyMetrics.bottom.dp,
                        )
                    } else if (glass) {
                        // The name and preview sit inside the glass, behind its border.
                        Modifier.padding(
                            start = GlassCards.BORDER_DP.dp,
                            end = GlassCards.BORDER_DP.dp,
                            bottom = GlassCards.BORDER_DP.dp,
                        )
                    } else if (framed) {
                        Modifier
                            .shadow(14.dp, RoundedCornerShape(24.dp), clip = false)
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color(0xFF1B1E26))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp))
                            .padding(start = 7.dp, end = 7.dp, bottom = 7.dp)
                    } else {
                        Modifier
                    },
                ),
        ) {

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { taskLabelBounds[task.taskId] = it.boundsInRoot() }
                    .then(rideLayer)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !busy && !dismissing) {
                        pendingAppActionsTask = task
                    }
                    .padding(horizontal = 2.dp, vertical = 7.dp),
                // Island's pill of glass sits round the icon and name, in the middle of the card.
                horizontalArrangement = if (cardLook.isIsland) Arrangement.Center else Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                modifier = Modifier.onGloballyPositioned { bodyCoordinates[2] = it },
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Image(
                    bitmap = task.icon,
                    contentDescription = null,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(7.dp)),
                )
                Spacer(Modifier.width(7.dp))
                // A long name shrinks a little to fit before it is cut short: the Fold's cover
                // screen has smaller cards since 2026-10-28 ("Whats…" on its first try).
                val labelSize = MaterialTheme.typography.labelLarge.fontSize
                Text(
                    task.label,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(
                        minFontSize = labelSize * 0.8f,
                        maxFontSize = labelSize,
                        stepSize = androidx.compose.ui.unit.TextUnit(0.25f, androidx.compose.ui.unit.TextUnitType.Sp),
                    ),
                )
              }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(previewAspectRatio)
                    .onGloballyPositioned {
                        // As laid out: a body look's slide or smaller picture is added when
                        // something needs to know where the preview is drawn ([shownCardBounds]).
                        taskCardBounds[task.taskId] = it.boundsInRoot()
                        bodyCoordinates[1] = it
                    }
                    .then(rideLayer)
                    .clip(RoundedCornerShape(if (body) bodyMetrics.previewCorner.dp else 18.dp))
                    .clickable(enabled = !busy && !dismissing) {
                        activateTask(task.taskId)
                    }
                    .then(
                        if (bodyLive) {
                            Modifier.drawWithContent {
                                // The shadow box has no backing of its own: its inner walls are it.
                                if (cardLook != RecentsCardLook.SHADOW_BOX) drawRect(Color.Black.copy(alpha = 0.36f))
                                val inCard = previewInCard()?.topLeft ?: Offset.Zero
                                val onScreen = Offset(screenOrigin[0] + inCard.x, screenOrigin[1] + inCard.y)
                                val state = bodyState()
                                drawBodyPreviewLayer(cardLook, under = true, previewPaint, glassBackdrop, onScreen, state)
                                drawContent()
                                drawBodyPreviewLayer(cardLook, under = false, previewPaint, glassBackdrop, onScreen, state)
                            }
                        } else if (body) {
                            Modifier.background(Color.Black.copy(alpha = 0.36f))
                        } else {
                            Modifier
                                .background(Color.Black.copy(alpha = 0.36f))
                                .border(
                                    1.dp,
                                    Color.White.copy(alpha = 0.13f),
                                    RoundedCornerShape(18.dp),
                                )
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                (openingPicture?.takeIf { task.taskId == openingTaskId } ?: task.thumbnail)?.let { thumbnail ->
                    Image(
                        bitmap = thumbnail,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (bodyLive && cardLook == RecentsCardLook.SHADOW_BOX) {
                                    // The box's floor: the picture a little smaller, sliding behind the frame.
                                    Modifier.graphicsLayer {
                                        bodyClock.floatValue
                                        val shift = BodyCards.floorShift(cardTilt.x, cardTilt.y, this.density)
                                        scaleX = BodyCards.FLOOR_SCALE
                                        scaleY = BodyCards.FLOOR_SCALE
                                        translationX = shift.x
                                        translationY = shift.y
                                        shape = RoundedCornerShape(bodyMetrics.previewCorner.dp)
                                        clip = true
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                        contentScale = ContentScale.Crop,
                        alignment = previewAlignment,
                    )
                } ?: if (
                    task.taskId in (
                        presentedVisualTasks?.let { presentedPendingThumbnailTaskIds }
                            ?: pendingThumbnailTaskIds
                        )
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(23.dp),
                        color = Color.White.copy(alpha = 0.86f),
                        strokeWidth = 2.25.dp,
                    )
                } else {
                    Text(
                        "Preview unavailable",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                if (busy) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.34f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                        )
                    }
                }
            }
        }
    }

    private fun selectBackdrop(systemBlurEnabled: Boolean): TaskSwitcherBackdrop =
        taskSwitcherBackdrop(
            sdkInt = Build.VERSION.SDK_INT,
            systemBlurEnabled = systemBlurEnabled,
            hasStatusBarSnapshot = statusBarSnapshot?.isRecycled == false,
            hasBackgroundSnapshot = backgroundSnapshot?.isRecycled == false,
            preferSnapshot = preferSnapshotBackground || wallpaperBackground,
        )

    private fun recordBackdropDescription(panel: ComposeView) {
        val snapshot = backgroundSnapshot?.takeIf { !it.isRecycled }
        val snapshotDescription = snapshot?.let {
            "${it.width}x${it.height} hasAlpha=${it.hasAlpha()}"
        } ?: "none"
        lastBackdropDescription = "mode=$backdrop background=$snapshotDescription " +
            "wallpaper=$wallpaperBackground " +
            "statusBarStrip=$statusBarStripHeight " +
            "pixelBlur=${!useRenderEffectSnapshot && snapshot != null} " +
            "hardwareAccelerated=${panel.isHardwareAccelerated}"
        Log.i(TAG, lastBackdropDescription)
    }

    private fun registerBlurEnabledListener(panel: ComposeView) {
        if (style != TaskSwitcherStyle.VISUAL_GRID || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return
        }
        val listener = object : Consumer<Boolean> {
            override fun accept(enabled: Boolean) {
                runOnMain {
                    // A queued callback from a dismissed presentation must not change its successor.
                    if (!showing || panelView !== panel || blurEnabledListener !== this) {
                        return@runOnMain
                    }
                    updateBackdrop(panel, enabled)
                }
            }
        }
        blurEnabledListener = listener
        runCatching {
            // Registration also delivers the current value, closing the query/add-window race.
            windowManager.addCrossWindowBlurEnabledListener(context.mainExecutor, listener)
        }.onFailure {
            unregisterBlurEnabledListener()
            Log.w(TAG, "Could not observe system blur availability", it)
        }
    }

    private fun unregisterBlurEnabledListener() {
        val listener = blurEnabledListener ?: return
        blurEnabledListener = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { windowManager.removeCrossWindowBlurEnabledListener(listener) }
                .onFailure { Log.w(TAG, "Could not remove system blur listener", it) }
        }
    }

    private fun updateBackdrop(panel: ComposeView, systemBlurEnabled: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val nextBackdrop = selectBackdrop(systemBlurEnabled)
        if (nextBackdrop == backdrop) return
        val currentParams = panel.layoutParams as? WindowManager.LayoutParams ?: return
        val params = WindowManager.LayoutParams().apply {
            // Only change blur. Keep the existing status-bar geometry and framework-added flags.
            copyFrom(currentParams)
            flags = if (nextBackdrop == TaskSwitcherBackdrop.SYSTEM_BLUR) {
                flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            } else {
                flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
            }
            setBlurBehindRadius(if (nextBackdrop == TaskSwitcherBackdrop.SYSTEM_BLUR) systemBlurRadius() else 0)
        }
        val updated = runCatching { windowManager.updateViewLayout(panel, params) }
            .onFailure { Log.w(TAG, "Could not update task-switcher blur", it) }
            .isSuccess
        // Always cover a disabled system blur. Only uncover the snapshot after restoring live blur.
        if (updated || nextBackdrop != TaskSwitcherBackdrop.SYSTEM_BLUR) {
            backdrop = nextBackdrop
            recordBackdropDescription(panel)
        }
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
        if (style == TaskSwitcherStyle.VISUAL_GRID) {
            val screenHeight = currentScreenHeightPixels()
            val (statusBarInset, _) = currentSystemBarInsets()
            // Without a captured icon layer, keep the real status bar outside this window.
            // ColorOS revokes Accessibility when this overlay covers its system status bar.
            // ColorOS draws its captured status bar in a separate strip window instead.
            val hasCrispStatusBarSnapshot = statusBarSnapshot?.isRecycled == false && !oplusDevice
            val topOffset = if (hasCrispStatusBarSnapshot) 0 else statusBarInset
            val edgeToEdgeFlag = if (hasCrispStatusBarSnapshot) {
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            } else {
                0
            }
            val useBackgroundBlur = backdrop == TaskSwitcherBackdrop.SYSTEM_BLUR
            val blurBehindFlag = if (useBackgroundBlur) {
                WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            } else {
                0
            }
            panelWindowTop = topOffset
            return WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                (screenHeight - topOffset).coerceAtLeast(dp(320)),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    edgeToEdgeFlag or
                    blurBehindFlag,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                y = topOffset
                // A shrink-in opening's first frame is the app itself; a window fade would show
                // only the blur behind it for a moment.
                windowAnimations = if ((motion.growsFromApp && openingPicture != null) || (spectacle != null && spectaclePicture != null)) {
                    0
                } else {
                    R.style.GestureControlVisualTaskSwitcherAnimation
                }
                if (hasCrispStatusBarSnapshot && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setFitInsetsTypes(0)
                }
                if (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    useBackgroundBlur
                ) {
                    setBlurBehindRadius(systemBlurRadius())
                }
            }
        }
        val screenWidth = currentScreenWidthPixels()
        return WindowManager.LayoutParams(
            minOf((screenWidth * 0.88f).toInt(), dp(380)),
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
            // The compact list intentionally remains the original floating-panel choice.
        }
    }

    private fun statusBarStripParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        statusBarStripHeight,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        windowAnimations = R.style.GestureControlVisualTaskSwitcherAnimation
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            setFitInsetsTypes(0)
        }
    }

    private fun currentScreenWidthPixels(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        windowManager.currentWindowMetrics.bounds.width()
    } else {
        @Suppress("DEPRECATION")
        context.resources.displayMetrics.widthPixels
    }

    private fun currentScreenHeightPixels(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        windowManager.currentWindowMetrics.bounds.height()
    } else {
        @Suppress("DEPRECATION")
        context.resources.displayMetrics.heightPixels
    }

    private fun currentSystemBarInsets(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = windowManager.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars(),
            )
            return insets.top to insets.bottom
        }
        return systemDimensionPixelSize("status_bar_height") to
            systemDimensionPixelSize("navigation_bar_height")
    }

    @Suppress("DiscouragedApi")
    private fun systemDimensionPixelSize(name: String): Int {
        val identifier = context.resources.getIdentifier(name, "dimen", "android")
        return if (identifier != 0) context.resources.getDimensionPixelSize(identifier) else 0
    }

    private fun registerScreenStateReceiver() {
        if (screenReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                context,
                screenStateReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
                },
                ContextCompat.RECEIVER_EXPORTED,
            )
            screenReceiverRegistered = true
        }.onFailure { error ->
            Log.w(TAG, "Could not register screen-off receiver", error)
        }
    }

    private fun unregisterScreenStateReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { context.unregisterReceiver(screenStateReceiver) }
        screenReceiverRegistered = false
    }

    private fun registerShizuku() {
        if (!listenersRegistered) {
            listenersRegistered = true
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }
        connectIfAvailable()
    }

    private fun unregisterShizuku(removePrivilegedService: Boolean) {
        if (listenersRegistered) {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
            listenersRegistered = false
        }
        taskConnection.stop()
        if (removePrivilegedService) helperBinding.removeHelper()
        refreshGeneration += 1
        mainHandler.removeCallbacks(refreshHiddenVisualCache)
    }

    private fun connectIfAvailable() {
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!running) {
            loading = false
            canRequestPermission = false
            statusMessage = "Start Shiiki to view recent apps"
            return
        }
        val granted = runCatching {
            !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!granted) {
            loading = false
            canRequestPermission = true
            statusMessage = "Shiiki permission is needed for recent apps"
            return
        }
        canRequestPermission = false
        if (privilegedService == null) taskConnection.connect() else refreshTasks()
    }

    private fun requestShizukuPermission() {
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!running) {
            canRequestPermission = false
            statusMessage = "Start Shiiki to view recent apps"
            return
        }
        runCatching {
            loading = true
            canRequestPermission = false
            statusMessage = "Waiting for Shiiki permission…"
            Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST)
        }.onFailure {
            loading = false
            canRequestPermission = true
            statusMessage = "Could not request Shiiki permission"
        }
    }

    private fun refreshActiveApps() {
        if (style != TaskSwitcherStyle.VISUAL_GRID) return
        val service = privilegedService ?: return
        val generation = ++activeAppsGeneration
        val userId = android.os.Process.myUid() / 100_000
        Thread {
            val apps = runCatching {
                parseActiveApps(service.activeApps, userId).mapNotNull(::loadActiveApp)
            }.onFailure { Log.w(TAG, "Could not read active apps", it) }.getOrNull()
            runOnMain {
                if (generation == activeAppsGeneration && apps != null) activeApps = apps
            }
        }.start()
    }

    private fun loadActiveApp(entry: ActiveAppEntry): ActiveApp? {
        val packageManager = context.packageManager
        val info = runCatching { packageManager.getApplicationInfo(entry.packageName, 0) }.getOrNull()
            ?: return null
        val icon = synchronized(activeAppIcons) {
            activeAppIcons.getOrPut(entry.packageName) {
                runCatching { info.loadIcon(packageManager).toBitmap(144, 144).asImageBitmap() }.getOrNull()
            }
        }
        return ActiveApp(
            packageName = entry.packageName,
            label = info.loadLabel(packageManager).toString(),
            icon = icon,
            activeSinceElapsed = entry.activeSinceElapsed,
        )
    }

    private fun openActiveApps() {
        if (privilegedService == null) {
            openSystemActiveApps()
            return
        }
        pendingAppActionsTask = null
        showActiveApps = true
        refreshActiveApps()
    }

    /** Android's own list lives in the expanded Quick Settings footer. */
    private fun openSystemActiveApps() {
        dismiss()
        (context as? android.accessibilityservice.AccessibilityService)
            ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
    }

    private fun stopActiveApp(packageName: String) {
        val service = privilegedService ?: return
        if (packageName == context.packageName) return
        stoppingActiveApps += packageName
        Thread {
            val stopped = runCatching { service.stopApp(packageName) }.getOrDefault(false)
            runOnMain {
                stoppingActiveApps -= packageName
                if (stopped) {
                    activeApps = activeApps?.filterNot { it.packageName == packageName }
                    // Some apps restart their service at once; show what is really running.
                    mainHandler.postDelayed({ if (showing) refreshActiveApps() }, 900L)
                } else {
                    Toast.makeText(context, "Could not stop that app", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun openActiveApp(packageName: String) {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
        if (runCatching { context.startActivity(intent) }.isSuccess) dismiss()
    }

    private fun refreshTasks(refreshAllThumbnails: Boolean = true) {
        val service = privilegedService ?: return
        refreshActiveApps()
        val currentLayout = if (style == TaskSwitcherStyle.VISUAL_GRID) {
            GestureControlPreferences.read(context).recentsLayout
        } else {
            RecentsLayout.GRID
        }
        val portrait = currentLayout.portraitPreviews
        val (thumbnailWidthPx, thumbnailHeightPx) = if (portrait) {
            taskPortraitThumbnailRequestSize(currentScreenWidthPixels(), currentScreenHeightPixels())
        } else {
            taskThumbnailRequestSize(
                screenWidthPixels = currentScreenWidthPixels(),
                density = context.resources.displayMetrics.density,
                columnCount = taskSwitcherColumnCount(
                    currentScreenWidthPixels() / context.resources.displayMetrics.density,
                    currentScreenHeightPixels() / context.resources.displayMetrics.density,
                ),
            )
        }
        // Previews cut for the other shape are not reused; every one is fetched again.
        val shapeChanged = portrait != thumbnailsPortrait
        thumbnailsPortrait = portrait
        val refreshAll = refreshAllThumbnails || shapeChanged
        val hasCachedTasks = tasks.isNotEmpty()
        val cachedThumbnails = if (shapeChanged) emptyMap() else tasks.associate { it.taskId to it.thumbnail }
        val generation = ++refreshGeneration
        loading = !hasCachedTasks
        statusMessage = if (hasCachedTasks) "" else "Loading recent apps…"
        Thread {
            val taskApps = runCatching {
                loadRecentTaskApps(
                    rawTasks = service.getRecentTasks(RECENT_TASK_QUERY_SIZE),
                    cachedThumbnails = cachedThumbnails,
                )
            }.getOrNull()
            runOnMain {
                if (refreshGeneration != generation) return@runOnMain
                loading = false
                if (taskApps == null) {
                    tasks = emptyList()
                    pendingThumbnailTaskIds = emptySet()
                    statusMessage = "Could not read recent apps"
                } else {
                    tasks = taskApps
                    pendingThumbnailTaskIds = if (style == TaskSwitcherStyle.VISUAL_GRID) {
                        taskApps.filter { it.thumbnail == null }.mapTo(linkedSetOf()) { it.taskId }
                    } else {
                        emptySet()
                    }
                    statusMessage = if (taskApps.isEmpty()) "No recent apps" else ""
                }
            }
            if (style == TaskSwitcherStyle.LIST) return@Thread
            // Upright previews are big, so they are kept in 16-bit colour.
            val decodeOptions = BitmapFactory.Options().apply {
                if (portrait) inPreferredConfig = Bitmap.Config.RGB_565
            }
            taskApps.orEmpty().forEachIndexed { index, task ->
                if (
                    !shouldRefreshTaskThumbnail(
                        refreshAllThumbnails = refreshAll,
                        taskIndex = index,
                        hasCachedThumbnail = task.thumbnail != null,
                    )
                ) {
                    return@forEachIndexed
                }
                // Spotlight's big card is about twice as wide as the others.
                val sharper = currentLayout == RecentsLayout.SPOTLIGHT && index == 0
                val thumbnail = runCatching {
                    service.getRecentTaskThumbnail(
                        task.taskId,
                        if (sharper) (thumbnailWidthPx * 2).coerceAtMost(960) else thumbnailWidthPx,
                        if (sharper) (thumbnailHeightPx * 2).coerceAtMost(720) else thumbnailHeightPx,
                    ).takeIf(ByteArray::isNotEmpty)?.let { bytes ->
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)?.asImageBitmap()
                    }
                }.getOrNull()
                runOnMain {
                    if (refreshGeneration != generation) return@runOnMain
                    pendingThumbnailTaskIds -= task.taskId
                    if (thumbnail != null) {
                        tasks = tasks.map { current ->
                            if (current.taskId == task.taskId) current.copy(thumbnail = thumbnail)
                            else current
                        }
                    }
                }
            }
            runOnMain {
                if (refreshGeneration != generation) return@runOnMain
                statusMessage = if (tasks.isNotEmpty() && tasks.all { it.thumbnail == null }) {
                    "Task previews unavailable on this device"
                } else {
                    ""
                }
            }
        }.start()
    }

    // ---- Saved setups and the look strip (2026-10-27) ----

    /**
     * An empty spot: a tap closes Visual Recents (or the look strip, when it is open), a
     * long-press opens the look strip.
     */
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable
    private fun Modifier.emptySpotTaps(): Modifier = combinedClickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = ::emptySpotTap,
        onLongClick = {
            if (style == TaskSwitcherStyle.VISUAL_GRID && !lookStripOpen && !exiting && launchFlight == null && !clearing) {
                panelView?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                openLookStrip()
            }
        },
    )

    /**
     * A tap on an empty spot closes Visual Recents; mid-opening, a card's body drawn there opens its
     * app instead, once the bodies show their cards (until then the tap waits, as on a card).
     */
    private fun emptySpotTap() {
        if (lookStripOpen) {
            closeLookStrip()
            return
        }
        val drawnThere = spectacleTapTarget()
        if (drawnThere != null && holdForSpectacle { emptySpotTap() }) return
        if (drawnThere != null) activateTask(drawnThere) else dismissAnimated()
    }

    private fun refreshSetups() {
        val preferences = GestureControlPreferences.preferences(context)
        setups = VisualRecentsSetups.ensure(preferences)
        activeSetup = VisualRecentsSetups.active(preferences)
    }

    private fun stripHaptic() {
        panelView?.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun showStripNote(text: String) {
        stripNote = text
        mainHandler.removeCallbacks(endStripNote)
        mainHandler.postDelayed(endStripNote, STRIP_NOTE_MILLIS)
    }

    private fun openLookStrip() {
        val preferences = GestureControlPreferences.preferences(context)
        refreshSetups()
        lookStripStart = activeSetup to VisualRecentsSetups.snapshot(preferences)
        lookStripTab = VrLookTab.SAVED
        deleteAsk = null
        dotDeleteAsk = null
        pendingAppActionsTask = null
        lookStripOpen = true
        Log.i(VR_SETUPS_TAG, "Look strip open: ${setups.size} setups, active ${setups.firstOrNull { it.id == activeSetup }?.name}")
    }

    /** Done: Visual Recents keeps what it wears; a saved setup changes only on Update or Save as new. */
    private fun closeLookStrip() {
        refreshSetups()
        lookStripOpen = false
        deleteAsk = null
        Log.i(VR_SETUPS_TAG, "Look strip done: active ${setups.firstOrNull { it.id == activeSetup }?.name}")
    }

    private fun switchSetup(id: Long) {
        deleteAsk = null
        if (id == activeSetup) return
        if (!VisualRecentsSetups.wear(GestureControlPreferences.preferences(context), id)) return
        refreshSetups()
        Log.i(VR_SETUPS_TAG, "Switched to ${setups.firstOrNull { it.id == id }?.name}")
        onLookPicked()
    }

    /** Update: what Visual Recents wears now goes into the setup it is on. */
    private fun updateSetup() {
        deleteAsk = null
        val preferences = GestureControlPreferences.preferences(context)
        VisualRecentsSetups.updateActive(preferences)
        refreshSetups()
        lookStripStart = activeSetup to VisualRecentsSetups.snapshot(preferences)
        lookStripVersion++
        val name = setups.firstOrNull { it.id == activeSetup }?.name
        Log.i(VR_SETUPS_TAG, "Updated $name")
        showStripNote("Updated $name")
    }

    private fun switchSetupFromDots(id: Long) {
        if (id == activeSetup) return
        stripHaptic()
        switchSetup(id)
    }

    private fun saveNewSetup() {
        deleteAsk = null
        val preferences = GestureControlPreferences.preferences(context)
        val setup = VisualRecentsSetups.saveNew(preferences)
        if (setup == null) {
            showStripNote("At most ${VisualRecentsSetups.MAX} setups")
            return
        }
        refreshSetups()
        lookStripTab = VrLookTab.SAVED
        lookStripStart = setup.id to setup.values
        lookStripVersion++
        Log.i(VR_SETUPS_TAG, "Saved as new: ${setup.name}")
        showStripNote("Saved as ${setup.name}")
    }

    private fun deleteSetup(id: Long) {
        val name = setups.firstOrNull { it.id == id }?.name
        deleteAsk = null
        dotDeleteAsk = null
        val preferences = GestureControlPreferences.preferences(context)
        if (setups.size <= 1 || setups.none { it.id == id }) return
        val lookChanged = VisualRecentsSetups.delete(preferences, id)
        refreshSetups()
        if (lookChanged) onLookPicked()
        if (lookStripStart?.first == id) lookStripStart = activeSetup to VisualRecentsSetups.snapshot(preferences)
        lookStripVersion++
        Log.i(VR_SETUPS_TAG, "Deleted $name")
    }

    private fun undoLookStrip() {
        val (id, values) = lookStripStart ?: return
        val preferences = GestureControlPreferences.preferences(context)
        VisualRecentsSetups.restore(preferences, values)
        preferences.edit { putLong(VisualRecentsSetups.KEY_ACTIVE, id) }
        refreshSetups()
        Log.i(VR_SETUPS_TAG, "Undo in the look strip")
        onLookPicked()
    }

    private fun lookStripChanged(): Boolean {
        val (id, values) = lookStripStart ?: return false
        return id != activeSetup || values != VisualRecentsSetups.snapshot(GestureControlPreferences.preferences(context))
    }

    private fun onLookPicked(openingPicked: Boolean = false) {
        deleteAsk = null
        lookStripVersion++
        restyleLive(openingPicked)
    }

    /**
     * Wears what is stored now while Visual Recents stays open: the card look and its dials at
     * once, a new layout (fetching upright or landscape previews if its shape differs), opening an
     * app and Clear all for the next tap, and the opening, played again on the grid when it can be.
     * The openings that start from a picture of the app (Shrink, Tilt back, Unfold, Pull back,
     * Glass swell, Mosaic) and the background need what is taken as Visual Recents opens, so they
     * show from the next opening, and the strip says so.
     */
    private fun restyleLive(openingPicked: Boolean) {
        val settings = GestureControlPreferences.read(context)
        appActionsLook = settings.recentAppActionsLook
        launch = settings.recentsLaunch
        cardLook = settings.recentsCardLook
        glassLightSpeed = settings.recentsGlassLightPercent / 100f
        glassBend = settings.recentsGlassBendPercent / 100f
        glassDarkness = settings.recentsGlassDarknessPercent / 100f
        cardTiltStrength = settings.recentsCardTiltPercent / 100f
        cardDarkness = (if (BodyCards.hasGlow(cardLook)) settings.recentsCardGlowPercent else settings.recentsCardDarknessPercent) / 100f
        launchSpeed = settings.recentsLaunchSpeedPercent / 100f
        launchLift = settings.recentsLaunchLiftPercent / 100f
        launchSink = settings.recentsLaunchSinkPercent / 100f
        clearAllPlace = settings.recentsClearAllPlace
        clearSweep = settings.recentsClearSweep
        clearSweepSpeed = settings.recentsClearSweepSpeedPercent / 100f
        motionStrength = settings.recentsMotionStrengthPercent / 100f
        val newLayout = settings.recentsLayout
        if (newLayout != layout) {
            // A spectacle opening only runs in Grid; its closing would not fit another layout.
            if (spectacle != null && newLayout != RecentsLayout.GRID) {
                spectacle?.release()
                spectacle = null
            }
            val shapeChanged = newLayout.portraitPreviews != layout.portraitPreviews
            layout = newLayout
            if (shapeChanged) {
                presentedVisualTasks = null
                presentedPendingThumbnailTaskIds = emptySet()
                refreshTasks()
            }
        }
        val newMotion = settings.recentsMotion
        val live = !newMotion.usesAppPicture && spectacle == null && !(motion.growsFromApp && openingPicture != null)
        if (newMotion != motion && live) motion = newMotion
        if (newMotion == motion) {
            // Speed, Pace and the opening's own dials, from the strip's dials or a new opening.
            motionSpeed = settings.recentsMotionSpeedPercent / 100f * OpeningDial.pace(motion, settings.recentsMotionDials) * showSpeedScale
            spectacleDials = OpeningDial.fractions(motion, settings.recentsMotionDials)
        }
        if (openingPicked) {
            when {
                newMotion != motion -> showStripNote("${newMotion.displayName} plays from your next opening")
                motion == RecentsMotion.CASCADE || !animationsEnabled() -> showStripNote("${motion.displayName} plays from your next opening")
                else -> {
                    // Played again on the grid as it is.
                    openingPageShowing = true
                    openClock.floatValue = 0f
                    openingClockRun++
                }
            }
        }
        styleVersion++
        Log.i(VR_SETUPS_TAG, "Applied: card ${cardLook.preferenceValue}, layout ${layout.preferenceValue}, opening ${newMotion.preferenceValue}${if (newMotion != motion) " (next opening)" else ""}")
    }

    /**
     * The animation dials a tab offers after its choices (asked for on 2026-10-27): the opening's
     * Speed, Strength and its own dials (Pace and the rest), opening an app's Speed, Lift and Sink,
     * and Clear all's Speed. Each writes as it moves and is applied, the opening played again on the
     * grid where it can be, when the finger lifts. They are Visual Recents settings, so setups and
     * Undo carry them.
     */
    private fun vrLookDials(tab: VrLookTab): List<LookDial> {
        val preferences = GestureControlPreferences.preferences(context)
        val settings = GestureControlPreferences.read(context)
        val keys = GestureControlPreferences
        fun dial(label: String, key: String, value: Int, min: Int, max: Int, opening: Boolean) = LookDial(
            label, value, min, max,
            onChange = { preferences.edit { putInt(key, it) } },
            onDone = { onLookPicked(openingPicked = opening) },
        )
        val speedMin = keys.MIN_RECENTS_MOTION_SPEED
        val speedMax = keys.MAX_RECENTS_MOTION_SPEED
        // One tab holds every timing dial (2026-10-27: at the end of each tab's row they went unseen).
        if (tab != VrLookTab.TIMING) return emptyList()
        return buildList {
            val chosen = settings.recentsMotion
            add(dial("Opening speed", keys.KEY_RECENTS_MOTION_SPEED, settings.recentsMotionSpeedPercent, speedMin, speedMax, true))
            if (chosen.hasStrength) {
                add(dial("Strength", keys.KEY_RECENTS_MOTION_STRENGTH, settings.recentsMotionStrengthPercent,
                    keys.MIN_RECENTS_MOTION_STRENGTH, keys.MAX_RECENTS_MOTION_STRENGTH, true))
            }
            OpeningDial.of(chosen).forEach { own ->
                val key = own.key(chosen)
                add(dial(own.label, key, settings.recentsMotionDials[key] ?: own.defaultFor(chosen), own.min, own.max, true))
            }
            add(dial("App open speed", keys.KEY_RECENTS_LAUNCH_SPEED, settings.recentsLaunchSpeedPercent, speedMin, speedMax, false))
            add(dial("App lift", keys.KEY_RECENTS_LAUNCH_LIFT, settings.recentsLaunchLiftPercent, 0, 100, false))
            add(dial("App sink", keys.KEY_RECENTS_LAUNCH_SINK, settings.recentsLaunchSinkPercent, 0, 100, false))
            add(dial("Clear all speed", keys.KEY_RECENTS_CLEAR_SWEEP_SPEED, settings.recentsClearSweepSpeedPercent, speedMin, speedMax, false))
        }
    }

    private fun vrLookChoices(tab: VrLookTab): List<LookChoice> {
        val preferences = GestureControlPreferences.preferences(context)
        val settings = GestureControlPreferences.read(context)
        fun pick(key: String, value: String, openingPicked: Boolean = false) {
            preferences.edit { putString(key, value) }
            onLookPicked(openingPicked)
        }
        val modified = VisualRecentsSetups.isModified(preferences)
        return when (tab) {
            VrLookTab.SAVED -> setups.map { setup ->
                val asking = deleteAsk == setup.id
                LookChoice(
                    key = "setup-${setup.id}",
                    label = if (asking) "Delete ${setup.name}?" else if (setup.id == activeSetup && modified) "${setup.name} · changed" else setup.name,
                    chosen = setup.id == activeSetup,
                    onPick = { if (asking) deleteSetup(setup.id) else switchSetup(setup.id) },
                    onLongPress = { deleteAsk = if (setups.size > 1) setup.id else null },
                    asking = asking,
                )
            }
            VrLookTab.CARD -> RecentsCardLook.entries.map { look ->
                LookChoice("card-${look.preferenceValue}", look.displayName, look == settings.recentsCardLook, onPick = {
                    pick(GestureControlPreferences.KEY_RECENTS_CARD_LOOK, look.preferenceValue)
                })
            }
            VrLookTab.LAYOUT -> RecentsLayout.entries.map { layout ->
                LookChoice("layout-${layout.preferenceValue}", layout.displayName, layout == settings.recentsLayout, onPick = {
                    pick(GestureControlPreferences.KEY_RECENTS_LAYOUT, layout.preferenceValue)
                })
            }
            VrLookTab.OPENING -> RecentsMotion.entries.map { motion ->
                LookChoice("open-${motion.preferenceValue}", motion.displayName, motion == settings.recentsMotion, onPick = {
                    pick(GestureControlPreferences.KEY_RECENTS_MOTION, motion.preferenceValue, openingPicked = true)
                })
            }
            // Only dials (vrLookDials).
            VrLookTab.TIMING -> emptyList()
            VrLookTab.LAUNCH -> RecentsLaunch.entries.map { launch ->
                LookChoice("launch-${launch.preferenceValue}", launch.displayName, launch == settings.recentsLaunch, onPick = {
                    pick(GestureControlPreferences.KEY_RECENTS_LAUNCH, launch.preferenceValue)
                })
            }
            VrLookTab.CLEAR -> RecentsClearSweep.entries.map { sweep ->
                LookChoice("sweep-${sweep.preferenceValue}", sweep.displayName, sweep == settings.recentsClearSweep, onPick = {
                    pick(GestureControlPreferences.KEY_RECENTS_CLEAR_SWEEP, sweep.preferenceValue)
                })
            } + RecentsClearAllPlace.entries.map { place ->
                LookChoice("place-${place.preferenceValue}", "Button: ${place.displayName}", place == settings.recentsClearAllPlace, onPick = {
                    pick(GestureControlPreferences.KEY_RECENTS_CLEAR_ALL_PLACE, place.preferenceValue)
                })
            }
            VrLookTab.MENU -> RecentAppActionsLook.entries.map { look ->
                LookChoice("menu-${look.preferenceValue}", look.displayName, look == settings.recentAppActionsLook, onPick = {
                    pick(GestureControlPreferences.KEY_RECENT_APP_ACTIONS_LOOK, look.preferenceValue)
                })
            }
            VrLookTab.BACKGROUND -> RecentsBackground.entries.map { background ->
                LookChoice("bg-${background.preferenceValue}", background.displayName, background == settings.recentsBackground, onPick = {
                    pick(GestureControlPreferences.KEY_RECENTS_BACKGROUND, background.preferenceValue)
                    showStripNote("${background.displayName} shows from your next opening")
                })
            }
            VrLookTab.DOTS -> {
                val items = vrDotItems().let { if (it.size >= 2) it else it + DotItem(-1, "Next", Color(0xFF7FD3FF), Color(0xFF1E2A3C)) }
                SetupDotStyle.entries.map { style ->
                    LookChoice(
                        "dots-${style.storageValue}", style.displayName, style == dotStyle,
                        onPick = {
                            SetupDotStyle.choose(preferences, SetupDotStyle.VISUAL_RECENTS, style)
                            dotStyle = style
                            lookStripVersion++
                        },
                        preview = { DotStylePreview(style, items, activeSetup) },
                    )
                }
            }
        }
    }

    /** The setups as the dots draw them: each lit in its card look's own colour. */
    private fun vrDotItems(): List<DotItem> = setups.map { setup ->
        val look = RecentsCardLook.fromPreference(setup.values[GestureControlPreferences.KEY_RECENTS_CARD_LOOK] as? String)
        val short = setup.name.substringBefore(" · ")
        val name = if (setups.count { it.name.substringBefore(" · ") == short } > 1) setup.name else short
        val lit = vrLookAccent(look)
        DotItem(setup.id, name, lit, Color(lit.red * 0.3f, lit.green * 0.3f, lit.blue * 0.3f))
    }

    @Composable
    private fun VisualRecentsLookStrip() {
        val version = lookStripVersion
        val choices = remember(lookStripTab, version, setups, activeSetup, deleteAsk, dotStyle) { vrLookChoices(lookStripTab) }
        val dials = remember(lookStripTab, version, activeSetup) { vrLookDials(lookStripTab) }
        val changed = remember(version, activeSetup) { lookStripChanged() }
        val modified = remember(version, activeSetup) { VisualRecentsSetups.isModified(GestureControlPreferences.preferences(context)) }
        val shape = RoundedCornerShape(22.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            stripNote?.let { note ->
                Text(
                    note,
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            GestureControlTheme(fillWindow = false, panel = true, forceDark = true) {
                LookStripPanel(
                    tabs = VrLookTab.entries.map { LookTab(it.name, it.label) },
                    selected = lookStripTab.name,
                    onTab = { id ->
                        deleteAsk = null
                        lookStripTab = VrLookTab.valueOf(id)
                    },
                    choices = choices,
                    note = null,
                    canUndo = changed,
                    canSave = setups.size < VisualRecentsSetups.MAX,
                    fullLabel = "${VisualRecentsSetups.MAX} of ${VisualRecentsSetups.MAX}",
                    doneOnLeft = false,
                    onUndo = ::undoLookStrip,
                    onSave = ::saveNewSetup,
                    onDone = ::closeLookStrip,
                    onUpdate = if (modified) ::updateSetup else null,
                    haptic = ::stripHaptic,
                    height = VR_LOOK_STRIP_DP.dp,
                    dials = dials,
                    surface = Modifier
                        .clip(shape)
                        .background(Color(0xFF15131C))
                        .border(1.dp, Color.White.copy(alpha = 0.30f), shape),
                )
            }
        }
    }

    /**
     * The setup dots in the header, between the app count and the page dots ([SetupDots], shared
     * with the panels): a tap on a dot switches, a long-press asks to delete it, and a finger
     * sliding along them switches as it goes.
     */
    @Composable
    private fun VisualRecentsSetupDots() {
        val asking = dotDeleteAsk?.let { id -> setups.firstOrNull { it.id == id } }
        Box(
            Modifier
                .onGloballyPositioned { dotSlotCoordinates = it }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onLongPress = { at ->
                            val id = vrDotAt(at) ?: return@detectTapGestures
                            stripHaptic()
                            dotDeleteAsk = id
                            mainHandler.removeCallbacks(endDotDeleteAsk)
                            mainHandler.postDelayed(endDotDeleteAsk, VR_DOT_DELETE_ASK_MILLIS)
                        },
                        onTap = { at ->
                            val ask = dotDeleteAsk
                            if (ask != null) {
                                dotDeleteAsk = null
                                if (dotDeleteArea?.inflate(4f)?.contains(at) == true) {
                                    stripHaptic()
                                    deleteSetup(ask)
                                }
                                return@detectTapGestures
                            }
                            vrDotAt(at)?.let(::switchSetupFromDots)
                        },
                    )
                }
                .slideAlongDots(
                    areas = setupDotAreas,
                    enabled = { showing && !exiting && dotDeleteAsk == null && setups.size >= 2 },
                    order = { setups.map { it.id } },
                    active = { activeSetup },
                    onStep = ::switchSetupFromDots,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (asking != null) {
                DotDeleteAsk(asking.name, slot = { dotSlotCoordinates }, onArea = { dotDeleteArea = it })
            } else {
                SetupDots(
                    style = dotStyle,
                    items = remember(setups) { vrDotItems() },
                    active = activeSetup,
                    slot = { dotSlotCoordinates },
                    areas = setupDotAreas,
                )
            }
        }
    }

    private fun vrDotAt(at: Offset): Long? {
        if (setups.size < 2) return null
        return setupDotAreas.entries.firstOrNull { (id, box) -> setups.any { it.id == id } && box.inflate(4f).contains(at) }?.key
    }

    /** The body card looks need runtime shaders; below Android 13 they are a plain still pane. */
    private fun bodyCardsLive(): Boolean =
        BodyCards.isBody(cardLook) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /**
     * Where a task's preview is drawn right now. A body look may have slid it with the tilt, or
     * drawn it smaller as its box's floor; flights and menus start from what is on screen.
     */
    private fun shownCardBounds(taskId: Int): androidx.compose.ui.geometry.Rect? {
        val laidOut = taskCardBounds[taskId] ?: return null
        if (!bodyCardsLive()) return laidOut
        return BodyCards.shownPreview(
            cardLook, laidOut, cardTilt.x, cardTilt.y, BodyCards.seedOf(taskId), bodyClock.floatValue,
            context.resources.displayMetrics.density,
        )
    }

    private fun shownLabelBounds(taskId: Int): androidx.compose.ui.geometry.Rect? {
        val laidOut = taskLabelBounds[taskId] ?: return null
        if (!bodyCardsLive()) return laidOut
        return laidOut.translate(
            BodyCards.contentShift(
                cardLook, cardTilt.x, cardTilt.y, BodyCards.seedOf(taskId), bodyClock.floatValue,
                context.resources.displayMetrics.density,
            ),
        )
    }

    /** Each task's icon colour for the scene openings' light, made once per task. */
    private val spectacleCardColours = HashMap<Int, Int>()

    /** Where the last finger went down on Visual Recents, window px (for a tap mid-opening). */
    private var lastDownPoint = Offset.Unspecified

    /** Whether an opening that hands cards over mid-flight is still playing. */
    private fun spectacleTakesTapsMidOpening(): Boolean {
        val opening = spectacle ?: return false
        return opening.runsUnderLaunch && !exiting && showing && openClock.floatValue < opening.openMillis
    }

    /** Whether any spectacle opening is still playing (it may say which card a touch means). */
    private fun spectacleStillOpening(): Boolean {
        val opening = spectacle ?: return false
        return !exiting && showing && openClock.floatValue < opening.openMillis
    }

    /**
     * The task a touch mid-opening means, or null to use the card under the finger: the card whose
     * body is drawn there (Divide, Resonance), or whose place it is (Lanterns, Spin: cards still on
     * their way would otherwise take the touch, or none would).
     */
    private fun spectacleTapTarget(): Int? {
        if (!spectacleStillOpening()) return null
        val point = lastDownPoint.takeIf { it.isSpecified } ?: return null
        val index = spectacle?.cardAt(point)?.takeIf { it >= 0 } ?: return null
        return cardIndexOnOpeningPage.entries.firstOrNull { it.value == index }?.key
    }

    /**
     * Mid-opening, where a task's preview is drawn right now: its laid-out preview moved and scaled
     * with its card's body as the spectacle draws it ([RecentsSpectacle.shownCardRect]).
     */
    private fun spectacleShownPreview(taskId: Int): androidx.compose.ui.geometry.Rect? {
        if (!spectacleTakesTapsMidOpening()) return null
        val index = cardIndexOnOpeningPage[taskId] ?: return null
        val body = spectacle?.shownCardRect(index) ?: return null
        val slot = cardSlots[taskId] ?: return null
        val preview = taskCardBounds[taskId] ?: return null
        if (slot.width <= 0f || slot.height <= 0f) return null
        val sx = body.width / slot.width
        val sy = body.height / slot.height
        return androidx.compose.ui.geometry.Rect(
            body.left + (preview.left - slot.left) * sx,
            body.top + (preview.top - slot.top) * sy,
            body.left + (preview.right - slot.left) * sx,
            body.top + (preview.bottom - slot.top) * sy,
        )
    }

    private fun activateTask(taskId: Int) {
        val service = privilegedService ?: return
        if (launchFlight != null || clearing) return
        // Mid-opening, the card under the finger is the body drawn there now, not the slot it lands in.
        val target = spectacleTapTarget() ?: taskId
        if (target != taskId) Log.d(TAG, "${motion.preferenceValue}: tap meant for the card drawn there now ($taskId -> $target)")
        if (holdForSpectacle { activateTask(target) }) return
        val task = (presentedVisualTasks ?: tasks).firstOrNull { it.taskId == target }
        val card = spectacleShownPreview(target) ?: shownCardBounds(target)
        if (
            style == TaskSwitcherStyle.VISUAL_GRID && launch != RecentsLaunch.INSTANT &&
            task != null && card != null && rootSize != IntSize.Zero && !exiting && animationsEnabled()
        ) {
            startLaunchFlight(service, task, card)
            return
        }
        busyTaskIds += target
        Thread {
            val succeeded = runCatching {
                service.moveRecentTaskToFront(target)
            }.getOrDefault(false)
            runOnMain {
                if (!showing) return@runOnMain
                busyTaskIds -= target
                if (succeeded) dismiss() else statusMessage = "Could not open that recent app"
            }
        }.start()
    }


    private fun dropReturnPicture() {
        returnPicture?.takeIf { !it.isRecycled }?.recycle()
        returnPicture = null
        returnBounds = null
        returnUnder = null
    }

    private fun releaseOpeningPicture() {
        dropReturnPicture()
        // The opening lets go of its pictures before they are recycled under it.
        spectacle?.release()
        openingPicture = null
        openingPictureBitmap?.takeIf { !it.isRecycled }?.recycle()
        openingPictureBitmap = null
        spectaclePicture = null
        spectaclePictureBitmap?.takeIf { !it.isRecycled }?.recycle()
        spectaclePictureBitmap = null
        spectacleStripGround = null
        spectacleBackdrop = null
        spectacleStatusBarPx = 0f
    }

    /**
     * The spectacle openings' picture: the app's window, or from Home the launcher's window over
     * Home's photo ([under]), with the display's own status-bar strip drawn into its top, rendered
     * once as one screen-sized hardware bitmap. Null when there is nothing to add (the window
     * picture is then used as it is) or it could not be made.
     */
    private fun composeSpectaclePicture(
        app: Bitmap,
        bounds: android.graphics.Rect,
        status: Bitmap?,
        under: Bitmap?,
    ): Bitmap? {
        val strip = status?.takeIf { !it.isRecycled }
        val photo = under?.takeIf { !it.isRecycled }
        if ((strip == null && photo == null) || app.isRecycled || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val startedAt = SystemClock.uptimeMillis()
        return runCatching {
            val width = currentScreenWidthPixels()
            val height = currentScreenHeightPixels()
            val picture = android.graphics.Picture()
            val canvas = picture.beginRecording(width, height)
            if (photo != null) {
                canvas.drawBitmap(
                    photo, null, android.graphics.Rect(0, 0, width, height),
                    android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG),
                )
            }
            canvas.drawBitmap(app, bounds.left.toFloat(), bounds.top.toFloat(), null)
            if (strip != null) {
                // The ground under the icons, before they go in: stretching the strip's last rows
                // over it smeared Home's wallpaper into streaks (seen on the Pixel, 2026-10-28).
                val stripHeight = strip.height.coerceIn(1, height)
                val ground = android.graphics.Picture()
                val groundCanvas = ground.beginRecording(width, stripHeight)
                if (photo != null) {
                    groundCanvas.drawBitmap(
                        photo, null, android.graphics.Rect(0, 0, width, height),
                        android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG),
                    )
                }
                groundCanvas.drawBitmap(app, bounds.left.toFloat(), bounds.top.toFloat(), null)
                ground.endRecording()
                spectacleStripGround = runCatching {
                    Bitmap.createBitmap(ground, width, stripHeight, Bitmap.Config.HARDWARE).asImageBitmap()
                }.onFailure { Log.w(TAG, "Could not make the status strip's ground", it) }.getOrNull()
                canvas.drawBitmap(strip, 0f, 0f, null)
            }
            picture.endRecording()
            Bitmap.createBitmap(picture, width, height, Bitmap.Config.HARDWARE)
        }.onSuccess {
            Log.d(
                TAG,
                "Spectacle picture${if (photo != null) " over Home's photo" else ""}" +
                    " with status strip ${strip?.width ?: 0}x${strip?.height ?: 0} in ${SystemClock.uptimeMillis() - startedAt}ms",
            )
        }.onFailure { Log.w(TAG, "Could not compose the opening picture", it) }.getOrNull()
    }

    /**
     * Fills [spectacleFrame] for this moment; false when the spectacle has nothing to draw (none, it
     * has settled or ended, or an app launch or Clear all has taken over).
     */
    private fun fillSpectacleFrame(size: Size, forPrepare: Boolean = false): Boolean {
        val opening = spectacle ?: return false
        val f = spectacleFrame
        val closing = exiting
        f.opening = !closing
        f.time = openClock.floatValue
        f.exit = exitProgress.floatValue
        if (!forPrepare) {
            if (clearing) return false
            if (launchFlight != null && !opening.runsUnderLaunch) return false
            if (!f.running(opening.openMillis)) return false
        }
        val flight = launchFlight
        f.launching = if (flight != null) cardIndexOnOpeningPage[flight.task.taskId] ?: -1 else -1
        f.launchPose = if (flight != null) spectacleLaunchPose else null
        f.returning = exitReturnsToApp
        f.size = size
        f.density = context.resources.displayMetrics.density
        f.slots.clear()
        f.cardLayers.clear()
        if (cardIndexOnOpeningPage.isNotEmpty() && !opening.needsCardLayers) {
            val ordered = cardIndexOnOpeningPage.entries.sortedBy { it.value }
            for (entry in ordered) {
                val slot = cardSlots[entry.key] ?: continue
                f.slots.add(slot)
                f.cardLayers.add(cardLayers[entry.key])
            }
        } else if (cardIndexOnOpeningPage.isNotEmpty()) {
            // Mosaic: by index, so tile k is card k. A card not laid out yet keeps its place as an
            // empty slot (its tile is then a piece with no card), so no later card moves down a place.
            var last = -1
            for (index in cardIndexOnOpeningPage.values) if (index > last) last = index
            for (i in 0..last) {
                f.slots.add(androidx.compose.ui.geometry.Rect.Zero)
                f.cardLayers.add(null)
            }
            for ((taskId, index) in cardIndexOnOpeningPage) {
                if (index < 0) continue
                cardSlots[taskId]?.let { f.slots[index] = it }
                f.cardLayers[index] = cardLayers[taskId]
            }
        }
        f.columns = gridColumns
        f.cardColours.fill(0)
        if (opening.usesCardColours && cardIndexOnOpeningPage.isNotEmpty()) {
            for ((taskId, index) in cardIndexOnOpeningPage) {
                if (index < 0 || index >= f.cardColours.size) continue
                f.cardColours[index] = spectacleCardColours.getOrPut(taskId) {
                    val icon = tasks.firstOrNull { it.taskId == taskId }?.icon
                    if (icon == null) 0 else runCatching { iconGlowColour(icon.asAndroidBitmap()) }.getOrDefault(0)
                }
            }
        }
        f.appPicture = spectaclePicture
        f.appRect = spectaclePictureRect.translate(0f, -panelWindowTop.toFloat())
        f.statusBarPx = if (spectaclePicture != null) spectacleStatusBarPx else 0f
        f.stripGround = if (spectaclePicture != null && spectacleStatusBarPx > 0f) spectacleStripGround else null
        f.statusIcons = statusBarOverlay?.takeIf { !it.isRecycled && statusBarStripHeight == 0 }?.let { icons ->
            spectacleIcons?.takeIf { spectacleIconsOf === icons } ?: icons.asImageBitmap().also {
                spectacleIcons = it
                spectacleIconsOf = icons
            }
        }
        f.backdrop = spectacleBackdrop
        // Where the backdrop is laid (see sliceModifier) and how dark its tint is.
        f.backdropRect = when {
            wallpaperBackground -> androidx.compose.ui.geometry.Rect(
                0f, -panelWindowTop.toFloat(), size.width, (snapshotScreenHeight - panelWindowTop).toFloat(),
            )
            statusBarStripHeight > 0 -> androidx.compose.ui.geometry.Rect(
                0f, -statusBarStripHeight.toFloat(), size.width, (snapshotScreenHeight - statusBarStripHeight).toFloat(),
            )
            else -> androidx.compose.ui.geometry.Rect(Offset.Zero, size)
        }
        f.backdropShade = spectacleBackdropShade
        f.thumb = spectacleThumbPoint(size)
        f.thumbOnLeft = spectacleThumb?.side == HandleSide.LEFT
        f.screenCornerPx = screenCornerRadiusPx()
        f.dials = spectacleDials
        f.preview = false
        return true
    }

    /** The pose a card at an opening-page index takes under the opening app's flight (as [applyLaunchMotion] poses it). */
    private val spectacleLaunchPose: (Int, CardPose) -> Boolean = { index, out ->
        val flight = launchFlight
        val taskId = cardIndexOnOpeningPage.entries.firstOrNull { it.value == index }?.key
        val slot = taskId?.let { cardSlots[it] }
        if (flight == null || slot == null) {
            false
        } else if (taskId == flight.task.taskId) {
            // As in the grid: its picture has taken off, the card itself slips away underneath.
            out.reset()
            out.alpha = 1f - VisualRecentsMotion.fraction(launchClock.floatValue, 0f, RecentsLaunchMotion.CARD_HANDOVER_MILLIS)
            true
        } else {
            RecentsLaunchMotion.poseOther(out, launch, launchClock.floatValue, flight.card, slot, flight.screen, launchSink)
            true
        }
    }

    /** Where the swipe that opened Visual Recents ended, on its edge, in window pixels. */
    private fun spectacleThumbPoint(size: Size): Offset {
        val anchor = spectacleThumb ?: return VisualRecentsMotion.defaultThumb(size)
        val y = (anchor.screenY - panelWindowTop).coerceIn(0f, size.height)
        return Offset(if (anchor.side == HandleSide.LEFT) 0f else size.width, y)
    }

    private fun GraphicsLayerScope.applySpectacleEffect() {
        val opening = spectacle ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val running = fillSpectacleFrame(Size(size.width, size.height))
        val effect = if (running) opening.renderEffect(spectacleFrame) else null
        renderEffect = effect?.asComposeRenderEffect()
    }

    // The status icons as an ImageBitmap for the spectacles, made once per picture.
    private var spectacleIcons: ImageBitmap? = null
    private var spectacleIconsOf: Bitmap? = null
    private val spectacleChromeMatrix = android.graphics.Matrix()

    /**
     * Draws the header pills or Clear all through the spectacle's homography for this moment
     * ([RecentsSpectacle.chromeMatrix]; Corridor hangs them on its wall), flat otherwise.
     */
    private fun Modifier.spectacleChromeTransform(): Modifier {
        if (spectacle == null) return this
        var origin = Offset.Zero
        return onPlaced { origin = it.positionInRoot() }.drawWithContent {
            val opening = spectacle
            val clock = openClock.floatValue
            val exit = exitProgress.floatValue
            val m = spectacleChromeMatrix
            if (opening == null || (!exiting && clock >= opening.openMillis) || !opening.chromeMatrix(m, !exiting, clock, exit)) {
                drawContent()
                return@drawWithContent
            }
            m.preTranslate(origin.x, origin.y)
            m.postTranslate(-origin.x, -origin.y)
            val canvas = drawContext.canvas.nativeCanvas
            canvas.save()
            canvas.concat(m)
            drawContent()
            canvas.restore()
        }
    }

    private fun spectacleChromeAlpha(): Float {
        val opening = spectacle ?: return 1f
        val clock = openClock.floatValue
        if (!exiting && clock >= opening.openMillis) return 1f
        return opening.chromeAlpha(!exiting, clock, exitProgress.floatValue)
    }

    private fun spectacleChromeLiftDp(): Float {
        val opening = spectacle ?: return 0f
        val clock = openClock.floatValue
        if (!exiting && clock >= opening.openMillis) return 0f
        return opening.chromeLiftDp(!exiting, clock, exitProgress.floatValue)
    }

    /**
     * A spectacle opening turns the app itself into the grid, and an app launch or Clear all cannot
     * take over mid-way without cutting it: a tap on a card or on Clear all meanwhile waits until the
     * opening has landed (at most about 0.6 s at his Speed) instead. True when [action] was held.
     */
    private fun holdForSpectacle(action: () -> Unit): Boolean {
        val opening = spectacle ?: return false
        if (exiting || !showing) return false
        val left = opening.tapWaitFor(openClock.floatValue, spectacleDials, spectaclePicture != null)
        if (left <= 0f) {
            tapHoldLogged = false
            return false
        }
        val waitingAlready = tapHoldLogged
        tapHoldLogged = true
        heldTap?.let(mainHandler::removeCallbacks)
        val run = Runnable {
            heldTap = null
            if (showing && !exiting) action()
        }
        heldTap = run
        mainHandler.postDelayed(run, (left / motionSpeed.coerceAtLeast(0.05f)).roundToLong() + 24L)
        if (!waitingAlready) Log.d(TAG, "${motion.preferenceValue}: holding a tap ${left.roundToInt()} ms until the opening can take it")
        return true
    }

    /** Whether the app's own picture is still flying (its card stays hidden meanwhile). */
    private fun appPictureShown(): Boolean {
        if (openingPicture == null || rootSize == IntSize.Zero) return false
        val clock = openClock.floatValue
        if (clock >= openingClockLimit) return false
        return placeAppPicture(opening = true, clock = clock, exit = 0f)
    }

    private fun placeAppPicture(opening: Boolean, clock: Float, exit: Float): Boolean {
        val originId = openingTaskId ?: return false
        val density = context.resources.displayMetrics.density
        val start = openingPictureScreenRect.translate(0f, -panelWindowTop.toFloat())
        val card = shownCardBounds(originId)
        if (card == null) {
            // Until its card is laid out, the app simply fills the screen.
            if (!opening) return false
            appPictureFrame.rect = start
            appPictureFrame.progress = 0f
            appPictureFrame.corner = screenCornerRadiusPx()
            appPictureFrame.rotationX = 0f
            return true
        }
        return VisualRecentsMotion.appPicture(
            frame = appPictureFrame,
            motion = motion,
            opening = opening,
            time = clock,
            exit = exit,
            start = start,
            card = card,
            bounds = Size(rootSize.width.toFloat(), rootSize.height.toFloat()),
            screenCorner = screenCornerRadiusPx(),
            cardCorner = TASK_PREVIEW_CORNER_DP * density,
        )
    }

    /**
     * The app you were in, as a picture: shrinking into its card while Visual Recents opens, and
     * growing back into the app when you close it by tapping outside.
     */
    @Composable
    private fun OpeningAppPicture() {
        val picture = openingPicture ?: return
        val path = remember { Path() }
        val corner = remember { screenCornerRadiusPx() }
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val closing = exiting
                    val shown = if (closing) {
                        exitReturnsToApp && placeAppPicture(false, 0f, exitProgress.floatValue)
                    } else {
                        appPictureShown()
                    }
                    alpha = if (shown) 1f else 0f
                    val rect = appPictureFrame.rect
                    if (shown && appPictureFrame.rotationX != 0f && size.width > 0f && size.height > 0f) {
                        rotationX = appPictureFrame.rotationX
                        cameraDistance = 9f * density
                        transformOrigin = TransformOrigin(rect.center.x / size.width, rect.center.y / size.height)
                    } else {
                        rotationX = 0f
                    }
                },
        ) {
            val closing = exiting
            val shown = if (closing) {
                exitReturnsToApp && placeAppPicture(false, 0f, exitProgress.floatValue)
            } else {
                appPictureShown()
            }
            if (!shown) return@Canvas
            val rect = appPictureFrame.rect
            val p = appPictureFrame.progress
            // Depth while it travels: a soft shadow, strongest mid-way.
            val shadow = sin(Math.PI.toFloat() * p) * 0.8f
            if (shadow > 0.01f) {
                for (layer in 1..4) {
                    val spread = layer * 4.dp.toPx()
                    drawRoundRect(
                        Color.Black.copy(alpha = 0.07f * shadow),
                        topLeft = Offset(rect.left - spread, rect.top - spread + 6.dp.toPx() * shadow),
                        size = Size(rect.width + spread * 2f, rect.height + spread * 2f),
                        cornerRadius = CornerRadius(appPictureFrame.corner + spread),
                    )
                }
            }
            path.reset()
            path.addRoundRect(RoundRect(rect, CornerRadius(appPictureFrame.corner)))
            clipPath(path) {
                drawRect(Color(0xFF1B1E26), rect.topLeft, rect.size)
                drawCoverImage(picture, rect, layout.portraitPreviews, alpha = 1f)
            }
        }
    }

    /**
     * The tapped card becomes its app: its picture grows to fill the screen while the app is
     * brought to the front underneath, then fades to reveal it ([LaunchFlightClock]).
     */
    private fun startLaunchFlight(
        service: IPrivilegedControlService,
        task: RecentTaskApp,
        card: androidx.compose.ui.geometry.Rect,
    ) {
        val density = context.resources.displayMetrics.density
        val screenWidth = currentScreenWidthPixels()
        val screenHeight = currentScreenHeightPixels()
        // The panel starts below the status bar on some phones; the app fills the whole screen.
        val top = -panelWindowTop.toFloat()
        val flight = LaunchFlight(
            task = task,
            card = card,
            topAligned = layout.portraitPreviews,
            screenAspect = screenWidth.toFloat() / screenHeight.coerceAtLeast(1),
            screen = androidx.compose.ui.geometry.Rect(0f, top, screenWidth.toFloat(), top + screenHeight),
            screenCorner = screenCornerRadiusPx(),
            cardCorner = TASK_PREVIEW_CORNER_DP * density,
        )
        pendingAppActionsTask = null
        launchClock.floatValue = 0f
        handoffFade.floatValue = 0f
        launchFlight = flight
        mainHandler.removeCallbacks(launchFallback)
        mainHandler.postDelayed(
            launchFallback,
            (RecentsLaunchMotion.millis(launch) / launchSpeed).roundToLong() + LAUNCH_SAFETY_MILLIS,
        )
        Log.i(TAG, "Launch flight ($launch) into ${task.packageName}")
        val startedAt = SystemClock.uptimeMillis()
        // The card's own preview is a small crop; the whole screen, sharp, replaces it while the
        // card is still small, so the picture is the app itself by the time it fills the screen.
        Thread {
            val picture = runCatching {
                service.getRecentTaskScreen(
                    task.taskId,
                    (screenWidth * LAUNCH_PICTURE_SCALE).roundToInt(),
                    (screenHeight * LAUNCH_PICTURE_SCALE).roundToInt(),
                ).takeIf(ByteArray::isNotEmpty)?.let { bytes ->
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }.onFailure { Log.w(TAG, "Launch flight picture unavailable", it) }.getOrNull()
            runOnMain {
                if (launchFlight !== flight || picture == null) return@runOnMain
                Log.d(
                    TAG,
                    "Launch flight picture in ${SystemClock.uptimeMillis() - startedAt} ms " +
                        "at ${launchClock.floatValue.roundToInt()} ms of the flight",
                )
                flight.sharpArrivedAt = launchClock.floatValue
                flight.sharpPicture = picture
            }
        }.start()
        Thread {
            val moved = runCatching { service.moveRecentTaskToFront(task.taskId) }.getOrDefault(false)
            runOnMain {
                if (launchFlight !== flight) return@runOnMain
                flight.moved = moved
                if (moved && task.packageName == foregroundPackageAtOpen && flight.appShownAtUptime < 0L) {
                    flight.appShownAtUptime = SystemClock.uptimeMillis()
                }
                if (!moved) {
                    Log.w(TAG, "Launch flight: could not open ${task.packageName}")
                    Toast.makeText(context, "Could not open that recent app", Toast.LENGTH_SHORT).show()
                    completeDismiss(immediate = true)
                }
            }
        }.start()
    }

    /** Runs a flight's clock, then hands over to the app once it is up and fades the picture out. */
    @Composable
    private fun LaunchFlightClock(flight: LaunchFlight) {
        LaunchedEffect(flight) {
            val total = RecentsLaunchMotion.millis(launch)
            var last = withFrameMillis { it }
            var elapsed = 0f
            var filledAt = -1L
            while (true) {
                val frame = withFrameMillis { it }
                elapsed += (frame - last).toFloat().coerceAtMost(VisualRecentsMotion.MAX_FRAME_STEP_MILLIS) * launchSpeed
                last = frame
                launchClock.floatValue = elapsed
                if (elapsed < total) continue
                val now = SystemClock.uptimeMillis()
                if (filledAt < 0L) {
                    filledAt = now
                    releaseWindowForHandoff()
                }
                if (flight.moved != true) continue
                val shownAt = flight.appShownAtUptime
                val appReady = shownAt >= 0L && now - shownAt >= RecentsLaunchMotion.HANDOFF_SETTLE_MILLIS
                if (appReady || now - filledAt >= RecentsLaunchMotion.HANDOFF_FALLBACK_MILLIS) break
            }
            val start = withFrameMillis { it }
            while (true) {
                val frame = withFrameMillis { it }
                val fade = ((frame - start) / RecentsLaunchMotion.HANDOFF_FADE_MILLIS).coerceIn(0f, 1f)
                handoffFade.floatValue = fade
                if (fade >= 1f) break
            }
            Log.d(TAG, "Launch flight handed over to ${flight.task.packageName}")
            completeDismiss(immediate = true)
        }
    }

    /**
     * Once the picture covers the whole screen, the window lets touches through to the app and
     * drops its blur, so the fade reveals the app exactly as it is.
     */
    private fun releaseWindowForHandoff() {
        val panel = panelView ?: return
        val current = panel.layoutParams as? WindowManager.LayoutParams ?: return
        val params = WindowManager.LayoutParams().apply {
            copyFrom(current)
            flags = current.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && backdrop == TaskSwitcherBackdrop.SYSTEM_BLUR) {
                setBlurBehindRadius(0)
            }
            windowAnimations = 0
        }
        runCatching { windowManager.updateViewLayout(panel, params) }
            .onFailure { Log.w(TAG, "Could not release the window for the hand-off", it) }
    }

    private fun screenCornerRadiusPx(): Float {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val radius = runCatching {
                windowManager.currentWindowMetrics.windowInsets
                    .getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius
            }.getOrNull()
            if (radius != null && radius > 0) return radius.toFloat()
        }
        return 0f
    }

    /** The flying picture: the card's preview, then the sharp whole screen, growing to fill it. */
    @Composable
    private fun LaunchPicture(flight: LaunchFlight) {
        val path = remember { Path() }
        val sharp = flight.sharpPicture
        Canvas(Modifier.fillMaxSize()) {
            val time = launchClock.floatValue
            val rect = RecentsLaunchMotion.pictureRect(launch, time, flight.card, flight.screen, launchLift)
            val corner = RecentsLaunchMotion.pictureCorner(launch, time, flight.cardCorner, flight.screenCorner)
            val p = RecentsLaunchMotion.progress(launch, time)
            // A soft shadow under the lifted card, gone by the time it fills the screen.
            val shadow = (1f - p) * (0.4f + 0.6f * launchLift)
            if (shadow > 0.01f) {
                for (layer in 1..4) {
                    val spread = layer * 4.dp.toPx()
                    drawRoundRect(
                        Color.Black.copy(alpha = 0.07f * shadow),
                        topLeft = Offset(rect.left - spread, rect.top - spread + 6.dp.toPx() * shadow),
                        size = Size(rect.width + spread * 2f, rect.height + spread * 2f),
                        cornerRadius = CornerRadius(corner + spread),
                    )
                }
            }
            path.reset()
            path.addRoundRect(RoundRect(rect, CornerRadius(corner)))
            clipPath(path) {
                drawRect(Color(0xFF1B1E26), rect.topLeft, rect.size)
                val thumbnail = flight.task.thumbnail
                if (thumbnail != null) {
                    drawScreenPart(thumbnail, rect, flight.screenAspect, flight.topAligned)
                } else {
                    val icon = flight.task.icon
                    drawImage(icon, Offset(rect.center.x - icon.width / 2f, rect.center.y - icon.height / 2f))
                }
                if (sharp != null) {
                    val fade = ((time - flight.sharpArrivedAt) / RecentsLaunchMotion.SHARP_PICTURE_FADE_MILLIS)
                        .coerceIn(0f, 1f)
                    drawCoverImage(sharp, rect, flight.topAligned, alpha = fade)
                }
            }
        }
    }

    /** The header and Clear all fade with the other cards while an app opens. */
    private fun chromeAlpha(): Float {
        if (launchFlight == null) return 1f
        return RecentsLaunchMotion.chromeAlpha(launch, launchClock.floatValue, launchSink)
    }

    private fun GraphicsLayerScope.applyLaunchMotion(taskId: Int, flight: LaunchFlight) {
        val time = launchClock.floatValue
        if (taskId == flight.task.taskId) {
            // Its picture has taken off; the card itself (name and frame) slips away underneath.
            alpha = 1f - VisualRecentsMotion.fraction(time, 0f, RecentsLaunchMotion.CARD_HANDOVER_MILLIS)
            return
        }
        val slot = cardSlots[taskId] ?: return
        RecentsLaunchMotion.poseOther(cardPose, launch, time, flight.card, slot, flight.screen, launchSink)
        translationX = cardPose.translationX
        translationY = cardPose.translationY
        scaleX = cardPose.scaleX
        scaleY = cardPose.scaleY
        alpha = cardPose.alpha
    }

    private fun GraphicsLayerScope.applySweepMotion(taskId: Int) {
        val turn = sweepTurns[taskId]
        val slot = cardSlots[taskId]
        if (turn == null || slot == null || rootSize == IntSize.Zero) {
            alpha = 0f
            return
        }
        val bounds = Size(rootSize.width.toFloat(), rootSize.height.toFloat())
        RecentsLaunchMotion.poseSweep(
            pose = cardPose,
            sweep = clearSweep,
            time = clearClock.floatValue,
            order = turn.first,
            count = sweepCount,
            row = turn.second,
            slot = slot,
            target = clearAllTarget(),
            bounds = bounds,
            density = density,
        )
        translationX = cardPose.translationX
        translationY = cardPose.translationY
        scaleX = cardPose.scaleX
        scaleY = cardPose.scaleY
        rotationZ = cardPose.rotationZ
        alpha = cardPose.alpha
    }

    private fun clearAllTarget(): Offset =
        clearAllBounds?.center ?: Offset(rootSize.width / 2f, rootSize.height.toFloat())

    /**
     * Clear all, as Android's own Recents does it: every recent app is removed and you land on
     * the home screen, while the cards on screen sweep away one after another.
     */
    private fun clearAllTasks() {
        if (!showing || clearing || launchFlight != null || exiting) return
        if (holdForSpectacle { clearAllTasks() }) return
        val service = privilegedService
        if (service == null) {
            statusMessage = "Shiiki is not ready to clear recent apps"
            return
        }
        val screen = androidx.compose.ui.geometry.Rect(0f, 0f, rootSize.width.toFloat(), rootSize.height.toFloat())
        val ids = cardSlots.filterValues { it.width > 0f && it.overlaps(screen) }.keys.toList()
        val slots = ids.map { cardSlots.getValue(it) }
        // Rows from the cards' tops, so Sideways can alternate direction row by row.
        val rowStep = 24f * context.resources.displayMetrics.density
        val rowKeys = slots.map { (it.top / rowStep).roundToInt() }
        val rowOf = rowKeys.distinct().sorted().withIndex().associate { (row, key) -> key to row }
        val reading = ids.indices.sortedWith(compareBy({ rowKeys[it] }, { slots[it].left }))
        val turns = if (clearSweep == RecentsClearSweep.GATHER) {
            RecentsLaunchMotion.sweepOrders(clearSweep, slots, clearAllTarget())
        } else {
            IntArray(ids.size).also { orders -> reading.forEachIndexed { turn, index -> orders[index] = turn } }.toList()
        }
        sweepTurns.clear()
        ids.forEachIndexed { index, taskId -> sweepTurns[taskId] = turns[index] to rowOf.getValue(rowKeys[index]) }
        sweepCount = ids.size
        clearResult = null
        clearClock.floatValue = 0f
        pendingAppActionsTask = null
        clearing = true
        Log.i(TAG, "Clear all: sweeping ${ids.size} cards ($clearSweep)")
        Thread {
            val succeeded = runCatching { service.removeAllRecentTasks() }.getOrDefault(false)
            runOnMain { if (showing && clearing) clearResult = succeeded }
        }.start()
    }

    /** Runs the sweep, then goes home once the apps are gone (or brings the cards back if not). */
    @Composable
    private fun ClearSweepClock() {
        LaunchedEffect(Unit) {
            val total = RecentsLaunchMotion.sweepMillis(sweepCount)
            var last = withFrameMillis { it }
            var elapsed = 0f
            var sweptAt = -1L
            while (true) {
                val frame = withFrameMillis { it }
                elapsed += (frame - last).toFloat().coerceAtMost(VisualRecentsMotion.MAX_FRAME_STEP_MILLIS) * clearSweepSpeed
                last = frame
                clearClock.floatValue = elapsed
                if (elapsed < total) continue
                if (sweptAt < 0L) sweptAt = frame
                if (clearResult != null || frame - sweptAt > CLEAR_RESULT_TIMEOUT_MILLIS) break
            }
            finishClearAll(clearResult == true)
        }
    }

    private fun finishClearAll(succeeded: Boolean) {
        if (!showing) return
        if (!succeeded) {
            Log.w(TAG, "Clear all failed")
            clearing = false
            sweepTurns.clear()
            statusMessage = "Could not clear recent apps"
            return
        }
        Log.i(TAG, "Cleared all recent apps")
        // The swept cards stay hidden through the closing; the next opening starts empty.
        presentedVisualTasks = presentedVisualTasks ?: tasks
        tasks = emptyList()
        pendingThumbnailTaskIds = emptySet()
        (context as? AccessibilityService)?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        startAnimatedExit("clear_all")
    }

    /** Where Clear all sits this time: under the rows only if the layout has room for it. */
    private fun clearAllPlacement(visualTasks: List<RecentTaskApp>): RecentsClearAllPlace = when {
        style != TaskSwitcherStyle.VISUAL_GRID || clearAllPlace == RecentsClearAllPlace.OFF ||
            visualTasks.isEmpty() -> RecentsClearAllPlace.OFF
        clearAllPlace == RecentsClearAllPlace.TOP -> RecentsClearAllPlace.TOP
        (layout == RecentsLayout.GRID || layout == RecentsLayout.SPOTLIGHT) && !gridLeavesBottomRoom ->
            RecentsClearAllPlace.TOP
        else -> RecentsClearAllPlace.BOTTOM
    }

    /** Room the bottom Clear all needs below the content, which ends 16 dp above the window's bottom. */
    private fun clearAllBottomReserveDp(evenInGrid: Boolean = false): Float {
        if (!evenInGrid && clearAllPlacement(presentedVisualTasks ?: tasks) != RecentsClearAllPlace.BOTTOM) return 0f
        return (navigationInsetDp() + CLEAR_ALL_BOTTOM_GAP_DP + CLEAR_ALL_HEIGHT_DP + 8f - 16f).coerceAtLeast(0f)
    }

    private fun navigationInsetDp(): Float =
        currentSystemBarInsets().second / context.resources.displayMetrics.density

    @Composable
    private fun ClearAllButton(modifier: Modifier = Modifier, inHeader: Boolean = false) {
        val entrance by rememberEntranceProgress(delayMillis = 80, durationMillis = 380)
        Row(
            modifier = modifier
                .onGloballyPositioned { clearAllBounds = it.boundsInRoot() }
                // A header already carries its children through the camera. Applying the same
                // transform again to Clear all pushed it outside the header's compositing bounds.
                .then(if (inHeader) Modifier else Modifier.spectacleChromeTransform())
                .graphicsLayer {
                    alpha = if (inHeader && spectacle != null) {
                        1f
                    } else if (spectacle != null) {
                        spectacleChromeAlpha() * chromeAlpha()
                    } else {
                        entrance * chromeAlpha() * (1f - exitContentProgress(exitProgress.floatValue))
                    }
                    if (spectacle != null && !inHeader) translationY = spectacleChromeLiftDp().dp.toPx()
                }
                .height(CLEAR_ALL_HEIGHT_DP.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.Black.copy(alpha = 0.34f))
                .border(1.dp, Color.White.copy(alpha = 0.46f), RoundedCornerShape(20.dp))
                .clickable(enabled = !clearing && launchFlight == null, onClick = ::clearAllTasks)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.ClearAll,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
            Text(
                "Clear all",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }

    private fun openRecentTaskWindow(
        task: RecentTaskApp,
        action: RecentTaskWindowAction,
    ) {
        val service = privilegedService
        if (service == null) {
            statusMessage = "Shiiki is not ready for ${action.title.lowercase()}"
            return
        }
        busyTaskIds += task.taskId
        if (action == RecentTaskWindowAction.PIXEL_APP_BUBBLE) {
            PixelAppBubbleLauncher.ensureChannel(context)
            Thread {
                val allowed = runCatching {
                    service.allowGestureControlAppBubbles(PixelAppBubbleLauncher.CHANNEL_ID)
                }.getOrDefault(false)
                runOnMain {
                    if (!showing) return@runOnMain
                    val succeeded = allowed && PixelAppBubbleLauncher.show(
                        context = context,
                        packageName = task.packageName,
                        className = task.className,
                        label = task.label,
                        icon = task.icon.asAndroidBitmap(),
                    )
                    finishRecentTaskWindowAction(task.taskId, action, succeeded)
                }
            }.start()
            return
        }
        val (topInset, bottomInset) = currentSystemBarInsets()
        val bounds = recentTaskFloatingBounds(
            screenWidthPixels = currentScreenWidthPixels(),
            screenHeightPixels = currentScreenHeightPixels(),
            topInsetPixels = topInset,
            bottomInsetPixels = bottomInset,
        )
        Thread {
            val succeeded = runCatching {
                service.launchRecentTaskInFloatingWindow(
                    task.taskId,
                    bounds.left,
                    bounds.top,
                    bounds.right,
                    bounds.bottom,
                )
            }.getOrDefault(false)
            runOnMain {
                if (!showing) return@runOnMain
                finishRecentTaskWindowAction(task.taskId, action, succeeded)
            }
        }.start()
    }

    private fun finishRecentTaskWindowAction(
        taskId: Int,
        action: RecentTaskWindowAction,
        succeeded: Boolean,
    ) {
        busyTaskIds -= taskId
        if (succeeded) dismiss() else statusMessage = action.failureMessage
    }

    private fun openRecentTaskInSplitScreen(task: RecentTaskApp) {
        val service = privilegedService
        if (service == null) {
            statusMessage = "Shiiki is not ready for split screen"
            return
        }
        busyTaskIds += task.taskId
        Thread {
            val succeeded = runCatching {
                service.launchRecentTaskInSplitScreen(task.taskId)
            }.getOrDefault(false)
            runOnMain {
                if (!showing) return@runOnMain
                busyTaskIds -= task.taskId
                if (succeeded) dismiss() else statusMessage = "Could not open split screen"
            }
        }.start()
    }

    private fun removeRecentTask(taskId: Int, onResult: (Boolean) -> Unit) {
        val service = privilegedService
        if (service == null) {
            statusMessage = "Shiiki is not ready to remove that recent app"
            onResult(false)
            return
        }
        busyTaskIds += taskId
        Thread {
            val succeeded = runCatching {
                service.removeRecentTask(taskId)
            }.getOrDefault(false)
            runOnMain {
                if (!showing) return@runOnMain
                busyTaskIds -= taskId
                if (succeeded) {
                    tasks = tasks.filterNot { it.taskId == taskId }
                    presentedVisualTasks = presentedVisualTasks?.filterNot {
                        it.taskId == taskId
                    }
                    pendingThumbnailTaskIds -= taskId
                    presentedPendingThumbnailTaskIds -= taskId
                    statusMessage = ""
                } else {
                    statusMessage = "Could not remove that recent app"
                }
                onResult(succeeded)
            }
        }.start()
    }

    private fun targetSdkOf(packageName: String): Int = runCatching {
        context.packageManager.getApplicationInfo(packageName, 0).targetSdkVersion
    }.getOrDefault(Build.VERSION.SDK_INT)

    /** Reads the app's two switches through the helper, off the main thread; null in the helper's answer is logged. */
    private fun readAppBackgroundState(packageName: String) {
        val service = privilegedService ?: return
        if (appBackgroundState?.first != packageName) appBackgroundState = null
        Thread {
            val state = fetchAppBackgroundState(service, packageName)
            runOnMain { if (state != null) appBackgroundState = packageName to state }
        }.start()
    }

    private fun fetchAppBackgroundState(service: IPrivilegedControlService, packageName: String): AppBackgroundState? {
        val encoded = runCatching { service.getAppBackgroundState(packageName) }
            .onFailure { Log.w(TAG, "App menu: reading background state of $packageName failed", it) }
            .getOrNull()
        val state = parseAppBackgroundState(encoded, targetSdkOf(packageName))
        if (state == null) Log.w(TAG, "App menu: no background state for $packageName (helper said ${encoded?.replace('\t', ' ')})")
        return state
    }

    private fun toggleAppBattery(packageName: String) {
        val current = appBackgroundState?.takeIf { it.first == packageName }?.second ?: return
        if (current.batteryLocked) return
        val target = current.battery.afterTap()
        changeAppBackgroundState(packageName, current, current.copy(battery = target), "battery ${current.battery} -> $target") {
            it.setAppBatteryUnrestricted(packageName, target == AppBatteryMode.UNRESTRICTED)
        }
    }

    private fun toggleAppManagedIfUnused(packageName: String) {
        val current = appBackgroundState?.takeIf { it.first == packageName }?.second ?: return
        val target = !current.managedIfUnused
        changeAppBackgroundState(packageName, current, current.copy(managedIfUnused = target), "manage if unused ${current.managedIfUnused} -> $target") {
            it.setAppManagedIfUnused(packageName, target)
        }
    }

    /**
     * Shows [wanted] at once, asks the helper, then shows what Android really holds: a change that did not take
     * goes back to [before] by itself. One change at a time; taps while one is under way are dropped.
     */
    private fun changeAppBackgroundState(
        packageName: String,
        before: AppBackgroundState,
        wanted: AppBackgroundState,
        what: String,
        change: (IPrivilegedControlService) -> Boolean,
    ) {
        val service = privilegedService ?: return
        if (appBackgroundBusy) return
        appBackgroundBusy = true
        appBackgroundState = packageName to wanted
        Thread {
            val asked = runCatching { change(service) }
                .onFailure { Log.w(TAG, "App menu: $what for $packageName failed", it) }
                .getOrDefault(false)
            val now = fetchAppBackgroundState(service, packageName)
            Log.i(TAG, "App menu: $packageName $what asked=$asked now=$now")
            runOnMain {
                appBackgroundBusy = false
                if (appBackgroundState?.first == packageName) appBackgroundState = packageName to (now ?: before)
            }
        }.start()
    }

    private fun forceStopRecentTask(task: RecentTaskApp) {
        val service = privilegedService
        if (service == null) {
            statusMessage = "Shiiki is not ready to force stop that app"
            return
        }
        if (task.packageName == context.packageName) {
            statusMessage = "Gesture Control cannot force stop itself"
            return
        }
        busyTaskIds += task.taskId
        Thread {
            val succeeded = runCatching {
                service.forceStopPackage(task.packageName)
            }.getOrDefault(false)
            if (succeeded) {
                // Force-stop and recents removal are separate system operations on some OEMs.
                runCatching { service.removeRecentTask(task.taskId) }
            }
            runOnMain {
                if (!showing) return@runOnMain
                busyTaskIds -= task.taskId
                if (succeeded) {
                    tasks = tasks.filterNot { it.packageName == task.packageName }
                    presentedVisualTasks = presentedVisualTasks?.filterNot {
                        it.packageName == task.packageName
                    }
                    pendingThumbnailTaskIds -= task.taskId
                    presentedPendingThumbnailTaskIds -= task.taskId
                    statusMessage = ""
                } else {
                    statusMessage = "Could not force stop ${task.label}"
                }
            }
        }.start()
    }

    private fun openAppInfo(task: RecentTaskApp) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", task.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { context.startActivity(intent) }.isSuccess
        if (opened) {
            dismiss()
        } else {
            pendingAppActionsTask = null
            statusMessage = "Could not open app info for ${task.label}"
        }
    }

    @Suppress("DEPRECATION")
    private fun loadRecentTaskApps(
        rawTasks: Array<String>,
        cachedThumbnails: Map<Int, ImageBitmap?>,
    ): List<RecentTaskApp> {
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
        val seenPackages = linkedSetOf<String>()
        return rawTasks.asSequence()
            .mapNotNull(::parseRecentTaskDescriptor)
            .filter { seenPackages.add(it.packageName) }
            .mapNotNull { descriptor ->
                val launcher = launcherByPackage[descriptor.packageName] ?: return@mapNotNull null
                runCatching {
                    val appInfo = launcher.activityInfo.applicationInfo
                    RecentTaskApp(
                        taskId = descriptor.taskId,
                        packageName = descriptor.packageName,
                        className = launcher.activityInfo.name,
                        label = appInfo.loadLabel(context.packageManager).toString().ifBlank {
                            launcher.loadLabel(context.packageManager).toString().ifBlank {
                                descriptor.packageName
                            }
                        },
                        icon = appInfo.loadIcon(context.packageManager)
                            .toBitmap(width = dp(48), height = dp(48))
                            .asImageBitmap(),
                        thumbnail = cachedThumbnails[descriptor.taskId],
                    )
                }.getOrNull()
            }
            .take(taskSwitcherVisibleTaskLimit(style))
            .toList()
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}

internal data class RecentTaskDescriptor(
    val taskId: Int,
    val packageName: String,
    val className: String,
)

internal fun parseRecentTaskDescriptor(raw: String): RecentTaskDescriptor? {
    val fields = raw.split('\t', limit = 3)
    if (fields.size != 3) return null
    val taskId = fields[0].toIntOrNull()?.takeIf { it >= 0 } ?: return null
    val packageName = fields[1].trim().takeIf(String::isNotEmpty) ?: return null
    val className = fields[2].trim().takeIf(String::isNotEmpty) ?: return null
    return RecentTaskDescriptor(taskId, packageName, className)
}

internal fun selectRecentTaskForPackage(
    rawTasks: Array<String>,
    packageName: String,
): RecentTaskDescriptor? {
    if (packageName.isBlank()) return null
    return rawTasks.asSequence()
        .mapNotNull(::parseRecentTaskDescriptor)
        .firstOrNull { task -> task.packageName == packageName }
}

/**
 * The app before the one in front. Two signals say which app is in front, and on the Oppo each was
 * briefly wrong on its own (2026-10-06): Android's top resumed app named another app just after a
 * switch from Recents, so Gmail was "switched" to itself; Gesture Control's tracked app still named
 * the app a moment-old switch had left, so a second line jumped two apps back. Recents' newest task
 * is the app in front whenever either signal agrees with it; then the previous app is the next one.
 * When neither does (the home screen, or an app kept out of Recents), the newest task is the
 * previous app.
 */
internal fun selectPreviousRecentTask(
    rawTasks: Array<String>,
    currentPackageName: String?,
    excludedPackageNames: Set<String>,
    gestureAppPackageName: String? = null,
): RecentTaskDescriptor? {
    val inFront = listOfNotNull(currentPackageName, gestureAppPackageName)
        .map(String::trim)
        .filter(String::isNotEmpty)
        .toSet()
    val seenPackages = linkedSetOf<String>()
    val tasks = rawTasks.asSequence()
        .mapNotNull(::parseRecentTaskDescriptor)
        .filter { seenPackages.add(it.packageName) }
        .filter { it.packageName !in excludedPackageNames }
        .toList()
    val newest = tasks.firstOrNull() ?: return null
    return if (newest.packageName in inFront) {
        tasks.getOrNull(1)
    } else {
        tasks.firstOrNull { it.packageName !in inFront }
    }
}

/** A recent app for Quick Apps' recent row, taken from the Visual Recents cache. */
internal data class RecentAppShortcut(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap,
)

/** One tap's flight from a card into its app. */
private class LaunchFlight(
    val task: RecentTaskApp,
    /** The card's preview, where the picture takes off. */
    val card: androidx.compose.ui.geometry.Rect,
    /** Whether cards show the top of an upright preview (Tall, Fan) or its middle. */
    val topAligned: Boolean,
    /** The screen's width over its height. */
    val screenAspect: Float,
    /** The whole screen in the panel's coordinates. */
    val screen: androidx.compose.ui.geometry.Rect,
    val screenCorner: Float,
    val cardCorner: Float,
) {
    var sharpPicture by mutableStateOf<ImageBitmap?>(null)
    var sharpArrivedAt = 0f
    var appShownAtUptime = -1L
    var moved: Boolean? = null
}

/** Draws [image] covering [rect] the way the cards crop it: from the middle, or from the top. */
private fun DrawScope.drawCoverImage(
    image: ImageBitmap,
    rect: androidx.compose.ui.geometry.Rect,
    topAligned: Boolean,
    alpha: Float,
) {
    if (alpha <= 0f || rect.width <= 0f || rect.height <= 0f) return
    val scale = maxOf(rect.width / image.width, rect.height / image.height)
    val left = rect.center.x - image.width * scale / 2f
    val top = if (topAligned) rect.top else rect.center.y - image.height * scale / 2f
    withTransform({
        translate(left, top)
        scale(scale, scale, pivot = Offset.Zero)
    }) {
        drawImage(image, alpha = alpha)
    }
}

/**
 * Draws a card's [preview], which the helper cut from the middle of the app's screen, exactly
 * where that part sits on the whole screen covering [rect]; the sharp whole screen that replaces
 * it then lands on it without a seam.
 */
private fun DrawScope.drawScreenPart(
    preview: ImageBitmap,
    rect: androidx.compose.ui.geometry.Rect,
    screenAspect: Float,
    topAligned: Boolean,
) {
    if (rect.width <= 0f || rect.height <= 0f || screenAspect <= 0f) return
    // The whole screen, one unit tall, covering the rect as the cards crop it.
    val scale = maxOf(rect.width / screenAspect, rect.height)
    val left = rect.center.x - screenAspect * scale / 2f
    val top = if (topAligned) rect.top else rect.center.y - scale / 2f
    val previewAspect = preview.width.toFloat() / preview.height.coerceAtLeast(1)
    // The part the preview shows: the full width and a band of the middle, or the reverse.
    val (partWidth, partHeight) = if (previewAspect > screenAspect) {
        screenAspect to screenAspect / previewAspect
    } else {
        previewAspect to 1f
    }
    val partLeft = left + (screenAspect - partWidth) / 2f * scale
    val partTop = top + (1f - partHeight) / 2f * scale
    withTransform({
        translate(partLeft, partTop)
        scale(partWidth * scale / preview.width, partHeight * scale / preview.height, pivot = Offset.Zero)
    }) {
        drawImage(preview)
    }
}

private const val TASK_PREVIEW_CORNER_DP = 18f
// The flight's sharp picture is this fraction of the screen's size: sharp enough at full screen
// for the moment before the real app shows, and quick to encode and send.
private const val LAUNCH_PICTURE_SCALE = 0.6f
// A flight that never finishes (no frames, a helper that never answers) closes after this.
private const val LAUNCH_SAFETY_MILLIS = 3_000L
private const val CLEAR_ALL_HEIGHT_DP = 40f
private const val CLEAR_ALL_BOTTOM_GAP_DP = 14f
private const val CLEAR_RESULT_TIMEOUT_MILLIS = 2_000L

private data class RecentTaskApp(
    val taskId: Int,
    val packageName: String,
    val className: String,
    val label: String,
    val icon: ImageBitmap,
    val thumbnail: ImageBitmap?,
)

private data class TaskPagerIndicator(
    val pageCount: Int = 1,
    val currentPage: Int = 0,
)

internal enum class RecentTaskWindowAction(
    val title: String,
    val menuTitle: String,
    val shortTitle: String,
    val subtitle: String,
    val failureMessage: String,
) {
    SAMSUNG_POPUP(
        title = "Open in pop-up view",
        menuTitle = "Pop-up view",
        shortTitle = "Pop-up",
        subtitle = "Open this app in a movable window",
        failureMessage = "Could not open pop-up view",
    ),
    COLOR_OS_FLOATING(
        title = "Open in floating window",
        menuTitle = "Floating window",
        shortTitle = "Floating",
        subtitle = "Open this app above your current screen",
        failureMessage = "Could not open a floating window",
    ),
    PIXEL_APP_BUBBLE(
        title = "Open as app bubble",
        menuTitle = "App bubble",
        shortTitle = "Bubble",
        subtitle = "Keep this app floating above other apps",
        failureMessage = "Could not open an app bubble",
    ),
}

internal fun recentTaskWindowAction(
    manufacturer: String,
    brand: String,
): RecentTaskWindowAction? = when {
    sequenceOf(manufacturer, brand).any { it.equals("samsung", ignoreCase = true) } ->
        RecentTaskWindowAction.SAMSUNG_POPUP

    isOplusFamilyDevice(manufacturer, brand) -> RecentTaskWindowAction.COLOR_OS_FLOATING
    sequenceOf(manufacturer, brand).any { it.equals("google", ignoreCase = true) } ->
        RecentTaskWindowAction.PIXEL_APP_BUBBLE

    else -> null
}

internal data class RecentTaskLaunchBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

internal fun recentTaskFloatingBounds(
    screenWidthPixels: Int,
    screenHeightPixels: Int,
    topInsetPixels: Int,
    bottomInsetPixels: Int,
): RecentTaskLaunchBounds {
    val safeWidth = screenWidthPixels.coerceAtLeast(1)
    val safeHeight = screenHeightPixels.coerceAtLeast(1)
    val contentTop = topInsetPixels.coerceIn(0, safeHeight - 1)
    val contentBottom = (safeHeight - bottomInsetPixels.coerceAtLeast(0))
        .coerceIn(contentTop + 1, safeHeight)
    val contentHeight = contentBottom - contentTop
    val wideWindow = safeWidth > contentHeight
    val targetWidth = (safeWidth * if (wideWindow) 0.56f else 0.82f)
        .roundToInt()
        .coerceIn(1, safeWidth)
    val targetHeight = (contentHeight * if (wideWindow) 0.78f else 0.70f)
        .roundToInt()
        .coerceIn(1, contentHeight)
    val left = ((safeWidth - targetWidth) / 2).coerceAtLeast(0)
    val top = (contentTop + (contentHeight - targetHeight) / 2).coerceAtLeast(contentTop)
    return RecentTaskLaunchBounds(
        left = left,
        top = top,
        right = left + targetWidth,
        bottom = top + targetHeight,
    )
}

/**
 * How many cards across the grid has. Phones get 3 (2 when narrow). A short screen gets more,
 * smaller cards (2026-10-28: on the Fold's cover screen, 475 x 751 dp, 3 cards across were each
 * bigger than the Pixel's and 4 rows filled it to the top): the cards are sized so that 4 rows
 * take [TASK_GRID_HEIGHT_SHARE] of the screen's height, and as many as fit go across. On the Pixel
 * (411 x 918 dp) that size is wider than a third of the width, so it keeps its 3.
 */
internal fun taskSwitcherColumnCount(screenWidthDp: Float, screenHeightDp: Float = Float.MAX_VALUE): Int {
    val base = if (screenWidthDp >= 360f) 3 else 2
    if (screenHeightDp == Float.MAX_VALUE) return base
    val gridWidthDp = screenWidthDp - TASK_GRID_SIDE_PADDING_DP
    val rows = taskSwitcherShortScreenRows(screenWidthDp, screenHeightDp)
    val cardHeightDp = (screenHeightDp * TASK_GRID_HEIGHT_SHARE - TASK_GRID_VERTICAL_GAP_DP * (rows - 1)) / rows
    val cardWidthDp = (cardHeightDp - TASK_CARD_HEADER_HEIGHT_DP) * taskSwitcherPreviewAspectRatio(gridWidthDp)
    if (cardWidthDp <= 0f) return base
    val fit = floor((gridWidthDp + TASK_GRID_HORIZONTAL_GAP_DP) / (cardWidthDp + TASK_GRID_HORIZONTAL_GAP_DP)).toInt()
    return fit.coerceIn(base, TASK_GRID_MAX_COLUMNS)
}

/**
 * A big screen lying on its side (a Fold opened flat, a tablet): at least 600 dp both ways and clearly
 * wider than tall. Its cards are sized for 3 rows, not 4: on the Fold's inner screen (932 x 704 dp) the
 * 4-row size gave 8 cards across, each as small as on the cover screen, huddled in the top third
 * (Rohit, 2026-11-28: "too many of those small cards"). 3 rows give 5 across, each about the size of
 * that screen's upright cards. A phone on its side (411 dp tall) is not one of these.
 */
internal fun taskSwitcherBigLandscape(screenWidthDp: Float, screenHeightDp: Float): Boolean =
    screenWidthDp >= TASK_WIDE_WINDOW_MIN_WIDTH_DP && screenHeightDp >= TASK_WIDE_WINDOW_MIN_WIDTH_DP &&
        screenHeightDp != Float.MAX_VALUE && screenWidthDp > screenHeightDp * 1.15f

/** How many rows a short screen's cards are sized for, and the most it shows. */
internal fun taskSwitcherShortScreenRows(screenWidthDp: Float, screenHeightDp: Float): Int =
    if (taskSwitcherBigLandscape(screenWidthDp, screenHeightDp)) 3 else TASK_GRID_SHORT_SCREEN_ROWS

/** Whether the screen is short enough that the grid takes more, smaller cards (see above). */
internal fun taskSwitcherHeightLed(screenWidthDp: Float, screenHeightDp: Float): Boolean =
    taskSwitcherColumnCount(screenWidthDp, screenHeightDp) > taskSwitcherColumnCount(screenWidthDp)

/**
 * Keeps the roomy visual-recents composition on tall phones while reclaiming the otherwise empty
 * top area on wide windows. This intentionally follows the live window shape rather than a device
 * or OEM check, so unfolded Folds and future large screens receive the same behavior.
 */
internal fun taskSwitcherTopSpacerWeight(
    screenWidthDp: Float,
    screenHeightDp: Float,
): Float = when {
    // Three rows of bigger cards need the height; the grid then fills the screen from the top.
    taskSwitcherBigLandscape(screenWidthDp, screenHeightDp) -> 0.05f
    // Smaller cards leave room for the tall phone's open top (Rohit, 2026-10-28: the Fold's
    // cover screen looked crowded, "full with tiles", beside the Pixel).
    taskSwitcherHeightLed(screenWidthDp, screenHeightDp) -> 0.24f
    screenWidthDp >= TASK_WIDE_WINDOW_MIN_WIDTH_DP -> 0.05f
    screenHeightDp <= 780f -> 0.05f
    screenHeightDp >= 840f -> 0.24f
    else -> 0.05f + ((screenHeightDp - 780f) / 60f) * 0.19f
}

internal fun taskSwitcherPreviewAspectRatio(gridWidthDp: Float): Float =
    if (gridWidthDp >= TASK_WIDE_WINDOW_MIN_WIDTH_DP) {
        TASK_CARD_WIDE_PREVIEW_RATIO
    } else {
        TASK_CARD_PHONE_PREVIEW_RATIO
    }

internal fun taskSwitcherPageCapacity(
    gridWidthDp: Float,
    gridHeightDp: Float,
    columnCount: Int,
    maxRows: Int = Int.MAX_VALUE,
): Int {
    val safeColumnCount = columnCount.coerceAtLeast(1)
    val cardWidthDp = (
        gridWidthDp - TASK_GRID_HORIZONTAL_GAP_DP * (safeColumnCount - 1)
        ).coerceAtLeast(safeColumnCount.toFloat()) / safeColumnCount
    val cardHeightDp =
        TASK_CARD_HEADER_HEIGHT_DP + cardWidthDp / taskSwitcherPreviewAspectRatio(gridWidthDp)

    val rowCount = floor(
        (gridHeightDp.coerceAtLeast(cardHeightDp) + TASK_GRID_VERTICAL_GAP_DP) /
            (cardHeightDp + TASK_GRID_VERTICAL_GAP_DP),
    ).toInt().coerceIn(1, maxRows.coerceAtLeast(1))
    // Page dots live in the header and must never consume an otherwise usable card row.
    return (rowCount * safeColumnCount)
        .coerceAtMost(taskSwitcherVisibleTaskLimit(TaskSwitcherStyle.VISUAL_GRID))
}

internal fun taskThumbnailRequestSize(
    screenWidthPixels: Int,
    density: Float,
    columnCount: Int,
): Pair<Int, Int> {
    val safeDensity = density.coerceAtLeast(1f)
    val safeColumnCount = columnCount.coerceAtLeast(1)
    val horizontalPaddingPx = 28f * safeDensity
    val horizontalGapsPx = TASK_GRID_HORIZONTAL_GAP_DP * safeDensity * (safeColumnCount - 1)
    val cardWidthPx = (
        screenWidthPixels - horizontalPaddingPx - horizontalGapsPx
        ).coerceAtLeast(safeColumnCount.toFloat()) / safeColumnCount
    val requestWidthPx = (cardWidthPx * 1.15f).roundToInt().coerceIn(480, 960)
    val gridWidthDp = (screenWidthPixels / safeDensity - 28f).coerceAtLeast(1f)
    val requestHeightPx = (requestWidthPx / taskSwitcherPreviewAspectRatio(gridWidthDp))
        .roundToInt()
        .coerceIn(360, 720)
    return requestWidthPx to requestHeightPx
}

/**
 * The preview size to ask for in the upright layouts: a whole screen at the tallest size the
 * helper returns (720 px), which is plenty for cards about half the screen wide.
 */
internal fun taskPortraitThumbnailRequestSize(screenWidthPixels: Int, screenHeightPixels: Int): Pair<Int, Int> {
    val height = 720
    val width = (height * screenWidthPixels.toFloat() / screenHeightPixels.coerceAtLeast(1))
        .roundToInt()
        .coerceIn(240, 540)
    return width to height
}

private const val TASK_GRID_HORIZONTAL_GAP_DP = 12f
// The grid's padding either side, together (14 dp each).
private const val TASK_GRID_SIDE_PADDING_DP = 28f
// On a short screen the cards are sized so this many rows take this share of the height.
private const val TASK_GRID_SHORT_SCREEN_ROWS = 4
private const val TASK_GRID_HEIGHT_SHARE = 0.62f
private const val TASK_GRID_MAX_COLUMNS = 8
private const val TASK_GRID_VERTICAL_GAP_DP = 14f
private const val TASK_CARD_HEADER_HEIGHT_DP = 38f
// The upright layouts: Tall's and Fan's previews are a little squatter than a phone screen.
private const val TALL_PREVIEW_RATIO = 0.56f
private const val FAN_PREVIEW_RATIO = 0.56f
// Fan: how far apart neighbouring cards turn, how many show to the left of the one being looked
// at, and where across the screen that one sits.
private const val FAN_STEP_DEGREES = 6.5f
private const val FAN_VISIBLE_SPREAD = 4.5f
private const val FAN_ANCHOR = 0.63f
private const val TASK_CARD_PHONE_PREVIEW_RATIO = 1.34f
private const val TASK_CARD_WIDE_PREVIEW_RATIO = 1.50f
private const val TASK_WIDE_WINDOW_MIN_WIDTH_DP = 600f

internal fun recentTaskCountLabel(taskCount: Int): String = when (taskCount) {
    0 -> "Recent apps"
    1 -> "1 recent app"
    else -> "$taskCount recent apps"
}

internal fun shouldDismissRecentTaskCard(offsetYPx: Float, thresholdPx: Float): Boolean =
    thresholdPx > 0f && offsetYPx <= -thresholdPx

private const val TASK_SWITCHER_CONTROL_SERVICE_REVISION = 27

/**
 * The one definition of the shared Visual Recents / system-shortcut helper. Shiiki keys a helper by
 * its tag and restarts it on any version mismatch, so two callers using the same tag with
 * different versions kept replacing each other's helper while the old one was still in use,
 * leaving extra helper processes running.
 */
internal fun taskSwitcherControlServiceArgs(packageName: String): Shizuku.UserServiceArgs =
    Shizuku.UserServiceArgs(
        ComponentName(packageName, PrivilegedControlService::class.java.name),
    )
        // Keep the task backend alive across transient app/overlay recreation. Shiiki will still
        // stop it when its own server stops, and the version below recreates it after an app
        // update that changes the privileged implementation.
        .tag("task_switcher_control")
        .daemon(true)
        .processNameSuffix("task_switcher_control")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE * 100 + TASK_SWITCHER_CONTROL_SERVICE_REVISION)

/**
 * Lays out a backdrop the size of the whole screen and shows only this window's part of it, so
 * windows stacked down the screen continue one image without a seam.
 */
private fun Modifier.screenSlice(windowTopPx: Int, screenHeightPx: Int): Modifier =
    layout { measurable, constraints ->
        val width = constraints.maxWidth
        val placeable = measurable.measure(Constraints.fixed(width, screenHeightPx.coerceAtLeast(1)))
        layout(width, constraints.maxHeight) { placeable.place(0, -windowTopPx) }
    }

private const val VR_SETUPS_TAG = "GestureRecentsSetups"
private const val VR_LOOK_STRIP_DP = 132
private const val VR_DOT_DELETE_ASK_MILLIS = 4000L
private const val STRIP_NOTE_MILLIS = 2600L

/** The look strip's tabs in Visual Recents. */
private enum class VrLookTab(val label: String) {
    SAVED("Saved"), CARD("Card look"), LAYOUT("Layout"), OPENING("Opening"), TIMING("Timing"), LAUNCH("Opening an app"),
    CLEAR("Clear all"), MENU("App menu"), BACKGROUND("Background"), DOTS("Dots"),
}

/** A card look's own colour, for its setup's dot. */
private fun vrLookAccent(look: RecentsCardLook): Color = when (look) {
    RecentsCardLook.CLASSIC -> Color(0xFFB8C0CC)
    RecentsCardLook.SLAB, RecentsCardLook.LIQUID_SLAB, RecentsCardLook.DOUBLE_PANE -> Color(0xFF8FD0FF)
    RecentsCardLook.FROST -> Color(0xFFD6E4F0)
    RecentsCardLook.MOONSTONE -> Color(0xFFB9C8FF)
    RecentsCardLook.GLASS_BLOCKS, RecentsCardLook.PRISM_BEVEL -> Color(0xFF9FE7F5)
    RecentsCardLook.SHADOW_BOX, RecentsCardLook.FLOATING -> Color(0xFFA4A9C8)
    RecentsCardLook.LABRADORITE -> Color(0xFF6FB6FF)
    RecentsCardLook.TINTED_SLAB, RecentsCardLook.GLOW_SLAB -> Color(0xFFC79BFF)
    RecentsCardLook.EDGE_LIT -> Color(0xFF9D8CFF)
    RecentsCardLook.AURORA_GLASS -> Color(0xFF7EF0C0)
    RecentsCardLook.HALO, RecentsCardLook.LAMP -> Color(0xFFFFC27A)
    RecentsCardLook.HORIZON -> Color(0xFFFF9E6E)
    RecentsCardLook.POOL -> Color(0xFF63E0E8)
    RecentsCardLook.RAIN -> Color(0xFF8DB4FF)
    RecentsCardLook.AURA -> Color(0xFFFF8FD0)
    RecentsCardLook.JEWEL_CASE -> Color(0xFFE9C46A)
    RecentsCardLook.ISLAND -> Color(0xFF7FD8FF)
    RecentsCardLook.ISLAND_ATOLL -> Color(0xFF6FE0C8)
    RecentsCardLook.ISLAND_LIT -> Color(0xFFFF9BD6)
}
