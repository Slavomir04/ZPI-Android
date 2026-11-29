package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.SetRecord

/** Bottom pause after repetition [afterRep], counted from 1; [exceeded] when it reached the pause threshold. */
data class PauseBar(val afterRep: Int, val durationMs: Long, val exceeded: Boolean)

/** A pause is counted between a lowering and the next pull, so the n-th pause follows the n-th repetition. */
fun SetRecord.pauseBars(thresholdMs: Int): List<PauseBar> =
    pauses.orEmpty()
        .sortedBy { it.startOffsetMs }
        .mapIndexed { index, pause -> PauseBar(index + 1, pause.durationMs, pause.durationMs >= thresholdMs) }
