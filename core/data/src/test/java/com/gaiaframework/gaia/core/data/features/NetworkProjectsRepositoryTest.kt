package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.Project
import com.gaiaframework.gaia.core.model.ProjectDraft
import com.gaiaframework.gaia.core.network.ProjectDto
import com.gaiaframework.gaia.core.network.ProjectsApi
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.ResponseBody.Companion.asResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NetworkProjectsRepositoryTest {
    @Test
    fun documentStreamChecksDeclaredAndActualSize() = runBlocking {
        fun body(data: String, length: Long) =
            okio.Buffer().writeUtf8(data).asResponseBody(null, length)

        val atLimit = body("abcd", -1).readBoundedBytes(4, "too large")
        assertEquals("abcd", atLimit.decodeToString())
        for (length in listOf(-1L, 1L, 5L)) {
            val failure = runCatching { body("abcde", length).readBoundedBytes(4, "too large") }.exceptionOrNull()
            assertEquals("too large", failure?.message)
        }
    }

    @Test
    fun clearingAssistantRetainsImmutableMemoryModeAndChecksRevision() = runBlocking {
        val api = mockk<ProjectsApi>()
        val body = slot<JsonObject>()
        coEvery { api.patch("project", capture(body)) } returns
            ProjectDto(id = "project", name = "Updated", revision = 8, memoryMode = "project-only")
        val original = Project("project", "Original", "", "project-only", false, 7, "assistant")
        val updated =
            NetworkProjectsRepository(api)
                .save(original, ProjectDraft("Updated", "", "default", null))

        assertEquals(JsonPrimitive(7), body.captured["expectedRevision"])
        assertEquals(JsonNull, body.captured["defaultAssistantId"])
        assertFalse(body.captured.containsKey("memoryMode"))
        assertEquals("project-only", updated.memoryMode)
    }
}
