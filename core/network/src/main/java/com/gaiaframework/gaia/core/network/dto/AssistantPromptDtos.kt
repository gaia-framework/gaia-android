package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class AssistantToolDto(
    val name: String,
)

@Serializable
data class AssistantDto(
    val id: String,
    val name: String,
    val description: String? = null,
    val model: String? = null,
    val instructions: String? = null,
    val tools: List<AssistantToolDto>? = null,
    val delegation: DelegationDto? = null,
    val voiceDelegationMode: String? = null,
)

@Serializable
data class AssistantListDto(
    val assistants: List<AssistantDto> = emptyList(),
)

@Serializable
data class AssistantEnvelopeDto(
    val assistant: AssistantDto,
)

@Serializable
data class CreateAssistantDto(
    val name: String,
    val description: String,
    val model: String,
    val instructions: String,
    val tools: List<AssistantToolDto>,
    val delegation: DelegationDto? = null,
    val voiceDelegationMode: String? = null,
)

@Serializable
data class PromptDto(
    val id: String,
    val name: String,
    val description: String? = null,
    val content: JsonElement? = null,
)

@Serializable
data class PromptListDto(
    val prompts: List<PromptDto> = emptyList(),
)

@Serializable
data class PromptEnvelopeDto(
    val prompt: PromptDto,
)

@Serializable
data class SavePromptDto(
    val name: String,
    val description: String? = null,
    val content: JsonElement,
)
