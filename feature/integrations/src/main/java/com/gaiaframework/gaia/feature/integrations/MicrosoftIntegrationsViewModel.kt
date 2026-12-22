package com.gaiaframework.gaia.feature.integrations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.MicrosoftIntegrationRepository
import com.gaiaframework.gaia.core.model.ConnectedCapabilities
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.IntegrationCalendar
import com.gaiaframework.gaia.core.model.MicrosoftIntegrationAccount
import com.gaiaframework.gaia.core.model.MicrosoftIntegrationAccounts
import com.gaiaframework.gaia.core.model.NativeExternalFlow
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

data class MicrosoftIntegrationsState(
    val accounts: MicrosoftIntegrationAccounts = MicrosoftIntegrationAccounts(),
    val selected: Set<String> = emptySet(),
    val calendars: Map<String, List<IntegrationCalendar>> = emptyMap(),
    val pendingUrl: String? = null,
    val pendingTransaction: String? = null,
    val busy: Boolean = false,
    val accountsRefreshRequired: Boolean = false,
    val error: String? = null,
    val message: String? = null,
) {
    val accountActionsBlocked: Boolean get() = busy || accountsRefreshRequired
}

@Suppress("TooManyFunctions") // One authenticated provider lifecycle and its account actions.
@HiltViewModel
class MicrosoftIntegrationsViewModel
    @Inject
    constructor(
        private val repository: MicrosoftIntegrationRepository,
        private val configuration: EnvironmentConfiguration,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(MicrosoftIntegrationsState())
        val state = mutableState.asStateFlow()
        private var generation = 0L
        private val operations = Mutex()
        private var pendingOperations = 0
        private val verifyingTransactions = mutableSetOf<String>()
        private val verificationSignals = mutableSetOf<String>()
        private var resolvedTransaction: String? = null
        private var sessionActive = false
        private var authenticatedSessionId: Long? = null
        private var sessionRevision = 0L

        fun authenticatedSession(sessionId: Long?) {
            if (authenticatedSessionId == sessionId) return

            clearSession()
            if (sessionId != null) {
                authenticatedSessionId = sessionId
                sessionActive = true
                refresh()
            }
        }

        fun select(
            capability: String,
            selected: Boolean,
        ) {
            if (mutableState.value.busy) return
            mutableState.update { it.copy(selected = if (selected) it.selected + capability else it.selected - capability) }
        }

        fun connect(
            account: MicrosoftIntegrationAccount? = null,
            authorizationAvailable: Boolean = true,
        ) {
            if (!authorizationAvailable || account?.revocationPending == true || mutableState.value.accountActionsBlocked) return

            val capabilities = account?.enabledCapabilities ?: mutableState.value.selected.toList()
            if (capabilities.isEmpty() || mutableState.value.pendingTransaction != null) return

            resolvedTransaction = null
            operate { startConnection(account, capabilities) }
        }

        private suspend fun startConnection(
            account: MicrosoftIntegrationAccount?,
            capabilities: List<String>,
        ) {
            require(capabilities.all { it in ConnectedCapabilities.microsoft })
            val revision = sessionRevision
            if (account != null) {
                val saved = runCatching { updateAccess(account, capabilities) }
                reload()
                if (revision != sessionRevision) return
                saved.getOrThrow()
            }

            val result = repository.start(capabilities, configuration.integrationCallbackUrl, account?.providerAccountId)
            if (revision != sessionRevision) return
            mutableState.update { it.copy(pendingUrl = result.url, pendingTransaction = result.txnId) }
        }

        fun browserOpened() {
            mutableState.update { it.copy(pendingUrl = null) }
        }

        fun cancel() {
            resolvedTransaction = null
            mutableState.update { it.copy(pendingUrl = null, pendingTransaction = null) }
            operate {
                reload()
                mutableState.update { it.copy(message = "Microsoft connection cancelled.") }
            }
        }

        fun externalReturn(result: NativeExternalReturn?) {
            if (result == null) {
                mutableState.value.pendingTransaction?.let(::verifyTransaction)
                return
            }
            if (!shouldHandleMicrosoftReturn(result, mutableState.value, generation, resolvedTransaction)) return

            val pending = mutableState.value.pendingTransaction
            generation = maxOf(generation, result.generation)
            if (pending != null && result.integrationTxnId == pending) {
                verifyTransaction(pending)
            } else {
                operate {
                    reload()
                    mutableState.update { it.copy(error = "Microsoft callback did not match this connection. Refresh and try again.") }
                }
            }
        }

        fun capabilities(
            account: MicrosoftIntegrationAccount,
            capability: String,
            enabled: Boolean,
        ) {
            if (account.revocationPending || mutableState.value.busy) return
            val selected = account.enabledCapabilities.toSet().let { if (enabled) it + capability else it - capability }
            saveCapabilities(account, selected)
        }

        fun saveCapabilities(
            account: MicrosoftIntegrationAccount,
            selected: Set<String>,
        ) {
            if (account.revocationPending || mutableState.value.busy) return
            mutate { updateAccess(account, selected.toList()) }
        }

        private suspend fun updateAccess(
            account: MicrosoftIntegrationAccount,
            selected: List<String>,
        ) {
            val id = account.providerAccountId
            val saved =
                mutableState.value.accounts.accounts
                    .singleOrNull { it.providerAccountId == id } ?: account
            repository.capabilities(id, selected, includeDesk = ConnectedCapabilities.editsDesk(saved.enabledCapabilities, selected))
        }

        fun loadCalendars(account: MicrosoftIntegrationAccount) {
            if (account.reconnectRequired || account.revocationPending) return
            operate {
                val revision = sessionRevision
                val calendars = repository.calendars(account.providerAccountId)
                if (!sessionActive || revision != sessionRevision) return@operate

                mutableState.update { it.copy(calendars = it.calendars + (account.providerAccountId to calendars)) }
            }
        }

        fun defaultCalendar(
            account: MicrosoftIntegrationAccount,
            calendarId: String,
        ) {
            if (account.reconnectRequired || account.revocationPending) return
            mutate { repository.defaultCalendar(account.providerAccountId, calendarId) }
        }

        fun default(
            account: MicrosoftIntegrationAccount,
            service: String,
        ) {
            if (account.revocationPending) return
            mutate { repository.default(service, account.providerAccountId) }
        }

        fun disconnect(account: MicrosoftIntegrationAccount) {
            mutate { repository.disconnect(account.providerAccountId) }
        }

        fun refresh() {
            val pending = mutableState.value.pendingTransaction
            if (pending == null) operate { reload() } else verifyTransaction(pending)
        }

        private fun verifyTransaction(txnId: String) {
            if (mutableState.value.pendingTransaction != txnId) return
            if (!verifyingTransactions.add(txnId)) {
                verificationSignals.add(txnId)
                return
            }

            operate {
                try {
                    verifyWithSignals(txnId)
                } finally {
                    verifyingTransactions.remove(txnId)
                    verificationSignals.remove(txnId)
                }
            }
        }

        private suspend fun verifyWithSignals(txnId: String) {
            while (mutableState.value.pendingTransaction == txnId) {
                verificationSignals.remove(txnId)
                val result = runCatching { verifyPendingTransaction(txnId) }
                val followUp = mutableState.value.pendingTransaction == txnId && verificationSignals.remove(txnId)
                if (!followUp) {
                    result.getOrThrow()
                    return
                }
            }
        }

        private suspend fun verifyPendingTransaction(txnId: String) {
            val transaction = repository.transaction(txnId)
            if (mutableState.value.pendingTransaction != txnId) return
            check(transaction.txnId == txnId && transaction.provider == "microsoft") { "Microsoft transaction did not match." }

            when (transaction.status) {
                "pending" ->
                    mutableState.update {
                        it.copy(message = "Microsoft authorization is still pending. Finish in the browser or cancel.")
                    }
                "connected" -> {
                    reload()
                    if (mutableState.value.pendingTransaction != txnId) return
                    check(
                        mutableState.value.accounts.accounts
                            .any { it.providerAccountId == transaction.providerAccountId },
                    ) {
                        "Microsoft account was not found. Refresh and reconnect."
                    }

                    resolvedTransaction = txnId
                    mutableState.update { it.copy(pendingTransaction = null, message = "Microsoft account connected.") }
                }
                "failed" -> {
                    resolvedTransaction = txnId
                    mutableState.update {
                        it.copy(
                            pendingTransaction = null,
                            message = null,
                            error = "Microsoft authorization failed or was cancelled. Try again.",
                        )
                    }
                    reload()
                }
                else -> error("Microsoft returned an unknown connection status. Refresh and try again.")
            }
        }

        private fun mutate(operation: suspend () -> Unit) {
            if (mutableState.value.accountActionsBlocked) return
            operate {
                val result = runCatching { operation() }
                reload()
                result.getOrThrow()
            }
        }

        private suspend fun reload() {
            currentCoroutineContext().ensureActive()
            val revision = sessionRevision
            mutableState.update { it.copy(accountsRefreshRequired = true) }
            val accounts = repository.accounts()
            if (sessionActive && revision == sessionRevision) {
                mutableState.update { it.copy(accounts = accounts, accountsRefreshRequired = false) }
            }
        }

        fun clearSession() {
            sessionRevision += 1
            authenticatedSessionId = null
            sessionActive = false
            viewModelScope.coroutineContext.cancelChildren()

            mutableState.value = MicrosoftIntegrationsState()
            generation = 0
            pendingOperations = 0
            verifyingTransactions.clear()
            verificationSignals.clear()
            resolvedTransaction = null
        }

        private fun operate(operation: suspend () -> Unit) {
            if (!sessionActive) return

            val revision = sessionRevision
            pendingOperations += 1
            mutableState.update { it.copy(busy = true) }
            viewModelScope.launch {
                operations.withLock {
                    if (revision != sessionRevision) return@withLock

                    mutableState.update { it.copy(error = null, message = null) }
                    runCatching { operation() }
                        .onFailure {
                            if (sessionActive && revision == sessionRevision) {
                                mutableState.update { state ->
                                    state.copy(message = null, error = "Microsoft operation failed. Refresh and try again.")
                                }
                            }
                        }

                    if (sessionActive && revision == sessionRevision) {
                        pendingOperations -= 1
                        mutableState.update { it.copy(busy = pendingOperations > 0) }
                    }
                }
            }
        }
    }

private fun shouldHandleMicrosoftReturn(
    result: NativeExternalReturn,
    state: MicrosoftIntegrationsState,
    generation: Long,
    resolvedTransaction: String?,
): Boolean {
    if (result.flow != NativeExternalFlow.INTEGRATION || result.provider != "microsoft") return false
    val pending = state.pendingTransaction
    if (pending != null && result.integrationTxnId == pending) return true
    if (result.generation <= generation) return false
    return pending != null || resolvedTransaction == null || result.integrationTxnId != resolvedTransaction
}
