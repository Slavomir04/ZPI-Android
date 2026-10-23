package com.example.zpi_android.ui.auth

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.ui.theme.Cyan400

@Composable
fun RegisterScreenRoute(onRegisterSuccess: (String) -> Unit, onNavigateToLogin: () -> Unit, viewModel: RegisterViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    RegisterScreen(state, viewModel::onFullNameChange, viewModel::onEmailChange, viewModel::onPasswordChange,
        { viewModel.onRegisterClick(onRegisterSuccess) }, onNavigateToLogin)
}

@Composable
fun RegisterScreen(state: RegisterUiState, onName: (String) -> Unit, onEmail: (String) -> Unit, onPassword: (String) -> Unit, onRegister: () -> Unit, onLogin: () -> Unit) =
    AuthPage("Dołącz do GIMU", "Załóż konto i zacznij monitorować technikę") {
        AppTextField("Imię i nazwisko", state.fullName, onName, "Jan Kowalski")
        AppTextField("Adres e-mail", state.email, onEmail, "jan@example.com")
        AppTextField("Hasło", state.password, onPassword, "Minimum 8 znaków", password = true)
        Button(onClick = onRegister, enabled = !state.isLoading && state.fullName.isNotBlank() && state.email.contains('@') && state.password.length >= 8, modifier = Modifier.fillMaxWidth()) {
            if (state.isLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Stwórz konto")
        }
        TextButton(
            onClick = onLogin,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Text("Masz już konto? Zaloguj się", color = Cyan400, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
