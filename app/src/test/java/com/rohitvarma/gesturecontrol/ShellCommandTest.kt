package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellCommandTest {
    @Test
    fun returnsTheCommandsOutputAndExitCode() {
        val result = runShellCommand(listOf("/bin/echo", "hello helper"))

        assertEquals(0, result.exitCode)
        assertEquals("hello helper", result.output.trim())
    }

    @Test
    fun aStalledCommandIsCutOffInsteadOfHangingItsCaller() {
        val startedAt = System.nanoTime()

        val result = runShellCommand(listOf("/bin/sleep", "5"), timeoutMillis = 300L)

        val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
        assertEquals(-1, result.exitCode)
        assertTrue("took ${elapsedMillis}ms", elapsedMillis < 2_500)
    }

    @Test
    fun aMissingCommandFailsWithoutThrowing() {
        val result = runShellCommand(listOf("/definitely/not/a/command"))

        assertEquals(-1, result.exitCode)
    }
}
