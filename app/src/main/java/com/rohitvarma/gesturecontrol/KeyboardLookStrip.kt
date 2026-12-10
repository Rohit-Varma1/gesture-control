package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * The keyboard's saved setups (2026-11-03): its design, every design's brightness and colour dials, and the light with
 * its dials. Whether the theme is on and Hold a key for an emoji are not part of how it looks.
 *
 * A saved setup changes only when Rohit saves it (Update or Save as new). Until 2026-11-04 the worn setup followed
 * every pick, as the panels' setups do, so trying a design rewrote the setup he was on: his "Aurora ribbon · Runner"
 * became "Crimson vortex · Runner" after two taps ("it's overwriting my current selection").
 */
internal object KeyboardSetups : PanelSetups(
    KEY = "keyboard_looks_setups_v1",
    KEY_ACTIVE = "keyboard_looks_setups_active",
    lookKey = { key ->
        key in KEYBOARD_LOOK_KEYS || KeyboardLightSettings.isLightDialKey(key) ||
            (key.startsWith("keyboard_theme_") && key != KeyboardLightSettings.KEY_COVER_KEYS)
    },
    name = { values ->
        val look = KeyboardThemeArt.lookNamed(values[KeyboardLightSettings.KEY_THEME_LOOK] as? String ?: KeyboardThemeArt.BACKLIT_SEAMS.id)
        val light = KeyboardLightStyle.entries.firstOrNull { it.preferenceValue == values[KeyboardLightSettings.KEY_STYLE] }
            ?: KeyboardLightStyle.OFF
        if (light == KeyboardLightStyle.OFF) look.name else "${look.name} · ${light.label}"
    },
    // Rohit, 2026-11-08: "whats the maximum looks saved count for keyboard looks..can we increase that". The Saved list
    // wraps and scrolls, so 30 fit (the panels keep 10 for their one row of dots).
    MAX = 30,
)

private val KEYBOARD_LOOK_KEYS = setOf(
    KeyboardLightSettings.KEY_STYLE,
    KeyboardLightSettings.KEY_ONE_COLOUR,
    KeyboardLightSettings.KEY_CONTOUR_COLOUR,
    KeyboardLightSettings.KEY_HUE,
    KeyboardLightSettings.KEY_STRENGTH,
    KeyboardLightSettings.KEY_LENGTH,
    KeyboardLightSettings.KEY_SIZE,
    KeyboardLightSettings.KEY_THEME_LOOK,
)

internal enum class KeyboardStripTab(val label: String) {
    SAVED("Saved"),
    DESIGN("Design"),
    LIGHT("Light"),
    DIALS("Dials"),
}

/**
 * Small pictures of every design (the Settings cards' own drawing, [keyboardThemePreview], halved), made once on a
 * worker and kept, each for the dials it was drawn with.
 */
internal object KeyboardLookPreviews {
    private class Made(val image: ImageBitmap, val tone: KeyboardThemeArt.Tone)

    private val made = ConcurrentHashMap<String, Made>()
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "keyboard-look-previews").apply { isDaemon = true } }
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun get(id: String): ImageBitmap? = made[id]?.image

    /** Draws what is missing (or drawn with other dials), the chosen design first; [onEach] on the main thread. */
    fun fill(context: Context, preferences: android.content.SharedPreferences, first: String, onEach: () -> Unit) {
        val order = KeyboardThemeArt.LOOKS.sortedBy { if (it.id == first) 0 else 1 }
        for (look in order) {
            val tone = KeyboardLightSettings.toneOf(preferences, look.id)
            if (made[look.id]?.tone == tone || !pending.add(look.id)) continue
            runCatching {
                worker.execute {
                    val image = runCatching {
                        val full = keyboardThemePreview(context, look, tone)
                        val small = Bitmap.createScaledBitmap(full, full.width / 2, full.height / 2, true)
                        if (small !== full) full.recycle()
                        small.asImageBitmap()
                    }.onFailure { Log.w(TAG, "Could not draw ${look.id}'s little keyboard", it) }.getOrNull()
                    pending.remove(look.id)
                    if (image != null) made[look.id] = Made(image, tone)
                    main.post(onEach)
                }
            }.onFailure { pending.remove(look.id) }
        }
    }

    private const val TAG = "GestureKeyboardLooks"
}

