package com.example.zpi_android.domain.module.modules.phase

import android.app.Instrumentation
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.di.ModulesProvider
import com.example.zpi_android.domain.module.ImuLowPassFilter
import com.example.zpi_android.domain.module.ModuleService
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.BMI270HmmPhaseDetector
import com.example.zpi_android.domain.module.modules.phase.impl.linear.BMI270LinearVerticalPhaseDetector
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

private const val INSTRUMENTATION_STATUS_IN_PROGRESS = 2

@RunWith(AndroidJUnit4::class)
class BMI270HmmPhaseDetectorInstrumentedTest {
    private val recordingsPath = "dead_lift"

    @Test
    fun allValidRecordingsMeetAccuracyAndMacroF1Thresholds() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val assets = instrumentation.context.assets
        val recordingNames = requireNotNull(assets.list(recordingsPath))
            .filterNot { it.endsWith("_bledne") }
            .filter { assets.list("$recordingsPath/$it")?.contains("opis_raw_data.csv") == true }
            .sorted()
        assertTrue("No labeled recordings in test assets", recordingNames.isNotEmpty())
        val minimumAccuracy = 0.80
        val minimumMacroF1 = 0.70
        val reports = recordingNames.map { evaluateRecording(it) }
        val report = JSONObject()
            .put("minimum_accuracy", minimumAccuracy)
            .put("minimum_macro_f1", minimumMacroF1)
            .put("recordings", JSONArray(reports))
        File(instrumentation.targetContext.filesDir, "phase_accuracy_android.json")
            .writeText(report.toString(2))
        val summary = reports.joinToString("\n") { recordingSummary(it) }
        val failures = reports.filter {
            it.getDouble("accuracy") < minimumAccuracy || it.getDouble("macro_f1") < minimumMacroF1
        }
        assertTrue("Every recording requires accuracy >= 0.80 and macro-F1 >= 0.70:\n$summary", failures.isEmpty())
    }

    @Test
    fun pipeline45MeetsAccuracyAndMacroF1Thresholds() {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        assertModelQuality("hsmmPipeline45", ModulesProvider().provideHsmmPipeline45PhaseDetectorFactory(assets))
    }

    @Test
    fun pipeline45ComparedWithThresholdDetectorOnSameRecording() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val recordingName = "dead_lift_8"
        val hsmm = evaluateRecording(
            recordingName,
            ModulesProvider().provideHsmmPipeline45PhaseDetectorFactory(instrumentation.targetContext.assets),
        )
        val recording = readCsv("$recordingsPath/$recordingName/opis_raw_data.csv")
        val detector = BMI270LinearVerticalPhaseDetector.create()
        detector.calibrate(readCsv("$recordingsPath/$recordingName/kalibracja.csv").map { it.data })
        val filter = ImuLowPassFilter()
        val thresholdPredictions = recording.map { detector.update(filter(listOf(it.data))).phase }

        val timestamps = hsmm.getJSONArray("timestamps_us")
        val sampleIndices = nearestSampleIndices(recording, (0 until timestamps.length()).map(timestamps::getLong))
        val expected = sampleIndices.map { requireNotNull(recording[it].label) }
        val hsmmLabels = hsmm.getJSONArray("labels")
        assertEquals(
            "$recordingName labels at the comparison timestamps",
            (0 until hsmmLabels.length()).map(hsmmLabels::getInt),
            expected,
        )
        val threshold = phaseReport(recordingName, expected, sampleIndices.map { thresholdPredictions[it].label() })
        val accuracyDelta = hsmm.getDouble("accuracy") - threshold.getDouble("accuracy")
        val macroF1Delta = hsmm.getDouble("macro_f1") - threshold.getDouble("macro_f1")
        val summary = buildString {
            appendLine()
            appendLine("Confusion matrices use REST, OUTBOUND, RETURN for the expected rows and predicted columns.")
            for ((name, scores) in listOf("hsmmPipeline45" to hsmm, "threshold" to threshold)) {
                appendLine("$name ${recordingSummary(scores)}")
                val matrix = scores.getJSONArray("confusion_matrix")
                for (row in 0 until matrix.length()) appendLine(matrix.getJSONArray(row))
            }
            appendLine(
                "HSMM - threshold  accuracy=%+.4f, macro-F1=%+.4f".format(Locale.ROOT, accuracyDelta, macroF1Delta),
            )
        }
        println(summary)
        instrumentation.sendStatus(
            INSTRUMENTATION_STATUS_IN_PROGRESS,
            Bundle().apply { putString(Instrumentation.REPORT_KEY_STREAMRESULT, summary) },
        )
    }

    @Test
    fun pipeline180MeetsAccuracyAndMacroF1Thresholds() {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        assertModelQuality("hsmmPipeline180", ModulesProvider().provideHsmmPipeline180PhaseDetectorFactory(assets))
    }

    private fun assertModelQuality(name: String, factory: () -> IPhaseDetectorModule) {
        val report = evaluateRecording("dead_lift_8", factory).put("model", name)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.filesDir, "phase_${name}_android.json").writeText(report.toString(2))
        val summary = "$name ${recordingSummary(report)}"
        println(summary)
        assertTrue(summary, report.getDouble("accuracy") >= 0.80 && report.getDouble("macro_f1") >= 0.70)
    }

    private fun evaluateRecording(
        recordingName: String,
        detectorFactory: (() -> IPhaseDetectorModule)? = null,
    ): JSONObject {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val calibration = readCsv("$recordingsPath/$recordingName/kalibracja.csv").map { it.data }
        val recording = readCsv("$recordingsPath/$recordingName/opis_raw_data.csv")
        assertTrue("$recordingName has no calibration samples", calibration.isNotEmpty())
        assertTrue("$recordingName has no labeled samples", recording.isNotEmpty())
        assertEquals("$recordingName phase labels", setOf(0, 1, 2), recording.map { it.label }.toSet())
        val assets = instrumentation.targetContext.assets
        val createDetector = detectorFactory ?: ModulesProvider().providePhaseDetectorFactory(assets)
        val detector = createDetector() as BMI270HmmPhaseDetector
        try {
            detector.calibrate(calibration)
            detector.onStart()
            val filter = ImuLowPassFilter()
            val predictions = mutableListOf<BMI270HmmPhaseDetector.Prediction>()
            for (sample in recording) {
                detector.update(filter(listOf(sample.data)))
                val prediction = detector.latestPrediction ?: continue
                if (predictions.lastOrNull()?.sampleTimestampUs != prediction.sampleTimestampUs) {
                    predictions.add(prediction)
                }
            }
            val tail = detector.flush()
            val startTimestampUs = recording.first().data.controllerTimestampUs
            val sampleCount = (recording.last().data.controllerTimestampUs - startTimestampUs) / 100_000 + 1
            assertEquals("$recordingName pending predictions", minOf(detector.lag.toLong(), sampleCount).toInt(), tail.size)
            predictions.addAll(tail)
            assertTrue("$recordingName has no predictions", predictions.isNotEmpty())
            assertTrue("$recordingName prediction timestamps", predictions.all {
                (it.sampleTimestampUs - startTimestampUs) % 100_000 == 0L
            })
            assertTrue("$recordingName prediction order", predictions.zipWithNext().all { (previous, current) ->
                current.sampleTimestampUs > previous.sampleTimestampUs
            })
            val timestamps = predictions.map { it.sampleTimestampUs }
            val expected = nearestSampleIndices(recording, timestamps).map { requireNotNull(recording[it].label) }
            val actual = predictions.map { it.phase.label() }
            val report = phaseReport(recordingName, expected, actual)
                .put("grid_samples", sampleCount)
                .put("input_samples", recording.size)
                .put("calibration_samples", calibration.size)
                .put("lag", detector.lag)
                .put("timestamps_us", JSONArray(timestamps))
            println(recordingSummary(report))
            return report
        } finally {
            detector.onClose()
        }
    }

    private fun nearestSampleIndices(recording: List<CsvSample>, timestamps: List<Long>): List<Int> {
        var index = 0
        return timestamps.map { timestamp ->
            while (index < recording.lastIndex &&
                timestamp - recording[index].data.controllerTimestampUs >
                recording[index + 1].data.controllerTimestampUs - timestamp) {
                index++
            }
            index
        }
    }

    private fun phaseReport(recordingName: String, expected: List<Int>, actual: List<Int>): JSONObject {
        assertEquals("$recordingName prediction count", expected.size, actual.size)
        val confusion = Array(3) { IntArray(3) }
        expected.indices.forEach { index -> confusion[expected[index]][actual[index]]++ }
        val accuracy = (0..2).sumOf { confusion[it][it] }.toDouble() / expected.size
        val phaseF1 = (0..2).map { phase ->
            val support = confusion[phase].sum()
            val predicted = confusion.sumOf { it[phase] }
            2.0 * confusion[phase][phase] / (support + predicted)
        }
        return JSONObject()
            .put("recording", recordingName)
            .put("samples", expected.size)
            .put("accuracy", accuracy)
            .put("macro_f1", phaseF1.average())
            .put("per_phase_f1", JSONArray(phaseF1))
            .put("confusion_matrix", JSONArray(confusion.map { it.toList() }))
            .put("labels", JSONArray(expected))
            .put("predictions", JSONArray(actual))
    }

    @Test
    fun factoryCreatesHsmmWithInterfaceCalibrationAndServiceUpsertsIt() = runBlocking<Unit> {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        val phaseDetectorFactory = ModulesProvider().providePhaseDetectorFactory(assets)
        val service = ModuleService(
            source = MutableSharedFlow(),
            scope = this,
            comparator = compareBy { it.controllerTimestampUs },
        )
        try {
            val state = service.registerModule(
                moduleBuilder = phaseDetectorFactory,
                routes = setOf("bmi270"),
                identifier = "phase",
                stateType = PhaseDetectorState::class,
            )
            lateinit var previous: BMI270HmmPhaseDetector
            service.modifyModule("phase", PhaseDetectorState::class) {
                previous = it as BMI270HmmPhaseDetector
                assertTrue(previous.lag >= 0)
            }
            assertEquals(MovementPhase.REST, state.value!!.phase)

            val calibration = ImuData(
                deviceId = "bmi270", controllerTimestampUs = 0, receptionTimestampUs = 0,
                refreshHz = 100, accelRangeRaw = 1, gyroRangeRaw = 1,
                accelX = 0, accelY = 0, accelZ = 8_192, gyroX = 0, gyroY = 0, gyroZ = 0,
            )
            service.modifyModule("phase", PhaseDetectorState::class) {
                (it as IPhaseDetectorModule).calibrate(listOf(calibration))
                assertEquals(MovementPhase.REST, it.getState().phase)
            }
            val replacement = service.registerModule(
                moduleBuilder = phaseDetectorFactory,
                routes = setOf("bmi270"),
                identifier = "phase",
                stateType = PhaseDetectorState::class,
            )
            assertSame(state, replacement)
            service.modifyModule("phase", PhaseDetectorState::class) {
                assertNotSame(previous, it)
                assertTrue((it as BMI270HmmPhaseDetector).lag >= 0)
            }
            assertThrows(IllegalStateException::class.java) { previous.lag }
        } finally {
            if (service.contains("phase")) {
                service.deregisterModule("phase")
            }
            service.cancel()
        }
    }

    @Test
        fun androidHsmmPipeline45MatchesPythonOnFilteredRecording() {
            val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
            assertPipelineMatchesPython(
                "deadlift_hsmm_pipeline45_reference.json",
                ModulesProvider().provideHsmmPipeline45PhaseDetectorFactory(assets),
            )
        }

        @Test
        fun androidHsmmPipeline180MatchesPythonOnFilteredRecording() {
            val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
            assertPipelineMatchesPython(
                "deadlift_hsmm_pipeline180_reference.json",
                ModulesProvider().provideHsmmPipeline180PhaseDetectorFactory(assets),
            )
        }

    private fun assertPipelineMatchesPython(referenceAsset: String, factory: () -> IPhaseDetectorModule) {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val fixture = assets.open(referenceAsset).bufferedReader().use { JSONObject(it.readText()) }
        val times = fixture.getJSONArray("timestamp_us")
        val states = fixture.getJSONArray("states")
        assertTrue(times.length() > 0)
        assertEquals(times.length(), states.length())
        val expected = (0 until times.length()).associate { index ->
            times.getLong(index) to when (val state = states.getInt(index)) {
                0, 2 -> MovementPhase.REST
                1 -> MovementPhase.RETURN
                3 -> MovementPhase.OUTBOUND
                else -> error("Unknown Python phase $state")
            }
        }
        assertEquals(times.length(), expected.size)
        val calibration = readCsv("$recordingsPath/dead_lift_8/kalibracja.csv").map { it.data }
        val recording = readCsv("$recordingsPath/dead_lift_8/opis_raw_data.csv")
        val detector = factory() as BMI270HmmPhaseDetector
        try {
            detector.calibrate(calibration)
            detector.onStart()
            val filter = ImuLowPassFilter()
            val observations = mutableListOf<BMI270HmmPhaseDetector.Prediction>()
            for (sample in recording) {
                detector.update(filter(listOf(sample.data)))
                val prediction = detector.latestPrediction ?: continue
                if (observations.lastOrNull()?.sampleTimestampUs != prediction.sampleTimestampUs) {
                    observations.add(prediction)
                }
            }
            val tail = detector.flush()
            val tailSize = minOf(detector.lag, expected.size)
            assertEquals((times.length() - tailSize until times.length()).map(times::getLong),
                tail.map { it.sampleTimestampUs })
            observations.addAll(tail)
            assertTrue("Only ${observations.size}/${expected.size} predictions observed",
                observations.size >= 0.98 * expected.size)
            assertTrue(observations.zipWithNext().all { (previous, current) ->
                previous.sampleTimestampUs < current.sampleTimestampUs
            })
            for (prediction in observations) {
                val timestamp = prediction.sampleTimestampUs
                assertEquals("Phase at timestamp $timestamp", expected.getValue(timestamp), prediction.phase)
            }
        } finally {
            detector.onClose()
        }
    }

    private fun recordingSummary(report: JSONObject) = "%s: N=%d, accuracy=%.4f, macro-F1=%.4f".format(
        Locale.ROOT, report.getString("recording"), report.getInt("samples"),
        report.getDouble("accuracy"), report.getDouble("macro_f1"),
    )

    private data class CsvSample(val data: ImuData, val label: Int?)

    private fun readCsv(path: String): List<CsvSample> {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        return assets.open(path).bufferedReader().use { reader ->
            val columns = requireNotNull(reader.readLine()).split(',')
                .withIndex().associate { it.value to it.index }
            reader.lineSequence().filter { it.isNotBlank() }.map { line ->
                val fields = line.split(',')
                require(fields.size == columns.size) { "Unexpected CSV row in $path" }
                fun field(name: String) = fields[columns.getValue(name)]
                CsvSample(
                    data = ImuData(
                        deviceId = field("device_id"),
                        controllerTimestampUs = field("timestamp_us").toLong(),
                        receptionTimestampUs = field("reception_monotonic_ns").toLong() / 1_000,
                        refreshHz = field("hz").toInt(),
                        accelRangeRaw = field("accel_range").toInt(),
                        gyroRangeRaw = field("gyro_range").toInt(),
                        accelX = field("ax").toShort(), accelY = field("ay").toShort(), accelZ = field("az").toShort(),
                        gyroX = field("gx").toShort(), gyroY = field("gy").toShort(), gyroZ = field("gz").toShort(),
                    ),
                    label = (columns["opis"] ?: columns["label"])?.let { fields[it].phaseLabel() },
                )
            }.toList()
        }
    }

    private fun String.phaseLabel() = when (trim().uppercase(Locale.ROOT)) {
        "0", "REST" -> 0
        "1", "KONCETRYCZNA", "KONCENTRYCZNA" -> 1
        "2", "EKSCENTRYCZNA" -> 2
        else -> error("Unknown phase label: $this")
    }

    private fun MovementPhase.label() = when (this) {
        MovementPhase.REST -> 0
        MovementPhase.OUTBOUND -> 1
        MovementPhase.RETURN -> 2
        MovementPhase.UNKNOWN -> error("Missing phase prediction")
    }

}
