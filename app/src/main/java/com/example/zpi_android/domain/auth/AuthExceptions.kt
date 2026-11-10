package com.example.zpi_android.domain.auth


sealed class AuthException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause) {

    sealed class InvalidCredentials(
        reason: String? = null,
        cause: Throwable? = null
    ) : AuthException(reason?:"Invalid credentials", cause)
    {
        class InvalidEmail(
            cause: Throwable? = null
        ) : InvalidCredentials("Invalid email",cause)
        class InvalidPassword(
            cause: Throwable? = null
        ) : InvalidCredentials("Invalid password",cause)
    }

    class EmailAlreadyRegistered(
        cause: Throwable? = null
    ) : AuthException("Email already registered", cause)

    class WeakPassword(
        cause: Throwable? = null
    ) : AuthException("Password is too weak", cause)

    class NetworkUnavailable(
        cause: Throwable? = null
    ) : AuthException("Network unavailable", cause)

    /** Serwer czasowo ograniczył liczbę prób, np. wysyłkę wiadomości potwierdzających. */
    class RateLimitExceeded(
        cause: Throwable? = null
    ) : AuthException("Too many requests", cause)

    /** Błąd usługi uwierzytelniania, którego szczegółów nie wolno przekazywać do UI. */
    class ServiceUnavailable(
        cause: Throwable? = null
    ) : AuthException("Authentication service unavailable", cause)

    class NotAuthenticated : AuthException(
        "User is not authenticated"
    )

    class PendingChanges : AuthException(
        "Unsynchronized changes exist"
    )

}
