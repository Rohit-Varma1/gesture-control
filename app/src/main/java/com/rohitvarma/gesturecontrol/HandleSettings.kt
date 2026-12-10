package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

@Composable
internal fun HandleBehaviorCard(
    enabled: Boolean,
    fitToKeyboard: Boolean,
    keyboardEdgeSwipeEnabled: Boolean,
    passThroughTaps: Boolean,
    edgeKeyTick: Boolean,
    edgeKeyPressAtTouch: Boolean,
    keyboardBackOverride: Boolean,
    keepHandlesWhileTyping: Boolean,
    keyboardGapDp: Int,
    topHandleKeyboardReachDp: Int,
    masterEnabled: Boolean,
    status: String,
    onEnabledChange: (Boolean) -> Unit,
    onFitToKeyboardChange: (Boolean) -> Unit,
    onKeyboardEdgeSwipeChange: (Boolean) -> Unit,
    onPassThroughTapsChange: (Boolean) -> Unit,
    onEdgeKeyTickChange: (Boolean) -> Unit,
    onEdgeKeyPressAtTouchChange: (Boolean) -> Unit,
    onKeyboardBackOverrideChange: (Boolean) -> Unit,
    onKeepHandlesWhileTypingChange: (Boolean) -> Unit,
    onKeyboardGapChange: (Int) -> Unit,
    onTopHandleKeyboardReachChange: (Int) -> Unit,
) {
    SettingsCard(
        title = "Handle behavior",
        subtitle = "Tap-through, keyboard behavior, and Shiiki edge capture",
        collapsible = true,
        initiallyExpanded = false,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onPassThroughTapsChange(!passThroughTaps) }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Pass ordinary taps through",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.searchAnchor("Pass ordinary taps through"),
                )
                Text(
                    "Taps reach whatever is under a handle; swipes stay gestures",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = passThroughTaps,
                onCheckedChange = onPassThroughTapsChange,
            )
        }
        if (passThroughTaps) {
            KeyboardSwitchRow(
                title = "Edge keys press at touch",
                subtitle = "New · A touch on a handle over the keyboard presses the key under it at " +
                    "once, so it buzzes, shows its bubble and types on lift like any other key. " +
                    "A swipe cancels the key. Needs Shiiki",
                checked = edgeKeyPressAtTouch,
                locked = false,
                onChange = onEdgeKeyPressAtTouchChange,
            )
            KeyboardSwitchRow(
                title = "Key tick on edge keys",
                subtitle = "Vibrate the moment you touch a handle over the keyboard when the key " +
                    "is only tapped after you lift (Edge keys press at touch off, or no Shiiki)",
                checked = edgeKeyTick,
                locked = false,
                onChange = onEdgeKeyTickChange,
            )
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
        KeyboardSwitchRow(
            title = "Keep handles in place while typing",
            subtitle = "New · Handles never move for the keyboard. Swipe in on the top part of the " +
                "bottom handle to close the keyboard; the rest of it keeps its gestures",
            checked = keepHandlesWhileTyping,
            locked = false,
            onChange = onKeepHandlesWhileTypingChange,
        )
        if (keepHandlesWhileTyping) {
            SettingSlider(
                label = "Close-keyboard zone",
                valueLabel = "$keyboardGapDp dp",
                value = keyboardGapDp,
                range = GestureControlPreferences.MIN_KEYBOARD_GAP_DP..GestureControlPreferences.MAX_KEYBOARD_GAP_DP,
                increment = 4,
                manualEntryUnit = "dp",
                onValueChanged = onKeyboardGapChange,
            )
            SettingSlider(
                label = "Top handle over keyboard",
                valueLabel = if (topHandleKeyboardReachDp >= GestureControlPreferences.MAX_TOP_HANDLE_KEYBOARD_REACH_DP) {
                    "Full"
                } else {
                    "$topHandleKeyboardReachDp dp"
                },
                value = topHandleKeyboardReachDp,
                range = 0..GestureControlPreferences.MAX_TOP_HANDLE_KEYBOARD_REACH_DP,
                increment = 4,
                manualEntryUnit = "dp",
                hint = "0 frees the edge keys under it (1, Q, 0, P) for real taps",
                onValueChanged = onTopHandleKeyboardReachChange,
            )
            Text(
                "The options below are off while this is on. Your choices come back when you turn it off.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
        KeyboardSwitchRow(
            title = "Fit to keyboard",
            subtitle = "Lift handles above the keyboard while typing",
            checked = fitToKeyboard,
            locked = keepHandlesWhileTyping,
            onChange = onFitToKeyboardChange,
        )
        if (fitToKeyboard) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
            KeyboardSwitchRow(
                title = "Keyboard edge swipe (prototype)",
                subtitle = "Swipe in from the edge beside the keyboard to hide it · Android 14+, Shiiki",
                checked = keyboardEdgeSwipeEnabled,
                locked = keepHandlesWhileTyping,
                onChange = onKeyboardEdgeSwipeChange,
            )
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
        KeyboardSwitchRow(
            title = "Lowest handle hides keyboard",
            subtitle = "Short straight swipe on the lowest handle goes Back while typing",
            checked = keyboardBackOverride,
            locked = keepHandlesWhileTyping,
            onChange = onKeyboardBackOverrideChange,
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onEnabledChange(!enabled) }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Full-length side edges",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.searchAnchor("Full-length side edges"),
                )
                Text(
                    text = if (enabled) {
                        "Replaces Android's edge Back — assign Back to a gesture"
                    } else {
                        "Android keeps its edge Back; handles get a smaller zone"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onEnabledChange,
            )
        }
        Text(
            text = status,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled && masterEnabled) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
internal fun HandleDetailScreen(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
    handleId: HandleId,
    onBack: () -> Unit,
    onOpenAngles: (HandleId) -> Unit,
) {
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
                title = handleId.displayName,
                subtitle = "${handleActionCountSummary(settings, handleId)} · " +
                    "${settings.handle(handleId).touchWidthDp} dp touch area",
                onBack = onBack,
                leading = {
                    Box(
                        Modifier
                            .size(34.dp)
                            .background(Color(settings.handle(handleId).handleColor.argb), CircleShape),
                    )
                },
            )

            GestureMapCard(
                settings = settings,
                preferences = preferences,
                handleId = handleId,
            )

            HandleSettingsCard(
                settings = settings,
                preferences = preferences,
                handleId = handleId,
                onOpenAngles = onOpenAngles,
            )

            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * Practice mode, switched from the chip on the home page: while on and the app is open, handles
 * show their touch areas and detect and vibrate but don't run their actions. It starts off on
 * every fresh launch and lasts while the app stays open.
 */
internal object PracticeMode {
    var on by mutableStateOf(false)

    fun set(context: Context, enabled: Boolean) {
        on = enabled
        setTouchAreaPreviewsVisible(context, enabled)
    }
}

internal fun setTouchAreaPreviewsVisible(
    context: Context,
    visible: Boolean,
    previewProfilePackageName: String? = TouchAreaPreviewState.previewProfilePackageName,
) {
    TouchAreaPreviewState.showEnabledHandles = visible
    TouchAreaPreviewState.practiceModeActive = visible
    if (visible) {
        TouchAreaPreviewState.previewProfilePackageName = previewProfilePackageName
    }
    context.sendBroadcast(
        Intent(GestureOverlayService.ACTION_QUICK_CONTROL_COMMAND)
            .setPackage(context.packageName)
            .putExtra(
                GestureOverlayService.EXTRA_TOUCH_AREA_PROFILE_PACKAGE,
                previewProfilePackageName,
            )
            .putExtra(
                GestureOverlayService.EXTRA_QUICK_CONTROL_COMMAND,
                if (visible) {
                    GestureOverlayService.COMMAND_SHOW_TOUCH_AREAS
                } else {
                    GestureOverlayService.COMMAND_HIDE_TOUCH_AREAS
                },
            ),
    )
}

internal fun showGestureDistancePreview(
    context: Context,
    type: GestureDistancePreviewType,
    valueDp: Int,
) {
    context.sendBroadcast(
        Intent(GestureOverlayService.ACTION_QUICK_CONTROL_COMMAND)
            .setPackage(context.packageName)
            .putExtra(
                GestureOverlayService.EXTRA_QUICK_CONTROL_COMMAND,
                GestureOverlayService.COMMAND_SHOW_GESTURE_DISTANCE_PREVIEW,
            )
            .putExtra(GestureOverlayService.EXTRA_GESTURE_DISTANCE_PREVIEW_TYPE, type.name)
            .putExtra(GestureOverlayService.EXTRA_GESTURE_DISTANCE_PREVIEW_DP, valueDp),
    )
}

@Composable
internal fun HandleAvailabilityCard(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
    onOpenHandle: (HandleId) -> Unit,
) {
    val enabledHandles = settings.enabledHandleIds()
    val disabledHandles = HandleId.entries.filterNot(enabledHandles::contains)
    var showAddHandle by remember { mutableStateOf(false) }

    if (showAddHandle) {
        SolidAlertDialog(
            onDismissRequest = { showAddHandle = false },
            title = { Text("Add handle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    disabledHandles.forEach { handleId ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    preferences.edit {
                                        putBoolean(
                                            GestureControlPreferences.handleEnabledKey(handleId),
                                            true,
                                        )
                                    }
                                    showAddHandle = false
                                },
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                                Text(handleId.displayName, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (handleId.side == HandleSide.RIGHT) {
                                        "Add to the right edge"
                                    } else {
                                        "Add to the left edge"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddHandle = false }) { Text("Close") }
            },
        )
    }

    HubGroup(
        buildList {
            enabledHandles.forEach { handleId ->
                add {
                    val handle = settings.handle(handleId)
                    HubSwitchRow(
                        icon = Icons.Rounded.TouchApp,
                        accent = Color(handle.handleColor.argb),
                        title = handleId.displayName,
                        summary = handleActionCountSummary(settings, handleId),
                        checked = true,
                        onCheckedChange = { enabled ->
                            preferences.edit {
                                putBoolean(GestureControlPreferences.handleEnabledKey(handleId), enabled)
                            }
                        },
                        onClick = { onOpenHandle(handleId) },
                        leading = { HandleSwatch(Color(handle.handleColor.argb)) },
                    )
                }
            }
            if (disabledHandles.isNotEmpty()) {
                add {
                    HubNavRow(
                        icon = Icons.Rounded.Add,
                        accent = HubAccent.Sky,
                        title = "Add handle",
                        summary = if (enabledHandles.isEmpty()) {
                            "Add a handle to start using edge gestures"
                        } else {
                            "${disabledHandles.size} more available"
                        },
                        onClick = { showAddHandle = true },
                    )
                }
            }
        },
    )
}

@Composable
internal fun HandleSwatch(color: Color) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(color.copy(alpha = 0.2f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 7.dp, height = 24.dp)
                .background(color, RoundedCornerShape(4.dp)),
        )
    }
}

