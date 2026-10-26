package com.example.zpi_android.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.domain.auth.IAuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    /** Komunikat informacyjny, np. „wysłaliśmy link do resetu hasła”. */
    val info: String? = null,
) {
    val canSubmit: Boolean get() = !isLoading && email.isNotBlank() && password.isNotBlank()
}

/**
 * Logowanie przez [IAuthRepository] (Supabase).
 *
 * ViewModel NIE nawiguje po sukcesie. Po zalogowaniu repozytorium ustawia `user`,
 * a AppNavigation (przez AppSessionViewModel) sama przechodzi na dashboard.
 * Jedno źródło prawdy o tym, czy użytkownik jest zalogowany = mniej przypadków brzegowych.
 */
@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: IAuthRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    fun onEmailChange(email: String) {
        _uiState.update { it.copy(email = email, error = null, info = null) }
    }

    fun onPasswordChange(password: String) {
        _uiState.update { it.copy(password = password, error = null, info = null) }
    }

    fun onLoginClick() {
        val state = _uiState.value
        if (!state.canSubmit) return
        if (!isPlausibleEmail(state.email)) {
            _uiState.update { it.copy(error = "Podaj poprawny adres e-mail.") }
            return
        }
        _uiState.update { it.copy(isLoading = true, error = null, info = null) }
        viewModelScope.launch {
            try {
                authRepository.signIn(state.email.trim(), state.password)
                _uiState.update { it.copy(isLoading = false, password = "") }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _uiState.update { it.copy(isLoading = false, error = error.toAuthMessage()) }
            }
        }
    }

    fun onForgotPasswordClick() {
        val email = _uiState.value.email.trim()
        if (!isPlausibleEmail(email)) {
            _uiState.update { it.copy(error = "Wpisz adres e-mail, na który wyślemy link do zmiany hasła.", info = null) }
            return
        }
        _uiState.update { it.copy(isLoading = true, error = null, info = null) }
        viewModelScope.launch {
            try {
                authRepository.sendPasswordReset(email)
                _uiState.update { it.copy(isLoading = false, info = "Jeśli konto istnieje, wysłaliśmy link do zmiany hasła na $email.") }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _uiState.update { it.copy(isLoading = false, error = error.toAuthMessage()) }
            }
        }
    }
}
