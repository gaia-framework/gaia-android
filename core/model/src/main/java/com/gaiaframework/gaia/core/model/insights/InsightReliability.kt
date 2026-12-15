package com.gaiaframework.gaia.core.model.insights

data class InsightReliability(
    val priorities: List<String> = emptyList(),
    val reserve: Int = 0,
    val bypassCooldown: Boolean = false,
    val allowBusy: Boolean = false,
    val criticalQuiet: Boolean = false,
    val criticalCategories: List<String> = emptyList(),
    val criticalSources: List<String> = emptyList(),
    val alertProjects: List<String> = emptyList(),
    val autoReminders: Boolean = false,
    val leadMinutes: Int = 15,
    val retryMinutes: Int = 0,
    val retryLimit: Int = 0,
    val planning: Boolean = false,
    val effortMinutes: Int = 30,
    val travelMinutes: Int = 0,
    val discoverDependencies: Boolean = false,
    val learnOutcomes: Boolean = false,
    val learnBehavior: Boolean? = null,
    val predictiveAlerts: Boolean? = null,
)

data class InsightDelivery(
    val stage: String,
    val attempts: Int,
    val acknowledged: Boolean,
    val protected: Boolean,
    val canProtect: Boolean,
    val events: List<DeliveryEvent>,
    val outcome: String? = null,
    val notificationId: String? = null,
)

data class DeliveryEvent(
    val stage: String,
    val at: String,
    val detail: String,
)

enum class InsightResponse(
    val key: String,
    val feedback: Boolean = false,
) {
    Acknowledge("acknowledge"),
    Received("received"),
    Protect("protect"),
    Unprotect("unprotect"),
    Useful("useful", true),
    BadTiming("bad_timing", true),
    PreferPush("prefer_push", true),
    PreferVoice("prefer_voice", true),
    Accurate("accurate", true),
    Incorrect("incorrect", true),
    AlreadyDone("already_done", true),
    Missed("missed", true),
    ClearOutcome("clear_outcome", true),
}
