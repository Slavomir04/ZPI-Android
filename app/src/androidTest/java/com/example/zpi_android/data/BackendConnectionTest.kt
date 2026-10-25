package com.example.zpi_android.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.zpi_android.BuildConfig
import com.example.zpi_android.data.integration.grantLocalNetworkPermission
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class BackendConnectionTest {
    private val client = HttpClient(OkHttp) {
        expectSuccess = false
        followRedirects = false
        engine {
            config {
                callTimeout(10, TimeUnit.SECONDS)
                connectTimeout(10, TimeUnit.SECONDS)
                readTimeout(10, TimeUnit.SECONDS)
            }
        }
    }

    @Before
    fun allowLocalNetworkInDebugBuild() {
        grantLocalNetworkPermission()
    }

    @Test
    fun testLocalSupabaseConnection() = runBlocking {
        checkSupabaseConnection(setting("TEST_SUPABASE_URL"), setting("TEST_SUPABASE_ANON_KEY"))
    }

    @Test
    fun testAppSupabaseConnection() = runBlocking {
        checkSupabaseConnection(
            setting("SUPABASE_URL", BuildConfig.SUPABASE_URL),
            setting("SUPABASE_ANON_KEY", BuildConfig.SUPABASE_ANON_KEY),
        )
    }

    @Test
    fun testLocalPowerSyncConnection() = runBlocking {
        checkConnection("${setting("TEST_POWERSYNC_URL").trimEnd('/')}/probes/readiness")
    }

    @Test
    fun testAppPowerSyncConnection() = runBlocking {
        val baseUrl = setting("POWERSYNC_URL", BuildConfig.POWERSYNC_URL).trimEnd('/')
        checkConnection("$baseUrl/probes/readiness")
    }

    @After
    fun closeClient() {
        client.close()
    }

    private suspend fun checkSupabaseConnection(baseUrl: String, anonKey: String) {
        listOf("/auth/v1/health", "/auth/v1/settings", "/rest/v1/").forEach { endpoint ->
            checkConnection("${baseUrl.trimEnd('/')}$endpoint", anonKey)
        }
    }

    private suspend fun checkConnection(url: String, anonKey: String? = null) {
        val response = try {
            client.get(url) {
                if (anonKey != null) {
                    header("apikey", anonKey)
                    bearerAuth(anonKey)
                    header("Accept-Profile", "app")
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw AssertionError(
                "Cannot connect to $url from this Android device. " +
                    "Check the host, ports, debug build and network permissions; see backend/README.md.",
                error,
            )
        }

        println("GET $url -> HTTP ${response.status.value}")
        assertEquals(
            "GET $url failed. Check the backend and anon key in local.properties; see backend/README.md.",
            HttpStatusCode.OK,
            response.status,
        )
    }

    private fun setting(
        name: String,
        value: String? = InstrumentationRegistry.getArguments().getString(name),
    ): String = checkNotNull(value?.trim()?.takeIf { it.isNotBlank() }) {
        "Missing $name. Set it in local.properties and rebuild the APKs; see backend/README.md."
    }
}
