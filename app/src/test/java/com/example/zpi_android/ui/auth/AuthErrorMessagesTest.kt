package com.example.zpi_android.ui.auth

import com.example.zpi_android.domain.auth.AuthException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AuthErrorMessagesTest {

    @Test
    fun `rate limit has a short user-safe message`() {
        assertEquals(
            "Zbyt wiele prób wysłania wiadomości. Spróbuj ponownie później.",
            AuthException.RateLimitExceeded().toAuthMessage(),
        )
    }

    @Test
    fun `unknown errors never expose their technical message`() {
        val technicalMessage = "email send rate exceeded at https://api.example.test/auth token=secret"
        val displayed = IllegalArgumentException(technicalMessage).toAuthMessage()

        assertFalse(displayed.contains(technicalMessage))
        assertEquals("Nie udało się wykonać tej operacji. Spróbuj ponownie później.", displayed)
    }
}
