package com.gaiaframework.gaia.feature.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.AccountRemovalRepository
import com.gaiaframework.gaia.core.domain.features.AccountRepository
import com.gaiaframework.gaia.core.domain.features.AccountSecurityRepository
import com.gaiaframework.gaia.core.model.AccountAccessCapabilities
import com.gaiaframework.gaia.core.model.AccountProfile
import com.gaiaframework.gaia.core.model.AccountRemovalMode
import com.gaiaframework.gaia.core.model.AccountRemovalProof
import com.gaiaframework.gaia.core.model.DuplicateAccountSummary
import com.gaiaframework.gaia.core.model.NativeAccountVerification
import com.gaiaframework.gaia.core.model.PasskeyChallenge
import com.gaiaframework.gaia.core.model.PasskeyStepUpAction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

data class AccountRemovalState(
    val mode: AccountRemovalMode? = null,
    val profile: AccountProfile? = null,
    val summary: DuplicateAccountSummary? = null,
    val busy: Boolean = false,
    val submitting: Boolean = false,
    val error: String? = null,
    val verified: Boolean = false,
    val hasTotp: Boolean = false,
    val passkeyRequest: PasskeyChallenge? = null,
    val nativeRequest: NativeAccountVerification? = null,
    val finished: Boolean = false,
    val blockedReason: String? = null,
) {
    val hasPassword: Boolean get() = profile?.identities?.any { it.provider == "email" } == true

    val federatedProviders: List<String>
        get() =
            if (hasPassword) {
                emptyList()
            } else {
                // Microsoft sign-in is hosted by the server, so the app verifies only Google natively.
                listOf("google").filter { provider -> profile?.identities?.any { it.provider == provider } == true }
            }

    val showVerification: Boolean get() = profile != null && !finished && blockedReason == null

    val ready: Boolean get() =
        profile != null &&
            blockedReason == null &&
            !busy &&
            !submitting &&
            !finished &&
            passkeyRequest == null &&
            nativeRequest == null &&
            (mode != AccountRemovalMode.DUPLICATE || summary != null)
}

