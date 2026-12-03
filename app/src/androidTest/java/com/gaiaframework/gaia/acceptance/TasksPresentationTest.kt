package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.ScheduledTask
import com.gaiaframework.gaia.core.model.ScheduledTaskDraft
import com.gaiaframework.gaia.feature.tasks.TasksAction
import com.gaiaframework.gaia.feature.tasks.TasksContent
import com.gaiaframework.gaia.feature.tasks.TasksUiState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class TasksPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun destinationsAreDistinctAndSaveRemainsVisibleWithLargeText() {
        val state = mutableStateOf(TasksUiState(loading = false, draft = ScheduledTaskDraft(text = "Review project notes")))
        val dark = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                GaiaTheme(darkTheme = dark.value, dynamicColor = false) {
                    Surface {
                        TasksContent(state.value, { action ->
                            if (action is TasksAction.Draft) state.value = state.value.copy(draft = action.value)
                        }, {})
                    }
                }
            }
        }

        compose.closeDialogKeyboardAndAwaitLayout()
        compose.onNodeWithText("Save task").assertIsDisplayed()
        compose.onNodeWithText("Existing conversation").performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithText("Existing conversation").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { state.value.draft?.existingConversation == true }
        compose.onNodeWithText("Existing conversation").assertIsSelected()
        compose.onNodeWithText("Choose Conversation").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("New task conversation").performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithText("New task conversation").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { state.value.draft?.existingConversation == false }
        compose.onNodeWithText("New task conversation").assertIsSelected()
        compose.onNodeWithText("Choose Conversation").assertDoesNotExist()
        capture("tasks-editor-light")

        compose.runOnIdle { dark.value = true }
        compose.onNodeWithText("Save task").assertIsDisplayed()
        capture("tasks-editor-dark")

        compose.runOnIdle { state.value = state.value.copy(busy = true) }
        compose.onNodeWithText("Saving…").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").assertIsNotEnabled()
    }

    @Test
    fun emptyListAndFiltersRemainReadableInBothThemes() {
        val dark = mutableStateOf(false)
        compose.setContent {
            GaiaTheme(darkTheme = dark.value, dynamicColor = false) {
                Surface {
                    TasksContent(TasksUiState(loading = false), {}, {})
                }
            }
        }

        compose.onNodeWithText("Scheduled tasks").assertIsDisplayed()
        compose.onNodeWithText("New task").assertIsDisplayed()
        compose.onNodeWithText("Paused").assertIsDisplayed()
        capture("tasks-list-light")

        compose.runOnIdle { dark.value = true }
        compose.onNodeWithText("History").assertIsDisplayed()
        capture("tasks-list-dark")
    }

    @Test fun destructiveActionsRequireConfirmationAndHistoryOpensTheOwningConversation() {
        val task =
            ScheduledTask(
                "owned",
                "active",
                "message",
                "UTC",
                "2030-01-01T09:00:00Z",
                null,
                "2030-01-01T09:00:00Z",
                "owned-chat",
                "reply_to_origin",
                Json.parseToJsonElement("""{"content":[{"type":"text","text":"Fixture reminder"}]}""").jsonObject,
                null,
            )
        val state = mutableStateOf(TasksUiState(loading = false, tasks = listOf(task)))
        val operations = mutableListOf<TasksAction.Operate>()
        val routes = mutableListOf<String>()
        compose.setContent {
            GaiaTheme(dynamicColor = false) {
                Surface {
                    TasksContent(state.value, { action ->
                        when (action) {
                            is TasksAction.Operate -> operations.add(action)
                            is TasksAction.Details -> state.value = state.value.copy(selected = action.task)
                            TasksAction.Close -> state.value = state.value.copy(selected = null)
                            else -> Unit
                        }
                    }, routes::add)
                }
            }
        }
        compose.onNodeWithContentDescription("Task actions").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete task?").assertIsDisplayed()
        compose.onNodeWithText("Keep task").performClick()
        assertTrue(operations.isEmpty())
        compose.onNodeWithContentDescription("Task actions").performClick()
        compose.onNodeWithText("Cancel task").performClick()
        compose.onNodeWithText("Cancel task?").assertIsDisplayed()
        compose.onNodeWithText("Confirm").performClick()
        assertEquals(com.gaiaframework.gaia.feature.tasks.TaskOperation.CANCEL, operations.single().operation)
        compose.onNodeWithText("Fixture reminder").performClick()
        compose.onNodeWithText("Open conversation").performClick()
        assertEquals(listOf("chat/owned-chat"), routes)
    }

    @Test fun saveErrorsKeepTheEditorAndItsControlsAvailable() {
        compose.setContent {
            GaiaTheme(dynamicColor = false) {
                Surface {
                    TasksContent(
                        TasksUiState(
                            loading = false,
                            draft = ScheduledTaskDraft(text = "Keep my instructions"),
                            error = "Couldn't save the change. Refresh Tasks before trying again.",
                        ),
                        {},
                        {},
                    )
                }
            }
        }
        compose.onNodeWithText("Keep my instructions").assertIsDisplayed()
        compose
            .onNode(
                hasAnyAncestor(isDialog()) and hasText("Couldn't save the change. Refresh Tasks before trying again."),
            ).assertIsDisplayed()
        compose.onNodeWithText("Save task").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test fun failedListsDoNotClaimThatNoTasksExist() {
        compose.setContent {
            GaiaTheme(dynamicColor = false) {
                Surface {
                    TasksContent(TasksUiState(loading = false, loadError = "Couldn't load tasks. Try refreshing."), {}, {})
                }
            }
        }
        compose.onNodeWithText("Couldn't load tasks. Try refreshing.").assertIsDisplayed()
        compose.onNodeWithText("No tasks in this view. Create a task or choose another filter.").assertDoesNotExist()
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("gaiaTaskScreenshots") != "true") return

        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val image = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val directory = File(instrumentation.targetContext.cacheDir, "task-acceptance").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }
}
