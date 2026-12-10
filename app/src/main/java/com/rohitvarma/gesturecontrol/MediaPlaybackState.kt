package com.rohitvarma.gesturecontrol

import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Tracks actual media activity, including changes made outside Quick Controls. */
@Composable
internal fun rememberMediaPlaybackActive(audioManager: AudioManager): State<Boolean> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val initiallyPlaying = remember(audioManager) { audioManager.isMusicActive }
    return produceState(initiallyPlaying, audioManager, lifecycle) {
        // Both the accessibility overlay and the fallback Activity stop observing when hidden.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val callback = object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
                    if (isActive) value = audioManager.isMusicActive
                }
            }
            try {
                audioManager.registerAudioPlaybackCallback(callback, Handler(Looper.getMainLooper()))
                while (isActive) {
                    value = audioManager.isMusicActive
                    // Audio routing can settle after its callback; recheck while the panel is open.
                    delay(300L)
                }
            } finally {
                audioManager.unregisterAudioPlaybackCallback(callback)
            }
        }
    }
}
