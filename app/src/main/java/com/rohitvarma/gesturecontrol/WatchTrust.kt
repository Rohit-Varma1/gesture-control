package com.rohitvarma.gesturecontrol

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.util.Log
import androidx.core.content.ContextCompat
import java.text.DateFormat
import java.util.Date

/**
 * The phone's notification when the watch no longer trusts the Mac's adb key (the Watch relay
 * saw it turn the Mac away, see [WatchTrustCheck]), with the way back: open pairing on the watch,
 * then copy the `adb pair` command for the relayed pairing port.
 */
internal object WatchTrust {
    private const val TAG = "GestureWatchHelper"
    private const val CHANNEL = "watch_trust"
    private const val NOTIFICATION_ID = 72031
    const val ACTION_OPEN = "com.rohitvarma.gesturecontrol.WATCH_TRUST_OPEN"
    const val ACTION_COPY = "com.rohitvarma.gesturecontrol.WATCH_TRUST_COPY"
    const val EXTRA_TEXT = "text"
    const val TITLE = "Watch no longer trusts the Mac: pair again"

    /** Set by Quick Controls: opens pairing on the watch and relays its pairing port. */
    @Volatile
    var onOpenOnWatch: (() -> Unit)? = null

    fun refused(context: Context, times: Int, since: Long) {
        val at = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(since))
        val day = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(since))
        post(
            context,
            TITLE,
            (
                if (times > 0) {
                    "The watch turned the Mac away $times times since $at, so adb connect fails. "
                } else {
                    // Remembered from an earlier session: said as soon as the tile is on.
                    "Last time ($day, $at) the watch turned the Mac away, and it hasn't let it in since. "
                }
                ) +
                "Tap Open on watch: the pairing command to copy appears here " +
                "(or on the watch: Settings, Developer options, Wireless debugging, Pair new device).",
            open = true,
        )
    }

    fun opening(context: Context) = post(
        context,
        TITLE,
        "Opening pairing on the watch… If its pairing reader is off, tap Wireless debugging, then Pair new device there.",
        open = true,
    )

    /** The command to copy: with the code when the watch's reader sent it, else the code to add by hand. */
    fun pairCommand(pairAddress: String, connectAddress: String, code: String?): String =
        if (code != null) "adb pair $pairAddress $code && adb connect $connectAddress" else "adb pair $pairAddress "

    fun pairReady(context: Context, pairAddress: String, connectAddress: String, code: String?) = post(
        context,
        if (code != null) "Watch pairing ready: copy the command" else "Watch pairing open: run adb pair on the Mac",
        if (code != null) {
            "Run on the Mac (Copy below):\n${pairCommand(pairAddress, connectAddress, code)}\nThe code works while the watch shows it."
        } else {
            "On the Mac run: adb pair $pairAddress <6-digit code on the watch>\nthen: adb connect $connectAddress"
        },
        open = false,
        copy = pairCommand(pairAddress, connectAddress, code),
    )

    fun pairNotFound(context: Context) = post(
        context,
        TITLE,
        "The watch's pairing screen didn't show up within 3 minutes. On the watch: Settings, Developer options, " +
            "Wireless debugging, Pair new device, then tap Open on watch again.",
        open = true,
    )

    fun trusted(context: Context) {
        val manager = manager(context) ?: return
        manager.notify(
            NOTIFICATION_ID,
            builder(context)
                .setContentTitle("Mac connected to the watch again")
                .setTimeoutAfter(20_000L)
                .build(),
        )
    }

    fun clear(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun post(context: Context, title: String, text: String, open: Boolean, copy: String? = null) {
        val manager = manager(context) ?: return
        val notification = builder(context)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOnlyAlertOnce(true)
            .apply {
                if (open) addAction(action(context, ACTION_OPEN, "Open on watch", null, 1))
                if (copy != null) addAction(action(context, ACTION_COPY, "Copy pair command", copy, 2))
            }
            .build()
        manager.notify(NOTIFICATION_ID, notification)
        // The pairing code stays out of the log.
        Log.i(TAG, "Notified: $title / ${text.replace(Regex("""\b\d{6}\b"""), "######")}")
    }

    private fun manager(context: Context): NotificationManager? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "No notification permission: can't say the watch turned the Mac away")
            return null
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return null
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Watch debugging", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When the watch no longer accepts the Mac for adb, and how to pair again"
            },
        )
        return manager
    }

    private fun builder(context: Context) = Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification_update)
        .setCategory(Notification.CATEGORY_STATUS)

    private fun action(context: Context, action: String, label: String, text: String?, code: Int): Notification.Action {
        val intent = Intent(context, WatchTrustReceiver::class.java).setAction(action).putExtra(EXTRA_TEXT, text)
        val pending = PendingIntent.getBroadcast(context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(null as Icon?, label, pending).build()
    }
}

class WatchTrustReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WatchTrust.ACTION_OPEN -> {
                val open = WatchTrust.onOpenOnWatch
                if (open != null) {
                    open()
                } else {
                    // Quick Controls isn't running: at least open the screen on the watch.
                    val app = context.applicationContext
                    val pending = goAsync()
                    Thread {
                        runCatching { WatchHelper.pair(app) }
                        pending.finish()
                    }.start()
                }
            }
            WatchTrust.ACTION_COPY -> {
                val text = intent.getStringExtra(WatchTrust.EXTRA_TEXT) ?: return
                val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
                clipboard.setPrimaryClip(ClipData.newPlainText("adb pair", text))
                Log.i("GestureWatchHelper", "Copied the pair command")
            }
        }
    }
}
