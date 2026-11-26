package com.example.zpi_android.domain.module.modules.tilt.impl

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.tilt.IBarbelLCenter
import com.example.zpi_android.domain.module.modules.tilt.BarbellCenterTiltState
import com.example.zpi_android.domain.module.modules.tilt.ImuAxis
import com.example.zpi_android.domain.module.modules.tilt.TiltSensorConfiguration

class BarbellCenterTiltModule(
    configuration: TiltSensorConfiguration? = null,
) : IBarbelLCenter {
    private val sensor = TiltSensor(configuration)

    override fun update(data: List<ImuData>): BarbellCenterTiltState {
        sensor.update(data)
        return getState()
    }

    override fun getState(): BarbellCenterTiltState = BarbellCenterTiltState(sensor.state)

    /** Clears readings and calibration while retaining the device assignment. */
    override fun reset(): BarbellCenterTiltState {
        sensor.reset()
        return getState()
    }

    override fun assignDevice(configuration: TiltSensorConfiguration?): BarbellCenterTiltState {
        sensor.assign(configuration)
        return getState()
    }

    override fun calibrate(samples: List<ImuData>) = sensor.calibrate(samples)

    fun clearCalibration(): BarbellCenterTiltState {
        sensor.clearCalibration()
        return getState()
    }

    companion object {
        fun create(
            deviceId: String? = null,
            longitudinalAxis: ImuAxis = ImuAxis.X,
            invertDirection: Boolean = false,
        ): BarbellCenterTiltModule = BarbellCenterTiltModule(
            deviceId?.let { TiltSensorConfiguration(it, longitudinalAxis, invertDirection) },
        )
    }
}
