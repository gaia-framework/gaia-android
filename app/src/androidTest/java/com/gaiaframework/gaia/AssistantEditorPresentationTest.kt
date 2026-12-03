package com.gaiaframework.gaia

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.ImageCatalogRepository
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.ToolFunction
import com.gaiaframework.gaia.feature.assistants.AssistantsScreen
import com.gaiaframework.gaia.feature.assistants.AssistantsViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Silent fixtures verify exact creation fields; no retained account records are changed. */
class AssistantEditorPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightModelAndToolChoicesKeepCustomIds() = editor(false)

    @Test fun darkModelAndToolChoicesKeepCustomIds() = editor(true)

    private fun editor(dark: Boolean) {
        val repository = FixtureAssistants()
        val catalog =
            object : ImageCatalogRepository {
                override suspend fun discover() =
                    ImageCatalog(
                        chatModels = listOf(CatalogModel("provider/catalog-model", "Catalog model", "llm")),
                        tools = listOf(ToolFunction("catalog_search", "Search the test catalog", "Search")),
                    )
            }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val store = ViewModelStore()
        lateinit var viewModel: AssistantsViewModel
        try {
            instrumentation.runOnMainSync {
                viewModel = AssistantsViewModel(repository, catalog)
                store.put("assistant", viewModel)
            }
            compose.setContent { GaiaTheme(darkTheme = dark, dynamicColor = false) { AssistantsScreen({}, viewModel) } }
            compose.waitUntil { !viewModel.state.value.loading }
            compose.onNodeWithText("New").performClick()
            compose.waitUntil { !viewModel.state.value.catalogLoading }
            compose.onNodeWithText("Name").performScrollTo().performTextReplacement("Test assistant")
            closeSoftKeyboard()
            compose.onNodeWithTag("choice-picker-Model").performScrollTo().performClick()
            compose.onNodeWithTag("choice-provider/catalog-model").performClick()
            compose.runOnIdle {
                assertEquals(
                    "provider/catalog-model",
                    viewModel.state.value.draft
                        ?.model,
                )
            }
            compose.onNodeWithText("Enter model ID").performScrollTo().performClick()
            compose.onNodeWithText("Model ID").performScrollTo().performTextReplacement("custom/model")
            closeSoftKeyboard()
            compose.onNodeWithContentDescription("Expand Instructions").performScrollTo().performClick()
            compose.onNodeWithTag("expanded-text-input").performTextReplacement("Use the selected tools.")
            closeSoftKeyboard()
            compose.onNodeWithText("Done").performClick()
            closeSoftKeyboard()
            compose.onNodeWithText("Enter tool IDs").performScrollTo().performClick()
            compose.onNodeWithText("Hide tool IDs").assertIsDisplayed()
            compose.onNodeWithText("Tool IDs").performScrollTo().performTextReplacement("custom_tool")
            closeSoftKeyboard()
            compose.onNodeWithText("Choose tools (1 selected)").performScrollTo().performClick()
            compose.onNodeWithText("Search tools").performTextReplacement("catalog")
            closeSoftKeyboard()
            compose.onNodeWithTag("assistant-tool-catalog_search").performClick().assertIsOn()
            compose.onNodeWithText("Search tools").performTextReplacement("custom_tool")
            closeSoftKeyboard()
            compose.onNodeWithTag("assistant-tool-custom_tool").assertIsOn()
            compose.onNodeWithContentDescription("Close tool picker").performClick()
            compose.onNodeWithText("Create").performScrollTo().performClick()
            compose.waitUntil { repository.created != null }
            compose.runOnIdle {
                assertEquals("custom/model", repository.created?.model)
                assertEquals(listOf("custom_tool", "catalog_search"), repository.created?.tools)
            }
            compose.onNodeWithText("Start chat").performScrollTo().assertIsDisplayed()
        } finally {
            instrumentation.runOnMainSync { store.clear() }
        }
    }
}

private class FixtureAssistants : AssistantRepository {
    var created: Assistant? = null

    override suspend fun assistants() = listOfNotNull(created)

    override suspend fun assistant(id: String) = requireNotNull(created)

    override suspend fun create(request: com.gaiaframework.gaia.core.model.NewAssistant): Assistant =
        Assistant(
            "fixture",
            request.name,
            request.description,
            request.model,
            request.instructions,
            request.tools,
            delegationEnabled = request.delegationEnabled,
        ).also { created = it }

    override suspend fun updateDelegation(
        id: String,
        enabled: Boolean,
    ): Assistant = requireNotNull(created).copy(delegationEnabled = enabled).also { created = it }

    override suspend fun delete(id: String) = error("This fixture must not delete retained assistants")
}
