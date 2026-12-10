package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EdgeKeyPointTest {
    // Gboard's keys on the Pixel 11 Pro (read from its Accessibility nodes, 2026-11-01).
    private val keys = listOf(
        KeyBounds(5, 1511, 112, 1651), // 1
        KeyBounds(861, 1511, 968, 1651), // 9
        KeyBounds(968, 1511, 1075, 1651), // 0
        KeyBounds(5, 1651, 112, 1800), // q
        KeyBounds(968, 1651, 1075, 1800), // p
        KeyBounds(5, 1800, 165, 1950), // a
        KeyBounds(807, 1800, 914, 1950), // k
        KeyBounds(914, 1800, 1075, 1950), // l
        KeyBounds(914, 1950, 1075, 2100), // Delete
    )

    @Test
    fun rightHandlePressesTheSameKeyBesideIt() {
        val point = edgeKeyPressPoint(1040f, 1569f, keys, handleFrom = 991f, handleTo = 1080f, minStrip = 8f)
        // 0 runs 968 to 1075; beside the handle is 968 to 991.
        assertEquals(979.5f, point!!.at.x, 0.01f)
        assertEquals(1569f, point.at.y, 0.01f)
    }

    @Test
    fun leftHandlePressesTheSameKeyBesideIt() {
        val point = edgeKeyPressPoint(30f, 1711f, keys, handleFrom = 0f, handleTo = 74f, minStrip = 8f)
        // q runs 5 to 112; beside the handle is 74 to 112.
        assertEquals(93f, point!!.at.x, 0.01f)
    }

    @Test
    fun theScreensLastPixelsBelongToTheEdgeKey() {
        val point = edgeKeyPressPoint(1078f, 1600f, keys, handleFrom = 991f, handleTo = 1080f, minStrip = 8f)
        assertEquals(979.5f, point!!.at.x, 0.01f)
    }

    @Test
    fun aWideKeyIsPressedInTheMiddleOfItsPartBesideTheHandle() {
        val l = edgeKeyPressPoint(1050f, 1850f, keys, handleFrom = 991f, handleTo = 1080f, minStrip = 8f)
        assertEquals(952.5f, l!!.at.x, 0.01f)
        val delete = edgeKeyPressPoint(1050f, 2000f, keys, handleFrom = 991f, handleTo = 1080f, minStrip = 8f)
        assertEquals(952.5f, delete!!.at.x, 0.01f)
    }

    @Test
    fun onlyKeysThatCanRelayTheKeyboardAreReadAgainAfter() {
        assertEquals(false, KeyBounds(0, 0, 1, 1, "0").mayChangeLayout)
        assertEquals(false, KeyBounds(0, 0, 1, 1, "Delete").mayChangeLayout)
        assertEquals(false, KeyBounds(0, 0, 1, 1, "Shift").mayChangeLayout)
        assertEquals(true, KeyBounds(0, 0, 1, 1, "Symbol keyboard").mayChangeLayout)
        assertEquals(true, KeyBounds(0, 0, 1, 1, null).mayChangeLayout)
    }

    @Test
    fun aKeyHiddenUnderAWideHandleIsNotPressedElsewhere() {
        // A handle wider than the 0 key: the point beside it would be 9.
        assertNull(edgeKeyPressPoint(1040f, 1569f, keys, handleFrom = 960f, handleTo = 1080f, minStrip = 8f))
        // Less than the minimum beside it.
        assertNull(edgeKeyPressPoint(1040f, 1569f, keys, handleFrom = 974f, handleTo = 1080f, minStrip = 8f))
    }

    @Test
    fun aTouchOnNoKeyPressesNothing() {
        // Between the header row and the keys.
        assertNull(edgeKeyPressPoint(1040f, 1500f, keys, handleFrom = 991f, handleTo = 1080f, minStrip = 8f))
        assertNull(edgeKeyPressPoint(1040f, 1569f, emptyList(), handleFrom = 991f, handleTo = 1080f, minStrip = 8f))
    }

    @Test
    fun theNearestKeyMustBeClose() {
        val sparse = listOf(KeyBounds(5, 1366, 115, 1490), KeyBounds(965, 1366, 1075, 1490))
        // 40 px past the last key of a sparse row is too far.
        assertNull(edgeKeyPressPoint(160f, 1400f, sparse, handleFrom = 0f, handleTo = 74f, minStrip = 3f))
    }
}
