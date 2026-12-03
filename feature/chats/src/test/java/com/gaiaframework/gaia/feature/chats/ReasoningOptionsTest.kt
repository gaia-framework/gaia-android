package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ImageCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReasoningOptionsTest {
    private val state =
        ChatsUiState(
            selectedModel = "reasoner",
            imageCatalog =
                ImageCatalog(
                    chatModels = listOf(CatalogModel("reasoner", "Reasoner", "llm", supportedReasoningEfforts = listOf("low", "high"))),
                ),
        )

    @Test fun `only advertised efforts can be selected and Default clears the override`() {
        val selected = reduce(ChatsAction.SelectReasoningEffort("high"))
        assertEquals("high", selected.reasoningEffort)
        assertNull(reduce(ChatsAction.SelectReasoningEffort("xhigh")).reasoningEffort)
        assertNull(ChatActionReducer.reduce(selected, ChatsAction.SelectReasoningEffort(null), ChatDraft(null, "")).state.reasoningEffort)
    }

    @Test fun `switching models assistants or chats cannot carry an incompatible effort`() {
        val selected = state.copy(reasoningEffort = "high")
        listOf(ChatsAction.SelectModel("other"), ChatsAction.SelectAssistant("assistant"), ChatsAction.NewChat).forEach {
            assertNull(ChatActionReducer.reduce(selected, it, ChatDraft(null, "")).state.reasoningEffort)
        }
    }

    @Test fun `models without capability metadata retain ordinary chat defaults`() {
        assertEquals(emptyList<String>(), state.copy(selectedModel = "legacy").allowedReasoningEfforts())
        val legacy = state.copy(selectedModel = "legacy", draft = "Unchanged draft")
        val result = ChatActionReducer.reduce(legacy, ChatsAction.SelectReasoningEffort("high"), ChatDraft(null, "")).state
        assertEquals(legacy, result)
    }

    private fun reduce(action: ChatsAction) = ChatActionReducer.reduce(state, action, ChatDraft(null, "")).state
}
