package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import androidx.compose.foundation.shape.CircleShape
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
 * The dock's saved setups (2026-10-31): every Dock background setting about how it looks (the
 * look, every look's dials, the search-bar cover and Custom pane's fill). Whether it is on, its
 * status, where the dock sits and the pane photo's counter describe the phone, not the look.
 * Stored outside the `dock_` names, so saving a setup does not make the wallpaper read again.
 */
internal object DockSetups : PanelSetups(
    KEY = "home_dock_setups_v1",
    KEY_ACTIVE = "home_dock_setups_active",
    lookKey = { key -> key.startsWith(DockBackgroundPreferences.KEY_PREFIX) && !key.startsWith("dock_unlock_") && key !in DOCK_PHONE_KEYS },
    name = { values -> DockLook.fromPreference(values[DockBackgroundPreferences.KEY_LOOK] as? String).displayName },
    // Rohit, 2026-11-12: "have so many saved cant add more". Its Saved tab is a row that scrolls and opens on the worn one.
    MAX = 30,
) {
    // Older setups contain unlock keys. Ignore them on read as well as restore, so the
    // changed indicator and Undo compare the dock alone. Other panels keep their format.
    override fun read(preferences: android.content.SharedPreferences): List<PanelSetup> =
        super.read(preferences).map { it.copy(values = it.values.filterKeys(::isLookKey)) }
}

private val DOCK_PHONE_KEYS = setOf(
    DockBackgroundPreferences.KEY_ENABLED,
    DockBackgroundPreferences.KEY_STATUS,
    DockBackgroundPreferences.KEY_GEOMETRY,
    DockBackgroundPreferences.KEY_PANE_PHOTO_VERSION,
)

internal enum class DockStripTab(val label: String) {
    LOOK("Look"),
    SAVED("Saved"),
    PRESETS("Presets"),
    DIALS("Dials"),
    FILL("Fill"),
}

/**
 * The dock's look strip (2026-10-31, Rohit: "should we also do something for the dock... changing
 * it requires you to go into the app"): the panels' look strip, over the home screen just above
 * the dock. The dock is its own preview: the wallpaper follows its settings as they are written,
 * so every look, preset and dial shows on the real dock behind the strip at once (in Settings the
 * look is off while the settings window covers the wallpaper). Opened by Quick Controls' Dock tile
 * or the Dock looks action. Done, an app coming to the front, the drawer or the shade (the
 * wallpaper zooms) or the screen going off close it, and the active setup keeps what it changed.
 */
