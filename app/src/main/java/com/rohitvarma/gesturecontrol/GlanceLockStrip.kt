package com.rohitvarma.gesturecontrol

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.hardware.display.DisplayManager
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot

/** What one look at the screen found. */
internal sealed interface GlanceRead {
    /** The Pixel Launcher is not the app in front, or something of the system's is over it. */
    data object NotHome : GlanceRead

    /** The launcher is in front, but At a Glance is not at rest on screen or has no empty part. */
    data object NoStrip : GlanceRead

    /** The row, and where the date and the weather are written on it. Screen pixels. */
    data class Strip(val left: Int, val top: Int, val right: Int, val bottom: Int, val written: List<GlanceBox>) : GlanceRead {
        fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom

        /** A single tap here is still the launcher's (the calendar, the weather). */
        fun onWriting(x: Float, y: Float): Boolean =
            written.any { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
    }
}

internal data class GlanceBox(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** At a Glance's row and what is written on it, in screen pixels. */
internal data class GlanceRow(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val content: List<GlanceBox>,
)

internal object GlanceLockGeometry {
    const val HOLE_PAD_DP = 6f
    const val MIN_WIDTH_DP = 72f
    // Edge handles (Gesture Control's and other apps') live in the screen's last few dp.
    const val EDGE_CLEAR_DP = 28f
    const val NEAR_DP = 60f

    fun encode(strip: GlanceRead.Strip): String =
        (listOf(GlanceBox(strip.left, strip.top, strip.right, strip.bottom)) + strip.written)
            .joinToString(";") { "${it.left},${it.top},${it.right},${it.bottom}" }

    fun decode(text: String?): GlanceRead.Strip? {
        val boxes = text?.split(";")?.map { part ->
            val n = part.split(",").mapNotNull(String::toIntOrNull)
            if (n.size != 4) return null
            GlanceBox(n[0], n[1], n[2], n[3])
        } ?: return null
        val row = boxes.firstOrNull() ?: return null
        return GlanceRead.Strip(row.left, row.top, row.right, row.bottom, boxes.drop(1))
    }

    /** Whether a row still moving is close enough to where it rested to be the same row arriving. */
    fun near(moving: GlanceRead.Strip, rest: GlanceRead.Strip, density: Float): Boolean {
        val reach = (NEAR_DP * density).toInt()
        return kotlin.math.abs(moving.left - rest.left) <= reach && kotlin.math.abs(moving.top - rest.top) <= reach &&
            kotlin.math.abs(moving.right - rest.right) <= reach && kotlin.math.abs(moving.bottom - rest.bottom) <= reach
    }

    /**
     * At a Glance's whole row, short of the screen's edge, and where its lines are written. The
     * launcher makes the whole row one button that opens the calendar, so the rest looks like
     * empty home screen and is not. A strip only to the right of the text left the calendar
     * under a tap just beside the date, or above and below it (2026-10-13).
     */
    fun strip(row: GlanceRow, screenWidth: Int, density: Float): GlanceRead {
        // A page being turned or a row springing in is not at rest inside the screen.
        if (row.left < 0 || row.right > screenWidth || row.bottom <= row.top) return GlanceRead.NoStrip
        val right = minOf(row.right, screenWidth - (EDGE_CLEAR_DP * density).toInt())
        if (right - row.left < MIN_WIDTH_DP * density) return GlanceRead.NoStrip
        val pad = (HOLE_PAD_DP * density).toInt()
        val written = row.content.mapNotNull { box ->
            val hole = GlanceBox(
                maxOf(box.left - pad, row.left),
                maxOf(box.top - pad, row.top),
                minOf(box.right + pad, right),
                minOf(box.bottom + pad, row.bottom),
            )
            hole.takeIf { it.right > it.left && it.bottom > it.top }
        }
        // Nothing written that can be found: the row is not laid out as expected, so leave it be.
        if (written.isEmpty()) return GlanceRead.NoStrip
        if (written.any { it.left == row.left && it.right == right && it.top == row.top && it.bottom == row.bottom }) {
            return GlanceRead.NoStrip
        }
        return GlanceRead.Strip(row.left, row.top, right, row.bottom, written)
    }
}

/** Two quick taps close together; anything else starts over. Times in milliseconds. */
internal class GlanceDoubleTap(private val maxGapMillis: Long, private val maxDistancePx: Float) {
    private var lastAt = Long.MIN_VALUE
    private var lastX = 0f
    private var lastY = 0f

    fun tap(atMillis: Long, x: Float, y: Float): Boolean {
        val second = lastAt != Long.MIN_VALUE && atMillis - lastAt in 0..maxGapMillis &&
            hypot(x - lastX, y - lastY) <= maxDistancePx
        if (second) {
            lastAt = Long.MIN_VALUE
        } else {
            lastAt = atMillis
            lastX = x
            lastY = y
        }
        return second
    }

    fun reset() {
        lastAt = Long.MIN_VALUE
    }
}

/**
 * An unseen window over the Pixel Launcher's whole At a Glance row, for "Double-tap Home to
 * lock". A tap there used to open the calendar, so the launcher was no longer in front when the
 * second tap came and nothing locked. The window takes those touches: two taps lock, one does
 * nothing, a pull down still opens the notifications. A single tap on the date or the weather is
 * handed on to the launcher a moment later, when no second tap has followed.
 *
 * The service only hears of windows coming and going, not of pages turning, so while the launcher
 * is in front the row is read again a few times a second on a worker thread, and the window takes
 * touches only once the row has read the same for a moment. A touch asks for a fresh read; a tap that turns out
 * to have landed on something else (a page turned a moment ago) is passed on.
 */
internal class GlanceLockStrip(
    private val service: AccessibilityService,
    private val windowManager: WindowManager,
    /** Main thread: the feature is on and none of Gesture Control's panels is open. */
    private val enabled: () -> Boolean,
    private val allowed: () -> Boolean,
    private val onDoubleTap: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "glance-lock-strip") }
    private val density = service.resources.displayMetrics.density
    private val slopPx = 12f * density
    private val doubleTap = GlanceDoubleTap(DOUBLE_TAP_GAP_MILLIS, 40f * density)
    private val powerManager = service.getSystemService(PowerManager::class.java)
    private val keyguardManager = service.getSystemService(KeyguardManager::class.java)

