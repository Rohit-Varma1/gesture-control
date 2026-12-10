package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class HomeLockFadeGeometryTest {
    @Test fun `early cover is limited to OPPO and Samsung on supported Android`() {
        for (sdk in listOf(33, 36, 37)) {
            assertTrue(homeDoubleTapFastLockSupported("OPPO", "other", sdk))
            assertTrue(homeDoubleTapFastLockSupported("other", "oppo", sdk))
            assertTrue(homeDoubleTapFastLockSupported("SAMSUNG", "other", sdk))
            assertTrue(homeDoubleTapFastLockSupported("other", "Samsung", sdk))
            for (brand in listOf("Google", "OnePlus", "realme", "OPlus", "unknown")) {
                assertFalse(homeDoubleTapFastLockSupported(brand, brand, sdk))
            }
        }
        assertFalse(homeDoubleTapFastLockSupported("samsung", "samsung", 32))
        assertFalse(homeDoubleTapFastLockSupported("OPPO", "OPPO", 32))
    }

    @Test fun `measured Fold cover lobe has a top strip`() {
        // Cover display 1248x1972, lobe requested 1248x1868 in build468's real window dump.
        assertEquals(104, homeLockFadeStripHeight(1248, 1972, 0, 104, 1248, 1868, true))
    }

    @Test fun `wide inner and rotated inner displays accept either complete height or a top inset`() {
        // These are geometry cases, not proof of the actual inner window's measured inset.
        for ((width, height) in listOf(2448 to 1848, 1848 to 2448)) {
            assertEquals(0, homeLockFadeStripHeight(width, height, 0, 0, width, height, true))
            assertEquals(104, homeLockFadeStripHeight(width, height, 0, 104, width, height - 104, true))
        }
    }

    @Test fun `an old cover surface cannot prepare against the inner display`() {
        assertNull(homeLockFadeStripHeight(2448, 1848, 0, 104, 1248, 1868, true))
        assertNull(homeLockFadeStripHeight(1248, 1972, 0, 104, 2448, 1744, true))
    }

    @Test fun `gaps side insets and out of bounds parents are refused`() {
        assertNull(homeLockFadeStripHeight(1248, 1972, 1, 104, 1248, 1868, true))
        assertNull(homeLockFadeStripHeight(1248, 1972, 0, 104, 1247, 1868, true))
        assertNull(homeLockFadeStripHeight(1248, 1972, 0, 104, 1248, 1867, true))
        assertNull(homeLockFadeStripHeight(1248, 1972, 0, 104, 1248, 1869, true))
        assertNull(homeLockFadeStripHeight(1248, 1972, 0, -1, 1248, 1973, true))
        assertNull(homeLockFadeStripHeight(1248, 1972, 0, 500, 1248, 1472, true))
        assertNull(homeLockFadeStripHeight(0, 0, 0, 0, 0, 0, true))
    }

    @Test fun `OPPO keeps its portrait and strictly below 95 percent limits`() {
        assertEquals(120, homeLockFadeStripHeight(1260, 2376, 0, 120, 1260, 2256, false))
        assertEquals(101, homeLockFadeStripHeight(1000, 2000, 0, 101, 1000, 1899, false))
        assertNull(homeLockFadeStripHeight(1000, 2000, 0, 100, 1000, 1900, false))
        assertNull(homeLockFadeStripHeight(1000, 2000, 0, 0, 1000, 2000, false))
        assertNull(homeLockFadeStripHeight(2448, 1848, 0, 104, 2448, 1744, false))
    }
}
