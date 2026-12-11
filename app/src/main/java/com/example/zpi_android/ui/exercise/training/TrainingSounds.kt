package com.example.zpi_android.ui.exercise.training

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember

class TrainingSounds {
    private val tones: ToneGenerator? = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, VOLUME) }.getOrNull()

    fun countdownTick() = play(ToneGenerator.TONE_PROP_BEEP, 150)

    fun calibrationStart() = play(ToneGenerator.TONE_PROP_BEEP2, 250)

    fun setStart() = play(ToneGenerator.TONE_PROP_ACK, 400)

    fun pauseThresholdReached() = play(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 600)

    fun release() {
        tones?.release()
    }

    private fun play(tone: Int, durationMs: Int) {
        tones?.startTone(tone, durationMs)
    }

    private companion object {
        const val VOLUME = 90
    }
}

@Composable
fun rememberTrainingSounds(): TrainingSounds {
    val sounds = remember { TrainingSounds() }
    DisposableEffect(sounds) { onDispose { sounds.release() } }
    return sounds
}
