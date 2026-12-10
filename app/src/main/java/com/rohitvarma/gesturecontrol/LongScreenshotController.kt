package com.rohitvarma.gesturecontrol

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.ResultReceiver
import android.os.SharedMemory
import android.os.SystemClock
import android.system.OsConstants
import android.util.Log
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import android.view.KeyEvent
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.annotation.RequiresApi
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sin
import rikka.shizuku.Shizuku

/**
 * Gesture Control's own long screenshot, taken by the three-finger swipe when its switch is on.
 *
 * The screen is held still under a picture of itself while the capture runs, with a pill at the
 * bottom showing how long the picture is so far and a Stop that ends it there. The capture is
 * Android's scroll capture in the Visual Recents Shiiki helper ([LongScreenshotEngine]), or for
 * apps that don't answer it (Chrome) scrolling the app under the picture and joining its window
 * pictures ([WindowScrollCapture]). The result goes to the crop editor
 * ([LongScreenshotEditor]) or straight to Screenshots. Whatever cannot be captured our
 * way gets the phone's own screenshot instead.
 */
internal class LongScreenshotController(
    private val context: AccessibilityService,
    private val takeScreen: (() -> Boolean, Long, (FreshScreenshotResult<Bitmap>) -> Unit) -> Unit,
    private val nativeScreenshot: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val helperBinding = ShizukuHelperBinding(taskSwitcherControlServiceArgs(context.packageName), handler)
    private val helper = helperBinding.connection(beforeBind = ::shiikiReady) { }
    private var enabled = false
    private var scrolling = true
    private var editor = true
    private var oursWhenStill = true
    private var maxHeight = GestureControlPreferences.DEFAULT_LONG_SCREENSHOT_MAX_PX
    private var ribbonSpeed = GestureControlPreferences.DEFAULT_LONG_SCREENSHOT_RIBBON_SPEED
    private var cardMode = true
    private var cardStyle = ScreenshotCardStyle.ORB

    /**
     * Test hook (dumpsys ... screenshot-card <look>): the next card, if it comes within 5 s, wears this look;
     * Settings are untouched.
     */
    @Volatile
    var testStyle: ScreenshotCardStyle? = null
        set(value) { field = value; testStyleAt = SystemClock.uptimeMillis() }
    @Volatile
    private var testStyleAt = 0L
    private var cardSeconds = GestureControlPreferences.DEFAULT_LONG_SCREENSHOT_CARD_SECONDS
    private var cardDelete = true
    private var cardDials: Map<String, Int> = emptyMap()
    /** The card after a screenshot, the screen it shows, and the app it was taken in. */
    private var card: ScreenshotCardView? = null
    private var cardPainter: ScreenshotCardPainter? = null
    private var cardScreen: Bitmap? = null
    private var cardPackage: String? = null
    private var cardShownAt = 0L
    private var cardRemovedAt = 0L
    private var lastForeground: String? = null
    private var cardJournal: ((String) -> Unit)? = null
    private var cardTimerAt = 0L
    private var cardTimerDelay = 0L
    private val cardTimer = Runnable {
        cardLeave(reason = "timeout scheduledMs=$cardTimerDelay actualMs=${SystemClock.uptimeMillis() - cardTimerAt}", save = true, slide = true)
    }
    /** Includes entering/leaving cards and capture work, not only the settled preview. */
    val obstructsHomePicture: Boolean get() = busy || card != null || cover != null || editorWindow != null

    private var busy = false
    private var captureGeneration = 0L
    private var cover: LongScreenshotRibbon? = null
    private var editorWindow: View? = null
    private var windowCapture: WindowScrollCapture? = null
    private var editorOwners: OverlayViewTreeOwners? = null
    private var editorBack: androidx.compose.runtime.MutableIntState? = null
    private val stopRequested = AtomicBoolean(false)
    private val coverTimeout = Runnable {
        Log.w(TAG, "Still capturing after $COVER_TIMEOUT_MILLIS ms: taking the cover away")
        removeCover()
    }

    fun sync(settings: GestureControlSettings) {
        val wanted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            settings.masterEnabled && settings.threeFingerScreenshotEnabled && settings.longScreenshotEnabled
        scrolling = settings.longScreenshotScrolling
        editor = settings.longScreenshotEditor
        oursWhenStill = settings.longScreenshotStillScreens
        maxHeight = settings.longScreenshotMaxPx
        ribbonSpeed = settings.longScreenshotRibbonSpeed
        cardMode = settings.longScreenshotCard
        cardStyle = ScreenshotCardStyle.fromPreference(settings.longScreenshotCardStyle)
        cardSeconds = settings.longScreenshotCardSeconds
        cardDelete = settings.longScreenshotCardDelete
        cardDials = settings.screenshotCardDials
        if (wanted == enabled) return
        enabled = wanted
        if (!wanted) captureGeneration++
        if (enabled && shiikiReady()) helper.connect() else helper.stop()
        Log.i(TAG, "enabled=$enabled scrolling=$scrolling editor=$editor max=$maxHeight")
    }

    /** Takes over the screenshot; false leaves it to the phone's own. */
    fun start(): Boolean {
        if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        // A new screenshot while the card shows: the one on the card is kept.
        if (card != null) finishCardNow()
        if (busy) return true
        val service = helper.service
        // The card needs no helper (only its Extend does, which it then leaves out).
        val withCard = cardMode && ScreenshotCardView.supported
        if (service == null) {
            if (shiikiReady()) helper.connect()
            if (!withCard) {
                Log.i(TAG, "Helper not ready: the phone's own screenshot")
                return false
            }
        }
        busy = true
        stopRequested.set(false)
        val began = SystemClock.uptimeMillis()
        val generation = ++captureGeneration
        fun current(): Boolean = enabled && generation == captureGeneration
        // removeView is asynchronous. Let its last composed frame leave before another picture.
        takeScreen(::current, cardRemovedAt + 100L) { result ->
            if (!current() || result == FreshScreenshotResult.Cancelled) {
                (result as? FreshScreenshotResult.Picture)?.value?.recycle()
                busy = false
                Log.w(TAG, "Screenshot cancelled before capture delivery: enabled=$enabled generation=$generation current=$captureGeneration")
                return@takeScreen
            }
            val screen = (result as? FreshScreenshotResult.Picture)?.value
            val software = screen?.let { runCatching { it.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() }
            screen?.recycle()
            if (software == null) {
                busy = false
                nativeFallback((result as? FreshScreenshotResult.Failed)?.reason ?: "picture copy failed")
                return@takeScreen
            }
            val appWindow = appWindow()
            worker.execute {
                // Nothing that scrolls (a dialog, a map, the end of a page): no ribbon, just the
                // screen as it is, ours or the phone's own ("Screens that don't scroll").
                // Home's pages scroll sideways; a long screenshot of Home is never wanted.
                // Reuse the root already fetched by the scroll search: diagnostics must not add
                // another potentially slow accessibility round trip before the card appears.
                var observedRoot: Pair<String?, Int>? = null
                var observedRootAt = 0L
                val scroller = appWindow?.let { window ->
                    findScrollable(context, window.first, window.second) { app, id ->
                        observedRoot = app to id
                        observedRootAt = SystemClock.uptimeMillis()
                    }
                }
                val scrollable = scroller != null && scroller.packageName?.toString() != homePackage()
                // The card's painter is made and warmed here, so its first frame has nothing left to do.
                val warmed = if (withCard && (scrollable || oursWhenStill)) makeCardPainter(software, scrollable) else null
                handler.post {
                    if (!current() || !screenAvailable()) {
                        warmed?.release()
                        busy = false
                        saveWithoutCard(software)
                        return@post
                    }
                    if (withCard) {
                        if (warmed == null) {
                            software.recycle()
                            busy = false
                            nativeFallback("our card disabled on still screens")
                        } else {
                            showCard(software, warmed, extend = scrollable, appWindow = appWindow, began = began, observedRoot = observedRoot, observedRootAt = observedRootAt)
                        }
                        return@post
                    }
                    if (!scrollable) {
                        Log.i(TAG, "Nothing scrolls in ${appWindow?.first}: ${if (oursWhenStill) "our" else "the phone's"} screenshot")
                        if (oursWhenStill) {
                            worker.execute { stillScreenshot(software) }
                        } else {
                            software.recycle()
                            busy = false
                            nativeFallback("our still screenshots disabled")
                        }
                        return@post
                    }
                    if (service == null) {
                        software.recycle()
                        busy = false
                        nativeFallback("scroll helper unavailable")
                        return@post
                    }
                    val view = showCover(software)
                    // The window manager looks for the app behind the cover once the cover has a window.
                    val go = Runnable { worker.execute { capture(service, software, view?.windowToken, appWindow, began) } }
                    if (view == null) go.run() else view.post(go)
                }
            }
        }
        return true
    }

    fun cancelPendingCapture() { captureGeneration++ }

    fun destroy() {
        captureGeneration++
        cardJournal?.invoke("controller_destroy savePending=${card?.leaving} unsavedPicture=${cardScreen != null}")
        handler.removeCallbacks(cardTimer)
        removeCardWindow()
        cardScreen?.recycle()
        cardScreen = null
        closeEditor()
        enabled = false
        helper.stop()
        handler.removeCallbacksAndMessages(null)
        removeCover()
        worker.shutdown()
    }

    private fun screenAvailable(): Boolean =
        context.getSystemService(android.os.PowerManager::class.java)?.isInteractive == true &&
            context.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == false

    /** A valid picture survives a lock/disable during painter warm-up; never show UI over the lock. */
    private fun saveWithoutCard(screen: Bitmap) {
        Log.i(TAG, "Captured picture will be saved without a card: screen or controller changed during preparation")
        val save = Runnable {
            val saved = runCatching { LongScreenshotRaw.saveScreen(context, screen) }
            screen.recycle()
            if (saved.getOrNull() != null) Log.i(TAG, "Captured picture saved without a card")
            else Log.w(TAG, "Could not save captured picture without a card", saved.exceptionOrNull())
        }
        try { worker.execute(save) } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Destroy has shut this worker down, but the accepted picture still belongs to the user.
            Thread(save, "ScreenshotSave").start()
        }
    }

    private fun nativeFallback(reason: String) {
        if (!enabled || !screenAvailable()) {
            Log.i(TAG, "Native screenshot cancelled: $reason; screen unavailable or feature disabled")
            return
        }
        Log.w(TAG, "Native screenshot fallback: $reason")
        nativeScreenshot()
    }

    private fun stop() {
        if (!stopRequested.compareAndSet(false, true)) return
        cover?.finishing()
        val service = helper.service ?: return
        Thread { runCatching { service.stopLongScreenshot() } }.start()
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun capture(
        service: IPrivilegedControlService,
        screen: Bitmap,
        behind: IBinder?,
        appWindow: Pair<Int, Rect>?,
        began: Long,
    ) {
        val file = LongScreenshotRaw.captureFile(context).apply { delete() }
        val pieceWidth = (screen.width * LongScreenshotRibbon.SCALE).toInt()
        var result: Bundle? = null
        val progress = object : ResultReceiver(handler) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (resultCode == LongScreenshotEngine.PROGRESS_PIECE) {
                    val bytes = resultData?.getByteArray(LongScreenshotEngine.KEY_PIECE) ?: return
                    val row = resultData.getInt(LongScreenshotEngine.KEY_PIECE_ROW)
                    LongScreenshotPieces.decode(bytes)?.let { cover?.addPiece(row, it) }
                    return
                }
            }
        }
        try {
            SharedMemory.create("long-screenshot", screen.byteCount).use { memory ->
                val buffer = memory.mapReadWrite()
                screen.copyPixelsToBuffer(buffer)
                SharedMemory.unmap(buffer)
                memory.setProtect(OsConstants.PROT_READ)
                val request = Bundle().apply {
                    putParcelable(LongScreenshotEngine.KEY_SCREEN, memory)
                    putInt(LongScreenshotEngine.KEY_SCREEN_WIDTH, screen.width)
                    putInt(LongScreenshotEngine.KEY_SCREEN_HEIGHT, screen.height)
                    putInt(LongScreenshotEngine.KEY_MAX_HEIGHT, maxHeight)
                    putBinder(LongScreenshotEngine.KEY_BEHIND, behind)
                    putParcelable(LongScreenshotEngine.KEY_PROGRESS, progress.forOtherProcess())
                    putInt(LongScreenshotEngine.KEY_PIECE_WIDTH, pieceWidth)
                }
                val mode = ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_TRUNCATE
                result = ParcelFileDescriptor.open(file, mode).use { out -> service.captureLongScreenshot(request, out) }
            }
        } catch (error: Throwable) {
            Log.w(TAG, "Long screenshot failed", error)
        }
        var height = result?.getInt(LongScreenshotEngine.KEY_HEIGHT) ?: 0
        var engine = result?.getString(LongScreenshotEngine.KEY_ENGINE)
        // The app didn't answer Android's scroll capture: scroll it ourselves and join its pictures.
        // The same when it answered with no more than the screen although something on it scrolls:
        // a web page that scrolls inside a box of its own, between a fixed header and footer, gives
        // Brave's scroll capture nothing to add (the local time zone Blue's page, 2026-11-21; Pixel's own
        // "Capture more" got one screen there too).
        val oneScreen = height in 1..screen.height
        if (oneScreen) Log.i(TAG, "Scroll capture gave one screen ($height px): trying scroll and join")
        if ((height <= 0 || oneScreen) && !stopRequested.get() && scrolling && appWindow != null && Build.VERSION.SDK_INT >= 34) {
            val window = WindowScrollCapture(context, handler)
            windowCapture = window
            val picture = runCatching {
                window.capture(
                    appWindow.first, appWindow.second, screen, maxHeight, stopRequested,
                    onStrip = { row, strip ->
                        LongScreenshotPieces.encode(strip, pieceWidth)?.let(LongScreenshotPieces::decode)?.let { small ->
                            handler.post { cover?.addPiece(row, small) ?: small.recycle() }
                        }
                    },
                ) { }
            }.onFailure { Log.w(TAG, "Window capture failed", it) }.getOrNull()
            if (picture != null && picture.bodyHeight > 0) {
                // Beside the one screen already written, which stays unless this one is longer.
                val joined = java.io.File(file.path + ".window")
                val joinedHeight = runCatching { FileOutputStream(joined).use { picture.writeRaw(it) } }
                    .onFailure { Log.w(TAG, "Could not write the picture", it) }.getOrDefault(0)
                if (joinedHeight > height && joined.renameTo(file)) {
                    height = joinedHeight
                    engine = "window"
                } else {
                    Log.i(TAG, "Scroll and join not used: $joinedHeight px against $height px")
                    joined.delete()
                }
            }
        }
        val info = if (height > 0) LongScreenshotRaw.info(file) else null
        // Scroll the app back where it was, now under the editor or after the cover has gone.
        val window = windowCapture
        windowCapture = null
        if (window != null && Build.VERSION.SDK_INT >= 34) scrollBack(window, now = info == null)
        Log.i(
            TAG,
            "Captured in ${SystemClock.uptimeMillis() - began} ms: engine=$engine " +
                "app=${result?.getString(LongScreenshotEngine.KEY_PACKAGE)} height=$height " +
                "stopped=${stopRequested.get()} error=${result?.getString(LongScreenshotEngine.KEY_ERROR)}",
        )
        if (info == null) {
            file.delete()
            handler.post {
                removeCover()
                screen.recycle()
                busy = false
                // Let the cover's window go before the phone takes its own.
                handler.postDelayed({ nativeFallback("scroll capture failed") }, NATIVE_AFTER_COVER_MILLIS)
            }
            return
        }
        // The capture often runs ahead of the ribbon: let the ribbon finish showing it, unless Stop
        // ends it there, in which case the picture is cut at what was shown.
        SystemClock.sleep(PIECES_SETTLE_MILLIS)
        val ribbon = cover
        val waitUntil = SystemClock.uptimeMillis() + RIBBON_WAIT_MILLIS
        while (ribbon != null && !stopRequested.get() && !ribbon.caughtUp && SystemClock.uptimeMillis() < waitUntil) {
            SystemClock.sleep(30)
        }
        val cut = if (stopRequested.get() && ribbon != null) ribbon.shownRows.coerceIn(1, info.height) else info.height
        Log.i(TAG, "Shown ${ribbon?.shownRows} of ${info.height} rows; max $maxHeight; cut at $cut")
        if (editor) {
            handler.post { showEditor(file, info, screen, cut) }
            return
        }
        val saved = runCatching { LongScreenshotRaw.save(context, file, info, 0, cut) }
            .onFailure { Log.w(TAG, "Could not save", it) }.getOrNull()
        file.delete()
        handler.post {
            removeCover()
            screen.recycle()
            busy = false
            val message = if (saved != null) {
                "Long screenshot saved · ${"%,d".format(cut)} px"
            } else {
                "Could not save the long screenshot"
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    /** Scrolls the app back: at once when nothing is shown (the phone's own screenshot comes next), else behind the editor. */
    @RequiresApi(34)
    private fun scrollBack(window: WindowScrollCapture, now: Boolean) {
        if (now) runCatching { window.restore() } else worker.execute { runCatching { window.restore() } }
    }

    /**
     * The editor, in an overlay window over the ribbon. The ribbon holds still; the editor draws
     * the picture exactly where the ribbon has it, and only then is the ribbon taken away beneath
     * it, so the two read as one picture moving on. Back reaches the window as a key (it is
     * focusable) and saves.
     */
    /**
     * A screen with nothing to scroll, the same way as a long one: the screen glides into the
     * editor (starting at full size, so the first frame is the screen itself), or with the editor
     * off it is saved at once.
     */
    private fun stillScreenshot(screen: Bitmap) {
        val file = LongScreenshotRaw.captureFile(context).apply { delete() }
        val info = runCatching {
            FileOutputStream(file).use { out ->
                val stream = java.io.BufferedOutputStream(out, 1 shl 20)
                LongScreenshotRaw.writeHeader(stream, screen.width, screen.height)
                LongScreenshotRaw.writeRows(stream, screen)
                stream.flush()
            }
            LongScreenshotRaw.info(file)
        }.onFailure { Log.w(TAG, "Could not keep the screen", it) }.getOrNull()
        if (info == null) {
            file.delete()
            handler.post {
                screen.recycle()
                busy = false
                nativeFallback("could not keep captured picture")
            }
            return
        }
        if (editor) {
            val whole = LongScreenshotRibbon.Pose(0f, 0f, 1f, 0, info.height)
            handler.post { showEditor(file, info, screen, info.height, whole) }
            return
        }
        val saved = runCatching { LongScreenshotRaw.save(context, file, info, 0, info.height) }.getOrNull()
        file.delete()
        handler.post {
            screen.recycle()
            busy = false
            Toast.makeText(context, if (saved != null) "Screenshot saved" else "Could not save the screenshot", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showEditor(
        file: java.io.File,
        info: LongScreenshotRaw.Info,
        screen: Bitmap,
        cut: Int,
        startPose: LongScreenshotRibbon.Pose? = null,
        /** Takes away what the editor opened over, once it shows; the screen picture is its to let go. */
        under: (Bitmap) -> Unit = { removeCover(); it.recycle() },
        fromCard: Boolean = false,
    ) {
        val pose = startPose ?: cover?.freeze()
        val owners = OverlayViewTreeOwners().also { it.resume() }
        val back = mutableIntStateOf(0)
        var handedOver = false
        val handOver = Runnable {
            if (handedOver) return@Runnable
            handedOver = true
            under(screen)
        }
        val compose = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owners)
            setViewTreeSavedStateRegistryOwner(owners)
            setViewTreeViewModelStoreOwner(owners)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                MaterialTheme(colorScheme = LongScreenshotEditor.colours) {
                    LongScreenshotEditor.Editor(
                        file = file,
                        info = info,
                        pose = pose,
                        initialBottomRow = cut,
                        back = back.intValue,
                        onShown = { handler.post(handOver) },
                        onClose = { handler.post { closeEditor() } },
                        fromCard = fromCard,
                    )
                }
            }
        }
        val host = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
                if (event.action == KeyEvent.ACTION_UP) back.intValue++
                return true
            }
        }
        // Compose looks for these from the window's root view.
        host.setViewTreeLifecycleOwner(owners)
        host.setViewTreeSavedStateRegistryOwner(owners)
        host.setViewTreeViewModelStoreOwner(owners)
        host.addView(compose)
        // Below the status bar, as the ribbon is (ColorOS's 95% rule); focusable for Back.
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            0,
            PixelFormat.TRANSLUCENT,
        ).apply { title = "Gesture long screenshot editor" }
        if (runCatching { windowManager.addView(host, params) }.isFailure) {
            owners.destroy()
            handOver.run()
            busy = false
            return
        }
        editorWindow = host
        editorOwners = owners
        editorBack = back
        handler.postDelayed(handOver, EDITOR_HANDOVER_MILLIS)
    }

    private fun closeEditor() {
        editorWindow?.let { runCatching { windowManager.removeView(it) } }
        editorWindow = null
        editorOwners?.destroy()
        editorOwners = null
        editorBack = null
        busy = false
    }

    /**
     * Home while editing: keep the picture and close. Only Home: an app can report windows of
     * other packages as it opens over itself, and the editor closed by itself right after
     * opening over the car app (2026-10-17).
     */
    fun onForegroundChanged(packageName: String?, eventDetails: String = "initial", eventTime: Long = 0L) {
        if (screenshotAppPackage(packageName, context.packageName)) {
            lastForeground = packageName
        }
        val shown = card
        if (shown != null && !shown.leaving) {
            val ignored = screenshotForegroundIgnoreReason(
                packageName, eventTime, cardShownAt, cardPackage, context.packageName,
            )
            if (ignored == null) {
                Log.i(TAG, "Card: $packageName came to the front, saving")
                cardLeave(reason = "foreground from=$cardPackage to=$packageName $eventDetails", save = true, slide = true)
            } else {
                cardJournal?.invoke("foreground_ignored reason=$ignored package=$packageName eventTime=$eventTime shownAt=$cardShownAt $eventDetails")
            }
        }
        val back = editorBack ?: return
        Log.i(TAG, "While editing, in front: $packageName")
        if (packageName == null || packageName != homePackage()) return
        back.intValue++
    }

    private fun homePackage(): String? = runCatching {
        context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName
    }.getOrNull()

    /** A ResultReceiver as a plain one, so the helper's process doesn't need this subclass. */
    private fun ResultReceiver.forOtherProcess(): ResultReceiver {
        val parcel = android.os.Parcel.obtain()
        return try {
            writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            ResultReceiver.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }


    // The card after a screenshot ("When I tap Extend", 2026-10-20). The screenshot is taken at
    // once and kept unsaved while the card shows: Extend turns it into the long one, Delete throws
    // it away, Edit opens the crop editor on it, Share saves and shares it; left alone, or once
    // the app is touched or another app comes to the front, it is saved and the card goes.

    /**
     * The card's painter, made on the worker and warmed there (the look's backdrop blur, programs and
     * Silk's cloth), so the card's first frame on the main thread has nothing heavy left to do.
     */
    private fun makeCardPainter(screen: Bitmap, extend: Boolean): ScreenshotCardPainter {
        val style = testStyle?.takeIf { SystemClock.uptimeMillis() - testStyleAt < 5000 } ?: cardStyle
        testStyle = null
        return ScreenshotCardPainter(
            density = context.resources.displayMetrics.density,
            width = screen.width,
            height = screen.height,
            style = style,
            extend = extend && helper.service != null,
            delete = cardDelete,
            tuning = ScreenshotCardDial.fractions(style, cardDials),
        ).also { it.warm(screen) }
    }

    private fun showCard(screen: Bitmap, painter: ScreenshotCardPainter, extend: Boolean, appWindow: Pair<Int, Rect>?, began: Long, observedRoot: Pair<String?, Int>?, observedRootAt: Long) {
        val style = painter.style
        val view = ScreenshotCardView(context, screen, painter)
        val session = "${android.os.Process.myPid()}-${SystemClock.elapsedRealtime()}"
        val shownAt = SystemClock.uptimeMillis()
        val sourcePackage = screenshotSourcePackage(
            observedRoot, appWindow?.first,
            lastForeground ?: runCatching { context.rootInActiveWindow?.packageName?.toString() }.getOrNull(),
            context.packageName,
        )
        val journal: (String) -> Unit = { message ->
            val line = "id=$session ageMs=${SystemClock.uptimeMillis() - shownAt} look=${style.storageValue} source=$sourcePackage ${view.diagnosticTiming()} $message"
            Log.i(TAG, line)
            PanelJournal.note(context, "screenshot", line)
        }
        journal("create build=${BuildConfig.VERSION_NAME}/${BuildConfig.VERSION_CODE} size=${screen.width}x${screen.height} staySeconds=$cardSeconds settleMs=${painter.settleMillis} observedApp=${observedRoot?.first} observedWindow=${observedRoot?.second} observedAfterRequestMs=${if (observedRootAt == 0L) -1L else observedRootAt - began} captureWindow=${appWindow?.first}")
        view.onFirstFrame = { journal("first_frame") }
        view.onDetached = { journal("window_detached leaving=${view.leaving}") }
        // The whole screen, status bar included, as Visual Recents does, so a look that plays over the
        // whole screen (Trace's light round its edge) reaches the top; the screenshot has the status
        // bar in it. Pixels only for now (Rohit, 2026-11-06: "for pixel at least... try the other
        // devices later"); elsewhere it stays below the status bar, and it must on ColorOS and its
        // kin, which switch off an Accessibility service whose overlay covers 95% of the screen.
        // Only the card takes touches (its touchable region); a touch elsewhere reaches the app.
        val edgeToEdge = isGooglePixelDevice(Build.MANUFACTURER, Build.BRAND) &&
            !isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                (if (edgeToEdge) WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS else 0),
            PixelFormat.TRANSLUCENT,
        ).apply {
            title = "Gesture screenshot card"
            if (edgeToEdge) {
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
            }
        }
        if (runCatching { windowManager.addView(view, params) }.isFailure) {
            journal("window_refused saving")
            Log.w(TAG, "Card window refused: saving the screenshot")
            painter.release()
            busy = false
            worker.execute {
                val saved = runCatching { LongScreenshotRaw.saveScreen(context, screen) }
                journal("save_result success=${saved.getOrNull() != null} error=${saved.exceptionOrNull()?.javaClass?.simpleName}")
                handler.post { screen.recycle() }
            }
            return
        }
        card = view
        cardShownAt = SystemClock.uptimeMillis()
        cardJournal = journal
        journal("shown")
        cardPainter = painter
        cardScreen = screen
        cardPackage = sourcePackage
        Log.i(TAG, "Card shown: ${style.storageValue} extend=$extend in $cardPackage after ${SystemClock.uptimeMillis() - began} ms dials=${ScreenshotCardDial.of(style).joinToString { "${it.name.lowercase()}=${cardDials[it.key(style)] ?: it.default}" }}")
        view.onOutside = { detail -> cardLeave(reason = detail, save = true, slide = true) }
        view.onFlick = {
            Log.i(TAG, "Card flicked up: saved")
            cardLeave(reason = "flick", save = true, slide = true, played = true)
        }
        view.onDragStart = { restartCardTimer() }
        view.onMenu = { restartCardTimer() }
        view.onAction = { action ->
            journal("action=$action")
            Log.i(TAG, "Card: $action")
            when (action) {
                ScreenshotCardAction.EDIT -> cardEdit()
                ScreenshotCardAction.SHARE -> cardLeave(reason = "share", save = true, slide = false, share = true)
                ScreenshotCardAction.EXTEND -> cardExtend(appWindow, began)
                ScreenshotCardAction.DELETE -> cardLeave(reason = "delete", save = false, slide = false)
                ScreenshotCardAction.ORB, ScreenshotCardAction.PANEL -> Unit
            }
        }
        restartCardTimer()
    }

    private fun restartCardTimer() {
        handler.removeCallbacks(cardTimer)
        val intro = cardPainter?.settleMillis ?: (ScreenshotCardPainter.INTRO_DELAY_MILLIS + ScreenshotCardPainter.INTRO_MILLIS).toLong()
        cardTimerAt = SystemClock.uptimeMillis()
        cardTimerDelay = intro + cardSeconds * 1000L
        handler.postDelayed(cardTimer, cardTimerDelay)
        cardJournal?.invoke("timer_armed delayMs=$cardTimerDelay")
    }

    /**
     * Takes the card away, saving (and sharing) its screenshot or throwing it away. [played]: the card has
     * already gone (flicked off the top), so the window goes at once.
     */
    private fun cardLeave(reason: String, save: Boolean, slide: Boolean, share: Boolean = false, played: Boolean = false) {
        val view = card ?: return
        val screen = cardScreen ?: return
        if (view.leaving && !played) {
            cardJournal?.invoke("leave_ignored reason=$reason alreadyLeaving=true")
            return
        }
        val journal = cardJournal
        journal?.invoke("leave reason=$reason save=$save slide=$slide played=$played")
        handler.removeCallbacks(cardTimer)
        view.onAction = null
        view.onOutside = null
        view.onFlick = null
        if (!save) {
            view.leave(slide) {
                removeCardWindow()
                cardScreen = null
                screen.recycle()
                busy = false
            }
            return
        }
        // Save at once (the card only reads the picture) and let go of it when both are done.
        var left = 2
        var saved: android.net.Uri? = null
        fun bothDone() {
            if (--left > 0) return
            screen.recycle()
            val uri = saved
            if (uri == null) {
                Toast.makeText(context, "Could not save the screenshot", Toast.LENGTH_SHORT).show()
            } else if (share) {
                val send = Intent(Intent.ACTION_SEND).setType("image/png")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                runCatching {
                    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { Log.w(TAG, "Could not share", it) }
            }
        }
        worker.execute {
            val uri = runCatching { LongScreenshotRaw.saveScreen(context, screen) }
                .onFailure { Log.w(TAG, "Could not save the screenshot", it) }.getOrNull()
            handler.post {
                saved = uri
                journal?.invoke("save_result success=${uri != null}")
                bothDone()
            }
        }
        val gone = {
            removeCardWindow()
            cardScreen = null
            busy = false
            bothDone()
        }
        if (played) gone() else view.leave(slide) { gone() }
    }

    /** A new screenshot while the card shows: keep this one, without waiting for the card to play out. */
    private fun finishCardNow() {
        val journal = cardJournal
        journal?.invoke("replacement leaving=${card?.leaving}")
        val screen = cardScreen
        handler.removeCallbacks(cardTimer)
        if (card?.leaving == true) {
            // Already on its way out (saving or deleting); let it finish what it started.
            return
        }
        removeCardWindow()
        cardScreen = null
        busy = false
        if (screen == null) return
        worker.execute {
            val saved = runCatching { LongScreenshotRaw.saveScreen(context, screen) }
            journal?.invoke("save_result success=${saved.getOrNull() != null}")
            handler.post { screen.recycle() }
        }
    }

    /** The crop editor on the card's screenshot, gliding out of the card. */
    private fun cardEdit() {
        val view = card ?: return
        val screen = cardScreen ?: return
        val pose = cardPainter?.restPose() ?: return
        handler.removeCallbacks(cardTimer)
        view.onAction = null
        view.onOutside = null
        view.pictureOnly()
        worker.execute {
            val file = LongScreenshotRaw.captureFile(context).apply { delete() }
            val info = runCatching {
                FileOutputStream(file).use { out ->
                    val stream = java.io.BufferedOutputStream(out, 1 shl 20)
                    LongScreenshotRaw.writeHeader(stream, screen.width, screen.height)
                    LongScreenshotRaw.writeRows(stream, screen)
                    stream.flush()
                }
                LongScreenshotRaw.info(file)
            }.onFailure { Log.w(TAG, "Could not keep the screen", it) }.getOrNull()
            handler.post {
                if (info == null) {
                    file.delete()
                    view.onAction = null
                    cardLeave(reason = "edit_capture_failed", save = true, slide = true)
                    return@post
                }
                cardScreen = null
                // A new window reaches the screen a little after it says it has drawn: the card stays
                // a moment under the editor and then fades, so there is no frame with neither.
                val under: (Bitmap) -> Unit = { picture ->
                    handler.postDelayed({
                        val shown = card
                        if (shown == null) {
                            picture.recycle()
                        } else {
                            shown.leave(slide = false) {
                                removeCardWindow()
                                picture.recycle()
                            }
                        }
                    }, CARD_UNDER_EDITOR_MILLIS)
                }
                showEditor(file, info, screen, info.height, pose, under = under, fromCard = true)
            }
        }
    }

    /** The long screenshot, starting from the card: the ribbon takes the picture from where the card has it. */
    private fun cardExtend(appWindow: Pair<Int, Rect>?, began: Long) {
        val view = card ?: return
        val screen = cardScreen ?: return
        val service = helper.service
        val pose = cardPainter?.restPose()
        if (service == null || pose == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Toast.makeText(context, "Long screenshot is not ready: saved as it is", Toast.LENGTH_SHORT).show()
            cardLeave(reason = "extend_not_ready", save = true, slide = true)
            return
        }
        handler.removeCallbacks(cardTimer)
        view.onAction = null
        view.onOutside = null
        view.pictureOnly()
        stopRequested.set(false)
        val ribbon = showCover(screen, pose)
        if (ribbon == null) {
            cardLeave(reason = "extend_cover_failed", save = true, slide = true)
            return
        }
        cardScreen = null
        // The ribbon draws the picture where the card had it; once it has drawn, the card goes, and
        // only then does the capture look for the app behind the ribbon (not behind the card).
        handler.postDelayed({
            removeCardWindow()
            handler.postDelayed({
                worker.execute { capture(service, screen, ribbon.windowToken, appWindow, began) }
            }, CARD_TO_CAPTURE_MILLIS)
        }, CARD_HANDOVER_MILLIS)
    }

    private fun removeCardWindow() {
        val view = card ?: return
        cardJournal?.invoke("window_removed")
        cardJournal = null
        card = null
        cardRemovedAt = SystemClock.uptimeMillis()
        cardPainter?.stopMotion()
        cardPainter = null
        runCatching { windowManager.removeView(view) }
    }

    private fun showCover(screen: Bitmap, from: LongScreenshotRibbon.Pose? = null): LongScreenshotRibbon? {
        removeCover()
        // Laid out below the status bar (no LAYOUT_IN_SCREEN): ColorOS reports an overlay that
        // covers 95% of the screen and turns Accessibility off. Touchable, so a tap during the
        // capture doesn't reach an app nobody can see.
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { title = "Gesture long screenshot" }
        val perSecond = if (ribbonSpeed > GestureControlPreferences.MAX_LONG_SCREENSHOT_RIBBON_SPEED) {
            Float.POSITIVE_INFINITY
        } else {
            screen.height * ribbonSpeed / 10f
        }
        val view = LongScreenshotRibbon(context, screen, perSecond, from).apply { onStop = ::stop }
        if (runCatching { windowManager.addView(view, params) }.isFailure) return null
        cover = view
        handler.postDelayed(coverTimeout, COVER_TIMEOUT_MILLIS)
        return view
    }

    // The Stop pill is drawn by the ribbon itself: as a window of its own it was composed on a
    // plane of its own, and on the Pixel's panel it showed only once the capture had finished,
    // though every screen recording had it from the first frame (2026-10-17).

    /** The app's window on the default display, and where it is. */
    private fun appWindow(): Pair<Int, Rect>? = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) null else runCatching {
        context.windows.firstOrNull { window ->
            window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                window.displayId == Display.DEFAULT_DISPLAY && window.isActive
        }?.let { window -> window.id to Rect().also(window::getBoundsInScreen) }
    }.getOrNull()?.takeIf { !it.second.isEmpty }

    private fun removeCover() {
        handler.removeCallbacks(coverTimeout)
        val view = cover ?: return
        cover = null
        runCatching { windowManager.removeView(view) }
        view.release()
    }

    private fun shiikiReady(): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    private companion object {
        const val TAG = "GestureLongShot"
        const val COVER_TIMEOUT_MILLIS = 90_000L
        const val NATIVE_AFTER_COVER_MILLIS = 150L
        /** The longest the ribbon waits for the editor to say it is showing. */
        const val EDITOR_HANDOVER_MILLIS = 2_500L
        /** Pieces the helper sent just before it answered may still be on their way. */
        const val PIECES_SETTLE_MILLIS = 150L
        const val RIBBON_WAIT_MILLIS = 120_000L
        /** How long the ribbon draws over the card before the card's window goes. */
        const val CARD_HANDOVER_MILLIS = 60L
        /** And then before the capture looks for the app behind the ribbon. */
        const val CARD_TO_CAPTURE_MILLIS = 40L
        /** How long the card stays under the editor after it says it is showing. */
        const val CARD_UNDER_EDITOR_MILLIS = 180L

    }
}
