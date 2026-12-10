package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.roundToInt

internal enum class UnlockStripTab(val label: String) {
    LOOKS("Looks"),
    TRANSITIONS("Transitions"),
    TUNE("Tune"),
}

/** What the unlock look strip asks of the window that plays unlock looks over Home ([UnlockStage]). */
internal interface UnlockStripStage {
    /** Why [look] would not start at once if asked now; null when it would. */
    fun notReady(look: UnlockLook): String?
    /** Plays [look] with its own dials now (or, when it is not ready, gets it ready for next time). */
    fun play(look: UnlockLook)
    fun stop(why: String)
    val playing: Boolean
    /** Home is in front and at rest: no drawer, Recents or shade over it. */
    fun homeAtRest(): Boolean
}

/** The unlock settings as stored (every `dock_unlock_` key), for the strip's Undo; plain so it is tested without a phone. */
internal object UnlockStripKeys {
    const val PREFIX = "dock_unlock_"

    fun snapshot(preferences: SharedPreferences): Map<String, Any?> = preferences.all.filterKeys { it.startsWith(PREFIX) }

    /** Puts [values] back exactly: keys written since are removed. */
    fun restore(preferences: SharedPreferences, values: Map<String, Any?>) {
        val now = snapshot(preferences)
        if (now == values) return
        preferences.edit {
            now.keys.filterNot(values::containsKey).forEach { remove(it) }
            values.forEach { (key, value) ->
                when (value) {
                    is String -> putString(key, value)
                    is Int -> putInt(key, value)
                    is Boolean -> putBoolean(key, value)
                    is Long -> putLong(key, value)
                    is Float -> putFloat(key, value)
                }
            }
        }
    }

    /** The keys [look]'s own dials and choices write; Restore defaults removes them. */
    fun tuningKeys(look: UnlockLook): List<String> = buildList {
        add(UnlockSettings.strengthKey(look))
        add(UnlockSettings.speedKey(look))
        look.extraDials.forEach { add(UnlockSettings.extraKey(look, it)) }
        look.choices.forEach { add(UnlockSettings.choiceKey(look, it)) }
    }

    /** The tab a look is picked in. */
    fun tabOf(look: UnlockLook): UnlockStripTab = if (look.lockstar) UnlockStripTab.TRANSITIONS else UnlockStripTab.LOOKS
}

/**
 * Unlock looks (2026-12-09, Rohit: "similar to dock, keyboard and pill in quick control do we have unlock animation
 * also… where it can be configured without going into app"): the panels' look strip over the home screen. A tap on a
 * look chooses it (the same setting as in the app) and plays it at once on the real Home, as an unlock would land on
 * it; Tune holds the look's own dials and choices, each replaying it when set. Opened by Quick Controls' Unlock tile.
 * The animation's window covers the strip while it plays and gives it back as it dissolves into Home. Done, an app
 * coming to the front, the drawer or the shade, another action or the screen going off close it; what was chosen
 * stays. It plays from Home, never from the lock screen: a real unlock is still the last word on a look.
 */
