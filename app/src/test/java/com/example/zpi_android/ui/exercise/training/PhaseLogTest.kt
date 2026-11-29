package com.example.zpi_android.ui.exercise.training

import com.example.zpi_android.domain.module.modules.phase.MovementPhase.OUTBOUND
import com.example.zpi_android.domain.module.modules.phase.MovementPhase.REST
import com.example.zpi_android.domain.module.modules.phase.MovementPhase.RETURN
import com.example.zpi_android.domain.module.modules.phase.MovementPhase.UNKNOWN
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import org.junit.Assert.assertEquals
import org.junit.Test

class PhaseLogTest {

    @Test
    fun listsThePhasesAsTheSetReceivedThemAndMarksVeryShortMovements() {
        val states = listOf(
            PhaseDetectorState(REST, 9_000),
            PhaseDetectorState(UNKNOWN, 10_200),
            PhaseDetectorState(OUTBOUND, 11_000),
            PhaseDetectorState(OUTBOUND, 11_050),
            PhaseDetectorState(REST, 12_000),
            PhaseDetectorState(RETURN, 12_500),
            PhaseDetectorState(REST, 13_500),
            PhaseDetectorState(RETURN, 16_200),
            PhaseDetectorState(REST, 16_400),
            PhaseDetectorState(OUTBOUND, 16_300),
        )

        val spans = phaseSpans(states, setStartedAtMs = 10_000, setEndMs = 17_000)

        assertEquals(
            listOf(
                PhaseSpan(REST, 0, 1_000),
                PhaseSpan(OUTBOUND, 1_000, 1_000),
                PhaseSpan(REST, 2_000, 500),
                PhaseSpan(RETURN, 2_500, 1_000),
                PhaseSpan(REST, 3_500, 2_700),
                PhaseSpan(RETURN, 6_200, 200),
                PhaseSpan(OUTBOUND, 6_400, 600),
            ),
            spans,
        )
        assertEquals(listOf(PhaseSpan(RETURN, 6_200, 200)), spans.filter { it.isSuspicious })
    }

    @Test
    fun keepsOnlyThePartWithinTheSet() {
        val states = listOf(PhaseDetectorState(OUTBOUND, 9_500), PhaseDetectorState(REST, 10_400), PhaseDetectorState(RETURN, 12_000))

        assertEquals(
            listOf(PhaseSpan(OUTBOUND, 0, 400), PhaseSpan(REST, 400, 1_100)),
            phaseSpans(states, setStartedAtMs = 10_000, setEndMs = 11_500),
        )
    }
}
