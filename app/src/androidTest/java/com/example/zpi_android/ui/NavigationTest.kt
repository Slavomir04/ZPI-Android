package com.example.zpi_android.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.zpi_android.MainActivity
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.di.*
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.device.IDeviceRepository
import com.example.zpi_android.domain.exercise.*
import com.example.zpi_android.domain.module.IModuleService
import dagger.hilt.android.testing.*
import io.mockk.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*

@HiltAndroidTest
@UninstallModules(DatabaseProvider::class, RepositoryProvider::class, BleProvider::class, ModulesProvider::class)
class NavigationTest {
    private val fixtures = NavigationFixtures()
    @BindValue @JvmField val auth: IAuthRepository = fixtures.auth
    @BindValue @JvmField val templates: IExerciseTemplateRepository = fixtures.templateRepository
    @BindValue @JvmField val exercises: IExerciseRepository = fixtures.exerciseRepository
    @BindValue @JvmField val data: IExerciseDataRepository = fixtures.data
    @BindValue @JvmField val sensors: IBleSensorManager = fixtures.sensors
    @BindValue @JvmField val devices: IDeviceRepository = mockk()
    @BindValue @JvmField val modules: IModuleService = mockk(relaxed = true)
    @BindValue @JvmField val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @After fun cleanup() { scope.cancel() }

    private fun text(value: String) = compose.onNodeWithText(value)
    private fun await(value: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun click(value: String) {
        if (compose.onAllNodesWithText(value).fetchSemanticsNodes().isEmpty()) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(value))
        }
        val node = text(value)
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
    }
    private fun signedIn() { compose.runOnIdle { fixtures.signIn() }; await("Dzień dobry, anna") }

    @Test fun registrationLoginAndCreateTemplateReturnToList() {
        await("Zaloguj się")
        click("Nie masz jeszcze konta? Zarejestruj się")
        text("Dołącz do GIMU").assertExists()
        click("Masz już konto? Zaloguj się")
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("anna@example.com")
        compose.onAllNodes(hasSetTextAction())[1].performTextInput("secret123")
        click("Zaloguj się")
        await("Dzień dobry, anna")
        click("Szablony")
        click("+ Dodaj szablon")
        await("Nowy szablon")
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("Nowy trening")
        click("Zapisz szablon")
        await("Szablony ćwiczeń")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Nowy trening"))
        text("Nowy trening").assertIsDisplayed()
        compose.runOnIdle { assertTrue(fixtures.templates.value.any { it.name == "Nowy trening" && it.userId == "user" }) }
    }

    @Test fun tabsHistoryReportTrainingDevicesAndMountingReturnCorrectly() {
        signedIn()
        click("Historia")
        click("Trening testowy")
        await("Powtórzenia w seriach")
        click("Seria 2")
        await("Seria 2 z 2")
        compose.onNode(hasText("z planu") and hasClickAction()).performScrollTo().performClick()
        compose.waitUntil(5000) { fixtures.exercises.value.single().result!!.sets[1].correctedReps == 5 }
        click("←")
        click("←")
        await("Historia treningów")
        click("Statystyki")
        click("Całość")
        text("Postęp liczony z zapisanych treningów, z uwzględnieniem Twoich korekt.").assertExists()
        click("Szablony")
        await("Martwy ciąg")
        compose.onAllNodesWithContentDescription("Rozpocznij ćwiczenie").filter(isEnabled())[0].performScrollTo().performClick()
        await("Rozpocznij serię 1")
        text("Rozpocznij serię 1").assertIsNotEnabled()
        click("Urządzenia")
        await("Urządzenia GIMU")
        click("Jak założyć moduł – instrukcja montażu")
        await("Jak założyć moduł")
        click("←")
        click("←")
        await("Rozpocznij serię 1")
        click("←")
        await("Szablony ćwiczeń")
    }

    @Test fun logoutFailureKeepsSessionAndSuccessfulLogoutRemovesTabs() {
        signedIn()
        coEvery { auth.signOut() } throws IllegalStateException("Synchronizacja nieudana")
        compose.onNodeWithContentDescription("Konto").performClick()
        click("Wyloguj się")
        await("Nie udało się wylogować")
        click("OK")
        text("Start").assertExists()
        coEvery { auth.signOut() } coAnswers { fixtures.signOut() }
        compose.onNodeWithContentDescription("Konto").performClick()
        click("Wyloguj się")
        await("Zaloguj się")
        text("Start").assertDoesNotExist()
        text("Historia").assertDoesNotExist()
        compose.runOnIdle { assertNull(fixtures.user.value) }
    }
}
