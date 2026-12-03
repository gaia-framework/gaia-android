package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.di.AuthenticatedApiProviders
import com.gaiaframework.gaia.core.network.di.NetworkProviders
import com.gaiaframework.gaia.core.network.dto.DeviceRuleEffectDto
import com.gaiaframework.gaia.core.network.dto.SaveDeviceEventRuleDto
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import retrofit2.Retrofit

class DeviceRuleWriteContractTest {
    @Test fun `clearing a device and condition sends null through the actual scoped converter`() =
        runBlocking {
            MockWebServer().use { server ->
                val json = NetworkProviders.json()
                val api =
                    AuthenticatedApiProviders.connectedDeviceApi(
                        Retrofit.Builder().baseUrl(server.url("/api/v1/")).build(),
                        json,
                        OkHttpClient(),
                    )
                server.enqueue(
                    MockResponse().setBody(
                        """{"rule":{"id":"owned","name":"Fixture","enabled":true,
                "eventType":"motion","cooldownSeconds":30,"failureBackoffSeconds":60,"hourlyAttemptLimit":12,
                "effects":[{"type":"notify"}]}}""",
                    ),
                )
                api.updateEventRule(
                    "owned",
                    SaveDeviceEventRuleDto(
                        name = "Fixture",
                        enabled = true,
                        deviceId = null,
                        condition = null,
                        eventType = "motion",
                        cooldownSeconds = 30,
                        failureBackoffSeconds = 60,
                        hourlyAttemptLimit = 12,
                        effects = listOf(DeviceRuleEffectDto(type = "notify")),
                    ),
                )
                val request = server.takeRequest()
                val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
                assertEquals("PATCH", request.method)
                assertEquals(JsonNull, body["deviceId"])
                assertEquals(JsonNull, body["condition"])
                assertEquals(JsonPrimitive("motion"), body["eventType"])
                assertFalse(body.containsKey("action"))
                assertEquals(1, server.requestCount)
            }
        }
}
