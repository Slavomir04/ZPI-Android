package com.example.zpi_android.data.integration

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.zpi_android.domain.auth.AuthException
import com.example.zpi_android.domain.auth.AuthState
import com.example.zpi_android.domain.auth.AuthUser
import com.example.zpi_android.domain.auth.SignUpOutcome
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.Stop
import com.powersync.db.getString
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Instant

@RunWith(AndroidJUnit4::class)
class SupabaseAuthRepositoryIntegrationTest : LocalBackendIntegrationTest() {

    @Test
    fun shouldStartWithoutAuthenticatedUser() = runBlocking {
        val client = newClient()

        assertNull(client.auth.user.value)
        assertTrue(client.auth.state.value is AuthState.NotAuthenticated)
        assertNull(client.session.cachedUser())
    }

    @Test
    fun shouldSignInAndCacheUserWhenRegisteringWithTrimmedEmail() = runBlocking {
        val client = newClient()
        val email = uniqueEmail()

        val outcome = client.auth.signUp("  $email  ", PASSWORD)

        assertEquals(SignUpOutcome.SignedIn, outcome)
        val user = checkNotNull(client.auth.user.value)
        assertFalse(user.id.isBlank())
        assertEquals(email, user.email)
        assertEquals(user, client.session.cachedUser())
        assertEquals(
            AuthState.Authenticated(
                source = AuthState.Authenticated.SessionSource.SignUp,
                mode = AuthState.Authenticated.Mode.Online,
            ),
            client.auth.state.value,
        )
    }

    @Test
    fun shouldSignInExistingUserWithTrimmedEmail() = runBlocking {
        val user = admin.createUser()
        val client = newClient()

        client.auth.signIn("  ${user.email}  ", PASSWORD)

        assertEquals(user, client.auth.user.value)
        assertEquals(user, client.session.cachedUser())
        assertEquals(
            AuthState.Authenticated(
                source = AuthState.Authenticated.SessionSource.SignIn,
                mode = AuthState.Authenticated.Mode.Online,
            ),
            client.auth.state.value,
        )
    }

    @Test
    fun shouldRejectInvalidPasswordWithoutSigningIn() = runBlocking {
        val user = admin.createUser()
        val client = newClient()

        expectFailure<AuthException.InvalidCredentials.InvalidPassword> {
            client.auth.signIn(checkNotNull(user.email), "incorrect-$PASSWORD")
        }

        assertNull(client.auth.user.value)
        assertTrue(client.auth.state.value is AuthState.NotAuthenticated)
        assertNull(client.session.cachedUser())
    }

    @Test
    fun shouldRejectSigningInWithUnconfirmedEmail() = runBlocking {
        val user = admin.createUser(emailConfirmed = false)
        val client = newClient()

        expectFailure<AuthException.EmailNotConfirmed> {
            client.auth.signIn(checkNotNull(user.email), PASSWORD)
        }

        assertNull(client.auth.user.value)
        assertTrue(client.auth.state.value is AuthState.NotAuthenticated)
    }

    @Test
    fun shouldRejectSigningInUnknownUser() = runBlocking {
        val client = newClient()

        expectFailure<AuthException.InvalidCredentials> {
            client.auth.signIn(uniqueEmail("unknown"), PASSWORD)
        }

        assertNull(client.auth.user.value)
        assertTrue(client.auth.state.value is AuthState.NotAuthenticated)
    }

    @Test
    fun shouldRejectRegisteringWithInvalidEmail() = runBlocking {
        val client = newClient()

        expectFailure<AuthException.InvalidCredentials.InvalidEmail> {
            client.auth.signUp("invalid-email", PASSWORD)
        }

        assertNull(client.auth.user.value)
        assertTrue(client.auth.state.value is AuthState.NotAuthenticated)
    }

    @Test
    fun shouldRejectRegisteringWithWeakPassword() = runBlocking {
        val client = newClient()

        expectFailure<AuthException.WeakPassword> {
            client.auth.signUp(uniqueEmail(), "123")
        }

        assertNull(client.auth.user.value)
        assertTrue(client.auth.state.value is AuthState.NotAuthenticated)
    }

    @Test
    fun shouldRejectRegisteringAlreadyRegisteredEmail() = runBlocking {
        val user = admin.createUser()
        val client = newClient()

        expectFailure<AuthException.EmailAlreadyRegistered> {
            client.auth.signUp(checkNotNull(user.email), PASSWORD)
        }

        assertNull(client.auth.user.value)
        assertTrue(client.auth.state.value is AuthState.NotAuthenticated)
    }

    @Test
    fun shouldKeepCurrentUserWhenSigningInWithoutSigningOut() = runBlocking {
        val client = newClient()
        val currentUser = client.signUp()
        val anotherUser = admin.createUser()

        expectFailure<IllegalStateException> {
            client.auth.signIn(checkNotNull(anotherUser.email), PASSWORD)
        }

        assertEquals(currentUser, client.auth.user.value)
        assertEquals(currentUser, client.session.cachedUser())
        assertTrue(client.auth.state.value is AuthState.Authenticated)
    }

