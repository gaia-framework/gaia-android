package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.ComputerDto
import com.gaiaframework.gaia.core.network.dto.ComputerOperationDto
import com.gaiaframework.gaia.core.network.dto.CreateRunDto
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class ComputerApiContractTest {
    @Test
    fun freshComputerResponseClearsOfflineReason() {
        val ready = """{"id":"qa","name":"Test","status":"ready","placement":{"profileId":"qa"}}"""
        val offline = ready.dropLast(1) + ""","executionAvailability":"recovery_required","executionUnavailableReason":"offline"}"""
        assertEquals("offline", Json.decodeFromString<ComputerDto>(offline).executionUnavailableReason)
        assertEquals(null, Json.decodeFromString<ComputerDto>(ready).executionUnavailableReason)
    }

    @Test
    fun sendsScopedPreferenceOperationAndRetainedWorkspace() = runBlocking {
        MockWebServer().use { server ->
            val api = Retrofit.Builder()
                .baseUrl(server.url("/api/v1/"))
                .addConverterFactory(Json { explicitNulls = false }.asConverterFactory("application/json".toMediaType()))
                .build().create(GaiaApi::class.java)
            server.enqueue(MockResponse().setResponseCode(204))
            api.setComputerPreference(buildJsonObject {
                put("computerId", JsonNull)
                put("conversationId", "qa-chat")
            })
            val preference = server.takeRequest()
            assertEquals("PUT", preference.method)
            assertEquals("/api/v1/computers/preference", preference.path)
            assertEquals("""{"computerId":null,"conversationId":"qa-chat"}""", preference.body.readUtf8())

            server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("""{"id":"qa-computer"}"""))
            api.operateComputer("qa-computer", ComputerOperationDto("start", "123e4567-e89b-12d3-a456-426614174000"))
            val operation = server.takeRequest()
            assertEquals("/api/v1/computers/qa-computer/operations", operation.path)
            assertEquals("""{"action":"start","operationId":"123e4567-e89b-12d3-a456-426614174000"}""", operation.body.readUtf8())

            server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
                .setBody("""{"runId":"parent","conversationId":"qa-chat","status":"queued"}"""))
            api.createRun(CreateRunDto("qa-chat", emptyList(), computerId = "qa-computer", workspaceIds = listOf("retained")))
            val run = server.takeRequest()
            assertEquals("/api/v1/runs", run.path)
            assertEquals(
                """{"conversationId":"qa-chat","content":[],"computerId":"qa-computer","workspaceIds":["retained"]}""",
                run.body.readUtf8(),
            )
        }
    }
}
