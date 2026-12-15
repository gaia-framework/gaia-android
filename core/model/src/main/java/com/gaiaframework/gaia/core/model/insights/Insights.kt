package com.gaiaframework.gaia.core.model.insights

data class InsightStatus(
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
) {
    val canNotify get() = available && !shadow && serverShadow != true && notificationsEnabled
    val canSpeak get() = available && !shadow && serverShadow != true && voiceEnabled
}

data class InsightPreferences(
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
    val reliability: InsightReliability? = null,
)

data class InsightSource(
    val id: String,
    val label: String,
    val kind: String,
    val description: String,
)

data class InsightPage(
    val items: List<Insight>,
    val nextCursor: String? = null,
)

data class Insight(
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
    val evidence: List<InsightEvidence> = emptyList(),
    val actions: List<String> = emptyList(),
    val activity: List<InsightActivity> = emptyList(),
    val revisions: List<InsightRevision> = emptyList(),
    val confirmedDueAt: String? = null,
    val investigation: String? = null,
    val priority: String? = null,
    val planningNote: String? = null,
    val delivery: InsightDelivery? = null,
)

data class InsightRevision(
    val revision: Long,
    val at: String,
    val reason: String,
)

data class InsightActivity(
    val action: String,
    val status: String,
    val at: String,
    val conversationId: String? = null,
    val runId: String? = null,
)

data class InsightEvidence(
    val label: String,
    val excerpt: String,
    val observedAt: String,
    val source: String,
    val conversationId: String? = null,
    val messageId: String? = null,
    val url: String? = null,
)

data class InsightPreview(
    val id: String,
    val title: String,
    val description: String,
    val expiresAt: String,
    val requiresApproval: Boolean,
    val action: String? = null,
    val parametersJson: String? = null,
)

data class InsightReceipt(
    val status: String,
    val summary: String,
    val conversationId: String? = null,
    val runId: String? = null,
)

data class InsightScope(
    val projectId: String? = null,
    val assistantId: String? = null,
)

enum class InsightFeed { Inbox, Briefing, History }

enum class InsightFeedback {
    Read,
    Snooze,
    Dismiss,
    Resolve,
    Inaccurate,
    WrongTiming,
    Fewer,
    Undo,
    Mute,
}

data class InsightSettings(
    val status: InsightStatus,
    val preferences: InsightPreferences,
    val sources: List<InsightSource>,
) {
    val previewOnly get() = status.shadow || status.serverShadow == true || preferences.shadow == true
    val alertsAvailable get() = status.canNotify && !previewOnly
    val voiceAvailable get() = status.canSpeak && !previewOnly
}
