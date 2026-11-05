package com.example.zpi_android.domain.module

import com.example.zpi_android.data.ImuData

internal fun imuSample(
    deviceId: String = "sensor",
    controllerTimestampUs: Long = 1_000,
    receptionTimestampUs: Long = controllerTimestampUs,
    accelRangeRaw: Int = 0,
    accelX: Int = 0,
    accelY: Int = 0,
    accelZ: Int = 16_384,
    gyroX: Int = 0,
    gyroY: Int = 0,
    gyroZ: Int = 0,
): ImuData = ImuData(
    deviceId = deviceId,
    controllerTimestampUs = controllerTimestampUs,
    receptionTimestampUs = receptionTimestampUs,
    refreshHz = 100,
    accelRangeRaw = accelRangeRaw,
    gyroRangeRaw = 1,
    accelX = accelX.toShort(),
    accelY = accelY.toShort(),
    accelZ = accelZ.toShort(),
    gyroX = gyroX.toShort(),
    gyroY = gyroY.toShort(),
    gyroZ = gyroZ.toShort(),
)
