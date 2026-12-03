package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.ImageCatalog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationConfigurationTest {
    @Test fun `late preferences update future defaults without overwriting a draft or assistant effort`() {
        val defaults = AppSettings(model = "reasoner", reasoningEffortsByModel = mapOf("reasoner" to "high"))
        val cold = ChatsUiState().withComposerSettings(defaults, true)
        assertEquals("high", cold.reasoningEffort)
        assertTrue(cold.reasoningEffortOverridden)
        val edited = cold.copy(configurationEdited = true, reasoningEffort = "low")
        assertEquals("low", edited.withComposerSettings(defaults, false).reasoningEffort)
        val assistant = ChatsUiState(selectedAssistantId = "assistant").withComposerSettings(defaults, true)
        assertNull(assistant.reasoningEffort)
        assertFalse(assistant.reasoningEffortOverridden)
    }

    @Test fun `new chats restore saved model instructions and per model effort without changing existing conversations`() {
        val defaults =
            AppSettings(
                model = "reasoner",
                instructions = "Default instructions",
                reasoningEffortsByModel =
                    mapOf(
                        "reasoner" to "high",
                    ),
            )
        val existing = state.copy(composerDefaults = defaults)
        assertNull(existing.reasoningSettings(conversation))
        val fresh =
            ChatActionReducer.newChat(
                existing,
                com.gaiaframework.gaia.core.model
                    .ChatDraft(null, "Draft"),
            )
        assertEquals("reasoner", fresh.selectedModel)
        assertEquals("Default instructions", fresh.instructions)
        assertEquals("high", fresh.reasoningEffort)
        assertEquals(JsonPrimitive("high"), fresh.reasoningSettings(conversation)?.get("reasoningEffort"))
        assertEquals("Draft", fresh.draft)
        val other = reduceModelSelection(fresh, "unsupported").state
        assertNull(other.reasoningEffort)
        val restored = reduceModelSelection(other, "reasoner").state
        assertEquals("high", restored.reasoningEffort)
        assertEquals(defaults, restored.composerDefaults)
    }

    @Test fun `unsupported saved efforts never enter run settings and assistant defaults stay independent`() {
        val defaults =
            AppSettings(
                model = "reasoner",
                reasoningEffortsByModel =
                    mapOf(
                        "reasoner" to "retired",
                    ),
            )
        val fresh =
            ChatActionReducer.newChat(
                state.copy(composerDefaults = defaults),
                com.gaiaframework.gaia.core.model
                    .ChatDraft(null, ""),
            )
        assertFalse(fresh.reasoningSettings(conversation)?.containsKey("reasoningEffort") == true)
        val assistant = reduceAssistantSelection(fresh, "assistant").state
        assertNull(assistant.reasoningEffort)
        assertFalse(assistant.reasoningEffortOverridden)
        assertNull(assistant.reasoningSettings(conversation))
        assertNull(assistant.newConversationSettings())
        assertNull(fresh.newConversationSettings())
    }

    private val inherited = Json.parseToJsonElement("""{"reasoningEffort":"low","maxTokens":4096,"temperature":0.2}""").jsonObject
    private val conversation =
        ConversationSummary(
            "owned",
            "Fixture",
            "reasoner",
            null,
            null,
            false,
            null,
            null,
            "Retained instructions",
            null,
            "low",
            inherited,
        )
    private val state =
        ChatsUiState(
            selectedConversationId = conversation.id,
            selectedModel = conversation.model,
            reasoningEffort = "low",
            imageCatalog =
                ImageCatalog(
                    chatModels =
                        listOf(
                            CatalogModel("reasoner", "Reasoner", "llm", supportedReasoningEfforts = listOf("low", "high")),
                        ),
                ),
        )

    @Test fun `an untouched choice inherits server settings without an override`() {
        assertNull(state.reasoningSettings(conversation))
    }

    @Test fun `effort changes preserve other settings and Default explicitly removes only effort`() {
        val high = state.copy(reasoningEffort = "high", reasoningEffortOverridden = true)
        val settings = high.reasoningSettings(conversation)
        assertEquals(JsonPrimitive("high"), settings?.get("reasoningEffort"))
        assertEquals(inherited["maxTokens"], settings?.get("maxTokens"))
        assertEquals(inherited["temperature"], settings?.get("temperature"))
        val cleared = high.copy(reasoningEffort = null).reasoningSettings(conversation)
        assertFalse(cleared?.containsKey("reasoningEffort") == true)
        assertEquals(inherited["maxTokens"], cleared?.get("maxTokens"))
        assertEquals(JsonObject(emptyMap()), high.copy(reasoningEffort = null).reasoningSettings(conversation.copy(llmSettings = null)))
    }

    @Test fun `reselecting the current model keeps effort while a different model clears it`() {
        assertEquals(state, reduceModelSelection(state, state.selectedModel).state)
        val changed = reduceModelSelection(state, "other").state
        assertNull(changed.reasoningEffort)
        assertTrue(changed.reasoningEffortOverridden)
    }

    @Test fun `cold conversation metadata initializes configuration without losing the draft`() {
        val waiting = state.copy(selectedModel = "default", reasoningEffort = null, draft = "Keep this message")
        val loaded = conversationListLoaded(waiting, listOf(conversation))
        assertEquals(conversation.model, loaded.selectedModel)
        assertEquals("low", loaded.reasoningEffort)
        assertEquals("Retained instructions", loaded.instructions)
        assertEquals("Keep this message", loaded.draft)
        assertFalse(loaded.canApplyComposerDefaults)
        assertEquals(conversation.model, waiting.withMissingConfiguration(conversation).selectedModel)
    }

    @Test fun `late metadata cannot overwrite an explicitly edited chat configuration`() {
        val edited = state.copy(selectedModel = "chosen", reasoningEffort = null, configurationEdited = true)
        assertEquals("chosen", conversationListLoaded(edited, listOf(conversation)).selectedModel)
        assertEquals(edited, edited.withMissingConfiguration(conversation))
    }
}
