package com.rohitvarma.gesturecontrol

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log

/**
 * The ringer mode the user chose: Normal, Vibrate or Silent, as the phone's own volume panel shows it.
 * While Do Not Disturb is on, Android reports the public ringer mode as Silent whatever was chosen
 * (`AudioManager.getRingerMode` is the "external" mode); the chosen ("internal") mode is kept in
 * `Settings.Global.MODE_RINGER`. Reading the public one made Quick Controls' Ringer tile show Silent
 * and keep flipping while DND was on (2026-10-28, seen on the Pixel: internal NORMAL, external SILENT).
 * Android writes that setting half a second after a change, so with DND off, where the public mode
 * is the chosen one, the public mode is read: it is right at once. Read from the setting alone,
 * every change looked unconfirmed for half a second and the confirmation chime and buzz never
 * played (2026-10-28 to 2026-11-14, "Skipped unconfirmed" in the log).
 */
internal fun chosenRingerMode(context: Context, audioManager: AudioManager): Int {
    val dndOff = runCatching {
        context.getSystemService(android.app.NotificationManager::class.java)?.currentInterruptionFilter ==
            android.app.NotificationManager.INTERRUPTION_FILTER_ALL
    }.getOrDefault(false)
    if (dndOff) return audioManager.ringerMode
    return runCatching { android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.MODE_RINGER) }
        .getOrNull()
        ?.takeIf { it == AudioManager.RINGER_MODE_NORMAL || it == AudioManager.RINGER_MODE_VIBRATE || it == AudioManager.RINGER_MODE_SILENT }
        ?: audioManager.ringerMode
}

/** Feedback belongs to a confirmed user toggle, never to a panel refresh or old callback. */
internal class RingerModeFeedback(context: Context) {
    internal data class Change(val target: Int, val previous: Int, val generation: Long)

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val appContext = context.applicationContext
    private val isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
    private val vibrator = context.getSystemService(Vibrator::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var generation = 0L
    private var confirmedGeneration = -1L
    private var tone: ToneGenerator? = null
    private var chime: MediaPlayer? = null

    fun begin(target: Int): Change {
        cancel()
        return Change(target, chosenRingerMode(appContext, audioManager), generation)
    }

    fun isCurrent(change: Change): Boolean = change.generation == generation

    fun applied(change: Change) {
        if (!isCurrent(change) || change.previous == change.target) return
        confirm(change, attemptsLeft = 5)
    }

    private fun confirm(change: Change, attemptsLeft: Int) {
        if (!isCurrent(change) || confirmedGeneration == change.generation) return
        if (chosenRingerMode(appContext, audioManager) != change.target) {
            // The shell command can finish just before the public ringer state settles.
            if (attemptsLeft > 0) {
                handler.postDelayed({ confirm(change, attemptsLeft - 1) }, 40L)
            } else {
                Log.i("GestureRingerFeedback", "Skipped unconfirmed mode=${change.target}")
            }
            return
        }
        confirmedGeneration = change.generation
        runCatching {
            when (change.target) {
                AudioManager.RINGER_MODE_VIBRATE -> {
                    if (vibrator?.hasVibrator() == true) {
                        val duration = if (isSamsung) 45L else 120L
                        val amplitude = if (isSamsung) VibrationEffect.DEFAULT_AMPLITUDE else 230
                        vibrator.vibrate(
                            VibrationEffect.createOneShot(duration, amplitude),
                            // As touch feedback: sent as a notification's vibration the Pixel refused it
                            // ("ignored_app_ops" in dumpsys vibrator_manager, 2026-11-14) and nothing was felt.
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build(),
                        )
                        Log.i("GestureRingerFeedback", "Vibrate confirmation requested durationMs=$duration amplitude=$amplitude")
                    }
                }
                AudioManager.RINGER_MODE_NORMAL -> {
                    if (!isSamsung) {
                        val attributes = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                        val player = checkNotNull(MediaPlayer.create(appContext, R.raw.ringer_confirmation, attributes, 0))
                        chime = player
                        player.setOnCompletionListener { if (chime === it) stopTone() }
                        player.setOnErrorListener { failed, _, _ ->
                            if (chime === failed) stopTone()
                            true
                        }
                        player.start()
                        handler.postDelayed({ stopTone() }, 500L)
                        Log.i("GestureRingerFeedback", "Ring confirmation chime started")
                        return@runCatching
                    }
                    // Ring volume and normal Android routing apply; no volume or DND changes.
                    val player = ToneGenerator(AudioManager.STREAM_RING, 60)
                    tone = player
                    val started = player.startTone(ToneGenerator.TONE_PROP_ACK, 150)
                    Log.i("GestureRingerFeedback", "Ring confirmation started=$started")
                    handler.postDelayed({ stopTone() }, 200L)
                }
                // Silent has no sound or vibration preview.
                AudioManager.RINGER_MODE_SILENT -> Unit
            }
        }.onFailure {
            stopTone()
            Log.w("GestureRingerFeedback", "Mode changed; confirmation feedback unavailable", it)
        }
    }

    fun cancel() {
        generation += 1L
        handler.removeCallbacksAndMessages(null)
        stopTone()
    }

    private fun stopTone() {
        chime?.let { player ->
            runCatching { player.release() }
        }
        chime = null
        tone?.let { player ->
            runCatching { player.stopTone() }
            runCatching { player.release() }
        }
        tone = null
    }
}
