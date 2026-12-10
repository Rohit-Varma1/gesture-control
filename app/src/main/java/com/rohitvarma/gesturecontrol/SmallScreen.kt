package com.rohitvarma.gesturecontrol

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.RoundedCorner
import android.view.SurfaceControl
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.Toast
import androidx.annotation.RequiresApi
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import rikka.shizuku.Shizuku

/**
 * Where the small screen sits. Android's one-handed layer is scaled by [scale] about the screen's
 * top-left corner, then moved so that corner lands at [x], [y]. Gesture Control's own windows are
 * not in the moved layer, so they stay in real screen pixels.
 */
internal data class SmallScreenPose(val scale: Float, val x: Float, val y: Float) {
    fun screenX(logicalX: Float): Float = x + logicalX * scale
    fun screenY(logicalY: Float): Float = y + logicalY * scale
    fun logicalX(screenX: Float): Float = (screenX - x) / scale
    fun logicalY(screenY: Float): Float = (screenY - y) / scale
    fun rect(width: Int, height: Int): RectF = RectF(x, y, x + width * scale, y + height * scale)

    fun towards(target: SmallScreenPose, amount: Float): SmallScreenPose = SmallScreenPose(
        scale + (target.scale - scale) * amount,
        x + (target.x - x) * amount,
        y + (target.y - y) * amount,
    )

    companion object {
        val FULL = SmallScreenPose(1f, 0f, 0f)
    }
}

/**
 * The least room the small screen keeps from the screen's sides and bottom, in pixels (2026-11-10, Rohit: "add bit of
 * margin... if it's bottom right it's almost stuck to right edge"). The bottom one also leaves the navigation pill's
 * strip free, so the pill can sit under the small screen.
 */
internal data class SmallScreenMargins(val side: Float, val bottom: Float) {
    companion object {
        val NONE = SmallScreenMargins(0f, 0f)
    }
}

/** Small screen's placement maths: pure, so it is unit tested. */
internal object SmallScreenPlacement {
    const val MIN_SCALE = 0.45f
    const val MAX_SCALE = 0.9f
    const val DEFAULT_SCALE = 0.7f

    /**
     * The pose for a small screen of [scale] on the [right] or left, its outer side [sideGap] and its bottom
     * [bottomGap] from the screen's edges (fractions of the screen's width and height), kept on screen with
     * its top at least [topLimit] pixels down and at least [margins] from the sides and bottom.
     */
    fun pose(
        width: Int,
        height: Int,
        scale: Float,
        right: Boolean,
        sideGap: Float,
        bottomGap: Float,
        topLimit: Float,
        margins: SmallScreenMargins = SmallScreenMargins.NONE,
    ): SmallScreenPose {
        val s = scale.coerceIn(MIN_SCALE, MAX_SCALE)
        val w = width * s
        val h = height * s
        val rawX = if (right) width - w - sideGap * width else sideGap * width
        val rawY = height - h - bottomGap * height
        return clamp(SmallScreenPose(s, rawX, rawY), width, height, topLimit, margins)
    }

    /** Keeps the whole small screen on the screen, its top at least [topLimit] down and [margins] from the edges. */
    fun clamp(
        pose: SmallScreenPose,
        width: Int,
        height: Int,
        topLimit: Float,
        margins: SmallScreenMargins = SmallScreenMargins.NONE,
    ): SmallScreenPose {
        val w = width * pose.scale
        val h = height * pose.scale
        val minX = margins.side.coerceAtMost(((width - w) / 2f).coerceAtLeast(0f))
        val maxX = (width - w - minX).coerceAtLeast(minX)
        val maxY = (height - h - margins.bottom).coerceAtLeast(0f)
        return pose.copy(x = pose.x.coerceIn(minX, maxX), y = pose.y.coerceIn(topLimit.coerceAtMost(maxY), maxY))
    }

    /** The gaps [pose] leaves at its outer side and at the bottom, as fractions of the screen. */
    fun gaps(pose: SmallScreenPose, width: Int, height: Int, right: Boolean): Pair<Float, Float> {
        val w = width * pose.scale
        val h = height * pose.scale
        val side = if (right) width - pose.x - w else pose.x
        val bottom = height - pose.y - h
        return (side / width).coerceAtLeast(0f) to (bottom / height).coerceAtLeast(0f)
    }

    /** [pose] grown or shrunk to [scale], keeping its bottom corner on the outer side where it is. */
    fun resized(
        pose: SmallScreenPose,
        width: Int,
        height: Int,
        right: Boolean,
        scale: Float,
        topLimit: Float,
        margins: SmallScreenMargins = SmallScreenMargins.NONE,
    ): SmallScreenPose {
        val s = scale.coerceIn(MIN_SCALE, MAX_SCALE)
        val anchorX = if (right) pose.x + width * pose.scale else pose.x
        val anchorY = pose.y + height * pose.scale
        val x = if (right) anchorX - width * s else anchorX
        return clamp(SmallScreenPose(s, x, anchorY - height * s), width, height, topLimit, margins)
    }

    /**
     * The bottom room for a small screen on a phone whose navigation strip is [navStrip] pixels tall: with gesture
     * navigation, enough to clear the pill (drawn [pillHeight] tall in the middle of the strip) by [clearance], so the
     * phone's own pill lies outside the small screen and the one under it can be drawn there; with buttons, the whole
     * strip, so the buttons stay clear. Never less than [side].
     */
    fun bottomRoom(navStrip: Float, gestural: Boolean, pillHeight: Float, clearance: Float, side: Float): Float = when {
        navStrip <= 0f -> side
        gestural -> maxOf(side, navStrip / 2f + pillHeight / 2f + clearance)
        else -> maxOf(side, navStrip)
    }

