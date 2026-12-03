package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonElement

data class DeviceActionDescriptor(
    val action: String,
    val label: String,
    val kind: String,
    val parameters: List<DeviceActionParameter> = emptyList(),
)

data class DeviceActionParameter(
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
    val options: List<DeviceActionOption> = emptyList(),
    val advanced: Boolean = false,
)

data class DeviceActionOption(
    val label: String,
    val value: JsonElement,
)

data class DeviceActionAvailability(
    val action: String,
    val status: String,
    val reason: String? = null,
)
