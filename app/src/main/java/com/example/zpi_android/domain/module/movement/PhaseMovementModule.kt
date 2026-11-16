package com.example.zpi_android.domain.module.movement

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import java.util.ArrayDeque

/** Czy silnik faz liczy. */
enum class PhaseEngineStatus {
    /** Czeka na kalibrację (bezruch przed serią). */
    CALIBRATING,
    /** Skalibrowany, fazy idą do powtórzeń i pauz. */
    ACTIVE,
    /** Silnika nie dało się uruchomić albo zgłosił błąd – powtórzenia i pauzy nie są liczone. */
    UNAVAILABLE,
}

/**
 * To, co ekran i wynik serii biorą z silnika faz: powtórzenia, pauzy i odcinki bezruchu (do zerowania prędkości).
 * Powtórzenia i pauzy mają ten sam kształt co w dotychczasowych modułach, więc ekran, wynik i wykresy się nie zmieniają.
 *
 * @property status czy silnik liczy
 * @property phase ostatnia faza z silnika
 * @property reps powtórzenia (z czasami od pierwszej próbki modułu w serii)
 * @property pause pauzy na dole
 * @property restIntervals odcinki bezruchu – do zerowania prędkości w analizie po serii
 * @property problem opis błędu przy [PhaseEngineStatus.UNAVAILABLE]
 * @property lastSampleOffsetMs czas ostatniej próbki (ms od pierwszej) – zmienia się z każdą paczką, więc stan jest
 *   emitowany także wtedy, gdy faza się nie zmienia (potrzebne do bieżącej długości pauzy)
 */
data class PhaseMovementState(
    val status: PhaseEngineStatus = PhaseEngineStatus.CALIBRATING,
    val phase: MovementPhase = MovementPhase.UNKNOWN,
    val reps: RepCountState = RepCountState(),
    val pause: PauseState = PauseState(),
    val restIntervals: List<RestInterval> = emptyList(),
    val problem: String? = null,
    val lastSampleOffsetMs: Long = 0,
)

/**
 * Frontend na interfejsie Sławka: bierze fazy z [IPhaseDetectorModule] i robi z nich powtórzenia i pauzy ([PhaseSegmenter]).
 *
 * Korzysta tylko z tego, co wystawia interfejs:
 * - `update(próbki)` / `getState().phase` – faza ruchu;
 * - `calibrate()` – punkt odniesienia na koniec bezruchu przed serią (ViewModel woła [calibrate]).
 *
 * Próbki podajemy detektorowi pojedynczo i po każdej sprawdzamy fazę – przy paczce widzielibyśmy tylko ostatnią.
 * Czas zmiany fazy = czas próbki, po której detektor ją zgłosił (czas modułu, nie zegar telefonu – zgodny z czasami
 * prędkości i wykresów). Silnik zgłasza fazę z opóźnieniem kilku próbek (HMM patrzy w przód), więc granice powtórzeń są
 * przesunięte o to opóźnienie.
 *
 * Detektor analizuje jeden moduł ([measuringDeviceId]). Moduł nigdy nie rzuca z [update] – wyjątek w ModuleService
 * zatrzymałby wszystkie moduły.
 *
 * @param detectorFactory tworzy detektor faz (w aplikacji silnik Sławka, w testach atrapa)
 * @param measuringDeviceId moduł analizowany przez silnik; `null` = pierwszy, który przyśle próbkę
 */
