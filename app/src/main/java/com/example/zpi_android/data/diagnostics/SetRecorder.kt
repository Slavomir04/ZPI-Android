package com.example.zpi_android.data.diagnostics

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.exercise.session.DeadLiftSetResult
import com.example.zpi_android.domain.exercise.session.SessionEvent
import com.example.zpi_android.domain.exercise.session.SessionRecorder
import com.example.zpi_android.domain.module.modules.motion.MotionState
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * A finished recording of a set; [phases] are the decisions of the phase detector the repetitions followed, in the
 * order they arrived. The set times are null when the set did not start or end during the recording.
 */
data class SetRecording(
    val file: File,
    val sizeBytes: Long,
    val phases: List<PhaseDetectorState>,
    val setStartedAtMs: Long?,
    val setEndMs: Long?,
)

/**
 * Writes everything a set analyses to the CSV [file], one row per record in the order of arrival. The first column
 * names the kind of row, and the header, after the lines of [header], lists the columns of every kind. Rows are
 * written on a thread of their own, so recording does not hold up the analysis.
 */
class SetRecorder(private val file: File, header: List<String> = emptyList()) : SessionRecorder {
    private val executor = Executors.newSingleThreadExecutor()
    private val writer = file.bufferedWriter()
    private val phases = mutableListOf<PhaseDetectorState>()
    private var setStartedAtMs: Long? = null
    private var setEndMs: Long? = null
    private var recording: SetRecording? = null

    @Volatile
    private var closed = false

    init {
        record {
            for (line in listOf(TITLE) + header + COLUMNS) {
                writer.write("# $line")
                writer.newLine()
            }
        }
    }

    override fun onImu(data: ImuData) = record {
        with(data) {
            row("imu", receptionTimestampUs, controllerTimestampUs, deviceId, refreshHz, accelRangeRaw, gyroRangeRaw, accelX, accelY, accelZ, gyroX, gyroY, gyroZ)
        }
    }

    override fun onPhase(deviceId: String, state: PhaseDetectorState, followed: Boolean, receivedAtMs: Long) = record {
        if (followed) phases += state
        row("phase", receivedAtMs, deviceId, state.phase, state.timestamp, if (followed) 1 else 0)
    }

    override fun onMotion(deviceId: String, state: MotionState, receivedAtMs: Long) = record {
        row("motion", receivedAtMs, deviceId, state.velY, state.accX, state.accY, state.accZ, state.estimationStatus)
    }

    override fun onEvent(event: SessionEvent, atMs: Long, deviceId: String?) = record {
        if (event == SessionEvent.SET_STARTED) setStartedAtMs = atMs
        row("event", atMs, deviceId, event)
    }

    override fun onSetFinished(result: DeadLiftSetResult) = record {
        setEndMs = result.startedAtMs + result.durationMs
        row("set", result.startedAtMs, result.durationMs, result.hadDataGap)
        for (rep in result.repetitions) {
            row(
                "rep", rep.number, rep.startOffsetMs, rep.endOffsetMs, rep.peakAccelerationMetersPerSecondSquared,
                rep.meanConcentricVelocityMetersPerSecond, rep.peakConcentricVelocityMetersPerSecond,
                rep.meanEccentricVelocityMetersPerSecond, rep.peakEccentricVelocityMetersPerSecond,
                rep.concentricApproximate, rep.eccentricApproximate,
            )
        }
        for (pause in result.bottomPauses) row("pause", pause.startOffsetMs, pause.endOffsetMs)
    }

    /** Writes the remaining rows and closes the file; later calls return the same recording. */
    @Synchronized
    fun close(): SetRecording {
        recording?.let { return it }
        closed = true
        val finished = executor.submit(Callable {
            runCatching { writer.close() }
            SetRecording(file, file.length(), phases.toList(), setStartedAtMs, setEndMs)
        }).get()
        executor.shutdown()
        recording = finished
        return finished
    }

    /** A failed write, e.g. without space on the phone, only makes the file shorter and never stops the training. */
    private fun record(write: () -> Unit) {
        if (!closed) runCatching { executor.execute { runCatching(write) } }
    }

    private fun row(vararg values: Any?) {
        writer.write(values.joinToString(",") { it?.toString().orEmpty() })
        writer.newLine()
    }

    private companion object {
        const val TITLE = "GIMU: nagranie serii do diagnostyki, format 1"
        val COLUMNS = listOf(
            "czasy *_ms: ms od 1970 na zegarze telefonu; reception_us: µs od startu telefonu; controller_us: µs zegara modułu",
            "imu,reception_us,controller_us,device,refresh_hz,accel_range,gyro_range,accel_x,accel_y,accel_z,gyro_x,gyro_y,gyro_z",
            "phase,received_ms,device,phase,phase_start_ms,followed",
            "motion,received_ms,device,velocity_y,acceleration_x,acceleration_y,acceleration_z,status",
            "event,at_ms,device,event",
            "set,started_at_ms,duration_ms,had_data_gap",
            "rep,number,start_offset_ms,end_offset_ms,peak_acceleration,mean_up,peak_up,mean_down,peak_down,up_approximate,down_approximate",
            "pause,start_offset_ms,end_offset_ms",
        )
    }
}
