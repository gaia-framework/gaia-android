package com.gaiaframework.gaia.feature.account

import com.gaiaframework.gaia.core.domain.features.AccountRepository
import com.gaiaframework.gaia.core.model.HostedPasskeyAction
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal class HostedPasskeyFlow(
    private val repository: AccountRepository,
    private val state: MutableStateFlow<AccountUiState>,
    private val scope: CoroutineScope,
) {
    private var pending: HostedPasskeyAction? = null
    private var verification: Job? = null
    private var verificationFor: ProtectedAccountAction? = null

    fun enroll(nickname: String?) {
        launch("passkey_enrollment", nickname)
    }

    fun verify(action: ProtectedAccountAction) {
        launch(action.stepUpAction.wireName, null)?.let {
            verificationFor = action
            verification = it
        }
    }

    fun cancelVerification(): Boolean {
        val job = verification ?: return false
        job.cancel()
        verificationFor = null
        verification = null
        pending = null
        return true
    }

    fun takeReturn(result: NativeExternalReturn, currentAction: ProtectedAccountAction?): HostedPasskeyAction? {
        if (verificationFor != null && currentAction != verificationFor) return null
        val request = pending?.takeIf { it.attemptId == result.hostedAttemptId && it.browser.provider == result.provider } ?: return null
        pending = null
        verification = null
        verificationFor = null
        return request
    }

    private fun launch(action: String, nickname: String?): Job? {
        val current = state.value
        if (current.busy || current.pendingIdentityLink != null || current.awaitingExternalReturn) return null
        pending = null
        verification = null
        verificationFor = null
        state.update { it.copy(busy = true, error = null) }
        return scope.launch {
            runCatching { repository.startHostedPasskey(action, nickname) }
                .onSuccess { request ->
                    if (isActive) {
                        pending = request
                        state.update { it.copy(pendingIdentityLink = request.browser, hostedAttemptId = request.attemptId, busy = false) }
                    }
                }
                .onFailure { if (isActive) state.showAccountError(it) }
        }
    }
}
