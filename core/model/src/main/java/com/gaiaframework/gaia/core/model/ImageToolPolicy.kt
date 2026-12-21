package com.gaiaframework.gaia.core.model

object ImageToolPolicy {
    fun tools(
        catalog: ImageCatalog,
        modelId: String,
        selected: List<String>,
        assistantBound: Boolean,
    ): List<String> {
        if (assistantBound || catalog.discoveryFailed) return emptyList()
        val model = catalog.chatModels.firstOrNull { it.id == modelId }
        if (model?.supportsTools != true || model.supportsConversationalImageEditing == true) return emptyList()
        val available = catalog.tools.map { it.name }.toSet()
        return selected.distinct().filter { name ->
            !PresentationTool.reserved(name) && name in available && (name != "edit_image" || catalog.editingEnabled)
        }
    }

    fun guidance(
        catalog: ImageCatalog,
        modelId: String,
        selected: List<String>,
        assistantTools: List<String>?,
    ): String {
        val model = catalog.chatModels.firstOrNull { it.id == modelId }
        return when {
            model?.supportsConversationalImageEditing == true -> "Describe your changes. This model edits images directly in conversation."
            catalog.discoveryFailed -> "Image capabilities could not load. Retry discovery before requesting an edit."
            !catalog.editingEnabled -> "Image editing is unavailable on this server."
            model?.supportsTools != true -> "This chat model does not support the Image Editing tool."
            "edit_image" in (assistantTools ?: selected) -> "Image Editing is on. Describe your changes; approval may be required."
            else ->
                "Image Editing is off. Enable edit_image in " +
                    if (assistantTools != null) "the assistant configuration." else "native tool settings."
        }
    }
}
