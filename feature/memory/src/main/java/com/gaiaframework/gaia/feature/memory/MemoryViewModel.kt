package com.gaiaframework.gaia.feature.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.MemoryRepository
import com.gaiaframework.gaia.core.model.MemoryEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MemoryUiState(
    val organizeProjects: List<com.gaiaframework.gaia.core.model.Project> = emptyList(),
    val organizeStatus: String? = null,
    val freshDefault: Boolean? = null,
    val learning: com.gaiaframework.gaia.core.model.MemoryLearningPreference? = null,
    val learned: List<com.gaiaframework.gaia.core.model.LearnedMemory> = emptyList(),
    val learnedCursor: String? = null,
    val learningError: String? = null,
    val learningBusy: Boolean = false,
    val items: List<MemoryEntry> = emptyList(),
    val query: String = "",
    val total: Int = 0,
    val nextCursor: String? = null,
    val editing: MemoryEntry? = null,
    val editText: String = "",
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
)

sealed interface MemoryAction {
    sealed interface Learning : MemoryAction

    data object OlderLearning : Learning

    data class Organize(
        val projectId: String?,
    ) : Learning

    data object ReviewLearning : Learning

    data class SetChatDefault(
        val fresh: Boolean,
    ) : Learning

    data class SetLearning(
        val enabled: Boolean,
    ) : Learning

    data class ChangeLearned(
        val id: String,
        val content: String? = null,
        val pinned: Boolean? = null,
        val state: String? = null,
    ) : Learning

    data class ForgetLearned(
        val id: String,
    ) : Learning

    data class SetQuery(
        val value: String,
    ) : MemoryAction

    data object Search : MemoryAction

    data object Refresh : MemoryAction

    data object LoadMore : MemoryAction

    data class Edit(
        val memory: MemoryEntry,
    ) : MemoryAction

    data class SetEditText(
        val value: String,
    ) : MemoryAction

    data object SaveEdit : MemoryAction

    data object CloseEdit : MemoryAction

    data class Delete(
        val id: String,
    ) : MemoryAction

    data object ClearAll : MemoryAction
}

