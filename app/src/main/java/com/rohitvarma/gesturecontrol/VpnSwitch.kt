package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.Log
import androidx.core.content.edit

/**
 * The two VPN apps Quick Controls can switch with one tap. Android runs one VPN at a time, so
 * starting one makes Android revoke the other; a tap on the one that is on turns it off. Both
 * apps take an explicit broadcast for this (what Tasker uses): Tailscale's IPNReceiver, and
 * AdGuard's AutomationReceiver, which only obeys with Automation on in AdGuard's settings and,
 * if one is set there, its password.
 */
internal enum class VpnApp(
    val item: QuickControlItem,
    val packageName: String,
    val label: String,
    // A hint of the app's own colour for the tile while it is on.
    val tint: Int,
) {
    TAILSCALE(QuickControlItem.TAILSCALE, "com.tailscale.ipn", "Tailscale", 0xFF7F9CF5.toInt()),
    ADGUARD(QuickControlItem.ADGUARD, "com.adguard.android", "AdGuard", 0xFF67B279.toInt());

    fun intent(context: Context, on: Boolean): Intent = when (this) {
        TAILSCALE -> Intent(if (on) "com.tailscale.ipn.CONNECT_VPN" else "com.tailscale.ipn.DISCONNECT_VPN")
            .setClassName(packageName, "com.tailscale.ipn.IPNReceiver")
        // AdGuard 4.14.2 runs an automation action by its own name ("start", "stop"): with
        // "com.adguard.android.START" it accepted the command and did nothing. That only seemed
        // to work while AdGuard was paused by another VPN, whose recovery started it again.
        ADGUARD -> Intent(if (on) "start" else "stop")
            .setClassName(packageName, "com.adguard.android.receiver.AutomationReceiver")
            // AdGuard ignores a command without its Automation password; "quiet" skips its toast.
            .putExtra("password", VpnSwitch.adGuardPassword(context).orEmpty())
            .putExtra("quiet", true)
    }

    fun installed(context: Context): Boolean =
        runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.isSuccess

    companion object {
        fun of(item: QuickControlItem): VpnApp? = entries.firstOrNull { it.item == item }
    }
}

internal object VpnSwitch {
    private const val TAG = "GestureVpnSwitch"

    // Kept in a file of its own, so a settings backup or QR code never carries the password.
    private const val PREFERENCES = "vpn_switch"
    private const val KEY_ADGUARD_PASSWORD = "adguard_automation_password"

    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun adGuardPassword(context: Context): String? =
        preferences(context).getString(KEY_ADGUARD_PASSWORD, null)?.takeIf { it.isNotEmpty() }

    fun setAdGuardPassword(context: Context, value: String) {
        preferences(context).edit { putString(KEY_ADGUARD_PASSWORD, value) }
    }

    /** Asks [app] to turn its VPN on or off; false if Android wouldn't deliver the broadcast. */
    fun send(context: Context, app: VpnApp, on: Boolean): Boolean =
        runCatching {
            context.sendBroadcast(app.intent(context, on))
            Log.i(TAG, "Asked ${app.label} to turn ${if (on) "on" else "off"}")
        }.onFailure { Log.w(TAG, "Couldn't ask ${app.label} to switch", it) }.isSuccess

    /** The package whose VPN is up now, or null; read straight from Connectivity. */
    @Suppress("DEPRECATION")
    fun vpnOwner(context: Context): String? = runCatching {
        val manager = context.getSystemService(android.net.ConnectivityManager::class.java)
        manager.allNetworks.firstNotNullOfOrNull { network ->
            if (manager.getNetworkCapabilities(network)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) != true) {
                null
            } else {
                manager.getNetworkInfo(network)?.extraInfo?.removePrefix("VPN:")?.trim()?.takeIf { it.isNotEmpty() }
            }
        }
    }.getOrNull()

    /** Whether any VPN is up now, whoever owns it. */
    @Suppress("DEPRECATION")
    fun vpnUp(context: Context): Boolean = runCatching {
        val manager = context.getSystemService(android.net.ConnectivityManager::class.java)
        manager.allNetworks.any { network ->
            manager.getNetworkCapabilities(network)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true
        }
    }.getOrDefault(false)

    /**
     * Whether AdGuard has to be stopped before [app] turns on or off, so its command (and its
     * Automation password) is needed. AdGuard's own tile always needs it. Another app's tile needs
     * it only to turn on while AdGuard is known to hold the VPN: pushed out by Android alone,
     * AdGuard takes the VPN back about 4 s later. With AdGuard installed but idle there is nothing
     * to stop (a new phone has no password yet: it is never in a backup, and Tailscale's tile
     * refused to work there, 2026-11-29). A VPN whose owner Android won't name is not taken for
     * AdGuard's (it may be OpenVPN's): the switch goes ahead, and if AdGuard does take the VPN
     * back, it is then named and the next tap asks for the password.
     */
    fun adGuardMustStop(app: VpnApp, on: Boolean, adGuardInstalled: Boolean, vpnOwner: String?): Boolean = when {
        app == VpnApp.ADGUARD -> true
        !on || !adGuardInstalled -> false
        else -> vpnOwner == VpnApp.ADGUARD.packageName
    }

    /** [icon] in grey and faded, for a tile that is off. */
    fun greyed(icon: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(icon.width, icon.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            alpha = 150
        }
        Canvas(out).drawBitmap(icon, 0f, 0f, paint)
        return out
    }
}
