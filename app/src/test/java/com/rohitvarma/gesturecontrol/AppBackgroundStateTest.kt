package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The text below is what a Pixel (Android 17) prints for an app in each state. */
class AppBackgroundStateTest {

    private val whitelist = """
        system-excidle,com.google.android.gms,10111
        system,com.google.android.gms,10111
        system,com.android.shell,2000
        user,com.example.services,10222
        user,com.rohitvarma.gesturecontrol,10333
        user,com.example.reader,10444
    """.trimIndent()

    @Test
    fun allowlistKindReadsTheThreeLists() {
        assertEquals(APP_ALLOWLIST_USER, allowlistKindOf(whitelist, "com.example.reader"))
        assertEquals(APP_ALLOWLIST_SYSTEM, allowlistKindOf(whitelist, "com.google.android.gms"))
        assertEquals(APP_ALLOWLIST_SYSTEM, allowlistKindOf(whitelist, "com.android.shell"))
        assertEquals(APP_ALLOWLIST_NONE, allowlistKindOf(whitelist, "com.example.missing"))
        // A name that is only the start or end of a listed one is not that app.
        assertEquals(APP_ALLOWLIST_NONE, allowlistKindOf(whitelist, "com.example"))
        assertEquals(APP_ALLOWLIST_NONE, allowlistKindOf(whitelist, "android.gms"))
        assertEquals(APP_ALLOWLIST_NONE, allowlistKindOf("", "com.example.reader"))
    }

    @Test
    fun appOpModeReadsWhatThePixelPrints() {
        val run = APP_OP_RUN_ANY_IN_BACKGROUND
        val unused = APP_OP_AUTO_REVOKE_IF_UNUSED
        assertEquals("allow", appOpModeOf("No operations.\nDefault mode: allow\n", run))
        assertEquals("default", appOpModeOf("No operations.\nDefault mode: default\n", unused))
        assertEquals("ignore", appOpModeOf("RUN_ANY_IN_BACKGROUND: ignore\n", run))
        assertEquals("allow", appOpModeOf("RUN_ANY_IN_BACKGROUND: allow; time=+3h2m ago\n", run))
        assertEquals("default", appOpModeOf("RUN_ANY_IN_BACKGROUND: default\n", run))
        assertEquals("ignore", appOpModeOf("Uid mode: AUTO_REVOKE_PERMISSIONS_IF_UNUSED: ignore\n", unused))
        assertEquals("allow", appOpModeOf("Uid mode: AUTO_REVOKE_PERMISSIONS_IF_UNUSED: allow\n", unused))
        // A uid-wide ignore wins over the package's own allow; a uid-wide allow does not hide a package ignore.
        assertEquals("ignore", appOpModeOf("Uid mode: $run: ignore\n$run: allow\n", run))
        assertEquals("ignore", appOpModeOf("Uid mode: $run: allow\n$run: ignore\n", run))
        assertNull(appOpModeOf("Error: Unknown operation string: NOPE\n", run))
        assertNull(appOpModeOf("", run))
        // Another op's line is not this op's mode.
        assertNull(appOpModeOf("RUN_IN_BACKGROUND: ignore\n", run))
    }

