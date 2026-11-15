package com.example.zpi_android.domain.module.modules.motion.impl

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.motion.DeviceMotionState
import com.example.zpi_android.domain.module.modules.motion.IMotionModule
import com.example.zpi_android.domain.module.modules.motion.MotionState

/** Initialize/reset while stationary. Velocity estimates drift without an external reference. */
class Bmi270MotionModuleModule(
    private val configuration: Bmi270MotionConfiguration = Bmi270MotionConfiguration(),
) : IMotionModule {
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

    override fun zeroVelocityUpdate() {
        trackers.values.forEach { it.zeroVelocityUpdate() }
        publishTrackerStates()
    }

    override fun calibrate() {
        trackers.values.forEach { it.calibrate() }
        publishTrackerStates()
    }

    override fun reset(): MotionState {
        trackers.clear()
        state = MotionState()
        return state
    }

    private fun publishTrackerStates() {
        state = MotionState(trackers.mapValues { it.value.state }, trackers.keys.toSet())
    }

    companion object {
        fun create(
            configuration: Bmi270MotionConfiguration = Bmi270MotionConfiguration(),
        ): Bmi270MotionModuleModule = Bmi270MotionModuleModule(configuration)
    }
}

private class DeviceMotionTracker(
    first: ImuData,
    private val configuration: Bmi270MotionConfiguration,
) {
    private var previous = first
    private var inertial = InertialTracker(configuration.inertial).apply { update(first) }

    var state: DeviceMotionState = snapshot(first)
        private set

    fun update(sample: ImuData): Boolean {
        if (motionSampleOrder.compare(sample, previous) <= 0) return false

        inertial.update(sample)
        previous = sample
        state = snapshot(sample)
        return true
    }

    fun zeroVelocityUpdate() {
        inertial.zeroVelocityUpdate()
        state = snapshot(previous)
    }

    fun calibrate() {
        inertial = InertialTracker(configuration.inertial)
        state = snapshot(previous)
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
