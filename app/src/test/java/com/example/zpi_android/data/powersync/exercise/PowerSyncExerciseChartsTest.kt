package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.data.powersync.entity.DataEntity
import com.example.zpi_android.data.powersync.uploadPayload
import com.example.zpi_android.domain.exercise.ChartData
import com.example.zpi_android.domain.exercise.ChartKeys
import com.example.zpi_android.domain.exercise.ChartValues
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.SetCharts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

class PowerSyncExerciseChartsTest {
    private val codec = PowerSyncDataCodec()

    @Test
    fun shouldPreserveChartsThroughStorage() {
        val charts = ExerciseCharts(sets = listOf(
            SetCharts(
                setNumber = 1,
                velocity = ChartData(listOf(0, 450, 900), listOf(ChartValues(ChartKeys.VELOCITY, listOf(0f, 0.7f, 0f)))),
                acceleration = ChartData(listOf(0, 900), listOf(ChartValues(ChartKeys.COMBINED, listOf(0f, 1.5f)))),
            ),
        ))

        val stored = codec.chartsToJson(charts)
        val payload = uploadPayload(DataEntity, buildJsonObject { put("charts", stored) })

        assertEquals(Json.encodeToJsonElement(charts), payload["charts"])
        assertEquals(charts, codec.jsonToCharts(stored))
    }

    @Test
    fun shouldReadLegacyRowsAsNoCharts() {
        val rawSamples = """[{"deviceId": "sensor", "controllerTimestampUs": 1, "accelX": 0}]"""

        assertEquals(ExerciseCharts(), codec.jsonToCharts(rawSamples))
        assertEquals(ExerciseCharts(), codec.jsonToCharts("[]"))
        assertEquals(ExerciseCharts(), codec.jsonToCharts(null))
    }
}
