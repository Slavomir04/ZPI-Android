package com.example.zpi_android.domain.module.modules.phase

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule
import kotlin.time.Clock

interface IPhaseDetectorModule : IModule<ImuData, PhaseDetectorState>{
    /**
     * Set reference point
     */
    fun calibrate(samples:List<ImuData>)
}

enum class MovementPhase { OUTBOUND, RETURN, REST, UNKNOWN }

data class PhaseDetectorState(
    val phase: MovementPhase = MovementPhase.UNKNOWN,
    /**
     * Estimated phase-entry time in ms
     */
    val timestamp: Long = Clock.System.now().toEpochMilliseconds(),
)
