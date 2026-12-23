package com.gaiaframework.gaia.core.model

/** Ephemeral camera data. Never attach these bytes to a persisted session or a log message. */
sealed class VoiceVideoFrame(
    val bytes: ByteArray,
) {
    class Jpeg(
        bytes: ByteArray,
    ) : VoiceVideoFrame(bytes)

    class H264(
        bytes: ByteArray,
        val timestampMs: Long,
        val sequence: Int,
        val keyFrame: Boolean,
    ) : VoiceVideoFrame(bytes)
}

/** An in-memory user-selected image; never stored in Android restoration state. */
data class VoiceInputImage(
    val name: String,
    val dataUrl: String,
)

data class VoiceModel(
    val id: String,
    val displayName: String,
    val provider: String,
    val providerModel: String,
    val runtime: String = "realtime",
    val protocolVersion: Int = 0,
    val websocketRoute: String = "/realtime",
    val voices: List<RealtimeVoice> = emptyList(),
    val defaultVoice: String = "",
    val configured: Boolean = false,
    val continuousAudio: Boolean = false,
    val fullCallRecording: Boolean = false,
    val alignedAssistantRecording: Boolean = false,
    val appTransports: VoiceAppTransports? = null,
    val isDefault: Boolean = false,
    val continuousVideo: Boolean = false,
    val videoStreamFps: Int? = null,
    val textContext: Boolean = true,
    val delegationModes: List<String> = emptyList(),
    val delegatedWork: Boolean = delegationModes.isNotEmpty(),
) {
    val isLive: Boolean
        get() = runtime == "live" && protocolVersion == 1 && websocketRoute == "/live"

    fun resolveDelegationMode(choice: String?): String? {
        if (!isLive) return null

        return delegationModes.singleOrNull() ?: choice?.takeIf { it in delegationModes }
    }

    val compatible: Boolean
        get() = runtime == "realtime" && websocketRoute == "/realtime" || isLive
}

data class VoiceAppTransports(
    val supported: List<String>,
    val preferred: String,
    val websocketFallbackEnabled: Boolean,
)

data class VoiceCaption(
    val id: String,
    val messageId: String,
    val speaker: String,
    val text: String,
    val revision: Long,
    val index: Int,
    val epoch: Int,
    val partial: Boolean = false,
)

/** Confirmed user input is a saved message, not a provider-generated transcript entry. */
data class VoiceTypedInput(
    val messageId: String,
    val text: String,
    val imageMediaIds: List<String> = emptyList(),
    val afterCaptionId: String? = null,
)

data class VoiceRecording(
    val id: String,
    val sessionId: String,
    val epoch: Int,
    val index: Int,
    val kind: String,
    val status: String,
    val startMs: Double,
    val endMs: Double,
    val mediaId: String?,
    val timing: String,
    val outputProvenance: String,
)

data class VoiceTaskAssociation(
    val taskId: String,
    val runId: String?,
    val status: String,
)

data class VoiceSessionSnapshot(
    val sessionId: String,
    val conversationId: String,
    val status: String,
    val epoch: Int,
    val generation: Int,
    val captions: List<VoiceCaption>,
    val tasks: List<VoiceTaskAssociation>,
    val durationSeconds: Long = 0,
    val recordingStatus: String? = null,
)

fun RealtimeProvider.voiceModels(): List<VoiceModel> =
    models.map { model ->
        VoiceModel(
            id = "$name:${model.id}",
            displayName = model.displayName,
            provider = name,
            providerModel = model.id,
            voices = voices,
            defaultVoice = defaultVoice.orEmpty(),
            configured = enabled,
        )
    }
