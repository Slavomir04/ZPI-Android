package com.example.zpi_android.ui.exercise.training

import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState

/** A phase reported by the phase detector during a set, in ms from the start of the set. */
data class PhaseSpan(val phase: MovementPhase, val startOffsetMs: Long, val durationMs: Long) {
    /** No pull or lowering of a deadlift is this short, so the detector most likely mistook a small movement. */
    val isSuspicious: Boolean get() = phase != MovementPhase.REST && durationMs < SUSPICIOUS_MOVEMENT_MS

    companion object {
        const val SUSPICIOUS_MOVEMENT_MS = 300L
    }
}

/**
 * Phases of the detector the set followed, as the set received them: unknown and repeated phases are skipped and a
 * phase never starts before the previous one. Only the part between [setStartedAtMs] and [setEndMs] is kept.
 */
fun phaseSpans(states: List<PhaseDetectorState>, setStartedAtMs: Long, setEndMs: Long): List<PhaseSpan> {
    val changes = mutableListOf<PhaseDetectorState>()
    for (state in states) {
        val previous = changes.lastOrNull()
        if (state.phase == MovementPhase.UNKNOWN || state.phase == previous?.phase) continue
        changes += state.copy(timestamp = maxOf(state.timestamp, previous?.timestamp ?: state.timestamp))
    }
    return changes.mapIndexedNotNull { index, change ->
        val startMs = maxOf(change.timestamp, setStartedAtMs)
        val endMs = minOf(changes.getOrNull(index + 1)?.timestamp ?: setEndMs, setEndMs)
        if (endMs <= startMs) null else PhaseSpan(change.phase, startMs - setStartedAtMs, endMs - startMs)
    }
}
