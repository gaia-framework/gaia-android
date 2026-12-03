package com.gaiaframework.gaia

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.PromptRepository
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.NewAssistant
import com.gaiaframework.gaia.core.model.Prompt
import com.gaiaframework.gaia.feature.assistants.AssistantsScreen
import com.gaiaframework.gaia.feature.assistants.AssistantsViewModel
import com.gaiaframework.gaia.feature.prompts.PromptsScreen
import com.gaiaframework.gaia.feature.prompts.PromptsViewModel
import org.junit.After
import org.junit.Rule
import org.junit.Test

class CatalogBrowsingTest {
    @get:Rule val compose = createComposeRule()
    private val store = ViewModelStore()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @After fun clearModels() = instrumentation.runOnMainSync { store.clear() }

    @Test fun lightPromptSearchAndRetry() = prompts(false)

    @Test fun darkPromptSearchAndRetry() = prompts(true)

    @Test fun lightAssistantSearchAndRetry() = assistants(false)

    @Test fun darkAssistantSearchAndRetry() = assistants(true)

    private fun prompts(dark: Boolean) {
        val repository = BrowsingPrompts()
        lateinit var model: PromptsViewModel
        instrumentation.runOnMainSync {
            model = PromptsViewModel(repository)
            store.put("prompts", model)
        }
        compose.setContent { GaiaTheme(darkTheme = dark) { PromptsScreen({}, model) } }
        compose.waitUntil { !model.state.value.loading }
        compose.onNodeWithText("Search prompts or variables").performTextReplacement("DESTINATION")
        compose.waitForIdle()
        closeSoftKeyboard()
        compose.onNodeWithText("Editor").assertDoesNotExist()
        compose.onNodeWithText("Trip planner").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back to prompts").performScrollTo().performClick()
        compose.onNodeWithText("DESTINATION").assertIsDisplayed()
        compose.runOnIdle { repository.fail = true }
        compose.onNodeWithContentDescription("Refresh catalog").performClick()
        compose.waitUntil { model.state.value.error != null }
        compose.onNodeWithText("Catalog unavailable").assertIsDisplayed()
        compose.onNodeWithText("Trip planner").assertIsDisplayed()
        compose.runOnIdle { repository.fail = false }
        compose.onNodeWithContentDescription("Refresh catalog").performClick()
        compose.waitUntil { !model.state.value.loading && model.state.value.error == null }
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithText("Editor").performScrollTo().assertIsDisplayed()
    }

    private fun assistants(dark: Boolean) {
        val repository = BrowsingAssistants()
        lateinit var model: AssistantsViewModel
        instrumentation.runOnMainSync {
            model = AssistantsViewModel(repository)
            store.put("assistants", model)
        }
        compose.setContent { GaiaTheme(darkTheme = dark) { AssistantsScreen({}, model) } }
        compose.waitUntil { !model.state.value.loading }
        compose.onNodeWithText("Search assistants").performTextReplacement("TRAVEL")
        compose.waitForIdle()
        closeSoftKeyboard()
        compose.onNodeWithText("Editor").assertDoesNotExist()
        compose.onNodeWithText("Trip planner").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back to assistants").performScrollTo().performClick()
        compose.onNodeWithText("TRAVEL").assertIsDisplayed()
        compose.runOnIdle { repository.fail = true }
        compose.onNodeWithContentDescription("Refresh catalog").performClick()
        compose.waitUntil { model.state.value.error != null }
        compose.onNodeWithText("Catalog unavailable").assertIsDisplayed()
        compose.runOnIdle { repository.fail = false }
        compose.onNodeWithContentDescription("Refresh catalog").performClick()
        compose.waitUntil { !model.state.value.loading && model.state.value.error == null }
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithText("Editor").performScrollTo().assertIsDisplayed()
    }
}

private class BrowsingPrompts : PromptRepository {
    var fail = false
    private val items =
        listOf(
            Prompt("first", "Trip planner", "Travel help", "Visit {{destination}}", listOf("destination")),
            Prompt("second", "Editor", null, "Edit {{text}}", listOf("text")),
        )

    override suspend fun prompts(): List<Prompt> {
        check(!fail) { "Catalog unavailable" }
        return items
    }

    override suspend fun save(
        id: String?,
        name: String,
        description: String,
        template: String,
    ): Prompt = error("Unexpected mutation")

    override suspend fun delete(id: String): Unit = error("Unexpected mutation")
}

private class BrowsingAssistants : AssistantRepository {
    var fail = false
    private val items =
        listOf(
            Assistant("first", "Trip planner", "Travel help", "model-a", "Plan a trip"),
            Assistant("second", "Editor", null, "model-b", "Edit text"),
        )

    override suspend fun assistants(): List<Assistant> {
        check(!fail) { "Catalog unavailable" }
        return items
    }

    override suspend fun assistant(id: String): Assistant = items.first { it.id == id }

    override suspend fun create(request: NewAssistant): Assistant = error("Unexpected mutation")

    override suspend fun updateDelegation(
        id: String,
        enabled: Boolean,
    ): Assistant = error("Unexpected mutation")

    override suspend fun delete(id: String): Unit = error("Unexpected mutation")
}
