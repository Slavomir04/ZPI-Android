package com.example.zpi_android.data.powersync.device

import com.example.zpi_android.data.powersync.entity.EntityColumn
import com.example.zpi_android.data.powersync.entity.EntityColumns
import com.example.zpi_android.data.powersync.entity.PowerSyncEntityDefinition
import com.powersync.db.SqlCursor
import com.powersync.db.getLongOptional
import com.powersync.db.getString

data class DeviceEntity(
    val id: String,
    val name: String,
    val firmwareVersion: String,
    val deletedAt: Long?,
) {
    companion object : PowerSyncEntityDefinition {
        override val tableName: String = "DEVICE"

        override val columns: List<EntityColumn> = listOf(
            EntityColumns.text("name"),
            EntityColumns.text("firmware_version"),
            EntityColumns.integer("deleted_at"),
        )

        @JvmStatic
        fun SqlCursor.toDeviceEntity(): DeviceEntity = DeviceEntity(
            id = getString("id"),
            name = getString("name"),
            firmwareVersion = getString("firmware_version"),
            deletedAt = getLongOptional("deleted_at"),
        )
    }
}
