package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class UnlockDestinationTest {
    private val home = "launcher"
    private fun app(pkg: String?, layer: Int = 1) = UnlockAppWindow(pkg, layer, true, false, 1f, 1f)
    @Test fun photosAlreadyAboveHomeBlocks() {
        val destination = unlockDestination(listOf(app(home), app("photos", 2)))
        assertTrue(unlockDestinationBlocks(destination, home, "ours"))
    }
    @Test fun homeAfterCameraWinsWithoutOldHistory() {
        assertFalse(unlockDestinationBlocks(unlockDestination(listOf(app("camera"), app(home, 2))), home, "ours"))
    }
    @Test fun earlySystemUiAndMissingWindowsDoNotSuppressHomeUnlock() {
        for (pkg in listOf(null, "com.android.systemui", home, "ours"))
            assertFalse(unlockDestinationBlocks(pkg, home, "ours"))
        assertNull(unlockDestination(emptyList()))
    }
    @Test fun appAndNotificationDestinationBlock() {
        for (pkg in listOf("camera", "photos", "mail")) assertTrue(unlockDestinationBlocks(pkg, home, "ours"))
    }
    @Test fun smallPipAndOtherDisplayDoNotHideHome() {
        for (window in listOf(app("other", 2).copy(widthFraction = .4f), app("other", 2).copy(heightFraction = .3f),
            app("other", 2).copy(pictureInPicture = true), app("other", 2).copy(defaultDisplay = false)))
            assertEquals(home, unlockDestination(listOf(app(home), window)))
    }
    @Test fun unreadableTopWindowDoesNotBorrowHomeBelow() {
        assertNull(unlockDestination(listOf(app(home), app(null, 2))))
    }
}
