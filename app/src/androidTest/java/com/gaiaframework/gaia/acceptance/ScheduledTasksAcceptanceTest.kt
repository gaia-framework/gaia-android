package com.gaiaframework.gaia

import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ActivityScenario
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.data.features.NetworkScheduledTaskRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.features.ScheduledTaskRepository
import com.gaiaframework.gaia.core.model.ScheduledTask
import com.gaiaframework.gaia.core.model.ScheduledTaskDraft
import com.gaiaframework.gaia.core.model.TaskRepeat
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.di.ScheduledTaskApiProvider
import com.gaiaframework.gaia.feature.tasks.TaskFilter
import com.gaiaframework.gaia.feature.tasks.TasksContent
import com.gaiaframework.gaia.feature.tasks.TasksScreen
import com.gaiaframework.gaia.feature.tasks.TasksViewModel
import kotlinx.coroutines.CompletableDeferred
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
import java.util.concurrent.atomic.AtomicInteger

/** Opt-in disposable backend acceptance. No installed account stores or paid providers are used. */
class ScheduledTasksAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun signOutClearsTaskStateAndClosesItsTransport() = runBlocking {
        val bridge = InstrumentationRegistry.getArguments().getString("gaiaTasksBridge")
        assumeTrue(!bridge.isNullOrBlank())
        val connection = NativeAcceptanceConnection.create(requireNotNull(bridge))
        val repository = NetworkScheduledTaskRepository(
            ScheduledTaskApiProvider.scheduledTaskApi(connection.retrofit, connection.sessionClient(), connection.sessions),
        )
        val conversations = NetworkConversationRepository(
            connection.retrofit.create(GaiaApi::class.java),
            connection.retrofit.create(AssistantApi::class.java),
        )
        try {
            repository.tasks()
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                lateinit var model: TasksViewModel
                scenario.onActivity { activity ->
                    val store = ViewModelProvider(activity, viewModelFactory {
                        initializer { PrivateFeatureSessionStore(connection.sessions) }
                    })[PrivateFeatureSessionStore::class.java]
                    val owner = requireNotNull(store.owner(activity, privateFeatureScope(connection.sessions.state.value)))
                    model = ViewModelProvider(owner, viewModelFactory {
                        initializer { TasksViewModel(repository, conversations) }
                    })[TasksViewModel::class.java]
                    model.search("ephemeral search")
                }
                assertEquals("ephemeral search", model.state.value.search)
                connection.sessions.cancelAuthorization()
                withTimeout(5_000) { while (model.state.value.search.isNotEmpty()) delay(25) }
                assertTrue(runCatching { repository.tasks() }.exceptionOrNull() is java.io.IOException)
            }
        } finally {
            connection.close()
        }
    }

    @Test
    fun slowTaskListFinishesThroughRepeatedRefreshes() = runBlocking {
        val bridge = InstrumentationRegistry.getArguments().getString("gaiaTasksBridge")
        assumeTrue(!bridge.isNullOrBlank())
        val connection = NativeAcceptanceConnection.create(requireNotNull(bridge))
        val network = NetworkScheduledTaskRepository(
            ScheduledTaskApiProvider.scheduledTaskApi(connection.retrofit, connection.sessionClient(), connection.sessions),
        )
        val requests = AtomicInteger()
        val release = CompletableDeferred<Unit>()
        val delayed = object : ScheduledTaskRepository by network {
            override suspend fun tasks(): List<ScheduledTask> {
                requests.incrementAndGet()
                val tasks = network.tasks()
                release.await()
                return tasks
            }
        }
        val conversations = NetworkConversationRepository(
            connection.retrofit.create(GaiaApi::class.java),
            connection.retrofit.create(AssistantApi::class.java),
        )
        val store = ViewModelStore()
        val model = compose.runOnIdle { TasksViewModel(delayed, conversations).also { store.put("tasks", it) } }
        try {
            compose.setContent { GaiaTheme { TasksScreen({}, model) } }
            compose.waitUntil(10_000) { requests.get() == 1 }
            compose.mainClock.advanceTimeBy(30_100)
            compose.onNodeWithContentDescription("Refresh tasks").performClick()
            compose.runOnIdle { assertEquals(1, requests.get()) }
            release.complete(Unit)
            compose.waitUntil(15_000) { !model.state.value.loading }
            assertEquals(null, model.state.value.loadError)
            compose.mainClock.advanceTimeBy(15_100)
            compose.waitUntil(20_000) { requests.get() > 1 }
        } finally {
            release.complete(Unit)
            compose.runOnIdle { store.clear() }
            connection.close()
        }
    }

    @Test
    fun reminderEditorDeliversAndManagementPreservesOtherTasks() =
        runBlocking {
            val bridge = InstrumentationRegistry.getArguments().getString("gaiaTasksBridge")
            assumeTrue(!bridge.isNullOrBlank())
            val connection = NativeAcceptanceConnection.create(requireNotNull(bridge))
            val api = ScheduledTaskApiProvider.scheduledTaskApi(connection.retrofit, connection.sessionClient(), connection.sessions)
            val repository = NetworkScheduledTaskRepository(api)
            val conversations =
                NetworkConversationRepository(
                    connection.retrofit.create(GaiaApi::class.java),
                    connection.retrofit.create(AssistantApi::class.java),
                )
            val store = ViewModelStore()
            val model = compose.runOnIdle { TasksViewModel(repository, conversations).also { store.put("tasks", it) } }
            val marker = "Android task ${UUID.randomUUID()}"
            var dark by mutableStateOf(false)

            try {
                compose.setContent {
                    val state by model.state.collectAsStateWithLifecycle()
                    GaiaTheme(darkTheme = dark, dynamicColor = false) {
                        Surface {
                            TasksContent(state, model::onAction) {}
                        }
                    }
                }
                compose.runOnIdle { model.refresh() }
                compose.waitUntil(20_000) { !model.state.value.loading }
                compose.onNodeWithText("New task").performClick()
                compose.onNodeWithText("Reminder message").performTextInput(marker)
                compose.onNodeWithText("New task conversation").performScrollTo().assertIsDisplayed()
                compose.onNodeWithText("Existing conversation").performScrollTo().assertIsDisplayed().performClick()
                compose.onNodeWithText("Conversation", substring = false).performScrollTo().assertIsDisplayed()
                compose.onNodeWithText("Save task").performClick()
                compose.waitUntil(5_000) { model.state.value.error != null }
                compose.onNodeWithText("Choose an existing conversation.").assertIsDisplayed()
                compose.onNodeWithText("Save task").assertIsDisplayed()
                compose.onNodeWithText("New task conversation").performScrollTo().performClick()

                compose.runOnIdle {
                    dark = true
                    model.draft(
                        requireNotNull(model.state.value.draft).copy(
                            localTime = LocalDateTime.now(ZoneOffset.UTC).plusSeconds(75),
                            timezone = "UTC",
                        ),
                    )
                }
                compose.onNodeWithText("Save task").performClick()
                compose.waitUntil(20_000) { model.state.value.draft == null || model.state.value.error != null }
                assertEquals(null, model.state.value.error)

                val created = repository.tasks().single { it.text == marker }
                compose.runOnIdle { model.details(created) }
                compose.waitUntil(20_000) { !model.state.value.historyLoading }
                compose.onNodeWithText("No executions yet.").performScrollTo().assertIsDisplayed()

                val completed =
                    withTimeout(150_000) {
                        var current = created
                        while (current.status == "active") {
                            delay(1500)
                            current = repository.tasks().single { it.id == created.id }
                        }
                        current
                    }
                assertEquals("completed", completed.status)
                val messages = conversations.messages(requireNotNull(completed.conversationId))
                assertTrue(messages.any { message -> message.content.any { it.text == marker } })
                compose.onNodeWithText("Refresh history").performScrollTo().performClick()
                compose.waitUntil(20_000) { model.state.value.executions.isNotEmpty() }
                assertEquals(created.id, model.state.value.selected?.id)
                compose.onNodeWithText("Close").performClick()

                compose.runOnIdle {
                    model.filter(TaskFilter.HISTORY)
                    model.refresh()
                }
                compose.waitUntil(20_000) {
                    model.state.value.visible
                        .any { it.id == completed.id }
                }
                compose.onNodeWithText(marker).performScrollTo().performClick()
                compose.onNodeWithText("Task details").assertIsDisplayed()
                compose.onNodeWithText("Open conversation").performScrollTo().assertIsDisplayed()
                compose.onNodeWithText("Close").performClick()

                val recurring = repository.save(null, ScheduledTaskDraft(text = "$marker recurring", repeat = TaskRepeat.DAILY))
                compose.runOnIdle {
                    model.filter(TaskFilter.UPCOMING)
                    model.search("$marker recurring")
                    model.refresh()
                }
                compose.waitUntil(20_000) {
                    model.state.value.visible
                        .any { it.id == recurring.id }
                }
                compose.onNodeWithContentDescription("Task actions").performScrollTo().performClick()
                compose.onNodeWithText("Pause").performClick()
                compose.waitUntil(20_000) {
                    model.state.value.tasks
                        .any { it.id == recurring.id && it.status == "paused" }
                }
                compose.onNodeWithText("Paused").performScrollTo().performClick()
                compose.onNodeWithContentDescription("Task actions").performScrollTo().performClick()
                compose.onNodeWithText("Edit").performClick()
                compose.onNodeWithText("Reminder message").performTextReplacement("$marker recurring edited")
                compose.onNodeWithText("Save task").performClick()
                compose.waitUntil(20_000) { model.state.value.draft == null }
                assertEquals("$marker recurring edited", repository.tasks().single { it.id == recurring.id }.text)
                compose.onNodeWithContentDescription("Task actions").performScrollTo().performClick()
                compose.onNodeWithText("Resume").performClick()
                compose.waitUntil(20_000) {
                    model.state.value.tasks
                        .any { it.id == recurring.id && it.status == "active" }
                }
                compose.onNodeWithText("Upcoming").performScrollTo().performClick()
                compose.onNodeWithContentDescription("Task actions").performScrollTo().performClick()
                compose.onNodeWithText("Cancel task").performClick()
                compose.onNodeWithText("Confirm").performClick()
                compose.waitUntil(20_000) {
                    model.state.value.tasks
                        .any { it.id == recurring.id && it.status == "cancelled" }
                }
                compose.onNodeWithText("History").performScrollTo().performClick()
                compose.onNodeWithContentDescription("Task actions").performScrollTo().performClick()
                compose.onNodeWithText("Delete").performClick()
                compose.onNodeWithText("Confirm").performClick()
                compose.waitUntil(20_000) {
                    model.state.value.tasks
                        .none { it.id == recurring.id }
                }
                assertTrue(repository.tasks().any { it.id == completed.id })
            } finally {
                repository.tasks().filter { it.text.startsWith(marker) }.forEach { repository.delete(it.id) }
                compose.runOnIdle { store.clear() }
                connection.close()
            }
        }
}
