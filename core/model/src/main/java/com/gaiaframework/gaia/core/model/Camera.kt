package com.gaiaframework.gaia.core.model

data class CameraCapabilities(
    val enabled: Boolean,
    val ready: Boolean,
    val visionEnabled: Boolean,
    val reason: String? = null,
)

data class CameraProfile(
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

data class CameraSource(
    val sourceId: String,
    val label: String? = null,
    val kinds: List<String> = emptyList(),
    val profiles: List<CameraProfile> = emptyList(),
    val publisherModes: List<String> = emptyList(),
    val interactive: Boolean = false,
)

data class CameraSession(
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

data class CameraRecording(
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

data class CameraAnalysis(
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
    override fun toString(): String = "CameraAnalysis(id=$id, state=$state)"
}

data class CameraSnapshot(
    val mediaId: String,
    val mimeType: String,
    val fileSize: Long,
    val width: Int,
    val height: Int,
)

class CameraViewerGrant(
    val websocketUrl: String,
    val token: String,
    val expiresAt: String,
) {
    override fun toString(): String = "CameraViewerGrant(<redacted>)"
}

data class CameraStartRequest(
    val deviceId: String,
    val sourceId: String,
    val profileId: String,
    val idempotencyKey: String,
    val maximumSeconds: Int,
)

data class CameraAnalysisRequest(
    val prompt: String,
    val frameCount: Int,
    val retainEvidence: Boolean,
) {
    override fun toString(): String = "CameraAnalysisRequest(<redacted>)"
}
