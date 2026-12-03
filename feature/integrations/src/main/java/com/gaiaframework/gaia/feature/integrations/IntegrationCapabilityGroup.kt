package com.gaiaframework.gaia.feature.integrations

import com.gaiaframework.gaia.core.model.IntegrationCapability

internal data class IntegrationCapabilityGroup(
    val label: String,
    val capabilities: List<IntegrationCapability>,
)

internal fun integrationCapabilityGroups(
    capabilities: List<IntegrationCapability>,
    serviceNames: Map<String, String>,
): List<IntegrationCapabilityGroup> =
    capabilities
        .groupBy { capability ->
            capability.id.substringBefore('.').takeIf { it in serviceNames } ?: "other"
        }.map { (service, choices) -> IntegrationCapabilityGroup(serviceNames[service] ?: "Other access", choices) }
