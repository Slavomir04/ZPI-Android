package com.example.zpi_android.domain.module.modules.repetition.impl

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.motion.MotionStatus
import com.example.zpi_android.domain.module.modules.motion.impl.InertialConfiguration
import com.example.zpi_android.domain.module.modules.motion.impl.InertialTracker
import com.example.zpi_android.domain.module.modules.motion.impl.motionSampleOrder
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import com.example.zpi_android.domain.module.modules.repetition.BottomPause
import com.example.zpi_android.domain.module.modules.repetition.IRepetitionModule
import com.example.zpi_android.domain.module.modules.repetition.Repetition
import com.example.zpi_android.domain.module.modules.repetition.RepetitionState

/**
 * Repetitions, bottom pauses and vertical velocity from a phase detector that may decide with delay.
 *
 * OUTBOUND is the concentric (upward) phase and RETURN the eccentric (downward) one. A repetition is a full
 * cycle from the position the set started in: up then down for a lift starting at the bottom, down then up
 * for one starting at the top. Pauses are counted only at the bottom, between a descent and the next ascent.
 *
 * Velocity is integrated from the vertical acceleration of [InertialTracker]. Phase changes carry the time of
 * the sample at which the phase started, so the module keeps recent samples and applies the zero velocity
 * update retroactively: velocity is 0 at the start and at the end of every movement between two rests, and the
 * remaining drift is removed linearly over that movement. Concentric velocity statistics use only upward
 * velocities, so a phase boundary decided slightly too early or too late does not pull the mean towards zero.
 */
