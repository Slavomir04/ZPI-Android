package com.example.zpi_android.data.powersync

import com.example.zpi_android.data.powersync.device.DeviceEntity
import com.example.zpi_android.data.powersync.entity.PowerSyncEntityDefinition
import com.example.zpi_android.data.powersync.exercise.ExerciseEntity
import com.example.zpi_android.data.powersync.exercise_data.DataEntity
import com.example.zpi_android.data.powersync.template.ExerciseTemplateDeviceEntity
import com.example.zpi_android.data.powersync.template.ExerciseTemplateEntity
import com.powersync.PowerSyncDatabase
import com.powersync.connectors.PowerSyncBackendConnector
import com.powersync.connectors.PowerSyncCredentials
import com.powersync.db.crud.UpdateType
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

class ZpiSupabaseConnector(
    private val client: SupabaseClient,
    private val endpoint: String,
) : PowerSyncBackendConnector() {
    override suspend fun fetchCredentials(): PowerSyncCredentials? {
        val session = client.auth.currentSessionOrNull() ?: return null
        return PowerSyncCredentials(endpoint = endpoint, token = session.accessToken)
    }

    override suspend fun uploadData(database: PowerSyncDatabase) {
        val transaction = database.getNextCrudTransaction() ?: return
        for (entry in transaction.crud) {
            val entity = requireNotNull(ENTITIES[entry.table]) {
                "Unknown table: ${entry.table}"
            }
            require(entity.uploadEnabled,{ "Unsupported upload table: ${entity.tableName}" })
            val table = client.from(entry.table)
            when (entry.op) {
                UpdateType.PUT -> table.upsert(
                    uploadPayload(entity, entry.opData!!.jsonValues, id = entry.id),
                )
                UpdateType.PATCH -> table.update(
                    uploadPayload(entity, entry.opData!!.jsonValues),
                ) { filter { eq("id", entry.id) } }
                UpdateType.DELETE -> table.delete { filter { eq("id", entry.id) } }
            }
        }
        transaction.complete(null)
    }

    private val ENTITIES = listOf(
        DataEntity.Companion,
        ExerciseEntity.Companion,
        ExerciseTemplateEntity.Companion,
        ExerciseTemplateDeviceEntity.Companion,
        DeviceEntity.Companion
    ).associateBy { it.tableName }

}

internal fun uploadPayload(
    entity: PowerSyncEntityDefinition,
    values: JsonObject,
    id: String? = null,
): JsonObject = JsonObject(
    buildMap {
        for ((column, value) in values) {
            val convertedValue = if (
                value != JsonNull &&
                column in entity.jsonColumns
            ) {
                //sqlite does not support json objects so it stores them as strings
                Json.parseToJsonElement(value.jsonPrimitive.content)
            } else {
                value
            }

            put(column, convertedValue)
        }
        if (id != null) put("id", JsonPrimitive(id))
    }
)
