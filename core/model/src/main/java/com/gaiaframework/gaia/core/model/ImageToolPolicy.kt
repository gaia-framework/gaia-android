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
        val available = catalog.tools.map { it.name }.toSet() + catalog.codeChatFunctions
        return selected.distinct().filter { name ->
            !PresentationTool.reserved(name) && name in available && (name !in editingTools || catalog.editingEnabled)
        }
    }

    fun guidance(
        catalog: ImageCatalog,
        modelId: String,
        selected: List<String>,
        assistantTools: List<String>?,
        paintedSelection: Boolean = false,
    ): String {
        val model = catalog.chatModels.firstOrNull { it.id == modelId }
        return when {
            model?.supportsConversationalImageEditing == true -> "Describe your changes. This model edits images directly in conversation."
            catalog.discoveryFailed -> "Image capabilities could not load. Retry discovery before requesting an edit."
            !catalog.editingEnabled -> "Image editing is unavailable on this server."
            model?.supportsTools != true -> "This chat model does not support the Image Editing tool."
            paintedSelection -> "Describe your edit to the painted area. Clear the selection to use other tools."
            else -> toolGuidance(catalog, assistantTools ?: selected, assistantTools != null)
        }
    }

    private fun toolGuidance(
        catalog: ImageCatalog,
        tools: List<String>,
        assistant: Boolean,
    ): String {
        val available = catalog.tools.map { it.name }.toSet()
        val active = available.intersect(tools.toSet())
        val settings = if (assistant) "the assistant configuration" else "native tool settings"
        return when {
            active.containsAll(editingTools) -> "Describe your edits or ask for layers. Preparing layers requires approval."
            "layerize_image" in active -> "Ask to separate this image into layers. GAIA will ask for approval first."
            "edit_image" in active -> "Image Editing is on. Describe your changes; approval may be required."
            available.containsAll(editingTools) -> "Enable edit_image for edits or layerize_image for layers in $settings."
            "layerize_image" in available -> "To separate this image into layers, enable layerize_image in $settings."
            else -> "Image Editing is off. Enable edit_image in $settings."
        }
    }
}
