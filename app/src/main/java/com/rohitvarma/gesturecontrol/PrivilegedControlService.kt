package com.rohitvarma.gesturecontrol

import android.annotation.SuppressLint
import android.net.wifi.WifiManager
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.WallpaperManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.media.AudioManager
import android.content.ComponentName
import android.media.session.MediaSession
import android.net.IIntResultListener
import android.net.ITetheringConnector
import android.net.TetheringManager
import android.os.Build
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.os.PersistableBundle
import android.os.Process
import android.os.ResultReceiver
import android.view.Display
import android.util.Log
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import androidx.core.graphics.drawable.toBitmap
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import rikka.shizuku.SystemServiceHelper

/** Runs as the Shizuku shell/root identity, not as the normal app UID. */
class PrivilegedControlService() : IPrivilegedControlService.Stub() {
    companion object {
        private const val TAG = "GesturePrivileged"
        // Waits for Accessibility to bind after Gesture Control updated itself; Android took
        // under half a second on the Fold when it worked.
        private const val SELF_UPDATE_BIND_WAIT_MILLIS = 10_000L
        private const val SELF_UPDATE_CHECK_HOLD_MILLIS = 300_000L
        // SurfaceFlinger's layer for the refresh rate overlay, present only while it shows.
        private const val REFRESH_RATE_OVERLAY_LAYER = "RefreshRateOverlay#"
        private const val LEFT_BACK_GESTURE_SCALE_KEY = "back_gesture_inset_scale_left"
        private const val RIGHT_BACK_GESTURE_SCALE_KEY = "back_gesture_inset_scale_right"
        private const val UNSET_SETTING = "null"
        private const val ACCESSIBILITY_RESTORE_ATTEMPTS = 3
        private const val SHELL_PACKAGE = "com.android.shell"
        /** SystemUI skips its clipboard preview for a shell clip carrying this extra. */
        private const val SUPPRESS_CLIPBOARD_OVERLAY = "com.android.systemui.SUPPRESS_CLIPBOARD_OVERLAY"
        private const val TETHERING_WIFI = 0
        private const val TETHER_ERROR_NO_ERROR = 0
        private const val CALLBACK_TIMEOUT_SECONDS = 7L
        private const val RECENT_TASK_FIELD_SEPARATOR = "\t"
        private const val MAX_RUNNING_SERVICES = 500
        private const val GOOGLE_MANUFACTURER = "Google"
        private const val OPLUS_BRIGHTNESS_MAX_PROPERTY = "sys.oplus.multibrightness"
        private const val OPLUS_BRIGHTNESS_MIN_PROPERTY = "sys.oplus.multibrightness.min"
        private const val OPLUS_DEFAULT_BRIGHTNESS_MAX = 4095
        private const val OPLUS_DEFAULT_BRIGHTNESS_MIN = 2
        private const val TASK_SNAPSHOT_RESOLUTION_HIGH = 1
        private const val TASK_SNAPSHOT_RESOLUTION_LOW = 2
        private const val TASK_SNAPSHOT_RESOLUTION_ANY = 3
        private const val WINDOWING_MODE_FREEFORM = 5
        private const val OPLUS_ZOOM_TASK_ID_FROM_RECENTS = "zoom_task_id"
        private const val OPLUS_ZOOM_LAUNCH_FLAGS = "android:activity.mZoomLaunchFlags"
        private const val OPLUS_FLOATING_WINDOW_FROM_RECENTS = 2
        private const val OPLUS_ACTIVITY_EXTRA = "androidx.activity.extra"
        private const val OPLUS_EXPECTED_NEW_TASK = "launcher_recents_expected_new_task"
        private const val SYSTEM_UI_SERVICE = "com.android.systemui/.SystemUIService"
        private const val SPLIT_POSITION_TOP_OR_LEFT = 0
        private val loggedTaskSnapshotApi = AtomicBoolean(false)
        const val MEDIA_SESSION_TOKENS_KEY = "tokens"
        private const val PER_USER_UID_RANGE = 100_000
        private const val ACTIVE_DEVICE_AUDIO = 0
        // A2DP, hearing aids, LE audio.
        private val AUDIO_PROFILES = listOf(2, 21, 22)
        // A2DP sink, headset, hands-free, LE audio (PACS), hearing aid.
        private val AUDIO_SINK_UUID_PREFIXES = listOf("0000110b", "00001108", "0000111e", "00001850", "0000fdf0")
        private const val WIFI_RADIO_OFF_WAIT_MILLIS = 1_000L
        private const val WIFI_RADIO_ON_WAIT_MILLIS = 600L
        private val NON_CARRIER_MERGED_SUB_ID = Regex("(?m)^\\s*mSubscriptionId\\s*=\\s*(-?\\d+)\\b")

        /**
         * Parses `dumpsys wifi` for `NonCarrierMergedNetworksStatusTracker`: Pixel's native dropdown
         * Wi-Fi toggle disables Wi-Fi via `startRestrictingAutoJoinToSubscriptionId(subId)` while
         * leaving `wifi_on=1` and `WifiManager.wifiState == WIFI_STATE_ENABLED`.
         * Returns true when a valid subscription ID (>= 0) is restricting non-carrier-merged Wi-Fi.
         */
        internal fun parseNonCarrierMergedRestricted(wifiDump: String): Boolean {
            val start = wifiDump.indexOf("NonCarrierMergedNetworksStatusTracker - Log Begin")
            if (start < 0) return false
            val end = wifiDump.indexOf("NonCarrierMergedNetworksStatusTracker - Log End", start)
            val section = if (end > start) wifiDump.substring(start, end) else wifiDump.substring(start)
            val subId = NON_CARRIER_MERGED_SUB_ID.find(section)?.groupValues?.get(1)?.toIntOrNull()
                ?: return false
            return subId >= 0
        }
    }

    private var serviceContext: Context? = null
    private val wifiAutoJoinLock = Any()
    @Volatile private var wifiAutoJoinRestricted: Boolean? = null
    @Volatile private var wifiAutoJoinCallbackRegistered = false
    @Volatile private var wifiAutoJoinCallbackAttempted = false
    private val screenRecorder by lazy { ShellScreenRecorder() }
    private val touchHold by lazy { TouchHold() }
    private val shareProtectionHold by lazy {
        TouchHold(
            touches = SettingsSwitchMarks("global", "disable_screen_share_protections_for_apps_and_notifications"),
            stateFile = java.io.File("/data/local/tmp/gesture_control_share_protection_hold"),
            name = "Screen-share protection off",
        )
    }
    @Volatile
    private var watchRelayListener: IWatchRelayListener? = null
    private val watchRelays = WatchRelays { state ->
        runCatching { watchRelayListener?.onWatchTrust(state) }
            .onFailure { android.util.Log.w("GestureWatchRelay", "Listener gone", it) }
    }
    private val oplusBrightnessRange: IntRange by lazy(::readOplusBrightnessRange)
    private val smallScreen by lazy { SmallScreenHolder { command -> runShellCommand(command) } }

    // The Accessibility list entry a restart has taken out and not yet put back. Whatever ends
    // this process puts it back first: on 2026-09-28 a helper was stopped during the 350 ms
    // between removal and restore, and Gesture Control stayed switched off.
    private val pendingRestartEntry = AtomicReference<String?>(null)

    @Keep
    constructor(context: Context) : this() {
        serviceContext = context
        // A hold left by a helper that ended mid-recording is put back now: only in Quick Controls' helper,
        // the one that holds it (Visual Recents' and the brightness panel's helpers run this class too, and
        // must not take a healthy recording's hold away when they start).
        if (isQuickControlHelper()) {
            touchHold.putBackLeftover()
            shareProtectionHold.putBackLeftover()
            // Register Android's live auto-join restriction callback early so isWifiEnabled() is instant.
            Thread({
                shellWifiManager()?.let(::ensureWifiAutoJoinTracking)
            }, "wifi-autojoin-init").apply {
                isDaemon = true
                start()
            }
        }
        HelperProcessWatchdog.start(context, beforeExit = {
            restorePendingRestart()
            smallScreen.stop("the helper is stopping")
            // A newer helper adopts a recording left running, but finishing it here is cleaner. Only Quick
            // Controls' helper records: another helper ending must not stop its recording.
            if (isQuickControlHelper()) {
                screenRecorder.stop()
                touchHold.release("the helper is stopping")
                shareProtectionHold.release("the helper is stopping")
            }
        })
    }

    private fun isQuickControlHelper(): Boolean =
        runCatching { java.io.File("/proc/self/cmdline").readText() }.getOrDefault("").trimEnd('\u0000').endsWith(":quick_control")

