package com.example.zpi_android.domain.module.modules.tilt

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule

interface IBarbelLCenter : IModule<ImuData, BarbellCenterTiltState> {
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
