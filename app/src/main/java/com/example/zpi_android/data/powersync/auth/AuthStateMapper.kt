package com.example.zpi_android.data.powersync.auth

import com.example.zpi_android.domain.auth.AuthState
import io.github.jan.supabase.auth.status.RefreshFailureCause
import io.github.jan.supabase.auth.status.SessionSource
import io.github.jan.supabase.auth.status.SessionStatus

@Suppress("DEPRECATION") // Supabase 3.6 exposes refresh errors on the status.
internal fun SessionStatus.toAuthState(): AuthState = when (this) {
    SessionStatus.Initializing -> AuthState.Initializing
    is SessionStatus.Authenticated -> AuthState.Authenticated(
        source = when (source) {
            SessionSource.AnonymousSignIn -> AuthState.Authenticated.SessionSource.AnonymousSignIn
            SessionSource.External -> AuthState.Authenticated.SessionSource.External
            is SessionSource.SignIn -> AuthState.Authenticated.SessionSource.SignIn
            is SessionSource.SignUp -> AuthState.Authenticated.SessionSource.SignUp
            else -> AuthState.Authenticated.SessionSource.Unknown
        },
        mode = AuthState.Authenticated.Mode.Online,
    )
    is SessionStatus.NotAuthenticated -> AuthState.NotAuthenticated(isSignOut)
    is SessionStatus.RefreshFailure -> AuthState.RefreshFailure(
        cause = when (val error = cause) {
            is RefreshFailureCause.InternalServerError ->
                AuthState.RefreshFailure.RefreshFailureCause.InternalServerError(error.exception)
            is RefreshFailureCause.NetworkError ->
                AuthState.RefreshFailure.RefreshFailureCause.NetworkError(error.exception)
        },
    )
}
