package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.InteractiveMode
import com.gaiaframework.gaia.core.model.ToolFunction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InteractivePolicyTest {
    private val catalog =
        ImageCatalog(
            chatModels = listOf(CatalogModel("model", "Model", "llm", supportsTools = true)),
            tools = listOf(ToolFunction("present_ui", "", "other"), ToolFunction("search", "", "search")),
            offersInteractiveAnswers = true,
        )
    private val base =
        ChatsUiState(
            selectedModel = "model",
            imageCatalog = catalog,
            selectedToolFunctions = listOf("search", "present_ui", "interactiveAnswers"),
        )

    @Test fun optInUsesTheVerifiedCatalogOnlyInAPersonalChat() {
        val onRequest = base.copy(composerDefaults = AppSettings(interactiveMode = InteractiveMode.OnRequest))
        val automatic = base.copy(composerDefaults = AppSettings(interactiveMode = InteractiveMode.Automatic))
        val enabled = listOf("search", "present_ui")
        assertEquals(listOf("search"), base.copy(interactiveRequested = true).runTools(false))
        assertEquals(listOf("search"), onRequest.runTools(false))
        assertEquals(enabled, onRequest.copy(interactiveRequested = true).runTools(false))
        assertEquals(enabled, automatic.runTools(false))
        assertTrue(automatic.runTools(true).isEmpty())
        assertTrue(automatic.copy(selectedModel = "other").runTools(false).isEmpty())
        assertTrue(automatic.copy(imageCatalog = catalog.copy(discoveryFailed = true)).runTools(false).isEmpty())
        assertEquals(listOf("search"), automatic.copy(imageCatalog = catalog.copy(offersInteractiveAnswers = false)).runTools(false))
    }

    @Test fun aReviewedFollowUpRequiresAnEmptyMatchingComposer() {
        val chat = base.copy(selectedConversationId = "mine")
        val action = ChatsAction.AddAnswerDraft("mine", "Review this")

        fun after(state: ChatsUiState) = ChatActionReducer.reduce(state, action, ChatDraft(null, "")).state.draft
        assertEquals("Review this", after(chat))
        assertEquals("Existing", after(chat.copy(draft = "Existing")))
        assertEquals("", after(chat.copy(isSending = true)))
        assertEquals("", after(chat.copy(selectedConversationId = "another")))
    }
}
