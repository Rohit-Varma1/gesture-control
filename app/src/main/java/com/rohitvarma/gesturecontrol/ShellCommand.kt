package com.rohitvarma.gesturecontrol

import android.util.Log
import java.util.concurrent.TimeUnit

internal data class ShellCommandResult(
    val exitCode: Int,
    val output: String,
    val timedOut: Boolean = false,
)

/**
 * Runs a command (an argument list, never a shell string) in the Shiiki helper and waits at most
 * [timeoutMillis]. A command that stalls, such as `dumpsys` under heavy load, is killed and
 * reported as failed, so the binder call waiting on it (and the toggle behind that) never hangs.
 */
internal fun runShellCommand(
    command: List<String>,
    timeoutMillis: Long = SHELL_COMMAND_TIMEOUT_MILLIS,
): ShellCommandResult = runCatching {
    val process = ProcessBuilder(command)
        .redirectErrorStream(true)
        .start()
    val output = StringBuilder()
    // Drain output on its own thread: a full pipe would otherwise block the process forever.
    val reader = Thread {
        runCatching {
            val text = process.inputStream.bufferedReader().use { it.readText() }
            synchronized(output) { output.append(text) }
        }
    }.apply {
        isDaemon = true
        start()
    }
    if (!process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) {
        process.destroyForcibly()
        reader.join(SHELL_OUTPUT_DRAIN_MILLIS)
        Log.w(SHELL_COMMAND_TAG, "Timed out after ${timeoutMillis}ms: ${command.joinToString(" ")}")
        return@runCatching ShellCommandResult(-1, "timed out", timedOut = true)
    }
    reader.join(SHELL_OUTPUT_DRAIN_MILLIS)
    ShellCommandResult(process.exitValue(), synchronized(output) { output.toString() })
}.getOrElse { ShellCommandResult(-1, it.message.orEmpty()) }

internal const val SHELL_COMMAND_TIMEOUT_MILLIS = 5_000L
private const val SHELL_OUTPUT_DRAIN_MILLIS = 1_000L
private const val SHELL_COMMAND_TAG = "GestureShellCommand"