    @Test
    fun stateIsReadTheWayAppInfoShowsIt() {
        fun state(allowlist: String, runAny: String, unused: String, sdk: Int = 35) =
            parseAppBackgroundState(encodeAppBackgroundState(allowlist, runAny, unused), sdk)

        // The reader app as it was: Optimized, managed if unused.
        assertEquals(AppBackgroundState(AppBatteryMode.OPTIMIZED, false, true), state("none", "allow", "default"))
        assertEquals(AppBackgroundState(AppBatteryMode.UNRESTRICTED, false, true), state("user", "allow", "default"))
        assertEquals(AppBackgroundState(AppBatteryMode.UNRESTRICTED, true, true), state("system", "allow", "default"))
        assertEquals(AppBatteryMode.RESTRICTED, state("none", "ignore", "default")!!.battery)
        // Android treats anything but allow as background use off.
        assertEquals(AppBatteryMode.RESTRICTED, state("none", "default", "default")!!.battery)
        // On the allowlist wins, as in Settings.
        assertEquals(AppBatteryMode.UNRESTRICTED, state("user", "ignore", "default")!!.battery)

        assertFalse(state("none", "allow", "ignore")!!.managedIfUnused)
        assertTrue(state("none", "allow", "allow")!!.managedIfUnused)
        // Nobody set it: apps built for Android 10 or older are left alone by default.
        assertFalse(state("none", "allow", "default", sdk = 29)!!.managedIfUnused)
        assertTrue(state("none", "allow", "default", sdk = 30)!!.managedIfUnused)
        assertTrue(state("none", "allow", "allow", sdk = 29)!!.managedIfUnused)

        assertNull(parseAppBackgroundState(null, 35))
        assertNull(parseAppBackgroundState("", 35))
        assertNull(parseAppBackgroundState("none\tallow", 35))
        assertNull(parseAppBackgroundState("maybe\tallow\tdefault", 35))
        assertNull(parseAppBackgroundState("none\t\tdefault", 35))
    }

    @Test
    fun aTapGoesToUnrestrictedOnlyFromOptimized() {
        assertEquals(AppBatteryMode.UNRESTRICTED, AppBatteryMode.OPTIMIZED.afterTap())
        assertEquals(AppBatteryMode.OPTIMIZED, AppBatteryMode.UNRESTRICTED.afterTap())
        assertEquals(AppBatteryMode.OPTIMIZED, AppBatteryMode.RESTRICTED.afterTap())
    }

    @Test
    fun rowsNameTheirStateInEveryWordingALookCanShow() {
        val optimized = AppBackgroundState(AppBatteryMode.OPTIMIZED, false, true)
        val states = mapOf(
            "Optimized" to optimized,
            "Unrestricted" to optimized.copy(battery = AppBatteryMode.UNRESTRICTED),
            "Restricted" to optimized.copy(battery = AppBatteryMode.RESTRICTED),
        )
        states.forEach { (word, state) ->
            val wording = batteryRowWording(state)
            // Some looks show only the title, some only the short title: both must say the state.
            assertTrue(wording.title.contains(word))
            assertEquals(word, wording.shortTitle)
        }
        assertEquals("Set by Android", batteryRowWording(optimized.copy(battery = AppBatteryMode.UNRESTRICTED, batteryLocked = true)).cue)
        assertTrue(unusedRowWording(optimized).title.endsWith("On"))
        assertTrue(unusedRowWording(optimized).shortTitle.endsWith("On"))
        assertTrue(unusedRowWording(optimized.copy(managedIfUnused = false)).title.endsWith("Off"))
        assertTrue(unusedRowWording(optimized.copy(managedIfUnused = false)).shortTitle.endsWith("Off"))
        assertEquals("Checking…", batteryRowWording(null).subtitle)
        assertEquals("Checking…", unusedRowWording(null).cue)
    }

    @Test
    fun switchesShowOnlyWithTheHelperAndNeverForGestureControl() {
        val own = "com.rohitvarma.gesturecontrol"
        assertTrue(appMenuShowsSwitches("com.example.reader", own, helperConnected = true))
        assertFalse(appMenuShowsSwitches("com.example.reader", own, helperConnected = false))
        assertFalse(appMenuShowsSwitches(own, own, helperConnected = true))
    }

    @Test
    fun cardFlipGrowsAThirdRowForFiveOrSixActions() {
        assertEquals(2, flipTileRows(3))
        assertEquals(2, flipTileRows(4))
        assertEquals(3, flipTileRows(5))
        assertEquals(3, flipTileRows(6))
        assertEquals(588f, flipBackHeightDraftPx(4), 0f)
        assertEquals(760f, flipBackHeightDraftPx(6), 0f)
    }

    @Test
    fun cueFallsBackToTheKindsOwn() {
        val plain = RecentAppActionItem(RecentAppActionKind.INFO, "App info", "App info", "App info", "x") {}
        assertEquals("App settings", plain.cueText())
        assertEquals("Battery use", sampleToggleRow(RecentAppActionKind.BATTERY, batteryRowWording(null).copy(cue = "Battery use")).cueText())
    }
}
