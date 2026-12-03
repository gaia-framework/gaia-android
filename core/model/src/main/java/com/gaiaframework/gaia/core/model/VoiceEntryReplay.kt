package com.gaiaframework.gaia.core.model

/** An invalidation hint only; replay still reads and validates the authoritative clip. */
data class VoiceClipUpdate(
    val sessionId: String,
    val entryId: String,
)

data class VoiceClipGap(
    val startSample: Long,
    val endSample: Long,
)

data class VoiceClipCoverage(
    val startSample: Long,
    val endSample: Long,
    val sampleRate: Int,
    val gaps: List<VoiceClipGap>,
)

data class VoiceEntryReplay(
    val sessionId: String,
    val entryId: String,
    val scope: String,
    val revision: Int?,
    val status: String?,
    val reason: String?,
    val mediaId: String?,
    val coverage: VoiceClipCoverage?,
)
