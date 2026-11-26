package com.example.zpi_android.domain.module.modules.phase

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.di.ModulesProvider
import com.example.zpi_android.domain.module.ImuLowPassFilter
import com.example.zpi_android.domain.module.ModuleService
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.BMI270HmmPhaseDetector
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.FixedLagHmmDecoder
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.ImuPhaseFeatures
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.ImuPhasePreprocessor
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.OnnxPhaseClassifier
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

    private fun evaluateRecording(recordingName: String): JSONObject {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val calibration = readCsv("$recordingsPath/$recordingName/kalibracja.csv").map { it.data }
        val recording = readCsv("$recordingsPath/$recordingName/opis_raw_data.csv")
        assertTrue("$recordingName has no calibration samples", calibration.isNotEmpty())
        assertTrue("$recordingName has no labeled samples", recording.isNotEmpty())
        assertEquals("$recordingName phase labels", setOf(0, 1, 2), recording.map { it.label }.toSet())
        val detector = BMI270HmmPhaseDetector.create(
            assets = instrumentation.targetContext.assets,
            calibrationSamples = calibration,
        )
        try {
            detector.onStart()
            val filter = ImuLowPassFilter()
            val predictions = mutableListOf<BMI270HmmPhaseDetector.Prediction>()
            for (sample in recording) {
                detector.update(filter(listOf(sample.data)))
                detector.latestPrediction?.let { prediction ->
                    if (predictions.lastOrNull()?.sampleTimestampUs != prediction.sampleTimestampUs) {
                        predictions.add(prediction)
                    }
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
            var labelIndex = 0
            val expected = predictions.map { prediction ->
                while (labelIndex < recording.lastIndex &&
                    recording[labelIndex + 1].data.controllerTimestampUs <= prediction.sampleTimestampUs) {
                    labelIndex++
                }
                requireNotNull(recording[labelIndex].label)
            }

            val actual = predictions.map { it.phase.label() }
            val confusion = Array(3) { IntArray(3) }
            expected.indices.forEach { index -> confusion[expected[index]][actual[index]]++ }
            val accuracy = (0..2).sumOf { confusion[it][it] }.toDouble() / expected.size
            val phaseF1 = (0..2).map { phase ->
                val support = confusion[phase].sum()
                val predicted = confusion.sumOf { it[phase] }
                2.0 * confusion[phase][phase] / (support + predicted)
            }
            val report = JSONObject()
                .put("recording", recordingName)
                .put("samples", predictions.size)
                .put("input_samples", recording.size)
                .put("calibration_samples", calibration.size)
                .put("lag", detector.lag)
                .put("accuracy", accuracy)
                .put("macro_f1", phaseF1.average())
                .put("per_phase_f1", JSONArray(phaseF1))
                .put("confusion_matrix", JSONArray(confusion.map { it.toList() }))
                .put("timestamps_us", JSONArray(predictions.map { it.sampleTimestampUs }))
                .put("labels", JSONArray(expected))
                .put("predictions", JSONArray(actual))
            println(recordingSummary(report))
            return report
        } finally {
            detector.onClose()
        }
    }

    @Test
    fun factoryCreatesHmmWithInterfaceCalibrationAndServiceUpsertsIt() = runBlocking<Unit> {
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
    fun androidOnnxRuntimeAndHmmMatchPythonForEntireRawRecording() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val fixture = instrumentation.context.assets.open("deadlift_hmm_reference.json")
            .bufferedReader().use { JSONObject(it.readText()) }
        val offsets = fixture.getJSONArray("calibration_offsets")
        val classifier = OnnxPhaseClassifier(instrumentation.targetContext.assets
            .open(BMI270HmmPhaseDetector.MODEL_ASSET).use { it.readBytes() })
        try {
            val processor = ImuPhasePreprocessor(classifier.config, DoubleArray(6) { offsets.getDouble(it) })
            val features = ImuPhaseFeatures(classifier.config)
            val decoder = FixedLagHmmDecoder(classifier.config)
            var phase = MovementPhase.REST
            val rows = fixture.getJSONArray("samples")
            val phases = fixture.getJSONArray("phases")
            val realtime = fixture.getJSONArray("realtime_phases")
            val filter = ImuLowPassFilter()
            for (index in 0 until rows.length()) {
                val row = rows.getJSONArray(index)
                val sample = ImuData(
                    deviceId = "bmi270", controllerTimestampUs = row.getLong(0),
                    receptionTimestampUs = row.getLong(0), refreshHz = 10,
                    accelRangeRaw = 1, gyroRangeRaw = 1,
                    accelX = row.getInt(1).toShort(), accelY = row.getInt(2).toShort(),
                    accelZ = row.getInt(3).toShort(), gyroX = row.getInt(4).toShort(),
                    gyroY = row.getInt(5).toShort(), gyroZ = row.getInt(6).toShort(),
                )
                val filtered = filter(listOf(sample)).single()
                val prepared = processor.update(filtered, filtered.controllerTimestampUs)
                decoder.push(classifier.predict(features.push(prepared)))?.let { phase = it.hmmPhase() }
                assertEquals("sample $index", phases.getInt(index).phase(), phase)
                assertEquals("realtime $index", realtime.getInt(index).phase(), decoder.filtered().hmmPhase())
            }
            val expectedTail = fixture.getJSONArray("tail")
            assertEquals(List(expectedTail.length()) { expectedTail.getInt(it).phase() },
                decoder.flush().map { it.hmmPhase() })
        } finally {
            classifier.close()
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

    private fun Int.phase() = when (this) {
        0 -> MovementPhase.REST
        1 -> MovementPhase.OUTBOUND
        2 -> MovementPhase.RETURN
        else -> error("Invalid reference phase")
    }

    private fun Int.hmmPhase() = when (this) {
        0, 2 -> MovementPhase.REST
        1 -> MovementPhase.OUTBOUND
        3 -> MovementPhase.RETURN
        else -> error("Invalid HMM state")
    }
}
