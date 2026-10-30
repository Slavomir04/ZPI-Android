package com.example.zpi_android.domain.module.modules.motion.impl

import kotlin.math.sqrt

internal data class MotionVector3(val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0) {
    init {
        require(x.isFinite() && y.isFinite() && z.isFinite()) { "Vector components must be finite" }
    }

    val magnitude: Double get() = sqrt(x * x + y * y + z * z)

    internal operator fun plus(other: MotionVector3) = MotionVector3(x + other.x, y + other.y, z + other.z)
    internal operator fun minus(other: MotionVector3) = MotionVector3(x - other.x, y - other.y, z - other.z)
    internal operator fun times(scale: Double) = MotionVector3(x * scale, y * scale, z * scale)
    internal fun scaledBy(scale: MotionVector3) = MotionVector3(x * scale.x, y * scale.y, z * scale.z)
    internal fun cross(other: MotionVector3) =
        MotionVector3(y * other.z - z * other.y, z * other.x - x * other.z, x * other.y - y * other.x)
}
