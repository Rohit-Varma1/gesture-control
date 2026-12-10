package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDoubleTapOnAppsTest {
    private val launcher = "com.google.android.apps.nexuslauncher"

    @Test
    fun `history answers what was in front at a moment`() {
        val history = ForegroundHistory()
        history.note(launcher, 1_000L)
        // His Gmail double tap: first tap at 2_000, Gmail's window heard of at 2_250.
        history.note("com.google.android.gm", 2_250L)

        assertNull(history.at(999L))
        assertEquals(launcher, history.at(2_000L))
        assertEquals(launcher, history.at(2_249L))
        assertEquals("com.google.android.gm", history.at(2_250L))
        assertEquals("com.google.android.gm", history.at(9_000L))
    }

    @Test
    fun `history ignores repeats and keeps only the last few`() {
        val history = ForegroundHistory(capacity = 2)
        history.note("a", 1L)
        history.note("a", 5L)
        assertEquals("a", history.at(3L))
        history.note("b", 10L)
        history.note("c", 20L)
        // "a" has been dropped, so nothing is known before "b".
        assertNull(history.at(3L))
        assertEquals("b", history.at(15L))
    }

    @Test
    fun `top task is Home when the launcher's root task comes first`() {
        // Home's root task line names no package (its nested task does); only "home" matters.
        assertTrue(parseTopTask(dump(homeFirst = true))!!.home)
    }

    @Test
    fun `top task names the app opened over Home, also behind the lock screen`() {
        val top = parseTopTask(dump(homeFirst = false))
        assertFalse(top!!.home)
        assertEquals("com.google.android.gm", top.packageName)
    }

    @Test
    fun `a picture in picture task above everything is skipped`() {
        val pinned = "  * Task{1a2b3c #14000 type=standard A=10300:com.google.android.apps.maps " +
            "U=0 visible=true visibleRequested=true mode=pinned translucent=false sz=1}\n"
        val output = dump(homeFirst = true).replaceFirst(
            "Display #0 (activities from top to bottom):\n",
            "Display #0 (activities from top to bottom):\n$pinned",
        )
        assertTrue(parseTopTask(output)!!.home)
    }

    @Test
    fun `nothing readable gives no top task`() {
        assertNull(parseTopTask(""))
        assertNull(parseTopTask("ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)\n"))
    }

    @Test
    fun `the switches are offered on Pixel OPPO and Samsung without enabling other brands`() {
        assertTrue(homeDoubleTapLockSupported("Google", "google"))
        assertTrue(homeDoubleTapLockSupported("OPPO", "OPPO"))
        assertTrue(homeDoubleTapLockSupported("samsung", "samsung"))
        assertTrue(homeDoubleTapLockSupported("SAMSUNG", "other"))
        assertTrue(homeDoubleTapLockSupported("other", "Samsung"))
        assertFalse(homeDoubleTapLockSupported("OnePlus", "OnePlus"))
        assertFalse(homeDoubleTapLockSupported("realme", "realme"))
        assertFalse(homeDoubleTapLockSupported("unknown", "unknown"))
    }

    @Test
    fun `the Oppo's task list is read as on the Pixel`() {
        // As the Oppo Find X9 prints it (ColorOS 16, Android 16), cut down: Gesture Control in front, Home behind.
        val output = "ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)\n" +
            "Display #0 (activities from top to bottom):\n" +
            "  * Task{c9275b2 #16145 type=standard A=10058:com.rohitvarma.gesturecontrol U=0 visible=true " +
            "visibleRequested=true mode=fullscreen translucent=false sz=3}\n" +
            "    topResumedActivity=ActivityRecord{15537293 u0 com.rohitvarma.gesturecontrol/.MainActivity t16145}\n" +
            "  * Task{68ded0c #1 type=home U=0 visible=false visibleRequested=false mode=fullscreen " +
            "translucent=true sz=1}\n"
        val top = parseTopTask(output)!!
        assertFalse(top.home)
        assertEquals("com.rohitvarma.gesturecontrol", top.packageName)
        assertEquals("com.rohitvarma.gesturecontrol", parseTopResumedPackageName(output))
    }

    @Test
    fun `the Fold's root task lines distinguish Home from an app behind the lock screen`() {
        // Root/nested task lines captured on Rohit's Fold 8 (Android 17), asleep, 2026-11-12.
        // Check both stacking orders; visibility alone must not turn a covered app into Home.
        val home = """
            |  * Task{f469c24 #1 type=home U=0 visible=true visibleRequested=false mode=fullscreen translucent=false sz=1}
            |    * Task{5d4a75 #8 type=home I=com.sec.android.app.launcher/.activities.LauncherActivity U=0 rootTaskId=1 visible=true visibleRequested=false mode=fullscreen translucent=false sz=1}
            |""".trimMargin()
        val app = "  * Task{697ab4e #6593 type=standard A=10499:com.rohitvarma.gesturecontrol " +
            "U=0 visible=false visibleRequested=false mode=fullscreen translucent=true sz=1}\n"
        val header = "ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)\n" +
            "Display #0 (activities from top to bottom):\n"

        assertTrue(parseTopTask(header + home + app)!!.home)
        assertEquals(TopTask(home = false, packageName = "com.rohitvarma.gesturecontrol"),
            parseTopTask(header + app + home))
    }

    /** As the Pixel 11 Pro prints it (Android 17), cut down. */
    private fun dump(homeFirst: Boolean): String {
        val home = """
            |  * Task{9ef595 #1 type=home U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
            |    fullscreenRequestAllowMode=NONE
            |    * Task{54b514c #2 type=home I=com.google.android.apps.nexuslauncher/.NexusLauncherActivity U=0 rootTaskId=1 visible=true visibleRequested=true mode=fullscreen translucent=false sz=2}
            |      isSleeping=false
            |      topResumedActivity=ActivityRecord{247168383 u0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity t2}
            |""".trimMargin()
        val gmail = """
            |  * Task{31530ca #13914 type=standard A=10239:com.google.android.gm U=0 visible=false visibleRequested=false mode=fullscreen translucent=true sz=1}
            |    isSleeping=false
            |""".trimMargin()
        return "ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)\n" +
            "Display #0 (activities from top to bottom):\n" +
            (if (homeFirst) "$home\n$gmail\n" else "$gmail\n$home\n")
    }
}
