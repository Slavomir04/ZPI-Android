package com.example.zpi_android.data.powersync.auth

import android.util.Log
import com.example.zpi_android.data.powersync.PowerSyncSession
import com.example.zpi_android.domain.auth.AuthException
import com.example.zpi_android.domain.auth.AuthState
import com.example.zpi_android.domain.auth.AuthUser
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.auth.SignUpOutcome
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SupabaseAuthRepository(
    private val client: SupabaseClient,
    private val session: PowerSyncSession,
    scope: CoroutineScope,
) : IAuthRepository {
    private val mutableState = MutableStateFlow<AuthState>(AuthState.Initializing)
    override val state: StateFlow<AuthState> = mutableState.asStateFlow()

    private val mutableUser = MutableStateFlow<AuthUser?>(null)
    override val user: StateFlow<AuthUser?> = mutableUser.asStateFlow()

    private val mutex = Mutex()

    init {
        scope.launch {
            client.auth.sessionStatus.collect {
                mutex.withLock {
                    try {
                        // A queued event must not clear data after a newer sign-in has completed.
                        applyStatus(client.auth.sessionStatus.value)
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        Log.e(LOG_TAG, "Could not update the local PowerSync session", error)
                    }
                }
            }
        }
    }

    override suspend fun signIn(email: String, password: String): Unit = withAuthErrors {
        client.auth.awaitInitialization()
        mutex.withLock {
            requireSignedOut()
            client.auth.signInWith(Email) {
                this.email = email.trim()
                this.password = password
            }
            applyStatus(client.auth.sessionStatus.value)
        }
    }

    override suspend fun signUp(email: String, password: String): SignUpOutcome = withAuthErrors {
        client.auth.awaitInitialization()
        mutex.withLock {
            requireSignedOut()
            client.auth.signUpWith(Email) {
                this.email = email.trim()
                this.password = password
            }
            applyStatus(client.auth.sessionStatus.value)
            if (client.auth.currentSessionOrNull() != null) {
                SignUpOutcome.SignedIn
            } else {
                SignUpOutcome.EmailConfirmationRequired
            }
        }
    }

    override suspend fun signOut(): Unit = withAuthErrors {
        client.auth.awaitInitialization()
        mutex.withLock {
            val previousUser = mutableUser.value ?: throw AuthException.NotAuthenticated()
            // Stop new domain writes before checking the outbox.
            mutableUser.value = null
            try {
                session.requireNoPendingUploads()
                client.auth.signOut()
                applyStatus(client.auth.sessionStatus.value)
            } catch (error: Exception) {
                if (client.auth.sessionStatus.value !is SessionStatus.NotAuthenticated) {
                    mutableUser.value = previousUser
                }
                throw error
            }
        }
    }

    override suspend fun sendPasswordReset(email: String): Unit = withAuthErrors {
        client.auth.resetPasswordForEmail(email.trim())
    }

    private fun requireSignedOut() {
        check(client.auth.sessionStatus.value is SessionStatus.NotAuthenticated) {
            "Sign out before signing in to another account."
        }
    }

    private suspend fun applyStatus(status: SessionStatus) {
        when (status) {
            SessionStatus.Initializing -> Unit
            is SessionStatus.Authenticated -> {
                val selected = checkNotNull(status.session.user) { "Supabase session has no user" }.toDomain()
                // Stop exposing the old identity while its cache is being cleared.
                if (mutableUser.value?.id != selected.id) mutableUser.value = null
                session.activate(selected)
                mutableUser.value = selected
                mutableState.value = status.toAuthState()
            }
            is SessionStatus.NotAuthenticated -> {
                mutableUser.value = null
                session.clear()
                mutableState.value = status.toAuthState()
            }
            is SessionStatus.RefreshFailure -> {
                val cached = session.restoreOfflineUser()
                val sessionUserId = client.auth.currentSessionOrNull()?.user?.id
                check(sessionUserId == null || cached == null || cached.id == sessionUserId) {
                    "Cached PowerSync user does not match the Supabase session"
                }
                mutableUser.value = cached
                mutableState.value = if (cached != null) {
                    AuthState.Authenticated(
                        source = (mutableState.value as? AuthState.Authenticated)?.source
                            ?: AuthState.Authenticated.SessionSource.Unknown,
                        mode = AuthState.Authenticated.Mode.Offline,
                    )
                } else {
                    status.toAuthState()
                }
            }
        }
    }

    private fun UserInfo.toDomain() = AuthUser(id, email)

    private companion object {
        val LOG_TAG: String = SupabaseAuthRepository::class.java.simpleName
    }
}
