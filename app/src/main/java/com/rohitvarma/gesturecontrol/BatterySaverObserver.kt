package com.rohitvarma.gesturecontrol

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat

/** Follows Battery Saver (Android's low power mode), including changes made outside our panels. */
internal class BatterySaverObserver(
    private val context: Context,
    private val onChanged: (Boolean) -> Unit,
) {
    private val manager = context.getSystemService(PowerManager::class.java)
    private var registered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refresh()
    }

    fun refresh() {
        onChanged(manager?.isPowerSaveMode == true)
    }

    fun start() {
        if (!registered) {
            ContextCompat.registerReceiver(
                context, receiver,
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            registered = true
        }
        refresh()
    }

    fun stop() {
        if (!registered) return
        context.unregisterReceiver(receiver)
        registered = false
    }
}
