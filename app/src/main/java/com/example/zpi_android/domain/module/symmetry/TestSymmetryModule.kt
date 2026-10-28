package com.example.zpi_android.domain.module.symmetry

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.module.IModule
import com.example.zpi_android.domain.module.movement.CompletedRep
import com.example.zpi_android.domain.module.movement.RepDetector
import com.example.zpi_android.domain.module.movement.byDeviceInTimeOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * TESTOWY moduł symetrii – do sprawdzania UI i przepływu danych, NIE do prezentowania jako wynik analizy.
 *
 * Najprostsza możliwa miara: każda strona osobno wykrywa powtórzenia, n-te powtórzenie lewej strony jest
 * parowane z n-tym prawej, a symetria = mniejszy szczyt przyspieszenia / większy × 100 %.
 * Strona przeważająca = ta z większym szczytem (różnica poniżej [tiePercent] % → brak przewagi).
 * Wynik ma `isTestResult = true`; kontrakt modułu opisuje SymmetryContract.kt.
 */
class TestSymmetryModule(
    private val assignment: SideAssignment,
    private val tiePercent: Int = 1,
) : IModule<ImuData, SymmetryState> {

    private val left = RepDetector()
    private val right = RepDetector()
    private var state = emptyState()

    override fun update(data: List<ImuData>): SymmetryState {
        if (data.isEmpty()) return state
        for ((deviceId, samples) in data.byDeviceInTimeOrder()) {
            val detector = when (deviceId) {
                assignment.leftDeviceId -> left
                assignment.rightDeviceId -> right
                else -> continue
            }
            samples.forEach(detector::add)
        }
        val paired = min(left.reps.size, right.reps.size)
        if (paired > state.reps.size) {
            val added = (state.reps.size until paired).map { index -> compare(index + 1, left.reps[index], right.reps[index]) }
            state = state.copy(reps = state.reps + added)
        }
        return state
    }

    private fun compare(number: Int, l: CompletedRep, r: CompletedRep): RepSymmetry {
        val high = max(l.peakAcceleration, r.peakAcceleration)
        val percent = if (high <= 0f) 100 else (min(l.peakAcceleration, r.peakAcceleration) / high * 100).roundToInt()
        val dominant = when {
            100 - percent < tiePercent -> null
            l.peakAcceleration > r.peakAcceleration -> BodySide.LEFT
            else -> BodySide.RIGHT
        }
        return RepSymmetry(repNumber = number, symmetryPercent = percent, dominantSide = dominant)
    }

    override fun getState(): SymmetryState = state

    override fun reset(): SymmetryState {
        state = emptyState()
        return state
    }

    private fun emptyState() = SymmetryState(isTestResult = true, algorithmVersion = ALGORITHM_VERSION)

    /** Stałe modułu testowego. */
    companion object {
        /** Wersja algorytmu zapisywana z wynikiem. */
        const val ALGORITHM_VERSION = "test-peak-ratio-1"
    }
}
