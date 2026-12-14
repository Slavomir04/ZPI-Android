package com.example.zpi_android.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import com.example.zpi_android.domain.exercise.*
import com.example.zpi_android.domain.exercise.session.*
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.ui.exercise.training.*
import com.example.zpi_android.ui.exercise.mounting.*
import org.junit.Assert.*
import org.junit.Test

class TrainingScreenTest : ScreenTest() {
    private val plan = ScreenFixtures.template.trainingPlan()
    private val repetition = Repetition(1, 0, 1000, 0.6, 0.9, 4.0, 0.4, 0.7, RepetitionSymmetry(90, BodySide.LEFT))
    private val set = DeadLiftSetResult(ScreenFixtures.time, 20_000, listOf(repetition), listOf(BottomPause(1000, 5000)), true, null, null)

    @Test fun readyStateRequiresModuleAndOffersSideAssignment() {
        val state = mutableStateOf(TrainingUiState(stage = TrainingStage.READY, templateName = "Martwy ciąg", plan = plan))
        val calls = mutableListOf<String>()
        content { TrainingScreen(state.value, TrainingActions(onOpenDevices = { calls += "devices" },
            onOpenMountingGuide = { calls += "guide" }, onStartSet = { calls += "start" }, onSwapSides = { calls += "swap" })) }
        reveal("Rozpocznij serię 1").assertIsNotEnabled()
        click("Urządzenia")
        click("Instrukcja montażu")
        compose.runOnIdle { state.value = state.value.copy(connectedDeviceIds = listOf("a")) }
        reveal("Połączony 1 z 2 modułów").assertIsDisplayed()
        click("Rozpocznij serię 1")
        compose.runOnIdle { state.value = state.value.copy(connectedDeviceIds = listOf("a", "b"), sides = SideAssignment("a", "b", SideAssignment.Method.SIMULATED_BUTTON)) }
        click("Zamień strony")
        text("Lewa strona").assertExists()
        text("Prawa strona").assertExists()
        compose.runOnIdle { assertEquals(listOf("devices", "guide", "start", "swap"), calls) }
    }

    @Test fun preparationUnavailableAndSavingStates() {
        val state = mutableStateOf(TrainingUiState())
        var backs = 0
        var cancels = 0
        content { TrainingScreen(state.value, TrainingActions(onBack = { backs++ }, onCancelPreparation = { cancels++ })) }
        text("Wczytywanie…").assertExists()
        compose.runOnIdle { state.value = state.value.copy(stage = TrainingStage.UNAVAILABLE, unavailableReason = "Szablon usunięty") }
        text("Szablon usunięty").assertExists()
        click("Wróć")
        compose.runOnIdle { state.value = state.value.copy(stage = TrainingStage.COUNTDOWN, countdownSeconds = 3, plan = plan) }
        text("3").assertExists()
        click("Anuluj")
        compose.runOnIdle { state.value = state.value.copy(stage = TrainingStage.CALIBRATING, countdownSeconds = null) }
        text("Kalibracja – nie ruszaj sztangą").assertExists()
        click("←")
        compose.runOnIdle { state.value = state.value.copy(stage = TrainingStage.FINISHING_SET) }
        text("Kończę serię – czekam na ostatnie fazy ruchu…").assertExists()
        compose.runOnIdle { state.value = state.value.copy(stage = TrainingStage.SAVING) }
        text("Zapisuję trening…").assertExists()
        compose.runOnIdle { assertEquals(1, backs); assertEquals(2, cancels) }
    }

