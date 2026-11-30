package com.example.zpi_android.data.diagnostics

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.exercise.session.BottomPause
import com.example.zpi_android.domain.exercise.session.DeadLiftSetResult
import com.example.zpi_android.domain.exercise.session.Repetition
import com.example.zpi_android.domain.exercise.session.SessionEvent
import com.example.zpi_android.domain.module.modules.motion.MotionState
import com.example.zpi_android.domain.module.modules.motion.MotionStatus
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SetRecorderTest {

    @Test
    fun writesEveryRecordAsARowAndKeepsThePhasesTheSetFollowed() {
        val file = File.createTempFile("seria", ".csv").apply { deleteOnExit() }
        val recorder = SetRecorder(file, header = listOf("seria 1"))
        recorder.onEvent(SessionEvent.CALIBRATED, 9_990, "A")
        recorder.onEvent(SessionEvent.SET_STARTED, 10_000)
        recorder.onImu(imu())
        recorder.onPhase("A", PhaseDetectorState(MovementPhase.OUTBOUND, 11_000), followed = true, receivedAtMs = 11_700)
        recorder.onPhase("B", PhaseDetectorState(MovementPhase.REST, 11_100), followed = false, receivedAtMs = 11_800)
        recorder.onMotion("A", MotionState(velY = 0.5, accY = 1.25, estimationStatus = MotionStatus.TRACKING), 11_016)
        recorder.onSetFinished(
            DeadLiftSetResult(
                startedAtMs = 10_000,
                durationMs = 5_000,
                repetitions = listOf(Repetition(1, 1_000, 3_200, 0.6, 0.9, 3.5, concentricApproximate = true)),
                bottomPauses = listOf(BottomPause(3_200, 4_000)),
                hadDataGap = false,
                velocity = null,
                acceleration = null,
            ),
        )

        val recording = recorder.close()
        val lines = file.readLines()
        assertEquals("# GIMU: nagranie serii do diagnostyki, format 1", lines[0])
        assertEquals("# seria 1", lines[1])
        assertEquals(
            listOf(
                "event,9990,A,CALIBRATED",
                "event,10000,,SET_STARTED",
                "imu,7000000,5000000,A,200,3,4,1,2,8192,-1,0,5",
                "phase,11700,A,OUTBOUND,11000,1",
                "phase,11800,B,REST,11100,0",
                "motion,11016,A,0.5,0.0,1.25,0.0,TRACKING",
                "set,10000,5000,false",
                "rep,1,1000,3200,3.5,0.6,0.9,,,true,false",
                "pause,3200,4000",
            ),
            lines.filterNot { it.startsWith("#") },
        )
        assertEquals(listOf(PhaseDetectorState(MovementPhase.OUTBOUND, 11_000)), recording.phases)
        assertEquals(10_000L, recording.setStartedAtMs)
        assertEquals(15_000L, recording.setEndMs)
        assertEquals(file.length(), recording.sizeBytes)
    }

    @Test
    fun recordsNothingOnceClosed() {
        val file = File.createTempFile("seria", ".csv").apply { deleteOnExit() }
        val recorder = SetRecorder(file)
        val recording = recorder.close()
        val lines = file.readLines()

        recorder.onImu(imu())
        recorder.onEvent(SessionEvent.DATA_MISSING, 1_000, "A")

        assertSame(recording, recorder.close())
        assertEquals(lines, file.readLines())
        assertEquals(null, recording.setStartedAtMs)
    }

    private fun imu() = ImuData(
        deviceId = "A",
        controllerTimestampUs = 5_000_000,
        receptionTimestampUs = 7_000_000,
        refreshHz = 200,
        accelRangeRaw = 3,
        gyroRangeRaw = 4,
        accelX = 1,
        accelY = 2,
        accelZ = 8_192,
        gyroX = -1,
        gyroY = 0,
        gyroZ = 5,
    )
}
