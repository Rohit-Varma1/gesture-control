package com.rohitvarma.gesturecontrol

import android.bluetooth.BluetoothClass
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private const val TAG = "GesturePanelDevices"

/** The phone's own battery. */
internal data class PhoneBattery(val percent: Int, val charging: Boolean)

@Composable
internal fun rememberPhoneBattery(context: Context): State<PhoneBattery?> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val initial = remember { readPhoneBattery(context, null) }
    // Listens only while the panel is shown; a panel kept hidden between opens stops listening.
    return produceState(initial, context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(receiverContext: Context?, intent: Intent?) {
                    value = readPhoneBattery(context, intent)
                }
            }
            // The sticky reply fills the value straight away; later changes arrive while shown.
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )?.let { value = readPhoneBattery(context, it) }
            try {
                awaitCancellation()
            } finally {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }
}

private fun readPhoneBattery(context: Context, intent: Intent?): PhoneBattery? {
    val source = intent ?: context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?: return null
    val level = source.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = source.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
    if (level < 0 || scale <= 0) return null
    val status = source.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    return PhoneBattery(
        percent = (level * 100 / scale).coerceIn(0, 100),
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL,
    )
}

/** A connected Bluetooth device; [percent] is null when it does not report battery. */
internal data class BluetoothBattery(val name: String, val percent: Int?, val kind: Kind) {
    enum class Kind { HEADPHONES, WATCH, OTHER }
}

internal fun parseBluetoothBatteries(lines: Array<String>?): List<BluetoothBattery> =
    lines.orEmpty().mapNotNull { line ->
        val parts = line.split('\t')
        val name = parts.getOrNull(0)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val percent = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..100 }
        val kind = when (parts.getOrNull(2)?.toIntOrNull()) {
            BluetoothClass.Device.Major.AUDIO_VIDEO -> BluetoothBattery.Kind.HEADPHONES
            BluetoothClass.Device.Major.WEARABLE -> BluetoothBattery.Kind.WATCH
            else -> BluetoothBattery.Kind.OTHER
        }
        BluetoothBattery(name, percent, kind)
    }

/** A paired Bluetooth audio device media can be moved to. */
internal data class AudioOutputDevice(
    val address: String,
    val name: String,
    val connected: Boolean,
    val active: Boolean,
    val percent: Int?,
)

internal fun parseAudioOutputDevices(lines: Array<String>?): List<AudioOutputDevice> =
    lines.orEmpty().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size < 5 || parts[0].isBlank()) return@mapNotNull null
        AudioOutputDevice(
            address = parts[0],
            name = parts[1].ifBlank { parts[0] },
            connected = parts[2] == "1",
            active = parts[3] == "1",
            percent = parts[4].toIntOrNull()?.takeIf { it in 0..100 },
        )
    }.sortedWith(compareByDescending<AudioOutputDevice> { it.active }.thenByDescending { it.connected })

/** Where media is playing right now. */
internal data class MediaOutput(val name: String, val kind: Kind) {
    enum class Kind { SPEAKER, HEADPHONES, BLUETOOTH, CAST, OTHER }
}

@Composable
internal fun rememberMediaOutput(context: Context, audioManager: AudioManager): State<MediaOutput> {
    val speakerName = remember { MediaOutput("Phone speaker", MediaOutput.Kind.SPEAKER) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(currentMediaOutput(audioManager, speakerName), audioManager, lifecycle) {
        // Routing changes (earbuds connect, cast starts) settle a moment after the fact. Checked
        // only while the panel is shown.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                value = currentMediaOutput(audioManager, speakerName)
                delay(1_000L)
            }
        }
    }
}

private fun currentMediaOutput(audioManager: AudioManager, speaker: MediaOutput): MediaOutput {
    val device = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            audioManager.getAudioDevicesForAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build(),
            ).firstOrNull()
        } else {
            val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
                ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES }
        }
    }.getOrNull() ?: return speaker
    val name = device.productName?.toString()?.takeIf { it.isNotBlank() && it != Build.MODEL }
    val kind = when (device.type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> return speaker
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_HEADSET -> MediaOutput.Kind.HEADPHONES
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_BLE_BROADCAST -> MediaOutput.Kind.BLUETOOTH
        AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> MediaOutput.Kind.CAST
        else -> MediaOutput.Kind.OTHER
    }
    val fallbackName = when (kind) {
        MediaOutput.Kind.HEADPHONES -> "Headphones"
        MediaOutput.Kind.BLUETOOTH -> "Bluetooth"
        MediaOutput.Kind.CAST -> "Cast"
        else -> "Other device"
    }
    return MediaOutput(name ?: fallbackName, kind)
}

