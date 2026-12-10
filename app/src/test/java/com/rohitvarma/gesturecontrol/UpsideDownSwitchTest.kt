package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpsideDownSwitchTest {
    @Test
    fun turningUpsideDownOnTurnsAutoRotateOnAndOffPutsItBackOnlyIfItTurnedItOn() {
        // On, with auto-rotate off: auto-rotate comes on. Already on: left as it is.
        assertEquals(true, UpsideDownSwitch.rotationTarget(on = true, rotating = false, turnedOn = false))
        assertEquals(null, UpsideDownSwitch.rotationTarget(on = true, rotating = true, turnedOn = false))
        // Off: auto-rotate goes back off only when upside down had turned it on.
        assertEquals(false, UpsideDownSwitch.rotationTarget(on = false, rotating = true, turnedOn = true))
        assertEquals(null, UpsideDownSwitch.rotationTarget(on = false, rotating = true, turnedOn = false))
        assertEquals(null, UpsideDownSwitch.rotationTarget(on = false, rotating = false, turnedOn = true))
    }

    @Test
    fun upsideDownIsAQuickControlThatNewAndOldSetupsSee() {
        val item = QuickControlItem.UPSIDE_DOWN
        assertEquals(item, QuickControlItem.entries.first { it.preferenceValue == "upside_down" })
        // Someone who chose modules before it existed sees it once.
        assertTrue(item in QuickControlItem.fromPreferences(setOf("wifi"), known = setOf("wifi")))
        assertTrue(item in QuickControlItem.smallItemOrderFromPreference("wifi,rotation"))
        // Its memory of turning auto-rotate on describes this phone and never travels in a backup.
        assertTrue(UpsideDownSwitch.KEY_TURNED_AUTO_ROTATE_ON in SettingsBackup.deviceLocalKeys)
    }
}
