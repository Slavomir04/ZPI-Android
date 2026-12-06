package com.example.zpi_android.ui.exercise.training

import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingUiStateTest {
    private val symmetryPlan = TrainingPlan(sets = listOf(SetStep(reps = 5)), settings = TrackingSettingsStep(symmetryTracking = true))
    private val ready = TrainingUiState(stage = TrainingStage.READY, plan = symmetryPlan)

    @Test
    fun measuresSymmetryWithOneModule() {
        val state = ready.copy(connectedDeviceIds = listOf(LEFT))

        assertEquals(listOf(LEFT), state.modulesForNextSet)
        assertTrue(state.canStartSet)
    }

    @Test
    fun usesBothConnectedModulesSoTheSecondCanTakeOver() {
        val state = ready.copy(connectedDeviceIds = listOf(RIGHT, LEFT))

        assertEquals(listOf(RIGHT, LEFT), state.modulesForNextSet)
        assertTrue(state.canStartSet)
    }

    @Test
    fun keepsTheModulesOfTheSessionFirstAlsoWithoutSymmetry() {
        val state = TrainingUiState(stage = TrainingStage.READY, plan = TrainingPlan(sets = listOf(SetStep())))
            .copy(connectedDeviceIds = listOf(LEFT, RIGHT), sessionDeviceIds = listOf(RIGHT))

        assertEquals(listOf(RIGHT, LEFT), state.modulesForNextSet)
    }

    @Test
    fun listsModulesOfTheSetThatDisconnected() {
        val inSet = ready.copy(stage = TrainingStage.IN_SET, connectedDeviceIds = listOf(LEFT), sessionDeviceIds = listOf(LEFT, RIGHT))

        assertEquals(listOf(RIGHT), inSet.disconnectedSessionDeviceIds)
        assertTrue(inSet.isModuleDisconnected)
    }

    private companion object {
        const val LEFT = "D4:8A:FC:12:3F:A1"
        const val RIGHT = "D4:8A:FC:12:72:0C"
    }
}
