package com.gaiaframework.gaia.feature.assistants

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.TeamPresetChange
import com.gaiaframework.gaia.core.domain.chat.TeamPresetState
import com.gaiaframework.gaia.core.domain.chat.TeamPresets
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.ImageCatalogRepository
import com.gaiaframework.gaia.core.domain.features.UnavailableImageCatalog
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.NewAssistant
import com.gaiaframework.gaia.core.model.TeamChoice
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AssistantDraft(
    val name: String = "",
    val description: String = "",
    val model: String = "openai/gpt-5.4",
    val instructions: String = "",
    val tools: String = "",
    val delegationEnabled: Boolean = false,
    val agentTeam: TeamChoice? = null,
) {
    fun toolIds(): List<String> =
        tools
            .split(',')
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
}

data class AssistantsUiState(
    val items: List<Assistant> = emptyList(),
    val selected: Assistant? = null,
    val draft: AssistantDraft? = null,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
    val chatAssistantId: String? = null,
    val catalog: ImageCatalog = ImageCatalog(),
    val catalogLoading: Boolean = false,
    val teams: TeamPresetState = TeamPresetState(),
    val query: String = "",
) {
    val filteredItems: List<Assistant>
        get() {
            val term = query.trim()
            return items.filter { assistant ->
                assistant.name.contains(term, ignoreCase = true) ||
                    assistant.description.orEmpty().contains(term, ignoreCase = true) ||
                    assistant.model.orEmpty().contains(term, ignoreCase = true)
            }
        }
}

sealed interface AssistantsAction {
    data class ChangeTeam(
        val change: TeamPresetChange,
    ) : AssistantsAction

    data object Refresh : AssistantsAction

    data class Search(
        val query: String,
    ) : AssistantsAction

    data object RetryCatalog : AssistantsAction

    data class Select(
        val id: String,
    ) : AssistantsAction

    data object New : AssistantsAction

    data object CloseDetail : AssistantsAction

    data class UpdateDraft(
        val draft: AssistantDraft,
    ) : AssistantsAction

    data object Save : AssistantsAction

    data class Delete(
        val id: String,
    ) : AssistantsAction

    data class StartChat(
        val id: String,
    ) : AssistantsAction

    data object ConsumeChatLaunch : AssistantsAction

    data class SetDelegation(
        val enabled: Boolean,
        val team: TeamChoice? = null,
    ) : AssistantsAction
}

