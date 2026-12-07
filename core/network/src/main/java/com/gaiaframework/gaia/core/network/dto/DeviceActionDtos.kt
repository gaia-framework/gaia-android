package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class DeviceActionDescriptorDto(
    val action: String,
    val label: String,
    val kind: String,
    val parameters: List<DeviceActionParameterDto> = emptyList(),
)

@Serializable
data class DeviceActionParameterDto(
    val name: String,
    val label: String,
    val type: String,
    val required: Boolean = false,
    val description: String? = null,
    val defaultValue: JsonElement? = null,
    val min: Double? = null,
    val max: Double? = null,
    val step: Double? = null,
    val unit: String? = null,
    val options: List<DeviceActionOptionDto> = emptyList(),
    val advanced: Boolean = false,
)

@Serializable
data class DeviceActionOptionDto(
    val label: String,
    val value: JsonElement,
)

@Serializable
data class DeviceActionAvailabilityDto(
    val action: String,
    val status: String,
    val reason: String? = null,
)

@Serializable
data class DeviceCapabilitySnapshotDto(
    val supportedEvents: List<String>? = null,
    val eventDescriptors: List<DeviceEventDescriptorDto>? = null,
    val supportedActions: List<String> = emptyList(),
    val actionDescriptors: List<DeviceActionDescriptorDto> = emptyList(),
    val actionAvailability: List<DeviceActionAvailabilityDto> = emptyList(),
    val realtimeMediaSources: List<CameraSourceDto> = emptyList(),
)
