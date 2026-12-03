package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.ScheduledTask
import com.gaiaframework.gaia.core.model.ScheduledTaskDraft
import com.gaiaframework.gaia.core.model.TaskRepeat
import com.gaiaframework.gaia.core.network.ScheduledTaskApi
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDateTime

class ScheduledTaskRepositoryTest {
    private val payload =
        Json
            .parseToJsonElement(
                """{"kind":"run","content":[{"type":"text","text":"Original"}],"instructions":"Keep","maxSteps":12}""",
            ).jsonObject

    private val original =
        ScheduledTask(
            "task",
            "active",
            "run",
            "America/New_York",
            "2030-11-03T05:30:00Z",
            null,
            "2030-11-03T05:30:00Z",
            null,
            "dedicated_conversation",
            payload,
            null,
        )

    @Test
    fun `create omits default model and separates destination from conversation`() {
        val draft = ScheduledTaskDraft(text = "Reminder", localTime = LocalDateTime.of(2030, 2, 1, 9, 0))

        val dedicated = createBody(draft)
        val existing = createBody(draft.copy(existingConversation = true, conversationId = "conversation"))

        assertFalse(dedicated.containsKey("conversationId"))
        assertFalse(dedicated.getValue("payload").jsonObject.containsKey("model"))
        assertEquals("\"conversation\"", existing["conversationId"].toString())
        assertEquals("\"reply_to_origin\"", existing["conversationRoutingPolicy"].toString())
    }

    @Test
    fun `text edits preserve advanced settings and concurrent schedule`() {
        val latest = original.copy(dueAt = "2030-11-03T06:30:00Z")
        val draft = ScheduledTaskDraft.from(original).copy(text = "Edited")

        val result = taskUpdate(original, latest, draft)

        assertFalse(result.containsKey("schedule"))
        assertEquals(payload["instructions"], result["payload"]?.jsonObject?.get("instructions"))
        assertEquals(payload["maxSteps"], result["payload"]?.jsonObject?.get("maxSteps"))
    }

    @Test
    fun `schedule edits reject hidden DST and subsecond changes`() {
        val draft = ScheduledTaskDraft.from(original).copy(localTime = LocalDateTime.of(2030, 11, 4, 9, 0))

        listOf("2030-11-03T06:30:00Z", "2030-11-03T05:30:00.001Z").forEach { changed ->
            assertThrows(IllegalStateException::class.java) {
                taskUpdate(original, original.copy(dueAt = changed), draft)
            }
        }
    }

    @Test
    fun `unchanged draft does not rewrite persisted schedule`() {
        assertEquals(emptyMap<String, Any>(), taskUpdate(original, original, ScheduledTaskDraft.from(original)))
    }

    @Test
    fun `weekdays use six field cron and invalid destinations are rejected`() {
        val draft = ScheduledTaskDraft(text = "Morning", localTime = LocalDateTime.of(2030, 2, 1, 9, 15), repeat = TaskRepeat.WEEKDAYS)

        assertEquals("0 15 9 * * 1-5", draft.recurrence())
        assertThrows(IllegalArgumentException::class.java) { draft.copy(existingConversation = true).validate() }
        assertThrows(IllegalArgumentException::class.java) { draft.copy(timezone = "invalid").validate() }
    }

    @Test
    fun `cancelled refresh before update never mutates or retries`() =
        runTest {
            val api = mockk<ScheduledTaskApi>()
            coEvery { api.task(original.id) } throws CancellationException()
            val repository = NetworkScheduledTaskRepository(api)

            try {
                repository.save(original, ScheduledTaskDraft.from(original).copy(text = "Edited"))
                throw AssertionError("Expected cancellation")
            } catch (_: CancellationException) {
                coVerify(exactly = 1) { api.task(original.id) }
                coVerify(exactly = 0) { api.update(any(), any()) }
            }
        }
}