@HiltViewModel
class AccountRemovalViewModel
    @Inject
    constructor(
        private val removal: AccountRemovalRepository,
        private val accounts: AccountRepository,
        private val security: AccountSecurityRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(AccountRemovalState())
        val state = mutableState.asStateFlow()
        private var operation: Job? = null
        private var revision = 0L
        private var owner: Long? = null
        private var capabilities: AccountAccessCapabilities? = null
        private var proof: AccountRemovalProof? = null
        private var proofExpiry: String? = null

        fun open(mode: AccountRemovalMode) {
            if (state.value.submitting) return
            close()
            mutableState.value = AccountRemovalState(mode = mode)
            runOperation {
                val generation = removal.sessionGeneration()
                val profile = accounts.profile()
                currentCoroutineContext().ensureActive()
                check(removal.sessionGeneration() == generation)
                if (profile.role == "owner") {
                    mutableState.update {
                        it.copy(
                            profile = profile,
                            blockedReason = "Owner accounts cannot be deleted or removed as duplicates.",
                        )
                    }
                    return@runOperation
                }
                val methods = accounts.capabilities()
                val totp = security.totpStatus()
                val summary = if (mode == AccountRemovalMode.DUPLICATE) removal.summary(generation) else null
                currentCoroutineContext().ensureActive()
                check(removal.sessionGeneration() == generation)
                owner = generation
                capabilities = methods
                mutableState.update { it.copy(profile = profile, summary = summary, hasTotp = totp.enrolled) }
            }
        }

        fun close() {
            if (state.value.submitting) return
            revision++
            operation?.cancel()
            owner = null
            capabilities = null
            clearProof()
            mutableState.value = AccountRemovalState()
        }

        fun verifyTotp(code: String) {
            if (!state.value.ready || code.isBlank()) return
            runOperation {
                val result = removal.verifyTotp(checkOwner(), requireNotNull(state.value.mode), code.trim())
                acceptProof(AccountRemovalProof(totp = result.token), result.expiresAt)
            }
        }

        fun beginPasskey() {
            if (!state.value.ready) return
            runOperation {
                checkOwner()
                clearProof()
                val challenge = security.startPasskeyStepUp(stepUpAction())
                mutableState.update { it.copy(passkeyRequest = challenge) }
            }
        }

        fun completePasskey(
            challenge: PasskeyChallenge,
            response: String,
        ) {
            if (state.value.passkeyRequest !== challenge) return
            mutableState.update { it.copy(passkeyRequest = null) }
            runOperation {
                checkOwner()
                val token = security.completePasskeyStepUp(stepUpAction(), challenge.challengeToken, response)
                acceptProof(AccountRemovalProof(passkey = token), challenge.expiresAt)
            }
        }

        fun beginFederated(provider: String) {
            if (!state.value.ready || provider !in state.value.federatedProviders) return
            runOperation {
                clearProof()
                val native = providerConfiguration(provider)
                val challenge = removal.startFederated(checkOwner(), provider)
                mutableState.update { it.copy(nativeRequest = NativeAccountVerification(challenge, native)) }
            }
        }

        fun completeFederated(
            request: NativeAccountVerification,
            credential: String,
        ) {
            if (state.value.nativeRequest !== request) return
            mutableState.update { it.copy(nativeRequest = null) }
            runOperation {
                val result = removal.completeFederated(checkOwner(), request.challenge, credential)
                acceptProof(AccountRemovalProof(federated = result.token), result.expiresAt)
            }
        }

        fun verificationFailed() {
            clearProof()
            mutableState.update {
                it.copy(
                    passkeyRequest = null,
                    nativeRequest = null,
                    error = "Verification was cancelled or could not be completed.",
                )
            }
        }

        fun submit(
            confirmation: String,
            password: String,
        ) {
            val snapshot = state.value
            val mode = snapshot.mode ?: return
            if (!snapshot.ready || confirmation != mode.confirmation) return
            val validProof = currentProof(password) ?: return
            mutableState.update { it.copy(submitting = true) }
            runOperation {
                val generation = checkOwner()
                check(accounts.profile().id == snapshot.profile?.id) { "Your account changed. Reopen account settings." }
                removal.remove(generation, mode, confirmation, validProof)
                clearProof()
                mutableState.update { it.copy(finished = true) }
                removal.clearDeletedSession(generation)
            }
        }

        private fun currentProof(password: String): AccountRemovalProof? {
            val fresh = proofExpiry?.let { runCatching { Instant.parse(it).isAfter(Instant.now()) }.getOrDefault(false) } == true
            if (proof != null && fresh) return proof
            clearProof()
            if (password.isNotEmpty() && state.value.hasPassword) return AccountRemovalProof(password = password)
            mutableState.update { it.copy(error = "Verify your identity again before continuing.") }
            return null
        }

        private fun checkOwner(): Long =
            requireNotNull(owner).also {
                check(removal.sessionGeneration() == it) { "Your account session changed. Reopen account settings." }
            }

        private suspend fun acceptProof(
            value: AccountRemovalProof,
            expiresAt: String,
        ) {
            currentCoroutineContext().ensureActive()
            checkOwner()
            proof = value
            proofExpiry = expiresAt
            mutableState.update { it.copy(verified = true) }
        }

        private fun clearProof() {
            proof = null
            proofExpiry = null
            mutableState.update { it.copy(verified = false) }
        }

        private fun stepUpAction() =
            when (state.value.mode) {
                AccountRemovalMode.SCHEDULED -> PasskeyStepUpAction.ACCOUNT_DELETION
                AccountRemovalMode.DUPLICATE -> PasskeyStepUpAction.DUPLICATE_RESOLUTION
                null -> error("Open account deletion first.")
            }

        private fun providerConfiguration(provider: String): String =
            when (provider) {
                "google" -> requireNotNull(capabilities?.googleServerClientId)
                else -> error("Use a passkey, password or authenticator code to verify this account.")
            }

        private fun runOperation(block: suspend () -> Unit) {
            if (state.value.busy) return
            mutableState.update { it.copy(busy = true, error = null) }
            val currentRevision = revision
            operation =
                viewModelScope.launch {
                    try {
                        block()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        clearProof()
                        mutableState.update {
                            it.copy(
                                error =
                                    if (it.submitting) {
                                        "GAIA could not confirm deletion. Check your account and recovery email before trying again. " +
                                            "Owner accounts cannot be deleted."
                                    } else {
                                        "Could not load or verify this account. Try again when connected."
                                    },
                            )
                        }
                    } finally {
                        if (revision == currentRevision) mutableState.update { it.copy(busy = false, submitting = false) }
                    }
                }
        }
    }
