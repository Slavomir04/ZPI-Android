package com.example.zpi_android.domain.module.modules.phase.impl

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorThresholds
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Threshold-based phase detector assuming linear motion along gravity.
 * Uses |acceleration in g| - 1; OUTBOUND/RETURN label positive/negative acceleration,
 * including braking. These labels do not independently estimate velocity direction.
 */
class BMI270LinearVerticalPhaseDetector(
    override val thresholds: PhaseDetectorThresholds = PhaseDetectorThresholds(),
) : PhaseDetectorModule {
    private var state = PhaseDetectorState()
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

            val linearAcceleration = acceleration - 1.0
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
}

private fun ImuData.accelerationInG(): Double? {
    if (accelRangeRaw !in 0..3) return null
    val scale = (2 shl accelRangeRaw) / 32768.0
    val x = accelX * scale
    val y = accelY * scale
    val z = accelZ * scale
    return sqrt(x * x + y * y + z * z)
}
