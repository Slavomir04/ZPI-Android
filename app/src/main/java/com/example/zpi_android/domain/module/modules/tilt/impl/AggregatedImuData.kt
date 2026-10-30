package com.example.zpi_android.domain.module.modules.tilt.impl

import com.example.zpi_android.data.ImuData

internal data class AggregatedImuData(
    val controllerTimestampUs: Long,
    val receptionTimestampUs: Long,
    val accelX: Double,
    val accelY: Double,
    val accelZ: Double,
)

internal fun List<ImuData>.aggregate(): AggregatedImuData? {
    val latest = maxWithOrNull(
        compareBy<ImuData> { it.receptionTimestampUs }.thenBy { it.controllerTimestampUs },
    ) ?: return null
    return AggregatedImuData(
        controllerTimestampUs = latest.controllerTimestampUs,
        receptionTimestampUs = latest.receptionTimestampUs,
        accelX = sumOf { it.accelX.toDouble() } / size,
        accelY = sumOf { it.accelY.toDouble() } / size,
        accelZ = sumOf { it.accelZ.toDouble() } / size,
    )
}

internal fun AggregatedImuData.isOlderThan(other: AggregatedImuData): Boolean =
    compareValuesBy(
        this, other,
        { it.receptionTimestampUs },
        { it.controllerTimestampUs },
    ) < 0