class PhaseMovementModule(
    private val detectorFactory: () -> IPhaseDetectorModule,
    private val measuringDeviceId: String? = null,
    private val minRepMs: Long = PhaseSegmenter.DEFAULT_MIN_REP_MS,
    private val minPauseMs: Long = PhaseSegmenter.DEFAULT_MIN_PAUSE_MS,
) : IModule<ImuData, PhaseMovementState> {

    private class TimedValue(val offsetMs: Long, val value: Float)

    private var detector: IPhaseDetectorModule? = null
    private var status = PhaseEngineStatus.CALIBRATING
    private var problem: String? = null
    /** Błąd startu silnika – reset serii go nie naprawi. */
    private var startFailure: String? = null

    private var deviceId: String? = measuringDeviceId
    private var clock = ControllerClock()
    private var originUs: Long? = null
    private var lastUs: Long? = null
    private var signal = MotionSignal()
    private val signalHistory = ArrayDeque<TimedValue>()
    private var lastPhase = MovementPhase.UNKNOWN
    private var segmenter = newSegmenter()
    private var state = PhaseMovementState()

    override fun onStart() {
        if (detector != null || startFailure != null) return
        try {
            detector = detectorFactory().also { it.onStart() }
        } catch (exception: Exception) {
            detector = null
            startFailure = "Nie udało się uruchomić silnika faz: ${exception.message ?: exception::class.simpleName}"
            markUnavailable(startFailure)
        }
    }

    override fun update(data: List<ImuData>): PhaseMovementState {
        if (data.isEmpty()) return state
        val measuring = deviceId ?: data.first().deviceId.also { deviceId = it }
        for (sample in data.filter { it.deviceId == measuring }.inControllerTimeOrder()) {
            try {
                process(sample)
            } catch (exception: Exception) {
                markUnavailable("Błąd silnika faz: ${exception.message ?: exception::class.simpleName}")
            }
        }
        state = buildState()
        return state
    }

    private fun process(sample: ImuData) {
        val unwrapped = clock.unwrap(sample.controllerTimestampUs)
        val last = lastUs
        if (last != null && unwrapped <= last) return
        lastUs = unwrapped
        val origin = originUs ?: unwrapped.also { originUs = it }
        val offsetMs = (unwrapped - origin) / 1_000

        signal.addIfNewer(sample)
        signalHistory.addLast(TimedValue(offsetMs, signal.value))
        while (signalHistory.size > 1 && signalHistory.first.offsetMs < offsetMs - SIGNAL_HISTORY_MS) signalHistory.removeFirst()

        if (status == PhaseEngineStatus.UNAVAILABLE) return
        val detector = detector ?: return
        // Także w trakcie kalibracji – calibrate() bez argumentów bierze ostatnią próbkę, którą detektor widział.
        val phase = detector.update(listOf(sample)).phase
        if (status == PhaseEngineStatus.ACTIVE && phase != lastPhase) {
            lastPhase = phase
            segmenter.onLabel(phase, offsetMs)
        }
    }

    /**
     * Koniec bezruchu przed serią: punkt odniesienia silnika ([IPhaseDetectorModule.calibrate]) i start liczenia.
     * Wołane przez ViewModel przez ModuleService.modifyModule.
     */
    fun calibrate() {
        if (status != PhaseEngineStatus.CALIBRATING) return
        val detector = detector ?: return markUnavailable(startFailure ?: "Silnik faz nie działa")
        try {
            detector.calibrate()
        } catch (exception: Exception) {
            return markUnavailable("Kalibracja silnika faz nie powiodła się: ${exception.message ?: exception::class.simpleName}")
        }
        lastPhase = MovementPhase.UNKNOWN
        segmenter = newSegmenter()
        status = PhaseEngineStatus.ACTIVE
        state = buildState()
    }

    private fun markUnavailable(reason: String?) {
        status = PhaseEngineStatus.UNAVAILABLE
        problem = reason
        state = buildState()
    }

    private fun buildState(): PhaseMovementState {
        val nowMs = (lastUs?.let { it - (originUs ?: it) } ?: 0L) / 1_000
        if (status != PhaseEngineStatus.ACTIVE) {
            return PhaseMovementState(status = status, problem = problem, lastSampleOffsetMs = nowMs)
        }
        return PhaseMovementState(
            status = status,
            phase = lastPhase,
            reps = RepCountState(
                count = segmenter.reps.size,
                isMoving = lastPhase == MovementPhase.OUTBOUND || lastPhase == MovementPhase.RETURN,
                reps = segmenter.reps.toList(),
            ),
            pause = segmenter.pauseState(nowMs),
            restIntervals = segmenter.restIntervals(nowMs),
            lastSampleOffsetMs = nowMs,
        )
    }

    override fun getState(): PhaseMovementState = state

    /** Seria od nowa (np. ruch w trakcie kalibracji): wraca do kalibracji. Silnik, który nie wystartował, zostaje niedostępny. */
    override fun reset(): PhaseMovementState {
        val resetFailure = try {
            detector?.reset()
            null
        } catch (exception: Exception) {
            "Błąd silnika faz: ${exception.message ?: exception::class.simpleName}"
        }
        deviceId = measuringDeviceId
        clock = ControllerClock()
        originUs = null
        lastUs = null
        signal = MotionSignal()
        signalHistory.clear()
        lastPhase = MovementPhase.UNKNOWN
        segmenter = newSegmenter()
        val failure = startFailure ?: resetFailure
        status = if (failure != null) PhaseEngineStatus.UNAVAILABLE else PhaseEngineStatus.CALIBRATING
        problem = failure
        state = buildState()
        return state
    }

    override fun onClose() {
        try {
            detector?.onClose()
        } catch (exception: Exception) {
            // Zamykanie zasobów natywnych – nic więcej nie zrobimy.
        }
        detector = null
    }

    private fun newSegmenter() = PhaseSegmenter(minRepMs = minRepMs, minPauseMs = minPauseMs, peakBetween = ::peakBetween)

    private fun peakBetween(startMs: Long, endMs: Long): Float =
        signalHistory.filter { it.offsetMs in startMs..endMs }.maxOfOrNull { it.value } ?: 0f

    private companion object {
        /** Przyspieszenie z ilu ostatnich ms pamiętamy (do szczytu w powtórzeniu). */
        const val SIGNAL_HISTORY_MS = 30_000L
    }
}
