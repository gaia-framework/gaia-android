package com.gaiaframework.gaia

import android.net.Uri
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
import com.gaiaframework.gaia.core.domain.features.PromptRepository
import com.gaiaframework.gaia.core.model.Prompt
import com.gaiaframework.gaia.core.model.PromptTemplateSyntax
import com.gaiaframework.gaia.feature.prompts.PromptsScreen
import com.gaiaframework.gaia.feature.prompts.PromptsViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class PromptEditorPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightTemplateEditorSavesOnlyOnTheFormAndKeepsVariables() = template(false)

    @Test fun darkTemplateEditorSavesOnlyOnTheFormAndKeepsVariables() = template(true)

    private fun template(dark: Boolean) {
        val repository = EditorPromptRepository()
        val launched = mutableListOf<String>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val store = ViewModelStore()
        lateinit var vm: PromptsViewModel
        try {
            instrumentation.runOnMainSync {
                vm = PromptsViewModel(repository)
                store.put("prompts", vm)
            }
            compose.setContent { GaiaTheme(darkTheme = dark) { PromptsScreen(launched::add, vm) } }
            compose.waitUntil(10_000) { !vm.state.value.loading }
            compose.onNodeWithText("New").performClick()
            compose.onNodeWithText("Name").performTextReplacement("Test template")
            closeSoftKeyboard()
            compose.onNodeWithContentDescription("Expand Template · use {{variable_name}}").performScrollTo().performClick()
            val text = "Summarize {{subject}}.\nDo not use tools."
            compose.onNodeWithTag("expanded-text-input").performTextReplacement(text)
            closeSoftKeyboard()
            compose.onNodeWithText("Done").performClick()
            compose.runOnIdle {
                assertNull(repository.saved)
                assertEquals(
                    text,
                    vm.state.value.draft
                        ?.template,
                )
            }
            compose.onNodeWithText("Save").performScrollTo().performClick()
            compose.waitUntil(10_000) { repository.saved != null }
            compose.runOnIdle { assertEquals(text, repository.saved?.template) }
            compose.onNodeWithText("Fill and run").performScrollTo().performClick()
            compose.onNodeWithContentDescription("Expand subject").performScrollTo().performClick()
            compose.onNodeWithTag("expanded-text-input").performTextReplacement("stars\nand planets")
            closeSoftKeyboard()
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithText("Run in chat").performScrollTo().performClick()
            compose.waitUntil(10_000) { launched.isNotEmpty() }
            compose.runOnIdle {
                assertEquals(
                    "chat/new?prompt=Summarize stars\nand planets.\nDo not use tools.",
                    Uri.decode(launched.single()),
                )
            }
        } finally {
            instrumentation.runOnMainSync { store.clear() }
        }
    }
}

private class EditorPromptRepository : PromptRepository {
    var saved: Prompt? = null

    override suspend fun prompts(): List<Prompt> = listOfNotNull(saved)

    override suspend fun save(
        id: String?,
        name: String,
        description: String,
        template: String,
    ): Prompt = Prompt(id ?: "fixture-prompt", name, description, template, PromptTemplateSyntax.variables(template)).also { saved = it }

    override suspend fun delete(id: String) {
        error("This editor fixture must not delete prompts.")
    }
}
