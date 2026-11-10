package com.example.zpi_android.ui.auth

import com.example.zpi_android.domain.auth.AuthException

/**
 * Zamienia wyjątki z IAuthRepository na komunikaty dla użytkownika.
 * Kolejność ma znaczenie: najpierw konkretne podklasy, potem ogólniejsze.
 */
internal fun Throwable.toAuthMessage(): String = when (this) {
    is AuthException.InvalidCredentials.InvalidEmail -> "Nieprawidłowy adres e-mail."
    is AuthException.InvalidCredentials.InvalidPassword -> "Nieprawidłowy e-mail lub hasło."
    is AuthException.InvalidCredentials -> "Nieprawidłowe dane logowania."
    is AuthException.EmailAlreadyRegistered -> "Konto z tym adresem e-mail już istnieje. Zaloguj się."
    is AuthException.WeakPassword -> "Hasło jest za słabe. Użyj dłuższego hasła z literami i cyframi."
    is AuthException.NetworkUnavailable -> "Brak połączenia z internetem. Spróbuj ponownie."
    is AuthException.RateLimitExceeded -> "Zbyt wiele prób wysłania wiadomości. Spróbuj ponownie później."
    is AuthException.ServiceUnavailable -> "Usługa logowania jest chwilowo niedostępna. Spróbuj ponownie później."
    is AuthException.NotAuthenticated -> "Nie jesteś zalogowany."
    is AuthException.PendingChanges ->
        "Część danych nie została jeszcze zsynchronizowana. Połącz się z internetem, poczekaj chwilę i spróbuj ponownie."
    // signIn/signUp rzucają IllegalStateException, gdy w aplikacji wciąż jest aktywna inna sesja.
    is IllegalStateException -> "Najpierw wyloguj się z obecnego konta."
    // Nie ujawniamy tekstu nieznanego wyjątku: może zawierać szczegóły API lub konfiguracji serwera.
    else -> "Nie udało się wykonać tej operacji. Spróbuj ponownie później."
}

/** Prosta walidacja po stronie aplikacji – dokładną robi Supabase. */
internal fun isPlausibleEmail(email: String): Boolean {
    val trimmed = email.trim()
    val at = trimmed.indexOf('@')
    return at > 0 && trimmed.indexOf('.', startIndex = at) > at + 1 && !trimmed.endsWith('.') && ' ' !in trimmed
}
