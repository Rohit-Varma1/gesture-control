package com.rohitvarma.gesturecontrol

/** Only the screenshot card uses this filter; other panels retain their foreground tracking. */
internal fun screenshotAppPackage(packageName: String?, ownPackage: String): Boolean =
    !packageName.isNullOrBlank() && packageName != ownPackage &&
        packageName != "android" && packageName != "com.android.systemui"

internal fun screenshotForegroundIgnoreReason(
    packageName: String?, eventTime: Long, shownAt: Long, sourcePackage: String?, ownPackage: String,
): String? = when {
    !screenshotAppPackage(packageName, ownPackage) -> "non_app"
    eventTime > 0L && eventTime < shownAt -> "stale"
    packageName == sourcePackage -> "source_app"
    else -> null // A missing timestamp preserves genuine app-switch dismissal.
}

internal fun screenshotSourcePackage(
    observedRoot: Pair<String?, Int>?, captureWindowId: Int?, cachedPackage: String?, ownPackage: String,
): String? = observedRoot?.takeIf {
    it.second == captureWindowId && screenshotAppPackage(it.first, ownPackage)
}?.first ?: cachedPackage?.takeIf { screenshotAppPackage(it, ownPackage) }
