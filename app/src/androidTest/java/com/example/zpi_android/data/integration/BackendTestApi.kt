package com.example.zpi_android.data.integration

import com.example.zpi_android.domain.auth.AuthUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.UUID

/** Uses the local admin key only to arrange fixtures and verify server state. */
class BackendTestApi(private val endpoint: String, private val testKey: String) {
    init {
        requireLocalEndpoint(endpoint)
        require(testKey.isNotBlank()) { "Set TEST_KEY in local.properties." }
    }

    suspend fun createUser(
        email: String = "integration-${UUID.randomUUID()}@example.com",
        password: String = LocalBackendIntegrationTest.PASSWORD,
        emailConfirmed: Boolean = true,
    ): AuthUser {
        val user = request("POST", "/auth/v1/admin/users", buildJsonObject {
            put("email", email)
            put("password", password)
            put("email_confirm", emailConfirmed)
        }).jsonObject
        return AuthUser(user.getValue("id").jsonPrimitive.content, user.getValue("email").jsonPrimitive.content)
    }

    suspend fun updateUser(userId: String, email: String) {
        request("PUT", "/auth/v1/admin/users/${encode(userId)}", buildJsonObject {
            put("email", email)
            put("email_confirm", true)
        })
    }

    suspend fun insert(table: String, row: JsonObject) {
        request("POST", tablePath(table), row)
    }

    suspend fun update(table: String, id: String, patch: JsonObject) {
        request("PATCH", "${tablePath(table)}?id=${encode("eq.$id")}", patch)
    }

    suspend fun delete(table: String, id: String) {
        request("DELETE", "${tablePath(table)}?id=${encode("eq.$id")}")
    }

    suspend fun rows(table: String, filters: Map<String, String> = emptyMap()): List<JsonObject> {
        val query = filters.entries.joinToString("&") { (name, value) -> "${encode(name)}=${encode(value)}" }
        val path = tablePath(table) + if (query.isEmpty()) "" else "?$query"
        return (request("GET", path) as JsonArray).map { it.jsonObject }
    }

    suspend fun requireReady() {
        request("GET", "/auth/v1/health")
        rows("DEVICE", mapOf("limit" to "0"))
    }

    private suspend fun request(method: String, path: String, body: JsonObject? = null): JsonElement =
        withContext(Dispatchers.IO) {
            val connection = URI(endpoint.trimEnd('/') + path).toURL().openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("apikey", testKey)
                connection.setRequestProperty("Authorization", "Bearer $testKey")
                connection.setRequestProperty("Accept-Profile", "app")
                connection.setRequestProperty("Content-Profile", "app")
                if (body != null) {
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.doOutput = true
                    connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(body.toString()) }
                }
                val status = connection.responseCode
                val response = (if (status in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                check(status in 200..299) {
                    "$method $path returned HTTP $status: ${response.replace(testKey, "<redacted>")}"
                }
                if (response.isBlank()) JsonNull else Json.parseToJsonElement(response)
            } finally {
                connection.disconnect()
            }
        }

    private fun tablePath(table: String): String {
        require(table in setOf("DEVICE", "EXERCISE_TEMPLATE", "EXERCISE_TEMPLATE_DEVICE", "EXERCISE", "DATA"))
        return "/rest/v1/$table"
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
}

internal fun requireLocalEndpoint(endpoint: String) {
    val uri = URI(endpoint)
    require(uri.scheme == "http" && uri.host in setOf("10.0.2.2", "127.0.0.1", "localhost")) {
        "Integration tests require a local Docker endpoint in local.properties."
    }
}
