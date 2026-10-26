package com.example.zpi_android.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.auth.SignUpOutcome
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RegisterUiState(
    val email: String = "",
    val password: String = "",
    val passwordRepeat: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    /** Ustawione, gdy Supabase wymaga potwierdzenia e-maila – konto powstało, ale trzeba kliknąć link. */
    val confirmationSentTo: String? = null,
) {
    val canSubmit: Boolean
        get() = !isLoading && email.isNotBlank() && password.length >= MIN_PASSWORD_LENGTH && passwordRepeat.isNotEmpty()

    companion object {
        const val MIN_PASSWORD_LENGTH = 8
    }
}

/**
 * Rejestracja przez [IAuthRepository.signUp].
 * - [SignUpOutcome.SignedIn] → użytkownik jest zalogowany, AppNavigation sama przejdzie na dashboard.
 * - [SignUpOutcome.EmailConfirmationRequired] → pokazujemy informację o mailu z linkiem.
 */
@HiltViewModel
class RegisterViewModel @Inject constructor(
    private val authRepository: IAuthRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(RegisterUiState())
    val uiState: StateFlow<RegisterUiState> = _uiState.asStateFlow()

    fun onEmailChange(email: String) { _uiState.update { it.copy(email = email, error = null) } }
    fun onPasswordChange(password: String) { _uiState.update { it.copy(password = password, error = null) } }
    fun onPasswordRepeatChange(password: String) { _uiState.update { it.copy(passwordRepeat = password, error = null) } }

    fun onRegisterClick() {
        val state = _uiState.value
        if (!state.canSubmit) return
        val validationError = when {
            !isPlausibleEmail(state.email) -> "Podaj poprawny adres e-mail."
            state.password != state.passwordRepeat -> "Hasła nie są takie same."
            else -> null
        }
        if (validationError != null) {
            _uiState.update { it.copy(error = validationError) }
            return
        }
        val email = state.email.trim()
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                when (authRepository.signUp(email, state.password)) {
                    SignUpOutcome.SignedIn -> _uiState.update { it.copy(isLoading = false) }
                    SignUpOutcome.EmailConfirmationRequired ->
                        _uiState.update { it.copy(isLoading = false, confirmationSentTo = email, password = "", passwordRepeat = "") }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _uiState.update { it.copy(isLoading = false, error = error.toAuthMessage()) }
            }
        }
    }
}
