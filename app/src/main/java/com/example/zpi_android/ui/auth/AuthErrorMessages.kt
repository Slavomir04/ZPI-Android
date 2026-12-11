package com.example.zpi_android.ui.auth

import com.example.zpi_android.domain.auth.AuthException

internal fun Throwable.toAuthMessage(): String = when (this) {
    is AuthException.InvalidCredentials.InvalidEmail -> "Nieprawidłowy adres e-mail."
    is AuthException.InvalidCredentials.InvalidPassword -> "Nieprawidłowy e-mail lub hasło."
    is AuthException.InvalidCredentials -> "Nieprawidłowe dane logowania."
    is AuthException.EmailAlreadyRegistered -> "Konto z tym adresem e-mail już istnieje. Zaloguj się."
    is AuthException.WeakPassword -> "Hasło jest za słabe. Użyj dłuższego hasła z literami i cyframi."
    is AuthException.NetworkUnavailable -> "Brak połączenia z internetem. Spróbuj ponownie."
    is AuthException.EmailNotConfirmed -> "Potwierdź adres e-mail, klikając link z wiadomości, i zaloguj się ponownie."
    is AuthException.RateLimitExceeded -> "Zbyt wiele prób. Odczekaj chwilę i spróbuj ponownie."
    is AuthException.ServiceUnavailable -> "Usługa logowania jest chwilowo niedostępna. Spróbuj ponownie później."
    is AuthException.NotAuthenticated -> "Nie jesteś zalogowany."
    is AuthException.PendingChanges ->
        "Część danych nie została jeszcze zsynchronizowana. Połącz się z internetem, poczekaj chwilę i spróbuj ponownie."
    is IllegalStateException -> "Najpierw wyloguj się z obecnego konta."
    // Tekst nieznanego wyjątku może zawierać szczegóły API, więc go nie pokazujemy.
    else -> "Nie udało się wykonać tej operacji. Spróbuj ponownie później."
}

internal fun isPlausibleEmail(email: String): Boolean {
    val trimmed = email.trim()
    val at = trimmed.indexOf('@')
    return at > 0 && trimmed.indexOf('.', startIndex = at) > at + 1 && !trimmed.endsWith('.') && ' ' !in trimmed
}
