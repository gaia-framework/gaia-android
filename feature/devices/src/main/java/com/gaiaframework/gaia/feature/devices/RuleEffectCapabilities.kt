package com.gaiaframework.gaia.feature.devices

import com.gaiaframework.gaia.core.model.CameraSource
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.model.DeviceActionDescriptor

internal data class RuleEffectCapabilities(
    val editor: DeviceRuleEditor,
    val devices: List<ConnectedDevice>,
) {
    fun targets(effect: DeviceRuleEffectEditor): List<ConnectedDevice> =
        when {
            effect.targetKind == "device" -> devices.filter { it.id == effect.targetDeviceId }
            editor.deviceId.isNotBlank() -> devices.filter { it.id == editor.deviceId }
            else -> devices.filter { editor.eventType in it.supportedEvents }
        }

    fun actions(effect: DeviceRuleEffectEditor): List<String> =
        targets(effect).commonValues {
            it.supportedActions + it.actionDescriptors.map { descriptor -> descriptor.action }
        }

    fun descriptor(effect: DeviceRuleEffectEditor): DeviceActionDescriptor? {
        val candidates = targets(effect)
        val first = candidates.firstOrNull()?.actionDescriptors?.firstOrNull { it.action == effect.action } ?: return null
        return first.takeIf {
            candidates.all { target ->
                target.actionDescriptors.any {
                    it.action == first.action &&
                        it.parameters == first.parameters
                }
            }
        }
    }

    fun sources(effect: DeviceRuleEffectEditor): List<CameraSource> {
        val candidates = targets(effect)
        val sources =
            candidates
                .firstOrNull()
                ?.realtimeMediaSources
                .orEmpty()
                .filter { "video" in it.kinds && "whip" in it.publisherModes }
        return sources.mapNotNull { source ->
            val profiles =
                source.profiles.filter { it.kind == "video" }.filter { profile ->
                    candidates.all { device ->
                        device.realtimeMediaSources.any {
                            it.sourceId == source.sourceId &&
                                profile in it.profiles &&
                                "whip" in it.publisherModes
                        }
                    }
                }
            source.copy(profiles = profiles).takeIf { profiles.isNotEmpty() }
        }
    }
}

private fun <T> List<T>.commonValues(values: (T) -> List<String>): List<String> {
    val first = firstOrNull() ?: return emptyList()
    return values(first).distinct().filter { value -> all { value in values(it) } }.sorted()
}
