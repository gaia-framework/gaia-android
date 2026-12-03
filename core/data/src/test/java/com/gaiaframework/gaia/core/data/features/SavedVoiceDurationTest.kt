package com.gaiaframework.gaia.core.data.features

import android.content.Context
import com.gaiaframework.gaia.core.domain.features.RealtimeRepository
import com.gaiaframework.gaia.core.network.VoiceApi
import com.gaiaframework.gaia.core.network.dto.VoiceSessionSnapshotDto
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class SavedVoiceDurationTest {
    private val api = mockk<VoiceApi>()
    private val repository = NetworkVoiceRepository(api, mockk<RealtimeRepository>(), mockk<Context>())
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun finalProviderUsageSurvivesSavedSessionReadback() =
        runBlocking {
            assertEquals(15L, readDuration(""""usageSeconds":15,"startedAt":1000,"updatedAt":19000"""))
            assertEquals(0L, readDuration(""""usageSeconds":0,"startedAt":1000,"updatedAt":19000"""))
            assertEquals(15L, readDuration(""""usageSeconds":15.9"""))
        }

    @Test
    fun olderSessionsUseSavedTimingWithoutRequiringNewFields() =
        runBlocking {
            assertEquals(18L, readDuration(""""startedAt":1000,"updatedAt":19000"""))
            assertEquals(18L, readDuration(""""usageSeconds":-1,"startedAt":1000,"updatedAt":19000"""))
            assertEquals(0L, readDuration(""""updatedAt":19000"""))
            assertEquals(0L, readDuration(""""startedAt":19000,"updatedAt":1000"""))
            assertEquals(0L, readDuration(""""startedAt":-1,"updatedAt":19000"""))
            assertEquals(0L, readDuration(""""legacy":true"""))
        }

    private suspend fun readDuration(fields: String): Long {
        val response =
            json.decodeFromString<VoiceSessionSnapshotDto>(
                """{"session":{"sessionId":"saved","conversationId":"conversation","status":"closed","epoch":1,"generation":1,$fields}}""",
            )
        coEvery { api.session("saved") } returns response

        return repository.session("saved").durationSeconds
    }
}
