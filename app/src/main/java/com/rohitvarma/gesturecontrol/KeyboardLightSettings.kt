package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.view.MotionEvent
import androidx.annotation.RequiresApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.Bitmap
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import kotlin.math.roundToInt

/** Settings for Keyboard light: the style, a preview to tap, colour and three dials. */
@Composable
internal fun KeyboardLightCard(preferences: SharedPreferences) {
    // Re-read whenever one of its settings changes (from here, a backup or a test hook).
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (KeyboardLightSettings.concerns(key)) version++
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val settings = remember(version) { KeyboardLightSettings.read(preferences) }
    SettingsCard(
        title = "Keyboard light",
        subtitle = "Light between Gboard's keys as you type",
        // Not collapsible: on the Handle behavior page a collapsible card loses its own header.
        collapsible = false,
    ) {
        Text(
            "New · Light shows in the gaps between the keys (Ink, Caustics and Crystal also through the keys' glass), " +
                "never on the letters, and every touch still goes to the keyboard. Works over any Gboard theme. Needs Shiiki",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.searchAnchor("Keyboard light"),
        )
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Text("Needs Android 13 or newer", style = MaterialTheme.typography.bodySmall)
            return@SettingsCard
        }
        // The row opens scrolled to the light worn (with eighteen lights the newest are far off to the right); after
        // that it stays where he leaves it.
        val lights = rememberScrollState()
        var wornAt by remember { mutableIntStateOf(-1) }
        LaunchedEffect(wornAt >= 0) { if (wornAt >= 0) lights.scrollTo((wornAt - 40).coerceAtLeast(0)) }
        Row(
            Modifier.horizontalScroll(lights).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KeyboardLightStyle.entries.forEach { style ->
                FilterChip(
                    selected = settings.style == style,
                    onClick = { preferences.edit { putString(KeyboardLightSettings.KEY_STYLE, style.preferenceValue) } },
                    label = { Text(style.label) },
                    modifier = if (settings.style != style) Modifier else Modifier.onGloballyPositioned {
                        if (wornAt < 0) wornAt = it.positionInParent().x.roundToInt()
                    },
                )
            }
        }
        Text(
            settings.style.hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { preferences.edit { putBoolean(KeyboardLightSettings.KEY_COVER_KEYS, !settings.coverKeys) } }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Keyboard theme",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.searchAnchor("Keyboard theme"),
                )
                Text(
                    "Gesture Control draws the design you pick below on every Gboard page, ?123, space and enter " +
                        "included. Gboard must show the \"GC keyboard base\" picture with Key borders off: Set up Gboard, below. Android 14+",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.coverKeys,
                onCheckedChange = { on -> preferences.edit { putBoolean(KeyboardLightSettings.KEY_COVER_KEYS, on) } },
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && settings.coverKeys) KeyboardThemeSetupRows()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) KeyboardThemePicker(preferences, settings)
        HoldEmojiSettings(preferences, settings)
        if (settings.style == KeyboardLightStyle.OFF) return@SettingsCard
        if ((settings.style.isTouchLight || settings.style.showsThroughGlass) && !settings.coverKeys) Text(
            "Enable Keyboard theme above for light inside the key faces.",
            style = MaterialTheme.typography.bodySmall,
        )
        KeyboardLightPreview(settings)
        Text(
            "Tap the keys to try it",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (settings.style == KeyboardLightStyle.CONTOUR) {
                listOf("Match design", "Across the board", "One colour").forEachIndexed { mode, label ->
                    FilterChip(
                        selected = settings.contourColour == mode,
                        onClick = { preferences.edit { putInt(KeyboardLightSettings.KEY_CONTOUR_COLOUR, mode) } },
                        label = { Text(label) },
                    )
                }
            } else {
                FilterChip(
                    selected = !settings.oneColour,
                    onClick = { preferences.edit { putBoolean(KeyboardLightSettings.KEY_ONE_COLOUR, false) } },
                    label = { Text(settings.style.usualColourLabel) },
                )
                FilterChip(
                    selected = settings.oneColour,
                    onClick = { preferences.edit { putBoolean(KeyboardLightSettings.KEY_ONE_COLOUR, true) } },
                    label = { Text("One colour") },
                )
            }
        }
        if (settings.usesOneColour) {
            SettingSlider(
                label = "Colour",
                valueLabel = "${settings.hue}°",
                value = settings.hue,
                range = 0..359,
                increment = 5,
                hint = "Which colour the light is",
                onValueChanged = { preferences.edit { putInt(KeyboardLightSettings.KEY_HUE, it) } },
            )
        }
        // each light keeps its own Brightness, Length and Size (KeyboardLightSettings.strengthKey)
        val style = settings.style
        SettingSlider(
            label = "Brightness",
            valueLabel = "${settings.strengthPercent}%",
            value = settings.strengthPercent,
            range = KeyboardLightSettings.STRENGTH_RANGE,
            increment = 5,
            manualEntryUnit = "%",
            hint = "How bright ${style.label} is; 0 shows none. Each light keeps its own",
            onValueChanged = { preferences.edit { putInt(KeyboardLightSettings.strengthKey(style), it) } },
        )
        SettingSlider(
            label = "Length",
            valueLabel = "${settings.lengthPercent}%",
            value = settings.lengthPercent,
            range = KeyboardLightSettings.LENGTH_RANGE,
            increment = 5,
            manualEntryUnit = "%",
            hint = "How long each press's light lasts",
            onValueChanged = { preferences.edit { putInt(KeyboardLightSettings.lengthKey(style), it) } },
        )
        SettingSlider(
            label = "Size",
            valueLabel = "${settings.sizePercent}%",
            value = settings.sizePercent,
            range = KeyboardLightSettings.SIZE_RANGE,
            increment = 5,
            manualEntryUnit = "%",
            hint = "How far the light reaches round a key",
            onValueChanged = { preferences.edit { putInt(KeyboardLightSettings.sizeKey(style), it) } },
        )
        // the dials only this light has
        style.dials.forEach { dial ->
            val value = (settings.dial(dial) * 100).roundToInt()
            SettingSlider(
                label = dial.label,
                valueLabel = "$value%",
                value = value,
                range = dial.range,
                increment = 5,
                manualEntryUnit = "%",
                hint = dial.hint,
                onValueChanged = { preferences.edit { putInt(dial.key, it) } },
            )
        }
        RestoreDefaultsButton(style.label, changed = settings.lightChanged) {
            preferences.edit { KeyboardLightSettings.restoreLight(this, style) }
        }
    }
}