    /** Which side a small screen at [pose] belongs to: the side its middle is on. */
    fun isRight(pose: SmallScreenPose, width: Int): Boolean = pose.x + width * pose.scale / 2f >= width / 2f
}

/**
 * Small screen (2026-11-09): Samsung's one-handed mode on any phone where Android lets the helper hold the
 * one-handed layer. The whole screen (apps, status bar, shade, keyboard) shrinks into the bottom corner on
 * the side of the thumb; Gesture Control's handles and panels stay where they are. Around it: an arrow to
 * the other corner, a bar to drag it, a corner grip to resize it, and a tap anywhere else to leave.
 *
 * The helper ([SmallScreenHolder]) holds the layer and hands its pieces over; this side moves them, in step
 * with the controls it draws (the move is applied with the controls' own frame).
 *
 * Round it (2026-11-10, Rohit's asks): Home's photo, slightly blurred and dimmed, where the screen was; the small screen
 * keeps the phone's own rounded corners (scaled) with a thin rim and a soft shadow; and the navigation pill sits under
 * the small screen's middle, as on Samsung, instead of the phone's. The controls' window lies above the moved layer and
 * above the launcher's pill window, so it can draw all of this: the real pill is covered where it is (always outside
 * the small screen, see [SmallScreenPlacement.bottomRoom]) and a pill is drawn under the small screen in the same strip,
 * where a home swipe still starts.
 */
