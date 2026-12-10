package com.rohitvarma.gesturecontrol

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

/** Read the effective system state, including changes made outside our panel. */
internal class DndStateObserver(
    private val context: Context,
    private val onChanged: (Boolean) -> Unit,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var registered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refresh()
    }

    fun refresh() {
        onChanged(manager.currentInterruptionFilter in setOf(
            NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            NotificationManager.INTERRUPTION_FILTER_ALARMS,
            NotificationManager.INTERRUPTION_FILTER_NONE,
        ))
    }

    fun start() {
        if (!registered) {
            ContextCompat.registerReceiver(
                context, receiver,
                IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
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
