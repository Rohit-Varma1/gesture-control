package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun GestureTuningCard(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
    recentAttemptCount: Int,
    onOpenAngles: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    val context = LocalContext.current
    SettingsCard(
        title = "Gesture tuning",
        subtitle = "Separate Short distances · Shared Long upgrade",
        collapsible = true,
        initiallyExpanded = false,
    ) {
        Text(
            text = "Quick action",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Short gestures",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.searchAnchor("Short gestures"),
                )
                Text(
                    "Fire instantly when that direction has no Long action",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.quickActionShort,
                onCheckedChange = {
                    preferences.edit {
                        putBoolean(GestureControlPreferences.KEY_QUICK_ACTION_SHORT, it)
                    }
                },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Long gestures",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.searchAnchor("Long gestures"),
                )
                Text(
                    "Run as soon as Long locks and vibrates",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.quickActionLong,
                onCheckedChange = {
                    preferences.edit {
                        putBoolean(GestureControlPreferences.KEY_QUICK_ACTION_LONG, it)
                    }
                },
            )
        }
        Text(
            text = "Let go before the Long buzz for Short; keep going past it for Long.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenAngles),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.58f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Gesture angles", fontWeight = FontWeight.SemiBold)
                    Text(
                        angleSectorSummary(settings.gestureAngleMap),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "Customize  ›",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Text(
            text = "Short gesture distances",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Inward and along-edge gestures use separate Short activation distances.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Adjust a distance to briefly preview its reach from the center of every visible handle.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        SettingSlider(
            label = "Short inward swipe distance",
            valueLabel = "${settings.shortDistanceDp} dp",
            value = settings.shortDistanceDp,
            range = GestureControlPreferences.MIN_SHORT_DISTANCE_DP..
                GestureControlPreferences.MAX_SHORT_DISTANCE_DP,
            increment = 4,
            manualEntryUnit = "dp",
            onPreviewValueChanged = {
                showGestureDistancePreview(
                    context,
                    GestureDistancePreviewType.SHORT_INWARD,
                    it,
                )
            },
        ) { value ->
            preferences.edit {
                putInt(GestureControlPreferences.KEY_SHORT_DISTANCE, value)
                val minimumLongDistance = GestureControlPreferences.minimumLongDistanceDp(
                    shortInwardDistanceDp = value,
                    shortAlongEdgeDistanceDp = settings.edgeSwipeDistanceDp,
                )
                if (settings.longDistanceDp < minimumLongDistance) {
                    putInt(
                        GestureControlPreferences.KEY_LONG_DISTANCE,
                        minimumLongDistance,
                    )
                }
                if (settings.cancelDistanceDp > value - 8) {
                    putInt(GestureControlPreferences.KEY_CANCEL_DISTANCE, (value - 8).coerceAtLeast(4))
                }
            }
        }
        SettingSlider(
            label = "Short along-edge swipe distance",
            valueLabel = "${settings.edgeSwipeDistanceDp} dp",
            value = settings.edgeSwipeDistanceDp,
            range = GestureControlPreferences.MIN_EDGE_SWIPE_DISTANCE_DP..
                GestureControlPreferences.MAX_EDGE_SWIPE_DISTANCE_DP,
            increment = 4,
            manualEntryUnit = "dp",
            onPreviewValueChanged = {
                showGestureDistancePreview(
                    context,
                    GestureDistancePreviewType.SHORT_ALONG_EDGE,
                    it,
                )
            },
        ) { value ->
            preferences.edit {
                putInt(GestureControlPreferences.KEY_EDGE_SWIPE_DISTANCE, value)
                val minimumLongDistance = GestureControlPreferences.minimumLongDistanceDp(
                    shortInwardDistanceDp = settings.shortDistanceDp,
                    shortAlongEdgeDistanceDp = value,
                )
                if (settings.longDistanceDp < minimumLongDistance) {
                    putInt(GestureControlPreferences.KEY_LONG_DISTANCE, minimumLongDistance)
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            text = "Shared Long settings",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "These apply to inward, diagonal, and along-edge gestures on every handle.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Shared Long can be set as low as 12 dp above whichever Short distance is larger.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        SettingSlider(
            label = "Shared Long upgrade distance",
            valueLabel = "${settings.longDistanceDp} dp",
            value = settings.longDistanceDp,
            range = GestureControlPreferences.minimumLongDistanceDp(
                shortInwardDistanceDp = settings.shortDistanceDp,
                shortAlongEdgeDistanceDp = settings.edgeSwipeDistanceDp,
            )..GestureControlPreferences.MAX_LONG_DISTANCE_DP,
            increment = 4,
            manualEntryUnit = "dp",
            onPreviewValueChanged = {
                showGestureDistancePreview(
                    context,
                    GestureDistancePreviewType.SHARED_LONG,
                    it,
                )
            },
        ) { preferences.edit { putInt(GestureControlPreferences.KEY_LONG_DISTANCE, it) } }
        SettingSlider(
            label = "Shared Long confirmation time",
            valueLabel = if (settings.longConfirmationMillis == 0) {
                "0 ms · distance only"
            } else {
                "${settings.longConfirmationMillis} ms after crossing"
            },
            value = settings.longConfirmationMillis,
            range = GestureControlPreferences.MIN_LONG_CONFIRMATION_MILLIS..
                GestureControlPreferences.MAX_LONG_CONFIRMATION_MILLIS,
            increment = 25,
        ) { preferences.edit { putInt(GestureControlPreferences.KEY_LONG_CONFIRMATION, it) } }
        SettingSlider(
            label = "Return-to-edge cancel zone",
            valueLabel = "${settings.cancelDistanceDp} dp",
            value = settings.cancelDistanceDp,
            range = GestureControlPreferences.MIN_CANCEL_DISTANCE_DP..
                minOf(GestureControlPreferences.MAX_CANCEL_DISTANCE_DP, settings.shortDistanceDp - 8),
            increment = 2,
            manualEntryUnit = "dp",
            onPreviewValueChanged = {
                showGestureDistancePreview(
                    context,
                    GestureDistancePreviewType.RETURN_TO_EDGE,
                    it,
                )
            },
        ) { preferences.edit { putInt(GestureControlPreferences.KEY_CANCEL_DISTANCE, it) } }
        SettingSlider(
            label = "Haptic strength",
            valueLabel = if (settings.hapticStrengthPercent == 0) "Off" else "${settings.hapticStrengthPercent}%",
            value = settings.hapticStrengthPercent,
            range = 0..100,
            increment = 5,
        ) { preferences.edit { putInt(GestureControlPreferences.KEY_HAPTIC_STRENGTH, it) } }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            text = "Gesture diagnostics",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (settings.diagnosticsEnabled) "Testing diagnostics on" else "Testing diagnostics off",
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Brief failure chips plus the latest 20 handle-started attempts",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.diagnosticsEnabled,
                onCheckedChange = { enabled ->
                    preferences.edit {
                        putBoolean(GestureControlPreferences.KEY_DIAGNOSTICS_ENABLED, enabled)
                    }
                },
            )
        }
        OutlinedButton(onClick = onOpenDiagnostics) {
            Text(
                if (recentAttemptCount == 0) {
                    "View recent attempts"
                } else {
                    "View recent attempts ($recentAttemptCount)"
                },
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Direction arrow",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.searchAnchor("Direction arrow"),
                )
                Text(
                    "Show immediate visual feedback for the recognized direction",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.showDirectionArrow,
                onCheckedChange = {
                    preferences.edit {
                        putBoolean(GestureControlPreferences.KEY_SHOW_DIRECTION_ARROW, it)
                    }
                },
            )
        }

        if (settings.showDirectionArrow) {
            var feedbackStyleExpanded by remember { mutableStateOf(false) }
            Text(
                text = "Animation style",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp).searchAnchor("Animation style"),
            )
            Text(
                text = settings.feedbackStyle.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box {
                OutlinedButton(onClick = { feedbackStyleExpanded = true }) {
                    Text(settings.feedbackStyle.displayName)
                }
                SolidDropdownMenu(
                    expanded = feedbackStyleExpanded,
                    onDismissRequest = { feedbackStyleExpanded = false },
                ) {
                    FeedbackStyle.entries.forEach { style ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (style == settings.feedbackStyle) {
                                        "●  ${style.displayName}"
                                    } else {
                                        style.displayName
                                    },
                                )
                            },
                            onClick = {
                                preferences.edit {
                                    putString(
                                        GestureControlPreferences.KEY_FEEDBACK_STYLE,
                                        style.preferenceValue,
                                    )
                                }
                                feedbackStyleExpanded = false
                            },
                        )
                    }
                }
            }
            if (settings.feedbackStyle == FeedbackStyle.CURVED_LINE) {
                FeedbackGroupHeader(
                    title = "Inward and diagonal swipes",
                    appliesTo = "Everything here changes only swipes into the screen, straight or diagonal.",
                )
                LobeLookPicker(settings = settings, preferences = preferences)
                InwardFeelControls(feel = settings.curveFeel, preferences = preferences)
                FeedbackGroupHeader(
                    title = "Up and down swipes",
                    appliesTo = "Everything here changes only swipes along the edge.",
                )
                UpDownLookPicker(settings = settings, preferences = preferences)
                UpDownFeelControls(feel = settings.curveFeel, preferences = preferences)
                FeedbackGroupHeader(
                    title = "Motion",
                    appliesTo = "How springy and quick every swipe feels, in every direction.",
                )
                MotionFeelControls(feel = settings.curveFeel, preferences = preferences)
                HorizontalDivider(
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                )
            }
            Text(
                text = "Feedback colors",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp).searchAnchor("Feedback colors"),
            )
            Text(
                text = "The swipe arrow and its circle, on every swipe and handle. App takes the colour of " +
                    "the app you're in (your wallpaper's on the home screen). Panels have their own colour, " +
                    "set in Appearance.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FeedbackColorPicker(
                label = "Arrow",
                selected = settings.arrowColor,
            ) { color ->
                preferences.edit {
                    putString(
                        GestureControlPreferences.KEY_ARROW_COLOR,
                        color.preferenceValue,
                    )
                }
            }
            FeedbackColorPicker(
                label = "Outline",
                selected = settings.arrowCircleOutlineColor,
            ) { color ->
                preferences.edit {
                    putString(
                        GestureControlPreferences.KEY_ARROW_CIRCLE_OUTLINE_COLOR,
                        color.preferenceValue,
                    )
                }
            }
            FeedbackColorPicker(
                label = "Fill",
                selected = settings.arrowCircleFillColor,
            ) { color ->
                preferences.edit {
                    putString(
                        GestureControlPreferences.KEY_ARROW_CIRCLE_FILL_COLOR,
                        color.preferenceValue,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Gesture path",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.searchAnchor("Gesture path"),
                )
                Text(
                    "Draw the full finger trail for testing · off by default",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.showGesturePath,
                onCheckedChange = {
                    preferences.edit { putBoolean(GestureControlPreferences.KEY_SHOW_FEEDBACK, it) }
                },
            )
        }

        OutlinedButton(
            onClick = { GestureControlPreferences.resetTuning(preferences) },
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text("Restore gesture defaults")
        }
    }
}

