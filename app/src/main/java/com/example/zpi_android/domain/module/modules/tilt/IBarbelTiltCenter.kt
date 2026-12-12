package com.example.zpi_android.domain.module.modules.tilt

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule

interface IBarbelTiltCenter : IModule<ImuData, BarbellCenterTiltState> {
    /** Restarts the tilt estimate from the next sample while retaining the calibration and gyroscope offset. */
    fun resetReadings(): BarbellCenterTiltState

    /** ModuleService routes must include the assigned device. Null removes the assignment. */
    fun assignDevice(configuration: TiltSensorConfiguration?): BarbellCenterTiltState

    /**
     * Set reference point
     */
    fun calibrate(samples:List<ImuData>)

}

data class BarbellCenterTiltState(
    val center: TiltSensorState = TiltSensorState(),
)
