package com.rohitvarma.gesturecontrol.wear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Wearable
import java.util.concurrent.TimeUnit

/**
 * The phone saw this watch turn the Mac's adb away (it forgot the Mac's key) and Rohit asked to
 * pair again: open Developer options. Wear OS has no link straight to Wireless debugging (its page
 * is a fragment of the settings app with no action of its own, checked in the Pixel Watch 3's
 * settings app on 2026-10-30), so [WatchPairingReader], when switched on, taps the rest of the
 * way to "Pair new device" and sends the code and port to the phone: Rohit never has to read them
 * off the watch. Without it, the notification is the way in when Android won't open a screen.
 */
internal object WatchPairing {
    private const val TAG = "GestureWatchDebug"
    private const val CHANNEL = "watch_pairing"
    private const val NOTIFICATION_ID = 8
    private const val ACTIVE_MILLIS = 3L * 60 * 1000

    /** Until when (elapsedRealtime) the reader may walk Settings to the pairing code. */
    @Volatile
    var activeUntil = 0L
        private set

    @Volatile
    var phoneNode: String? = null
        private set

    fun active() = SystemClock.elapsedRealtime() < activeUntil

    fun finish() {
        activeUntil = 0L
    }

    fun open(context: Context, node: String?) {
        phoneNode = node ?: phoneNode
        activeUntil = SystemClock.elapsedRealtime() + ACTIVE_MILLIS
        // The watch is usually dozing: light the screen so Settings comes up and can be read.
        runCatching {
            @Suppress("DEPRECATION")
            context.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "GestureControl:pairing")
                .acquire(30_000L)
        }.onFailure { Log.w(TAG, "Could not wake the screen", it) }
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val started = runCatching { context.startActivity(intent) }
            .onFailure { Log.w(TAG, "Could not open Developer options", it) }
            .isSuccess
        val reader = WatchPairingReader.running
        Log.i(TAG, "Pair again: opened Developer options=$started, reader=${reader != null}")
        reader?.begin()
        if (reader != null) {
            // The reader walks to the code by itself; no need to ask Rohit to tap anything.
            context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Pair with the Mac", NotificationManager.IMPORTANCE_HIGH))
        val pending = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(
            NOTIFICATION_ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("Pair the Mac again")
                .setContentText("Developer options, Wireless debugging, Pair new device")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setTimeoutAfter(5L * 60 * 1000)
                .build(),
        )
    }

    /** Tells the phone what the watch's pairing screen shows ("pairing:<code>:<ip:port>"), off the main thread. */
    fun tellPhone(context: Context, message: String) {
        val app = context.applicationContext
        Thread {
            val nodes = phoneNode?.let { listOf(it) } ?: runCatching {
                Tasks.await(Wearable.getNodeClient(app).connectedNodes, 5, TimeUnit.SECONDS).map { it.id }
            }.getOrDefault(emptyList())
            nodes.forEach { node ->
                runCatching {
                    Tasks.await(Wearable.getMessageClient(app).sendMessage(node, WatchDebug.ADDRESS, message.toByteArray()), 5, TimeUnit.SECONDS)
                }.onFailure { Log.w(TAG, "Could not reach the phone", it) }
            }
            Log.i(TAG, "Told ${nodes.size} phone(s) the pairing details")
        }.start()
    }
}
