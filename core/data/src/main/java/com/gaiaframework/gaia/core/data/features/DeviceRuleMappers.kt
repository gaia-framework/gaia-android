package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.DeviceEventRule
import com.gaiaframework.gaia.core.model.DeviceRuleCondition
import com.gaiaframework.gaia.core.model.DeviceRuleDraft
import com.gaiaframework.gaia.core.model.DeviceRuleEffect
import com.gaiaframework.gaia.core.model.DeviceRuleEffectTarget
import com.gaiaframework.gaia.core.network.dto.DeviceEventRuleDto
import com.gaiaframework.gaia.core.network.dto.DeviceRuleConditionDto
import com.gaiaframework.gaia.core.network.dto.DeviceRuleEffectDto
import com.gaiaframework.gaia.core.network.dto.DeviceRuleEffectTargetDto
import com.gaiaframework.gaia.core.network.dto.SaveDeviceEventRuleDto

internal fun DeviceEventRuleDto.toModel(): DeviceEventRule =
    DeviceEventRule(
        id = id,
        name = name,
        enabled = enabled,
        deviceId = deviceId,
        eventType = eventType,
        condition = condition?.toModel(),
        cooldownSeconds = cooldownSeconds,
        failureBackoffSeconds = failureBackoffSeconds,
        hourlyAttemptLimit = hourlyAttemptLimit,
        effects = effects.map(DeviceRuleEffectDto::toModel),
        lastTriggeredAt = lastTriggeredAt,
        attemptCount = attemptCount,
        failureCount = 0,
    )

private fun DeviceRuleConditionDto.toModel() =
    DeviceRuleCondition(
        operator = operator,
        path = path,
        value = value,
        timezone = timezone,
        start = start,
        end = end,
        original = original,
    )

private fun DeviceRuleEffectDto.toModel() =
    DeviceRuleEffect(
        id = id,
        type = type,
        enabled = enabled,
        required = required,
        delaySeconds = delaySeconds,
        label = label,
        delivery = delivery,
        title = title,
        message = message,
        instructions = instructions,
        notify = notify,
        notifyOnCompletion = notifyOnCompletion,
        includeEventMedia = includeEventMedia,
        target = target?.let { DeviceRuleEffectTarget(it.kind, it.deviceId) },
        action = action,
        payload = payload,
        requiredPermission = requiredPermission,
        timeoutMs = timeoutMs,
        operation = operation,
        sourceId = sourceId,
        profileId = profileId,
        maximumSeconds = maximumSeconds,
        prompt = prompt,
        frameCount = frameCount,
        retainEvidence = retainEvidence,
        original = original,
    )

internal fun DeviceRuleDraft.toDto(): SaveDeviceEventRuleDto =
    SaveDeviceEventRuleDto(
        name = name.ifBlank { null },
        enabled = enabled,
        deviceId = deviceId,
        eventType = eventType,
        condition = condition?.toDto(),
        cooldownSeconds = cooldownSeconds,
        failureBackoffSeconds = failureBackoffSeconds,
        hourlyAttemptLimit = hourlyAttemptLimit,
        effects = effects.map(DeviceRuleEffect::toDto),
    )

private fun DeviceRuleCondition.toDto() =
    DeviceRuleConditionDto(
        operator = operator,
        path = path,
        value = value,
        timezone = timezone,
        start = start,
        end = end,
        original = original,
    )

private fun DeviceRuleEffect.toDto() =
    DeviceRuleEffectDto(
        id = id,
        type = type,
        enabled = enabled,
        required = required,
        delaySeconds = delaySeconds,
        label = label,
        delivery = delivery,
        title = title,
        message = message,
        instructions = instructions,
        notify = notify,
        notifyOnCompletion = notifyOnCompletion,
        includeEventMedia = includeEventMedia,
        target = target?.let { DeviceRuleEffectTargetDto(it.kind, it.deviceId) },
        action = action,
        payload = payload,
        requiredPermission = requiredPermission,
        timeoutMs = timeoutMs,
        operation = operation,
        sourceId = sourceId,
        profileId = profileId,
        maximumSeconds = maximumSeconds,
        prompt = prompt,
        frameCount = frameCount,
        retainEvidence = retainEvidence,
        original = original,
    )