internal fun handleActionCountSummary(settings: GestureControlSettings, handleId: HandleId): String {
    val count = EdgeGesture.entries.count {
        settings.bindingFor(handleId, it).action != GestureAction.NONE
    }
    return if (count == 0) "No gestures assigned" else "$count ${if (count == 1) "gesture" else "gestures"} assigned"
}

@Composable
internal fun GestureMapCard(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
    handleId: HandleId,
) {
    val context = LocalContext.current
    val launchableApps = remember(context) { loadLaunchableApps(context) }
    var appPickerGesture by remember(handleId) { mutableStateOf<EdgeGesture?>(null) }

    appPickerGesture?.let { gesture ->
        AppPickerDialog(
            apps = launchableApps,
            onDismiss = { appPickerGesture = null },
            onSelected = { app ->
                GestureControlPreferences.saveBinding(
                    preferences,
                    handleId,
                    gesture,
                    GestureBinding(
                        action = GestureAction.LAUNCH_APP,
                        appPackageName = app.packageName,
                    ),
                )
                appPickerGesture = null
            },
        )
    }

    SettingsCard(
        title = "Gesture actions",
        subtitle = "Ten actions · Short and Long inward or along the edge",
    ) {
        EdgeGesture.entries.forEachIndexed { index, gesture ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (gesture == EdgeGesture.EDGE_UP) {
                Text(
                    text = "Along edge",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                )
                Text(
                    text = "Move vertically inside this handle; continue farther and hold for Long",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            val binding = settings.bindingFor(handleId, gesture)
            val selectedApp = launchableApps.firstOrNull {
                it.packageName == binding.appPackageName
            }
            var expanded by remember(handleId, gesture) { mutableStateOf(false) }
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = true }
                        .padding(vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = gesture.symbol(handleId.side),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.width(44.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(gesture.displayName, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (binding.action == GestureAction.LAUNCH_APP) {
                                selectedApp?.label ?: "Choose an app"
                            } else {
                                binding.action.displayName
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = "Change ›",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SolidDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                ) {
                    GestureAction.entries.forEach { action ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(action.displayName, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = action.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            onClick = {
                                expanded = false
                                if (action == GestureAction.LAUNCH_APP) {
                                    appPickerGesture = gesture
                                } else {
                                    GestureControlPreferences.saveBinding(
                                        preferences,
                                        handleId,
                                        gesture,
                                        GestureBinding(action),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
        OutlinedButton(
            onClick = { GestureControlPreferences.resetActions(preferences, handleId) },
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text("Restore action defaults")
        }
    }
}

internal fun HandleId.settingsSubtitle(enabled: Boolean): String {
    val location = when {
        side == HandleSide.RIGHT && slot == 0 -> "Upper-right · original Handle 1 settings"
        side == HandleSide.RIGHT -> "Lower-right · kept clear of Right handle 1"
        side == HandleSide.LEFT && slot == 0 -> "Upper-left · mirrored inward gestures"
        else -> "Lower-left · kept clear of Left handle 1"
    }
    return "$location · ${if (enabled) "enabled" else "disabled"}"
}

internal fun EdgeGesture.symbol(side: HandleSide): String = when (side) {
    HandleSide.RIGHT -> when (this) {
        EdgeGesture.SHORT_STRAIGHT -> "←"
        EdgeGesture.SHORT_DIAGONAL_UP -> "↖"
        EdgeGesture.SHORT_DIAGONAL_DOWN -> "↙"
        EdgeGesture.LONG_STRAIGHT -> "⇠"
        EdgeGesture.LONG_DIAGONAL_UP -> "⇖"
        EdgeGesture.LONG_DIAGONAL_DOWN -> "⇙"
        EdgeGesture.EDGE_UP -> "↑"
        EdgeGesture.EDGE_DOWN -> "↓"
        EdgeGesture.LONG_EDGE_UP -> "⇡"
        EdgeGesture.LONG_EDGE_DOWN -> "⇣"
    }
    HandleSide.LEFT -> when (this) {
        EdgeGesture.SHORT_STRAIGHT -> "→"
        EdgeGesture.SHORT_DIAGONAL_UP -> "↗"
        EdgeGesture.SHORT_DIAGONAL_DOWN -> "↘"
        EdgeGesture.LONG_STRAIGHT -> "⇢"
        EdgeGesture.LONG_DIAGONAL_UP -> "⇗"
        EdgeGesture.LONG_DIAGONAL_DOWN -> "⇘"
        EdgeGesture.EDGE_UP -> "↑"
        EdgeGesture.EDGE_DOWN -> "↓"
        EdgeGesture.LONG_EDGE_UP -> "⇡"
        EdgeGesture.LONG_EDGE_DOWN -> "⇣"
    }
}

@Composable
internal fun HandleSettingsCard(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
    handleId: HandleId,
    onOpenAngles: (HandleId) -> Unit,
) {
    val handle = settings.handle(handleId)
    val hasAngleOverride = settings.hasGestureAngleOverride(handleId)
    SettingsCard(
        title = "Touch area and handle",
        subtitle = "${handle.touchWidthDp} dp wide · ${handle.handleHeightDp} dp long",
    ) {
        SettingSlider(
            label = "Touch width",
            valueLabel = "${handle.touchWidthDp} dp",
            value = handle.touchWidthDp,
            range = GestureControlPreferences.MIN_TOUCH_WIDTH_DP..
                GestureControlPreferences.MAX_TOUCH_WIDTH_DP,
            increment = 2,
            manualEntryUnit = "dp",
        ) { value ->
            preferences.edit {
                putInt(
                    GestureControlPreferences.handleKey(
                        handleId,
                        GestureControlPreferences.KEY_TOUCH_WIDTH,
                    ),
                    value,
                )
                if (handle.visibleWidthDp > value) {
                    putInt(
                        GestureControlPreferences.handleKey(
                            handleId,
                            GestureControlPreferences.KEY_VISIBLE_WIDTH,
                        ),
                        value,
                    )
                }
            }
        }
        SettingSlider(
            label = "Handle length",
            valueLabel = "${handle.handleHeightDp} dp",
            value = handle.handleHeightDp,
            range = GestureControlPreferences.MIN_HANDLE_HEIGHT_DP..
                GestureControlPreferences.MAX_HANDLE_HEIGHT_DP,
            increment = 20,
            manualEntryUnit = "dp",
        ) { value ->
            preferences.edit {
                putInt(
                    GestureControlPreferences.handleKey(
                        handleId,
                        GestureControlPreferences.KEY_HANDLE_HEIGHT,
                    ),
                    value,
                )
            }
        }
        SettingSlider(
            label = "Vertical position",
            valueLabel = "${handle.verticalPositionPercent}% from top",
            value = handle.verticalPositionPercent,
            range = 0..100,
            increment = 1,
        ) { value ->
            preferences.edit {
                putInt(
                    GestureControlPreferences.handleKey(
                        handleId,
                        GestureControlPreferences.KEY_VERTICAL_POSITION,
                    ),
                    value,
                )
            }
        }
        SettingSlider(
            label = "Visible thickness",
            valueLabel = "${handle.visibleWidthDp} dp",
            value = handle.visibleWidthDp,
            range = GestureControlPreferences.MIN_VISIBLE_WIDTH_DP..
                minOf(GestureControlPreferences.MAX_VISIBLE_WIDTH_DP, handle.touchWidthDp),
            increment = 1,
            manualEntryUnit = "dp",
        ) { value ->
            preferences.edit {
                putInt(
                    GestureControlPreferences.handleKey(
                        handleId,
                        GestureControlPreferences.KEY_VISIBLE_WIDTH,
                    ),
                    value,
                )
            }
        }
        SettingSlider(
            label = "Edge inset",
            valueLabel = if (handle.edgeInsetDp == 0) "Flush to edge" else "${handle.edgeInsetDp} dp",
            value = handle.edgeInsetDp,
            range = GestureControlPreferences.MIN_EDGE_INSET_DP..
                GestureControlPreferences.MAX_EDGE_INSET_DP,
            increment = 1,
            manualEntryUnit = "dp",
        ) { value ->
            preferences.edit {
                putInt(
                    GestureControlPreferences.handleKey(
                        handleId,
                        GestureControlPreferences.KEY_EDGE_INSET,
                    ),
                    value,
                )
            }
        }
        SettingSlider(
            label = "Handle opacity",
            valueLabel = if (handle.opacityPercent == 0) "Invisible" else "${handle.opacityPercent}%",
            value = handle.opacityPercent,
            range = GestureControlPreferences.MIN_OPACITY_PERCENT..
                GestureControlPreferences.MAX_OPACITY_PERCENT,
            increment = 5,
        ) { value ->
            preferences.edit {
                putInt(
                    GestureControlPreferences.handleKey(
                        handleId,
                        GestureControlPreferences.KEY_OPACITY,
                    ),
                    value,
                )
            }
        }

        Text(
            text = "Handle color",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 6.dp).searchAnchor("Handle color"),
        )
        val colorRow = rememberChoiceRowScroll()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(colorRow.state),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HandleColor.entries.forEach { color ->
                ChoiceRowItem(colorRow, chosen = handle.handleColor == color) {
                    ColorChoice(
                        color = color,
                        selected = handle.handleColor == color,
                    ) {
                        preferences.edit {
                            putString(
                                GestureControlPreferences.handleKey(
                                    handleId,
                                    GestureControlPreferences.KEY_HANDLE_COLOR,
                                ),
                                color.preferenceValue,
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Override gesture angles",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.searchAnchor("Override gesture angles"),
                )
                Text(
                    if (hasAngleOverride) {
                        "Custom angle zones apply only to ${handleId.shortName}"
                    } else {
                        "Uses the global gesture-angle settings"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = hasAngleOverride,
                onCheckedChange = { enabled ->
                    GestureControlPreferences.setHandleGestureAngleOverrideEnabled(
                        preferences = preferences,
                        handleId = handleId,
                        enabled = enabled,
                        fallbackAngleMap = settings.gestureAngleMap,
                    )
                },
            )
        }
        if (hasAngleOverride) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenAngles(handleId) },
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.58f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Custom gesture angles", fontWeight = FontWeight.SemiBold)
                        Text(
                            angleSectorSummary(settings.angleMapFor(handleId)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "Edit  ›",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        OutlinedButton(
            onClick = { GestureControlPreferences.resetHandle(preferences, handleId) },
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text("Restore ${handleId.shortName} defaults")
        }
    }
}

/**
 * One keyboard option. A [locked] row (while "Keep handles in place while typing" replaces it) is
 * greyed out and can't be changed; its saved value is kept for later.
 */
@Composable
private fun KeyboardSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    locked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (locked) 0.38f else 1f)
            .clickable(enabled = !locked) { onChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.searchAnchor(title),
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = !locked,
        )
    }
}