/**
 * Keyboard looks (2026-11-03, Rohit: "in settings we need a keyboard open for test right there... or some other
 * elegant way like we have looks for quick apps quick controls dock"; of three drafts he built Gallery). A glass sheet
 * just above Gboard: every design as a little keyboard in two rows that scroll sideways, the lights, the design's
 * three dials and saved setups. Every pick is written at once and the keyboard theme redraws the real keyboard under
 * it. Opened by the Keyboard looks action, Quick Controls' Keyboard tile or Try it in Settings; Done, the keyboard
 * going, another app or another action close it, and the active setup keeps what it changed.
 */
internal class KeyboardLookStrip(
    private val context: Context,
    private val windowManager: WindowManager,
    // The keyboard's top on the screen, in pixels; null when no keyboard is up.
    private val keyboardTop: () -> Int?,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val preferences = GestureControlPreferences.preferences(context)
    private var window: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var owners: OverlayViewTreeOwners? = null

    val isShowing: Boolean get() = window != null

    private var tab by mutableStateOf(KeyboardStripTab.DESIGN)
    private var version by mutableIntStateOf(0)
    private var previewsDrawn by mutableIntStateOf(0)
    private var setups by mutableStateOf<List<PanelSetup>>(emptyList())
    private var activeSetup by mutableLongStateOf(-1L)
    private var deleteAsk by mutableStateOf<Long?>(null)
    private var note by mutableStateOf<String?>(null)
    private var leaving by mutableStateOf(false)
    private var doneOnLeft = false
    private var start: Pair<Long, Map<String, Any?>>? = null
    private val endNote = Runnable { note = null }

    /** Shows the sheet above the keyboard; false when no keyboard is up or it could not be added. */
    fun show(fromLeft: Boolean): Boolean {
        if (window != null) {
            if (leaving) remove() else return true
        }
        val top = keyboardTop() ?: return false
        refreshSetups()
        start = activeSetup to KeyboardSetups.snapshot(preferences)
        tab = KeyboardStripTab.DESIGN
        deleteAsk = null
        note = null
        leaving = false
        doneOnLeft = fromLeft
        version++
        val density = context.resources.displayMetrics.density
        val height = (SHEET_DP * density).roundToInt()
        val owners = OverlayViewTreeOwners().also { it.resume() }
        val compose = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owners)
            setViewTreeSavedStateRegistryOwner(owners)
            setViewTreeViewModelStoreOwner(owners)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { Sheet() }
        }
        val host = FrameLayout(context)
        host.setViewTreeLifecycleOwner(owners)
        host.setViewTreeSavedStateRegistryOwner(owners)
        host.setViewTreeViewModelStoreOwner(owners)
        host.addView(compose)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // Never focusable: the text box keeps its keyboard while the sheet is used.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            y = yFor(top, height)
            title = "Gesture keyboard looks"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitInsetsTypes = 0
        }
        if (runCatching { windowManager.addView(host, params) }.onFailure { Log.w(TAG, "Could not show keyboard looks", it) }.isFailure) {
            owners.destroy()
            return false
        }
        window = host
        this.params = params
        this.owners = owners
        KeyboardLookPreviews.fill(context.applicationContext, preferences, currentLook().id) { previewsDrawn++ }
        Log.i(TAG, "Keyboard looks open at y=${params.y} (keyboard top $top): design ${currentLook().id}, light ${currentLight().preferenceValue}, ${setups.size} setups")
        return true
    }

    /** The keyboard moved (another page, another height): the sheet stays right above it. */
    fun follow() {
        val host = window ?: return
        val params = params ?: return
        val top = keyboardTop() ?: return
        val y = yFor(top, params.height)
        if (y == params.y) return
        params.y = y
        runCatching { windowManager.updateViewLayout(host, params) }
    }

    /** Done and every other way out: the keyboard keeps what it wears; no saved setup changes. */
    fun close(reason: String) {
        if (window == null || leaving) return
        refreshSetups()
        handler.removeCallbacks(endNote)
        leaving = true
        handler.postDelayed({ if (leaving) remove() }, LEAVE_MILLIS)
        Log.i(TAG, "Keyboard looks closed ($reason): design ${currentLook().id}, light ${currentLight().preferenceValue}")
    }

    /** Gone at once (a panel opening, the service stopping); the keyboard keeps what it wears. */
    fun dismissNow() {
        if (window == null) return
        remove()
    }

    /** Another app came to the front: its keyboard is not the one the sheet was over. */
    fun onForegroundChanged(packageName: String?, imePackage: String?) {
        if (window == null || packageName == null || packageName == context.packageName || packageName == imePackage) return
        close("app $packageName")
    }

    private fun remove() {
        handler.removeCallbacks(endNote)
        window?.let { runCatching { windowManager.removeViewImmediate(it) } }
        window = null
        params = null
        owners?.destroy()
        owners = null
        leaving = false
    }

    private fun yFor(keyboardTop: Int, height: Int): Int {
        val gap = (GAP_DP * context.resources.displayMetrics.density).roundToInt()
        return (keyboardTop - height - gap).coerceAtLeast(0)
    }

    private fun refreshSetups() {
        setups = KeyboardSetups.ensure(preferences)
        activeSetup = KeyboardSetups.active(preferences)
    }

    private fun currentLook(): KeyboardThemeArt.Look =
        KeyboardThemeArt.lookNamed(preferences.getString(KeyboardLightSettings.KEY_THEME_LOOK, null) ?: KeyboardThemeArt.BACKLIT_SEAMS.id)

    private fun currentLight(): KeyboardLightStyle =
        KeyboardLightSettings.read(preferences).style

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
        // Only the keyboard changes: the saved setup stays as saved and shows as changed until Update or Save as new.
        refreshSetups()
        version++
        Log.i(TAG, "Applied: $what")
    }

    private fun pickDesign(look: KeyboardThemeArt.Look) {
        preferences.edit {
            putString(KeyboardLightSettings.KEY_THEME_LOOK, look.id)
            // A design chosen on the keyboard is meant to be seen: the theme comes on with it.
            putBoolean(KeyboardLightSettings.KEY_COVER_KEYS, true)
        }
        picked("design ${look.id}")
    }

    private fun pickLight(style: KeyboardLightStyle) {
        preferences.edit { putString(KeyboardLightSettings.KEY_STYLE, style.preferenceValue) }
        picked("light ${style.preferenceValue}")
    }

    private fun switchSetup(id: Long) {
        deleteAsk = null
        if (id == activeSetup) return
        if (!KeyboardSetups.wear(preferences, id)) return
        refreshSetups()
        version++
        KeyboardLookPreviews.fill(context.applicationContext, preferences, currentLook().id) { previewsDrawn++ }
        Log.i(TAG, "Switched to ${setups.firstOrNull { it.id == id }?.name}")
    }

    private fun saveNew() {
        deleteAsk = null
        val setup = KeyboardSetups.saveNew(preferences)
        if (setup == null) {
            showNote("At most ${KeyboardSetups.MAX} setups")
            return
        }
        refreshSetups()
        tab = KeyboardStripTab.SAVED
        start = setup.id to setup.values
        version++
        Log.i(TAG, "Saved as new: ${setup.name}")
        showNote("Saved as ${setup.name}")
    }

    /** Saves what the keyboard wears into the setup it is on. */
    private fun updateSetup() {
        deleteAsk = null
        KeyboardSetups.updateActive(preferences)
        refreshSetups()
        start = activeSetup to KeyboardSetups.snapshot(preferences)
        version++
        val name = setups.firstOrNull { it.id == activeSetup }?.name
        Log.i(TAG, "Updated $name")
        showNote("Updated $name")
    }

    private fun deleteSetup(id: Long) {
        val name = setups.firstOrNull { it.id == id }?.name
        deleteAsk = null
        if (setups.size <= 1 || setups.none { it.id == id }) return
        KeyboardSetups.delete(preferences, id)
        refreshSetups()
        if (start?.first == id) start = activeSetup to KeyboardSetups.snapshot(preferences)
        version++
        Log.i(TAG, "Deleted $name")
    }

    private fun undo() {
        val (id, values) = start ?: return
        KeyboardSetups.restore(preferences, values)
        preferences.edit { putLong(KeyboardSetups.KEY_ACTIVE, id) }
        refreshSetups()
        deleteAsk = null
        version++
        Log.i(TAG, "Undo in keyboard looks: design ${currentLook().id}")
    }

    private fun changed(): Boolean {
        val (id, values) = start ?: return false
        return id != activeSetup || values != KeyboardSetups.snapshot(preferences)
    }

    @Composable
    private fun Sheet() {
        val v = version
        val shown = remember { Animatable(0f) }
        LaunchedEffect(leaving) {
            shown.animateTo(if (leaving) 0f else 1f, tween(if (leaving) LEAVE_MILLIS.toInt() - 20 else 200))
        }
        val changed = remember(v, activeSetup) { changed() }
        val modified = remember(v, activeSetup) { KeyboardSetups.isModified(preferences) }
        val shape = RoundedCornerShape(22.dp)
        GestureControlTheme(fillWindow = false, panel = true, forceDark = true) {
            val colors = MaterialTheme.colorScheme
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 5.dp)
                    .graphicsLayer {
                        alpha = shown.value
                        translationY = (1f - shown.value) * 18.dp.toPx()
                    },
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .clip(shape)
                        .background(Color(0xFF15131C))
                        .border(1.dp, Color.White.copy(alpha = 0.30f), shape)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        KeyboardStripTab.entries.forEach { each ->
                            val on = each == tab
                            Text(
                                each.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (on) colors.onSurface else colors.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (on) colors.onSurface.copy(alpha = 0.13f) else Color.Transparent)
                                    .clickable {
                                        haptic()
                                        deleteAsk = null
                                        tab = each
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        when (tab) {
                            KeyboardStripTab.DESIGN -> Designs(v)
                            KeyboardStripTab.LIGHT -> Lights(v)
                            KeyboardStripTab.DIALS -> Dials(v)
                            KeyboardStripTab.SAVED -> Saved(v, modified)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (doneOnLeft) DoneButton()
                        TextButton(onClick = ::undo, enabled = changed, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp)) { Text("Undo") }
                        Spacer(Modifier.weight(1f))
                        if (modified) {
                            TextButton(onClick = ::updateSetup, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp)) { Text("Update") }
                        }
                        TextButton(onClick = ::saveNew, enabled = setups.size < KeyboardSetups.MAX, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp)) { Text("Save as new") }
                        Spacer(Modifier.weight(1f))
                        if (!doneOnLeft) DoneButton()
                    }
                }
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

    @Composable
    private fun DoneButton() {
        Text(
            "Done",
            color = MaterialTheme.colorScheme.onPrimary,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.primary)
                .clickable {
                    haptic()
                    close("done")
                }
                .padding(horizontal = 16.dp, vertical = 7.dp),
        )
    }

    /** Every design as a little keyboard, two rows scrolling sideways, opened on the one worn now. */
    @Composable
    private fun Designs(v: Int) {
        val drawn = previewsDrawn
        val looks = KeyboardThemeArt.LOOKS
        val selected = remember(v) { currentLook().id }
        // Refresh on returning from Dials or Undo. A completed older draw also retries here,
        // so a dial changed while its thumbnail was pending cannot leave the old colour behind.
        LaunchedEffect(v, drawn) {
            KeyboardLookPreviews.fill(context.applicationContext, preferences, selected) { previewsDrawn++ }
        }
        val start = remember { (looks.indexOfFirst { it.id == selected } - 2).coerceAtLeast(0) }
        val state = rememberLazyGridState(initialFirstVisibleItemIndex = start)
        LazyHorizontalGrid(
            rows = GridCells.Fixed(2),
            state = state,
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(looks.size, key = { looks[it].id }) { i ->
                val look = looks[i]
                val on = look.id == selected
                val image = remember(drawn, look.id) { KeyboardLookPreviews.get(look.id) }
                Column(
                    Modifier
                        .width(MINI_W_DP.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            haptic()
                            pickDesign(look)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .size(MINI_W_DP.dp, MINI_H_DP.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color(0xFF10131C))
                            .border(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.14f), RoundedCornerShape(9.dp)),
                    ) {
                        image?.let { Image(it, contentDescription = look.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                    Text(
                        look.name,
                        fontSize = 10.5.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Lights(v: Int) {
        val settings = remember(v) { KeyboardLightSettings.read(preferences) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                KeyboardLightStyle.entries.forEach { style ->
                    LookChip(LookChoice("light-${style.preferenceValue}", style.label, style == settings.style,
                        onPick = { pickLight(style) }), ::haptic)
                }
            }
            Text(
                "Each light keeps its own dials · Saved setups remember them",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
            if (settings.style == KeyboardLightStyle.OFF) return@Column
            DialRow("Brightness", settings.strengthPercent, KeyboardLightSettings.strengthKey(settings.style))
            DialRow("Length", settings.lengthPercent, KeyboardLightSettings.lengthKey(settings.style), valueRange = 25f..300f)
            Text("How long each press lasts", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
            DialRow("Size", settings.sizePercent, KeyboardLightSettings.sizeKey(settings.style), valueRange = 25f..200f)
            Text("How far the light reaches", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
            // the dials only this light has
            settings.style.dials.forEach { dial ->
                DialRow(dial.label, (settings.dial(dial) * 100).roundToInt(), dial.key,
                    valueRange = dial.range.first.toFloat()..dial.range.last.toFloat())
                Text(dial.hint, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
            }
            FlowRow(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (settings.style == KeyboardLightStyle.CONTOUR) {
                    listOf("Match design", "Across the board", "One colour").forEachIndexed { mode, label ->
                        LookChip(LookChoice("contour-colour-$mode", label, settings.contourColour == mode, onPick = {
                            preferences.edit { putInt(KeyboardLightSettings.KEY_CONTOUR_COLOUR, mode) }
                            picked("Contour colour $mode")
                        }), ::haptic)
                    }
                } else {
                    listOf(settings.style.usualColourLabel, "One colour").forEachIndexed { mode, label ->
                        LookChip(LookChoice("light-colour-$mode", label, settings.oneColour == (mode == 1), onPick = {
                            preferences.edit { putBoolean(KeyboardLightSettings.KEY_ONE_COLOUR, mode == 1) }
                            picked("Light colour $label")
                        }), ::haptic)
                    }
                }
            }
            if (settings.usesOneColour) {
                DialRow("Colour", settings.hue, KeyboardLightSettings.KEY_HUE, valueRange = 0f..359f, unit = "°")
            }
            if (settings.lightChanged) {
                TextButton(onClick = {
                    haptic()
                    preferences.edit { KeyboardLightSettings.restoreLight(this, settings.style) }
                    picked("Light defaults")
                }) { Text("Restore ${settings.style.label} defaults") }
            }
        }
    }

    @Composable
    private fun Dials(v: Int) {
        val look = remember(v) { currentLook() }
        val settings = remember(v) { KeyboardLightSettings.read(preferences) }
        // Keep every dial and Restore reachable at larger text sizes inside the fixed-height sheet.
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            DialRow("Keys", settings.keysPercent, KeyboardLightSettings.keysKey(look.id))
            DialRow("Background", settings.backgroundPercent, KeyboardLightSettings.backgroundKey(look.id))
            DialRow("Glow", settings.glowPercent, KeyboardLightSettings.glowKey(look.id))
            DialRow("Colour richness", settings.richnessPercent, KeyboardLightSettings.richnessKey(look.id))
            Text(
                "0 muted · 100 original · 200 richer",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
            DialRow(
                "Colour hue", settings.hueDegrees, KeyboardLightSettings.hueKey(look.id),
                valueRange = -180f..180f, unit = "°",
            )
            Text(
                "0 keeps the original colour",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
            val off = settings.keysPercent != 100 || settings.backgroundPercent != 100 || settings.glowPercent != 100 ||
                settings.richnessPercent != 100 || settings.hueDegrees != 0
            if (off) {
                Text(
                    "Restore ${look.name} defaults",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            haptic()
                            preferences.edit {
                                remove(KeyboardLightSettings.keysKey(look.id))
                                remove(KeyboardLightSettings.backgroundKey(look.id))
                                remove(KeyboardLightSettings.glowKey(look.id))
                                remove(KeyboardLightSettings.richnessKey(look.id))
                                remove(KeyboardLightSettings.hueKey(look.id))
                            }
                            picked("${look.id} defaults")
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }

    @Composable
    private fun DialRow(
        label: String, percent: Int, key: String,
        valueRange: ClosedFloatingPointRange<Float> = 0f..200f, unit: String = "%",
    ) {
        var value by remember(percent, key) { mutableStateOf(percent.toFloat()) }
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.width(86.dp).padding(start = 8.dp))
            Slider(
                value = value,
                onValueChange = {
                    val stepped = ((it / 5f).roundToInt() * 5f).coerceIn(valueRange.start, valueRange.endInclusive)
                    if (stepped != value) haptic()
                    value = stepped
                    preferences.edit { putInt(key, stepped.roundToInt()) }
                },
                onValueChangeFinished = { picked("$label ${value.roundToInt()}") },
                valueRange = valueRange,
                modifier = Modifier.weight(1f).padding(end = 6.dp),
                colors = SliderDefaults.colors(),
            )
            Text(
                "${value.roundToInt()}$unit",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.width(46.dp).padding(end = 6.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Saved(v: Int, modified: Boolean) {
        @Suppress("UNUSED_VARIABLE") val unused = v
        // More setups than two rows hold scroll (2026-11-04: with nine, the newest were cut off below and Rohit
        // could not see the two he had just saved); the worn one is scrolled into sight.
        val scroll = rememberScrollState()
        val wornIndex = setups.indexOfFirst { it.id == activeSetup }
        LaunchedEffect(activeSetup, setups.size) {
            withFrameNanos { }
            if (wornIndex >= 0 && setups.isNotEmpty()) {
                scroll.animateScrollTo((scroll.maxValue * wornIndex / (setups.size - 1).coerceAtLeast(1)).coerceAtMost(scroll.maxValue))
            }
        }
        FlowRow(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            setups.forEach { setup ->
                val asking = deleteAsk == setup.id
                LookChip(
                    LookChoice(
                        key = "setup-${setup.id}",
                        label = when {
                            asking -> "Delete ${setup.name}?"
                            setup.id == activeSetup && modified -> "${setup.name} · changed"
                            else -> setup.name
                        },
                        chosen = setup.id == activeSetup,
                        onPick = { if (asking) deleteSetup(setup.id) else switchSetup(setup.id) },
                        onLongPress = { deleteAsk = if (setups.size > 1) setup.id else null },
                        asking = asking,
                    ),
                    ::haptic,
                )
            }
        }
    }

    private companion object {
        const val TAG = "GestureKeyboardLooks"
        // Tabs, two rows of little keyboards with their names, and the buttons (the draft's Gallery: 300 dp).
        const val SHEET_DP = 292
        const val MINI_W_DP = 100
        const val MINI_H_DP = 72
        // Between the sheet's bottom and the keyboard's top.
        const val GAP_DP = 4
        const val NOTE_MILLIS = 2200L
        const val LEAVE_MILLIS = 160L
    }
}