    private var view: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var shown: GlanceRead.Strip? = null
    private var touchable = false
    private var lastRead: GlanceRead = GlanceRead.NotHome
    private var lastReadSince = 0L
    // The row as it last lay at rest, kept across restarts of the app: on 2026-10-13 the process
    // had been restarted, the first swipe home found no resting place to cover, and his double
    // tap opened the calendar twice while the row sprang in.
    private val memory = service.getSharedPreferences("glance_lock_strip", Context.MODE_PRIVATE)
    private var lastAtRest: GlanceRead.Strip? = GlanceLockGeometry.decode(memory.getString(screenKey(), null))
    private var retries = 0
    private var reading = false
    private var readAgain = false
    private var watching = false
    private var destroyed = false
    private var lastLogged = ""

    private var downAt = 0L
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var pulledDown = false
    private class Tap(val x: Float, val y: Float, val at: Long)

    private enum class Front { AWAY, ARRIVING, TOP, UNDER }

    private val taps = ArrayList<Tap>()
    private var passingUntil = 0L
    private var asideUntil = 0L
    private var wasLocked = true
    private var lockedPolls = 0
    private var unlockedAt = 0L
    private var handOverX = 0f
    private var handOverY = 0f
    private val handOver = Runnable { passOn(handOverX, handOverY, "a single tap on the writing") }
    private var front = Front.AWAY
    private var arrivingSince = 0L

    private val poll = Runnable { read() }

