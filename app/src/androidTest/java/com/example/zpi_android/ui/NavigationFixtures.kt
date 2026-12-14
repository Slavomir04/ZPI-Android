package com.example.zpi_android.ui

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.ble.*
import com.example.zpi_android.domain.auth.*
import com.example.zpi_android.domain.common.Page
import com.example.zpi_android.domain.common.PageRequest
import com.example.zpi_android.domain.exercise.*
import io.mockk.*
import kotlinx.coroutines.flow.*

class NavigationFixtures {
    val user = MutableStateFlow<AuthUser?>(null)
    val authState = MutableStateFlow<AuthState>(AuthState.NotAuthenticated())
    val templates = MutableStateFlow(listOf(ScreenFixtures.template, ScreenFixtures.template.copy(id = "shared", userId = null, name = "Szablon wspólny")))
    val exercises = MutableStateFlow(listOf(ScreenFixtures.exercise))
    val connections = MutableStateFlow(hashMapOf<String, DeviceConnectionState>())
    fun signIn() {
        user.value = AuthUser("user", "anna@example.com")
        authState.value = AuthState.Authenticated(AuthState.Authenticated.SessionSource.SignIn, AuthState.Authenticated.Mode.Online)
    }
    fun signOut() { user.value = null; authState.value = AuthState.NotAuthenticated(isSignOut = true) }
    val auth = mockk<IAuthRepository> {
        every { user } returns this@NavigationFixtures.user
        every { state } returns authState
        coEvery { signIn(any(), any()) } coAnswers { this@NavigationFixtures.signIn() }
        coEvery { signOut() } coAnswers { this@NavigationFixtures.signOut() }
        coEvery { signUp(any(), any()) } returns SignUpOutcome.EmailConfirmationRequired
        coEvery { sendPasswordReset(any()) } just Runs
    }
    val templateRepository = mockk<IExerciseTemplateRepository> {
        every { observeAvailable() } returns templates
        coEvery { getById(any()) } answers { templates.value.find { it.id == firstArg<String>() } }
        coEvery { get(any<List<String>>()) } answers { templates.value.filter { it.id in firstArg<List<String>>() } }
        coEvery { upsert(any()) } coAnswers {
            val saved = firstArg<ExerciseTemplate>()
            templates.value = templates.value.filterNot { it.id == saved.id } + saved
        }
        coEvery { deleteById(any()) } coAnswers { templates.value = templates.value.filterNot { it.id == firstArg<String>() } }
    }
    val exerciseRepository = mockk<IExerciseRepository> {
        every { observeAll() } returns exercises
        every { observeById(any()) } answers {
            val id = firstArg<String>()
            exercises.map { list -> list.find { it.id == id } }
        }
        every { observeSearch(any(), any()) } answers {
            val page = secondArg<PageRequest>()
            exercises.map { Page(it.drop(page.offset).take(page.limit), page.limit, page.offset, it.size.toLong()) }
        }
        coEvery { upsert(any()) } coAnswers {
            val saved = firstArg<Exercise>().let { it.copy(id = it.id ?: "saved") }
            exercises.value = exercises.value.filterNot { it.id == saved.id } + saved
            saved.id!!
        }
        coEvery { updateResult(any(), any()) } coAnswers {
            val id = firstArg<String>()
            val result = secondArg<ExerciseResult?>()
            exercises.value = exercises.value.map { if (it.id == id) it.copy(result = result) else it }
        }
    }
    val data = mockk<IExerciseDataRepository> {
        coEvery { getByExerciseId(any()) } returns null
        coEvery { upsert(any()) } just Runs
    }
    val sensors = mockk<IBleSensorManager> {
        every { connectionStatesFlow } returns connections
        every { availableDevicesFlow } returns MutableStateFlow(hashMapOf())
        every { scanStateFlow } returns MutableStateFlow(BleScanState())
        every { imuDataFlow } returns MutableSharedFlow<ImuData>()
        every { receivedReadsPerFrameFlow } returns MutableStateFlow(hashMapOf())
        every { startScanning() } just Runs
        every { stopScanning() } just Runs
        every { connect(any()) } just Runs
        every { disconnect(any()) } just Runs
    }
}
