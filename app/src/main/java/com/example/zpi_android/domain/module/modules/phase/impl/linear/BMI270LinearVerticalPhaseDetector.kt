package com.example.zpi_android.domain.module.modules.phase.impl.linear

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Threshold-based phase detector assuming linear motion along gravity.
 * Uses |acceleration in g| relative to the calibrated reference (initially 1 g).
 * OUTBOUND/RETURN label positive/negative acceleration,
 * including braking. These labels do not independently estimate velocity direction.
 */
class BMI270LinearVerticalPhaseDetector(
    private val thresholds: Thresholds = Thresholds(),
) : IPhaseDetectorModule {
    data class Thresholds(
        val outboundAccelerationG: Double = 0.1,
        val returnAccelerationG: Double = 0.1,
        val restAccelerationG: Double = 0.1,
        val outboundDurationMs: Long = 20,
        val restDurationMs: Long = 150,
        val returnDurationMs: Long = 150,
    ) {
        init {
            require(outboundAccelerationG.isFinite() && outboundAccelerationG > 0.0)
            require(returnAccelerationG.isFinite() && returnAccelerationG > 0.0)
            require(restAccelerationG.isFinite() && restAccelerationG >= 0.0)
            require(restAccelerationG <= minOf(outboundAccelerationG, returnAccelerationG))
            require(outboundDurationMs >= 0 && returnDurationMs >= 0 && restDurationMs >= 0)
        }
    }

    private var state = PhaseDetectorState()
    private var referenceAccelerationG = 1.0
    private var calibrationDeviceIds = emptySet<String>()
    private val lastSamples = mutableMapOf<String, ImuData>()
    private var lastTimestampUs = Long.MIN_VALUE
    private var pendingPhase = MovementPhase.UNKNOWN
    private var pendingSinceUs: Long? = null

    override fun update(data: List<ImuData>): PhaseDetectorState {
        val ordered = data.sortedWith(
            compareBy<ImuData> { it.receptionTimestampUs }.thenBy { it.controllerTimestampUs },
        )
        for (sample in ordered) {
            if (sample.receptionTimestampUs < lastTimestampUs) continue
            val previous = lastSamples[sample.deviceId]
            if (previous != null && (sample.receptionTimestampUs <= previous.receptionTimestampUs ||
                    sample.controllerTimestampUs == previous.controllerTimestampUs)) continue
            val acceleration = sample.accelerationInG() ?: continue
            lastSamples[sample.deviceId] = sample
            lastTimestampUs = sample.receptionTimestampUs

            val linearAcceleration = acceleration - referenceAccelerationG
            val phase = when {
                abs(linearAcceleration) <= thresholds.restAccelerationG -> MovementPhase.REST
                linearAcceleration > thresholds.outboundAccelerationG -> MovementPhase.OUTBOUND
                linearAcceleration < -thresholds.returnAccelerationG -> MovementPhase.RETURN
                else -> state.phase
            }
            updatePhase(phase, sample.receptionTimestampUs)
        }
        return state
    }

    override fun getState(): PhaseDetectorState = state

    override fun calibrate(samples: List<ImuData>) {
        val firstSample = samples.firstOrNull() ?: return
        val knownDevices = (lastSamples.keys + calibrationDeviceIds).ifEmpty { setOf(firstSample.deviceId) }
        require(samples.all { it.deviceId in knownDevices }) {
            "Calibration samples must come from devices used by this detector"
        }

        var sum = 0.0
        var count = 0
        val calibratedDevices = mutableSetOf<String>()
        for (sample in samples) {
            val acceleration = sample.accelerationInG() ?: continue
            sum += acceleration
            count++
            calibratedDevices += sample.deviceId
        }
        if (count == 0 || sum == 0.0) return

        referenceAccelerationG = sum / count
        calibrationDeviceIds = calibratedDevices
        pendingPhase = MovementPhase.REST
        pendingSinceUs = null
        state = PhaseDetectorState(MovementPhase.REST)
    }

    override fun reset(): PhaseDetectorState {
        lastSamples.clear()
        lastTimestampUs = Long.MIN_VALUE
        pendingPhase = MovementPhase.UNKNOWN
        pendingSinceUs = null
        state = PhaseDetectorState()
        return state
    }

    private fun updatePhase(phase: MovementPhase, timestampUs: Long) {
        if (phase == state.phase) {
            pendingSinceUs = null
            return
        }
        if (phase != pendingPhase || pendingSinceUs == null) {
            pendingPhase = phase
            pendingSinceUs = timestampUs
        }
        val durationMs = when (phase) {
            MovementPhase.OUTBOUND -> thresholds.outboundDurationMs
            MovementPhase.RETURN -> thresholds.returnDurationMs
            MovementPhase.REST -> thresholds.restDurationMs
            MovementPhase.UNKNOWN -> return
        }
        if ((timestampUs - requireNotNull(pendingSinceUs)) / 1000 >= durationMs) {
            state = PhaseDetectorState(phase = phase)
            pendingSinceUs = null
        }
    }

    companion object {
        fun create(thresholds: Thresholds = Thresholds()): BMI270LinearVerticalPhaseDetector =
            BMI270LinearVerticalPhaseDetector(thresholds)
    }
}

private fun ImuData.accelerationInG(): Double? {
    if (accelRangeRaw !in 0..3) return null
    val scale = (2 shl accelRangeRaw) / 32768.0
    val x = accelX * scale
    val y = accelY * scale
    val z = accelZ * scale
    return sqrt(x * x + y * y + z * z)
}
