package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable class AccountRemovalDto(
    val confirmationText: String,
    val currentPassword: String? = null,
    val passkeyVerificationToken: String? = null,
    val totpVerificationToken: String? = null,
    val verificationToken: String? = null,
)

@Serializable data class AccountRemovalResultDto(
    val scheduledFor: String,
)

@Serializable data class DuplicateSummaryEnvelopeDto(
    val summary: DuplicateSummaryDto,
)

@Serializable data class DuplicateSummaryDto(
    val conversations: Int,
    val integrations: Int,
    val apiKeys: Int,
    val workspaces: Int,
)

@Serializable data class RemovalActionDto(
    val action: String,
)

@Serializable class RemovalTotpDto(
    val action: String,
    val challengeToken: String,
    val code: String,
)

@Serializable class RemovalChallengeDto(
    val challengeToken: String,
    val expiresAt: String,
)

@Serializable class RemovalChallengeInputDto(
    val challengeToken: String,
)

@Serializable class RemovalVerificationDto(
    val verificationToken: String,
    val expiresAt: String,
)

@Serializable data class RemovalProviderDto(
    val provider: String,
)

@Serializable class RemovalGoogleStartDto(
    val authorizationToken: String,
    val purpose: String,
)

@Serializable class RemovalGoogleChallengeDto(
    val challengeToken: String,
    val expiresAt: String,
    val nonce: String,
)

@Serializable class RemovalGoogleCompleteDto(
    val authorizationToken: String,
    val challengeToken: String,
    val nonce: String,
    val credential: String,
    val purpose: String,
)