/** The back camera's flash as a torch, with its brightness where the phone supports it. */
internal class TorchController(context: Context) {
    private val cameraManager = context.getSystemService(CameraManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val cameraId: String? = runCatching {
        cameraManager?.cameraIdList?.firstOrNull { id ->
            val characteristics = cameraManager.getCameraCharacteristics(id)
            characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                characteristics.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
    }.getOrNull()

    val available: Boolean get() = cameraId != null

    /** The highest brightness step; 1 when the torch is only on or off. */
    val maxStrength: Int = runCatching {
        val id = cameraId ?: return@runCatching 1
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            cameraManager!!.getCameraCharacteristics(id)
                .get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
        } else {
            1
        }
    }.getOrDefault(1)

    var on by mutableStateOf(false)
        private set
    var strength by mutableStateOf(maxStrength)
        private set

    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (id == cameraId) on = enabled
        }

        override fun onTorchStrengthLevelChanged(id: String, newStrengthLevel: Int) {
            if (id == cameraId) strength = newStrengthLevel
        }
    }
    private var listening = false

    fun startListening() {
        if (listening || cameraId == null) return
        listening = true
        runCatching { cameraManager?.registerTorchCallback(callback, handler) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && maxStrength > 1) {
            runCatching { strength = cameraManager!!.getTorchStrengthLevel(cameraId!!) }
        }
    }

    fun stopListening() {
        if (!listening) return
        listening = false
        runCatching { cameraManager?.unregisterTorchCallback(callback) }
    }

    fun toggle(): Boolean = setOn(!on)

    fun setOn(enabled: Boolean): Boolean {
        val id = cameraId ?: return false
        return runCatching {
            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && maxStrength > 1) {
                cameraManager!!.turnOnTorchWithStrengthLevel(id, strength.coerceIn(1, maxStrength))
            } else {
                cameraManager!!.setTorchMode(id, enabled)
            }
            on = enabled
            true
        }.onFailure { Log.w(TAG, "Torch change failed", it) }.getOrDefault(false)
    }

    /** Sets the brightness step, switching the torch on at that brightness. */
    fun setStrengthLevel(level: Int) {
        val id = cameraId ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || maxStrength <= 1) return
        val clamped = level.coerceIn(1, maxStrength)
        strength = clamped
        runCatching { cameraManager!!.turnOnTorchWithStrengthLevel(id, clamped) }
            .onSuccess { on = true }
            .onFailure { Log.w(TAG, "Torch strength change failed", it) }
    }
}

/** What is playing (or paused) in another app, and the handle to control it. */
internal class NowPlaying(
    val packageName: String,
    val title: String,
    val artist: String?,
    val art: ImageBitmap?,
    /** A soft tint taken from the artwork, for the pill's glow. */
    val accent: Color?,
    val playing: Boolean,
    val durationMillis: Long,
    val controller: MediaController,
) {
    fun positionMillis(): Long {
        val state = controller.playbackState ?: return 0L
        val elapsed = if (state.state == PlaybackState.STATE_PLAYING) {
            ((android.os.SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) *
                state.playbackSpeed).toLong()
        } else {
            0L
        }
        return (state.position + elapsed).coerceIn(0L, durationMillis.coerceAtLeast(0L))
    }

    fun playPause() {
        val controls = controller.transportControls
        if (playing) controls.pause() else controls.play()
    }

    fun next() = controller.transportControls.skipToNext()
    fun previous() = controller.transportControls.skipToPrevious()
}

internal fun mediaSessionTokens(bundle: Bundle?): List<MediaSession.Token> {
    bundle ?: return emptyList()
    bundle.classLoader = MediaSession.Token::class.java.classLoader
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            bundle.getParcelableArrayList(
                PrivilegedControlService.MEDIA_SESSION_TOKENS_KEY,
                MediaSession.Token::class.java,
            )
        } else {
            @Suppress("DEPRECATION")
            bundle.getParcelableArrayList(PrivilegedControlService.MEDIA_SESSION_TOKENS_KEY)
        }
    }.onFailure { Log.w(TAG, "Could not read media session tokens", it) }.getOrNull().orEmpty()
}

