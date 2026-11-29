package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.SetRecord
import kotlin.math.abs

/** How far a pause was from the pause time of the plan, in either direction. */
enum class PauseDeviation { CLOSE, NOTICEABLE, LARGE }

/** Bottom pause after repetition [afterRep], counted from 1; [deviationMs] is positive when it was longer than planned. */
data class PauseBar(val afterRep: Int, val durationMs: Long, val deviationMs: Long) {
    val deviation: PauseDeviation
        get() = when {
            abs(deviationMs) >= LARGE_DEVIATION_MS -> PauseDeviation.LARGE
            abs(deviationMs) >= NOTICEABLE_DEVIATION_MS -> PauseDeviation.NOTICEABLE
            else -> PauseDeviation.CLOSE
        }

    companion object {
        const val NOTICEABLE_DEVIATION_MS = 1_000L
        const val LARGE_DEVIATION_MS = 2_000L
    }
}

/** A pause is counted between a lowering and the next pull, so the n-th pause follows the n-th repetition. */
fun SetRecord.pauseBars(plannedMs: Int): List<PauseBar> =
    pauses.orEmpty()
        .sortedBy { it.startOffsetMs }
        .mapIndexed { index, pause -> PauseBar(index + 1, pause.durationMs, pause.durationMs - plannedMs) }
