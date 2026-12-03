package com.gaiaframework.gaia.feature.devices

import com.gaiaframework.gaia.core.model.CameraAnalysis
import com.gaiaframework.gaia.core.model.CameraCapabilities
import com.gaiaframework.gaia.core.model.CameraRecording
import com.gaiaframework.gaia.core.model.CameraSession
import com.gaiaframework.gaia.core.model.CameraViewerGrant
import com.gaiaframework.gaia.core.model.ConnectedDevice

data class CameraStartForm(
    val deviceId: String = "",
    val sourceId: String = "",
    val profileId: String = "",
    val maximumSeconds: String = "300",
)

data class CameraAnalysisForm(
    val prompt: String = "",
    val frameCount: String = "1",
    val retainEvidence: Boolean = false,
) {
    override fun toString(): String = "CameraAnalysisForm(<redacted>)"
}

data class CameraViewerState(
    val sessionId: String,
    val grant: CameraViewerGrant,
    val error: Boolean = false,
)

data class CameraUiState(
    val devices: List<ConnectedDevice> = emptyList(),
    val capabilities: CameraCapabilities? = null,
    val sessions: List<CameraSession> = emptyList(),
    val selectedId: String? = null,
    val recordings: List<CameraRecording> = emptyList(),
    val analyses: List<CameraAnalysis> = emptyList(),
    val form: CameraStartForm = CameraStartForm(),
    val recordingSeconds: String = "60",
    val analysis: CameraAnalysisForm? = null,
    val viewer: CameraViewerState? = null,
    val stopCandidate: String? = null,
    val loading: Boolean = true,
    val busy: String? = null,
    val error: String? = null,
    val notice: String? = null,
    val snapshotMediaId: String? = null,
) {
    val session: CameraSession? get() = sessions.firstOrNull { it.id == selectedId }
    val cameraDevices: List<ConnectedDevice> get() = devices.filter { device -> device.realtimeMediaSources.any { "video" in it.kinds } }
    val device: ConnectedDevice? get() = cameraDevices.firstOrNull { it.id == form.deviceId }
    val source get() = device?.realtimeMediaSources?.firstOrNull { it.sourceId == form.sourceId }
    val profiles get() = source?.profiles.orEmpty().filter { it.kind == "video" }
    val canStart: Boolean get() =
        capabilities?.enabled == true &&
            capabilities.ready &&
            device?.status == "online" &&
            source?.publisherModes?.contains("whip") == true &&
            form.maximumSeconds.toIntOrNull() in 30..86_400 &&
            profiles.any { it.id == form.profileId }

    override fun toString(): String = "CameraUiState(loading=$loading, busy=$busy)"
}

internal fun CameraUiState.normalizedForm(value: CameraStartForm): CameraStartForm {
    val chosenDevice =
        cameraDevices.firstOrNull { it.id == value.deviceId }
            ?: cameraDevices.firstOrNull().takeIf { value.deviceId.isBlank() }
            ?: return value
    val sources = chosenDevice.realtimeMediaSources.filter { "video" in it.kinds && "whip" in it.publisherModes }
    val chosenSource =
        sources.firstOrNull { it.sourceId == value.sourceId }
            ?: sources.firstOrNull().takeIf { value.sourceId.isBlank() }
            ?: return value.copy(deviceId = chosenDevice.id)
    val available = chosenSource.profiles.filter { it.kind == "video" }
    val profile =
        available.firstOrNull { it.id == value.profileId }
            ?: available.firstOrNull().takeIf { value.profileId.isBlank() }
    return value.copy(deviceId = chosenDevice.id, sourceId = chosenSource.sourceId, profileId = profile?.id ?: value.profileId)
}
