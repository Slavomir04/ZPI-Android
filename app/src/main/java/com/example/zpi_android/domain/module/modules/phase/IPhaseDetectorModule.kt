package com.example.zpi_android.domain.module.modules.phase

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule
import kotlin.time.Clock

interface IPhaseDetectorModule : IModule<ImuData, PhaseDetectorState>{
    /**
     * Set reference point
     */
    fun calibrate(samples: List<ImuData>)

    /**
     * Tells where the tracked object now rests still, when that is known from elsewhere: at the start of the movement,
     * e.g. the barbell lying on the floor before a pull, or at its end, e.g. the barbell held up after the pull; null
     * when it is not known to rest. A detector that follows the order of the phases may take a long rest for the other
     * one, e.g. with the hands already on the bar, and then the next movement for the wrong one; while told, it keeps
     * the rest it was told whatever it measures.
     */
    fun setRestingAt(position: RestPosition?) {}
}

/** Rest at the start of the movement, before an outbound phase, or at its end, before a return. */
enum class RestPosition { START, END }

enum class MovementPhase { OUTBOUND, RETURN, REST, UNKNOWN }

data class PhaseDetectorState(
    val phase: MovementPhase = MovementPhase.UNKNOWN,
    /**
     * Estimated phase-entry time in ms
     */
    val timestamp: Long = Clock.System.now().toEpochMilliseconds(),
)
