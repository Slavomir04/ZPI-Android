package com.example.zpi_android.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import com.example.zpi_android.ui.auth.*
import org.junit.Assert.*
import org.junit.Test

class AuthScreenTest : ScreenTest() {
    @Test fun loginFieldsSubmitResetAndRegister() {
        val state = mutableStateOf(LoginUiState())
        val actions = mutableListOf<String>()
        content { LoginScreen(state.value, { state.value = state.value.copy(email = it) },
            { state.value = state.value.copy(password = it) }, { actions += "login" }, { actions += "reset" }, { actions += "register" }) }
        text("Zaloguj się").assertIsNotEnabled()
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("anna@example.com")
        compose.onAllNodes(hasSetTextAction())[1].performTextInput("secret123")
        click("Zaloguj się")
        click("Nie pamiętasz hasła?")
        click("Nie masz jeszcze konta? Zarejestruj się")
        compose.runOnIdle {
            assertEquals("anna@example.com", state.value.email)
            assertEquals("secret123", state.value.password)
            assertEquals(listOf("login", "reset", "register"), actions)
            state.value = state.value.copy(error = "Błąd logowania", info = "Link wysłany")
        }
        text("Błąd logowania").assertExists()
        text("Link wysłany").assertExists()
        compose.runOnIdle { state.value = state.value.copy(isLoading = true) }
        text("Nie pamiętasz hasła?").assertIsNotEnabled()
        text("Nie masz jeszcze konta? Zarejestruj się").assertIsNotEnabled()
        loading().assertExists()
    }

    @Test fun registerFieldsErrorsAndConfirmation() {
        val state = mutableStateOf(RegisterUiState())
        var submitted = 0
        var login = 0
        content { RegisterScreen(state.value, { state.value = state.value.copy(email = it) },
            { state.value = state.value.copy(password = it) }, { state.value = state.value.copy(passwordRepeat = it) },
            { submitted++ }, { login++ }) }
        text("Stwórz konto").assertIsNotEnabled()
        listOf("anna@example.com", "secret123", "secret123").forEachIndexed { index, value ->
            compose.onAllNodes(hasSetTextAction())[index].performScrollTo().performTextInput(value)
        }
        click("Stwórz konto")
        click("Masz już konto? Zaloguj się")
        compose.runOnIdle {
            assertEquals(1, submitted)
            assertEquals(1, login)
            state.value = state.value.copy(error = "Konto istnieje")
        }
        text("Konto istnieje").assertExists()
        compose.runOnIdle { state.value = state.value.copy(isLoading = true) }
        text("Masz już konto? Zaloguj się").assertIsNotEnabled()
        compose.runOnIdle { state.value = state.value.copy(isLoading = false, confirmationSentTo = "anna@example.com") }
        text("Sprawdź skrzynkę").assertExists()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        click("Przejdź do logowania")
        compose.runOnIdle { assertEquals(2, login) }
    }
}