    @Test fun liveValuesPauseSymmetryAndDiscardConfirmation() {
        val now = System.currentTimeMillis()
        val state = mutableStateOf(TrainingUiState(stage = TrainingStage.IN_SET, plan = plan,
            connectedDeviceIds = listOf("a", "b"), sessionDeviceIds = listOf("a", "b"),
            sides = SideAssignment("a", "b", SideAssignment.Method.SIMULATED_BUTTON),
            live = DeadLiftSessionState(setStartedAtMs = now - 10_000, phase = MovementPhase.OUTBOUND,
                repetitions = listOf(repetition), velocityMetersPerSecond = 0.6, isMotionReliable = true,
                bottomPauses = listOf(BottomPause(1000, 4000)), currentBottomPauseStartOffsetMs = 1000)))
        var finished = 0
        var discarded = 0
        content { TrainingScreen(state.value, TrainingActions(onFinishSet = { finished++ }, onDiscardSet = { discarded++ })) }
        text("1 / 5").assertExists()
        reveal("Prędkość sztangi").assertIsDisplayed()
        reveal("Symetria ostatniego powtórzenia").assertIsDisplayed()
        reveal("Zakończone pauzy: 1").assertIsDisplayed()
        click("Zakończ serię")
        click("←")
        text("Seria trwa").assertIsDisplayed()
        click("Wróć do serii")
        compose.runOnIdle { assertEquals(0, discarded) }
        click("←")
        compose.onNode(hasText("Odrzuć serię") and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle {
            assertEquals(1, discarded); assertEquals(1, finished)
            state.value = state.value.copy(live = state.value.live.copy(phase = MovementPhase.RETURN, velocityMetersPerSecond = -0.5))
        }
        reveal("↓ w dół").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(live = state.value.live.copy(phase = MovementPhase.REST, velocityMetersPerSecond = 0.0, isMotionReliable = false)) }
        reveal("postój").assertIsDisplayed()
    }

    @Test fun lostConnectionOffersRetrySaveAndDiscard() {
        val state = mutableStateOf(TrainingUiState(stage = TrainingStage.IN_SET, plan = plan,
            sessionDeviceIds = listOf("a", "b"), live = DeadLiftSessionState(setStartedAtMs = System.currentTimeMillis() - 20_000,
                dataMissingSinceMs = System.currentTimeMillis() - 10_000)))
        val calls = mutableListOf<String>()
        content { TrainingScreen(state.value, TrainingActions(onReconnect = { calls += "retry" },
            onFinishSet = { calls += "save" }, onDiscardSet = { calls += "discard" })) }
        text("Połączenie z modułami zostało zerwane").assertExists()
        click("Połącz ponownie")
        click("Zakończ serię i zapisz dotychczasowe dane")
        click("Odrzuć serię")
        compose.runOnIdle { assertEquals(listOf("retry", "save", "discard"), calls)
            state.value = state.value.copy(connectedDeviceIds = listOf("a", "b")) }
        text("Czekam na dane. Gdy wrócą, seria będzie trwała dalej.").assertExists()
    }

    @Test fun savedSetContinueFinishAndExitConfirmation() {
        val state = mutableStateOf(TrainingUiState(stage = TrainingStage.SET_SUMMARY, templateName = "Martwy ciąg", plan = plan,
            nextSetNumber = 2, recordedSets = listOf(ScreenFixtures.result.sets[0]), lastRecord = ScreenFixtures.result.sets[0], lastSet = set,
            message = "Seria zapisana"))
        val calls = mutableListOf<String>()
        content { TrainingScreen(state.value, TrainingActions(onContinue = { calls += "continue" },
            onFinishTraining = { calls += "finish" }, onDismissMessage = { calls += "dismiss" })) }
        text("Seria 1 zapisana").assertExists()
        click("OK")
        click("Następna seria (2 z 2)")
        click("Zakończ trening")
        click("←")
        click("Zostań")
        click("←")
        compose.onNode(hasText("Zakończ trening") and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle { assertEquals(listOf("dismiss", "continue", "finish", "finish"), calls)
            state.value = state.value.copy(stage = TrainingStage.READY, nextSetNumber = 3, connectedDeviceIds = listOf("a")) }
        reveal("Ostatnia seria").assertIsDisplayed()
        reveal("Rozpocznij serię 3").assertIsEnabled()
    }

    @Test fun mountingGuideShowsBothConfigurationsAndReturns() {
        var back = false
        content { MountingGuideRoute { back = true } }
        text("Jak założyć moduł").assertExists()
        reveal("Jeden moduł").assertIsDisplayed()
        reveal("Dwa moduły").assertIsDisplayed()
        reveal(MountingGuideTexts.TWO_MODULES.last()).assertIsDisplayed()
        click("←")
        compose.runOnIdle { assertTrue(back) }
    }
}
