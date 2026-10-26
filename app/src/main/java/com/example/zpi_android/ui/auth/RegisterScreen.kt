package com.example.zpi_android.ui.auth

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.ZpiandroidTheme

/** Po rejestracji z natychmiastowym zalogowaniem przejście na dashboard robi AppNavigation. */
@Composable
fun RegisterScreenRoute(onNavigateToLogin: () -> Unit, viewModel: RegisterViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    RegisterScreen(
        state = state,
        onEmail = viewModel::onEmailChange,
        onPassword = viewModel::onPasswordChange,
        onPasswordRepeat = viewModel::onPasswordRepeatChange,
        onRegister = viewModel::onRegisterClick,
        onLogin = onNavigateToLogin,
    )
}

@Composable
fun RegisterScreen(
    state: RegisterUiState,
    onEmail: (String) -> Unit,
    onPassword: (String) -> Unit,
    onPasswordRepeat: (String) -> Unit,
    onRegister: () -> Unit,
    onLogin: () -> Unit,
) = AuthPage("Dołącz do GIMU", "Załóż konto i zacznij monitorować technikę") {
    val sentTo = state.confirmationSentTo
    if (sentTo != null) {
        // Supabase wymaga potwierdzenia adresu – konto czeka na kliknięcie linku z maila.
        Text("Sprawdź skrzynkę", color = Slate200, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(
            "Wysłaliśmy link aktywacyjny na $sentTo. Kliknij go, a potem zaloguj się w aplikacji.",
            color = Slate400,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        Button(onClick = onLogin, modifier = Modifier.fillMaxWidth()) { Text("Przejdź do logowania") }
        return@AuthPage
    }

    AppTextField("Adres e-mail", state.email, onEmail, "jan@example.com", keyboardType = KeyboardType.Email)
    AppTextField("Hasło", state.password, onPassword, "Minimum ${RegisterUiState.MIN_PASSWORD_LENGTH} znaków", password = true)
    AppTextField("Powtórz hasło", state.passwordRepeat, onPasswordRepeat, "Wpisz hasło ponownie", password = true, imeAction = ImeAction.Done)
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, lineHeight = 16.sp) }
    Button(onClick = onRegister, enabled = state.canSubmit, modifier = Modifier.fillMaxWidth()) {
        if (state.isLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Stwórz konto")
    }
    TextButton(
        onClick = onLogin,
        enabled = !state.isLoading,
        modifier = Modifier.align(Alignment.CenterHorizontally),
    ) {
        Text("Masz już konto? Zaloguj się", color = Cyan400, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 800)
@Composable
private fun RegisterScreenPreview() {
    ZpiandroidTheme {
        RegisterScreen(RegisterUiState(email = "jan@example.com"), {}, {}, {}, {}, {})
    }
}

@Preview(name = "Potwierdzenie e-maila", showBackground = true, backgroundColor = 0xFF020617, heightDp = 700)
@Composable
private fun RegisterConfirmationPreview() {
    ZpiandroidTheme {
        RegisterScreen(RegisterUiState(confirmationSentTo = "jan@example.com"), {}, {}, {}, {}, {})
    }
}
