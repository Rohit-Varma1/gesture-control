package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingerPillStyleTest {
    @Test
    fun startsOnSlideAndReadsWhatWasStored() {
        assertEquals(RingerPillStyle.SLIDE, RingerPillStyle.fromPreference(null))
        assertEquals(RingerPillStyle.SLIDE, RingerPillStyle.fromPreference("gone"))
        RingerPillStyle.entries.forEach { assertEquals(it, RingerPillStyle.fromPreference(it.storageValue)) }
    }

    @Test
    fun noQuickControlsSetupKeepsIt() {
        // Rohit, 2026-11-26: switching looks put back each setup's own style, so Knob "keeps turning off".
        assertFalse(QuickControlSetups.isLookKey(RingerPillStyle.KEY))
    }

    @Test
    fun aLookCanHaveItsOwn() {
        assertTrue(QuickControlSetups.isLookKey(RingerPillStyle.KEY_HERE))
        assertEquals(null, RingerPillStyle.hereFromPreference(null))
        assertEquals(null, RingerPillStyle.hereFromPreference("gone"))
        RingerPillStyle.entries.forEach { assertEquals(it, RingerPillStyle.hereFromPreference(it.storageValue)) }
    }
}
