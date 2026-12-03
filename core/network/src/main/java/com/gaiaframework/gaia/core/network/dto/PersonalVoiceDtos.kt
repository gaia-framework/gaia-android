package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class OwnedVoiceDto(
    val id: String,
    val userId: String,
    val provider: String,
    val externalVoiceId: String,
    val name: String,
    val createdAt: String,
    val description: String? = null,
    val metadata: JsonObject? = null,
    val updatedAt: String? = null,
)

@Serializable
data class OwnedVoicesDto(
    val voices: List<OwnedVoiceDto>,
)

@Serializable
data class VoiceCloningCapabilitiesDto(
    val available: Boolean,
    val provider: String,
    val reason: String? = null,
)
