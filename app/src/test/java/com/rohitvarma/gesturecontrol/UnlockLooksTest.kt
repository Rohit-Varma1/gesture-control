package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockLooksTest {
    @Test
    fun anUnknownOrMissingLookIsOff() {
        assertEquals(UnlockLook.OFF, UnlockLook.fromPreference(null))
        assertEquals(UnlockLook.OFF, UnlockLook.fromPreference("nope"))
        UnlockLook.entries.forEach { assertEquals(it, UnlockLook.fromPreference(it.storageValue)) }
    }

    @Test
    fun theUnlockSettingsTravelWithDockSetups() {
        // Setups carry every dock_ key, so the unlock look and its dials go with them.
        assertTrue(UnlockSettings.KEY_LOOK.startsWith(DockBackgroundPreferences.KEY_PREFIX))
        UnlockLook.entries.forEach {
            assertTrue(UnlockSettings.strengthKey(it).startsWith(DockBackgroundPreferences.KEY_PREFIX))
            assertTrue(UnlockSettings.speedKey(it).startsWith(DockBackgroundPreferences.KEY_PREFIX))
        }
    }

    @Test
    fun everyLookHasAProgramWithAMain() {
        UnlockLook.entries.filter { it != UnlockLook.OFF }.forEach {
            assertTrue(it.name, unlockSource(it).contains("half4 main(float2 p)"))
        }
        // Burst, Shatter, Homecoming and Whiplash are drawn without a simulation.
        assertEquals(
            listOf(UnlockLook.BURST, UnlockLook.SHATTER, UnlockLook.HOMECOMING, UnlockLook.WHIPLASH, UnlockLook.SKYLINE, UnlockLook.ORBIT, UnlockLook.LENS, UnlockLook.LANDING, UnlockLook.RELEASE, UnlockLook.MELTDOWN, UnlockLook.TURN, UnlockLook.MURMURATION, UnlockLook.LAGOON, UnlockLook.HELIX, UnlockLook.CREST),
            UnlockLook.entries.filter { it != UnlockLook.OFF && !it.simulated && !it.lockstar },
        )
        // These need a picture of Home: they play only over the whole screen.
        assertEquals(listOf(UnlockLook.SHATTER, UnlockLook.HOMECOMING, UnlockLook.WHIPLASH, UnlockLook.SKYLINE, UnlockLook.ORBIT, UnlockLook.LENS, UnlockLook.LANDING, UnlockLook.RELEASE, UnlockLook.MELTDOWN, UnlockLook.TURN, UnlockLook.MURMURATION, UnlockLook.LAGOON, UnlockLook.HELIX, UnlockLook.CREST), UnlockLook.entries.filter { it.screenOnly && !it.lockstar })
        assertEquals(listOf(UnlockLook.SHATTER, UnlockLook.HOMECOMING, UnlockLook.SKYLINE, UnlockLook.LANDING, UnlockLook.RELEASE, UnlockLook.MELTDOWN, UnlockLook.TURN, UnlockLook.MURMURATION, UnlockLook.LAGOON, UnlockLook.HELIX, UnlockLook.CREST), UnlockLook.entries.filter { it.drawnOnCanvas && !it.lockstar })
        assertEquals(listOf(UnlockLook.SKYLINE, UnlockLook.LANDING, UnlockLook.MURMURATION, UnlockLook.LAGOON, UnlockLook.HELIX, UnlockLook.CREST), UnlockLook.entries.filter { it.standsOnIcons })
    }

    @Test
    fun aStoredVortexPlaysImpact() {
        // Vortex was removed (Rohit, 2026-11-10); a phone that had it plays Impact.
        assertEquals(UnlockLook.IMPACT, UnlockLook.fromPreference("vortex"))
        assertTrue(UnlockLook.entries.none { it.storageValue == "vortex" })
    }

    @Test
    fun strengthStartsAtThirtyFivePercent() {
        // He set Impact to 35% and found full strength too strong.
        UnlockLook.entries.filter { it != UnlockLook.OFF && !it.lockstar }.forEach { assertEquals(it.name, 35, UnlockSettings.strengthDefault(it)) }
    }

    @Test
    fun everyWallpaperLookHasAWholeScreenProgram() {
        UnlockLook.entries.filter { it != UnlockLook.OFF && !it.screenOnly }.forEach {
            val source = unlockScreenSource(it)
            assertTrue(it.name, source.contains("half4 main(float2 p)"))
            // the status bar is left live
            assertTrue(it.name, source.contains("uTopCut"))
        }
    }

    @Test
    fun theDockComesInAndTheLiquidFadesOnlyAtTheEnd() {
        assertEquals(0f, unlockDockShare(0f), 0.0001f)
        assertEquals(1f, unlockDockShare(UNLOCK_END), 0.0001f)
        assertEquals(1f, unlockFade(0f), 0.0001f)
        assertEquals(1f, unlockFade(UNLOCK_END - UNLOCK_FADE), 0.0001f)
        assertEquals(0f, unlockFade(UNLOCK_END), 0.0001f)
    }
}
