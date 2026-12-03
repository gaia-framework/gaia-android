package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.CameraSource
import com.gaiaframework.gaia.core.model.DeviceActionAvailability
import com.gaiaframework.gaia.core.model.DeviceActionDescriptor
import com.gaiaframework.gaia.core.model.DeviceActionOption
import com.gaiaframework.gaia.core.model.DeviceActionParameter
import com.gaiaframework.gaia.core.network.dto.ConnectedDeviceDto
import com.gaiaframework.gaia.core.network.dto.DeviceActionDescriptorDto
import com.gaiaframework.gaia.core.network.dto.DeviceActionParameterDto

internal fun ConnectedDeviceDto.cameraSources(): List<CameraSource> =
    realtimeMediaSources
        .ifEmpty { latestConnection?.realtimeMediaSources.orEmpty() }
        .ifEmpty { systemInfo?.realtimeMediaSources.orEmpty() }
        .map { it.model() }

internal fun ConnectedDeviceDto.actionModels(): List<DeviceActionDescriptor> =
    actionDescriptors
        .ifEmpty { latestConnection?.actionDescriptors.orEmpty() }
        .ifEmpty { systemInfo?.actionDescriptors.orEmpty() }
        .map { it.model() }

internal fun ConnectedDeviceDto.actionAvailabilityModels(): List<DeviceActionAvailability> =
    actionAvailability
        .ifEmpty {
            latestConnection?.actionAvailability.orEmpty()
        }.map { DeviceActionAvailability(it.action, it.status, it.reason) }

internal fun ConnectedDeviceDto.actionNames(): List<String> =
    supportedActions.ifEmpty { latestConnection?.supportedActions.orEmpty() }.ifEmpty { systemInfo?.supportedActions.orEmpty() }

private fun DeviceActionDescriptorDto.model() = DeviceActionDescriptor(action, label, kind, parameters.map { it.model() })

private fun DeviceActionParameterDto.model() =
    DeviceActionParameter(
        name,
        label,
        type,
        required,
        description,
        defaultValue,
        min,
        max,
        step,
        unit,
        options.map { DeviceActionOption(it.label, it.value) },
        advanced,
    )
