package com.example.zpi_android.data.notification

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.media.ToneGenerator
import com.example.zpi_android.domain.notification.ISoundNotifier
import com.example.zpi_android.ui.media.AppMedia
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sygnały treningu z plików w `res/raw` (patrz [AppMedia.Sounds]), odtwarzane przez [SoundPool].
 *
 * SoundPool ładuje krótkie dźwięki do pamięci raz, więc piknięcie odtwarza się bez opóźnienia.
 * Dźwięki idą jako media: na siłowni większość osób ma słuchawki, a ten strumień trafia właśnie do nich
 * i respektuje głośność multimediów (powiadomienia byłyby wyciszone w trybie cichym).
 *
 * Gdy pliku nie da się załadować (albo jeszcze się ładuje), gra systemowy ton z [ToneGenerator] –
 * sygnał ma się pojawić zawsze.
 */
@Singleton
class SoundPoolNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : ISoundNotifier {

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(MAX_STREAMS)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    /** Identyfikator zasobu → identyfikator dźwięku w SoundPool. */
    private val soundIds = HashMap<Int, Int>()

    /** Dźwięki, które skończyły się ładować bez błędu. */
    private val loaded = HashSet<Int>()

    private val fallbackTone: ToneGenerator? by lazy {
        // Konstruktor potrafi rzucić wyjątek, gdy system nie ma wolnego zasobu audio – wtedy po prostu milczymy.
        runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, ToneGenerator.MAX_VOLUME) }.getOrNull()
    }

    init {
        soundPool.setOnLoadCompleteListener { _, soundId, status ->
            if (status == 0) synchronized(loaded) { loaded += soundId }
        }
        listOf(
            AppMedia.Sounds.COUNTDOWN_TICK,
            AppMedia.Sounds.CALIBRATION_START,
            AppMedia.Sounds.CALIBRATION_DONE,
            AppMedia.Sounds.PAUSE_ALERT,
        ).forEach { resId ->
            runCatching { soundPool.load(context, resId, 1) }.getOrNull()?.takeIf { it != 0 }?.let { soundIds[resId] = it }
        }
    }

    override fun playPauseAlert() = play(AppMedia.Sounds.PAUSE_ALERT, ToneGenerator.TONE_PROP_BEEP2, 500)

    override fun playCountdownTick() = play(AppMedia.Sounds.COUNTDOWN_TICK, ToneGenerator.TONE_PROP_BEEP, 100)

    override fun playCalibrationStart() = play(AppMedia.Sounds.CALIBRATION_START, ToneGenerator.TONE_PROP_ACK, 300)

    override fun playCalibrationDone() = play(AppMedia.Sounds.CALIBRATION_DONE, ToneGenerator.TONE_PROP_PROMPT, 400)

    private fun play(resId: Int, fallbackToneType: Int, fallbackDurationMs: Int) {
        val soundId = soundIds[resId]
        if (soundId != null && synchronized(loaded) { soundId in loaded }) {
            soundPool.play(soundId, 1f, 1f, 1, 0, 1f)
        } else {
            fallbackTone?.startTone(fallbackToneType, fallbackDurationMs)
        }
    }

    private companion object {
        const val MAX_STREAMS = 2
    }
}
