package com.example.zpi_android.domain.module.modules.repcounter.impl

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.repcounter.IRepCounter
import com.example.zpi_android.domain.module.modules.repcounter.RepCounterState
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Threshold heuristic for one sensor moving mainly along gravity, starting at rest.
 * Counts a positive / negative / positive acceleration sequence followed by rest.
 * Linear acceleration is approximated as |acceleration in g| - 1, independently of mounting axes.
 */
class BMI270DeadLiftRepCounter(
    private val thresholds: DeadLiftRepCounterThresholds = DeadLiftRepCounterThresholds(),
) : IRepCounter {
    private enum class Phase {
        WAITING_FOR_REST,
        WAITING_FOR_LIFT,
        WAITING_FOR_NEGATIVE,
        WAITING_FOR_RETURN,
        WAITING_FOR_FINISH,
    }

    private var state = RepCounterState()
    private var phase = Phase.WAITING_FOR_REST
    private var pendingSinceUs: Long? = null
    private var deviceId: String? = null
    private var lastSample: ImuData? = null

    override fun update(data: List<ImuData>): RepCounterState {
        val ordered = data.sortedWith(
            compareBy<ImuData> { it.receptionTimestampUs }.thenBy { it.controllerTimestampUs },
        )
        for (sample in ordered) {
            if (deviceId != null && sample.deviceId != deviceId) continue
            val previous = lastSample
            if (previous != null && (sample.receptionTimestampUs <= previous.receptionTimestampUs ||
                    sample.controllerTimestampUs == previous.controllerTimestampUs)) continue

            val accelerationG = sample.linearAccelerationG()
            if (accelerationG == null) {
                restartDetection()
                if (deviceId != null) lastSample = sample
                continue
            }
            if (previous != null &&
                (sample.receptionTimestampUs - previous.receptionTimestampUs) / 1000 > thresholds.maximumSampleGapMs
            ) {
                restartDetection()
            }
            deviceId = sample.deviceId
            lastSample = sample
            updatePhase(accelerationG, sample.receptionTimestampUs)
        }
        return state
    }

    override fun getState(): RepCounterState = state

    /** Clears the count and discards any unfinished repetition. */
    override fun setZeroRepCounter() {
        reset()
    }

    override fun reset(): RepCounterState {
        state = RepCounterState()
        deviceId = null
        lastSample = null
        restartDetection()
        return state
    }

    private fun updatePhase(accelerationG: Double, timestampUs: Long) {
        val matchesPhase = when (phase) {
            Phase.WAITING_FOR_REST, Phase.WAITING_FOR_FINISH -> abs(accelerationG) <= thresholds.restThresholdG
            Phase.WAITING_FOR_LIFT, Phase.WAITING_FOR_RETURN -> accelerationG >= thresholds.accelerationThresholdG
            Phase.WAITING_FOR_NEGATIVE -> accelerationG <= -thresholds.accelerationThresholdG
        }
        if (!matchesPhase) {
            pendingSinceUs = null
            return
        }
        val requiredDurationMs = when (phase) {
            Phase.WAITING_FOR_REST, Phase.WAITING_FOR_FINISH -> thresholds.restDurationMs
            else -> thresholds.phaseDurationMs
        }
        val sinceUs = pendingSinceUs ?: timestampUs.also { pendingSinceUs = it }
        if ((timestampUs - sinceUs) / 1000 < requiredDurationMs) return

        pendingSinceUs = null
        phase = when (phase) {
            Phase.WAITING_FOR_REST -> Phase.WAITING_FOR_LIFT
            Phase.WAITING_FOR_LIFT -> Phase.WAITING_FOR_NEGATIVE
            Phase.WAITING_FOR_NEGATIVE -> Phase.WAITING_FOR_RETURN
            Phase.WAITING_FOR_RETURN -> Phase.WAITING_FOR_FINISH
            Phase.WAITING_FOR_FINISH -> {
                state = state.copy(count = state.count + 1)
                Phase.WAITING_FOR_LIFT
            }
        }
    }

    private fun restartDetection() {
        phase = Phase.WAITING_FOR_REST
        pendingSinceUs = null
    }
}

private fun ImuData.linearAccelerationG(): Double? {
    if (accelRangeRaw !in 0..3) return null
    if (accelX == Short.MIN_VALUE || accelX == Short.MAX_VALUE ||
        accelY == Short.MIN_VALUE || accelY == Short.MAX_VALUE ||
        accelZ == Short.MIN_VALUE || accelZ == Short.MAX_VALUE) return null
    val scale = (2 shl accelRangeRaw) / 32768.0
    val x = accelX * scale
    val y = accelY * scale
    val z = accelZ * scale
    return sqrt(x * x + y * y + z * z) - 1.0
}
