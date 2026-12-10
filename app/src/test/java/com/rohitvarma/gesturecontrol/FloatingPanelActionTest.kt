package com.rohitvarma.gesturecontrol

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingPanelActionTest {
    @Test
    fun normalActionsDismissAnOpenFloatingPanelFirst() {
        listOf(
            GestureAction.BACK,
            GestureAction.HOME,
            GestureAction.RECENTS,
            GestureAction.PREVIOUS_APP,
            GestureAction.NOTIFICATION_PANEL,
            GestureAction.QUICK_SETTINGS_PANEL,
            GestureAction.LAUNCH_APP,
            GestureAction.VOLUME_PANEL,
            GestureAction.BRIGHTNESS_PANEL,
            GestureAction.ONE_HAND_CURSOR,
            GestureAction.LOCK_SCREEN,
        ).forEach { action ->
            assertTrue("$action should dismiss an open panel", action.closesFloatingPanelBeforeExecution())
        }
    }

    @Test
    fun panelActionsKeepTheirExistingToggleOrReplacementBehavior() {
        listOf(
            GestureAction.NONE,
            GestureAction.QUICK_CONTROL_PANEL,
            GestureAction.QUICK_APPS_PANEL,
            GestureAction.WIDGET_PANEL,
            GestureAction.TASK_SWITCHER_PANEL,
        ).forEach { action ->
            assertFalse("$action should be handled by panel launch logic", action.closesFloatingPanelBeforeExecution())
        }
    }

    @Test
    fun systemHomeAndScreenOffDismissFloatingPanels() {
        assertTrue(
            shouldDismissFloatingPanelForSystemBroadcast(Intent.ACTION_CLOSE_SYSTEM_DIALOGS),
        )
        assertTrue(
            shouldDismissFloatingPanelForSystemBroadcast(Intent.ACTION_SCREEN_OFF),
        )
        assertFalse(shouldDismissFloatingPanelForSystemBroadcast(Intent.ACTION_SCREEN_ON))
        assertFalse(shouldDismissFloatingPanelForSystemBroadcast(null))
    }
}
