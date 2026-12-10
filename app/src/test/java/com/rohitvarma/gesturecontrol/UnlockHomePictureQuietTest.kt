package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class UnlockHomePictureQuietTest {
    @Test fun cleanStartupDoesNotRequireAnEarlierUnlock() {
        assertTrue(UnlockHomePictureQuiet().ready(0))
    }

    @Test fun deletingPreviewWaitsForItsLastFrameAndThenRecovers() {
        val quiet = UnlockHomePictureQuiet()
        quiet.observeObstruction(1000)
        assertFalse(quiet.ready(1000))
        assertFalse(quiet.ready(1299))
        assertTrue(quiet.ready(1300))
        assertTrue(quiet.ready(10_000))
    }

    @Test fun secondPreviewRestartsQuietPeriod() {
        val quiet = UnlockHomePictureQuiet()
        quiet.observeObstruction(1000)
        quiet.observeObstruction(1250)
        assertFalse(quiet.ready(1300))
        assertTrue(quiet.ready(1550))
    }

}
