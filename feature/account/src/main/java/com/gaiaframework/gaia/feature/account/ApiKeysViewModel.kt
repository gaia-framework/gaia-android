package com.gaiaframework.gaia.feature.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.ApiKeyRepository
import com.gaiaframework.gaia.core.domain.features.ApiKeySignInRequired
import com.gaiaframework.gaia.core.model.ApiKeySecret
import com.gaiaframework.gaia.core.model.PersonalApiKey
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ApiKeysUiState(
    val keys: List<PersonalApiKey> = emptyList(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    val creating: Boolean = false,
    val name: String = "",
    val revokeCandidate: PersonalApiKey? = null,
    val secret: ApiKeySecret? = null,
    val error: String? = null,
    val notice: String? = null,
)

sealed interface ApiKeysAction {
    sealed interface Form : ApiKeysAction

    data object Refresh : ApiKeysAction

    data object New : Form

    data class Name(
        val value: String,
    ) : Form

    data object Create : ApiKeysAction

    data class RequestRevoke(
        val key: PersonalApiKey,
    ) : Form

    data object Revoke : ApiKeysAction

    data object Dismiss : Form

    data object HideSecret : ApiKeysAction
}

@HiltViewModel
class ApiKeysViewModel
    @Inject
    constructor(
        private val repository: ApiKeyRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(ApiKeysUiState())
        val state = mutableState.asStateFlow()
        private var revealGeneration = 0L

        init {
            refresh()
        }

        fun onAction(action: ApiKeysAction) {
            if (action == ApiKeysAction.HideSecret) {
                revealGeneration += 1
                mutableState.update { it.copy(secret = null) }
                return
            }
            if (state.value.busy || state.value.loading) return
            when (action) {
                ApiKeysAction.Refresh -> refresh()
                ApiKeysAction.Create -> create()
                ApiKeysAction.Revoke -> revoke()
                is ApiKeysAction.Form -> editForm(action)
                ApiKeysAction.HideSecret -> Unit
            }
        }

        private fun editForm(action: ApiKeysAction.Form) {
            when (action) {
                ApiKeysAction.New -> mutableState.update { it.copy(creating = true, name = "", error = null, notice = null) }
                is ApiKeysAction.Name -> mutableState.update { it.copy(name = action.value.take(MAX_KEY_NAME), error = null) }
                is ApiKeysAction.RequestRevoke -> mutableState.update { it.copy(revokeCandidate = action.key, error = null) }
                ApiKeysAction.Dismiss -> mutableState.update { it.copy(creating = false, revokeCandidate = null, error = null) }
            }
        }

        private fun refresh() {
            mutableState.update { it.copy(loading = true, error = null) }
            viewModelScope.launch {
                try {
                    val keys = repository.keys()
                    mutableState.update { it.copy(keys = keys, loading = false) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    mutableState.update { it.copy(loading = false, error = "API keys could not be loaded. Try refreshing.") }
                }
            }
        }

        private fun create() {
            val name = state.value.name.trim()
            if (!state.value.creating || name.isEmpty()) return
            val generation = revealGeneration
            mutableState.update { it.copy(busy = true, error = null) }
            viewModelScope.launch {
                try {
                    val secret = repository.create(name)
                    mutableState.update {
                        it.copy(
                            busy = false,
                            creating = false,
                            name = "",
                            secret = secret.takeIf { generation == revealGeneration },
                            notice = "Key created. The secret is shown only once; revoke the key if you did not save it.",
                        )
                    }
                    refresh()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: ApiKeySignInRequired) {
                    mutableState.update { it.copy(busy = false, creating = false, error = "Sign in again before creating an API key.") }
                } catch (_: Exception) {
                    mutableState.update {
                        it.copy(
                            busy = false,
                            creating = false,
                            error = "Creation was not confirmed. Refresh the list before creating another key.",
                        )
                    }
                }
            }
        }

        private fun revoke() {
            val key = state.value.revokeCandidate ?: return
            mutableState.update { it.copy(busy = true, error = null) }
            viewModelScope.launch {
                try {
                    repository.revoke(key.id)
                    mutableState.update {
                        it.copy(
                            busy = false,
                            revokeCandidate = null,
                            keys =
                                it.keys.filterNot { item ->
                                    item.id == key.id
                                },
                            notice = "API key revoked.",
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    mutableState.update {
                        it.copy(
                            busy = false,
                            revokeCandidate = null,
                            error = "Revocation was not confirmed. Refresh to check the key’s status.",
                        )
                    }
                }
            }
        }

        private companion object {
            const val MAX_KEY_NAME = 100
        }
    }
