package com.rohitvarma.gesturecontrol

import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.FileInputStream
import java.util.concurrent.TimeUnit

/**
 * Installs an APK as the shell, the way `adb install -r --dexopt-compiler-filter speed` does:
 * the file is streamed into `cmd package install -S <size>`. Runs inside the Shiiki helper.
 * Returns null on success, otherwise Android's reason (for example INSTALL_FAILED_UPDATE_INCOMPATIBLE).
 *
 * The speed filter matters: a plain install leaves an app uncompiled until background dexopt runs,
 * which made Gesture Control's panels open late (see AGENTS.md, "Builds"). Androids without that
 * option get a plain install.
 */
internal fun installApkAsShell(apk: ParcelFileDescriptor, sizeBytes: Long): String? {
    val compiled = streamInstall(apk, sizeBytes, listOf("--dexopt-compiler-filter", "speed"))
    if (installSucceeded(compiled)) return null
    if (!rejectsCompilerFilter(compiled.output)) return installFailureReason(compiled)
    val plain = streamInstall(apk, sizeBytes, emptyList())
    return if (installSucceeded(plain)) null else installFailureReason(plain)
}

private fun streamInstall(apk: ParcelFileDescriptor, sizeBytes: Long, options: List<String>): ShellCommandResult =
    runCatching {
        val command = listOf("/system/bin/cmd", "package", "install", "-r") + options + listOf("-S", sizeBytes.toString())
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = StringBuilder()
        val reader = Thread {
            runCatching {
                val text = process.inputStream.bufferedReader().use { it.readText() }
                synchronized(output) { output.append(text) }
            }
        }.apply {
            isDaemon = true
            start()
        }
        // The descriptor stays open (a FileInputStream made from one doesn't own it), so a retry
        // can rewind and stream it again.
        val input = FileInputStream(apk.fileDescriptor)
        input.channel.position(0)
        runCatching { process.outputStream.use { input.copyTo(it) } }
        if (!process.waitFor(INSTALL_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
            Log.w(TAG, "Install timed out after ${INSTALL_TIMEOUT_MILLIS}ms")
            return@runCatching ShellCommandResult(-1, "the install took too long", timedOut = true)
        }
        reader.join(1_000L)
        ShellCommandResult(process.exitValue(), synchronized(output) { output.toString() })
    }.getOrElse { ShellCommandResult(-1, it.message ?: it.javaClass.simpleName) }

internal fun installSucceeded(result: ShellCommandResult): Boolean =
    result.exitCode == 0 && result.output.lineSequence().any { it.trim() == "Success" }

internal fun rejectsCompilerFilter(output: String): Boolean =
    output.contains("Unknown option", ignoreCase = true) && output.contains("dexopt", ignoreCase = true)

/** "Failure [INSTALL_FAILED_VERSION_DOWNGRADE: …]" reads as the part inside the brackets. */
internal fun installFailureReason(result: ShellCommandResult): String {
    if (result.timedOut) return "the install took too long"
    val text = result.output.trim()
    Regex("""Failure \[(.+)]""").find(text)?.let { return it.groupValues[1].take(200) }
    return text.lineSequence().lastOrNull { it.isNotBlank() }?.take(200)
        ?: "Android refused the install (exit ${result.exitCode})"
}

private const val INSTALL_TIMEOUT_MILLIS = 180_000L
private const val TAG = "GestureShellInstall"