    @Test
    fun shouldKeepCurrentUserWhenRegisteringWithoutSigningOut() = runBlocking {
        val client = newClient()
        val currentUser = client.signUp()

        expectFailure<IllegalStateException> {
            client.auth.signUp(uniqueEmail(), PASSWORD)
        }

        assertEquals(currentUser, client.auth.user.value)
        assertEquals(currentUser, client.session.cachedUser())
        assertTrue(client.auth.state.value is AuthState.Authenticated)
    }

    @Test
    fun shouldClearUserAndLocalCacheWhenSigningOut() = runBlocking {
        val client = newClient()
        val user = client.signUp()
        client.awaitSync()
        val template = templateFor(user)
        client.templates.upsert(template)
        client.awaitSync()
        assertNotNull(client.templates.getById(template.id))

        client.auth.signOut()

        assertNull(client.auth.user.value)
        assertEquals(AuthState.NotAuthenticated(isSignOut = true), client.auth.state.value)
        assertNull(client.session.cachedUser())
        assertTrue(
            client.database.getAll(
                "SELECT id FROM EXERCISE_TEMPLATE WHERE id = ?",
                listOf(template.id),
            ) { it.getString("id") }.isEmpty(),
        )
        assertNull(client.database.getCrudBatch(limit = 1))
    }

    @Test
    fun shouldRejectSigningOutWithoutAuthenticatedUser() = runBlocking {
        val client = newClient()

        expectFailure<AuthException.NotAuthenticated> {
            client.auth.signOut()
        }

        assertNull(client.auth.user.value)
        assertTrue(client.auth.state.value is AuthState.NotAuthenticated)
    }

    @Test
    fun shouldKeepUserAndPendingChangesWhenSigningOutBeforeUpload() = runBlocking {
        val client = newClient()
        val user = client.signUp()
        client.awaitSync()
        client.session.restoreOfflineUser()
        val template = templateFor(user)
        client.templates.upsert(template)
        assertNotNull(client.database.getCrudBatch(limit = 1))

        expectFailure<AuthException.PendingChanges> {
            client.auth.signOut()
        }

        assertEquals(user, client.auth.user.value)
        assertEquals(user, client.session.cachedUser())
        assertTrue(client.auth.state.value is AuthState.Authenticated)
        assertEquals(template, client.templates.getById(template.id))
        assertNotNull(client.database.getCrudBatch(limit = 1))

        client.session.activate(user)
        client.awaitSync()
        client.signOut()
    }

    @Test
    fun shouldUpdateUserWhenReloginAfterEmailChange() = runBlocking {
        val client = newClient()
        val previousUser = client.signUp()
        client.signOut()
        val updatedEmail = uniqueEmail("updated")
        admin.updateUser(previousUser.id, updatedEmail)

        client.auth.signIn(updatedEmail, PASSWORD)

        val expectedUser = AuthUser(previousUser.id, updatedEmail)
        assertEquals(expectedUser, client.auth.user.value)
        assertEquals(expectedUser, client.session.cachedUser())
        assertTrue(client.auth.state.value is AuthState.Authenticated)
    }

    @Test
    fun shouldHidePreviousUsersDataWhenSigningInAnotherAccount() = runBlocking {
        val client = newClient()
        val previousUser = client.signUp()
        client.awaitSync()
        val previousTemplate = templateFor(previousUser)
        client.templates.upsert(previousTemplate)
        client.signOut()
        val anotherUser = admin.createUser()
        val markerId = uniqueId()
        admin.insert("DEVICE", buildJsonObject {
            put("id", markerId)
            put("name", "Account switch sync marker")
            put("firmware_version", "1.0.0")
        })

        client.auth.signIn(checkNotNull(anotherUser.email), PASSWORD)
        client.awaitSync()
        eventually { assertNotNull(client.devices.getById(markerId)) }

        assertEquals(anotherUser, client.auth.user.value)
        assertEquals(anotherUser, client.session.cachedUser())
        assertNull(client.templates.getById(previousTemplate.id))
        assertTrue(
            client.database.getAll(
                "SELECT id FROM EXERCISE_TEMPLATE WHERE user_id = ?",
                listOf(previousUser.id),
            ) { it.getString("id") }.isEmpty(),
        )
    }

    @Test
    fun shouldAcceptPasswordResetForUnknownEmailWithoutChangingCurrentUser() = runBlocking {
        val client = newClient()
        val user = client.signUp()
        val previousState = client.auth.state.value

        client.auth.sendPasswordReset("  ${uniqueEmail("unknown")}  ")

        assertEquals(user, client.auth.user.value)
        assertEquals(user, client.session.cachedUser())
        assertEquals(previousState, client.auth.state.value)
    }

    private fun templateFor(user: AuthUser) = ExerciseTemplate(
        id = UUID.randomUUID().toString(),
        userId = user.id,
        name = "Auth integration test",
        sequenceJson = listOf(Stop(timeMillis = 100)),
        createdAt = Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds()),
    )
}
