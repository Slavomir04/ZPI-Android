package com.example.zpi_android.domain.module.modules.tilt.impl

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.tilt.BarbellSide
import com.example.zpi_android.domain.module.modules.tilt.IBarbelEndsTilt
import com.example.zpi_android.domain.module.modules.tilt.BarbellEndsTiltState
import com.example.zpi_android.domain.module.modules.tilt.ImuAxis
import com.example.zpi_android.domain.module.modules.tilt.TiltSensorConfiguration

class BarbellEndsTiltModule(
    left: TiltSensorConfiguration? = null,
    right: TiltSensorConfiguration? = null,
) : IBarbelEndsTilt {
    init {
        requireDistinctDevices(left, right)
    }

    private var leftSensor = TiltSensor(left)
    private var rightSensor = TiltSensor(right)

    override fun update(data: List<ImuData>): BarbellEndsTiltState {
        leftSensor.update(data)
        rightSensor.update(data)
        return getState()
    }

    override fun getState(): BarbellEndsTiltState = BarbellEndsTiltState(leftSensor.state, rightSensor.state)

    /** Clears readings and calibration while retaining device assignments. */
    override fun reset(): BarbellEndsTiltState {
        leftSensor.reset()
        rightSensor.reset()
        return getState()
    }

    override fun assignDevice(side: BarbellSide, configuration: TiltSensorConfiguration?): BarbellEndsTiltState =
        when (side) {
            BarbellSide.LEFT -> assignDevices(configuration, rightSensor.state.configuration)
            BarbellSide.RIGHT -> assignDevices(leftSensor.state.configuration, configuration)
        }

    override fun assignDevices(
        left: TiltSensorConfiguration?,
        right: TiltSensorConfiguration?,
    ): BarbellEndsTiltState {
        requireDistinctDevices(left, right)
        leftSensor.assign(left)
        rightSensor.assign(right)
        return getState()
    }

    fun swapDevices(): BarbellEndsTiltState {
        val previousLeft = leftSensor
        leftSensor = rightSensor
        rightSensor = previousLeft
        return getState()
    }

    override fun calibrate(side: BarbellSide, samples: List<ImuData>) = sensor(side).calibrate(samples)

    override fun calibrate(samples: List<ImuData>) {
        val assigned = listOf(leftSensor, rightSensor).filter { it.state.configuration != null }
        val deviceIds = assigned.mapNotNull { it.state.configuration?.deviceId }
        require(samples.all { it.deviceId in deviceIds }) {
            "Calibration samples must come from the assigned devices"
        }
        val offsets = assigned.map { sensor ->
            val offset = sensor.calibrationOffset(samples) ?: return
            sensor to offset
        }
        offsets.forEach { (sensor, offset) -> sensor.setCalibrationOffset(offset) }
    }

    fun clearCalibration(side: BarbellSide): BarbellEndsTiltState {
        sensor(side).clearCalibration()
        return getState()
    }

    fun clearCalibration(): BarbellEndsTiltState {
        leftSensor.clearCalibration()
        rightSensor.clearCalibration()
        return getState()
    }

    private fun sensor(side: BarbellSide): TiltSensor = when (side) {
        BarbellSide.LEFT -> leftSensor
        BarbellSide.RIGHT -> rightSensor
    }

    companion object {
        fun create(
            leftDeviceId: String? = null,
            rightDeviceId: String? = null,
            leftLongitudinalAxis: ImuAxis = ImuAxis.X,
            rightLongitudinalAxis: ImuAxis = ImuAxis.X,
            invertLeftDirection: Boolean = false,
            invertRightDirection: Boolean = false,
        ): BarbellEndsTiltModule = BarbellEndsTiltModule(
            left = leftDeviceId?.let {
                TiltSensorConfiguration(it, leftLongitudinalAxis, invertLeftDirection)
            },
            right = rightDeviceId?.let {
                TiltSensorConfiguration(it, rightLongitudinalAxis, invertRightDirection)
            },
        )
    }
}

private fun requireDistinctDevices(left: TiltSensorConfiguration?, right: TiltSensorConfiguration?) {
    require(left == null || right == null || left.deviceId != right.deviceId) {
        "Left and right sensors must use different devices"
    }
}
