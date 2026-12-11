package com.example.zpi_android.ui.exercise.training

import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingUiStateTest {
    private val symmetryPlan = TrainingPlan(sets = listOf(SetStep(reps = 5)), settings = TrackingSettingsStep(symmetryTracking = true))
    private val ready = TrainingUiState(stage = TrainingStage.READY, plan = symmetryPlan)

    @Test
    fun usesTwoModulesForSymmetryWithSidesByAddress() {
        val state = ready.copy(connectedDeviceIds = listOf(RIGHT, LEFT)).withSidesForNextSet()

        assertEquals(2, state.modulesForNextSet.size)
        assertEquals(LEFT, state.sidesForNextSet!!.leftDeviceId)
        assertTrue(!state.isSymmetryUnavailable)
    }

    @Test
    fun keepsSwappedSidesWhileOneModuleIsAway() {
        val swapped = ready.copy(connectedDeviceIds = listOf(LEFT, RIGHT)).withSidesForNextSet().let { it.copy(sides = it.sides!!.swapped()) }

        val oneModule = swapped.copy(connectedDeviceIds = listOf(LEFT)).withSidesForNextSet()
        assertTrue(oneModule.isSymmetryUnavailable)
        assertNull(oneModule.sidesForNextSet)

        val back = oneModule.copy(connectedDeviceIds = listOf(LEFT, RIGHT)).withSidesForNextSet()
        assertEquals(RIGHT, back.sidesForNextSet!!.leftDeviceId)
    }

    @Test
    fun keepsTheSidesOfTheSetInProgress() {
        val inSet = ready.copy(connectedDeviceIds = listOf(LEFT, RIGHT)).withSidesForNextSet()
            .copy(stage = TrainingStage.IN_SET, sessionDeviceIds = listOf(LEFT, RIGHT))

        val afterDisconnect = inSet.copy(connectedDeviceIds = listOf(LEFT)).withSidesForNextSet()
        assertEquals(inSet.sides, afterDisconnect.setSides)
        assertEquals(listOf(RIGHT), afterDisconnect.disconnectedSessionDeviceIds)
    }

    @Test
    fun measuresWithoutSymmetryWhenTheTemplateDoesNotNeedIt() {
        val state = TrainingUiState(stage = TrainingStage.READY, plan = TrainingPlan(sets = listOf(SetStep())))
            .copy(connectedDeviceIds = listOf(LEFT, RIGHT), sessionDeviceIds = listOf(RIGHT))
            .withSidesForNextSet()

        assertEquals(listOf(RIGHT), state.modulesForNextSet)
        assertNull(state.sidesForNextSet)
        assertNull(state.setSides)
        assertTrue(!state.isSymmetryUnavailable)
    }

    private companion object {
        const val LEFT = "D4:8A:FC:12:3F:A1"
        const val RIGHT = "D4:8A:FC:12:72:0C"
    }
}
