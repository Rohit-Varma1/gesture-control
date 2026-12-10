package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class ScreenshotCardForegroundTest {
    private val own = "com.rohitvarma.gesturecontrol"
    private val chrome = "com.android.chrome"
    private val home = "com.android.launcher"
    private fun ignored(pkg: String?, time: Long) =
        screenshotForegroundIgnoreReason(pkg, time, 1000L, chrome, own)

    @Test fun recordedOppoEventCannotDismissCard() {
        // Delivered 197 ms after creation, but created 505 ms before delivery.
        assertEquals("non_app", ignored("android", 692L))
    }

    @Test fun staleOrdinaryAppEventCannotDismissNewCard() {
        assertEquals("stale", ignored(home, 999L))
        assertNull(ignored(home, 1000L))
        assertNull(ignored(home, 1001L))
    }

    @Test fun freshSystemAndOwnWindowsAreNotAppSwitches() {
        for (pkg in listOf(null, "", "android", "com.android.systemui", own)) {
            assertEquals("non_app", ignored(pkg, 1200L))
        }
    }

    @Test fun realAppAndHomeSwitchStillDismiss() {
        assertNull(ignored(home, 1200L))
        assertNull(ignored("com.android.settings", 1200L))
        assertNull(ignored("com.oplus.screenshot", 1200L))
    }

    @Test fun sourceAppAndMissingTimestampsRetainPriorSemantics() {
        assertEquals("source_app", ignored(chrome, 1200L))
        assertEquals("source_app", ignored(chrome, 0L))
        assertNull(ignored(home, 0L))
    }

    @Test fun matchingCaptureRootWinsOverStaleLauncher() {
        val source = screenshotSourcePackage(chrome to 132, 132, home, own)
        assertEquals(chrome, source)
        assertEquals("source_app", screenshotForegroundIgnoreReason(chrome, 1200, 1000, source, own))
    }

    @Test fun missingOrWrongRootFallsBackWithoutInventingAnApp() {
        assertEquals(home, screenshotSourcePackage(chrome to 133, 132, home, own))
        assertEquals(home, screenshotSourcePackage(null, 132, home, own))
        assertEquals(home, screenshotSourcePackage(null to 132, 132, home, own))
        assertEquals(home, screenshotSourcePackage("android" to 132, 132, home, own))
        assertNull(screenshotSourcePackage(null, null, "android", own))
        assertNull(screenshotSourcePackage(null, null, "com.android.systemui", own))
        assertNull(screenshotSourcePackage(null, null, null, own))
    }
}