internal fun angleSectorSummary(angleMap: GestureAngleMap): String =
    "edge up ${angleMap.ignoredUpDegrees.roundToInt()}° · " +
        "up ${angleMap.diagonalUpDegrees.roundToInt()}° · " +
        "straight ${angleMap.straightDegrees.roundToInt()}° · " +
        "down ${angleMap.diagonalDownDegrees.roundToInt()}° · " +
        "edge down ${angleMap.ignoredDownDegrees.roundToInt()}°"

@Composable
internal fun GestureAnglesScreen(
    title: String = "Gesture angles",
    initialAngleMap: GestureAngleMap,
    restoreAngleMap: GestureAngleMap = GestureAngleMap(),
    restoreLabel: String = "Restore default angles",
    // The side the fan is drawn from: a left handle's swipes go right, so its fan opens right.
    side: HandleSide = HandleSide.RIGHT,
    onCancel: () -> Unit,
    onApply: (GestureAngleMap) -> Unit,
) {
    var draft by remember(initialAngleMap) { mutableStateOf(initialAngleMap) }
    val currentDraft by rememberUpdatedState(draft)
    var activeBoundary by remember { mutableStateOf<Int?>(null) }
    val ignoredColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f)
    val diagonalUpColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.76f)
    val straightColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.82f)
    val diagonalDownColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.76f)
    val lineColor = MaterialTheme.colorScheme.primary
    val knobColor = MaterialTheme.colorScheme.tertiary
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        // The theme paints the background behind every screen.
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SettingsPageHeader(
                title = title,
                subtitle = "Drag the boundaries to set each direction",
                onBack = onCancel,
            )

            Button(
                onClick = { draft = restoreAngleMap },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(restoreLabel)
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp),
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(side) {
                                fun angleFor(position: Offset): Float = angleMapDegreesAt(
                                    position,
                                    angleMapCenter(size.width.toFloat(), size.height.toFloat(), side),
                                    side,
                                )
                                detectDragGestures(
                                    onDragStart = { position ->
                                        val angle = angleFor(position)
                                        val boundaries = currentDraft.boundaries()
                                        activeBoundary = boundaries.indices.minByOrNull { index ->
                                            kotlin.math.abs(boundaries[index] - angle)
                                        }
                                    },
                                    onDragEnd = { activeBoundary = null },
                                    onDragCancel = { activeBoundary = null },
                                ) { change, _ ->
                                    val index = activeBoundary ?: return@detectDragGestures
                                    change.consume()
                                    draft = currentDraft.withBoundary(index, angleFor(change.position))
                                }
                            },
                    ) {
                        val center = angleMapCenter(size.width, size.height, side)
                        val radius = min(size.height * 0.43f, size.width * 0.73f)
                        drawAngleSector(center, radius, -90f, draft.upperActiveLimitDegrees, ignoredColor, side)
                        drawAngleSector(
                            center,
                            radius,
                            draft.upperActiveLimitDegrees,
                            draft.upperStraightBoundaryDegrees,
                            diagonalUpColor,
                            side,
                        )
                        drawAngleSector(
                            center,
                            radius,
                            draft.upperStraightBoundaryDegrees,
                            draft.lowerStraightBoundaryDegrees,
                            straightColor,
                            side,
                        )
                        drawAngleSector(
                            center,
                            radius,
                            draft.lowerStraightBoundaryDegrees,
                            draft.lowerActiveLimitDegrees,
                            diagonalDownColor,
                            side,
                        )
                        drawAngleSector(center, radius, draft.lowerActiveLimitDegrees, 90f, ignoredColor, side)

                        val outline = Path().apply {
                            anglePoint(center, radius, -90f, side).also { moveTo(it.x, it.y) }
                            for (step in 1..72) {
                                val point = anglePoint(center, radius, -90f + step * 2.5f, side)
                                lineTo(point.x, point.y)
                            }
                        }
                        drawPath(outline, lineColor.copy(alpha = 0.72f), style = Stroke(2.dp.toPx()))
                        draft.boundaries().forEachIndexed { index, boundary ->
                            val point = anglePoint(center, radius, boundary, side)
                            drawLine(
                                color = lineColor.copy(alpha = 0.86f),
                                start = center,
                                end = point,
                                strokeWidth = 3.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                            drawCircle(
                                color = if (activeBoundary == index) lineColor else knobColor,
                                radius = if (activeBoundary == index) 14.dp.toPx() else 11.dp.toPx(),
                                center = point,
                            )
                        }
                        val inwardEnd = anglePoint(center, radius * 0.43f, 0f, side)
                        drawLine(
                            color = onSurfaceColor.copy(alpha = 0.72f),
                            start = center,
                            end = inwardEnd,
                            strokeWidth = 4.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawCircle(lineColor, radius = 5.dp.toPx(), center = center)
                    }

                    AngleMapLabel(
                        text = "Edge swipe up · ${draft.ignoredUpDegrees.roundToInt()}°",
                        modifier = Modifier
                            .align(BiasAlignment(if (side == HandleSide.LEFT) -1f else 1f, -1f))
                            .padding(top = 12.dp, start = 12.dp, end = 12.dp),
                    )
                    AngleMapLabel(
                        text = "Diagonal up · ${draft.diagonalUpDegrees.roundToInt()}°",
                        modifier = Modifier
                            .align(BiasAlignment(if (side == HandleSide.LEFT) 1f else -1f, -1f))
                            .padding(top = 72.dp, start = 14.dp, end = 14.dp),
                    )
                    AngleMapLabel(
                        text = "Straight / Back · ${draft.straightDegrees.roundToInt()}°",
                        modifier = Modifier
                            .align(BiasAlignment(if (side == HandleSide.LEFT) 1f else -1f, 0f))
                            .padding(start = 14.dp, end = 14.dp),
                    )
                    AngleMapLabel(
                        text = "Diagonal down · ${draft.diagonalDownDegrees.roundToInt()}°",
                        modifier = Modifier
                            .align(BiasAlignment(if (side == HandleSide.LEFT) 1f else -1f, 1f))
                            .padding(bottom = 72.dp, start = 14.dp, end = 14.dp),
                    )
                    AngleMapLabel(
                        text = "Edge swipe down · ${draft.ignoredDownDegrees.roundToInt()}°",
                        modifier = Modifier
                            .align(BiasAlignment(if (side == HandleSide.LEFT) -1f else 1f, 1f))
                            .padding(bottom = 12.dp, start = 12.dp, end = 12.dp),
                    )
                }
            }

            SettingsCard(
                title = "Fine tune boundaries",
                subtitle = "One-degree controls for precise testing",
                collapsible = true,
                initiallyExpanded = false,
            ) {
                AngleBoundarySlider(
                    label = "Up gesture limit",
                    value = draft.upperActiveLimitDegrees.roundToInt(),
                    range = -90..(draft.upperStraightBoundaryDegrees - 8f).roundToInt(),
                ) { draft = draft.withBoundary(0, it.toFloat()) }
                AngleBoundarySlider(
                    label = "Diagonal up / straight",
                    value = draft.upperStraightBoundaryDegrees.roundToInt(),
                    range = (draft.upperActiveLimitDegrees + 8f).roundToInt()..-4,
                ) { draft = draft.withBoundary(1, it.toFloat()) }
                AngleBoundarySlider(
                    label = "Straight / diagonal down",
                    value = draft.lowerStraightBoundaryDegrees.roundToInt(),
                    range = 4..(draft.lowerActiveLimitDegrees - 8f).roundToInt(),
                ) { draft = draft.withBoundary(2, it.toFloat()) }
                AngleBoundarySlider(
                    label = "Down gesture limit",
                    value = draft.lowerActiveLimitDegrees.roundToInt(),
                    range = (draft.lowerStraightBoundaryDegrees + 8f).roundToInt()..90,
                ) { draft = draft.withBoundary(3, it.toFloat()) }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                    Text("Cancel")
                }
                Button(onClick = { onApply(draft) }, modifier = Modifier.weight(1f)) {
                    Text("Apply")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
internal fun AngleMapLabel(
    text: String,
    modifier: Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
        )
    }
}

