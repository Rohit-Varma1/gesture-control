package com.rohitvarma.gesturecontrol

/**
 * Height of the uncovered top strip, or null when these parents cannot cover this display.
 * Samsung's Fold also has a wide inner display and can give the lobe the full height. OPPO
 * retains its portrait-only, below-95% rule. Neither path stretches an old-sized parent.
 */
internal fun homeLockFadeStripHeight(
    displayWidth: Int, displayHeight: Int,
    bodyLeft: Int, bodyTop: Int, bodyWidth: Int, bodyHeight: Int,
    samsung: Boolean,
): Int? {
    if (displayWidth <= 0 || displayHeight <= 0 || bodyLeft != 0 || bodyWidth != displayWidth ||
        bodyTop !in 0..(displayHeight / 8) || bodyHeight <= 0 ||
        bodyHeight != displayHeight - bodyTop) return null
    if (!samsung && (displayHeight <= displayWidth || bodyTop == 0 ||
            bodyHeight >= (displayHeight * .95).toInt())) return null
    return bodyTop
}
