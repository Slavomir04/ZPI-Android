package com.example.zpi_android.domain.module.movement

import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import kotlin.math.max

/**
 * Odcinek bezruchu według silnika faz (faza REST), w ms od pierwszej próbki modułu w serii.
 *
 * @property startOffsetMs pierwsza chwila w REST
 * @property endOffsetMs pierwsza chwila po REST (początek ruchu) albo ostatnia znana chwila, gdy bezruch trwa
 */
data class RestInterval(val startOffsetMs: Long, val endOffsetMs: Long) {
    val durationMs: Long get() = endOffsetMs - startOffsetMs
}

/**
 * Zamienia fazy ruchu z silnika Sławka (REST / OUTBOUND / RETURN) na powtórzenia, pauzy i odcinki bezruchu.
 *
 * **Powtórzenie = pełny cykl:** ruch w jedną stronę i powrót, z dowolnymi zatrzymaniami po drodze, np.
 * pauza (góra) → ruch w dół → pauza (dół) → ruch w górę → pauza (góra). Zaczyna się pierwszą chwilą pierwszego ruchu,
 * kończy pierwszą chwilą po drugim ruchu (bezruch albo od razu kolejny cykl – powtórzenia bez zatrzymania).
 *
 * Kierunek startu nie ma znaczenia: przysiad czy wyciskanie zaczynają się w górze (w dół → w górę), martwy ciąg na dole
 * (w górę → w dół). Reguła „najpierw w dół” gubiłaby w martwym ciągu powtórzenie – na nagraniach Sławka (97 powtórzeń
 * z opisem ręcznym) dawała 93, a ta – 97. Dla ćwiczeń zaczynanych w górze obie liczą tak samo.
 *
 * Sam ruch w jedną stronę (np. podniesienie i trzymanie) nie jest powtórzeniem, a cykl krótszy niż [minRepMs] – też nie
 * (drgnięcie).
 *
 * **Pauza = bezruch na dole** trwający co najmniej [minPauseMs], czyli REST po ruchu w dół. Zatrzymanie w górze się
 * nie liczy, bezruch przed pierwszym ruchem w serii (ustawianie się) też nie.
 *
 * Fazy muszą przychodzić w kolejności czasu; czasy są w ms od pierwszej próbki modułu w serii.
 *
 * @param peakBetween szczytowe przyspieszenie (m/s²) między dwiema chwilami – do [CompletedRep.peakAcceleration]
 */
