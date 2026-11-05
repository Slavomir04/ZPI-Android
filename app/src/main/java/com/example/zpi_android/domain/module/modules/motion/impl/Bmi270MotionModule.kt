package com.example.zpi_android.domain.module.modules.motion.impl

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.motion.DeviceMotionState
import com.example.zpi_android.domain.module.modules.motion.IMotion
import com.example.zpi_android.domain.module.modules.motion.MotionState

/** Initialize/reset while stationary. Velocity estimates drift without an external reference. */
class Bmi270MotionModule(
    private val configuration: Bmi270MotionConfiguration = Bmi270MotionConfiguration(),
) : IMotion {
    private val trackers = mutableMapOf<String, DeviceMotionTracker>()
    private var state = MotionState()

    override fun update(data: List<ImuData>): MotionState {
        val updates = mutableMapOf<String, DeviceMotionState>()
        for (sample in data.sortedWith(motionSampleOrder)) {
            val tracker = trackers[sample.deviceId]
            if (tracker == null) {
                val newTracker = DeviceMotionTracker(sample, configuration)
                trackers[sample.deviceId] = newTracker
                updates[sample.deviceId] = newTracker.state
            } else if (tracker.update(sample)) {
                updates[sample.deviceId] = tracker.state
            }
        }
        state = MotionState(state.devices + updates, updates.keys.toSet())
        return state
    }

    override fun getState(): MotionState = state

    override fun reset(): MotionState {
        trackers.clear()
        state = MotionState()
        return state
    }
}

private class DeviceMotionTracker(
    first: ImuData,
    configuration: Bmi270MotionConfiguration,
) {
    private var previous = first
    private val inertial = InertialTracker(configuration.inertial).apply { update(first) }

    var state: DeviceMotionState = snapshot(first)
        private set

    fun update(sample: ImuData): Boolean {
        if (motionSampleOrder.compare(sample, previous) <= 0) return false

        inertial.update(sample)
        previous = sample
        state = snapshot(sample)
        return true
    }

    private fun snapshot(sample: ImuData): DeviceMotionState {
        return DeviceMotionState(
            deviceId = sample.deviceId,
            velX = inertial.velocity.x,
            velY = inertial.velocity.y,
            velZ = inertial.velocity.z,
            accX = inertial.linearAcceleration.x,
            accY = inertial.linearAcceleration.y,
            accZ = inertial.linearAcceleration.z,
            estimationStatus = inertial.status,
        )
    }
}
