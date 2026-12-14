package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.model.insights.DeliveryEvent
import com.gaiaframework.gaia.core.model.insights.InsightDelivery
import com.gaiaframework.gaia.core.model.insights.InsightReliability
import com.gaiaframework.gaia.core.network.dto.insights.InsightDeliveryDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightReliabilityDto

internal fun InsightReliabilityDto.toDomain() =
    InsightReliability(
        priorities = priorities,
        reserve = reserve,
        bypassCooldown = bypassCooldown,
        allowBusy = allowBusy,
        criticalQuiet = criticalQuiet,
        criticalCategories = criticalCategories,
        criticalSources = criticalSources,
        alertProjects = alertProjects,
        autoReminders = autoReminders,
        leadMinutes = leadMinutes,
        retryMinutes = retryMinutes,
        retryLimit = retryLimit,
        planning = planning,
        effortMinutes = effortMinutes,
        travelMinutes = travelMinutes,
        discoverDependencies = discoverDependencies,
        learnOutcomes = learnOutcomes,
        learnBehavior = learnBehavior,
        predictiveAlerts = predictiveAlerts,
    )

internal fun InsightReliability.toDto() =
    InsightReliabilityDto(
        priorities = priorities,
        reserve = reserve,
        bypassCooldown = bypassCooldown,
        allowBusy = allowBusy,
        criticalQuiet = criticalQuiet,
        criticalCategories = criticalCategories,
        criticalSources = criticalSources,
        alertProjects = alertProjects,
        autoReminders = autoReminders,
        leadMinutes = leadMinutes,
        retryMinutes = retryMinutes,
        retryLimit = retryLimit,
        planning = planning,
        effortMinutes = effortMinutes,
        travelMinutes = travelMinutes,
        discoverDependencies = discoverDependencies,
        learnOutcomes = learnOutcomes,
        learnBehavior = learnBehavior,
        predictiveAlerts = predictiveAlerts,
    )

internal fun InsightDeliveryDto.toDomain() =
    InsightDelivery(
        stage = stage,
        attempts = attempts,
        acknowledged = acknowledged,
        protected = protected,
        canProtect = canProtect,
        events = events.map { DeliveryEvent(it.stage, it.at, it.detail) },
        outcome = outcome,
        notificationId = notificationId,
    )