class PhaseRepetitionModule(
    private val detector: IPhaseDetectorModule,
    private val inertialConfiguration: InertialConfiguration = InertialConfiguration(
        maximumPositionUncertaintyMeters = Double.MAX_VALUE,
    ),
    private val displayDelayMs: Long = DEFAULT_DISPLAY_DELAY_MS,
) : IRepetitionModule {

    private class Sample(val timeUs: Long, val acceleration: Double, val reliable: Boolean)

    private class Segment(val phase: MovementPhase, val startUs: Long, var endUs: Long = startUs)

    private class RepetitionDraft(val startUs: Long, var endUs: Long) {
        val concentric = mutableListOf<Segment>()
        var meanVelocity: Double? = null
        var peakVelocity: Double? = null
    }

    private class Velocities(val timesUs: LongArray, val values: DoubleArray)

    private var tracker = InertialTracker(inertialConfiguration)
    private var deviceId: String? = null
    private var previousSample: ImuData? = null
    private var timeUs: Long? = null
    private val samples = ArrayDeque<Sample>()
    private val recentRawSamples = ArrayDeque<Pair<Long, ImuData>>()

    private var detectedState: PhaseDetectorState = detector.getState()
    private var lastEventUs = Long.MIN_VALUE
    private var openSegment: Segment? = null
    private var runStartUs: Long? = null
    private val runSegments = mutableListOf<Segment>()
    private var restStartUs: Long? = null
    private var lastMovementPhase: MovementPhase? = null
    private var lastRun: Velocities? = null

    private var awayPhase: MovementPhase? = null
    private var currentRepetition: RepetitionDraft? = null
    private var returning = false
    private val repetitions = mutableListOf<RepetitionDraft>()
    private val pauses = mutableListOf<BottomPause>()

    private var state = RepetitionState()

    override fun onStart() = detector.onStart()

    override fun onClose() = detector.onClose()

    override fun update(data: List<ImuData>): RepetitionState {
        for (sample in data.sortedWith(motionSampleOrder)) {
            if (deviceId != null && sample.deviceId != deviceId) continue
            val sampleTimeUs = advanceClock(sample) ?: continue
            deviceId = sample.deviceId
            recentRawSamples.addLast(sampleTimeUs to sample)
            while (recentRawSamples.first().first < sampleTimeUs - CALIBRATION_REPLAY_MS * 1_000) recentRawSamples.removeFirst()
            tracker.update(sample)
            samples.addLast(Sample(sampleTimeUs, tracker.verticalAcceleration, tracker.status.isReliable()))
            val detected = detector.update(listOf(sample))
            if (detected.phase != detectedState.phase || detected.timestamp != detectedState.timestamp) {
                detectedState = detected
                val eventUs = (detected.timestamp * 1_000).coerceIn(minOf(lastEventUs, sampleTimeUs), sampleTimeUs)
                lastEventUs = eventUs
                onPhase(detected.phase, eventUs)
            }
            trimSamples(sampleTimeUs)
        }
        timeUs?.let { state = snapshot(it) }
        return state
    }

    override fun getState(): RepetitionState = state

    override fun calibrate() {
        detector.calibrate()
        // The barbell is already still, so the new tracker can calibrate on the samples it just missed.
        tracker = InertialTracker(inertialConfiguration).apply { recentRawSamples.forEach { update(it.second) } }
        samples.clear()
        clearSet()
        state = RepetitionState()
    }

    override fun finish(): RepetitionState {
        val nowUs = timeUs ?: return state
        if (openSegment != null) onPhase(MovementPhase.REST, maxOf(nowUs, lastEventUs))
        state = snapshot(nowUs)
        return state
    }

    override fun reset(): RepetitionState {
        detector.reset()
        tracker = InertialTracker(inertialConfiguration)
        recentRawSamples.clear()
        deviceId = null
        previousSample = null
        timeUs = null
        samples.clear()
        clearSet()
        state = RepetitionState()
        return state
    }

    private fun clearSet() {
        detectedState = detector.getState()
        lastEventUs = Long.MIN_VALUE
        openSegment = null
        runStartUs = null
        runSegments.clear()
        restStartUs = null
        lastMovementPhase = null
        lastRun = null
        awayPhase = null
        currentRepetition = null
        returning = false
        repetitions.clear()
        pauses.clear()
    }

    private fun onPhase(phase: MovementPhase, eventUs: Long) {
        openSegment?.let { segment ->
            segment.endUs = eventUs
            onSegmentClosed(segment)
        }
        openSegment = null
        if (phase == MovementPhase.OUTBOUND || phase == MovementPhase.RETURN) {
            val pauseStartUs = restStartUs
            if (phase == MovementPhase.OUTBOUND && lastMovementPhase == MovementPhase.RETURN && pauseStartUs != null) {
                pauses += BottomPause(pauseStartUs / 1_000, eventUs / 1_000)
            }
            restStartUs = null
            if (runStartUs == null) runStartUs = eventUs
            val segment = Segment(phase, eventUs)
            runSegments += segment
            openSegment = segment
        } else {
            runStartUs?.let { closeRun(it, eventUs) }
            runStartUs = null
            runSegments.clear()
            restStartUs = eventUs
        }
    }

    private fun onSegmentClosed(segment: Segment) {
        lastMovementPhase = segment.phase
        val away = awayPhase ?: segment.phase.also { awayPhase = it }
        val draft = currentRepetition
        if (segment.phase == away) {
            if (draft == null || returning) {
                currentRepetition = RepetitionDraft(segment.startUs, segment.endUs)
                returning = false
            } else {
                draft.endUs = segment.endUs
            }
        } else if (draft != null) {
            draft.endUs = segment.endUs
            if (!returning) {
                returning = true
                repetitions += draft
            }
        }
        if (segment.phase == MovementPhase.OUTBOUND) currentRepetition?.concentric?.add(segment)
    }

    private fun closeRun(startUs: Long, endUs: Long) {
        val velocities = correctedVelocities(startUs, endUs) ?: return
        lastRun = velocities
        val drafts = (repetitions + listOfNotNull(currentRepetition)).distinct()
        for (draft in drafts) {
            val inRun = draft.concentric.filter { it.startUs >= startUs && it.endUs <= endUs }
            if (inRun.isEmpty()) continue
            val values = velocities.timesUs.indices
                .filter { index -> inRun.any { velocities.timesUs[index] in it.startUs..it.endUs } }
                .map { velocities.values[it] }
                .filter { it > 0.0 }
            if (values.isEmpty()) continue
            draft.meanVelocity = values.average()
            draft.peakVelocity = values.max()
        }
    }

    private fun correctedVelocities(startUs: Long, endUs: Long): Velocities? {
        val run = samples.filter { it.timeUs in startUs..endUs }
        if (run.size < 2 || run.any { !it.reliable }) return null
        if (run.first().timeUs - startUs > MAX_GAP_US || endUs - run.last().timeUs > MAX_GAP_US) return null
        val times = LongArray(run.size) { run[it].timeUs }
        val velocity = integrate(run)
        val drift = velocity.last()
        val span = (times.last() - times.first()).toDouble()
        val corrected = DoubleArray(run.size) { index ->
            velocity[index] - drift * (times[index] - times.first()) / span
        }
        return Velocities(times, corrected)
    }

    private fun integrate(run: List<Sample>): DoubleArray {
        val velocity = DoubleArray(run.size)
        for (index in 1 until run.size) {
            val elapsedSeconds = (run[index].timeUs - run[index - 1].timeUs) / 1_000_000.0
            velocity[index] = velocity[index - 1] +
                (run[index - 1].acceleration + run[index].acceleration) * 0.5 * elapsedSeconds
        }
        return velocity
    }

    private fun snapshot(nowUs: Long): RepetitionState {
        val atUs = nowUs - displayDelayMs * 1_000
        return RepetitionState(
            repetitions = repetitions.mapIndexed { index, draft ->
                Repetition(
                    number = index + 1,
                    startMs = draft.startUs / 1_000,
                    endMs = draft.endUs / 1_000,
                    meanConcentricVelocityMetersPerSecond = draft.meanVelocity,
                    peakConcentricVelocityMetersPerSecond = draft.peakVelocity,
                )
            },
            bottomPauses = pauses.toList(),
            velocityMetersPerSecond = velocityAt(atUs),
            velocityAtMs = atUs / 1_000,
        )
    }

    private fun velocityAt(atUs: Long): Double {
        val startUs = runStartUs
        if (startUs != null && atUs >= startUs) {
            val run = samples.filter { it.timeUs in startUs..atUs }
            return if (run.size < 2) 0.0 else integrate(run).last()
        }
        val closed = lastRun ?: return 0.0
        if (atUs < closed.timesUs.first() || atUs > closed.timesUs.last()) return 0.0
        val index = closed.timesUs.indexOfLast { it <= atUs }
        return closed.values[index]
    }

    private fun trimSamples(nowUs: Long) {
        val oldestNeeded = minOf(runStartUs ?: Long.MAX_VALUE, nowUs - (displayDelayMs + KEEP_EXTRA_MS) * 1_000)
        val limit = nowUs - MAX_RUN_MS * 1_000
        while (samples.isNotEmpty() && samples.first().timeUs < maxOf(oldestNeeded, limit)) samples.removeFirst()
    }

    private fun advanceClock(sample: ImuData): Long? {
        val previous = previousSample
        val current = timeUs
        val next = if (previous == null || current == null) {
            sample.controllerTimestampUs
        } else {
            val delta = controllerDeltaUs(previous, sample)
            if (delta <= 0) return null
            current + delta
        }
        previousSample = sample
        timeUs = next
        return next
    }

    private fun controllerDeltaUs(previous: ImuData, current: ImuData): Long {
        val delta = current.controllerTimestampUs - previous.controllerTimestampUs
        if (previous.controllerTimestampUs !in 0..0xFFFF_FFFFL || current.controllerTimestampUs !in 0..0xFFFF_FFFFL) {
            return delta
        }
        val wrapped = delta and 0xFFFF_FFFFL
        return if (wrapped in 1 until 0x8000_0000L) wrapped else -1
    }

    private fun MotionStatus.isReliable(): Boolean = this == MotionStatus.TRACKING || this == MotionStatus.STATIONARY

    companion object {
        /** HMM detector lag at 10 Hz: 7 samples. */
        const val DEFAULT_DISPLAY_DELAY_MS = 700L
        private const val KEEP_EXTRA_MS = 1_000L
        private const val MAX_RUN_MS = 20_000L
        private const val MAX_GAP_US = 500_000L
        private const val CALIBRATION_REPLAY_MS = 1_000L

        fun create(detector: IPhaseDetectorModule): PhaseRepetitionModule = PhaseRepetitionModule(detector)
    }
}
