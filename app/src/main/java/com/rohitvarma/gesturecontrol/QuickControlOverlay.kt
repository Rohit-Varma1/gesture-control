package com.rohitvarma.gesturecontrol

import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.snapshotFlow
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import android.net.wifi.WifiManager
import android.bluetooth.BluetoothAdapter
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.round
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.rounded.Add
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import android.app.NotificationManager
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import android.media.AudioManager
import android.media.AudioDeviceInfo
import android.media.AudioDeviceCallback
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.Crossfade
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.roundToInt
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.VpnKey
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.doOnPreDraw
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Hosts Quick Controls directly in the accessibility overlay layer.
 *
 * Unlike a translucent Activity, this never becomes the foreground app, so video and other
 * activity-owned playback continue while the panel is visible.
 */
internal class QuickControlOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onScreenshot: () -> Unit,
    // Called once the panel has finished opening.
    private val onOpened: () -> Unit = {},
    // Takes a picture of what is behind the panel, for a material that shows it.
    private val captureBackdrop: (((android.graphics.Bitmap?, android.graphics.Rect?) -> Unit) -> Unit)? = null,
    // The kept picture of Home, for the looks that are glass over his own Home screen ([HomeGlassPicture]).
    private val homeBackdrop: ((locked: Boolean) -> HomeGlassLoan?)? = null,
    // A pull down on the card swaps it for Quick Apps (2026-10-28, Rohit's idea).
    private val onSwitchPanel: () -> Unit = {},
    // The Dock tile: the dock's look strip over the home screen; true when the panel opened on the left.
    private val onDockLooks: (Boolean) -> Unit = {},
    // The Keyboard tile: keyboard looks over the keyboard (it stays up under the panel).
    private val onKeyboardLooks: (Boolean) -> Unit = {},
    // The Pill tile: pill looks over the bottom of the screen, above the navigation pill.
    private val onPillLooks: (Boolean) -> Unit = {},
    // The Unlock tile: unlock looks over the home screen (going Home first), each played there when picked.
    private val onUnlockLooks: (Boolean) -> Unit = {},
) {
    companion object {
        private const val SHIZUKU_PERMISSION_REQUEST = 43
        private const val QUICK_CONTROLS_PERFORMANCE_TAG = "GestureQuickControlsPerf"
        private const val QUICK_CONTROL_SERVICE_REVISION = 63
        private const val SHARE_PROTECTION_WAIT_MILLIS = ProjectionScreenRecorder.CAPTURE_ANSWER_DEADLINE_MILLIS
        private const val RELEASE_RETRY_MILLIS = 1_500L
        // The helper of whichever panel connected last: a retry queued by an old panel uses it.
        @Volatile private var liveHelper: IPrivilegedControlService? = null
        // Counts helper connections by any panel (an old panel's deferred removal checks it).
        @Volatile private var helperConnections = 0
        private val releaseHandler by lazy { Handler(Looper.getMainLooper()) }

        private fun aliveLiveHelper(): IPrivilegedControlService? =
            liveHelper?.takeIf { runCatching { it.asBinder().isBinderAlive }.getOrDefault(false) }

        // Releases are queued before sending and leave only once delivered (see HelperReleaseQueue).
        private val releaseQueue by lazy {
            HelperReleaseQueue<IPrivilegedControlService>(
                helper = ::aliveLiveHelper,
                runAsync = { Thread(it).start() },
                post = { releaseHandler.post(it) },
                postDelayed = { delay, run -> releaseHandler.postDelayed(run, delay) },
                log = { Log.w("GestureScreenRecord", it) },
                retryMillis = RELEASE_RETRY_MILLIS,
            )
        }

        fun queueRelease(what: String, call: (IPrivilegedControlService) -> Unit) = releaseQueue.queue(what, call)

        fun sendQueuedReleases() = releaseQueue.send()
        // One thread for every brightness and volume write through Shiiki, so a slider's writes
        // and the save on lift reach the helper in the order they were made.
        private val privilegedWriter = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "quick-control-writes").apply { isDaemon = true }
        }
        // Long enough to see the picked timeout light up before the list goes.
        private const val TIMEOUT_LIST_CLOSE_MILLIS = 260L
        // How long the tick shows before a list closes itself after a confirmed pick.
        private const val LIST_CLOSE_AFTER_PICK_MILLIS = 700L
        // How long a Wi-Fi join may take before the last read decides it.
        private const val WIFI_JOIN_TIMEOUT_MILLIS = 10_000L
        // How often a close after a pick looks again while a finger is dragging the list.
        private const val PICK_CLOSE_RETRY_MILLIS = 150L
        // How long an outside touch (list open) waits for the backdrop to report it.
        private const val OUTSIDE_DEFER_MILLIS = 150L
        // Watch debugging: the phone's port the Mac connects to, how many devices it relays, how
        // long a tap waits for the watch, and for the hotspot to come up.
        private const val WATCH_RELAY_PORT = 5556
        // The watch's pairing port while its pairing code shows, for `adb pair` from the Mac.
        private const val WATCH_PAIR_PORT = 5559
        private const val WATCH_PAIR_WAIT_MILLIS = 180_000L
        private const val WATCH_TRUST_PREFS = "watch_trust"
        private const val WATCH_REFUSED_AT = "refused_at"
        private const val WATCH_RELAY_MAX = 3
        private const val WATCH_WAIT_MILLIS = 90_000L
        private const val HOTSPOT_UP_MILLIS = 10_000L
        // A watch on Wi-Fi in power save can take seconds to answer: at 2.5 s, Rohit's tap to switch
        // a working tile off was taken for "out of reach" and started a search (2026-10-15).
        private const val LIT_TILE_CHECK_MILLIS = 6_000
        private const val WATCH_SCAN_MILLIS = 30_000L
        private const val WATCH_QUIET_MILLIS = 15_000L
        // Long enough for the panel's fold to leave the screen before the recording starts.
        private const val SCREEN_RECORD_START_DELAY_MILLIS = 450L
        private const val SCREEN_RECORD_WATCH_MILLIS = 3_000L
        private const val CARD_CORNER_DP = 26f
        private const val SECTION_CORNER_DP = 20
        // A section that is one row high: a pill.
        private val PILL_SECTION = RoundedCornerShape(50)
        private const val SECTION_FILL_ALPHA = 0.05f
        private const val SECTION_RIM_ALPHA = 0.08f
        private const val TILE_NAME_EXTRA_DP = 14
        private const val TILE_NAME_HEIGHT_DP = 15
        private const val BIG_TILE_COUNT = 4
        private const val TILE_GAP_DP = 6
        private const val TILE_CORNER_DP = 16
        private const val KEY_HEIGHT_DP = 46
        // Round 24's layouts (2026-10-24), from their drafts: Modules' squares and the gaps between
        // modules, Harmony's two stacked tiles, Mixer's faders. A fader's corner sets the foot its
        // fill never drops below: 17 dp gives the drafts' 34 dp foot, so 20% doesn't read as half.
        private const val MODULE_DP = 115
        private const val MODULE_NAMED_DP = 132
        private const val MODULE_GAP_DP = 8
        private const val MIXER_FADER_DP = 112
        private const val FADER_CORNER_DP = 17
        // Round 25's layouts (2026-10-24), from their drafts: Segmented's keys (43 by 42 dp, 9 dp
        // corners, 3 dp apart in their bar), Paired's switch at each level's end, Favourites' discs.
        private const val SEGMENT_KEY_HEIGHT_DP = 42
        private const val SEGMENT_KEY_GAP_DP = 3
        private const val SEGMENT_KEY_CORNER_DP = 9
        // One grid, Connection strip and Side column (2026-11-05).
        private const val CUTE_DISC_DP = 34
        private const val STRIP_DISC_DP = 30
        private const val STRIP_KEY_HEIGHT_DP = 46
        private const val SIDE_COLUMN_WIDTH_DP = 66
        // Names under round keys that the look's own switch never drew sit tight under the key.
        private const val TIGHT_NAME_GAP_DP = 2
        private const val TIGHT_NAME_HEIGHT_DP = 12
        private const val NAME_CLEARANCE_DP = 3
        // The edit bar folds out below the card, in a slot the window always keeps for it.
        private const val EDIT_BAR_HEIGHT_DP = 54
        private const val EDIT_SLOT_DP = EDIT_BAR_HEIGHT_DP + 5
        // The look strip (tabs, a row of choices, Undo · Save as new · Done) takes a taller slot,
        // only while it is open: the window grows once as it opens and shrinks once as it closes.
        private const val LOOK_STRIP_SLOT_DP = 150
        private const val SETUPS_TAG = "GestureQuickSetups"
        // How long the Delete chip waits for its tap before the dots come back.
        private const val DOT_DELETE_ASK_MILLIS = 4_000L
        // How far the hidden controls' row fades out at each end, under the buttons beside it.
        private const val EDIT_ROW_FADE_DP = 18
        // A look has drawn its body and settled this long after it was picked or the panel opened.
        private const val SWATCH_DELAY_MILLIS = 700L
        private const val SWATCH_OPEN_DELAY_MILLIS = 1_100L
        // Each setup dot answers a tap this wide (the dots themselves are 8 dp).
        private const val SETUP_DOT_TOUCH_DP = 34
        private const val EDIT_BAR_FADE_FROM = 0.6f
        private const val MAX_EDIT_HISTORY = 20
        private const val CARD_NOTE_MILLIS = 2_600L
        // A connection change sends several broadcasts in a row; the names are read once after.
        private const val CONNECTIONS_SETTLE_MILLIS = 600L
        // AdGuard took longer than 8 s to come up on the Pixel (2026-10-14).
        private const val VPN_SWITCH_TIMEOUT_MILLIS = 25_000L
        // After AdGuard's own 6 to 9 s on a good start, well before the tile gives up.
        private const val ADGUARD_START_AGAIN_MILLIS = 10_000L
        private const val VPN_ICON_PX = 96
        private const val MAX_WIFI_ROWS = 12
        private const val VOLUME_ECHO_MILLIS = 450L
        // How long a ringer mode the phone took stays shown while the phone's own state still says
        // the old one (Android writes it half a second late), and how long one that is still
        // waiting for Shiiki's permission or helper stays shown before the pill goes back.
        private const val RINGER_SETTLE_MILLIS = 1_500L
        private const val RINGER_PENDING_MILLIS = 4_000L
        private const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
        private const val WIFI_AP_STATE_CHANGED_ACTION = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        private const val WIFI_AP_STATE_DISABLED = 11
        private const val WIFI_AP_STATE_ENABLED = 13
        private const val MODULE_STAGGER_MILLIS = 45
        private const val TALL_TOGGLE_COLUMNS = 4
        private const val WIDE_TOGGLE_COLUMNS = 3
        private const val COMPACT_TOGGLE_COLUMNS = 5
        private const val SHIIKI_READY = "Shiiki ready"
        // The slider side gets a little more room than the toggle grid.
        private const val WIDE_SLIDER_WEIGHT = 1.35f
        private const val WIDE_MAX_WIDTH_DP = 620
        private const val TOGGLE_FADE_MILLIS = 180
        private val TorchAmber = Color(0xFFFFC53D)
        private val BatterySaverOrange = Color(0xFFFF9F43)
        private val BatteryGreen = Color(0xFF4CD964)
        private const val DRAG_CLOSE_RANGE_DP = 140
        private const val DRAG_CLOSE_COMMIT_DP = 64
        private const val DRAG_CLOSE_FLING_DP = 900
        // From a slider, only a pull within ~25° of straight down folds the panel.
        private const val SLIDER_DOWN_PULL_RATIO = 0.9f
        // A sideways swipe on the card steps setups: clearly sideways, and the card gives a
        // little under the thumb (a fifth of a close drag's fold).
        private const val SETUP_SWIPE_RATIO = 0.8f
        private const val SETUP_SWIPE_GIVE = 0.2f
        private const val BT_CONNECT_TIMEOUT_MILLIS = 8_000L
        private const val BT_CONNECT_POLL_MILLIS = 400L
        private const val BT_TAG = "GestureBluetooth"
        private const val BT_ACTIVE_GRACE_MILLIS = 1_500L
    }

    private enum class PrivilegedToggle { WIFI, BLUETOOTH, HOTSPOT, DND, BATTERY_SAVER, POINTER }

    private data class PendingBrightnessWrite(
        val level: Float,
    )

    private data class PendingVolumeWrite(
        val streamType: Int,
        val index: Int,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private var enabledQuickControls by mutableStateOf(
        GestureControlPreferences.read(context).quickControlItems,
    )
    private var orderedSmallQuickControls by mutableStateOf(
        GestureControlPreferences.read(context).quickControlSmallItemOrder,
    )
    // One edit mode, from a long-press on an empty spot: drag controls to move them, hide them,
    // and bring hidden ones back from the bar below the card.
    private var editing by mutableStateOf(false)
    private var dragItem by mutableStateOf<QuickControlItem?>(null)
    // The dragged control's top-left corner in the grid.
    private var dragPosition by mutableStateOf(Offset.Zero)
    // What visible controls and their order were before each change made while editing.
    private val editHistory = mutableStateListOf<Pair<Set<QuickControlItem>, List<QuickControlItem>>>()
    // The look strip (edit mode > Look): saved setups and every layout, look, colour style and
    // border, applied to the open panel as they are tapped.
    private var lookStripOpen by mutableStateOf(false)
    private var lookStripTab by mutableStateOf(LookStripTab.SAVED)
    private var setups by mutableStateOf(emptyList<PanelSetup>())
    private var activeSetup by mutableStateOf(-1L)
    // A long-press on a saved setup asks before deleting it.
    private var deleteAsk by mutableStateOf<Long?>(null)
    // How it looked, and which setup was active, when the strip opened: Undo goes back to it.
    private var lookStripStart: Pair<Long, Map<String, Any?>>? = null
    // Bumped on every pick, so the strip shows what is stored now.
    private var lookStripVersion by mutableStateOf(0)
    // Where each control is on the window, so a long-press on an empty spot can tell it isn't one.
    private val interactiveBounds = HashMap<String, Rect>()
    private var editSlotPx = 0
    private var openedFromLeft by mutableStateOf(false)
    private var showAdbRow by mutableStateOf(true)
    private var showRefreshRateButton by mutableStateOf(true)
    // Whether SurfaceFlinger's refresh rate overlay shows, read when the panel opens.
    private var refreshRateShown by mutableStateOf(false)
    private var refreshRateSwitching by mutableStateOf(false)
    private var look by mutableStateOf(QuickControlLook())
    // Toggles Shiiki is switching right now: their tiles shimmer until it answers.
    private var pendingToggles by mutableStateOf(emptySet<PrivilegedToggle>())
    // A short message over the card's bottom edge; it never changes the card's size.
    private var cardNote by mutableStateOf<String?>(null)
    private val clearCardNote = Runnable { cardNote = null }
    // The last time the panel set a volume itself, so its own change isn't read back mid-drag.
    private var lastVolumeWriteAt = 0L
    private var liveUpdatesRegistered = false
    private val liveReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context?, intent: Intent?) {
            val sticky = isInitialStickyBroadcast
            runOnMain { if (showing) onLiveUpdate(intent, initialSticky = sticky) }
        }
    }
    // The chosen ringer mode changes without a RINGER_MODE_CHANGED broadcast while DND is on.
    private val ringerSettingObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            if (showing) readRingerMode()
        }
    }
    private val liveSettingsObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            if (showing) refreshLiveSettings()
        }
    }
    /** The finger that last landed on a slider; the panel's drag-to-close defers to it. */
    private var sliderPointer: PointerId? = null
    private var viewTreeOwners: OverlayViewTreeOwners? = null

    private var scrimView: View? = null

    // An open list's sideways swipe back to the controls (DetailSwipeBack): the finger's travel,
    // whether it is being dragged, whether it went back (the list leaves from where it was) and
    // which way it leaves.
    private var detailDragX by mutableFloatStateOf(0f)
    private var detailDragging by mutableStateOf(false)
    private var detailSwipedBack by mutableStateOf(false)
    private var detailExitDir by mutableIntStateOf(1)
    // Counts list openings and closings, so a late connect result never closes a newer list.
    private var detailSession = 0
    // The list opening a Wi-Fi join was started in, and the join's own token.
    private var wifiJoinSession = -1
    private var wifiJoinToken = 0
    // The tap whose 10 s deadline has passed: from then on the newest read decides it.
    private var wifiJoinDeadlinePassed = -1
    // The newest pending "close the list after a pick"; a new pick or close makes older ones stale.
    private var pickCloseToken = 0
    // A finger on the backdrop (outside the card) while a list is open, until it is decided.
    private class ScrimSwipe(val x: Float, val y: Float, val velocity: android.view.VelocityTracker) {
        var phase = DetailSwipeBack.Phase.UNDECIDED
        var armed = false
    }
    private var scrimSwipe: ScrimSwipe? = null
    private var deferredOutsideOpen = -1
    // An outside touch that waited for the backdrop and none came (it landed on another of our
    // windows): close as an outside touch always did.
    private val deferredOutsideClose = Runnable {
        if (showing && scrimSwipe == null && deferredOutsideOpen == openCount) {
            Log.i("GestureQuickControls", "Dismissed on outside touch (the backdrop saw none)")
            dismissAnimated()
        }
    }
    // The frosted card, the dim around it and the background blur, shared in look with Quick Apps.
    private val backdrop by lazy { PanelBackdrop(context, windowManager, mainHandler, CARD_CORNER_DP, captureBackdrop, homeBackdrop) }

    /** True while a look is being put on with the panel open: a picture of the display then holds the panel. */
    val restylingLook: Boolean get() = showing && backdrop.restyling
    // The sections laid out on the card, for a material that casts their shadows (the shadow box).
    private val sectionBounds = LinkedHashMap<Any, LayoutCoordinates>()
    private var layerBounds: Rect? = null
    private var layerCoordinates: LayoutCoordinates? = null
    private var cardGlassCoordinates: LayoutCoordinates? = null
    private var panelView: ComposeView? = null
    @Volatile private var showing = false
    private var canWriteSettings by mutableStateOf(false)
    private var automaticBrightness by mutableStateOf(false)
    private var brightnessLevel by mutableFloatStateOf(0.5f)
    private var mediaVolumeLevel by mutableFloatStateOf(0.5f)
    private var callVolumeLevel by mutableFloatStateOf(0.5f)
    private var panelLayout by mutableStateOf(QuickControlLayout.TALL)
    private val wideLayout get() = panelLayout == QuickControlLayout.WIDE
    // The newer layouts are built on Compact: its width, and its media keys.
    private val compactLayout get() = panelLayout == QuickControlLayout.COMPACT || tileLayout
    /** The layouts of 2026-10-13, each with a body of its own ([TileLayoutBody]). */
    private val tileLayout get() = panelLayout == QuickControlLayout.KEYPAD || panelLayout == QuickControlLayout.NUMBERS ||
        panelLayout == QuickControlLayout.DRUMS || panelLayout == QuickControlLayout.MODULES ||
        panelLayout == QuickControlLayout.MIXER || panelLayout == QuickControlLayout.SEGMENTED ||
        panelLayout == QuickControlLayout.ONE_GRID || panelLayout == QuickControlLayout.STRIP ||
        panelLayout == QuickControlLayout.SIDE_COLUMN
    private var wideWidthPercent = GestureControlPreferences.DEFAULT_QUICK_CONTROL_WIDE_WIDTH_PERCENT
    // "Names under round keys": every round key named, in every layout, beside the pills too.
    private var keyNamesUnder by mutableStateOf(false)
    private var ringerMode by mutableIntStateOf(AudioManager.RINGER_MODE_NORMAL)
    // The mode just asked for, shown from the moment of asking until the phone reports it (or
    // RINGER_SETTLE_MILLIS pass). Android writes the chosen mode to its setting half a second
    // after changing it, so every read in between still says the old mode: shown as read, the
    // pill went back to the old mode on the lift and once more a moment later (2026-11-14).
    private var ringerAsked by mutableStateOf<Int?>(null)
    private val shownRingerMode: Int get() = ringerAsked ?: ringerMode
    private val settleRinger = Runnable {
        ringerAsked = null
        if (showing) ringerMode = chosenRingerMode(context, audioManager)
    }
    private var dndEnabled by mutableStateOf(false)
    private var dndChangeRunning = false
    private val dndObserver by lazy {
        DndStateObserver(context) { dndEnabled = it }
    }
    private var batterySaverEnabled by mutableStateOf(false)
    private val batterySaverObserver by lazy {
        BatterySaverObserver(context) { batterySaverEnabled = it }
    }
    private var activeVpn by mutableStateOf<ActiveVpn?>(null)
    private var activeVpnIcon by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    private val vpnObserver by lazy {
        VpnStateObserver(context) { vpn ->
            activeVpn = vpn
            activeVpnIcon = vpn?.icon?.asImageBitmap()
            val switching = switchingVpn
            if (switching != null && (vpn?.packageName == switching.packageName) == switchingVpnOn) {
                mainHandler.removeCallbacks(vpnSwitchTimeout)
                switchingVpn = null
            }
            // A switch that landed after the tile gave up takes its "didn't switch" note away.
            if (cardNote == vpnSwitchNote && vpn?.packageName == vpnSwitchNoteFor?.packageName) {
                mainHandler.removeCallbacks(clearCardNote)
                cardNote = null
            }
        }
    }
    // The VPN app a tile has just asked to turn on or off, until Android shows it done.
    private var switchingVpn by mutableStateOf<VpnApp?>(null)
    private var switchingVpnOn = false
    private var vpnSwitchNote: String? = null
    private var vpnSwitchNoteFor: VpnApp? = null
    private val vpnSwitchTimeout = Runnable {
        val app = switchingVpn ?: return@Runnable
        switchingVpn = null
        val note = if (app == VpnApp.ADGUARD) "AdGuard didn't switch: check Automation and its password" else "${app.label} didn't switch"
        vpnSwitchNote = note
        vpnSwitchNoteFor = app.takeIf { switchingVpnOn }
        showCardNote(note)
    }
    private val adGuardStartAgain = Runnable {
        val owner = VpnSwitch.vpnOwner(context)
        if (owner == VpnApp.ADGUARD.packageName) {
            Log.i("GestureVpnSwitch", "AdGuard's VPN is up: no second start needed")
        } else {
            Log.i("GestureVpnSwitch", "AdGuard's VPN not up after ${ADGUARD_START_AGAIN_MILLIS / 1000} s (VPN now: ${owner ?: "none"}): asking again")
            VpnSwitch.send(context, VpnApp.ADGUARD, on = true)
        }
    }
    // Each VPN app's icon in colour (on) and grey (off), read once.
    private val vpnAppIcons = HashMap<VpnApp, Pair<androidx.compose.ui.graphics.ImageBitmap, androidx.compose.ui.graphics.ImageBitmap>?>()
    private val vpnAppsInstalled = HashMap<VpnApp, Boolean>()
    private var rotationEnabled by mutableStateOf(true)
    // Auto-rotate upside down's own switch (its tile is lit only while auto-rotate is on too).
    private var upsideDownOn by mutableStateOf(false)
    private var wifiEnabled by mutableStateOf(false)
    private var wifiAutoJoinRestrictedByHelper = false
    private var privilegedRefreshGeneration = 0L
    private var lastAppliedWifiRefreshGeneration = 0L
    private var lastAppliedPrivilegedGeneration = 0L
    private var bluetoothEnabled by mutableStateOf(false)
    private var hotspotEnabled by mutableStateOf(false)
    // Mirrors the shell helper's recording, which outlives this panel.
    private var screenRecording by mutableStateOf(ScreenRecordingState.recording)
    private val screenRecordingChanged: () -> Unit = {
        screenRecording = ScreenRecordingState.recording
        // The Oppo's recording runs: the tile says Stop from now on (its request stays live until it ends).
        if (ScreenRecordingState.recording) {
            screenRecordStarting = false
            startingRequest = 0
            ProjectionScreenRecorder.tileRequest = 0
        }
    }

    // Oppo. Each Record tap is one start request (an id from ProjectionScreenRecorder) carried through
    // Android's capture answer to the first frame; a request is live until its capture ends, it is
    // cancelled, or Android refuses. Show taps is held per request with its own token, so a late or
    // stale answer only ever lets go of its own hold (the helper puts Show taps back when none is left).
    private var screenRecordStarting by mutableStateOf(false)
    private var startingRequest = 0
    private var touchesWantedFor = 0
    private val liveRequests = HashSet<Int>()
    private val touchTokens = HashMap<Int, android.os.Binder>()
    // Each request's hold on Android's screen-share protection being off (ColorOS's protected apps, such as
    // Gmail, Photos and banks, are black in the capture otherwise). Taken at the tap, before Android hands
    // over the capture, because Android reads it when the capture starts.
    private val shareTokens = HashMap<Int, android.os.Binder>()
    // Requests Android has given the capture to: until then a request's protection hold is bounded.
    private val consentedRequests = HashSet<Int>()

    /** Record tapped again before the recording began: nothing is recorded. */
    private fun cancelScreenRecordStart() {
        val request = startingRequest
        Log.i("GestureScreenRecord", "Record tapped while starting: request $request cancelled")
        ProjectionScreenRecorder.cancel(context, request)
        endScreenRecordRequest(request)
        dismiss()
    }

    /** A request is over (recorded and stopped, cancelled, refused or failed): its Show taps hold goes. */
    private fun endScreenRecordRequest(request: Int) {
        liveRequests.remove(request)
        if (startingRequest == request) {
            startingRequest = 0
            screenRecordStarting = false
        }
        if (ProjectionScreenRecorder.tileRequest == request) ProjectionScreenRecorder.tileRequest = 0
        if (touchesWantedFor == request) touchesWantedFor = 0
        touchTokens.remove(request)?.let { letGoOfTouches(request, it) }
        shareTokens.remove(request)?.let { letGoOfShareProtection(request, it) }
        consentedRequests.remove(request)
    }

    /** Recording now would leave Gmail, Photos and banks black: the request ends without asking Android. */
    private fun refuseStart(request: Int, helperMissing: Boolean, keepToken: Boolean) {
        if (!keepToken) shareTokens.remove(request)
        if (request !in liveRequests) return
        Log.w("GestureScreenRecord", "Request $request: screen-share protection not held, not recording")
        ProjectionScreenRecorder.stopRequest(context, request)
        endScreenRecordRequest(request)
        ProjectionScreenRecorder.requestEnded(request)
        Toast.makeText(
            context,
            if (helperMissing) "Screen recording needs Shiiki" else "Couldn't prepare the recording. Tap Record again.",
            Toast.LENGTH_LONG,
        ).show()
    }

    private fun letGoOfShareProtection(request: Int, token: android.os.Binder) {
        Log.i("GestureScreenRecord", "Request $request lets go of screen-share protection off")
        releaseThroughHelper("Request $request screen-share protection") { it.releaseScreenShareProtectionHeldBy(token) }
    }

    private fun letGoOfTouches(request: Int, token: android.os.Binder) {
        Log.i("GestureScreenRecord", "Request $request lets go of Show taps")
        releaseThroughHelper("Request $request Show taps") { it.releaseShowTouchesHeldBy(token) }
    }

    private fun releaseThroughHelper(what: String, call: (IPrivilegedControlService) -> Unit) {
        if (privilegedService != null) liveHelper = privilegedService
        queueRelease(what, call)
    }



    /** Android answered the capture prompt for [request] (at once when it doesn't ask). */
    private fun screenCaptureConsent(request: Int, given: Boolean) {
        if (!given) {
            endScreenRecordRequest(request)
            return
        }
        // A stale request (cancelled meanwhile) is never recorded: the recorder refuses it too.
        if (request !in liveRequests) return
        consentedRequests += request
        val wantTouches = touchesWantedFor == request
        if (wantTouches) touchesWantedFor = 0
        val helper = privilegedService ?: aliveLiveHelper()
        val shareToken = shareTokens[request]
        val token = if (wantTouches) android.os.Binder().also { touchTokens[request] = it } else null
        // The recorder waits for this (up to 3 s) before its first frame: protection is held once more now that
        // Android has given the capture (a helper that restarted since put it back), and Show taps goes on.
        ProjectionScreenRecorder.touchesPendingFor = request
        Thread {
            val shareAgain = shareToken?.let { t -> runCatching { helper?.holdScreenShareProtectionOff(t) } }
            val held = token != null && helper != null && runCatching { helper.holdShowTouches(token) }.getOrDefault(false)
            runOnMain {
                // Checked and cleared on the main thread, where a newer request sets its own wait.
                if (ProjectionScreenRecorder.touchesPendingFor == request) ProjectionScreenRecorder.touchesPendingFor = 0
                val live = request in liveRequests
                if (shareToken != null) {
                    when {
                        // Ended meanwhile: whatever this late hold did is let go again.
                        !live -> queueRelease("Request $request screen-share protection (late)") { it.releaseScreenShareProtectionHeldBy(shareToken) }
                        shareAgain?.getOrNull() != true -> {
                            Log.w("GestureScreenRecord", "Request $request: screen-share protection lost after the capture was given")
                            refuseStart(request, helperMissing = helper == null, keepToken = true)
                        }
                    }
                }
                if (token == null) return@runOnMain
                Log.i("GestureScreenRecord", "Request $request: Show taps ${if (held) "held on" else "not held"}")
                when {
                    held && request !in liveRequests -> {
                        // Answered after this request was already over: only its own hold goes.
                        Log.i("GestureScreenRecord", "Show taps came on after request $request ended: letting go")
                        touchTokens.remove(request)
                        letGoOfTouches(request, token)
                    }
                    !held -> {
                        touchTokens.remove(request)
                        if (request in liveRequests) {
                            Log.w("GestureScreenRecord", "Recording without touches: Show taps could not be switched on")
                            Toast.makeText(context, "Recording, but without touches: couldn't switch them on", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }.start()
    }

    private var screenRecordingBusy = false
    // A stop asked for before the helper was connected; it runs once it is.
    private var pendingScreenRecordingStop = false
    private var shizukuRunning by mutableStateOf(false)
    private var shizukuPermissionGranted by mutableStateOf(false)
    private var shizukuStatus by mutableStateOf("Checking Shiiki…")
    private val privilegedService: IPrivilegedControlService?
        get() = controlConnection.service
    private val helperBinding by lazy { ShizukuHelperBinding(privilegedServiceArgs, mainHandler) }
    private val controlConnection by lazy {
        helperBinding.connection(
            beforeBind = ::canBindControlService,
            onStateChanged = ::onPrivilegedConnectionStateChanged,
        )
    }
    private var pendingPrivilegedToggle: PrivilegedToggle? = null
    private val ringerFeedback by lazy { RingerModeFeedback(context) }
    private var pendingRingerMode: RingerModeFeedback.Change? = null
    private var shizukuListenersRegistered = false
    private var brightnessRequiresShizuku = false
    private var pendingBrightnessWrite: PendingBrightnessWrite? = null
    private var privilegedBrightnessWriteRunning = false
    private var pendingVolumeWrite: PendingVolumeWrite? = null
    private var privilegedVolumeWriteRunning = false
    private var brightnessLevelInitializedFromPrivileged = false
    private var brightnessDragging = false
    private var brightnessObserverRegistered = false
    private var brightnessReadGeneration = 0
    private var privilegedBrightnessCommitsRunning = 0
    private var systemDismissReceiverRegistered = false
    private var adbHostAddress by mutableStateOf<String?>(null)
    private var wirelessAdbPort by mutableStateOf<Int?>(null)
    private var adbEndpointRefreshGeneration = 0
    private var showBtDeviceList by mutableStateOf(false)
    private var showWifiList by mutableStateOf(false)
    private var wifiNetworks by mutableStateOf<List<WifiNetwork>>(emptyList())
    private var wifiNetworksLoading by mutableStateOf(false)
    private var wifiLoadGeneration = 0
    // The network a tap is joining, until the list shows it connected or the wait ends.
    private var wifiJoining by mutableStateOf<String?>(null)
    private var pointerLocationShown by mutableStateOf(false)
    // Android's screen timeout in ms, as last read or written (Screen timeout tile).
    private var screenTimeoutMillis by mutableIntStateOf(ScreenTimeout.SETTINGS_MAX_MILLIS)
    private var screenTimeoutWriting by mutableStateOf(false)
    private var showTimeoutList by mutableStateOf(false)
    // The Ringer's three modes as a list in the card (a long-press on the Ringer tile).
    private var showRingerList by mutableStateOf(false)
    private var ringerStyle by mutableStateOf(RingerPillStyle.DEFAULT)
    // A timeout picked while the helper connection was still coming up: written once it is.
    private var pendingTimeoutMillis: Int? = null
    // Where the Mac reaches the watch through the phone ("100.64.0.10:5556"), while the relay runs.
    private var watchRelayAddress by mutableStateOf<String?>(null)
    // The watch's own address the relay passes to ("10.204.217.195:41234"), for showing.
    private var watchTarget by mutableStateOf<String?>(null)
    private var watchSearching by mutableStateOf(false)
    // The hotspot was off until the Watch tile turned it on: it goes off again with the tile.
    @Volatile
    private var watchHotspotByTile = false
    // A new address the watch sent while the helper connection was down: applied once it is up.
    private var pendingWatchAddress: String? = null
    // The relay's word on whether the watch still trusts the Mac's adb key ("", "refused:..." or
    // "trusted", see WatchTrustCheck): a refusal shows on the Watch row and in a notification.
    private var watchTrust by mutableStateOf("")
    private var watchPairing = false
    // While pairing: the code the watch's reader sent, whether 5559 relays to its pairing port, and
    // the ready command the Watch row offers to copy.
    private var watchPairCode: String? = null
    @Volatile
    private var watchPairRelayed = false
    private var watchPairCommand by mutableStateOf<String?>(null)
    private val watchRelayListener = object : IWatchRelayListener.Stub() {
        override fun onWatchTrust(state: String?) {
            runOnMain { applyWatchTrust(state.orEmpty()) }
        }
    }
    private val torch by lazy { TorchController(context) }
    private var showTorchStrength by mutableStateOf(false)
    // The Record tile's options (long-press): whether recordings show touches.
    private var showRecordOptions by mutableStateOf(false)
    private var recordShowTouches by mutableStateOf(false)
    private var bluetoothBatteries by mutableStateOf<List<BluetoothBattery>>(emptyList())
    // The Wi-Fi network the phone is on, null when none or not known (no helper).
    private var wifiName by mutableStateOf<String?>(null)
    // Bluetooth earbuds, headphones and speakers connected now, by name: what Pixel's own tile
    // names. A watch or a fitness band is no audio device, so it never shows (Rohit: "just watch,
    // we don't need that").
    private var bluetoothAudio by mutableStateOf<List<String>>(emptyList())
    private var showOutputChip by mutableStateOf(true)
    private var tapHapticPercent = GestureControlPreferences.DEFAULT_PANEL_TAP_HAPTIC_PERCENT
    private var showOutputList by mutableStateOf(false)
    private var audioOutputDevices by mutableStateOf<List<AudioOutputDevice>>(emptyList())
    // The output being switched to ("" for the phone) while the switch settles.
    private var switchingOutputTo by mutableStateOf<String?>(null)
    private var outputSwitchGeneration = 0
    private var btDevices by mutableStateOf<List<PairedBluetoothDevice>>(emptyList())
    private var btDevicesLoading by mutableStateOf(false)
    private var btDeviceLoadGeneration = 0
    private var btConnectPermissionGranted by mutableStateOf(true)
    private var btConnectingAddress by mutableStateOf<String?>(null)
    private var btResultAddress by mutableStateOf<Pair<String, Boolean>?>(null)
    private var btConnectedAddresses by mutableStateOf<Set<String>>(emptySet())
    private val btConnectExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "quick-control-bluetooth").apply { isDaemon = true }
    }

    private val flushBrightnessWrite = Runnable(::flushPrivilegedBrightnessWrite)
    private val flushVolumeWrite = Runnable(::flushPrivilegedVolumeWrite)
    private val refreshBrightness = Runnable(::refreshPrivilegedBrightnessLevel)
    private val brightnessObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            // Settings changes can arrive in bursts during a system brightness-slider drag.
            mainHandler.removeCallbacks(refreshBrightness)
            mainHandler.postDelayed(refreshBrightness, 150L)
        }
    }

    private val systemDismissReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context?, intent: Intent?) {
            if (shouldDismissFloatingPanelForSystemBroadcast(intent?.action)) {
                // Home closes it smoothly; screen off removes it at once.
                if (intent?.action == Intent.ACTION_SCREEN_OFF) runOnMain(::dismiss)
                else runOnMain(::dismissAnimated)
            }
        }
    }

    /** Its close has been asked for: the frost and dim over the screen (and the phone's pill) are on their way out. */
    @Volatile var closing = false
        private set

    val isShowing: Boolean
        get() = showing

    private val motion = OverlayMotion(context, gatedByReveal = true)
    private var placement = PanelPlacement(context, windowManager, anchor = null)
    private val exitFallback = Runnable { dismiss() }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        runOnMain {
            if (shizukuListenersRegistered) refreshShizukuState(bindWhenReady = true)
        }
    }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        runOnMain {
            if (shizukuListenersRegistered) refreshShizukuState(bindWhenReady = false)
        }
    }
    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener {
            requestCode,
            grantResult,
        ->
        runOnMain {
            if (!shizukuListenersRegistered) return@runOnMain
            // Permission belongs to the app, including grants made from another app screen.
            if (requestCode == SHIZUKU_PERMISSION_REQUEST &&
                grantResult != PackageManager.PERMISSION_GRANTED
            ) {
                pendingPrivilegedToggle = null
                pendingRingerMode = null
                if (ringerAsked != null) ringerChangeFailed()
                pendingToggles = emptySet()
                pendingTimeoutMillis = null
                screenTimeoutWriting = false
            }
            refreshShizukuState(bindWhenReady = true)
        }
    }

    private fun onPrivilegedConnectionStateChanged(state: HelperConnection.State) {
        Log.i("GestureQuickControls", "Helper $state (panelVisible=$showing)")
        // The Bluetooth list's "Connected" marks come from the helper: drop them when it goes,
        // read them again when it is back.
        if (state == HelperConnection.State.READY) {
            if (showing && showBtDeviceList) readConnectedBtDevices()
        } else {
            btConnectedAddresses = emptySet()
        }
        when (state) {
            HelperConnection.State.READY -> {
                shizukuStatus = SHIIKI_READY
                liveHelper = privilegedService
                helperConnections++
                releaseQueue.helperConnected()
                refreshPrivilegedStates()
                if (showing) refreshAdbEndpoint()
                pendingPrivilegedToggle?.also {
                    pendingPrivilegedToggle = null
                    performPrivilegedToggle(it)
                }
                pendingRingerMode?.also {
                    pendingRingerMode = null
                    performPrivilegedRingerChange(it)
                }
                pendingWatchAddress?.let {
                    pendingWatchAddress = null
                    followWatch(it)
                }
                listenToWatchRelay()
                pendingTimeoutMillis?.let {
                    pendingTimeoutMillis = null
                    screenTimeoutWriting = false
                    setScreenTimeout(it)
                }
                flushPrivilegedBrightnessWrite()
                flushPrivilegedVolumeWrite()
                refreshPrivilegedBrightnessLevel()
                if (pendingScreenRecordingStop) {
                    pendingScreenRecordingStop = false
                    stopScreenRecording()
                } else {
                    refreshScreenRecording()
                }
            }
            HelperConnection.State.CONNECTING,
            HelperConnection.State.RETRYING -> {
                wirelessAdbPort = null
                adbEndpointRefreshGeneration++
                brightnessReadGeneration++
                shizukuStatus = if (state == HelperConnection.State.CONNECTING) {
                    "Shiiki connecting…"
                } else {
                    "Shiiki reconnecting…"
                }
            }
            HelperConnection.State.IDLE -> Unit
        }
    }

    private fun canBindControlService(): Boolean {
        // Recheck the server and permission for each retry; never retry a stopped/denied backend.
        refreshShizukuState(bindWhenReady = false)
        if (!shizukuListenersRegistered || !shizukuRunning || !shizukuPermissionGranted) {
            controlConnection.stop()
            return false
        }
        return true
    }
    private val privilegedServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, PrivilegedControlService::class.java.name),
        )
            .tag("quick_control")
            // Reattach to the same helper after a transient Accessibility/app-process restart.
            // Explicitly disabling Gesture Control removes it; stopping Shiiki also stops it.
            .daemon(true)
            .processNameSuffix("quick_control")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE * 100 + QUICK_CONTROL_SERVICE_REVISION)
    }

    /** Connect before a gesture opens the panel; no windows or permission prompts are created. */
    fun prepare() {
        check(Looper.myLooper() == Looper.getMainLooper())
        ScreenRecordingState.listen(screenRecordingChanged)
        screenRecordingChanged()
        registerShizuku()
        refreshPrivilegedBrightnessLevel()
    }

    // The panel is built once and then kept, hidden, between opens: building it took about
    // 200-300 ms, which every open used to spend frozen before it could start to move.
    // Counts opens, so per-open state (the app glow, the entrance) starts fresh each time.
    private var openCount by mutableIntStateOf(0)

    /** Builds the panel hidden, so the first open does not have to. Safe to call repeatedly. */
    fun prebuild() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (panelView != null || showing) return
        runCatching { attachHidden() }.onFailure { error ->
            Log.w(QUICK_CONTROLS_PERFORMANCE_TAG, "Could not prebuild Quick Controls", error)
            releaseWindows()
        }
        // Every saved setup's program, so the first switch to one from the dots does not stall.
        backdrop.warm(QuickControlSetups.looks(GestureControlPreferences.preferences(context)))
    }

    private fun attachHidden() {
        val startedAt = SystemClock.elapsedRealtime()
        // Resolve the permission/button state first so the hidden panel is built at its final size.
        refreshSystemState()
        applyLayoutSettings(GestureControlPreferences.read(context))
        GestureControlPreferences.preferences(context).let { preferences ->
            backdrop.wear(QuickControlMaterialPreference.read(preferences), QuickControlMaterialPreference.readCraft(preferences))
        }
        val owners = OverlayViewTreeOwners().also { viewTreeOwners = it }
        val scrim = backdrop.createScrim(::dismissAnimated)
        scrim.setOnTouchListener(::handleScrimTouch)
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
                GestureControlTheme(fillWindow = false, panel = true, panelOpenKey = openCount, forceDark = backdrop.wearsBody) {
                    QuickControlPanel()
                }
            }
        }
        scrimView = scrim
        panelView = panel
        // The scrim goes in first so it stays beneath the panel for as long as both are kept, then
        // the status-bar strip, the background blur and the card's frost, then the panel.
        windowManager.addView(scrim, hideKeptPanelWindow(fullScreenScrimParams()))
        backdrop.attachAboveScrim()
        windowManager.addView(panel, hideKeptPanelWindow(panelParams()))
        KeptPanelWindows.noteAdded()
        listOf(scrim, panel).forEach { KeptPanelBuffers.register(it) { showing } }
        panel.doOnPreDraw {
            Log.i(QUICK_CONTROLS_PERFORMANCE_TAG, "Built hidden in ${SystemClock.elapsedRealtime() - startedAt}ms")
        }
    }

    /**
     * Plays one opening while the panel stays hidden and untouchable. Left unused for hours
     * (overnight), Android reclaims the kept panel's memory and compiled code, and the first real
     * open then stuttered while pulling them back. Warmed after the screen comes on, that work is
     * done before the thumb gets there.
     */
    fun warmUp() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (showing || warming) return
        val panel = panelView?.takeIf { it.isAttachedToWindow } ?: return
        warming = true
        placement.untrack()
        placement = PanelPlacement(context, windowManager, anchor = null, belowCard = { editSlotPx })
        motion.onShow(GestureControlPreferences.read(context).quickControlsMotionPercent, prebuilt = true)
        viewTreeOwners?.resume()
        panel.invalidate()
        mainHandler.postDelayed(finishWarmUp, WARM_UP_MILLIS)
        backdrop.warm(QuickControlSetups.looks(GestureControlPreferences.preferences(context)))
        Log.i(QUICK_CONTROLS_PERFORMANCE_TAG, "Warming up the hidden panel")
        PanelJournal.note(context, "QC", "warm-up (screen on ${PanelJournal.sinceScreenOn()} ago)")
    }

    private var warming = false
    private val finishWarmUp = Runnable {
        warming = false
        if (!showing) viewTreeOwners?.pause()
    }

    /** Drops the kept panel (after a configuration change) but keeps everything else running. */
    fun releaseForRebuild() {
        if (!showing) releaseWindows()
    }

    /** Removes the kept panel; the next open (or [prebuild]) builds a new one. */
    private fun releaseWindows() {
        placement.untrack()
        panelView?.let { runCatching { windowManager.removeView(it) } }
        backdrop.release()
        panelView = null
        scrimView = null
        layerBounds = null
        layerCoordinates = null
        cardGlassCoordinates = null
        viewTreeOwners?.destroy()
        viewTreeOwners = null
    }

    fun show(anchor: PanelAnchor? = null) {
        check(Looper.myLooper() == Looper.getMainLooper())
        // Before anything else, the windows' restore included: this opening's own record.
        val opening = if (showing) null else OpeningTrace.showAsked()
        KeptPanelBuffers.restore("Quick Controls opening")
        if (showing) return
        val showStartedAt = SystemClock.elapsedRealtime()
        mainHandler.removeCallbacks(finishWarmUp)
        warming = false
        val prebuilt = panelView?.isAttachedToWindow == true
        if (!prebuilt) releaseWindows()
        showing = true
        openCount += 1
        placement.untrack()
        placement = PanelPlacement(context, windowManager, anchor, belowCard = { editSlotPx })
        openedFromLeft = anchor?.side == HandleSide.LEFT
        dndObserver.start()
        batterySaverObserver.start()
        val settings = GestureControlPreferences.read(context)
        motion.onShow(settings.quickControlsMotionPercent, prebuilt = prebuilt)
        // Over a material or a crafted look the controls are in place from the first frame.
        GestureControlPreferences.preferences(context).let { preferences ->
            val craft = QuickControlMaterialPreference.readCraft(preferences)
            val material = QuickControlMaterialPreference.read(preferences).takeIf { craft == null }
            motion.entranceAmount = QuickControlMaterialPreference.entranceAmount(preferences, material, craft)
        }
        enabledQuickControls = settings.quickControlItems
        orderedSmallQuickControls = settings.quickControlSmallItemOrder
        // The dots under the card show the saved setups, each in the colours it was last seen in.
        dotDeleteAsk = null
        refreshSetups()
        // Read again on each opening while the dots show: the panel colour follows the app in front.
        if (setups.size >= 2 || setups.firstOrNull { it.id == activeSetup }?.lit == null) scheduleSwatch(SWATCH_OPEN_DELAY_MILLIS)
        dotStyle = SetupDotStyle.read(GestureControlPreferences.preferences(context), SetupDotStyle.QUICK_CONTROLS)
        applyLayoutSettings(settings)
        showOutputChip = settings.quickControlOutputChip
        showAdbRow = settings.quickControlAdbRow
        showRefreshRateButton = settings.quickControlRefreshRateButton
        tapHapticPercent = settings.quickControlsTapHapticPercent
        if (QuickControlItem.FLASHLIGHT in enabledQuickControls) torch.startListening()
        // Read before the first frame, so the tile opens already showing the right app.
        if (enabledQuickControls.any { it == QuickControlItem.VPN || VpnApp.of(it) != null }) vpnObserver.start()
        resetEditing()
        refreshSystemState()
        // Resolve the initial permission/button state before the first composition so the panel
        // is added at its final size instead of visibly reflowing after it appears.
        prepare()
        refreshPrivilegedStates()
        refreshAdbEndpoint()
        registerSystemDismissReceiver()
        registerLiveUpdates()

        runCatching {
            if (!prebuilt) attachHidden()
            val panel = checkNotNull(panelView)
            val scrim = checkNotNull(scrimView)
            panel.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            viewTreeOwners?.resume()
            windowManager.updateViewLayout(scrim, fullScreenScrimParams())
            val look = GestureControlPreferences.read(context)
            backdrop.prepareOpening(
                look.quickAppsGlass,
                QuickAppsLookPreferences.quickControlsBackdrop(GestureControlPreferences.preferences(context)),
                fromRight = !openedFromLeft,
                material = QuickControlMaterialPreference.read(GestureControlPreferences.preferences(context)),
                craft = QuickControlMaterialPreference.readCraft(GestureControlPreferences.preferences(context)),
            )
            syncMaterialSections()
            placement.track(panel)
            windowManager.updateViewLayout(panel, panelParams().also { placement.apply(it, knownHeight = panel.height); PipComposition.apply(it, "Quick Controls") })
            panel.doOnPreDraw {
                Log.i(
                    QUICK_CONTROLS_PERFORMANCE_TAG,
                    "First frame in ${SystemClock.elapsedRealtime() - showStartedAt}ms (prebuilt=$prebuilt)",
                )
                PanelJournal.note(
                    context, "QC",
                    "opened: first pre-draw ${SystemClock.elapsedRealtime() - showStartedAt}ms, prebuilt=$prebuilt, " +
                        "look=${QuickControlMaterialPreference.readCraft(GestureControlPreferences.preferences(context))?.storageValue}, " +
                        "screen on ${PanelJournal.sinceScreenOn()} ago, ${opening?.firstPreDraw()}",
                )
            }
        }.onFailure {
            showing = false
            unregisterSystemDismissReceiver()
            releaseWindows()
            throw it
        }
    }

    /** Closes with a short sink-and-fade; opening something else uses [dismiss] instead. */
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
        dndObserver.stop()
        batterySaverObserver.stop()
        vpnObserver.stop()
        mainHandler.removeCallbacks(vpnSwitchTimeout)
        switchingVpn = null
        ringerFeedback.cancel()
        brightnessDragging = false
        // Closing with the look strip open keeps the panel as it is; no saved setup changes.
        if (lookStripOpen) Log.i(SETUPS_TAG, "Closed with the look strip open")
        resetEditing()
        detailSession++
        mainHandler.removeCallbacks(deferredOutsideClose)
        endScrimSwipe()
        detailDragging = false
        showBtDeviceList = false
        showWifiList = false
        wifiJoining = null
        showTorchStrength = false
        showRecordOptions = false
        showOutputList = false
        showTimeoutList = false
        showRingerList = false
        switchingOutputTo = null
        torch.stopListening()
        btDeviceLoadGeneration++
        pendingPrivilegedToggle = null
        pendingRingerMode = null
        forgetRingerAsked()
        if (privilegedService == null) {
            pendingBrightnessWrite = null
            pendingVolumeWrite = null
        }
        unregisterSystemDismissReceiver()
        unregisterLiveUpdates()
        pendingToggles = emptySet()
        mainHandler.removeCallbacks(clearCardNote)
        cardNote = null
        // Kept for the next open, hidden and paused, unless it cannot be hidden.
        placement.untrack()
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
        if (!shouldDismissQuickControlsForOutsideTouch(
                event.actionMasked, event.rawX, event.rawY, bounds,
            )
        ) return false
        // With a list open, a touch on the backdrop may be a swipe back to the controls: the
        // backdrop decides when it sees where the finger goes (a tap there still closes).
        if (DetailSwipeBack.defersOutsideTouch(detailOpen() && !motion.exiting, event.rawX, event.rawY)) {
            if (scrimSwipe == null) {
                deferredOutsideOpen = openCount
                mainHandler.removeCallbacks(deferredOutsideClose)
                mainHandler.postDelayed(deferredOutsideClose, OUTSIDE_DEFER_MILLIS)
            }
            return true
        }
        Log.i("GestureQuickControls", "Dismissed on outside touch")
        dismissAnimated()
        return true
    }

    /**
     * The backdrop's touches while a list is open: sideways goes back to the controls (the list
     * follows the finger and leaves that way), a tap or any other drag closes the panel as an
     * outside touch always has. With no list open it leaves them to its click (close).
     */
    private fun handleScrimTouch(@Suppress("UNUSED_PARAMETER") view: View, event: MotionEvent): Boolean {
        val swipe = scrimSwipe
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mainHandler.removeCallbacks(deferredOutsideClose)
                endScrimSwipe()
                if (!showing || !detailOpen() || motion.exiting) return false
                scrimSwipe = ScrimSwipe(event.rawX, event.rawY, android.view.VelocityTracker.obtain().also { it.addMovement(event) })
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                swipe ?: return false
                swipe.velocity.addMovement(event)
                val dx = event.rawX - swipe.x
                val dy = event.rawY - swipe.y
                if (swipe.phase == DetailSwipeBack.Phase.UNDECIDED) {
                    swipe.phase = DetailSwipeBack.classify(dx, dy, scaledTouchSlop(), DetailSwipeBack.OUTSIDE_RATIO)
                    when (swipe.phase) {
                        DetailSwipeBack.Phase.SIDEWAYS -> detailDragging = true
                        DetailSwipeBack.Phase.OTHER -> {
                            Log.i("GestureQuickControls", "Dismissed on outside drag")
                            dismissAnimated()
                        }
                        DetailSwipeBack.Phase.UNDECIDED -> Unit
                    }
                }
                if (swipe.phase == DetailSwipeBack.Phase.SIDEWAYS) {
                    detailDragX = dx
                    val armed = kotlin.math.abs(dx) >= dp(DetailSwipeBack.COMMIT_DP.toInt())
                    if (armed != swipe.armed) {
                        swipe.armed = armed
                        panelView?.panelTapHaptic(tapHapticPercent)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                swipe ?: return false
                swipe.velocity.addMovement(event)
                swipe.velocity.computeCurrentVelocity(1000)
                val dx = event.rawX - swipe.x
                when (swipe.phase) {
                    DetailSwipeBack.Phase.SIDEWAYS -> {
                        val back = DetailSwipeBack.commits(
                            dx,
                            swipe.velocity.xVelocity,
                            dp(DetailSwipeBack.COMMIT_DP.toInt()).toFloat(),
                            dp(DetailSwipeBack.FLING_DP_PER_SECOND.toInt()).toFloat(),
                            scaledTouchSlop(),
                        )
                        if (back) goBackFromDetail(if (dx > 0f) 1 else -1, "a sideways swipe on the backdrop") else detailDragging = false
                    }
                    DetailSwipeBack.Phase.UNDECIDED -> {
                        Log.i("GestureQuickControls", "Dismissed on outside tap")
                        dismissAnimated()
                    }
                    DetailSwipeBack.Phase.OTHER -> Unit
                }
                endScrimSwipe()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                swipe ?: return false
                // Android took the touch (a system gesture such as Home from the navigation bar):
                // close as an outside touch always did, rather than leave the panel up over it.
                if (swipe.phase == DetailSwipeBack.Phase.SIDEWAYS) detailDragging = false
                if (swipe.phase != DetailSwipeBack.Phase.OTHER) {
                    Log.i("GestureQuickControls", "Dismissed on outside touch taken by the system")
                    dismissAnimated()
                }
                endScrimSwipe()
                return true
            }
            else -> return swipe != null
        }
    }

    private fun endScrimSwipe() {
        scrimSwipe?.velocity?.recycle()
        scrimSwipe = null
    }

    private fun scaledTouchSlop(): Float = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    /** For the `quick-controls-state` test hook: open or not, and the list open in it. */
    fun testState(): String {
        val list = when {
            showBtDeviceList -> "bluetooth"
            showWifiList -> "wifi"
            showTorchStrength -> "torch"
            showOutputList -> "output"
            showTimeoutList -> "timeout"
            showRingerList -> "ringer"
            showRecordOptions -> "record"
            else -> "none"
        }
        return "showing=${showing && !closing && !motion.exiting} list=$list"
    }

    /**
     * A handle's Back while a list is open: back to the controls, leaving the way the thumb came in
     * (a right handle swipes left). False when no list is open, so Back runs as usual.
     */
    fun backFromList(fromLeft: Boolean): Boolean {
        if (!showing || closing || motion.exiting || !detailOpen()) return false
        goBackFromDetail(if (fromLeft) 1 else -1, "the ${if (fromLeft) "left" else "right"} handle's Back")
        return true
    }

    /** The open list goes back to the controls, leaving the way the finger swiped. */
    private fun goBackFromDetail(dir: Int, where: String) {
        if (!detailOpen()) {
            detailDragging = false
            return
        }
        detailExitDir = dir
        detailSwipedBack = true
        detailDragging = false
        Log.i("GestureQuickControls", "List closed by $where (leaves ${if (dir > 0) "right" else "left"})")
        closeDetails()
    }

    /** After a confirmed pick (a network joined, earbuds playing) the list goes back by itself. */
    private fun closeListAfterPick(session: Int, what: String) {
        val token = ++pickCloseToken
        val close = object : Runnable {
            override fun run() {
                // Another pick since (it waits for its own result), the list closed or replaced.
                if (token != pickCloseToken || !showing || session != detailSession || !detailOpen()) return
                // A finger is dragging the list: close once it lets go (if it went back, the list is gone).
                if (detailDragging || scrimSwipe != null) {
                    mainHandler.postDelayed(this, PICK_CLOSE_RETRY_MILLIS)
                    return
                }
                Log.i("GestureQuickControls", "$what: list closed by itself")
                closeDetails()
            }
        }
        mainHandler.postDelayed(close, LIST_CLOSE_AFTER_PICK_MILLIS)
    }

    fun release(removePrivilegedService: Boolean = false) {
        ScreenRecordingState.unlisten(screenRecordingChanged)
        // A Record tap not yet sent to Android ends here: its queued ask finds startingRequest changed.
        val pendingTap = startingRequest
        if (pendingTap != 0 && ProjectionScreenRecorder.wantedRequest != pendingTap) {
            Log.i("GestureScreenRecord", "Quick Controls released before request $pendingTap asked Android: cancelled")
            ProjectionScreenRecorder.cancel(context, pendingTap)
            endScreenRecordRequest(pendingTap)
        }
        if (ProjectionScreenRecorder.tileRequest == pendingTap) ProjectionScreenRecorder.tileRequest = 0
        // A request still waiting for Android's answer is cancelled now: its protection hold goes below, and a
        // later approval must not record with protected apps black.
        for (request in liveRequests.toList()) {
            val running = ProjectionScreenRecorder.recording && ProjectionScreenRecorder.serviceRequest == request
            if (!running) {
                Log.i("GestureScreenRecord", "Quick Controls released while request $request waits: cancelled")
                ProjectionScreenRecorder.stopRequest(context, request)
            }
        }
        // Each request's holds go through the shared queue. A recording still running keeps its holds (its dots
        // and its protected apps) until the video ends; any other request lets go now.
        if (privilegedService != null) liveHelper = privilegedService
        val runningRequest = if (ProjectionScreenRecorder.recording) ProjectionScreenRecorder.serviceRequest else 0
        for ((request, token) in touchTokens) {
            val release = { queueRelease("Request $request Show taps") { it.releaseShowTouchesHeldBy(token) } }
            if (request == runningRequest) ProjectionScreenRecorder.runWhenEnded(request, release) else release()
        }
        touchTokens.clear()
        for ((request, token) in shareTokens) {
            val release = { queueRelease("Request $request screen-share protection") { it.releaseScreenShareProtectionHeldBy(token) } }
            if (request == runningRequest) ProjectionScreenRecorder.runWhenEnded(request, release) else release()
        }
        shareTokens.clear()
        consentedRequests.clear()
        dismiss()
        releaseWindows()
        ringerFeedback.cancel()
        pendingBrightnessWrite = null
        pendingVolumeWrite = null
        pendingPrivilegedToggle = null
        pendingRingerMode = null
        forgetRingerAsked()
        unregisterShizuku()
        if (removePrivilegedService) {
            // A recording still running keeps its helper (its Show taps and protection holds) until it ends.
            if (runningRequest != 0) {
                Log.i("GestureScreenRecord", "Helper kept until request $runningRequest's recording ends")
                val binding = helperBinding
                val since = helperConnections
                // Only if no newer panel has connected to the helper meanwhile (it uses the same helper).
                ProjectionScreenRecorder.runWhenEnded(runningRequest) { if (helperConnections == since) binding.removeHelper() }
            } else {
                helperBinding.removeHelper()
            }
        }
        if (brightnessObserverRegistered) {
            context.contentResolver.unregisterContentObserver(brightnessObserver)
            brightnessObserverRegistered = false
        }
        brightnessReadGeneration++
        adbEndpointRefreshGeneration++
        mainHandler.removeCallbacksAndMessages(null)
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

    private fun applyLayoutSettings(settings: GestureControlSettings) {
        // The look sets the window's width too (names need room), so it is read with the layout.
        look = QuickControlLookPreferences.read(GestureControlPreferences.preferences(context))
        panelLayout = settings.quickControlLayout
        wideWidthPercent = settings.quickControlWideWidthPercent
        keyNamesUnder = settings.quickControlKeyNames
        ringerStyle = settings.quickControlRingerStyleHere ?: settings.quickControlRingerStyle
    }

    private fun panelParams(): WindowManager.LayoutParams {
        val screenWidth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.width()
        } else {
            @Suppress("DEPRECATION")
            context.resources.displayMetrics.widthPixels
        }
        val windowWidth = if (wideLayout) {
            // Wide spans most of the screen, up to a comfortable limit.
            minOf((screenWidth * wideWidthPercent / 100f).toInt(), dp(WIDE_MAX_WIDTH_DP))
        } else {
            // Names under five controls to a row need a little more room than discs alone.
            val share = if (compactLayout && look.names) 0.64f else 0.60f
            quickControlColumnWidthPx(screenWidth, context.resources.displayMetrics.density, share, dp(300))
        }
        val params = WindowManager.LayoutParams(
            windowWidth,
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
            // Receive the navigation bar's initial touch instead of waiting for the later
            // CLOSE_SYSTEM_DIALOGS broadcast. The listener rejects misreported in-panel touches;
            // normal slider drags and the toolbar retain their original touch handling.
            // FLAG_BLUR_BEHIND is OEM-dependent: Pixel blurs the entire foreground app while
            // Samsung often leaves it clear. The Compose card supplies the portable glass look.
        }
        return params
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

    /**
     * While the panel is open it follows the phone: volume keys move the sliders, and Wi-Fi,
     * Bluetooth, hotspot, ringer, rotation and adaptive brightness changed anywhere show at once.
     * Nothing listens while it is hidden.
     */
    private fun registerLiveUpdates() {
        if (liveUpdatesRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                context,
                liveReceiver,
                IntentFilter().apply {
                    addAction(VOLUME_CHANGED_ACTION)
                    addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
                    addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                    addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
                    addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                    addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED)
                    addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED)
                    addAction(WIFI_AP_STATE_CHANGED_ACTION)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            listOf(Settings.System.ACCELEROMETER_ROTATION, Settings.System.SCREEN_BRIGHTNESS_MODE).forEach { setting ->
                context.contentResolver.registerContentObserver(
                    Settings.System.getUriFor(setting), false, liveSettingsObserver,
                )
            }
            context.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.MODE_RINGER), false, ringerSettingObserver,
            )
            liveUpdatesRegistered = true
        }
        readBluetoothAudio()
        runCatching { audioManager.registerAudioDeviceCallback(audioDevicesChanged, mainHandler) }
        registerBrightnessObserver()
    }

    private fun unregisterLiveUpdates() {
        runCatching { audioManager.unregisterAudioDeviceCallback(audioDevicesChanged) }
        if (liveUpdatesRegistered) {
            runCatching { context.unregisterReceiver(liveReceiver) }
            runCatching { context.contentResolver.unregisterContentObserver(liveSettingsObserver) }
            runCatching { context.contentResolver.unregisterContentObserver(ringerSettingObserver) }
            liveUpdatesRegistered = false
        }
        if (brightnessObserverRegistered) {
            context.contentResolver.unregisterContentObserver(brightnessObserver)
            brightnessObserverRegistered = false
        }
    }

    private fun onLiveUpdate(intent: Intent?, initialSticky: Boolean = false) {
        when (intent?.action) {
            VOLUME_CHANGED_ACTION -> {
                // The panel's own drag echoes back here; only changes from elsewhere move the sliders.
                if (SystemClock.uptimeMillis() - lastVolumeWriteAt > VOLUME_ECHO_MILLIS) readVolumes()
            }
            AudioManager.RINGER_MODE_CHANGED_ACTION -> readRingerMode()
            WifiManager.WIFI_STATE_CHANGED_ACTION -> {
                refreshWifiState()
                if (!initialSticky) refreshPrivilegedStates()
            }
            BluetoothAdapter.ACTION_STATE_CHANGED -> when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_ON -> {
                    bluetoothEnabled = true
                    if (showBtDeviceList) loadBtDevices()
                }
                BluetoothAdapter.STATE_OFF -> bluetoothEnabled = false
            }
            // What Wi-Fi is on and which devices are connected: refresh Wi-Fi state at once
            // (Pixel's native dropdown uses auto-join restriction which triggers NETWORK_STATE_CHANGED)
            // and re-read SSID/audio again after settling.
            WifiManager.NETWORK_STATE_CHANGED_ACTION -> {
                if (!initialSticky) {
                    // A join in progress: read the list now, so "Connected" (and the list closing
                    // by itself) comes as Android connects, not at the next timed read.
                    if (showWifiList && wifiJoining != null) loadWifiNetworks()
                    refreshPrivilegedStates()
                    mainHandler.removeCallbacks(refreshConnections)
                    mainHandler.postDelayed(refreshConnections, CONNECTIONS_SETTLE_MILLIS)
                }
            }
            android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED,
            android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                mainHandler.removeCallbacks(refreshConnections)
                mainHandler.postDelayed(refreshConnections, CONNECTIONS_SETTLE_MILLIS)
            }
            WIFI_AP_STATE_CHANGED_ACTION -> when (intent.getIntExtra("wifi_state", -1)) {
                WIFI_AP_STATE_ENABLED -> hotspotEnabled = true
                WIFI_AP_STATE_DISABLED -> hotspotEnabled = false
            }
        }
    }

    private val refreshConnections = Runnable {
        if (!showing) return@Runnable
        readBluetoothAudio()
        refreshPrivilegedStates()
        // Earbuds taken out of (or put back in) their case while the list is open.
        if (showBtDeviceList) readConnectedBtDevices()
    }

    private fun readBluetoothAudio() {
        val kinds = buildSet {
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_HEARING_AID)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
        }
        bluetoothAudio = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .filter { it.type in kinds }
                .map { it.productName?.toString().orEmpty().trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        }.getOrDefault(emptyList())
    }

    // Earbuds coming and going while the panel shows.
    private val audioDevicesChanged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = readBluetoothAudio()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = readBluetoothAudio()
    }

    // Whether the helper could say which Wi-Fi network the phone is on (an older one cannot).
    private var wifiNameKnown = false

    /**
     * A Wi-Fi pill that is on names the network the phone is on (Rohit: "instead of On, which is
     * useless, show the connected entity's name"); null leaves it On or Off.
     */
    private fun wifiState(): String? = when {
        !wifiEnabled || !wifiNameKnown -> null
        else -> wifiName
    }

    /** A Bluetooth pill that is on names the earbuds or speaker connected, and how many more are. */
    private fun bluetoothState(): String? {
        if (!bluetoothEnabled) return null
        val names = bluetoothAudio
        return when (names.size) {
            0 -> null
            1 -> names[0]
            else -> "${names[0]} +${names.size - 1}"
        }
    }

    private fun refreshLiveSettings() {
        rotationEnabled = Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 1
        upsideDownOn = UpsideDownSwitch.settingOn(context)
        automaticBrightness = Settings.System.getInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
    }

    private fun readVolumes() {
        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        mediaVolumeLevel = (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume).coerceIn(0f, 1f)
        callVolumeLevel = audioManager.normalizedStreamVolume(AudioManager.STREAM_VOICE_CALL)
    }

    /** Shows [text] over the card's bottom edge for a moment. */
    private fun showCardNote(text: String) {
        cardNote = text
        mainHandler.removeCallbacks(clearCardNote)
        mainHandler.postDelayed(clearCardNote, CARD_NOTE_MILLIS)
    }

    private fun registerShizuku() {
        WatchHelper.onAddress = ::onWatchAddress
        WatchTrust.onOpenOnWatch = { runOnMain { openPairingOnWatch() } }
        WatchHelper.onPairing = { code, address -> runOnMain { onWatchPairing(code, address) } }
        if (!shizukuListenersRegistered) {
            shizukuListenersRegistered = true
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        }
        refreshShizukuState(bindWhenReady = true)
    }

    private fun unregisterShizuku() {
        if (shizukuListenersRegistered) {
            shizukuListenersRegistered = false
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        }
        controlConnection.stop()
    }

    private fun registerBrightnessObserver() {
        if (brightnessObserverRegistered) return
        runCatching {
            listOf(Settings.System.SCREEN_BRIGHTNESS, Settings.System.SCREEN_BRIGHTNESS_MODE)
                .forEach { setting ->
                    context.contentResolver.registerContentObserver(
                        Settings.System.getUriFor(setting), false, brightnessObserver,
                    )
                }
            brightnessObserverRegistered = true
        }.onFailure {
            context.contentResolver.unregisterContentObserver(brightnessObserver)
        }
    }

    @Composable
    private fun QuickControlPanel() {
        val reveal = motion.reveal(ready = { placement.settled }, onClosed = ::dismiss, onOpened = { if (showing) onOpened() })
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
        androidx.compose.runtime.SideEffect {
            backdrop.liveFrame = {
                PanelBackdrop.Frame(progress = reveal(), open = true, scrubbing = motion.scrubbing, exiting = motion.exiting)
            }
        }
        // The edit bar has its own slot below the card, outside the card's reveal, so the window
        // never changes height for it (growing a window frame by frame makes its content shiver).
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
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
                        // A material's card unfolds whole, as its body does under it.
                        preserveOutline = backdrop.wearsBody,
                    )
                    .onGloballyPositioned { layerCoordinates = it }
                    .pointerInput(Unit) {
                        // The initial pass sees every touch before a slider or tile claims it, and
                        // takes none: the material ripples from it or keeps its trail.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            backdrop.materialTouch(down.position, landed = true)
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                backdrop.materialTouch(change.position, landed = false)
                            }
                        }
                    }
                    .pointerInput(Unit) { dragToClose() },
            ) {
                QuickControlCard(glassAlpha, reveal)
            }
            EditBar(reveal)
        }
    }

    /**
     * A pull down folds the panel with the finger and, let go far enough (or flung), swaps it for
     * Quick Apps (2026-10-28: Rohit's idea, so a wrong panel is one swipe from the right one).
     * A sideways swipe wears the next saved setup (right) or the one before (left), past 64 dp or
     * flung; at either end of the list it only springs back. Sliders keep their own
     * drags: once a control claims a drag, the panel leaves it alone. A finger that lands on a
     * slider only folds the panel with a clearly downward pull; sideways belongs to the slider.
     * (The slider claims after its sideways travel passes the slop, but this checks the whole
     * travel, so a wobbly slider drag used to reach the panel's slop first and move the panel.)
     */
    private suspend fun PointerInputScope.dragToClose() {
        val closeRange = DRAG_CLOSE_RANGE_DP.dp.toPx()
        val commitDistance = DRAG_CLOSE_COMMIT_DP.dp.toPx()
        val flingSpeed = DRAG_CLOSE_FLING_DP.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // Decided as the drag starts: down swaps the panel; sideways (2026-11-04, Rohit:
            // "swipe right means next in list, left means the one before") wears the next or
            // previous saved setup. A sideways drag no longer closes the panel.
            var sideways = false
            var dragging = false
            var armed = false
            val velocity = VelocityTracker()
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!dragging) {
                    if (change.isConsumed || motion.exiting || editing || lookStripOpen) break
                    val travel = change.position - down.position
                    if (travel.getDistance() > viewConfiguration.touchSlop) {
                        val across = kotlin.math.abs(travel.x)
                        if (down.id == sliderPointer) {
                            if (travel.y < travel.getDistance() * SLIDER_DOWN_PULL_RATIO) break
                        } else if (across >= travel.getDistance() * SETUP_SWIPE_RATIO) {
                            if (setups.size < 2 || dotDeleteAsk != null) break
                            sideways = true
                        } else if (travel.y < travel.getDistance() * 0.6f) break
                        dragging = true
                        // The card follows the finger once its frost is gone.
                        backdrop.cutFrost()
                    }
                }
                velocity.addPosition(change.uptimeMillis, change.position)
                if (dragging) {
                    change.consume()
                    val travel = change.position - down.position
                    val distance = if (sideways) kotlin.math.abs(travel.x) else travel.y.coerceAtLeast(0f)
                    // Sideways the card only gives a little under the thumb; down folds it.
                    val scrub = if (sideways) distance * SETUP_SWIPE_GIVE else distance
                    if (change.pressed) {
                        if (!backdrop.frostBusy) motion.scrubClose(scrub, closeRange)
                        val nowArmed = distance >= commitDistance &&
                            (!sideways || setupBeside(if (travel.x > 0f) 1 else -1) != null)
                        if (nowArmed != armed) {
                            armed = nowArmed
                            panelView?.panelTapHaptic(tapHapticPercent)
                        }
                    } else {
                        val speed = velocity.calculateVelocity()
                        if (sideways) {
                            val dir = if (travel.x > 0f) 1 else -1
                            val flung = speed.x * dir > flingSpeed && kotlin.math.abs(travel.x) > viewConfiguration.touchSlop * 2f
                            val target = setupBeside(dir)
                            motion.releaseScrub()
                            if (target != null && (armed || flung)) {
                                Log.i(SETUPS_TAG, "Swipe ${if (dir > 0) "right: next" else "left: previous"} setup")
                                switchSetupFromDots(target)
                            }
                        } else if (armed || speed.y > flingSpeed) {
                            Log.i("GestureQuickControls", "Pull down: switching to Quick Apps")
                            onSwitchPanel()
                        } else {
                            motion.releaseScrub(speed.y, closeRange)
                        }
                    }
                }
                if (!change.pressed) break
            }
            if (motion.scrubbing) motion.releaseScrub()
        }
    }

    /**
     * A sideways swipe on an open list takes it back to the controls (either way). It is read
     * after the list's rows and scrolling: a scroll that claims first keeps the finger, and once
     * this claims, a row under the finger is not tapped and the panel's setup swipe does not run.
     * A finger that lands on a slider (torch strength, an output's volume) is left to it.
     */
    private suspend fun PointerInputScope.swipeBackOnList() {
        val commitPx = DetailSwipeBack.COMMIT_DP.dp.toPx()
        val flingPx = DetailSwipeBack.FLING_DP_PER_SECOND.dp.toPx()
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var phase = DetailSwipeBack.Phase.UNDECIDED
            var armed = false
            val velocity = VelocityTracker()
            velocity.addPosition(down.uptimeMillis, down.position)
            try {
                while (true) {
                    // Once claimed, read first (Initial) so nothing under the finger acts on it.
                    val event = awaitPointerEvent(
                        if (phase == DetailSwipeBack.Phase.SIDEWAYS) PointerEventPass.Initial else PointerEventPass.Main,
                    )
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    velocity.addPosition(change.uptimeMillis, change.position)
                    val dx = change.position.x - down.position.x
                    if (phase == DetailSwipeBack.Phase.UNDECIDED) {
                        if (!change.pressed || change.isConsumed || event.changes.count { it.pressed } > 1) break
                        if (down.id == sliderPointer || motion.exiting || !detailOpen()) break
                        phase = DetailSwipeBack.classify(dx, change.position.y - down.position.y, slop, DetailSwipeBack.ON_CARD_RATIO)
                        if (phase == DetailSwipeBack.Phase.OTHER) break
                        if (phase == DetailSwipeBack.Phase.SIDEWAYS) detailDragging = true
                    }
                    if (phase != DetailSwipeBack.Phase.SIDEWAYS) continue
                    change.consume()
                    if (change.pressed) {
                        detailDragX = dx
                        val nowArmed = kotlin.math.abs(dx) >= commitPx
                        if (nowArmed != armed) {
                            armed = nowArmed
                            panelView?.panelTapHaptic(tapHapticPercent)
                        }
                    } else {
                        val back = DetailSwipeBack.commits(dx, velocity.calculateVelocity().x, commitPx, flingPx, slop)
                        if (back) goBackFromDetail(if (dx > 0f) 1 else -1, "a sideways swipe on the list") else detailDragging = false
                        break
                    }
                }
            } finally {
                // Cancelled, a second finger, or the gesture torn down: settle back.
                if (phase == DetailSwipeBack.Phase.SIDEWAYS && detailDragging) detailDragging = false
            }
        }
    }

    /** The saved setup [dir] steps from the one worn (1 next, -1 before), or null at an end. */
    private fun setupBeside(dir: Int): Long? {
        val ids = setups.map { it.id }
        val at = ids.indexOf(activeSetup)
        if (at < 0) return null
        return ids.getOrNull(at + dir)
    }

    @Composable
    private fun QuickControlCard(glassAlpha: Float, reveal: () -> Float) {
        val compactPhoneLayout = LocalConfiguration.current.screenWidthDp < 600
        // Modules glide up one after another: brightness, media, then each row of toggles.
        val stagger = remember { intArrayOf(0) }
        stagger[0] = 0
        val nextModuleDelay = { 45 + MODULE_STAGGER_MILLIS * stagger[0]++ }
        val hasSliders = QuickControlItem.BRIGHTNESS in enabledQuickControls ||
            QuickControlItem.MEDIA in enabledQuickControls
        val detailOpen = detailOpen()
        // The main controls stay laid out under an open detail (Bluetooth devices, torch strength,
        // audio outputs), so the card keeps its exact size; the detail opens inside it, like a
        // folder in Quick Apps, and the controls fade out beneath it.
        val mainAlpha by animateFloatAsState(if (detailOpen) 0f else 1f, tween(160), label = "main-fade")
        PanelCard(glassAlpha, reveal) {
            Box(Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = mainAlpha },
                    verticalArrangement = Arrangement.spacedBy(if (compactPhoneLayout) 5.dp else 8.dp),
                ) {
                    if (QuickControlItem.BATTERY in enabledQuickControls) {
                        Entrance(motion = motion, delayMillis = nextModuleDelay()) {
                            BatteryStrip(compactPhoneLayout)
                        }
                    }
                    if (tileLayout) {
                        TileLayoutBody(compactPhoneLayout, nextModuleDelay)
                    } else if (wideLayout && hasSliders && visibleToggleItems().isNotEmpty()) {
                        // Wide: sliders and media on one side, toggles in a grid beside them, so the
                        // panel spreads across the screen instead of running down it.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(if (compactPhoneLayout) 6.dp else 10.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(WIDE_SLIDER_WEIGHT),
                                verticalArrangement = Arrangement.spacedBy(if (compactPhoneLayout) 5.dp else 8.dp),
                            ) {
                                SliderModules(compactPhoneLayout, nextModuleDelay)
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(if (compactPhoneLayout) 5.dp else 8.dp),
                            ) {
                                // No wide pills here: half a Wide panel cut their names down to "…". Every
                                // switch is a named disc, one more to a row as beside the pills.
                                ControlsSection(compactPhoneLayout, columns = WIDE_TOGGLE_COLUMNS + 1, nextModuleDelay = nextModuleDelay, bigTiles = false, names = look.names || keyNamesUnder)
                                PanelExtras(compactPhoneLayout)
                            }
                        }
                    } else {
                        SliderModules(compactPhoneLayout, nextModuleDelay)
                        ControlsSection(
                            compactPhoneLayout,
                            columns = if (compactLayout) COMPACT_TOGGLE_COLUMNS else TALL_TOGGLE_COLUMNS,
                            nextModuleDelay = nextModuleDelay,
                        )
                        PanelExtras(compactPhoneLayout)
                    }
                    if (showAdbRow) AdbEndpointRow()
                    watchRelayAddress?.let { WatchEndpointRow(it, watchTarget, watchTrust.startsWith("refused:"), watchPairCommand) }
                }
                DetailView(compactPhoneLayout, Modifier.matchParentSize())
            }
        }
    }

    /** Brightness, then the media module with both volume sliders, media keys and output. */
    @Composable
    private fun ColumnScope.SliderModules(compactPhoneLayout: Boolean, nextModuleDelay: () -> Int) {
        if (QuickControlItem.BRIGHTNESS in enabledQuickControls) {
          Entrance(motion = motion, delayMillis = nextModuleDelay()) {
            GlassModule(blue = true, compactPhoneLayout = compactPhoneLayout, modifier = Modifier.interactive("brightness")) {
                ControlSlider(
                    icon = Icons.Rounded.BrightnessHigh,
                    label = "Brightness",
                    value = brightnessLevel,
                    enabled = canWriteSettings,
                    compactPhoneLayout = compactPhoneLayout,
                    onValueChange = ::dragBrightness,
                    onValueChangeFinished = ::commitBrightness,
                )
            }
          }
        }

        if (QuickControlItem.MEDIA in enabledQuickControls) {
            val mediaPlaying by rememberMediaPlaybackActive(audioManager)
          Entrance(motion = motion, delayMillis = nextModuleDelay()) {
            GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, modifier = Modifier.interactive("media")) {
                // Call volume on top, media below: one fixed order (the swap button is gone).
                ControlSlider(
                    icon = Icons.Rounded.Call,
                    label = "Call volume",
                    value = callVolumeLevel,
                    enabled = !audioManager.isVolumeFixed,
                    compactPhoneLayout = compactPhoneLayout,
                    onValueChange = { value ->
                        callVolumeLevel = value
                        writeCallVolume(value)
                    },
                )
                ControlSlider(
                    icon = Icons.Rounded.MusicNote,
                    label = "Media volume",
                    value = mediaVolumeLevel,
                    enabled = true,
                    compactPhoneLayout = compactPhoneLayout,
                    onValueChange = { value ->
                        mediaVolumeLevel = value
                        writeMediaVolume(value)
                    },
                )
                MediaKeys(compactPhoneLayout, mediaPlaying)
                if (showOutputChip && !compactLayout) MediaOutputChip(compactPhoneLayout)
            }
          }
        }
    }


    /** One of the three levels, handed to whatever draws it in a layout. */
    @Composable
    private fun Level(
        which: QuickControlItem?,
        content: @Composable (icon: ImageVector, label: String, value: Float, enabled: Boolean, onChange: (Float) -> Unit, onFinished: (() -> Unit)?) -> Unit,
    ) {
        when (which) {
            QuickControlItem.BRIGHTNESS ->
                content(Icons.Rounded.BrightnessHigh, "Brightness", brightnessLevel, canWriteSettings, ::dragBrightness, ::commitBrightness)
            null -> content(Icons.Rounded.Call, "Call volume", callVolumeLevel, !audioManager.isVolumeFixed, { value ->
                callVolumeLevel = value
                writeCallVolume(value)
            }, null)
            else -> content(Icons.Rounded.MusicNote, "Media volume", mediaVolumeLevel, true, { value ->
                mediaVolumeLevel = value
                writeMediaVolume(value)
            }, null)
        }
    }

    /**
     * The layouts with a body of their own: Keypad (Compact's sliders over named keys), Numbers
     * (the levels as big numbers), Drums, Modules, Mixer and Segmented.
     */
    @Composable
    private fun ColumnScope.TileLayoutBody(compactPhoneLayout: Boolean, nextModuleDelay: () -> Int) {
        val brightness = QuickControlItem.BRIGHTNESS in enabledQuickControls
        val media = QuickControlItem.MEDIA in enabledQuickControls
        // Brightness, call, media: null stands for the call volume, which has no module of its own.
        val levels = buildList<QuickControlItem?> {
            if (brightness) add(QuickControlItem.BRIGHTNESS)
            if (media) {
                add(null)
                add(QuickControlItem.MEDIA)
            }
        }
        val gap = TILE_GAP_DP.dp
        @Composable
        fun Keys() {
            if (!media) return
            val mediaPlaying by rememberMediaPlaybackActive(audioManager)
            Entrance(motion = motion, delayMillis = nextModuleDelay()) {
                GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, modifier = Modifier.interactive("media")) {
                    MediaKeys(compactPhoneLayout, mediaPlaying)
                }
            }
        }
        when (panelLayout) {
            QuickControlLayout.NUMBERS -> {
                if (levels.isNotEmpty()) {
                    Entrance(motion = motion, delayMillis = nextModuleDelay()) {
                        Row(Modifier.fillMaxWidth().interactive("levels"), horizontalArrangement = Arrangement.spacedBy(gap)) {
                            levels.forEach { which ->
                                Level(which) { icon, label, value, enabled, onChange, onFinished ->
                                    QuickControlNumberTile(
                                        icon, label, value, enabled, onChange,
                                        modifier = Modifier.weight(1f).marksSliderTouches(),
                                        onValueChangeFinished = onFinished,
                                    )
                                }
                            }
                        }
                    }
                }
                Keys()
                ControlsSection(compactPhoneLayout, columns = COMPACT_TOGGLE_COLUMNS, nextModuleDelay = nextModuleDelay)
            }
            QuickControlLayout.DRUMS -> {
                if (levels.isNotEmpty()) {
                    Entrance(motion = motion, delayMillis = nextModuleDelay()) {
                        Row(Modifier.fillMaxWidth().interactive("levels"), horizontalArrangement = Arrangement.spacedBy(gap)) {
                            levels.forEach { which ->
                                Level(which) { icon, label, value, enabled, onChange, onFinished ->
                                    QuickControlDrum(
                                        icon, label, value, enabled, onChange,
                                        modifier = Modifier.weight(1f).marksSliderTouches(),
                                        onValueChangeFinished = onFinished,
                                    )
                                }
                            }
                        }
                    }
                }
                Keys()
                if (visibleToggleItems().isNotEmpty()) {
                    GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, verticalPadding = 7.dp, horizontalPadding = 7.dp) {
                        ToggleGrid(compactPhoneLayout, columns = 4, nextModuleDelay = nextModuleDelay, keyNames = true, bigTiles = false)
                    }
                }
            }
            QuickControlLayout.MODULES -> ModulesBody(compactPhoneLayout, nextModuleDelay, levels, media)
            QuickControlLayout.MIXER -> MixerBody(compactPhoneLayout, nextModuleDelay, levels, media)
            QuickControlLayout.SEGMENTED -> SegmentedBody(compactPhoneLayout, nextModuleDelay)
            QuickControlLayout.ONE_GRID -> OneGridBody(compactPhoneLayout, nextModuleDelay)
            QuickControlLayout.STRIP -> StripBody(compactPhoneLayout, nextModuleDelay)
            QuickControlLayout.SIDE_COLUMN -> SideColumnBody(compactPhoneLayout, nextModuleDelay)
            else -> {
                // Keypad
                SliderModules(compactPhoneLayout, nextModuleDelay)
                if (visibleToggleItems().isNotEmpty()) {
                    GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, verticalPadding = 7.dp, horizontalPadding = 7.dp) {
                        ToggleGrid(compactPhoneLayout, columns = 4, nextModuleDelay = nextModuleDelay, keyNames = true, bigTiles = false)
                    }
                }
            }
        }
        PanelExtras(compactPhoneLayout)
    }


    /**
     * Modules (round 24, 2026-10-24): square modules, as Apple builds Control Center. Rohit marked
     * the draft Build and asked for playback on the left and the connections on the right, where
     * his thumb is ("used more frequently"), and the volume keys as the far-left column beside the
     * three faders. The connections square holds the first four switches, as Compact's pills do.
     */
    @Composable
    private fun ColumnScope.ModulesBody(compactPhoneLayout: Boolean, nextModuleDelay: () -> Int, levels: List<QuickControlItem?>, media: Boolean) {
        val items = visibleToggleItems()
        val square = items.take(BIG_TILE_COUNT).toSet()
        val rest = items.drop(BIG_TILE_COUNT).toSet()
        val gap = MODULE_GAP_DP.dp
        // Named, the squares grow just enough for the names under the four keys.
        val squareHeight = if (keyNamesUnder) MODULE_NAMED_DP.dp else MODULE_DP.dp
        if (media || square.isNotEmpty()) {
            Entrance(motion = motion, delayMillis = nextModuleDelay()) {
                Row(Modifier.fillMaxWidth().height(squareHeight), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    if (media) PlaybackModule(compactPhoneLayout, Modifier.weight(1f).fillMaxHeight(), playSize = 46.dp)
                    if (square.isNotEmpty()) {
                        GlassModule(
                            blue = false,
                            compactPhoneLayout = compactPhoneLayout,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            verticalPadding = 0.dp,
                            horizontalPadding = 0.dp,
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                ToggleGrid(
                                    compactPhoneLayout, columns = 2, nextModuleDelay = nextModuleDelay, bigTiles = false,
                                    only = square, names = keyNamesUnder, discSize = 40.dp,
                                    rowGapOverride = if (keyNamesUnder) 8.dp else 17.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (levels.isNotEmpty() || media) {
            Entrance(motion = motion, delayMillis = nextModuleDelay()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(MODULE_DP.dp).interactive("levels"),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    if (media) {
                        GlassModule(
                            blue = false,
                            compactPhoneLayout = compactPhoneLayout,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            verticalPadding = 0.dp,
                            horizontalPadding = 0.dp,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.SpaceEvenly,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                MediaButton(Icons.AutoMirrored.Rounded.VolumeUp, "Louder", compactPhoneLayout, sizeOverride = 38.dp) {
                                    adjustMediaVolume(AudioManager.ADJUST_RAISE)
                                }
                                MediaButton(Icons.AutoMirrored.Rounded.VolumeDown, "Quieter", compactPhoneLayout, sizeOverride = 38.dp) {
                                    adjustMediaVolume(AudioManager.ADJUST_LOWER)
                                }
                            }
                        }
                    }
                    levels.forEach { which ->
                        Level(which) { icon, label, value, enabled, onChange, onFinished ->
                            QuickControlFader(
                                icon, label, value, enabled, FADER_CORNER_DP.dp, onChange,
                                modifier = Modifier.weight(1f).fillMaxHeight().marksSliderTouches(),
                                onValueChangeFinished = onFinished,
                                numberSize = 21.sp,
                            )
                        }
                    }
                }
            }
        }
        if (rest.isNotEmpty()) {
            GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, verticalPadding = 6.dp, horizontalPadding = 0.dp) {
                ToggleGrid(
                    compactPhoneLayout, columns = 6, nextModuleDelay = nextModuleDelay, bigTiles = false,
                    only = rest, names = keyNamesUnder, discSize = 34.dp,
                )
            }
        }
    }


    /**
     * Mixer (round 24, 2026-10-24): like a mixing desk. Brightness, call and media as three equal
     * faders across the top with big numbers, then the media keys with the four pills, then the
     * other round keys with their names under them.
     */
    @Composable
    private fun ColumnScope.MixerBody(compactPhoneLayout: Boolean, nextModuleDelay: () -> Int, levels: List<QuickControlItem?>, media: Boolean) {
        val items = visibleToggleItems()
        val pills = items.take(BIG_TILE_COUNT).toSet()
        val rest = items.drop(BIG_TILE_COUNT).toSet()
        if (levels.isNotEmpty()) {
            Entrance(motion = motion, delayMillis = nextModuleDelay()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(MIXER_FADER_DP.dp).interactive("levels"),
                    horizontalArrangement = Arrangement.spacedBy(MODULE_GAP_DP.dp),
                ) {
                    levels.forEach { which ->
                        Level(which) { icon, label, value, enabled, onChange, onFinished ->
                            QuickControlFader(
                                icon, label, value, enabled, FADER_CORNER_DP.dp, onChange,
                                modifier = Modifier.weight(1f).fillMaxHeight().marksSliderTouches(),
                                onValueChangeFinished = onFinished,
                                numberSize = 27.sp,
                            )
                        }
                    }
                }
            }
        }
        if (media || pills.isNotEmpty()) {
            GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, verticalPadding = 6.dp, horizontalPadding = 0.dp) {
                if (media) {
                    val mediaPlaying by rememberMediaPlaybackActive(audioManager)
                    Entrance(motion = motion, delayMillis = nextModuleDelay()) {
                        Box(Modifier.padding(horizontal = 7.dp).interactive("media")) { MediaKeys(compactPhoneLayout, mediaPlaying) }
                    }
                }
                ToggleGrid(compactPhoneLayout, columns = COMPACT_TOGGLE_COLUMNS, nextModuleDelay = nextModuleDelay, bigTiles = true, only = pills)
            }
        }
        if (rest.isNotEmpty()) {
            GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, verticalPadding = 6.dp, horizontalPadding = 0.dp) {
                ToggleGrid(
                    compactPhoneLayout, columns = 6, nextModuleDelay = nextModuleDelay, bigTiles = false,
                    only = rest, names = true, discSize = 34.dp,
                )
            }
        }
    }

    /**
     * Segmented (round 25, 2026-10-24): Compact's levels and media keys, then every switch in one
     * of three bars by what it does (what connects you, sound and screen, tools; [segmentedBar]),
     * each bar split into named keys like a segmented control, five to a row. A bar with more than
     * five wraps inside itself; an empty one is not drawn. Keys drag within their own bar.
     */
    @Composable
    private fun ColumnScope.SegmentedBody(compactPhoneLayout: Boolean, nextModuleDelay: () -> Int) {
        SliderModules(compactPhoneLayout, nextModuleDelay)
        val items = visibleToggleItems()
        for (bar in 0 until SEGMENTED_BARS) {
            val members = items.filter { segmentedBar(it) == bar }.toSet()
            if (members.isEmpty()) continue
            key(bar) {
                GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, verticalPadding = 5.dp, horizontalPadding = 6.dp) {
                    ToggleGrid(
                        compactPhoneLayout, columns = 5, nextModuleDelay = nextModuleDelay, keyNames = true, bigTiles = false,
                        only = members, keyHeight = SEGMENT_KEY_HEIGHT_DP.dp, keyGapOverride = SEGMENT_KEY_GAP_DP.dp,
                        keyCorner = SEGMENT_KEY_CORNER_DP.dp, fitKeyNames = true,
                    )
                }
            }
        }
    }

    /**
     * One grid (2026-11-05): Compact's sliders and media keys, then every switch, the four that are
     * pills in Compact too, as a named round key, six to a row. The pills' two rows are saved.
     */
    @Composable
    private fun ColumnScope.OneGridBody(compactPhoneLayout: Boolean, nextModuleDelay: () -> Int) {
        SliderModules(compactPhoneLayout, nextModuleDelay)
        if (visibleToggleItems().isNotEmpty()) {
            GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, verticalPadding = 6.dp, horizontalPadding = 0.dp) {
                ToggleGrid(compactPhoneLayout, columns = 6, nextModuleDelay = nextModuleDelay, bigTiles = false, names = true, discSize = CUTE_DISC_DP.dp)
            }
        }
    }

    /**
     * Connection strip (2026-11-05): Compact's sliders and media keys, the first four switches (the
     * connections, Compact's pills) as one capsule split in four, each part with its name and state,
     * then the other round keys seven to a row.
     */
    @Composable
    private fun ColumnScope.StripBody(compactPhoneLayout: Boolean, nextModuleDelay: () -> Int) {
        SliderModules(compactPhoneLayout, nextModuleDelay)
        val items = visibleToggleItems()
        val strip = items.take(BIG_TILE_COUNT).toSet()
        val rest = items.drop(BIG_TILE_COUNT).toSet()
        if (strip.isNotEmpty()) {
            ToggleGrid(
                compactPhoneLayout, columns = BIG_TILE_COUNT, nextModuleDelay = nextModuleDelay, keyNames = true, bigTiles = false,
                only = strip, keyHeight = STRIP_KEY_HEIGHT_DP.dp, keyGapOverride = 3.dp, keyCorner = 12.dp,
                fitKeyNames = true, keyStates = true,
            )
        }
        if (rest.isNotEmpty()) {
            GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, verticalPadding = 6.dp, horizontalPadding = 0.dp) {
                ToggleGrid(compactPhoneLayout, columns = 7, nextModuleDelay = nextModuleDelay, bigTiles = false, only = rest, names = true, discSize = STRIP_DISC_DP.dp)
            }
        }
    }

    /**
     * Side column (2026-11-05): Compact's sliders and media keys, then the round keys four to a row
     * with the four connections beside them as a column of small tiles on the right (where his
     * thumb is), name and state on each, the column as tall as the keys.
     */
    @Composable
    private fun ColumnScope.SideColumnBody(compactPhoneLayout: Boolean, nextModuleDelay: () -> Int) {
        SliderModules(compactPhoneLayout, nextModuleDelay)
        val items = visibleToggleItems()
        val column = items.take(BIG_TILE_COUNT).toSet()
        val rest = items.drop(BIG_TILE_COUNT).toSet()
        if (rest.isEmpty() && column.isEmpty()) return
        // The column takes the keys' height: rows of a named round key (disc, gap, name) and the
        // grid's row gaps, inside the module's padding. Worked out here because the grid lays itself
        // out in a BoxWithConstraints, which has no intrinsic height to share.
        val rows = maxOf(1, (rest.size + 3) / 4)
        val rowGap = if (compactPhoneLayout) 5f else 8f
        val pad = 6f
        val keysHeight = rows * (STRIP_DISC_DP + TIGHT_NAME_GAP_DP + TIGHT_NAME_HEIGHT_DP) + (rows - 1) * rowGap + pad * 2
        val tileGap = 4f
        val tileHeight = ((keysHeight - tileGap * (column.size - 1).coerceAtLeast(0)) / column.size.coerceAtLeast(1)).coerceAtLeast(38f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (rest.isNotEmpty()) {
                GlassModule(
                    blue = false,
                    compactPhoneLayout = compactPhoneLayout,
                    modifier = Modifier.weight(1f),
                    verticalPadding = pad.dp,
                    horizontalPadding = 0.dp,
                ) {
                    ToggleGrid(compactPhoneLayout, columns = 4, nextModuleDelay = nextModuleDelay, bigTiles = false, only = rest, names = true, discSize = STRIP_DISC_DP.dp)
                }
            }
            if (column.isNotEmpty()) {
                Box(Modifier.width(SIDE_COLUMN_WIDTH_DP.dp)) {
                    ToggleGrid(
                        compactPhoneLayout, columns = 1, nextModuleDelay = nextModuleDelay, keyNames = true, bigTiles = false,
                        only = column, keyHeight = tileHeight.dp, keyGapOverride = tileGap.dp, keyCorner = 14.dp,
                        fitKeyNames = true, keyStates = true,
                    )
                }
            }
        }
    }





    /** Playback as a module of its own (Modules, Harmony): Play large on top, previous and next under it. */
    @Composable
    private fun PlaybackModule(compactPhoneLayout: Boolean, modifier: Modifier, playSize: Dp) {
        val mediaPlaying by rememberMediaPlaybackActive(audioManager)
        GlassModule(
            blue = false,
            compactPhoneLayout = compactPhoneLayout,
            modifier = modifier.interactive("media"),
            verticalPadding = 0.dp,
            horizontalPadding = 0.dp,
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceEvenly,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MediaButton(
                    icon = if (mediaPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    label = if (mediaPlaying) "Pause" else "Play",
                    compactPhoneLayout = compactPhoneLayout,
                    main = true,
                    sizeOverride = playSize,
                ) {
                    sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    MediaButton(Icons.Rounded.SkipPrevious, "Previous", compactPhoneLayout) {
                        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                    }
                    MediaButton(Icons.Rounded.SkipNext, "Next", compactPhoneLayout) {
                        sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
                    }
                }
            }
        }
    }


    /** Previous, quieter, play, louder, next; Compact puts where it's playing beside fewer keys. */
    @Composable
    private fun MediaKeys(compactPhoneLayout: Boolean, mediaPlaying: Boolean) {
        if (compactLayout && showOutputChip) {
            // Compact: the keys and where it's playing share one row; the sliders
            // already cover volume.
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MediaButton(Icons.Rounded.SkipPrevious, "Previous", compactPhoneLayout) {
                    sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                }
                MediaButton(
                    icon = if (mediaPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    label = if (mediaPlaying) "Pause" else "Play",
                    compactPhoneLayout = compactPhoneLayout,
                    main = true,
                ) {
                    sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                }
                MediaButton(Icons.Rounded.SkipNext, "Next", compactPhoneLayout) {
                    sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
                }
                MediaOutputChip(compactPhoneLayout, Modifier.weight(1f).padding(start = 4.dp))
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MediaButton(Icons.Rounded.SkipPrevious, "Previous", compactPhoneLayout) {
                    sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                }
                MediaButton(Icons.AutoMirrored.Rounded.VolumeDown, "Quieter", compactPhoneLayout) {
                    adjustMediaVolume(AudioManager.ADJUST_LOWER)
                }
                MediaButton(
                    icon = if (mediaPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    label = if (mediaPlaying) "Pause" else "Play",
                    compactPhoneLayout = compactPhoneLayout,
                    main = true,
                ) {
                    sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                }
                MediaButton(Icons.AutoMirrored.Rounded.VolumeUp, "Louder", compactPhoneLayout) {
                    adjustMediaVolume(AudioManager.ADJUST_RAISE)
                }
                MediaButton(Icons.Rounded.SkipNext, "Next", compactPhoneLayout) {
                    sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
                }
            }
        }
    }

    /**
     * The small toggles, [columns] to a row. Every control has a fixed cell, so while editing a
     * dragged one follows the finger and the others slide aside to make room.
     */
    @Composable
    private fun ToggleGrid(
        compactPhoneLayout: Boolean,
        columns: Int,
        nextModuleDelay: () -> Int,
        // The switches as keys that fill their cells: true with their names on them (Keypad),
        // false without (Bento); null for the discs every older layout has.
        keyNames: Boolean? = null,
        // The first four as named tiles whatever the tile style (Bento), or never (Keypad).
        bigTiles: Boolean? = null,
        // How the keys are drawn: tiles, bare icons (Hairline) or the cells of one bar per row (Meter).
        keyStyle: KeyStyle = KeyStyle.TILE,
        // Only these switches (a layout's square or row); null for all of them.
        only: Set<QuickControlItem>? = null,
        // Names under the round keys whatever the look says (a layout's own choice); null follows the look.
        names: Boolean? = null,
        // A layout's own disc size and gap between rows.
        discSize: Dp? = null,
        rowGapOverride: Dp? = null,
        // The big tiles one to a row (Harmony) instead of two, and square-cornered as Bento's.
        tilesPerRow: Int = 2,
        flushTiles: Boolean? = null,
        // Keys that are not switches (Harmony's volume keys), placed at [extrasAt] among the others.
        extras: List<GridExtra> = emptyList(),
        extrasAt: Int = 0,
        // These switches in this order, wherever his own order puts them (Favourites' top row);
        // they keep their places while editing, so the row is not dragged.
        ordered: List<QuickControlItem>? = null,
        // A layout's own keys (Segmented's bars): their height, the gap between them, their corner,
        // and names that shrink to fit a narrow key instead of being cut off.
        keyHeight: Dp? = null,
        keyGapOverride: Dp? = null,
        keyCorner: Dp? = null,
        fitKeyNames: Boolean = false,
        // A named key also shows its state on a second line (Connection strip, Side column).
        keyStates: Boolean = false,
    ) {
        val visible = visibleToggleItems()
        val allItems = ordered?.filter { it in visible } ?: visible.filter { only == null || it in only }
        if (allItems.isEmpty() && extras.isEmpty()) return
        val keys = keyNames != null
        // Big and small: the first four as wide pills above the rest. Not while editing, when
        // every control is the same size so any can be dragged anywhere.
        val bigCount = if ((bigTiles ?: (look.tiles == QuickControlTileStyle.BIG_SMALL)) && !editing) {
            minOf(BIG_TILE_COUNT, allItems.size)
        } else {
            0
        }
        if (bigCount > 0) BigTiles(allItems.take(bigCount), compactPhoneLayout, nextModuleDelay, flush = flushTiles ?: keys, perRow = tilesPerRow)
        val toggleItems = allItems.drop(bigCount)
        if (toggleItems.isEmpty() && extras.isEmpty()) return
        // Beside the named pills, the rest are plain discs, one more to a row.
        val discsOnly = bigCount > 0 && !keys
        // A layout's own choice, else the look's (never beside the pills), and the switch that
        // names every round key in every layout (round 24's Labels).
        val showNames = !keys && (names ?: ((look.names && !discsOnly) || keyNamesUnder))
        // Names the look's own switch never drew (beside the pills, in a layout's own grid) sit
        // tight under their key and shrink to fit their cell instead of running into the next one.
        val tightNames = showNames && !(names == null && look.names && !discsOnly)
        @Suppress("NAME_SHADOWING")
        val columns = evenColumns(toggleItems.size + extras.size, if (discsOnly) columns + 1 else columns)
        val latestItems by rememberUpdatedState(toggleItems)
        val density = LocalDensity.current
        // A row of six plain discs needs them a touch smaller to keep a gap between them.
        val disc = discSize ?: when {
            discsOnly -> if (compactPhoneLayout) 34.dp else 38.dp
            compactPhoneLayout -> 38.dp
            else -> 42.dp
        }
        val cellWidth = if (showNames) disc + TILE_NAME_EXTRA_DP.dp else disc
        // Hairline's bare keys: icon, disc and name with a little air (they were 50 dp, 8 dp apart), the
        // gap between rows his own ("Space between rows").
        val cellHeight = when {
            keys -> keyHeight ?: if (keyStyle == KeyStyle.TILE) KEY_HEIGHT_DP.dp else 50.dp
            tightNames -> disc + TIGHT_NAME_GAP_DP.dp + TIGHT_NAME_HEIGHT_DP.dp
            showNames -> disc + 3.dp + TILE_NAME_HEIGHT_DP.dp
            else -> disc
        }
        val keyGap = keyGapOverride ?: TILE_GAP_DP.dp
        val rowGap = rowGapOverride ?: if (keys) keyGap else if (compactPhoneLayout) 5.dp else 8.dp
        // Keys that are not switches take their own cells, the switches flowing round them.
        val extrasStart = extrasAt.coerceIn(0, toggleItems.size)
        val extraCount = extras.size
        val cellCount = toggleItems.size + extraCount
        val slotOf: (Int) -> Int = { index -> slotWithExtras(index, extrasStart, extraCount) }
        val itemAtSlot: (Int) -> Int = { slot -> switchAtSlot(slot, extrasStart, extraCount, toggleItems.size) }
        val rows = (cellCount + columns - 1) / columns
        // Rows rise one after another, as the modules above them do.
        val rowDelays = List(rows) { nextModuleDelay() }
        val view = LocalView.current
        val scope = rememberCoroutineScope()
        val placed = remember { HashMap<QuickControlItem, Animatable<IntOffset, AnimationVector2D>>() }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // With names, a cell is wider than its disc, but never wider than the row allows.
            val fittedWidth = with(density) {
                if (keys) {
                    (constraints.maxWidth - keyGap.toPx() * (columns - 1)) / columns
                } else {
                    minOf(cellWidth.toPx(), constraints.maxWidth.toFloat() / columns)
                }
            }
            val slots = with(density) {
                QuickControlGridSlots(columns, constraints.maxWidth.toFloat(), fittedWidth, cellHeight.toPx(), rowGap.toPx(), flush = keys)
            }
            val fittedCellWidth = with(density) { fittedWidth.toDp() }
            val latestSlots by rememberUpdatedState(slots)
            Box(Modifier.fillMaxWidth().height(with(density) { slots.height(cellCount).toDp() })) {
                toggleItems.forEachIndexed { index, item ->
                    key(item) {
                        val slot = slotOf(index)
                        val target = IntOffset(slots.x(slot).roundToInt(), slots.y(slot).roundToInt())
                        val position = remember { placed.getOrPut(item) { Animatable(target, IntOffset.VectorConverter) } }
                        LaunchedEffect(target) {
                            if (dragItem != item && position.value != target) {
                                position.animateTo(target, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
                            }
                        }
                        val dragged = dragItem == item
                        Box(
                            modifier = Modifier
                                .offset { if (dragged) dragPosition.round() else position.value }
                                .zIndex(if (dragged) 1f else 0f)
                                .size(fittedCellWidth, cellHeight)
                                .interactive("tile-" + item.preferenceValue)
                                .pointerInput(item, editing) {
                                    if (!editing || ordered != null) return@pointerInput
                                    detectDragGestures(
                                        onDragStart = {
                                            val from = latestItems.indexOf(item)
                                            if (from < 0) return@detectDragGestures
                                            rememberEdit()
                                            dragPosition = Offset(latestSlots.x(slotOf(from)), latestSlots.y(slotOf(from)))
                                            dragItem = item
                                            view.panelTapHaptic(tapHapticPercent)
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragPosition += amount
                                            val from = latestItems.indexOf(item)
                                            val to = itemAtSlot(
                                                latestSlots.nearest(
                                                    dragPosition.x + latestSlots.cellWidth / 2f,
                                                    dragPosition.y + latestSlots.cellHeight / 2f,
                                                    latestItems.size + extraCount,
                                                ),
                                            )
                                            if (from >= 0 && to != from) {
                                                orderedSmallQuickControls = reorderedSmallItems(
                                                    orderedSmallQuickControls,
                                                    latestItems.movedTo(from, to),
                                                )
                                                view.panelTapHaptic(tapHapticPercent)
                                            }
                                        },
                                        onDragEnd = { scope.dropDragged(item, position, latestItems, latestSlots, slotOf) },
                                        onDragCancel = { scope.dropDragged(item, position, latestItems, latestSlots, slotOf) },
                                    )
                                },
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Entrance(
                                motion = motion,
                                delayMillis = rowDelays[slot / columns] + (slot % columns) * 20,
                                fromScale = 0.85f,
                                rise = 10.dp,
                            ) {
                                if (keys) {
                                    CompositionLocalProvider(
                                        LocalKeyTile provides KeyTile(keyCorner ?: (TILE_CORNER_DP.dp - 2.dp), named = keyNames == true, style = keyStyle, fitName = fitKeyNames, stated = keyStates),
                                    ) {
                                        QuickControlButton(item, compactPhoneLayout, named = false)
                                    }
                                } else {
                                    CompositionLocalProvider(LocalNameFit provides (fittedCellWidth - NAME_CLEARANCE_DP.dp).takeIf { tightNames }) {
                                        QuickControlButton(item, compactPhoneLayout, named = showNames, discSize = disc)
                                    }
                                }
                            }
                            if (editing && dragItem == null) {
                                // On the disc's corner, not the wider cell's.
                                Box(Modifier.align(Alignment.TopCenter).then(if (keys) Modifier.fillMaxSize() else Modifier.size(disc))) { HideBadge(item) }
                            }
                        }
                    }
                }
                extras.forEachIndexed { index, extra ->
                    val slot = extrasStart + index
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(slots.x(slot).roundToInt(), slots.y(slot).roundToInt()) }
                            .size(fittedCellWidth, cellHeight)
                            .interactive("extra-" + extra.name),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Entrance(
                            motion = motion,
                            delayMillis = rowDelays[slot / columns] + (slot % columns) * 20,
                            fromScale = 0.85f,
                            rise = 10.dp,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(if (tightNames) TIGHT_NAME_GAP_DP.dp else 3.dp),
                            ) {
                                MediaButton(extra.icon, extra.label, compactPhoneLayout, main = extra.main, sizeOverride = disc, onClick = extra.onClick)
                                if (showNames) {
                                    KeyName(extra.name, fit = (fittedCellWidth - NAME_CLEARANCE_DP.dp).takeIf { tightNames }, maxWidth = disc + TILE_NAME_EXTRA_DP.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Big and small's first controls: wide pills, two to a row. */
    @Composable
    private fun BigTiles(
        items: List<QuickControlItem>,
        compactPhoneLayout: Boolean,
        nextModuleDelay: () -> Int,
        // Tiles of a grid that runs to the sides (Bento): square corners and no margin.
        flush: Boolean = false,
        // Two to a row, or one (Harmony's Wi-Fi and Bluetooth stacked beside playback).
        perRow: Int = 2,
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = when {
                    flush -> 0.dp
                    compactPhoneLayout -> 6.dp
                    else -> 8.dp
                },
                vertical = 0.dp,
            ).padding(bottom = if (flush && perRow > 1) TILE_GAP_DP.dp - 2.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items.chunked(perRow).forEach { pair ->
                val rowDelay = nextModuleDelay()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    pair.forEachIndexed { column, item ->
                        Box(
                            Modifier
                                .weight(1f)
                                .interactive("big-" + item.preferenceValue),
                        ) {
                            Entrance(motion = motion, delayMillis = rowDelay + column * 20, fromScale = 0.92f, rise = 8.dp) {
                                CompositionLocalProvider(LocalBigTile provides BigTile(corner = TILE_CORNER_DP.dp.takeIf { flush })) {
                                    QuickControlButton(item, compactPhoneLayout, big = true)
                                }
                            }
                        }
                    }
                    repeat(perRow - pair.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }

    /** Lets the dragged control settle into its cell from where the finger let go, and keeps the order. */
    private fun CoroutineScope.dropDragged(
        item: QuickControlItem,
        position: Animatable<IntOffset, AnimationVector2D>,
        items: List<QuickControlItem>,
        slots: QuickControlGridSlots,
        slotOf: (Int) -> Int = { it },
    ) {
        if (dragItem != item) return
        val index = slotOf(items.indexOf(item).coerceAtLeast(0))
        val from = dragPosition.round()
        dragItem = null
        GestureControlPreferences.setQuickControlSmallItemOrder(
            GestureControlPreferences.preferences(context),
            orderedSmallQuickControls,
        )
        launch {
            position.snapTo(from)
            position.animateTo(
                IntOffset(slots.x(index).roundToInt(), slots.y(index).roundToInt()),
                spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow),
            )
        }
    }

    /** The small red minus on each control while editing: it hides the control from the panel. */
    @Composable
    private fun BoxScope.HideBadge(item: QuickControlItem) {
        val base = LocalViewConfiguration.current
        val badgeTouch = remember(base) { BadgeTouchConfiguration(base) }
        CompositionLocalProvider(LocalViewConfiguration provides badgeTouch) {
            RemoveBadgeGlyph(
                color = RemoveBadgeRed,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset((-3).dp, (-3).dp)
                    .size(19.dp)
                    .clip(CircleShape)
                    .clickable { setControlShown(item, shown = false) }
                    .semantics { contentDescription = "Hide ${item.displayName}" },
            )
        }
    }

    /**
     * Below the card while editing: the hidden controls to bring back, Undo, and Done on the
     * thumb's side. It folds out inside a slot the window always keeps, so nothing moves or
     * resizes for it, and fades with the card as the panel opens and closes.
     */
    @Composable
    private fun EditBar(reveal: () -> Float) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (lookStripOpen) LOOK_STRIP_SLOT_DP.dp else EDIT_SLOT_DP.dp)
                .onSizeChanged { editSlotPx = it.height }
                .onGloballyPositioned { editSlotCoordinates = it }
                .pointerInput(Unit) {
                    // The empty slot belongs to the window, not the panel: a tap there closes
                    // it like any tap outside the card. A tap on the setup dots switches instead.
                    detectTapGestures(
                        onLongPress = { at ->
                            if (editing || lookStripOpen || !showing) return@detectTapGestures
                            // A long-press on a dot asks to delete that setup.
                            val id = setupDotAt(at)
                            if (id != null) {
                                panelView?.panelTapHaptic(tapHapticPercent)
                                dotDeleteAsk = id
                                mainHandler.removeCallbacks(endDotDeleteAsk)
                                mainHandler.postDelayed(endDotDeleteAsk, DOT_DELETE_ASK_MILLIS)
                            }
                        },
                        onTap = { at ->
                            if (editing || lookStripOpen || !showing) return@detectTapGestures
                            val asking = dotDeleteAsk
                            if (asking != null) {
                                dotDeleteAsk = null
                                if (dotDeleteArea?.inflate(4f)?.contains(at) == true) {
                                    panelView?.panelTapHaptic(tapHapticPercent)
                                    deleteSetup(asking)
                                }
                                return@detectTapGestures
                            }
                            val dot = setupDotAt(at)
                            if (dot != null) switchSetupFromDots(dot) else dismissAnimated()
                        },
                    )
                }
                .slideAlongDots(
                    areas = setupDotAreas,
                    enabled = { !editing && !lookStripOpen && showing && dotDeleteAsk == null && setups.size >= 2 },
                    order = { setups.map { it.id } },
                    active = { activeSetup },
                    onStep = { switchSetupFromDots(it) },
                )
                .graphicsLayer {
                    alpha = ((reveal() - EDIT_BAR_FADE_FROM) / (1f - EDIT_BAR_FADE_FROM)).coerceIn(0f, 1f)
                },
            contentAlignment = Alignment.TopCenter,
        ) {
            // Each opening starts the bar as it should be, never replaying the last close's fold.
            key(openCount) {
                val barState = remember { MutableTransitionState(editing || lookStripOpen) }
                barState.targetState = editing || lookStripOpen
                AnimatedVisibility(
                    visibleState = barState,
                    enter = expandVertically(
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(tween(160)),
                    exit = shrinkVertically(tween(180), shrinkTowards = Alignment.Top) + fadeOut(tween(120)),
                ) {
                    if (lookStripOpen) LookStrip() else EditBarContent()
                }
            }
            if (!editing && !lookStripOpen && setups.size >= 2) {
                val asking = dotDeleteAsk?.let { id -> setups.firstOrNull { it.id == id } }
                if (asking != null) {
                    DotDeleteAsk(asking.name, slot = { editSlotCoordinates }, onArea = { dotDeleteArea = it })
                } else {
                    PanelSetupDots()
                }
            }
        }
    }

    // Where each setup dot's touch area is in the slot, for the slot's own tap handler.
    private val setupDotAreas = HashMap<Long, Rect>()
    private var editSlotCoordinates: androidx.compose.ui.layout.LayoutCoordinates? = null
    private var dotStyle by mutableStateOf(SetupDotStyle.FROSTED)
    // A long-press on a dot: the setup asked about, and where its Delete chip is.
    private var dotDeleteAsk by mutableStateOf<Long?>(null)
    private var dotDeleteArea: Rect? = null
    private val endDotDeleteAsk = Runnable { dotDeleteAsk = null }

    /** The setup dots under the card ([SetupDots], shared with Quick Apps): two setups or more. */
    @Composable
    private fun PanelSetupDots() {
        val fallback = MaterialTheme.colorScheme.primary
        SetupDots(
            style = dotStyle,
            items = remember(setups, fallback) { dotItems(setups, fallback) },
            active = activeSetup,
            slot = { editSlotCoordinates },
            areas = setupDotAreas,
        )
    }

    private fun setupDotAt(at: Offset): Long? {
        if (setups.size < 2) return null
        return setupDotAreas.entries.firstOrNull { (id, box) -> setups.any { it.id == id } && box.inflate(4f).contains(at) }?.key
    }

    private fun switchSetupFromDots(id: Long) {
        if (id == activeSetup) return
        panelView?.panelTapHaptic(tapHapticPercent)
        switchSetup(id)
        setups.firstOrNull { it.id == id }?.let { showCardNote(it.name) }
    }

    @Composable
    private fun EditBarContent() {
        val colors = MaterialTheme.colorScheme
        val shape = RoundedCornerShape(22.dp)
        val hidden = orderedSmallQuickControls.filter { item ->
            item !in enabledQuickControls && (item != QuickControlItem.FLASHLIGHT || torch.available)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 5.dp, end = 5.dp, bottom = 5.dp)
                .height(EDIT_BAR_HEIGHT_DP.dp)
                .panelGlass(shape, alpha = 0.97f)
                .border(1.dp, colors.primary.copy(alpha = 0.34f), shape)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (openedFromLeft) EditDoneButton()
            Row(
                modifier = Modifier
                    .weight(1f)
                    // The row scrolls under the buttons beside it: its ends fade out, so a control
                    // cut in half never stands against Look (it read as a stray "C").
                    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        val fade = EDIT_ROW_FADE_DP.dp.toPx().coerceAtMost(size.width / 3f)
                        drawRect(
                            Brush.horizontalGradient(
                                0f to Color.Transparent, fade / size.width to Color.Black,
                                1f - fade / size.width to Color.Black, 1f to Color.Transparent,
                            ),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                        )
                    }
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hidden.isEmpty()) {
                    Text(
                        "Drag to move · − hides",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp),
                        maxLines = 1,
                    )
                } else {
                    hidden.forEach { HiddenControlChip(it) }
                }
            }
            if (editHistory.isNotEmpty()) {
                TextButton(onClick = ::undoEdit, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Undo") }
            }
            EditLookButton()
            if (!openedFromLeft) EditDoneButton()
        }
    }

    /** A hidden control in the edit bar; tapping it puts it back on the panel. */
    @Composable
    private fun HiddenControlChip(item: QuickControlItem) {
        val colors = MaterialTheme.colorScheme
        val view = LocalView.current
        Box(
            modifier = Modifier
                .size(42.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    view.panelTapHaptic(tapHapticPercent)
                    setControlShown(item, shown = true)
                }
                .semantics { contentDescription = "Show ${item.displayName}" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceVariant.copy(alpha = 0.55f))
                    .border(1.dp, colors.onSurface.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    quickControlIcon(item),
                    contentDescription = null,
                    tint = colors.onSurfaceVariant.copy(alpha = 0.75f),
                    modifier = Modifier.size(19.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(15.dp)
                    .clip(CircleShape)
                    .background(colors.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(12.dp))
            }
        }
    }

    /** Look in the edit bar: opens the look strip. Shaped as Done is, so the two read as a pair. */
    @Composable
    private fun EditLookButton() {
        val colors = MaterialTheme.colorScheme
        val view = LocalView.current
        Column(
            modifier = Modifier
                .width(64.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(18.dp))
                .background(colors.onSurface.copy(alpha = 0.08f))
                .clickable {
                    view.panelTapHaptic(tapHapticPercent)
                    openLookStrip()
                }
                .semantics(mergeDescendants = true) { contentDescription = "Change the look and switch setups" },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            QuickGlyphIcon(QuickGlyph.LOOK, tint = colors.primary, contrast = colors.onPrimary, modifier = Modifier.size(22.dp))
            Text("Look", style = MaterialTheme.typography.labelSmall, color = colors.onSurface, maxLines = 1)
        }
    }

    @Composable
    private fun EditDoneButton() {
        val colors = MaterialTheme.colorScheme
        val view = LocalView.current
        Column(
            modifier = Modifier
                .width(64.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(18.dp))
                .background(colors.primaryContainer.copy(alpha = 0.78f))
                .clickable {
                    view.panelTapHaptic(tapHapticPercent)
                    finishEditing()
                }
                .semantics(mergeDescendants = true) { contentDescription = "Finish editing" },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            QuickGlyphIcon(QuickGlyph.DONE, tint = colors.primary, contrast = colors.onPrimary, modifier = Modifier.size(22.dp))
            Text("Done", style = MaterialTheme.typography.labelSmall, color = colors.onPrimaryContainer, maxLines = 1)
        }
    }

    private enum class LookStripTab(val label: String, val craftedOnly: Boolean = false) {
        SAVED("Saved"), LAYOUT("Layout"), LOOK("Look"), COLOUR("Colour style", craftedOnly = true), BORDER("Border"),
        LEVELS("Levels", craftedOnly = true), MEDIA("Media", craftedOnly = true), BACKGROUND("Background"), DOTS("Dots"),
        RINGER("Ringer"),
    }

    /** Why a tab does nothing on the look worn now, in one line (two at most). */
    private fun craftedOnlyNote(): String {
        val stored = GestureControlPreferences.preferences(context)
            .getString(QuickControlMaterialPreference.KEY, QuickControlMaterialPreference.NONE) ?: QuickControlMaterialPreference.NONE
        val name = lookName(stored)
        return "Not on $name: it uses your panel colour. Pick a crafted look for these."
    }

    /**
     * The look strip, below the card while editing (Look in the edit bar): the saved setups and
     * every layout, look, colour style, border and background ([LookStripPanel], shared with
     * Quick Apps). A tap applies it to the open panel at once; Done keeps it in the setup that is
     * active, Save as new adds a setup, Undo goes back to how the panel was when the strip opened.
     */
    @Composable
    private fun LookStrip() {
        val colors = MaterialTheme.colorScheme
        val view = LocalView.current
        val shape = RoundedCornerShape(22.dp)
        // Read so every pick, switch or delete shows at once.
        val version = lookStripVersion
        val choices = remember(lookStripTab, version, setups, activeSetup, deleteAsk, panelLayout, dotStyle) { lookChoices(lookStripTab) }
        val changed = remember(version, activeSetup) { lookStripChanged() }
        val modified = remember(version, activeSetup) { QuickControlSetups.isModified(GestureControlPreferences.preferences(context)) }
        val slab = backdrop.craft == null
        LookStripPanel(
            tabs = LookStripTab.entries.map { LookTab(it.name, it.label, dimmed = slab && it.craftedOnly) },
            selected = lookStripTab.name,
            onTab = { id ->
                deleteAsk = null
                lookStripTab = LookStripTab.valueOf(id)
            },
            choices = choices,
            note = if (slab && lookStripTab.craftedOnly) craftedOnlyNote() else null,
            canUndo = changed,
            canSave = setups.size < QuickControlSetups.MAX,
            fullLabel = "${QuickControlSetups.MAX} of ${QuickControlSetups.MAX}",
            doneOnLeft = openedFromLeft,
            onUndo = ::undoLookStrip,
            onSave = ::saveNewSetup,
            onDone = ::closeLookStrip,
            onUpdate = if (modified) ::updateSetup else null,
            haptic = { view.panelTapHaptic(tapHapticPercent) },
            height = (LOOK_STRIP_SLOT_DP - 5).dp,
            surface = Modifier.panelGlass(shape, alpha = 0.97f).border(1.dp, colors.primary.copy(alpha = 0.34f), shape),
        )
    }

    private fun lookChoices(tab: LookStripTab): List<LookChoice> {
        val preferences = GestureControlPreferences.preferences(context)
        val modified = QuickControlSetups.isModified(preferences)
        return when (tab) {
            LookStripTab.SAVED -> setups.map { setup ->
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
            LookStripTab.LAYOUT -> QuickControlLayout.entries.map { layout ->
                LookChoice("layout-${layout.preferenceValue}", layout.displayName, layout == panelLayout, onPick = {
                    preferences.edit { putString(GestureControlPreferences.KEY_QUICK_CONTROL_LAYOUT, layout.preferenceValue) }
                    onLookPicked(layoutChanged = true)
                })
            }
            LookStripTab.LOOK -> {
                val stored = preferences.getString(QuickControlMaterialPreference.KEY, QuickControlMaterialPreference.NONE)
                    ?: QuickControlMaterialPreference.NONE
                val known = (QuickAppsInterior.entries.filter { it.material?.wornByQuickControls == true }.map { it.storageValue } +
                    QuickControlCraft.entries.map { it.storageValue }).toSet()
                val chosen = stored.takeIf { it in known } ?: QuickControlMaterialPreference.NONE
                // A look picked here starts as it was made (2026-10-26, Rohit: "if I add new then it's
                // fresh as it was intended"): no border, level or media background, and the background
                // Quick Apps has. Its own dials keep what he set for it; Undo brings the old mix back.
                // The colour style stays (2026-10-31, his pick "Keep the colour style across looks":
                // he switches looks often, and a style is made to sit on any crafted look).
                fun pick(value: String) = LookChoice("look-$value", lookName(value), value == chosen, onPick = {
                    preferences.edit {
                        putString(QuickControlMaterialPreference.KEY, value)
                        if (value != chosen) {
                            remove(QuickControlBorderPreference.KEY)
                            remove(QuickControlLevelBackdropPreference.KEY)
                            remove(QuickControlMediaBackdropPreference.KEY)
                            remove(RingerPillStyle.KEY_HERE)
                        }
                    }
                    if (value != chosen) QuickAppsLookPreferences.clearQuickControlsBackdrop(preferences)
                    onLookPicked(layoutChanged = false)
                })
                listOf(pick(QuickControlMaterialPreference.NONE)) +
                    QuickAppsInterior.entries.filter { it.material?.wornByQuickControls == true }.map { pick(it.storageValue) } +
                    QuickControlCraft.entries.map { pick(it.storageValue) }
            }
            LookStripTab.COLOUR -> {
                val chosen = QuickControlColourStylePreference.readStyle(preferences)
                QuickControlColourStyle.entries.map { style ->
                    LookChoice("colour-${style.storageValue}", style.displayName, style == chosen, onPick = {
                        QuickControlColourStylePreference.chooseStyle(preferences, style)
                        onLookPicked(layoutChanged = false)
                    })
                }
            }
            LookStripTab.LEVELS -> {
                val chosen = QuickControlLevelBackdropPreference.readBackdrop(preferences)
                QuickControlLevelBackdrop.entries.map { backdrop ->
                    LookChoice("levels-${backdrop.storageValue}", backdrop.displayName, backdrop == chosen, onPick = {
                        preferences.edit { putString(QuickControlLevelBackdropPreference.KEY, backdrop.storageValue) }
                        onLookPicked(layoutChanged = false)
                    })
                }
            }
            LookStripTab.MEDIA -> {
                val chosen = QuickControlMediaBackdropPreference.readBackdrop(preferences)
                QuickControlMediaBackdrop.entries.map { backdrop ->
                    LookChoice("media-${backdrop.storageValue}", backdrop.displayName, backdrop == chosen, onPick = {
                        preferences.edit { putString(QuickControlMediaBackdropPreference.KEY, backdrop.storageValue) }
                        onLookPicked(layoutChanged = false)
                    })
                }
            }
            LookStripTab.BACKGROUND -> {
                val now = QuickAppsLookPreferences.quickControlsBackdrop(preferences)
                fun pick(chosen: QuickAppsBackdrop, style: DimStyle?) {
                    QuickAppsLookPreferences.saveQuickControlsBackdrop(preferences, chosen, style)
                    onLookPicked(layoutChanged = false)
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
            LookStripTab.DOTS -> {
                // The dots under the card, this panel's own; not part of a setup.
                val items = dotItems(setups, backdrop.craftInk.accent ?: Color(0xFF8A7CFF))
                    .let { if (it.size >= 2) it else it + DotItem(-1, "Next", Color(0xFF7FD3FF), Color(0xFF1E2A3C)) }
                SetupDotStyle.entries.map { style ->
                    LookChoice(
                        "dots-${style.storageValue}", style.displayName, style == dotStyle,
                        onPick = {
                            SetupDotStyle.choose(preferences, SetupDotStyle.QUICK_CONTROLS, style)
                            dotStyle = style
                            lookStripVersion++
                        },
                        preview = { DotStylePreview(style, items, activeSetup) },
                    )
                }
            }
            LookStripTab.RINGER -> {
                // This look's own Ringer pill style, kept in its setup; the first choice follows Settings.
                val settings = GestureControlPreferences.read(context)
                val chosen = settings.quickControlRingerStyleHere
                listOf<RingerPillStyle?>(null).plus(RingerPillStyle.entries).map { style ->
                    LookChoice(
                        "ringer-${style?.storageValue ?: "settings"}",
                        style?.displayName ?: "As in Settings · ${settings.quickControlRingerStyle.displayName}",
                        style == chosen,
                        onPick = {
                            preferences.edit {
                                if (style == null) remove(RingerPillStyle.KEY_HERE) else putString(RingerPillStyle.KEY_HERE, style.storageValue)
                            }
                            onLookPicked(layoutChanged = false)
                        },
                    )
                }
            }
            LookStripTab.BORDER -> {
                val chosen = QuickControlBorderPreference.read(preferences)
                listOf<QuickControlBorder?>(null).plus(QuickControlBorder.entries).map { border ->
                    LookChoice("border-${border?.storageValue ?: "none"}", border?.displayName ?: "None", border == chosen, onPick = {
                        preferences.edit { putString(QuickControlBorderPreference.KEY, border?.storageValue ?: QuickControlBorderPreference.NONE) }
                        onLookPicked(layoutChanged = false)
                    })
                }
            }
        }
    }

    private fun lookName(stored: String): String =
        QuickControlCraft.fromStorage(stored)?.displayName
            ?: QuickAppsInterior.entries.firstOrNull { it.storageValue == stored && it.material != null }?.displayName
            ?: "Your glass"

    private fun openLookStrip() {
        val preferences = GestureControlPreferences.preferences(context)
        refreshSetups()
        lookStripStart = activeSetup to QuickControlSetups.snapshot(preferences)
        lookStripTab = LookStripTab.SAVED
        deleteAsk = null
        // The panel shows as it is while the strip is open: no hide badges, and a crafted look
        // draws its controls (in drag-editing they draw their plain selves, so they can be moved).
        editing = false
        dragItem = null
        editHistory.clear()
        lookStripOpen = true
        // The taller slot may not fit below the card: the placement that has tracked the panel
        // since it opened nudges it back on screen, and the body follows the window.
        backdrop.followWindow()
        Log.i(SETUPS_TAG, "Look strip open: ${setups.size} setups, active ${setups.firstOrNull { it.id == activeSetup }?.name}")
    }

    /** Done: the panel keeps what it wears; a saved setup changes only on Update or Save as new. */
    private fun closeLookStrip() {
        refreshSetups()
        Log.i(SETUPS_TAG, "Look strip done: active ${setups.firstOrNull { it.id == activeSetup }?.name}")
        finishEditing()
    }

    private fun switchSetup(id: Long) {
        deleteAsk = null
        if (id == activeSetup) return
        if (!QuickControlSetups.wear(GestureControlPreferences.preferences(context), id)) return
        refreshSetups()
        Log.i(SETUPS_TAG, "Switched to ${setups.firstOrNull { it.id == id }?.name}")
        onLookPicked(layoutChanged = true)
    }

    /** Update: what the panel wears now goes into the setup it is on. */
    private fun updateSetup() {
        deleteAsk = null
        val preferences = GestureControlPreferences.preferences(context)
        QuickControlSetups.updateActive(preferences)
        refreshSetups()
        lookStripStart = activeSetup to QuickControlSetups.snapshot(preferences)
        lookStripVersion++
        scheduleSwatch()
        val name = setups.firstOrNull { it.id == activeSetup }?.name
        Log.i(SETUPS_TAG, "Updated $name")
        showCardNote("Updated $name")
    }

    private fun saveNewSetup() {
        deleteAsk = null
        val setup = QuickControlSetups.saveNew(GestureControlPreferences.preferences(context))
        if (setup == null) {
            showCardNote("At most ${QuickControlSetups.MAX} setups")
            return
        }
        refreshSetups()
        scheduleSwatch()
        lookStripTab = LookStripTab.SAVED
        lookStripStart = setup.id to setup.values
        lookStripVersion++
        Log.i(SETUPS_TAG, "Saved as new: ${setup.name}")
        showCardNote("Saved as ${setup.name}")
    }

    private fun deleteSetup(id: Long) {
        val name = setups.firstOrNull { it.id == id }?.name
        deleteAsk = null
        val preferences = GestureControlPreferences.preferences(context)
        if (setups.size <= 1 || setups.none { it.id == id }) return
        val lookChanged = QuickControlSetups.delete(preferences, id)
        refreshSetups()
        if (lookChanged) onLookPicked(layoutChanged = true)
        // Undo never brings back a setup that is gone: it starts again from here.
        if (lookStripStart?.first == id) lookStripStart = activeSetup to QuickControlSetups.snapshot(preferences)
        lookStripVersion++
        Log.i(SETUPS_TAG, "Deleted $name")
    }

    private fun undoLookStrip() {
        val (id, values) = lookStripStart ?: return
        val preferences = GestureControlPreferences.preferences(context)
        QuickControlSetups.restore(preferences, values)
        preferences.edit { putLong(QuickControlSetups.KEY_ACTIVE, id) }
        refreshSetups()
        Log.i(SETUPS_TAG, "Undo in the look strip")
        onLookPicked(layoutChanged = true)
    }

    private fun lookStripChanged(): Boolean {
        val (id, values) = lookStripStart ?: return false
        return id != activeSetup || values != QuickControlSetups.snapshot(GestureControlPreferences.preferences(context))
    }

    private fun refreshSetups() {
        val preferences = GestureControlPreferences.preferences(context)
        setups = QuickControlSetups.ensure(preferences)
        activeSetup = QuickControlSetups.active(preferences)
    }

    private fun onLookPicked(layoutChanged: Boolean) {
        deleteAsk = null
        lookStripVersion++
        restyleLive(layoutChanged)
        scheduleSwatch()
    }

    private val swatchExecutor by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "GestureSetupSwatch").apply { isDaemon = true } }
    }
    private val readSwatch = Runnable { readActiveSwatch() }

    /** The active setup's colours are read off the screen once its look has drawn. */
    private fun scheduleSwatch(delayMillis: Long = SWATCH_DELAY_MILLIS) {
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
        PanelSwatch.read(listOfNotNull(backdrop.scrim, panel), rect, swatchExecutor) { lit, body ->
            mainHandler.post {
                if (id != activeSetup) return@post
                if (!QuickControlSetups.noteSwatch(GestureControlPreferences.preferences(context), id, lit, body)) return@post
                refreshSetups()
                Log.i(SETUPS_TAG, "Colours of ${setups.firstOrNull { it.id == id }?.name}: lit #%06X, body #%06X".format(lit and 0xFFFFFF, body and 0xFFFFFF))
            }
        }
    }

    /**
     * Wears what is stored now while the panel stays open, the way an opening reads it: layout,
     * look, colour style, border, backgrounds. A new layout also takes its own width and is
     * centred on the thumb again, as a fresh opening would place it.
     */
    private fun restyleLive(layoutChanged: Boolean) {
        val panel = panelView ?: return
        applyLayoutSettings(GestureControlPreferences.read(context))
        backdrop.restyle(
            fromRight = !openedFromLeft,
            backdrop = QuickAppsLookPreferences.quickControlsBackdrop(GestureControlPreferences.preferences(context)),
        )
        syncMaterialSections()
        (panel.layoutParams as? WindowManager.LayoutParams)?.let { params ->
            val width = panelParams().width
            if (params.width != width) {
                params.width = width
                runCatching { windowManager.updateViewLayout(panel, params) }
            }
        }
        if (layoutChanged) recentrePanel()
        val preferences = GestureControlPreferences.preferences(context)
        Log.i(
            SETUPS_TAG,
            "Applied: layout ${panelLayout.preferenceValue}, look ${preferences.getString(QuickControlMaterialPreference.KEY, QuickControlMaterialPreference.NONE)}, " +
                "colour ${QuickControlColourStylePreference.readStyle(preferences).storageValue}, border ${QuickControlBorderPreference.read(preferences)?.storageValue ?: "none"}",
        )
    }

    /**
     * Centres the card on the thumb again once the window has its new height: now, and again
     * when the window server has resized it (a frame or a few later).
     */
    private fun recentrePanel() {
        val panel = panelView ?: return
        // Once, after the panel has laid out at its new size: centring on a height the window
        // has not taken yet put it in the wrong place, and two placements raced each other.
        val listener = object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                v.removeOnLayoutChangeListener(this)
                if (showing) placement.track(v)
                backdrop.followWindow()
            }
        }
        panel.addOnLayoutChangeListener(listener)
        panel.requestLayout()
        backdrop.followWindow()
    }

    /** Long-pressing an empty spot on the card (not a control) starts editing. */
    @Composable
    private fun Modifier.longPressToEdit(): Modifier {
        val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
        val view = LocalView.current
        return this
            .onGloballyPositioned { coordinates[0] = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (editing || motion.exiting || detailOpen()) return@awaitEachGesture
                    val windowPoint = coordinates[0]
                        ?.takeIf { it.isAttached }
                        ?.localToWindow(down.position)
                        ?: return@awaitEachGesture
                    if (interactiveBounds.values.any { it.contains(windowPoint) }) return@awaitEachGesture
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
                        view.longPressHaptic()
                        startEditing()
                    }
                }
            }
    }

    /** Records where a control sits, so a long-press there is never taken as an empty spot. */
    @Composable
    private fun Modifier.interactive(key: String): Modifier {
        DisposableEffect(key) { onDispose { interactiveBounds.remove(key) } }
        return onGloballyPositioned { interactiveBounds[key] = it.boundsInWindow() }
    }

    /** Unfolding device and torch cards, and the permission and Shiiki notes. */
    @Composable
    private fun ColumnScope.PanelExtras(compactPhoneLayout: Boolean) {
        if (enabledQuickControls.isEmpty()) {
            Text(
                "No controls selected. Choose modules in Gesture Control settings.",
                modifier = Modifier.padding(8.dp),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
        }
        val needsWriteAccess = !canWriteSettings && enabledQuickControls.any {
            it == QuickControlItem.BRIGHTNESS ||
                it == QuickControlItem.ROTATION ||
                it == QuickControlItem.UPSIDE_DOWN ||
                it == QuickControlItem.ADAPTIVE_BRIGHTNESS
        }
        // An open-frame material has no plate behind auxiliary permission labels.
        val permissionColours = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            containerColor = if (backdrop.craft == QuickControlCraft.SUSPENSION) Color(0xFF29434E) else Color.Unspecified,
            contentColor = if (backdrop.craft == QuickControlCraft.SUSPENSION) Color.White else Color.Unspecified,
        )
        if (needsWriteAccess) {
            OutlinedButton(onClick = ::openWriteSettingsAccess, colors = permissionColours) {
                Text("Allow brightness + rotation")
            }
        }
        val needsShiiki = enabledQuickControls.any {
            it == QuickControlItem.WIFI ||
                it == QuickControlItem.BLUETOOTH ||
                it == QuickControlItem.HOTSPOT ||
                it == QuickControlItem.RINGER || it == QuickControlItem.DND ||
                it == QuickControlItem.BATTERY_SAVER
        }
        // Shiiki's state no longer takes a line of its own (it grew and shrank the card); a
        // failure shows as a short note over the card's edge, and a toggle shimmers while it works.
        if (needsShiiki && shizukuRunning && !shizukuPermissionGranted) {
            OutlinedButton(onClick = ::requestShizukuPermission, colors = permissionColours) {
                Text("Allow Shiiki controls")
            }
        }
    }

    /**
     * While the Watch tile's relay runs: where the Mac connects (tap copies) and, smaller, the
     * watch's own address on the hotspot or Wi-Fi.
     */
    @Composable
    private fun WatchEndpointRow(address: String, target: String?, refused: Boolean, pairCommand: String?) {
        val craftInk = LocalCraftInk.current.takeIf { LocalCraftSurface.current != null && it.weight > 0f }
        val ink = craftInk?.let { it.off.copy(alpha = it.strong(0.8f)) } ?: MaterialTheme.colorScheme.onSurfaceVariant
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .panelSection(PILL_SECTION)
                .clickable {
                    if (pairCommand != null) {
                        copyWatchAddress(pairCommand)
                        showCardNote("Copied the pair command")
                    } else if (refused) {
                        openPairingOnWatch()
                    } else {
                        copyWatchAddress(address)
                        showCardNote("Copied $address")
                    }
                }
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .semantics {
                    contentDescription = if (pairCommand != null) {
                        "Watch pairing ready: $pairCommand. Tap to copy"
                    } else if (refused) {
                        "${WatchTrust.TITLE}. Tap to open pairing on the watch"
                    } else {
                        "Watch debugging at $address. Tap to copy"
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Watch, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
            Column(Modifier.weight(1f)) {
                Text("Watch · $address", style = MaterialTheme.typography.bodySmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (pairCommand != null) {
                    // Ready to paste on the Mac (or to an agent): the code is in it when the watch's reader sent it.
                    Text(pairCommand, fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.primary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                } else if (refused) {
                    // The relay saw the watch turn the Mac away: say so here, not only in the notification.
                    Text("Watch no longer trusts the Mac: pair again", fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else if (target != null) {
                    // One line, never wrapped: wrapped at a space, only "on the watch" showed beside the copy mark.
                    Text("watch $target", fontSize = 10.sp, lineHeight = 12.sp, color = ink.copy(alpha = ink.alpha * 0.7f), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
            // The same copy mark as the ADB row: the whole row copies, this shows that it does.
            // While the watch refuses the Mac the row opens pairing instead: a link mark.
            val mark = if (refused && pairCommand == null) Icons.Rounded.Link else Icons.Rounded.ContentCopy
            if (craftInk != null) {
                CraftIcon(mark, tint = ink, modifier = Modifier.size(15.dp))
            } else {
                Icon(mark, contentDescription = null, tint = ink, modifier = Modifier.size(15.dp))
            }
        }
    }

    @Composable
    private fun AdbEndpointRow() {
        val port = wirelessAdbPort
        val endpoint = adbHostAddress?.let { address ->
            port?.takeIf(::isValidTcpPort)?.let { "$address:$it" }
        }
        val label = when {
            endpoint != null -> "ADB · $endpoint"
            port?.let(::isValidTcpPort) == true -> "ADB · address unavailable"
            port != null -> "ADB · Wireless debugging off"
            !shizukuRunning -> "ADB · Shiiki is off"
            !shizukuPermissionGranted -> "ADB · Shiiki permission needed"
            else -> "ADB · Checking…"
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .panelSection(PILL_SECTION)
                .clickable(enabled = endpoint != null) { copyAdbEndpoint(endpoint!!) }
                .padding(start = 12.dp, end = if (showRefreshRateButton) 4.dp else 12.dp, top = if (showRefreshRateButton) 3.dp else 6.dp, bottom = if (showRefreshRateButton) 3.dp else 6.dp)
                .semantics {
                    contentDescription = if (endpoint != null) {
                        "$label. Tap to copy"
                    } else {
                        label
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.DeveloperMode,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(17.dp),
            )
            // On a crafted look the row lies on the look's own plate, bright in places (2.4 to 1
            // on his Dusk): it is written in the look's ink, at its Writing weight.
            val craftInk = LocalCraftInk.current.takeIf { LocalCraftSurface.current != null && it.weight > 0f }
            val rowInk = craftInk?.let { it.off.copy(alpha = it.strong(0.8f)) } ?: MaterialTheme.colorScheme.onSurfaceVariant
            val rowStyle = MaterialTheme.typography.bodySmall
            // Shrinks a little to fit a narrow panel (Tall cut it to "100.64.0.10:…") before it is cut.
            androidx.compose.foundation.text.BasicText(
                text = label,
                modifier = Modifier.weight(1f),
                style = rowStyle.let { style ->
                    // Its weight stays: heavier, the address no longer fitted the row on the Pixel.
                    if (craftInk == null) style else style.copy(
                        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 1f), blurRadius = 3f),
                    )
                }.copy(color = rowInk),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(
                    minFontSize = rowStyle.fontSize * 0.8f,
                    maxFontSize = rowStyle.fontSize,
                    stepSize = 0.25.sp,
                ),
            )
            if (endpoint != null) {
                if (craftInk != null) {
                    CraftIcon(Icons.Rounded.ContentCopy, tint = rowInk, modifier = Modifier.size(15.dp))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = rowInk,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            if (showRefreshRateButton) {
                RefreshRateGaugeButton(
                    on = refreshRateShown,
                    onClick = {
                        panelView?.panelTapHaptic(tapHapticPercent)
                        toggleRefreshRateOverlay()
                    },
                    modifier = Modifier.interactive("refresh-rate"),
                )
            }
        }
    }

    @Composable
    private fun QuickControlButton(
        item: QuickControlItem,
        compactPhoneLayout: Boolean,
        big: Boolean = false,
        named: Boolean = look.names,
        discSize: Dp? = null,
    ) {
        val colors = MaterialTheme.colorScheme
        when (item) {
            QuickControlItem.DND -> GlassIconButton(
                icon = Icons.Rounded.DoNotDisturbOn,
                label = "Do Not Disturb",
                active = dndEnabled,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                switchedOn = dndEnabled,
                pending = PrivilegedToggle.DND in pendingToggles,
                onClick = { requestPrivilegedToggle(PrivilegedToggle.DND) },
            )
            QuickControlItem.RINGER -> {
                val (icon, label, color) = when (shownRingerMode) {
                    AudioManager.RINGER_MODE_VIBRATE -> Triple(
                        Icons.Rounded.Vibration,
                        "Vibrate · tap for silent",
                        colors.secondary,
                    )
                    AudioManager.RINGER_MODE_SILENT -> Triple(
                        Icons.AutoMirrored.Rounded.VolumeOff,
                        "Silent · tap for sound",
                        colors.outline,
                    )
                    else -> Triple(
                        Icons.AutoMirrored.Rounded.VolumeUp,
                        "Sound · tap for vibrate",
                        colors.primary,
                    )
                }
                val ringerSlides = ringerStyle == RingerPillStyle.SLIDE || ringerStyle == RingerPillStyle.KNOB
                GlassIconButton(
                    icon,
                    label,
                    active = true,
                    activeColor = color,
                    compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                    onLongClick = {
                        val open = !showRingerList
                        closeDetails()
                        showRingerList = open
                    },
                    onLongClickLabel = "Choose sound, vibrate or silent",
                    slideStops = if (ringerSlides) RINGER_MODES.map { it.second } else emptyList(),
                    slideAt = ringerStop(),
                    onSlide = if (ringerSlides) { stop -> chooseRingerMode(RINGER_MODES[stop].first) } else null,
                    slideKnob = ringerStyle == RingerPillStyle.KNOB,
                    stateSlot = if (ringerStyle == RingerPillStyle.WORDS && !editing) {
                        { ink -> RingerWords(ringerStop(), ink) { stop -> panelView?.panelTapHaptic(tapHapticPercent); chooseRingerMode(RINGER_MODES[stop].first) } }
                    } else null,
                    onClick = ::cycleRingerMode,
                )
            }
            QuickControlItem.WIFI -> GlassIconButton(
                Icons.Rounded.Wifi,
                "Wi-Fi",
                wifiEnabled,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                onLongClick = ::showWifiList,
                onWordsClick = ::showWifiList,
                onLongClickLabel = "Show Wi-Fi networks",
                switchedOn = wifiEnabled,
                pending = PrivilegedToggle.WIFI in pendingToggles,
                stateOverride = wifiState(),
            ) { requestPrivilegedToggle(PrivilegedToggle.WIFI) }
            QuickControlItem.BLUETOOTH -> GlassIconButton(
                Icons.Rounded.Bluetooth,
                "Bluetooth",
                bluetoothEnabled,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                onLongClick = { showBtDeviceList() },
                onWordsClick = { showBtDeviceList() },
                onLongClickLabel = "Show Bluetooth devices",
                switchedOn = bluetoothEnabled,
                pending = PrivilegedToggle.BLUETOOTH in pendingToggles,
                stateOverride = bluetoothState(),
            ) { requestPrivilegedToggle(PrivilegedToggle.BLUETOOTH) }
            QuickControlItem.HOTSPOT -> GlassIconButton(
                Icons.Rounded.WifiTethering,
                "Mobile hotspot",
                hotspotEnabled,
                activeColor = colors.secondary,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                switchedOn = hotspotEnabled,
                pending = PrivilegedToggle.HOTSPOT in pendingToggles,
            ) { requestPrivilegedToggle(PrivilegedToggle.HOTSPOT) }
            QuickControlItem.ROTATION -> GlassIconButton(
                Icons.Rounded.ScreenRotation,
                "Auto-rotate",
                rotationEnabled,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                switchedOn = rotationEnabled,
                onClick = ::toggleRotation,
            )
            QuickControlItem.UPSIDE_DOWN -> {
                val working = upsideDownOn && rotationEnabled
                GlassIconButton(
                    Icons.Rounded.SwapVert,
                    "Upside down ${if (working) "on" else "off"}",
                    working,
                    compactPhoneLayout = compactPhoneLayout,
                    item = item,
                    big = big,
                    named = named,
                    discSize = discSize,
                    switchedOn = working,
                    onClick = { toggleUpsideDown(!working) },
                )
            }
            QuickControlItem.SCREENSHOT -> GlassIconButton(
                Icons.Rounded.Screenshot,
                "Screenshot",
                // A plain button, not a switch: only Classic paints it like one that's on.
                active = look.tiles == QuickControlTileStyle.CLASSIC,
                activeColor = colors.primary,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                onClick = ::takeScreenshot,
            )
            QuickControlItem.DOCK_LOOKS -> GlassIconButton(
                Icons.Rounded.Wallpaper,
                "Dock looks",
                // A plain button, not a switch, as Screenshot is.
                active = look.tiles == QuickControlTileStyle.CLASSIC,
                activeColor = colors.secondary,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                onClick = ::openDockLooks,
            )
            QuickControlItem.KEYBOARD_LOOKS -> GlassIconButton(
                Icons.Rounded.Keyboard,
                "Keyboard looks",
                // A plain button, not a switch, as Screenshot is.
                active = look.tiles == QuickControlTileStyle.CLASSIC,
                activeColor = colors.secondary,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                onClick = ::openKeyboardLooks,
            )
            QuickControlItem.PILL_LOOKS -> GlassIconButton(
                Icons.Rounded.HorizontalRule,
                "Pill looks",
                // A plain button, not a switch, as Screenshot is.
                active = look.tiles == QuickControlTileStyle.CLASSIC,
                activeColor = colors.secondary,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                onClick = ::openPillLooks,
            )
            QuickControlItem.UNLOCK_LOOKS -> GlassIconButton(
                Icons.Rounded.LockOpen,
                "Unlock looks",
                // A plain button, not a switch, as Screenshot is.
                active = look.tiles == QuickControlTileStyle.CLASSIC,
                activeColor = colors.secondary,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                onClick = ::openUnlockLooks,
            )
            QuickControlItem.CAST -> GlassIconButton(
                Icons.Rounded.Cast,
                "Cast",
                active = look.tiles == QuickControlTileStyle.CLASSIC,
                activeColor = colors.tertiary,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                onClick = ::openCastControls,
            )
            QuickControlItem.SCREEN_RECORD -> GlassIconButton(
                if (screenRecording || screenRecordStarting) Icons.Rounded.Stop else Icons.Rounded.Videocam,
                when {
                    screenRecording -> "Stop screen recording"
                    screenRecordStarting -> "Cancel the screen recording that is starting"
                    else -> "Record the screen"
                },
                screenRecording || screenRecordStarting,
                activeColor = Color(ScreenRecordPill.RECORD_RED),
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                switchedOn = screenRecording || screenRecordStarting,
                nameOverride = when {
                    screenRecording -> "Stop"
                    screenRecordStarting -> "Cancel"
                    else -> null
                },
                onLongClick = {
                    val open = !showRecordOptions
                    closeDetails()
                    recordShowTouches = GestureControlPreferences.screenRecordShowTouches(
                        GestureControlPreferences.preferences(context),
                    )
                    showRecordOptions = open
                },
                onLongClickLabel = "Screen recording options",
                onClick = ::toggleScreenRecording,
            )
            QuickControlItem.ADAPTIVE_BRIGHTNESS -> GlassIconButton(
                Icons.Rounded.BrightnessAuto,
                "Adaptive brightness",
                automaticBrightness,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                switchedOn = automaticBrightness,
            ) { updateAutomaticBrightness(!automaticBrightness) }
            QuickControlItem.FLASHLIGHT -> GlassIconButton(
                if (torch.on) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                "Flashlight",
                torch.on,
                activeColor = TorchAmber,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                onLongClick = if (torch.maxStrength > 1) {
                    {
                        val open = !showTorchStrength
                        closeDetails()
                        showTorchStrength = open
                    }
                } else {
                    null
                },
                onLongClickLabel = "Flashlight brightness",
                switchedOn = torch.on,
            ) {
                if (!torch.toggle()) showCardNote("Couldn't switch the flashlight")
            }
            QuickControlItem.BATTERY_SAVER -> GlassIconButton(
                Icons.Rounded.BatterySaver,
                "Battery Saver",
                batterySaverEnabled,
                activeColor = BatterySaverOrange,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                switchedOn = batterySaverEnabled,
                pending = PrivilegedToggle.BATTERY_SAVER in pendingToggles,
            ) { requestPrivilegedToggle(PrivilegedToggle.BATTERY_SAVER) }
            QuickControlItem.VPN -> {
                val vpn = activeVpn
                GlassIconButton(
                    Icons.Rounded.VpnKey,
                    if (vpn != null) "VPN on: ${vpn.label}. Tap to open it" else "VPN off. Tap for VPN settings",
                    active = vpn != null,
                    compactPhoneLayout = compactPhoneLayout,
                    item = item,
                    big = big,
                    named = named,
                    discSize = discSize,
                    switchedOn = vpn != null,
                    appIcon = activeVpnIcon.takeIf { vpn != null },
                    nameOverride = vpn?.label,
                    onClick = ::openVpnOwner,
                )
            }
            QuickControlItem.POINTER -> GlassIconButton(
                Icons.Rounded.TouchApp,
                "Pointer location",
                pointerLocationShown,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                switchedOn = pointerLocationShown,
                pending = PrivilegedToggle.POINTER in pendingToggles,
            ) { requestPrivilegedToggle(PrivilegedToggle.POINTER) }
            QuickControlItem.SCREEN_TIMEOUT -> {
                val long = ScreenTimeout.isLong(screenTimeoutMillis)
                GlassIconButton(
                    if (long) ScreenTimeout.glyph(screenTimeoutMillis) else Icons.Rounded.Timer,
                    "Screen timeout ${ScreenTimeout.label(screenTimeoutMillis)}",
                    long,
                    compactPhoneLayout = compactPhoneLayout,
                    item = item,
                    big = big,
                    named = named,
                    discSize = discSize,
                    onLongClick = {
                        val open = !showTimeoutList
                        closeDetails()
                        showTimeoutList = open
                    },
                    onLongClickLabel = "Choose the screen timeout",
                    switchedOn = long,
                    pending = screenTimeoutWriting,
                    stateOverride = ScreenTimeout.label(screenTimeoutMillis),
                ) {
                    setScreenTimeout(ScreenTimeout.swapTarget(GestureControlPreferences.preferences(context), screenTimeoutMillis))
                }
            }
            QuickControlItem.WATCH_DEBUG -> GlassIconButton(
                Icons.Rounded.Watch,
                watchRelayAddress?.let { "Watch debugging at $it" } ?: "Watch debugging",
                watchRelayAddress != null,
                compactPhoneLayout = compactPhoneLayout,
                item = item,
                big = big,
                named = named,
                discSize = discSize,
                onLongClick = { watchRelayAddress?.let(::copyWatchAddress) ?: startEditing() },
                onLongClickLabel = "Copy the watch's address",
                switchedOn = watchRelayAddress != null,
                pending = watchSearching,
                onClick = ::toggleWatchDebugging,
            )
            QuickControlItem.TAILSCALE, QuickControlItem.ADGUARD -> {
                val app = VpnApp.of(item) ?: return
                val on = activeVpn?.packageName == app.packageName
                val icons = vpnAppIcon(app)
                GlassIconButton(
                    Icons.Rounded.VpnKey,
                    if (on) "${app.label} VPN on. Tap to turn it off" else "${app.label} VPN off. Tap to turn it on",
                    active = on,
                    activeColor = Color(app.tint),
                    compactPhoneLayout = compactPhoneLayout,
                    item = item,
                    big = big,
                    named = named,
                    discSize = discSize,
                    onLongClick = { openVpnApp(app) },
                    onLongClickLabel = "Open ${app.label}",
                    switchedOn = on,
                    pending = switchingVpn == app,
                    appIcon = icons?.let { if (on) it.first else it.second },
                    onClick = { switchVpn(app, !on) },
                )
            }
            QuickControlItem.BRIGHTNESS, QuickControlItem.MEDIA, QuickControlItem.BATTERY -> Unit
        }
    }

    private fun vpnAppIcon(app: VpnApp) = vpnAppIcons.getOrPut(app) {
        runCatching {
            val icon = context.packageManager.getApplicationIcon(app.packageName).toBitmap(VPN_ICON_PX, VPN_ICON_PX)
            icon.asImageBitmap() to VpnSwitch.greyed(icon).asImageBitmap()
        }.getOrNull()
    }

    private fun vpnAppInstalled(app: VpnApp) = vpnAppsInstalled.getOrPut(app) { app.installed(context) }

    /**
     * Asks [app] to turn its VPN on or off; the tile spins until the VPN network shows the
     * change. Turning one on first stops the other properly: Android would drop it anyway, but
     * AdGuard pushed out that way runs its "recovery after revocation" and takes the VPN back
     * about 4 s later (seen on the Pixel, 2026-10-13); stopped on purpose, it stays off.
     */
    private fun switchVpn(app: VpnApp, on: Boolean) {
        val other = VpnApp.entries.firstOrNull { it != app && vpnAppInstalled(it) }
        // Read at the tap, not from the tile's state: the password is asked for only when AdGuard really
        // has to be stopped (its VPN is up), never just because AdGuard is installed.
        val vpnUp = VpnSwitch.vpnUp(context)
        val owner = VpnSwitch.vpnOwner(context)
        val password = VpnSwitch.adGuardPassword(context)
        val needsAdGuard = VpnSwitch.adGuardMustStop(app, on, vpnAppInstalled(VpnApp.ADGUARD), owner)
        Log.i("GestureVpnSwitch", "${app.label} ${if (on) "on" else "off"} tapped: VPN ${if (vpnUp) "up, owner ${owner ?: "unknown"}" else "down"}, AdGuard must stop: $needsAdGuard, password ${if (password == null) "missing" else "set"}")
        if (needsAdGuard && password == null) {
            showCardNote(
                if (app == VpnApp.ADGUARD) "Add AdGuard's Automation password in Settings"
                else "AdGuard's VPN is on: add its Automation password in Settings to switch"
            )
            return
        }
        mainHandler.removeCallbacks(adGuardStartAgain)
        // With a password, AdGuard is still told to stop even when idle (it may be paused and about to
        // recover); without one the command would be ignored, and nothing of AdGuard's is up to stop.
        if (on && other != null && (other != VpnApp.ADGUARD || password != null)) VpnSwitch.send(context, other, on = false)
        if (!VpnSwitch.send(context, app, on)) {
            showCardNote("Couldn't reach ${app.label}")
            return
        }
        // AdGuard drops an automation command that arrives while it is still starting up (seen
        // on the Pixel, 2026-10-30: cold, it logged "Starting executing automation action
        // 'start'" and never ran it). Ask once more if its VPN isn't up by then; this runs
        // whether or not the panel is still open.
        if (app == VpnApp.ADGUARD && on) mainHandler.postDelayed(adGuardStartAgain, ADGUARD_START_AGAIN_MILLIS)
        switchingVpn = app
        switchingVpnOn = on
        mainHandler.removeCallbacks(vpnSwitchTimeout)
        mainHandler.postDelayed(vpnSwitchTimeout, VPN_SWITCH_TIMEOUT_MILLIS)
        vpnObserver.refresh()
    }

    private fun openVpnApp(app: VpnApp) {
        val launch = context.packageManager.getLaunchIntentForPackage(app.packageName)
        if (launch == null || !openExternal(launch)) showCardNote("Couldn't open ${app.label}")
    }

    /** Opens the app whose VPN is on, or Android's VPN settings when none is. */
    private fun openVpnOwner() {
        val launch = activeVpn?.packageName?.let(context.packageManager::getLaunchIntentForPackage)
        if (!openExternal(launch ?: Intent(Settings.ACTION_VPN_SETTINGS))) {
            showCardNote("Couldn't open the VPN")
        }
    }

    private fun quickControlIcon(item: QuickControlItem): ImageVector = when (item) {
        QuickControlItem.DND -> Icons.Rounded.DoNotDisturbOn
        QuickControlItem.RINGER -> Icons.AutoMirrored.Rounded.VolumeUp
        QuickControlItem.WIFI -> Icons.Rounded.Wifi
        QuickControlItem.BLUETOOTH -> Icons.Rounded.Bluetooth
        QuickControlItem.HOTSPOT -> Icons.Rounded.WifiTethering
        QuickControlItem.ROTATION -> Icons.Rounded.ScreenRotation
        QuickControlItem.UPSIDE_DOWN -> Icons.Rounded.SwapVert
        QuickControlItem.SCREENSHOT -> Icons.Rounded.Screenshot
        QuickControlItem.DOCK_LOOKS -> Icons.Rounded.Wallpaper
        QuickControlItem.KEYBOARD_LOOKS -> Icons.Rounded.Keyboard
        QuickControlItem.PILL_LOOKS -> Icons.Rounded.HorizontalRule
        QuickControlItem.UNLOCK_LOOKS -> Icons.Rounded.LockOpen
        QuickControlItem.CAST -> Icons.Rounded.Cast
        QuickControlItem.ADAPTIVE_BRIGHTNESS -> Icons.Rounded.BrightnessAuto
        QuickControlItem.FLASHLIGHT -> Icons.Rounded.FlashlightOn
        QuickControlItem.BATTERY_SAVER -> Icons.Rounded.BatterySaver
        QuickControlItem.VPN, QuickControlItem.TAILSCALE, QuickControlItem.ADGUARD -> Icons.Rounded.VpnKey
        QuickControlItem.POINTER -> Icons.Rounded.TouchApp
        QuickControlItem.WATCH_DEBUG -> Icons.Rounded.Watch
        QuickControlItem.SCREEN_TIMEOUT -> Icons.Rounded.Timer
        QuickControlItem.SCREEN_RECORD -> Icons.Rounded.Videocam
        QuickControlItem.BRIGHTNESS -> Icons.Rounded.BrightnessHigh
        QuickControlItem.MEDIA -> Icons.Rounded.MusicNote
        QuickControlItem.BATTERY -> Icons.Rounded.BatteryChargingFull
    }

    private fun visibleToggleItems(): List<QuickControlItem> =
        orderedSmallQuickControls.filter { item ->
            item in enabledQuickControls && (item != QuickControlItem.FLASHLIGHT || torch.available) &&
                VpnApp.of(item)?.let(::vpnAppInstalled) != false
        }

    /** Phone battery, then each connected device that reports one, in a slim row. */
    @Composable
    private fun BatteryStrip(compactPhoneLayout: Boolean) {
        val phone by rememberPhoneBattery(context)
        val colors = MaterialTheme.colorScheme
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .panelSection(PILL_SECTION)
                .padding(horizontal = 12.dp, vertical = if (compactPhoneLayout) 5.dp else 7.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            phone?.let { battery ->
                BatteryReading(
                    icon = if (battery.charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.PhoneAndroid,
                    label = "Phone",
                    percent = battery.percent,
                    charging = battery.charging,
                    showLabel = bluetoothBatteries.isEmpty(),
                )
            }
            bluetoothBatteries.forEach { device ->
                BatteryReading(
                    icon = when (device.kind) {
                        BluetoothBattery.Kind.HEADPHONES -> Icons.Rounded.Headphones
                        BluetoothBattery.Kind.WATCH -> Icons.Rounded.Watch
                        BluetoothBattery.Kind.OTHER -> Icons.Rounded.Bluetooth
                    },
                    label = device.name,
                    percent = device.percent,
                    charging = false,
                    showLabel = true,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
    }

    @Composable
    private fun BatteryReading(
        icon: ImageVector,
        label: String,
        percent: Int?,
        charging: Boolean,
        showLabel: Boolean,
        modifier: Modifier = Modifier,
    ) {
        val colors = MaterialTheme.colorScheme
        val level = (percent ?: 0) / 100f
        val barColor = when {
            charging -> BatteryGreen
            percent == null -> colors.outline
            percent <= 15 -> colors.error
            percent <= 30 -> TorchAmber
            else -> BatteryGreen
        }
        val fill by animateFloatAsState(level, spring(stiffness = Spring.StiffnessLow), label = "battery-fill")
        Row(
            modifier = modifier.semantics(mergeDescendants = true) {
                contentDescription = "$label battery ${percent?.let { "$it%" } ?: "unknown"}"
            },
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = barColor, modifier = Modifier.size(16.dp))
            if (showLabel) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            if (percent != null) {
                Box(
                    modifier = Modifier
                        .size(width = 22.dp, height = 6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.onSurface.copy(alpha = 0.14f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fill.coerceIn(0.04f, 1f))
                            .background(barColor),
                    )
                }
                Text(
                    "$percent%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
            }
        }
    }

    /** Where media plays now; a tap opens the system's picker for speaker, earbuds, and cast. */
    @Composable
    private fun MediaOutputChip(compactPhoneLayout: Boolean, modifier: Modifier = Modifier.fillMaxWidth()) {
        val output by rememberMediaOutput(context, audioManager)
        val colors = MaterialTheme.colorScheme
        val battery = bluetoothBatteries.firstOrNull { it.name == output.name }?.percent
        val interactionSource = remember { MutableInteractionSource() }
        val pressScale by rememberPressScale(interactionSource, pressedScale = 0.94f)
        val view = LocalView.current
        Row(
            modifier = modifier
                .padding(top = 2.dp, bottom = 2.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .panelSection(PILL_SECTION)
                .clickable(interactionSource = interactionSource, indication = ripple()) {
                    view.panelTapHaptic(tapHapticPercent)
                    toggleOutputList()
                }
                .padding(horizontal = 12.dp, vertical = if (compactPhoneLayout) 6.dp else 8.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "Playing on ${output.name}. Change output"
                },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                when (output.kind) {
                    MediaOutput.Kind.SPEAKER -> Icons.Rounded.PhoneAndroid
                    MediaOutput.Kind.HEADPHONES, MediaOutput.Kind.BLUETOOTH -> Icons.Rounded.Headphones
                    MediaOutput.Kind.CAST -> Icons.Rounded.Cast
                    MediaOutput.Kind.OTHER -> Icons.Rounded.Speaker
                },
                contentDescription = null,
                tint = colors.secondary,
                modifier = Modifier.size(18.dp),
            )
            AnimatedContent(
                targetState = output.name,
                transitionSpec = {
                    (fadeIn(tween(180)) + slideInVertically { it / 2 }) togetherWith
                        (fadeOut(tween(120)) + slideOutVertically { -it / 2 })
                },
                modifier = Modifier.weight(1f),
                label = "output-name",
            ) { name ->
                Text(
                    name,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (battery != null) {
                Text(
                    "$battery%",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            val chevronTurn by animateFloatAsState(
                targetValue = if (showOutputList) 180f else 0f,
                animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                label = "output-chevron",
            )
            Icon(
                Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer { rotationZ = chevronTurn },
            )
        }
    }

    /** Opens the output list in place, or the system picker when Shiiki is not available. */
    private fun toggleOutputList() {
        if (privilegedService == null) {
            openOutputSwitcher()
            return
        }
        val open = !showOutputList
        closeDetails()
        showOutputList = open
        if (showOutputList) loadAudioOutputDevices()
    }

    private fun loadAudioOutputDevices() {
        val service = privilegedService ?: return
        Thread {
            val devices = parseAudioOutputDevices(runCatching { service.audioOutputDevices }.getOrNull())
            runOnMain { if (service === privilegedService) audioOutputDevices = devices }
        }.start()
    }

    private fun switchAudioOutput(address: String) {
        val service = privilegedService ?: return
        val generation = ++outputSwitchGeneration
        switchingOutputTo = address
        Thread {
            val accepted = runCatching { service.setActiveAudioDevice(address) }.getOrDefault(false)
            runOnMain {
                if (generation != outputSwitchGeneration) return@runOnMain
                if (!accepted) {
                    switchingOutputTo = null
                    Toast.makeText(context, "Couldn't switch the audio output", Toast.LENGTH_SHORT).show()
                }
                loadAudioOutputDevices()
            }
        }.start()
        // Connecting earbuds can take a few seconds; refresh as it settles, then stop waiting.
        listOf(1_500L, 4_000L, 8_000L).forEach { delay ->
            mainHandler.postDelayed({
                if (generation != outputSwitchGeneration || !showing) return@postDelayed
                loadAudioOutputDevices()
                if (delay == 8_000L) switchingOutputTo = null
            }, delay)
        }
    }

    @Composable
    private fun AudioOutputList() {
        val output by rememberMediaOutput(context, audioManager)
        // The switch is done once media actually moves there.
        LaunchedEffect(output, audioOutputDevices) {
            val target = switchingOutputTo ?: return@LaunchedEffect
            val arrived = if (target.isEmpty()) {
                output.kind == MediaOutput.Kind.SPEAKER
            } else {
                audioOutputDevices.any { it.address == target && it.active }
            }
            if (arrived) switchingOutputTo = null
        }
        LaunchedEffect(output.name) { loadAudioOutputDevices() }
        val anyActive = audioOutputDevices.any { it.active }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 4.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f))
                .padding(vertical = 4.dp),
        ) {
            AudioOutputRow(
                icon = Icons.Rounded.PhoneAndroid,
                name = "This phone",
                detail = null,
                selected = output.kind == MediaOutput.Kind.SPEAKER || !anyActive && output.kind != MediaOutput.Kind.BLUETOOTH,
                switching = switchingOutputTo == "",
            ) { switchAudioOutput("") }
            audioOutputDevices.forEach { device ->
                AudioOutputRow(
                    icon = Icons.Rounded.Headphones,
                    name = device.name,
                    detail = when {
                        device.percent != null -> "${device.percent}%"
                        !device.connected -> "Tap to connect"
                        else -> null
                    },
                    selected = device.active,
                    switching = switchingOutputTo == device.address,
                ) { switchAudioOutput(device.address) }
            }
            AudioOutputRow(
                icon = Icons.Rounded.Cast,
                name = "More outputs…",
                detail = "Cast and other devices",
                selected = false,
                switching = false,
                onClick = ::openOutputSwitcher,
            )
        }
    }

    @Composable
    private fun AudioOutputRow(
        icon: ImageVector,
        name: String,
        detail: String?,
        selected: Boolean,
        switching: Boolean,
        onClick: () -> Unit,
    ) {
        val colors = MaterialTheme.colorScheme
        val view = LocalView.current
        val highlight by animateColorAsState(
            targetValue = if (selected) colors.secondary.copy(alpha = 0.22f) else Color.Transparent,
            animationSpec = tween(TOGGLE_FADE_MILLIS),
            label = "output-row",
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(highlight)
                .clickable {
                    view.panelTapHaptic(tapHapticPercent)
                    onClick()
                }
                .padding(horizontal = 10.dp, vertical = 7.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = name + if (selected) ", playing here" else ""
                },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = if (selected) colors.secondary else colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (detail != null) {
                    Text(detail, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
            Crossfade(targetState = if (switching) 1 else if (selected) 2 else 0, label = "output-state") { state ->
                when (state) {
                    1 -> CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = colors.secondary,
                        modifier = Modifier.size(16.dp),
                    )
                    2 -> Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(18.dp))
                    else -> Spacer(Modifier.size(18.dp))
                }
            }
        }
    }

    private fun openOutputSwitcher() {
        val service = privilegedService
        dismiss()
        Thread {
            val shown = runCatching { service?.showMediaOutputSwitcher(null) == true }.getOrDefault(false)
            if (!shown) {
                runOnMain {
                    // Without Shiiki, the system's own sound output panel is the nearest thing.
                    openExternal(
                        Intent(Settings.Panel.ACTION_VOLUME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }.start()
    }

    /** Android's timeouts up to 30 minutes, then the longer ones its Settings don't offer. */
    @Composable
    private fun ScreenTimeoutCard(compactPhoneLayout: Boolean) {
        val colors = MaterialTheme.colorScheme
        GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, verticalPadding = 8.dp) {
            TimeoutChoices("Usual", ScreenTimeout.USUAL)
            Spacer(Modifier.height(4.dp))
            TimeoutChoices("Longer", ScreenTimeout.LONGER)
            Text(
                text = "Tap the tile to swap between your usual and longer timeout",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }

    /** Sound, vibrate and silent, the one the phone is in lit; a tap sets it and the list closes. */
    @Composable
    private fun RingerCard(compactPhoneLayout: Boolean) {
        val colors = MaterialTheme.colorScheme
        val view = LocalView.current
        GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, verticalPadding = 8.dp) {
            RINGER_MODES.forEach { (mode, icon, name) ->
                val selected = shownRingerMode == mode
                val shape = RoundedCornerShape(14.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(shape)
                        .background(if (selected) colors.primary.copy(alpha = 0.30f) else colors.onSurface.copy(alpha = 0.06f))
                        .border(1.dp, if (selected) colors.primary.copy(alpha = 0.65f) else colors.onSurface.copy(alpha = 0.08f), shape)
                        .clickable {
                            view.panelTapHaptic(tapHapticPercent)
                            chooseRingerMode(mode)
                            mainHandler.postDelayed({ showRingerList = false }, TIMEOUT_LIST_CLOSE_MILLIS)
                        }
                        .semantics { this.selected = selected }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(icon, contentDescription = null, tint = if (selected) colors.primary else colors.onSurface.copy(alpha = 0.75f), modifier = Modifier.size(22.dp))
                    Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = colors.onSurface)
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }

    /** The Record tile's options: Show touches, for the next recording (a running one keeps what it started with). */
    @Composable
    private fun RecordOptionsCard(compactPhoneLayout: Boolean) {
        val colors = MaterialTheme.colorScheme
        val view = LocalView.current
        GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout, verticalPadding = 8.dp) {
            val on = recordShowTouches
            val shape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .clip(shape)
                    .background(if (on) colors.primary.copy(alpha = 0.30f) else colors.onSurface.copy(alpha = 0.06f))
                    .border(1.dp, if (on) colors.primary.copy(alpha = 0.65f) else colors.onSurface.copy(alpha = 0.08f), shape)
                    .clickable {
                        view.panelTapHaptic(tapHapticPercent)
                        recordShowTouches = !on
                        GestureControlPreferences.setScreenRecordShowTouches(
                            GestureControlPreferences.preferences(context),
                            !on,
                        )
                        Log.i("GestureScreenRecord", "Show touches while recording: ${!on}")
                    }
                    .semantics {
                        selected = on
                        stateDescription = if (on) "On" else "Off"
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    Icons.Rounded.TouchApp,
                    contentDescription = null,
                    tint = if (on) colors.primary else colors.onSurface.copy(alpha = 0.75f),
                    modifier = Modifier.size(22.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text("Show touches", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                    Text(
                        "A dot where you touch, in the video",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                Text(
                    if (on) "On" else "Off",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (on) colors.primary else colors.onSurfaceVariant,
                )
            }
            if (screenRecording) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Applies from the next recording",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }

    @Composable
    private fun ColumnScope.TimeoutChoices(title: String, choices: List<Int>) {
        Text(
            title.uppercase(),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.padding(start = 2.dp, bottom = 2.dp),
        )
        choices.chunked(3).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { millis -> TimeoutChip(millis, Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(6.dp))
        }
    }

    @Composable
    private fun TimeoutChip(millis: Int, modifier: Modifier) {
        val colors = MaterialTheme.colorScheme
        val selected = millis == screenTimeoutMillis
        val shape = RoundedCornerShape(12.dp)
        Box(
            modifier = modifier
                .height(34.dp)
                .clip(shape)
                .background(if (selected) colors.primary.copy(alpha = 0.30f) else colors.onSurface.copy(alpha = 0.06f))
                .border(1.dp, if (selected) colors.primary.copy(alpha = 0.65f) else colors.onSurface.copy(alpha = 0.08f), shape)
                .clickable(enabled = !screenTimeoutWriting && !selected) { setScreenTimeout(millis, closeList = true) }
                .semantics { this.selected = selected },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                ScreenTimeout.label(millis),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = colors.onSurface,
                maxLines = 1,
            )
        }
    }

    /**
     * Writes Android's screen timeout through the helper (Settings stop at 30 minutes, the shell
     * may set any value), or directly with "Modify system settings" when the helper isn't
     * there, and reads it back. [closeList] goes back to the controls once it is set, so the tile
     * shows the new value.
     */
    private fun setScreenTimeout(millis: Int, closeList: Boolean = false) {
        if (screenTimeoutWriting) return
        val service = privilegedService
        when {
            service != null -> {
                screenTimeoutWriting = true
                Thread {
                    val ok = runCatching { service.setScreenOffTimeout(millis) }.getOrDefault(false)
                    runOnMain {
                        screenTimeoutWriting = false
                        finishScreenTimeout(millis, ok, closeList)
                    }
                }.start()
            }
            canWriteSettings -> finishScreenTimeout(
                millis,
                runCatching { Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, millis) }.getOrDefault(false),
                closeList,
            )
            else -> {
                refreshShizukuState(bindWhenReady = false)
                if (!shizukuRunning) {
                    showCardNote("Screen timeout needs Shiiki")
                    return
                }
                pendingTimeoutMillis = millis
                screenTimeoutWriting = true
                if (shizukuPermissionGranted) bindPrivilegedService() else requestShizukuPermission()
            }
        }
    }

    private fun finishScreenTimeout(millis: Int, ok: Boolean, closeList: Boolean) {
        screenTimeoutMillis = ScreenTimeout.read(context)
        if (ok && screenTimeoutMillis == millis) {
            ScreenTimeout.remember(GestureControlPreferences.preferences(context), millis)
            if (closeList && showTimeoutList) mainHandler.postDelayed({ showTimeoutList = false }, TIMEOUT_LIST_CLOSE_MILLIS)
        } else {
            showCardNote("Couldn't change the screen timeout")
        }
    }

    @Composable
    private fun TorchStrengthCard(compactPhoneLayout: Boolean) {
        val max = torch.maxStrength
        GlassModule(blue = false, compactPhoneLayout = compactPhoneLayout) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The bulb glows brighter as the torch does.
                val glow by animateFloatAsState(
                    targetValue = if (torch.on) torch.strength / max.toFloat() else 0f,
                    label = "torch-glow",
                )
                Box(
                    modifier = Modifier
                        .size(if (compactPhoneLayout) 29.dp else 32.dp)
                        .clip(CircleShape)
                        .background(TorchAmber.copy(alpha = 0.25f + 0.75f * glow)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.FlashlightOn,
                        contentDescription = null,
                        tint = if (glow > 0.4f) Color.Black else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(if (compactPhoneLayout) 17.dp else 19.dp),
                    )
                }
                val view = LocalView.current
                Slider(
                    value = torch.strength.toFloat(),
                    onValueChange = { next ->
                        val level = next.roundToInt()
                        if (level != torch.strength) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        torch.setStrengthLevel(level)
                    },
                    valueRange = 1f..max.toFloat(),
                    steps = (max - 2).coerceAtLeast(0),
                    modifier = Modifier
                        .weight(1f)
                        .height(if (compactPhoneLayout) 40.dp else 48.dp)
                        .marksSliderTouches()
                        .semantics { contentDescription = "Flashlight brightness" },
                )
            }
        }
    }

    @Composable
    private fun WifiNetworkCard(compactPhoneLayout: Boolean) {
        val colors = MaterialTheme.colorScheme
        GlassModule(blue = true, compactPhoneLayout = compactPhoneLayout) {
            when {
                !wifiEnabled -> {
                    Text("Wi-Fi is off", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    OutlinedButton(onClick = {
                        requestPrivilegedToggle(PrivilegedToggle.WIFI)
                        mainHandler.postDelayed({ if (showWifiList && wifiEnabled) loadWifiNetworks(rescans = true) }, 1_500L)
                    }) {
                        Text("Turn on Wi-Fi")
                    }
                }
                wifiNetworksLoading -> Text("Looking for networks…", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                wifiNetworks.isEmpty() -> Text("No networks found", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                else -> {
                    val ordered = wifiNetworks.sortedWith(
                        compareByDescending<WifiNetwork> { it.connected }
                            .thenByDescending { it.savedId >= 0 }
                            .thenByDescending { it.bars },
                    ).take(MAX_WIFI_ROWS)
                    ordered.forEachIndexed { index, network ->
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(colors.onSurface.copy(alpha = 0.08f)),
                            )
                        }
                        WifiNetworkRow(network)
                    }
                }
            }
            Text(
                text = "Tap to join · locked new networks open Wi-Fi settings",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { openExternal(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.Settings, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
            Text("Wi-Fi settings", style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
        }
    }

    @Composable
    private fun WifiNetworkRow(network: WifiNetwork) {
        val colors = MaterialTheme.colorScheme
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = !network.connected) { joinWifiNetwork(network) }
                .padding(horizontal = 4.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WifiBars(network.bars, if (network.connected) colors.primary else colors.onSurfaceVariant)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = network.ssid,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (network.connected) FontWeight.SemiBold else FontWeight.Normal,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val state = when {
                    network.connected -> "Connected"
                    wifiJoining == network.ssid -> "Joining…"
                    network.savedId >= 0 -> "Saved"
                    else -> null
                }
                state?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = if (network.connected) colors.primary else colors.onSurfaceVariant)
                }
            }
            when {
                wifiJoining == network.ssid -> CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = colors.primary,
                )
                network.connected -> Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                network.security == WifiNetwork.Security.SECURED && network.savedId < 0 ->
                    Icon(Icons.Rounded.Lock, contentDescription = "Needs a password", tint = colors.onSurfaceVariant.copy(alpha = 0.7f), modifier = Modifier.size(14.dp))
            }
        }
    }

    /** Four rising bars, as many lit as the signal has (0 to 4). */
    @Composable
    private fun WifiBars(bars: Int, tint: Color) {
        Canvas(Modifier.size(16.dp)) {
            val gap = size.width * 0.08f
            val w = (size.width - gap * 3f) / 4f
            for (i in 0 until 4) {
                val h = size.height * (0.35f + 0.65f * (i + 1) / 4f)
                drawRoundRect(
                    color = tint.copy(alpha = if (i < bars) 1f else 0.22f),
                    topLeft = Offset(i * (w + gap), size.height - h),
                    size = Size(w, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2f),
                )
            }
        }
    }

    @Composable
    private fun BluetoothDeviceCard(compactPhoneLayout: Boolean) {
        GlassModule(blue = true, compactPhoneLayout = compactPhoneLayout) {
            if (!bluetoothEnabled) {
                Text(
                    text = "Bluetooth is off",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = { requestPrivilegedToggle(PrivilegedToggle.BLUETOOTH) }) {
                    Text("Turn on Bluetooth")
                }
            } else if (!btConnectPermissionGranted) {
                Text(
                    text = "Grant Bluetooth permission to see devices",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = ::openBtPermissionSettings) {
                    Text("Grant permission")
                }
            } else if (btDevicesLoading) {
                Text(
                    text = "Loading devices…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (btDevices.isEmpty()) {
                Text(
                    text = "No paired devices",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                btDevices.forEachIndexed { index, device ->
                    if (index > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                                .padding(horizontal = 4.dp),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { connectBtDevice(device) }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bluetooth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = device.name,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        val isConnecting = btConnectingAddress == device.address
                        val result = btResultAddress
                        val isResult = result != null && result.first == device.address
                        val isConnected = device.members.any { it in btConnectedAddresses }
                        if (isConnected && !isConnecting && !isResult) {
                            Text(
                                text = "Connected",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                        if (isConnecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else if (isResult) {
                            Icon(
                                imageVector = if (result?.second == true) Icons.Rounded.Check else Icons.Rounded.Close,
                                contentDescription = null,
                                tint = if (result?.second == true) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
            Text(
                text = "Tap to connect",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }

    @Composable
    private fun PanelCard(glassAlpha: Float, reveal: () -> Float, content: @Composable ColumnScope.() -> Unit) {
        val compactPhoneLayout = LocalConfiguration.current.screenWidthDp < 600
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp)
                .longPressToEdit()
                .onGloballyPositioned { coordinates ->
                    cardGlassCoordinates = coordinates
                    backdrop.craftSurface.card = coordinates
                    backdrop.onCardPositioned(coordinates)
                    syncMaterialSections()
                }
                .then(
                    // A material is the card: the dim layer draws its body under these controls.
                    if (backdrop.wearsBody) Modifier else Modifier
                        .panelGlass(RoundedCornerShape(CARD_CORNER_DP.dp), alpha = glassAlpha)
                        .quickAppsRim(RoundedCornerShape(CARD_CORNER_DP.dp), backdrop.glass.rimPercent, MaterialTheme.colorScheme.primary),
                ),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        ) {
            Box {
                if (!backdrop.wearsBody) backdrop.FrostTopUp(glassAlpha, reveal, Modifier.matchParentSize())
                // A crafted look draws the controls' bodies itself. Not while editing or with a
                // list open: a control being dragged, or faded under a list, draws its own.
                LaunchedEffect(backdrop) { snapshotFlow { brightnessLevel }.collect { backdrop.craftDay(it) } }
                val playingForBackdrop by rememberMediaPlaybackActive(audioManager)
                LaunchedEffect(backdrop) { snapshotFlow { playingForBackdrop }.collect { backdrop.craftMediaPlaying(it) } }
                val craftSurface = backdrop.craftSurface.takeIf { backdrop.craft != null && !editing && !detailOpen() }
                CompositionLocalProvider(LocalCraftSurface provides craftSurface, LocalCraftInk provides backdrop.craftInk) {
                    Column(
                        modifier = Modifier.padding(if (compactPhoneLayout) 7.dp else 10.dp),
                        verticalArrangement = Arrangement.spacedBy(
                            if (compactPhoneLayout) 5.dp else 8.dp,
                        ),
                        content = content,
                    )
                }
                CardNote(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp, start = 12.dp, end = 12.dp))
            }
        }
    }

    private fun detailOpen(): Boolean =
        showBtDeviceList || showWifiList || (showTorchStrength && torch.maxStrength > 1) || showOutputList || showTimeoutList ||
            showRingerList || showRecordOptions

    private fun closeDetails() {
        detailSession++
        if (showBtDeviceList) btDeviceLoadGeneration++
        if (showWifiList) wifiLoadGeneration++
        showBtDeviceList = false
        showWifiList = false
        wifiJoining = null
        showTorchStrength = false
        showRecordOptions = false
        showOutputList = false
        showTimeoutList = false
        showRingerList = false
    }

    /** An open detail, inside the card at the card's size, with a way back to the controls. */
    @Composable
    private fun DetailView(compactPhoneLayout: Boolean, modifier: Modifier) {
        val detail = when {
            showBtDeviceList -> "bluetooth"
            showWifiList -> "wifi"
            showTorchStrength && torch.maxStrength > 1 -> "torch"
            showOutputList -> "output"
            showTimeoutList -> "timeout"
            showRingerList -> "ringer"
            showRecordOptions -> "record"
            else -> null
        }
        var shown by remember { mutableStateOf("bluetooth") }
        detail?.let { shown = it }
        // A sideways swipe drags the list with the finger; let go short and it settles back,
        // past the mark and it leaves from where it is, the way it was swiped.
        val swipeOffset by animateFloatAsState(
            targetValue = if (detailDragging || detailSwipedBack) detailDragX * DetailSwipeBack.FOLLOW else 0f,
            animationSpec = if (detailDragging) snap() else tween(180),
            label = "detail-swipe",
        )
        val exitDir = detailExitDir
        // A list opened again right after a swipe back starts in place.
        LaunchedEffect(detail) {
            if (detail != null && !detailDragging) {
                detailSwipedBack = false
                detailDragX = 0f
                detailExitDir = 1
            }
        }
        AnimatedVisibility(
            visible = detail != null,
            modifier = modifier,
            enter = fadeIn(tween(180)) + slideInHorizontally { it / 6 },
            exit = fadeOut(tween(140)) + slideOutHorizontally { exitDir * it / 6 },
        ) {
            DisposableEffect(Unit) {
                onDispose {
                    detailSwipedBack = false
                    detailDragX = 0f
                    detailExitDir = 1
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    // Sideways on the list goes back to the controls (not on a slider). Outside the
                    // layer that moves, so the finger's travel is read against the card, not the list.
                    .pointerInput(Unit) { swipeBackOnList() }
                    .graphicsLayer {
                        translationX = swipeOffset
                        alpha = 1f - (kotlin.math.abs(swipeOffset) / size.width.coerceAtLeast(1f) * 1.2f).coerceIn(0f, 0.45f)
                    }
                    // Touches here never reach the faded controls underneath, and a tap on an
                    // empty part (not on a device, a button or the slider) goes back to them.
                    .pointerInput(Unit) { detectTapGestures { closeDetails() } },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val title = when (shown) {
                    "bluetooth" -> "Bluetooth devices"
                    "wifi" -> "Wi-Fi networks"
                    "torch" -> "Flashlight"
                    "timeout" -> "Screen timeout"
                    "ringer" -> "Ringer"
                    "record" -> "Screen record"
                    else -> "Audio output"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClickLabel = "Back to the controls") { closeDetails() }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuickGlyphIcon(QuickGlyph.BACK, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when (shown) {
                        "bluetooth" -> BluetoothDeviceCard(compactPhoneLayout)
                        "wifi" -> WifiNetworkCard(compactPhoneLayout)
                        "torch" -> TorchStrengthCard(compactPhoneLayout)
                        "timeout" -> ScreenTimeoutCard(compactPhoneLayout)
                        "ringer" -> RingerCard(compactPhoneLayout)
                        "record" -> RecordOptionsCard(compactPhoneLayout)
                        else -> AudioOutputList()
                    }
                }
            }
        }
    }

    /** A short message floating over the card's bottom edge; the card never resizes for it. */
    @Composable
    private fun CardNote(modifier: Modifier) {
        var shown by remember { mutableStateOf("") }
        cardNote?.let { shown = it }
        AnimatedVisibility(
            visible = cardNote != null,
            modifier = modifier,
            enter = fadeIn(tween(160)) + slideInVertically { it / 2 },
            exit = fadeOut(tween(220)) + slideOutVertically { it / 3 },
        ) {
            Text(
                text = shown,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }

    /**
     * One section of the card. Every section (brightness, sound, the controls, battery, ADB)
     * shares this quiet glass, so the card reads as one set instead of tinted boxes and bare tiles.
     */
    @Composable
    private fun GlassModule(
        @Suppress("UNUSED_PARAMETER") blue: Boolean,
        compactPhoneLayout: Boolean,
        modifier: Modifier = Modifier,
        verticalPadding: androidx.compose.ui.unit.Dp = if (compactPhoneLayout) 3.dp else 6.dp,
        horizontalPadding: androidx.compose.ui.unit.Dp = if (compactPhoneLayout) 7.dp else 8.dp,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .panelSection(RoundedCornerShape(SECTION_CORNER_DP.dp))
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            verticalArrangement = Arrangement.spacedBy(if (compactPhoneLayout) 2.dp else 4.dp),
            content = content,
        )
    }

    @Composable
    private fun Modifier.panelSection(shape: androidx.compose.ui.graphics.Shape): Modifier {
        val onSurface = MaterialTheme.colorScheme.onSurface
        // Remembered where it sits, for a material that casts the sections' shadows.
        val key = remember { Any() }
        DisposableEffect(key) {
            onDispose {
                sectionBounds.remove(key)
                syncMaterialSections()
            }
        }
        // A crafted look draws the section itself.
        if (LocalCraftSurface.current != null) {
            return craftShape(CraftKind.SECTION, corner = SECTION_CORNER_DP.dp.takeIf { shape != PILL_SECTION })
        }
        return onGloballyPositioned {
            sectionBounds[key] = it
            syncMaterialSections()
        }
            .clip(shape)
            .background(onSurface.copy(alpha = SECTION_FILL_ALPHA))
            .border(1.dp, onSurface.copy(alpha = SECTION_RIM_ALPHA), shape)
    }

    /** Tells a material that casts the sections' shadows (the shadow box) where they are on the card. */
    private fun syncMaterialSections() {
        if (backdrop.material?.floatsIcons != true) return
        val card = cardGlassCoordinates?.takeIf { it.isAttached } ?: return
        backdrop.materialSections(
            sectionBounds.values.filter { it.isAttached }.map { card.localBoundingBoxOf(it, clipBounds = false) },
        )
    }

    /** The small controls in their own section, like the sliders above them. */
    @Composable
    private fun ControlsSection(compactPhoneLayout: Boolean, columns: Int, nextModuleDelay: () -> Int, bigTiles: Boolean? = null, names: Boolean? = null) {
        if (visibleToggleItems().isEmpty()) return
        // No side padding: the grid spaces its discs evenly from the section's edges already, so
        // they keep the room between them; the wide pills get their own inset.
        GlassModule(
            blue = false,
            compactPhoneLayout = compactPhoneLayout,
            verticalPadding = if (compactPhoneLayout) 6.dp else 8.dp,
            horizontalPadding = 0.dp,
        ) {
            ToggleGrid(compactPhoneLayout, columns = columns, nextModuleDelay = nextModuleDelay, bigTiles = bigTiles, names = names)
        }
    }

    /** Notes a finger landing here so [dragToClose] leaves its sideways drags to the slider. */
    private fun Modifier.marksSliderTouches(): Modifier = pointerInput(Unit) {
        awaitEachGesture { sliderPointer = awaitFirstDown(requireUnconsumed = false).id }
    }

    @Composable
    private fun ControlSlider(
        icon: ImageVector,
        label: String,
        value: Float,
        enabled: Boolean,
        compactPhoneLayout: Boolean,
        onValueChange: (Float) -> Unit,
        onValueChangeFinished: (() -> Unit)? = null,
        vertical: Boolean = false,
        modifier: Modifier = Modifier,
    ) {
        QuickControlSlider(
            style = look.sliders,
            icon = icon,
            label = label,
            value = value,
            enabled = enabled,
            compact = compactPhoneLayout,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            vertical = vertical,
            modifier = modifier.marksSliderTouches(),
        )
    }

    /**
     * A media key: a soft glass button, so it reads as something to press rather than a loose
     * icon. Play and pause, the one used most, is a little larger and filled with the panel colour.
     */
    @Composable
    private fun MediaButton(
        icon: ImageVector,
        label: String,
        compactPhoneLayout: Boolean,
        main: Boolean = false,
        // A layout's own size for it (Modules' Play, Harmony's volume keys among the round keys).
        sizeOverride: Dp? = null,
        onClick: () -> Unit,
    ) {
        val view = LocalView.current
        val colors = MaterialTheme.colorScheme
        val interactionSource = remember { MutableInteractionSource() }
        val pressScale by rememberPressScale(interactionSource, pressedScale = 0.86f)
        val size = sizeOverride ?: when {
            main -> if (compactPhoneLayout) 40.dp else 44.dp
            else -> if (compactPhoneLayout) 34.dp else 38.dp
        }
        val crafted = LocalCraftSurface.current != null
        val accent = LocalCraftInk.current.accent?.takeIf { LocalCraftSurface.current != null } ?: colors.primary
        Box(
            modifier = Modifier
                .size(size)
                .craftShape(CraftKind.BUTTON, on = if (main) 1f else 0f, item = if (main) QuickControlItem.MEDIA else null)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(CircleShape)
                .then(
                    when {
                        // A crafted look draws the key itself; Play is the one that is on.
                        crafted -> Modifier
                        main -> Modifier.background(colors.primary)
                        else -> Modifier
                            .background(colors.onSurface.copy(alpha = 0.07f))
                            .border(1.dp, colors.onSurface.copy(alpha = 0.08f), CircleShape)
                    },
                )
                .clickable(interactionSource = interactionSource, indication = ripple()) {
                    view.panelTapHaptic(tapHapticPercent)
                    onClick()
                }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            val iconSize = Modifier.size(if (main) size * 0.55f else size * 0.5f)
            if (crafted) {
                val craftInk = LocalCraftInk.current
                CraftIcon(icon, tint = craftInk.at(if (main) 1f else 0f).copy(alpha = if (main) 1f else craftInk.strong(0.85f)), modifier = iconSize.sunk(craftInk, if (main) 1f else 0f))
            } else {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (main) readableThemeContentColor(colors.primary) else colors.onSurface.copy(alpha = 0.85f),
                    modifier = iconSize,
                )
            }
        }
    }

    /**
     * While the Ringer pill is slid: the pill darkened, its three stops' icons faint along it, and
     * a white thumb under the finger with the icon of the stop it is over.
     */
    @Composable
    private fun BoxScope.RingerSlideOverlay(
        stops: List<ImageVector>,
        at: Int,
        // Where the finger is along the pill, null at rest (the Knob style: the knob sits on its stop).
        x: Float?,
        corner: Dp?,
        // The Knob style is the pill's own face: no dark wash, the knob's icon in the look's colour.
        wash: Boolean = true,
        knobInk: Color = Color(0xFF16141C),
    ) {
        val shape = corner?.let { RoundedCornerShape(it) } ?: RoundedCornerShape(50)
        val density = LocalDensity.current
        BoxWithConstraints(Modifier.matchParentSize().clip(shape).background(Color.Black.copy(alpha = if (wash) 0.45f else 0f))) {
            val tall = maxHeight
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                stops.forEachIndexed { i, icon ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = if (i == at) 0f else if (wash) 0.55f else 0.8f), modifier = Modifier.size(tall * 0.42f))
                    }
                }
            }
            // The Knob style's knob is the size and place of the disc a look draws under a pill's icon.
            val inset = if (wash) 3.dp else 5.dp
            val thumb = maxHeight - inset * 2
            // Friction: the thumb leans only part of the way after the finger from its stop's
            // middle, and glides to the next stop when the finger has pulled far enough to change it.
            val middle = maxWidth * ((at + 0.5f) / stops.size)
            val pulled = if (x == null) middle else middle + (with(density) { x.toDp() } - middle) * RINGER_THUMB_GIVE
            val centre by animateDpAsState(pulled, spring(dampingRatio = 0.8f, stiffness = 900f), label = "ringer-thumb")
            val left = centre - thumb / 2
            Box(
                Modifier
                    .offset(x = left.coerceIn(inset, maxWidth - thumb - inset), y = inset)
                    .size(thumb)
                    .shadow(if (wash) 6.dp else 3.dp, CircleShape)
                    .clip(CircleShape)
                    .background(
                        if (wash) SolidColor(Color.White.copy(alpha = 0.94f))
                        else Brush.verticalGradient(listOf(Color.White, Color(0xFFDFE2EC))),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(stops[at], contentDescription = null, tint = knobInk, modifier = Modifier.size(thumb * 0.55f))
            }
        }
    }

    @Composable
    private fun GlassIconButton(
        icon: ImageVector,
        label: String,
        active: Boolean,
        activeColor: Color? = null,
        compactPhoneLayout: Boolean,
        onLongClick: (() -> Unit)? = null,
        // What a long-press opens, for TalkBack; tiles that open something show a small mark.
        onLongClickLabel: String? = null,
        // On or off for a switch, null for a plain button (Screenshot, Cast, Ringer's cycle).
        switchedOn: Boolean? = null,
        // Shiiki is switching it right now.
        pending: Boolean = false,
        // The control, for its short name under the disc and its title on a big tile.
        item: QuickControlItem? = null,
        // Drawn as a wide pill with its name and state (Big and small's first four).
        big: Boolean = false,
        // Its short name under the disc.
        named: Boolean = look.names,
        discSize: Dp? = null,
        // An app's icon shown instead of [icon], and a name used instead of the control's.
        appIcon: androidx.compose.ui.graphics.ImageBitmap? = null,
        nameOverride: String? = null,
        // A big tile's second line instead of On or Off (Screen timeout's value).
        stateOverride: String? = null,
        // The Ringer pill: a drag along it picks one of these stops, left to right (its Slide style),
        // with [slideAt] the stop it is at now; lifting sets the one under the finger.
        slideStops: List<ImageVector> = emptyList(),
        slideAt: Int = 0,
        onSlide: ((Int) -> Unit)? = null,
        // The Knob style: the stops and the knob are the pill's face all the time, not only while slid.
        slideKnob: Boolean = false,
        // The Ringer pill's second line, drawn by the caller (its Words style).
        stateSlot: (@Composable (ink: Color) -> Unit)? = null,
        // On a pill: a tap on its words (not the round icon) does this instead of switching it
        // (Bluetooth and Wi-Fi open their lists; Rohit, 2026-11-18). Long-press still opens it too.
        onWordsClick: (() -> Unit)? = null,
        onClick: () -> Unit,
    ) {
        val resolvedActiveColor = activeColor ?: MaterialTheme.colorScheme.primary
        val view = LocalView.current
        val interactionSource = remember { MutableInteractionSource() }
        val pressScale by rememberPressScale(interactionSource, pressedScale = if (big) 0.95f else 0.88f)
        val spin = if (pending) {
            rememberInfiniteTransition(label = "toggle-pending").animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
                label = "toggle-pending-spin",
            )
        } else {
            null
        }
        // Where the finger landed, so the colour can spread from there.
        var touch by remember { mutableStateOf<Offset?>(null) }
        // The same, as a share of the control's width: the Knob style's tap picks the symbol under it.
        var touchAcross by remember { mutableFloatStateOf(0f) }
        // Landed past the pill's round icon, on its words: the icon box is the pill's height wide.
        var touchOnWords by remember { mutableStateOf(false) }
        // The Knob style draws its own face over a pill the look draws as off; only crafted looks.
        val knobFace = slideKnob && big && onSlide != null && slideStops.size >= 2 && !editing && LocalCraftSurface.current != null
        val markColor = MaterialTheme.colorScheme.onSurface
        val disc = discSize ?: if (compactPhoneLayout) 38.dp else 42.dp
        val bigTile = LocalBigTile.current
        val keyTile = LocalKeyTile.current.takeIf { !big }
        val gestures = Modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val landed = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
                    touch = landed
                    touchAcross = landed.x / size.width.coerceAtLeast(1)
                    touchOnWords = landed.x > size.height
                }
            }
            .clip(
                when {
                    big -> bigTile.corner?.let { RoundedCornerShape(it) } ?: RoundedCornerShape(50)
                    keyTile != null -> RoundedCornerShape(keyTile.corner)
                    else -> CircleShape
                },
            )
            // While editing, a control is moved or hidden, never switched.
            .combinedClickable(
                enabled = !editing,
                interactionSource = interactionSource,
                indication = ripple(),
                onLongClickLabel = onLongClickLabel ?: "Edit Quick Controls",
                // A tile with nothing more to show starts editing on a long-press, the way an
                // icon does on a home screen; Bluetooth and the flashlight open their lists.
                onLongClick = {
                    view.longPressHaptic()
                    (onLongClick ?: ::startEditing)()
                },
                onClick = {
                    view.panelTapHaptic(tapHapticPercent)
                    if (knobFace && onSlide != null) {
                        // Each symbol is a third of the pill; a tap on the one that is set changes nothing.
                        val stop = (touchAcross * slideStops.size).toInt().coerceIn(0, slideStops.lastIndex)
                        if (stop != slideAt) onSlide(stop)
                    } else if (big && onWordsClick != null && touchOnWords) {
                        onWordsClick()
                    } else {
                        onClick()
                    }
                    // A TalkBack or keyboard click brings no touch of its own: it switches, as before.
                    touchOnWords = false
                },
            )
            .semantics {
                contentDescription = label
                switchedOn?.let { on ->
                    role = Role.Switch
                    stateDescription = if (on) "On" else "Off"
                }
                if (pending) stateDescription = "Changing"
            }
        // Ringer's slide: a sideways drag (past the touch slop, more sideways than up or down) takes
        // the touch from the tap, so the pill neither cycles nor starts editing.
        var slideX by remember { mutableStateOf<Float?>(null) }
        var slideStop by remember { mutableIntStateOf(slideAt) }
        val slideGesture = if (big && onSlide != null && slideStops.size >= 2 && !editing) {
            Modifier.pointerInput(slideStops.size, slideAt) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var sliding = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (sliding) {
                                change.consume()
                                slideX = null
                                onSlide(slideStop)
                            }
                            break
                        }
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (!sliding && kotlin.math.abs(dx) > viewConfiguration.touchSlop && kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                            sliding = true
                            slideStop = slideAt
                        }
                        if (sliding) {
                            change.consume()
                            val width = size.width.toFloat().coerceAtLeast(1f)
                            val x = change.position.x.coerceIn(0f, width)
                            val stop = ringerSlideStop(slideStop, x, width, RINGER_STOP_HOLD_DP.dp.toPx(), slideStops.size)
                            if (stop != slideStop) {
                                slideStop = stop
                                view.panelTapHaptic(tapHapticPercent)
                            }
                            slideX = x
                        }
                    }
                    if (slideX != null) slideX = null
                }
            }
        } else Modifier
        val stateText = when {
            pending -> "Changing…"
            stateOverride != null -> stateOverride
            item == QuickControlItem.VPN -> if (switchedOn == true) "VPN on" else "Off"
            switchedOn != null -> if (switchedOn) "On" else "Off"
            item == QuickControlItem.RINGER -> item.shortName(shownRingerMode)
            else -> "Tap"
        }
        val knobInk = LocalCraftInk.current.forItem(item).at(1f).let { if (it.luminance() > 0.6f) Color(0xFF16141C) else it }
        if (big && item != null) {
            Box(Modifier.fillMaxWidth().then(slideGesture)) {
            QuickControlBigTileFace(
                icon = icon,
                name = nameOverride ?: if (item == QuickControlItem.RINGER) "Ringer" else item.shortName(),
                state = stateText,
                active = active && !knobFace,
                activeColor = resolvedActiveColor,
                height = when {
                    bigTile.corner != null -> KEY_HEIGHT_DP.dp
                    compactPhoneLayout -> 40.dp
                    else -> 44.dp
                },
                // While slid, the pill's own icon and words step aside for the stops and the thumb.
                modifier = Modifier.fillMaxWidth().then(gestures).alpha(if (slideX != null || knobFace) 0f else 1f),
                appIcon = appIcon,
                corner = bigTile.corner,
                item = item,
                stateSlot = stateSlot,
                showIcon = stateSlot == null,
            )
            if (knobFace) {
                RingerSlideOverlay(slideStops, if (slideX != null) slideStop else slideAt, slideX, bigTile.corner, wash = false, knobInk = knobInk)
            } else {
                slideX?.let { x -> RingerSlideOverlay(slideStops, slideStop, x, bigTile.corner) }
            }
            }
            return
        }
        if (keyTile != null && item != null) {
            QuickControlKeyFace(
                icon = icon,
                name = if (keyTile.named) {
                    nameOverride ?: if (keyTile.stated && item == QuickControlItem.RINGER) "Ringer" else item.shortName(shownRingerMode)
                } else {
                    null
                },
                state = stateText.takeIf { keyTile.named && keyTile.stated },
                active = active,
                activeColor = resolvedActiveColor,
                corner = keyTile.corner,
                style = keyTile.style,
                modifier = Modifier.fillMaxSize().then(gestures),
                appIcon = appIcon,
                item = item,
                fitName = keyTile.fitName,
            ) { tint ->
                val stroke = 2.dp.toPx()
                spin?.let { angle ->
                    val side = size.minDimension - stroke * 2f
                    drawArc(
                        color = tint,
                        startAngle = angle.value,
                        sweepAngle = 100f,
                        useCenter = false,
                        topLeft = Offset((size.width - side) / 2f, (size.height - side) / 2f),
                        size = Size(side, side),
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
                if (onLongClick != null && !editing) {
                    drawCircle(
                        color = markColor.copy(alpha = 0.55f),
                        radius = 2.dp.toPx(),
                        // Clear of the name along a named key's foot.
                        center = Offset(size.width - 7.dp.toPx(), if (keyTile.named) 7.dp.toPx() else size.height - 7.dp.toPx()),
                    )
                }
            }
            return
        }
        val nameFit = LocalNameFit.current
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (nameFit != null) TIGHT_NAME_GAP_DP.dp else 3.dp),
        ) {
            QuickControlTileFace(
                style = look.tiles,
                icon = icon,
                active = active,
                activeColor = resolvedActiveColor,
                size = disc,
                fingertip = look.fillsFromFingertip,
                touch = touch,
                modifier = gestures,
                appIcon = appIcon,
                item = item,
            ) { tint ->
                val stroke = 2.dp.toPx()
                // A short arc runs round the tile while Shiiki works on it.
                spin?.let { angle ->
                    drawArc(
                        color = tint,
                        startAngle = angle.value,
                        sweepAngle = 100f,
                        useCenter = false,
                        topLeft = Offset(stroke, stroke),
                        size = Size(size.width - stroke * 2f, size.height - stroke * 2f),
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
                // A dot on the rim of tiles whose long-press opens more.
                if (onLongClick != null && !editing) {
                    val r = size.minDimension / 2f
                    val d = r - 3.5.dp.toPx()
                    drawCircle(
                        color = markColor.copy(alpha = 0.55f),
                        radius = 2.dp.toPx(),
                        center = Offset(r + d * 0.7071f, r + d * 0.7071f),
                    )
                }
            }
            if (named && item != null) {
                KeyName(nameOverride ?: item.shortName(shownRingerMode), fit = nameFit, maxWidth = disc + TILE_NAME_EXTRA_DP.dp)
            }
        }
    }

    /**
     * The short name under a round key. As the look's own names, unless the grid gives it [fit]:
     * then it shrinks, never below 7 sp, to fit that width instead of running into its neighbour.
     */
    @Composable
    private fun KeyName(text: String, fit: Dp?, maxWidth: Dp) {
        val color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
        if (fit == null) {
            Text(
                text,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                letterSpacing = 0.sp,
                color = color,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = maxWidth),
            )
        } else {
            androidx.compose.foundation.text.BasicText(
                text = text,
                modifier = Modifier.width(fit),
                style = androidx.compose.ui.text.TextStyle(
                    color = color,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(
                    minFontSize = 7.sp,
                    maxFontSize = 10.sp,
                    stepSize = 0.25.sp,
                ),
            )
        }
    }

    private fun startEditing() {
        editing = true
        closeDetails()
    }

    private fun finishEditing() {
        val stripWasOpen = lookStripOpen
        editing = false
        dragItem = null
        editHistory.clear()
        lookStripOpen = false
        deleteAsk = null
        lookStripStart = null
        // Back to the edit bar's slot: the card goes back to its place beside the thumb.
        if (stripWasOpen && showing) recentrePanel()
    }

    private fun resetEditing() {
        finishEditing()
    }

    /** Remembers the panel as it is, for Undo, before a change made while editing. */
    private fun rememberEdit() {
        editHistory.add(enabledQuickControls to orderedSmallQuickControls)
        while (editHistory.size > MAX_EDIT_HISTORY) editHistory.removeAt(0)
    }

    private fun setControlShown(item: QuickControlItem, shown: Boolean) {
        if (shown == (item in enabledQuickControls)) return
        rememberEdit()
        val preferences = GestureControlPreferences.preferences(context)
        GestureControlPreferences.setQuickControlEnabled(preferences, item, shown)
        enabledQuickControls = GestureControlPreferences.read(preferences).quickControlItems
        if (item == QuickControlItem.FLASHLIGHT && shown) torch.startListening()
    }

    private fun undoEdit() {
        val (items, order) = editHistory.removeLastOrNull() ?: return
        val preferences = GestureControlPreferences.preferences(context)
        GestureControlPreferences.setQuickControlItems(preferences, items)
        GestureControlPreferences.setQuickControlSmallItemOrder(preferences, order)
        enabledQuickControls = items
        orderedSmallQuickControls = order
        if (QuickControlItem.FLASHLIGHT in items) torch.startListening()
    }

    private fun refreshWifiState() {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java) ?: return
        when (wifi.wifiState) {
            WifiManager.WIFI_STATE_ENABLED, WifiManager.WIFI_STATE_ENABLING -> {
                wifiEnabled = !wifiAutoJoinRestrictedByHelper
            }
            WifiManager.WIFI_STATE_DISABLED, WifiManager.WIFI_STATE_DISABLING -> {
                wifiAutoJoinRestrictedByHelper = false
                wifiEnabled = false
            }
        }
    }

    private fun refreshSystemState() {
        canWriteSettings = Settings.System.canWrite(context)
        if (!screenTimeoutWriting) {
            screenTimeoutMillis = ScreenTimeout.read(context)
            ScreenTimeout.remember(GestureControlPreferences.preferences(context), screenTimeoutMillis)
        }
        automaticBrightness = Settings.System.getInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        if (!brightnessLevelInitializedFromPrivileged) {
            brightnessLevel = (Settings.System.getInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                128,
            ) / 255f).coerceIn(0f, 1f)
        }
        readVolumes()
        readRingerMode()
        dndObserver.refresh()
        batterySaverObserver.refresh()
        rotationEnabled = Settings.System.getInt(
            context.contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            1,
        ) == 1
        upsideDownOn = UpsideDownSwitch.settingOn(context)
        refreshWifiState()
        bluetoothEnabled = Settings.Global.getInt(context.contentResolver, "bluetooth_on", 0) == 1
    }

    private fun dragBrightness(value: Float) {
        brightnessDragging = true
        brightnessLevelInitializedFromPrivileged = true
        brightnessLevel = value
        writeBrightness(value)
    }

    private fun writeBrightness(value: Float) {
        brightnessReadGeneration++
        if (!canWriteSettings && !shizukuPermissionGranted) return
        val level = value.coerceIn(0f, 1f)
        if (shizukuPermissionGranted) {
            schedulePrivilegedBrightnessWrite(level)
            return
        }
        if (!brightnessRequiresShizuku && canWriteSettings) {
            val directWriteSucceeded = runCatching {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    (level * 254f).toInt() + 1,
                )
            }.getOrDefault(false)
            if (directWriteSucceeded) return
            brightnessRequiresShizuku = true
        }
        schedulePrivilegedBrightnessWrite(level)
    }

    // Sent at once, as Android's own slider does: while one write is on its way only the newest
    // value waits, and it goes the moment that write is done. A timer that restarted on every
    // move (42 ms) sent nothing until the finger paused.
    private fun schedulePrivilegedBrightnessWrite(level: Float) {
        pendingBrightnessWrite = PendingBrightnessWrite(level)
        flushPrivilegedBrightnessWrite()
    }

    private fun flushPrivilegedBrightnessWrite() {
        if (privilegedBrightnessWriteRunning) return
        val pending = pendingBrightnessWrite ?: return
        val service = privilegedService
        if (service == null) {
            refreshShizukuState(bindWhenReady = true)
            return
        }
        pendingBrightnessWrite = null
        privilegedBrightnessWriteRunning = true
        privilegedWriter.execute {
            val succeeded = runCatching {
                service.setTemporaryBrightness(
                    (pending.level * 100f).toInt().coerceIn(1, 100),
                )
            }.getOrDefault(false)
            runOnMain {
                privilegedBrightnessWriteRunning = false
                if (!succeeded) {
                    shizukuStatus = "Could not change brightness via Shiiki"
                    showCardNote("Couldn't change the brightness")
                }
                if (pendingBrightnessWrite != null) {
                    mainHandler.post(flushBrightnessWrite)
                }
            }
        }
    }

    private fun commitBrightness() {
        brightnessDragging = false
        if (!shizukuPermissionGranted) return
        val service = privilegedService ?: return
        // The save carries the last value, so a write still waiting is not needed.
        pendingBrightnessWrite = null
        brightnessReadGeneration++
        privilegedBrightnessCommitsRunning++
        val percentage = (brightnessLevel * 100f).toInt().coerceIn(1, 100)
        privilegedWriter.execute {
            val succeeded = runCatching {
                service.setTemporaryBrightness(percentage)
                service.setBrightness(percentage)
            }.getOrDefault(false)
            runOnMain {
                privilegedBrightnessCommitsRunning--
                if (!shizukuListenersRegistered || service !== privilegedService) return@runOnMain
                if (!succeeded) {
                    shizukuStatus = "Could not save brightness via Shiiki"
                    showCardNote("Couldn't keep the brightness")
                }
                refreshPrivilegedBrightnessLevel()
            }
        }
    }

    private fun refreshPrivilegedBrightnessLevel() {
        if (!shizukuListenersRegistered || brightnessDragging || pendingBrightnessWrite != null ||
            privilegedBrightnessWriteRunning || privilegedBrightnessCommitsRunning > 0
        ) return
        val service = privilegedService ?: return
        val generation = ++brightnessReadGeneration
        Thread {
            val percentage = runCatching { service.getBrightnessPercentage() }
                .getOrDefault(-1)
            if (percentage !in 0..100) return@Thread
            runOnMain {
                if (!shizukuListenersRegistered || service !== privilegedService ||
                    generation != brightnessReadGeneration || brightnessDragging ||
                    pendingBrightnessWrite != null || privilegedBrightnessWriteRunning ||
                    privilegedBrightnessCommitsRunning > 0
                ) return@runOnMain
                brightnessLevel = percentage / 100f
                brightnessLevelInitializedFromPrivileged = true
                automaticBrightness = Settings.System.getInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            }
        }.start()
    }

    private fun writeMediaVolume(value: Float) {
        lastVolumeWriteAt = SystemClock.uptimeMillis()
        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (value.coerceIn(0f, 1f) * maxVolume).toInt()
        if (requiresPrivilegedAudioControl()) {
            schedulePrivilegedVolumeWrite(AudioManager.STREAM_MUSIC, target)
            return
        }
        audioManager.setStreamVolume(
            AudioManager.STREAM_MUSIC,
            target,
            0,
        )
    }

    private fun writeCallVolume(value: Float) {
        lastVolumeWriteAt = SystemClock.uptimeMillis()
        if (requiresPrivilegedAudioControl()) {
            val minimum = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                audioManager.getStreamMinVolume(AudioManager.STREAM_VOICE_CALL)
            } else {
                0
            }
            schedulePrivilegedVolumeWrite(
                AudioManager.STREAM_VOICE_CALL,
                volumeIndexForLevel(
                    value,
                    minimum,
                    audioManager.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL),
                ),
            )
            return
        }
        audioManager.setNormalizedStreamVolume(
            streamType = AudioManager.STREAM_VOICE_CALL,
            level = value,
        )
    }

    private fun adjustMediaVolume(direction: Int) {
        if (requiresPrivilegedAudioControl()) {
            val maximum = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                .coerceAtLeast(1)
            val current = pendingVolumeWrite
                ?.takeIf { it.streamType == AudioManager.STREAM_MUSIC }
                ?.index
                ?: audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val step = (maximum / 16).coerceAtLeast(1)
            val target = when (direction) {
                AudioManager.ADJUST_RAISE -> current + step
                AudioManager.ADJUST_LOWER -> current - step
                else -> current
            }.coerceIn(0, maximum)
            mediaVolumeLevel = target.toFloat() / maximum
            schedulePrivilegedVolumeWrite(AudioManager.STREAM_MUSIC, target)
            return
        }
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        refreshSystemState()
    }

    private fun requiresPrivilegedAudioControl(): Boolean =
        isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)

    // At once, newest value waiting, as for brightness.
    private fun schedulePrivilegedVolumeWrite(streamType: Int, index: Int) {
        pendingVolumeWrite = PendingVolumeWrite(streamType, index)
        flushPrivilegedVolumeWrite()
    }

    private fun flushPrivilegedVolumeWrite() {
        if (privilegedVolumeWriteRunning) return
        val pending = pendingVolumeWrite ?: return
        val service = privilegedService
        if (service == null) {
            refreshShizukuState(bindWhenReady = true)
            return
        }
        pendingVolumeWrite = null
        privilegedVolumeWriteRunning = true
        privilegedWriter.execute {
            val succeeded = runCatching {
                service.setStreamVolume(pending.streamType, pending.index)
            }.getOrDefault(false)
            runOnMain {
                privilegedVolumeWriteRunning = false
                if (!succeeded) {
                    shizukuStatus = "Could not change volume via Shiiki"
                    showCardNote("Couldn't change the volume")
                }
                if (pendingVolumeWrite != null) {
                    mainHandler.post(flushVolumeWrite)
                }
            }
        }
    }

    private fun sendMediaKey(keyCode: Int) {
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun cycleRingerMode() {
        chooseRingerMode(
            when (shownRingerMode) {
                AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
                AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
                else -> AudioManager.RINGER_MODE_NORMAL
            },
        )
    }

    /** Which of [RINGER_MODES] the ringer is in (or going to). */
    private fun ringerStop(): Int =
        RINGER_MODES.indexOfFirst { it.first == shownRingerMode }.coerceAtLeast(0)

    /** Reads the phone's ringer mode; one just asked for stays shown until the phone agrees. */
    private fun readRingerMode() {
        val real = chosenRingerMode(context, audioManager)
        val asked = ringerAsked
        if (asked == null) {
            ringerMode = real
        } else if (real == asked) {
            ringerMode = real
            forgetRingerAsked()
        }
    }

    private fun forgetRingerAsked() {
        mainHandler.removeCallbacks(settleRinger)
        ringerAsked = null
    }

    /** The change did not happen: back to what the phone says. */
    private fun ringerChangeFailed() {
        forgetRingerAsked()
        ringerMode = chosenRingerMode(context, audioManager)
    }

    /** Test hook (quick-controls-ringer-set): what lifting the Ringer pill's slide on [target] does. */
    fun chooseRingerModeForTest(target: Int) {
        if (showing) chooseRingerMode(target)
    }

    /** Puts the ringer in [target] (normal, vibrate or silent). */
    private fun chooseRingerMode(target: Int) {
        if (target == shownRingerMode && pendingRingerMode == null) return
        val change = ringerFeedback.begin(target)
        pendingRingerMode = change
        // Shown at once; if nothing has come of it by then (no permission, no helper), put back.
        ringerAsked = target
        mainHandler.removeCallbacks(settleRinger)
        mainHandler.postDelayed(settleRinger, RINGER_PENDING_MILLIS)
        refreshShizukuState(bindWhenReady = false)
        when {
            shizukuRunning && !shizukuPermissionGranted -> requestShizukuPermission()
            shizukuRunning && privilegedService == null -> bindPrivilegedService()
            shizukuRunning -> {
                pendingRingerMode = null
                performPrivilegedRingerChange(change)
            }
            else -> {
                pendingRingerMode = null
                performLocalRingerChange(change)
            }
        }
    }

    /** The phone took [change]: its mode is shown until the phone's own state says the same. */
    private fun ringerChanged(change: RingerModeFeedback.Change) {
        ringerMode = change.target
        ringerAsked = change.target
        mainHandler.removeCallbacks(settleRinger)
        mainHandler.postDelayed(settleRinger, RINGER_SETTLE_MILLIS)
        ringerFeedback.applied(change)
    }

    private fun performLocalRingerChange(change: RingerModeFeedback.Change) {
        if (!ringerFeedback.isCurrent(change)) return
        val target = change.target
        val succeeded = runCatching {
            audioManager.ringerMode = target
            // The chosen mode's setting is written late; the public mode is the same one with DND off.
            chosenRingerMode(context, audioManager) == target || audioManager.ringerMode == target
        }.getOrDefault(false)
        if (succeeded) {
            ringerChanged(change)
        } else {
            ringerChangeFailed()
            if (!notificationManager.isNotificationPolicyAccessGranted) {
                openExternal(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
        }
    }

    private fun performPrivilegedRingerChange(change: RingerModeFeedback.Change) {
        if (!ringerFeedback.isCurrent(change)) return
        val target = change.target
        val service = privilegedService
        if (service == null) {
            ringerChangeFailed()
            return
        }
        // One thread, in the order asked: of two quick changes the later one is the phone's last.
        privilegedWriter.execute {
            if (!ringerFeedback.isCurrent(change)) return@execute
            val succeeded = runCatching { service.setRingerMode(target) }.getOrDefault(false)
            runOnMain {
                if (!showing || !ringerFeedback.isCurrent(change)) return@runOnMain
                if (succeeded) {
                    ringerChanged(change)
                    shizukuStatus = "Ringer changed via Shiiki"
                } else {
                    performLocalRingerChange(change)
                }
            }
        }
    }

    private fun updateAutomaticBrightness(enabled: Boolean) {
        if (!canWriteSettings) {
            openWriteSettingsAccess()
            return
        }
        val succeeded = runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (enabled) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
            )
        }.getOrDefault(false)
        if (succeeded) {
            automaticBrightness = enabled
            refreshSystemState()
        } else {
            shizukuStatus = "The phone blocked the brightness-mode change"
            showCardNote("The phone didn't allow adaptive brightness to change")
        }
    }

    /**
     * Turns Auto-rotate upside down [on] (and auto-rotate with it) or off (putting auto-rotate back
     * off if this turned it on): see [UpsideDownSwitch].
     */
    private fun toggleUpsideDown(on: Boolean) {
        when (UpsideDownSwitch.set(context, on)) {
            UpsideDownSwitch.Result.DONE -> {
                refreshLiveSettings()
                if (on && !rotationEnabled) showCardNote("Upside down is on, but auto-rotate is off")
            }
            UpsideDownSwitch.Result.NEEDS_WRITE_SETTINGS -> openWriteSettingsAccess()
            UpsideDownSwitch.Result.BLOCKED -> showCardNote("The phone didn't allow auto-rotate to change")
        }
    }

    private fun toggleRotation() {
        if (!canWriteSettings) {
            openWriteSettingsAccess()
            return
        }
        val succeeded = runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                if (rotationEnabled) 0 else 1,
            )
        }.getOrDefault(false)
        if (succeeded) {
            refreshSystemState()
        } else {
            shizukuStatus = "The phone blocked the rotation change"
            showCardNote("The phone didn't allow auto-rotate to change")
        }
    }

    private fun refreshShizukuState(bindWhenReady: Boolean) {
        shizukuRunning = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!shizukuRunning) {
            shizukuPermissionGranted = false
            controlConnection.stop()
            brightnessReadGeneration++
            brightnessLevelInitializedFromPrivileged = false
            wirelessAdbPort = null
            adbEndpointRefreshGeneration++
            shizukuStatus = "Shiiki not running · tap a protected control for Android fallback"
            return
        }
        shizukuPermissionGranted = runCatching {
            !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!shizukuPermissionGranted) {
            controlConnection.stop()
            brightnessReadGeneration++
            brightnessLevelInitializedFromPrivileged = false
            wirelessAdbPort = null
            adbEndpointRefreshGeneration++
            shizukuStatus = "Shiiki permission needed for direct toggles"
            return
        }
        val ready = runCatching { privilegedService?.asBinder()?.pingBinder() == true }
            .getOrDefault(false)
        if (!ready && privilegedService != null) controlConnection.stop()
        shizukuStatus = if (ready) "Shiiki ready" else "Shiiki connecting…"
        if (bindWhenReady) bindPrivilegedService()
    }

    private fun requestShizukuPermission() {
        refreshShizukuState(bindWhenReady = false)
        if (!shizukuRunning) return
        if (shizukuPermissionGranted) {
            bindPrivilegedService()
            return
        }
        runCatching {
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                shizukuStatus = "Allow Gesture Control inside Shiiki"
            } else {
                shizukuStatus = "Waiting for Shiiki permission…"
                // Shiiki's question is a screen of its own; the panel would hide it. The toggle
                // that asked still happens once permission is given.
                val waiting = pendingPrivilegedToggle
                dismiss()
                pendingPrivilegedToggle = waiting
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST)
            }
        }.onFailure {
            shizukuStatus = "Could not request Shiiki permission"
            showCardNote("Couldn't ask Shiiki for permission")
        }
    }

    private fun bindPrivilegedService() {
        if (!shizukuListenersRegistered || !shizukuPermissionGranted) return
        controlConnection.connect()
    }

    private fun requestPrivilegedToggle(toggle: PrivilegedToggle) {
        if (toggle == PrivilegedToggle.DND && dndChangeRunning) return
        if (toggle in pendingToggles) return
        pendingPrivilegedToggle = toggle
        pendingToggles = pendingToggles + toggle
        refreshShizukuState(bindWhenReady = false)
        when {
            !shizukuRunning -> {
                pendingPrivilegedToggle = null
                pendingToggles = pendingToggles - toggle
                openToggleFallback(toggle)
            }
            !shizukuPermissionGranted -> requestShizukuPermission()
            privilegedService == null -> bindPrivilegedService()
            else -> {
                pendingPrivilegedToggle = null
                performPrivilegedToggle(toggle)
            }
        }
    }

    private fun performPrivilegedToggle(toggle: PrivilegedToggle) {
        if (toggle == PrivilegedToggle.DND && dndChangeRunning) return
        val service = privilegedService ?: return
        if (toggle == PrivilegedToggle.DND) {
            dndObserver.refresh()
            dndChangeRunning = true
        }
        val targetEnabled = when (toggle) {
            PrivilegedToggle.WIFI -> !wifiEnabled
            PrivilegedToggle.BLUETOOTH -> !bluetoothEnabled
            PrivilegedToggle.DND -> !dndEnabled
            PrivilegedToggle.HOTSPOT -> !hotspotEnabled
            PrivilegedToggle.BATTERY_SAVER -> !batterySaverEnabled
            PrivilegedToggle.POINTER -> !pointerLocationShown
        }
        shizukuStatus = "Changing ${toggle.displayName()}…"
        pendingToggles = pendingToggles + toggle
        Thread {
            val succeeded = runCatching {
                when (toggle) {
                    PrivilegedToggle.WIFI -> service.setWifiEnabled(targetEnabled)
                    PrivilegedToggle.BLUETOOTH -> service.setBluetoothEnabled(targetEnabled)
                    PrivilegedToggle.DND -> service.setDoNotDisturbEnabled(targetEnabled)
                    PrivilegedToggle.HOTSPOT -> service.setHotspotEnabled(targetEnabled)
                    PrivilegedToggle.BATTERY_SAVER -> service.setBatterySaverEnabled(targetEnabled)
                    PrivilegedToggle.POINTER -> service.setPointerLocationShown(targetEnabled)
                }
            }.getOrDefault(false)
            runOnMain {
                if (toggle == PrivilegedToggle.DND) dndChangeRunning = false
                pendingToggles = pendingToggles - toggle
                if (!showing) {
                    // Finished after the panel closed (Shiiki's permission screen): say so.
                    if (succeeded) {
                        Toast.makeText(
                            context,
                            "${toggle.displayName()} ${if (targetEnabled) "on" else "off"}",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    return@runOnMain
                }
                if (succeeded) {
                    when (toggle) {
                        PrivilegedToggle.WIFI -> {
                            val guard = ++privilegedRefreshGeneration
                            lastAppliedWifiRefreshGeneration = guard
                            wifiAutoJoinRestrictedByHelper = false
                            wifiEnabled = targetEnabled
                            if (!targetEnabled) wifiName = null
                        }
                        PrivilegedToggle.BLUETOOTH -> bluetoothEnabled = targetEnabled
                        PrivilegedToggle.DND -> dndObserver.refresh()
                        PrivilegedToggle.HOTSPOT -> hotspotEnabled = targetEnabled
                        PrivilegedToggle.BATTERY_SAVER -> batterySaverObserver.refresh()
                        PrivilegedToggle.POINTER -> pointerLocationShown = targetEnabled
                    }
                    shizukuStatus = "${toggle.displayName()} ${if (targetEnabled) "on" else "off"}"
                    mainHandler.postDelayed(::refreshPrivilegedStates, 700L)
                } else {
                    shizukuStatus = "Could not change ${toggle.displayName()} directly"
                    showCardNote("Couldn't change ${toggle.displayName()}")
                    if (toggle == PrivilegedToggle.DND || toggle == PrivilegedToggle.BATTERY_SAVER) {
                        openToggleFallback(toggle)
                    }
                }
            }
        }.start()
    }

    private fun refreshPrivilegedStates() {
        val service = privilegedService ?: return
        val generation = ++privilegedRefreshGeneration
        Thread {
            // Wi-Fi state and SSID are fast (~2 ms) in-memory/binder calls; push them to the UI
            // immediately instead of waiting ~500 ms behind dumpsys tethering / bluetooth_manager.
            val wifiOn = runCatching { service.isWifiEnabled() }.getOrNull()
            // Older helpers lack this call; the Wi-Fi tile then says On.
            val network = runCatching { service.connectedWifiName }.getOrNull()
            if (wifiOn != null || network != null) {
                runOnMain {
                    if (!shizukuListenersRegistered || service !== privilegedService ||
                        generation < lastAppliedWifiRefreshGeneration
                    ) return@runOnMain
                    lastAppliedWifiRefreshGeneration = generation
                    if (network != null) {
                        wifiName = network.takeIf { it.isNotEmpty() }
                        wifiNameKnown = true
                    }
                    if (wifiOn != null && PrivilegedToggle.WIFI !in pendingToggles) {
                        val radioState = context.applicationContext.getSystemService(WifiManager::class.java)?.wifiState
                        val radioOff = radioState == WifiManager.WIFI_STATE_DISABLED || radioState == WifiManager.WIFI_STATE_DISABLING
                        if (radioOff) {
                            wifiAutoJoinRestrictedByHelper = false
                            wifiEnabled = false
                        } else {
                            wifiAutoJoinRestrictedByHelper = !wifiOn
                            wifiEnabled = wifiOn
                        }
                    }
                }
            }
            val otherStates = runCatching {
                booleanArrayOf(
                    service.isBluetoothEnabled(),
                    service.isHotspotEnabled(),
                )
            }.getOrNull()
            // Older helpers lack this call; the strip then shows the phone alone.
            val batteries = parseBluetoothBatteries(runCatching { service.bluetoothBatteryLevels }.getOrNull())
            Log.i("GestureQuickControls", "Connections: wifi=${network?.let { "\"$it\"" }} wifiOn=$wifiOn bluetooth audio=$bluetoothAudio")
            val overlay = runCatching { service.isRefreshRateOverlayShown }.getOrNull()
            val pointer = runCatching { service.isPointerLocationShown }.getOrNull()
            val relays = runCatching { service.watchRelays }.getOrNull()
            runOnMain {
                if (service !== privilegedService || generation < lastAppliedPrivilegedGeneration) return@runOnMain
                lastAppliedPrivilegedGeneration = generation
                if (relays != null && !watchSearching) {
                    val relay = relays.firstOrNull { !it.startsWith("$WATCH_PAIR_PORT\t") }
                    watchRelayAddress = relay?.substringBefore('\t')?.toIntOrNull()?.let { "${phoneReachableAddress()}:$it" }
                    watchTarget = relay?.substringAfter('\t', "")?.takeIf { it.isNotEmpty() }
                    if (relay == null && watchTrust.isNotEmpty()) applyWatchTrust("")
                }
                bluetoothBatteries = batteries
                if (pointer != null && PrivilegedToggle.POINTER !in pendingToggles) pointerLocationShown = pointer
                if (overlay != null && !refreshRateSwitching) refreshRateShown = overlay
                if (shizukuListenersRegistered && otherStates != null) {
                    bluetoothEnabled = otherStates[0]
                    hotspotEnabled = otherStates[1]
                    refreshSystemState()
                }
            }
        }.start()
    }

    private fun refreshAdbEndpoint() {
        val generation = ++adbEndpointRefreshGeneration
        val service = privilegedService
        Thread {
            val address = discoverAdbHostAddress()
            val port = service?.let { privileged ->
                runCatching { privileged.wirelessAdbPort }.getOrDefault(-1)
            }
            runOnMain {
                if (!showing || generation != adbEndpointRefreshGeneration ||
                    service !== privilegedService
                ) return@runOnMain
                adbHostAddress = address
                if (service != null) wirelessAdbPort = port
            }
        }.start()
    }

    /**
     * Shows or hides Android's refresh rate counter through Shiiki's helper. When the helper isn't
     * there or can't confirm this Android's call, Developer options opens on the switch instead.
     */
    private fun toggleRefreshRateOverlay() {
        if (refreshRateSwitching) return
        val service = privilegedService
        if (service == null) {
            openRefreshRateSwitch()
            return
        }
        val target = !refreshRateShown
        refreshRateSwitching = true
        // The needle moves at once; it swings back if Android says no.
        refreshRateShown = target
        Thread {
            val done = runCatching { service.setRefreshRateOverlay(target) }.getOrDefault(false)
            runOnMain {
                refreshRateSwitching = false
                if (!done) {
                    refreshRateShown = !target
                    if (showing) openRefreshRateSwitch()
                }
            }
        }.start()
    }

    private fun openRefreshRateSwitch() {
        openExternal(
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", "show_refresh_rate"),
        )
    }

    /**
     * Watch debugging: finds the watch answering on its fixed debugging port on the hotspot or
     * Wi-Fi (turning the hotspot on and waiting for the watch when none is found), relays
     * [WATCH_RELAY_PORT] on the phone to it, and shows where the Mac reaches it (a tap on the Watch
     * row copies it). A second tap stops the relay.
     */
    private fun toggleWatchDebugging() {
        val service = privilegedService ?: return
        if (watchSearching) return
        watchSearching = true
        val lit = watchRelayAddress != null
        val target = watchTarget
        Thread {
            runCatching {
                if (!lit) {
                    searchForWatch(service)
                } else if (target != null && !watchReachable(target, LIT_TILE_CHECK_MILLIS)) {
                    // Lit, but the watch is out of reach: the relay still points at a Wi-Fi the
                    // watch has left (Rohit walked out of a friend's house, 2026-10-14, and his
                    // tap only switched the dead relay off). Look for it again instead.
                    runCatching { service.stopWatchRelays() }
                    runOnMain {
                        watchRelayAddress = null
                        watchTarget = null
                        showCardNote("Watch out of reach: looking for it again")
                    }
                    searchForWatch(service)
                } else {
                    runCatching { service.stopWatchRelays() }
                    WatchHelper.stop(context)
                    val hotspotOff = hotspotBack(service)
                    runOnMain {
                        watchRelayAddress = null
                        watchTarget = null
                        applyWatchTrust("")
                        if (hotspotOff) hotspotEnabled = false
                        showCardNote(if (hotspotOff) "Watch relay and hotspot off" else "Watch relay off")
                    }
                }
            }.onFailure { Log.w("GestureWatchHelper", "Watch tile failed", it) }
            runOnMain { watchSearching = false }
        }.start()
    }

    /**
     * One tap's search. A field test (2026-10-14, phone on 5G, hotspot off, watch Wi-Fi on but
     * nothing it knew in range) failed 8 of 10 times: the phone's hotspot log shows the watch
     * joining 5 s to 2 min after the hotspot came up, because a watch with its screen off looks
     * for networks only every minute or two. So: away from Wi-Fi the hotspot goes on first and
     * the watch is asked only once it is up; on Wi-Fi the watch is asked at once, and if it stays
     * quiet (a Wi-Fi it doesn't know) the hotspot goes on and the watch is asked again. Each ask
     * makes the watch helper scan for networks at once and, if the watch's Wi-Fi is switched off,
     * switch it on for the session. Every address the watch sends meanwhile is taken; an address
     * the phone can't reach turns the hotspot on and keeps waiting. A search that gives up puts
     * the watch and the hotspot back as they were.
     */
    private fun searchForWatch(service: IPrivilegedControlService) {
        var hotspotOn = runCatching { service.isHotspotEnabled }.getOrDefault(false)
        // Turns the hotspot on and waits until it is up (about 4 s on the Pixel): asked before
        // that, the watch looked once, found nothing and only looked again a minute later.
        fun hotspot(note: String): Boolean {
            if (hotspotOn) return false
            if (!runCatching { service.setHotspotEnabled(true) }.getOrDefault(false)) return false
            hotspotOn = true
            watchHotspotByTile = true
            runOnMain {
                hotspotEnabled = true
                showCardNote(note)
            }
            val upBy = android.os.SystemClock.elapsedRealtime() + HOTSPOT_UP_MILLIS
            while (android.os.SystemClock.elapsedRealtime() < upBy && !runCatching { service.isHotspotEnabled }.getOrDefault(false)) {
                Thread.sleep(400L)
            }
            return true
        }
        if (!phoneOnWifi()) hotspot("Hotspot on: waiting for your watch")
        val asked = WatchHelper.begin(context)
        var unreachable: String? = null
        try {
            val until = android.os.SystemClock.elapsedRealtime() + WATCH_WAIT_MILLIS
            // On Wi-Fi the watch may not know (a friend's): if it stays silent for a while, offer
            // it the hotspot, which it does know.
            val hotspotBy = android.os.SystemClock.elapsedRealtime() + WATCH_QUIET_MILLIS
            while (asked) {
                val now = android.os.SystemClock.elapsedRealtime()
                val left = until - now
                if (left <= 0) break
                val answer = WatchHelper.next(if (hotspotOn) left else minOf(left, maxOf(hotspotBy - now, 1L)))
                if (answer == null) {
                    if (!hotspotOn && android.os.SystemClock.elapsedRealtime() >= hotspotBy) {
                        if (hotspot("Hotspot on: waiting for your watch to join it")) WatchHelper.again(context)
                        continue
                    }
                    if (android.os.SystemClock.elapsedRealtime() >= until) break
                    continue
                }
                if (answer.startsWith("error:") || answer.startsWith("status:")) {
                    runOnMain { showCardNote(answer.substringAfter(':')) }
                    continue
                }
                val host = answer.substringBeforeLast(':')
                val port = answer.substringAfterLast(':').toIntOrNull() ?: continue
                if (!watchReachable(answer)) {
                    // On a Wi-Fi the phone can't reach (a hotel's keeps devices apart): offer it the
                    // hotspot, which it knows, and wait for it to report from there.
                    unreachable = host
                    if (hotspot("Hotspot on: waiting for your watch to join it")) WatchHelper.again(context)
                    continue
                }
                if (runCatching { service.startWatchRelay(host, port, WATCH_RELAY_PORT) }.getOrDefault(false)) {
                    val address = "${phoneReachableAddress()}:$WATCH_RELAY_PORT"
                    runOnMain {
                        watchRelayAddress = address
                        watchTarget = answer
                        // Not copied by itself (Rohit found the clipboard pop-up jarring): the row's tap copies.
                        showCardNote("Watch at $address")
                        recallWatchTrust(host)
                    }
                    return
                }
            }
        } finally {
            WatchHelper.end(context)
        }
        if (asked) {
            // Nothing left running for a search that failed: the watch lets Wi-Fi go (and back to
            // its switch), and a hotspot the tile turned on goes off.
            WatchHelper.stop(context)
            val hotspotOff = hotspotBack(service)
            runOnMain {
                if (hotspotOff) hotspotEnabled = false
                showCardNote(
                    unreachable?.let { "Watch is on $it, out of the phone's reach: join it to the phone's hotspot" }
                        ?: "Watch didn't come onto Wi-Fi: check it knows the phone's hotspot",
                )
            }
            return
        }
        // No watch helper answered (not installed, or the watch isn't connected): look for a watch
        // listening on the fixed port 5555 on the hotspot or Wi-Fi.
        hotspot("Hotspot on: looking for your watch")
        var targets = emptyList<String>()
        val until = android.os.SystemClock.elapsedRealtime() + WATCH_SCAN_MILLIS
        while (targets.isEmpty() && android.os.SystemClock.elapsedRealtime() < until) {
            targets = runCatching { service.findWatchDebugTargets().toList() }.getOrElse { emptyList() }
            if (targets.isEmpty()) Thread.sleep(3_000L)
        }
        val started = targets.take(WATCH_RELAY_MAX).mapIndexedNotNull { index, line ->
            val host = line.substringBefore('\t')
            val listen = WATCH_RELAY_PORT + index
            if (runCatching { service.startWatchRelay(host, WatchRelays.WATCH_ADB_PORT, listen) }.getOrDefault(false)) listen else null
        }
        val address = started.firstOrNull()?.let { "${phoneReachableAddress()}:$it" }
        val hotspotOff = address == null && hotspotBack(service)
        runOnMain {
            if (hotspotOff) hotspotEnabled = false
            watchRelayAddress = address
            watchTarget = targets.firstOrNull()?.substringBefore('\t')?.let { "$it:${WatchRelays.WATCH_ADB_PORT}" }.takeIf { address != null }
            showCardNote(
                when {
                    address != null -> if (started.size > 1) "${started.size} devices from $address" else "Watch at $address"
                    targets.isNotEmpty() -> "Found the watch but couldn't relay to it"
                    else -> "No watch answered: is the watch helper installed and the watch connected?"
                },
            )
        }
    }

    /** Whether the phone reaches the watch's "ip:port". Off the main thread. */
    private fun watchReachable(answer: String, timeoutMillis: Int = 2_500): Boolean {
        val port = answer.substringAfterLast(':').toIntOrNull() ?: return false
        return runCatching {
            java.net.Socket().use { it.connect(java.net.InetSocketAddress(answer.substringBeforeLast(':'), port), timeoutMillis) }
        }.isSuccess
    }

    /** Turns off a hotspot the Watch tile turned on; true if it did. Off the main thread. */
    private fun hotspotBack(service: IPrivilegedControlService): Boolean {
        if (!watchHotspotByTile) return false
        watchHotspotByTile = false
        return runCatching { service.setHotspotEnabled(false) }.getOrDefault(false)
    }

    /** Whether the phone itself is on a Wi-Fi network (not only the hotspot it shares). */
    private fun phoneOnWifi(): Boolean {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        return runCatching {
            @Suppress("DEPRECATION")
            cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true }
        }.getOrDefault(false)
    }

    /**
     * The watch helper said where it is now (its debugging port changes whenever it rejoins
     * Wi-Fi): while the relay runs, point it at the new address. Called on any thread.
     */
    private fun onWatchAddress(answer: String) = runOnMain {
        if (watchRelayAddress == null || watchSearching || answer.startsWith("error:") || answer.startsWith("status:") || answer == watchTarget) return@runOnMain
        if (privilegedService == null) {
            pendingWatchAddress = answer
            refreshShizukuState(bindWhenReady = true)
        } else {
            followWatch(answer)
        }
    }

    private fun followWatch(answer: String) {
        val service = privilegedService ?: return
        val host = answer.substringBeforeLast(':')
        val port = answer.substringAfterLast(':').toIntOrNull() ?: return
        Thread {
            val moved = runCatching { service.startWatchRelay(host, port, WATCH_RELAY_PORT) }.getOrDefault(false)
            Log.i("GestureWatchHelper", "Relay ${if (moved) "moved" else "could not move"} to $answer")
            runOnMain {
                if (moved && watchRelayAddress != null) watchTarget = answer
            }
        }.start()
    }

    /** Hands the Watch relay our listener, and picks up what it already knows. */
    private fun listenToWatchRelay() {
        val service = privilegedService ?: return
        Thread {
            // Older helpers lack these calls.
            runCatching { service.setWatchRelayListener(watchRelayListener) }
                .onFailure { Log.w("GestureWatchHelper", "Helper can't report watch trust", it) }
            val state = runCatching { service.watchRelayTrust }.getOrNull()
            if (state != null) runOnMain { if (state != watchTrust) applyWatchTrust(state) }
        }.start()
    }

    /** The relay saw the watch turn the Mac away ("refused:...") or let it in again ("trusted"). */
    private fun applyWatchTrust(state: String) {
        val was = watchTrust
        watchTrust = state
        Log.i("GestureWatchHelper", "Watch trust: ${state.ifEmpty { "nothing to say" }}")
        val refused = WatchTrustCheck.parseRefused(state)
        val remembered = context.getSharedPreferences(WATCH_TRUST_PREFS, Context.MODE_PRIVATE)
        when {
            refused != null && refused.first > 0 -> remembered.edit().putLong(WATCH_REFUSED_AT, refused.second).apply()
            state == "trusted" -> remembered.edit().remove(WATCH_REFUSED_AT).apply()
        }
        if (refused == null) endWatchPairing()
        when {
            refused != null -> {
                if (!watchPairing) WatchTrust.refused(context, refused.first, refused.second)
                if (!was.startsWith("refused:") && showing) showCardNote(WatchTrust.TITLE)
            }
            state == "trusted" -> if (was.startsWith("refused:")) {
                WatchTrust.trusted(context)
                if (showing) showCardNote("Mac connected to the watch again")
            }
            else -> WatchTrust.clear(context)
        }
    }

    private fun endWatchPairing() {
        watchPairing = false
        watchPairCode = null
        watchPairRelayed = false
        watchPairCommand = null
    }

    /**
     * The tile just came on: if the watch turned the Mac away last time and never let it back in,
     * say so now instead of waiting for the next agent's `adb connect` to fail.
     */
    private fun recallWatchTrust(host: String) {
        if (watchTrust.isNotEmpty()) return
        val at = context.getSharedPreferences(WATCH_TRUST_PREFS, Context.MODE_PRIVATE).getLong(WATCH_REFUSED_AT, 0L)
        if (at > 0L) applyWatchTrust("refused:0:$at:$host")
    }

    /** The watch's reader sent its pairing code (and the pairing address, when on screen). */
    private fun onWatchPairing(code: String, address: String?) {
        if (!watchPairing) return
        watchPairCode = code
        val service = privilegedService
        val host = address?.substringBeforeLast(':')
        val port = address?.substringAfterLast(':')?.toIntOrNull()
        if (watchPairRelayed || service == null || host == null || port == null) {
            showWatchPairing()
            return
        }
        Thread {
            val relayed = runCatching { service.startWatchRelay(host, port, WATCH_PAIR_PORT) }.getOrDefault(false)
            Log.i("GestureWatchHelper", "Relay to the pairing port from the watch's screen: $relayed")
            runOnMain {
                if (relayed) watchPairRelayed = true
                showWatchPairing()
            }
        }.start()
    }

    private fun showWatchPairing() {
        if (!watchPairing || !watchPairRelayed) return
        val phone = phoneReachableAddress()
        val pair = "$phone:$WATCH_PAIR_PORT"
        val connect = "$phone:$WATCH_RELAY_PORT"
        watchPairCommand = WatchTrust.pairCommand(pair, connect, watchPairCode).trim()
        WatchTrust.pairReady(context, pair, connect, watchPairCode)
        if (showing && watchPairCode != null) showCardNote("Watch pairing ready: tap the Watch row to copy")
    }

    /**
     * Opens Developer options on the watch (its helper can't go straight to Wireless debugging),
     * then waits for the watch to show its pairing code and relays [WATCH_PAIR_PORT] to the
     * pairing port it announces, so the Mac can `adb pair` through the phone from anywhere.
     */
    private fun openPairingOnWatch() {
        if (watchPairing) {
            WatchTrust.opening(context)
            Thread { runCatching { WatchHelper.pair(context) } }.start()
            return
        }
        val host = WatchTrustCheck.parseRefused(watchTrust)?.third ?: watchTarget?.substringBeforeLast(':')
        endWatchPairing()
        watchPairing = true
        WatchTrust.opening(context)
        if (showing) showCardNote("Opening Developer options on the watch")
        Thread {
            val asked = runCatching { WatchHelper.pair(context) }.getOrDefault(false)
            Log.i("GestureWatchHelper", "Asked the watch to open pairing: $asked; looking for its pairing port at $host")
            val port = host?.let { WatchPort.pairingPort(it, WATCH_PAIR_WAIT_MILLIS) }
            val service = privilegedService
            // The watch's screen may already have given the port and the relay is up.
            val relayed = watchPairRelayed || port != null && service != null &&
                runCatching { service.startWatchRelay(host, port, WATCH_PAIR_PORT) }.getOrDefault(false)
            Log.i("GestureWatchHelper", "Watch pairing port: ${port ?: "none"}, relayed=$relayed")
            runOnMain {
                if (!watchPairing) return@runOnMain
                if (relayed) watchPairRelayed = true
                if (watchPairRelayed) {
                    showWatchPairing()
                } else {
                    endWatchPairing()
                    WatchTrust.pairNotFound(context)
                }
            }
        }.start()
    }

    private fun copyWatchAddress(address: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Watch ADB address", address))
    }

    private fun copyAdbEndpoint(endpoint: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Wireless ADB endpoint", endpoint))
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
            Toast.makeText(context, "Copied $endpoint", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openToggleFallback(toggle: PrivilegedToggle) {
        when (toggle) {
            PrivilegedToggle.WIFI -> openInternetControls()
            PrivilegedToggle.BLUETOOTH -> openExternal(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            PrivilegedToggle.DND -> {
                if (!openExternal(Intent("android.settings.ZEN_MODE_SETTINGS"))) {
                    openExternal(Intent(Settings.ACTION_SOUND_SETTINGS))
                }
            }
            PrivilegedToggle.HOTSPOT -> openHotspotControls()
            PrivilegedToggle.BATTERY_SAVER -> openExternal(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
            PrivilegedToggle.POINTER -> openExternal(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        }
    }

    private fun PrivilegedToggle.displayName(): String = when (this) {
        PrivilegedToggle.WIFI -> "Wi-Fi"
        PrivilegedToggle.BLUETOOTH -> "Bluetooth"
        PrivilegedToggle.DND -> "Do Not Disturb"
        PrivilegedToggle.HOTSPOT -> "Mobile hotspot"
        PrivilegedToggle.BATTERY_SAVER -> "Battery Saver"
        PrivilegedToggle.POINTER -> "Pointer location"
    }

    private fun openWriteSettingsAccess() {
        openExternal(
            Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                "package:${context.packageName}".toUri(),
            ),
        )
    }

    private fun openInternetControls() {
        val action = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Settings.Panel.ACTION_INTERNET_CONNECTIVITY
        } else {
            Settings.ACTION_WIFI_SETTINGS
        }
        openExternal(Intent(action))
    }

    private fun openHotspotControls() {
        if (!openExternal(Intent("android.settings.TETHER_SETTINGS"))) {
            openExternal(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        }
    }

    private fun openCastControls() {
        openExternal(Intent(Settings.ACTION_CAST_SETTINGS))
    }

    private fun openExternal(intent: Intent): Boolean {
        val launchIntent = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        dismiss()
        return runCatching { context.startActivity(launchIntent) }.isSuccess
    }

    private fun takeScreenshot() {
        dismiss()
        mainHandler.postDelayed(onScreenshot, 70L)
    }

    /** The panel goes, then the dock's look strip comes up over the home screen (going Home first if needed). */
    private fun openDockLooks() {
        val fromLeft = openedFromLeft
        dismiss()
        mainHandler.postDelayed({ onDockLooks(fromLeft) }, 70L)
    }

    /** The panel goes, then keyboard looks comes up over the keyboard (which stays up under the panel). */
    private fun openKeyboardLooks() {
        val fromLeft = openedFromLeft
        dismiss()
        mainHandler.postDelayed({ onKeyboardLooks(fromLeft) }, 70L)
    }

    /** The panel goes, then pill looks comes up above the navigation pill, over what was under the panel. */
    private fun openPillLooks() {
        val fromLeft = openedFromLeft
        dismiss()
        mainHandler.postDelayed({ onPillLooks(fromLeft) }, 70L)
    }

    /** The panel goes, then unlock looks comes up over the home screen (going Home first if needed). */
    private fun openUnlockLooks() {
        val fromLeft = openedFromLeft
        dismiss()
        mainHandler.postDelayed({ onUnlockLooks(fromLeft) }, 70L)
    }

    /**
     * Starts a recording once the panel has gone (so it isn't in the video), or stops the one
     * running. The shell helper records, so it needs Shiiki like the other helper toggles.
     */
    /** Test hook (`screen-record start|stop` on phones using the shell recorder): the Record tile's tap. */
    fun toggleScreenRecordingForTest() = toggleScreenRecording()

    private fun toggleScreenRecording() {
        if (screenRecording) {
            stopScreenRecording()
            return
        }
        if (screenRecordStarting && startingRequest != 0 && ProjectionScreenRecorder.usedOnThisPhone()) {
            cancelScreenRecordStart()
            return
        }
        if (ProjectionScreenRecorder.usedOnThisPhone()) {
            // Oppo and OnePlus: ColorOS/OxygenOS will not let the shell's recorder write a file; Android's screen capture asks first.
            // Through Shiiki, Android is told once not to ask (its own switch); without Shiiki it asks each time.
            val helper = privilegedService
            val showTouches = GestureControlPreferences.screenRecordShowTouches(GestureControlPreferences.preferences(context))
            dismiss()
            // Show taps is taken only once Android gives the capture (however late he answers its prompt).
            ProjectionScreenRecorder.onConsent = ::screenCaptureConsent
            ProjectionScreenRecorder.onRequestEnded = ::endScreenRecordRequest
            val request = ProjectionScreenRecorder.newRequest()
            Log.i("GestureScreenRecord", "Record tapped: request $request (Show touches ${if (showTouches) "on" else "off"})")
            liveRequests += request
            startingRequest = request
            ProjectionScreenRecorder.tileRequest = request
            touchesWantedFor = if (showTouches) request else 0
            screenRecordStarting = true
            val shareToken = android.os.Binder()
            shareTokens[request] = shareToken
            // An unanswered capture prompt never leaves protection off for long: if Android hasn't given the
            // capture in time, the request expires (a late answer records nothing) and protection comes back.
            mainHandler.postDelayed({
                if (request in liveRequests && request !in consentedRequests) {
                    Log.w("GestureScreenRecord", "Request $request: no capture after ${SHARE_PROTECTION_WAIT_MILLIS / 1000} s, expired")
                    ProjectionScreenRecorder.stopRequest(context, request)
                    endScreenRecordRequest(request)
                    Toast.makeText(context, "Screen recording didn't start. Tap Record again.", Toast.LENGTH_LONG).show()
                }
            }, SHARE_PROTECTION_WAIT_MILLIS)
            Thread {
                // Protected apps show in the recording only when this is off before the capture starts.
                val first = helper?.let { runCatching { it.holdScreenShareProtectionOff(shareToken) } }
                val shareOff = first?.getOrNull() == true
                runOnMain {
                    Log.i("GestureScreenRecord", "Request $request: screen-share protection ${if (shareOff) "held off" else "not held off"}")
                    val live = request in liveRequests
                    when {
                        shareOff && !live -> {
                            shareTokens.remove(request)
                            letGoOfShareProtection(request, shareToken)
                        }
                        // A lost reply may still have changed it: the token stays for the request's cleanup.
                        !shareOff -> refuseStart(request, helperMissing = helper == null, keepToken = first?.isFailure == true)
                    }
                }
                if (!shareOff) return@Thread
                val allowed = runCatching { helper?.allowScreenCaptureWithoutAsking() }.getOrNull() == true
                Log.d("GestureScreenRecord", "Screen capture without asking: $allowed (request $request)")
                SystemClock.sleep(SCREEN_RECORD_START_DELAY_MILLIS)
                // A helper that restarted meanwhile has put protection back: hold it again, same token, through
                // whichever helper is connected now, right before Android is asked.
                val now = privilegedService ?: helper
                val again = runCatching { now?.holdScreenShareProtectionOff(shareToken) }
                runOnMain {
                    if (request != startingRequest) {
                        Log.i("GestureScreenRecord", "Start cancelled before asking for the capture")
                        // Cancelled while this hold was on its way (maybe to a new helper): let it go again.
                        queueRelease("Request $request screen-share protection (late)") { it.releaseScreenShareProtectionHeldBy(shareToken) }
                        return@runOnMain
                    }
                    if (again.getOrNull() != true) {
                        Log.w("GestureScreenRecord", "Request $request: screen-share protection lost before the capture")
                        refuseStart(request, helperMissing = now == null, keepToken = true)
                        return@runOnMain
                    }
                    ProjectionScreenRecorder.requestStart(context, request)
                }
            }.start()
            return
        }
        val service = privilegedService
        if (service == null || screenRecordingBusy) {
            refreshShizukuState(bindWhenReady = true)
            showCardNote("Screen recording needs Shiiki")
            return
        }
        screenRecordingBusy = true
        dismiss()
        val path = ScreenRecordingState.newFilePath()
        val showTouches = GestureControlPreferences.screenRecordShowTouches(GestureControlPreferences.preferences(context))
        mainHandler.postDelayed({
            Thread {
                val started = runCatching {
                    val ok = if (showTouches) {
                        service.startScreenRecordingShowingTouches(path, true)
                    } else {
                        service.startScreenRecording(path)
                    }
                    if (ok) service.screenRecordingStartedAt else 0L
                }.getOrDefault(0L)
                val touchesMissing = showTouches && started != 0L &&
                    runCatching { !service.isScreenRecordingShowingTouches }.getOrDefault(true)
                runOnMain {
                    screenRecordingBusy = false
                    ScreenRecordingState.update(started)
                    when {
                        started == 0L ->
                            Toast.makeText(context, "Couldn't start screen recording", Toast.LENGTH_SHORT).show()
                        touchesMissing -> {
                            Log.w("GestureScreenRecord", "Recording without touches: Show taps could not be switched on")
                            Toast.makeText(context, "Recording, but without touches: couldn't switch them on", Toast.LENGTH_LONG).show()
                        }
                    }
                    if (started != 0L) watchScreenRecording()
                }
            }.start()
        }, SCREEN_RECORD_START_DELAY_MILLIS)
    }

    /** Stops the running recording (the tile or the timer pill); the video lands in Movies. */
    fun stopScreenRecording() {
        if (ProjectionScreenRecorder.usedOnThisPhone()) {
            ProjectionScreenRecorder.stop(context)
            return
        }
        val service = privilegedService
        if (service == null) {
            Log.i("GestureScreenRecord", "Stop asked before the helper is connected: stopping once it connects")
            pendingScreenRecordingStop = true
            refreshShizukuState(bindWhenReady = true)
            return
        }
        if (screenRecordingBusy) {
            Log.i("GestureScreenRecord", "Stop asked while the last start or stop is still running: ignored")
            return
        }
        Log.i("GestureScreenRecord", "Stop asked")
        screenRecordingBusy = true
        Thread {
            val saved = runCatching { service.stopScreenRecording() }
            val still = runCatching { service.screenRecordingStartedAt }.getOrDefault(0L)
            runOnMain {
                screenRecordingBusy = false
                ScreenRecordingState.update(still)
                val message = when {
                    saved.isFailure -> "Couldn't stop screen recording"
                    saved.getOrNull() != null -> "Screen recording saved to Movies"
                    else -> "No screen recording was running"
                }
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    /**
     * While a recording runs, asks the helper every few seconds whether it still does, so a recorder that
     * ended by itself (storage full) takes the timer chip away instead of leaving it counting.
     */
    private val screenRecordingWatch = object : Runnable {
        override fun run() {
            if (!ScreenRecordingState.recording) {
                watchingScreenRecording = false
                return
            }
            refreshScreenRecording()
            mainHandler.postDelayed(this, SCREEN_RECORD_WATCH_MILLIS)
        }
    }
    private var watchingScreenRecording = false

    private fun watchScreenRecording() {
        if (watchingScreenRecording) return
        watchingScreenRecording = true
        mainHandler.postDelayed(screenRecordingWatch, SCREEN_RECORD_WATCH_MILLIS)
    }

    /** Reads whether the helper is recording, e.g. after the app restarted mid-recording. */
    private fun refreshScreenRecording() {
        if (ProjectionScreenRecorder.usedOnThisPhone()) {
            if (!screenRecordingBusy) ScreenRecordingState.update(if (ProjectionScreenRecorder.recording) ScreenRecordingState.startedAt else 0L)
            return
        }
        val service = privilegedService ?: return
        Thread {
            val started = runCatching { service.screenRecordingStartedAt }.getOrNull() ?: return@Thread
            runOnMain {
                if (!screenRecordingBusy) ScreenRecordingState.update(started)
                // Adopted after the app restarted mid-recording: watched from now on too.
                if (started != 0L) watchScreenRecording()
            }
        }.start()
    }

    private fun showBtDeviceList() {
        if (showBtDeviceList) {
            closeDetails()
            return
        }
        closeDetails()
        checkBtConnectPermission()
        showBtDeviceList = true
        if (bluetoothEnabled) loadBtDevices()
    }

    /** Opens the Wi-Fi list in the card, or Android's internet panel without Shiiki. */
    private fun showWifiList() {
        if (showWifiList) {
            closeDetails()
            return
        }
        if (privilegedService == null) {
            openInternetControls()
            return
        }
        closeDetails()
        showWifiList = true
        wifiNetworks = emptyList()
        if (wifiEnabled) loadWifiNetworks(rescans = true)
    }

    /**
     * Reads the networks through Shiiki. A fresh scan takes a second or two to arrive, so with
     * [rescans] it reads again as the results come in.
     */
    private fun loadWifiNetworks(rescans: Boolean = false) {
        val service = privilegedService ?: return
        val generation = ++wifiLoadGeneration
        if (wifiNetworks.isEmpty()) wifiNetworksLoading = true
        fun read() = Thread {
            val networks = parseWifiNetworks(runCatching { service.wifiNetworks }.getOrNull())
            runOnMain {
                if (!showing || !showWifiList) return@runOnMain
                // Only the newest read counts: it fills the list and settles a join in progress.
                val newest = generation == wifiLoadGeneration
                if (newest) {
                    wifiNetworks = networks
                    wifiNetworksLoading = false
                }
                settleWifiJoin(networks, newest)
            }
        }.start()
        read()
        if (rescans) {
            listOf(1_800L, 4_500L).forEach { delay ->
                mainHandler.postDelayed({ if (generation == wifiLoadGeneration && showWifiList) read() }, delay)
            }
        }
    }

    /**
     * Joins [network]: a saved or open one at once; a locked one never joined needs its
     * password, which is typed in Android's own Wi-Fi screen.
     */
    private fun joinWifiNetwork(network: WifiNetwork) {
        if (network.connected || wifiJoining != null) return
        val service = privilegedService ?: return
        if (network.savedId < 0 && network.security == WifiNetwork.Security.SECURED) {
            openExternal(Intent(Settings.ACTION_WIFI_SETTINGS))
            return
        }
        wifiJoining = network.ssid
        wifiJoinSession = detailSession
        // Each tap has its own token: an older tap's refusal or timeout never ends a newer one,
        // and a list that was about to close itself after an earlier pick stays for this one.
        val token = ++wifiJoinToken
        pickCloseToken++
        Thread {
            val accepted = runCatching {
                if (network.savedId >= 0) {
                    service.connectSavedWifiNetwork(network.savedId)
                } else {
                    service.connectOpenWifiNetwork(network.ssid, network.security == WifiNetwork.Security.OWE)
                }
            }.getOrDefault(false)
            runOnMain {
                // Only for this tap, still waiting in the list it was made in: a refusal that
                // comes after leaving the list (or after a newer tap) shows nothing.
                if (accepted || !wifiJoinPending(token) || wifiJoining != network.ssid) return@runOnMain
                wifiJoining = null
                Log.i("GestureQuickControls", "Couldn't join ${network.ssid}: refused")
                showCardNote("Couldn't join ${network.ssid}")
            }
        }.start()
        // Joining takes a few seconds; read the list as it settles. From the deadline on, the
        // newest read decides (settleWifiJoin): joined (the list closes itself) or "Couldn't join".
        listOf(2_000L, 5_000L).forEach { delay ->
            mainHandler.postDelayed({ if (wifiJoinPending(token)) loadWifiNetworks() }, delay)
        }
        mainHandler.postDelayed({
            if (!wifiJoinPending(token)) return@postDelayed
            wifiJoinDeadlinePassed = token
            loadWifiNetworks()
        }, WIFI_JOIN_TIMEOUT_MILLIS)
    }

    /** The tap [token] is still waiting for its network, in the list it was made in. */
    private fun wifiJoinPending(token: Int): Boolean =
        showing && showWifiList && token == wifiJoinToken && wifiJoining != null && wifiJoinSession == detailSession

    /**
     * The one place a Wi-Fi join ends, from the newest read of the networks: joined (the tick
     * shows, then the list goes back to the controls by itself) or, once the tap's deadline has
     * passed, "Couldn't join". Before the deadline a read without it changes nothing.
     */
    private fun settleWifiJoin(networks: List<WifiNetwork>, newestRead: Boolean) {
        val joining = wifiJoining?.takeIf { wifiJoinPending(wifiJoinToken) }
        val outcome = wifiJoinOutcome(
            joining,
            networks.filter { it.connected }.mapTo(hashSetOf()) { it.ssid },
            deadlinePassed = wifiJoinDeadlinePassed == wifiJoinToken,
            newestRead = newestRead,
        )
        when (outcome) {
            WifiJoinOutcome.JOINED -> {
                wifiJoining = null
                closeListAfterPick(wifiJoinSession, "Joined $joining")
            }
            WifiJoinOutcome.FAILED -> {
                wifiJoining = null
                Log.i("GestureQuickControls", "Couldn't join $joining: not connected at the deadline")
                showCardNote("Couldn't join $joining")
            }
            WifiJoinOutcome.NONE, WifiJoinOutcome.WAIT -> Unit
        }
    }

    private fun checkBtConnectPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            btConnectPermissionGranted = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            btConnectPermissionGranted = true
        }
    }

    private fun openBtPermissionSettings() {
        // openExternal closes the panel first, so the settings screen isn't hidden under it.
        openExternal(
            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData("package:${context.packageName}".toUri()),
        )
    }

    private fun loadBtDevices() {
        if (!btConnectPermissionGranted) return
        val generation = ++btDeviceLoadGeneration
        btDevicesLoading = true
        Thread {
            val devices = PairedBluetoothDeviceLoader(context).load()
            runOnMain {
                if (!showing || !showBtDeviceList || generation != btDeviceLoadGeneration) {
                    return@runOnMain
                }
                checkBtConnectPermission()
                btDevices = devices
                btDevicesLoading = false
                readConnectedBtDevices()
            }
        }.start()
    }

    private fun connectBtDevice(device: PairedBluetoothDevice) {
        // One attempt at a time: a second tap while connecting would race the first result.
        if (!btConnectPermissionGranted || btConnectingAddress != null) return
        btConnectingAddress = device.address
        btResultAddress = null
        val session = detailSession
        // A list about to close itself after an earlier pick stays for this one.
        pickCloseToken++
        val service = privilegedService
        if (service == null) {
            Log.i(BT_TAG, "Connecting ${device.name}: no Shiiki helper, trying A2DP alone")
            connectBtDeviceDirect(device)
            return
        }
        // A2DP's connect is a system API that apps may no longer call (it needs
        // BLUETOOTH_PRIVILEGED); the helper runs as the shell, which holds it, and connects every
        // profile the earbuds offer, as Settings does.
        btConnectExecutor.execute {
            val started = SystemClock.elapsedRealtime()
            val accepted = runCatching { service.setActiveAudioDevice(device.address) }
                .onFailure { Log.w(BT_TAG, "Connecting ${device.name} through the helper failed", it) }
                .getOrNull()
            if (accepted == null) {
                mainHandler.post { connectBtDeviceDirect(device) }
                return@execute
            }
            // For an audio device the tap means "play through it": done only once it is the
            // active audio device, not merely connected (sound could stay on the speaker).
            val judge = BluetoothConnectJudge(device)
            var askedAgain = false
            if (accepted) {
                val deadline = started + BT_CONNECT_TIMEOUT_MILLIS
                var connectedAt = 0L
                while (SystemClock.elapsedRealtime() < deadline) {
                    if (judge.read(runCatching { service.audioOutputDevices }.getOrNull())) break
                    val now = SystemClock.elapsedRealtime()
                    if (judge.connected && connectedAt == 0L) connectedAt = now
                    if (judge.soundElsewhere && !askedAgain && now - connectedAt >= BT_ACTIVE_GRACE_MILLIS) {
                        // Connected but Android kept the sound elsewhere: ask once to move it.
                        askedAgain = true
                        runCatching { service.setActiveAudioDevice(device.address) }
                    }
                    SystemClock.sleep(BT_CONNECT_POLL_MILLIS)
                }
            }
            val done = judge.done(accepted)
            val closesList = judge.closesList(accepted)
            val audio = judge.audio
            val connected = judge.connected
            val active = judge.active
            Log.i(
                BT_TAG,
                "Connecting ${device.name} through the helper: asked=$accepted, audio=$audio, " +
                    "connected=$connected, active=$active, askedAgain=$askedAgain " +
                    "after ${SystemClock.elapsedRealtime() - started} ms",
            )
            mainHandler.post {
                finishBtConnect(device.address, done)
                // Read as connected (and, for earbuds, playing through them): the tick shows, then
                // the list goes back to the controls by itself. Never for a list opened since the tap.
                if (closesList) closeListAfterPick(session, "Connected ${device.name}")
                if (audio && connected && !active) {
                    Toast.makeText(
                        context,
                        "${device.name} connected, but Android kept the sound elsewhere",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                readConnectedBtDevices()
            }
        }
    }

    /** Marks which paired devices are connected now, as the helper reads them. */
    private fun readConnectedBtDevices() {
        val service = privilegedService ?: run {
            Log.i(BT_TAG, "Connected devices not read: no Shiiki helper")
            btConnectedAddresses = emptySet()
            return
        }
        Thread {
            val outputs = parseAudioOutputDevices(runCatching { service.audioOutputDevices }.getOrNull())
            val connected = outputs.filter { it.connected }.mapTo(hashSetOf()) { it.address }
            Log.i(BT_TAG, "Helper reads ${outputs.size} audio devices, ${connected.size} connected")
            runOnMain { if (service === privilegedService) btConnectedAddresses = connected }
        }.start()
    }

    private fun connectBtDeviceDirect(device: PairedBluetoothDevice) {
        val adapter = runCatching {
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        }.getOrNull()
        if (adapter == null) {
            finishBtConnect(device.address, connected = false)
            return
        }
        val proxyLock = Any()
        var proxy: BluetoothA2dp? = null
        var gaveUp = false
        val proxyReady = CountDownLatch(1)
        val callback = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, connectedProxy: BluetoothProfile) {
                val a2dp = connectedProxy as? BluetoothA2dp
                val accepted = synchronized(proxyLock) {
                    if (!gaveUp) proxy = a2dp
                    !gaveUp
                }
                if (!accepted) {
                    // The attempt already timed out; never leak a late profile connection.
                    runCatching { adapter.closeProfileProxy(BluetoothProfile.A2DP, connectedProxy) }
                    return
                }
                a2dp?.let {
                    runCatching {
                        val target = adapter.getRemoteDevice(device.address)
                        it.javaClass.getMethod("connect", BluetoothDevice::class.java)
                            .invoke(it, target)
                    }
                }
                proxyReady.countDown()
            }

            override fun onServiceDisconnected(profile: Int) {
                proxyReady.countDown()
            }
        }
        val requested = runCatching {
            adapter.getProfileProxy(context, callback, BluetoothProfile.A2DP)
        }.getOrDefault(false)
        if (!requested) {
            // Bluetooth off or restarting: Android will never call back, so fail now.
            finishBtConnect(device.address, connected = false)
            return
        }
        btConnectExecutor.execute {
            val deadline = SystemClock.elapsedRealtime() + BT_CONNECT_TIMEOUT_MILLIS
            var connected = false
            var connectedAlready = false
            var firstLook = true
            if (proxyReady.await(BT_CONNECT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) {
                val a2dp = synchronized(proxyLock) { proxy }
                val target = runCatching { adapter.getRemoteDevice(device.address) }.getOrNull()
                while (a2dp != null && target != null && SystemClock.elapsedRealtime() < deadline) {
                    val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        ContextCompat.checkSelfPermission(
                            context,
                            android.Manifest.permission.BLUETOOTH_CONNECT,
                        ) == PackageManager.PERMISSION_GRANTED
                    if (!permitted) break
                    val state = runCatching { a2dp.getConnectionState(target) }
                        .getOrDefault(BluetoothProfile.STATE_DISCONNECTED)
                    if (state == BluetoothProfile.STATE_CONNECTED) {
                        // Connected from the first look: the app's own connect proves nothing, and
                        // without the helper it cannot tell or set where sound plays.
                        connectedAlready = firstLook
                        connected = true
                        break
                    }
                    firstLook = false
                    SystemClock.sleep(BT_CONNECT_POLL_MILLIS)
                }
            }
            val openProxy = synchronized(proxyLock) {
                gaveUp = true
                proxy.also { proxy = null }
            }
            openProxy?.let { runCatching { adapter.closeProfileProxy(BluetoothProfile.A2DP, it) } }
            Log.i(BT_TAG, "Connecting ${device.name} by A2DP alone: connected=$connected, already=$connectedAlready")
            mainHandler.post {
                if (directConnectOutcome(connected) == DirectConnectOutcome.UNCONFIRMED) {
                    // Connected, however it came about: without the helper where sound plays can't
                    // be read, so no tick, only what is known.
                    if (btConnectingAddress == device.address) btConnectingAddress = null
                    Toast.makeText(
                        context,
                        "${device.name} connected · sound output not confirmed (needs Shiiki)",
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    finishBtConnect(device.address, connected = false)
                }
            }
        }
    }

    private fun finishBtConnect(address: String, connected: Boolean) {
        if (btConnectingAddress == address) btConnectingAddress = null
        val result = address to connected
        btResultAddress = result
        // Clear only this result, never a newer one from a later tap.
        mainHandler.postDelayed({ if (btResultAddress == result) btResultAddress = null }, 2000L)
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}

internal fun shouldDismissFloatingPanelForSystemBroadcast(action: String?): Boolean =
    action == Intent.ACTION_SCREEN_OFF || action == Intent.ACTION_CLOSE_SYSTEM_DIALOGS

internal fun shouldDismissQuickControlsForOutsideTouch(
    action: Int,
    rawX: Float,
    rawY: Float,
    panelBounds: Rect,
): Boolean =
    action == MotionEvent.ACTION_OUTSIDE &&
        rawX.isFinite() && rawY.isFinite() &&
        panelBounds.width > 0f && panelBounds.height > 0f &&
        // System-owned touches can have coordinates redacted to (0, 0). That still falls
        // outside our centered panel. Same-app events retain coordinates, allowing us to
        // protect sliders and toolbar buttons if an OEM misclassifies an interior touch.
        !panelBounds.contains(Offset(rawX, rawY))

/**
 * Counts the windows the kept panels have added. A kept window never moves in the z-order, so the
 * handles and the feedback layer only need re-adding above the panels after a new one went in.
 */
internal object KeptPanelWindows {
    var added = 0
        private set

    fun noteAdded() {
        added += 1
    }
}

/** A floating panel kept between opens: invisible, and out of the way of every touch. */
internal fun hideKeptPanelWindow(params: WindowManager.LayoutParams) = params.apply {
    alpha = 0f
    PipComposition.clear(this)
    flags = (flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) and
        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()
}

internal class OverlayViewTreeOwners :
    LifecycleOwner,
    SavedStateRegistryOwner,
    ViewModelStoreOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    init {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    fun resume() {
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    /** Hidden but kept: stops recomposing and anything that listens only while shown. */
    fun pause() {
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
        }
    }

    fun destroy() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}

/** The Pixel 11 Pro's screen width in dp, where Quick Controls' column was designed (1080 px at 420 dpi). */
internal const val QUICK_CONTROL_REFERENCE_SCREEN_DP = 1080f / 2.625f

/**
 * Tall and Compact's width: [share] of the screen, but never narrower than it is on the Pixel
 * 11 Pro in dp, since the tiles and sliders inside are fixed in dp. A phone whose screen is
 * narrower in dp (the Oppo at 480 dpi is 360 dp wide) got a column 34 dp narrower around the
 * same contents, so names were cut off and everything looked large (2026-10-05). It never takes
 * more than 75% of the screen or [maxPx].
 */
internal fun quickControlColumnWidthPx(screenWidthPx: Int, density: Float, share: Float, maxPx: Int): Int {
    val shareOfScreen = (screenWidthPx * share).toInt()
    val pixelSize = (share * QUICK_CONTROL_REFERENCE_SCREEN_DP * density).toInt()
    return minOf(maxOf(shareOfScreen, pixelSize), (screenWidthPx * 0.75f).toInt(), maxPx)
}

/** A key in a grid that is not a switch (Harmony's volume keys): pressed, never dragged or hidden. */
internal class GridExtra(
    val icon: ImageVector,
    val label: String,
    val name: String,
    // Drawn as Play is, filled with the panel colour (Favourites' Play among the big keys).
    val main: Boolean = false,
    val onClick: () -> Unit,
)

/** The width a round key's name must fit under it, where the grid packs names tight; null as the look draws them. */
internal val LocalNameFit = androidx.compose.runtime.staticCompositionLocalOf<Dp?> { null }

/** A switch drawn as a key that fills its cell (Keypad, Bento), with its name on it or not. */
internal data class KeyTile(
    val corner: Dp,
    val named: Boolean,
    val style: KeyStyle = KeyStyle.TILE,
    // Its name shrinks to fit a narrow key (Segmented's five to a bar) instead of being cut off.
    val fitName: Boolean = false,
    // Its state ("Be Our Guest", "Silent", "Off") on a second line under the name.
    val stated: Boolean = false,
)

internal val LocalKeyTile = androidx.compose.runtime.staticCompositionLocalOf<KeyTile?> { null }

/** How a layout's keys are drawn: tiles that fill their cells (Keypad, Drums, Segmented). */
internal enum class KeyStyle { TILE }

/** How a named switch is drawn: a tile with corners (Bento) instead of a pill. */
internal data class BigTile(val corner: Dp? = null)

internal val LocalBigTile = androidx.compose.runtime.staticCompositionLocalOf { BigTile() }

/**
 * The phone's address a computer can reach: its Tailscale address (100.64.0.0/10) when Tailscale
 * is on, which works from anywhere, else its Wi-Fi address.
 */
internal fun phoneReachableAddress(): String {
    val addresses = runCatching { java.net.NetworkInterface.getNetworkInterfaces().toList() }.getOrDefault(emptyList())
        .filter { runCatching { it.isUp }.getOrDefault(false) }
        .flatMap { iface -> iface.inetAddresses.toList().filterIsInstance<java.net.Inet4Address>().map { iface.name to it.hostAddress.orEmpty() } }
    fun tailscale(ip: String): Boolean = ip.startsWith("100.") && ip.split(".").getOrNull(1)?.toIntOrNull()?.let { it in 64..127 } == true
    return addresses.firstOrNull { tailscale(it.second) }?.second
        ?: addresses.firstOrNull { it.first.startsWith("wlan") }?.second
        ?: addresses.firstOrNull { !it.second.startsWith("127.") }?.second
        ?: "phone"
}

/** The Ringer's three modes, left to right as the pill's slide and its words lay them out. */
private val RINGER_MODES = listOf(
    Triple(AudioManager.RINGER_MODE_NORMAL, Icons.AutoMirrored.Rounded.VolumeUp, "Sound"),
    Triple(AudioManager.RINGER_MODE_VIBRATE, Icons.Rounded.Vibration, "Vibrate"),
    Triple(AudioManager.RINGER_MODE_SILENT, Icons.AutoMirrored.Rounded.VolumeOff, "Silent"),
)