/** A stand-in keyboard laid out like Gboard on Rohit's Pixel, with the real light over it. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun KeyboardLightPreview(settings: KeyboardLightSettings) {
    var viewRef by remember { mutableIntStateOf(0) }
    val holder = remember { arrayOfNulls<KeyboardLightView>(1) }
    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(PREVIEW_W / PREVIEW_H)
            .clip(RoundedCornerShape(16.dp)),
        factory = { context ->
            val width = context.resources.displayMetrics.widthPixels.toFloat()
            KeyboardLightPreviewView(context, width).also { holder[0] = it.light; viewRef++ }.light
        },
        update = { view ->
            view.renderer.settings = settings
            view.refresh()
        },
    )
    // Each time a style is picked, the preview types a few letters by itself, then waits for taps.
    LaunchedEffect(settings.style, viewRef) {
        val view = holder[0] ?: return@LaunchedEffect
        view.renderer.clearPresses()
        "hey rohit".forEachIndexed { index, ch ->
            view.postDelayed({ previewPress(view, ch) }, 250L + index * 140L)
        }
    }
}

// The stand-in keyboard, in the Pixel's pixels (1080 wide), the key rows only.
private const val PREVIEW_W = 1080f
private const val PREVIEW_H = 790f
private const val PREVIEW_DENSITY = 2.625f

private fun previewKeys(): List<KeyBounds> {
    val keys = ArrayList<KeyBounds>()
    val pitch = 107f
    fun row(labels: String, top: Int, bottom: Int, startX: Float) {
        labels.forEachIndexed { i, c ->
            val l = startX + i * pitch
            keys += KeyBounds(l.toInt(), top, (l + pitch).toInt(), bottom, c.toString())
        }
    }
    row("1234567890", 21, 161, 5f)
    row("qwertyuiop", 161, 310, 5f)
    keys += KeyBounds(5, 310, 165, 460, "a")
    row("sdfghjk", 310, 460, 165f)
    keys += KeyBounds(914, 310, 1075, 460, "l")
    keys += KeyBounds(5, 460, 165, 610, "Shift")
    row("zxcvbnm", 460, 610, 165f)
    keys += KeyBounds(914, 460, 1075, 610, "Delete")
    keys += KeyBounds(5, 610, 165, 775, "Symbol keyboard")
    keys += KeyBounds(165, 610, 272, 775, ",")
    keys += KeyBounds(272, 610, 379, 775, "Emoji button")
    keys += KeyBounds(379, 610, 807, 775, "Space")
    keys += KeyBounds(807, 610, 914, 775, "Period")
    keys += KeyBounds(914, 610, 1075, 775, "Enter")
    return keys
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun previewPress(view: KeyboardLightView, ch: Char) {
    val scale = view.width / PREVIEW_W
    if (scale <= 0f) return
    val key = previewKeys().firstOrNull { it.label == if (ch == ' ') "Space" else ch.toString() } ?: return
    view.press((key.left + key.right) / 2f * scale, (key.top + (key.bottom - key.top) * 0.42f) * scale)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class KeyboardLightPreviewView(context: android.content.Context, screenWidth: Float) {
    private val scaleGuess = screenWidth / PREVIEW_W
    val light = KeyboardLightView(context, PREVIEW_DENSITY * scaleGuess)
    private val keys = previewKeys()
    private val ground = Paint().apply { color = 0xFF1C1D21.toInt() }
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF404247.toInt() }
    private val dimPlate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2A2B30.toInt() }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF2F2F4.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    init {
        var lastWidth = -1
        light.underlay = { canvas ->
            val scale = light.width / PREVIEW_W
            if (light.width != lastWidth) {
                lastWidth = light.width
                light.renderer.glyphs=null
                val scaled = keys.map {
                    KeyBounds(
                        (it.left * scale).toInt(), (it.top * scale).toInt(),
                        (it.right * scale).toInt(), (it.bottom * scale).toInt(), it.label,
                    )
                }
                light.renderer.density = PREVIEW_DENSITY * scale
                light.renderer.plates = KeyboardPlates.from(scaled, PREVIEW_DENSITY * scale)
            }
            if (light.renderer.settings.style.protectsInk && light.renderer.glyphs == null) {
                val w=light.width; val h=light.height
                val ink=android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888)
                val inkCanvas=android.graphics.Canvas(ink)
                text.textSize=52f*scale
                light.renderer.plates?.plates?.forEachIndexed { i, box ->
                    val label=light.renderer.plates?.labels?.getOrNull(i).orEmpty()
                    if (label.length==1) inkCanvas.drawText(label,(box.left+box.right)/2f,(box.top+box.bottom)/2f+text.textSize*.36f,text)
                }
                val pixels=IntArray(w*h);ink.getPixels(pixels,0,w,0,0,w,h);ink.recycle()
                light.renderer.glyphs=listOf(KeyboardThemeArt.Cover(0,0,w,h,FloatArray(w*h){(pixels[it] ushr 24)/255f},0,0,w))
            }
            fun drawPreview(target: android.graphics.Canvas) {
                target.drawRect(0f, 0f, light.width.toFloat(), light.height.toFloat(), ground)
                val radius = 6.5f * PREVIEW_DENSITY * scale
                text.textSize = 52f * scale
                val plates = light.renderer.plates
                plates?.plates?.forEachIndexed { index, box ->
                    val rect = box.toRectF()
                    val label = plates.labels.getOrNull(index).orEmpty()
                    target.drawRoundRect(rect, radius, radius, if (label.length == 1) plate else dimPlate)
                    if (label.length == 1) {
                        target.drawText(label, rect.centerX(), rect.centerY() + text.textSize * 0.36f, text)
                    }
                }
            }
            if (light.renderer.settings.style.bendsKeys) {
                var page = light.renderer.lightBackdrop
                if (page == null || page.width != light.width || page.height != light.height) {
                    page = androidx.core.graphics.createBitmap(light.width, light.height)
                    drawPreview(android.graphics.Canvas(page))
                    light.renderer.lightBackdrop = page
                }
                canvas.drawBitmap(page, 0f, 0f, null)
            } else {
                light.renderer.lightBackdrop = null
                drawPreview(canvas)
            }
        }
        light.setOnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                val scale = view.width / PREVIEW_W
                val x = event.x / scale
                val y = event.y / scale
                val key = keys.firstOrNull { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
                if (key != null) {
                    light.press((key.left + key.right) / 2f * scale, (key.top + (key.bottom - key.top) * 0.42f) * scale)
                }
            }
            true
        }
    }
}

/**
 * The keyboard theme's designs, each drawn by the theme's own code (KeyboardThemeArt) on a stand-in keyboard laid out
 * like Gboard on Rohit's Pixel, a third of its size. Made off the main thread, one by one, while the page is open.
 */
