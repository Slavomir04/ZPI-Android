package com.example.zpi_android.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.domain.auth.AuthState
import com.example.zpi_android.domain.auth.AuthUser
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.ui.auth.toAuthMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AppSession {
    data object Loading : AppSession

    data class SignedIn(val user: AuthUser, val isSigningOut: Boolean = false) : AppSession

    data object SignedOut : AppSession
}

@HiltViewModel
class AppSessionViewModel @Inject constructor(
    private val authRepository: IAuthRepository,
) : ViewModel() {

    private val signingOut = MutableStateFlow(false)
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    // Repozytorium na czas wylogowania zeruje użytkownika i przywraca go, gdy wylogowanie się nie uda.
    private var lastKnownUser: AuthUser? = null

    val session: StateFlow<AppSession> =
        combine(authRepository.state, authRepository.user, signingOut) { state, user, isSigningOut ->
            when {
                user != null -> lastKnownUser = user
                !isSigningOut -> lastKnownUser = null
            }
            val previous = lastKnownUser
            when {
                isSigningOut && previous != null -> AppSession.SignedIn(previous, isSigningOut = true)
                user != null -> AppSession.SignedIn(user)
                state is AuthState.Initializing -> AppSession.Loading
                else -> AppSession.SignedOut
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, AppSession.Loading)

    fun signOut() {
        if (signingOut.value) return
        signingOut.value = true
        viewModelScope.launch {
            try {
                authRepository.signOut()
                lastKnownUser = null
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _message.value = error.toAuthMessage()
            } finally {
                signingOut.value = false
            }
        }
    }

    fun dismissMessage() {
        _message.value = null
    }
}
