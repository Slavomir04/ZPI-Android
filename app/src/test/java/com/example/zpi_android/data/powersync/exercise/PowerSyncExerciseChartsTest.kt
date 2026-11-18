package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.domain.exercise.ChartData
import com.example.zpi_android.domain.exercise.ChartKeys
import com.example.zpi_android.domain.exercise.ChartValues
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.SetCharts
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

        assertEquals(charts, codec.jsonToCharts(codec.chartsToJson(charts)))
    }

    @Test
    fun shouldReadRowsWithRawSamplesAsNoCharts() {
        val rawSamples = """[{"deviceId": "sensor", "controllerTimestampUs": 1, "accelX": 0}]"""

        assertEquals(ExerciseCharts(), codec.jsonToCharts(rawSamples))
        assertEquals(ExerciseCharts(), codec.jsonToCharts("[]"))
    }
}
