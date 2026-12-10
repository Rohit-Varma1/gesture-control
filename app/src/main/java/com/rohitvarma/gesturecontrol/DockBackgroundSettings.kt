package com.rohitvarma.gesturecontrol

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Dock background's page: the switch, the looks with live previews, presets and dials. */
@Composable
internal fun DockBackgroundSettingsCard(preferences: SharedPreferences) {
    var dock by remember { mutableStateOf(DockBackgroundPreferences.read(preferences)) }
    var status by remember { mutableStateOf(DockBackgroundPreferences.status(preferences)) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key != null && key.startsWith(DockBackgroundPreferences.KEY_PREFIX)) {
                dock = DockBackgroundPreferences.read(shared)
                status = DockBackgroundPreferences.status(shared)
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val scene = rememberDockPreviewScene()
    val colors = MaterialTheme.colorScheme
    SettingsCard(
        title = "Dock background",
        subtitle = if (dock.enabled) dock.look.displayName else "Off",
        collapsible = true,
        initiallyExpanded = false,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PanelSwitchRow(
                title = "Dock background",
                description = "Gesture Control draws your Home photo itself, with the look behind the dock. " +
                    "The lock screen keeps its own wallpaper.",
                checked = dock.enabled,
                onCheckedChange = { on ->
                    preferences.edit { putBoolean(DockBackgroundPreferences.KEY_ENABLED, on) }
                },
            )
            val message = status.message.takeIf { status != DockStatus.OFF && status != DockStatus.ON }
            if (message != null) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status == DockStatus.WORKING) colors.onSurfaceVariant else colors.error,
                )
            }
            if (scene != null) {
                DockLookPreview(
                    scene = scene,
                    dock = dock,
                    look = dock.look,
                    large = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp)),
                )
                Text(
                    "Touch the preview's dock to try the finger reaction.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Text("Look", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp).searchAnchor("Dock look"))
            val row = rememberChoiceRowScroll()
            Row(Modifier.horizontalScroll(row.state), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DockLook.entries.forEach { look ->
                    ChoiceRowItem(row, chosen = dock.look == look) {
                        LookChoiceCard(
                            label = look.displayName,
                            selected = dock.look == look,
                            onSelect = { preferences.edit { putString(DockBackgroundPreferences.KEY_LOOK, look.storageValue) } },
                        ) {
                            if (scene != null) {
                                DockLookPreview(scene, dock, look, large = false, modifier = Modifier.width(200.dp).height(104.dp))
                            }
                        }
                    }
                }
            }
            Text(dock.look.hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(
                "To change it on your real dock: Quick Controls' Dock tile, or the Dock looks action on a handle, opens these looks over your home screen.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            DockTuningControls(dock, preferences, scene)
            UnlockAnimationControls(preferences)
            Text(
                "While this is on, Gesture Control keeps the only copy of your Home photo (Android " +
                    "deletes its own). Turn it off before uninstalling to get the photo back.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DockTuningControls(dock: DockBackgroundSettings, preferences: SharedPreferences, scene: DockPreviewScene?) {
    val look = dock.look
    val tuning = dock.tuning
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        look.presets.forEach { preset ->
            FilterChip(
                selected = look.dials.filterNot { it.dial.shape }.all { tuning.percent(it.dial) == preset.value(it) },
                onClick = { DockBackgroundPreferences.applyPreset(preferences, look, preset) },
                label = { Text(preset.displayName) },
            )
        }
    }
    @Composable
    fun Dial(spec: DockDialSpec) {
        val value = tuning.percent(spec.dial)
        SettingSlider(
            label = spec.label,
            valueLabel = "$value%",
            value = value,
            range = spec.min..spec.max,
            increment = 5,
            manualEntryUnit = "%",
            hint = spec.hint,
            onValueChanged = { next -> preferences.edit { putInt(spec.key(look), next) } },
        )
    }
    if (look == DockLook.CUSTOM_PANE) DockPaneFillControls(dock, preferences, scene)
    look.dials.filter { it.dial !in SHAPE_ORDER }.forEach { Dial(it) }
    // Size and see-through apply to the panel whatever its look, so they sit together.
    Text("Shape", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
    SHAPE_ORDER.forEach { dial -> look.dials.firstOrNull { it.dial == dial }?.let { Dial(it) } }
    // Every dial of this look, the shape ones too, which no preset touches.
    RestoreDefaultsButton(look.displayName, changed = look.dials.any { tuning.percent(it.dial) != it.default }) {
        preferences.edit { look.dials.forEach { remove(it.key(look)) } }
    }
    if (look.panel) {
        PanelSwitchRow(
            title = "Cover the Google bar",
            description = "Stretch the panel down around the search bar under the dock",
            checked = dock.coverSearchBar,
            onCheckedChange = { on -> preferences.edit { putBoolean(DockBackgroundPreferences.KEY_COVER_SEARCH_BAR, on) } },
        )
    }
}

/**
 * The unlock animation played in the Home photo (UnlockLooks.kt). Its keys start with dock_, so
 * setups carry them; this section listens for its own.
 */
@Composable
private fun UnlockAnimationControls(preferences: SharedPreferences) {
    var unlock by remember { mutableStateOf(UnlockSettings.read(preferences)) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key != null && key.startsWith("dock_unlock")) unlock = UnlockSettings.read(shared)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val look = unlock.look
    Text("Unlock animation", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp).searchAnchor("Unlock animation"))
    Text(
        "Plays over your whole Home screen as you unlock, icons and widgets included, and ends on your Home.",
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant,
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        UnlockLook.entries.filter { !it.lockstar }.forEach { option ->
            FilterChip(
                selected = look == option,
                onClick = { preferences.edit { putString(UnlockSettings.KEY_LOOK, option.storageValue) } },
                label = { Text(option.displayName) },
            )
        }
    }
    Text("From the lock screen to Home, as in Good Lock's LockStar", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        UnlockLook.entries.filter { it.lockstar }.forEach { option ->
            FilterChip(
                selected = look == option,
                onClick = { preferences.edit { putString(UnlockSettings.KEY_LOOK, option.storageValue) } },
                label = { Text(option.displayName) },
            )
        }
    }
    Text(look.hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    if (look == UnlockLook.OFF) return
    look.choices.forEach { choice ->
        Text(choice.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choice.options.forEach { (value, name) ->
                FilterChip(
                    selected = unlock.choices[choice.key] == value,
                    onClick = { preferences.edit { putString(UnlockSettings.choiceKey(look, choice), value) } },
                    label = { Text(name) },
                )
            }
        }
    }
    look.strengthLabel?.let { (label, hint) ->
        SettingSlider(
            label = label,
            valueLabel = "${unlock.strengthPercent}%",
            value = unlock.strengthPercent,
            range = UnlockSettings.STRENGTH_RANGE,
            increment = 5,
            manualEntryUnit = "%",
            hint = hint,
            onValueChanged = { next -> preferences.edit { putInt(UnlockSettings.strengthKey(look), next) } },
        )
    }
    SettingSlider(
        label = "Speed",
        valueLabel = "${unlock.speedPercent}%",
        value = unlock.speedPercent,
        range = UnlockSettings.SPEED_RANGE,
        increment = 5,
        manualEntryUnit = "%",
        hint = if (look.lockstar) "How fast it plays; 100% takes 0.8 s" else "How fast it plays; 100% is as drafted",
        onValueChanged = { next -> preferences.edit { putInt(UnlockSettings.speedKey(look), next) } },
    )
    look.extraDials.forEach { dial ->
        val value = unlock.extraPercent[dial.key] ?: UnlockDial.DEFAULT
        SettingSlider(
            label = dial.label,
            valueLabel = "$value%",
            value = value,
            range = UnlockDial.RANGE,
            increment = 5,
            manualEntryUnit = "%",
            hint = dial.hint,
            onValueChanged = { next -> preferences.edit { putInt(UnlockSettings.extraKey(look, dial), next) } },
        )
    }
    RestoreDefaultsButton(
        look.displayName,
        changed = unlock.strengthPercent != UnlockSettings.strengthDefault(look) || unlock.speedPercent != UnlockSettings.SPEED_DEFAULT ||
            unlock.extraPercent.values.any { it != UnlockDial.DEFAULT } || look.choices.any { unlock.choices[it.key] != it.default },
    ) {
        preferences.edit {
            remove(UnlockSettings.strengthKey(look)); remove(UnlockSettings.speedKey(look))
            look.extraDials.forEach { remove(UnlockSettings.extraKey(look, it)) }
            look.choices.forEach { remove(UnlockSettings.choiceKey(look, it)) }
        }
    }
    FilledTonalButton(onClick = {
        // Home comes up, then the wallpaper plays it as an unlock would.
        context.startActivity(
            android.content.Intent(android.content.Intent.ACTION_MAIN)
                .addCategory(android.content.Intent.CATEGORY_HOME)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ UnlockTrigger.play(look) }, 900L)
    }) { Text("Try it on your home screen") }
}

/** Dark first, as Rohit prefers, then the bright pastels Good Lock offers. */
internal val PANE_SWATCHES = listOf(
    "Midnight" to android.graphics.Color.rgb(21, 27, 46),
    "Black" to android.graphics.Color.rgb(8, 8, 10),
    "Graphite" to android.graphics.Color.rgb(36, 38, 44),
    "Plum" to android.graphics.Color.rgb(46, 22, 52),
    "Forest" to android.graphics.Color.rgb(18, 40, 30),
    "Wine" to android.graphics.Color.rgb(58, 16, 28),
    "Ocean" to android.graphics.Color.rgb(12, 42, 66),
    "White" to android.graphics.Color.rgb(244, 244, 246),
    "Sky" to android.graphics.Color.rgb(191, 221, 247),
    "Mint" to android.graphics.Color.rgb(199, 240, 221),
    "Blush" to android.graphics.Color.rgb(246, 207, 216),
    "Sand" to android.graphics.Color.rgb(241, 227, 198),
    "Lavender" to android.graphics.Color.rgb(220, 211, 245),
)

/** Custom pane's fill: a colour (swatches or your own), the wallpaper's colour, or a photo. */
@Composable
private fun DockPaneFillControls(dock: DockBackgroundSettings, preferences: SharedPreferences, scene: DockPreviewScene?) {
    val pane = dock.pane
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        saving = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) { savePanePhoto(context, uri) }
            saving = false
            failed = !saved
            if (saved) {
                preferences.edit {
                    putInt(DockBackgroundPreferences.KEY_PANE_PHOTO_VERSION, pane.photoVersion + 1)
                    putString(DockBackgroundPreferences.KEY_PANE_KIND, DockPaneKind.PHOTO.storageValue)
                }
            }
        }
    }
    fun pickPhoto() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    val hasPhoto = pane.photoVersion > 0 && DockPanePhotoStore.file(context).isFile
    Text("Fill", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DockPaneKind.entries.forEach { kind ->
            FilterChip(
                selected = pane.kind == kind,
                onClick = {
                    if (kind == DockPaneKind.PHOTO && !hasPhoto) {
                        pickPhoto()
                    } else {
                        preferences.edit { putString(DockBackgroundPreferences.KEY_PANE_KIND, kind.storageValue) }
                    }
                },
                label = { Text(kind.displayName) },
            )
        }
    }
    when (pane.kind) {
        DockPaneKind.COLOUR -> {
            val custom = PANE_SWATCHES.none { it.second == pane.colour }
            var editing by remember { mutableStateOf(custom) }
            val row = rememberChoiceRowScroll()
            Row(Modifier.horizontalScroll(row.state), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PANE_SWATCHES.forEach { (name, colour) ->
                    ChoiceRowItem(row, chosen = pane.colour == colour && !editing) {
                        PaneSwatch(name, Color(colour), selected = pane.colour == colour && !editing) {
                            editing = false
                            preferences.edit { putInt(DockBackgroundPreferences.KEY_PANE_COLOUR, colour) }
                        }
                    }
                }
                ChoiceRowItem(row, chosen = editing) {
                    PaneSwatch("Your own", Color(pane.colour), selected = editing, rainbow = true) { editing = true }
                }
            }
            if (editing) PaneColourSliders(pane.colour, preferences)
        }
        DockPaneKind.TEXTURE -> {
            val row = rememberChoiceRowScroll()
            Row(Modifier.horizontalScroll(row.state), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DockPaneTexture.entries.forEach { texture ->
                    ChoiceRowItem(row, chosen = pane.texture == texture) {
                        LookChoiceCard(
                            label = texture.displayName,
                            selected = pane.texture == texture,
                            onSelect = { preferences.edit { putString(DockBackgroundPreferences.KEY_PANE_TEXTURE, texture.storageValue) } },
                        ) {
                            if (scene != null) {
                                DockLookPreview(
                                    scene,
                                    dock.copy(pane = pane.copy(kind = DockPaneKind.TEXTURE, texture = texture)),
                                    DockLook.CUSTOM_PANE,
                                    large = false,
                                    modifier = Modifier.width(200.dp).height(104.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        DockPaneKind.WALLPAPER -> Text(
            "The pane takes your wallpaper's colours where it sits, deepened so the icons stay clear.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        DockPaneKind.PHOTO -> {
            Text(
                when {
                    saving -> "Copying the photo…"
                    failed -> "Couldn't read that photo. Try another one."
                    hasPhoto -> "Cropped to fill the pane. Lower Opacity to frost it over your wallpaper."
                    else -> "No photo yet: the pane shows its colour until you choose one."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (failed) colors.error else colors.onSurfaceVariant,
            )
            FilledTonalButton(onClick = { pickPhoto() }, enabled = !saving) {
                Text(if (hasPhoto) "Choose another photo" else "Choose a photo")
            }
        }
    }
}

@Composable
private fun PaneSwatch(name: String, colour: Color, selected: Boolean, rainbow: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    if (rainbow) {
                        Brush.sweepGradient(listOf(Color(0xFFFF6B6B), Color(0xFFFFD36B), Color(0xFF6BFFB0), Color(0xFF6BB8FF), Color(0xFFC46BFF), Color(0xFFFF6B6B)))
                    } else {
                        SolidColor(colour)
                    },
                )
                .border(if (selected) 3.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, CircleShape),
        ) {
            if (rainbow) Box(Modifier.size(22.dp).align(Alignment.Center).clip(CircleShape).background(colour))
        }
        Text(name, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Your own colour as hue, colour and brightness, kept in the one stored colour. */
@Composable
private fun PaneColourSliders(colour: Int, preferences: SharedPreferences) {
    val hsv = remember(colour) { FloatArray(3).also { android.graphics.Color.colorToHSV(colour, it) } }
    fun store(h: Float = hsv[0], sat: Float = hsv[1], v: Float = hsv[2]) {
        preferences.edit { putInt(DockBackgroundPreferences.KEY_PANE_COLOUR, android.graphics.Color.HSVToColor(floatArrayOf(h, sat, v))) }
    }
    SettingSlider(
        label = "Hue",
        valueLabel = "${hsv[0].roundToInt()}°",
        value = hsv[0].roundToInt(),
        range = 0..359,
        increment = 5,
        hint = "Turns the colour round the wheel: red, yellow, green, blue, violet",
        onValueChanged = { store(h = it.toFloat()) },
    )
    SettingSlider(
        label = "Colour",
        valueLabel = "${(hsv[1] * 100).roundToInt()}%",
        value = (hsv[1] * 100).roundToInt(),
        range = 0..100,
        increment = 5,
        manualEntryUnit = "%",
        hint = "0 is grey, 100 the purest colour",
        onValueChanged = { store(sat = it / 100f) },
    )
    SettingSlider(
        label = "Brightness",
        valueLabel = "${(hsv[2] * 100).roundToInt()}%",
        value = (hsv[2] * 100).roundToInt(),
        range = 0..100,
        increment = 5,
        manualEntryUnit = "%",
        hint = "0 is black, 100 the brightest",
        onValueChanged = { store(v = it / 100f) },
    )
}

/** Copies a picked photo in, no bigger than twice the screen's width, so the pane never decodes a 50 MP image. */
private fun savePanePhoto(context: Context, uri: android.net.Uri): Boolean = runCatching {
    val resolver = context.contentResolver
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching false
    val limit = context.resources.displayMetrics.widthPixels.coerceAtLeast(720) * 2
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= limit) sample *= 2
    val bitmap = resolver.openInputStream(uri)?.use {
        android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return@runCatching false
    val target = DockPanePhotoStore.file(context)
    target.parentFile?.mkdirs()
    val temp = java.io.File(target.parentFile, "pane_photo.tmp")
    temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    bitmap.recycle()
    temp.renameTo(target) || run { temp.delete(); false }
}.getOrDefault(false)

/** What every preview draws: the Home photo (or a stand-in), the dock where it is, its icons. */
@Stable
private class DockPreviewScene(
    val photo: DockPhoto,
    val geometry: DockGeometry,
    val icons: List<Bitmap?>,
    val restScale: Float,
) {
    /** The icons as one strip, for the looks that draw them. */
    val strip: Bitmap? by lazy { DockIconStrip.build(icons) }
}

@Composable
private fun rememberDockPreviewScene(): DockPreviewScene? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper())
        val listener: () -> Unit = { main.post { version++ } }
        DockWallpaperRuntime.addListener(listener)
        onDispose { DockWallpaperRuntime.removeListener(listener) }
    }
    LaunchedEffect(Unit) { AccessibilityServiceRuntime.refreshDockPreviewPhoto() }
    val screen = remember(context) { screenSize(context) }
    val density = LocalDensity.current.density
    val standIn = remember(screen) { DockPhotoCache.standIn(screen.width(), screen.height()) }
    val photo by produceState(DockPhotoCache.peek(), version) {
        value = withContext(Dispatchers.Default) { DockPhotoCache.load(context) }
    }
    val geometry = remember(version, screen) {
        DockWallpaperRuntime.geometry(context)?.takeIf { it.screenWidth == screen.width() && it.screenHeight == screen.height() }
            ?: DockGeometry.fallback(screen.width(), screen.height(), density)
    }
    val icons by produceState(emptyList<Bitmap?>(), geometry) {
        value = withContext(Dispatchers.Default) {
            geometry.packages.map { name ->
                if (name.isEmpty()) {
                    null
                } else {
                    runCatching { context.packageManager.getApplicationIcon(name).toBitmap(ICON_PX, ICON_PX) }.getOrNull()
                }
            }
        }
    }
    return DockPreviewScene(photo ?: standIn, geometry, icons, wallpaperRestScale())
}

/**
 * A live preview of [look] over the bottom of the home screen, drawn by the same renderer as the
 * wallpaper. The large one plays a finger sliding along the dock now and then, and follows a real
 * finger on its dock.
 */
@Composable
private fun DockLookPreview(
    scene: DockPreviewScene,
    dock: DockBackgroundSettings,
    look: DockLook,
    large: Boolean,
    modifier: Modifier,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val renderer = remember { DockLookRenderer() }
    val touch = remember { DockTouch() }
    val density = LocalDensity.current.density
    val tuning = dock.tunings.getValue(look)
    val currentTuning by rememberUpdatedState(tuning)
    var drawClock by remember { mutableFloatStateOf(0f) }
    var finger by remember { mutableStateOf<Offset?>(null) }
    val user = remember { PreviewUser() }
    val g = scene.geometry
    val cropHeight = if (large) {
        g.screenHeight - (g.iconCenterY - 120f * density)
    } else {
        g.screenWidth * 104f / 200f
    }
    val cropTop = if (large) g.screenHeight - cropHeight else g.iconCenterY - cropHeight * 0.45f
    val lifecycle = LocalLifecycleOwner.current
    // Rests while the preview is scrolled off screen (see [PreviewOnScreen]).
    val onScreen = rememberPreviewOnScreen()
    LaunchedEffect(look, large, scene) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = -1L
            var drawnAt = 0L
            var clock = 0f
            var scriptDown = false
            var scriptStart = -1L
            while (true) {
                onScreen.await()
                withFrameNanos { now ->
                    val dt = if (last < 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0f, 0.1f)
                    last = now
                    if (scriptStart < 0L) scriptStart = now
                    if (large && !user.active(SystemClock.uptimeMillis())) {
                        val t = ((now - scriptStart) / 1e9f) % SCRIPT_SECONDS
                        val first = g.iconCentersX.firstOrNull() ?: 0f
                        val lastX = g.iconCentersX.lastOrNull() ?: 0f
                        if (t in SCRIPT_DOWN..SCRIPT_UP) {
                            val u = ((t - SCRIPT_DOWN - 0.15f) / (SCRIPT_UP - SCRIPT_DOWN - 0.3f)).coerceIn(0f, 1f)
                            val x = first + (lastX - first) * (u * u * (3f - 2f * u))
                            if (!scriptDown) touch.press(x, g.iconCenterY) else touch.move(x, g.iconCenterY)
                            scriptDown = true
                            finger = Offset(x, g.iconCenterY)
                        } else if (scriptDown) {
                            touch.release()
                            scriptDown = false
                            finger = null
                        }
                    } else if (scriptDown) {
                        touch.release()
                        scriptDown = false
                        finger = null
                    }
                    touch.step(dt)
                    val motion = currentTuning.fraction(DockDial.MOTION)
                    clock += dt * if (look.clockFollowsMotion) motion else 1f
                    // The small cards move slowly enough for 30 frames a second.
                    if (large || now - drawnAt >= SMALL_FRAME_NANOS) {
                        drawClock = clock
                        drawnAt = now
                    }
                }
            }
        }
    }
    val context = LocalContext.current
    val panePhoto by produceState(DockPanePhotoCache.peek(dock.pane.photoVersion), look, dock.pane.photoVersion) {
        if (look == DockLook.CUSTOM_PANE) {
            value = withContext(Dispatchers.IO) { DockPanePhotoCache.load(context, dock.pane.photoVersion) }
        }
    }
    val photoMatrix = remember { Matrix() }
    val photoPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }
    val shapePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val iconRect = remember { RectF() }
    val sized = (if (large) modifier.aspectRatio(g.screenWidth / cropHeight) else modifier).then(onScreen.modifier)
    val touchModifier = if (!large) {
        Modifier
    } else {
        Modifier.pointerInput(scene, cropTop) {
            awaitEachGesture {
                val scale = size.width / g.screenWidth.toFloat()
                val down = awaitFirstDown()
                down.consume()
                user.down = true
                touch.press(down.position.x / scale, cropTop + down.position.y / scale)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: break
                    if (!change.pressed) break
                    touch.move(change.position.x / scale, cropTop + change.position.y / scale)
                    change.consume()
                }
                touch.release()
                user.down = false
                user.until = SystemClock.uptimeMillis() + USER_PAUSE_MILLIS
            }
        }
    }
    Canvas(sized.then(touchModifier)) {
        val seconds = drawClock
        val k = size.width / g.screenWidth
        val w = g.screenWidth.toFloat()
        val h = g.screenHeight.toFloat()
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            nc.save()
            nc.clipRect(0f, 0f, size.width, size.height)
            nc.scale(k, k)
            nc.translate(0f, -cropTop)
            // At rest the screen shows the wallpaper a little bigger than its surface.
            dockPhotoMatrix(scene.photo, w, h, photoMatrix)
            photoMatrix.postScale(scene.restScale, scene.restScale, w / 2f, h / 2f)
            nc.drawBitmap(scene.photo.sharp, photoMatrix, photoPaint)
            renderer.draw(
                nc,
                DockFrame(
                    photo = scene.photo,
                    photoMatrix = photoMatrix,
                    centerX = w / 2f,
                    centerY = h / 2f,
                    restScale = 1f,
                    pixel = 1f / k,
                    density = density,
                    alpha = 1f,
                    seconds = seconds,
                    touchX = touch.x,
                    touchY = touch.y,
                    touchStrength = touch.strength * tuning.fraction(DockDial.FINGER),
                    geometry = g,
                    look = look,
                    tuning = tuning,
                    coverSearchBar = dock.coverSearchBar,
                    trail = touch.trail(),
                    pane = dock.pane,
                    panePhoto = panePhoto,
                    icons = scene.strip,
                ),
            )
            g.searchBar?.let { bar ->
                shapePaint.color = SEARCH_BAR_COLOUR
                nc.drawRoundRect(bar.left, bar.top, bar.right, bar.bottom, bar.height / 2f, bar.height / 2f, shapePaint)
            }
            g.iconCentersX.forEachIndexed { i, x ->
                val r = g.iconRadius
                iconRect.set(x - r, g.iconCenterY - r, x + r, g.iconCenterY + r)
                val icon = scene.icons.getOrNull(i)
                if (icon != null) {
                    nc.drawBitmap(icon, null, iconRect, photoPaint)
                } else {
                    shapePaint.color = android.graphics.Color.WHITE
                    nc.drawCircle(x, g.iconCenterY, r, shapePaint)
                }
            }
            if (large) {
                shapePaint.color = HANDLE_COLOUR
                val half = 61f * density
                val y = h - 18f * density
                nc.drawRoundRect(w / 2f - half, y - 2f * density, w / 2f + half, y + 2f * density, 2f * density, 2f * density, shapePaint)
            }
            finger?.let { spot ->
                shapePaint.color = FINGER_COLOUR
                nc.drawCircle(spot.x, spot.y, 14.5f * density, shapePaint)
            }
            nc.restore()
        }
    }
}

private class PreviewUser {
    @Volatile var down = false
    @Volatile var until = 0L
    fun active(now: Long) = down || now < until
}

private fun screenSize(context: Context): Rect {
    val windowManager = context.getSystemService(WindowManager::class.java)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        windowManager.maximumWindowMetrics.bounds
    } else {
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
    }
}

private const val ICON_PX = 144
private const val SCRIPT_SECONDS = 7f
private const val SCRIPT_DOWN = 2.4f
private const val SCRIPT_UP = 3.9f
private const val USER_PAUSE_MILLIS = 2_000L
private const val SMALL_FRAME_NANOS = 33_000_000L
private const val SEARCH_BAR_COLOUR = 0xFF2B2B2B.toInt()
private const val HANDLE_COLOUR = 0xE6FFFFFF.toInt()
private const val FINGER_COLOUR = 0x55FFFFFF
