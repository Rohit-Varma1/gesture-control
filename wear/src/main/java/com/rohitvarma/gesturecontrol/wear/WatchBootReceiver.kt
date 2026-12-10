package com.rohitvarma.gesturecontrol.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * A helper that died holding Wi-Fi on (see [WatchDebugService.giveWifiBack]) would leave Wear OS
 * keeping it on for good, the setting surviving a restart: hand it back at boot.
 */
class WatchBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) WatchDebugService.giveWifiBack(context)
    }
}
