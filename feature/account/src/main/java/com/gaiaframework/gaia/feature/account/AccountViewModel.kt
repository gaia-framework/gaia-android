package com.gaiaframework.gaia.feature.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.AccountRepository
import com.gaiaframework.gaia.core.domain.features.AccountSecurityRepository
import com.gaiaframework.gaia.core.domain.features.AuthorizationSessionRepository
import com.gaiaframework.gaia.core.model.AccountAccessCapabilities
import com.gaiaframework.gaia.core.model.AccountEmailChange
import com.gaiaframework.gaia.core.model.AccountProfile
import com.gaiaframework.gaia.core.model.AuthorizationSession
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.IdentityLinkResult
import com.gaiaframework.gaia.core.model.NativeExternalFlow
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import com.gaiaframework.gaia.core.model.NativeExternalStatus
import com.gaiaframework.gaia.core.model.NativeIdentityLinkRequest
import com.gaiaframework.gaia.core.model.PasskeyChallenge
import com.gaiaframework.gaia.core.model.TotpEnrollment
import com.gaiaframework.gaia.core.model.TotpStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AccountUiState(
    val capabilities: AccountAccessCapabilities? = null,
    val profile: AccountProfile? = null,
    val sessions: List<AuthorizationSession> = emptyList(),
    val totpStatus: TotpStatus? = null,
    val totpEnrollment: TotpEnrollment? = null,
    val recoveryCodes: List<String> = emptyList(),
    val emailChange: AccountEmailChange? = null,
    val passkeyRequest: PasskeyChallenge? = null,
    val passkeyVerificationRequest: PasskeyChallenge? = null,
    val requiresPasskeyVerification: Boolean = false,
    val pendingIdentityLink: IdentityLinkResult? = null,
    val hostedAttemptId: Long? = null,
    val nativeIdentityLink: NativeIdentityLinkRequest? = null,
    val awaitingExternalReturn: Boolean = false,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

sealed interface AccountAction {
    data class UpdateName(
        val name: String,
    ) : AccountAction

    data object Refresh : AccountAction

    data class RevokeSession(
        val id: String,
    ) : AccountAction

    data object RevokeOtherSessions : AccountAction

    data class UnlinkIdentity(
        val id: String,
    ) : AccountAction

    data class RenamePasskey(
        val id: String,
        val nickname: String,
    ) : AccountAction

    data class RemovePasskey(
        val id: String,
    ) : AccountAction

    data class StartPasskey(
        val nickname: String?,
    ) : AccountAction

    data class CompletePasskey(
        val challengeToken: String,
        val responseJson: String,
    ) : AccountAction

    data class PasskeyFailed(
        val message: String,
    ) : AccountAction

    data object BeginPasskeyVerification : AccountAction

    data class CompletePasskeyVerification(
        val challengeToken: String,
        val responseJson: String,
    ) : AccountAction

    data object CancelPasskeyVerification : AccountAction

    data object StartTotp : AccountAction

    data class CompleteTotp(
        val code: String,
    ) : AccountAction

    data object DisableTotp : AccountAction

    data object RegenerateRecoveryCodes : AccountAction

    data class AddEmailSignIn(
        val email: String,
        val password: String,
    ) : AccountAction

    data class ChangePassword(
        val currentPassword: String,
        val newPassword: String,
    ) : AccountAction

    data class RequestEmailChange(
        val email: String,
        val currentPassword: String?,
    ) : AccountAction

    data object ResendEmailChange : AccountAction

    data object CancelEmailChange : AccountAction

    data class LinkIdentity(
        val provider: String,
    ) : AccountAction

    class CompleteNativeIdentityLink(
        val provider: String,
        val linkToken: String,
        val credential: String,
    ) : AccountAction {
        override fun toString(): String = "CompleteNativeIdentityLink(provider=$provider)"
    }

    data class NativeIdentityLinkFailed(
        val message: String,
    ) : AccountAction

    data class ExternalBrowserFailed(
        val message: String,
    ) : AccountAction

    data object ExternalLinkOpened : AccountAction

    data class ExternalReturn(
        val result: NativeExternalReturn? = null,
    ) : AccountAction

    data object DismissRecoveryCodes : AccountAction
}

private fun AccountUiState.afterVerificationCancelled(hosted: Boolean): AccountUiState {
    val state = if (hosted) copy(busy = false, pendingIdentityLink = null, awaitingExternalReturn = false) else this
    return state.copy(passkeyVerificationRequest = null, requiresPasskeyVerification = false, error = null)
}

@HiltViewModel
class AccountViewModel
    @Inject
    constructor(
        private val repository: AccountRepository,
        private val securityRepository: AccountSecurityRepository,
        private val sessionRepository: AuthorizationSessionRepository,
        private val assurance: AccountAssuranceUseCase,
        private val configuration: EnvironmentConfiguration,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(AccountUiState())
        val state: StateFlow<AccountUiState> = mutableState.asStateFlow()
        private var pendingProtectedAction: ProtectedAccountAction? = null
        private var latestExternalReturnGeneration = 0L
        private val hostedPasskeys = HostedPasskeyFlow(repository, mutableState, viewModelScope)

        init {
            refresh()
        }

        fun onAction(action: AccountAction) {
            when (action) {
                is AccountAction.RevokeSession,
                AccountAction.RevokeOtherSessions,
                AccountAction.StartTotp,
                is AccountAction.CompleteTotp,
                AccountAction.DisableTotp,
                AccountAction.RegenerateRecoveryCodes,
                is AccountAction.AddEmailSignIn,
                is AccountAction.UpdateName,
                is AccountAction.ChangePassword,
                is AccountAction.RequestEmailChange,
                AccountAction.ResendEmailChange,
                AccountAction.CancelEmailChange,
                -> handleSecurityAction(action)
                is AccountAction.UnlinkIdentity,
                is AccountAction.RenamePasskey,
                is AccountAction.RemovePasskey,
                is AccountAction.LinkIdentity,
                is AccountAction.CompleteNativeIdentityLink,
                is AccountAction.NativeIdentityLinkFailed,
                -> handleIdentityAction(action)
                is AccountAction.StartPasskey,
                is AccountAction.CompletePasskey,
                is AccountAction.PasskeyFailed,
                AccountAction.BeginPasskeyVerification,
                is AccountAction.CompletePasskeyVerification,
                AccountAction.CancelPasskeyVerification,
                -> handlePasskeyAction(action)
                AccountAction.Refresh -> refresh()
                is AccountAction.ExternalBrowserFailed ->
                    mutableState.update { it.copy(awaitingExternalReturn = false, pendingIdentityLink = null, error = action.message) }
                AccountAction.ExternalLinkOpened ->
                    mutableState.update { it.copy(pendingIdentityLink = null, awaitingExternalReturn = true) }
                is AccountAction.ExternalReturn -> handleExternalReturn(action.result)
                AccountAction.DismissRecoveryCodes -> mutableState.update { it.copy(recoveryCodes = emptyList()) }
            }
        }

        private fun handleSecurityAction(action: AccountAction) {
            when (action) {
                is AccountAction.RevokeSession -> mutate("Session revoked.") { sessionRepository.revokeSession(action.id) }
                AccountAction.RevokeOtherSessions -> mutate("Other sessions revoked.") { sessionRepository.revokeOthers() }
                AccountAction.StartTotp,
                is AccountAction.CompleteTotp,
                AccountAction.DisableTotp,
                AccountAction.RegenerateRecoveryCodes,
                -> handleTotpAction(action)
                else -> handleCredentialAction(action)
            }
        }

        private fun handleIdentityAction(action: AccountAction) {
            when (action) {
                is AccountAction.UnlinkIdentity -> executeProtected(ProtectedAccountAction.UnlinkIdentity(action.id))
                is AccountAction.RenamePasskey ->
                    mutate("Passkey renamed.") {
                        repository.renameAuthenticator(action.id, action.nickname)
                    }
                is AccountAction.RemovePasskey -> mutate("Passkey removed.") { repository.removeAuthenticator(action.id) }
                is AccountAction.LinkIdentity -> executeProtected(ProtectedAccountAction.LinkIdentity(action.provider))
                is AccountAction.CompleteNativeIdentityLink -> {
                    mutableState.update { it.copy(nativeIdentityLink = null, busy = true, error = null, message = null) }
                    viewModelScope.launch {
                        runCatching { repository.completeNativeIdentityLink(action) }
                            .onSuccess {
                                refresh(expectedIdentityProvider = action.provider)
                            }.onFailure { error ->
                                mutableState.showAccountError(error)
                            }
                    }
                }
                is AccountAction.NativeIdentityLinkFailed ->
                    mutableState.update {
                        it.copy(
                            nativeIdentityLink = null,
                            busy = false,
                            error = action.message,
                            message = null,
                        )
                    }
                else -> error("Unexpected identity action: $action")
            }
        }

        private fun handlePasskeyAction(action: AccountAction) {
            when (action) {
                is AccountAction.StartPasskey -> startPasskey(action.nickname)
                is AccountAction.CompletePasskey -> completePasskey(action)
                is AccountAction.PasskeyFailed -> mutableState.showAccountError(IllegalStateException(action.message))
                AccountAction.BeginPasskeyVerification -> beginPasskeyVerification()
                is AccountAction.CompletePasskeyVerification -> completePasskeyVerification(action)
                AccountAction.CancelPasskeyVerification -> {
                    pendingProtectedAction = null
                    val hosted = hostedPasskeys.cancelVerification()
                    mutableState.update { it.afterVerificationCancelled(hosted) }
                }
                else -> error("Unexpected identity action: $action")
            }
        }

        private fun handleTotpAction(action: AccountAction) {
            when (action) {
                AccountAction.StartTotp -> startTotp()
                is AccountAction.CompleteTotp -> completeTotp(action.code)
                AccountAction.DisableTotp -> executeProtected(ProtectedAccountAction.DisableTotp)
                AccountAction.RegenerateRecoveryCodes -> executeProtected(ProtectedAccountAction.RegenerateRecoveryCodes)
                else -> error("Unexpected TOTP action: $action")
            }
        }

        private fun handleCredentialAction(action: AccountAction) {
            when (action) {
                is AccountAction.UpdateName -> {
                    val name = action.name.trim()
                    if (canSaveDisplayName(name, state.value.profile?.displayName, state.value.busy)) {
                        mutate("Display name updated.") { repository.updateProfileName(name) }
                    }
                }
                is AccountAction.AddEmailSignIn ->
                    mutate("Verification email sent.") {
                        securityRepository.addEmailSignIn(action.email, action.password)
                    }
                is AccountAction.ChangePassword ->
                    mutate("Password changed.") {
                        securityRepository.changePassword(action.currentPassword, action.newPassword)
                    }
                is AccountAction.RequestEmailChange ->
                    executeProtected(ProtectedAccountAction.ChangeAccountEmail(action.email, action.currentPassword))
                AccountAction.ResendEmailChange ->
                    mutate("Confirmation email resent.") {
                        securityRepository.resendAccountEmailChange()
                    }
                AccountAction.CancelEmailChange ->
                    mutate("Pending email change cancelled.") {
                        securityRepository.cancelAccountEmailChange()
                    }
                else -> error("Unexpected credential action: $action")
            }
        }

        private fun handleExternalReturn(result: NativeExternalReturn?) {
            if (result == null) {
                if (mutableState.value.awaitingExternalReturn) {
                    mutableState.update { it.copy(awaitingExternalReturn = false) }
                    refresh()
                }
                return
            }
            if (
                result.flow != NativeExternalFlow.ACCOUNT_ACCESS ||
                result.generation <= latestExternalReturnGeneration
            ) {
                return
            }
            latestExternalReturnGeneration = result.generation
            if (result.provider.startsWith("passkey_") && configuration.confirmedIssuer != null) {
                handleHostedPasskeyReturn(result)
                return
            }
            val providerName = result.provider.providerDisplayName()
            if (result.status == NativeExternalStatus.ERROR) {
                mutableState.update {
                    it.copy(
                        awaitingExternalReturn = false,
                        pendingIdentityLink = null,
                        error = result.errorMessage ?: "$providerName could not complete authentication. Try again.",
                        message = null,
                    )
                }
                refresh(clearError = false)
                return
            }
            mutableState.update {
                it.copy(
                    awaitingExternalReturn = false,
                    pendingIdentityLink = null,
                    error = null,
                    message = null,
                )
            }
            refresh(expectedIdentityProvider = result.provider, alreadyLinked = result.alreadyLinked)
        }

        private fun handleHostedPasskeyReturn(result: NativeExternalReturn) {
            val action = hostedPasskeys.takeReturn(result, pendingProtectedAction) ?: return
            if (result.status == NativeExternalStatus.ERROR) {
                mutableState.update {
                    it.copy(
                        awaitingExternalReturn = false,
                        pendingIdentityLink = null,
                        requiresPasskeyVerification = pendingProtectedAction != null,
                        error = result.errorMessage?.takeIf(String::isNotBlank) ?: "Passkey verification did not finish. Try again.",
                        message = null,
                    )
                }
                return
            }
            mutableState.update { it.copy(awaitingExternalReturn = false, requiresPasskeyVerification = false) }
            if (result.status == NativeExternalStatus.SUCCESS && result.provider != "passkey_passkey_enrollment") {
                pendingProtectedAction?.let { executeProtected(it, action.token) }
            } else {
                refresh()
            }
        }

        private fun refresh(
            clearError: Boolean = true,
            expectedIdentityProvider: String? = null,
            alreadyLinked: Boolean = false,
        ) {
            viewModelScope.launch {
                mutableState.update { it.copy(loading = true, error = if (clearError) null else it.error) }
                runCatching {
                    val profile = async { repository.profile() }
                    val capabilities = async { runCatching { repository.capabilities() }.getOrNull() }
                    val sessions = async { sessionRepository.sessions() }
                    val totp = async { runCatching { securityRepository.totpStatus() }.getOrNull() }
                    val emailChange = async { runCatching { securityRepository.accountEmailChange() }.getOrNull() }
                    LoadedAccount(
                        capabilities.await(),
                        profile.await(),
                        sessions.await(),
                        totp.await(),
                        emailChange.await(),
                    )
                }.onSuccess { loaded ->
                    mutableState.update {
                        val linked =
                            expectedIdentityProvider?.let { expected ->
                                loaded.profile.identities.any { identity -> identity.provider == expected }
                            }
                        val providerName = expectedIdentityProvider?.providerDisplayName()
                        it.copy(
                            capabilities = loaded.capabilities,
                            profile = loaded.profile,
                            sessions = loaded.sessions,
                            totpStatus = loaded.totp,
                            emailChange = loaded.emailChange,
                            loading = false,
                            busy = false,
                            error =
                                if (linked == false) {
                                    "$providerName was not linked. Restart the flow and try again."
                                } else {
                                    it.error
                                },
                            message =
                                if (linked == true && alreadyLinked) {
                                    "This $providerName account is already linked."
                                } else if (linked == true) {
                                    "$providerName linked successfully."
                                } else if (linked == false) {
                                    null
                                } else {
                                    it.message
                                },
                        )
                    }
                }.onFailure { mutableState.showAccountError(it) }
            }
        }

        private fun startPasskey(nickname: String?) {
            if (configuration.confirmedIssuer != null) {
                hostedPasskeys.enroll(nickname)
                return
            }
            viewModelScope.launch {
                mutableState.update { it.copy(busy = true, error = null, message = null) }
                runCatching { repository.startPasskeyEnrollment(nickname) }
                    .onSuccess { request -> mutableState.update { it.copy(passkeyRequest = request, busy = false) } }
                    .onFailure { mutableState.showAccountError(it) }
            }
        }

        private fun completePasskey(action: AccountAction.CompletePasskey) {
            viewModelScope.launch {
                mutableState.update { it.copy(busy = true, error = null, message = null) }
                runCatching { repository.completePasskeyEnrollment(action.challengeToken, action.responseJson) }
                    .onSuccess {
                        mutableState.update { state ->
                            state.copy(passkeyRequest = null, message = "Passkey enrolled.", busy = false)
                        }
                        refresh()
                    }.onFailure { mutableState.showAccountError(it) }
            }
        }

        private fun startTotp() {
            viewModelScope.launch {
                mutableState.update { it.copy(busy = true, error = null, message = null) }
                runCatching { securityRepository.startTotpEnrollment() }
                    .onSuccess { enrollment -> mutableState.update { it.copy(totpEnrollment = enrollment, busy = false) } }
                    .onFailure { mutableState.showAccountError(it) }
            }
        }

        private fun completeTotp(code: String) {
            val challenge = mutableState.value.totpEnrollment?.challengeToken ?: return
            viewModelScope.launch {
                mutableState.update { it.copy(busy = true, error = null, message = null) }
                runCatching { securityRepository.completeTotpEnrollment(challenge, code) }
                    .onSuccess { codes ->
                        mutableState.update {
                            it.copy(totpEnrollment = null, recoveryCodes = codes, busy = false, message = "Authenticator app enabled.")
                        }
                        refresh()
                    }.onFailure { mutableState.showAccountError(it) }
            }
        }

        private fun executeProtected(
            action: ProtectedAccountAction,
            verificationToken: String? = null,
        ) {
            viewModelScope.launch {
                mutableState.update { it.copy(busy = true, error = null, message = null) }
                runCatching { assurance.execute(action, verificationToken) }
                    .onSuccess { result ->
                        val nativeRequest =
                            runCatching { result.identityLink?.toNativeRequest(mutableState.value.capabilities) }
                                .getOrElse { error ->
                                    mutableState.showAccountError(error)
                                    return@onSuccess
                                }
                        pendingProtectedAction = null
                        mutableState.update {
                            it.copy(
                                hostedAttemptId = null,
                                pendingIdentityLink =
                                    result.identityLink?.takeUnless { link ->
                                        link is IdentityLinkResult.NativeCredential
                                    },
                                nativeIdentityLink = nativeRequest,
                                recoveryCodes = result.recoveryCodes,
                                emailChange = result.emailChange ?: it.emailChange,
                                passkeyVerificationRequest = null,
                                requiresPasskeyVerification = false,
                                message = result.message,
                                busy = false,
                            )
                        }
                        if (result.identityLink == null) refresh()
                    }.onFailure { error ->
                        val passkeysAvailable =
                            mutableState.value.profile
                                ?.authenticators
                                ?.any { it.type == "webauthn" } == true
                        if (error is GaiaServiceException && error.errorCode == "assurance_required" && passkeysAvailable) {
                            pendingProtectedAction = action
                            mutableState.update {
                                it.copy(
                                    busy = false,
                                    error = error.message,
                                    requiresPasskeyVerification = true,
                                )
                            }
                        } else {
                            mutableState.showAccountError(error)
                        }
                    }
            }
        }

        private fun beginPasskeyVerification() {
            val action = pendingProtectedAction ?: return
            if (configuration.confirmedIssuer != null) {
                hostedPasskeys.verify(action)
                return
            }
            viewModelScope.launch {
                mutableState.update { it.copy(busy = true, error = null, message = null) }
                runCatching { assurance.start(action) }
                    .onSuccess { request -> mutableState.update { it.copy(passkeyVerificationRequest = request, busy = false) } }
                    .onFailure { mutableState.showAccountError(it) }
            }
        }

        private fun completePasskeyVerification(action: AccountAction.CompletePasskeyVerification) {
            val pending = pendingProtectedAction ?: return
            viewModelScope.launch {
                mutableState.update { it.copy(busy = true, error = null, message = null) }
                runCatching { assurance.complete(pending, action.challengeToken, action.responseJson) }
                    .onSuccess { token -> executeProtected(pending, token) }
                    .onFailure { mutableState.showAccountError(it) }
            }
        }

        private fun mutate(
            success: String,
            block: suspend () -> Unit,
        ) {
            viewModelScope.launch {
                mutableState.update { it.copy(busy = true, error = null, message = null) }
                runCatching { block() }
                    .onSuccess {
                        mutableState.update { it.copy(message = success, busy = false) }
                        refresh()
                    }.onFailure { mutableState.showAccountError(it) }
            }
        }

        private data class LoadedAccount(
            val capabilities: AccountAccessCapabilities?,
            val profile: AccountProfile,
            val sessions: List<AuthorizationSession>,
            val totp: TotpStatus?,
            val emailChange: AccountEmailChange?,
        )
    }

private fun IdentityLinkResult.toNativeRequest(capabilities: AccountAccessCapabilities?): NativeIdentityLinkRequest? {
    if (this !is IdentityLinkResult.NativeCredential) return null
    require(provider == "google") { "GAIA returned an unsupported native ${provider.providerDisplayName()} link flow." }
    return NativeIdentityLinkRequest(
        linkToken = linkToken,
        serverClientId = requireNotNull(capabilities?.googleServerClientId) { "Google identity linking is not configured." },
    )
}

private suspend fun AccountRepository.completeNativeIdentityLink(action: AccountAction.CompleteNativeIdentityLink) {
    when (action.provider) {
        "google" -> completeGoogleIdentityLink(action.linkToken, action.credential)
        else -> error("Unsupported native identity provider.")
    }
}

internal fun MutableStateFlow<AccountUiState>.showAccountError(error: Throwable) {
    update {
        it.copy(
            loading = false,
            busy = false,
            error = error.message ?: "Account access is temporarily unavailable.",
            passkeyRequest = null,
            passkeyVerificationRequest = null,
        )
    }
}
