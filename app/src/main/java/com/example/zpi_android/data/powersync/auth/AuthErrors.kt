package com.example.zpi_android.data.powersync.auth

import com.example.zpi_android.domain.auth.AuthException
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.ktor.client.plugins.HttpRequestTimeoutException
import java.io.IOException

internal inline fun <T> withAuthErrors(block: () -> T): T = try {
    block()
} catch (error: AuthRestException) {
    throw when (error.errorCode) {
        AuthErrorCode.EmailAddressInvalid, AuthErrorCode.ValidationFailed ->
            AuthException.InvalidCredentials.InvalidEmail(error)
        AuthErrorCode.InvalidCredentials -> AuthException.InvalidCredentials.InvalidPassword(error)
        AuthErrorCode.EmailExists, AuthErrorCode.UserAlreadyExists -> AuthException.EmailAlreadyRegistered(error)
        AuthErrorCode.WeakPassword -> AuthException.WeakPassword(error)
        else -> error
    }
} catch (error: IOException) {
    throw AuthException.NetworkUnavailable(error)
} catch (error: HttpRequestTimeoutException) {
    throw AuthException.NetworkUnavailable(error)
}