    override fun isWifiEnabled(): Boolean = withShellBinderIdentity(readGlobalToggle("wifi_on")) {
        val wifi = shellWifiManager()
        val radioOn = when (wifi?.wifiState) {
            WifiManager.WIFI_STATE_ENABLED, WifiManager.WIFI_STATE_ENABLING -> true
            WifiManager.WIFI_STATE_DISABLED, WifiManager.WIFI_STATE_DISABLING -> false
            else -> readGlobalToggle("wifi_on")
        }
        if (!radioOn) return@withShellBinderIdentity false
        if (wifi != null) ensureWifiAutoJoinTracking(wifi)
        val restricted = wifiAutoJoinRestricted
            ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !wifiAutoJoinCallbackRegistered) {
                readNonCarrierMergedRestrictedFromDump()
            } else {
                false
            }
        if (restricted && connectedWifiName.isEmpty()) return@withShellBinderIdentity false
        true
    }

    override fun setWifiEnabled(enabled: Boolean): Boolean {
        var radioCycled = false
        var restrictionCleared = false
        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Pixel's own dropdown tile (Android 17) switches Wi-Fi "off" by restricting auto-join
            // (startRestrictingAutoJoinToSubscriptionId) and leaves the radio on, wifi_on=1.
            val wasRestricted = withShellBinderIdentity(wifiAutoJoinRestricted == true) {
                val wifi = shellWifiManager()
                if (wifi != null) ensureWifiAutoJoinTracking(wifi)
                wifiAutoJoinRestricted == true
            }
            if (wasRestricted) {
                // Lift the restriction itself first, so Pixel's tile is right even if the radio
                // step below fails.
                restrictionCleared = withShellBinderIdentity(false) {
                    val wifi = shellWifiManager() ?: return@withShellBinderIdentity false
                    WifiManager::class.java.getMethod("stopRestrictingAutoJoinToSubscriptionId").invoke(wifi)
                    true
                }
                if (restrictionCleared) {
                    wifiAutoJoinRestricted = false
                    Log.i(TAG, "Cleared Wi-Fi auto-join restriction directly via WifiManager")
                }
                // Lifting it joins nothing by itself: the radio never went off, so Android waits
                // for a full scan. Pixel's own tile asks for one and took 7.8 s to rejoin; the radio
                // off and on runs Android's quick first scan instead and rejoined in 2.6 s
                // (both measured on the Pixel, 2026-11-25). Off also lifts the restriction.
                val startedAt = SystemClock.uptimeMillis()
                if (runCommand("/system/bin/cmd", "wifi", "set-wifi-enabled", "disabled").exitCode == 0) {
                    val deadline = startedAt + WIFI_RADIO_OFF_WAIT_MILLIS
                    var radioOff = false
                    while (!radioOff && SystemClock.uptimeMillis() < deadline) {
                        radioOff = withShellBinderIdentity(false) {
                            shellWifiManager()?.wifiState == WifiManager.WIFI_STATE_DISABLED
                        }
                        if (!radioOff) SystemClock.sleep(20L)
                    }
                    radioCycled = true
                    Log.i(
                        TAG,
                        "Wi-Fi radio off before on, to rejoin after Pixel's own tile switched it off " +
                            "(off=$radioOff in ${SystemClock.uptimeMillis() - startedAt} ms, " +
                            "restriction cleared directly=$restrictionCleared)",
                    )
                }
            }
        }
        val ok = runCommand(
            "/system/bin/cmd",
            "wifi",
            "set-wifi-enabled",
            if (enabled) "enabled" else "disabled",
        ).exitCode == 0
        if (ok && radioCycled) {
            // Answer only once the radio has left "off": a reading taken right after this call
            // must not say off again (the tile showed Off for a frame between Changing and On).
            val deadline = SystemClock.uptimeMillis() + WIFI_RADIO_ON_WAIT_MILLIS
            var leftOff = false
            while (!leftOff && SystemClock.uptimeMillis() < deadline) {
                leftOff = withShellBinderIdentity(false) {
                    when (shellWifiManager()?.wifiState) {
                        WifiManager.WIFI_STATE_ENABLING, WifiManager.WIFI_STATE_ENABLED -> true
                        else -> false
                    }
                }
                if (!leftOff) SystemClock.sleep(10L)
            }
            if (!leftOff) Log.w(TAG, "Wi-Fi radio still off ${WIFI_RADIO_ON_WAIT_MILLIS} ms after switching it on")
        }
        if (ok && restrictionCleared && !radioCycled) {
            // The radio could not be switched off: do what Pixel's own tile does, a full scan.
            val scanned = runCommand("/system/bin/cmd", "wifi", "start-scan").exitCode == 0
            Log.w(TAG, "Wi-Fi radio off failed after clearing the auto-join restriction; asked for a scan ($scanned)")
        }
        return ok
    }

    private fun ensureWifiAutoJoinTracking(wifi: WifiManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || wifiAutoJoinCallbackAttempted) return
        synchronized(wifiAutoJoinLock) {
            if (wifiAutoJoinCallbackAttempted) return
            wifiAutoJoinCallbackAttempted = true
            val registered = runCatching {
                val callbackInterface = Class.forName(
                    "android.net.wifi.WifiManager\$RestrictAutoJoinToSubscriptionIdCallback",
                )
                val proxy = java.lang.reflect.Proxy.newProxyInstance(
                    callbackInterface.classLoader,
                    arrayOf(callbackInterface),
                ) { proxyInstance, method, args ->
                    when (method.name) {
                        "onRestrictionStarted" -> {
                            val subId = (args?.firstOrNull() as? Int) ?: -1
                            wifiAutoJoinRestricted = subId >= 0
                            Log.i(TAG, "Wi-Fi auto-join restriction started: subId=$subId")
                            null
                        }
                        "onRestrictionsStopped" -> {
                            wifiAutoJoinRestricted = false
                            Log.i(TAG, "Wi-Fi auto-join restriction stopped")
                            null
                        }
                        "toString" -> "WifiAutoJoinRestrictionCallback"
                        "hashCode" -> System.identityHashCode(proxyInstance)
                        "equals" -> proxyInstance === args?.firstOrNull()
                        else -> null
                    }
                }
                val executor = java.util.concurrent.Executor { it.run() }
                WifiManager::class.java
                    .getMethod(
                        "addRestrictAutoJoinToSubscriptionIdCallback",
                        java.util.concurrent.Executor::class.java,
                        callbackInterface,
                    )
                    .invoke(wifi, executor, proxy)
                true
            }.onFailure {
                Log.w(TAG, "Could not register Wi-Fi auto-join restriction callback", it)
            }.getOrDefault(false)
            wifiAutoJoinCallbackRegistered = registered
            if (registered) {
                Log.i(TAG, "Wi-Fi auto-join restriction callback registered")
                if (wifiAutoJoinRestricted == null) {
                    // Seed once in case Android only invokes the callback when a restriction starts.
                    wifiAutoJoinRestricted = readNonCarrierMergedRestrictedFromDump()
                }
            }
        }
    }

    private fun readNonCarrierMergedRestrictedFromDump(): Boolean {
        val result = runCommand("/system/bin/dumpsys", "wifi")
        if (result.exitCode != 0) return false
        return parseNonCarrierMergedRestricted(result.output)
    }

    override fun isBluetoothEnabled(): Boolean = readGlobalToggle("bluetooth_on")

    override fun setBluetoothEnabled(enabled: Boolean): Boolean = runCommand(
        "/system/bin/cmd",
        "bluetooth_manager",
        if (enabled) "enable" else "disable",
    ).exitCode == 0

    override fun isHotspotEnabled(): Boolean = runCommand(
        "/system/bin/dumpsys",
        "tethering",
    ).let { result ->
        if (result.exitCode != 0) return@let false
        val wifiPatterns = Regex("tetherableWifiRegexs:\\s*\\[([^]]*)]")
            .find(result.output)
            ?.groupValues
            ?.get(1)
            ?.split(',')
            ?.mapNotNull { value -> runCatching { Regex(value.trim()) }.getOrNull() }
            .orEmpty()
        Regex("(?m)^\\s*(\\S+)\\s+-\\s+(?:TetheredState|LocalHotspotState)\\b")
            .findAll(result.output)
            .map { match -> match.groupValues[1] }
            .any { interfaceName ->
                wifiPatterns.any { it.matches(interfaceName) } ||
                    interfaceName.startsWith("wlan") ||
                    interfaceName.startsWith("swlan") ||
                    interfaceName.startsWith("ap")
            }
    }

    override fun setHotspotEnabled(enabled: Boolean): Boolean {
        return runCatching {
            val systemBinder = SystemServiceHelper.getSystemService("tethering") ?: return false
            val connector = ITetheringConnector.Stub.asInterface(systemBinder) ?: return false
            if (enabled) startHotspot(connector) else stopHotspot(connector)
        }.onFailure { Log.w(TAG, "Direct hotspot toggle failed", it) }
            .getOrDefault(false)
    }

    override fun getActiveMediaSessions(): Bundle = withShellBinderIdentity(Bundle()) {
        // Shell holds MEDIA_CONTENT_CONTROL; the app can drive a session from its token alone.
        // MediaSessionManager cannot be created in a Shiiki process, so ask the service directly.
        val binder = SystemServiceHelper.getSystemService("media_session")
            ?: return@withShellBinderIdentity Bundle()
        val sessionManager = Class.forName("android.media.session.ISessionManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder) ?: return@withShellBinderIdentity Bundle()
        // The signature varies by release (a calling package and user handle were added over
        // time), so fill in whichever parameters this one takes.
        val getSessions = sessionManager.javaClass.methods
            .filter { it.name == "getSessions" }
            .minByOrNull { it.parameterCount }
            ?: error("No getSessions on ${sessionManager.javaClass.methods.map { it.name }}")
        val arguments = getSessions.parameterTypes.map { type ->
            when (type) {
                ComponentName::class.java -> null
                Int::class.javaPrimitiveType -> Process.myUid() / PER_USER_UID_RANGE
                // Newer releases filter to this package when given one; null means every app.
                String::class.java -> null
                android.os.UserHandle::class.java -> Process.myUserHandle()
                else -> error("Unexpected getSessions parameter $type in $getSessions")
            }
        }
        val tokens = getSessions.invoke(sessionManager, *arguments.toTypedArray()) as List<*>
        Bundle().apply {
            putParcelableArrayList(
                MEDIA_SESSION_TOKENS_KEY,
                ArrayList(tokens.filterIsInstance<MediaSession.Token>()),
            )
        }
    }

    @SuppressLint("MissingPermission")
    override fun getBluetoothBatteryLevels(): Array<String> = withShellBinderIdentity(emptyArray()) {
        val adapter = shellBluetoothAdapter()
            ?: return@withShellBinderIdentity emptyArray()
        // Connection and battery state are system APIs that shell (BLUETOOTH_PRIVILEGED) may call.
        val isConnected = BluetoothDevice::class.java.getMethod("isConnected")
        val batteryLevel = BluetoothDevice::class.java.getMethod("getBatteryLevel")
        adapter.bondedDevices.orEmpty().mapNotNull { device ->
            val connected = runCatching { isConnected.invoke(device) as Boolean }.getOrDefault(false)
            if (!connected) return@mapNotNull null
            val level = runCatching { batteryLevel.invoke(device) as Int }.getOrDefault(-1)
            val name = (deviceDisplayName(device) ?: return@mapNotNull null).replace('\t', ' ')
            "$name\t$level\t${device.bluetoothClass?.majorDeviceClass ?: 0}"
        }.toTypedArray()
    }

    @SuppressLint("MissingPermission")
    override fun getAudioOutputDevices(): Array<String> = withShellBinderIdentity(emptyArray()) {
        val adapter = shellBluetoothAdapter()
            ?: return@withShellBinderIdentity emptyArray()
        val isConnected = BluetoothDevice::class.java.getMethod("isConnected")
        val batteryLevel = BluetoothDevice::class.java.getMethod("getBatteryLevel")
        val active = activeAudioDeviceAddresses(adapter)
        adapter.bondedDevices.orEmpty()
            .filter(::isAudioOutputDevice)
            .map { device ->
                val connected = runCatching { isConnected.invoke(device) as Boolean }.getOrDefault(false)
                val level = if (connected) {
                    runCatching { batteryLevel.invoke(device) as Int }.getOrDefault(-1)
                } else {
                    -1
                }
                val name = (deviceDisplayName(device) ?: device.address).replace('\t', ' ')
                listOf(
                    device.address,
                    name,
                    if (connected) "1" else "0",
                    if (device.address in active) "1" else "0",
                    level.toString(),
                ).joinToString("\t")
            }
            .toTypedArray()
    }

    @SuppressLint("MissingPermission")
    override fun setActiveAudioDevice(address: String?): Boolean = withShellBinderIdentity(false) {
        val adapter = shellBluetoothAdapter()
            ?: return@withShellBinderIdentity false
        val adapterClass = adapter.javaClass
        if (address.isNullOrBlank()) {
            // No active Bluetooth audio device means media plays on the phone.
            return@withShellBinderIdentity adapterClass
                .getMethod("removeActiveDevice", Int::class.javaPrimitiveType)
                .invoke(adapter, ACTIVE_DEVICE_AUDIO) as Boolean
        }
        val device = adapter.getRemoteDevice(address)
        val connected = runCatching {
            BluetoothDevice::class.java.getMethod("isConnected").invoke(device) as Boolean
        }.getOrDefault(false)
        if (!connected) {
            // Connecting an audio device normally makes it the active one as well.
            val result = BluetoothDevice::class.java.getMethod("connect").invoke(device) as Int
            return@withShellBinderIdentity result == 0
        }
        adapterClass
            .getMethod("setActiveDevice", BluetoothDevice::class.java, Int::class.javaPrimitiveType)
            .invoke(adapter, device, ACTIVE_DEVICE_AUDIO) as Boolean
    }

    @SuppressLint("MissingPermission")
    private fun deviceDisplayName(device: BluetoothDevice): String? =
        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) device.alias else null) ?: device.name

    @SuppressLint("MissingPermission")
    private fun isAudioOutputDevice(device: BluetoothDevice): Boolean {
        if (device.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO) {
            return true
        }
        val uuids = runCatching { device.uuids }.getOrNull().orEmpty().map { it.toString().lowercase() }
        return uuids.any { uuid -> AUDIO_SINK_UUID_PREFIXES.any(uuid::startsWith) }
    }

    private fun activeAudioDeviceAddresses(adapter: android.bluetooth.BluetoothAdapter): Set<String> {
        val getActiveDevices = runCatching {
            adapter.javaClass.getMethod("getActiveDevices", Int::class.javaPrimitiveType)
        }.getOrNull() ?: return emptySet()
        return AUDIO_PROFILES.flatMapTo(linkedSetOf()) { profile ->
            @Suppress("UNCHECKED_CAST")
            (runCatching { getActiveDevices.invoke(adapter, profile) as List<BluetoothDevice?> }.getOrNull())
                .orEmpty()
                .mapNotNull { it?.address }
        }
    }

    override fun showMediaOutputSwitcher(packageName: String?): Boolean {
        // SystemUI's own output picker: speaker, earbuds, and cast devices, switched properly.
        val command = if (packageName.isNullOrBlank()) {
            listOf("-a", "com.android.systemui.action.LAUNCH_SYSTEM_MEDIA_OUTPUT_DIALOG")
        } else {
            listOf(
                "-a", "com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG",
                "--es", "package_name", packageName,
            )
        }
        return runCommand(
            "/system/bin/am", "broadcast", "-p", "com.android.systemui", *command.toTypedArray(),
        ).exitCode == 0
    }

    override fun setDoNotDisturbEnabled(enabled: Boolean): Boolean {
        // Shell changes the system mode, avoiding an app-owned automatic Zen rule on API 35+.
        // Priority keeps the user's existing DND exceptions; "on" would mean total silence.
        val result = runCommand("/system/bin/cmd", "notification", "set_dnd", if (enabled) "priority" else "all")
        if (result.exitCode != 0) return false
        repeat(6) {
            val state = runCommand("/system/bin/settings", "get", "global", "zen_mode")
            val mode = state.output.trim().toIntOrNull()
            if (state.exitCode == 0 && mode != null && (mode != 0) == enabled) return true
            Thread.sleep(50L)
        }
        return false
    }

    @SuppressLint("MissingPermission")
    override fun getConnectedWifiName(): String = withShellBinderIdentity("") {
        @Suppress("DEPRECATION")
        shellWifiManager()?.connectionInfo?.ssid?.removeSurrounding("\"")
            ?.takeIf { it.isNotEmpty() && it != WifiManager.UNKNOWN_SSID }
            .orEmpty()
    }

    @SuppressLint("MissingPermission")
    override fun getWifiNetworks(): Array<String> = withShellBinderIdentity(emptyArray()) {
        val wifi = shellWifiManager()
            ?: return@withShellBinderIdentity emptyArray()
        // The shell holds NETWORK_SETTINGS, so its scans aren't throttled; the results come in
        // over a second or two, and the panel asks again for them.
        @Suppress("DEPRECATION")
        runCatching { wifi.startScan() }
        @Suppress("DEPRECATION")
        val current = wifi.connectionInfo?.let { info ->
            info.ssid?.removeSurrounding("\"")?.takeIf { it.isNotEmpty() && it != WifiManager.UNKNOWN_SSID }
                ?.let { it to info.rssi }
        }
        val configured: List<android.net.wifi.WifiConfiguration> = runCatching {
            @Suppress("UNCHECKED_CAST")
            WifiManager::class.java.getMethod("getPrivilegedConfiguredNetworks").invoke(wifi)
                as List<android.net.wifi.WifiConfiguration>
        }.getOrElse {
            @Suppress("DEPRECATION")
            wifi.configuredNetworks.orEmpty()
        }
        @Suppress("DEPRECATION")
        val saved = configured.associate { it.SSID.orEmpty().removeSurrounding("\"") to it.networkId }
        data class Seen(val rssi: Int, val security: String)
        val seen = LinkedHashMap<String, Seen>()
        wifi.scanResults.orEmpty().forEach { result ->
            @Suppress("DEPRECATION")
            val ssid = result.SSID.orEmpty()
            if (ssid.isBlank()) return@forEach
            val caps = result.capabilities.orEmpty()
            val security = when {
                caps.contains("OWE") -> "owe"
                Regex("WEP|WPA|PSK|SAE|EAP").containsMatchIn(caps) -> "secured"
                else -> "open"
            }
            val best = seen[ssid]
            if (best == null || result.level > best.rssi) seen[ssid] = Seen(result.level, security)
        }
        current?.let { (ssid, rssi) -> if (ssid !in seen) seen[ssid] = Seen(rssi, "secured") }
        seen.map { (ssid, info) ->
            @Suppress("DEPRECATION")
            val bars = WifiManager.calculateSignalLevel(info.rssi, 5)
            listOf(
                ssid.replace('\t', ' '),
                bars.toString(),
                info.security,
                (saved[ssid] ?: -1).toString(),
                if (ssid == current?.first) "1" else "0",
            ).joinToString("\t")
        }.toTypedArray()
    }

    /**
     * A WifiManager that calls the Wi-Fi service as the shell. The one from the shell's package
     * context still names Gesture Control as its package (its op package), and the Wi-Fi service
     * refuses that from uid 2000 ("does not belong to 2000", Pixel, 2026-10-14).
     */
    private fun shellWifiManager(): WifiManager? = runCatching {
        val base = shellPackageContext() ?: return null
        val asShell = object : android.content.ContextWrapper(base) {
            override fun getOpPackageName(): String = SHELL_PACKAGE
        }
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, Context.WIFI_SERVICE) as android.os.IBinder
        val service = Class.forName("android.net.wifi.IWifiManager\$Stub")
            .getMethod("asInterface", android.os.IBinder::class.java)
            .invoke(null, binder)
        WifiManager::class.java
            .getConstructor(Context::class.java, Class.forName("android.net.wifi.IWifiManager"))
            .newInstance(asShell, service)
    }.onFailure { Log.w(TAG, "Couldn't reach the Wi-Fi service as the shell", it) }.getOrNull()

    override fun connectSavedWifiNetwork(networkId: Int): Boolean = withShellBinderIdentity(false) {
        val wifi = shellWifiManager()
            ?: return@withShellBinderIdentity false
        val listener = Class.forName("android.net.wifi.WifiManager\$ActionListener")
        WifiManager::class.java.getMethod("connect", Int::class.javaPrimitiveType, listener)
            .invoke(wifi, networkId, null)
        true
    }

    override fun connectOpenWifiNetwork(ssid: String?, owe: Boolean): Boolean {
        if (ssid.isNullOrEmpty()) return false
        return runCommand("/system/bin/cmd", "wifi", "connect-network", ssid, if (owe) "owe" else "open").exitCode == 0
    }

    override fun isPointerLocationShown(): Boolean =
        runCommand("/system/bin/settings", "get", "system", "pointer_location").output.trim() == "1"

    override fun setPointerLocationShown(shown: Boolean): Boolean =
        runCommand("/system/bin/settings", "put", "system", "pointer_location", if (shown) "1" else "0").exitCode == 0

    override fun setScreenOffTimeout(millis: Int): Boolean =
        millis >= ScreenTimeout.MIN_MILLIS &&
            runCommand("/system/bin/settings", "put", "system", "screen_off_timeout", millis.toString()).exitCode == 0

    override fun captureLongScreenshot(request: Bundle?, picture: ParcelFileDescriptor?): Bundle {
        if (request == null || picture == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return Bundle().apply { putString("error", "unsupported") }
        }
        return picture.use { LongScreenshotEngine.capture(request, it) }
    }

    override fun stopLongScreenshot() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) LongScreenshotEngine.stop()
    }

    override fun findWatchDebugTargets(): Array<String> {
        val addresses = runCommand("/system/bin/ip", "-4", "addr").output
        return WatchRelays.findTargets(WatchRelays.scanSubnets(addresses), runCommand("/system/bin/ip", "-4", "neigh").output).toTypedArray()
    }

    override fun startWatchRelay(host: String?, port: Int, listenPort: Int): Boolean =
        !host.isNullOrEmpty() && watchRelays.start(host, port, listenPort)

    override fun stopWatchRelays() = watchRelays.stopAll()

    override fun getWatchRelays(): Array<String> = watchRelays.list().toTypedArray()

    override fun setWatchRelayListener(listener: IWatchRelayListener?) {
        watchRelayListener = listener
    }

    override fun getWatchRelayTrust(): String = watchRelays.trustState()

    override fun isRefreshRateOverlayShown(): Boolean = runCommand(
        "/system/bin/dumpsys",
        "SurfaceFlinger",
        "--list",
    ).let { it.exitCode == 0 && it.output.contains(REFRESH_RATE_OVERLAY_LAYER) }

    /**
     * Home's still wallpaper, read as the shell (it holds READ_WALLPAPER_INTERNAL), cropped as
     * Android draws it; null for a live wallpaper. The service's signature has grown over releases
     * (attribution tag, the which flag, a cropped flag), so every argument is filled by its type.
     */
    @SuppressLint("PrivateApi")
    override fun getHomeWallpaper(): ParcelFileDescriptor? = getHomeWallpaperForScreen(WallpaperManager.FLAG_SYSTEM)

    override fun getHomeWallpaperWhich(): Int = withShellBinderIdentity(-1) {
        val samsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        val lid = if (samsung) {
            val service = wallpaperManagerService()
            service.javaClass.getMethod("getLidState").invoke(service) as Int
        } else null
        WallpaperComponentCall.homeWhich(samsung, lid)
    }

    @SuppressLint("PrivateApi")
    override fun getHomeWallpaperDarkModeDim(which: Int): Float = withShellBinderIdentity(0f) {
        require(WallpaperComponentCall.validHomeWhich(which))
        if (!Build.MANUFACTURER.equals("samsung", ignoreCase = true)) return@withShellBinderIdentity 0f
        val service = wallpaperManagerService()
        val colors = service.javaClass.getMethod("semGetWallpaperColors", Int::class.javaPrimitiveType).invoke(service, which)
            ?: return@withShellBinderIdentity 0f
        (colors.javaClass.getMethod("getDarkModeDimOpacity").invoke(colors) as Float).coerceIn(0f, 1f)
    }

    @SuppressLint("PrivateApi")
    override fun getHomeWallpaperForScreen(which: Int): ParcelFileDescriptor? = withShellBinderIdentity<ParcelFileDescriptor?>(null) {
        require(WallpaperComponentCall.validHomeWhich(which))
        val wallpapers = wallpaperManagerService()
        val candidates = wallpapers.javaClass.methods.filter { it.name == "getWallpaperWithFeature" }
        val (method, arguments) = candidates.mapNotNull { method ->
            WallpaperPhotoCall.arguments(method.parameterTypes.map { it.name })?.let { method to it }
        }.singleOrNull() ?: error("Unsupported wallpaper photo API: ${candidates.joinToString()}")
        // A callback must be given; this one goes nowhere.
        val callback = Class.forName("android.app.IWallpaperManagerCallback\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, Binder())
        val args = arguments.map { argument ->
            when (argument) {
                WallpaperPhotoCall.Argument.PACKAGE -> SHELL_PACKAGE
                WallpaperPhotoCall.Argument.ATTRIBUTION -> null
                WallpaperPhotoCall.Argument.CALLBACK -> callback
                WallpaperPhotoCall.Argument.WHICH -> which
                WallpaperPhotoCall.Argument.PARAMS -> Bundle()
                WallpaperPhotoCall.Argument.USER -> Process.myUid() / 100_000
                WallpaperPhotoCall.Argument.CROPPED -> true
                // Mirrors Samsung WallpaperManager.getWallpaperFile(which,user,true,0).
                WallpaperPhotoCall.Argument.LOCK_READ -> false
                WallpaperPhotoCall.Argument.DISPLAY -> 0
            }
        }
        method.invoke(wallpapers, *args.toTypedArray()) as ParcelFileDescriptor?
    }

    /** Installs an update as the shell; see [installApkAsShell]. Null means it installed. */
    override fun installPackage(apk: ParcelFileDescriptor, sizeBytes: Long, reopenUpdates: Boolean): String? {
        val updatedBefore = ownLastUpdateTime()
        HelperProcessWatchdog.holdFor(SELF_UPDATE_CHECK_HOLD_MILLIS)
        val failure = apk.use { installApkAsShell(it, sizeBytes) }
        val updatedItself = failure == null && ownLastUpdateTime().let { it != null && it != updatedBefore }
        if (!updatedItself) HelperProcessWatchdog.holdFor(0)
        if (failure == null && reopenUpdates) {
            // Installing Gesture Control over itself ended the app's process; this helper (a
            // daemon) is still here, so it brings the Updates screen back on the new build.
            runCommand(
                "/system/bin/am", "start",
                "-a", Intent.ACTION_VIEW,
                "-d", APP_UPDATES_URI,
                "-p", BuildConfig.APPLICATION_ID,
            )
        }
        if (updatedItself) {
            try {
                ensureAccessibilityAfterSelfUpdate()
            } finally {
                HelperProcessWatchdog.holdFor(0)
            }
        }
        return failure
    }

    private fun ownLastUpdateTime(): Long? = runCatching {
        serviceContext?.packageManager?.getPackageInfo(BuildConfig.APPLICATION_ID, 0)?.lastUpdateTime
    }.getOrNull()

    /**
     * Gesture Control just replaced itself (this helper outlives the app). Android rebinds its
     * Accessibility service by itself, but on Samsung it could be left marked crashed: still on in
     * Settings, never bound, until switched off and on (2026-10-28, Rohit's Fold). Wait for the
     * service to connect; if it does not, do what that toggle does. If the new version starts, its
     * own helpers replace this one (Shizuku ends it, seen 0.4 s after the install on the Fold) and
     * the new version's check after the update takes over (`AccessibilityRecoveryBootReceiver`).
     */
    private fun ensureAccessibilityAfterSelfUpdate() {
        val component = "${BuildConfig.APPLICATION_ID}/${BuildConfig.APPLICATION_ID}.GestureOverlayService"
        val enabled = readEnabledAccessibilityServices() ?: return
        if (accessibilityListStoredEntry(enabled, component) == null) return
        val state = waitForAccessibilityBind(component, SELF_UPDATE_BIND_WAIT_MILLIS)
        if (state == AccessibilityBindState.BOUND) {
            Log.i(TAG, "After the self-update Accessibility is bound")
            return
        }
        Log.w(TAG, "After the self-update Accessibility is $state; restarting it")
        val restarted = runCatching { restartAccessibilityService(component) }.getOrDefault(false)
        val after = if (restarted) waitForAccessibilityBind(component, SELF_UPDATE_BIND_WAIT_MILLIS) else state
        Log.i(TAG, "Accessibility restart after the self-update returned $restarted, now $after")
    }

    private fun waitForAccessibilityBind(component: String, timeoutMillis: Long): AccessibilityBindState {
        val deadline = SystemClock.uptimeMillis() + timeoutMillis
        var state = AccessibilityBindState.UNBOUND
        while (true) {
            state = accessibilityBindState(runCommand("/system/bin/dumpsys", "accessibility").output, component)
            // Not CRASHED: Android marks it crashed for about a second while the old process is
            // killed, then rebinds it by itself (seen on the Fold, 2026-10-28). Only still not
            // bound after the wait is the stuck state.
            if (state == AccessibilityBindState.BOUND) return state
            if (SystemClock.uptimeMillis() >= deadline) return state
            try {
                Thread.sleep(500L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return state
            }
        }
    }

    /** Sets a live wallpaper for Home only, as the shell (it holds SET_WALLPAPER_COMPONENT). */
    @SuppressLint("PrivateApi")
    override fun setHomeLiveWallpaper(flattenedComponent: String): Boolean =
        setHomeLiveWallpaperForScreen(flattenedComponent, WallpaperManager.FLAG_SYSTEM)

    @SuppressLint("PrivateApi")
    override fun setHomeLiveWallpaperForScreen(flattenedComponent: String, which: Int): Boolean = withShellBinderIdentity(false) {
        require(WallpaperComponentCall.validHomeWhich(which))
        val component = ComponentName.unflattenFromString(flattenedComponent) ?: return@withShellBinderIdentity false
        val wallpapers = wallpaperManagerService()
        val candidates = wallpapers.javaClass.methods.filter { it.name == "setWallpaperComponentChecked" }
        val (method, arguments) = candidates.mapNotNull { method ->
            WallpaperComponentCall.arguments(method.parameterTypes.map { it.name })?.let { method to it }
        }.singleOrNull() ?: error("Unsupported wallpaper API: ${candidates.joinToString()}")
        require(which == WallpaperManager.FLAG_SYSTEM || WallpaperComponentCall.Argument.WHICH in arguments)
        Log.i(TAG, "Set Home wallpaper which=$which using ${method.toGenericString()}")
        val args = arguments.map { argument ->
            when (argument) {
                WallpaperComponentCall.Argument.COMPONENT -> component
                // Android 16 wraps the component in a WallpaperDescription, whose builder is hidden.
                WallpaperComponentCall.Argument.DESCRIPTION -> {
                    val builder = Class.forName("android.app.wallpaper.WallpaperDescription\$Builder")
                    val instance = builder.getConstructor().newInstance()
                    builder.getMethod("setComponent", ComponentName::class.java).invoke(instance, component)
                    builder.getMethod("build").invoke(instance)
                }
                WallpaperComponentCall.Argument.PACKAGE -> SHELL_PACKAGE
                WallpaperComponentCall.Argument.WHICH -> which
                WallpaperComponentCall.Argument.USER -> Process.myUid() / 100_000
                WallpaperComponentCall.Argument.EXTRAS -> Bundle()
            }
        }
        method.invoke(wallpapers, *args.toTypedArray())
        true
    }

    private fun wallpaperManagerService(): Any {
        val binder = SystemServiceHelper.getSystemService(Context.WALLPAPER_SERVICE)
        return Class.forName("android.app.IWallpaperManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)!!
    }

    override fun setRefreshRateOverlay(enabled: Boolean): Boolean {
        // See SurfaceComposerCalls: the call number is read from Android's own client, and the
        // service must be the interface it belongs to, or nothing is sent.
        val code = SurfaceComposerCalls.enableRefreshRateOverlayCode() ?: return false
        val binder = runCatching { SystemServiceHelper.getSystemService(SurfaceComposerCalls.SERVICE) }.getOrNull()
            ?: return false
        if (runCatching { binder.interfaceDescriptor }.getOrNull() != SurfaceComposerCalls.DESCRIPTOR) return false
        val data = android.os.Parcel.obtain()
        val reply = android.os.Parcel.obtain()
        val sent = try {
            data.writeInterfaceToken(SurfaceComposerCalls.DESCRIPTOR)
            data.writeInt(if (enabled) 1 else 0)
            binder.transact(code, data, reply, 0) && runCatching { reply.readException() }.isSuccess
        } catch (error: Exception) {
            Log.w(TAG, "Could not switch the refresh rate overlay", error)
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
        if (!sent) return false
        // Done only once SurfaceFlinger shows (or drops) the overlay's layer.
        repeat(8) {
            if (isRefreshRateOverlayShown() == enabled) return true
            Thread.sleep(40L)
        }
        return false
    }

    override fun setBatterySaverEnabled(enabled: Boolean): Boolean {
        // The power service's own shell command, which the Battery Saver tile's code path also
        // ends in; it records the mode in Settings.Global "low_power".
        val result = runCommand("/system/bin/cmd", "power", "set-mode", if (enabled) "1" else "0")
        if (result.exitCode == 0 && lowPowerModeIs(enabled)) return true
        // Builds without set-mode still follow the setting itself.
        runCommand("/system/bin/settings", "put", "global", "low_power", if (enabled) "1" else "0")
        return lowPowerModeIs(enabled)
    }

    private fun lowPowerModeIs(enabled: Boolean): Boolean {
        repeat(6) {
            val state = runCommand("/system/bin/settings", "get", "global", "low_power")
            if (state.exitCode == 0 && (state.output.trim() == "1") == enabled) return true
            Thread.sleep(50L)
        }
        return false
    }

    override fun setRingerMode(mode: Int): Boolean {
        val commandMode = when (mode) {
            AudioManager.RINGER_MODE_NORMAL -> "NORMAL"
            AudioManager.RINGER_MODE_VIBRATE -> "VIBRATE"
            AudioManager.RINGER_MODE_SILENT -> "SILENT"
            else -> return false
        }
        return runCommand(
            "/system/bin/cmd",
            "audio",
            "set-ringer-mode",
            commandMode,
        ).exitCode == 0
    }

    override fun setStreamVolume(streamType: Int, index: Int): Boolean {
        if (streamType !in AudioManager.STREAM_VOICE_CALL..AudioManager.STREAM_ACCESSIBILITY) {
            return false
        }
        val target = index.coerceIn(0, 1_000)
        val changedDirectly = withShellBinderIdentity(false) {
            val audioManager = shellPackageContext()?.getSystemService(AudioManager::class.java)
                ?: return@withShellBinderIdentity false
            audioManager.setStreamVolume(streamType, target, 0)
            audioManager.getStreamVolume(streamType) == target
        }
        if (changedDirectly) return true
        return runCommand(
            "/system/bin/cmd",
            "media_session",
            "volume",
            "--stream",
            streamType.toString(),
            "--set",
            target.toString(),
        ).exitCode == 0
    }

    override fun getWirelessAdbPort(): Int = withShellBinderIdentity(-1) {
        val binderPort = runCatching {
            val adbBinder = SystemServiceHelper.getSystemService("adb")
                ?: return@runCatching -1
            val stubClass = Class.forName("android.debug.IAdbManager\$Stub")
            val adbService = stubClass
                .getMethod("asInterface", IBinder::class.java)
                .invoke(null, adbBinder)
                ?: return@runCatching -1
            val adbManagerClass = Class.forName("android.debug.IAdbManager")
            (adbManagerClass
                .getMethod("getAdbWirelessPort")
                .invoke(adbService) as? Int)
                ?.takeIf(::isValidTcpPort)
                ?: -1
        }.onFailure { error ->
            Log.w(TAG, "Could not read secure wireless ADB port", error)
        }.getOrDefault(-1)
        if (isValidTcpPort(binderPort)) return@withShellBinderIdentity binderPort

        // `adb tcpip 5555` predates Android's secure wireless-debugging manager. Samsung and
        // similar devices expose that listener through a system property instead.
        listOf(
            "service.adb.tls.port",
            "service.adb.tcp.port",
            "persist.adb.tcp.port",
        ).firstNotNullOfOrNull { property ->
            runCommand("/system/bin/getprop", property)
                .takeIf { result -> result.exitCode == 0 }
                ?.output
                ?.trim()
                ?.toIntOrNull()
                ?.takeIf(::isValidTcpPort)
        } ?: -1
    }

    override fun setBrightness(value: Int): Boolean {
        if (isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)) {
            val brightness = oplusBrightnessForPercentage(value)
            val binderUpdated = setDisplayBrightness("setBrightness", brightness)
            val settingUpdated = runCommand(
                "/system/bin/settings",
                "put",
                "--user",
                "current",
                "system",
                "screen_brightness",
                brightness.roundToInt().toString(),
            ).exitCode == 0
            return binderUpdated || settingUpdated
        }
        return runCommand(
            "/system/bin/cmd",
            "display",
            "set-brightness",
            value.coerceIn(1, 100).toString(),
            "--unit",
            "percentage",
        ).exitCode == 0
    }

    override fun getBrightnessPercentage(): Int {
        if (isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)) {
            val result = runCommand(
                "/system/bin/cmd",
                "display",
                "get-brightness",
                Display.DEFAULT_DISPLAY.toString(),
            )
            if (result.exitCode != 0) return -1
            val brightness = result.output.trim().toFloatOrNull() ?: return -1
            return sliderPercentageForRawBrightness(
                brightness = brightness,
                minimum = oplusBrightnessRange.first,
                maximum = oplusBrightnessRange.last,
            )
        }
        return runCommand(
            "/system/bin/cmd",
            "display",
            "get-brightness",
            "--unit",
            "percentage",
        ).let { result ->
        if (result.exitCode != 0) return@let -1
        result.output.trim().toFloatOrNull()
            ?.coerceIn(0f, 100f)
            ?.let { (it + 0.5f).toInt() }
            ?: -1
        }
    }

    override fun getAppShortcuts(): Array<String> = withShellBinderIdentity(emptyArray()) {
        val shellContext = shellPackageContext()
            ?: return@withShellBinderIdentity emptyArray()
        val launcherApps = shellContext.getSystemService(LauncherApps::class.java)
            ?: return@withShellBinderIdentity emptyArray()
        val query = LauncherApps.ShortcutQuery()
            .setQueryFlags(shortcutQueryFlags())
        launcherApps.getShortcuts(query, Process.myUserHandle())
            .orEmpty()
            .asSequence()
            .filter { shortcut -> shortcut.isEnabled }
            .mapNotNull { shortcut ->
                val label = shortcut.shortLabel?.toString()?.trim().orEmpty()
                if (label.isBlank()) return@mapNotNull null
                SystemShortcutRecordCodec.encode(
                    SystemShortcutRecord(
                        packageName = shortcut.`package`,
                        shortcutId = shortcut.id,
                        label = label,
                        appLabel = runCatching {
                            shellContext.packageManager
                                .getApplicationInfo(shortcut.`package`, 0)
                                .loadLabel(shellContext.packageManager)
                                .toString()
                                .trim()
                                .takeIf(String::isNotBlank)
                        }.getOrNull() ?: shortcut.`package`,
                        kind = shortcutKind(shortcut),
                    ),
                )
            }
            .distinct()
            .toList()
            .toTypedArray()
            .also { shortcuts ->
                Log.i(
                    TAG,
                    "Loaded ${shortcuts.size} app shortcuts from " +
                        "${shortcuts.mapNotNull(SystemShortcutRecordCodec::decode).distinctBy(SystemShortcutRecord::packageName).size} packages",
                )
            }
    }

    override fun getAppShortcutIcon(
        packageName: String,
        shortcutId: String,
        maxSize: Int,
    ): ByteArray = withShellBinderIdentity(byteArrayOf()) {
        if (packageName.isBlank() || shortcutId.isBlank()) {
            return@withShellBinderIdentity byteArrayOf()
        }
        val launcherApps = shellLauncherApps()
            ?: return@withShellBinderIdentity byteArrayOf()
        val query = LauncherApps.ShortcutQuery()
            .setPackage(packageName)
            .setShortcutIds(listOf(shortcutId))
            .setQueryFlags(shortcutQueryFlags())
        val shortcut = launcherApps.getShortcuts(query, Process.myUserHandle())
            .orEmpty()
            .firstOrNull()
            ?: return@withShellBinderIdentity byteArrayOf()
        val drawable = launcherApps.getShortcutIconDrawable(shortcut, 0)
            ?: shellPackageContext()?.packageManager?.getApplicationIcon(packageName)
            ?: return@withShellBinderIdentity byteArrayOf()
        val size = maxSize.coerceIn(32, 256)
        ByteArrayOutputStream().use { output ->
            drawable.toBitmap(width = size, height = size)
                .compress(Bitmap.CompressFormat.PNG, 100, output)
            output.toByteArray()
        }
    }

    override fun launchAppShortcut(packageName: String, shortcutId: String): Boolean =
        withShellBinderIdentity(false) {
            if (packageName.isBlank() || shortcutId.isBlank()) {
                return@withShellBinderIdentity false
            }
            val launcherApps = shellLauncherApps()
                ?: return@withShellBinderIdentity false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val pendingIntent = launcherApps.getShortcutIntent(
                    packageName,
                    shortcutId,
                    null,
                    Process.myUserHandle(),
                )
                if (pendingIntent != null) {
                    val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        val launchMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                        } else {
                            @Suppress("DEPRECATION")
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        }
                        ActivityOptions.makeBasic()
                            .setPendingIntentBackgroundActivityStartMode(
                                launchMode,
                            )
                            .toBundle()
                    } else {
                        null
                    }
                    pendingIntent.send(
                        serviceContext,
                        0,
                        null,
                        null,
                        null,
                        null,
                        options,
                    )
                    return@withShellBinderIdentity true
                }
            }
            launcherApps.startShortcut(
                packageName,
                shortcutId,
                null,
                null,
                Process.myUserHandle(),
            )
            true
        }

    override fun getAccessibilityServiceStates(packages: Array<String>): String {
        val lines = runCommand("/system/bin/dumpsys", "accessibility").output.lineSequence()
            .filter { line ->
                line.contains("Enabled services:") || line.contains("Binding services:") ||
                    line.contains("Crashed services:")
            }
            .toList()
        val running = packages.filter { packageName ->
            packageName.matches(Regex("[A-Za-z0-9_.]+")) &&
                runCommand("/system/bin/pidof", packageName).output.isNotBlank()
        }
        return (lines + "Running packages:{${running.joinToString(", ")}}").joinToString("\n")
    }

    override fun restartAccessibilityService(flattenedComponent: String): Boolean =
        restartAccessibility(flattenedComponent) {
            // Give AccessibilityManagerService time to observe the removal.
            Thread.sleep(350L)
        }

    /**
     * Like [restartAccessibilityService], but stays off until Android has dropped its crashed mark (at
     * least 1 s, at most 4 s). On 2026-10-31 (emulator, Android 16) a half-second switch reconnected a
     * crashed service yet left it marked crashed ("Not working" in Settings); off for a second cleared it.
     */
    override fun restartAccessibilityServiceClearingCrash(flattenedComponent: String): Boolean =
        restartAccessibility(flattenedComponent) {
            Thread.sleep(1_000L)
            val deadline = SystemClock.uptimeMillis() + 3_000L
            while (SystemClock.uptimeMillis() < deadline &&
                accessibilityBindState(
                    runCommand("/system/bin/dumpsys", "accessibility").output,
                    flattenedComponent,
                ) == AccessibilityBindState.CRASHED
            ) {
                Thread.sleep(250L)
            }
        }

    private fun restartAccessibility(flattenedComponent: String, waitWhileOff: () -> Unit): Boolean {
        val storedValue = readEnabledAccessibilityServices() ?: return false
        val (withoutTarget, _) = accessibilityRestartLists(
            storedValue = storedValue,
            targetFlattenedComponent = flattenedComponent,
        ) ?: return false
        val storedTargetEntry = accessibilityListStoredEntry(storedValue, flattenedComponent)
            ?: return false

        // Never delete the setting: an empty value keeps the key and means "no services".
        pendingRestartEntry.set(storedTargetEntry)
        if (!writeEnabledAccessibilityServices(withoutTarget)) {
            pendingRestartEntry.set(null)
            return false
        }
        try {
            waitWhileOff()
        } catch (_: InterruptedException) {
            // Restore anyway; an interrupted wait must never leave the service removed.
            Thread.currentThread().interrupt()
        } catch (error: Exception) {
            Log.w(TAG, "Waiting while $flattenedComponent was off failed; putting it back", error)
        }
        return restorePendingRestart()
    }

    /**
     * Puts back the entry a restart took out, once. Other apps (Tasker, other watchdogs) may have
     * changed the list meanwhile, so it merges into the latest value instead of writing back the
     * stale snapshot, which would undo their change.
     */
    private fun restorePendingRestart(): Boolean {
        val entry = pendingRestartEntry.getAndSet(null) ?: return false
        return restoreAccessibilityTarget(entry)
    }

    private fun restoreAccessibilityTarget(storedTargetEntry: String): Boolean {
        repeat(ACCESSIBILITY_RESTORE_ATTEMPTS) {
            val latest = readEnabledAccessibilityServices() ?: return@repeat
            val merged = accessibilityListWithTargetRestored(latest, storedTargetEntry)
                ?: return false
            if (writeEnabledAccessibilityServices(merged)) {
                val verified = readEnabledAccessibilityServices()?.let {
                    accessibilityListStoredEntry(it, storedTargetEntry) != null
                } == true
                if (verified) return true
            }
        }
        return false
    }

    private fun readEnabledAccessibilityServices(): String? = runCommand(
        "/system/bin/settings",
        "get",
        "--user",
        "current",
        "secure",
        "enabled_accessibility_services",
    ).let { result -> if (result.exitCode == 0) result.output.trim() else null }

    private fun writeEnabledAccessibilityServices(services: List<String>): Boolean = runCommand(
        "/system/bin/settings",
        "put",
        "--user",
        "current",
        "secure",
        "enabled_accessibility_services",
        services.joinToString(":"),
    ).exitCode == 0

    override fun setTemporaryBrightness(value: Int): Boolean =
        setDisplayBrightness("setTemporaryBrightness", temporaryDisplayBrightness(value))

    private fun displayManagerService(): Any? {
        val displayBinder = SystemServiceHelper.getSystemService(Context.DISPLAY_SERVICE)
            ?: return null
        return Class.forName("android.hardware.display.IDisplayManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, displayBinder)
    }

    private fun setDisplayBrightness(methodName: String, brightness: Float): Boolean = runCatching {
        val displayService = displayManagerService() ?: return false
        displayService.javaClass
            .getMethod(
                methodName,
                Int::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
            )
            .invoke(
                displayService,
                Display.DEFAULT_DISPLAY,
                brightness,
            )
        true
    }.onFailure { Log.w(TAG, "Could not call $methodName for display brightness", it) }
        .getOrDefault(false)

    /** Pixel uses gamma-space; ColorOS exposes its multi-bit raw range directly to the slider. */
    private fun temporaryDisplayBrightness(value: Int): Float {
        val sliderFraction = value.coerceIn(1, 100) / 100f
        return when {
            Build.MANUFACTURER.equals(GOOGLE_MANUFACTURER, ignoreCase = true) -> {
                // Across the range the display allows now, as `cmd display set-brightness
                // --unit percentage` (the save on lift) and Android's own slider map it. Over
                // 0 to 1 the Pixel 11 Pro, whose top outside of sunlight is 0.248, shone about
                // four times brighter while dragging than where the value landed on lift.
                val (minimum, maximum) = currentBrightnessRange() ?: (0f to 1f)
                minimum + gammaSliderToLinearFraction(sliderFraction) * (maximum - minimum)
            }
            isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND) ->
                rawBrightnessForSlider(
                    level = sliderFraction,
                    minimum = oplusBrightnessRange.first,
                    maximum = oplusBrightnessRange.last,
                )
            else -> sliderFraction
        }
    }

    /** The display's brightness range right now (`BrightnessInfo`), or null if unreadable. */
    private fun currentBrightnessRange(): Pair<Float, Float>? = runCatching {
        val displayService = displayManagerService() ?: return null
        val info = displayService.javaClass
            .getMethod("getBrightnessInfo", Int::class.javaPrimitiveType)
            .invoke(displayService, Display.DEFAULT_DISPLAY)
            ?: return null
        val minimum = info.javaClass.getField("brightnessMinimum").getFloat(info)
        val maximum = info.javaClass.getField("brightnessMaximum").getFloat(info)
        (minimum to maximum).takeIf { maximum > minimum && maximum <= 1f && minimum >= 0f }
    }.onFailure { Log.w(TAG, "Could not read the display's brightness range", it) }
        .getOrNull()

    private fun oplusBrightnessForPercentage(value: Int): Float = rawBrightnessForSlider(
        level = value.coerceIn(1, 100) / 100f,
        minimum = oplusBrightnessRange.first,
        maximum = oplusBrightnessRange.last,
    )

    private fun readOplusBrightnessRange(): IntRange {
        fun readProperty(name: String, fallback: Int): Int = runCommand(
            "/system/bin/getprop",
            name,
        ).takeIf { it.exitCode == 0 }
            ?.output
            ?.trim()
            ?.toIntOrNull()
            ?: fallback

        val minimum = readProperty(
            OPLUS_BRIGHTNESS_MIN_PROPERTY,
            OPLUS_DEFAULT_BRIGHTNESS_MIN,
        ).coerceAtLeast(0)
        val maximum = readProperty(
            OPLUS_BRIGHTNESS_MAX_PROPERTY,
            OPLUS_DEFAULT_BRIGHTNESS_MAX,
        ).coerceAtLeast(minimum + 1)
        return minimum..maximum
    }

    /**
     * The shell's Bluetooth adapter. A Shiiki process never runs ActivityThread's
     * initializeMainlineModules, so Bluetooth's service manager is unset and every adapter came back
     * empty ("BluetoothServiceManager is null"): this helper read no Bluetooth device and could
     * connect none (seen on the Pixel, 2026-11-18). Set it once, as an app's start-up does.
     */
    private fun shellBluetoothAdapter(): android.bluetooth.BluetoothAdapter? {
        ensureBluetoothServiceManager()
        return shellPackageContext()?.getSystemService(BluetoothManager::class.java)?.adapter
    }

    private fun ensureBluetoothServiceManager() {
        if (bluetoothServiceManagerSet) return
        synchronized(this) {
            if (bluetoothServiceManagerSet) return
            runCatching {
                val initializer = Class.forName("android.bluetooth.BluetoothFrameworkInitializer")
                val current = runCatching {
                    initializer.getMethod("getBluetoothServiceManager").invoke(null)
                }.getOrNull()
                if (current == null) {
                    val manager = Class.forName("android.os.BluetoothServiceManager")
                        .getDeclaredConstructor().newInstance()
                    initializer.getMethod("setBluetoothServiceManager", manager.javaClass)
                        .invoke(null, manager)
                    Log.i(TAG, "Bluetooth service manager set for the helper")
                }
            }.onFailure { Log.w(TAG, "Could not set Bluetooth's service manager", it) }
            bluetoothServiceManagerSet = true
        }
    }

    @Volatile private var bluetoothServiceManagerSet = false

    private fun shellPackageContext(): Context? = runCatching {
        serviceContext?.createPackageContext(SHELL_PACKAGE, Context.CONTEXT_IGNORE_SECURITY)
    }.onFailure { Log.w(TAG, "Could not create shell package context", it) }
        .getOrNull()

    private fun shellLauncherApps(): LauncherApps? =
        shellPackageContext()?.getSystemService(LauncherApps::class.java)

    private inline fun <T> withShellBinderIdentity(defaultValue: T, block: () -> T): T {
        val identity = Binder.clearCallingIdentity()
        return try {
            runCatching(block)
                .onFailure { error -> Log.w(TAG, "Shiiki shortcut operation failed", error) }
                .getOrDefault(defaultValue)
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    private fun shortcutQueryFlags(): Int =
        LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED
            } else {
                0
            }

    private fun shortcutKind(shortcut: android.content.pm.ShortcutInfo): String = when {
        shortcut.isDeclaredInManifest -> "Static"
        shortcut.isDynamic -> "Dynamic"
        shortcut.isPinned -> "Pinned"
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && shortcut.isCached -> "Suggested"
        else -> "Shortcut"
    }

    override fun getRightBackGestureInsetScale(): String = getBackGestureInsetScale(
        RIGHT_BACK_GESTURE_SCALE_KEY,
    )

    override fun setRightBackGestureInsetScale(value: String): Boolean = setBackGestureInsetScale(
        RIGHT_BACK_GESTURE_SCALE_KEY,
        value,
    )

    override fun clearRightBackGestureInsetScale(): Boolean = clearBackGestureInsetScale(
        RIGHT_BACK_GESTURE_SCALE_KEY,
    )

    override fun getLeftBackGestureInsetScale(): String = getBackGestureInsetScale(
        LEFT_BACK_GESTURE_SCALE_KEY,
    )

    override fun setLeftBackGestureInsetScale(value: String): Boolean = setBackGestureInsetScale(
        LEFT_BACK_GESTURE_SCALE_KEY,
        value,
    )

    override fun clearLeftBackGestureInsetScale(): Boolean = clearBackGestureInsetScale(
        LEFT_BACK_GESTURE_SCALE_KEY,
    )

    @Suppress("DEPRECATION")
    override fun getRecentTasks(maxCount: Int): Array<String> = runCatching {
        val activityManager = shellActivityManager() ?: return emptyArray()
        activityManager.getRecentTasks(
            maxCount.coerceIn(1, 50),
            ActivityManager.RECENT_IGNORE_UNAVAILABLE,
        ).mapNotNull { task ->
            if (task.numActivities <= 0) return@mapNotNull null
            val taskId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                task.taskId
            } else {
                @Suppress("DEPRECATION")
                task.persistentId
            }
            // A task can temporarily expose a helper activity from another package (for example
            // Settings search). The base activity is the stable app identity shown by Recents.
            val component = task.baseActivity
                ?: task.topActivity
                ?: task.baseIntent.component
                ?: return@mapNotNull null
            if (taskId < 0) return@mapNotNull null
            listOf(taskId.toString(), component.packageName, component.className)
                .joinToString(RECENT_TASK_FIELD_SEPARATOR)
        }.toTypedArray()
    }.onFailure { Log.w(TAG, "Could not read recent tasks", it) }
        .getOrDefault(emptyArray())

    @Suppress("DEPRECATION")
    @SuppressLint("BlockedPrivateApi", "PrivateApi")
    override fun moveRecentTaskToFront(taskId: Int): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val activityManager = shellActivityManager() ?: return false
            activityManager.moveTaskToFront(taskId, ActivityManager.MOVE_TASK_NO_USER_ACTION)
            return true
        }

        // ActivityManager uses the app package name even inside the shell user-service process.
        // Call the task service with the shell package so system_server can validate uid 2000.
        val activityTaskManagerClass = Class.forName("android.app.ActivityTaskManager")
        val activityTaskManager = activityTaskManagerClass
            .getDeclaredMethod("getService")
            .apply { isAccessible = true }
            .invoke(null)
            ?: return false
        val moveTaskToFront = activityTaskManager.javaClass.methods.firstOrNull {
            it.name == "moveTaskToFront" && it.parameterTypes.size == 5
        } ?: return false
        moveTaskToFront.invoke(
            activityTaskManager,
            null,
            SHELL_PACKAGE,
            taskId,
            ActivityManager.MOVE_TASK_NO_USER_ACTION,
            null,
        )
        true
    }.onFailure { Log.w(TAG, "Could not move task $taskId to front", it) }
        .getOrDefault(false)

    @SuppressLint("BlockedPrivateApi", "PrivateApi")
    override fun launchRecentTaskInFloatingWindow(
        taskId: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ): Boolean = runCatching {
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            taskId < 0 ||
            left < 0 ||
            top < 0 ||
            right <= left ||
            bottom <= top
        ) {
            return false
        }

        // ColorOS does not use Android's standard freeform mode for Flexible Window. Supplying
        // mode 5 is accepted but silently opens the task fullscreen. Use the exact recent-task
        // launch bundle emitted by ColorOS 16's own Floating Window shortcut.
        if (isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)) {
            return launchOplusRecentTaskInFloatingWindow(taskId)
        }

        val options = ActivityOptions.makeBasic().apply {
            setLaunchBounds(Rect(left, top, right, bottom))
        }
        ActivityOptions::class.java
            .getDeclaredMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .invoke(options, WINDOWING_MODE_FREEFORM)

        val activityTaskManagerClass = Class.forName("android.app.ActivityTaskManager")
        val activityTaskManager = activityTaskManagerClass
            .getDeclaredMethod("getService")
            .apply { isAccessible = true }
            .invoke(null)
            ?: return false
        val startActivityFromRecents = activityTaskManager.javaClass.methods.firstOrNull { method ->
            method.name == "startActivityFromRecents" &&
                method.parameterTypes.size == 2 &&
                method.parameterTypes[0] == Int::class.javaPrimitiveType
        } ?: return false
        val result = startActivityFromRecents.invoke(
            activityTaskManager,
            taskId,
            options.toBundle(),
        )
        result !is Int || result >= 0
    }.onFailure { Log.w(TAG, "Could not launch task $taskId in a floating window", it) }
        .getOrDefault(false)

    @SuppressLint("BlockedPrivateApi", "PrivateApi")
    override fun launchAppInFloatingWindow(
        packageName: String,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ): Boolean = withShellBinderIdentity(false) {
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            !isValidForceStopPackageName(packageName) ||
            left < 0 ||
            top < 0 ||
            right <= left ||
            bottom <= top
        ) {
            return@withShellBinderIdentity false
        }

        selectRecentTaskForPackage(getRecentTasks(50), packageName)?.let { existingTask ->
            return@withShellBinderIdentity launchRecentTaskInFloatingWindow(
                existingTask.taskId,
                left,
                top,
                right,
                bottom,
            )
        }

        val shellContext = shellPackageContext()
            ?: return@withShellBinderIdentity false
        val launchIntent = shellContext.packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
            )
            ?: return@withShellBinderIdentity false

        if (isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)) {
            // ColorOS only honors its Flexible Window bundle for a task that already exists.
            // Create that task behind the still-visible Quick Apps overlay without moving it to
            // the front, then feed the new task id through the same verified Recents path.
            val backgroundOptions = ActivityOptions.makeBasic()
            val avoidMoveToFront = ActivityOptions::class.java.methods.firstOrNull { method ->
                method.name == "setAvoidMoveToFront" && method.parameterTypes.isEmpty()
            } ?: return@withShellBinderIdentity false
            avoidMoveToFront.invoke(backgroundOptions)
            shellContext.startActivity(launchIntent, backgroundOptions.toBundle())
            repeat(12) {
                selectRecentTaskForPackage(getRecentTasks(50), packageName)?.let { createdTask ->
                    return@withShellBinderIdentity launchOplusRecentTaskInFloatingWindow(
                        createdTask.taskId,
                    )
                }
                Thread.sleep(50L)
            }
            return@withShellBinderIdentity false
        }

        val options = ActivityOptions.makeBasic().apply {
            setLaunchBounds(Rect(left, top, right, bottom))
        }
        ActivityOptions::class.java
            .getDeclaredMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .invoke(options, WINDOWING_MODE_FREEFORM)
        shellContext.startActivity(launchIntent, options.toBundle())
        true
    }

    @SuppressLint("BlockedPrivateApi", "PrivateApi")
    private fun launchOplusRecentTaskInFloatingWindow(taskId: Int): Boolean = runCatching {
        val activityTaskManagerClass = Class.forName("android.app.ActivityTaskManager")
        val activityTaskManager = activityTaskManagerClass
            .getDeclaredMethod("getService")
            .apply { isAccessible = true }
            .invoke(null)
            ?: return false
        val startActivityFromRecents = activityTaskManager.javaClass.methods.firstOrNull { method ->
            method.name == "startActivityFromRecents" &&
                method.parameterTypes.size == 2 &&
                method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                method.parameterTypes[1] == Bundle::class.java
        } ?: return false
        val options = Bundle().apply {
            putInt(OPLUS_ZOOM_TASK_ID_FROM_RECENTS, taskId)
            putInt(OPLUS_ZOOM_LAUNCH_FLAGS, OPLUS_FLOATING_WINDOW_FROM_RECENTS)
            putBundle(
                OPLUS_ACTIVITY_EXTRA,
                Bundle().apply { putInt(OPLUS_EXPECTED_NEW_TASK, taskId) },
            )
        }
        val result = startActivityFromRecents.invoke(activityTaskManager, taskId, options)
        result !is Int || result != -92
    }.onFailure { Log.w(TAG, "ColorOS could not float recent task $taskId", it) }
        .getOrDefault(false)

    override fun allowGestureControlAppBubbles(channelId: String): Boolean {
        if (!channelId.matches(Regex("[A-Za-z0-9_.-]{1,100}"))) return false
        val appAllowed = runCommand(
            "/system/bin/cmd",
            "notification",
            "set_bubbles",
            BuildConfig.APPLICATION_ID,
            "1",
        ).exitCode == 0
        if (!appAllowed) return false
        return runCommand(
            "/system/bin/cmd",
            "notification",
            "set_bubbles_channel",
            BuildConfig.APPLICATION_ID,
            channelId,
            "true",
        ).exitCode == 0
    }

    override fun launchRecentTaskInSplitScreen(taskId: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || taskId < 0) return false

        // Android 12+ split screen is owned by WM Shell rather than the legacy ActivityManager
        // docked stack. Calling the same shell controller used by System UI lets the selected
        // task become the top/left stage while the task already under our overlay remains beside it.
        val help = runWmShellCommand("help")
        if (!wmShellSupportsSplitScreen(help.exitCode, help.output)) {
            Log.w(TAG, "WM Shell does not expose the split-screen task command")
            return false
        }
        val result = runWmShellCommand(
            "splitscreen",
            "moveToSideStage",
            taskId.toString(),
            SPLIT_POSITION_TOP_OR_LEFT.toString(),
        )
        if (!wmShellSplitScreenCommandSucceeded(result.exitCode, result.output)) {
            Log.w(TAG, "Could not move task $taskId into split screen: ${result.output.trim()}")
            return false
        }
        return true
    }

    @SuppressLint("BlockedPrivateApi", "PrivateApi")
    override fun setClipQuietly(label: String, mimeType: String, uri: String): Boolean = withShellBinderIdentity(false) {
        val description = ClipDescription(label, arrayOf(mimeType)).apply {
            extras = PersistableBundle().apply { putBoolean(SUPPRESS_CLIPBOARD_OVERLAY, true) }
        }
        val clip = ClipData(description, ClipData.Item(android.net.Uri.parse(uri)))
        // ClipboardManager would name this app as the source, which the shell uid doesn't own, so
        // call the clipboard service directly as com.android.shell. The signature has grown over
        // releases (attribution tag, then device id); fill whatever this build takes.
        val binder = SystemServiceHelper.getSystemService(Context.CLIPBOARD_SERVICE)
        val clipboard = Class.forName("android.content.IClipboard\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)
        val method = clipboard.javaClass.methods.first { it.name == "setPrimaryClip" }
        var strings = 0
        var ints = 0
        val args = method.parameterTypes.map { type ->
            when (type) {
                ClipData::class.java -> clip
                String::class.java -> if (strings++ == 0) SHELL_PACKAGE else null
                Int::class.javaPrimitiveType -> if (ints++ == 0) Process.myUid() / 100_000 else 0
                else -> null
            }
        }
        method.invoke(clipboard, *args.toTypedArray())
        true
    }

    override fun launchAppInSplitScreen(packageName: String): Boolean = withShellBinderIdentity(false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !isValidForceStopPackageName(packageName)) {
            return@withShellBinderIdentity false
        }
        selectRecentTaskForPackage(getRecentTasks(50), packageName)?.let { existingTask ->
            return@withShellBinderIdentity launchRecentTaskInSplitScreen(existingTask.taskId)
        }
        // No task yet: create one behind the current app without bringing it forward, then
        // split it in exactly as Visual Recents splits an existing task.
        val shellContext = shellPackageContext() ?: return@withShellBinderIdentity false
        val launchIntent = shellContext.packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            ?: return@withShellBinderIdentity false
        val backgroundOptions = ActivityOptions.makeBasic()
        val avoidMoveToFront = ActivityOptions::class.java.methods.firstOrNull { method ->
            method.name == "setAvoidMoveToFront" && method.parameterTypes.isEmpty()
        } ?: return@withShellBinderIdentity false
        avoidMoveToFront.invoke(backgroundOptions)
        shellContext.startActivity(launchIntent, backgroundOptions.toBundle())
        repeat(12) {
            selectRecentTaskForPackage(getRecentTasks(50), packageName)?.let { createdTask ->
                return@withShellBinderIdentity launchRecentTaskInSplitScreen(createdTask.taskId)
            }
            Thread.sleep(50L)
        }
        false
    }

    private fun runWmShellCommand(vararg arguments: String): CommandResult = runCommand(
        "/system/bin/dumpsys",
        "activity",
        "service",
        SYSTEM_UI_SERVICE,
        "WMShell",
        *arguments,
    )

    override fun getTopResumedPackageName(): String? {
        val result = runCommand("/system/bin/dumpsys", "activity", "activities")
        return if (result.exitCode == 0) parseTopResumedPackageName(result.output) else null
    }

    @SuppressLint("BlockedPrivateApi", "PrivateApi")
    override fun removeRecentTask(taskId: Int): Boolean = runCatching {
        if (taskId < 0) return false
        val activityTaskManagerClass = Class.forName("android.app.ActivityTaskManager")
        val activityTaskManager = activityTaskManagerClass
            .getDeclaredMethod("getService")
            .apply { isAccessible = true }
            .invoke(null)
            ?: return false
        val removeTask = activityTaskManager.javaClass.methods.firstOrNull { method ->
            method.name == "removeTask" &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == Int::class.javaPrimitiveType
        } ?: return false
        (removeTask.invoke(activityTaskManager, taskId) as? Boolean) ?: true
    }.onFailure { Log.w(TAG, "Could not remove recent task $taskId", it) }
        .getOrDefault(false)

    @SuppressLint("BlockedPrivateApi", "PrivateApi")
    override fun removeAllRecentTasks(): Boolean = runCatching {
        val activityTaskManager = Class.forName("android.app.ActivityTaskManager")
            .getDeclaredMethod("getService")
            .apply { isAccessible = true }
            .invoke(null)
            ?: return false
        // What the Clear all button in Android's own Recents calls.
        val removeAll = activityTaskManager.javaClass.methods.firstOrNull { method ->
            method.name == "removeAllVisibleRecentTasks" && method.parameterTypes.isEmpty()
        }
        if (removeAll != null) {
            removeAll.invoke(activityTaskManager)
            return true
        }
        getRecentTasks(50)
            .mapNotNull(::parseRecentTaskDescriptor)
            .map { removeRecentTask(it.taskId) }
            .all { it }
    }.onFailure { Log.w(TAG, "Could not remove all recent tasks", it) }
        .getOrDefault(false)

    override fun forceStopPackage(packageName: String): Boolean {
        if (!isValidForceStopPackageName(packageName)) return false
        return runCommand(
            "/system/bin/am",
            "force-stop",
            "--user",
            "current",
            packageName,
        ).let { result ->
            if (result.exitCode != 0) {
                Log.w(TAG, "Could not force-stop $packageName: ${result.output.trim()}")
            }
            result.exitCode == 0
        }
    }

    override fun getAppBackgroundState(packageName: String): String? {
        if (!isValidForceStopPackageName(packageName)) return null
        val allowlist = runCommand("/system/bin/cmd", "deviceidle", "whitelist")
        val runAny = runCommand("/system/bin/cmd", "appops", "get", packageName, APP_OP_RUN_ANY_IN_BACKGROUND)
        val unused = runCommand("/system/bin/cmd", "appops", "get", packageName, APP_OP_AUTO_REVOKE_IF_UNUSED)
        val runAnyMode = appOpModeOf(runAny.output, APP_OP_RUN_ANY_IN_BACKGROUND)
        val unusedMode = appOpModeOf(unused.output, APP_OP_AUTO_REVOKE_IF_UNUSED)
        if (allowlist.exitCode != 0 || runAnyMode == null || unusedMode == null) {
            Log.w(
                TAG,
                "Could not read background state of $packageName: allowlist exit ${allowlist.exitCode}, " +
                    "run-any '${runAny.output.trim()}', unused '${unused.output.trim()}'",
            )
            return null
        }
        return encodeAppBackgroundState(allowlistKindOf(allowlist.output, packageName), runAnyMode, unusedMode)
    }

    override fun setAppBatteryUnrestricted(packageName: String, unrestricted: Boolean): Boolean {
        if (!isValidForceStopPackageName(packageName)) return false
        // As Settings does it: background use allowed either way, then on or off the allowlist.
        val allow = runCommand("/system/bin/cmd", "appops", "set", packageName, APP_OP_RUN_ANY_IN_BACKGROUND, "allow")
        val list = runCommand("/system/bin/cmd", "deviceidle", "whitelist", (if (unrestricted) "+" else "-") + packageName)
        if (allow.exitCode != 0 || list.exitCode != 0) {
            Log.w(TAG, "Could not set battery mode of $packageName: ${allow.output.trim()} ${list.output.trim()}")
            return false
        }
        return true
    }

    override fun setAppManagedIfUnused(packageName: String, managed: Boolean): Boolean {
        if (!isValidForceStopPackageName(packageName)) return false
        val set = runCommand(
            "/system/bin/cmd", "appops", "set", "--uid", packageName, APP_OP_AUTO_REVOKE_IF_UNUSED,
            if (managed) "allow" else "ignore",
        )
        if (set.exitCode != 0) {
            Log.w(TAG, "Could not set manage-if-unused of $packageName: ${set.output.trim()}")
            return false
        }
        if (!managed) {
            // Settings wakes the app when the switch goes off; an app that was not put away is unchanged.
            runCommand("/system/bin/cmd", "app_hibernation", "set-state", "--user", "current", packageName, "false")
            runCommand("/system/bin/cmd", "app_hibernation", "set-state", "--global", packageName, "false")
        }
        return true
    }

    override fun getActiveApps(): Array<String> = runCatching {
        val activityManager = shellActivityManager() ?: return emptyArray()
        // As the shell user this lists every app's services, which is what Android's Active apps
        // (the Quick Settings footer count) is built from.
        @Suppress("DEPRECATION")
        activityManager.getRunningServices(MAX_RUNNING_SERVICES).mapNotNull { service ->
            val packageName = service.service?.packageName ?: return@mapNotNull null
            if (!service.foreground) return@mapNotNull null
            listOf(packageName, service.uid.toString(), service.activeSince.toString())
                .joinToString(ACTIVE_APP_FIELD_SEPARATOR)
        }.toTypedArray()
    }.onFailure { Log.w(TAG, "Could not read active apps", it) }
        .getOrDefault(emptyArray())

    override fun stopApp(packageName: String): Boolean {
        if (!isValidForceStopPackageName(packageName)) return false
        return runCommand(
            "/system/bin/am",
            "stop-app",
            "--user",
            "current",
            packageName,
        ).let { result ->
            val succeeded = amCommandSucceeded(result.exitCode, result.output)
            if (!succeeded) Log.w(TAG, "Could not stop $packageName: ${result.output.trim()}")
            succeeded
        }
    }

    override fun getRecentTaskThumbnail(
        taskId: Int,
        maxWidth: Int,
        maxHeight: Int,
    ): ByteArray = taskSnapshotPreview(
        taskId = taskId,
        maxWidth = maxWidth.coerceIn(120, 960),
        maxHeight = maxHeight.coerceIn(90, 720),
        fast = false,
    )

    // Big enough to fill the screen while Visual Recents hands over to the app, and JPEG, which
    // encodes several times faster than WebP, so it arrives while the card is still small.
    override fun getRecentTaskScreen(
        taskId: Int,
        maxWidth: Int,
        maxHeight: Int,
    ): ByteArray = taskSnapshotPreview(
        taskId = taskId,
        maxWidth = maxWidth.coerceIn(120, 1600),
        maxHeight = maxHeight.coerceIn(90, 2400),
        fast = true,
    )

    @SuppressLint("BlockedPrivateApi", "PrivateApi")
    private fun taskSnapshotPreview(
        taskId: Int,
        maxWidth: Int,
        maxHeight: Int,
        fast: Boolean,
    ): ByteArray {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || taskId < 0) return byteArrayOf()
        return runCatching {
            val activityTaskManagerClass = Class.forName("android.app.ActivityTaskManager")
            val activityTaskManager = activityTaskManagerClass
                .getDeclaredMethod("getService")
                .apply { isAccessible = true }
                .invoke(null)
                ?: return byteArrayOf()
            // Android 17 moved snapshot operations off IActivityTaskManager and onto a new
            // ITaskSnapshotManager binder. Older Android releases keep the methods directly on
            // IActivityTaskManager, so resolve the new manager when present and otherwise use the
            // legacy service unchanged.
            val taskSnapshotApi = activityTaskManager.javaClass.methods
                .firstOrNull { method ->
                    method.name == "getTaskSnapshotManager" && method.parameterTypes.isEmpty()
                }
                ?.let { getManager ->
                    runCatching { getManager.invoke(activityTaskManager) }
                        .onFailure { error -> Log.w(TAG, "Could not get task snapshot manager", error) }
                        .getOrNull()
                }
                ?: activityTaskManager
            if (loggedTaskSnapshotApi.compareAndSet(false, true)) {
                val snapshotMethods = taskSnapshotApi.javaClass.methods
                    .filter { method -> method.name.contains("snapshot", ignoreCase = true) }
                    .joinToString(separator = "\n") { method -> method.toGenericString() }
                    .ifBlank { "<none>" }
                Log.i(
                    TAG,
                    "Task snapshot API on ${Build.MANUFACTURER} ${Build.MODEL} " +
                        "API ${Build.VERSION.SDK_INT}:\n$snapshotMethods",
                )
            }
            val managerGetTaskSnapshotMethods = taskSnapshotApi.javaClass.methods.filter { method ->
                method.name == "getTaskSnapshot" &&
                    method.parameterTypes.contentEquals(
                        arrayOf(
                            Int::class.javaPrimitiveType,
                            Long::class.javaPrimitiveType,
                            Int::class.javaPrimitiveType,
                        ),
                    )
            }
            for (getTaskSnapshot in managerGetTaskSnapshotMethods) {
                for (resolution in taskSnapshotResolutionCandidates()) {
                    val snapshot = runCatching {
                        getTaskSnapshot.invoke(taskSnapshotApi, taskId, -1L, resolution)
                    }.onFailure { error ->
                        Log.w(
                            TAG,
                            "Android 17 getTaskSnapshot failed for task $taskId " +
                                "at resolution $resolution",
                            error,
                        )
                    }.getOrNull() ?: continue
                    val preview = runCatching {
                        compressTaskSnapshot(
                            snapshot = snapshot,
                            maxWidth = maxWidth,
                            maxHeight = maxHeight,
                            fast = fast,
                        )
                    }.onFailure { error ->
                        Log.w(
                            TAG,
                            "Could not compress ${snapshot.javaClass.name} for task $taskId",
                            error,
                        )
                    }.getOrDefault(byteArrayOf())
                    if (preview.isNotEmpty()) {
                        Log.d(TAG, "Loaded Android 17 task $taskId preview at resolution $resolution")
                        return@runCatching preview
                    }
                }
            }
            val getTaskSnapshotMethods = taskSnapshotApi.javaClass.methods
                .filter { method ->
                    method.name == "getTaskSnapshot" &&
                        method.parameterTypes.firstOrNull() == Int::class.javaPrimitiveType &&
                        method.parameterTypes.size in 2..3 &&
                        method.parameterTypes.drop(1).all { parameterType ->
                            parameterType == Boolean::class.javaPrimitiveType
                        }
                }
                .sortedByDescending { it.parameterTypes.size }
            for (getTaskSnapshot in getTaskSnapshotMethods) {
                for (
                    booleanArguments in taskSnapshotBooleanArgumentCandidates(
                        getTaskSnapshot.parameterTypes.size,
                    )
                ) {
                    val invocationArguments = Array<Any>(1 + booleanArguments.size) { index ->
                        if (index == 0) taskId else booleanArguments[index - 1]
                    }
                    val snapshot = runCatching {
                        getTaskSnapshot.invoke(taskSnapshotApi, *invocationArguments)
                    }.onFailure { error ->
                        Log.w(
                            TAG,
                            "${getTaskSnapshot.name}${getTaskSnapshot.parameterTypes.toList()} " +
                                "failed for task $taskId with ${booleanArguments.toList()}",
                            error,
                        )
                    }.getOrNull()
                    if (snapshot == null) {
                        Log.d(
                            TAG,
                            "${getTaskSnapshot.name} returned null for task $taskId " +
                                "with ${booleanArguments.toList()}",
                        )
                        continue
                    }
                    val preview = runCatching {
                        compressTaskSnapshot(
                            snapshot = snapshot,
                            maxWidth = maxWidth,
                            maxHeight = maxHeight,
                            fast = fast,
                        )
                    }.onFailure { error ->
                        Log.w(
                            TAG,
                            "Could not compress ${snapshot.javaClass.name} for task $taskId",
                            error,
                        )
                    }.getOrDefault(byteArrayOf())
                    if (preview.isEmpty()) {
                        Log.d(
                            TAG,
                            "${snapshot.javaClass.name} produced no preview for task $taskId",
                        )
                    }
                    if (preview.isNotEmpty()) {
                        Log.d(
                            TAG,
                            "Loaded task $taskId preview with ${booleanArguments.toList()}",
                        )
                        return@runCatching preview
                    }
                }
            }
            val managerTakeTaskSnapshotMethods = taskSnapshotApi.javaClass.methods.filter { method ->
                method.name == "takeTaskSnapshot" &&
                    method.parameterTypes.contentEquals(
                        arrayOf(
                            Int::class.javaPrimitiveType,
                            Boolean::class.javaPrimitiveType,
                            Boolean::class.javaPrimitiveType,
                            Boolean::class.javaPrimitiveType,
                        ),
                    )
            }
            for (takeTaskSnapshot in managerTakeTaskSnapshotMethods) {
                val snapshot = runCatching {
                    takeTaskSnapshot.invoke(taskSnapshotApi, taskId, true, true, false)
                }.onFailure { error ->
                    Log.w(TAG, "Android 17 takeTaskSnapshot failed for task $taskId", error)
                }.getOrNull() ?: continue
                val preview = runCatching {
                    compressTaskSnapshot(
                        snapshot = snapshot,
                        maxWidth = maxWidth,
                        maxHeight = maxHeight,
                        fast = fast,
                    )
                }.onFailure { error ->
                    Log.w(
                        TAG,
                        "Could not compress captured ${snapshot.javaClass.name} for task $taskId",
                        error,
                    )
                }.getOrDefault(byteArrayOf())
                if (preview.isNotEmpty()) {
                    Log.d(TAG, "Captured Android 17 task $taskId preview")
                    return@runCatching preview
                }
            }
            val takeTaskSnapshotMethods = taskSnapshotApi.javaClass.methods.filter { method ->
                method.name == "takeTaskSnapshot" &&
                    method.parameterTypes.size == 2 &&
                    method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    method.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }
            for (takeTaskSnapshot in takeTaskSnapshotMethods) {
                // `updateCache = true` respects the task's secure/theme-snapshot policy. This
                // captures the currently visible app when no cached Recents image exists yet.
                val snapshot = runCatching {
                    takeTaskSnapshot.invoke(taskSnapshotApi, taskId, true)
                }.onFailure { error ->
                    Log.w(TAG, "takeTaskSnapshot failed for task $taskId", error)
                }.getOrNull() ?: continue
                val preview = runCatching {
                    compressTaskSnapshot(
                        snapshot = snapshot,
                        maxWidth = maxWidth,
                        maxHeight = maxHeight,
                        fast = fast,
                    )
                }.onFailure { error ->
                    Log.w(
                        TAG,
                        "Could not compress captured ${snapshot.javaClass.name} for task $taskId",
                        error,
                    )
                }.getOrDefault(byteArrayOf())
                if (preview.isNotEmpty()) {
                    Log.d(TAG, "Captured visible task $taskId preview")
                    return@runCatching preview
                }
            }
            byteArrayOf()
        }.onFailure { Log.w(TAG, "Could not read thumbnail for task $taskId", it) }
            .getOrDefault(byteArrayOf())
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun compressTaskSnapshot(
        snapshot: Any,
        maxWidth: Int,
        maxHeight: Int,
        fast: Boolean,
    ): ByteArray {
        // Android 17 deliberately makes TaskSnapshot#getHardwareBuffer() return null and exposes
        // wrapToBitmap() instead. Prefer that API when available, then retain the legacy hardware
        // buffer path for Android 10-16.
        val wrappedBitmap = runCatching {
            snapshot.javaClass.getMethod("wrapToBitmap").invoke(snapshot) as? Bitmap
        }.getOrNull()
        if (wrappedBitmap != null) {
            return try {
                val softwareBitmap = wrappedBitmap.copy(Bitmap.Config.ARGB_8888, false)
                    ?: return byteArrayOf()
                compressSoftwareTaskBitmap(softwareBitmap, maxWidth, maxHeight, fast)
            } finally {
                wrappedBitmap.recycle()
                runCatching { snapshot.javaClass.getMethod("closeBuffer").invoke(snapshot) }
            }
        }

        val hardwareBuffer = snapshot.javaClass
            .getMethod("getHardwareBuffer")
            .invoke(snapshot) as? HardwareBuffer
            ?: return byteArrayOf()
        return try {
            val colorSpace = runCatching {
                snapshot.javaClass.getMethod("getColorSpace").invoke(snapshot) as? ColorSpace
            }.getOrNull() ?: ColorSpace.get(ColorSpace.Named.SRGB)
            val hardwareBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, colorSpace)
                ?: return byteArrayOf()
            val softwareBitmap = hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false)
                ?: return byteArrayOf()
            compressSoftwareTaskBitmap(softwareBitmap, maxWidth, maxHeight, fast)
        } finally {
            hardwareBuffer.close()
        }
    }

    private fun compressSoftwareTaskBitmap(
        softwareBitmap: Bitmap,
        maxWidth: Int,
        maxHeight: Int,
        fast: Boolean,
    ): ByteArray {
        val (cropWidth, cropHeight) = taskPreviewCropSize(
            sourceWidth = softwareBitmap.width,
            sourceHeight = softwareBitmap.height,
            targetWidth = maxWidth,
            targetHeight = maxHeight,
        )
        val croppedBitmap = if (
            cropWidth == softwareBitmap.width && cropHeight == softwareBitmap.height
        ) {
            softwareBitmap
        } else {
            Bitmap.createBitmap(
                softwareBitmap,
                (softwareBitmap.width - cropWidth) / 2,
                (softwareBitmap.height - cropHeight) / 2,
                cropWidth,
                cropHeight,
            )
        }
        val scale = minOf(
            maxWidth.toFloat() / croppedBitmap.width.coerceAtLeast(1),
            maxHeight.toFloat() / croppedBitmap.height.coerceAtLeast(1),
            1f,
        )
        val outputBitmap = if (scale < 0.995f) {
            Bitmap.createScaledBitmap(
                croppedBitmap,
                (croppedBitmap.width * scale).toInt().coerceAtLeast(1),
                (croppedBitmap.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            croppedBitmap
        }
        return try {
            ByteArrayOutputStream().use { output ->
                val format = when {
                    fast -> Bitmap.CompressFormat.JPEG
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Bitmap.CompressFormat.WEBP_LOSSY
                    else -> {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                    }
                }
                if (outputBitmap.compress(format, if (fast) 90 else 88, output)) output.toByteArray()
                else byteArrayOf()
            }
        } finally {
            if (outputBitmap !== croppedBitmap) outputBitmap.recycle()
            if (croppedBitmap !== softwareBitmap) croppedBitmap.recycle()
            softwareBitmap.recycle()
        }
    }

    private fun shellActivityManager(): ActivityManager? = runCatching {
        serviceContext
            ?.createPackageContext(SHELL_PACKAGE, Context.CONTEXT_IGNORE_SECURITY)
            ?.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    }.getOrNull()

    private fun getBackGestureInsetScale(key: String): String = runCommand(
        "/system/bin/settings",
        "get",
        "secure",
        key,
    ).let { result ->
        if (result.exitCode == 0) result.output.trim().ifBlank { UNSET_SETTING }
        else UNSET_SETTING
    }

    private fun setBackGestureInsetScale(key: String, value: String): Boolean = runCommand(
        "/system/bin/settings",
        "put",
        "secure",
        key,
        value,
    ).exitCode == 0

    private fun clearBackGestureInsetScale(key: String): Boolean = runCommand(
        "/system/bin/settings",
        "delete",
        "secure",
        key,
    ).exitCode == 0

    override fun allowScreenCaptureWithoutAsking(): Boolean =
        runCommand("/system/bin/appops", "set", "com.rohitvarma.gesturecontrol", "PROJECT_MEDIA", "allow").exitCode == 0

    override fun startScreenRecording(path: String): Boolean = screenRecorder.start(path)

    override fun startScreenRecordingShowingTouches(path: String, showTouches: Boolean): Boolean =
        screenRecorder.start(path, showTouches)

    override fun isScreenRecordingShowingTouches(): Boolean = screenRecorder.showsTouches()

    override fun holdShowTouches(client: IBinder?): Boolean {
        if (client == null) return false
        // Test hook: `setprop debug.gesturecontrol.touch_hold_ms <ms>` makes the hold answer late (a slow settings command).
        val delay = runCatching {
            val p = ProcessBuilder("/system/bin/getprop", "debug.gesturecontrol.touch_hold_ms").start()
            if (p.waitFor(1, java.util.concurrent.TimeUnit.SECONDS)) p.inputStream.bufferedReader().readText().trim().toLongOrNull() else null
        }.getOrNull()
        if (delay != null && delay in 1..20_000) {
            Log.i("GestureScreenRecord", "Test delay before holding Show taps: $delay ms")
            SystemClock.sleep(delay)
        }
        return touchHold.hold(client)
    }

    override fun releaseShowTouches() = touchHold.release("released")

    override fun releaseShowTouchesHeldBy(client: IBinder?) {
        if (client != null) touchHold.release(client, "released by its recording")
    }

    override fun holdScreenShareProtectionOff(client: IBinder?): Boolean =
        client != null && shareProtectionHold.hold(client)

    override fun releaseScreenShareProtectionHeldBy(client: IBinder?) {
        if (client != null) shareProtectionHold.release(client, "released by its recording")
    }

    override fun stopScreenRecording(): String? = screenRecorder.stop()

    override fun getScreenRecordingStartedAt(): Long = screenRecorder.startedAt()

    override fun startSmallScreen(listener: ISmallScreenListener?, giveBackAfterMillis: Long): Bundle =
        smallScreen.start(listener, giveBackAfterMillis)

    override fun setSmallScreenTransform(scale: Float, x: Float, y: Float) = smallScreen.transform(scale, x, y)

    override fun stopSmallScreen(hold: Long) = smallScreen.stopHold(hold, "asked by the app")

    override fun getSmallScreenState(): String = smallScreen.state()

    override fun handOverOneHandedSwipe(toGestureControl: Boolean, restore: String?): String =
        smallScreen.handOverPixelSwipe(toGestureControl, restore.orEmpty())

    override fun destroy() {
        // Stopped in the middle of a restart: finish putting Gesture Control back first.
        restorePendingRestart()
        smallScreen.stop("the helper is stopping")
        if (isQuickControlHelper()) {
            screenRecorder.stop()
            touchHold.release("the helper is stopping")
            shareProtectionHold.release("the helper is stopping")
        }
        watchRelays.stopAll()
        System.exit(0)
    }

    private fun readGlobalToggle(key: String): Boolean = runCommand(
        "/system/bin/settings",
        "get",
        "global",
        key,
    ).let { result -> result.exitCode == 0 && result.output.trim() == "1" }

    private fun startHotspot(connector: ITetheringConnector): Boolean {
        val result = AtomicInteger(Int.MIN_VALUE)
        val latch = CountDownLatch(1)
        val listener = resultListener(result, latch)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            startApi36Hotspot(connector, listener)
        } else {
            callFirstAvailable(
                {
                    connector.startTethering(
                        TETHERING_WIFI,
                        resultReceiver(result, latch),
                        false,
                        SHELL_PACKAGE,
                    )
                },
                {
                    connector.startTethering(
                        TETHERING_WIFI,
                        resultReceiver(result, latch),
                        false,
                    )
                },
            )
        }
        return latch.await(CALLBACK_TIMEOUT_SECONDS, TimeUnit.SECONDS) &&
            result.get() == TETHER_ERROR_NO_ERROR
    }

    @SuppressLint("BlockedPrivateApi")
    @RequiresApi(36)
    private fun startApi36Hotspot(
        connector: ITetheringConnector,
        listener: IIntResultListener,
    ) {
        val request = TetheringManager.TetheringRequest.Builder(
            TetheringManager.TETHERING_WIFI,
        ).build()
        val requestParcel = request.javaClass.getDeclaredMethod("getParcel").let { method ->
            method.isAccessible = true
            method.invoke(request) as android.net.TetheringRequestParcel
        }
        callFirstAvailable(
            { connector.startTethering(requestParcel, SHELL_PACKAGE, null, listener) },
            { connector.startTethering(requestParcel, SHELL_PACKAGE, listener) },
        )
    }

    private fun stopHotspot(connector: ITetheringConnector): Boolean {
        val result = AtomicInteger(Int.MIN_VALUE)
        val latch = CountDownLatch(1)
        val listener = resultListener(result, latch)
        callFirstAvailable(
            { connector.stopTethering(TETHERING_WIFI, SHELL_PACKAGE, null, listener) },
            { connector.stopTethering(TETHERING_WIFI, SHELL_PACKAGE, listener) },
            {
                connector.stopTethering(TETHERING_WIFI)
                result.set(TETHER_ERROR_NO_ERROR)
                latch.countDown()
            },
        )
        return latch.await(CALLBACK_TIMEOUT_SECONDS, TimeUnit.SECONDS) &&
            result.get() == TETHER_ERROR_NO_ERROR
    }

    private fun resultListener(
        result: AtomicInteger,
        latch: CountDownLatch,
    ) = object : IIntResultListener.Stub() {
        override fun onResult(resultCode: Int) {
            result.set(resultCode)
            latch.countDown()
        }
    }

    private fun resultReceiver(
        result: AtomicInteger,
        latch: CountDownLatch,
    ) = object : ResultReceiver(null) {
        override fun onReceiveResult(resultCode: Int, resultData: android.os.Bundle?) {
            result.set(resultCode)
            latch.countDown()
        }
    }

    private fun callFirstAvailable(vararg calls: () -> Unit) {
        var lastFailure: Throwable? = null
        calls.forEach { call ->
            try {
                call()
                return
            } catch (error: NoSuchMethodError) {
                lastFailure = error
            } catch (error: AbstractMethodError) {
                lastFailure = error
            }
        }
        throw lastFailure ?: NoSuchMethodError("No compatible tethering Binder method")
    }

    private fun runCommand(vararg command: String): CommandResult =
        runShellCommand(command.toList()).let { CommandResult(it.exitCode, it.output) }

    private data class CommandResult(
        val exitCode: Int,
        val output: String,
    )

}

