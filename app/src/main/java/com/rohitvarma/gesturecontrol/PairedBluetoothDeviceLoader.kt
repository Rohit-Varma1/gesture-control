package com.rohitvarma.gesturecontrol

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothLeAudio
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Call on a worker thread: acquiring the LE Audio profile has a bounded wait. */
internal class PairedBluetoothDeviceLoader(private val context: Context) {
    fun load(): List<PairedBluetoothDevice> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) return emptyList()

        return try {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                ?: return emptyList()
            val bonded = adapter.bondedDevices.orEmpty()
            val groupIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                bonded.isNotEmpty()
            ) {
                readLeAudioGroupIds(adapter, bonded)
            } else {
                emptyMap()
            }
            val devices = bonded.map { device ->
                val uuids = device.uuids.orEmpty().map { it.uuid }
                val alias = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    device.alias
                } else {
                    null
                }
                PairedBluetoothDevice(
                    name = alias?.takeIf { it.isNotBlank() }
                        ?: device.name?.takeIf { it.isNotBlank() }
                        ?: device.address,
                    address = device.address,
                    leAudioGroupId = groupIds[device.address],
                    supportsA2dp = AUDIO_SINK_UUID in uuids,
                    supportsClassic = device.type == BluetoothDevice.DEVICE_TYPE_CLASSIC ||
                        device.type == BluetoothDevice.DEVICE_TYPE_DUAL,
                    leAudio = uuids.any { it in LE_AUDIO_UUIDS },
                )
            }
            groupPairedBluetoothDevices(devices).also { grouped ->
                val groups = devices.mapNotNull { it.leAudioGroupId }.groupingBy { it }.eachCount()
                val leOnly = devices.count { !it.supportsClassic && it.leAudio }
                Log.i(
                    TAG,
                    "Paired records=${devices.size}, shown=${grouped.size}, LE Audio groups=$groups, " +
                        "LE-only LE Audio records=$leOnly, rows standing for several=" +
                        grouped.count { it.members.size > 1 },
                )
            }
        } catch (error: SecurityException) {
            // Permission can be revoked after the initial check, including during profile binding.
            Log.w(TAG, "Bluetooth permission unavailable while loading paired devices", error)
            emptyList()
        } catch (error: RuntimeException) {
            Log.w(TAG, "Could not load paired Bluetooth devices", error)
            emptyList()
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun readLeAudioGroupIds(
        adapter: BluetoothAdapter,
        devices: Set<BluetoothDevice>,
    ): Map<String, Int> {
        val ready = CountDownLatch(1)
        val lock = Any()
        var proxy: BluetoothProfile? = null
        var finished = false
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, service: BluetoothProfile) {
                val closeLateProxy = synchronized(lock) {
                    if (finished) true else {
                        proxy = service
                        false
                    }
                }
                if (closeLateProxy) {
                    runCatching { adapter.closeProfileProxy(profile, service) }
                }
                ready.countDown()
            }

            override fun onServiceDisconnected(profile: Int) {
                ready.countDown()
            }
        }
        return try {
            if (!adapter.getProfileProxy(context, listener, BluetoothProfile.LE_AUDIO)) {
                Log.i(TAG, "LE Audio grouping: Android gave no LE Audio profile")
                return emptyMap()
            }
            if (!ready.await(PROFILE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                Log.i(TAG, "LE Audio grouping: the profile did not come within $PROFILE_TIMEOUT_MS ms")
                return emptyMap()
            }
            val leAudio = synchronized(lock) { proxy as? BluetoothLeAudio } ?: run {
                Log.i(TAG, "LE Audio grouping: the profile went away before it could be read")
                return emptyMap()
            }
            devices.mapNotNull { device ->
                leAudio.getGroupId(device).takeIf { it != BluetoothLeAudio.GROUP_ID_INVALID }
                    ?.let { device.address to it }
            }.toMap()
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            emptyMap()
        } catch (error: RuntimeException) {
            // Devices without an available LE Audio service still keep their individual rows.
            Log.w(TAG, "LE Audio grouping unavailable", error)
            emptyMap()
        } finally {
            val toClose = synchronized(lock) {
                finished = true
                proxy.also { proxy = null }
            }
            toClose?.let { runCatching { adapter.closeProfileProxy(BluetoothProfile.LE_AUDIO, it) } }
        }
    }

    private companion object {
        const val TAG = "GestureBluetooth"
        const val PROFILE_TIMEOUT_MS = 1_500L
        val AUDIO_SINK_UUID: UUID = UUID.fromString("0000110b-0000-1000-8000-00805f9b34fb")

        /** Audio Stream Control, Published Audio Capabilities, Coordinated Set Identification. */
        val LE_AUDIO_UUIDS: Set<UUID> = listOf("184e", "1850", "1846").mapTo(hashSetOf()) {
            UUID.fromString("0000$it-0000-1000-8000-00805f9b34fb")
        }
    }
}
