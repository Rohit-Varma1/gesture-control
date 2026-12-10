package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class ScreenshotDeleteTargetTest {
    private val current = ScreenshotDeleteTarget(201, 1_000, false,
        "com.android.systemui", "Pictures/Screenshots/")

    @Test fun acceptsNewSavedSystemScreenshotOnly() {
        assertTrue(current.eligible(200, 1_000_500))
        assertFalse(current.copy(pending = true).eligible(200, 1_000_500))
        assertFalse(current.copy(owner = "another.app").eligible(200, 1_000_500))
        assertFalse(current.copy(relativePath = "DCIM/Camera/").eligible(200, 1_000_500))
    }

    @Test fun neverReoffersConsumedOrPreexistingCapture() {
        assertFalse(current.eligible(201, 1_000_500))
        assertFalse(current.copy(id = 199).eligible(200, 1_000_500))
        assertFalse(current.copy(addedSeconds = 990).eligible(200, 1_000_500))
    }

    @Test fun newCaptureCanReplacePreviousWithoutReusingOldTarget() {
        assertFalse(current.eligible(201, 1_000_500))
        assertTrue(current.copy(id = 202).eligible(201, 1_000_500))
    }
}
