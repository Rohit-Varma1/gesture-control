package com.rohitvarma.gesturecontrol

import androidx.compose.material.icons.rounded.CropFree

import android.content.SharedPreferences
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import java.util.Locale
import kotlin.math.min

@Composable
internal fun CursorSettingsCard(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
    onOpenEdgeActions: () -> Unit = {},
) {
    var showCursorPicker by rememberSaveable { mutableStateOf(false) }
    SettingsCard(
        title = "One-hand cursor",
        subtitle = "${settings.cursorIconStyle.displayName} · " +
            "${settings.cursorThemePreset.displayName} tracker · size, speed, and timeout",
        collapsible = true,
        initiallyExpanded = false,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showCursorPicker = true },
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (settings.cursorIconStyle.livingLook != null) {
                    LivingCursorTile(settings.cursorIconStyle, settings.lookTuning, Modifier.size(54.dp))
                } else {
                    Canvas(Modifier.size(54.dp)) {
                        drawCursorIconPreview(
                            style = settings.cursorIconStyle,
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = size.minDimension * 0.29f,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Cursor icon",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.searchAnchor("Cursor icon"),
                    )
                    Text(
                        settings.cursorIconStyle.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "${CursorIconStyle.entries.size} designs, from living glass to classic pointers",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "Change",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        HubNavRow(
            icon = androidx.compose.material.icons.Icons.Rounded.CropFree,
            accent = HubAccent.Rose,
            title = "Edge actions",
            summary = if (settings.cursorEdges.isEmpty()) {
                "Push the cursor into an edge to run an action"
            } else {
                settings.cursorEdges.joinToString(" · ") { it.edge.displayName } +
                    " · ${settings.cursorEdgeTrigger.displayName} · ${settings.cursorEdgeLook.displayName}"
            },
            onClick = onOpenEdgeActions,
        )

        settings.cursorIconStyle.livingLook?.let { look ->
            LivingCursorStage(
                style = settings.cursorIconStyle,
                tuning = settings.lookTuning,
                cursorSizeDp = settings.cursorSizeDp,
                glassTracker = settings.cursorThemePreset == CursorThemePreset.GLASS,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(20.dp)),
            )
            LookTuningControls(
                look = CursorLook.ALL,
                tuning = settings.lookTuning,
                preferences = preferences,
                searchAnchor = "Living cursor tuning",
                showChoices = true,
            )
            LookTuningControls(
                look = look,
                tuning = settings.lookTuning,
                preferences = preferences,
                searchAnchor = "${look.displayName} cursor tuning",
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        }

        Text(
            text = "Tracker color theme",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp).searchAnchor("Tracker color theme"),
        )
        val themeRow = rememberChoiceRowScroll()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(themeRow.state),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CursorThemePreset.entries.forEach { preset ->
                ChoiceRowItem(themeRow, chosen = settings.cursorThemePreset == preset) {
                    CursorPresetChoice(
                        preset = preset,
                        livingStyle = settings.cursorIconStyle,
                        colourChoice = settings.lookTuning[LookParam.CURSOR_COLOUR],
                        selected = settings.cursorThemePreset == preset,
                        onClick = {
                            preferences.edit {
                                putString(
                                    GestureControlPreferences.KEY_CURSOR_THEME_PRESET,
                                    preset.preferenceValue,
                                )
                            }
                        },
                    )
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        SettingSlider(
            label = "Cursor size",
            valueLabel = "${settings.cursorSizeDp} dp",
            value = settings.cursorSizeDp,
            range = GestureControlPreferences.MIN_CURSOR_SIZE_DP..
                GestureControlPreferences.MAX_CURSOR_SIZE_DP,
            increment = 2,
            manualEntryUnit = "dp",
            onValueChanged = { value ->
                preferences.edit {
                    putInt(GestureControlPreferences.KEY_CURSOR_SIZE, value)
                }
            },
        )
        SettingSlider(
            label = "Tracker size",
            valueLabel = "${settings.cursorTrackerSizeDp} dp",
            value = settings.cursorTrackerSizeDp,
            range = GestureControlPreferences.MIN_CURSOR_TRACKER_SIZE_DP..
                GestureControlPreferences.MAX_CURSOR_TRACKER_SIZE_DP,
            increment = 2,
            manualEntryUnit = "dp",
            onValueChanged = { value ->
                preferences.edit {
                    putInt(GestureControlPreferences.KEY_CURSOR_TRACKER_SIZE, value)
                }
            },
        )
        SettingSlider(
            label = "Movement speed",
            valueLabel = "${settings.cursorSpeedPercent}% · " +
                "${"%.2f".format(Locale.US, cursorMovementGain(settings.cursorSpeedPercent))}×",
            value = settings.cursorSpeedPercent,
            range = GestureControlPreferences.MIN_CURSOR_SPEED_PERCENT..
                GestureControlPreferences.MAX_CURSOR_SPEED_PERCENT,
            increment = 10,
            onValueChanged = { value ->
                preferences.edit {
                    putInt(GestureControlPreferences.KEY_CURSOR_SPEED, value)
                }
            },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    preferences.edit {
                        putBoolean(
                            GestureControlPreferences.KEY_CURSOR_STAY_OPEN_AFTER_CLICK,
                            !settings.cursorStayOpenAfterClick,
                        )
                    }
                }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Stay open after click",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.searchAnchor("Stay open after click"),
                )
                Text(
                    "Keep the tracker in place after a click",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.cursorStayOpenAfterClick,
                onCheckedChange = { enabled ->
                    preferences.edit {
                        putBoolean(
                            GestureControlPreferences.KEY_CURSOR_STAY_OPEN_AFTER_CLICK,
                            enabled,
                        )
                    }
                },
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    preferences.edit {
                        putBoolean(
                            GestureControlPreferences.KEY_CURSOR_FLICK_TO_DISMISS,
                            !settings.cursorFlickToDismiss,
                        )
                    }
                }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Flick tracker to dismiss",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.searchAnchor("Flick tracker to dismiss"),
                )
                Text(
                    "A quick flick in any direction closes it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.cursorFlickToDismiss,
                onCheckedChange = { enabled ->
                    preferences.edit {
                        putBoolean(
                            GestureControlPreferences.KEY_CURSOR_FLICK_TO_DISMISS,
                            enabled,
                        )
                    }
                },
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    preferences.edit {
                        putBoolean(
                            GestureControlPreferences.KEY_CURSOR_STARTS_MID_SWIPE,
                            !settings.cursorStartsMidSwipe,
                        )
                    }
                }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Start mid-swipe",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.searchAnchor("Start mid-swipe"),
                )
                Text(
                    "Comes up as its swipe is recognised and follows the same thumb; lift to leave it there",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.cursorStartsMidSwipe,
                onCheckedChange = { enabled ->
                    preferences.edit {
                        putBoolean(
                            GestureControlPreferences.KEY_CURSOR_STARTS_MID_SWIPE,
                            enabled,
                        )
                    }
                },
            )
        }
        if (settings.cursorStartsMidSwipe) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        preferences.edit {
                            putBoolean(
                                GestureControlPreferences.KEY_CURSOR_REST_TO_START,
                                !settings.cursorRestToStart,
                            )
                        }
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Rest to start",
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.searchAnchor("Rest to start"),
                    )
                    Text(
                        "When its Long swipe does something else, rest your thumb to bring the cursor up; go on to the Long distance for the Long action",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.cursorRestToStart,
                    onCheckedChange = { enabled ->
                        preferences.edit {
                            putBoolean(
                                GestureControlPreferences.KEY_CURSOR_REST_TO_START,
                                enabled,
                            )
                        }
                    },
                )
            }
            if (settings.cursorRestToStart) {
                SettingSlider(
                    label = "Rest time",
                    valueLabel = "${settings.cursorRestMillis} ms",
                    value = settings.cursorRestMillis,
                    range = GestureControlPreferences.MIN_CURSOR_REST_MILLIS..
                        GestureControlPreferences.MAX_CURSOR_REST_MILLIS,
                    increment = 10,
                    manualEntryUnit = "ms",
                    hint = "How long the thumb stays still before the cursor comes up",
                    onValueChanged = { value ->
                        preferences.edit {
                            putInt(GestureControlPreferences.KEY_CURSOR_REST_MILLIS, value)
                        }
                    },
                )
            }
        }
        SettingSlider(
            label = "Hide after inactivity",
            valueLabel = "${settings.cursorTimeoutSeconds} sec",
            value = settings.cursorTimeoutSeconds,
            range = GestureControlPreferences.MIN_CURSOR_TIMEOUT_SECONDS..
                GestureControlPreferences.MAX_CURSOR_TIMEOUT_SECONDS,
            increment = 1,
            onValueChanged = { value ->
                preferences.edit {
                    putInt(GestureControlPreferences.KEY_CURSOR_TIMEOUT, value)
                }
            },
        )
        Text(
            text = "New choices apply the next time the cursor opens.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = { GestureControlPreferences.resetCursorSettings(preferences) },
            modifier = Modifier.padding(top = 4.dp),
        ) {
            Text("Restore cursor defaults")
        }
    }
    if (showCursorPicker) {
        CursorIconPickerDialog(
            selected = settings.cursorIconStyle,
            tuning = settings.lookTuning,
            onSelect = { style ->
                preferences.edit {
                    putString(
                        GestureControlPreferences.KEY_CURSOR_ICON_STYLE,
                        style.preferenceValue,
                    )
                }
                showCursorPicker = false
            },
            onDismiss = { showCursorPicker = false },
        )
    }
}

