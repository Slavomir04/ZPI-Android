package com.example.zpi_android.data.integration

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.example.zpi_android.data.powersync.PowerSyncSession
import com.example.zpi_android.data.powersync.ZpiSchema
import com.example.zpi_android.data.powersync.ZpiSupabaseConnector
import com.example.zpi_android.data.powersync.auth.SupabaseAuthRepository
import com.example.zpi_android.data.powersync.device.PowerSyncDeviceRepository
import com.example.zpi_android.data.powersync.exercise.PowerSyncExerciseRepository
import com.example.zpi_android.data.powersync.exercise_data.PowerSyncExerciseDataRepository
import com.example.zpi_android.data.powersync.sync.PowerSyncRepository
import com.example.zpi_android.data.powersync.template.PowerSyncExerciseTemplateRepository
import com.example.zpi_android.domain.auth.AuthState
import com.example.zpi_android.domain.auth.AuthUser
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.auth.SignUpOutcome
import com.example.zpi_android.domain.device.IDeviceRepository
import com.example.zpi_android.domain.exercise.IExerciseDataRepository
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.sync.ISyncRepository
import com.powersync.PowerSyncDatabase
import com.powersync.inMemory
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

/** Each client has its own session/cache. Backend records remain available after a run. */
abstract class LocalBackendIntegrationTest {
    protected val admin by lazy { BackendTestApi(setting("TEST_SUPABASE_URL"), setting("TEST_KEY")) }
    private val clients = mutableListOf<RepositoryTestClient>()

    @Before
    fun requireLocalBackend() = runBlocking {
        grantLocalNetworkPermission()
        requireLocalEndpoint(setting("TEST_POWERSYNC_URL"))
        admin.requireReady()
    }

    protected suspend fun newClient(): RepositoryTestClient {
        val client = RepositoryTestClient(
            supabaseUrl = setting("TEST_SUPABASE_URL"),
            anonKey = setting("TEST_SUPABASE_ANON_KEY"),
            powerSyncUrl = setting("TEST_POWERSYNC_URL"),
        )
        clients += client
        withTimeout(TIMEOUT_MILLIS) {
            client.auth.state.first { it is AuthState.NotAuthenticated }
        }
        return client
    }

    protected fun uniqueId(): String = UUID.randomUUID().toString()

    protected fun uniqueEmail(prefix: String = "user"): String = "$prefix-${uniqueId()}@example.com"

    protected suspend fun eventually(assertion: suspend () -> Unit) {
        val deadline = System.nanoTime() + TIMEOUT_MILLIS * 1_000_000
        while (true) {
            try {
                assertion()
                return
            } catch (error: Throwable) {
                if (error is CancellationException || error !is AssertionError && error !is NoSuchElementException) {
                    throw error
                }
                if (System.nanoTime() >= deadline) throw error
            }
            delay(100)
        }
    }

    protected suspend inline fun <reified T : Throwable> expectFailure(block: suspend () -> Unit): T {
        try {
            block()
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            if (error is T) return error
            throw AssertionError("Expected ${T::class.simpleName}, got ${error::class.simpleName}", error)
        }
        throw AssertionError("Expected ${T::class.simpleName}")
    }

    @After
    fun closeClients(): Unit = runBlocking {
        var failure: Throwable? = null
        for (client in clients.asReversed()) {
            try {
                client.close()
            } catch (error: Throwable) {
                if (failure == null) failure = error else failure.addSuppressed(error)
            }
        }
        clients.clear()
        failure?.let { throw it }
    }

    private fun setting(name: String): String = checkNotNull(
        InstrumentationRegistry.getArguments().getString(name)?.takeIf { it.isNotBlank() },
    ) { "Missing $name. Run python scripts/configure_integration_tests.py and rebuild the test APK." }

    companion object {
        const val PASSWORD = "Integration-password-123!"
        const val TIMEOUT_MILLIS = 60_000L
    }
}

class RepositoryTestClient(supabaseUrl: String, anonKey: String, powerSyncUrl: String) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val databaseScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val preferencesName = "integration-${UUID.randomUUID()}"

    val supabase: SupabaseClient = createSupabaseClient(supabaseUrl, anonKey) {
        install(Auth) {
            sessionManager = MemorySessionManager()
            enableLifecycleCallbacks = false
            alwaysAutoRefresh = false
            retryDelay = 250.milliseconds
        }
        install(Postgrest) { defaultSchema = "app" }
    }
    val database: PowerSyncDatabase = PowerSyncDatabase.inMemory(ZpiSchema, databaseScope)
    val session = PowerSyncSession(
        database,
        ZpiSupabaseConnector(supabase, powerSyncUrl),
        context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE),
    )
    val auth: IAuthRepository = SupabaseAuthRepository(supabase, session, scope)
    val templates: IExerciseTemplateRepository = PowerSyncExerciseTemplateRepository(database, auth)
    val exercises: IExerciseRepository = PowerSyncExerciseRepository(database, auth)
    val exerciseData: IExerciseDataRepository = PowerSyncExerciseDataRepository(database, auth)
    val devices: IDeviceRepository = PowerSyncDeviceRepository(database)
    val sync: ISyncRepository = PowerSyncRepository(database, scope)

    suspend fun signUp(): AuthUser {
        val email = "integration-${UUID.randomUUID()}@example.com"
        check(auth.signUp(email, LocalBackendIntegrationTest.PASSWORD) == SignUpOutcome.SignedIn) {
            "Local Docker Auth must have GOTRUE_MAILER_AUTOCONFIRM=true."
        }
        return checkNotNull(auth.user.value)
    }

    suspend fun awaitSync() {
        withTimeout(LocalBackendIntegrationTest.TIMEOUT_MILLIS) {
            database.waitForFirstSync()
            while (database.getCrudBatch(limit = 1) != null || database.currentStatus.uploading) delay(50)
            sync.syncState.first { it.connected && it.hasSynced }
        }
    }

    suspend fun signOut() {
        awaitSync()
        auth.signOut()
    }

    suspend fun close(): Unit = withContext(NonCancellable) {
        var failure: Throwable? = null
        suspend fun release(block: suspend () -> Unit) {
            try {
                withTimeout(15_000) { block() }
            } catch (error: Throwable) {
                if (failure == null) failure = error else failure.addSuppressed(error)
            }
        }
        release { scope.coroutineContext[Job]?.cancelAndJoin() }
        release { database.close() }
        release { supabase.close() }
        release { databaseScope.coroutineContext[Job]?.cancelAndJoin() }
        release { context.deleteSharedPreferences(preferencesName) }
        failure?.let { throw it }
    }
}
