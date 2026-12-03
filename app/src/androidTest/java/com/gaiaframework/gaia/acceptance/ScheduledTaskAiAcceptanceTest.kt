package com.gaiaframework.gaia

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.data.features.NetworkScheduledTaskRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.model.ScheduledTaskDraft
import com.gaiaframework.gaia.core.model.TaskRepeat
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.ScheduledTaskApi
import com.gaiaframework.gaia.feature.tasks.TasksContent
import com.gaiaframework.gaia.feature.tasks.TasksViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Explicitly opt-in paid-provider qualification against disposable scheduler data only. */
class ScheduledTaskAiAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun aiEditorDeliversToTheSelectedConversation() =
        runBlocking {
            val args = InstrumentationRegistry.getArguments()
            assumeTrue(args.getString("gaiaTasksAiLive") == "true")
            val connection = NativeAcceptanceConnection.create(requireNotNull(args.getString("gaiaTasksBridge")))
            val repository = NetworkScheduledTaskRepository(connection.retrofit.create(ScheduledTaskApi::class.java))
            val conversations =
                NetworkConversationRepository(
                    connection.retrofit.create(GaiaApi::class.java),
                    connection.retrofit.create(AssistantApi::class.java),
                )
            val marker = "Android AI task ${UUID.randomUUID()}"
            val conversation = conversations.create(NewConversation(marker, "openai/gpt-6-luna", "Do not call tools. Reply only TASK_OK."))
            val store = ViewModelStore()
            val model = compose.runOnIdle { TasksViewModel(repository, conversations).also { store.put("tasks", it) } }
            try {
                compose.setContent {
                    val state by model.state.collectAsStateWithLifecycle()
                    GaiaTheme(dynamicColor = false) { Surface { TasksContent(state, model::onAction) {} } }
                }
                compose.runOnIdle { model.refresh() }
                compose.waitUntil(20_000) { !model.state.value.loading }
                compose.onNodeWithText("New task").performClick()
                compose.onNodeWithText("AI task").performClick()
                compose.onNodeWithText("Instructions").performTextInput("$marker: Reply only TASK_OK. Do not call tools.")
                compose.onNodeWithText("Existing conversation").performScrollTo().performClick()
                compose.waitUntil(20_000) {
                    model.state.value.conversations
                        .any { it.id == conversation.id }
                }
                compose.onNodeWithText("Choose Conversation").performScrollTo().performClick()
                compose.onNodeWithText(marker).performScrollTo().performClick()
                compose.runOnIdle {
                    model.draft(
                        requireNotNull(model.state.value.draft).copy(
                            localTime = LocalDateTime.now(ZoneOffset.UTC).plusSeconds(20),
                            timezone = "UTC",
                        ),
                    )
                }
                compose.onNodeWithText("Save task").performClick()
                compose.waitUntil(20_000) { model.state.value.draft == null || model.state.value.error != null }
                assertEquals(null, model.state.value.error)
                val task = repository.tasks().single { it.text.startsWith(marker) }
                assertEquals("run", task.executionMode)
                assertEquals(conversation.id, task.conversationId)
                assertEquals("reply_to_origin", task.routingPolicy)
                withTimeout(120_000) {
                    while (!conversations.messages(conversation.id).any { message ->
                            message.role == "assistant" && message.content.any { it.text?.trim() == "TASK_OK" }
                        }
                    ) {
                        delay(1500)
                    }
                }
                assertEquals("completed", repository.tasks().single { it.id == task.id }.status)
                assertTrue(repository.executions(task.id).isNotEmpty())
            } finally {
                repository.tasks().filter { it.text.startsWith(marker) }.forEach { repository.delete(it.id) }
                conversations.delete(conversation.id)
                compose.runOnIdle { store.clear() }
                connection.close()
            }
        }

    @Test fun allRecurrencesRoundTripWithoutChangingOtherTasks() =
        runBlocking {
            val bridge = InstrumentationRegistry.getArguments().getString("gaiaTasksBridge")
            assumeTrue(!bridge.isNullOrBlank())
            val connection = NativeAcceptanceConnection.create(requireNotNull(bridge))
            val repository = NetworkScheduledTaskRepository(connection.retrofit.create(ScheduledTaskApi::class.java))
            val marker = "Android recurrence ${UUID.randomUUID()}"
            val before = repository.tasks().map { it.id }.toSet()
            try {
                for (repeat in TaskRepeat.entries.filter { it != TaskRepeat.ONCE }) {
                    val draft =
                        ScheduledTaskDraft(
                            text = "$marker ${repeat.name}",
                            repeat = repeat,
                            timezone = "America/New_York",
                            localTime = LocalDateTime.now(java.time.ZoneId.of("America/New_York")).plusHours(2),
                            cron = "0 0 23 31 12 *",
                        )
                    val task = repository.save(null, draft)
                    assertEquals(draft.recurrence(), task.recurrenceRule)
                    assertEquals(draft.timezone, task.timezone)
                    repository.pause(task.id)
                    assertEquals("paused", repository.tasks().single { it.id == task.id }.status)
                    assertTrue(repository.executions(task.id).isEmpty())
                    repository.cancel(task.id)
                    assertEquals("cancelled", repository.tasks().single { it.id == task.id }.status)
                }
            } finally {
                repository.tasks().filter { it.text.startsWith(marker) && it.id !in before }.forEach { repository.delete(it.id) }
                assertTrue(repository.tasks().map { it.id }.containsAll(before))
                assertTrue(repository.tasks().none { it.text.startsWith(marker) })
                connection.close()
            }
        }
}
