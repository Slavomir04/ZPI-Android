package com.example.zpi_android.domain.module.modules.tilt.impl

import com.example.zpi_android.data.ImuData

internal data class AggregatedImuData(
    val accelX: Double,
    val accelY: Double,
    val accelZ: Double,
)

internal fun List<ImuData>.aggregate(): AggregatedImuData? {
    if (isEmpty()) return null
    return AggregatedImuData(
        accelX = sumOf { it.accelX.toDouble() } / size,
        accelY = sumOf { it.accelY.toDouble() } / size,
        accelZ = sumOf { it.accelZ.toDouble() } / size,
    )
}
