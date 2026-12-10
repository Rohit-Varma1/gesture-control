package com.rohitvarma.gesturecontrol

import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import android.view.Display
import android.view.SurfaceControl
import android.window.DisplayAreaAppearedInfo
import android.window.DisplayAreaInfo
import android.window.DisplayAreaOrganizer
import androidx.annotation.RequiresApi
import java.util.concurrent.Executor

/**
 * Small screen's helper side (2026-11-09), in the Shiiki helper, which runs as the shell: the shell
 * holds MANAGE_ACTIVITY_TASKS, so it may take hold of Android's one-handed screen layer, the one
 * Pixel's own one-handed mode slides down. Android hands it over in pieces, one per range of window
 * layers (OneHanded:0:14 holds the apps, wallpaper and keyboard, OneHanded:15:15 the status bar ...).
 * The piece holding Gesture Control's own windows (accessibility overlays) is left at full size, so
 * the handles, panels and Small screen's own controls stay where they are on the real screen.
 *
 * Android works out where every touch lands from where the layers are drawn, so a shrunk app still
 * takes taps where it is seen. When this process dies Android gives the layer back and the screen
 * returns to full size by itself (seen on the emulator); when the app dies, [listener] dies and the
 * screen is put back here.
 */
internal class SmallScreenHolder(private val run: (List<String>) -> ShellCommandResult) {
    private val thread = HandlerThread("small-screen").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private val lock = Any()

    private var organizer: DisplayAreaOrganizer? = null
    private var moved: List<SurfaceControl> = emptyList()
    /** Every piece Android handed over, the kept one too: released when let go, or their layers stay alive. */
    private var handed: List<SurfaceControl> = emptyList()
    private var names: List<String> = emptyList()
    private var kept: String? = null
    private var listener: ISmallScreenListener? = null
    private var stopping = false
    private var startedAt = 0L
    private var startBounds = Rect()
    private var lastTransform = "1.0 at 0,0"
    /** Which start the layer is held for: a stop for an older one (a reply that came after the app moved on) is ignored. */
    private var hold = 0L
    private var lastHold = 0L

    private val listenerDied = IBinder.DeathRecipient { stop("the app is gone") }
    private val giveBack = Runnable { stop("time limit", tell = true) }

