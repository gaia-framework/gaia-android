package com.gaiaframework.gaia.feature.integrations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.IntegrationRepository
import com.gaiaframework.gaia.core.model.AvailableIntegration
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.GithubInstallation
import com.gaiaframework.gaia.core.model.IntegrationAccount
import com.gaiaframework.gaia.core.model.NativeExternalFlow
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import com.gaiaframework.gaia.core.model.NativeExternalStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class IntegrationsUiState(
    val available: List<AvailableIntegration> = emptyList(),
    val accounts: List<IntegrationAccount> = emptyList(),
    val installations: List<GithubInstallation> = emptyList(),
    val scopeAccount: IntegrationAccount? = null,
    val canManageMcp: Boolean = false,
    val pendingUrl: String? = null,
    val actionKey: String? = null,
    val loading: Boolean = true,
    val loadingInstallations: Boolean = false,
    val awaitingExternalReturn: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

sealed interface IntegrationsAction {
    sealed interface Local : IntegrationsAction

    sealed interface Remote : IntegrationsAction

    sealed interface Github : IntegrationsAction

    data object Refresh : Remote

    data class ExternalReturn(
        val result: NativeExternalReturn? = null,
    ) : Remote

    data class Connect(
        val provider: String,
    ) : Remote

    data object InstallGithubApp : Github

    data object DiscoverGithubApps : Github

    data object LoadInstallations : Github

    data class LinkInstallation(
        val installation: GithubInstallation,
    ) : Github

    data class Disconnect(
        val account: IntegrationAccount,
    ) : Remote

    data class SetPrimary(
        val account: IntegrationAccount,
    ) : Remote

    data class ShowScopes(
        val account: IntegrationAccount,
    ) : Local

    data object DismissScopes : Local

    data object BrowserOpened : Local

    data object ClearError : Local
}

@HiltViewModel
class IntegrationsViewModel
    @Inject
    constructor(
        private val repository: IntegrationRepository,
        private val configuration: EnvironmentConfiguration,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(IntegrationsUiState(canManageMcp = configuration.confirmedIssuer != null))
        val state = mutableState.asStateFlow()
        private var latestExternalReturnGeneration = 0L

        init {
            refresh()
        }

        fun onAction(action: IntegrationsAction) {
            when (action) {
                is IntegrationsAction.Local -> handleLocal(action)
                is IntegrationsAction.Remote -> handleRemote(action)
                is IntegrationsAction.Github -> handleGithub(action)
            }
        }

        private fun handleLocal(action: IntegrationsAction.Local) {
            when (action) {
                is IntegrationsAction.ShowScopes -> mutableState.update { it.copy(scopeAccount = action.account) }
                IntegrationsAction.DismissScopes -> mutableState.update { it.copy(scopeAccount = null) }
                IntegrationsAction.BrowserOpened -> mutableState.update { it.copy(pendingUrl = null) }
                IntegrationsAction.ClearError -> mutableState.update { it.copy(error = null) }
            }
        }

        private fun handleRemote(action: IntegrationsAction.Remote) {
            when (action) {
                IntegrationsAction.Refresh -> refresh()
                is IntegrationsAction.ExternalReturn -> refreshAfterExternalReturn(action.result)
                is IntegrationsAction.Connect ->
                    beginExternal("connect-${action.provider}") {
                        repository.beginOAuth(action.provider, configuration.integrationCallbackUrl, UUID.randomUUID().toString())
                    }
                is IntegrationsAction.Disconnect -> disconnect(action.account)
                is IntegrationsAction.SetPrimary -> setPrimary(action.account)
            }
        }

        private fun handleGithub(action: IntegrationsAction.Github) {
            when (action) {
                IntegrationsAction.InstallGithubApp ->
                    beginExternal("github-install") {
                        repository.beginGithubInstall(configuration.integrationCallbackUrl, UUID.randomUUID().toString())
                    }
                IntegrationsAction.DiscoverGithubApps ->
                    beginExternal("github-discover") {
                        repository.beginGithubDiscovery(configuration.integrationCallbackUrl, UUID.randomUUID().toString())
                    }
                IntegrationsAction.LoadInstallations -> loadInstallations()
                is IntegrationsAction.LinkInstallation -> link(action.installation)
            }
        }

        private fun refresh(
            clearError: Boolean = true,
            expectedConnectedProvider: String? = null,
        ) {
            viewModelScope.launch {
                mutableState.update { it.copy(loading = true, error = if (clearError) null else it.error) }
                runCatching {
                    coroutineScope {
                        val available = async { repository.available() }
                        val accounts = async { repository.accounts() }
                        available.await() to accounts.await()
                    }
                }.onSuccess { (available, accounts) ->
                    mutableState.update {
                        val connected =
                            expectedConnectedProvider?.let { expected ->
                                accounts.any { account -> account.provider == expected && account.connected }
                            }
                        val providerName = expectedConnectedProvider?.providerDisplayName()
                        it.copy(
                            available = available,
                            accounts = accounts,
                            loading = false,
                            awaitingExternalReturn = false,
                            error =
                                if (connected == false) {
                                    "$providerName was not connected. Restart the flow and try again."
                                } else {
                                    it.error
                                },
                            message =
                                if (connected == true) {
                                    "$providerName connected successfully."
                                } else if (connected == false) {
                                    null
                                } else {
                                    it.message
                                },
                        )
                    }
                }.onFailure(::showError)
            }
        }

        private fun refreshAfterExternalReturn(result: NativeExternalReturn?) {
            if (result?.provider in setOf("google", "microsoft")) return
            if (result == null) {
                if (mutableState.value.awaitingExternalReturn) refresh()
                return
            }
            if (
                result.flow != NativeExternalFlow.INTEGRATION ||
                result.generation <= latestExternalReturnGeneration
            ) {
                return
            }
            latestExternalReturnGeneration = result.generation
            val providerName = result.provider.providerDisplayName()
            if (result.status == NativeExternalStatus.ERROR) {
                mutableState.update {
                    it.copy(
                        awaitingExternalReturn = false,
                        error = result.errorMessage ?: "$providerName could not be connected. Try again.",
                        message = null,
                    )
                }
                refresh(clearError = false)
                return
            }
            mutableState.update {
                it.copy(
                    awaitingExternalReturn = false,
                    error = null,
                    message = null,
                )
            }
            refresh(expectedConnectedProvider = result.provider)
        }

        private fun beginExternal(
            key: String,
            request: suspend () -> String,
        ) {
            viewModelScope.launch {
                mutableState.update { it.copy(actionKey = key, error = null, message = null) }
                runCatching { request() }
                    .onSuccess { url ->
                        mutableState.update {
                            it.copy(
                                pendingUrl = url,
                                actionKey = null,
                                awaitingExternalReturn = true,
                            )
                        }
                    }.onFailure(::showError)
            }
        }

        private fun loadInstallations() {
            viewModelScope.launch {
                mutableState.update { it.copy(loadingInstallations = true, error = null, message = null) }
                runCatching { repository.githubInstallations() }
                    .onSuccess { values -> mutableState.update { it.copy(installations = values, loadingInstallations = false) } }
                    .onFailure(::showError)
            }
        }

        private fun link(installation: GithubInstallation) {
            mutate("link-${installation.id}") {
                repository.linkGithubInstallation(installation)
                mutableState.update { state ->
                    state.copy(installations = state.installations.filterNot { it.id == installation.id })
                }
            }
        }

        private fun disconnect(account: IntegrationAccount) {
            mutate("disconnect-${account.id}") {
                repository.disconnect(account.provider, account.username, account.authType)
            }
        }

        private fun setPrimary(account: IntegrationAccount) {
            val accountId = account.providerAccountId
            if (accountId == null) {
                showErrorMessage("Missing provider account id.")
                return
            }
            mutate("primary-${account.id}") {
                repository.setPrimary(account.provider, accountId)
            }
        }

        private fun mutate(
            key: String,
            operation: suspend () -> Unit,
        ) {
            viewModelScope.launch {
                mutableState.update { it.copy(actionKey = key, error = null, message = null) }
                runCatching { operation() }.onSuccess { refresh() }.onFailure(::showError)
            }
        }

        private fun showError(error: Throwable) {
            if (error is CancellationException) throw error
            showErrorMessage("The integration operation failed. Refresh and try again.")
        }

        private fun showErrorMessage(message: String) {
            mutableState.update {
                it.copy(
                    loading = false,
                    loadingInstallations = false,
                    actionKey = null,
                    error = message,
                    message = null,
                )
            }
        }
    }

private fun String.providerDisplayName(): String =
    when (lowercase()) {
        "github" -> "GitHub"
        "msentra" -> "Microsoft"
        else -> replaceFirstChar(Char::uppercase)
    }
