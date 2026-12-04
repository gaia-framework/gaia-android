package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.features.ImageCatalogRepository
import com.gaiaframework.gaia.core.model.ImageCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class ChatImageDiscovery {
    private var request = 0L
    private var active: Job? = null

    fun refresh(
        scope: CoroutineScope,
        repository: ImageCatalogRepository,
        state: MutableStateFlow<ChatsUiState>,
    ) {
        val current = ++request
        active?.cancel()
        active =
            scope.launch {
                val catalog =
                    runCatching { repository.discover() }.getOrElse {
                        if (it is CancellationException) throw it
                        ImageCatalog(discoveryFailed = true)
                    }
                ensureActive()
                if (current == request) {
                    state.update { prior ->
                        val selected =
                            if (prior.selectedConversationId == null && prior.selectedAssistantId == null) {
                                availableChatModel(prior.selectedModel, catalog)
                            } else {
                                prior.selectedModel
                            }
                        prior.copy(imageCatalog = catalog, selectedModel = selected)
                    }
                }
            }
    }
}

internal fun availableChatModel(
    preferred: String,
    catalog: ImageCatalog,
): String {
    if (catalog.discoveryFailed || catalog.chatModels.any { it.id == preferred }) return preferred
    return catalog.chatModels.firstOrNull()?.id ?: preferred
}

internal fun ChatsUiState.availablePaintEditors(): List<com.gaiaframework.gaia.core.model.CatalogModel> {
    val chat = imageCatalog.chatModels.find { it.id == selectedModel }
    val selected = selectedAssistantId?.let { id -> assistants.find { it.id == id }?.tools.orEmpty() } ?: selectedToolFunctions
    val editingAvailable =
        imageCatalog.editingEnabled && !imageCatalog.discoveryFailed && imageCatalog.tools.any { it.name == "edit_image" }
    val toolChat = chat?.supportsTools == true && chat.supportsConversationalImageEditing != true
    if (!editingAvailable || !toolChat || "edit_image" !in selected) {
        return emptyList()
    }
    return imageCatalog.editingModels.filter { it.supportsMask }
}
