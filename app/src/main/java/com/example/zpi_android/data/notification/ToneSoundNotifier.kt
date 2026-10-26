package com.example.zpi_android.data.notification

import android.media.AudioManager
import android.media.ToneGenerator
import com.example.zpi_android.domain.notification.ISoundNotifier
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sygnał dźwiękowy generowany systemowo – bez plików audio i bez dodatkowych uprawnień.
 *
 * Strumień MUSIC: na siłowni większość osób ma słuchawki, a ten strumień trafia właśnie do nich
 * i respektuje głośność multimediów (STREAM_NOTIFICATION byłby wyciszony w trybie cichym).
 */
@Singleton
class ToneSoundNotifier @Inject constructor() : ISoundNotifier {

    private val toneGenerator: ToneGenerator? by lazy {
        // Konstruktor potrafi rzucić wyjątek, gdy system nie ma wolnego zasobu audio – wtedy po prostu milczymy.
        runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, ToneGenerator.MAX_VOLUME) }.getOrNull()
    }

    override fun playPauseAlert() {
        toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, TONE_DURATION_MS)
    }

    private companion object {
        const val TONE_DURATION_MS = 500
    }
}
