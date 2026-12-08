package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class AvailableIntegrationDto(
    val provider: String,
    val name: String,
    val description: String? = null,
    val enabled: Boolean = true,
    val supportsAppInstallFlow: Boolean = false,
    val capabilities: List<IntegrationCapabilityDto> = emptyList(),
)

@Serializable
data class AvailableIntegrationListDto(
    val integrations: List<AvailableIntegrationDto> = emptyList(),
)

@Serializable
data class IntegrationMetadataDto(
    val reconnectRequired: Boolean = false,
    val accountType: String? = null,
)

@Serializable
data class IntegrationAccountDto(
    val provider: String,
    val providerAccountId: String? = null,
    val providerAccountUsername: String? = null,
    val scopes: List<String> = emptyList(),
    val isPrimary: Boolean = false,
    val authType: String? = null,
    val metadata: IntegrationMetadataDto? = null,
)

@Serializable
data class IntegrationAccountListDto(
    val integrations: List<IntegrationAccountDto> = emptyList(),
)

@Serializable
data class NativeIntegrationFlowDto(
    val challenge: String,
    val redirectUri: String,
)

@Serializable
data class IntegrationTransactionDto(
    val txnId: String,
)

@Serializable
data class IntegrationUrlDto(
    val oauthUrl: String? = null,
    val installUrl: String? = null,
)

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
data class GithubInstallationDto(
    @kotlinx.serialization.json.JsonNames("installationId")
    @Serializable(with = GithubIdentifierSerializer::class)
    val id: String,
    val accountLogin: String? = null,
    val accountType: String? = null,
    val permissions: Map<String, String> = emptyMap(),
)

internal object GithubIdentifierSerializer : kotlinx.serialization.json.JsonTransformingSerializer<String>(String.serializer()) {
    override fun transformDeserialize(element: kotlinx.serialization.json.JsonElement): kotlinx.serialization.json.JsonElement =
        kotlinx.serialization.json.JsonPrimitive(element.jsonPrimitive.content)
}

@Serializable
data class GithubRepositoryDto(
    val id: String,
    val fullName: String,
)

@Serializable
data class GithubRepositoryListDto(
    val repositories: List<GithubRepositoryDto> = emptyList(),
)

@Serializable
data class GithubInstallationListDto(
    val installations: List<GithubInstallationDto> = emptyList(),
)

@Serializable
data class LinkGithubInstallationDto(
    val installationId: String,
    val accountLogin: String,
    val accountType: String? = null,
)

@Serializable
data class RealtimeModelDto(
    val id: String,
    val displayName: String,
)

@Serializable
data class RealtimeVoiceDto(
    val id: String,
    val displayName: String,
    val type: String? = null,
    val tone: String? = null,
    val description: String? = null,
)

@Serializable
data class RealtimeProviderDto(
    val name: String,
    val enabled: Boolean = true,
    val defaultModel: String? = null,
    val models: List<RealtimeModelDto> = emptyList(),
    val defaultVoice: String? = null,
    val voices: List<RealtimeVoiceDto> = emptyList(),
)

@Serializable
data class RealtimeProviderListDto(
    val providers: List<RealtimeProviderDto> = emptyList(),
)

@Serializable
data class SpeechVoiceDto(
    val id: String? = null,
    val name: String,
    val description: String? = null,
    val language: String? = null,
    val locale: String? = null,
)

@Serializable
data class SpeechPlatformDto(
    val name: String,
    val voices: List<SpeechVoiceDto> = emptyList(),
)

@Serializable
data class SpeechPlatformListDto(
    val platforms: List<SpeechPlatformDto> = emptyList(),
)

@Serializable
data class SynthesizeSpeechDto(
    val text: String,
    val voiceName: String,
    val platform: String,
    val model: String? = null,
    val instructions: String? = null,
)
