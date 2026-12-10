package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class CompanionAccessibilityTest {
    private val own = "com.rohitvarma.gesturecontrol"

    // The Oppo's enabled list on 2026-10-31 (short and full forms mixed, as Android stores them).
    private val oppoEnabled = listOf(
        "com.rohitvarma.gesturecontrol/com.rohitvarma.gesturecontrol.GestureOverlayService",
        "com.rohitvarma.statusbardate/com.rohitvarma.statusbardate.DateOverlayService",
        "com.rohitvarma.foldbridge.control/com.rohitvarma.foldbridge.accessibility.FoldBridgeAccessibilityService",
        "flar2.homebutton/.a11y.ButtonMapperService",
        "com.rohitvarma.finder/.FinderScreenService",
        "com.rohitvarma.audiosteps/.VolumeKeysService",
    ).joinToString(":")

    // The three lines the helper returns, shaped like the Oppo's `dumpsys accessibility` (ColorOS 16).
    private fun states(crashed: String = "") = """
             Enabled services:{{com.rohitvarma.gesturecontrol/com.rohitvarma.gesturecontrol.GestureOverlayService}, {com.rohitvarma.statusbardate/com.rohitvarma.statusbardate.DateOverlayService}}
             Binding services:{}
             Crashed services:{$crashed}
    """.trimIndent()

    @Test
    fun companionsAreRohitsOtherAppsOnly() {
        assertEquals(
            listOf(
                "com.rohitvarma.statusbardate/com.rohitvarma.statusbardate.DateOverlayService",
                "com.rohitvarma.foldbridge.control/com.rohitvarma.foldbridge.accessibility.FoldBridgeAccessibilityService",
                "com.rohitvarma.finder/.FinderScreenService",
                "com.rohitvarma.audiosteps/.VolumeKeysService",
            ),
            companionAccessibilityComponents(oppoEnabled, own),
        )
        assertEquals(emptyList<String>(), companionAccessibilityComponents("", own))
        assertEquals(emptyList<String>(), companionAccessibilityComponents("null", own))
        // A package that only starts like ours is someone else's.
        assertEquals(emptyList<String>(), companionAccessibilityComponents("com.rohitvarmafake/.X", own))
    }

    @Test
    fun crashedOrUnconnectedNeedRestarting() {
        val companions = companionAccessibilityComponents(oppoEnabled, own)
        val allConnected = companions.map(::normalizeComponent).toSet()
        assertEquals(emptyList<String>(), companionsNeedingRestart(companions, states(), allConnected))

        // Connected, but Android still marks it crashed: Settings says "Not working".
        val crashed = "{com.rohitvarma.statusbardate/com.rohitvarma.statusbardate.DateOverlayService}, " +
            "{com.rohitvarma.foldbridge.control/com.rohitvarma.foldbridge.accessibility.FoldBridgeAccessibilityService}"
        assertEquals(
            companions.take(2),
            companionsNeedingRestart(companions, states(crashed), allConnected),
        )

        // Switched on but not connected (stored short, connected list in full form).
        val withoutFinder = allConnected - "com.rohitvarma.finder/com.rohitvarma.finder.FinderScreenService"
        assertEquals(
            listOf("com.rohitvarma.finder/.FinderScreenService"),
            companionsNeedingRestart(companions, states(), withoutFinder),
        )
    }

    @Test
    fun readsRunningPackages() {
        val states = states() + "\nRunning packages:{com.rohitvarma.finder, com.rohitvarma.audiosteps}"
        assertEquals(setOf("com.rohitvarma.finder", "com.rohitvarma.audiosteps"), runningPackages(states))
        assertEquals(emptySet<String>(), runningPackages(states() + "\nRunning packages:{}"))
        assertEquals(emptySet<String>(), runningPackages(states()))
    }

    @Test
    fun restartsOnlyServicesWhoseAppIsRunning() {
        val finder = "com.rohitvarma.finder/.FinderScreenService"
        val date = "com.rohitvarma.statusbardate/com.rohitvarma.statusbardate.DateOverlayService"
        assertEquals(listOf(finder), companionsToRestart(listOf(finder, date), setOf("com.rohitvarma.finder")))
        assertEquals(emptyList<String>(), companionsToRestart(listOf(date), emptySet()))
    }

    @Test
    fun aClockSetBackDoesNotBlockChecks() {
        assertEquals(true, elapsedAtLeast(since = 0L, interval = 1_000L, now = 5_000L))
        assertEquals(false, elapsedAtLeast(since = 4_500L, interval = 1_000L, now = 5_000L))
        assertEquals(true, elapsedAtLeast(since = 4_000L, interval = 1_000L, now = 5_000L))
        // Recorded after the clock was set back: in the future, so due now.
        assertEquals(true, elapsedAtLeast(since = 9_000L, interval = 1_000L, now = 5_000L))
    }

    @Test
    fun normalizesShortForm() {
        assertEquals(
            "com.rohitvarma.finder/com.rohitvarma.finder.FinderScreenService",
            normalizeComponent("com.rohitvarma.finder/.FinderScreenService"),
        )
        assertEquals(
            "com.rohitvarma.finder/com.rohitvarma.finder.FinderScreenService",
            normalizeComponent("com.rohitvarma.finder/com.rohitvarma.finder.FinderScreenService"),
        )
    }
}