@Composable
internal fun CursorIconPickerDialog(
    selected: CursorIconStyle,
    tuning: LookTuning,
    onSelect: (CursorIconStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    SolidAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Choose cursor")
                Text(
                    "Individual color accents · tracker theme stays separate",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 590.dp),
            ) {
                val columnCount = when {
                    maxWidth >= 500.dp -> 5
                    maxWidth >= 360.dp -> 4
                    else -> 3
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CursorIconCategory.entries.forEach { category ->
                        item(key = "header_${category.name}") {
                            Text(
                                category.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                            )
                        }
                        val rows = CursorIconStyle.entries
                            .filter { it.category == category }
                            .chunked(columnCount)
                        items(rows) { rowStyles ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowStyles.forEach { style ->
                                    CursorIconChoice(
                                        style = style,
                                        tuning = tuning,
                                        selected = selected == style,
                                        onClick = { onSelect(style) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(columnCount - rowStyles.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
internal fun CursorIconChoice(
    style: CursorIconStyle,
    tuning: LookTuning,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.width(82.dp),
) {
    Surface(
        modifier = modifier
            .heightIn(min = 90.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = if (selected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (style.livingLook != null) {
                LivingCursorTile(style, tuning, Modifier.size(48.dp))
            } else {
                Canvas(Modifier.size(48.dp)) {
                    drawCursorIconPreview(
                        style = style,
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = size.minDimension * 0.27f,
                    )
                }
            }
            Text(
                text = style.displayName,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

private var cachedPreviewIconRenderer: CursorIconRenderer? = null
private var cachedPreviewIconDensity = 0f

/** Settings previews share one renderer; Compose draws them on the main thread. */
internal fun previewIconRenderer(density: Float): CursorIconRenderer =
    cachedPreviewIconRenderer?.takeIf { cachedPreviewIconDensity == density }
        ?: CursorIconRenderer(density).also {
            cachedPreviewIconRenderer = it
            cachedPreviewIconDensity = density
        }

internal fun DrawScope.drawCursorIconPreview(
    style: CursorIconStyle,
    center: Offset,
    radius: Float,
) {
    val renderer = previewIconRenderer(density)
    if (renderer.draws(style)) {
        drawIntoCanvas { renderer.draw(it.nativeCanvas, style, center.x, center.y, radius) }
        return
    }
    val dark = Color(0xFF17202A)
    val accent = Color(style.accentColor)
    val fill = if (style.useAccentFill) accent else Color(0xFFF7F8FA)
    val detail = if (style.useAccentFill) dark else accent
    val outline = Stroke(width = 1.7.dp.toPx())
    val heavyOutline = Stroke(width = 4.8.dp.toPx())
    when (style) {
        CursorIconStyle.CROSSHAIR -> {
            drawCircle(color = fill, radius = radius, center = center)
            drawCircle(color = dark, radius = radius, center = center, style = outline)
            val length = radius * 0.48f
            drawLine(
                color = accent,
                start = Offset(center.x - length, center.y),
                end = Offset(center.x + length, center.y),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = accent,
                start = Offset(center.x, center.y - length),
                end = Offset(center.x, center.y + length),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        CursorIconStyle.DOT -> {
            drawCircle(color = dark, radius = radius, center = center, style = outline)
            drawCircle(color = fill, radius = radius * 0.72f, center = center)
            drawCircle(color = detail, radius = radius * 0.28f, center = center)
        }

        CursorIconStyle.RING -> {
            drawCircle(
                color = dark,
                radius = radius * 0.84f,
                center = center,
                style = Stroke(width = 4.dp.toPx()),
            )
            drawCircle(
                color = accent,
                radius = radius * 0.84f,
                center = center,
                style = Stroke(width = 2.4.dp.toPx()),
            )
        }

        CursorIconStyle.TARGET -> {
            drawCircle(color = dark, radius = radius * 0.82f, center = center, style = heavyOutline)
            drawCircle(color = accent, radius = radius * 0.82f, center = center, style = Stroke(width = 2.4.dp.toPx()))
            drawCircle(color = detail, radius = radius * 0.27f, center = center)
        }

        CursorIconStyle.PLUS -> {
            val length = radius * 0.88f
            listOf(
                Offset(center.x - length, center.y) to Offset(center.x + length, center.y),
                Offset(center.x, center.y - length) to Offset(center.x, center.y + length),
            ).forEach { (start, end) ->
                drawLine(dark, start, end, 6.2.dp.toPx(), StrokeCap.Round)
                drawLine(accent, start, end, 3.1.dp.toPx(), StrokeCap.Round)
            }
        }

        CursorIconStyle.SCOPE -> {
            val ring = radius * 0.68f
            drawCircle(dark, ring, center, style = heavyOutline)
            drawCircle(accent, ring, center, style = Stroke(width = 2.3.dp.toPx()))
            val inner = ring * 0.68f
            listOf(
                Offset(center.x - radius, center.y) to Offset(center.x - inner, center.y),
                Offset(center.x + inner, center.y) to Offset(center.x + radius, center.y),
                Offset(center.x, center.y - radius) to Offset(center.x, center.y - inner),
                Offset(center.x, center.y + inner) to Offset(center.x, center.y + radius),
            ).forEach { (start, end) ->
                drawLine(dark, start, end, 1.9.dp.toPx(), StrokeCap.Round)
            }
            drawCircle(detail, radius * 0.12f, center)
        }

        CursorIconStyle.FOCUS -> {
            val outer = radius
            val inner = radius * 0.43f
            val path = Path().apply {
                moveTo(center.x - inner, center.y - outer)
                lineTo(center.x - outer, center.y - outer)
                lineTo(center.x - outer, center.y - inner)
                moveTo(center.x + inner, center.y - outer)
                lineTo(center.x + outer, center.y - outer)
                lineTo(center.x + outer, center.y - inner)
                moveTo(center.x - outer, center.y + inner)
                lineTo(center.x - outer, center.y + outer)
                lineTo(center.x - inner, center.y + outer)
                moveTo(center.x + outer, center.y + inner)
                lineTo(center.x + outer, center.y + outer)
                lineTo(center.x + inner, center.y + outer)
            }
            drawPath(path, dark, style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round))
            drawPath(path, accent, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(detail, radius * 0.13f, center)
        }

        CursorIconStyle.BULLSEYE -> {
            drawCircle(fill, radius, center)
            drawCircle(dark, radius, center, style = outline)
            drawCircle(dark, radius * 0.62f, center, style = outline)
            drawCircle(detail, radius * 0.24f, center)
        }

        CursorIconStyle.ORBIT -> {
            val orbitTopLeft = Offset(center.x - radius, center.y - radius * 0.52f)
            val orbitSize = Size(radius * 2f, radius * 1.04f)
            drawOval(dark, orbitTopLeft, orbitSize, style = heavyOutline)
            drawOval(accent, orbitTopLeft, orbitSize, style = Stroke(width = 2.3.dp.toPx()))
            drawCircle(fill, radius * 0.20f, center)
            drawCircle(dark, radius * 0.20f, center, style = outline)
            val satellite = Offset(center.x + radius * 0.76f, center.y)
            drawCircle(fill, radius * 0.16f, satellite)
            drawCircle(dark, radius * 0.16f, satellite, style = outline)
        }

        CursorIconStyle.DIAMOND -> {
            val path = Path().apply {
                moveTo(center.x, center.y - radius)
                lineTo(center.x + radius, center.y)
                lineTo(center.x, center.y + radius)
                lineTo(center.x - radius, center.y)
                close()
            }
            drawPath(path = path, color = fill)
            drawPath(path = path, color = dark, style = outline)
        }

        CursorIconStyle.SPARK -> {
            val inner = radius * 0.34f
            val path = Path().apply {
                moveTo(center.x, center.y - radius)
                lineTo(center.x + inner, center.y - inner)
                lineTo(center.x + radius, center.y)
                lineTo(center.x + inner, center.y + inner)
                lineTo(center.x, center.y + radius)
                lineTo(center.x - inner, center.y + inner)
                lineTo(center.x - radius, center.y)
                lineTo(center.x - inner, center.y - inner)
                close()
            }
            drawPath(path = path, color = fill)
            drawPath(path = path, color = dark, style = outline)
        }

        CursorIconStyle.POINTER -> {
            val path = Path().apply {
                moveTo(center.x - radius * 0.76f, center.y - radius * 0.92f)
                lineTo(center.x - radius * 0.55f, center.y + radius * 0.72f)
                lineTo(center.x - radius * 0.12f, center.y + radius * 0.31f)
                lineTo(center.x + radius * 0.20f, center.y + radius * 0.94f)
                lineTo(center.x + radius * 0.62f, center.y + radius * 0.72f)
                lineTo(center.x + radius * 0.30f, center.y + radius * 0.12f)
                lineTo(center.x + radius * 0.82f, center.y + radius * 0.03f)
                close()
            }
            drawPath(path = path, color = fill)
            drawPath(path = path, color = dark, style = outline)
        }

        CursorIconStyle.ARROW_CLASSIC -> {
            val path = Path().apply {
                moveTo(center.x - radius * 0.78f, center.y - radius)
                lineTo(center.x - radius * 0.62f, center.y + radius * 0.76f)
                lineTo(center.x - radius * 0.18f, center.y + radius * 0.33f)
                lineTo(center.x + radius * 0.16f, center.y + radius)
                lineTo(center.x + radius * 0.57f, center.y + radius * 0.78f)
                lineTo(center.x + radius * 0.22f, center.y + radius * 0.12f)
                lineTo(center.x + radius * 0.82f, center.y + radius * 0.04f)
                close()
            }
            drawPath(path, fill)
            drawPath(path, dark, style = outline)
        }

        CursorIconStyle.ARROW_SLIM -> {
            val path = Path().apply {
                moveTo(center.x - radius * 0.58f, center.y - radius)
                lineTo(center.x - radius * 0.38f, center.y + radius * 0.72f)
                lineTo(center.x - radius * 0.06f, center.y + radius * 0.28f)
                lineTo(center.x + radius * 0.22f, center.y + radius * 0.86f)
                lineTo(center.x + radius * 0.49f, center.y + radius * 0.72f)
                lineTo(center.x + radius * 0.20f, center.y + radius * 0.18f)
                lineTo(center.x + radius * 0.72f, center.y + radius * 0.12f)
                close()
            }
            drawPath(path, fill)
            drawPath(path, dark, style = outline)
        }

        CursorIconStyle.ARROW_BOLD -> {
            val path = Path().apply {
                moveTo(center.x - radius * 0.92f, center.y - radius * 0.74f)
                lineTo(center.x - radius * 0.35f, center.y + radius * 0.95f)
                lineTo(center.x + radius * 0.04f, center.y + radius * 0.34f)
                lineTo(center.x + radius * 0.50f, center.y + radius * 0.84f)
                lineTo(center.x + radius * 0.86f, center.y + radius * 0.50f)
                lineTo(center.x + radius * 0.34f, center.y + radius * 0.04f)
                close()
            }
            drawPath(path, fill)
            drawPath(path, dark, style = outline)
        }

        CursorIconStyle.ARROW_OUTLINE -> {
            val path = Path().apply {
                moveTo(center.x - radius * 0.82f, center.y - radius * 0.96f)
                lineTo(center.x - radius * 0.58f, center.y + radius * 0.82f)
                lineTo(center.x - radius * 0.13f, center.y + radius * 0.32f)
                lineTo(center.x + radius * 0.18f, center.y + radius * 0.94f)
                lineTo(center.x + radius * 0.56f, center.y + radius * 0.73f)
                lineTo(center.x + radius * 0.24f, center.y + radius * 0.12f)
                lineTo(center.x + radius * 0.82f, center.y + radius * 0.03f)
                close()
            }
            drawPath(path, dark, style = Stroke(width = 5.4.dp.toPx(), join = StrokeJoin.Round))
            drawPath(path, accent, style = Stroke(width = 2.5.dp.toPx(), join = StrokeJoin.Round))
        }

        CursorIconStyle.CHEVRON -> {
            val path = Path().apply {
                moveTo(center.x - radius * 0.78f, center.y + radius * 0.56f)
                lineTo(center.x, center.y - radius * 0.78f)
                lineTo(center.x + radius * 0.78f, center.y + radius * 0.56f)
            }
            drawPath(path, dark, style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, accent, style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        CursorIconStyle.PAPER_PLANE -> {
            val path = Path().apply {
                moveTo(center.x - radius, center.y - radius * 0.56f)
                lineTo(center.x + radius, center.y - radius * 0.92f)
                lineTo(center.x + radius * 0.30f, center.y + radius)
                lineTo(center.x - radius * 0.06f, center.y + radius * 0.18f)
                close()
            }
            drawPath(path, fill)
            drawPath(path, dark, style = outline)
            drawLine(
                dark,
                Offset(center.x - radius * 0.06f, center.y + radius * 0.18f),
                Offset(center.x + radius, center.y - radius * 0.92f),
                1.5.dp.toPx(),
                StrokeCap.Round,
            )
        }

        CursorIconStyle.KITE -> {
            val path = Path().apply {
                moveTo(center.x, center.y - radius)
                lineTo(center.x + radius * 0.78f, center.y - radius * 0.10f)
                lineTo(center.x, center.y + radius * 0.62f)
                lineTo(center.x - radius * 0.78f, center.y - radius * 0.10f)
                close()
            }
            drawPath(path, fill)
            drawPath(path, dark, style = outline)
            drawLine(
                dark,
                Offset(center.x, center.y + radius * 0.62f),
                Offset(center.x + radius * 0.34f, center.y + radius),
                1.7.dp.toPx(),
                StrokeCap.Round,
            )
        }

        CursorIconStyle.HAND -> {
            val path = cursorHandPreviewPath(center, radius)
            drawPath(path = path, color = fill)
            drawPath(path = path, color = dark, style = outline)
        }

        CursorIconStyle.HAND_OUTLINE -> {
            val path = cursorHandPreviewPath(center, radius)
            drawPath(path, dark, style = Stroke(width = 5.2.dp.toPx(), join = StrokeJoin.Round))
            drawPath(path, accent, style = Stroke(width = 2.4.dp.toPx(), join = StrokeJoin.Round))
        }

        CursorIconStyle.TAP_FINGER -> {
            val shiftedCenter = Offset(center.x, center.y + radius * 0.10f)
            val path = cursorHandPreviewPath(shiftedCenter, radius * 0.86f)
            drawPath(path, fill)
            drawPath(path, dark, style = outline)
            val tip = Offset(center.x - radius * 0.15f, center.y - radius * 0.78f)
            drawCircle(dark, radius * 0.34f, tip, style = Stroke(width = 4.2.dp.toPx()))
            drawCircle(accent, radius * 0.22f, tip, style = Stroke(width = 2.dp.toPx()))
        }

        CursorIconStyle.MOUSE -> {
            val bodySize = Size(radius * 1.34f, radius * 2f)
            val bodyTopLeft = Offset(
                center.x - bodySize.width / 2f,
                center.y - bodySize.height / 2f,
            )
            drawRoundRect(
                color = fill,
                topLeft = bodyTopLeft,
                size = bodySize,
                cornerRadius = CornerRadius(radius * 0.62f),
            )
            drawRoundRect(
                color = dark,
                topLeft = bodyTopLeft,
                size = bodySize,
                cornerRadius = CornerRadius(radius * 0.62f),
                style = outline,
            )
            drawLine(
                color = accent,
                start = Offset(center.x, center.y - radius * 0.95f),
                end = Offset(center.x, center.y - radius * 0.18f),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = detail,
                radius = radius * 0.09f,
                center = Offset(center.x, center.y - radius * 0.46f),
            )
        }

        CursorIconStyle.PIN -> {
            val path = Path().apply {
                moveTo(center.x, center.y + radius)
                cubicTo(
                    center.x - radius * 0.18f,
                    center.y + radius * 0.63f,
                    center.x - radius * 0.75f,
                    center.y + radius * 0.18f,
                    center.x - radius * 0.75f,
                    center.y - radius * 0.28f,
                )
                cubicTo(
                    center.x - radius * 0.75f,
                    center.y - radius * 0.75f,
                    center.x - radius * 0.42f,
                    center.y - radius,
                    center.x,
                    center.y - radius,
                )
                cubicTo(
                    center.x + radius * 0.42f,
                    center.y - radius,
                    center.x + radius * 0.75f,
                    center.y - radius * 0.75f,
                    center.x + radius * 0.75f,
                    center.y - radius * 0.28f,
                )
                cubicTo(
                    center.x + radius * 0.75f,
                    center.y + radius * 0.18f,
                    center.x + radius * 0.18f,
                    center.y + radius * 0.63f,
                    center.x,
                    center.y + radius,
                )
                close()
            }
            drawPath(path = path, color = fill)
            drawPath(path = path, color = dark, style = outline)
            drawCircle(
                color = dark,
                radius = radius * 0.23f,
                center = Offset(center.x, center.y - radius * 0.28f),
            )
        }
        else -> Unit
    }
}

internal fun cursorHandPreviewPath(center: Offset, radius: Float): Path = Path().apply {
    moveTo(center.x - radius * 0.18f, center.y - radius * 0.96f)
    cubicTo(
        center.x - radius * 0.38f,
        center.y - radius * 0.96f,
        center.x - radius * 0.42f,
        center.y - radius * 0.73f,
        center.x - radius * 0.34f,
        center.y - radius * 0.53f,
    )
    lineTo(center.x - radius * 0.15f, center.y - radius * 0.08f)
    lineTo(center.x - radius * 0.48f, center.y - radius * 0.28f)
    cubicTo(
        center.x - radius * 0.67f,
        center.y - radius * 0.39f,
        center.x - radius * 0.86f,
        center.y - radius * 0.18f,
        center.x - radius * 0.76f,
        center.y + radius * 0.04f,
    )
    lineTo(center.x - radius * 0.42f, center.y + radius * 0.72f)
    cubicTo(
        center.x - radius * 0.31f,
        center.y + radius * 0.95f,
        center.x - radius * 0.08f,
        center.y + radius,
        center.x + radius * 0.15f,
        center.y + radius * 0.91f,
    )
    lineTo(center.x + radius * 0.58f, center.y + radius * 0.72f)
    cubicTo(
        center.x + radius * 0.75f,
        center.y + radius * 0.62f,
        center.x + radius * 0.82f,
        center.y + radius * 0.41f,
        center.x + radius * 0.76f,
        center.y + radius * 0.21f,
    )
    lineTo(center.x + radius * 0.63f, center.y - radius * 0.20f)
    cubicTo(
        center.x + radius * 0.57f,
        center.y - radius * 0.39f,
        center.x + radius * 0.34f,
        center.y - radius * 0.40f,
        center.x + radius * 0.26f,
        center.y - radius * 0.23f,
    )
    lineTo(center.x + radius * 0.18f, center.y - radius * 0.76f)
    cubicTo(
        center.x + radius * 0.15f,
        center.y - radius * 0.91f,
        center.x,
        center.y - radius * 0.98f,
        center.x - radius * 0.18f,
        center.y - radius * 0.96f,
    )
    close()
}

@Composable
internal fun CursorPresetChoice(
    preset: CursorThemePreset,
    selected: Boolean,
    onClick: () -> Unit,
    /** The Glass tracker takes the colour of the cursor in use. */
    livingStyle: CursorIconStyle = CursorIconStyle.GLASS_ARROW,
    colourChoice: Int = 0,
) {
    Surface(
        modifier = Modifier
            .width(82.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = if (selected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Canvas(Modifier.size(48.dp)) {
                val trackerCenter = Offset(size.width / 2f, size.height / 2f)
                if (preset == CursorThemePreset.GLASS) {
                    val puck = GlassPuck(density, livingCursorPalette(livingStyle, colourChoice), size.minDimension * 0.3f)
                    drawIntoCanvas { puck.draw(it.nativeCanvas, trackerCenter.x, trackerCenter.y) }
                    return@Canvas
                }
                drawCircle(
                    color = Color(preset.trackerOutlineColor).copy(alpha = 0.18f),
                    radius = size.minDimension * 0.36f,
                    center = trackerCenter,
                )
                drawCircle(
                    color = Color(preset.trackerFillColor),
                    radius = size.minDimension * 0.27f,
                    center = trackerCenter,
                )
                drawCircle(
                    color = Color(preset.trackerOutlineColor),
                    radius = size.minDimension * 0.27f,
                    center = trackerCenter,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                drawCircle(
                    color = Color(preset.trackerOutlineColor),
                    radius = size.minDimension * 0.07f,
                    center = trackerCenter,
                )
            }
            Text(
                text = preset.displayName,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}
