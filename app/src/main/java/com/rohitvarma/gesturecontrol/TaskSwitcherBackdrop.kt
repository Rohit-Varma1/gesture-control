package com.rohitvarma.gesturecontrol

internal enum class TaskSwitcherBackdrop {
    SYSTEM_BLUR,
    SNAPSHOT_BLUR,
    DIM,
}

internal fun usesTaskSwitcherRenderEffectSnapshot(
    manufacturer: String,
    brand: String,
): Boolean = sequenceOf(manufacturer, brand).any {
    it.equals("samsung", ignoreCase = true)
}

internal fun prefersTaskSwitcherSnapshotBackground(
    manufacturer: String,
    brand: String,
): Boolean = usesTaskSwitcherRenderEffectSnapshot(manufacturer, brand) ||
    isOplusFamilyDevice(manufacturer, brand)

internal fun taskSwitcherBackdrop(
    sdkInt: Int,
    systemBlurEnabled: Boolean,
    hasStatusBarSnapshot: Boolean,
    hasBackgroundSnapshot: Boolean,
    preferSnapshot: Boolean,
): TaskSwitcherBackdrop {
    // Both cross-window blur and Compose's in-window blur require Android 12.
    if (sdkInt < 31) return TaskSwitcherBackdrop.DIM
    val canUseSystemBlur = systemBlurEnabled &&
        // Preserve the Android 17 status-bar geometry guard.
        (sdkInt < 37 || hasStatusBarSnapshot)
    return when {
        hasBackgroundSnapshot && (preferSnapshot || !canUseSystemBlur) ->
            TaskSwitcherBackdrop.SNAPSHOT_BLUR
        canUseSystemBlur -> TaskSwitcherBackdrop.SYSTEM_BLUR
        else -> TaskSwitcherBackdrop.DIM
    }
}

internal data class TaskSwitcherAppearance(val blurPercent: Int, val darknessPercent: Int)

internal fun taskSwitcherAppearance(
    settings: GestureControlSettings,
    manufacturer: String,
    brand: String,
): TaskSwitcherAppearance {
    val oplus = isOplusFamilyDevice(manufacturer, brand)
    return TaskSwitcherAppearance(
        blurPercent = (settings.visualRecentsBlurPercent ?: if (oplus) 25 else 50).coerceIn(0, 100),
        darknessPercent = (settings.visualRecentsDarknessPercent ?: if (oplus) 8 else 24).coerceIn(0, 100),
    )
}
