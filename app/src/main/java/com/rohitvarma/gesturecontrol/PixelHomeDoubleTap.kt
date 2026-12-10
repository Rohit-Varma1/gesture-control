package com.rohitvarma.gesturecontrol

/** Pixel needs first-touch evidence, but not the OEM early cover or urgent lock callback. */
internal fun pixelHomeTapContextSupported(manufacturer: String, brand: String, sdk: Int): Boolean =
    sdk >= 33 && isGooglePixelDevice(manufacturer, brand)

/** This permits a query, never a lock. SystemUI can remain in history long after fingerprint wake. */
internal fun pixelHomeTapQueryLikely(foreground: String?, home: String?, interactive: Boolean): Boolean =
    interactive && (foreground == null || foreground == home || foreground == "com.android.systemui")

internal enum class PixelHomeTapDecision { HOME, ORIGINAL, REJECT }

internal fun pixelHomeTapDecision(enabled: Boolean, callbackAgeMillis: Long, firstDown: Int): PixelHomeTapDecision =
    when {
        callbackAgeMillis !in 0L..1_000L -> PixelHomeTapDecision.REJECT
        !enabled -> PixelHomeTapDecision.ORIGINAL // Apps-too may turn off while empty-Home lock stays on.
        firstDown == HomeTapContext.HOME -> PixelHomeTapDecision.HOME
        firstDown == HomeTapContext.OTHER_APP || firstDown == HomeTapContext.BLOCKED -> PixelHomeTapDecision.REJECT
        else -> PixelHomeTapDecision.ORIGINAL
    }

/** Ignore merely listed overlays: Pixel lists its closed NotificationShade at full-screen size. */
internal fun pixelHomeWindowRejection(
    hasWindows: Boolean, focusedType: Int?, keyboard: Boolean, requireFocus: Boolean,
): String? = when {
    !hasWindows -> "window list unknown"
    focusedType != null && focusedType != 1 -> "system window focused" // TYPE_APPLICATION
    keyboard -> "keyboard is showing"
    requireFocus && focusedType == null -> "focused window unknown"
    else -> null
}

/** Failed/absent window information is not positive evidence of an unsafe start. */
internal fun pixelHomeStartContext(rejection: String?): Int = when (rejection) {
    null -> HomeTapContext.HOME
    "system window focused", "keyboard is showing", "feature disabled or service replaced",
    "a Gesture Control panel is open", "screen off", "keyguard showing" -> HomeTapContext.BLOCKED
    else -> HomeTapContext.UNKNOWN
}
