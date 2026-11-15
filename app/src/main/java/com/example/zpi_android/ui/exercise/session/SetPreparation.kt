package com.example.zpi_android.ui.exercise.session

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.motion.velocity.accelerationLsbPerG
import com.example.zpi_android.domain.module.modules.motion.velocity.angularVelocityLsbPerDps
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Przygotowanie serii: odliczanie (czas na wyjęcie i ustawienie sztangi), a potem kalibracja w bezruchu.
 *
 * ```
 * COUNTDOWN (0–15 s) ──► CALIBRATION (bezruch przez calibrationMillis) ──► DONE
 *                          ▲         │ ruch → liczenie od nowa
 *                          └─────────┘
 * ```
 *
 * Czysta logika bez Androida: czas podaje wywołujący ([nowMs], np. `SystemClock.elapsedRealtime()`), a próbki
 * IMU przychodzą przez [onSample]. Każda metoda zwraca zdarzenia do obsłużenia (dźwięk, start pomiaru).
 *
 * **Kalibracja** liczy się tylko wtedy, gdy wszystkie moduły serii ([deviceIds]) nadają i stoją. Bezruch to próbka,
 * w której długość wektora przyspieszenia różni się od 1 g o najwyżej [StillnessCriteria.accelerationToleranceMs2],
 * a prędkość kątowa nie przekracza [StillnessCriteria.angularVelocityToleranceDps]. Progi są łagodne – użytkownik
 * trzyma sztangę w rękach, więc lekkie kołysanie jest dozwolone, a ruch powtórzenia już nie.
 *
 * @param countdownSeconds czas odliczania z szablonu (0 = od razu kalibracja)
 * @param deviceIds moduły serii – każdy musi stać
 * @param calibrationMillis jak długo trzeba stać nieruchomo
 */
