package com.example.zpi_android.domain.exercise

import kotlinx.serialization.Serializable

@Serializable
data class SideAssignment(
    val leftDeviceId: String,
    val rightDeviceId: String,
    val method: Method,
) {
    init {
        require(leftDeviceId != rightDeviceId) { "Left and right modules must be different" }
    }

    @Serializable
    enum class Method {
        DEVICE_BUTTON,
        SIMULATED_BUTTON,
        MANUAL,
    }

    fun sideOf(deviceId: String): BodySide? = when (deviceId) {
        leftDeviceId -> BodySide.LEFT
        rightDeviceId -> BodySide.RIGHT
        else -> null
    }

    fun swapped(): SideAssignment = copy(leftDeviceId = rightDeviceId, rightDeviceId = leftDeviceId, method = Method.MANUAL)
}

@Serializable
enum class BodySide { LEFT, RIGHT }
