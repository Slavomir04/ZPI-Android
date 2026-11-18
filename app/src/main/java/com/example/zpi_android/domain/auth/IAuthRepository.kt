package com.example.zpi_android.domain.auth

import kotlinx.coroutines.flow.StateFlow

enum class SignUpOutcome {
    SignedIn,
    EmailConfirmationRequired,
}

interface IAuthRepository {

    /** Current authentication state and subsequent session changes. */
    val state: StateFlow<AuthState>

    /** Current online or cached offline user; null when no user session is available. */
    val user: StateFlow<AuthUser?>

    /**
     * Signs in the user with the given email and password.
     * @throws [AuthException.InvalidCredentials] if the credentials are invalid.
     * @throws [AuthException.EmailNotConfirmed] if the email address has not been confirmed yet
     * @throws [AuthException.RateLimitExceeded] if the server rejects the request because of too many attempts
     * @throws [AuthException.ServiceUnavailable] if the authentication service returns any other error
     * @throws [AuthException.NetworkUnavailable] if the server cannot be reached
     */
    suspend fun signIn(email: String, password: String)

    /**
     * Signs up a new user.
     * @throws [AuthException.EmailAlreadyRegistered] if the email already exists
     * @throws [AuthException.WeakPassword] if the password is too weak
     * @throws [AuthException.RateLimitExceeded] if the server rejects the request because of too many attempts
     * @throws [AuthException.ServiceUnavailable] if the authentication service returns any other error
     * @return [SignUpOutcome.SignedIn] if the user is signed in after signing up or [SignUpOutcome.EmailConfirmationRequired] if the user needs to confirm their email.
     */
    suspend fun signUp(
        email: String,
        password: String,
    ): SignUpOutcome

    /**
     * Signs out the current user and clears their local cache.
     * @throws [AuthException.NotAuthenticated] if the user is not authenticated
     * @throws [AuthException.PendingChanges] if the user has unsynchronized changes
     */
    suspend fun signOut()

    /**
     * Sends a password reset email to the given email.
     * @throws [AuthException.RateLimitExceeded] if the server rejects the request because of too many attempts
     */
    suspend fun sendPasswordReset(email: String)

}
