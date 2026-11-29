package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.SetRecord
import kotlin.math.abs

/** How far a pause was from the pause time of the plan, in either direction. */
enum class PauseDeviation { CLOSE, NOTICEABLE, LARGE }

/**
 * Bottom pause after repetition [afterRep], counted from 1; [deviationMs] is positive when it was longer than planned.
 * Both are null when no pause was recorded after that repetition.
 */
data class PauseBar(val afterRep: Int, val durationMs: Long?, val deviationMs: Long?) {
    val deviation: PauseDeviation?
        get() = deviationMs?.let {
            when {
                abs(it) >= LARGE_DEVIATION_MS -> PauseDeviation.LARGE
                abs(it) >= NOTICEABLE_DEVIATION_MS -> PauseDeviation.NOTICEABLE
                else -> PauseDeviation.CLOSE
            }
        }

    companion object {
        const val NOTICEABLE_DEVIATION_MS = 1_000L
        const val LARGE_DEVIATION_MS = 2_000L
    }
}

/**
 * A pause is counted between a lowering and the next pull, so it follows the last repetition that started before it.
 * Every repetition but the last one gets a bar, empty when no pause was recorded after it. Without repetitions the
 * pauses are numbered in time order.
 */
fun SetRecord.pauseBars(plannedMs: Int): List<PauseBar> {
    val sorted = pauses.orEmpty().sortedBy { it.startOffsetMs }
    if (sorted.isEmpty()) return emptyList()
    if (reps.isEmpty()) return sorted.mapIndexed { index, pause -> PauseBar(index + 1, pause.durationMs, pause.durationMs - plannedMs) }
    val recorded = sorted.map { pause ->
        val afterRep = reps.filter { it.startOffsetMs < pause.startOffsetMs }.maxOfOrNull { it.number } ?: 1
        PauseBar(afterRep, pause.durationMs, pause.durationMs - plannedMs)
    }
    val missing = (1 until reps.maxOf { it.number })
        .filter { rep -> recorded.none { it.afterRep == rep } }
        .map { PauseBar(it, durationMs = null, deviationMs = null) }
    return (recorded + missing).sortedBy { it.afterRep }
}
