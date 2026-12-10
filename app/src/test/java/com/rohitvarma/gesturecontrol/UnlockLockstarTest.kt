package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockLockstarTest {
    private val lockstar = UnlockLook.entries.filter { it.lockstar }

    @Test
    fun lockStarsTwelveComeLastInItsOrder() {
        assertEquals(
            listOf("Slide", "Expand", "Spread", "Wave", "Warp", "Ripple", "Mosaic", "Fade", "Wiper", "Paint", "Glitch", "Swirl", "Wave 2", "Fluted", "Iris"),
            lockstar.map { it.displayName },
        )
        assertEquals(lockstar, UnlockLook.entries.takeLast(15))
        assertTrue(UnlockLook.entries.filter { !it.lockstar }.none { it.choices.isNotEmpty() })
    }

    @Test
    fun everyCurveStartsOnTheLockScreenAndEndsOnHome() {
        UnlockChoices.CURVE.options.forEach { (curve, _) ->
            assertEquals(curve, 0f, UnlockLockstarMotion.progress(0f, curve), 1e-4f)
            assertEquals(curve, 1f, UnlockLockstarMotion.progress(UnlockLockstarMotion.DURATION, curve), 1e-4f)
            assertEquals(curve, 1f, UnlockLockstarMotion.progress(UnlockLockstarMotion.DURATION - 0.05f, curve), 1e-4f)
        }
        // Bouncer arrives early, falls back and never passes Home
        assertEquals(1f, UnlockLockstarMotion.progress(0.75f / 2.75f, "bouncer"), 1e-3f)
        assertTrue(UnlockLockstarMotion.progress(0.75f * 1.5f / 2.75f, "bouncer") < 0.8f)
        for (i in 0..80) assertTrue(UnlockLockstarMotion.progress(i / 100f, "bouncer") <= 1f + 1e-4f)
        assertEquals(1f, UnlockLockstarMotion.liveFade(0.7f), 0f)
        assertEquals(0f, UnlockLockstarMotion.liveFade(UnlockLockstarMotion.DURATION), 0f)
    }

    @Test
    fun paintFillsItsStripsOneAfterAnother() {
        assertEquals(0f, UnlockLockstarMotion.painted(0, 4, 0f), 0f)
        assertEquals(1f, UnlockLockstarMotion.painted(0, 4, 0.25f), 1e-5f)
        assertEquals(0f, UnlockLockstarMotion.painted(1, 4, 0.25f), 1e-5f)
        assertEquals(0.5f, UnlockLockstarMotion.painted(1, 4, 0.375f), 1e-5f)
        for (band in 0 until 4) assertEquals(1f, UnlockLockstarMotion.painted(band, 4, 1f), 0f)
    }

    @Test
    fun everyLookHasACurveAndEachChoiceItsOwnKeyAndAValidDefault() {
        lockstar.forEach { look ->
            assertEquals(look.name, UnlockChoices.CURVE, look.choices.last())
            assertEquals(look.name, look.choices.size, look.choices.map { UnlockSettings.choiceKey(look, it) }.toSet().size)
            look.choices.forEach { choice -> assertTrue(choice.options.any { it.first == choice.default }) }
            assertEquals(look.name, 100, UnlockSettings.strengthDefault(look))
            assertEquals(look.name, UnlockLockstarMotion.DURATION, look.seconds, 0f)
        }
        assertEquals(0xFF000000.toInt(), UnlockChoices.colourOf(null))
    }

    @Test
    fun flutedAndIrisHaveTheirOwnChoicesDefaultsAndDepthDial() {
        assertEquals(listOf("direction", "angle", "curve"), UnlockLook.LS_FLUTED.choices.map { it.key })
        assertEquals("up", UnlockLook.LS_FLUTED.choices[0].default)
        assertEquals("vertical", UnlockLook.LS_FLUTED.choices[1].default)
        assertEquals("Depth", UnlockLook.LS_FLUTED.strengthLabel?.first)

        assertEquals(listOf("origin", "blades", "curve"), UnlockLook.LS_IRIS.choices.map { it.key })
        assertEquals("thumb", UnlockLook.LS_IRIS.choices[0].default)
        assertEquals("6", UnlockLook.LS_IRIS.choices[1].default)
        assertEquals("Depth", UnlockLook.LS_IRIS.strengthLabel?.first)

        assertTrue(UnlockLockstar.FLUTED_SOURCE.contains("half4 main(float2 xy)"))
        assertTrue(UnlockLockstar.IRIS_SOURCE.contains("half4 main(float2 xy)"))
    }
}
