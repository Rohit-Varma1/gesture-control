package com.rohitvarma.gesturecontrol

/** A late launch from the icon may be put back only during this same sleeping lock. */
internal fun homeRestoreFollowUpReason(
    requestedAt: Long, now: Long, lastTouchAt: Long, lastWakeAt: Long, alive: Boolean,
    locked: Boolean, interactive: Boolean, expectedPackage: String?, current: TopTask?,
): String? = when {
    !alive -> "service stopped"
    now - requestedAt !in 0L..1_800L -> "lock expired"
    lastTouchAt > requestedAt -> "new touch"
    lastWakeAt > requestedAt -> "phone woke"
    !locked -> "unlocked"
    interactive -> "screen awake"
    expectedPackage.isNullOrBlank() -> "original app unknown"
    current == null -> "top task unknown"
    current.home -> "Home already on top"
    current.packageName != expectedPackage -> "different app"
    else -> null
}
