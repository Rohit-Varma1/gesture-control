package com.rohitvarma.gesturecontrol

/** A current application window, never a package remembered from before sleep. */
internal data class UnlockAppWindow(
    val packageName: String?, val layer: Int, val defaultDisplay: Boolean,
    val pictureInPicture: Boolean, val widthFraction: Float, val heightFraction: Float,
)

internal fun UnlockAppWindow.isUnlockSurface(): Boolean =
    defaultDisplay && !pictureInPicture && widthFraction >= 0.8f && heightFraction >= 0.65f

/** Ignore small floating windows and other displays; Home behind an app is not the destination. */
internal fun unlockDestination(windows: List<UnlockAppWindow>): String? = windows
    .filter { it.isUnlockSurface() }
    .maxByOrNull { it.layer }?.packageName

internal fun unlockDestinationBlocks(destination: String?, home: String?, own: String): Boolean =
    destination != null && destination != home && destination != own && destination != "com.android.systemui"
