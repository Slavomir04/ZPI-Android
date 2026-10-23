package com.example.zpi_android.data.powersync.device

import com.example.zpi_android.data.powersync.entity.DeviceEntity
import com.example.zpi_android.domain.device.Device

internal fun DeviceEntity.toDomain(): Device = Device(
    id = id,
    name = name,
    firmwareVersion = firmwareVersion,
)