internal fun wmShellSupportsSplitScreen(exitCode: Int, output: String): Boolean =
    exitCode == 0 &&
        Regex("(?im)^\\s*splitscreen\\s*$").containsMatchIn(output) &&
        output.contains("moveToSideStage", ignoreCase = true)

internal fun wmShellSplitScreenCommandSucceeded(exitCode: Int, output: String): Boolean {
    if (exitCode != 0) return false
    val failureMarkers = listOf(
        "invalid command",
        "unknown taskid",
        "permission denial",
        "securityexception",
        "illegalargumentexception",
        "error:",
    )
    return failureMarkers.none { marker -> output.contains(marker, ignoreCase = true) }
}

internal fun isValidTcpPort(port: Int): Boolean = port in 1..65_535

/**
 * Android's hidden task-snapshot API uses `false` for a full-resolution snapshot and `true`
 * for a reduced-resolution snapshot. Some OEMs do not retain the reduced copy, so always try the
 * real full-resolution cache first and only fall back to reduced snapshots afterward.
 */
internal fun taskSnapshotBooleanArgumentCandidates(parameterCount: Int): List<BooleanArray> =
    when (parameterCount) {
        2 -> listOf(
            booleanArrayOf(false),
            booleanArrayOf(true),
        )
        3 -> listOf(
            booleanArrayOf(false, true),
            booleanArrayOf(false, false),
            booleanArrayOf(true, true),
            booleanArrayOf(true, false),
        )
        else -> emptyList()
    }

