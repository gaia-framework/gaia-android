package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class ConversationListDto(
    val conversations: List<ConversationDto> = emptyList(),
)

@Serializable
data class ConversationDto(
    val id: String,
    val title: String,
    val model: String,
    @Serializable(with = FlexibleTimestampSerializer::class)
    val createdAt: String? = null,
    @Serializable(with = FlexibleTimestampSerializer::class)
    val lastActivityAt: String? = null,
    val hasUnread: Boolean? = null,
    val latestMessageSequence: JsonElement? = null,
    val lastReadMessageSequence: JsonElement? = null,
    val instructions: String? = null,
    val assistantId: String? = null,
    val settings: JsonObject? = null,
    val delegation: DelegationDto? = null,
    val fresh: Boolean? = null,
    val projectId: String? = null,
    val workUpdates: String? = null,
    val pinRevision: Long? = null,
    val pinnedAt: String? = null,
    val messagePagingSupported: Boolean? = null,
)

@Serializable
data class CreateConversationDto(
    val title: String,
    val model: String,
    val instructions: String? = null,
    // Omitted uses the project default. JsonNull explicitly requests no assistant.
    val assistantId: JsonElement? = null,
    val settings: JsonObject? = null,
    val delegation: DelegationDto? = null,
    val fresh: Boolean? = null,
    val projectId: String? = null,
    val workUpdates: String? = null,
)

@Serializable
data class WorkUpdatesDto(
    val workUpdates: String,
)

@Serializable
data class ReadConversationDto(
    val readThroughSequence: Long? = null,
)

@Serializable
data class UpdateInstructionsDto(
    val instructions: String,
)

@Serializable
data class RenameConversationDto(
    val title: String,
)

@Serializable
data class MessageVoiceDto(
    val sessionId: String,
    val kind: String,
    val taskId: String? = null,
    val contextRevision: Long? = null,
)

@Serializable
data class PinConversationDto(
    val pinned: Boolean,
    val pinRevision: Long,
    val clientMutationId: String,
)

@Serializable
data class MessagePageDto(
    val messages: kotlinx.serialization.json.JsonArray,
    val olderCursor: String? = null,
    val newerCursor: String? = null,
    val latestMessageSequence: Long? = null,
    val atLatest: Boolean,
)
