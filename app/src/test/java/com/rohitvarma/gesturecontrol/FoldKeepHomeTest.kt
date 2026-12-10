package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldKeepHomeTest {
    // Lines in the format a Galaxy Fold prints (One UI 9, Android 17).
    private fun dump(wakefulness: String, reason: String, ago: Long) = """
        POWER MANAGER (dumpsys power)
          mWakefulness=$wakefulness
          mLastWakeTime=20400000 (150000 ms ago)
          mLastSleepTime=20550000 ($ago ms ago)
          mLastSleepReason=$reason
        mLastWakeReason=17
        mLastSleepReason=13
        mWakefulness=1
    """.trimIndent()

    private val home = TopTask(home = true, packageName = "com.sec.android.app.launcher")
    private val gmail = TopTask(home = false, packageName = "com.google.android.gm")

    @Test
    fun `reads the phone's own lines, not the display groups' numbers`() {
        assertEquals(FoldSleep("Dozing", "device_folded", 2021L), parseFoldSleep(dump("Dozing", "device_folded", 2021L)))
        assertEquals(FoldSleep(null, null, null), parseFoldSleep("nothing here"))
    }

    @Test
    fun `a fold onto an unlocked Home is woken, dozing or asleep`() {
        assertNull(foldWakeRejection(parseFoldSleep(dump("Dozing", "device_folded", 300L)), false, home))
        assertNull(foldWakeRejection(parseFoldSleep(dump("Asleep", "device_folded", 300L)), false, home))
    }

    @Test
    fun `the side key, a timeout and a lock are never woken`() {
        for (reason in listOf("power_button", "timeout", "application", "device_admin")) {
            assertNotNull(reason, foldWakeRejection(parseFoldSleep(dump("Asleep", reason, 300L)), false, home))
        }
    }

    @Test
    fun `an old fold, an awake phone, a locked phone and an app on top are left alone`() {
        assertNotNull(foldWakeRejection(parseFoldSleep(dump("Asleep", "device_folded", 5_001L)), false, home))
        assertNotNull(foldWakeRejection(parseFoldSleep(dump("Awake", "device_folded", 300L)), false, home))
        assertNotNull(foldWakeRejection(parseFoldSleep(dump("Asleep", "device_folded", 300L)), true, home))
        assertNotNull(foldWakeRejection(parseFoldSleep(dump("Asleep", "device_folded", 300L)), null, home))
        assertNotNull(foldWakeRejection(parseFoldSleep(dump("Asleep", "device_folded", 300L)), false, gmail))
        assertNotNull(foldWakeRejection(parseFoldSleep(dump("Asleep", "device_folded", 300L)), false, null))
        assertNotNull(foldWakeRejection(parseFoldSleep("unreadable"), false, home))
    }

    @Test
    fun `offered only on Samsung foldables`() {
        assertTrue(foldKeepHomeSupported("samsung", "samsung", hasHinge = true))
        assertFalse(foldKeepHomeSupported("samsung", "samsung", hasHinge = false))
        assertFalse(foldKeepHomeSupported("Google", "google", hasHinge = true))
        assertFalse(foldKeepHomeSupported("OPPO", "OPPO", hasHinge = false))
    }

    @Test
    fun `the quick read means what the dump says`() {
        assertNull(foldWakeRejection(foldSleepFromQuickRead(interactive = false, lastSleepReason = 13), false, home))
        // Side key (4) and timeout (2) sleeps, and a phone that is awake again.
        assertNotNull(foldWakeRejection(foldSleepFromQuickRead(false, 4), false, home))
        assertNotNull(foldWakeRejection(foldSleepFromQuickRead(false, 2), false, home))
        assertNotNull(foldWakeRejection(foldSleepFromQuickRead(true, 13), false, home))
        assertNotNull(foldWakeRejection(foldSleepFromQuickRead(false, 13), false, TopTask(home = false, packageName = null)))
    }

    @Test
    fun `the fold watch wakes only a sleep it saw happen, and only once the cover is the screen`() {
        assertEquals(FoldWatchStep.WAIT, foldWatchStep(sawAwake = false, interactive = true, coverIsScreen = false, millisSinceClosed = 0L))
        // Asleep 16 ms after the close, the cover not yet the screen: waking now stalled his cover for 3 s (vc 702).
        assertEquals(FoldWatchStep.WAIT, foldWatchStep(sawAwake = true, interactive = false, coverIsScreen = false, millisSinceClosed = 16L))
        assertEquals(FoldWatchStep.WAKE, foldWatchStep(sawAwake = true, interactive = false, coverIsScreen = true, millisSinceClosed = 220L))
        // Already asleep at the first look: an older fold or a lock. It stays asleep.
        assertEquals(FoldWatchStep.ALREADY_ASLEEP, foldWatchStep(sawAwake = false, interactive = false, coverIsScreen = true, millisSinceClosed = 0L))
        assertEquals(FoldWatchStep.UNKNOWN, foldWatchStep(sawAwake = true, interactive = null, coverIsScreen = false, millisSinceClosed = 5L))
    }

    @Test
    fun `an expired watch stays quiet however the phone is by then`() {
        // An app carried over to the cover: the phone never sleeps and the watch ends.
        assertEquals(FoldWatchStep.EXPIRED, foldWatchStep(sawAwake = true, interactive = true, coverIsScreen = false, millisSinceClosed = FOLD_WATCH_MILLIS))
        // The watch's thread came back six seconds late to a sleeping phone: no wake.
        assertEquals(FoldWatchStep.EXPIRED, foldWatchStep(sawAwake = true, interactive = false, coverIsScreen = true, millisSinceClosed = 6_000L))
    }

    @Test
    fun `after a failed early attempt a fresh screen-off notice still wakes Home, an old fold does not`() {
        // The notice's own read, with the real age from the dump: fresh fold, unlocked, Home on top.
        assertNull(foldWakeRejection(parseFoldSleep(dump("Dozing", "device_folded", 450L)), false, home))
        assertNotNull(foldWakeRejection(parseFoldSleep(dump("Dozing", "device_folded", 6_000L)), false, home))
    }

    @Test
    fun `the screen-off notice trusts the quick read only for a sleep the watch really saw`() {
        // The watch found the phone already asleep (an old fold), or looked late: nothing is remembered...
        assertFalse(foldSleepWasSeen(sawAwake = false, interactive = false, millisSinceClosed = 2L))
        assertFalse(foldSleepWasSeen(sawAwake = true, interactive = false, millisSinceClosed = 6_000L))
        assertFalse(foldSleepWasSeen(sawAwake = true, interactive = true, millisSinceClosed = 10L))
        // ...so the notice that follows reads the dump, whose real age keeps the old fold asleep.
        assertFalse(foldQuickReadTrusted(fromWatch = false, sleepSeenAt = 0L, now = 50_000L))
        assertNotNull(foldWakeRejection(parseFoldSleep(dump("Asleep", "device_folded", 40_000L)), false, home))
        // A sleep seen happen is remembered, and the notice 0.4 s later may use the quick read; 6 s later not.
        assertTrue(foldSleepWasSeen(sawAwake = true, interactive = false, millisSinceClosed = 16L))
        assertTrue(foldQuickReadTrusted(fromWatch = false, sleepSeenAt = 50_000L, now = 50_400L))
        assertFalse(foldQuickReadTrusted(fromWatch = false, sleepSeenAt = 50_000L, now = 56_000L))
        assertTrue(foldQuickReadTrusted(fromWatch = true, sleepSeenAt = 0L, now = 50_000L))
    }

    @Test
    fun `only the closed state starts the watch`() {
        assertTrue(foldStateIsClosed("CLOSED", 0))
        assertFalse(foldStateIsClosed("HALF_OPENED", 2))
        assertFalse(foldStateIsClosed("OPENED", 3))
        assertFalse(foldStateIsClosed("TENT", 1))
        assertTrue(foldStateIsClosed(null, 0))
        assertFalse(foldStateIsClosed(null, null))
    }

    @Test
    fun `search hides the switch on phones without it`() {
        assertTrue(SettingsSearchIndex.search("cover").any { it.title == FOLD_KEEP_HOME_TITLE })
        assertFalse(SettingsSearchIndex.search("cover", absentTitles = setOf(FOLD_KEEP_HOME_TITLE)).any { it.title == FOLD_KEEP_HOME_TITLE })
    }
}