@Composable
internal fun AngleBoundarySlider(
    label: String,
    value: Int,
    range: IntRange,
    onValueChanged: (Int) -> Unit,
) {
    SettingSlider(
        label = label,
        valueLabel = if (value > 0) "+$value°" else "$value°",
        value = value,
        range = range,
        increment = 1,
        onValueChanged = onValueChanged,
    )
}

internal fun GestureAngleMap.boundaries(): List<Float> = listOf(
    upperActiveLimitDegrees,
    upperStraightBoundaryDegrees,
    lowerStraightBoundaryDegrees,
    lowerActiveLimitDegrees,
)

internal fun GestureAngleMap.withBoundary(index: Int, rawValue: Float): GestureAngleMap = when (index) {
    0 -> copy(
        upperActiveLimitDegrees = rawValue.coerceIn(
            -90f,
            upperStraightBoundaryDegrees - GestureAngleMap.MIN_ACTIVE_SECTOR_DEGREES,
        ),
    )
    1 -> copy(
        upperStraightBoundaryDegrees = rawValue.coerceIn(
            upperActiveLimitDegrees + GestureAngleMap.MIN_ACTIVE_SECTOR_DEGREES,
            -4f,
        ),
    )
    2 -> copy(
        lowerStraightBoundaryDegrees = rawValue.coerceIn(
            4f,
            lowerActiveLimitDegrees - GestureAngleMap.MIN_ACTIVE_SECTOR_DEGREES,
        ),
    )
    3 -> copy(
        lowerActiveLimitDegrees = rawValue.coerceIn(
            lowerStraightBoundaryDegrees + GestureAngleMap.MIN_ACTIVE_SECTOR_DEGREES,
            90f,
        ),
    )
    else -> this
}

