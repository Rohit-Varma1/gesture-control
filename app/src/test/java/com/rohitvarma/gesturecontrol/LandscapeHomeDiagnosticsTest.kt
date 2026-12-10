package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LandscapeHomeDiagnosticsTest {
    private fun status(
        monitoring: Boolean = true,
        rotation: Int = 1,
        readers: Int = 2,
        lastInputAgeMs: String = "null",
        rawAttempts: Int = 0,
        callbackFailures: Int = 0,
        readerError: String = "none",
        callbackError: String = "none",
        lastRaw: String = "none",
    ) = "helperPid=1234 monitoring=$monitoring rotation=$rotation readers=$readers " +
        "lastInputAgeMs=$lastInputAgeMs rawAttempts=$rawAttempts " +
        "callbackFailures=$callbackFailures readerError=$readerError " +
        "callbackError=[$callbackError] lastRaw=[$lastRaw]"

    @Test
    fun volatileHelperFieldsDoNotChangeTheHealthSignature() {
        val before = landscapeMonitorHealthSignature(
            status(lastInputAgeMs = "null", rawAttempts = 4, lastRaw = "id=99 rawResult=recognized"),
        )
        val after = landscapeMonitorHealthSignature(
            status(lastInputAgeMs = "256496", rawAttempts = 417, lastRaw = "id=512 rawResult=diagonal"),
        )

        assertEquals(before, after)
        assertEquals("monitoring=true rotation=1 readers=2 callbackFailures=0 readerError=none " +
            "callbackError=[none]", before)
    }

    @Test
    fun readerAndCallbackProblemsChangeTheHealthSignature() {
        val healthy = landscapeMonitorHealthSignature(status())

        assertNotEquals(healthy, landscapeMonitorHealthSignature(status(readers = 0)))
        assertNotEquals(healthy, landscapeMonitorHealthSignature(status(rotation = 3)))
        assertNotEquals(healthy, landscapeMonitorHealthSignature(status(readerError = "event5:IOException")))
        assertNotEquals(healthy, landscapeMonitorHealthSignature(status(callbackFailures = 1)))
        assertNotEquals(healthy, landscapeMonitorHealthSignature(status(callbackError = "stage=release id=7 error=DeadObjectException")))
        assertNotEquals(healthy, landscapeMonitorHealthSignature(status(monitoring = false)))
    }

    @Test
    fun aMissingHelperKeepsItsOwnSignatureAndQueryErrorsAreKept() {
        assertEquals("helper=absent", landscapeMonitorHealthSignature("helper=absent"))
        assertEquals("queryError=DeadObjectException", landscapeMonitorHealthSignature("queryError=DeadObjectException"))
        assertNotEquals(
            landscapeMonitorHealthSignature("helper=absent"),
            landscapeMonitorHealthSignature(status()),
        )
    }
}
