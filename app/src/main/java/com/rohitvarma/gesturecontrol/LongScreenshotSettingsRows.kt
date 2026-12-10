package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.SwipeUp
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

/** Under Three-finger screenshot: our own long screenshot, each part with its own switch. */
@Composable
internal fun LongScreenshotSettingsRows(settings: GestureControlSettings, preferences: SharedPreferences) {
    HubSwitchRow(
        icon = Icons.Rounded.UnfoldMore,
        accent = HubAccent.Teal,
        title = "Long screenshots (test)",
        summary = "The swipe captures the whole scrolling page, and you trim it before saving. Off, the phone takes its own",
        checked = settings.longScreenshotEnabled,
        onCheckedChange = { preferences.edit { putBoolean(GestureControlPreferences.KEY_LONG_SCREENSHOT_ENABLED, it) } },
    )
    if (!settings.longScreenshotEnabled) return
    HubSwitchRow(
        icon = Icons.Rounded.PhotoCamera,
        accent = HubAccent.Indigo,
        title = "Card after the screenshot",
        summary = "The swipe takes the screenshot at once and shows a card: Extend makes it long, or edit, share or delete it. Left alone it is saved. Off, the long screenshot starts straight away (Android 14 and up)",
        checked = settings.longScreenshotCard,
        onCheckedChange = { preferences.edit { putBoolean(GestureControlPreferences.KEY_LONG_SCREENSHOT_CARD, it) } },
    )
    if (settings.longScreenshotCard) {
        ScreenshotCardPicker(settings, preferences)
        Box(Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 4.dp)) {
            SettingSlider(
                label = "Card stays for",
                valueLabel = "${settings.longScreenshotCardSeconds} s",
                value = settings.longScreenshotCardSeconds,
                range = GestureControlPreferences.MIN_LONG_SCREENSHOT_CARD_SECONDS..GestureControlPreferences.MAX_LONG_SCREENSHOT_CARD_SECONDS,
                increment = 1,
                hint = "Then the screenshot is saved and the card goes. Touching the app saves it at once",
                onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_LONG_SCREENSHOT_CARD_SECONDS, it) } },
            )
        }
        HubSwitchRow(
            icon = Icons.Rounded.Delete,
            accent = HubAccent.Rose,
            title = "Delete on the card",
            summary = "A Delete button that throws the screenshot away before it is saved",
            checked = settings.longScreenshotCardDelete,
            onCheckedChange = { preferences.edit { putBoolean(GestureControlPreferences.KEY_LONG_SCREENSHOT_CARD_DELETE, it) } },
        )
    }
    HubSwitchRow(
        icon = Icons.Rounded.SwipeUp,
        accent = HubAccent.Sky,
        title = "Scroll and join in other apps",
        summary = "Apps without Android's own scroll capture, Chrome included, are scrolled under a still picture and joined. Off, they get the phone's own screenshot",
        checked = settings.longScreenshotScrolling,
        onCheckedChange = { preferences.edit { putBoolean(GestureControlPreferences.KEY_LONG_SCREENSHOT_SCROLLING, it) } },
    )
    HubSwitchRow(
        icon = Icons.Rounded.CropFree,
        accent = HubAccent.Teal,
        title = "Screens that don't scroll",
        summary = "A dialog, a map or the home screen gets Gesture Control's screenshot too (the card, without Extend), so every screenshot looks the same. Off, the phone takes its own there",
        checked = settings.longScreenshotStillScreens,
        onCheckedChange = { preferences.edit { putBoolean(GestureControlPreferences.KEY_LONG_SCREENSHOT_STILL_SCREENS, it) } },
    )
    HubSwitchRow(
        icon = Icons.Rounded.Crop,
        accent = HubAccent.Violet,
        title = "Open editor after capturing",
        summary = "Trim the top and bottom, then save or share. Off, it is saved straight away",
        checked = settings.longScreenshotEditor,
        onCheckedChange = { preferences.edit { putBoolean(GestureControlPreferences.KEY_LONG_SCREENSHOT_EDITOR, it) } },
    )
    Box(Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 4.dp)) {
        val speed = settings.longScreenshotRibbonSpeed
        SettingSlider(
            label = "Ribbon speed",
            valueLabel = if (speed > GestureControlPreferences.MAX_LONG_SCREENSHOT_RIBBON_SPEED) {
                "At once"
            } else {
                "%.1f screens a second".format(speed / 10f)
            },
            value = speed,
            range = GestureControlPreferences.MIN_LONG_SCREENSHOT_RIBBON_SPEED..GestureControlPreferences.MAX_LONG_SCREENSHOT_RIBBON_SPEED + 1,
            increment = 1,
            hint = "How fast the page builds up while it is captured, so Stop can catch it. Far right shows it as fast as it is captured",
            onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_LONG_SCREENSHOT_RIBBON_SPEED, it) } },
        )
    }
    Box(Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 12.dp)) {
        SettingSlider(
            label = "Maximum length",
            valueLabel = "%,d px".format(settings.longScreenshotMaxPx),
            value = settings.longScreenshotMaxPx,
            range = GestureControlPreferences.MIN_LONG_SCREENSHOT_MAX_PX..GestureControlPreferences.MAX_LONG_SCREENSHOT_MAX_PX,
            increment = 1_000,
            manualEntryUnit = "px",
            hint = "Where a long screenshot stops by itself; Stop ends it sooner. 20,000 px is about 8 phone screens",
            onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_LONG_SCREENSHOT_MAX_PX, it) } },
        )
    }
}

