package com.rohitvarma.gesturecontrol

import android.content.ComponentName
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import rikka.shizuku.Shizuku

/**
 * Binds one Shiiki helper for a [HelperConnection]: replies are delivered on [mainHandler], and
 * unbinding always targets the exact connection that was bound.
 */
internal class ShizukuHelperBinding(
    private val args: Shizuku.UserServiceArgs,
    private val mainHandler: Handler,
) {
    private var connection: ServiceConnection? = null

    fun bind(callback: HelperConnection.Callback<IPrivilegedControlService>) {
        val candidate = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                onMain {
                    callback.connected(binder?.let(IPrivilegedControlService.Stub::asInterface))
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                onMain { callback.disconnected() }
            }
        }
        connection = candidate
        Shizuku.bindUserService(args, candidate)
    }

    // Always the next message, never inline: Shizuku calls every connection of a helper from one
    // loop over its set, and a reply that binds or unbinds right there changed that set mid-loop
    // (ConcurrentModificationException in ShizukuServiceConnection, 2026-10-17, when four parts of
    // Gesture Control reconnected to a restarted Visual Recents helper at once).
    private fun onMain(block: () -> Unit) {
        mainHandler.post(block)
    }

    fun unbind() {
        val bound = connection ?: return
        connection = null
        Shizuku.unbindUserService(args, bound, false)
    }

    /** Stops the helper process itself, not just this app's binding to it. */
    fun removeHelper() {
        runCatching { Shizuku.unbindUserService(args, null, true) }
    }

    /**
     * A connection that binds through this helper. [beforeBind] runs before every attempt,
     * including retries, and can decline (returning false) when Shiiki is stopped or not permitted;
     * the caller should then stop the connection.
     */
    fun connection(
        beforeBind: () -> Boolean = { true },
        onStateChanged: (HelperConnection.State) -> Unit,
    ): HelperConnection<IPrivilegedControlService> = HelperConnection(
        schedule = { task, delay -> mainHandler.postDelayed(task, delay) },
        cancel = { task -> mainHandler.removeCallbacks(task) },
        bind = { callback -> if (beforeBind()) bind(callback) },
        unbind = ::unbind,
        isAlive = { it.asBinder().pingBinder() },
        onStateChanged = onStateChanged,
    )
}
