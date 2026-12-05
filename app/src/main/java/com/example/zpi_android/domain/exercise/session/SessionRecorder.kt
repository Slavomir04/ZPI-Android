package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.motion.MotionState
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState

/**
 * Receives what a [DeadLiftSession] analyses, for diagnostics: raw data of its modules, decisions of their phase
 * detectors, their motion states and events of the session. Calls come from the analysis, so they must return quickly.
 */
interface SessionRecorder {
    fun onImu(data: ImuData)

    /** [followed] is true for the module whose phases count the repetitions. */
    fun onPhase(deviceId: String, state: PhaseDetectorState, followed: Boolean, receivedAtMs: Long)

    fun onMotion(deviceId: String, state: MotionState, receivedAtMs: Long)

    fun onEvent(event: SessionEvent, atMs: Long, deviceId: String? = null)

    fun onSetFinished(result: DeadLiftSetResult)
}

enum class SessionEvent {
    /** A set started; the time is the start of the set and the module the one leading it. */
    SET_STARTED,

    /** The motion module was levelled and the phase detector calibrated on the latest data. */
    CALIBRATED,

    /** Only the motion module was levelled, after a break in data. */
    MOTION_CALIBRATED,

    /** The motion module was levelled and its velocity zeroed while the barbell rested. */
    REST_CALIBRATED,

    /** The module has sent no data for a while. */
    DATA_MISSING,

    /** Data came back after a break, so the modules of this module start again. */
    DATA_RESUMED,

    /** Repetitions follow the phases of this module from now on. */
    PHASE_SOURCE_CHANGED,
}