internal fun DrawScope.drawAngleSector(
    center: Offset,
    radius: Float,
    startDegrees: Float,
    endDegrees: Float,
    color: Color,
    side: HandleSide = HandleSide.RIGHT,
) {
    val sector = Path().apply {
        moveTo(center.x, center.y)
        val first = anglePoint(center, radius, startDegrees, side)
        lineTo(first.x, first.y)
        val steps = ((endDegrees - startDegrees).coerceAtLeast(1f) / 2f).roundToInt()
            .coerceAtLeast(1)
        for (step in 1..steps) {
            val angle = startDegrees + (endDegrees - startDegrees) * step / steps
            val point = anglePoint(center, radius, angle, side)
            lineTo(point.x, point.y)
        }
        close()
    }
    drawPath(sector, color)
}

// The angle picture is drawn from the handle's own edge: the pivot sits by that edge and
// 0° points into the screen, so a left handle's fan opens to the right. Up is always up.
internal fun angleMapCenter(width: Float, height: Float, side: HandleSide): Offset =
    Offset(width * if (side == HandleSide.LEFT) 0.12f else 0.88f, height * 0.5f)

internal fun angleMapDegreesAt(position: Offset, center: Offset, side: HandleSide): Float {
    val inward = if (side == HandleSide.LEFT) position.x - center.x else center.x - position.x
    return Math.toDegrees(
        atan2((position.y - center.y).toDouble(), inward.toDouble()),
    ).toFloat().coerceIn(-90f, 90f)
}

