package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.AccountSecurityRepository
import com.gaiaframework.gaia.core.model.AccountEmailChange
import com.gaiaframework.gaia.core.model.PasskeyChallenge
import com.gaiaframework.gaia.core.model.PasskeyStepUpAction
import com.gaiaframework.gaia.core.model.TotpEnrollment
import com.gaiaframework.gaia.core.model.TotpStatus
import com.gaiaframework.gaia.core.network.AccountAccessApi
import com.gaiaframework.gaia.core.network.dto.ChangePasswordDto
import com.gaiaframework.gaia.core.network.dto.CompletePasskeyStepUpDto
import com.gaiaframework.gaia.core.network.dto.CompleteTotpEnrollmentDto
import com.gaiaframework.gaia.core.network.dto.EmailSignInDto
import com.gaiaframework.gaia.core.network.dto.EmptyBodyDto
import com.gaiaframework.gaia.core.network.dto.RequestAccountEmailChangeDto
import com.gaiaframework.gaia.core.network.dto.StartPasskeyStepUpDto
import com.gaiaframework.gaia.core.network.dto.VerificationTokenDto
import com.gaiaframework.gaia.core.network.mappedApiCall
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkAccountSecurityRepository
    @Inject
    constructor(
        private val api: AccountAccessApi,
        private val json: Json,
    ) : AccountSecurityRepository {
        override suspend fun startPasskeyStepUp(action: PasskeyStepUpAction): PasskeyChallenge {
            val response = api.startPasskeyStepUp(StartPasskeyStepUpDto(action.wireName))
            return PasskeyChallenge(
                challengeToken = response.challengeToken,
                expiresAt = response.expiresAt,
                requestJson = response.options.toString(),
            )
        }

        override suspend fun completePasskeyStepUp(
            action: PasskeyStepUpAction,
            challengeToken: String,
            responseJson: String,
        ): String =
            api
                .completePasskeyStepUp(
                    CompletePasskeyStepUpDto(action.wireName, challengeToken, json.parseToJsonElement(responseJson)),
                ).verificationToken

        override suspend fun totpStatus(): TotpStatus {
            val response = api.totpStatus()
            return TotpStatus(response.enabled, response.enrolled, response.backupCodesRemaining)
        }

        override suspend fun startTotpEnrollment(): TotpEnrollment {
            val response = api.startTotpEnrollment(EmptyBodyDto())
            return TotpEnrollment(
                challengeToken = response.challengeToken,
                secret = response.secret,
                issuer = response.issuer,
                accountName = response.accountName,
                otpauthUri = response.otpauthUri,
            )
        }

        override suspend fun completeTotpEnrollment(
            challengeToken: String,
            code: String,
        ): List<String> =
            api
                .completeTotpEnrollment(
                    CompleteTotpEnrollmentDto(challengeToken, code),
                ).recoveryCodes

        override suspend fun disableTotp(passkeyVerificationToken: String?) =
            mappedApiCall {
                api.disableTotp(passkeyVerificationToken)
            }

        override suspend fun regenerateRecoveryCodes(passkeyVerificationToken: String?): List<String> =
            mappedApiCall {
                api.regenerateTotpRecoveryCodes(
                    VerificationTokenDto(passkeyVerificationToken),
                )
            }.recoveryCodes

        override suspend fun addEmailSignIn(
            email: String,
            password: String,
        ) = api.addEmailSignIn(EmailSignInDto(email, password)).let { }

        override suspend fun changePassword(
            currentPassword: String,
            newPassword: String,
        ) = api.changePassword(ChangePasswordDto(currentPassword, newPassword)).let { }

        override suspend fun accountEmailChange(): AccountEmailChange = AccountJsonMapper.emailChange(api.accountEmailChange())

        override suspend fun requestAccountEmailChange(
            newEmail: String,
            currentPassword: String?,
            passkeyVerificationToken: String?,
        ): AccountEmailChange =
            AccountJsonMapper.emailChange(
                mappedApiCall {
                    api.requestAccountEmailChange(
                        RequestAccountEmailChangeDto(newEmail, currentPassword, passkeyVerificationToken),
                    )
                },
            )

        override suspend fun resendAccountEmailChange(): AccountEmailChange =
            AccountJsonMapper.emailChange(api.resendAccountEmailChange(EmptyBodyDto()))

        override suspend fun cancelAccountEmailChange() = api.cancelAccountEmailChange()
    }
