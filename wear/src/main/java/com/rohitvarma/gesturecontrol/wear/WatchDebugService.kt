package com.rohitvarma.gesturecontrol.wear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.google.android.gms.wearable.Wearable
import java.io.DataInputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Brings the watch onto Wi-Fi (asking for a Wi-Fi network keeps it up even while the phone is
 * near over Bluetooth, when Wear OS would otherwise let it go), turns wireless debugging on, finds
 * the port adbd is listening on, and tells the phone "ip:port". It keeps Wi-Fi up until the phone
 * says stop, or for [HOLD_MILLIS].
 */
class WatchDebugService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    // Bumped by every network change: a search still running for an earlier network gives up, so
    // a reconnection never waits behind it (on 2026-10-14 a sweep of the old address, with Wi-Fi
    // gone, held the watch's answer back for minutes).
    @Volatile
    private var generation = 0
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var phoneNode: String? = null
    private var reported: String? = null
    @Volatile
    private var lastIp: String? = null
    private val stopLater = Runnable { stopSelf() }
    // With its screen off the watch looks for networks only every minute or two: in a field
    // test it took 5 s to 2 min to find the phone's hotspot, twice not within a
    // minute, and it joined within 3 s whenever its Wi-Fi settings were open (they scan). So while
    // it has no Wi-Fi the helper asks for scans itself, for [SCAN_FOR_MILLIS] after each ask.
    private var scanUntil = 0L
    private val scanTick = object : Runnable {
        override fun run() {
            if (lastIp != null || SystemClock.elapsedRealtime() > scanUntil) return
            scan()
            main.postDelayed(this, SCAN_EVERY_MILLIS)
        }
    }
    // Wi-Fi held off by Wear OS although the helper asked for it (Battery Saver, a mode): take it
    // over too. Checked a moment after asking, once the radio has had time to come on.
    private val checkRadio = Runnable {
        val state = getSystemService(WifiManager::class.java)?.wifiState
        if (callback != null && (state == WifiManager.WIFI_STATE_DISABLED || state == WifiManager.WIFI_STATE_DISABLING)) takeOverWifi("held off")
    }
    // Wireless debugging moves to a new port whenever it restarts (the watch left Wi-Fi and came
    // back, or it was switched off and on): check now and then that the port the phone has still
    // answers, and tell the phone the new one when it doesn't.
    private val checkPort = object : Runnable {
        override fun run() {
            val ip = lastIp
            // "ip:0": the phone found the port by asking; a new one comes with the next Wi-Fi change.
            val port = reported?.takeIf { !it.startsWith("error:") }?.substringAfterLast(':')?.toIntOrNull()
            if (port == 0) {
                main.postDelayed(this, PORT_CHECK_MILLIS)
                return
            }
            val gen = generation
            // Only on a live network, and not while a search is already under way.
            if (ip != null && !searching) worker.execute {
                if (gen == generation && (port == null || !isAdb(ip, port))) {
                    reported = null
                    report(ip, gen)
                }
            }
            main.postDelayed(this, PORT_CHECK_MILLIS)
        }
    }

    @Volatile
    private var searching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == WatchDebug.STOP) {
            // Switched off on the phone: wireless debugging goes off too, and Wi-Fi is let go
            // (onDestroy), so nothing is left using the battery. The next tap turns both back on.
            runCatching { Settings.Global.putInt(contentResolver, ADB_WIFI_ENABLED, 0) }
                .onFailure { Log.w(TAG, "Could not turn wireless debugging off", it) }
            stopSelf()
            // A stop can arrive with no session running (the process was gone): Wi-Fi taken over
            // in an earlier one still goes back.
            giveWifiBack(this)
            return START_NOT_STICKY
        }
        startInForeground()
        intent?.getStringExtra(WatchDebug.EXTRA_NODE)?.let { phoneNode = it }
        Log.i(TAG, "Start (${if (callback == null) "new" else "running"})")
        if (callback == null) say("status:Watch is switching Wi-Fi and debugging on")
        // Rohit usually keeps the watch's Wi-Fi switched off: the tap means "on for now".
        val switch = Settings.System.getString(contentResolver, WIFI_SWITCH) ?: "on"
        if (switch != "on") takeOverWifi("switched $switch")
        main.removeCallbacks(checkRadio)
        main.postDelayed(checkRadio, RADIO_CHECK_MILLIS)
        main.removeCallbacks(stopLater)
        main.postDelayed(stopLater, HOLD_MILLIS)
        main.removeCallbacks(checkPort)
        main.postDelayed(checkPort, PORT_CHECK_MILLIS)
        val cm = getSystemService(ConnectivityManager::class.java)
        if (callback == null) {
            val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                    val ip = properties.linkAddresses.map { it.address }.filterIsInstance<Inet4Address>().firstOrNull()?.hostAddress ?: return
                    // The same address again (an IPv6 address arriving, say): a search already
                    // running for it carries on. On 2026-10-15 three of these in 3 s restarted it.
                    if (ip == lastIp && searching) return
                    // Back on Wi-Fi: debugging restarts on a new port (or is off), so look again.
                    val gen = ++generation
                    lastIp = ip
                    worker.execute {
                        reported = null
                        report(ip, gen)
                    }
                }

                override fun onLost(network: Network) {
                    // Nothing to look for until Wi-Fi is back; stop any search for this one, and
                    // look for a network at once (the phone's hotspot went off and on, say).
                    generation++
                    lastIp = null
                    main.post { scanForAWhile() }
                }
            }
            callback = cb
            cm.requestNetwork(request, cb)
            if (wifiIp(cm) == null) scanForAWhile()
        } else {
            // Asked again (a new tap, or the phone's hotspot came up): answer fresh. A search still
            // running for the address the watch has now carries on and answers (on 2026-10-15 the
            // phone's second ask threw away a search 9 s in); one for an old address is dropped
            // (on 2026-10-14 a search left running since a field test held a tap unanswered).
            reported = null
            val ip = wifiIp(cm)
            Log.i(TAG, "Asked again; Wi-Fi ${ip ?: "not up"}${if (ip != null && ip == lastIp && searching) ", search already running" else ""}")
            if (ip != null && ip == lastIp && searching) {
                // The running search sends its answer, as [reported] was cleared.
            } else if (ip != null) {
                val gen = ++generation
                worker.execute { report(ip, gen) }
            } else {
                generation++
                // Asked again because the phone's hotspot has just come up: look for it now.
                say("status:Watch is looking for Wi-Fi")
                scanForAWhile()
            }
        }
        return START_STICKY
    }

    private fun scanForAWhile() {
        scanUntil = SystemClock.elapsedRealtime() + SCAN_FOR_MILLIS
        main.removeCallbacks(scanTick)
        main.post(scanTick)
    }

    private fun scan() {
        // Needs location (granted once over adb, with background location since this runs from a
        // foreground service of another type) and allows four scans in two minutes.
        @Suppress("DEPRECATION")
        val started = runCatching { getSystemService(WifiManager::class.java).startScan() }
            .onFailure { Log.w(TAG, "Wi-Fi scan not allowed", it) }
            .getOrDefault(false)
        Log.i(TAG, if (started) "Wi-Fi scan started" else "Wi-Fi scan refused (location off, idle, or four in two minutes)")
    }

    /**
     * Turns Wi-Fi on while Wear OS would keep it off. Wear OS has its own Wi-Fi switch (System
     * `clockwork_wifi_setting`, which an app may not write) and a mediator that turns the radio on
     * and off by it, by Battery Saver and modes. With the Global [MEDIATOR_OFF] set the mediator
     * turns Wi-Fi on and stops deciding; set back to 0 it decides again, and Wi-Fi goes off if the
     * switch is off (read from wear-service.jar's WearWifiMediator; on the Pixel Watch 3 on
     * 2026-10-14 Wi-Fi was on and joined 10 s after, off again 3 s after it was cleared). Given
     * back on stop, after the hold, and at boot if the helper died holding it.
     */
    private fun takeOverWifi(why: String) {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_TOOK_WIFI, false)) return
        if (Settings.Global.getInt(contentResolver, MEDIATOR_OFF, 0) != 0) return
        val done = runCatching { Settings.Global.putInt(contentResolver, MEDIATOR_OFF, 1) }
            .onFailure { Log.w(TAG, "Could not switch Wi-Fi on", it) }
            .getOrDefault(false)
        Log.i(TAG, "Wi-Fi $why: ${if (done) "switched on for now" else "could not switch it on"}")
        if (!done) {
            say("error:The watch's Wi-Fi is off and the watch helper may not switch it on (grant WRITE_SECURE_SETTINGS once)")
            return
        }
        prefs.edit().putBoolean(KEY_TOOK_WIFI, true).commit()
        say("status:Watch Wi-Fi was off: switching it on for now")
        scanForAWhile()
    }

    private fun report(ip: String, gen: Int) {
        if (gen != generation) return
        lastIp = ip
        searching = true
        try {
            reportNow(ip, gen)
        } catch (_: InterruptedException) {
            // Stopped while it searched (the service is going): nothing to report. Left uncaught,
            // this ended the whole process on 2026-10-15.
        } finally {
            searching = false
        }
    }

    private fun reportNow(ip: String, gen: Int) {
        Log.i(TAG, "Looking for the debugging port on $ip")
        val enabled = runCatching { Settings.Global.putInt(contentResolver, ADB_WIFI_ENABLED, 1) }
            .onFailure { Log.w(TAG, "Could not turn wireless debugging on", it) }
            .getOrDefault(false)
        // The port: 5555 when adbd was put there (`adb tcpip 5555`); otherwise the phone asks the
        // watch's own announcement for it ("ip:0", WatchPort on the phone). The watch can't find
        // it by itself (2026-10-15): its searches for the announcement go to the phone, where
        // Android 17 asked Rohit to pick the device, or don't hear the watch's own; apps may not
        // look up the adb service; and trying every port took 26 to 60 s.
        val port = 5555.takeIf { isAdb(ip, it) }
        if (gen != generation) return
        val message = when {
            port != null -> "$ip:$port"
            !enabled && Settings.Global.getInt(contentResolver, ADB_WIFI_ENABLED, 0) != 1 ->
                "error:Wireless debugging is off and the watch may not turn it on (grant WRITE_SECURE_SETTINGS once)"
            else -> "$ip:0"
        }
        if (message == reported) return
        reported = message
        say(message)
    }

    private fun wifiIp(cm: ConnectivityManager): String? = runCatching {
        @Suppress("DEPRECATION")
        cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
            ?.let { cm.getLinkProperties(it) }?.linkAddresses?.map { it.address }?.filterIsInstance<Inet4Address>()?.firstOrNull()?.hostAddress
    }.getOrNull()

    /** Sends [message] to the phone ("ip:port", "error:...", or "status:..." while it works), off the main thread. */
    private fun say(message: String) {
        Thread {
            Log.i(TAG, "Telling the phone $message")
            val nodes = phoneNode?.let { listOf(it) } ?: runCatching {
                com.google.android.gms.tasks.Tasks.await(Wearable.getNodeClient(this).connectedNodes, 5, TimeUnit.SECONDS).map { it.id }
            }.getOrDefault(emptyList())
            nodes.forEach { node ->
                runCatching {
                    com.google.android.gms.tasks.Tasks.await(
                        Wearable.getMessageClient(this).sendMessage(node, WatchDebug.ADDRESS, message.toByteArray()),
                        5, TimeUnit.SECONDS,
                    )
                }.onFailure { Log.w(TAG, "Could not reach the phone", it) }
            }
        }.start()
    }

    /** Whether adbd answers on [port]: it replies to a CONNECT with STLS, AUTH or CNXN. */
    private fun isAdb(ip: String, port: Int): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), 800)
            socket.soTimeout = 1_500
            val payload = "host::\u0000".toByteArray()
            val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            val cnxn = 0x4e584e43
            header.putInt(cnxn).putInt(0x01000001).putInt(256 * 1024).putInt(payload.size)
                .putInt(payload.sumOf { it.toInt() and 0xff }).putInt(cnxn xor -1)
            socket.getOutputStream().apply { write(header.array()); write(payload); flush() }
            val reply = ByteArray(24)
            DataInputStream(socket.getInputStream()).readFully(reply)
            val command = ByteBuffer.wrap(reply).order(ByteOrder.LITTLE_ENDIAN).int
            command == 0x534c5453 || command == 0x48545541 || command == cnxn
        }
    }.getOrDefault(false)

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Watch debugging", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Watch debugging")
            .setContentText("Wi-Fi kept on for your computer")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onDestroy() {
        main.removeCallbacks(stopLater)
        main.removeCallbacks(checkPort)
        main.removeCallbacks(scanTick)
        main.removeCallbacks(checkRadio)
        callback?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        callback = null
        worker.shutdownNow()
        giveWifiBack(this)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "GestureWatchDebug"
        private const val ADB_WIFI_ENABLED = "adb_wifi_enabled"
        private const val WIFI_SWITCH = "clockwork_wifi_setting"
        private const val MEDIATOR_OFF = "cw_disable_wifimediator"
        private const val PREFS = "watch_debug"
        private const val KEY_TOOK_WIFI = "took_wifi"
        private const val SCAN_FOR_MILLIS = 120_000L
        private const val SCAN_EVERY_MILLIS = 12_000L
        private const val RADIO_CHECK_MILLIS = 5_000L

        /** Hands Wi-Fi back to Wear OS if [takeOverWifi] took it; Wi-Fi then follows the switch again. */
        fun giveWifiBack(context: Context) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(KEY_TOOK_WIFI, false)) return
            runCatching { Settings.Global.putInt(context.contentResolver, MEDIATOR_OFF, 0) }
                .onSuccess { Log.i(TAG, "Wi-Fi handed back to the watch's switch") }
                .onFailure { Log.w(TAG, "Could not hand Wi-Fi back", it) }
            prefs.edit().putBoolean(KEY_TOOK_WIFI, false).commit()
        }

        private const val CHANNEL = "watch_debug"
        private const val NOTIFICATION_ID = 7
        private const val HOLD_MILLIS = 3L * 60 * 60 * 1000
        private const val PORT_CHECK_MILLIS = 20_000L
    }
}