internal class UnlockLookStrip(
    private val context: Context,
    private val windowManager: WindowManager,
    private val stage: UnlockStripStage,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val preferences = GestureControlPreferences.preferences(context)
    private var window: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var owners: OverlayViewTreeOwners? = null
    private var shownAt = 0L
    private var awaySince = 0L

    val isShowing: Boolean get() = window != null

    private var tab by mutableStateOf(UnlockStripTab.LOOKS)
    private var version by mutableIntStateOf(0)
    private var note by mutableStateOf<String?>(null)
    private var leaving by mutableStateOf(false)
    private var doneOnLeft = false
    // Every unlock setting as the strip opened, for Undo.
    private var start: Map<String, Any?> = emptyMap()
    private val endNote = Runnable { note = null }
    private var playRequest = 0

    // The strip belongs over a home screen at rest: once the drawer, Recents, the shade or an app is over it, or the
    // screen goes off, it goes. Not while a look plays (its window is over everything then).
    private val watch = object : Runnable {
        override fun run() {
            if (window == null || leaving) return
            if (context.getSystemService(PowerManager::class.java)?.isInteractive != true) {
                close("screen off")
                return
            }
            val now = SystemClock.uptimeMillis()
            if (stage.playing || stage.homeAtRest()) awaySince = 0L
            else if (now - shownAt > WATCH_GRACE_MILLIS) {
                if (awaySince == 0L) awaySince = now
                if (now - awaySince >= AWAY_MILLIS) {
                    close("Home is no longer at rest")
                    return
                }
            }
            handler.postDelayed(this, WATCH_MILLIS)
        }
    }

    /** Shows the strip over Home; false when it could not be added. */
    fun show(fromLeft: Boolean): Boolean {
        if (window != null) {
            if (leaving) remove() else return true
        }
        start = UnlockStripKeys.snapshot(preferences)
        tab = UnlockStripKeys.tabOf(look())
        note = null
        leaving = false
        doneOnLeft = fromLeft
        version++
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        val geometry = DockWallpaperRuntime.geometry(context)
            ?: DockGeometry.fallback(metrics.widthPixels, metrics.heightPixels, density)
        val height = ((STRIP_DP + STRIP_BOTTOM_PAD_DP) * density).roundToInt()
        // Its bottom a little above the dock's icons, as the dock's strip sits; where he last dragged it, if he has.
        val bottom = geometry.iconCenterY - geometry.iconRadius - GAP_DP * density
        val (top, lowest) = dragBounds(height)
        val saved = placeStore.getInt(placeKey(), -1)
        val y = if (saved >= 0) saved.coerceIn(top, lowest.coerceAtLeast(top))
        else (bottom - height).roundToInt().coerceAtLeast(0)
        val owners = OverlayViewTreeOwners().also { it.resume() }
        val compose = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owners)
            setViewTreeSavedStateRegistryOwner(owners)
            setViewTreeViewModelStoreOwner(owners)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { Strip() }
        }
        val host = DragHost(context)
        // Compose looks for these from the window's root view.
        host.setViewTreeLifecycleOwner(owners)
        host.setViewTreeSavedStateRegistryOwner(owners)
        host.setViewTreeViewModelStoreOwner(owners)
        host.addView(compose)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.y = y
            title = "Gesture unlock looks"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitInsetsTypes = 0
        }
        if (runCatching { windowManager.addView(host, params) }.onFailure { Log.w(TAG, "Could not show the unlock strip", it) }.isFailure) {
            owners.destroy()
            return false
        }
        window = host
        this.params = params
        this.owners = owners
        shownAt = SystemClock.uptimeMillis()
        awaySince = 0L
        handler.removeCallbacks(watch)
        handler.postDelayed(watch, WATCH_MILLIS)
        Log.i(TAG, "Unlock strip open at y=$y: look ${look().storageValue}")
        return true
    }

    /** Done and every other way out: the look chosen stays chosen. */
    fun close(reason: String) {
        if (window == null || leaving) return
        playRequest++
        handler.removeCallbacks(watch)
        handler.removeCallbacks(endNote)
        leaving = true
        handler.postDelayed({ if (leaving) remove() }, LEAVE_MILLIS)
        Log.i(TAG, "Unlock strip closed ($reason): look ${look().storageValue}")
    }

    /** Gone at once (a panel opening, the service stopping). */
    fun dismissNow() {
        if (window == null) return
        remove()
    }

    /** An app came to the front: Home is gone, and so is the strip. */
    fun onForegroundChanged(packageName: String?, home: String?) {
        if (window == null || packageName == null || packageName == context.packageName) return
        if (packageName == "com.android.systemui") return
        if (packageName != home) close("app $packageName")
    }

    private fun remove() {
        playRequest++
        handler.removeCallbacks(watch)
        handler.removeCallbacks(endNote)
        window?.let { runCatching { windowManager.removeViewImmediate(it) } }
        window = null
        params = null
        owners?.destroy()
        owners = null
        leaving = false
    }

    /** As the dock's strip: an up or down drag anywhere moves the window; sideways stays the chips' scroll or a slider. */
    private inner class DragHost(context: Context) : FrameLayout(context) {
        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startY = 0
        private var dragging = false
        private var sideways = false

        override fun onInterceptTouchEvent(event: android.view.MotionEvent): Boolean {
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startY = params?.y ?: 0
                    dragging = false
                    sideways = false
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (sideways || leaving) return false
                    val dx = kotlin.math.abs(event.rawX - downX)
                    val dy = kotlin.math.abs(event.rawY - downY)
                    if (dx > slop && dx >= dy) {
                        sideways = true
                        return false
                    }
                    if (dy > slop && dy > dx * 1.4f) {
                        dragging = true
                        haptic()
                        // Measured from where the drag was decided, so the strip does not jump by the slop.
                        downY = event.rawY
                        Log.i(TAG, "Dragging the unlock strip from y=$startY")
                        return true
                    }
                }
            }
            return false
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
            if (!dragging) return false
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_MOVE -> moveTo(startY + (event.rawY - downY).roundToInt())
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    params?.y?.let { placeStore.edit { putInt(placeKey(), it) } }
                    Log.i(TAG, "Unlock strip dragged to y=${params?.y} (kept for next time)")
                }
            }
            return true
        }
    }

    // Where he left the strip, per screen size. Its own file: it describes this phone, so backups and QR codes (which
    // carry only the main preferences) never move it to another phone.
    private val placeStore = context.getSharedPreferences("unlock_look_strip", Context.MODE_PRIVATE)

    private fun placeKey(): String {
        val metrics = context.resources.displayMetrics
        return "y_${metrics.widthPixels}x${metrics.heightPixels}"
    }

    private fun moveTo(y: Int) {
        val host = window ?: return
        val params = params ?: return
        val (top, bottom) = dragBounds(params.height)
        val clamped = y.coerceIn(top, bottom.coerceAtLeast(top))
        if (clamped == params.y) return
        params.y = clamped
        runCatching { windowManager.updateViewLayout(host, params) }
    }

    /** From just under the status bar to just above the navigation bar. */
    private fun dragBounds(height: Int): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars(),
            )
            return insets.top to metrics.bounds.height() - insets.bottom - height
        }
        return 0 to context.resources.displayMetrics.heightPixels - height
    }

    private fun look(): UnlockLook = UnlockSettings.read(preferences).look

    private fun haptic() {
        window?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun showNote(text: String, lasting: Boolean = false) {
        note = text
        handler.removeCallbacks(endNote)
        if (!lasting) handler.postDelayed(endNote, NOTE_MILLIS)
    }

    private fun clearNote() {
        handler.removeCallbacks(endNote)
        note = null
    }

    /**
     * Plays [look] on the real Home. One never chosen before has its pieces to make first (a flock's tiles take
     * about a third of a second): it plays the moment they are there, and the strip says it is getting ready.
     */
    private fun play(look: UnlockLook, why: String) {
        val request = ++playRequest
        if (look == UnlockLook.OFF) {
            stage.stop("unlock strip: off")
            clearNote()
            return
        }
        val asked = SystemClock.uptimeMillis()
        var nudged = false
        fun attempt() {
            if (window == null || leaving || request != playRequest) return
            val waited = SystemClock.uptimeMillis() - asked
            val reason = stage.notReady(look)
            when {
                reason == null -> {
                    clearNote()
                    stage.play(look)
                    Log.i(TAG, "Playing ${look.storageValue} ($why) after $waited ms")
                }
                waited >= READY_WAIT_MILLIS -> {
                    Log.w(TAG, "${look.storageValue} not played ($why): $reason after $waited ms")
                    showNote(
                        if (reason.startsWith("no picture") || reason.contains("changed since")) "No picture of Home yet. Tap Done and open this again."
                        else "${look.displayName} is not ready yet. Tap Play again.",
                    )
                }
                else -> {
                    // Choosing a look gets its pieces made; one that is still not on its way after a moment is asked for.
                    // (Icons being found are on their way already; asked again, the tiles would be made twice.)
                    if (!nudged && waited >= if (reason.startsWith("the icons")) ICONS_NUDGE_MILLIS else NUDGE_MILLIS) {
                        nudged = true
                        stage.play(look)
                    }
                    if (waited >= 200L && note == null) showNote("Getting ${look.displayName} ready…", lasting = true)
                    handler.postDelayed(::attempt, READY_POLL_MILLIS)
                }
            }
        }
        attempt()
    }

    private fun pick(look: UnlockLook) {
        preferences.edit { putString(UnlockSettings.KEY_LOOK, look.storageValue) }
        version++
        Log.i(TAG, "Applied: look ${look.storageValue}")
        play(look, "picked")
    }

    private fun undo() {
        UnlockStripKeys.restore(preferences, start)
        playRequest++
        stage.stop("unlock strip: undo")
        clearNote()
        tab = UnlockStripKeys.tabOf(look())
        version++
        Log.i(TAG, "Undo in the unlock strip: look ${look().storageValue}")
    }

    private fun changed(): Boolean = UnlockStripKeys.snapshot(preferences) != start

    private fun choices(tab: UnlockStripTab): List<LookChoice> {
        val look = look()
        return when (tab) {
            // Off first, then the looks in the order they were made.
            UnlockStripTab.LOOKS -> UnlockLook.entries.filter { !it.lockstar }.map { each ->
                LookChoice("look-${each.storageValue}", each.displayName, each == look, onPick = { pick(each) })
            }
            UnlockStripTab.TRANSITIONS -> UnlockLook.entries.filter { it.lockstar }.map { each ->
                LookChoice("look-${each.storageValue}", each.displayName, each == look, onPick = { pick(each) })
            }
            // A chip keeps its tap handler while its key and state stay the same, so each carries the look.
            UnlockStripTab.TUNE -> if (look == UnlockLook.OFF) emptyList() else buildList {
                val settings = UnlockSettings.of(preferences, look)
                if (UnlockStripKeys.tuningKeys(look).any { preferences.contains(it) }) {
                    add(LookChoice("restore-${look.storageValue}", "Restore defaults", false, onPick = {
                        preferences.edit { UnlockStripKeys.tuningKeys(look).forEach { remove(it) } }
                        version++
                        Log.i(TAG, "Applied: ${look.storageValue} defaults")
                        play(look, "defaults")
                    }))
                }
                look.choices.forEach { choice ->
                    choice.options.forEach { (value, label) ->
                        add(LookChoice(
                            "choice-${look.storageValue}-${choice.key}-$value", "${choice.label}: $label",
                            settings.choices[choice.key] == value,
                            onPick = {
                                preferences.edit { putString(UnlockSettings.choiceKey(look, choice), value) }
                                version++
                                Log.i(TAG, "Applied: ${look.storageValue} ${choice.key} $value")
                                play(look, "${choice.key} $value")
                            },
                        ))
                    }
                }
            }
        }
    }

    /** The chosen look's dials, as in Settings, each a chip that turns into its slider; lifting the finger replays the look. */
    private fun dials(tab: UnlockStripTab): List<LookDial> {
        val look = look()
        if (tab != UnlockStripTab.TUNE || look == UnlockLook.OFF) return emptyList()
        val settings = UnlockSettings.of(preferences, look)
        fun dial(label: String, key: String, value: Int, range: IntRange) = LookDial(
            label, value, range.first, range.last,
            onChange = { preferences.edit { putInt(key, it) } },
            onDone = {
                version++
                Log.i(TAG, "Applied: $key ${preferences.getInt(key, value)}")
                play(look, key)
            },
        )
        return buildList {
            look.strengthLabel?.let { add(dial(it.first, UnlockSettings.strengthKey(look), settings.strengthPercent, UnlockSettings.STRENGTH_RANGE)) }
            add(dial("Speed", UnlockSettings.speedKey(look), settings.speedPercent, UnlockSettings.SPEED_RANGE))
            look.extraDials.forEach { extra ->
                add(dial(extra.label, UnlockSettings.extraKey(look, extra), settings.extraPercent[extra.key] ?: UnlockDial.DEFAULT, UnlockDial.RANGE))
            }
        }
    }

    @Composable
    private fun Strip() {
        val v = version
        val shown = remember { Animatable(0f) }
        LaunchedEffect(leaving) {
            shown.animateTo(if (leaving) 0f else 1f, tween(if (leaving) LEAVE_MILLIS.toInt() - 20 else 200))
        }
        val look = remember(v) { look() }
        val choices = remember(tab, v) { choices(tab) }
        val dials = remember(tab, v) { dials(tab) }
        val changed = remember(v) { changed() }
        val shape = RoundedCornerShape(22.dp)
        GestureControlTheme(fillWindow = false, panel = true, forceDark = true) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp)
                    .graphicsLayer {
                        alpha = shown.value
                        translationY = (1f - shown.value) * 18.dp.toPx()
                    },
            ) {
                LookStripPanel(
                    tabs = UnlockStripTab.entries.map { LookTab(it.name, it.label, dimmed = it == UnlockStripTab.TUNE && look == UnlockLook.OFF) },
                    selected = tab.name,
                    onTab = { id -> tab = UnlockStripTab.valueOf(id) },
                    choices = choices,
                    note = if (tab == UnlockStripTab.TUNE && look == UnlockLook.OFF) "No unlock animation is chosen: pick one under Looks or Transitions" else null,
                    canUndo = changed,
                    canSave = look != UnlockLook.OFF,
                    doneOnLeft = doneOnLeft,
                    onUndo = ::undo,
                    onSave = { play(look(), "play again") },
                    onDone = { close("done") },
                    haptic = ::haptic,
                    height = STRIP_DP.dp,
                    dials = dials,
                    saveLabel = "Play again",
                    surface = Modifier
                        .clip(shape)
                        .background(Color(0xFF15131C))
                        .border(1.dp, Color.White.copy(alpha = 0.30f), shape),
                )
                // A grab bar: the strip moves with an up or down drag anywhere on it.
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 3.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.38f)),
                )
                note?.let { text ->
                    Text(
                        text,
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xF0302A3C))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }

    private companion object {
        const val TAG = "GestureUnlockStrip"
        const val STRIP_DP = 132
        // LookStripPanel's own padding under its surface.
        const val STRIP_BOTTOM_PAD_DP = 5
        // Between the strip's bottom and the top of the dock's icons.
        const val GAP_DP = 26
        const val NOTE_MILLIS = 2600L
        const val LEAVE_MILLIS = 160L
        const val WATCH_MILLIS = 150L
        const val WATCH_GRACE_MILLIS = 450L
        // Home must be away this long before the strip goes: one odd reading while a window comes or goes is not it.
        const val AWAY_MILLIS = 300L
        const val READY_POLL_MILLIS = 100L
        const val NUDGE_MILLIS = 400L
        const val ICONS_NUDGE_MILLIS = 2500L
        // Meltdown runs a new melt first: 4.2 s on the Pixel.
        const val READY_WAIT_MILLIS = 10_000L
    }
}
