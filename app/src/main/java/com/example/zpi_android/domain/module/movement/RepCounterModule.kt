package com.example.zpi_android.domain.module.movement

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule

/** Zakończone powtórzenie. Czasy od pierwszej próbki modułu w tej serii (≈ od startu serii). */
data class CompletedRep(
    /** Numer powtórzenia w serii, od 1. */
    val number: Int,
    /** Początek powtórzenia (ms). */
    val startOffsetMs: Long,
    /** Koniec powtórzenia (ms). */
    val endOffsetMs: Long,
    /** Szczytowe przyspieszenie liniowe w trakcie powtórzenia, m/s². */
    val peakAcceleration: Float,
)

/** Stan licznika powtórzeń. */
data class RepCountState(
    /** Liczba powtórzeń (najwyższy licznik spośród modułów). */
    val count: Int = 0,
    /** Czy trwa ruch (powtórzenie w toku). */
    val isMoving: Boolean = false,
    /** Lista zakończonych powtórzeń modułu, który naliczył ich najwięcej (zgodna z [count]). */
    val reps: List<CompletedRep> = emptyList(),
)

/**
 * Bazowy licznik powtórzeń: jedno powtórzenie = jeden „zryw ruchu” zakończony krótkim bezruchem.
 *
 * Histereza: ruch zaczyna się, gdy sygnał przekroczy [movementThreshold], a kończy, gdy przez
 * co najmniej [minRestMillis] utrzymuje się poniżej [restThreshold]. Zryw krótszy niż
 * [minMovementMillis] jest ignorowany (drgania, poprawienie chwytu).
 * Przy kilku modułach wynikiem jest najwyższy licznik (np. czujnik na lewym i prawym nadgarstku).
 */
class RepCounterModule(
    private val movementThreshold: Float = 2.0f,
    private val restThreshold: Float = 0.6f,
    private val minRestMillis: Long = 250,
    private val minMovementMillis: Long = 400,
) : IModule<ImuData, RepCountState> {

    private val devices = HashMap<String, RepDetector>()
    private var state = RepCountState()

    override fun update(data: List<ImuData>): RepCountState {
        if (data.isEmpty()) return state
        for ((deviceId, samples) in data.byDeviceInTimeOrder()) {
            val detector = devices.getOrPut(deviceId) { RepDetector(movementThreshold, restThreshold, minRestMillis, minMovementMillis) }
            samples.forEach(detector::add)
        }
        val leader = devices.values.maxBy { it.reps.size }
        state = RepCountState(
            count = leader.reps.size,
            isMoving = devices.values.any { it.isMoving },
            reps = if (leader.reps.size == state.reps.size) state.reps else leader.reps.toList(),
        )
        return state
    }

    override fun getState(): RepCountState = state

    override fun reset(): RepCountState {
        devices.clear()
        state = RepCountState()
        return state
    }
}

/**
 * Wykrywanie powtórzeń w strumieniu JEDNEGO modułu – wspólne dla licznika powtórzeń
 * i testowego modułu symetrii (każda strona osobno).
 */
internal class RepDetector(
    private val movementThreshold: Float = 2.0f,
    private val restThreshold: Float = 0.6f,
    private val minRestMillis: Long = 250,
    private val minMovementMillis: Long = 400,
) {
    private val signal = MotionSignal()
    private var firstMicros: Long? = null
    var isMoving = false
        private set
    private var movementStartMicros = 0L
    private var restStartMicros: Long? = null
    private var peak = 0f

    val reps = ArrayList<CompletedRep>()

    /** Bieżące przyspieszenie liniowe modułu, m/s². */
    val currentAcceleration: Float get() = signal.value

    /** @return zakończone właśnie powtórzenie albo `null`. */
    fun add(sample: ImuData): CompletedRep? {
        val time = signal.addIfNewer(sample) ?: return null
        if (firstMicros == null) firstMicros = time
        val value = signal.value
        if (!isMoving) {
            if (value > movementThreshold) {
                isMoving = true
                movementStartMicros = time
                restStartMicros = null
                peak = value
            }
            return null
        }
        if (value > peak) peak = value
        if (value >= restThreshold) {
            restStartMicros = null
            return null
        }
        val restStart = restStartMicros ?: time.also { restStartMicros = it }
        if (time - restStart < minRestMillis * 1_000) return null

        isMoving = false
        restStartMicros = null
        if (restStart - movementStartMicros < minMovementMillis * 1_000) return null
        val origin = firstMicros ?: movementStartMicros
        val rep = CompletedRep(
            number = reps.size + 1,
            startOffsetMs = (movementStartMicros - origin) / 1_000,
            endOffsetMs = (restStart - origin) / 1_000,
            peakAcceleration = peak,
        )
        reps += rep
        return rep
    }
}
