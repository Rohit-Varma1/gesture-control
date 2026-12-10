package com.rohitvarma.gesturecontrol

/**
 * The two per-app switches Visual Recents' app menu flips in place, as Android's App info shows
 * them: "Allow background usage" (Optimized, Unrestricted, or off = Restricted) and "Manage app
 * if unused". Read and written by the Shiiki helper as the shell; everything here is plain text
 * handling so it can be unit tested against what a real phone prints.
 */
internal enum class AppBatteryMode { OPTIMIZED, UNRESTRICTED, RESTRICTED }

internal data class AppBackgroundState(
    val battery: AppBatteryMode,
    /** Android itself keeps the app unrestricted (its own allowlist); App info greys the switch too. */
    val batteryLocked: Boolean,
    val managedIfUnused: Boolean,
)

/** What a tap on the Battery row asks for: Unrestricted from Optimized, Optimized from anything else. */
internal fun AppBatteryMode.afterTap(): AppBatteryMode =
    if (this == AppBatteryMode.OPTIMIZED) AppBatteryMode.UNRESTRICTED else AppBatteryMode.OPTIMIZED

internal const val APP_OP_RUN_ANY_IN_BACKGROUND = "RUN_ANY_IN_BACKGROUND"
internal const val APP_OP_AUTO_REVOKE_IF_UNUSED = "AUTO_REVOKE_PERMISSIONS_IF_UNUSED"
internal const val APP_BACKGROUND_FIELD_SEPARATOR = "\t"
internal const val APP_ALLOWLIST_USER = "user"
internal const val APP_ALLOWLIST_SYSTEM = "system"
internal const val APP_ALLOWLIST_NONE = "none"

/**
 * Where `cmd deviceidle whitelist` lists [packageName]: its lines are "system-excidle,pkg,uid",
 * "system,pkg,uid" and "user,pkg,uid". An app Android lists itself counts as system even when
 * the user added it too, because removing the user's entry would not change anything.
 */
internal fun allowlistKindOf(whitelistOutput: String, packageName: String): String {
    var user = false
    var system = false
    whitelistOutput.lineSequence().forEach { line ->
        val parts = line.trim().split(',')
        if (parts.size < 2 || parts[1] != packageName) return@forEach
        when (parts[0]) {
            "user" -> user = true
            "system", "system-excidle" -> system = true
        }
    }
    return when {
        system -> APP_ALLOWLIST_SYSTEM
        user -> APP_ALLOWLIST_USER
        else -> APP_ALLOWLIST_NONE
    }
}

/**
 * The mode `cmd appops get <package> <OP>` reports for [op], or null when the output is not
 * understood. A uid-wide "ignore" (or any uid mode that is not allow/default) wins, as it does
 * in Android; then the package's own line; then the uid line; then the op's default.
 */
internal fun appOpModeOf(output: String, op: String): String? {
    var uidMode: String? = null
    var packageMode: String? = null
    var defaultMode: String? = null
    output.lineSequence().forEach { raw ->
        val line = raw.trim()
        when {
            line.startsWith("Uid mode: $op:") -> uidMode = line.substringAfter("Uid mode: $op:").modeWord()
            line.startsWith("$op:") -> packageMode = line.substringAfter("$op:").modeWord()
            line.startsWith("Default mode:") -> defaultMode = line.substringAfter("Default mode:").modeWord()
        }
    }
    val uid = uidMode
    return when {
        uid != null && uid != "allow" && uid != "default" -> uid
        packageMode != null -> packageMode
        uid != null -> uid
        else -> defaultMode
    }
}

private fun String.modeWord(): String? =
    trim().takeWhile { it.isLetter() || it == '_' }.lowercase().takeIf { it.isNotEmpty() }

/** The helper's answer for one app: "allowlist<TAB>runAnyInBackground mode<TAB>autoRevoke mode". */
internal fun encodeAppBackgroundState(allowlist: String, runAnyMode: String, unusedMode: String): String =
    listOf(allowlist, runAnyMode, unusedMode).joinToString(APP_BACKGROUND_FIELD_SEPARATOR)

/**
 * Reads the helper's answer the way Android's App info does. Battery: on Android's allowlist is
 * Unrestricted; otherwise background use switched off is Restricted; otherwise Optimized.
 * Unused: "ignore" is off, anything else set is on, and an app nobody has set follows Android's
 * default, which leaves apps built for Android 10 and older (target SDK 29 or less) alone.
 */
internal fun parseAppBackgroundState(encoded: String?, targetSdk: Int): AppBackgroundState? {
    val parts = encoded?.split(APP_BACKGROUND_FIELD_SEPARATOR) ?: return null
    if (parts.size != 3 || parts.any { it.isEmpty() }) return null
    val (allowlist, runAny, unused) = parts
    if (allowlist != APP_ALLOWLIST_USER && allowlist != APP_ALLOWLIST_SYSTEM && allowlist != APP_ALLOWLIST_NONE) return null
    val battery = when {
        allowlist != APP_ALLOWLIST_NONE -> AppBatteryMode.UNRESTRICTED
        runAny != "allow" -> AppBatteryMode.RESTRICTED
        else -> AppBatteryMode.OPTIMIZED
    }
    val managed = when (unused) {
        "ignore" -> false
        "default" -> targetSdk > 29
        else -> true
    }
    return AppBackgroundState(battery, batteryLocked = allowlist == APP_ALLOWLIST_SYSTEM, managedIfUnused = managed)
}

/** The Battery row's wording for each state; null while the state is still being read. */
internal data class AppToggleWording(val title: String, val shortTitle: String, val subtitle: String, val cue: String)

internal fun batteryRowWording(state: AppBackgroundState?): AppToggleWording = when {
    state == null -> AppToggleWording("Battery", "Battery", "Checking…", "Checking…")
    state.batteryLocked -> AppToggleWording("Battery: Unrestricted", "Unrestricted", "Set by Android", "Set by Android")
    state.battery == AppBatteryMode.UNRESTRICTED ->
        AppToggleWording("Battery: Unrestricted", "Unrestricted", "Tap for Optimized", "Battery use")
    state.battery == AppBatteryMode.RESTRICTED ->
        AppToggleWording("Battery: Restricted", "Restricted", "Tap for Optimized", "Battery use")
    else -> AppToggleWording("Battery: Optimized", "Optimized", "Tap for Unrestricted", "Battery use")
}

internal fun unusedRowWording(state: AppBackgroundState?): AppToggleWording = when {
    state == null -> AppToggleWording("Manage if unused", "Unused", "Checking…", "Checking…")
    state.managedIfUnused ->
        AppToggleWording("Manage if unused: On", "Unused: On", "Tap to turn off", "Manage if unused")
    else -> AppToggleWording("Manage if unused: Off", "Unused: Off", "Tap to turn on", "Manage if unused")
}

/**
 * Whether the app menu shows the two switches: only with the helper connected (they are read and set as the
 * shell), and never for Gesture Control itself, whose battery mode must stay as he set it.
 */
internal fun appMenuShowsSwitches(packageName: String, ownPackage: String, helperConnected: Boolean): Boolean =
    helperConnected && packageName != ownPackage
