package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class CameraCapabilitiesDto(
    val enabled: Boolean,
    val ready: Boolean,
    val visionEnabled: Boolean,
    val reason: String? = null,
)

@Serializable
data class CameraProfileDto(
    val id: String,
    val kind: String,
    val codec: String,
    val width: Int? = null,
    val height: Int? = null,
    val framesPerSecond: Int? = null,
    val bitrateBps: Long? = null,
    val sampleRate: Int? = null,
    val channels: Int? = null,
)

@Serializable
data class CameraSourceDto(
    val sourceId: String,
    val label: String? = null,
    val kinds: List<String> = emptyList(),
    val profiles: List<CameraProfileDto> = emptyList(),
    val publisherModes: List<String> = emptyList(),
    val interactive: Boolean = false,
)

@Serializable
data class CameraSessionDto(
    val id: String,
    val deviceId: String,
    val sourceId: String,
    val profileId: String,
    val state: String,
    val revision: Long,
    val leaseExpiresAt: String,
    val maximumEndsAt: String,
    val createdAt: String,
    val updatedAt: String,
    val failureCode: String? = null,
) {
    val active: Boolean get() = state in setOf("requested", "provisioning", "starting", "live", "reconnecting", "stopping")
    val watchable: Boolean get() = state in setOf("live", "reconnecting")
}

@Serializable
data class CameraRecordingDto(
    val id: String,
    val sessionId: String,
    val state: String,
    val revision: Long,
    val interrupted: Boolean,
    val createdAt: String,
    val updatedAt: String,
    val mediaId: String? = null,
    val failureCode: String? = null,
) {
    val active: Boolean get() = state in setOf("requested", "starting", "recording", "finalizing")
    val stoppable: Boolean get() = state in setOf("requested", "starting", "recording")
}

@Serializable
data class CameraAnalysisDto(
    val id: String,
    val sessionId: String,
    val state: String,
    val prompt: String,
    val frameCount: Int,
    val retainEvidence: Boolean,
    val createdAt: String,
    val updatedAt: String,
    val conversationId: String? = null,
    val runId: String? = null,
    val failureCode: String? = null,
) {
    override fun toString(): String = "CameraAnalysisDto(id=$id, state=$state)"
}

@Serializable
data class CameraSnapshotDto(
    val mediaId: String,
    val mimeType: String,
    val fileSize: Long,
    val width: Int,
    val height: Int,
)

@Serializable
class CameraViewerGrantDto(
    val websocketUrl: String,
    val token: String,
    val expiresAt: String,
) {
    override fun toString(): String = "CameraViewerGrantDto(<redacted>)"
}

@Serializable
data class CameraStartRequestDto(
    val deviceId: String,
    val sourceId: String,
    val profileId: String,
    val idempotencyKey: String,
    val maximumSeconds: Int,
)

@Serializable
data class CameraAnalysisRequestDto(
    val prompt: String,
    val frameCount: Int,
    val retainEvidence: Boolean,
) {
    override fun toString(): String = "CameraAnalysisRequestDto(<redacted>)"
}

@Serializable data class CameraSessionListDto(
    val sessions: List<CameraSessionDto> = emptyList(),
)

@Serializable data class CameraRecordingListDto(
    val recordings: List<CameraRecordingDto> = emptyList(),
)

@Serializable data class CameraAnalysisListDto(
    val analyses: List<CameraAnalysisDto> = emptyList(),
)

@Serializable data class CameraRecordingRequestDto(
    val durationSeconds: Int,
)
