package com.example.zpi_android.data.powersync.device

import com.example.zpi_android.domain.device.Device
import com.powersync.db.SqlCursor
import com.powersync.db.getString
import com.powersync.db.getStringOptional

internal fun DeviceEntity.toDomain(): Device = Device(
    id = id,
    name = name,
    firmwareVersion = firmwareVersion,
)

internal fun SqlCursor.joinedDevice(): Device? = getStringOptional("device_id")?.let { deviceId ->
    DeviceEntity(
        id = deviceId,
        name = getString("device_name"),
        firmwareVersion = getString("device_firmware_version"),
        deletedAt = null,
    ).toDomain()
}
