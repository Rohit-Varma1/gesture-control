package com.rohitvarma.gesturecontrol

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun FeedbackColorPicker(
    label: String,
    selected: FeedbackColor,
    onSelected: (FeedbackColor) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontWeight = FontWeight.SemiBold)
        val colorRow = rememberChoiceRowScroll()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(colorRow.state),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FeedbackColor.entries.forEach { color ->
                ChoiceRowItem(colorRow, chosen = selected == color) {
                    FeedbackColorChoice(
                        color = color,
                        selected = selected == color,
                        onClick = { onSelected(color) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsCard(
    title: String,
    subtitle: String,
    collapsible: Boolean = false,
    initiallyExpanded: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    if (collapsible && LocalSettingsCardInPage.current) {
        // The page header already names this section, so show its content directly.
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
        return
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (collapsible) {
                            Modifier.clickable { expanded = !expanded }
                        } else {
                            Modifier
                        },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.searchAnchor(title),
                    )
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (collapsible) {
                    Text(
                        text = if (expanded) "Hide ︿" else "Open ﹀",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
            }
            AnimatedVisibility(
                visible = !collapsible || expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.height(2.dp))
                    content()
                }
            }
        }
    }
}

@Composable
internal fun SettingSlider(
    label: String,
    valueLabel: String,
    value: Int,
    range: IntRange,
    increment: Int,
    manualEntryUnit: String? = null,
    /** One quiet line under the name saying what the setting does. */
    hint: String? = null,
    onPreviewValueChanged: ((Int) -> Unit)? = null,
    commitOnRelease: Boolean = false,
    onValueChanged: (Int) -> Unit,
) {
    var showManualEntry by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                    .searchAnchor(label),
            )
            if (manualEntryUnit == null) {
                Text(
                    valueLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Surface(
                    onClick = { showManualEntry = true },
                    modifier = Modifier.semantics {
                        contentDescription = "Edit $label, currently $valueLabel"
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.58f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            valueLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
        if (hint != null) {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                modifier = Modifier.padding(top = 1.dp, end = 8.dp),
            )
        }
        val intervals = ((range.last - range.first) / increment).coerceAtLeast(1)
        // The thumb follows the finger locally; in the default mode the setting is saved a few
        // times a second while dragging and exactly once more on release. With commitOnRelease =
        // true, onValueChanged is deferred until the finger lifts (onValueChangeFinished) so
        // expensive settings do not re-apply mid-drag.
        var dragValue by remember { mutableStateOf<Int?>(null) }
        var lastSavedAt by remember { mutableLongStateOf(0L) }
        Slider(
            value = (dragValue ?: value).coerceIn(range).toFloat(),
            onValueChange = { raw ->
                val stepped = (
                    ((raw - range.first) / increment).roundToInt() * increment + range.first
                    ).coerceIn(range)
                if (stepped != dragValue) {
                    dragValue = stepped
                    onPreviewValueChanged?.invoke(stepped)
                    if (!commitOnRelease) {
                        val now = SystemClock.uptimeMillis()
                        if (now - lastSavedAt >= SLIDER_SAVE_INTERVAL_MILLIS) {
                            lastSavedAt = now
                            onValueChanged(stepped)
                        }
                    }
                }
            },
            onValueChangeFinished = {
                dragValue?.let(onValueChanged)
                dragValue = null
                lastSavedAt = 0L
            },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (intervals - 1).coerceAtLeast(0),
        )
    }
    if (showManualEntry && manualEntryUnit != null) {
        ExactSliderValueDialog(
            label = label,
            value = value,
            range = range,
            unit = manualEntryUnit,
            onDismiss = { showManualEntry = false },
            onValueChanged = {
                onValueChanged(it)
                onPreviewValueChanged?.invoke(it)
            },
        )
    }
}

@Composable
internal fun ExactSliderValueDialog(
    label: String,
    value: Int,
    range: IntRange,
    unit: String,
    onDismiss: () -> Unit,
    onValueChanged: (Int) -> Unit,
) {
    val initialValue = value.toString()
    var input by remember(label, value, range) {
        mutableStateOf(
            TextFieldValue(
                text = initialValue,
                selection = TextRange(0, initialValue.length),
            ),
        )
    }
    val parsedValue = exactSliderValueOrNull(input.text, range)
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val applyValue: () -> Unit = {
        if (parsedValue != null) {
            val exactValue = parsedValue
            onValueChanged(exactValue)
            onDismiss()
        }
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }
    SolidAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { candidate ->
                    if (exactSliderInputAllowed(candidate.text, range)) {
                        input = candidate
                    }
                },
                label = { Text("Exact value") },
                suffix = { Text(unit) },
                supportingText = {
                    Text(
                        if (input.text.isNotBlank() && parsedValue == null) {
                            "Enter a value from ${range.first} to ${range.last} $unit"
                        } else {
                            "Allowed range: ${range.first}–${range.last} $unit"
                        },
                    )
                },
                isError = input.text.isNotBlank() && parsedValue == null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    // The numeric keypad omits a minus key; signed ranges need one for exact entry.
                    keyboardType = if (range.first < 0) KeyboardType.Ascii else KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { applyValue() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
            )
        },
        confirmButton = {
            TextButton(
                onClick = applyValue,
                enabled = parsedValue != null,
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

internal fun exactSliderValueOrNull(input: String, range: IntRange): Int? =
    input.trim().toIntOrNull()?.takeIf { it in range }

/** Empty and a leading minus are valid edits, but are not values that can be applied. */
internal fun exactSliderInputAllowed(input: String, range: IntRange): Boolean {
    if (input.length > 6) return false
    val digits = if (range.first < 0 && input.startsWith('-')) input.drop(1) else input
    return digits.all { it.isDigit() }
}

@Composable
internal fun ColorChoice(
    color: HandleColor,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Canvas(Modifier.size(38.dp)) {
            drawCircle(Color(color.argb), radius = size.minDimension * 0.38f)
            if (selected) {
                drawCircle(
                    color = Color.White,
                    radius = size.minDimension * 0.48f,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }
        Text(
            color.displayName,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
internal fun FeedbackColorChoice(
    color: FeedbackColor,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(Modifier.size(34.dp)) {
            if (color == FeedbackColor.APP) {
                // A colour wheel: this choice follows whichever app you are in.
                drawCircle(
                    Brush.sweepGradient(APP_COLOR_WHEEL),
                    radius = size.minDimension * 0.36f,
                )
            } else {
                drawCircle(Color(color.argb), radius = size.minDimension * 0.36f)
            }
            drawCircle(
                color = Color.White.copy(alpha = if (selected) 1f else 0.24f),
                radius = size.minDimension * if (selected) 0.48f else 0.42f,
                style = Stroke(width = if (selected) 2.dp.toPx() else 1.dp.toPx()),
            )
        }
        Text(
            color.displayName,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

private val APP_COLOR_WHEEL = listOf(
    Color(0xFFFF6E78),
    Color(0xFFFFB45E),
    Color(0xFF64DB93),
    Color(0xFF35D7E8),
    Color(0xFF65A3FF),
    Color(0xFFB58AFF),
    Color(0xFFFF7EB6),
    Color(0xFFFF6E78),
)

internal const val SLIDER_SAVE_INTERVAL_MILLIS = 90L

/**
 * Puts a look's dials back to how it was made. It shows only while one of them differs, as under
 * the lobe looks, so it also says that something here was changed. Rohit asked for one under
 * every look (2026-10-11): after playing with the dials he wants a way back to "how Claude
 * intended the look".
 */
@Composable
internal fun RestoreDefaultsButton(name: String, changed: Boolean, onRestore: () -> Unit) {
    if (!changed) return
    TextButton(onClick = onRestore) { Text("Restore $name defaults") }
}

/** The same for dials kept as plain numbers: each one's key, its value now and its default. */
@Composable
internal fun RestoreDefaultsButton(
    name: String,
    preferences: android.content.SharedPreferences,
    vararg dials: Triple<String, Int, Int>,
) = RestoreDefaultsButton(name, changed = dials.any { it.second != it.third }) {
    val editor = preferences.edit()
    dials.forEach { editor.remove(it.first) }
    editor.apply()
}

