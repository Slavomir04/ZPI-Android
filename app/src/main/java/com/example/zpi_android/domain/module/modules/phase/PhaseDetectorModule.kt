package com.example.zpi_android.domain.module.modules.phase

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule
import kotlin.time.Clock

interface PhaseDetectorModule : IModule<ImuData, PhaseDetectorState> {
    val thresholds: PhaseDetectorThresholds
}

enum class MovementPhase { OUTBOUND, RETURN, REST, UNKNOWN }

data class PhaseDetectorState(
    val phase: MovementPhase = MovementPhase.UNKNOWN,
    /** time in milliseconds when the detector entered this phase. */
    val timestamp: Long = Clock.System.now().toEpochMilliseconds(),
)
