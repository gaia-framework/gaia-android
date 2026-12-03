package com.gaiaframework.gaia.feature.account

import com.gaiaframework.gaia.core.domain.features.AccountRepository
import com.gaiaframework.gaia.core.domain.features.AccountSecurityRepository
import com.gaiaframework.gaia.core.model.AccountEmailChange
import com.gaiaframework.gaia.core.model.PasskeyChallenge
import com.gaiaframework.gaia.core.model.PasskeyStepUpAction
import com.gaiaframework.gaia.core.model.IdentityLinkResult
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import javax.inject.Inject

internal sealed interface ProtectedAccountAction {
    val stepUpAction: PasskeyStepUpAction

    data class LinkIdentity(val provider: String) : ProtectedAccountAction {
        override val stepUpAction = PasskeyStepUpAction.IDENTITY_LINKING
    }

    data class UnlinkIdentity(val id: String) : ProtectedAccountAction {
        override val stepUpAction = PasskeyStepUpAction.IDENTITY_LINKING
    }

    data object DisableTotp : ProtectedAccountAction {
        override val stepUpAction = PasskeyStepUpAction.TOTP_DISABLE
    }

    data object RegenerateRecoveryCodes : ProtectedAccountAction {
        override val stepUpAction = PasskeyStepUpAction.TOTP_RECOVERY_CODES_REGENERATION
    }

    data class ChangeAccountEmail(val email: String, val currentPassword: String?) : ProtectedAccountAction {
        override val stepUpAction = PasskeyStepUpAction.ACCOUNT_EMAIL_CHANGE
    }
}

internal data class ProtectedAccountResult(
    val message: String,
    val identityLink: IdentityLinkResult? = null,
    val recoveryCodes: List<String> = emptyList(),
    val emailChange: AccountEmailChange? = null,
)

class AccountAssuranceUseCase @Inject constructor(
    private val accounts: AccountRepository,
    private val security: AccountSecurityRepository,
    private val configuration: EnvironmentConfiguration,
) {
    internal suspend fun start(action: ProtectedAccountAction): PasskeyChallenge =
        security.startPasskeyStepUp(action.stepUpAction)

    internal suspend fun complete(action: ProtectedAccountAction, challengeToken: String, responseJson: String): String =
        security.completePasskeyStepUp(action.stepUpAction, challengeToken, responseJson)

    internal suspend fun execute(action: ProtectedAccountAction, verificationToken: String? = null): ProtectedAccountResult =
        when (action) {
            is ProtectedAccountAction.LinkIdentity ->
                ProtectedAccountResult(
                    message = "Continue linking in the secure GAIA portal.",
                    identityLink =
                        accounts.beginIdentityLink(
                            action.provider,
                            configuration.accountAccessCallbackUrl,
                            verificationToken,
                        ),
                )
            is ProtectedAccountAction.UnlinkIdentity -> {
                accounts.unlinkIdentity(action.id, verificationToken)
                ProtectedAccountResult("Sign-in method unlinked.")
            }
            ProtectedAccountAction.DisableTotp -> {
                security.disableTotp(verificationToken)
                ProtectedAccountResult("Authenticator app disabled.")
            }
            ProtectedAccountAction.RegenerateRecoveryCodes ->
                ProtectedAccountResult(
                    message = "Recovery codes regenerated. Save the new set before closing this screen.",
                    recoveryCodes = security.regenerateRecoveryCodes(verificationToken),
                )
            is ProtectedAccountAction.ChangeAccountEmail ->
                ProtectedAccountResult(
                    message = "Confirmation email sent.",
                    emailChange =
                        security.requestAccountEmailChange(
                            action.email,
                            action.currentPassword,
                            verificationToken,
                        ),
                )
        }
}