@Composable
private fun KeyboardThemePicker(preferences: SharedPreferences, settings: KeyboardLightSettings) {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val selected = settings.look
    val looks = KeyboardThemeArt.LOOKS
    val previews = remember { androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.graphics.ImageBitmap>() }
    val previewTones = remember { HashMap<String, KeyboardThemeArt.Tone>() }
    LaunchedEffect(Unit) {
        // the chosen one first, then the rest in order, each with its own dials
        val order = looks.sortedBy { if (it.id == selected) 0 else 1 }
        for (look in order) {
            if (previews.containsKey(look.id)) continue
            val tone = KeyboardLightSettings.toneOf(preferences, look.id)
            val bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { keyboardThemePreview(context, look, tone) }
            previewTones[look.id] = tone
            previews[look.id] = bitmap.asImageBitmap()
        }
    }
    // the chosen design's card follows its dials (a moment after a slider stops, so a drag doesn't queue a draw a step)
    val tone = settings.tone
    LaunchedEffect(selected, tone) {
        if (previewTones[selected] == tone || !previews.containsKey(selected)) return@LaunchedEffect
        kotlinx.coroutines.delay(120)
        val look = KeyboardThemeArt.lookNamed(selected)
        val bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { keyboardThemePreview(context, look, tone) }
        previewTones[selected] = tone
        previews[selected] = bitmap.asImageBitmap()
    }
    Text(
        "Design",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("Keyboard design"),
    )
    val start = looks.indexOfFirst { it.id == selected }.coerceAtLeast(0)
    androidx.compose.foundation.lazy.LazyRow(
        state = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = start),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(looks.size) { i ->
            val look = looks[i]
            val on = look.id == selected
            Column(
                Modifier
                    .width(156.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { preferences.edit { putString(KeyboardLightSettings.KEY_THEME_LOOK, look.id) } },
            ) {
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(THEME_PREVIEW_W / THEME_PREVIEW_H.toFloat())
                        .clip(RoundedCornerShape(12.dp))
                        .border(
                            if (on) 2.5.dp else 1.dp,
                            if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(12.dp),
                        ),
                ) {
                    previews[look.id]?.let {
                        androidx.compose.foundation.Image(
                            it, contentDescription = look.name, modifier = Modifier.fillMaxWidth(),
                            contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
                        )
                    }
                }
                Text(
                    look.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                )
            }
        }
    }
    KeyboardLooksTryField(preferences)
    val chosen = KeyboardThemeArt.lookNamed(selected)
    Text(
        chosen.hint,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // this design's own dials (each design keeps its own)
    SettingSlider(
        label = "Keys",
        valueLabel = "${settings.keysPercent}%",
        value = settings.keysPercent,
        range = 0..200,
        increment = 5,
        manualEntryUnit = "%",
        hint = "How light the keys are; 0 is Gboard's dark base",
        onValueChanged = { preferences.edit { putInt(KeyboardLightSettings.keysKey(selected), it) } },
    )
    SettingSlider(
        label = "Background",
        valueLabel = "${settings.backgroundPercent}%",
        value = settings.backgroundPercent,
        range = 0..200,
        increment = 5,
        manualEntryUnit = "%",
        hint = "How bright the picture between and behind the keys is; 0 is plain",
        onValueChanged = { preferences.edit { putInt(KeyboardLightSettings.backgroundKey(selected), it) } },
    )
    SettingSlider(
        label = "Glow",
        valueLabel = "${settings.glowPercent}%",
        value = settings.glowPercent,
        range = 0..200,
        increment = 5,
        manualEntryUnit = "%",
        hint = "How bright the rims and the light round the keys are; 0 is none",
        onValueChanged = { preferences.edit { putInt(KeyboardLightSettings.glowKey(selected), it) } },
    )
    SettingSlider(
        label = "Colour richness",
        valueLabel = "${settings.richnessPercent}%",
        value = settings.richnessPercent,
        range = 0..200,
        increment = 5,
        manualEntryUnit = "%",
        hint = "0 is muted, 100 is the original colour, 200 is richer",
        onValueChanged = { preferences.edit { putInt(KeyboardLightSettings.richnessKey(selected), it) } },
    )
    SettingSlider(
        label = "Colour hue",
        valueLabel = "${settings.hueDegrees}°",
        value = settings.hueDegrees,
        range = -180..180,
        increment = 5,
        manualEntryUnit = "°",
        hint = "Turn the design toward a different colour; 0 keeps its original hue",
        onValueChanged = { preferences.edit { putInt(KeyboardLightSettings.hueKey(selected), it) } },
    )
    RestoreDefaultsButton(
        chosen.name,
        preferences,
        Triple(KeyboardLightSettings.keysKey(selected), settings.keysPercent, 100),
        Triple(KeyboardLightSettings.backgroundKey(selected), settings.backgroundPercent, 100),
        Triple(KeyboardLightSettings.glowKey(selected), settings.glowPercent, 100),
        Triple(KeyboardLightSettings.richnessKey(selected), settings.richnessPercent, 100),
        Triple(KeyboardLightSettings.hueKey(selected), settings.hueDegrees, 0),
    )
}

