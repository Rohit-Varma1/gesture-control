package com.rohitvarma.gesturecontrol

/** Never offer historical images, pending writes, or files created by another application. */
internal data class ScreenshotDeleteTarget(
    val id: Long,
    val addedSeconds: Long,
    val pending: Boolean,
    val owner: String?,
    val relativePath: String?,
) {
    fun eligible(afterId: Long, sessionStartMillis: Long): Boolean =
        id > afterId && !pending && owner == "com.android.systemui" &&
            relativePath in setOf("Pictures/Screenshots/", "DCIM/Screenshots/") &&
            addedSeconds >= (sessionStartMillis - 1_000L) / 1_000L
}