internal fun taskSnapshotResolutionCandidates(): IntArray = intArrayOf(1, 3, 2)

internal fun taskPreviewCropSize(
    sourceWidth: Int,
    sourceHeight: Int,
    targetWidth: Int,
    targetHeight: Int,
): Pair<Int, Int> {
    val safeSourceWidth = sourceWidth.coerceAtLeast(1)
    val safeSourceHeight = sourceHeight.coerceAtLeast(1)
    val targetAspect = targetWidth.coerceAtLeast(1).toFloat() /
        targetHeight.coerceAtLeast(1).toFloat()
    val sourceAspect = safeSourceWidth.toFloat() / safeSourceHeight
    return if (sourceAspect > targetAspect) {
        (safeSourceHeight * targetAspect).roundToInt().coerceAtMost(safeSourceWidth) to
            safeSourceHeight
    } else {
        safeSourceWidth to
            (safeSourceWidth / targetAspect).roundToInt().coerceAtMost(safeSourceHeight)
    }
}

internal fun isValidForceStopPackageName(packageName: String): Boolean =
    packageName.length in 3..255 &&
        packageName.contains('.') &&
        packageName.split('.').all { segment ->
            segment.isNotEmpty() &&
                (segment.first().isLetter() || segment.first() == '_') &&
                segment.all { character ->
                    character.isLetterOrDigit() || character == '_'
                }
        }
