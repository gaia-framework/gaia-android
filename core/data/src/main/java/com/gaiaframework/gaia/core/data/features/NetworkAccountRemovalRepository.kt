package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.features.AccountRemovalRepository
import com.gaiaframework.gaia.core.model.AccountRemovalMode
import com.gaiaframework.gaia.core.model.AccountRemovalProof
import com.gaiaframework.gaia.core.model.AccountVerification
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.DuplicateAccountSummary
import com.gaiaframework.gaia.core.model.FederatedAccountChallenge
import com.gaiaframework.gaia.core.network.AccountRemovalApi
import com.gaiaframework.gaia.core.network.dto.AccountRemovalDto
import com.gaiaframework.gaia.core.network.dto.RemovalActionDto
import com.gaiaframework.gaia.core.network.dto.RemovalChallengeInputDto
import com.gaiaframework.gaia.core.network.dto.RemovalGoogleCompleteDto
import com.gaiaframework.gaia.core.network.dto.RemovalGoogleStartDto
import com.gaiaframework.gaia.core.network.dto.RemovalProviderDto
import com.gaiaframework.gaia.core.network.dto.RemovalTotpDto
import com.gaiaframework.gaia.core.network.dto.RemovalVerificationDto
import com.gaiaframework.gaia.core.network.mappedApiCall
import javax.inject.Inject

class NetworkAccountRemovalRepository
    @Inject
    constructor(
        private val api: AccountRemovalApi,
        private val sessions: SessionManager,
    ) : AccountRemovalRepository {
        override fun sessionGeneration(): Long =
            checkNotNull((sessions.state.value as? AuthSessionState.SignedIn)?.sessionGeneration) {
                "Sign in again before managing your account."
            }

        private suspend fun authorization(owner: Long): String {
            check(sessionGeneration() == owner) { "Your account session changed. Reopen account settings." }
            val token = checkNotNull(sessions.accessToken()) { "Sign in again before managing your account." }
            check(sessionGeneration() == owner) { "Your account session changed. Reopen account settings." }
            return "Bearer $token"
        }

        override suspend fun summary(owner: Long): DuplicateAccountSummary =
            mappedApiCall {
                api.summary(authorization(owner)).summary.let {
                    DuplicateAccountSummary(
                        it.conversations,
                        it.integrations,
                        it.apiKeys,
                        it.workspaces,
                    )
                }
            }

        override suspend fun verifyTotp(
            owner: Long,
            mode: AccountRemovalMode,
            code: String,
        ): AccountVerification =
            mappedApiCall {
                val auth = authorization(owner)
                val challenge = api.startTotp(auth, RemovalActionDto(mode.action))
                check(sessionGeneration() == owner)
                api.completeTotp(auth, RemovalTotpDto(mode.action, challenge.challengeToken, code)).toModel()
            }

        override suspend fun startFederated(
            owner: Long,
            provider: String,
        ): FederatedAccountChallenge =
            mappedApiCall {
                require(provider in setOf("google", "msentra"))
                val auth = authorization(owner)
                val challenge = api.startFederated(auth, RemovalProviderDto(provider))
                if (provider == "google") {
                    val google = api.startGoogle(auth, RemovalGoogleStartDto(challenge.challengeToken, "self_service_verification"))
                    FederatedAccountChallenge(provider, challenge.challengeToken, google.challengeToken, google.expiresAt, google.nonce)
                } else {
                    FederatedAccountChallenge(provider, challenge.challengeToken, challenge.challengeToken, challenge.expiresAt)
                }
            }

        override suspend fun completeFederated(
            owner: Long,
            challenge: FederatedAccountChallenge,
            credential: String,
        ): AccountVerification =
            mappedApiCall {
                val auth = authorization(owner)
                when (challenge.provider) {
                    "msentra" -> api.completeMicrosoft("Bearer $credential", RemovalChallengeInputDto(challenge.authorizationToken))
                    "google" ->
                        api.completeGoogle(
                            auth,
                            RemovalGoogleCompleteDto(
                                challenge.authorizationToken,
                                challenge.challengeToken,
                                requireNotNull(challenge.nonce),
                                credential,
                                purpose = "self_service_verification",
                            ),
                        )
                    else -> error("Unsupported verification provider.")
                }.toModel()
            }

        override suspend fun remove(
            owner: Long,
            mode: AccountRemovalMode,
            confirmation: String,
            proof: AccountRemovalProof,
        ): String? =
            mappedApiCall {
                require(confirmation == mode.confirmation)
                val auth = authorization(owner)
                val body = AccountRemovalDto(confirmation, proof.password, proof.passkey, proof.totp, proof.federated)
                when (mode) {
                    AccountRemovalMode.SCHEDULED -> api.schedule(auth, body).scheduledFor
                    AccountRemovalMode.DUPLICATE -> {
                        api.duplicate(auth, body)
                        null
                    }
                }
            }

        override suspend fun clearDeletedSession(owner: Long) = sessions.cancelAuthorization(expectedSessionGeneration = owner)
    }

private fun RemovalVerificationDto.toModel() = AccountVerification(verificationToken, expiresAt)
