package com.example.zpi_android.domain.module.modules.repetition

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.ImuLowPassFilter
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.BMI270HmmPhaseDetector
import com.example.zpi_android.domain.module.modules.repetition.impl.PhaseRepetitionModule
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class PhaseRepetitionModuleInstrumentedTest {
    private val recordingsPath = "dead_lift"

    @Test
    fun repetitionsMatchLabelledRecordingsAndHavePlausibleVelocities() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val recordingNames = requireNotNull(assets.list(recordingsPath))
            .filterNot { it.endsWith("_bledne") }
            .filter { assets.list("$recordingsPath/$it")?.contains("opis_raw_data.csv") == true }
            .sorted()
        assertTrue("No labeled recordings in test assets", recordingNames.isNotEmpty())

        val results = recordingNames.map { name -> name to analyze(name) }
        val summary = results.joinToString("\n") { (name, result) ->
            "$name: expected=${result.first}, actual=${result.second.repetitionCount}, velocities=" +
                result.second.repetitions.joinToString { "%.2f/%.2f".format(Locale.ROOT, it.meanConcentricVelocityMetersPerSecond, it.peakConcentricVelocityMetersPerSecond) }
        }
        println(summary)
        assertTrue("Repetition count differs by more than one:\n$summary",
            results.all { (_, result) -> abs(result.first - result.second.repetitionCount) <= 1 })
        val repetitions = results.flatMap { it.second.second.repetitions }
        val measured = repetitions.filter { it.peakConcentricVelocityMetersPerSecond != null }
        assertTrue("Velocity missing for most repetitions:\n$summary", measured.size >= repetitions.size * 0.8)
        assertTrue("Implausible deadlift velocity:\n$summary", measured.all {
            requireNotNull(it.meanConcentricVelocityMetersPerSecond) in 0.05..1.5 &&
                requireNotNull(it.peakConcentricVelocityMetersPerSecond) in 0.1..2.5
        })
    }

    /** The calibration file is recorded apart from the set; it is placed right before it, as in the app. */
    private fun analyze(recordingName: String): Pair<Int, RepetitionState> {
        val calibration = readCsv("$recordingsPath/$recordingName/kalibracja.csv").map { it.first }
        val recorded = readCsv("$recordingsPath/$recordingName/opis_raw_data.csv")
        val shiftUs = calibration.last().controllerTimestampUs + SAMPLE_INTERVAL_US - recorded.first().first.controllerTimestampUs
        val recording = recorded.map { (sample, label) ->
            sample.copy(
                controllerTimestampUs = sample.controllerTimestampUs + shiftUs,
                receptionTimestampUs = sample.receptionTimestampUs + shiftUs,
            ) to label
        }
        val detector = BMI270HmmPhaseDetector.create(
            assets = InstrumentationRegistry.getInstrumentation().targetContext.assets,
            calibrationSamples = calibration,
        )
        val module = PhaseRepetitionModule(detector)
        try {
            module.onStart()
            val filter = ImuLowPassFilter()
            calibration.forEach { module.update(filter(listOf(it))) }
            recording.forEach { (sample, _) -> module.update(filter(listOf(sample))) }
            return expectedRepetitions(recording.map { requireNotNull(it.second) }) to module.finish()
        } finally {
            module.onClose()
        }
    }

    /** Concentric (1) followed by eccentric (2) movement, ignoring rests (0). */
    private fun expectedRepetitions(labels: List<Int>): Int {
        val movements = labels.filter { it != 0 }.fold(mutableListOf<Int>()) { runs, label ->
            if (runs.lastOrNull() != label) runs.add(label)
            runs
        }
        return movements.zipWithNext().count { (first, second) -> first == 1 && second == 2 }
    }

    private fun readCsv(path: String): List<Pair<ImuData, Int?>> {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        return assets.open(path).bufferedReader().use { reader ->
            val columns = requireNotNull(reader.readLine()).split(',')
                .withIndex().associate { it.value to it.index }
            reader.lineSequence().filter { it.isNotBlank() }.map { line ->
                val fields = line.split(',')
                fun field(name: String) = fields[columns.getValue(name)]
                ImuData(
                    deviceId = field("device_id"),
                    controllerTimestampUs = field("timestamp_us").toLong(),
                    receptionTimestampUs = field("reception_monotonic_ns").toLong() / 1_000,
                    refreshHz = field("hz").toInt(),
                    accelRangeRaw = field("accel_range").toInt(),
                    gyroRangeRaw = field("gyro_range").toInt(),
                    accelX = field("ax").toShort(), accelY = field("ay").toShort(), accelZ = field("az").toShort(),
                    gyroX = field("gx").toShort(), gyroY = field("gy").toShort(), gyroZ = field("gz").toShort(),
                ) to (columns["opis"] ?: columns["label"])?.let { fields[it].trim().phaseLabel() }
            }.toList()
        }
    }

    private fun String.phaseLabel(): Int = when (uppercase()) {
        "0", "REST" -> 0
        "1", "KONCETRYCZNA", "KONCENTRYCZNA" -> 1
        "2", "EKSCENTRYCZNA" -> 2
        else -> error("Unknown phase label: $this")
    }

    private companion object {
        const val SAMPLE_INTERVAL_US = 100_000L
    }
}
