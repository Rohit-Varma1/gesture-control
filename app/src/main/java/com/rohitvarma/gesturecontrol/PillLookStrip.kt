package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
import androidx.compose.runtime.mutableLongStateOf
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

/**
 * The navigation pill's saved setups (2026-11-22): its look and every look's colour, size and motion dials. Whether
 * the pill is on is kept out (Off in the strip is a choice of its own). Stored outside the `nav_pill_` names, so
 * saving a setup does not make the pill redraw.
 */
internal object PillSetups : PanelSetups(
    KEY = "home_pill_setups_v1",
    KEY_ACTIVE = "home_pill_setups_active",
    lookKey = { key -> NavPillSettings.concerns(key) && key != NavPillSettings.KEY_ENABLED },
    name = { values -> NavPillStyle.from(values[NavPillSettings.KEY_STYLE] as? String).title },
    MAX = 30,
)

internal enum class PillStripTab(val label: String) {
    LOOK("Look"),
    SAVED("Saved"),
    DIALS("Dials"),
}

/**
 * Pill looks (2026-11-22, Rohit: "can we add a quick way to switch them… maybe in quick controls… just like we have
 * for dock and keyboard"): the panels' look strip, just above the navigation pill, over whatever is on screen. The
 * pill is its own preview: it redraws as its settings are written, so every look and dial shows on the real pill
 * under the strip at once. Opened by Quick Controls' Pill tile or the Pill looks action. Done, another action, an
 * app coming to the front, a panel or the screen going off close it; the active setup keeps what it changed.
 */
