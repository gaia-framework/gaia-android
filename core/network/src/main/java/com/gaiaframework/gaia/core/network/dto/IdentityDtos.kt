package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class IdentitySettingsDto(
    val mode: String,
    val available: Boolean,
    val learningAvailable: Boolean,
    val revision: Long,
    val conversationLearningEnabled: Boolean? = null,
    val historyEnabled: Boolean? = null,
    val reflectionConfigured: Boolean? = null,
    val shadow: Boolean = false,
    val voiceRoutes: Map<String, IdentityVoiceRouteDto>? = null,
    val worker: IdentityWorkerDto? = null,
)

@Serializable
data class IdentityWorkerDto(
    val status: String,
    val lastSeenAt: String?,
    val oldestPendingAgeMs: Long?,
)

@Serializable
data class AffectedTendencyDto(
    val id: String,
    val content: String,
)

@Serializable
data class IdentityVoiceRouteDto(
    val profile: Boolean,
    val selfMemoryTools: Boolean,
    val learnsFromFinalSpeech: Boolean,
)

@Serializable
data class IdentityRemovalImpactDto(
    val entries: Int,
    val derivedEntries: Int,
    val sharedLessons: Int,
    val affectedTendenciesTruncated: Boolean = false,
    val affectedTendencies: List<AffectedTendencyDto> = emptyList(),
)

@Serializable
data class IdentityEntryDto(
    val id: String,
    val kind: String,
    val content: String,
    val projectId: String?,
    val conversationId: String,
    val messageId: String,
    val evidence: String,
    val occurredAt: String,
    val recordedAt: String,
    val revision: Long,
    val pinned: Boolean,
    val retired: Boolean,
    val author: String,
    val previousContent: String? = null,
    val causeEntryId: String? = null,
)

@Serializable
data class IdentityDetailDto(
    val related: List<IdentityRelatedDto>,
    val actions: List<IdentityActionDto>,
)

@Serializable
data class IdentityRelatedDto(
    val relation: String,
    val entry: IdentityEntryDto,
)

@Serializable
data class IdentityActionDto(
    val functionName: String,
    val status: String,
)

@Serializable
data class IdentityPageDto(
    val entries: List<IdentityEntryDto>,
    val nextCursor: String? = null,
)

@Serializable
data class SetIdentityModeDto(
    val mode: String,
    val revision: Long,
)

@Serializable
data class IdentityEditDto(
    val revision: Long,
    val content: String? = null,
    val pinned: Boolean? = null,
    val retired: Boolean? = null,
)

@Serializable
data class ReflectionReceiptDto(
    val queued: Int,
)
