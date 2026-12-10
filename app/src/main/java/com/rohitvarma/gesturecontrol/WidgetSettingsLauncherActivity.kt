package com.rohitvarma.gesturecontrol

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle

/**
 * Invisible hop that opens a placed widget's own settings screen, the panel's equivalent of the
 * launcher's long-press Customize. The overlay is a service and cannot receive activity results,
 * so this activity asks the panel's widget host to start the widget's configure screen, then
 * reopens the panel so the change is visible.
 */
class WidgetSettingsLauncherActivity : Activity() {
    companion object {
        const val EXTRA_APP_WIDGET_ID = "widget_panel_settings_widget_id"
        private const val REQUEST_RECONFIGURE_WIDGET = 7103
        private const val STATE_LAUNCHED = "settings_launched"
    }

    private var launched = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launched = savedInstanceState?.getBoolean(STATE_LAUNCHED) ?: false
        if (launched) return
        val appWidgetId = intent.getIntExtra(EXTRA_APP_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finishAndReopenPanel()
            return
        }
        launched = runCatching {
            WidgetPanelAppWidgetHost(this).startAppWidgetConfigureActivityForResult(
                this,
                appWidgetId,
                0,
                REQUEST_RECONFIGURE_WIDGET,
                null,
            )
        }.isSuccess
        if (!launched) finishAndReopenPanel()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_LAUNCHED, launched)
        super.onSaveInstanceState(outState)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // Saved or cancelled, the widget stays placed; reconfiguring never removes it.
        if (requestCode == REQUEST_RECONFIGURE_WIDGET) finishAndReopenPanel()
    }

    private fun finishAndReopenPanel() {
        sendBroadcast(
            Intent(GestureOverlayService.ACTION_QUICK_CONTROL_COMMAND)
                .setPackage(packageName)
                .putExtra(
                    GestureOverlayService.EXTRA_QUICK_CONTROL_COMMAND,
                    GestureOverlayService.COMMAND_SHOW_WIDGET_PANEL,
                ),
        )
        finish()
    }
}