internal class PillLookStrip(
    private val context: Context,
    private val windowManager: WindowManager,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val preferences = GestureControlPreferences.preferences(context)
    private var window: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var owners: OverlayViewTreeOwners? = null
    private var openedOver: String? = null

    val isShowing: Boolean get() = window != null

    private var tab by mutableStateOf(PillStripTab.LOOK)
    private var version by mutableIntStateOf(0)
    private var setups by mutableStateOf<List<PanelSetup>>(emptyList())
    private var activeSetup by mutableLongStateOf(-1L)
    private var deleteAsk by mutableStateOf<Long?>(null)
    private var note by mutableStateOf<String?>(null)
    private var leaving by mutableStateOf(false)
    private var doneOnLeft = false
    // The active setup, the look and whether the pill was on as the strip opened, for Undo.
    private var start: Triple<Long, Map<String, Any?>, Boolean>? = null
    private val endNote = Runnable { note = null }

    private val watch = object : Runnable {
        override fun run() {
            if (window == null || leaving) return
            if (context.getSystemService(PowerManager::class.java)?.isInteractive != true) {
                close("screen off")
                return
            }
            handler.postDelayed(this, WATCH_MILLIS)
        }
    }

    /** Shows the strip above the navigation pill, over [foreground]; false when it could not be added. */
    fun show(fromLeft: Boolean, foreground: String?): Boolean {
        if (window != null) {
            if (leaving) remove() else return true
        }
        refreshSetups()
        start = Triple(activeSetup, PillSetups.snapshot(preferences), pillOn())
        tab = PillStripTab.LOOK
        deleteAsk = null
        note = null
        leaving = false
        doneOnLeft = fromLeft
        openedOver = foreground
        version++
        val density = context.resources.displayMetrics.density
        val height = ((STRIP_DP + STRIP_BOTTOM_PAD_DP) * density).roundToInt()
        // Its bottom a little above the navigation strip, so the pill stays in sight under it.
        val (screenHeight, navigation) = screenAndNavigation()
        val above = (screenHeight - navigation - GAP_DP * density - height).roundToInt().coerceAtLeast(0)
        // Where he last dragged it on this screen size, else just above the pill.
        val (top, lowest) = dragBounds(height)
        val saved = placeStore.getInt(placeKey(), -1)
        val y = if (saved >= 0) saved.coerceIn(top, lowest.coerceAtLeast(top)) else above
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
            title = "Gesture pill looks"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitInsetsTypes = 0
        }
        if (runCatching { windowManager.addView(host, params) }.onFailure { Log.w(TAG, "Could not show the pill strip", it) }.isFailure) {
            owners.destroy()
            return false
        }
        window = host
        this.params = params
        this.owners = owners
        handler.removeCallbacks(watch)
        handler.postDelayed(watch, WATCH_MILLIS)
        Log.i(TAG, "Pill strip open at y=$y over $foreground (navigation strip $navigation px): ${setups.size} setups, look ${lookName()}")
        return true
    }

    /** Done and every other way out: the pill keeps what it wears; no saved setup changes. */
    fun close(reason: String) {
        if (window == null || leaving) return
        refreshSetups()
        handler.removeCallbacks(watch)
        handler.removeCallbacks(endNote)
        leaving = true
        handler.postDelayed({ if (leaving) remove() }, LEAVE_MILLIS)
        Log.i(TAG, "Pill strip closed ($reason): look ${lookName()}, setup ${setups.firstOrNull { it.id == activeSetup }?.name}")
    }

    /** Gone at once (a panel opening, the service stopping); the pill keeps what it wears. */
    fun dismissNow() {
        if (window == null) return
        remove()
    }

    /** Another app came to the front: the strip was asked for over the one before, so it goes. */
    fun onForegroundChanged(packageName: String?) {
        if (window == null || packageName == null || packageName == context.packageName) return
        if (packageName == "com.android.systemui") return
        if (packageName != openedOver) close("app $packageName")
    }

    private fun remove() {
        handler.removeCallbacks(watch)
        handler.removeCallbacks(endNote)
        window?.let { runCatching { windowManager.removeViewImmediate(it) } }
        window = null
        params = null
        owners?.destroy()
        owners = null
        leaving = false
    }

    /**
     * Rohit (2026-11-22): "make the bar movable… so that it can be seen", as the dock strip is. A drag that is clearly
     * up or down anywhere on the strip moves the whole window; one that goes sideways first stays the chips' scroll or a
     * dial's slider, and a tap is still a tap. The next opening starts where he left it.
     */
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
                        Log.i(TAG, "Dragging the pill strip from y=$startY")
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
                    Log.i(TAG, "Pill strip dragged to y=${params?.y} (kept for next time)")
                }
            }
            return true
        }
    }

    // Where he left the strip, per screen size. Its own file: it describes this phone, so backups and QR codes (which
    // carry only the main preferences) never move it to another phone.
    private val placeStore = context.getSharedPreferences("pill_look_strip", Context.MODE_PRIVATE)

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

    /** The screen's height and the navigation strip's, in pixels (the strip is 0 when not known). */
    private fun screenAndNavigation(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val navigation = metrics.windowInsets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars()).bottom
            return metrics.bounds.height() to navigation
        }
        return context.resources.displayMetrics.heightPixels to 0
    }

    private fun pillOn(): Boolean = preferences.getBoolean(NavPillSettings.KEY_ENABLED, false)

    private fun lookName(): String = if (pillOn()) NavPillSettings.read(preferences).style.id else "off"

    private fun refreshSetups() {
        setups = PillSetups.ensure(preferences)
        activeSetup = PillSetups.active(preferences)
    }

    private fun haptic() {
        window?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun showNote(text: String) {
        note = text
        handler.removeCallbacks(endNote)
        handler.postDelayed(endNote, NOTE_MILLIS)
    }

    private fun picked(what: String) {
        deleteAsk = null
        version++
        Log.i(TAG, "Applied: $what (look ${lookName()})")
    }

    private fun switchSetup(id: Long) {
        deleteAsk = null
        if (id == activeSetup) return
        if (!PillSetups.wear(preferences, id)) return
        // A setup is a look: wearing one puts the pill on.
        preferences.edit { putBoolean(NavPillSettings.KEY_ENABLED, true) }
        refreshSetups()
        version++
        Log.i(TAG, "Switched to ${setups.firstOrNull { it.id == id }?.name}")
    }

    /** Update: what the pill wears now goes into the setup it is on. */
    private fun updateSetup() {
        deleteAsk = null
        PillSetups.updateActive(preferences)
        refreshSetups()
        start = Triple(activeSetup, PillSetups.snapshot(preferences), pillOn())
        version++
        val name = setups.firstOrNull { it.id == activeSetup }?.name
        Log.i(TAG, "Updated $name")
        showNote("Updated $name")
    }

    private fun saveNew() {
        deleteAsk = null
        val setup = PillSetups.saveNew(preferences)
        if (setup == null) {
            showNote("At most ${PillSetups.MAX} setups")
            return
        }
        refreshSetups()
        tab = PillStripTab.SAVED
        start = Triple(setup.id, setup.values, pillOn())
        version++
        Log.i(TAG, "Saved as new: ${setup.name}")
        showNote("Saved as ${setup.name}")
    }

    private fun deleteSetup(id: Long) {
        val name = setups.firstOrNull { it.id == id }?.name
        deleteAsk = null
        if (setups.size <= 1 || setups.none { it.id == id }) return
        PillSetups.delete(preferences, id)
        refreshSetups()
        if (start?.first == id) start = Triple(activeSetup, PillSetups.snapshot(preferences), pillOn())
        version++
        Log.i(TAG, "Deleted $name")
    }

    private fun undo() {
        val (id, values, on) = start ?: return
        PillSetups.restore(preferences, values)
        preferences.edit {
            putLong(PillSetups.KEY_ACTIVE, id)
            putBoolean(NavPillSettings.KEY_ENABLED, on)
        }
        refreshSetups()
        deleteAsk = null
        version++
        Log.i(TAG, "Undo in the pill strip: look ${lookName()}")
    }

    private fun changed(): Boolean {
        val (id, values, on) = start ?: return false
        return id != activeSetup || on != pillOn() || values != PillSetups.snapshot(preferences)
    }

    private fun choices(tab: PillStripTab): List<LookChoice> {
        val on = pillOn()
        val look = NavPillSettings.read(preferences)
        val style = look.style
        val modified = PillSetups.isModified(preferences)
        return when (tab) {
            PillStripTab.SAVED -> setups.map { setup ->
                val asking = deleteAsk == setup.id
                LookChoice(
                    key = "setup-${setup.id}",
                    label = if (asking) "Delete ${setup.name}?" else if (setup.id == activeSetup && modified) "${setup.name} · changed" else setup.name,
                    chosen = on && setup.id == activeSetup,
                    onPick = { if (asking) deleteSetup(setup.id) else switchSetup(setup.id) },
                    onLongPress = { deleteAsk = if (setups.size > 1) setup.id else null },
                    asking = asking,
                )
            }
            // Off first (the phone's own white pill), then the looks in the order they were made.
            PillStripTab.LOOK -> buildList {
                add(LookChoice("look-off", "Off", !on, onPick = {
                    preferences.edit { putBoolean(NavPillSettings.KEY_ENABLED, false) }
                    picked("off")
                }))
                NavPillStyle.entries.forEach { each ->
                    add(LookChoice("look-${each.id}", each.title, on && each == style, onPick = {
                        preferences.edit {
                            putString(NavPillSettings.KEY_STYLE, each.id)
                            putBoolean(NavPillSettings.KEY_ENABLED, true)
                        }
                        picked("look ${each.id}")
                    }))
                }
            }
            // A chip keeps its tap handler while its key and state stay the same, so Restore carries the look.
            PillStripTab.DIALS -> if (!on) emptyList() else buildList {
                if (dialKeys(style).any { preferences.contains(it) }) {
                    add(LookChoice("restore-${style.id}", "Restore defaults", false, onPick = {
                        preferences.edit { dialKeys(style).forEach { remove(it) } }
                        picked("${style.id} defaults")
                    }))
                }
            }
        }
    }

    /** The keys the worn look's dials write; Restore defaults removes them. */
    private fun dialKeys(style: NavPillStyle): List<String> = buildList {
        if (style != NavPillStyle.PLAIN) {
            add(NavPillSettings.KEY_REACT)
            add(NavPillSettings.KEY_IDLE)
        }
        if (!style.ownColours) add(NavPillSettings.keyFor(style, NavPillSettings.KEY_HUE))
        add(NavPillSettings.keyFor(style, NavPillSettings.KEY_COLOUR))
        add(NavPillSettings.keyFor(style, NavPillSettings.KEY_BRIGHTNESS))
        add(NavPillSettings.keyFor(style, NavPillSettings.KEY_WIDTH_DP))
        add(NavPillSettings.keyFor(style, NavPillSettings.KEY_THICKNESS_DP))
    }

    /** The worn look's dials, as in Settings, each a chip that turns into its slider. */
    private fun dials(tab: PillStripTab): List<LookDial> {
        if (tab != PillStripTab.DIALS || !pillOn()) return emptyList()
        val look = NavPillSettings.read(preferences)
        val style = look.style
        fun dial(label: String, key: String, value: Int, min: Int, max: Int, suffix: String = "%") = LookDial(
            label, value, min, max,
            onChange = { preferences.edit { putInt(key, it) } },
            onDone = { picked("$key ${preferences.getInt(key, value)}") },
            suffix = suffix,
        )
        return buildList {
            if (style != NavPillStyle.PLAIN) {
                add(dial("Follows your thumb", NavPillSettings.KEY_REACT, look.react, 0, NavPillSettings.MAX_REACT))
                add(dial("Moves by itself", NavPillSettings.KEY_IDLE, look.idle, 0, 100))
            }
            if (!style.ownColours) add(dial("Hue", NavPillSettings.keyFor(style, NavPillSettings.KEY_HUE), look.hue, 0, 360, "°"))
            add(dial("Colour", NavPillSettings.keyFor(style, NavPillSettings.KEY_COLOUR), look.colour, 0, 100))
            add(dial("Brightness", NavPillSettings.keyFor(style, NavPillSettings.KEY_BRIGHTNESS), look.brightness, 0, 100))
            add(
                dial(
                    "Width", NavPillSettings.keyFor(style, NavPillSettings.KEY_WIDTH_DP), look.widthDp,
                    NavPillSettings.minWidthDp(preferences), NavPillSettings.MAX_WIDTH_DP, " dp",
                ),
            )
            add(
                dial(
                    "Thickness", NavPillSettings.keyFor(style, NavPillSettings.KEY_THICKNESS_DP), look.thicknessDp,
                    NavPillSettings.minThicknessDp(preferences), NavPillSettings.MAX_THICKNESS_DP, " dp",
                ),
            )
        }
    }

    @Composable
    private fun Strip() {
        val v = version
        val shown = remember { Animatable(0f) }
        LaunchedEffect(leaving) {
            shown.animateTo(if (leaving) 0f else 1f, tween(if (leaving) LEAVE_MILLIS.toInt() - 20 else 200))
        }
        val on = remember(v) { pillOn() }
        val choices = remember(tab, v, setups, activeSetup, deleteAsk) { choices(tab) }
        val dials = remember(tab, v) { dials(tab) }
        val changed = remember(v, activeSetup) { changed() }
        val modified = remember(v, activeSetup) { PillSetups.isModified(preferences) }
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
                    tabs = PillStripTab.entries.map { LookTab(it.name, it.label, dimmed = it == PillStripTab.DIALS && !on) },
                    selected = tab.name,
                    onTab = { id ->
                        deleteAsk = null
                        tab = PillStripTab.valueOf(id)
                    },
                    choices = choices,
                    note = if (tab == PillStripTab.DIALS && !on) "The pill is off: pick a look under Look" else null,
                    canUndo = changed,
                    canSave = setups.size < PillSetups.MAX,
                    fullLabel = "${PillSetups.MAX} of ${PillSetups.MAX}",
                    doneOnLeft = doneOnLeft,
                    onUndo = ::undo,
                    onSave = ::saveNew,
                    onDone = { close("done") },
                    onUpdate = if (modified) ::updateSetup else null,
                    haptic = ::haptic,
                    height = STRIP_DP.dp,
                    dials = dials,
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
        const val TAG = "GesturePillStrip"
        const val STRIP_DP = 132
        // LookStripPanel's own padding under its surface.
        const val STRIP_BOTTOM_PAD_DP = 5
        // Between the strip's bottom and the top of the navigation strip, so the pill and its reach stay in sight.
        const val GAP_DP = 14
        const val NOTE_MILLIS = 2200L
        const val LEAVE_MILLIS = 160L
        const val WATCH_MILLIS = 300L
    }
}