class SetPreparation(
    private val countdownSeconds: Int,
    private val deviceIds: Set<String>,
    private val calibrationMillis: Long = DEFAULT_CALIBRATION_MILLIS,
    private val criteria: StillnessCriteria = StillnessCriteria(),
) {
    /** Etap przygotowania. */
    enum class Stage { COUNTDOWN, CALIBRATION, DONE }

    /** Zdarzenia do obsłużenia przez wywołującego. */
    sealed interface Event {
        /** Piknięcie odliczania; [secondsLeft] = ile pełnych sekund zostało (3, 2, 1). */
        data class CountdownTick(val secondsLeft: Int) : Event
        /** Koniec odliczania (albo jego brak) – zaczyna się kalibracja. */
        data object CalibrationStarted : Event
        /** Ruch w trakcie kalibracji – liczenie zaczyna się od nowa. */
        data object CalibrationRestarted : Event
        /** Kalibracja zakończona – można zaczynać ruch. */
        data object CalibrationDone : Event
    }

    /** Stan do pokazania na ekranie. */
    data class Snapshot(
        val stage: Stage,
        /** Ile zostało do końca odliczania (ms); 0 poza odliczaniem. */
        val countdownRemainingMs: Long,
        /** Postęp kalibracji 0..1. */
        val calibrationProgress: Float,
        /** Ile razy ruch przerwał kalibrację. */
        val restarts: Int,
        /** Któryś moduł serii nie przysłał ostatnio danych – kalibracja stoi. */
        val waitingForData: Boolean,
    )

    var stage: Stage = Stage.COUNTDOWN
        private set

    private var countdownEndMs = 0L
    private var lastTickSecond = Int.MAX_VALUE
    private var stillSinceMs = 0L
    private var nowMs = 0L
    private var restarts = 0
    private val lastSampleAtMs = HashMap<String, Long>()

    /** Rozpoczyna przygotowanie w chwili [nowMs]. */
    fun start(nowMs: Long): List<Event> {
        this.nowMs = nowMs
        return if (countdownSeconds > 0) {
            stage = Stage.COUNTDOWN
            countdownEndMs = nowMs + countdownSeconds * 1_000L
            lastTickSecond = Int.MAX_VALUE
            tickCountdown()
        } else {
            beginCalibration()
        }
    }

    /** Pomija resztę odliczania. */
    fun skipCountdown(nowMs: Long): List<Event> {
        this.nowMs = nowMs
        return if (stage == Stage.COUNTDOWN) beginCalibration() else emptyList()
    }

    /** Upływ czasu: odliczanie i postęp kalibracji. */
    fun tick(nowMs: Long): List<Event> {
        this.nowMs = nowMs
        return when (stage) {
            Stage.COUNTDOWN -> tickCountdown()
            Stage.CALIBRATION -> {
                if (waitingForData()) {
                    // Bez danych nie wiemy, czy moduł stoi – czas bez danych się nie liczy.
                    stillSinceMs = nowMs
                    emptyList()
                } else if (nowMs - stillSinceMs >= calibrationMillis) {
                    stage = Stage.DONE
                    listOf(Event.CalibrationDone)
                } else {
                    emptyList()
                }
            }
            Stage.DONE -> emptyList()
        }
    }

    /** Próbka IMU (surowa, z BLE) odebrana w chwili [nowMs]. Poza kalibracją jest ignorowana. */
    fun onSample(sample: ImuData, nowMs: Long): List<Event> {
        if (sample.deviceId !in deviceIds) return emptyList()
        this.nowMs = nowMs
        lastSampleAtMs[sample.deviceId] = nowMs
        if (stage != Stage.CALIBRATION) return emptyList()
        val still = criteria.isStill(sample) ?: return emptyList()
        if (still) return emptyList()
        // Restart zgłaszamy tylko, gdy było już co tracić – drganie w pierwszej chwili nie jest „przerwaniem”.
        val hadProgress = nowMs - stillSinceMs >= RESTART_REPORT_AFTER_MS
        stillSinceMs = nowMs
        if (!hadProgress) return emptyList()
        restarts++
        return listOf(Event.CalibrationRestarted)
    }

    /** Bieżący stan do pokazania. */
    fun snapshot(): Snapshot = Snapshot(
        stage = stage,
        countdownRemainingMs = if (stage == Stage.COUNTDOWN) max(0L, countdownEndMs - nowMs) else 0L,
        calibrationProgress = when (stage) {
            Stage.COUNTDOWN -> 0f
            Stage.CALIBRATION -> ((nowMs - stillSinceMs).toFloat() / calibrationMillis).coerceIn(0f, 1f)
            Stage.DONE -> 1f
        },
        restarts = restarts,
        waitingForData = stage == Stage.CALIBRATION && waitingForData(),
    )

    private fun tickCountdown(): List<Event> {
        val remainingMs = countdownEndMs - nowMs
        if (remainingMs <= 0) return beginCalibration()
        // Sekunda, w której jesteśmy (3 = zostało 2,01–3,00 s). Piknięcie na początku każdej z ostatnich trzech.
        val second = ((remainingMs + 999) / 1_000).toInt()
        if (second < lastTickSecond) {
            lastTickSecond = second
            if (second <= COUNTDOWN_TICK_SECONDS) return listOf(Event.CountdownTick(second))
        }
        return emptyList()
    }

    private fun beginCalibration(): List<Event> {
        stage = Stage.CALIBRATION
        stillSinceMs = nowMs
        return listOf(Event.CalibrationStarted)
    }

    private fun waitingForData(): Boolean = deviceIds.any { id ->
        val last = lastSampleAtMs[id]
        last == null || nowMs - last > DATA_TIMEOUT_MS
    }

    companion object {
        /** Czas kalibracji. W nagraniach uczących silnika faz bezruch na starcie trwał 5–7 s. */
        const val DEFAULT_CALIBRATION_MILLIS = 5_000L
        /** Piknięcia w ostatnich sekundach odliczania. */
        const val COUNTDOWN_TICK_SECONDS = 3
        /** Moduł „nie nadaje”, gdy od jego ostatniej próbki minęło tyle ms. */
        const val DATA_TIMEOUT_MS = 500L
        private const val RESTART_REPORT_AFTER_MS = 300L
        /** Dostępne czasy odliczania w szablonie (s). */
        val COUNTDOWN_OPTIONS_SECONDS = listOf(0, 5, 10, 15)
    }
}

/**
 * Kryterium bezruchu dla kalibracji, na surowej próbce.
 *
 * @property accelerationToleranceMs2 dopuszczalna różnica długości wektora przyspieszenia od 1 g
 * @property angularVelocityToleranceDps dopuszczalna prędkość kątowa
 */
data class StillnessCriteria(
    val accelerationToleranceMs2: Double = 1.0,
    val angularVelocityToleranceDps: Double = 15.0,
) {
    /** `true` = stoi, `false` = ruch, `null` = nieznany zakres czujnika (próbka pomijana). */
    fun isStill(sample: ImuData): Boolean? {
        val lsbPerG = accelerationLsbPerG(sample.accelRangeRaw) ?: return null
        val lsbPerDps = angularVelocityLsbPerDps(sample.gyroRangeRaw) ?: return null
        val ax = sample.accelX / lsbPerG
        val ay = sample.accelY / lsbPerG
        val az = sample.accelZ / lsbPerG
        val accelerationG = sqrt(ax * ax + ay * ay + az * az)
        val gx = sample.gyroX / lsbPerDps
        val gy = sample.gyroY / lsbPerDps
        val gz = sample.gyroZ / lsbPerDps
        val angularDps = sqrt(gx * gx + gy * gy + gz * gz)
        return abs(accelerationG - 1.0) * GRAVITY <= accelerationToleranceMs2 && angularDps <= angularVelocityToleranceDps
    }

    private companion object {
        const val GRAVITY = 9.80665
    }
}
