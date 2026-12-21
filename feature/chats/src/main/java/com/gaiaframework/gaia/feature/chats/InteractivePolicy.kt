package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ImageToolPolicy
import com.gaiaframework.gaia.core.model.InteractiveMode
import com.gaiaframework.gaia.core.model.PresentationTool

internal val ChatsUiState.canAddAnswerDraft: Boolean
    get() = !isSending && draft.isEmpty() && attachments.isEmpty() && savedImages.isEmpty()

private val ChatsUiState.supportsInteractive: Boolean
    get() {
        val model = imageCatalog.chatModels.firstOrNull { it.id == selectedModel }
        return selectedAssistantId == null &&
            !imageCatalog.discoveryFailed &&
            imageCatalog.offersInteractiveAnswers &&
            model?.supportsTools == true &&
            model.supportsConversationalImageEditing != true
    }

internal val ChatsUiState.showInteractiveRequest: Boolean
    get() = supportsInteractive && composerDefaults.interactiveMode == InteractiveMode.OnRequest

internal fun ChatsUiState.runTools(assistantBound: Boolean): List<String> {
    val normal = ImageToolPolicy.tools(imageCatalog, selectedModel, selectedToolFunctions, assistantBound)
    val requested = composerDefaults.interactiveMode == InteractiveMode.Automatic || (showInteractiveRequest && interactiveRequested)
    return if (!assistantBound && supportsInteractive && requested) normal + PresentationTool.FUNCTION else normal
}
