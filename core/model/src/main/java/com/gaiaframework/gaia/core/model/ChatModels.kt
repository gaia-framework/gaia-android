package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonObject

data class ConversationSummary(
    val id: String,
    val title: String,
    val model: String,
    val createdAt: String?,
    val lastActivityAt: String?,
    val hasUnread: Boolean,
    val latestMessageSequence: Long?,
    val lastReadMessageSequence: Long?,
    val instructions: String?,
    val assistantId: String?,
    val reasoningEffort: String? = null,
    val llmSettings: JsonObject? = null,
    val delegationEnabled: Boolean = false,
    val fresh: Boolean? = null,
    val projectId: String? = null,
    val workUpdates: WorkUpdates? = null,
    val agentTeam: TeamChoice? = null,
    val pinRevision: Long? = null,
    val pinnedAt: String? = null,
    val messagePagingSupported: Boolean? = null,
)

data class NewConversation(
    val title: String,
    val model: String,
    val instructions: String? = null,
    val assistantId: String? = null,
    val settings: JsonObject? = null,
    val delegationEnabled: Boolean? = null,
    val fresh: Boolean? = null,
    val workUpdates: WorkUpdates? = null,
    val agentTeam: TeamChoice? = null,
)

data class ConversationMessage(
    val id: String,
    val sequence: Long?,
    val role: String,
    val name: String?,
    val content: List<RunContent>,
    val timestamp: String?,
    val conversationId: String?,
    val voice: MessageVoice? = null,
    val runId: String? = null,
    val webSources: MessageWebSources? = null,
    val conversationSources: List<ConversationSource> = emptyList(),
)

data class MessageVoice(
    val sessionId: String,
    val kind: String,
    val taskId: String? = null,
    val contextRevision: Long? = null,
    val entryId: String? = null,
)

data class ChatDraft(
    val conversationId: String?,
    val text: String,
)
