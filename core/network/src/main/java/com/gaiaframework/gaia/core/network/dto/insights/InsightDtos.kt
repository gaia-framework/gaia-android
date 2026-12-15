package com.gaiaframework.gaia.core.network.dto.insights

import kotlinx.serialization.Serializable

@Serializable
data class InsightStatusDto(
    val available: Boolean,
    val shadow: Boolean,
    val running: Boolean,
    val oldestDueSeconds: Long? = null,
    val modelEnabled: Boolean,
    val actionsEnabled: Boolean,
    val serverTime: String,
    val notificationsEnabled: Boolean = true,
    val voiceEnabled: Boolean = true,
    val reviewEnabled: Boolean = false,
    val modelRequestCeiling: Int? = null,
    val serverShadow: Boolean? = null,
    val notificationCeiling: Int? = null,
    val timedReminders: Boolean = false,
    val continuityEnabled: Boolean = false,
    val reliabilityEnabled: Boolean = false,
    val automaticRemindersEnabled: Boolean? = null,
)

@Serializable
data class InsightPreferencesDto(
    val revision: Long,
    val enabled: Boolean,
    val paused: Boolean,
    val level: String,
    val categories: List<String>,
    val sources: List<String>,
    val timeZone: String,
    val quietStart: String,
    val quietEnd: String,
    val dailyLimit: Int,
    val briefingTime: String? = null,
    val voice: Boolean,
    val personalize: Boolean,
    val model: Boolean,
    val investigate: Boolean,
    val toast: Boolean,
    val push: Boolean,
    val semantic: Boolean? = null,
    val dailyModelLimit: Int? = null,
    val clarifyDates: Boolean? = null,
    val shadow: Boolean? = null,
    val respectAvailability: Boolean? = null,
    val reflectOnFeedback: Boolean? = null,
    val focusUntil: String? = null,
    val reliability: InsightReliabilityDto? = null,
)

@Serializable
data class InsightSourceDto(
    val id: String,
    val label: String,
    val kind: String,
    val description: String,
)

@Serializable
data class InsightPageDto(
    val items: List<InsightDto>,
    val nextCursor: String? = null,
)

@Serializable
data class InsightDto(
    val id: String,
    val revision: Long,
    val kind: String,
    val title: String,
    val summary: String,
    val why: String,
    val classification: String,
    val state: String,
    val urgent: Boolean,
    val read: Boolean,
    val createdAt: String,
    val verifiedAt: String,
    val expiresAt: String,
    val snoozedUntil: String? = null,
    val projectId: String? = null,
    val assistantId: String? = null,
    val evidence: List<InsightEvidenceDto> = emptyList(),
    val actions: List<String> = emptyList(),
    val activity: List<InsightActivityDto> = emptyList(),
    val revisions: List<InsightRevisionDto> = emptyList(),
    val confirmedDueAt: String? = null,
    val investigation: String? = null,
    val priority: String? = null,
    val planningNote: String? = null,
    val delivery: InsightDeliveryDto? = null,
)

@Serializable
data class InsightRevisionDto(
    val revision: Long,
    val at: String,
    val reason: String,
)

@Serializable
data class InsightActivityDto(
    val action: String,
    val status: String,
    val at: String,
    val conversationId: String? = null,
    val runId: String? = null,
)

@Serializable
data class InsightEvidenceDto(
    val label: String,
    val excerpt: String,
    val observedAt: String,
    val source: String,
    val conversationId: String? = null,
    val messageId: String? = null,
    val url: String? = null,
)

@Serializable
data class InsightPreviewDto(
    val id: String,
    val title: String,
    val description: String,
    val expiresAt: String,
    val requiresApproval: Boolean,
)

@Serializable
data class InsightReceiptDto(
    val status: String,
    val summary: String,
    val conversationId: String? = null,
    val runId: String? = null,
)

@Serializable
data class InsightSourceListDto(
    val sources: List<InsightSourceDto>,
)

@Serializable
data class InsightFeedbackDto(
    val revision: Long,
    val action: String,
    val until: String? = null,
)

@Serializable
data class PreviewRequestDto(
    val revision: Long,
    val action: String,
    val reminderTiming: String? = null,
    val remindAt: String? = null,
)

@Serializable
data class ExecuteRequestDto(
    val revision: Long,
    val previewId: String,
)

@Serializable
data class VoiceRequestDto(
    val conversationId: String,
    val sessionId: String,
    val briefing: Boolean? = null,
    val offerId: String? = null,
    val answer: String? = null,
)

@Serializable
data class VoiceOfferDto(
    val announcement: String? = null,
    val offerId: String? = null,
    val count: Int? = null,
    val briefing: String? = null,
)

@Serializable
data class RefreshReceiptDto(
    val queued: Int,
)

@Serializable
data class ClearReceiptDto(
    val cleared: Int,
)