    // An unlock that lands on the home screen need not announce any window.
    private val woke = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = noteChange()
    }

    // The screen coming on, told at once; the broadcast can be a third of a second behind.
    private val displays = service.getSystemService(DisplayManager::class.java)
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY && !watching && powerManager?.isInteractive == true) noteChange()
        }
    }

    init {
        displays?.registerDisplayListener(displayListener, handler)
        ContextCompat.registerReceiver(
            service,
            woke,
            IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /** Something on screen may have changed (a window came or went, a setting, the screen woke). */
    fun noteChange() {
        if (destroyed) return
        if (!enabled()) {
            stopWatching("off")
            return
        }
        retries = 0
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    /**
     * A finger has come down on a handle: take the window away now, before any panel opens.
     * With the strip on screen as one more layer, Quick Apps and Quick Controls showed their
     * icons, names and numbers a second or two after their cards on every opening on the home
     * screen; with it switched off, never (2026-10-13: 35 openings off, 10 on, flipped by the
     * test switch with no reinstall). It comes back as soon as the finger has lifted and no
     * panel shows; [ASIDE_MILLIS] after the lift covers the instant before a panel reports
     * itself open.
     */
    fun standAside() {
        asideUntil = SystemClock.uptimeMillis() + ASIDE_MILLIS
        if (view == null) return
        removeWindow()
        note("stood aside for a handle")
    }

    /** The finger has left the handle; a panel may be about to open. */
    fun handleReleased() {
        asideUntil = SystemClock.uptimeMillis() + ASIDE_MILLIS
        handler.removeCallbacks(poll)
        handler.postDelayed(poll, ASIDE_MILLIS)
    }

    fun destroy() {
        destroyed = true
        runCatching { service.unregisterReceiver(woke) }
        displays?.unregisterDisplayListener(displayListener)
        handler.removeCallbacks(poll)
        handler.removeCallbacks(handOver)
        removeWindow()
        executor.shutdownNow()
    }

    private fun read() {
        if (destroyed) return
        if (!enabled() || powerManager?.isInteractive != true) {
            wasLocked = true
            lockedPolls = 0
            stopWatching("screen off or feature off")
            return
        }
        if (keyguardManager?.isKeyguardLocked == true) {
            // He unlocks by fingerprint and double taps within a second (2026-10-13: the tap came
            // 0.4 s after the lock screen had gone, and the unlock's broadcast 0.15 s after the
            // tap). So while the lock screen is lit, ask it often; nothing announces its going.
            wasLocked = true
            stopWatching("locked")
            // Something left open over the lock screen (the camera) is asked less often.
            handler.postDelayed(poll, if (lockedPolls++ < LOCKED_FAST_POLLS) LOCKED_MILLIS else LOCKED_SLOW_MILLIS)
            return
        }
        lockedPolls = 0
        if (wasLocked) {
            wasLocked = false
            unlockedAt = SystemClock.uptimeMillis()
            retries = 0
            Log.i(TAG, "Unlocked")
        }
        // The lock screen's window keeps focus while it fades away over the launcher.
        val unlocking = SystemClock.uptimeMillis() - unlockedAt <= UNLOCKING_MILLIS
        if (reading) {
            readAgain = true
            return
        }
        reading = true
        executor.execute {
            val seen = runCatching { readScreen(unlocking) }
                .onFailure { Log.w(TAG, "Could not read At a Glance", it) }
                .getOrDefault(Seen(GlanceRead.NotHome, top = false, why = "read failed"))
            handler.post {
                reading = false
                if (destroyed) return@post
                apply(seen.read, seen.top, seen.why)
                if (readAgain) {
                    readAgain = false
                    handler.removeCallbacks(poll)
                    handler.post(poll)
                }
            }
        }
    }

    private fun apply(found: GlanceRead, top: Boolean, why: String) {
        val now = SystemClock.uptimeMillis()
        if (found != lastRead) lastReadSince = now
        lastRead = found
        handler.removeCallbacks(poll)
        if (found == GlanceRead.NotHome) {
            front = Front.AWAY
            resolveTaps(null, now)
            stopWatching("launcher not on screen")
            note("away: $why")
            // The last word of a home swipe can come late or not at all. Look again a few times
            // before resting.
            RETRY_MILLIS.getOrNull(retries++)?.let { handler.postDelayed(poll, it) }
            return
        }
        retries = 0
        watching = true
        // After a home swipe the app's window stays on top until its shrinking has played, about
        // 0.3 s, and Android says nothing until then; the launcher under it takes taps from the
        // start. So a launcher that has just come on screen under an app is "arriving" and is
        // covered already. One that was in front and got something over it (a chooser, an app
        // opening) is not, and one that stays under something is given up on.
        front = when {
            top -> Front.TOP
            front == Front.AWAY -> Front.ARRIVING.also { arrivingSince = now }
            front == Front.ARRIVING && now - arrivingSince <= ARRIVING_MILLIS -> Front.ARRIVING
            else -> Front.UNDER
        }
        val strip = found as? GlanceRead.Strip
        // Two reads can come back to back (a window event during a read), so agreeing is not
        // enough: the row must have stayed put for a moment. The drawer's drag moved it 30 px.
        val stable = front == Front.TOP && now - lastReadSince >= SETTLE_MILLIS
        if (strip != null && stable && strip != lastAtRest) {
            lastAtRest = strip
            rememberAtRest(strip)
        }
        // The launcher also springs the row in for most of a second after a home swipe
        // (2026-10-13: from 113, 328 to 50, 200 over 0.9 s). A row on its way to where it last
        // rested is covered at once, where it will rest.
        val rest = lastAtRest
        val cover = when {
            front == Front.UNDER || strip == null -> null
            stable -> strip
            // Never seen at rest (a new phone, a changed screen): cover it where it is now.
            rest == null -> strip
            else -> rest.takeIf { GlanceLockGeometry.near(strip, it, density) }
        }
        val clear = allowed()
        when {
            // No row to cover, or something of the system's over it: off the screen altogether,
            // at once. Only switching touches off reached input too late.
            strip == null -> removeWindow()
            // A panel is open or a finger is on a handle: no layer of ours over the home screen.
            !clear || now < asideUntil -> removeWindow()
            cover != null && now >= passingUntil -> show(cover)
            else -> setTouchable(false)
        }
        note(if (touchable) "strip at ${cover?.box()} $front${if (stable) "" else " moving"}" else "no strip (${strip?.box() ?: found}, $front, allowed=${allowed()}${if (why.isEmpty()) "" else ", $why"})")
        resolveTaps(cover.takeIf { touchable }, now)
        // Away for a handle or a panel: look often, to be back the moment it is over. He double
        // taps At a Glance right after closing a panel (2026-10-13: three taps in the half second
        // before the strip returned opened Weather).
        val away = !clear || now < asideUntil
        handler.postDelayed(poll, if (stable && taps.isEmpty() && !away) WATCH_MILLIS else MOVING_MILLIS)
    }

    /**
     * Taps wait here for a read made after them. With the launcher in front they count; while it
     * is still arriving they wait a little longer; otherwise the last one goes to what is there.
     */
    private fun resolveTaps(cover: GlanceRead.Strip?, now: Long) {
        if (taps.isEmpty()) return
        if (cover != null && front == Front.ARRIVING && now - taps.first().at <= TAP_WAIT_MILLIS) return
        val waiting = taps.toList()
        taps.clear()
        if (cover != null && front == Front.TOP) {
            waiting.forEach {
                if (cover.contains(it.x, it.y)) countTap(it.at, it.x, it.y, cover.onWriting(it.x, it.y))
                else passOn(it.x, it.y, "outside the row")
            }
        } else {
            val last = waiting.last()
            passOn(last.x, last.y, if (cover == null) "no row there ($front)" else "the launcher never came to the front")
        }
    }

    private fun stopWatching(why: String) {
        handler.removeCallbacks(poll)
        lastRead = GlanceRead.NotHome
        front = Front.AWAY
        taps.clear()
        handler.removeCallbacks(handOver)
        doubleTap.reset()
        if (watching || view != null) note("stopped: $why")
        watching = false
        removeWindow()
    }

    private fun screenKey(): String = service.resources.displayMetrics.let { "at_rest_${it.widthPixels}x${it.heightPixels}" }

    private fun rememberAtRest(strip: GlanceRead.Strip) {
        memory.edit().putString(screenKey(), GlanceLockGeometry.encode(strip)).apply()
    }

    private fun GlanceRead.Strip.box() = "($left, $top - $right, $bottom)"

    private fun note(what: String) {
        if (what == lastLogged) return
        lastLogged = what
        Log.i(TAG, what)
    }

    private class Seen(val read: GlanceRead, val top: Boolean, val why: String = "")

    // Worker thread.
    private fun readScreen(unlocking: Boolean): Seen {
        val windows = runCatching { service.windows }.getOrNull().orEmpty()
        // The shade or the power menu over the launcher: a system window has focus.
        val focused = windows.firstOrNull { it.isFocused }
        if (!unlocking && focused != null && focused.type != AccessibilityWindowInfo.TYPE_APPLICATION) {
            return Seen(GlanceRead.NotHome, top = false, why = "a system window has focus")
        }
        // What the system has on screen besides the bars: a heads-up notification, above all.
        // It has no focus, and the strip lay over it so it could not be tapped or swiped away.
        val systemBoxes = ArrayList<Rect>()
        windows.forEach { window ->
            if (window.type != AccessibilityWindowInfo.TYPE_SYSTEM) return@forEach
            val box = Rect()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val region = android.graphics.Region()
                window.getRegionInScreen(region)
                box.set(region.bounds)
            } else {
                window.getBoundsInScreen(box)
            }
            if (!box.isEmpty) systemBoxes += box
        }
        // Our own screen-recording chip sits at the top of the row; the strip over it made its
        // Stop untappable (2026-10-14), so it counts as a window over the row too.
        ScreenRecordPill.onScreen?.let { systemBoxes += Rect(it) }
        val apps = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.sortedByDescending { it.layer }
        val roots = if (apps.isEmpty()) {
            listOfNotNull(runCatching { service.rootInActiveWindow }.getOrNull())
        } else {
            apps.mapNotNull { runCatching { it.root }.getOrNull() }
        }
        val index = roots.indexOfFirst { it.packageName?.toString() == PIXEL_LAUNCHER }
        if (index < 0) return Seen(GlanceRead.NotHome, top = false, why = "no launcher among ${roots.size} app windows")
        val root = roots[index]
        val top = index == 0
        val pager = runCatching { root.findAccessibilityNodeInfosByViewId(PAGER_ID) }.getOrNull()
            ?.firstOrNull { it.isVisibleToUser }
            ?: return Seen(GlanceRead.NoStrip, top)
        val row = Rect().also(pager::getBoundsInScreen)
        val content = ArrayList<GlanceBox>()
        val bounds = Rect()
        val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        stack.addLast(pager to 0)
        var visited = 0
        while (stack.isNotEmpty() && visited < MAX_NODES) {
            val (node, depth) = stack.removeLast()
            visited++
            if (!node.isVisibleToUser) continue
            val written = node.text != null || node.contentDescription != null ||
                (node.isClickable && node.childCount == 0)
            if (depth > 0 && written) {
                node.getBoundsInScreen(bounds)
                if (!bounds.isEmpty) content += GlanceBox(bounds.left, bounds.top, bounds.right, bounds.bottom)
            }
            if (depth < MAX_DEPTH) {
                for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it to depth + 1) }
            }
        }
        val screenWidth = service.resources.displayMetrics.widthPixels
        val found = GlanceLockGeometry.strip(GlanceRow(row.left, row.top, row.right, row.bottom, content), screenWidth, density)
        if (found is GlanceRead.Strip) {
            val over = systemBoxes.firstOrNull { it.intersects(found.left, found.top, found.right, found.bottom) }
            if (over != null) return Seen(GlanceRead.NoStrip, top, why = "a system window at $over is over the row")
        }
        return Seen(found, top)
    }

    private fun show(strip: GlanceRead.Strip) {
        val current = params
        val existing = view
        val left = strip.left
        if (existing != null && current != null) {
            if (strip == shown && touchable) return
            shown = strip
            current.x = left
            current.y = strip.top
            current.width = strip.right - left
            current.height = strip.bottom - strip.top
            current.flags = current.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            touchable = runCatching { windowManager.updateViewLayout(existing, current) }.isSuccess
            return
        }
        shown = strip
        val created = StripView()
        val layout = WindowManager.LayoutParams(
            strip.right - left,
            strip.bottom - strip.top,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = left
            y = strip.top
            title = "Gesture glance lock"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (runCatching { windowManager.addView(created, layout) }.isSuccess) {
            view = created
            params = layout
            touchable = true
        }
    }

    private fun setTouchable(on: Boolean) {
        val existing = view ?: return
        val current = params ?: return
        if (touchable == on) return
        current.flags = if (on) {
            current.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            current.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        if (runCatching { windowManager.updateViewLayout(existing, current) }.isSuccess) touchable = on
        if (!on) doubleTap.reset()
    }

    private fun removeWindow() {
        view?.let { runCatching { windowManager.removeViewImmediate(it) } }
        view = null
        params = null
        shown = null
        touchable = false
    }

    private fun countTap(atMillis: Long, x: Float, y: Float, onWriting: Boolean) {
        handler.removeCallbacks(handOver)
        if (!doubleTap.tap(atMillis, x, y)) {
            Log.i(TAG, "Tap at (${x.toInt()}, ${y.toInt()}): first${if (onWriting) ", on the writing" else ""}")
            // On the date or the weather a lone tap is the launcher's: it goes on if no second
            // one follows. He taps "near the date" to lock, and a finger near it is on it.
            if (onWriting) {
                handOverX = x
                handOverY = y
                handler.postDelayed(handOver, HAND_OVER_MILLIS)
            }
            return
        }
        Log.i(TAG, "Double tap on At a Glance's empty part at (${x.toInt()}, ${y.toInt()})")
        onDoubleTap()
    }

    /** The tap was not ours: step out of the way and give it to what is really there. */
    private fun passOn(x: Float, y: Float, why: String) {
        // Not back in the way before the tap has landed, or it would come round again.
        passingUntil = SystemClock.uptimeMillis() + PASS_ON_DELAY_MILLIS + PASS_ON_TAP_MILLIS + 150L
        // Taken away, not just made untouchable: that change reached input too late, the tap came
        // back to this window and was passed on a second time (2026-10-13).
        removeWindow()
        doubleTap.reset()
        Log.i(TAG, "Passed on a tap at (${x.toInt()}, ${y.toInt()}): $why")
        handler.postDelayed({
            if (destroyed) return@postDelayed
            val stroke = GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0L, PASS_ON_TAP_MILLIS)
            runCatching { service.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null) }
        }, PASS_ON_DELAY_MILLIS)
    }

    private fun onStripTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downAt = event.eventTime
                downX = event.rawX
                downY = event.rawY
                moved = false
                pulledDown = false
                handler.removeCallbacks(handOver)
                // Is this still At a Glance? The answer is back long before the finger lifts.
                handler.removeCallbacks(poll)
                read()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (hypot(dx, dy) > slopPx) moved = true
                // The launcher opens the notifications on a pull down anywhere on the home screen.
                if (!pulledDown && dy > PULL_DOWN_DP * density && dy > abs(dx) * 1.5f) {
                    pulledDown = true
                    if (allowed()) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
                }
            }
            MotionEvent.ACTION_UP -> {
                val tap = !moved && event.eventTime - downAt <= TAP_MILLIS
                if (!tap) {
                    Log.i(TAG, "Touch at (${downX.toInt()}, ${downY.toInt()}) was no tap: moved=$moved, ${event.eventTime - downAt} ms")
                    doubleTap.reset()
                } else if (!allowed()) {
                    // One of Gesture Control's panels opened over the row since the last read.
                    passOn(downX, downY, "a panel is open")
                } else {
                    // Judged by a read made after the tap: is the row still there, and in front?
                    taps += Tap(downX, downY, SystemClock.uptimeMillis())
                    handler.removeCallbacks(poll)
                    read()
                }
            }
            MotionEvent.ACTION_CANCEL -> doubleTap.reset()
        }
        return true
    }

    private inner class StripView : View(service) {
        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean = onStripTouch(event)
    }

    companion object {
        // Off by default since 0.37.36 (2026-10-13) and behind a test switch,
        // GestureControlSettings.glanceLockStripEnabled: see AGENTS.md for why.
        private const val TAG = "GestureGlanceLock"
        const val PIXEL_LAUNCHER = "com.google.android.apps.nexuslauncher"
        private const val PAGER_ID = "$PIXEL_LAUNCHER:id/smartspace_card_pager"
        private const val MAX_NODES = 60
        private const val MAX_DEPTH = 6
        private const val SETTLE_MILLIS = 150L
        private const val WATCH_MILLIS = 500L
        private const val MOVING_MILLIS = 40L
        private const val ARRIVING_MILLIS = 1_200L
        private const val TAP_WAIT_MILLIS = 700L
        private const val HAND_OVER_MILLIS = 320L
        private const val ASIDE_MILLIS = 220L
        private const val LOCKED_MILLIS = 50L
        private const val LOCKED_SLOW_MILLIS = 250L
        private const val LOCKED_FAST_POLLS = 400
        private const val UNLOCKING_MILLIS = 1_500L
        private val RETRY_MILLIS = LongArray(15) { 40L } + LongArray(10) { 100L }
        private const val TAP_MILLIS = 300L
        private const val DOUBLE_TAP_GAP_MILLIS = 500L
        private const val PULL_DOWN_DP = 28f
        private const val PASS_ON_DELAY_MILLIS = 40L
        private const val PASS_ON_TAP_MILLIS = 40L
    }
}
