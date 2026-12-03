package com.gaiaframework.gaia.core.model

const val MAX_PROJECT_DOCUMENT_BYTES = 20 * 1024 * 1024

data class Project(
    val id: String,
    val name: String,
    val instructions: String,
    val memoryMode: String,
    val pinned: Boolean,
    val revision: Int,
    val defaultAssistantId: String?,
)

data class ProjectChat(val id: String, val title: String, val projectId: String?)

data class ProjectChoice(val id: String, val name: String, val model: String? = null)

data class ProjectContextItem(
    val id: String,
    val label: String,
    val status: String? = null,
    val originalAvailable: Boolean = false,
)

data class ProjectDraft(
    val name: String,
    val instructions: String,
    val memoryMode: String,
    val assistantId: String?,
)
