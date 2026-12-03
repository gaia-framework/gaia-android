package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.network.dto.RealtimeModelDto
import com.gaiaframework.gaia.core.network.dto.RealtimeProviderDto
import com.gaiaframework.gaia.core.network.dto.RealtimeVoiceDto
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkRealtimeRepositoryTest {
    @Test
    fun `provider discovery preserves typed model and voice metadata`() {
        val provider =
            RealtimeProviderDto(
                name = "openai",
                defaultModel = "gpt-realtime-2",
                models = listOf(RealtimeModelDto("gpt-realtime-2", "GPT Realtime 2")),
                defaultVoice = "alloy",
                voices =
                    listOf(
                        RealtimeVoiceDto(
                            id = "alloy",
                            displayName = "Alloy",
                            type = "built_in",
                            tone = "balanced",
                            description = "Balanced voice",
                        ),
                    ),
            ).toModel()

        assertEquals("gpt-realtime-2", provider.models.single().id)
        assertEquals("GPT Realtime 2", provider.models.single().displayName)
        assertEquals("alloy", provider.voices.single().id)
        assertEquals("balanced", provider.voices.single().tone)
    }
}
