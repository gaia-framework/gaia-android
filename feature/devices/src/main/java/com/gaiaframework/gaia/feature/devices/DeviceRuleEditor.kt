package com.gaiaframework.gaia.feature.devices

import com.gaiaframework.gaia.core.model.DeviceRuleCondition
import com.gaiaframework.gaia.core.model.DeviceRuleEffect
import java.util.UUID

data class DeviceRuleEditor(
    val id: String? = null,
    val name: String = "",
    val enabled: Boolean = true,
    val deviceId: String = "",
    val eventType: String = "",
    val conditionOperator: String = "",
    val conditionPath: String = "",
    val conditionValue: String = "",
    val conditionValueKind: String = "text",
    val timezone: String = "",
    val startTime: String = "08:00",
    val endTime: String = "18:00",
    val originalCondition: DeviceRuleCondition? = null,
    val originalDeviceId: String = "",
    val cooldownSeconds: String = "300",
    val failureBackoffSeconds: String = "60",
    val hourlyAttemptLimit: String = "12",
    val effects: List<DeviceRuleEffectEditor> = listOf(DeviceRuleEffectEditor()),
    val error: String? = null,
) {
    val actionType: String get() = effects.firstOrNull()?.type.orEmpty()
    val instructions: String get() = effects.firstOrNull()?.instructions.orEmpty()

    override fun toString(): String = "DeviceRuleEditor(<redacted>)"
}

data class DeviceRuleEffectEditor(
    val key: String = UUID.randomUUID().toString(),
    val type: String = "notify",
    val enabled: Boolean = true,
    val required: Boolean = true,
    val delaySeconds: String = "",
    val label: String = "",
    val delivery: String = if (type == "notify") "notification_only" else "dedicated_conversation",
    val title: String = "",
    val message: String = "",
    val instructions: String = "",
    val notify: Boolean = true,
    val notifyOnCompletion: Boolean = true,
    val includeEventMedia: Boolean = false,
    val targetKind: String = "event_device",
    val targetDeviceId: String = "",
    val action: String = "",
    val payload: String = "{}",
    val parameterEdits: Map<String, String> = emptyMap(),
    val requiredPermission: String = "write",
    val timeoutMs: String = "",
    val operation: String = "start_stream",
    val sourceId: String = "",
    val profileId: String = "",
    val maximumSeconds: String = "300",
    val prompt: String = "",
    val frameCount: String = "1",
    val retainEvidence: Boolean = false,
    val original: DeviceRuleEffect? = null,
) {
    val editable: Boolean get() =
        type in SUPPORTED_RULE_EFFECTS &&
            (type !in TARGETED_RULE_EFFECTS || targetKind in setOf("event_device", "device"))

    override fun toString(): String = "DeviceRuleEffectEditor(type=$type)"
}

internal val SUPPORTED_RULE_EFFECTS = setOf("notify", "post_message", "run_ai", "invoke_device_action", "realtime_media")
internal val TARGETED_RULE_EFFECTS = setOf("invoke_device_action", "realtime_media")
internal val SUPPORTED_RULE_CONDITIONS = setOf("", "payload_equals", "number_greater_than", "number_less_than", "time_window")

internal fun DeviceRuleEffectEditor.changeType(value: String): DeviceRuleEffectEditor =
    DeviceRuleEffectEditor(
        key = key,
        type = value,
        enabled = enabled,
        required = required,
        delaySeconds = delaySeconds,
        label = label,
        delivery = if (value == "notify") "notification_only" else "dedicated_conversation",
    )