// The preview keyboard: Gboard's letters page on the Pixel (KeyboardThemeArtTest), its key rows and the toolbar band
// above them, drawn at a third of the size.
private const val THEME_PREVIEW_W = 480
private const val THEME_PREVIEW_H = 408

internal fun keyboardThemePreview(context: android.content.Context, look: KeyboardThemeArt.Look, tone: KeyboardThemeArt.Tone): Bitmap {
    KeyboardThemeAssets.ensureLoaded(context, look)
    val scale = THEME_PREVIEW_W / 1080f
    val density = 2.625f * scale
    // the keys below the toolbar, as on the phone (layer y 145 is the first row's top)
    val keys = previewKeys().map {
        KeyBounds(
            (it.left * scale).toInt(), ((it.top + 124) * scale).toInt(),
            (it.right * scale).toInt(), ((it.bottom + 124) * scale).toInt(), it.label,
        )
    }
    val plates = KeyboardPlates.from(keys, density)
    val px = KeyboardThemeArt.render(
        THEME_PREVIEW_W, THEME_PREVIEW_H, THEME_PREVIEW_H, plates?.artKeys(), emptyList(), density,
        look = look, keepScene = false, tone = tone,
    )
    val layer = Bitmap.createBitmap(THEME_PREVIEW_W, THEME_PREVIEW_H, Bitmap.Config.ARGB_8888)
    layer.copyPixelsFromBuffer(java.nio.IntBuffer.wrap(px))
    val out = Bitmap.createBitmap(THEME_PREVIEW_W, THEME_PREVIEW_H, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(out)
    val base = KeyboardThemeArt.BASE
    canvas.drawColor(android.graphics.Color.rgb(base[0], base[1], base[2]))
    canvas.drawBitmap(layer, 0f, 0f, null)               // light adds to Gboard's plain picture, as on the phone
    layer.recycle()
    // Gboard's letters, white, where it puts them
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; textSize = 58f * scale
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    plates?.plates?.forEachIndexed { i, b ->
        val label = when (val l = plates.labels.getOrNull(i)) { "Symbol keyboard" -> "?123"; "Period" -> "."; else -> l }
        if (label == null || label.length > 4) return@forEachIndexed
        text.textSize = (if (label.length > 1) 40f else 58f) * scale
        canvas.drawText(label, (b.left + b.right) / 2f, (b.top + b.bottom) / 2f + text.textSize * 0.36f, text)
    }
    return out
}

/** Hold a key for an emoji (KeyboardHoldEmoji): a switch, the key, and what holding it types. */
@Composable
private fun HoldEmojiSettings(preferences: SharedPreferences, settings: KeyboardLightSettings) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { preferences.edit { putBoolean(KeyboardLightSettings.KEY_HOLD_EMOJI, !settings.holdEmoji) } }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Hold a key for an emoji",
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.searchAnchor("Hold a key for an emoji"),
            )
            Text(
                "Hold ${settings.holdKey} and ${settings.holdText} pops up above it; let go to type it. A tap still types " +
                    "${settings.holdKey}. Gboard's own hold menu on that key goes. Needs Shiiki",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = settings.holdEmoji,
            onCheckedChange = { on -> preferences.edit { putBoolean(KeyboardLightSettings.KEY_HOLD_EMOJI, on) } },
        )
    }
    if (!settings.holdEmoji) return
    var key by remember { mutableStateOf(settings.holdKey) }
    var text by remember { mutableStateOf(settings.holdText) }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = key,
            onValueChange = { value ->
                key = value.trim().take(1)
                if (key.isNotEmpty()) preferences.edit { putString(KeyboardLightSettings.KEY_HOLD_KEY, key) }
            },
            label = { Text("Key") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = text,
            onValueChange = { value ->
                text = value.take(16)
                if (text.isNotBlank()) preferences.edit { putString(KeyboardLightSettings.KEY_HOLD_TEXT, text.trim()) }
            },
            label = { Text("Types") },
            singleLine = true,
            modifier = Modifier.weight(2f),
        )
    }
    SettingSlider(
        label = "Mark on the key",
        valueLabel = if (settings.holdMarkPercent == 0) "Off" else "${settings.holdMarkPercent}%",
        value = settings.holdMarkPercent,
        range = 0..200,
        increment = 5,
        hint = "How big the little ${settings.holdText} in the key's corner is (keyboard theme on). 0 hides it",
        onValueChanged = { preferences.edit { putInt(KeyboardLightSettings.KEY_HOLD_MARK, it) } },
    )
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = settings.holdMarkTint,
            onClick = { preferences.edit { putBoolean(KeyboardLightSettings.KEY_HOLD_MARK_TINT, true) } },
            label = { Text("Design's colour") },
        )
        FilterChip(
            selected = !settings.holdMarkTint,
            onClick = { preferences.edit { putBoolean(KeyboardLightSettings.KEY_HOLD_MARK_TINT, false) } },
            label = { Text("Emoji's own colours") },
        )
    }
}

/**
 * Try it (2026-11-03): a text box whose keyboard brings up keyboard looks over it, so a design can be judged on the
 * real keyboard instead of the cards above. Focusing it tells the service (a preference it listens to).
 */
@Composable
private fun KeyboardLooksTryField(preferences: SharedPreferences) {
    var text by remember { mutableStateOf("") }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        singleLine = true,
        label = { Text("Try it on the keyboard") },
        placeholder = { Text("Tap here: designs show over the keyboard") },
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .onFocusChanged { state ->
                if (state.isFocused) preferences.edit { putLong(KEY_KEYBOARD_LOOKS_TRY, System.currentTimeMillis()) }
            }
            .searchAnchor("Try keyboard looks"),
    )
}
