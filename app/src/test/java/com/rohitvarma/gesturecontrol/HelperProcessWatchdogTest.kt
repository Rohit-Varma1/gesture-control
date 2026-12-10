package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HelperProcessWatchdogTest {
    private val name = "com.rohitvarma.gesturecontrol:task_switcher_control"
    private val self = HelperProcess(pid = 3474, name = name, startTicks = 1_000L)

    @Test
    fun keepsRunningAsTheOnlyCurrentHelper() {
        assertNull(helperExitReason(self, listOf(self), ownVersion = 153, installedVersion = 153, packageMissingChecks = 0))
    }

    @Test
    fun anOlderSameNamedHelperDoesNotStopTheNewerOne() {
        val older = HelperProcess(pid = 29357, name = name, startTicks = 500L)
        assertNull(helperExitReason(self, listOf(older, self), 153, 153, 0))
    }

    @Test
    fun stopsWhenANewerHelperWithTheSameNameExists() {
        val newer = HelperProcess(pid = 29000, name = name, startTicks = 2_000L)
        assertEquals(
            HelperExitReason.SUPERSEDED,
            helperExitReason(self, listOf(self, newer), 153, 153, 0),
        )
    }

    @Test
    fun sameStartTimeIsSettledByPidSoExactlyOneSurvives() {
        val twin = HelperProcess(pid = 3475, name = name, startTicks = 1_000L)
        assertEquals(HelperExitReason.SUPERSEDED, helperExitReason(self, listOf(self, twin), 153, 153, 0))
        assertNull(helperExitReason(twin, listOf(self, twin), 153, 153, 0))
    }

    @Test
    fun helpersForOtherRolesAreIgnored() {
        val otherRole = HelperProcess(pid = 29017, name = "com.rohitvarma.gesturecontrol:quick_control", startTicks = 9_000L)
        assertNull(helperExitReason(self, listOf(self, otherRole), 153, 153, 0))
    }

    @Test
    fun stopsAfterTheAppIsUpdated() {
        assertEquals(HelperExitReason.APP_UPDATED, helperExitReason(self, listOf(self), 152, 153, 0))
    }

    @Test
    fun stopsOnlyAfterThePackageIsMissingTwice() {
        assertNull(helperExitReason(self, listOf(self), 153, null, 1))
        assertEquals(HelperExitReason.APP_REMOVED, helperExitReason(self, listOf(self), 153, null, 2))
    }

    @Test
    fun parsesStartTimeEvenWhenTheNameHasSpacesAndParentheses() {
        val fields = (3..52).joinToString(" ") { field -> if (field == 22) "123456" else "0" }
        assertEquals(123456L, parseProcStartTicks("3474 (odd (name) x) $fields"))
        assertEquals(123456L, parseProcStartTicks("3474 (task_switcher) $fields"))
    }

    @Test
    fun rejectsMalformedStat() {
        assertNull(parseProcStartTicks(""))
        assertNull(parseProcStartTicks("3474 (short) S 1 2"))
    }
}
