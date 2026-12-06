package com.example.zpi_android.domain.module.modules.phase.impl.hmm

import android.content.res.AssetManager
import android.os.SystemClock
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import com.example.zpi_android.domain.module.modules.phase.RestPosition
import java.util.ArrayDeque
import kotlin.math.roundToInt
import kotlin.time.Clock

class BMI270HmmPhaseDetector internal constructor(
    private val classifierFactory: () -> PhaseClassifier,
    calibrationOffsets: DoubleArray,
    private val currentTimeMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val elapsedRealtimeUs: () -> Long = { SystemClock.elapsedRealtimeNanos() / 1_000L },
) : IPhaseDetectorModule {
    constructor(
        assets: AssetManager,
        calibrationOffsets: DoubleArray,
        modelAsset: String = MODEL_ASSET,
    ) : this(
        classifierFactory = { OnnxPhaseClassifier(assets.open(modelAsset).use { it.readBytes() }) },
        calibrationOffsets = calibrationOffsets,
    )

    constructor(
        assets: AssetManager,
        calibrationSamples: List<ImuData>,
        modelAsset: String = MODEL_ASSET,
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
    private var calibrationDevice: String? = null
    private var calibrationRanges: Pair<Int, Int>? = null
    private var classifier: PhaseClassifier? = null
    private var config: HmmModelConfig? = null
    private var preprocessor: ImuPhasePreprocessor? = null
    private var features: ImuPhaseFeatures? = null
    private var decoder: FixedLagHmmDecoder? = null
    private var state = PhaseDetectorState(MovementPhase.REST)
    private var realtimeState = state
    private var deviceId: String? = null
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
            calibrationRanges?.let { require(it == (config.accelRangeRaw to config.gyroRangeRaw)) }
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
        val config = checkNotNull(config)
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
            if (deviceId != null && sample.deviceId != deviceId) continue
            if (sample.accelRangeRaw != config.accelRangeRaw || sample.gyroRangeRaw != config.gyroRangeRaw) continue
            val previous = lastSample
            if (previous != null && sample.receptionTimestampUs < previous.receptionTimestampUs) continue
            val deltaUs = if (previous == null) 0L else sample.controllerDeltaUs(previous)
            if (sample.controllerTimestampUs < 0 || (previous != null && deltaUs <= 0)) continue
            val currentTimestamp = timestampUs?.plus(deltaUs) ?: sample.controllerTimestampUs
            updateClockReference(sample, currentTimestamp)
            for (resampled in resampleToFixedHzRate(sample, currentTimestamp)) {
                val prepared = checkNotNull(preprocessor).update(resampled, resampled.controllerTimestampUs)
                val probabilities = classifier.predict(checkNotNull(features).push(prepared))
                val decoder = checkNotNull(decoder)
                val label = decoder.push(restingAt?.let { certainty(it.label) } ?: probabilities)
                pendingTimestamps.addLast(resampled.controllerTimestampUs)
                val realtimePhase = decoder.filtered().toMovementPhase()
                if (realtimePhase != realtimeState.phase) realtimePhaseEntryTimestampUs = resampled.controllerTimestampUs
                realtimeState = updateState(realtimeState, realtimePhase, resampled.controllerTimestampUs)
                if (label != null) {
                    val phase = label.toMovementPhase()
                    val sampleTimestampUs = pendingTimestamps.removeFirst()
                    if (phase != state.phase) phaseEntryTimestampUs = sampleTimestampUs
                    state = updateState(state, phase, sampleTimestampUs)
                    latestPrediction = Prediction(phase, sampleTimestampUs, currentTimestamp)
                }
            }
            deviceId = sample.deviceId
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
        preprocessor = config?.let { ImuPhasePreprocessor(it, calibrationOffsets) }
        features = config?.let { ImuPhaseFeatures(it) }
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
        deviceId = calibrationDevice
        finished = false
        state = PhaseDetectorState(MovementPhase.REST)
        realtimeState = state
        return state
    }

    override fun calibrate() {
        val sample = checkNotNull(lastSample) { "Calibration requires a current sensor sample" }
        calibrate(listOf(sample))
    }

    fun calibrate(samples: List<ImuData>) {
        require(samples.isNotEmpty()) { "Calibration requires samples from one device" }
        val first = samples.first()
        require(samples.all {
            it.deviceId == first.deviceId && it.accelRangeRaw == first.accelRangeRaw &&
                it.gyroRangeRaw == first.gyroRangeRaw
        }) { "Calibration requires one device and consistent sensor ranges" }
        val ranges = first.accelRangeRaw to first.gyroRangeRaw
        config?.let { require(ranges == (it.accelRangeRaw to it.gyroRangeRaw)) }
        val offsets = DoubleArray(6)
        for (sample in samples) {
            val values = sample.sensorValues()
            for (index in offsets.indices) offsets[index] += values[index]
        }
        calibrationOffsets = DoubleArray(6) { offsets[it] / samples.size }
        calibrationDevice = first.deviceId
        calibrationRanges = ranges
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
    private fun resampleToFixedHzRate(sample: ImuData, currentTimestampUs: Long): List<ImuData> {
        val previous = lastSample
        if (previous == null) {
            nextSampleTimestampUs = currentTimestampUs + SAMPLE_PERIOD_US
            return listOf(sample.copy(controllerTimestampUs = currentTimestampUs, refreshHz = SAMPLE_RATE_HZ))
        }
        val previousTimestampUs = checkNotNull(timestampUs)
        var nextTimestampUs = checkNotNull(nextSampleTimestampUs)
        val result = mutableListOf<ImuData>()
        while (nextTimestampUs <= currentTimestampUs) {
            val fraction = (nextTimestampUs - previousTimestampUs).toDouble() /
                (currentTimestampUs - previousTimestampUs)
            fun interpolate(from: Short, to: Short): Short =
                (from + (to - from) * fraction).roundToInt().toShort()

            result.add(sample.copy(
                controllerTimestampUs = nextTimestampUs,
                refreshHz = SAMPLE_RATE_HZ,
                accelX = interpolate(previous.accelX, sample.accelX),
                accelY = interpolate(previous.accelY, sample.accelY),
                accelZ = interpolate(previous.accelZ, sample.accelZ),
                gyroX = interpolate(previous.gyroX, sample.gyroX),
                gyroY = interpolate(previous.gyroY, sample.gyroY),
                gyroZ = interpolate(previous.gyroZ, sample.gyroZ),
            ))
            nextTimestampUs += SAMPLE_PERIOD_US
        }
        nextSampleTimestampUs = nextTimestampUs
        return result
    }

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
        const val MODEL_ASSET = "deadlift_histgb_hmm.onnx"
        private const val SAMPLE_RATE_HZ = 10
        private const val SAMPLE_PERIOD_US = 1_000_000L / SAMPLE_RATE_HZ

        fun create(
            assets: AssetManager,
            calibrationOffsets: DoubleArray,
            modelAsset: String = MODEL_ASSET,
        ): BMI270HmmPhaseDetector = BMI270HmmPhaseDetector(assets, calibrationOffsets, modelAsset)

        fun create(
            assets: AssetManager,
            calibrationSamples: List<ImuData>,
            modelAsset: String = MODEL_ASSET,
        ): BMI270HmmPhaseDetector = BMI270HmmPhaseDetector(assets, calibrationSamples, modelAsset)
    }
}

private val RestPosition.label: Int
    get() = when (this) {
        RestPosition.START -> 0
        RestPosition.END -> 2
    }

private fun certainty(label: Int) = DoubleArray(4) { if (it == label) 1.0 else 0.0 }

private fun Int.toMovementPhase(): MovementPhase = when (this) {
    0, 2 -> MovementPhase.REST
    1 -> MovementPhase.OUTBOUND
    3 -> MovementPhase.RETURN
    else -> error("Invalid HMM state: $this")
}

private fun ImuData.controllerDeltaUs(previous: ImuData): Long {
    val delta = controllerTimestampUs - previous.controllerTimestampUs
    if (previous.controllerTimestampUs !in 0..0xFFFF_FFFFL || controllerTimestampUs !in 0..0xFFFF_FFFFL) {
        return delta
    }
    val wrapped = delta and 0xFFFF_FFFFL
    return if (wrapped in 1 until 0x8000_0000L) wrapped else -1
}
