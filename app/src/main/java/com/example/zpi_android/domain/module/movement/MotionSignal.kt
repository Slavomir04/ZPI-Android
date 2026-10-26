package com.example.zpi_android.domain.module.movement

import com.example.zpi_android.data.ImuData
import kotlin.math.abs
import kotlin.math.sqrt

/*
 * Wspólne narzędzia dla bazowych modułów analizy ruchu (RepCounter, Dynamics, Pause).
 *
 * To PROSTE heurystyki, żeby podgląd na żywo działał end-to-end z prawdziwymi czujnikami.
 * Docelowe algorytmy zespołu analizy podłącza się tak samo – jako kolejne IModule<ImuData, State>.
 */

/**
 * Sygnał ruchu jednego modułu pomiarowego: przyspieszenie liniowe |‖a‖ − g| w m/s², wygładzone filtrem wykładniczym.
 *
 * Czujnik przysyła surowe wartości (`Short`), których skala zależy od zakresu ustawionego w firmware
 * (np. ±4 g albo ±8 g). Zamiast zakładać ten zakres, sygnał **kalibruje się na grawitacji**: estymatą 1 g
 * jest mediana długości wektora ‖a‖ z ostatnich ~2 s. W bezruchu to dokładnie grawitacja, a w trakcie
 * powtórzeń przyspieszenia w górę i w dół się znoszą, więc mediana nadal trzyma się 1 g – działa także wtedy,
 * gdy seria zaczyna się w środku ruchu. Niezależne od orientacji czujnika i od zakresu w firmware.
 */
internal class MotionSignal(private val smoothing: Float = DEFAULT_SMOOTHING) {

    /** Bieżąca wartość sygnału w m/s². */
    var value: Float = 0f
        private set

    /** Znacznik czasu ostatniej przyjętej próbki w µs (po odwinięciu licznika 32-bit). */
    var lastTimestampMicros: Long? = null
        private set

    private val clock = ControllerClock()
    private val magnitudes = FloatArray(GRAVITY_WINDOW)
    private var magnitudeCount = 0
    private var magnitudeIndex = 0
    private var samplesSinceEstimate = 0
    private var gravityRaw = 0f

    /**
     * Przyjmuje próbkę, jeśli jest nowsza od poprzedniej.
     * @return znacznik czasu próbki w µs albo `null`, gdy była starsza (duplikat / zła kolejność) i została pominięta.
     */
    fun addIfNewer(sample: ImuData): Long? {
        val time = clock.unwrap(sample.controllerTimestampUs)
        val last = lastTimestampMicros
        if (last != null && time <= last) return null

        val magnitudeRaw = sqrt(
            sample.accelX.toFloat() * sample.accelX + sample.accelY.toFloat() * sample.accelY + sample.accelZ.toFloat() * sample.accelZ,
        )
        updateGravityEstimate(magnitudeRaw)
        val gravity = gravityRaw
        if (gravity <= 0f) return null

        // Przez pierwsze ~0,5 s estymata grawitacji jest jeszcze niepewna – nie zgłaszamy ruchu, żeby nie było fałszywych szczytów.
        val linear = if (magnitudeCount < WARMUP_SAMPLES) 0f else abs(magnitudeRaw - gravity) / gravity * GRAVITY
        value = if (last == null) linear else value + smoothing * (linear - value)
        lastTimestampMicros = time
        return time
    }

    /** Mediana z okna ostatnich długości wektora; liczona co kilka próbek (na starcie przy każdej). */
    private fun updateGravityEstimate(magnitudeRaw: Float) {
        magnitudes[magnitudeIndex] = magnitudeRaw
        magnitudeIndex = (magnitudeIndex + 1) % GRAVITY_WINDOW
        if (magnitudeCount < GRAVITY_WINDOW) magnitudeCount++
        samplesSinceEstimate++
        if (magnitudeCount < WARMUP_SAMPLES || samplesSinceEstimate >= ESTIMATE_EVERY) {
            val sorted = magnitudes.copyOf(magnitudeCount).apply { sort() }
            gravityRaw = sorted[magnitudeCount / 2]
            samplesSinceEstimate = 0
        }
    }

    companion object {
        const val GRAVITY = 9.80665f
        const val DEFAULT_SMOOTHING = 0.25f
        private const val GRAVITY_WINDOW = 200   // ~2 s przy 100 Hz
        private const val WARMUP_SAMPLES = 50     // ~0,5 s: rozgrzewka kalibracji, estymata po każdej próbce
        private const val ESTIMATE_EVERY = 10
    }
}

/**
 * Zegar kontrolera to 32-bitowy licznik mikrosekund – przekręca się co ok. 71,6 min.
 * Ta klasa zamienia go na rosnący czas 64-bitowy (każde „przekręcenie” dodaje 2³² µs).
 */
internal class ControllerClock {
    private var lastRaw: Long? = null
    private var offset = 0L

    fun unwrap(raw: Long): Long {
        val previous = lastRaw
        if (previous != null && raw < previous - HALF_RANGE) offset += FULL_RANGE
        lastRaw = raw
        return raw + offset
    }

    private companion object {
        const val FULL_RANGE = 1L shl 32
        const val HALF_RANGE = 1L shl 31
    }
}

/**
 * Grupuje próbki po urządzeniu i sortuje je w czasie.
 * Potrzebne, bo ModuleService przekazuje próbki z kolejki priorytetowej, która nie gwarantuje kolejności.
 */
internal fun List<ImuData>.byDeviceInTimeOrder(): Map<String, List<ImuData>> =
    groupBy { it.deviceId }.mapValues { (_, samples) -> samples.inControllerTimeOrder() }

/**
 * Sortuje z uwzględnieniem przekręcenia licznika: jeśli w paczce są wartości z obu końców zakresu,
 * duże (sprzed przekręcenia) idą przed małymi (po przekręceniu).
 */
internal fun List<ImuData>.inControllerTimeOrder(): List<ImuData> {
    val sorted = sortedBy { it.controllerTimestampUs }
    if (sorted.size < 2 || sorted.last().controllerTimestampUs - sorted.first().controllerTimestampUs <= WRAP_HALF_RANGE) return sorted
    val (afterWrap, beforeWrap) = sorted.partition { it.controllerTimestampUs < WRAP_HALF_RANGE }
    return beforeWrap + afterWrap
}

private const val WRAP_HALF_RANGE = 1L shl 31
