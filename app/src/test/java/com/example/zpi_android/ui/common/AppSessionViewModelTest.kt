package com.example.zpi_android.ui.common

import com.example.zpi_android.domain.auth.AuthException
import com.example.zpi_android.domain.auth.AuthState
import com.example.zpi_android.domain.auth.AuthUser
import com.example.zpi_android.ui.testing.FrontendFixtures
import com.example.zpi_android.ui.testing.ViewModelTestRule
import io.mockk.coEvery
import io.mockk.coVerify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppSessionViewModelTest {
    @get:Rule val main = ViewModelTestRule()
    private val fixtures = FrontendFixtures()

    @Test fun followsInitializationLoginAndExternalLogout() = runTest {
        fixtures.user.value = null
        fixtures.authState.value = AuthState.Initializing
        val vm = main.keep(AppSessionViewModel(fixtures.auth))
        runCurrent()
        assertEquals(AppSession.Loading, vm.session.value)
        fixtures.authState.value = AuthState.NotAuthenticated()
        runCurrent()
        assertEquals(AppSession.SignedOut, vm.session.value)
        val user = AuthUser("user")
        fixtures.user.value = user
        runCurrent()
        assertEquals(AppSession.SignedIn(user), vm.session.value)
        fixtures.user.value = null
        runCurrent()
        assertEquals(AppSession.SignedOut, vm.session.value)
    }

    @Test fun keepsAccountVisibleDuringLogoutAndIgnoresDuplicateClick() = runTest {
        val user = fixtures.user.value!!
        val completion = CompletableDeferred<Unit>()
        coEvery { fixtures.auth.signOut() } coAnswers {
            fixtures.user.value = null
            completion.await()
        }
        val vm = main.keep(AppSessionViewModel(fixtures.auth))
        runCurrent()
        vm.signOut()
        vm.signOut()
        runCurrent()
        assertEquals(AppSession.SignedIn(user, isSigningOut = true), vm.session.value)
        coVerify(exactly = 1) { fixtures.auth.signOut() }
        completion.complete(Unit)
        runCurrent()
        assertEquals(AppSession.SignedOut, vm.session.value)
    }

    @Test fun failedLogoutKeepsRestoredAccountAndAllowsRetry() = runTest {
        val user = fixtures.user.value!!
        coEvery { fixtures.auth.signOut() } throws AuthException.PendingChanges()
        val vm = main.keep(AppSessionViewModel(fixtures.auth))
        runCurrent()
        vm.signOut()
        runCurrent()
        assertEquals(AppSession.SignedIn(user), vm.session.value)
        assertNotNull(vm.message.value)
        vm.dismissMessage()
        assertNull(vm.message.value)
        coEvery { fixtures.auth.signOut() } coAnswers { fixtures.user.value = null }
        vm.signOut()
        runCurrent()
        assertEquals(AppSession.SignedOut, vm.session.value)
    }
}
