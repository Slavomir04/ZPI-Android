package com.example.zpi_android.ui.auth

import com.example.zpi_android.domain.auth.AuthException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthErrorMessagesTest {

    @Test
    fun `known auth errors have user messages`() {
        assertEquals("Nieprawidłowy e-mail lub hasło.", AuthException.InvalidCredentials.InvalidPassword().toAuthMessage())
        assertEquals("Brak połączenia z internetem. Spróbuj ponownie.", AuthException.NetworkUnavailable().toAuthMessage())
        assertEquals(
            "Potwierdź adres e-mail, klikając link z wiadomości, i zaloguj się ponownie.",
            AuthException.EmailNotConfirmed().toAuthMessage(),
        )
        assertEquals("Zbyt wiele prób. Odczekaj chwilę i spróbuj ponownie.", AuthException.RateLimitExceeded().toAuthMessage())
        assertEquals(
            "Usługa logowania jest chwilowo niedostępna. Spróbuj ponownie później.",
            AuthException.ServiceUnavailable().toAuthMessage(),
        )
    }

    @Test
    fun `unknown errors never expose their technical message`() {
        val technicalMessage = "email send rate exceeded at https://api.example.test/auth token=secret"
        val displayed = IllegalArgumentException(technicalMessage).toAuthMessage()

        assertFalse(displayed.contains(technicalMessage))
        assertEquals("Nie udało się wykonać tej operacji. Spróbuj ponownie później.", displayed)
    }

    @Test
    fun `email check rejects obvious mistakes`() {
        assertTrue(isPlausibleEmail("anna@example.com"))
        assertFalse(isPlausibleEmail("anna@example"))
        assertFalse(isPlausibleEmail("anna example.com"))
    }
}
