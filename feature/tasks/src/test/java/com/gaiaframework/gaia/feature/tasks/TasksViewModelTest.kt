package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.features.ScheduledTaskRepository
import com.gaiaframework.gaia.core.model.ScheduledTask
import com.gaiaframework.gaia.core.model.ScheduledTaskDraft
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TasksViewModelTest {
    @get:Rule val dispatcher = MainDispatcherRule()
    private val repository = mockk<ScheduledTaskRepository>()
    private val conversations = mockk<ConversationRepository>()

    @Test
    fun `saving blocks duplicate submissions and closes only after success`() =
        runTest(dispatcher.dispatcher) {
            val completion = CompletableDeferred<ScheduledTask>()
            coEvery { conversations.conversations() } returns emptyList()
            coEvery { repository.tasks() } returns emptyList()
            coEvery { repository.save(null, any()) } coAnswers { completion.await() }
            val model = TasksViewModel(repository, conversations)
            model.edit()
            model.draft(ScheduledTaskDraft(text = "Reminder"))

            model.save()
            model.save()
            model.close()
            runCurrent()

            assertTrue(model.state.value.busy)
            assertNotNull(model.state.value.draft)
            coVerify(exactly = 1) { repository.save(null, any()) }

            completion.complete(task())
            advanceUntilIdle()

            assertFalse(model.state.value.busy)
            assertNull(model.state.value.draft)
        }

    @Test
    fun `failure retains draft without exposing upstream response`() =
        runTest(dispatcher.dispatcher) {
            coEvery { conversations.conversations() } returns emptyList()
            coEvery { repository.save(null, any()) } throws java.io.IOException("sensitive upstream body")
            val model = TasksViewModel(repository, conversations)
            model.edit()
            model.draft(ScheduledTaskDraft(text = "Reminder"))

            model.save()
            advanceUntilIdle()

            assertNotNull(model.state.value.draft)
            assertFalse(model.state.value.busy)
            assertFalse(
                model.state.value.error
                    .orEmpty()
                    .contains("sensitive"),
            )
        }

    @Test
    fun `refresh recovers loading errors without erasing draft validation`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.tasks() } throws java.io.IOException("offline")
            val model = TasksViewModel(repository, conversations)

            model.refresh()
            advanceUntilIdle()
            assertNotNull(model.state.value.loadError)

            coEvery { repository.tasks() } returns emptyList()
            model.refresh()
            advanceUntilIdle()

            assertNull(model.state.value.loadError)
            assertFalse(model.state.value.loading)
        }

    @Test
    fun `failed tasks are history not paused`() {
        assertTrue(TaskFilter.HISTORY.matches("failed"))
        assertFalse(TaskFilter.PAUSED.matches("failed"))
        assertFalse(TaskFilter.UPCOMING.matches("completed"))
    }

    @Test fun `refresh updates open details and removes externally deleted selection`() =
        runTest(dispatcher.dispatcher) {
            val original = task()
            coEvery { repository.executions(original.id) } returns emptyList()
            val model = TasksViewModel(repository, conversations)
            model.details(original)
            advanceUntilIdle()
            val completed = original.copy(status = "completed", conversationId = "delivered")
            coEvery { repository.tasks() } returns listOf(completed)
            model.refresh()
            advanceUntilIdle()
            assertEquals(completed, model.state.value.selected)
            coEvery { repository.tasks() } returns emptyList()
            model.refresh()
            advanceUntilIdle()
            assertNull(model.state.value.selected)
        }

    @Test fun `acknowledged creates and edits survive failed list reads`() =
        runTest(dispatcher.dispatcher) {
            coEvery { conversations.conversations() } returns emptyList()
            coEvery { repository.tasks() } throws java.io.IOException("offline")
            val model = TasksViewModel(repository, conversations)
            val created = task()
            coEvery { repository.save(null, any()) } returns created
            model.edit()
            model.save()
            advanceUntilIdle()
            assertEquals(listOf(created), model.state.value.tasks)
            assertNotNull(model.state.value.loadError)
            assertNull(model.state.value.draft)

            val edited = created.copy(timezone = "Europe/London")
            coEvery { repository.save(created, any()) } returns edited
            model.edit(created)
            model.save()
            advanceUntilIdle()
            assertEquals(listOf(edited), model.state.value.tasks)
            assertNull(model.state.value.draft)
            coVerify(exactly = 2) { repository.save(any(), any()) }
        }

    @Test fun `acknowledged management operations survive failed list reads`() =
        runTest(dispatcher.dispatcher) {
            val original = task()
            val unrelated = task().copy(id = "unrelated")
            coEvery { repository.tasks() } returns listOf(original, unrelated)
            coEvery { repository.pause(original.id) } returns Unit
            coEvery { repository.cancel(original.id) } returns Unit
            coEvery { repository.delete(original.id) } returns Unit
            val model = TasksViewModel(repository, conversations)
            model.refresh()
            advanceUntilIdle()
            coEvery { repository.tasks() } throws java.io.IOException("offline")
            model.operate(original, TaskOperation.PAUSE)
            advanceUntilIdle()
            assertEquals(
                "paused",
                model.state.value.tasks
                    .first()
                    .status,
            )
            model.operate(original, TaskOperation.CANCEL)
            advanceUntilIdle()
            assertEquals(
                "cancelled",
                model.state.value.tasks
                    .first()
                    .status,
            )
            model.operate(original, TaskOperation.DELETE)
            advanceUntilIdle()
            assertEquals(listOf(unrelated), model.state.value.tasks)
            coVerify(exactly = 1) { repository.pause(original.id) }
            coVerify(exactly = 1) { repository.cancel(original.id) }
            coVerify(exactly = 1) { repository.delete(original.id) }
        }

    @Test fun `resume retains the recomputed server schedule when refresh fails`() =
        runTest(dispatcher.dispatcher) {
            val paused = task().copy(status = "paused")
            val resumed = paused.copy(status = "active", nextTriggerAt = "2030-02-01T12:00:00Z")
            coEvery { repository.tasks() } returns listOf(paused)
            coEvery { repository.resume(paused.id) } returns resumed
            val model = TasksViewModel(repository, conversations)
            model.refresh()
            advanceUntilIdle()
            coEvery { repository.tasks() } throws java.io.IOException("offline")
            model.operate(paused, TaskOperation.RESUME)
            advanceUntilIdle()
            assertEquals(listOf(resumed), model.state.value.tasks)
            assertNotNull(model.state.value.loadError)
            coVerify(exactly = 1) { repository.resume(paused.id) }
        }

    @Test fun `pending polling cannot overwrite an acknowledged deletion`() =
        runTest(dispatcher.dispatcher) {
            val original = task()
            coEvery { repository.tasks() } returns listOf(original)
            coEvery { repository.delete(original.id) } returns Unit
            val model = TasksViewModel(repository, conversations)
            model.refresh()
            advanceUntilIdle()
            val stale = CompletableDeferred<List<ScheduledTask>>()
            coEvery { repository.tasks() } coAnswers { stale.await() }
            model.refresh()
            runCurrent()
            coEvery { repository.tasks() } throws java.io.IOException("offline")
            model.operate(original, TaskOperation.DELETE)
            runCurrent()
            stale.complete(listOf(original))
            advanceUntilIdle()
            assertTrue(
                model.state.value.tasks
                    .isEmpty(),
            )
            coVerify(exactly = 1) { repository.delete(original.id) }
        }

    private fun task() =
        ScheduledTask(
            "task",
            "active",
            "message",
            "UTC",
            "2030-01-01T12:00:00Z",
            null,
            "2030-01-01T12:00:00Z",
            null,
            "dedicated_conversation",
            JsonObject(emptyMap()),
            null,
        )
}
