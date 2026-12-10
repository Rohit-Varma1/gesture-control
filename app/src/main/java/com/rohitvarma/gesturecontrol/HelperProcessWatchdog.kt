package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import java.io.File

/**
 * Runs inside each Shizuku helper process and stops it once it is no longer needed.
 *
 * When the Shizuku/Shiiki server restarts it forgets the helpers it had started, but their
 * processes keep running (as the shell user, reparented to init). Nothing stops them after that:
 * the next bind starts a new helper beside the old one, app updates cannot reach them, and even
 * helpers that should end with the app were ended by the server that no longer knows them. On a
 * Pixel, helpers from before a server restart were still running days and several updates later.
 *
 * So every helper checks itself every [CHECK_INTERVAL_MILLIS] and exits when a newer helper with
 * the same process name exists, or when the installed app is a different version. It only ever
 * stops its own process.
 */
internal object HelperProcessWatchdog {
    private const val TAG = "GestureHelperWatchdog"
    private const val CHECK_INTERVAL_MILLIS = 30_000L
    private const val SHELL_UID = 2000
    private const val ROOT_UID = 0

    @Volatile
    private var started = false

    // While Gesture Control's own update is being checked (the helper confirms Accessibility
    // reconnected), the new version must not end this helper halfway.
    @Volatile
    private var holdUntil = 0L

    fun holdFor(millis: Long) {
        holdUntil = if (millis <= 0) 0L else android.os.SystemClock.uptimeMillis() + millis
    }

    /** Starts watching; [beforeExit] runs just before the process exits. Safe to call again. */
    fun start(context: Context, beforeExit: () -> Unit = {}) {
        synchronized(this) {
            if (started) return
            started = true
        }
        // Only helper processes: run by Shizuku as shell or root, named "package:suffix".
        val uid = Process.myUid()
        if (uid != SHELL_UID && uid != ROOT_UID) return
        val self = readHelperProcess(Process.myPid()) ?: return
        if (':' !in self.name) return
        val packageName = self.name.substringBefore(':')
        Thread({ watch(context, packageName, self, beforeExit) }, "helper-watchdog").apply {
            isDaemon = true
            start()
        }
    }

    private fun watch(context: Context, packageName: String, self: HelperProcess, beforeExit: () -> Unit) {
        var missingChecks = 0
        while (true) {
            try {
                Thread.sleep(CHECK_INTERVAL_MILLIS)
            } catch (_: InterruptedException) {
                return
            }
            while (android.os.SystemClock.uptimeMillis() < holdUntil) {
                try {
                    Thread.sleep(1_000L)
                } catch (_: InterruptedException) {
                    return
                }
            }
            val installed = installedVersionCode(context, packageName)
            missingChecks = if (installed == null) missingChecks + 1 else 0
            val reason = helperExitReason(
                self = self,
                sameName = listProcessesNamed(self.name),
                ownVersion = BuildConfig.VERSION_CODE.toLong(),
                installedVersion = installed,
                packageMissingChecks = missingChecks,
            ) ?: continue
            Log.i(TAG, "Stopping ${self.name} (pid ${self.pid}): $reason")
            runCatching(beforeExit)
            System.exit(0)
        }
    }

    private fun installedVersionCode(context: Context, packageName: String): Long? = try {
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(packageName, 0))
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: RuntimeException) {
        // The package manager being briefly unreachable is not a reason to stop.
        BuildConfig.VERSION_CODE.toLong()
    }

    private fun listProcessesNamed(name: String): List<HelperProcess> =
        File("/proc").listFiles().orEmpty().mapNotNull { entry ->
            val pid = entry.name.toIntOrNull() ?: return@mapNotNull null
            readHelperProcess(pid)?.takeIf { it.name == name }
        }

    private fun readHelperProcess(pid: Int): HelperProcess? = runCatching {
        val name = File("/proc/$pid/cmdline").readText().substringBefore('\u0000').trim()
        val startTicks = parseProcStartTicks(File("/proc/$pid/stat").readText()) ?: return null
        HelperProcess(pid, name, startTicks)
    }.getOrNull()
}

internal data class HelperProcess(val pid: Int, val name: String, val startTicks: Long)

internal enum class HelperExitReason {
    /** A newer helper with the same process name exists; this one was orphaned and replaced. */
    SUPERSEDED,

    /** The installed app is another version than the one this helper was started from. */
    APP_UPDATED,

    /** The app has been missing for two checks in a row. */
    APP_REMOVED,
}

/** Why [self] should stop, or null to keep running. */
internal fun helperExitReason(
    self: HelperProcess,
    sameName: List<HelperProcess>,
    ownVersion: Long,
    installedVersion: Long?,
    packageMissingChecks: Int,
): HelperExitReason? {
    val newer = sameName.any { other ->
        other.pid != self.pid && other.name == self.name &&
            (other.startTicks > self.startTicks || (other.startTicks == self.startTicks && other.pid > self.pid))
    }
    return when {
        newer -> HelperExitReason.SUPERSEDED
        installedVersion != null && installedVersion != ownVersion -> HelperExitReason.APP_UPDATED
        installedVersion == null && packageMissingChecks >= 2 -> HelperExitReason.APP_REMOVED
        else -> null
    }
}

/**
 * The process start time (clock ticks since boot) from a /proc/<pid>/stat line: field 22, counted
 * after the command name, which may itself contain spaces and parentheses.
 */
internal fun parseProcStartTicks(stat: String): Long? {
    val afterName = stat.substringAfterLast(')', missingDelimiterValue = "").trim()
    if (afterName.isEmpty()) return null
    // afterName starts at field 3 (state), so field 22 is index 19.
    return afterName.split(' ').filter(String::isNotEmpty).getOrNull(19)?.toLongOrNull()
}
