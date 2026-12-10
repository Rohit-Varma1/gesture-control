package com.rohitvarma.gesturecontrol

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Narrow, signature-protected entry point for Rohit's companion apps.
 *
 * GestureControl continues to own the visual task-switcher UI and its Shiiki backend. Callers can
 * only ask the already-connected Accessibility service to display that existing UI.
 */
class ExternalVisualRecentsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val accepted = intent?.action == ACTION_SHOW_VISUAL_RECENTS &&
            AccessibilityServiceRuntime.showVisualTaskSwitcher()
        setResultCode(if (accepted) Activity.RESULT_OK else Activity.RESULT_CANCELED)
    }

    companion object {
        const val ACTION_SHOW_VISUAL_RECENTS =
            "com.rohitvarma.gesturecontrol.action.SHOW_VISUAL_RECENTS"
        const val PERMISSION_SHOW_VISUAL_RECENTS =
            "com.rohitvarma.gesturecontrol.permission.SHOW_VISUAL_RECENTS"
    }
}