internal class SmallScreenController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val handler: Handler,
    private val preferences: SharedPreferences,
    /** Where Gesture Control's handles are on the screen: the controls never take touches there. */
    private val handleAreas: () -> List<Rect>,
    /** Called whenever the small screen comes, moves or goes (null when the screen is full size again). */
    private val onPoseChanged: (SmallScreenPose?) -> Unit,
    /**
     * Whether one of Gesture Control's panels is open. Its windows were made before the controls' window, so they lie
     * under it: a tap in the dark area then closes the panel, as any tap outside it does, instead of leaving.
     */
    private val panelOpen: () -> Boolean = { false },
    private val closePanels: () -> Unit = {},
    /**
     * The small screen has landed. Its window now draws a picture round it, so Gesture Control's handles, lobe and
     * feedback, made before it and so under it, are put back on top (the lobe would otherwise be hidden there).
     */
    private val onLanded: () -> Unit = {},
) {
    private enum class Phase { OFF, STARTING, ENTERING, ON, LEAVING }

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "SmallScreenHelper") }
    private val helperBinding = ShizukuHelperBinding(taskSwitcherControlServiceArgs(context.packageName), handler)
    private val helper = helperBinding.connection(beforeBind = ::shiikiReady) { state ->
        if (state == HelperConnection.State.READY) {
            pendingStart?.let { start -> pendingStart = null; start() }
            pendingHandOver?.let { ours -> pendingHandOver = null; handOverPixelSwipe(ours) }
            // A still Home photo is read through the helper; Dock background's copy needs none.
            prewarmWallpaper()
        }
    }

    /** Home's photo, blurred, for round the small screen: Visual Recents' maker, with a picture of its own. */
    private val wallpaper = RecentsWallpaperBackdrop(context) { helper.service }
    private var wallPicture: Bitmap? = null
    private var wallStamp: Any? = null
    private var wallTries = 0
    private val wallRetry = Runnable { pickWallpaper() }

    /** The phone's own corner radii (top left, top right, bottom right, bottom left), in pixels at full size. */
    private val corners = FloatArray(4)
    /** The navigation strip along the bottom, in pixels, and whether it is gesture navigation (a pill, no buttons). */
    private var navStrip = 0f
    private var gestural = true
    private var margins = SmallScreenMargins.NONE
    private var pendingHandOver: Boolean? = null
    private var pendingStart: (() -> Unit)? = null
    private val connectTimeout = Runnable {
        if (pendingStart != null) {
            pendingStart = null
            fail("Small screen needs Shiiki running")
        }
    }

    private var phase = Phase.OFF
    private var session = 0
    private var leashes: List<SurfaceControl> = emptyList()
    private var screenW = 0
    private var screenH = 0
    private var onRight = true
    private var shown = SmallScreenPose.FULL
    private var animFrom = SmallScreenPose.FULL
    private var animTo = SmallScreenPose.FULL
    private var animStart = 0L
    private var animMillis = 0L
    private var animDone: (() -> Unit)? = null
    private var surround: SurroundView? = null
    private var appMovesLayer = true
    /** The helper holding the layer; if its process dies Android puts the screen back, and so do the controls here. */
    private var heldBy: IBinder? = null
    /** The helper's id for the start this controller holds (see [SmallScreenHolder.stopHold]); 0 when none. */
    private var hold = 0L
    private val helperDied = IBinder.DeathRecipient {
        handler.post {
            if (phase == Phase.OFF) return@post
            Log.w(TAG, "The helper died while the screen was small: Android puts it back; removing the controls")
            stopAnimation()
            shown = SmallScreenPose.FULL
            finishExit("helper gone", tellHelper = false)
        }
    }
    private val interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)

    private val frame = Choreographer.FrameCallback { now -> onFrame(now) }

    init {
        // Connected ahead of time: a cold helper took 1.5 s on the Pixel the first time after an install.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            handler.post {
                if (shiikiReady()) helper.connect()
                prewarmWallpaper()
            }
        }
    }

    /** The pose on screen while the small screen is on or moving, else null. */
    val pose: SmallScreenPose? get() = if (phase == Phase.OFF || phase == Phase.STARTING) null else shown
    val active: Boolean get() = phase != Phase.OFF

    /** The side the small screen was last on (the bottom bar swipe comes back there). */
    fun lastSideRight(): Boolean = preferences.getBoolean(KEY_LAST_SIDE_RIGHT, true)

    fun toggle(fromRight: Boolean, why: String) {
        if (phase == Phase.ENTERING || phase == Phase.ON || phase == Phase.STARTING) exit(animated = true, why = why) else enter(fromRight, why)
    }

    fun enter(fromRight: Boolean, why: String) {
        if (phase != Phase.OFF) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            fail("Small screen needs Android 14 or later")
            return
        }
        onRight = fromRight
        preferences.edit().putBoolean(KEY_LAST_SIDE_RIGHT, onRight).apply()
        phase = Phase.STARTING
        val mySession = ++session
        Log.i(TAG, "Small screen asked ($why), ${if (onRight) "right" else "left"}")
        val start = { startWithHelper(mySession) }
        if (helper.service != null) start() else {
            pendingStart = start
            handler.removeCallbacks(connectTimeout)
            handler.postDelayed(connectTimeout, CONNECT_TIMEOUT_MILLIS)
            if (shiikiReady()) helper.connect() else {
                pendingStart = null
                fail("Small screen needs Shiiki running")
            }
        }
    }

    /** Back to full size; [animated] grows it back, otherwise it snaps at once (screen off, rotation). */
    fun exit(animated: Boolean, why: String) {
        when (phase) {
            Phase.OFF -> return
            Phase.STARTING -> {
                session++
                phase = Phase.OFF
                pendingStart = null
                Log.i(TAG, "Small screen called off before it began ($why)")
                return
            }
            Phase.LEAVING -> if (animated) return
            else -> Unit
        }
        Log.i(TAG, "Small screen leaving ($why, animated=$animated)")
        phase = Phase.LEAVING
        surround?.controlsShown = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) surround?.updateTouchArea()
        if (animated && shown != SmallScreenPose.FULL) {
            animate(SmallScreenPose.FULL, EXIT_MILLIS) { finishExit(why) }
        } else {
            stopAnimation()
            show(SmallScreenPose.FULL, now = true)
            finishExit(why)
        }
    }

    fun destroy() {
        exit(animated = false, why = "service stopping")
        helper.stop()
        worker.shutdown()
        handler.removeCallbacks(wallRetry)
        wallpaper.release()
        wallPicture = null
    }

    fun status(): String = buildString {
        append("phase=${phase.name.lowercase()} side=${if (onRight) "right" else "left"} ")
        append("pose=${"%.2f".format(shown.scale)}@${shown.x.toInt()},${shown.y.toInt()} ")
        append("pieces=${leashes.size} appMoves=$appMovesLayer helper=${helper.service != null}")
        val service = helper.service
        if (service != null) append(" | helper: ").append(runCatching { service.smallScreenState }.getOrDefault("?"))
    }

    /** For tests: whether this app moves the layer itself (true) or asks the helper to (false). */
    fun setAppMovesLayer(on: Boolean) {
        appMovesLayer = on
    }

    // ---- start and stop ----

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun startWithHelper(mySession: Int) {
        handler.removeCallbacks(connectTimeout)
        val service = helper.service ?: return fail("Small screen needs Shiiki running")
        val listener = object : ISmallScreenListener.Stub() {
            override fun onSmallScreenEnded(reason: String?) {
                handler.post {
                    if (mySession != session || phase == Phase.OFF) return@post
                    Log.i(TAG, "The helper gave the screen back: $reason")
                    surround?.controlsShown = false
                    stopAnimation()
                    shown = SmallScreenPose.FULL
                    finishExit("helper: $reason", tellHelper = false)
                }
            }
        }
        val giveBack = preferences.getLong(KEY_TEST_GIVE_BACK, 0L)
        worker.execute {
            val answer: Bundle? = runCatching { service.startSmallScreen(listener, giveBack) }
                .onFailure { Log.w(TAG, "The helper could not start Small screen", it) }
                .getOrNull()
            handler.post { started(mySession, answer, service) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun started(mySession: Int, answer: Bundle?, service: IPrivilegedControlService) {
        val answeredHold = answer?.getLong(SmallScreenHolder.KEY_HOLD) ?: 0L
        if (mySession != session || phase != Phase.STARTING) {
            // Called off meanwhile: let go of this start only. A newer start may already hold the layer (on, off,
            // on again quickly), and its hold is another one, so the helper leaves it alone.
            if (answer != null && answer.getString(SmallScreenHolder.KEY_ERROR) == null) {
                Log.i(TAG, "A start that was called off answered late: letting go of its hold $answeredHold")
                worker.execute { runCatching { service.stopSmallScreen(answeredHold) } }
            }
            return
        }
        val error = answer?.getString(SmallScreenHolder.KEY_ERROR)
        if (answer == null || error != null) {
            phase = Phase.OFF
            fail("Small screen: ${error ?: "the helper did not answer"}")
            return
        }
        leashes = answer.getParcelableArrayList(SmallScreenHolder.KEY_LEASHES, SurfaceControl::class.java).orEmpty()
        screenW = answer.getInt(SmallScreenHolder.KEY_WIDTH)
        screenH = answer.getInt(SmallScreenHolder.KEY_HEIGHT)
        if (screenW <= 0 || screenH <= 0) {
            val bounds = windowManager.currentWindowMetrics.bounds
            screenW = bounds.width()
            screenH = bounds.height()
        }
        Log.i(
            TAG,
            "Holding ${leashes.size} piece(s): ${answer.getStringArray(SmallScreenHolder.KEY_NAMES)?.joinToString()}, " +
                "kept ${answer.getString(SmallScreenHolder.KEY_KEPT)}, ${screenW}x$screenH",
        )
        hold = answeredHold
        heldBy = service.asBinder().also { binder ->
            runCatching { binder.linkToDeath(helperDied, 0) }.onFailure { Log.w(TAG, "Could not watch the helper", it) }
        }
        readScreenShape()
        wallTries = 0
        pickWallpaper()
        if (!addSurround()) {
            val mine = hold
            worker.execute { runCatching { service.stopSmallScreen(mine) } }
            phase = Phase.OFF
            fail("Small screen could not show its controls")
            return
        }
        phase = Phase.ENTERING
        val target = placedPose(onRight)
        animate(target, ENTER_MILLIS) {
            phase = Phase.ON
            surround?.controlsShown = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) surround?.updateTouchArea()
            Log.i(
                TAG,
                "Small screen on: ${"%.2f".format(target.scale)} at ${target.x.toInt()},${target.y.toInt()}, " +
                    "margins ${margins.side.toInt()}/${margins.bottom.toInt()} px, nav strip ${navStrip.toInt()} px " +
                    "(${if (gestural) "gestures" else "buttons"}), corners ${corners.joinToString("/") { it.toInt().toString() }}, " +
                    "wallpaper ${wallPicture?.let { "${it.width}x${it.height}" } ?: "not ready"}",
            )
            onLanded()
        }
    }

    private fun finishExit(why: String, tellHelper: Boolean = true) {
        stopAnimation()
        heldBy?.let { runCatching { it.unlinkToDeath(helperDied, 0) } }
        heldBy = null
        removeSurround()
        val service = helper.service
        val mine = hold
        hold = 0L
        if (tellHelper && service != null && mine != 0L) worker.execute { runCatching { service.stopSmallScreen(mine) } }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) for (leash in leashes) runCatching { leash.release() }
        leashes = emptyList()
        phase = Phase.OFF
        shown = SmallScreenPose.FULL
        onPoseChanged(null)
        Log.i(TAG, "Small screen off ($why)")
    }

    private fun fail(message: String) {
        Log.w(TAG, message)
        phase = Phase.OFF
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    // ---- placement ----

    private fun topLimit(): Float = context.resources.displayMetrics.density * TOP_ROOM_DP

    private fun placedPose(onRight: Boolean): SmallScreenPose {
        val scale = preferences.getInt(KEY_SCALE_PERCENT, (SmallScreenPlacement.DEFAULT_SCALE * 100).toInt()) / 100f
        val side = if (onRight) "right" else "left"
        val sideGap = preferences.getFloat("${KEY_SIDE_GAP}_$side", 0f)
        val bottomGap = preferences.getFloat("${KEY_BOTTOM_GAP}_$side", 0f)
        return SmallScreenPlacement.pose(screenW, screenH, scale, onRight, sideGap, bottomGap, topLimit(), margins)
    }

    /** Reads the phone's corners and navigation strip, and from them the room kept round the small screen. */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun readScreenShape() {
        val density = context.resources.displayMetrics.density
        val metrics = windowManager.currentWindowMetrics
        val insets = metrics.windowInsets
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val positions = intArrayOf(
                RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT,
                RoundedCorner.POSITION_BOTTOM_RIGHT, RoundedCorner.POSITION_BOTTOM_LEFT,
            )
            for (i in positions.indices) corners[i] = insets.getRoundedCorner(positions[i])?.radius?.toFloat() ?: 0f
        }
        navStrip = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom.toFloat()
        gestural = runCatching { Settings.Secure.getInt(context.contentResolver, "navigation_mode", 2) == 2 }.getOrDefault(true)
        val side = SIDE_MARGIN_DP * density
        margins = SmallScreenMargins(
            side = side,
            bottom = SmallScreenPlacement.bottomRoom(navStrip, gestural, PILL_HEIGHT_DP * density, PILL_CLEARANCE_DP * density, side),
        )
    }

    // ---- Home's photo round it ----

    private fun prewarmWallpaper() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val bounds = runCatching { windowManager.currentWindowMetrics.bounds }.getOrNull() ?: return
        wallpaper.refresh(WALLPAPER_BLUR_PERCENT, bounds.width(), bounds.height())
    }

    /**
     * Takes the blurred photo for this screen once it is ready (it is made off the main thread); until then, and where
     * Home has no photo (someone else's live wallpaper), the room round the small screen stays plain and dark.
     */
    private fun pickWallpaper() {
        handler.removeCallbacks(wallRetry)
        if (phase == Phase.OFF || screenW <= 0 || screenH <= 0) return
        val stamp = wallpaper.readyStamp(WALLPAPER_BLUR_PERCENT, screenW, screenH)
        if (stamp == null) {
            // Asked for once per small screen; refresh does nothing if the picture is already being made.
            if (wallTries == 0) wallpaper.refresh(WALLPAPER_BLUR_PERCENT, screenW, screenH)
            if (++wallTries <= WALLPAPER_TRIES) handler.postDelayed(wallRetry, WALLPAPER_RETRY_MILLIS)
            else Log.i(TAG, "No Home photo for round the small screen (another app's live wallpaper, or none read)")
            return
        }
        if (stamp == wallStamp && wallPicture?.isRecycled == false) return
        // The old copy is left to the collector: a frame being drawn may still hold it.
        wallPicture = wallpaper.take(WALLPAPER_BLUR_PERCENT, screenW, screenH) ?: return
        wallStamp = stamp
        surround?.invalidate()
    }

    private fun savePlacement(pose: SmallScreenPose) {
        val side = if (onRight) "right" else "left"
        val (sideGap, bottomGap) = SmallScreenPlacement.gaps(pose, screenW, screenH, onRight)
        preferences.edit()
            .putInt(KEY_SCALE_PERCENT, (pose.scale * 100f).toInt())
            .putFloat("${KEY_SIDE_GAP}_$side", sideGap)
            .putFloat("${KEY_BOTTOM_GAP}_$side", bottomGap)
            .apply()
    }

    // ---- moving the layer ----

    private fun animate(target: SmallScreenPose, millis: Long, done: () -> Unit) {
        animFrom = shown
        animTo = target
        animStart = 0L
        animMillis = millis
        animDone = done
        Choreographer.getInstance().removeFrameCallback(frame)
        Choreographer.getInstance().postFrameCallback(frame)
    }

    private fun stopAnimation() {
        Choreographer.getInstance().removeFrameCallback(frame)
        animDone = null
    }

    private fun onFrame(frameTimeNanos: Long) {
        val now = frameTimeNanos / 1_000_000L
        if (animStart == 0L) animStart = now
        val linear = ((now - animStart).toFloat() / animMillis.coerceAtLeast(1)).coerceIn(0f, 1f)
        show(animFrom.towards(animTo, interpolator.getInterpolation(linear)), now = linear >= 1f)
        if (linear < 1f) {
            Choreographer.getInstance().postFrameCallback(frame)
        } else {
            val done = animDone
            animDone = null
            done?.invoke()
        }
    }

    /**
     * Puts the layer at [pose], in the same frame as the controls drawn round it, or at once when [now] (the
     * last frame of a move, and snapping back: a move left waiting for a draw that never comes would be lost).
     */
    private fun show(pose: SmallScreenPose, now: Boolean = false) {
        shown = pose
        val view = surround
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && appMovesLayer && leashes.isNotEmpty()) {
            val t = SurfaceControl.Transaction()
            // Clipped to the screen's own edges: Android draws the wallpaper 10% larger than the screen, and shrunk
            // that spilled past the small screen (38 px of wallpaper beside it, 85 px above it, on Home and round the
            // shade, Pixel 2026-11-09). Full size again, the clip goes.
            val crop = if (pose == SmallScreenPose.FULL) null else Rect(0, 0, screenW, screenH)
            for (leash in leashes) {
                t.setScale(leash, pose.scale, pose.scale)
                t.setPosition(leash, pose.x, pose.y)
                t.setCrop(leash, crop)
            }
            val root = view?.takeIf { it.isAttachedToWindow }?.rootSurfaceControl
            if (!now && root != null) {
                root.applyTransactionOnDraw(t)
            } else {
                t.apply()
            }
        } else {
            val service = helper.service
            runCatching { service?.setSmallScreenTransform(pose.scale, pose.x, pose.y) }
        }
        view?.invalidate()
        onPoseChanged(if (phase == Phase.OFF) null else pose)
    }

    // ---- the controls round it ----

    private fun addSurround(): Boolean {
        val view = SurroundView()
        val oplus = isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                // ColorOS turns off an Accessibility service whose overlay covers 95% of the screen:
                // there the window stays below the status bar, as the panels do.
                (if (oplus) 0 else WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "Gesture small screen"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                setFitInsetsTypes(0)
            }
        }
        return runCatching {
            windowManager.addView(view, params)
            surround = view
            true
        }.onFailure { Log.w(TAG, "Could not add Small screen's controls", it) }.getOrDefault(false)
    }

    private fun removeSurround() {
        val view = surround ?: return
        surround = null
        runCatching { windowManager.removeViewImmediate(view) }
    }

    private fun swapSide() {
        onRight = !onRight
        preferences.edit().putBoolean(KEY_LAST_SIDE_RIGHT, onRight).apply()
        val target = placedPose(onRight)
        surround?.controlsShown = false
        phase = Phase.ENTERING
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) surround?.updateTouchArea()
        animate(target, SWAP_MILLIS) {
            phase = Phase.ON
            surround?.controlsShown = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) surround?.updateTouchArea()
        }
        Log.i(TAG, "Small screen to the ${if (onRight) "right" else "left"}")
    }

    private enum class Grab { NONE, EMPTY, BAR, GRIP, ARROW }

    @SuppressLint("ViewConstructor")
    private inner class SurroundView : View(context) {
        private val density = resources.displayMetrics.density
        private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(225, 236, 238, 244) }
        private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 255, 255, 255) }
        private val discRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * density
            color = Color.argb(90, 255, 255, 255)
        }
        private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.5f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = Color.argb(235, 255, 255, 255)
        }
        private val wallPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val dimColor = Color.argb(WALLPAPER_DIM_ALPHA, 0, 0, 0)
        private val plainColor = Color.rgb(12, 14, 20)
        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(SHADOW_STEP_ALPHA, 0, 0, 0) }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = RIM_DP * density
            color = Color.argb(RIM_ALPHA, 255, 255, 255)
        }
        private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(242, 243, 247) }
        private val screenRect = RectF()
        private val ring = RectF()
        private val radii = FloatArray(8)
        private val ringRadii = FloatArray(8)
        private val edgePath = Path()
        private val ringPath = Path()
        private val touchPath = Path()
        private val touchRadii = FloatArray(8)
        private val location = IntArray(2)
        private val path = Path()
        var controlsShown = false
            set(value) {
                if (field == value) return
                field = value
                invalidate()
            }

        private var grab = Grab.NONE
        private var downX = 0f
        private var downY = 0f
        private var downAt = 0L
        private var moved = false
        private var grabPose = SmallScreenPose.FULL

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            // Nothing is taken until the small screen has landed.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) updateTouchArea()
        }

        private fun offsetX(): Float { getLocationOnScreen(location); return location[0].toFloat() }
        private fun offsetY(): Float { getLocationOnScreen(location); return location[1].toFloat() }

        private fun mini(): RectF = shown.rect(screenW, screenH)

        private fun barZone(m: RectF): RectF {
            val half = 72f * density
            return RectF(m.centerX() - half, m.top - 52f * density, m.centerX() + half, m.top)
        }

        private fun gripCorner(m: RectF): Pair<Float, Float> = (if (onRight) m.left else m.right) to m.top

        private fun gripZone(m: RectF): RectF {
            val (cx, cy) = gripCorner(m)
            val r = 34f * density
            return RectF(cx - r, cy - r, cx + r, cy + r)
        }

        /**
         * The arrow's middle: in the band on the empty side, or, when that band is too narrow for it (above about
         * 85% on the Pixel), above the small screen beside the grab bar, towards the other corner.
         */
        private fun arrowCenter(m: RectF): Pair<Float, Float> {
            val band = if (onRight) m.left else screenW - m.right
            if (band >= 60f * density) {
                val cx = if (onRight) m.left / 2f else (m.right + screenW) / 2f
                return cx to m.centerY()
            }
            val besideBar = (72f + 14f + 26f) * density
            val cx = if (onRight) m.centerX() - besideBar else m.centerX() + besideBar
            return cx to m.top - 28f * density
        }

        override fun onDraw(canvas: Canvas) {
            // Drawn from the first frame of the move to the last of the way back, so the room round the small screen
            // is never bare; the controls only once it has landed.
            if (shown == SmallScreenPose.FULL || phase == Phase.OFF || phase == Phase.STARTING) return
            val ox = offsetX()
            val oy = offsetY()
            canvas.save()
            canvas.translate(-ox, -oy)
            val m = mini()
            drawSurroundings(canvas, m)
            if (controlsShown) drawControls(canvas, m)
            canvas.restore()
        }

        /** [path] set to [r] with the phone's own corners at the small screen's scale, each grown by [grow]. */
        private fun cornerPath(path: Path, r: RectF, grow: Float, out: FloatArray) {
            for (i in 0 until 4) {
                val radius = (corners[i] * shown.scale + grow).coerceAtLeast(0f)
                out[i * 2] = radius
                out[i * 2 + 1] = radius
            }
            path.reset()
            path.addRoundRect(r, out, Path.Direction.CW)
        }

        /**
         * Everything outside the small screen: Home's photo, blurred and dimmed (plain dark until it is ready), a soft
         * shadow under the small screen, the pill under its middle; then a thin rim just outside its edge. Its corners
         * are the phone's, scaled, so the controls' window covers what the moved layer shows past them.
         */
        private fun drawSurroundings(canvas: Canvas, m: RectF) {
            cornerPath(edgePath, m, 0f, radii)
            canvas.save()
            canvas.clipOutPath(edgePath)
            // Navigation buttons stay in view: only a pill's strip is covered.
            if (!gestural && navStrip > 0f) canvas.clipRect(0f, 0f, screenW.toFloat(), screenH - navStrip)
            screenRect.set(0f, 0f, screenW.toFloat(), screenH.toFloat())
            val picture = wallPicture?.takeIf { !it.isRecycled }
            if (picture != null) {
                canvas.drawBitmap(picture, null, screenRect, wallPaint)
                canvas.drawColor(dimColor)
            } else {
                canvas.drawColor(plainColor)
            }
            // Stacked translucent rings, a little deeper below: light from above. Never a blur filter on a moving shape.
            for (step in SHADOW_STEPS_DP) {
                val d = step * density
                ring.set(m.left - d, m.top - d * 0.6f, m.right + d, m.bottom + d * 1.3f)
                cornerPath(ringPath, ring, d, ringRadii)
                canvas.drawPath(ringPath, shadowPaint)
            }
            if (gestural && navStrip > 0f) drawPill(canvas, m)
            canvas.restore()
            val half = rimPaint.strokeWidth / 2f
            ring.set(m.left - half, m.top - half, m.right + half, m.bottom + half)
            cornerPath(ringPath, ring, half, ringRadii)
            canvas.drawPath(ringPath, rimPaint)
        }

        /**
         * The pill under the small screen's middle, at the height of the phone's own (the middle of the navigation
         * strip), so a home swipe from it still starts where Android takes one. It shows once the small screen has
         * risen clear of the phone's pill, which is covered from then on, so two are never seen together.
         */
        private fun drawPill(canvas: Canvas, m: RectF) {
            val h = PILL_HEIGHT_DP * density
            val w = PILL_WIDTH_DP * density * shown.scale
            val cy = screenH - navStrip / 2f
            val clear = (cy - h / 2f) - m.bottom
            val shownBy = (clear / (PILL_CLEARANCE_DP * density * 0.8f)).coerceIn(0f, 1f)
            if (shownBy <= 0f) return
            pillPaint.alpha = (PILL_ALPHA * shownBy).toInt()
            canvas.drawRoundRect(m.centerX() - w / 2f, cy - h / 2f, m.centerX() + w / 2f, cy + h / 2f, h / 2f, h / 2f, pillPaint)
        }

        private fun drawControls(canvas: Canvas, m: RectF) {
            // Grab bar
            val barW = 40f * density
            val barH = 5f * density
            val barY = m.top - 18f * density
            canvas.drawRoundRect(m.centerX() - barW, barY - barH / 2, m.centerX() + barW, barY + barH / 2, barH, barH, barPaint)
            // Resize grip: an arc just outside the inner top corner, following its curve
            val r = (if (onRight) corners[0] else corners[1]) * shown.scale
            val out = 9f * density
            val arc = r + out
            if (onRight) {
                val cx = m.left + r
                val cy = m.top + r
                if (r > 4f * density) {
                    path.reset()
                    path.addArc(cx - arc, cy - arc, cx + arc, cy + arc, 225f - GRIP_SWEEP / 2f, GRIP_SWEEP)
                } else {
                    gripBracket(m.left - out, m.top - out, 1f)
                }
            } else {
                val cx = m.right - r
                val cy = m.top + r
                if (r > 4f * density) {
                    path.reset()
                    path.addArc(cx - arc, cy - arc, cx + arc, cy + arc, 315f - GRIP_SWEEP / 2f, GRIP_SWEEP)
                } else {
                    gripBracket(m.right + out, m.top - out, -1f)
                }
            }
            canvas.drawPath(path, markPaint)
            // Arrow to the other corner
            arrowCenter(m).let { (cx, cy) ->
                val r = 26f * density
                canvas.drawCircle(cx, cy, r, discPaint)
                canvas.drawCircle(cx, cy, r, discRim)
                val c = 7f * density
                val dir = if (onRight) -1f else 1f
                path.reset()
                path.moveTo(cx - dir * c * 0.5f, cy - c)
                path.lineTo(cx + dir * c * 0.7f, cy)
                path.lineTo(cx - dir * c * 0.5f, cy + c)
                canvas.drawPath(path, markPaint)
            }
        }

        /** A square corner bracket at [x], [y] (phones without rounded corners), its arms going right when [dir] is 1. */
        private fun gripBracket(x: Float, y: Float, dir: Float) {
            val arm = 20f * density
            path.reset()
            path.moveTo(x, y + arm)
            path.lineTo(x, y)
            path.lineTo(x + dir * arm, y)
        }

        /** Touches are taken only in the dark area round the small screen, never on it or the gesture bar. */
        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        fun updateTouchArea() {
            val root = rootSurfaceControl ?: return
            val ox = offsetX().toInt()
            val oy = offsetY().toInt()
            val region = Region(0, 0, this.width.coerceAtLeast(1), this.height.coerceAtLeast(1))
            if (phase == Phase.ON) {
                // The small screen's own shape, its corners rounded as drawn: the corners outside the curve show the room
                // round it and are taken here, so the resize grip's arc (which runs inside the square's corner) can be
                // grabbed along its whole length. A square cut-out left the grip's middle to the app below.
                val m = mini()
                ring.set(m.left - ox, m.top - oy, m.right - ox, m.bottom - oy)
                cornerPath(touchPath, ring, 0f, touchRadii)
                val shape = Region().apply { setPath(touchPath, Region(0, 0, this@SurroundView.width.coerceAtLeast(1), this@SurroundView.height.coerceAtLeast(1))) }
                region.op(shape, Region.Op.DIFFERENCE)
                val bottomBar = (BOTTOM_BAR_DP * density).toInt()
                region.op(Rect(0, screenH - bottomBar - oy, this.width, this.height), Region.Op.DIFFERENCE)
                // The handles stay where they are on the real screen and keep their swipes, in the dark area too.
                for (handle in handleAreas()) {
                    region.op(Rect(handle).apply { offset(-ox, -oy) }, Region.Op.DIFFERENCE)
                }
            } else {
                region.setEmpty()
            }
            root.setTouchableRegion(region)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (phase != Phase.ON) return false
            val x = event.rawX
            val y = event.rawY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val m = mini()
                    downX = x
                    downY = y
                    downAt = SystemClock.uptimeMillis()
                    moved = false
                    grabPose = shown
                    val arrow = arrowCenter(m)
                    grab = when {
                        gripZone(m).contains(x, y) -> Grab.GRIP
                        barZone(m).contains(x, y) -> Grab.BAR
                        hypot(x - arrow.first, y - arrow.second) < 40f * density -> Grab.ARROW
                        else -> Grab.EMPTY
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && hypot(x - downX, y - downY) > slop) moved = true
                    if (!moved) return true
                    when (grab) {
                        Grab.BAR -> {
                            val next = SmallScreenPlacement.clamp(
                                grabPose.copy(x = grabPose.x + (x - downX), y = grabPose.y + (y - downY)),
                                screenW, screenH, topLimit(), margins,
                            )
                            show(next)
                        }
                        Grab.GRIP -> {
                            // The grip is the inner top corner; the outer bottom corner stays.
                            val anchorX = if (onRight) grabPose.x + screenW * grabPose.scale else grabPose.x
                            val anchorY = grabPose.y + screenH * grabPose.scale
                            val fromWidth = abs(anchorX - x) / screenW
                            val fromHeight = (anchorY - y) / screenH
                            val scale = maxOf(fromWidth, fromHeight)
                            show(SmallScreenPlacement.resized(grabPose, screenW, screenH, onRight, scale, topLimit(), margins))
                        }
                        else -> Unit
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val quick = SystemClock.uptimeMillis() - downAt < TAP_MILLIS
                    when (grab) {
                        Grab.BAR, Grab.GRIP -> if (moved) {
                            val side = SmallScreenPlacement.isRight(shown, screenW)
                            onRight = side
                            preferences.edit().putBoolean(KEY_LAST_SIDE_RIGHT, onRight).apply()
                            savePlacement(shown)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) updateTouchArea()
                            invalidate()
                            Log.i(TAG, "Small screen ${if (grab == Grab.GRIP) "resized" else "moved"} to ${"%.2f".format(shown.scale)} at ${shown.x.toInt()},${shown.y.toInt()}")
                        }
                        Grab.ARROW -> if (!moved) swapSide()
                        Grab.EMPTY -> if (!moved && quick) {
                            if (panelOpen()) {
                                Log.i(TAG, "Tap in the dark area with a panel open: closing the panel")
                                closePanels()
                            } else {
                                exit(animated = true, why = "tap outside")
                            }
                        }
                        Grab.NONE -> Unit
                    }
                    grab = Grab.NONE
                }
                MotionEvent.ACTION_CANCEL -> {
                    if ((grab == Grab.BAR || grab == Grab.GRIP) && moved) {
                        savePlacement(shown)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) updateTouchArea()
                    }
                    grab = Grab.NONE
                }
            }
            return true
        }
    }

    /**
     * The switch for the bottom bar swipe moved. On: Pixel's own One-handed mode (and its swipe for notifications)
     * is switched off, since it answers the same swipe and holds the same layer, and what was on is remembered. Off:
     * what this switched off is switched back on, so the swipe is Pixel's again.
     */
    fun handOverPixelSwipe(ours: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val service = helper.service
        if (service == null) {
            if (!shiikiReady()) {
                Log.w(TAG, "Pixel's one-handed swipe not handed over: Shiiki is not running")
                return
            }
            pendingHandOver = ours
            helper.connect()
            return
        }
        // One at a time, on the one worker thread, each reading and saving the record itself: a quick on and off
        // could otherwise read the record before the "on" had saved it and leave Pixel's mode off.
        worker.execute {
            val restore = preferences.getString(KEY_PIXEL_SWITCHED_OFF, "").orEmpty()
            if (!ours && restore.isEmpty()) return@execute
            val changed = runCatching { service.handOverOneHandedSwipe(ours, restore) }
                .onFailure { Log.w(TAG, "Could not hand over Pixel's one-handed swipe", it) }
                .getOrNull() ?: return@execute
            if (ours) {
                if (changed.isEmpty()) return@execute
                val kept = (restore.split(',') + changed.split(',')).filter(String::isNotBlank).distinct()
                preferences.edit().putString(KEY_PIXEL_SWITCHED_OFF, kept.joinToString(",")).commit()
                Log.i(TAG, "Pixel's own swipe switched off for Small screen: $changed")
            } else {
                preferences.edit().remove(KEY_PIXEL_SWITCHED_OFF).commit()
                Log.i(TAG, "Pixel's own swipe given back: $changed")
                if (changed.isEmpty()) return@execute
            }
            handler.post {
                val text = if (ours) "Pixel's One-handed mode is off while Small screen has the swipe" else "Pixel's One-handed mode is back on"
                Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Tests: forgets the size and gaps saved by dragging, so the next small screen is the default 70% in the corner. */
    fun forgetPlacement() {
        preferences.edit().apply {
            remove(KEY_SCALE_PERCENT)
            for (side in listOf("left", "right")) {
                remove("${KEY_SIDE_GAP}_$side")
                remove("${KEY_BOTTOM_GAP}_$side")
            }
        }.apply()
    }

    /** Tests and his phone: what was switched off by hand for Small screen, so turning the swipe off gives it back. */
    fun rememberPixelSwitchedOff(keys: String) {
        preferences.edit().putString(KEY_PIXEL_SWITCHED_OFF, keys).apply()
    }

    private val refreshTouchArea = Runnable {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && phase == Phase.ON) surround?.updateTouchArea()
    }

    /**
     * The handles moved or changed size (the keyboard came or went, a setting changed): the controls leave their new
     * places free. Read again a little later too, since a window's new place reaches it a frame or more after it moved.
     */
    fun handlesMoved() {
        if (phase != Phase.ON) return
        handler.removeCallbacks(refreshTouchArea)
        handler.postDelayed(refreshTouchArea, 32L)
        handler.postDelayed(refreshTouchArea, 160L)
        handler.postDelayed(refreshTouchArea, 400L)
    }

    private fun shiikiReady(): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    companion object {
        const val TAG = "GestureSmallScreen"
        const val KEY_SCALE_PERCENT = "small_screen_scale_percent"
        const val KEY_SIDE_GAP = "small_screen_side_gap"
        const val KEY_BOTTOM_GAP = "small_screen_bottom_gap"
        const val KEY_BOTTOM_BAR_SWIPE = "small_screen_bottom_bar_swipe"
        /** Which of Pixel's own swipe settings the switch above switched off ("a,b"), to give back; this phone's only. */
        const val KEY_PIXEL_SWITCHED_OFF = "small_screen_pixel_switched_off"
        const val KEY_LAST_SIDE_RIGHT = "small_screen_last_side_right"
        /** Tests only: the helper gives the screen back by itself after this many ms (0: never). */
        const val KEY_TEST_GIVE_BACK = "small_screen_test_give_back_millis"
        private const val ENTER_MILLIS = 340L
        private const val EXIT_MILLIS = 280L
        private const val SWAP_MILLIS = 360L
        private const val CONNECT_TIMEOUT_MILLIS = 4000L
        private const val TAP_MILLIS = 450L
        /** The small screen's top never goes above this, so the grab bar above it stays on screen. */
        private const val TOP_ROOM_DP = 64f
        /** The gesture bar's strip along the bottom, left to Android's own home swipe. */
        private const val BOTTOM_BAR_DP = 24f
        /** The least room between the small screen and the screen's side (and bottom). */
        private const val SIDE_MARGIN_DP = 12f
        /** The pill under the small screen: the Pixel's own measured 284 x 10 px (2026-11-10), its length scaled. */
        private const val PILL_WIDTH_DP = 108f
        private const val PILL_HEIGHT_DP = 3.8f
        private const val PILL_ALPHA = 235
        /** How far the small screen's bottom stays above the pill. */
        private const val PILL_CLEARANCE_DP = 4f
        /** "Slightly blurred": lighter than Visual Recents' usual 50%. */
        private const val WALLPAPER_BLUR_PERCENT = 22
        private const val WALLPAPER_DIM_ALPHA = 72
        private const val WALLPAPER_TRIES = 20
        private const val WALLPAPER_RETRY_MILLIS = 150L
        private val SHADOW_STEPS_DP = floatArrayOf(2f, 5f, 9f, 14f)
        private const val SHADOW_STEP_ALPHA = 14
        private const val RIM_DP = 1f
        private const val RIM_ALPHA = 105
        /** The resize grip's arc, in degrees, centred on the corner. */
        private const val GRIP_SWEEP = 60f
    }
}
