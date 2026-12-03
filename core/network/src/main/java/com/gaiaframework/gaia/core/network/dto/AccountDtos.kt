package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class AuthMethodCapabilityDto(
    val enabled: Boolean = false,
)

@Serializable
data class MicrosoftAuthCapabilityDto(
    val enabled: Boolean = false,
    val authority: String? = null,
    val organizationalAccounts: Boolean = false,
    val personalAccounts: Boolean = false,
)

@Serializable
data class GoogleAuthCapabilityDto(
    val enabled: Boolean = false,
    val clientId: String? = null,
)

@Serializable
data class AuthMethodCapabilitiesDto(
    val email: AuthMethodCapabilityDto = AuthMethodCapabilityDto(),
    val passkey: AuthMethodCapabilityDto = AuthMethodCapabilityDto(),
    val microsoft: MicrosoftAuthCapabilityDto = MicrosoftAuthCapabilityDto(),
    val apple: AuthMethodCapabilityDto = AuthMethodCapabilityDto(),
    val google: GoogleAuthCapabilityDto = GoogleAuthCapabilityDto(),
)

@Serializable
data class AuthFeatureCapabilitiesDto(
    val accountEmailChange: AuthMethodCapabilityDto = AuthMethodCapabilityDto(),
    val registrationEmailConfirmation: AuthMethodCapabilityDto = AuthMethodCapabilityDto(),
    val passwordRecovery: AuthMethodCapabilityDto = AuthMethodCapabilityDto(),
)

@Serializable
data class AuthCapabilitiesDto(
    val methods: AuthMethodCapabilitiesDto = AuthMethodCapabilitiesDto(),
    val features: AuthFeatureCapabilitiesDto = AuthFeatureCapabilitiesDto(),
)

@Serializable
data class AccountIdentityDto(
    val id: String,
    val provider: String,
    val email: String? = null,
    val providerDisplayName: String? = null,
    val providerUsername: String? = null,
)

@Serializable
data class AccountAuthenticatorDto(
    val id: String,
    val type: String,
    val provider: String? = null,
    val nickname: String? = null,
    val authenticatorName: String? = null,
    val vendorName: String? = null,
    val transports: List<String> = emptyList(),
    val backedUp: Boolean? = null,
    val createdAt: String? = null,
    val lastUsedAt: String? = null,
)

@Serializable
data class AccountProfileDto(
    val id: String,
    val email: String? = null,
    val name: String? = null,
    val identities: List<AccountIdentityDto> = emptyList(),
    val authenticators: List<AccountAuthenticatorDto> = emptyList(),
    val role: String? = null,
)

@Serializable
data class AuthorizationSessionDto(
    val id: String,
    val clientId: String,
    val clientLabel: String,
    val scopes: List<String> = emptyList(),
    val assuranceLevel: String,
    val authenticationProvider: String? = null,
    val authenticationAccountType: String? = null,
    val authenticationTenantId: String? = null,
    val createdAt: String? = null,
    val lastUsedAt: String? = null,
    val expiresAt: String? = null,
    val current: Boolean,
)

@Serializable
data class AuthorizationSessionListDto(
    val sessions: List<AuthorizationSessionDto> = emptyList(),
)

@Serializable
data class RevokedSessionsDto(
    val revoked: Int = 0,
)

@Serializable
data class VerificationTokenDto(
    val passkeyVerificationToken: String? = null,
)

@Serializable
data class RenameAuthenticatorDto(
    val nickname: String? = null,
)

@Serializable
data class StartPasskeyEnrollmentDto(
    val nickname: String? = null,
)

@Serializable
data class PasskeyChallengeDto(
    val challengeToken: String,
    val expiresAt: String,
    val options: JsonElement,
)

@Serializable
data class CompletePasskeyEnrollmentDto(
    val challengeToken: String,
    val response: JsonElement,
)

@Serializable
data class AccountAuthenticatorEnvelopeDto(
    val authenticator: AccountAuthenticatorDto,
)

@Serializable
data class StartPasskeyStepUpDto(
    val action: String,
)

@Serializable
data class CompletePasskeyStepUpDto(
    val action: String,
    val challengeToken: String,
    val response: JsonElement,
)

@Serializable
data class PasskeyVerificationDto(
    val verificationToken: String,
)

@Serializable
data class TotpStatusDto(
    val enabled: Boolean,
    val enrolled: Boolean,
    val backupCodesRemaining: Int = 0,
)

@Serializable
data class TotpEnrollmentDto(
    val challengeToken: String,
    val secret: String,
    val issuer: String,
    val accountName: String,
    val otpauthUri: String,
)

@Serializable
data class CompleteTotpEnrollmentDto(
    val challengeToken: String,
    val code: String,
)

@Serializable
data class RecoveryCodesDto(
    val recoveryCodes: List<String> = emptyList(),
)

@Serializable
data class EmailSignInDto(
    val email: String,
    val password: String,
)

@Serializable
data class ChangePasswordDto(
    val currentPassword: String,
    val newPassword: String,
)

@Serializable
data class AccountEmailChangeDto(
    val status: String,
    val email: String? = null,
    val expiresAt: String? = null,
    val resendAvailableAt: String? = null,
)

@Serializable
data class RequestAccountEmailChangeDto(
    val newEmail: String,
    val currentPassword: String? = null,
    val passkeyVerificationToken: String? = null,
)

@Serializable
data class HostedPasskeyStartDto(val action: String, val redirectUri: String, val nickname: String? = null)

@Serializable
class HostedPasskeyResultDto(val action: String, val actionToken: String, val authorizationUrl: String, val expiresAt: String)

@Serializable
data class BeginIdentityLinkDto(
    val provider: String,
    val redirectUri: String,
    val passkeyVerificationToken: String? = null,
)

@Serializable
data class IdentityLinkResultDto(
    val flow: String,
    val provider: String,
    val expiresAt: String,
    val linkToken: String? = null,
    val authorizationUrl: String? = null,
)

@Serializable
data class GoogleNativeIdentityLinkDto(
    val linkToken: String,
    val credential: String,
)

@Serializable
data class IdentityLinkCompletionDto(
    val linked: Boolean,
    val provider: String,
)

@Serializable
data class MessageDto(
    val message: String? = null,
)