    fun start(listener: ISmallScreenListener?, giveBackAfterMillis: Long): Bundle {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return Bundle().apply { putString(KEY_ERROR, "needs Android 14") }
        return synchronized(lock) { startLocked(listener, giveBackAfterMillis) }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun startLocked(listener: ISmallScreenListener?, giveBackAfterMillis: Long): Bundle {
        val answer = Bundle()
        if (listener == null) return answer.apply { putString(KEY_ERROR, "no listener") }
        stopLocked("started again", tell = false)
        if (run(listOf("/system/bin/settings", "get", "secure", PIXEL_ONE_HANDED_KEY)).output.trim() == "1") {
            return answer.apply { putString(KEY_ERROR, "Pixel's own One-handed mode is on: turn it off in Android's Settings") }
        }
        val created = object : DisplayAreaOrganizer(executor) {
            override fun onDisplayAreaAppeared(displayAreaInfo: DisplayAreaInfo, leash: SurfaceControl) {
                Log.i(TAG, "A piece appeared later: ${leashName(leash)} (left as it is)")
            }

            override fun onDisplayAreaVanished(displayAreaInfo: DisplayAreaInfo) {
                val ours = synchronized(lock) { stopping || organizer == null }
                if (!ours) {
                    Log.w(TAG, "Android took a piece of the layer away")
                    stop("the layer was taken away", tell = true)
                }
            }

            override fun onDisplayAreaInfoChanged(displayAreaInfo: DisplayAreaInfo) {
                if (displayAreaInfo.displayId != Display.DEFAULT_DISPLAY) return
                val bounds = boundsOf(displayAreaInfo)
                val changed = synchronized(lock) { organizer != null && !bounds.isEmpty && bounds != startBounds }
                if (changed) {
                    Log.i(TAG, "The screen changed shape ($bounds, was $startBounds)")
                    stop("the screen changed", tell = true)
                }
            }
        }
        val areas: List<DisplayAreaAppearedInfo> = try {
            created.registerOrganizer(DisplayAreaOrganizer.FEATURE_ONE_HANDED)
        } catch (failure: Throwable) {
            Log.w(TAG, "Could not take hold of the one-handed layer", failure)
            return answer.apply { putString(KEY_ERROR, "Android refused: ${failure.javaClass.simpleName}: ${failure.message}") }
        }
        val onScreen = areas.filter { it.displayAreaInfo.displayId == Display.DEFAULT_DISPLAY }
        // Pieces on other displays (a fold's other screen) are left alone; their handles are let go now.
        areas.filter { it.displayAreaInfo.displayId != Display.DEFAULT_DISPLAY }.forEach { runCatching { it.leash.release() } }
        if (onScreen.isEmpty()) {
            runCatching { created.unregisterOrganizer() }
            return answer.apply { putString(KEY_ERROR, "this phone has no one-handed layer") }
        }
        val pieces = onScreen.map { leashName(it.leash) to it.leash }
        val dump = run(listOf("/system/bin/dumpsys", "window", "containers")).output
        val keptName = SmallScreenLayers.pieceHoldingOverlays(dump, pieces.map { it.first })
        val movedPieces = pieces.filter { it.first != keptName }
        organizer = created
        hold = ++lastHold
        handed = pieces.map { it.second }
        moved = movedPieces.map { it.second }
        names = movedPieces.map { it.first }
        kept = keptName
        this.listener = listener
        startedAt = android.os.SystemClock.uptimeMillis()
        lastTransform = "1.0 at 0,0"
        runCatching { listener.asBinder().linkToDeath(listenerDied, 0) }
            .onFailure {
                stopLocked("could not watch the app", tell = false)
                return answer.apply { putString(KEY_ERROR, "could not watch the app") }
            }
        if (giveBackAfterMillis > 0) handler.postDelayed(giveBack, giveBackAfterMillis)
        val bounds = boundsOf(onScreen.first().displayAreaInfo)
        startBounds = Rect(bounds)
        Log.i(
            TAG,
            "Holding the one-handed layer: moving ${names.joinToString()}, keeping ${keptName ?: "nothing"} " +
                "(${bounds.width()}x${bounds.height()})" + if (giveBackAfterMillis > 0) ", gives back after $giveBackAfterMillis ms" else "",
        )
        answer.putParcelableArrayList(KEY_LEASHES, ArrayList(moved))
        answer.putStringArray(KEY_NAMES, names.toTypedArray())
        answer.putString(KEY_KEPT, keptName)
        answer.putInt(KEY_WIDTH, bounds.width())
        answer.putInt(KEY_HEIGHT, bounds.height())
        answer.putLong(KEY_HOLD, hold)
        return answer
    }

    fun transform(scale: Float, x: Float, y: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        synchronized(lock) {
            if (organizer == null || stopping) return
            val t = SurfaceControl.Transaction()
            val crop = if (scale >= 1f) null else Rect(0, 0, startBounds.width(), startBounds.height())
            for (leash in moved) {
                t.setScale(leash, scale, scale)
                t.setPosition(leash, x, y)
                t.setCrop(leash, crop)
            }
            t.apply()
            lastTransform = "$scale at ${x.toInt()},${y.toInt()}"
        }
    }

    fun stop(reason: String, tell: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        synchronized(lock) { stopLocked(reason, tell) }
    }

    /** The app lets go of the start that answered [which]; a stop meant for an earlier start changes nothing. */
    fun stopHold(which: Long, reason: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        synchronized(lock) {
            if (organizer == null) return
            if (which != hold) {
                Log.i(TAG, "A stop for an earlier start ($which) left the current one ($hold) alone")
                return
            }
            stopLocked(reason, tell = false)
        }
    }

    /**
     * Pixel's own swipe down on the bottom bar (One-handed mode, or its "Show notifications" choice) gives way to
     * Small screen's, and gets back what it had: see IPrivilegedControlService.handOverOneHandedSwipe.
     */
    fun handOverPixelSwipe(toGestureControl: Boolean, restore: String): String {
        val keys = if (toGestureControl) {
            PIXEL_SWIPE_KEYS.filter { key -> run(listOf("/system/bin/settings", "get", "secure", key)).output.trim() == "1" }
        } else {
            restore.split(',').map(String::trim).filter { it in PIXEL_SWIPE_KEYS }
        }
        val value = if (toGestureControl) "0" else "1"
        val done = keys.filter { key -> run(listOf("/system/bin/settings", "put", "secure", key, value)).exitCode == 0 }
        Log.i(TAG, "Pixel's bottom bar swipe ${if (toGestureControl) "handed to Small screen" else "given back"}: ${done.ifEmpty { listOf("nothing to change") }.joinToString()}")
        return done.joinToString(",")
    }

    fun state(): String = synchronized(lock) {
        if (organizer == null) "off" else
            "holding ${names.size} piece(s) [${names.joinToString()}], kept=${kept ?: "none"}, last transform $lastTransform, " +
                "for ${android.os.SystemClock.uptimeMillis() - startedAt} ms"
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun stopLocked(reason: String, tell: Boolean) {
        val held = organizer ?: return
        stopping = true
        handler.removeCallbacks(giveBack)
        runCatching {
            val t = SurfaceControl.Transaction()
            for (leash in moved) {
                t.setScale(leash, 1f, 1f)
                t.setPosition(leash, 0f, 0f)
                t.setCrop(leash, null)
            }
            t.apply()
        }.onFailure { Log.w(TAG, "Could not put the screen back by hand (Android does when the layer is let go)", it) }
        runCatching { held.unregisterOrganizer() }.onFailure { Log.w(TAG, "Could not let go of the layer", it) }
        val told = listener
        listener = null
        runCatching { told?.asBinder()?.unlinkToDeath(listenerDied, 0) }
        if (tell) runCatching { told?.onSmallScreenEnded(reason) }
        organizer = null
        // Android gives each piece a fresh layer when the organizer lets go; these old handles would keep the old
        // layers alive (8 a time on the emulator) until the garbage collector got round to them.
        for (leash in handed) runCatching { leash.release() }
        handed = emptyList()
        moved = emptyList()
        names = emptyList()
        kept = null
        stopping = false
        Log.i(TAG, "Gave the screen back ($reason)")
    }

    companion object {
        private const val TAG = "GestureSmallScreen"
        private const val PIXEL_ONE_HANDED_KEY = "one_handed_mode_enabled"
        /** Pixel's own uses of the swipe down on the bottom bar: One-handed mode, and swipe for notifications. */
        private val PIXEL_SWIPE_KEYS = listOf(PIXEL_ONE_HANDED_KEY, "swipe_bottom_to_notification_enabled")
        const val KEY_ERROR = "error"
        const val KEY_LEASHES = "leashes"
        const val KEY_NAMES = "names"
        const val KEY_KEPT = "kept"
        const val KEY_WIDTH = "width"
        const val KEY_HEIGHT = "height"
        const val KEY_HOLD = "hold"

        /** "OneHanded:26:31", from "Surface(name=OneHanded:26:31#148025)/@0x..." (Android 17 adds the layer's id). */
        fun leashName(leash: SurfaceControl): String = SmallScreenLayers.pieceName(leash.toString())

        /** The area's bounds, from the hidden Configuration.windowConfiguration. */
        fun boundsOf(info: DisplayAreaInfo): Rect = runCatching {
            val windowConfiguration = info.configuration.javaClass.getField("windowConfiguration").get(info.configuration)
            windowConfiguration!!.javaClass.getMethod("getBounds").invoke(windowConfiguration) as Rect
        }.getOrElse { Rect() }
    }
}

/** Reading `dumpsys window containers` for Small screen. Pure, so it is unit tested. */
internal object SmallScreenLayers {
    /** Accessibility overlays (TYPE_ACCESSIBILITY_OVERLAY, 2032) sit at window layer 31 in AOSP. */
    private const val OVERLAY_TYPE = "type=2032"
    private const val OVERLAY_LAYER = 31
    private val treeChars = setOf(' ', '│', '├', '└', '─')

    /**
     * Which of [pieces] (names like "OneHanded:26:31") holds accessibility overlays, read from the
     * window tree: the nearest OneHanded ancestor of a type 2032 window token. If the tree shows
     * none, the piece whose layer range holds layer 31; null if neither is found.
     */
    fun pieceHoldingOverlays(dump: String, pieces: List<String>): String? {
        val stack = ArrayList<Pair<Int, String>>()
        for (raw in dump.lineSequence()) {
            val depth = raw.indexOfFirst { it !in treeChars }
            if (depth < 0) continue
            val label = raw.substring(depth)
            while (stack.isNotEmpty() && stack.last().first >= depth) stack.removeAt(stack.size - 1)
            stack.add(depth to label)
            if (label.contains(OVERLAY_TYPE)) {
                val piece = stack.asReversed().map { it.second }.firstOrNull { it.startsWith("OneHanded:") }
                    ?.substringBefore(' ')
                if (piece != null && piece in pieces) return piece
            }
        }
        return pieces.firstOrNull { name ->
            val range = layerRange(name) ?: return@firstOrNull false
            OVERLAY_LAYER in range
        }
    }

    /** A piece's name from its SurfaceControl's description, without the "#id" Android 17 adds. */
    fun pieceName(description: String): String {
        val name = Regex("name=([^)]+)\\)").find(description)?.groupValues?.get(1) ?: description
        return name.substringBefore('#')
    }

    /** "OneHanded:26:31" is layers 26 to 31. */
    fun layerRange(name: String): IntRange? {
        val parts = name.split(':')
        if (parts.size != 3) return null
        val from = parts[1].toIntOrNull() ?: return null
        val to = parts[2].toIntOrNull() ?: return null
        return from..to
    }
}
