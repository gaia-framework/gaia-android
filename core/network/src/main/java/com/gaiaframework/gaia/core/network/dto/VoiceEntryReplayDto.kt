package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class VoiceClipGapDto(
    val startSample: Long,
    val endSample: Long,
)

@Serializable
data class VoiceClipCoverageDto(
    val startSample: Long,
    val endSample: Long,
    val sampleRate: Int,
    val gaps: List<VoiceClipGapDto>,
)

@Serializable
data class VoiceEntryReplayDto(
    val sessionId: String,
    val entryId: String,
    val scope: String,
    val revision: Int? = null,
    val status: String? = null,
    val reason: String? = null,
    val mediaId: String? = null,
    val coverage: VoiceClipCoverageDto? = null,
)
