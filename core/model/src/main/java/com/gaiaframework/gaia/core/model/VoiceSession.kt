package com.gaiaframework.gaia.core.model

enum class VoiceSessionMode(
    val wireName: String,
) {
    Call("call"),
    Inline("inline"),
    Translation("translation"),
}

enum class VoiceConnectionState { IDLE, CONNECTING, ACTIVE, INTERRUPTED, FAILED }

data class VoiceSessionConfiguration(
    val provider: String,
    val mode: VoiceSessionMode,
    val conversationId: String? = null,
    val model: String? = null,
    val voice: String? = null,
    val instructions: String? = null,
    val targetLanguage: String = "es",
    val noiseReductionEnabled: Boolean = true,
    val playTranslatedAudio: Boolean = true,
    val catalogModelId: String? = null,
    val runtime: String = "realtime",
    val toolNames: List<String>? = null,
    val voiceInstructions: String? = null,
    val supportsSubagents: Boolean = false,
    val supportsAgentTeams: Boolean = false,
    val teamPresetId: String? = null,
    val delegationMode: String? = null,
)

enum class VoiceRecoveryCause {
    STARTUP_TIMEOUT,
    WEBSOCKET_CLOSED,
    WEBSOCKET_FAILED,
    AUTHORIZATION_REFRESH,
    OWNERSHIP_CHANGED,
    SESSION_DISCONNECTED,
    MEDIA_DISCONNECTED,
}

/** Non-sensitive diagnostic codes only; never provider text, tokens or room grants. */
data class VoiceRecoveryDiagnostic(
    val cause: VoiceRecoveryCause,
    val closeCode: Int? = null,
    val httpStatus: Int? = null,
)

/** Display-only text. This has no message identity and cannot authorize actions. */
data class VoiceCaptionPreview(
    val id: String,
    val speaker: String,
    val text: String,
)

data class VoiceSessionState(
    val connection: VoiceConnectionState = VoiceConnectionState.IDLE,
    val recoveryDiagnostic: VoiceRecoveryDiagnostic? = null,
    val mode: VoiceSessionMode = VoiceSessionMode.Call,
    val transcript: String = "",
    val sourceTranscript: String = "",
    val translatedTranscript: String = "",
    val durationSeconds: Long = 0,
    val muted: Boolean = false,
    val inputLevel: Float = 0f,
    val outputLevel: Float = 0f,
    val hasTranslationAudio: Boolean = false,
    val error: String? = null,
    val live: Boolean = false,
    val sessionId: String? = null,
    val conversationId: String? = null,
    val captions: List<VoiceCaption> = emptyList(),
    val typedInputs: List<VoiceTypedInput> = emptyList(),
    val taskRunIds: List<String> = emptyList(),
    val recordings: List<VoiceRecording> = emptyList(),
    val recordingAllowed: Boolean = false,
    val recordingActive: Boolean = false,
    val recordingStatus: String = "off",
    val outputMuted: Boolean = false,
    val restoredContext: Boolean = false,
    val textContext: Boolean = true,
    // Issued only while a compatible Live connection owns the call. Never saved or restored.
    val videoConnection: Long? = null,
    val videoStreamFps: Int? = null,
    val pendingText: Boolean = false,
    val acceptedText: String? = null,
    val acceptedTextRevision: Long = 0,
    val playbackInterruptions: Int = 0,
    val interruptedCaptionId: String? = null,
    val trackingReview: TrackingReview? = null,
    val captionPreviews: List<VoiceCaptionPreview> = emptyList(),
    val firstPcmPlayoutMs: Long? = null,
    val firstPcmQueued: Boolean = false,
)

/** One exact, read-only tracking request for the current realtime connection. */
data class TrackingReview(
    val requestId: String,
    val assignmentId: String,
    val revision: Int,
    val command: String,
    val submitting: Boolean = false,
)
