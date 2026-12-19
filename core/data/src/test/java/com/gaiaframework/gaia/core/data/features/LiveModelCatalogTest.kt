package com.gaiaframework.gaia.core.data.features

import android.content.Context
import com.gaiaframework.gaia.core.domain.features.RealtimeRepository
import com.gaiaframework.gaia.core.model.resolveVoiceModel
import com.gaiaframework.gaia.core.network.VoiceApi
import com.gaiaframework.gaia.core.network.dto.VoiceCatalogDto
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveModelCatalogTest {
    @Test
    fun optionalVideoAndTextAreIndependentAndProviderDefaultsSurvive() =
        runBlocking {
            val api = mockk<VoiceApi>()
            val catalog =
                """
                {"models":[
                  {"id":"google:gemini-live-duplex-1","displayName":"Duplex","provider":"google",
                   "providerModel":"gemini-live-duplex-1","runtime":"live","protocolVersion":1,
                   "websocketRoute":"/live","availability":{"configured":true},
                   "capabilities":{"continuousVideo":true,"textContext":false,"delegationModes":["client"]}},
                  {"id":"google:gemini-live-1","displayName":"Live","provider":"google","providerModel":"gemini-live-1",
                   "runtime":"live","protocolVersion":1,"websocketRoute":"/live","isDefault":true,"defaultVoice":"Kore",
                   "availability":{"configured":true},"capabilities":{"continuousVideo":true,"textContext":true}},
                  {"id":"meta:muse-realtime-voice-1.0","displayName":"Muse Realtime Voice","provider":"meta",
                   "providerModel":"muse-realtime-voice-1.0","runtime":"live","protocolVersion":1,"websocketRoute":"/live",
                   "availability":{"configured":true},"defaultDelegationMode":"client",
                   "capabilities":{"delegatedWork":true,"delegationModes":["client","responses"]}},
                  {"id":"openai:gpt-live-1","displayName":"GPT-Live","provider":"openai","providerModel":"gpt-live-1",
                   "runtime":"live","protocolVersion":1,"websocketRoute":"/live","availability":{"configured":true}},
                  {"id":"openai:gpt-live-1.1","displayName":"GPT Live 1.1","provider":"openai","providerModel":"gpt-live-1.1",
                   "defaultDelegationMode":"client","runtime":"live","protocolVersion":1,"websocketRoute":"/live","availability":{"configured":true}},
                  {"id":"openai:gpt-live-1.2","displayName":"GPT Live 1.2","provider":"openai","providerModel":"gpt-live-1.2",
                   "runtime":"live","protocolVersion":1,"websocketRoute":"/live","availability":{"configured":true},"isDefault":true,
                   "capabilities":{"continuousVideo":true,"textContext":true,"videoStreamFps":30,"delegationModes":["client","responses"]}},
                  {"id":"azure:gpt-live-1.1","displayName":"GPT Live 1.1","provider":"azure","providerModel":"gpt-live-1.1",
                   "defaultDelegationMode":"client","runtime":"live","protocolVersion":1,"websocketRoute":"/live","availability":{"configured":true}}
                ]}
                """.trimIndent()
            coEvery { api.models() } returns Json.decodeFromString<VoiceCatalogDto>(catalog)

            val repository = NetworkVoiceRepository(api, mockk<RealtimeRepository>(), mockk<Context>())
            val models = repository.models()
            assertEquals("gemini-live-1", resolveVoiceModel(models, "google", "")?.providerModel)
            assertEquals("Kore", models[1].defaultVoice)
            assertTrue(models[1].continuousVideo && models[1].textContext)
            assertTrue(models.first().continuousVideo)
            assertFalse(models.first().textContext)
            assertEquals(listOf("client"), models.first().delegationModes)
            assertEquals("openai:gpt-live-1.2", resolveVoiceModel(models, "openai", "")?.id)
            assertEquals("openai:gpt-live-1.1", resolveVoiceModel(models, "openai", "gpt-live-1.1")?.id)
            val camera = requireNotNull(resolveVoiceModel(models, "openai", "gpt-live-1.2"))
            assertTrue(camera.continuousVideo && camera.textContext)
            assertEquals(30, camera.videoStreamFps)
            assertTrue(models.filter { it != camera }.all { it.videoStreamFps == null })
            assertEquals(listOf("client", "responses"), camera.delegationModes)
            assertEquals("openai:gpt-live-1", resolveVoiceModel(models, "openai", "gpt-live-1")?.id)
            assertEquals("azure:gpt-live-1.1", resolveVoiceModel(models, "azure", "gpt-live-1.1")?.id)
            assertEquals(null, resolveVoiceModel(models, "azure", "gemini-live-1"))
            assertEquals("client", models.first().resolveDelegationMode("responses"))
            models.filter { it.provider != "google" && it != camera }.forEach {
                assertFalse(it.continuousVideo)
                assertTrue(it.textContext)
                val choices = if (it.providerModel == "gpt-live-1") emptyList() else listOf("client", "responses")
                assertEquals(choices, it.delegationModes)
                assertEquals(null, it.resolveDelegationMode(null))
                assertEquals(null, it.resolveDelegationMode("unknown"))
                choices.forEach { mode -> assertEquals(mode, it.resolveDelegationMode(mode)) }
            }
        }
}
