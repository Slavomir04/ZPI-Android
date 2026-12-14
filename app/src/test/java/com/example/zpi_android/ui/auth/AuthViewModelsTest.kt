package com.example.zpi_android.ui.auth

import com.example.zpi_android.domain.auth.AuthException
import com.example.zpi_android.domain.auth.SignUpOutcome
import com.example.zpi_android.ui.testing.FrontendFixtures
import com.example.zpi_android.ui.testing.ViewModelTestRule
import io.mockk.coEvery
import io.mockk.coVerify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelsTest {
    @get:Rule val main = ViewModelTestRule()
    private val fixtures = FrontendFixtures()

    private fun login() = main.keep(LoginViewModel(fixtures.auth))
    private fun register() = main.keep(RegisterViewModel(fixtures.auth))

    @Test fun loginRejectsEmptyAndMalformedInputWithoutCallingRepository() = runTest {
        val vm = login()
        vm.onLoginClick()
        vm.onEmailChange("invalid")
        vm.onPasswordChange("password")
        vm.onLoginClick()
        runCurrent()
        assertEquals("Podaj poprawny adres e-mail.", vm.uiState.value.error)
        assertFalse(vm.uiState.value.isLoading)
        coVerify(exactly = 0) { fixtures.auth.signIn(any(), any()) }
    }

    @Test fun loginTrimsEmailKeepsPasswordAndBlocksDuplicateSubmission() = runTest {
        val completion = CompletableDeferred<Unit>()
        coEvery { fixtures.auth.signIn(any(), any()) } coAnswers { completion.await() }
        val vm = login()
        vm.onEmailChange("  user@example.com  ")
        vm.onPasswordChange(" secret ")
        vm.onLoginClick()
        vm.onLoginClick()
        runCurrent()
        assertTrue(vm.uiState.value.isLoading)
        assertFalse(vm.uiState.value.canSubmit)
        coVerify(exactly = 1) { fixtures.auth.signIn("user@example.com", " secret ") }
        completion.complete(Unit)
        runCurrent()
        assertEquals("", vm.uiState.value.password)
        assertFalse(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.error)
    }

    @Test fun failedLoginPreservesInputAndEditingDismissesError() = runTest {
        coEvery { fixtures.auth.signIn(any(), any()) } throws AuthException.InvalidCredentials.InvalidPassword()
        val vm = login()
        vm.onEmailChange("user@example.com")
        vm.onPasswordChange("password")
        vm.onLoginClick()
        runCurrent()
        assertNotNull(vm.uiState.value.error)
        assertEquals("password", vm.uiState.value.password)
        assertTrue(vm.uiState.value.canSubmit)
        vm.onPasswordChange("new-password")
        assertNull(vm.uiState.value.error)
    }

    @Test fun passwordResetRequiresValidEmail() = runTest {
        val vm = login()
        vm.onForgotPasswordClick()
        runCurrent()
        assertNotNull(vm.uiState.value.error)
        assertNull(vm.uiState.value.info)
        coVerify(exactly = 0) { fixtures.auth.sendPasswordReset(any()) }
    }

    @Test fun passwordResetDisplaysConfirmationAndClearsItWhenEditing() = runTest {
        val vm = login()
        vm.onEmailChange(" user@example.com ")
        vm.onForgotPasswordClick()
        runCurrent()
        coVerify(exactly = 1) { fixtures.auth.sendPasswordReset("user@example.com") }
        assertTrue(vm.uiState.value.info!!.contains("user@example.com"))
        assertFalse(vm.uiState.value.isLoading)
        vm.onEmailChange("second@example.com")
        assertNull(vm.uiState.value.info)
    }

    @Test fun passwordResetFailureAllowsRetryAndBlocksConcurrentRequests() = runTest {
        val completion = CompletableDeferred<Unit>()
        coEvery { fixtures.auth.sendPasswordReset(any()) } coAnswers {
            completion.await()
            throw AuthException.NetworkUnavailable()
        }
        val vm = login()
        vm.onEmailChange("user@example.com")
        vm.onForgotPasswordClick()
        vm.onForgotPasswordClick()
        runCurrent()
        coVerify(exactly = 1) { fixtures.auth.sendPasswordReset(any()) }
        completion.complete(Unit)
        runCurrent()
        assertNotNull(vm.uiState.value.error)
        assertFalse(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.info)
    }

    @Test fun registerRejectsMissingFieldsAndShortPassword() = runTest {
        val vm = register()
        vm.onRegisterClick()
        vm.onEmailChange("user@example.com")
        vm.onPasswordChange("short")
        vm.onPasswordRepeatChange("short")
        vm.onRegisterClick()
        runCurrent()
        assertFalse(vm.uiState.value.canSubmit)
        coVerify(exactly = 0) { fixtures.auth.signUp(any(), any()) }
    }

    @Test fun registerValidatesEmailAndPasswordConfirmation() = runTest {
        val vm = register()
        vm.onEmailChange("bad-email")
        vm.onPasswordChange("password")
        vm.onPasswordRepeatChange("different")
        vm.onRegisterClick()
        assertEquals("Podaj poprawny adres e-mail.", vm.uiState.value.error)
        vm.onEmailChange("user@example.com")
        assertNull(vm.uiState.value.error)
        vm.onRegisterClick()
        assertEquals("Hasła nie są takie same.", vm.uiState.value.error)
        vm.onPasswordRepeatChange("password")
        assertNull(vm.uiState.value.error)
        coVerify(exactly = 0) { fixtures.auth.signUp(any(), any()) }
    }

    @Test fun registerShowsEmailConfirmationAndErasesPasswords() = runTest {
        coEvery { fixtures.auth.signUp(any(), any()) } returns SignUpOutcome.EmailConfirmationRequired
        val vm = register()
        vm.onEmailChange(" user@example.com ")
        vm.onPasswordChange("password")
        vm.onPasswordRepeatChange("password")
        vm.onRegisterClick()
        runCurrent()
        coVerify { fixtures.auth.signUp("user@example.com", "password") }
        assertEquals("user@example.com", vm.uiState.value.confirmationSentTo)
        assertEquals("", vm.uiState.value.password)
        assertEquals("", vm.uiState.value.passwordRepeat)
        assertFalse(vm.uiState.value.isLoading)
    }

    @Test fun registerBlocksDuplicateRequestsWhileWaitingForSignIn() = runTest {
        val completion = CompletableDeferred<SignUpOutcome>()
        coEvery { fixtures.auth.signUp(any(), any()) } coAnswers { completion.await() }
        val vm = register()
        vm.onEmailChange("user@example.com")
        vm.onPasswordChange("password")
        vm.onPasswordRepeatChange("password")
        vm.onRegisterClick()
        vm.onRegisterClick()
        runCurrent()
        assertTrue(vm.uiState.value.isLoading)
        coVerify(exactly = 1) { fixtures.auth.signUp(any(), any()) }
        completion.complete(SignUpOutcome.SignedIn)
        runCurrent()
        assertFalse(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.confirmationSentTo)
    }

    @Test fun registrationFailureRestoresFormAndEditingClearsMessage() = runTest {
        coEvery { fixtures.auth.signUp(any(), any()) } throws AuthException.EmailAlreadyRegistered()
        val vm = register()
        vm.onEmailChange("user@example.com")
        vm.onPasswordChange("password")
        vm.onPasswordRepeatChange("password")
        vm.onRegisterClick()
        runCurrent()
        assertNotNull(vm.uiState.value.error)
        assertTrue(vm.uiState.value.canSubmit)
        vm.onPasswordChange("new-password")
        assertNull(vm.uiState.value.error)
    }
}
