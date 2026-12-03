package com.gaiaframework.gaia.feature.integrations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.McpRepository
import com.gaiaframework.gaia.core.model.McpConnections
import com.gaiaframework.gaia.core.model.McpEndpoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class McpState(
    val connections: McpConnections? = null,
    val busy: Boolean = false,
    val authorizing: Boolean = false,
    val error: String? = null,
    val authorizationUrl: String? = null,
    val draft: McpEndpointDraft? = null,
)

@HiltViewModel
internal class McpViewModel
    @Inject
    constructor(
        private val repository: McpRepository,
    ) : ViewModel() {
        private val mutable = MutableStateFlow(McpState())
        val state = mutable.asStateFlow()
        private var operation: Job? = null

        fun refresh() = perform(refreshOnly = true) {}

        fun remove(id: String) = perform { repository.remove(id) }

        fun disconnect(id: String) = perform { repository.disconnect(id) }

        fun openEditor(endpoint: McpEndpoint?) {
            val connections = mutable.value.connections ?: return
            val origins = if (connections.mode == "approved-origins") connections.origins else emptyList()
            mutable.update { it.copy(draft = McpEndpointDraft(endpoint, origins), error = null) }
        }

        fun updateDraft(change: McpEndpointDraft.() -> McpEndpointDraft) = mutable.update { it.copy(draft = it.draft?.change()) }

        fun dismissEditor() = mutable.update { it.copy(draft = null) }

        fun save() {
            val draft = mutable.value.draft ?: return
            if (!draft.canSave) return
            perform {
                repository.save(draft.input)
                dismissEditor()
            }
        }

        fun connect(id: String) =
            perform(authorizing = true) {
                repository.connect(id) { url -> mutable.update { it.copy(authorizationUrl = url) } }
            }

        fun launched() = mutable.update { it.copy(authorizationUrl = null) }

        fun browserUnavailable() {
            operation?.cancel()
            mutable.update {
                it.copy(
                    busy = false,
                    authorizing = false,
                    authorizationUrl = null,
                    error = "Couldn’t open provider consent. Enable a web browser, then select Connect account to retry.",
                )
            }
        }

        fun close() {
            operation?.cancel()
            operation = null
            mutable.value = McpState()
        }

        private fun perform(
            authorizing: Boolean = false,
            refreshOnly: Boolean = false,
            action: suspend () -> Unit,
        ) {
            if (mutable.value.busy || (!refreshOnly && mutable.value.connections == null)) return
            mutable.update { it.copy(busy = true, authorizing = authorizing, error = null) }
            operation =
                viewModelScope.launch {
                    try {
                        action()
                        mutable.update { it.copy(connections = null) }
                        val connections = repository.list()
                        mutable.update { it.copy(connections = connections) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        mutable.update {
                            it.copy(
                                error =
                                    if (authorizing) {
                                        "Couldn’t connect. Check that Android consent is enabled for this provider and try again."
                                    } else {
                                        "Couldn’t update MCP connections. Check your connection and settings, then refresh."
                                    },
                            )
                        }
                    } finally {
                        if (kotlin.coroutines.coroutineContext[Job]?.isCancelled != true) {
                            mutable.update { it.copy(busy = false, authorizing = false, authorizationUrl = null) }
                        }
                    }
                }
        }
    }
