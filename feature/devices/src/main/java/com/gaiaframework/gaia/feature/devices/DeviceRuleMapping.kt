package com.gaiaframework.gaia.feature.devices

import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.model.DeviceEventRule
import com.gaiaframework.gaia.core.model.DeviceRuleCondition
import com.gaiaframework.gaia.core.model.DeviceRuleDraft
import com.gaiaframework.gaia.core.model.DeviceRuleEffect
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.util.UUID

internal fun DeviceEventRule.toEditor() =
    DeviceRuleEditor(
        id = id,
        name = name,
        enabled = enabled,
        deviceId = deviceId.orEmpty(),
        originalDeviceId = deviceId.orEmpty(),
        eventType = eventType,
        conditionOperator = conditionOperator.orEmpty(),
        conditionPath = conditionPath.orEmpty(),
        conditionValue = condition.editorValue(),
        conditionValueKind = condition.valueKind(),
        timezone = condition?.timezone.orEmpty(),
        startTime = condition?.start ?: "08:00",
        endTime = condition?.end ?: "18:00",
        originalCondition = condition,
        cooldownSeconds = cooldownSeconds.toString(),
        failureBackoffSeconds = failureBackoffSeconds.toString(),
        hourlyAttemptLimit = hourlyAttemptLimit.toString(),
        effects = effects.map(DeviceRuleEffect::toEditor),
    )

internal fun DeviceRuleCondition?.valueKind(): String {
    if (this == null) return "text"
    val content = value
    return when {
        content !is JsonPrimitive -> "json"
        content.isString -> "text"
        content.booleanOrNull != null -> "boolean"
        content.content == "null" -> "json"
        else -> "number"
    }
}

internal fun DeviceRuleEffect.toEditor() = contentEditor().withTarget(this).withCamera(this)

private fun DeviceRuleEffect.contentEditor() =
    DeviceRuleEffectEditor(
        key = id ?: UUID.randomUUID().toString(),
        type = type,
        enabled = enabled,
        required = required,
        delaySeconds = delaySeconds?.toString().orEmpty(),
        label = label.orEmpty(),
        delivery = delivery ?: defaultDelivery(type),
        title = title.orEmpty(),
        message = message.orEmpty(),
        instructions = instructions.orEmpty(),
        notify = notify ?: true,
        notifyOnCompletion = notifyOnCompletion ?: true,
        includeEventMedia = includeEventMedia ?: false,
        original = this,
    )

private fun DeviceRuleEffectEditor.withTarget(value: DeviceRuleEffect) =
    copy(
        targetKind = value.target?.kind ?: "event_device",
        targetDeviceId = value.target?.deviceId.orEmpty(),
        action = value.action.orEmpty(),
        payload = value.payload?.toString() ?: "{}",
        requiredPermission = value.requiredPermission ?: "write",
        timeoutMs = value.timeoutMs?.toString().orEmpty(),
    )

private fun DeviceRuleEffectEditor.withCamera(value: DeviceRuleEffect) =
    copy(
        operation = value.operation ?: "start_stream",
        sourceId = value.sourceId.orEmpty(),
        profileId = value.profileId.orEmpty(),
        maximumSeconds = (value.maximumSeconds ?: 300).toString(),
        prompt = value.prompt.orEmpty(),
        frameCount = (value.frameCount ?: 1).toString(),
        retainEvidence = value.retainEvidence ?: false,
    )

private fun defaultDelivery(type: String) = if (type == "notify") "notification_only" else "dedicated_conversation"

internal fun DeviceEventRule.toDraft(enabled: Boolean = this.enabled) =
    DeviceRuleDraft(
        name,
        enabled,
        deviceId,
        eventType,
        condition,
        cooldownSeconds,
        failureBackoffSeconds,
        hourlyAttemptLimit,
        effects,
    )

internal fun DeviceRuleEditor.toDraft(devices: List<ConnectedDevice> = emptyList()): DeviceRuleDraft {
    require(eventType.trim().length in 1..160) { "Choose or enter an event type of up to 160 characters." }
    require(name.trim().length <= 160) { "Rule names can contain up to 160 characters." }
    require(effects.size in 1..10) { "A rule needs between one and ten actions." }
    val mapped = effects.map { it.toEffect(this, devices) }
    val expensive = mapped.any { it.type in setOf("run_ai", "realtime_media") }
    val action = mapped.any { it.type == "invoke_device_action" }
    val cooldownMinimum =
        if (expensive) {
            30
        } else if (action) {
            5
        } else {
            0
        }
    return DeviceRuleDraft(
        name = name.trim(),
        enabled = enabled,
        deviceId = deviceId.trim().ifEmpty { null },
        eventType = eventType.trim(),
        condition = ruleCondition(),
        cooldownSeconds = ruleSafety(cooldownSeconds, cooldownMinimum..86_400, "Cooldown"),
        failureBackoffSeconds = ruleSafety(failureBackoffSeconds, (if (expensive) 60 else 0)..86_400, "Failure backoff"),
        hourlyAttemptLimit = ruleSafety(hourlyAttemptLimit, 1..10_000, "Hourly attempt limit"),
        effects = mapped,
    )
}

private fun ruleSafety(
    value: String,
    range: IntRange,
    label: String,
): Int {
    val number = value.trim().toIntOrNull() ?: error("$label must be a whole number.")
    return number.coerceIn(range)
}

internal fun DeviceRuleCondition?.editorValue(): String = (this?.value as? JsonPrimitive)?.content ?: this?.value?.toString().orEmpty()