/** The card looks, each a live preview playing the real card's motion, in the order they were made. */
@Composable
private fun ScreenshotCardPicker(settings: GestureControlSettings, preferences: SharedPreferences) {
    val selected = ScreenshotCardStyle.fromPreference(settings.longScreenshotCardStyle)
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    // Open scrolled to the chosen look.
    LaunchedEffect(Unit) {
        val step = with(density) { (136.dp + 14.dp).toPx() }
        scroll.scrollTo((selected.ordinal * step).toInt().coerceAtMost(scroll.maxValue.takeIf { it > 0 } ?: Int.MAX_VALUE))
    }
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Card look", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ScreenshotCardStyle.entries.forEach { style ->
                Column(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { preferences.edit { putString(GestureControlPreferences.KEY_LONG_SCREENSHOT_CARD_STYLE, style.storageValue) } }
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ScreenshotCardPreview(style, settings.longScreenshotCardDelete, style == selected, ScreenshotCardDial.fractions(style, settings.screenshotCardDials))
                    Text(
                        style.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (style == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
        Text(
            selected.hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ScreenshotCardDials(selected, settings, preferences)
    }
}

/** A round-three look's own dials, under the row of looks, and a way back to how it was made. */
@Composable
private fun ScreenshotCardDials(style: ScreenshotCardStyle, settings: GestureControlSettings, preferences: SharedPreferences) {
    val dials = ScreenshotCardDial.of(style)
    if (dials.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        dials.forEach { dial ->
            val key = dial.key(style)
            val value = settings.screenshotCardDials[key] ?: dial.default
            SettingSlider(
                label = dial.label,
                valueLabel = "$value%",
                value = value,
                range = dial.min..dial.max,
                increment = 5,
                hint = dial.hint,
                onValueChanged = { preferences.edit { putInt(key, it) } },
            )
        }
        RestoreDefaultsButton(
            style.displayName,
            preferences,
            *dials.map { Triple(it.key(style), settings.screenshotCardDials[it.key(style)] ?: it.default, it.default) }.toTypedArray(),
        )
    }
}

@Composable
private fun ScreenshotCardPreview(style: ScreenshotCardStyle, delete: Boolean, selected: Boolean, tuning: Map<ScreenshotCardDial, Float> = emptyMap()) {
    val density = LocalDensity.current
    val widthDp = 128.dp
    val heightDp = widthDp * (PREVIEW_SCREEN_H / PREVIEW_SCREEN_W.toFloat())
    val widthPx = with(density) { widthDp.toPx() }.toInt()
    val heightPx = with(density) { heightDp.toPx() }.toInt()
    val screen = remember { previewScreen() }
    val painter = remember(style, delete, widthPx, heightPx, tuning) {
        ScreenshotCardPainter(widthPx / PREVIEW_SCREEN_W.toFloat(), widthPx, heightPx, style, extend = true, delete = delete, tuning = tuning)
    }
    DisposableEffect(painter) { onDispose { painter.release() } }
    DisposableEffect(screen) { onDispose { screen.recycle() } }
    var now by remember { mutableLongStateOf(0L) }
    // Rests while the card is scrolled off screen (see [PreviewOnScreen]).
    val onScreen = rememberPreviewOnScreen()
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) {
            onScreen.await()
            withFrameMillis { now = it - start }
        }
    }
    val shape = RoundedCornerShape(16.dp)
    Canvas(
        Modifier
            .size(widthDp, heightDp)
            .then(onScreen.modifier)
            .clip(shape)
            .border(BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant), shape),
    ) {
        val age = now % PREVIEW_LOOP_MILLIS
        // The orbs open their menu and the print turns over part way through, as a tap would.
        var menuOpen = false
        val menu = when {
            style == ScreenshotCardStyle.ORB -> previewMenu(age)
            style == ScreenshotCardStyle.LIQUID_ORB || style == ScreenshotCardStyle.FLIP_PRINT -> when {
                age < 1500 -> 1f
                age < 3600 -> { menuOpen = true; ((age - 1500) / painter.menuMillis).coerceIn(0f, 1f) }
                else -> ((age - 3600) / painter.menuMillis).coerceIn(0f, 1f)
            }
            else -> 0f
        }
        val leaveMillis = painter.leaveMillis(true)
        val leave = ((age - (PREVIEW_LOOP_MILLIS - leaveMillis - 40)) / leaveMillis).coerceIn(0f, 1f)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            // The app behind: the same page, still.
            native.drawBitmap(screen, null, android.graphics.RectF(0f, 0f, size.width, size.height), null)
            painter.draw(native, screen, age, menu, leave, slide = true, pressed = null, menuOpen = menuOpen)
        }
    }
}