internal fun anglePoint(
    center: Offset,
    radius: Float,
    angleDegrees: Float,
    side: HandleSide = HandleSide.RIGHT,
): Offset {
    val radians = Math.toRadians(angleDegrees.toDouble())
    val inwardSign = if (side == HandleSide.LEFT) 1f else -1f
    return Offset(
        x = center.x + inwardSign * cos(radians).toFloat() * radius,
        y = center.y + sin(radians).toFloat() * radius,
    )
}

@Composable
internal fun GestureDiagnosticsScreen(
    diagnosticsEnabled: Boolean,
    attempts: List<GestureAttemptRecord>,
    onBack: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onClear: () -> Unit,
) {
    val timeFormatter = remember { SimpleDateFormat("h:mm:ss a", Locale.getDefault()) }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        // The theme paints the background behind every screen.
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = 18.dp,
                vertical = 14.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SettingsPageHeader(
                    title = "Gesture diagnostics",
                    subtitle = "Recent swipes, measured live",
                    onBack = onBack,
                )
            }
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Capture handle attempts", fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (diagnosticsEnabled) "Enabled for this testing build" else "Disabled",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = diagnosticsEnabled,
                                onCheckedChange = onEnabledChange,
                            )
                        }
                        Text(
                            "No new row after a swipe means the touch never reached a handle — try a wider handle.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Recent attempts",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Newest first · ${attempts.size} of ${GestureDiagnosticsStore.MAX_ATTEMPTS}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (attempts.isNotEmpty()) {
                        TextButton(onClick = onClear) { Text("Clear") }
                    }
                }
            }
            if (attempts.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                    ) {
                        Text(
                            "No captured attempts yet. Swipe from either right-side handle, then return here.",
                            modifier = Modifier.padding(18.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(attempts) { attempt ->
                    DiagnosticAttemptCard(
                        attempt = attempt,
                        formattedTime = timeFormatter.format(Date(attempt.timestampMillis)),
                    )
                }
            }
        }
    }
}