internal class PhaseSegmenter(
    private val minRepMs: Long = DEFAULT_MIN_REP_MS,
    private val minPauseMs: Long = DEFAULT_MIN_PAUSE_MS,
    private val peakBetween: (startOffsetMs: Long, endOffsetMs: Long) -> Float = { _, _ -> 0f },
) {
    private val _reps = ArrayList<CompletedRep>()
    /** Zakończone powtórzenia w kolejności. */
    val reps: List<CompletedRep> get() = _reps

    private val _restIntervals = ArrayList<RestInterval>()
    private val completedPauses = ArrayList<PauseInterval>()

    /** Pierwszy ruch bieżącego cyklu (OUTBOUND albo RETURN); `null` = cykl się nie zaczął. */
    private var cycleFirst: MovementPhase? = null
    private var cycleStartMs = 0L
    private var cycleSawOutbound = false
    private var cycleSawReturn = false

    /** Ostatni ruch (OUTBOUND / RETURN) – po RETURN bezruch jest „na dole”. */
    private var lastMovement: MovementPhase? = null
    private var restStartMs: Long? = null
    private var restIsBottomPause = false
    private var restCounted = false
    private var pauseCount = 0
    private var lastPauseMs = 0L
    private var longestPauseMs = 0L
    private var lastLabelMs: Long? = null

    /** Ostatnia znana faza. */
    var lastPhase: MovementPhase = MovementPhase.UNKNOWN
        private set

    /** Przyjmuje fazę z chwili [offsetMs]. Starsze niż poprzednia są pomijane. */
    fun onLabel(phase: MovementPhase, offsetMs: Long) {
        if (phase == MovementPhase.UNKNOWN) return
        val last = lastLabelMs
        if (last != null && offsetMs < last) return
        lastLabelMs = offsetMs
        lastPhase = phase
        trackRest(phase, offsetMs)
        trackCycle(phase, offsetMs)
        if (phase != MovementPhase.REST) lastMovement = phase
    }

    private fun trackCycle(phase: MovementPhase, offsetMs: Long) {
        val cycleComplete = cycleSawOutbound && cycleSawReturn
        when (phase) {
            MovementPhase.OUTBOUND, MovementPhase.RETURN -> {
                if (cycleComplete && phase == cycleFirst) {
                    // Drugi ruch przeszedł od razu w kolejny cykl (bez zatrzymania).
                    completeRep(offsetMs)
                    cycleFirst = null
                }
                if (cycleFirst == null) {
                    cycleFirst = phase
                    cycleStartMs = offsetMs
                    cycleSawOutbound = false
                    cycleSawReturn = false
                }
                if (phase == MovementPhase.OUTBOUND) cycleSawOutbound = true else cycleSawReturn = true
            }
            MovementPhase.REST -> if (cycleComplete) {
                completeRep(offsetMs)
                cycleFirst = null
            }
            MovementPhase.UNKNOWN -> Unit
        }
    }

    /** Zamyka cykl (zawsze – także zbyt krótki, żeby powtarzające się etykiety nie liczyły go drugi raz). */
    private fun completeRep(endMs: Long) {
        cycleSawOutbound = false
        cycleSawReturn = false
        if (endMs - cycleStartMs < minRepMs) return
        _reps += CompletedRep(
            number = _reps.size + 1,
            startOffsetMs = cycleStartMs,
            endOffsetMs = endMs,
            peakAcceleration = peakBetween(cycleStartMs, endMs),
        )
    }

    private fun trackRest(phase: MovementPhase, offsetMs: Long) {
        if (phase == MovementPhase.REST) {
            if (restStartMs == null) {
                restStartMs = offsetMs
                restIsBottomPause = lastMovement == MovementPhase.RETURN
                restCounted = false
            }
            return
        }
        val start = restStartMs ?: return
        _restIntervals += RestInterval(start, offsetMs)
        val duration = offsetMs - start
        if (restIsBottomPause && duration >= minPauseMs) {
            completedPauses += PauseInterval(startOffsetMs = start, durationMs = duration)
            if (!restCounted) pauseCount++
            lastPauseMs = duration
            longestPauseMs = max(longestPauseMs, duration)
        }
        restStartMs = null
        restIsBottomPause = false
        restCounted = false
    }

    /** Odcinki bezruchu – zakończone i trwający (do [nowMs]). Do zerowania prędkości po serii. */
    fun restIntervals(nowMs: Long): List<RestInterval> {
        val open = restStartMs ?: return _restIntervals.toList()
        return _restIntervals + RestInterval(open, max(open, nowMs))
    }

    /** Stan pauz w chwili [nowMs] (czas ostatniej próbki modułu). Lista [PauseState.pauses] ma tylko zakończone pauzy. */
    fun pauseState(nowMs: Long): PauseState {
        val start = restStartMs
        val current = if (start != null && restIsBottomPause) max(0L, nowMs - start) else 0L
        val isPaused = current >= minPauseMs
        if (isPaused && !restCounted) {
            restCounted = true
            pauseCount++
        }
        return PauseState(
            isPaused = isPaused,
            currentPauseMillis = if (isPaused) current else 0L,
            lastPauseMillis = lastPauseMs,
            longestPauseMillis = if (isPaused) max(longestPauseMs, current) else longestPauseMs,
            pauseCount = pauseCount,
            pauses = completedPauses.toList(),
        )
    }

    companion object {
        /** Najkrótsze liczone powtórzenie (ms). */
        const val DEFAULT_MIN_REP_MS = 400L
        /** Najkrótsza pauza (ms). */
        const val DEFAULT_MIN_PAUSE_MS = 1_000L
    }
}
