package com.example.zpi_android.domain.module.modules.phase

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule
import kotlin.time.Clock

interface IPhaseDetectorModule : IModule<ImuData, PhaseDetectorState>{
    /**
     * Set reference point
     */
    fun calibrate()
}

enum class MovementPhase { OUTBOUND, RETURN, REST, UNKNOWN }

data class PhaseDetectorState(
    val phase: MovementPhase = MovementPhase.UNKNOWN,
    /**
     * Time in milliseconds of the sample at which this phase started, in the sensor controller clock.
     * A detector that decides with delay reports the past sample time, not the time of the decision.
     */
    val timestamp: Long = Clock.System.now().toEpochMilliseconds(),
)
