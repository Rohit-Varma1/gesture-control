package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class HomeRestoreFollowUpTest {
    private val teams = TopTask(false, "teams")
    private fun reason(now: Long = 1800, touch: Long = 900, wake: Long = 0,
                       alive: Boolean = true, locked: Boolean = true, interactive: Boolean = false,
                       expected: String? = "teams", current: TopTask? = teams) =
        homeRestoreFollowUpReason(1000, now, touch, wake, alive, locked, interactive, expected, current)

    @Test fun lateTeamsLaunchCanBePutBackOnlyDuringItsSleepingLock() {
        assertNull(reason())
        assertNull(reason(now = 2800))
        assertEquals("lock expired", reason(now = 2801))
        assertEquals("lock expired", reason(now = 999))
    }

    @Test fun homeThenLateTrampolineDoesNotSpendTheSecondCheck() {
        assertEquals("Home already on top", reason(current = TopTask(true, null)))
        assertNull(reason(now = 2100, current = teams))
    }

    @Test fun neverPullBackSecureCameraAnAlarmOrUnknownTask() {
        for (pkg in listOf("camera", "alarm", "phone", "photos", null))
            assertEquals("different app", reason(current = TopTask(false, pkg)))
        assertEquals("top task unknown", reason(current = null))
        assertEquals("original app unknown", reason(expected = null))
    }

    @Test fun touchWakeUnlockAndServiceTeardownStopFollowUps() {
        assertEquals("new touch", reason(touch = 1001))
        assertEquals("phone woke", reason(wake = 1001))
        assertEquals("unlocked", reason(locked = false))
        assertEquals("screen awake", reason(interactive = true))
        assertEquals("service stopped", reason(alive = false))
    }

    @Test fun sleepingAgainDoesNotReviveAnOldLockRequest() {
        assertEquals("phone woke", reason(wake = 1500, locked = true, interactive = false))
    }
}
