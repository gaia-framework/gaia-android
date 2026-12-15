package com.gaiaframework.gaia.core.network.dto.insights

import kotlinx.serialization.Serializable

@Serializable
data class InsightReliabilityDto(
    val priorities: List<String>,
    val reserve: Int,
    val bypassCooldown: Boolean,
    val allowBusy: Boolean,
    val criticalQuiet: Boolean,
    val criticalCategories: List<String>,
    val criticalSources: List<String>,
    val alertProjects: List<String>,
    val autoReminders: Boolean,
    val leadMinutes: Int,
    val retryMinutes: Int,
    val retryLimit: Int,
    val planning: Boolean,
    val effortMinutes: Int,
    val travelMinutes: Int,
    val discoverDependencies: Boolean,
    val learnOutcomes: Boolean,
    val learnBehavior: Boolean? = null,
    val predictiveAlerts: Boolean? = null,
)

@Serializable
data class InsightDeliveryDto(
    val stage: String,
    val attempts: Int,
    val acknowledged: Boolean,
    val protected: Boolean,
    val canProtect: Boolean,
    val events: List<DeliveryEventDto>,
    val outcome: String? = null,
    val notificationId: String? = null,
)

@Serializable
data class DeliveryEventDto(
    val stage: String,
    val at: String,
    val detail: String,
)
