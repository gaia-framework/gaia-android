package com.gaiaframework.gaia.core.model

enum class IdentityMode { OFF, USE, LEARN }

enum class IdentityKind { EXPERIENCE, REFLECTION, PREFERENCE, LESSON }

data class IdentitySettings(
    val mode: IdentityMode,
    val available: Boolean,
    val learningAvailable: Boolean,
    val revision: Long,
    val conversationLearningEnabled: Boolean? = null,
    val historyEnabled: Boolean? = null,
    val reflectionConfigured: Boolean? = null,
    val shadow: Boolean = false,
    val voiceRoutes: Map<String, IdentityVoiceRoute>? = null,
    val worker: IdentityWorker? = null,
)

data class IdentityWorker(
    val status: String,
    val lastSeenAt: String?,
    val oldestPendingAgeMs: Long?,
)

data class AffectedTendency(
    val id: String,
    val content: String,
)

data class IdentityVoiceRoute(
    val profile: Boolean,
    val selfMemoryTools: Boolean,
    val learnsFromFinalSpeech: Boolean,
)

data class IdentityRemovalImpact(
    val entries: Int,
    val derivedEntries: Int,
    val sharedLessons: Int,
    val affectedTendenciesTruncated: Boolean = false,
    val affectedTendencies: List<AffectedTendency> = emptyList(),
)

data class IdentityEntry(
    val id: String,
    val kind: IdentityKind,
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

data class IdentitySupportingRecords(
    val related: List<RelatedIdentityEntry>,
    val actions: List<IdentityReceipt>,
)

data class RelatedIdentityEntry(
    val relation: String,
    val entry: IdentityEntry,
)

data class IdentityReceipt(
    val functionName: String,
    val status: String,
)

data class IdentityPage(
    val entries: List<IdentityEntry>,
    val nextCursor: String? = null,
)

data class IdentityFilter(
    val query: String = "",
    val kind: IdentityKind? = null,
    val projectId: String? = null,
    val author: String? = null,
    val status: String? = null,
    val from: String? = null,
    val to: String? = null,
    val limit: Int? = null,
)

data class IdentityEdit(
    val revision: Long,
    val content: String? = null,
    val pinned: Boolean? = null,
    val retired: Boolean? = null,
)
