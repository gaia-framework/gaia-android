package com.gaiaframework.gaia.core.model

object ImageToolPolicy {
    private val editingTools = setOf("edit_image", "layerize_image")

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
            !PresentationTool.reserved(name) && name in available && (name !in editingTools || catalog.editingEnabled)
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
            else -> toolGuidance(catalog, assistantTools ?: selected, assistantTools != null)
        }
    }

    private fun toolGuidance(
        catalog: ImageCatalog,
        tools: List<String>,
        assistant: Boolean,
    ): String =
        when {
            "layerize_image" in tools && catalog.tools.any { it.name == "layerize_image" } ->
                if ("edit_image" in tools) {
                    "Describe your edits or ask for layers. Preparing layers requires approval."
                } else {
                    "Ask to separate this image into layers. GAIA will ask for approval first."
                }
            "edit_image" in tools -> "Image Editing is on. Describe your changes; approval may be required."
            else ->
                "Image Editing is off. Enable edit_image in " +
                    if (assistant) "the assistant configuration." else "native tool settings."
        }
}