@Composable
internal fun DiagnosticAttemptCard(
    attempt: GestureAttemptRecord,
    formattedTime: String,
) {
    val accent = when (attempt.outcome) {
        GestureAttemptOutcome.SUCCESS -> Color(0xFF21A76A)
        GestureAttemptOutcome.PRACTICE -> MaterialTheme.colorScheme.primary
        GestureAttemptOutcome.NO_ACTION -> MaterialTheme.colorScheme.tertiary
        GestureAttemptOutcome.REJECTED,
        GestureAttemptOutcome.ACTION_FAILED,
        -> MaterialTheme.colorScheme.error
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 5.dp)
                    .size(10.dp)
                    .background(accent, CircleShape),
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        attempt.headline(),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        formattedTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    attempt.detail(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    attempt.handleId.shortName,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** A heading for one group of feedback settings, saying which swipes it changes. */
@Composable
internal fun FeedbackGroupHeader(title: String, appliesTo: String) {
    HorizontalDivider(
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    )
    Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.searchAnchor(title),
    )
    Text(
        text = appliesTo,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Size, Head start and Flick pop: they shape only the inward and diagonal lobe. */
@Composable
internal fun InwardFeelControls(feel: CurveFeel, preferences: SharedPreferences) {
    fun save(next: CurveFeel) = GestureControlPreferences.saveCurveFeel(preferences, next.normalized())
    Box(Modifier.searchAnchor("Lobe size"))
    SettingSlider(
        label = "Lobe size",
        valueLabel = "${feel.sizePercent}%",
        value = feel.sizePercent,
        range = CurveFeel.MIN_SIZE..CurveFeel.MAX_SIZE,
        increment = 5,
        manualEntryUnit = "%",
        hint = "How big the inward and diagonal lobe grows",
        onValueChanged = { save(feel.copy(sizePercent = it)) },
    )
    Box(Modifier.searchAnchor("Head start"))
    SettingSlider(
        label = "Head start",
        valueLabel = when {
            feel.headStartPercent == 0 -> "Off"
            else -> "${feel.headStartPercent}%"
        },
        value = feel.headStartPercent,
        range = 0..CurveFeel.MAX_HEAD_START,
        increment = 10,
        manualEntryUnit = "%",
        hint = "Blooms it out past your fingertip as a swipe begins, so your thumb doesn't hide it. Off grows it with your finger",
        onValueChanged = { save(feel.copy(headStartPercent = it)) },
    )
    Box(Modifier.searchAnchor("Flick pop"))
    SettingSlider(
        label = "Flick pop",
        valueLabel = when {
            feel.flickPopPercent == 0 -> "Off"
            feel.flickPopPercent < 70 -> "Subtle"
            feel.flickPopPercent <= 110 -> "Normal"
            else -> "Extra"
        },
        value = feel.flickPopPercent,
        range = 0..CurveFeel.MAX_FLICK_POP,
        increment = 10,
        hint = "How much a quick swipe plumps it compared with a slow drag. Off keeps one shape",
        onValueChanged = { save(feel.copy(flickPopPercent = it)) },
    )
}

/** Band thickness: only the up/down band. */
@Composable
internal fun UpDownFeelControls(feel: CurveFeel, preferences: SharedPreferences) {
    fun save(next: CurveFeel) = GestureControlPreferences.saveCurveFeel(preferences, next.normalized())
    Box(Modifier.searchAnchor("Up/down band thickness"))
    SettingSlider(
        label = "Thickness",
        valueLabel = "${feel.edgeBandWidthDp} dp",
        value = feel.edgeBandWidthDp,
        range = CurveFeel.MIN_EDGE_BAND_WIDTH_DP..CurveFeel.MAX_EDGE_BAND_WIDTH_DP,
        increment = 2,
        manualEntryUnit = "dp",
        hint = "How thick every up/down look is. Some are drawn a little thicker than the Glow band",
        onValueChanged = { save(feel.copy(edgeBandWidthDp = it)) },
    )
}

/** Bounce and Speed: the springs behind every swipe, inward, diagonal, up and down. */
@Composable
internal fun MotionFeelControls(feel: CurveFeel, preferences: SharedPreferences) {
    fun save(next: CurveFeel) = GestureControlPreferences.saveCurveFeel(preferences, next.normalized())
    Box(Modifier.searchAnchor("Curve feel"))
    val presetRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(presetRow.state),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CurveFeel.Preset.entries.forEach { preset ->
            val selected = feel.bouncePercent == preset.feel.bouncePercent &&
                feel.speedPercent == preset.feel.speedPercent &&
                feel.flickPopPercent == preset.feel.flickPopPercent
            ChoiceRowItem(presetRow, selected) {
                FilterChip(
                    selected = selected,
                    onClick = {
                        save(
                            preset.feel.copy(
                                sizePercent = feel.sizePercent,
                                edgeBandWidthDp = feel.edgeBandWidthDp,
                                headStartPercent = feel.headStartPercent,
                            ),
                        )
                    },
                    label = { Text(preset.displayName) },
                )
            }
        }
    }
    Text(
        text = "Presets set Bounce and Speed, and Flick pop above. Try them on your handles right here: they respond while this page is open.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SettingSlider(
        label = "Bounce",
        valueLabel = when {
            feel.bouncePercent < 30 -> "Smooth"
            feel.bouncePercent < 70 -> "Balanced"
            else -> "Bouncy"
        },
        value = feel.bouncePercent,
        range = 0..100,
        increment = 5,
        hint = "How much every shape overshoots and settles. Low is smooth, high is bouncy",
        onValueChanged = { save(feel.copy(bouncePercent = it)) },
    )
    SettingSlider(
        label = "Speed",
        valueLabel = when {
            feel.speedPercent < 30 -> "Floaty"
            feel.speedPercent < 70 -> "Natural"
            else -> "Snappy"
        },
        value = feel.speedPercent,
        range = 0..100,
        increment = 5,
        hint = "How quickly shapes follow your thumb and sink back. Low floats, high snaps",
        onValueChanged = { save(feel.copy(speedPercent = it)) },
    )
    if (feel != CurveFeel()) {
        TextButton(onClick = { GestureControlPreferences.resetCurveFeel(preferences) }) {
            Text("Restore default feel")
        }
    }
}