@HiltViewModel
class AssistantsViewModel
    @Inject
    constructor(
        private val repository: AssistantRepository,
        private val catalogs: ImageCatalogRepository = UnavailableImageCatalog,
        private val teams: AgentTeamRepository? = null,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(AssistantsUiState())
        private val presets =
            TeamPresets(teams) { snapshot ->
                mutableState.update { it.copy(teams = snapshot) }
            }
        private var delegationPending = false
        private var policyRevision = 0L
        private val acknowledgedPolicies = mutableMapOf<String, Pair<Assistant, Long>>()
        private var detailGeneration = 0L
        private var listGeneration = 0L
        val state = mutableState.asStateFlow()

        init {
            refresh()
        }

        @Suppress("CyclomaticComplexMethod") // Exhaustive routing keeps each action on its existing scoped handler.
        fun onAction(action: AssistantsAction) {
            when (action) {
                AssistantsAction.Refresh -> refresh()
                is AssistantsAction.ChangeTeam -> presets.request(viewModelScope, action.change)
                is AssistantsAction.Search -> mutableState.update { it.copy(query = action.query) }
                AssistantsAction.RetryCatalog -> loadCatalog()
                is AssistantsAction.Select -> select(action.id)
                AssistantsAction.New -> {
                    updateEditor(action)
                    loadCatalog()
                }
                AssistantsAction.CloseDetail,
                is AssistantsAction.UpdateDraft,
                -> updateEditor(action)
                AssistantsAction.Save -> save()
                is AssistantsAction.Delete -> delete(action.id)
                is AssistantsAction.StartChat -> startChat(action.id)
                AssistantsAction.ConsumeChatLaunch -> mutableState.update { it.copy(chatAssistantId = null) }
                is AssistantsAction.SetDelegation -> updateDelegation(action)
            }
        }

        private fun startChat(id: String) {
            mutableState.update {
                if (delegationPending || it.busy || it.loading) it else it.copy(chatAssistantId = id)
            }
        }

        private fun updateEditor(action: AssistantsAction) {
            if (action == AssistantsAction.New || action == AssistantsAction.CloseDetail) detailGeneration += 1
            mutableState.update { state ->
                when (action) {
                    AssistantsAction.New -> state.copy(draft = AssistantDraft(), selected = null, loading = false)
                    AssistantsAction.CloseDetail -> state.copy(draft = null, selected = null, loading = false)
                    is AssistantsAction.UpdateDraft -> state.copy(draft = action.draft)
                    else -> state
                }
            }
        }

        private fun loadCatalog() {
            if (mutableState.value.catalogLoading) return
            mutableState.update { it.copy(catalogLoading = true) }
            viewModelScope.launch {
                val catalog =
                    runCatching { catalogs.discover() }.getOrElse {
                        if (it is CancellationException) throw it
                        ImageCatalog(discoveryFailed = true)
                    }
                mutableState.update { it.copy(catalog = catalog, catalogLoading = false) }
            }
        }

        private fun refresh() {
            presets.request(viewModelScope)
            val owner = ++listGeneration
            viewModelScope.launch {
                if (owner != listGeneration) return@launch
                mutableState.update { it.copy(loading = true, error = null) }
                val revision = policyRevision
                runCatching { repository.assistants() }
                    .onSuccess { items ->
                        if (owner == listGeneration) {
                            mutableState.update {
                                it.copy(items = items.map { item -> reconcilePolicy(item, revision) }, loading = false)
                            }
                        }
                    }.onFailure { if (owner == listGeneration) showError(it) }
            }
        }

        private fun select(id: String) {
            val owner = ++detailGeneration
            viewModelScope.launch {
                if (owner != detailGeneration) return@launch
                mutableState.update { it.copy(loading = true, error = null) }
                val revision = policyRevision
                runCatching { repository.assistant(id) }
                    .onSuccess { selected ->
                        if (owner == detailGeneration) {
                            mutableState.update {
                                it.copy(selected = reconcilePolicy(selected, revision), draft = null, loading = false)
                            }
                        }
                    }.onFailure { if (owner == detailGeneration) showError(it) }
            }
        }

        private fun save() {
            if (state.value.busy) return
            val draft = mutableState.value.draft ?: return
            if (!state.value.teams.permits(draft.agentTeam)) {
                mutableState.update { it.copy(error = "Choose an available team or change agent delegation.") }
                return
            }
            if (draft.name.isBlank() || draft.model.isBlank() || draft.instructions.isBlank()) {
                mutableState.update { it.copy(error = "Name, model, and instructions are required.") }
                return
            }
            listGeneration++
            mutableState.update { it.copy(busy = true, loading = false, error = null) }
            viewModelScope.launch {
                runCatching {
                    repository.create(
                        NewAssistant(
                            name = draft.name.trim(),
                            description = draft.description.trim(),
                            model = draft.model.trim(),
                            instructions = draft.instructions.trim(),
                            tools = draft.toolIds(),
                            delegationEnabled = draft.delegationEnabled,
                            agentTeam = draft.agentTeam,
                        ),
                    )
                }.onSuccess { assistant ->
                    detailGeneration += 1
                    mutableState.update {
                        it.copy(
                            items =
                                it.items.filterNot { item ->
                                    item.id == assistant.id
                                } + assistant,
                            draft = null,
                            selected = assistant,
                            busy = false,
                        )
                    }
                    refresh()
                }.onFailure(::showError)
            }
        }

        private fun canSaveDelegation(team: TeamChoice?) = !state.value.busy && !delegationPending && state.value.teams.permits(team)

        private fun updateDelegation(action: AssistantsAction.SetDelegation) {
            val selected = mutableState.value.selected ?: return
            if (!canSaveDelegation(action.team)) return
            delegationPending = true
            policyRevision += 1
            mutableState.update { it.copy(busy = true, error = null) }
            viewModelScope.launch {
                try {
                    runCatching {
                        val updated =
                            if (action.team != null && action.enabled) {
                                repository.updateTeam(selected.id, action.team)
                            } else {
                                repository.updateDelegation(selected.id, action.enabled)
                            }
                        updated.also {
                            check(it.id == selected.id) { "Assistant policy identity changed." }
                        }
                    }.onSuccess { assistant ->
                        policyRevision += 1
                        acknowledgedPolicies[assistant.id] = assistant to policyRevision
                        mutableState.update {
                            it.copy(
                                selected = if (it.selected?.id == assistant.id) assistant else it.selected,
                                busy = false,
                                items = it.items.map { item -> if (item.id == assistant.id) assistant else item },
                            )
                        }
                    }.onFailure(::showError)
                } finally {
                    delegationPending = false
                    mutableState.update { it.copy(busy = false) }
                }
            }
        }

        private fun delete(id: String) {
            if (state.value.busy) return
            listGeneration++
            mutableState.update { it.copy(busy = true, loading = false, error = null) }
            viewModelScope.launch {
                runCatching { repository.delete(id) }
                    .onSuccess {
                        detailGeneration += 1
                        mutableState.update {
                            it.copy(items = it.items.filterNot { item -> item.id == id }, selected = null, draft = null, busy = false)
                        }
                        refresh()
                    }.onFailure(::showError)
            }
        }

        private fun showError(error: Throwable) {
            mutableState.update {
                it.copy(loading = false, busy = delegationPending, error = error.message ?: "Assistants are temporarily unavailable.")
            }
        }

        private fun reconcilePolicy(
            assistant: Assistant,
            observedRevision: Long,
        ): Assistant {
            val acknowledged = acknowledgedPolicies[assistant.id]?.takeIf { it.second > observedRevision }
            val policy = acknowledged?.first ?: return assistant
            return assistant.copy(delegationEnabled = policy.delegationEnabled, agentTeam = policy.agentTeam)
        }
    }
