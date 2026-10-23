package com.example.zpi_android.ui.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.ui.theme.*

@Composable
fun LoginScreenRoute(onLoginSuccess: (String) -> Unit, onNavigateToRegister: () -> Unit, viewModel: LoginViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LoginScreen(state, viewModel::onUsernameChange, viewModel::onPasswordChange,
        { viewModel.onLoginClick(onLoginSuccess) }, onNavigateToRegister)
}

@Composable
fun LoginScreen(
    state: LoginUiState, onUsernameChange: (String) -> Unit, onPasswordChange: (String) -> Unit,
    onLogin: () -> Unit, onRegister: () -> Unit,
) = AuthPage(title = "GIMU", subtitle = "System analizy symetrii i biomechaniki ruchu") {
    AppTextField("Nazwa użytkownika", state.username, onUsernameChange, "np. anna_nowak")
    AppTextField("Hasło", state.password, onPasswordChange, "Wpisz hasło", password = true)
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
    Button(onClick = onLogin, enabled = !state.isLoading && state.username.isNotBlank() && state.password.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
        if (state.isLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Zaloguj się")
    }
    TextButton(
        onClick = onRegister,
        modifier = Modifier.align(Alignment.CenterHorizontally),
    ) {
        Text("Nie masz jeszcze konta? Zarejestruj się", color = Cyan400, fontSize = 13.sp)
    }
}

@Composable
internal fun AuthPage(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(containerColor = Slate950) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(20.dp).imePadding(), contentAlignment = Alignment.Center) {
            Card(
                modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp),
                colors = CardDefaults.cardColors(containerColor = Slate900),
                border = androidx.compose.foundation.BorderStroke(1.dp, Slate800),
                shape = RoundedCornerShape(18.dp),
            ) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(Modifier.size(52.dp), RoundedCornerShape(14.dp), color = Cyan400) { Box(contentAlignment = Alignment.Center) { Text("G", color = Color.Black, fontSize = 28.sp, fontWeight = FontWeight.Black) } }
                    Spacer(Modifier.height(18.dp))
                    Text(title, fontSize = 30.sp, fontWeight = FontWeight.Black, color = Cyan400)
                    Text(subtitle, color = Slate400, fontSize = 13.sp, lineHeight = 19.sp)
                    Spacer(Modifier.height(30.dp))
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
                }
            }
        }
    }
}

@Composable
internal fun AppTextField(label: String, value: String, onChange: (String) -> Unit, placeholder: String, password: Boolean = false) {
    Column {
        Text(label.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = Slate400)
        Spacer(Modifier.height(7.dp))
        OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), placeholder = { Text(placeholder) }, singleLine = true,
            visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan400, unfocusedBorderColor = Slate800, focusedTextColor = Slate200, unfocusedTextColor = Slate200, focusedContainerColor = Slate900, unfocusedContainerColor = Slate900))
    }
}