internal class DockLookStrip(
    private val context: Context,
    private val windowManager: WindowManager,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val preferences = GestureControlPreferences.preferences(context)
    private var window: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var owners: OverlayViewTreeOwners? = null
    private var shownAt = 0L

    val isShowing: Boolean get() = window != null

    private var tab by mutableStateOf(DockStripTab.LOOK)
    private var version by mutableIntStateOf(0)
    private var setups by mutableStateOf<List<PanelSetup>>(emptyList())
    private var activeSetup by mutableLongStateOf(-1L)
    private var deleteAsk by mutableStateOf<Long?>(null)
    private var note by mutableStateOf<String?>(null)
    private var leaving by mutableStateOf(false)
    private var doneOnLeft = false
    // The active setup and the look as the strip opened, for Undo.
    private var start: Pair<Long, Map<String, Any?>>? = null
    private val endNote = Runnable { note = null }

    // The strip belongs over a home screen at rest: once the wallpaper hides or zooms (an app,
    // the drawer, Recents, the shade, the screen off), it goes.
    private val watch = object : Runnable {
        override fun run() {
            if (window == null || leaving) return
            val settled = SystemClock.uptimeMillis() - shownAt > WATCH_GRACE_MILLIS
            if (settled && !DockWallpaperRuntime.wallpaperVisible) {
                close("wallpaper hidden")
                return
            }
            if (settled && DockWallpaperRuntime.launcherAway) {
                close("launcher shows its drawer or Recents")
                return
            }
            if (settled && DockWallpaperRuntime.zoom > CLOSE_ZOOM) {
                close("home zoomed ${"%.2f".format(DockWallpaperRuntime.zoom)}")
                return
            }
            handler.postDelayed(this, WATCH_MILLIS)
        }
    }

    /** Shows the strip above the dock; false when it could not be added. */
    fun show(fromLeft: Boolean): Boolean {
        if (window != null) {
            if (leaving) remove() else return true
        }
        refreshSetups()
        start = activeSetup to DockSetups.snapshot(preferences)
        tab = DockStripTab.LOOK
        deleteAsk = null
        note = null
        leaving = false
        doneOnLeft = fromLeft
        version++
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        val geometry = DockWallpaperRuntime.geometry(context)
            ?: DockGeometry.fallback(metrics.widthPixels, metrics.heightPixels, density)
        val height = ((STRIP_DP + STRIP_BOTTOM_PAD_DP) * density).roundToInt()
        // Its bottom a little above the dock's icons, so the dock and the search bar stay in sight.
        val bottom = geometry.iconCenterY - geometry.iconRadius - GAP_DP * density
        // Where he last dragged it on this screen size, else above the dock.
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
            title = "Gesture dock looks"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitInsetsTypes = 0
        }
        if (runCatching { windowManager.addView(host, params) }.onFailure { Log.w(TAG, "Could not show the dock strip", it) }.isFailure) {
            owners.destroy()
            return false
        }
        window = host
        this.params = params
        this.owners = owners
        shownAt = SystemClock.uptimeMillis()
        handler.removeCallbacks(watch)
        handler.postDelayed(watch, WATCH_MILLIS)
        Log.i(TAG, "Dock strip open at y=$y (icons at ${geometry.iconCenterY.roundToInt()}): ${setups.size} setups, look ${currentLook().storageValue}")
        return true
    }

    /** Done and every other way out: the dock keeps what it wears; no saved setup changes. */
    fun close(reason: String) {
        if (window == null || leaving) return
        refreshSetups()
        handler.removeCallbacks(watch)
        handler.removeCallbacks(endNote)
        leaving = true
        handler.postDelayed({ if (leaving) remove() }, LEAVE_MILLIS)
        Log.i(TAG, "Dock strip closed ($reason): look ${currentLook().storageValue}, setup ${setups.firstOrNull { it.id == activeSetup }?.name}")
    }

    /** Gone at once (another panel opening, the service stopping); the dock keeps what it wears. */
    fun dismissNow() {
        if (window == null) return
        remove()
    }

    /** An app came to the front: the dock is gone, and so is the strip. */
    fun onForegroundChanged(packageName: String?, home: String?) {
        if (window == null || packageName == null || packageName == context.packageName) return
        if (packageName != home) close("app $packageName")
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
     * Rohit (2026-11-01): "sometimes I want to drag [it] more top to see the content below". A drag
     * that is clearly up or down anywhere on the strip moves the whole window; one that goes
     * sideways first stays the chips' scroll or a dial's slider, and a tap is still a tap. Read in
     * screen pixels (raw), since the window moves under the finger. The next opening starts where he
     * left it (his pick); until he first drags it, above the dock.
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
                        Log.i(TAG, "Dragging the dock strip from y=$startY")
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
                    Log.i(TAG, "Dock strip dragged to y=${params?.y} (kept for next time)")
                }
            }
            return true
        }
    }

    // Where he left the strip, per screen size. Its own file: it describes this phone, so backups
    // and QR codes (which carry only the main preferences) never move it to another phone.
    private val placeStore = context.getSharedPreferences("dock_look_strip", Context.MODE_PRIVATE)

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
        val metrics = context.resources.displayMetrics
        return 0 to metrics.heightPixels - height
    }

    private fun refreshSetups() {
        setups = DockSetups.ensure(preferences)
        activeSetup = DockSetups.active(preferences)
    }

    private fun currentLook(): DockLook = DockLook.fromPreference(preferences.getString(DockBackgroundPreferences.KEY_LOOK, null))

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
        Log.i(TAG, "Applied: $what (look ${currentLook().storageValue})")
    }

    private fun switchSetup(id: Long) {
        deleteAsk = null
        if (id == activeSetup) return
        if (!DockSetups.wear(preferences, id)) return
        refreshSetups()
        version++
        Log.i(TAG, "Switched to ${setups.firstOrNull { it.id == id }?.name}")
    }

    /** Update: what the dock wears now goes into the setup it is on. */
    private fun updateSetup() {
        deleteAsk = null
        DockSetups.updateActive(preferences)
        refreshSetups()
        start = activeSetup to DockSetups.snapshot(preferences)
        version++
        val name = setups.firstOrNull { it.id == activeSetup }?.name
        Log.i(TAG, "Updated $name")
        showNote("Updated $name")
    }

    private fun saveNew() {
        deleteAsk = null
        val setup = DockSetups.saveNew(preferences)
        if (setup == null) {
            showNote("At most ${DockSetups.MAX} setups")
            return
        }
        refreshSetups()
        tab = DockStripTab.SAVED
        start = setup.id to setup.values
        version++
        Log.i(TAG, "Saved as new: ${setup.name}")
        showNote("Saved as ${setup.name}")
    }

    private fun deleteSetup(id: Long) {
        val name = setups.firstOrNull { it.id == id }?.name
        deleteAsk = null
        if (setups.size <= 1 || setups.none { it.id == id }) return
        DockSetups.delete(preferences, id)
        refreshSetups()
        if (start?.first == id) start = activeSetup to DockSetups.snapshot(preferences)
        version++
        Log.i(TAG, "Deleted $name")
    }

    private fun undo() {
        val (id, values) = start ?: return
        DockSetups.restore(preferences, values)
        preferences.edit { putLong(DockSetups.KEY_ACTIVE, id) }
        refreshSetups()
        deleteAsk = null
        version++
        Log.i(TAG, "Undo in the dock strip: look ${currentLook().storageValue}")
    }

    private fun changed(): Boolean {
        val (id, values) = start ?: return false
        return id != activeSetup || values != DockSetups.snapshot(preferences)
    }

    private fun choices(tab: DockStripTab): List<LookChoice> {
        val dock = DockBackgroundPreferences.read(preferences)
        val look = dock.look
        val modified = DockSetups.isModified(preferences)
        return when (tab) {
            DockStripTab.SAVED -> setups.map { setup ->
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
            DockStripTab.LOOK -> DockLook.entries.map { each ->
                LookChoice("look-${each.storageValue}", each.displayName, each == look, onPick = {
                    preferences.edit { putString(DockBackgroundPreferences.KEY_LOOK, each.storageValue) }
                    picked("look ${each.storageValue}")
                })
            }
            // A chip keeps its tap handler while its key and state stay the same, so the chips that
            // act on the look worn now carry it in their key.
            DockStripTab.PRESETS -> look.presets.map { preset ->
                val matches = look.dials.filterNot { it.dial.shape }.all { dock.tuning.percent(it.dial) == preset.value(it) }
                LookChoice("preset-${look.storageValue}-${preset.displayName}", preset.displayName, matches, onPick = {
                    DockBackgroundPreferences.applyPreset(preferences, look, preset)
                    picked("preset ${preset.displayName}")
                })
            }
            DockStripTab.DIALS -> buildList {
                if (look.panel) {
                    add(LookChoice("cover", "Cover the search bar", dock.coverSearchBar, onPick = {
                        preferences.edit { putBoolean(DockBackgroundPreferences.KEY_COVER_SEARCH_BAR, !dock.coverSearchBar) }
                        picked("cover the search bar ${!dock.coverSearchBar}")
                    }))
                }
                // A way back to how the look was made, shown only once a dial is off it.
                if (look.dials.any { preferences.contains(it.key(look)) }) {
                    add(LookChoice("restore-${look.storageValue}", "Restore defaults", false, onPick = {
                        preferences.edit { look.dials.forEach { remove(it.key(look)) } }
                        picked("${look.storageValue} defaults")
                    }))
                }
            }
            DockStripTab.FILL -> if (look != DockLook.CUSTOM_PANE) emptyList() else buildList {
                val pane = dock.pane
                val hasPhoto = DockPanePhotoStore.file(context).exists()
                DockPaneKind.entries.filter { it != DockPaneKind.PHOTO || hasPhoto || pane.kind == DockPaneKind.PHOTO }.forEach { kind ->
                    add(LookChoice("kind-${kind.storageValue}", kind.displayName, pane.kind == kind, onPick = {
                        preferences.edit { putString(DockBackgroundPreferences.KEY_PANE_KIND, kind.storageValue) }
                        picked("fill ${kind.storageValue}")
                    }))
                    // The worn kind's colours or textures follow its own chip, so they come into sight
                    // beside the chip just tapped (after the last kind they were off the strip's edge).
                    if (kind != pane.kind) return@forEach
                    when (kind) {
                        DockPaneKind.COLOUR -> PANE_SWATCHES.forEach { (name, colour) ->
                            add(
                                LookChoice(
                                    "colour-$name", name, pane.colour == colour,
                                    onPick = {
                                        preferences.edit { putInt(DockBackgroundPreferences.KEY_PANE_COLOUR, colour) }
                                        picked("colour $name")
                                    },
                                    preview = {
                                        Box(
                                            Modifier
                                                .size(16.dp)
                                                .clip(CircleShape)
                                                .background(Color(colour))
                                                .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape),
                                        )
                                    },
                                ),
                            )
                        }
                        DockPaneKind.TEXTURE -> DockPaneTexture.entries.forEach { texture ->
                            add(LookChoice("texture-${texture.storageValue}", texture.displayName, pane.texture == texture, onPick = {
                                preferences.edit { putString(DockBackgroundPreferences.KEY_PANE_TEXTURE, texture.storageValue) }
                                picked("texture ${texture.storageValue}")
                            }))
                        }
                        else -> Unit
                    }
                }
            }
        }
    }

    /** Every dial of the look worn now, its own first and then its shape, each a chip that turns into its slider. */
    private fun dials(tab: DockStripTab): List<LookDial> {
        if (tab != DockStripTab.DIALS) return emptyList()
        val dock = DockBackgroundPreferences.read(preferences)
        val look = dock.look
        return look.dials.map { spec ->
            LookDial(
                spec.label,
                dock.tuning.percent(spec.dial),
                spec.min,
                spec.max,
                onChange = { value -> preferences.edit { putInt(spec.key(look), value) } },
                onDone = { picked("${spec.dial.id} ${preferences.getInt(spec.key(look), spec.default)}") },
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
        val look = remember(v) { currentLook() }
        val choices = remember(tab, v, setups, activeSetup, deleteAsk) { choices(tab) }
        val dials = remember(tab, v) { dials(tab) }
        val changed = remember(v, activeSetup) { changed() }
        val modified = remember(v, activeSetup) { DockSetups.isModified(preferences) }
        val shape = RoundedCornerShape(22.dp)
        val noFill = tab == DockStripTab.FILL && look != DockLook.CUSTOM_PANE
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
                    tabs = DockStripTab.entries.map { LookTab(it.name, it.label, dimmed = it == DockStripTab.FILL && look != DockLook.CUSTOM_PANE) },
                    selected = tab.name,
                    onTab = { id ->
                        deleteAsk = null
                        tab = DockStripTab.valueOf(id)
                    },
                    choices = choices,
                    note = if (noFill) "Fill is for Custom pane: pick it under Look" else null,
                    canUndo = changed,
                    canSave = setups.size < DockSetups.MAX,
                    fullLabel = "${DockSetups.MAX} of ${DockSetups.MAX}",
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
        const val TAG = "GestureDockStrip"
        const val STRIP_DP = 132
        // LookStripPanel's own padding under its surface.
        const val STRIP_BOTTOM_PAD_DP = 5
        // Between the strip's bottom and the top of the dock's icons.
        const val GAP_DP = 26
        const val NOTE_MILLIS = 2200L
        const val LEAVE_MILLIS = 160L
        const val WATCH_MILLIS = 150L
        const val WATCH_GRACE_MILLIS = 450L
        // The drawer peaks near 0.33 and an app near 0.70; the shade zooms a little.
        const val CLOSE_ZOOM = 0.06f
    }
}
