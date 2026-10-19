package com.example.zpi_android.domain.auth

sealed interface AuthState {
    data class NotAuthenticated(
        val isSignOut: Boolean = false,
    ) : AuthState

    data object Initializing : AuthState

    data class RefreshFailure(
        val cause: RefreshFailureCause,
    ) : AuthState
    {
        sealed interface RefreshFailureCause{
            data class NetworkError(val exception: Throwable) : RefreshFailureCause
            data class InternalServerError(val exception: Throwable) : RefreshFailureCause
        }
    }

    data class Authenticated(
        val source: SessionSource,
        val mode : Mode
    ) : AuthState {
        enum class SessionSource{
            Unknown,
            AnonymousSignIn,
            SignIn,
            SignUp,
            External,
        }

        enum class Mode{
            Offline,
            Online,
        }
    }
}