/** The most relevant session among [tokens]: the playing one, else the most recent with a title. */
private fun chooseMediaController(context: Context, tokens: List<MediaSession.Token>): MediaController? {
    val withTitles = tokens
        .mapNotNull { token -> runCatching { MediaController(context, token) }.getOrNull() }
        .filter { it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) != null }
    // Sessions arrive most recent first; a playing one wins over a paused one.
    return withTitles.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        ?: withTitles.firstOrNull()
}

/** What is playing now, read once (off the main thread): for a panel to show from its first frame. */
internal fun nowPlayingSnapshot(context: Context, tokens: List<MediaSession.Token>): NowPlaying? {
    val controller = chooseMediaController(context, tokens) ?: return null
    val metadata = controller.metadata ?: return null
    val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
        ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
    if (title.isNullOrBlank()) return null
    val bitmap = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
        ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
        ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    val state = controller.playbackState?.state
    return NowPlaying(
        packageName = controller.packageName,
        title = title,
        artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
        art = bitmap?.let { runCatching { it.scale(144, 144).asImageBitmap() }.getOrNull() },
        accent = bitmap?.let(::averageColor),
        playing = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING,
        durationMillis = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION),
        controller = controller,
    )
}

/**
 * Follows the most relevant media session while shown: the playing one, else the most recent.
 * [tokens] is asked off the main thread; empty means nothing to show. It starts from [initial]
 * (what the panel showed last time), so the panel opens at its final size instead of growing as
 * the track arrives, and keeps it a moment if the helper answers empty at first.
 */
@Composable
internal fun rememberNowPlaying(
    context: Context,
    tokens: () -> List<MediaSession.Token>,
    initial: NowPlaying? = null,
): State<NowPlaying?> = produceState(initial, context) {
    var controller: MediaController? = null
    var artKey: Any? = null
    var art: ImageBitmap? = null
    var accent: Color? = null
    val handler = Handler(Looper.getMainLooper())
    var polls = 0
    var misses = 0

    fun publish() {
        val active = controller ?: run { value = null; return }
        val metadata = active.metadata ?: run { value = null; return }
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        if (title.isNullOrBlank()) {
            value = null
            return
        }
        val bitmap = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (bitmap !== artKey) {
            artKey = bitmap
            art = bitmap?.let { runCatching { it.scale(144, 144).asImageBitmap() }.getOrNull() }
            accent = bitmap?.let(::averageColor)
        }
        val state = active.playbackState?.state
        value = NowPlaying(
            packageName = active.packageName,
            title = title,
            artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            art = art,
            accent = accent,
            playing = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING,
            durationMillis = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION),
            controller = active,
        )
    }

    val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() {
            controller = null
            publish()
        }
    }

    try {
        while (isActive) {
            val candidates = withContext(Dispatchers.IO) { runCatching(tokens).getOrDefault(emptyList()) }
            val chosen = withContext(Dispatchers.IO) { chooseMediaController(context, candidates) }
            if (chosen?.sessionToken != controller?.sessionToken) {
                controller?.unregisterCallback(callback)
                controller = chosen
                chosen?.registerCallback(callback, handler)
            }
            // The last track stays while the helper may still be connecting (empty at first),
            // rather than folding away and back.
            if (chosen == null && initial != null && value === initial && ++misses <= INITIAL_MISSES_KEPT) {
                delay(400L)
                continue
            }
            publish()
            if (chosen == null && candidates.isNotEmpty()) {
                Log.i(TAG, "${candidates.size} media sessions, none with a title")
            }
            // Look again soon while nothing is found yet (the helper may still be connecting);
            // after that, only to notice a different app starting to play.
            delay(if (controller == null && ++polls < 8) 400L else 3_000L)
        }
    } finally {
        controller?.unregisterCallback(callback)
    }
}

// Empty answers (400 ms apart) during which the last track keeps showing.
private const val INITIAL_MISSES_KEPT = 2

private fun averageColor(bitmap: Bitmap): Color? = runCatching {
    val pixel = bitmap.scale(1, 1).getPixel(0, 0)
    Color(pixel)
}.getOrNull()
