package com.example.zpi_android.domain.module.modules.phase.impl.hmm

import android.content.res.AssetManager
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import java.util.ArrayDeque

class BMI270HmmPhaseDetector internal constructor(
    private val classifierFactory: () -> PhaseClassifier,
    calibrationOffsets: DoubleArray,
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
    private val pendingTimestamps = ArrayDeque<Long>()
    private var finished = false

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
        val ordered = data.sortedWith(
            compareBy<ImuData> { it.receptionTimestampUs }.thenBy { it.controllerTimestampUs },
        )
        for (sample in ordered) {
            if (deviceId != null && sample.deviceId != deviceId) continue
            if (sample.accelRangeRaw != config.accelRangeRaw || sample.gyroRangeRaw != config.gyroRangeRaw) continue
            val previous = lastSample
            if (previous != null && sample.receptionTimestampUs < previous.receptionTimestampUs) continue
            val deltaUs = if (previous == null) 0L else sample.controllerDeltaUs(previous)
            if (sample.controllerTimestampUs < 0 || (previous != null && deltaUs <= 0)) continue
            val currentTimestamp = timestampUs?.plus(deltaUs) ?: sample.controllerTimestampUs
            val prepared = checkNotNull(preprocessor).update(sample, currentTimestamp)
            val probabilities = classifier.predict(checkNotNull(features).push(prepared))
            val decoder = checkNotNull(decoder)
            val label = decoder.push(probabilities)
            pendingTimestamps.addLast(currentTimestamp)
            realtimeState = updateState(realtimeState, decoder.filtered().toMovementPhase(), currentTimestamp)
            if (label != null) {
                val phase = label.toMovementPhase()
                val sampleTimestamp = pendingTimestamps.removeFirst()
                state = updateState(state, phase, sampleTimestamp)
                latestPrediction = Prediction(phase, sampleTimestamp, currentTimestamp)
            }
            deviceId = sample.deviceId
            lastSample = sample
            timestampUs = currentTimestamp
        }
        return state
    }

    override fun getState(): PhaseDetectorState = state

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

    private fun updateState(previous: PhaseDetectorState, phase: MovementPhase, sampleTimestampUs: Long): PhaseDetectorState =
        if (previous.phase == phase) previous else PhaseDetectorState(phase, sampleTimestampUs / 1_000)

    companion object {
        const val MODEL_ASSET = "deadlift_histgb_hmm.onnx"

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