@HiltViewModel
class MemoryViewModel(
    private val repository: MemoryRepository,
    private val listProjects: suspend () -> List<com.gaiaframework.gaia.core.model.Project>,
) : ViewModel() {
    @Inject
    constructor(repository: MemoryRepository, projects: com.gaiaframework.gaia.core.domain.features.ProjectsRepository) :
        this(repository, projects::list)

    private val mutableState = MutableStateFlow(MemoryUiState())
    val state = mutableState.asStateFlow()

    init {
        load(reset = true)
        learningAction(MemoryAction.ReviewLearning, preferencesOnly = true)
    }

    fun onAction(action: MemoryAction) {
        when (action) {
            is MemoryAction.Learning -> learningAction(action)
            is MemoryAction.SetQuery -> mutableState.update { it.copy(query = action.value) }
            MemoryAction.Search,
            MemoryAction.Refresh,
            -> load(reset = true)
            MemoryAction.LoadMore -> load(reset = false)
            is MemoryAction.Edit,
            is MemoryAction.SetEditText,
            MemoryAction.CloseEdit,
            -> edit(action)
            MemoryAction.SaveEdit -> saveEdit()
            is MemoryAction.Delete -> delete(action.id)
            MemoryAction.ClearAll -> clearAll()
        }
    }

    private fun learningAction(
        action: MemoryAction,
        preferencesOnly: Boolean = false,
    ) {
        if (mutableState.value.learningBusy) return
        mutableState.update { it.copy(learningBusy = true, learningError = null) }
        viewModelScope.launch {
            runCatching {
                if (action is MemoryAction.Organize) {
                    organize(action.projectId)
                    return@runCatching
                }
                refreshPreferences(action)
                if (preferencesOnly) {
                    mutableState.update { it.copy(learningBusy = false) }
                } else {
                    refreshLearnedPage(action == MemoryAction.OlderLearning)
                }
            }.onFailure {
                mutableState.update { it.copy(learningBusy = false, learningError = "Could not load or update background memory.") }
            }
        }
    }

    private suspend fun organize(projectId: String?) {
        val scope =
            projectId?.let { id ->
                mutableState.value.organizeProjects
                    .first { it.id == id }
                    .name
            } ?: "Personal"
        val count = repository.organize(projectId)
        val result =
            when (count) {
                0 -> "No pending memories."
                1 -> "1 pending memory prioritized."
                else -> "$count pending memories prioritized."
            }
        mutableState.update { it.copy(learningBusy = false, organizeStatus = "$scope · $result") }
    }

    private suspend fun refreshPreferences(action: MemoryAction) {
        if (action is MemoryAction.ChangeLearned) repository.changeLearned(action.id, action.content, action.pinned, action.state)
        if (action is MemoryAction.ForgetLearned) repository.forgetLearned(action.id)
        val fresh = if (action is MemoryAction.SetChatDefault) repository.setChatDefault(action.fresh) else repository.chatDefault()
        val pref = if (action is MemoryAction.SetLearning) repository.setLearning(action.enabled) else repository.learningPreference()
        if (pref.enabled && pref.available) {
            runCatching { listProjects() }
                .onSuccess { rows -> mutableState.update { it.copy(organizeProjects = rows) } }
                .onFailure { mutableState.update { it.copy(organizeProjects = emptyList(), learningError = "Could not load projects.") } }
        }
        mutableState.update { it.copy(freshDefault = fresh, learning = pref) }
    }

    private suspend fun refreshLearnedPage(older: Boolean) {
        val page = repository.learnedMemories(if (older) mutableState.value.learnedCursor else null)
        val items = if (older) (mutableState.value.learned + page.memories).distinctBy { it.id } else page.memories
        mutableState.update { it.copy(learned = items, learnedCursor = page.nextCursor, learningBusy = false) }
    }

    private fun edit(action: MemoryAction) {
        mutableState.update { state ->
            when (action) {
                is MemoryAction.Edit -> state.copy(editing = action.memory, editText = action.memory.content)
                is MemoryAction.SetEditText -> state.copy(editText = action.value)
                MemoryAction.CloseEdit -> state.copy(editing = null, editText = "")
                else -> state
            }
        }
    }

    private fun load(reset: Boolean) {
        val state = mutableState.value
        if (!reset && (state.nextCursor == null || state.loading)) return
        viewModelScope.launch {
            mutableState.update { it.copy(loading = true, error = null) }
            val cursor = if (reset) null else state.nextCursor
            runCatching { repository.memories(state.query.takeIf(String::isNotBlank), cursor) }
                .onSuccess { page ->
                    mutableState.update { current ->
                        current.copy(
                            items = if (reset) page.items else (current.items + page.items).distinctBy(MemoryEntry::id),
                            total = page.total,
                            nextCursor = page.nextCursor,
                            loading = false,
                        )
                    }
                }.onFailure(::showError)
        }
    }

    private fun saveEdit() {
        val state = mutableState.value
        val memory = state.editing ?: return
        if (state.editText.isBlank()) {
            mutableState.update { it.copy(error = "Memory content cannot be blank.") }
            return
        }
        mutate { repository.update(memory.id, state.editText.trim()) }
    }

    private fun delete(id: String) {
        mutate { repository.delete(id) }
    }

    private fun clearAll() {
        mutate { repository.clear() }
    }

    private fun mutate(block: suspend () -> Unit) {
        viewModelScope.launch {
            mutableState.update { it.copy(busy = true, error = null) }
            runCatching { block() }
                .onSuccess {
                    mutableState.update { it.copy(editing = null, editText = "", busy = false) }
                    load(reset = true)
                }.onFailure(::showError)
        }
    }

    private fun showError(error: Throwable) {
        mutableState.update {
            it.copy(loading = false, busy = false, error = error.message ?: "Memory is temporarily unavailable.")
        }
    }
}
