package com.gaiaframework.gaia.feature.devices

import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.model.DeviceRuleEffect
import com.gaiaframework.gaia.core.model.DeviceRuleEffectTarget

internal fun DeviceRuleEffectEditor.toEffect(
    editor: DeviceRuleEditor,
    devices: List<ConnectedDevice>,
): DeviceRuleEffect = unchangedOriginal() ?: editedEffect(editor, devices)

private fun DeviceRuleEffectEditor.unchangedOriginal(): DeviceRuleEffect? = original?.takeIf { it.toEditor().copy(key = key) == this }

private fun DeviceRuleEffectEditor.editedEffect(
    editor: DeviceRuleEditor,
    devices: List<ConnectedDevice>,
): DeviceRuleEffect {
    if (!editable) return requireNotNull(original) { "This action cannot be created here." }
    val base = baseEffect()
    val capabilities = RuleEffectCapabilities(editor, devices)
    return when (type) {
        "notify" -> contentEffect(base)
        "post_message" -> contentEffect(base).copy(notify = notify, includeEventMedia = includeEventMedia)
        "run_ai" ->
            contentEffect(base).copy(
                instructions =
                    instructions.trim().also {
                        require(it.length in 1..8_000) { "GAIA rules need instructions of up to 8000 characters." }
                    },
                notifyOnCompletion = notifyOnCompletion,
                includeEventMedia = includeEventMedia,
            )
        "invoke_device_action" -> deviceActionEffect(base, capabilities)
        "realtime_media" -> cameraEffect(base, capabilities)
        else -> error("Choose a supported action.")
    }
}

private fun DeviceRuleEffectEditor.baseEffect(): DeviceRuleEffect {
    require(label.trim().length <= 120) { "Action labels can contain up to 120 characters." }
    val delay =
        delaySeconds.trim().takeIf(String::isNotEmpty)?.let {
            requireNotNull(it.toIntOrNull()) { "Action delay must be a whole number." }.also { value ->
                require(value in 0..300) { "Action delay must be between 0 and 300 seconds." }
            }
        }
    return DeviceRuleEffect(
        id = original?.id ?: key,
        type = type,
        enabled = enabled,
        required = required,
        delaySeconds = delay,
        label = label.trim().takeIf(String::isNotEmpty),
        original = original?.original.takeIf { original?.type == type },
    )
}

private fun DeviceRuleEffectEditor.contentEffect(base: DeviceRuleEffect): DeviceRuleEffect {
    require(title.trim().length <= 160) { "Titles can contain up to 160 characters." }
    require(message.trim().length <= 4_000) { "Messages can contain up to 4000 characters." }
    val allowed =
        if (type == "notify") {
            setOf("notification_only", "origin_conversation", "dedicated_conversation")
        } else {
            setOf("origin_conversation", "dedicated_conversation")
        }
    require(delivery in allowed) { "Choose an available delivery destination." }
    return base.copy(
        delivery = delivery,
        title = title.trim().takeIf(String::isNotEmpty),
        message = message.trim().takeIf(String::isNotEmpty),
    )
}

private fun DeviceRuleEffectEditor.target(): DeviceRuleEffectTarget {
    require(targetKind in setOf("event_device", "device")) { "Choose a supported action target." }
    require(targetKind != "device" || targetDeviceId.isNotBlank()) { "Choose a target device." }
    return DeviceRuleEffectTarget(targetKind, targetDeviceId.takeIf { targetKind == "device" })
}

private fun DeviceRuleEffectEditor.deviceActionEffect(
    base: DeviceRuleEffect,
    capabilities: RuleEffectCapabilities,
): DeviceRuleEffect {
    require(action.trim().length in 1..160) { "Choose a device action." }
    require(action in capabilities.actions(this) || unchangedDeviceAction(capabilities.editor)) {
        "The target does not advertise this action. Refresh devices or choose another target."
    }
    require(requiredPermission in setOf("", "read", "write", "shell", "gui")) { "Choose a supported permission category." }
    val timeout =
        timeoutMs.trim().takeIf(String::isNotEmpty)?.let {
            requireNotNull(it.toIntOrNull()) { "Timeout must be a whole number." }.also { value ->
                require(value in 500..120_000) { "Timeout must be between 500 and 120000 milliseconds." }
            }
        }
    return base.copy(
        target = target(),
        action = action.trim(),
        payload = actionPayload(capabilities.descriptor(this)),
        requiredPermission = requiredPermission.takeIf(String::isNotEmpty),
        timeoutMs = timeout,
    )
}

private fun DeviceRuleEffectEditor.cameraEffect(
    base: DeviceRuleEffect,
    capabilities: RuleEffectCapabilities,
): DeviceRuleEffect {
    require(operation in setOf("start_stream", "start_recording", "analyze_stream")) { "Choose a camera operation." }
    require(sourceId.length in 1..80 && profileId.length in 1..80) { "Choose a camera source and quality profile." }
    val advertised = capabilities.sources(this).any { it.sourceId == sourceId && it.profiles.any { profile -> profile.id == profileId } }
    require(advertised || unchangedCamera(capabilities.editor)) { "Choose a camera profile advertised by the target device." }
    val maximum = requireNotNull(maximumSeconds.toIntOrNull()) { "Maximum duration must be a whole number." }
    require(maximum in 30..1800) { "Rule camera streams can last between 30 and 1800 seconds." }
    val result = base.copy(target = target(), operation = operation, sourceId = sourceId, profileId = profileId, maximumSeconds = maximum)
    return if (operation == "analyze_stream") analysisEffect(result) else result
}

private fun DeviceRuleEffectEditor.analysisEffect(base: DeviceRuleEffect): DeviceRuleEffect {
    require(prompt.trim().length in 1..8_000) { "Camera analysis needs a prompt of up to 8000 characters." }
    val frames = requireNotNull(frameCount.toIntOrNull()) { "Frame count must be a whole number." }
    require(frames in 1..5) { "Camera analysis can sample between one and five frames." }
    return base.copy(prompt = prompt.trim(), frameCount = frames, retainEvidence = retainEvidence)
}

private fun DeviceRuleEffectEditor.sameTarget(editor: DeviceRuleEditor): Boolean {
    val previous = original ?: return false
    val previousKind = previous.target?.kind ?: "event_device"
    return previousKind == targetKind &&
        previous.target?.deviceId.orEmpty() == targetDeviceId &&
        (targetKind != "event_device" || editor.deviceId == editor.originalDeviceId)
}

private fun DeviceRuleEffectEditor.unchangedDeviceAction(editor: DeviceRuleEditor): Boolean {
    val previous = original ?: return false
    return sameTarget(editor) && action == previous.action && parameterEdits.isEmpty() && payload == (previous.payload?.toString() ?: "{}")
}

private fun DeviceRuleEffectEditor.unchangedCamera(editor: DeviceRuleEditor): Boolean {
    val previous = original ?: return false
    return sameTarget(editor) && sourceId == previous.sourceId && profileId == previous.profileId && operation == previous.operation
}
