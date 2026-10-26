package com.example.zpi_android.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.domain.auth.AuthState
import com.example.zpi_android.domain.auth.AuthUser
import com.example.zpi_android.domain.auth.IAuthRepository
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
import com.example.zpi_android.ui.auth.toAuthMessage

/** Stan sesji z punktu widzenia nawigacji. */
sealed interface AppSession {
    /** Repozytorium jeszcze przywraca sesję po starcie aplikacji – pokazujemy ekran startowy. */
    data object Loading : AppSession

    data class SignedIn(val user: AuthUser, val isSigningOut: Boolean = false) : AppSession

    data object SignedOut : AppSession
}

/**
 * Jedno źródło prawdy „czy użytkownik jest zalogowany” dla całej nawigacji.
 *
 * AppNavigation obserwuje [session]: gdy pojawi się użytkownik → dashboard, gdy zniknie → logowanie.
 * Dzięki temu ekrany logowania/rejestracji nie muszą same nawigować, a wygaśnięcie sesji
 * w trakcie korzystania z aplikacji też automatycznie wraca do logowania.
 */
@HiltViewModel
class AppSessionViewModel @Inject constructor(
    private val authRepository: IAuthRepository,
) : ViewModel() {

    private val signingOut = MutableStateFlow(false)
    private val _message = MutableStateFlow<String?>(null)
    /** Komunikat błędu wylogowania (np. niezsynchronizowane dane). */
    val message: StateFlow<String?> = _message.asStateFlow()

    /**
     * Ostatni znany użytkownik. Repozytorium na czas wylogowania chwilowo zeruje `user`
     * (i przywraca go, jeśli wylogowanie się nie uda) – nie chcemy wtedy przeskakiwać na logowanie.
     */
    private var lastKnownUser: AuthUser? = null

    val session: StateFlow<AppSession> =
        combine(authRepository.state, authRepository.user, signingOut) { state, user, isSigningOut ->
            when {
                user != null -> lastKnownUser = user
                !isSigningOut -> lastKnownUser = null // np. sesja wygasła – nie trzymamy starego użytkownika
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
