package com.example.zpi_android.domain.module.modules.phase.impl.hmm

import android.content.res.AssetManager
import android.os.SystemClock
import android.util.Log
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import com.example.zpi_android.domain.module.modules.phase.RestPosition
import java.util.ArrayDeque
import kotlin.time.Clock

class BMI270HmmPhaseDetector internal constructor(
    private val classifierFactory: () -> PhaseClassifier,
    calibrationOffsets: DoubleArray,
    private val currentTimeMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val elapsedRealtimeUs: () -> Long = { SystemClock.elapsedRealtimeNanos() / 1_000L },
) : IPhaseDetectorModule {
    constructor(assets: AssetManager) : this(assets, DoubleArray(6))

    constructor(
        assets: AssetManager,
        calibrationOffsets: DoubleArray,
        modelAsset: String = HSMM_PIPELINE_44_ASSET,
    ) : this(
        classifierFactory = { OnnxPhaseClassifier(assets.open(modelAsset).use { it.readBytes() }) },
        calibrationOffsets = calibrationOffsets,
    )

    constructor(
        assets: AssetManager,
        calibrationSamples: List<ImuData>,
        modelAsset: String = HSMM_PIPELINE_44_ASSET,
    ) : this(assets, DoubleArray(6), modelAsset) {
        calibrate(calibrationSamples)
    }

    data class Prediction(
        val phase: MovementPhase,
        val sampleTimestampUs: Long,
        val availableAtTimestampUs: Long,
    ) {
        val latencyUs: Long get() = availableAtTimestampUs - sampleTimestampUs
    }

    private var calibrationOffsets = calibrationOffsets.copyOf().also {
        require(it.size == 6 && it.all { offset -> offset.isFinite() })
    }
    private var classifier: PhaseClassifier? = null
    private var config: HmmModelConfig? = null
    private var preprocessor: ImuPhasePreprocessor? = null
    private var features: ImuPhaseFeatures? = null
    private var decoder: FixedLagHmmDecoder? = null
    private var state = PhaseDetectorState(MovementPhase.REST)
    private var realtimeState = state
    private var lastSample: ImuData? = null
    private var timestampUs: Long? = null
    private var nextSampleTimestampUs: Long? = null
    private var receptionToEpochOffsetUs: Long? = null
    private var controllerToEpochOffsetUs: Long? = null
    private var phaseEntryTimestampUs: Long? = null
    private var realtimePhaseEntryTimestampUs: Long? = null
    private val pendingTimestamps = ArrayDeque<Long>()
    private var finished = false
    private var restingAt: RestPosition? = null

    var latestPrediction: Prediction? = null
        private set

    val lag: Int get() = checkNotNull(config) { "Detector has not been started" }.lag

    override fun onStart() {
        if (classifier != null) return
        val classifier = classifierFactory()
        try {
            val config = classifier.config.also { it.validate() }
            this.config = config
            this.classifier = classifier
            reset()
        } catch (exception: Exception) {
            this.classifier = null
            this.config = null
            classifier.close()
            throw exception
        }
    }

    override fun update(data: List<ImuData>): PhaseDetectorState {
        val classifier = checkNotNull(classifier) { "Detector has not been started" }
        if (data.isEmpty()) return state
        check(!finished) { "Call reset() before processing a new recording" }
        val orderingTimestampUs = lastSample?.controllerTimestampUs ?: data.first().controllerTimestampUs
        val ordered = data.sortedWith(
            compareBy<ImuData> { it.receptionTimestampUs }.thenBy { sample ->
                val delta = sample.controllerTimestampUs - orderingTimestampUs
                // Signed offsets preserve order within a batch spanning the 32-bit controller wrap.
                if (sample.controllerTimestampUs in 0..0xFFFF_FFFFL && orderingTimestampUs in 0..0xFFFF_FFFFL) {
                    delta.toInt().toLong()
                } else delta
            },
        )
        for (sample in ordered) {
            if (!sample.matchesModelRanges()) {
                Log.w(this.javaClass.simpleName, "RangeRaw differ!!!")
                continue
            }
            val previous = lastSample
            if (previous != null && sample.receptionTimestampUs < previous.receptionTimestampUs){
                Log.d(this.javaClass.simpleName, "receptionTimestampUs inconstancy")
                continue
            }
            val deltaUs = if (previous == null) 0L else sample.controllerDeltaUs(previous)
            if (sample.controllerTimestampUs < 0 || (previous != null && deltaUs <= 0)) continue
            val currentTimestamp = timestampUs?.plus(deltaUs) ?: sample.controllerTimestampUs
            updateClockReference(sample, currentTimestamp)
            for ((sampleTimestampUs, values) in resampleToFixedHzRate(sample, currentTimestamp)) {
                val prepared = checkNotNull(preprocessor).update(values, sampleTimestampUs)
                val probabilities = classifier.predict(checkNotNull(features).push(prepared))
                val decoder = checkNotNull(decoder)
                val label = decoder.push(restingAt?.let { certainty(it.label) } ?: probabilities)
                pendingTimestamps.addLast(sampleTimestampUs)
                val realtimePhase = decoder.filtered().toMovementPhase()
                if (realtimePhase != realtimeState.phase) realtimePhaseEntryTimestampUs = sampleTimestampUs
                realtimeState = updateState(realtimeState, realtimePhase, sampleTimestampUs)
                if (label != null) {
                    val phase = label.toMovementPhase()
                    val predictionTimestampUs = pendingTimestamps.removeFirst()
                    if (phase != state.phase) phaseEntryTimestampUs = predictionTimestampUs
                    state = updateState(state, phase, predictionTimestampUs)
                    latestPrediction = Prediction(phase, predictionTimestampUs, currentTimestamp)
                }
            }
            lastSample = sample
            timestampUs = currentTimestamp
        }
        return state
    }

    override fun getState(): PhaseDetectorState = state

    /** The classifier often cannot tell a still barbell on the floor from one held up, so a known rest replaces it. */
    override fun setRestingAt(position: RestPosition?) {
        if (position != null && position != restingAt) decoder?.holdAt(position.label)
        restingAt = position
    }

    fun getRealtimeState(): PhaseDetectorState = realtimeState

    fun flush(): List<Prediction> {
        checkNotNull(classifier) { "Detector has not been started" }
        if (finished) return emptyList()
        finished = true
        val states = checkNotNull(decoder).flush()
        check(states.size == pendingTimestamps.size)
        return states.map { phase ->
            Prediction(phase.toMovementPhase(), pendingTimestamps.removeFirst(), checkNotNull(timestampUs))
        }
    }

    override fun reset(): PhaseDetectorState {
        preprocessor = config?.let { ImuPhasePreprocessor(it.preprocessing, calibrationOffsets) }
        features = config?.let { ImuPhaseFeatures(it.features) }
        decoder = config?.let { FixedLagHmmDecoder(it) }
        pendingTimestamps.clear()
        lastSample = null
        timestampUs = null
        nextSampleTimestampUs = null
        receptionToEpochOffsetUs = null
        controllerToEpochOffsetUs = null
        phaseEntryTimestampUs = null
        realtimePhaseEntryTimestampUs = null
        latestPrediction = null
        finished = false
        state = PhaseDetectorState(MovementPhase.REST)
        realtimeState = state
        return state
    }

    override fun calibrate(samples: List<ImuData>) {
        if (samples.isEmpty() || samples.any { !it.matchesModelRanges() }) return
        val offsets = DoubleArray(6)
        for (sample in samples) {
            val values = sample.sensorValues()
            for (index in offsets.indices) offsets[index] += values[index]
        }
        calibrationOffsets = DoubleArray(6) { offsets[it] / samples.size }
        reset()
    }

    override fun onClose() {
        try {
            classifier?.close()
        } finally {
            classifier = null
            config = null
            reset()
        }
    }

    /** Interpolates at SAMPLE_RATE_HZ using controller time, preserving the grid between batches. */
    private fun resampleToFixedHzRate(
        sample: ImuData,
        currentTimestampUs: Long,
    ): List<ResampledImu> {
        val previous = lastSample
        val currentValues = sample.sensorValues()
        if (previous == null) {
            nextSampleTimestampUs = currentTimestampUs + SAMPLE_PERIOD_US
            return listOf(ResampledImu(currentTimestampUs, currentValues))
        }
        val previousValues = previous.sensorValues()
        val previousTimestampUs = checkNotNull(timestampUs)
        var nextTimestampUs = checkNotNull(nextSampleTimestampUs)
        val intervalUs = (currentTimestampUs - previousTimestampUs).toDouble()
        val result = mutableListOf<ResampledImu>()
        while (nextTimestampUs <= currentTimestampUs) {
            val elapsedUs = (nextTimestampUs - previousTimestampUs).toDouble()
            val values = DoubleArray(currentValues.size) { index ->
                val from = previousValues[index]
                val to = currentValues[index]
                if (nextTimestampUs == currentTimestampUs) to else from + (to - from) / intervalUs * elapsedUs
            }
            result.add(ResampledImu(nextTimestampUs, values))
            nextTimestampUs += SAMPLE_PERIOD_US
        }
        nextSampleTimestampUs = nextTimestampUs
        return result
    }

    private data class ResampledImu(val timestampUs: Long, val values: DoubleArray)

    private fun updateClockReference(sample: ImuData, sampleTimestampUs: Long) {
        val receptionOffsetUs = receptionToEpochOffsetUs ?: (currentTimeMillis() * 1_000L - elapsedRealtimeUs())
            .also { receptionToEpochOffsetUs = it }
        val offsetUs = receptionOffsetUs + sample.receptionTimestampUs - sampleTimestampUs
        val previousOffsetUs = controllerToEpochOffsetUs
        if (previousOffsetUs != null && offsetUs >= previousOffsetUs) return

        // The least delayed reception gives the closest available clock alignment,
        // including when a BLE frame is processed one sample at a time.
        controllerToEpochOffsetUs = offsetUs
        state = refineTimestamp(state, phaseEntryTimestampUs)
        realtimeState = refineTimestamp(realtimeState, realtimePhaseEntryTimestampUs)
    }

    private fun refineTimestamp(previous: PhaseDetectorState, sampleTimestampUs: Long?): PhaseDetectorState {
        if (sampleTimestampUs == null) return previous
        val timestamp = toEpochMillis(sampleTimestampUs)
        return if (timestamp == previous.timestamp) previous else previous.copy(timestamp = timestamp)
    }

    private fun toEpochMillis(sampleTimestampUs: Long): Long =
        (checkNotNull(controllerToEpochOffsetUs) + sampleTimestampUs) / 1_000L

    private fun updateState(previous: PhaseDetectorState, phase: MovementPhase, sampleTimestampUs: Long): PhaseDetectorState =
        if (previous.phase == phase) previous else PhaseDetectorState(
            phase = phase,
            timestamp = toEpochMillis(sampleTimestampUs),
        )

    companion object {
        const val HSMM_PIPELINE_44_ASSET = "deadlift_histgb_hsmm_pipeline44.onnx"
        const val HSMM_PIPELINE_180_ASSET = "deadlift_histgb_hsmm_pipeline180.onnx"
        private const val SAMPLE_RATE_HZ = 10
        private const val SAMPLE_PERIOD_US = 1_000_000L / SAMPLE_RATE_HZ

        fun create(
            assets: AssetManager,
            calibrationOffsets: DoubleArray,
            modelAsset: String = HSMM_PIPELINE_44_ASSET,
        ): BMI270HmmPhaseDetector = BMI270HmmPhaseDetector(assets, calibrationOffsets, modelAsset)

        fun create(
            assets: AssetManager,
            calibrationSamples: List<ImuData>,
            modelAsset: String = HSMM_PIPELINE_44_ASSET,
        ): BMI270HmmPhaseDetector = BMI270HmmPhaseDetector(assets, calibrationSamples, modelAsset)
    }
}

private val RestPosition.label: Int
    get() = when (this) {
        RestPosition.START -> 0
        RestPosition.END -> 2
    }

private fun certainty(label: Int) = DoubleArray(HmmModelConfig.PHASE_COUNT) { if (it == label) 1.0 else 0.0 }

private fun Int.toMovementPhase(): MovementPhase = when (this) {
    0, 2 -> MovementPhase.REST
    1 -> MovementPhase.RETURN
    3 -> MovementPhase.OUTBOUND
    else -> error("Invalid HSMM phase: $this")
}

private fun ImuData.matchesModelRanges(): Boolean =
    accelRangeRaw == HmmModelConfig.ACCEL_RANGE_RAW && gyroRangeRaw == HmmModelConfig.GYRO_RANGE_RAW

private fun ImuData.controllerDeltaUs(previous: ImuData): Long {
    val delta = controllerTimestampUs - previous.controllerTimestampUs
    if (previous.controllerTimestampUs !in 0..0xFFFF_FFFFL || controllerTimestampUs !in 0..0xFFFF_FFFFL) {
        return delta
    }
    val wrapped = delta and 0xFFFF_FFFFL
    return if (wrapped in 1 until 0x8000_0000L) wrapped else -1
}