private fun previewMenu(age: Long): Float {
    val open = ((age - 1500) / ScreenshotCardPainter.MENU_MILLIS).coerceIn(0f, 1f)
    val close = ((age - 3600) / 240f).coerceIn(0f, 1f)
    val x = open - 1f
    val opened = if (open <= 0f) 0f else 1f + 2.6f * x * x * x + 1.6f * x * x
    return opened * (1f - close * close)
}

private const val PREVIEW_SCREEN_W = 412
private const val PREVIEW_SCREEN_H = 915
private const val PREVIEW_LOOP_MILLIS = 4400L

/** A plain article page, standing in for the app the screenshot is taken in. */
private fun previewScreen(): Bitmap {
    val bitmap = Bitmap.createBitmap(PREVIEW_SCREEN_W, PREVIEW_SCREEN_H, Bitmap.Config.ARGB_8888)
    val c = AndroidCanvas(bitmap)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    c.drawColor(AndroidColor.WHITE)
    p.color = AndroidColor.rgb(241, 243, 244)
    c.drawRoundRect(12f, 48f, 400f, 92f, 22f, 22f, p)
    p.color = AndroidColor.rgb(32, 33, 36)
    c.drawRect(18f, 112f, 250f, 136f, p)
    p.color = AndroidColor.rgb(156, 199, 217)
    c.drawRoundRect(18f, 160f, 394f, 260f, 10f, 10f, p)
    p.color = AndroidColor.rgb(95, 143, 86)
    c.drawRoundRect(18f, 250f, 394f, 350f, 10f, 10f, p)
    p.color = AndroidColor.rgb(200, 203, 208)
    var y = 372f
    repeat(22) { i ->
        val w = if (i % 5 == 4) 220f else 376f
        c.drawRoundRect(18f, y, 18f + w, y + 9f, 4f, 4f, p)
        y += if (i % 5 == 4) 34f else 21f
    }
    p.color = AndroidColor.rgb(242, 179, 108)
    c.drawRoundRect(18f, 760f, 394f, 880f, 10f, 10f, p)
    return bitmap
}
