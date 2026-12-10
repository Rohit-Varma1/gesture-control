package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskSwitcherBackdropTest {
    @Test
    fun pixelUsesTheRetainedSnapshotOnlyWhileSystemBlurIsDisabled() {
        val modes = listOf(true, false, true).map { enabled ->
            taskSwitcherBackdrop(
                sdkInt = 37,
                systemBlurEnabled = enabled,
                hasStatusBarSnapshot = true,
                hasBackgroundSnapshot = true,
                preferSnapshot = prefersTaskSwitcherSnapshotBackground("Google", "google"),
            )
        }

        assertEquals(
            listOf(
                TaskSwitcherBackdrop.SYSTEM_BLUR,
                TaskSwitcherBackdrop.SNAPSHOT_BLUR,
                TaskSwitcherBackdrop.SYSTEM_BLUR,
            ),
            modes,
        )
    }

    @Test
    fun samsungKeepsItsExistingSnapshotBackgroundInEitherPowerMode() {
        for (enabled in listOf(true, false)) {
            assertEquals(
                TaskSwitcherBackdrop.SNAPSHOT_BLUR,
                taskSwitcherBackdrop(
                    sdkInt = 36,
                    systemBlurEnabled = enabled,
                    hasStatusBarSnapshot = true,
                    hasBackgroundSnapshot = true,
                    preferSnapshot = prefersTaskSwitcherSnapshotBackground("samsung", "samsung"),
                ),
            )
        }
    }

    @Test
    fun oplusUsesOpaqueSnapshotEvenWhenSystemClaimsBlurIsEnabled() {
        for (brand in listOf("OPPO", "OnePlus", "realme", "OPlus")) {
            for (enabled in listOf(true, false)) {
                assertEquals(
                    TaskSwitcherBackdrop.SNAPSHOT_BLUR,
                    taskSwitcherBackdrop(
                        sdkInt = 36,
                        systemBlurEnabled = enabled,
                        hasStatusBarSnapshot = false,
                        hasBackgroundSnapshot = true,
                        preferSnapshot = prefersTaskSwitcherSnapshotBackground("unknown", brand),
                    ),
                )
            }
        }
    }

    @Test
    fun samsungRetainsRenderEffectWhilePixelAndOplusUsePreparedPixels() {
        assertEquals(true, usesTaskSwitcherRenderEffectSnapshot("samsung", "samsung"))
        assertEquals(false, usesTaskSwitcherRenderEffectSnapshot("Google", "google"))
        assertEquals(false, usesTaskSwitcherRenderEffectSnapshot("OPPO", "OPPO"))
    }

    @Test
    fun captureFailureUsesSystemBlurIfPossibleAndDimOtherwise() {
        for (preferSnapshot in listOf(true, false)) {
            for (enabled in listOf(true, false)) {
                assertEquals(
                    if (enabled) TaskSwitcherBackdrop.SYSTEM_BLUR else TaskSwitcherBackdrop.DIM,
                    taskSwitcherBackdrop(
                        sdkInt = 36,
                        systemBlurEnabled = enabled,
                        hasStatusBarSnapshot = false,
                        hasBackgroundSnapshot = false,
                        preferSnapshot = preferSnapshot,
                    ),
                )
            }
        }
    }

    @Test
    fun android17NeverBlursTheRealStatusBarWhenItsCrispCaptureIsMissing() {
        for (hasBackground in listOf(true, false)) {
            assertEquals(
                if (hasBackground) TaskSwitcherBackdrop.SNAPSHOT_BLUR else TaskSwitcherBackdrop.DIM,
                taskSwitcherBackdrop(
                    sdkInt = 37,
                    systemBlurEnabled = true,
                    hasStatusBarSnapshot = false,
                    hasBackgroundSnapshot = hasBackground,
                    preferSnapshot = false,
                ),
            )
        }
    }

    @Test
    fun olderAndroidDoesNotDisplayAnUnblurredSnapshotAsAFallback() {
        for (sdkInt in listOf(26, 30)) {
            assertEquals(
                TaskSwitcherBackdrop.DIM,
                taskSwitcherBackdrop(
                    sdkInt = sdkInt,
                    systemBlurEnabled = true,
                    hasStatusBarSnapshot = true,
                    hasBackgroundSnapshot = true,
                    preferSnapshot = true,
                ),
            )
        }
        assertEquals(
            TaskSwitcherBackdrop.SNAPSHOT_BLUR,
            taskSwitcherBackdrop(
                sdkInt = 31,
                systemBlurEnabled = false,
                hasStatusBarSnapshot = true,
                hasBackgroundSnapshot = true,
                preferSnapshot = false,
            ),
        )
    }
}
