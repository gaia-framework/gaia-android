package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.AccountRepository
import com.gaiaframework.gaia.core.model.AccountAccessCapabilities
import com.gaiaframework.gaia.core.model.AccountAuthenticator
import com.gaiaframework.gaia.core.model.AccountProfile
import com.gaiaframework.gaia.core.model.IdentityLinkResult
import com.gaiaframework.gaia.core.model.PasskeyChallenge
import com.gaiaframework.gaia.core.network.AccountAccessApi
import com.gaiaframework.gaia.core.network.AccountApi
import com.gaiaframework.gaia.core.network.GoogleIdentityApi
import com.gaiaframework.gaia.core.network.dto.BeginIdentityLinkDto
import com.gaiaframework.gaia.core.network.dto.CompletePasskeyEnrollmentDto
import com.gaiaframework.gaia.core.network.dto.GoogleNativeIdentityLinkDto
import com.gaiaframework.gaia.core.network.dto.RenameAuthenticatorDto
import com.gaiaframework.gaia.core.network.dto.StartPasskeyEnrollmentDto
import com.gaiaframework.gaia.core.network.mappedApiCall
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkAccountRepository
    @Inject
    constructor(
        private val api: AccountApi,
        private val accessApi: AccountAccessApi,
        private val googleIdentityApi: GoogleIdentityApi,
        private val json: Json,
        private val hostedLinks: HostedAccountLinks,
    ) : AccountRepository {
        override suspend fun capabilities(): AccountAccessCapabilities {
            val response = api.authCapabilities()
            return AccountAccessCapabilities(
                emailEnabled = response.methods.email.enabled,
                passkeyEnabled = response.methods.passkey.enabled,
                microsoftEnabled = response.methods.microsoft.enabled,
                appleEnabled = response.methods.apple.enabled,
                googleEnabled = response.methods.google.enabled,
                accountEmailChangeEnabled = response.features.accountEmailChange.enabled,
                googleServerClientId = response.methods.google.clientId,
            )
        }

        override suspend fun updateProfileName(name: String): AccountProfile =
            AccountJsonMapper.profile(api.updateProfileName(mapOf("name" to name)))

        override suspend fun profile(): AccountProfile = AccountJsonMapper.profile(api.profile())

        override suspend fun unlinkIdentity(
            id: String,
            passkeyVerificationToken: String?,
        ) = mappedApiCall {
            accessApi.unlinkIdentity(id, passkeyVerificationToken)
        }

        override suspend fun renameAuthenticator(
            id: String,
            nickname: String?,
        ): AccountProfile =
            AccountJsonMapper.profile(
                accessApi.renameAuthenticator(id, RenameAuthenticatorDto(nickname)),
            )

        override suspend fun removeAuthenticator(id: String) = accessApi.removeAuthenticator(id)

        override suspend fun startPasskeyEnrollment(nickname: String?): PasskeyChallenge {
            val response = accessApi.startPasskeyEnrollment(StartPasskeyEnrollmentDto(nickname))
            return PasskeyChallenge(
                challengeToken = response.challengeToken,
                expiresAt = response.expiresAt,
                requestJson = response.options.toString(),
            )
        }

        override suspend fun completePasskeyEnrollment(
            challengeToken: String,
            responseJson: String,
        ): AccountAuthenticator =
            AccountJsonMapper.authenticator(
                accessApi
                    .completePasskeyEnrollment(
                        CompletePasskeyEnrollmentDto(challengeToken, json.parseToJsonElement(responseJson)),
                    ).authenticator,
            )

        override suspend fun startHostedPasskey(
            action: String,
            nickname: String?,
        ): com.gaiaframework.gaia.core.model.HostedPasskeyAction = hostedLinks.startPasskey(action, nickname)

        override suspend fun beginIdentityLink(
            provider: String,
            redirectUri: String,
            passkeyVerificationToken: String?,
        ): IdentityLinkResult {
            val response =
                mappedApiCall {
                    accessApi.createIdentityLinkToken(
                        BeginIdentityLinkDto(provider, hostedLinks.begin(provider, redirectUri), passkeyVerificationToken),
                    )
                }
            hostedLinks.validateIdentityLink(response.flow, response.authorizationUrl)
            return when (response.flow) {
                "native_credential" ->
                    IdentityLinkResult.NativeCredential(
                        provider = response.provider,
                        linkToken = response.linkToken ?: error("GAIA did not return a native link token."),
                        expiresAt = response.expiresAt,
                    )
                "provider_redirect" ->
                    IdentityLinkResult.ProviderRedirect(
                        provider = response.provider,
                        authorizationUrl = response.authorizationUrl ?: error("GAIA did not return a provider URL."),
                        expiresAt = response.expiresAt,
                    )
                "hosted_provider" ->
                    IdentityLinkResult.HostedProvider(
                        provider = response.provider,
                        authorizationUrl = hostedLinks.browserUrl(response.provider, requireNotNull(response.authorizationUrl)),
                        expiresAt = response.expiresAt,
                    )
                else -> error("GAIA returned an unsupported identity-link flow.")
            }
        }

        override suspend fun completeGoogleIdentityLink(
            linkToken: String,
            idToken: String,
        ) {
            val response =
                mappedApiCall {
                    googleIdentityApi.completeGoogleIdentityLink(GoogleNativeIdentityLinkDto(linkToken, idToken))
                }
            check(response.linked && response.provider == "google") { "GAIA did not confirm the Google identity link." }
        }
    }
