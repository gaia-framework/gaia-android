package com.gaiaframework.gaia.feature.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.MemoryRepository
import com.gaiaframework.gaia.core.model.MemoryEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal const val SEARCH_LIMIT = 512
internal const val SAVED_MEMORY_LIMIT = 4096

data class MemoryUiState(
    val organizeProjects: List<com.gaiaframework.gaia.core.model.Project> = emptyList(),
    val organizeStatus: String? = null,
    val freshDefault: Boolean? = null,
    val learning: com.gaiaframework.gaia.core.model.MemoryLearningPreference? = null,
    val learned: List<com.gaiaframework.gaia.core.model.LearnedMemory> = emptyList(),
    val learnedCursor: String? = null,
    val learningError: String? = null,
    val learningBusy: Boolean = false,
    val recall: com.gaiaframework.gaia.core.model.ConversationRecallPreference? = null,
    val recallError: String? = null,
    val items: List<MemoryEntry> = emptyList(),
    val query: String = "",
    val appliedQuery: String = "",
    val total: Int = 0,
    val nextCursor: String? = null,
    val editing: MemoryEntry? = null,
    val editText: String = "",
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
) {
    fun scopeLabel(projectId: String?): String =
        if (projectId == null) "Personal" else organizeProjects.firstOrNull { it.id == projectId }?.name ?: "Project"

    val canEditSaved: Boolean get() = !loading && !busy
    val canManageLearning: Boolean get() = !learningBusy && !busy
    val queryTooLong: Boolean get() = query.trim().length > SEARCH_LIMIT
    val editTooLong: Boolean get() = editText.trim().length > SAVED_MEMORY_LIMIT
    val historyOff: Boolean get() = recall?.let { it.available && !it.enabled } == true
    val canOrganize: Boolean get() = !historyOff && learning?.let { it.enabled && it.available } == true
}

sealed interface MemoryAction {
    sealed interface Learning : MemoryAction

    data object OlderLearning : Learning

    data class Organize(
        val projectId: String?,
    ) : Learning

    data object ReviewLearning : Learning

    data class SetRecall(
        val enabled: Boolean,
    ) : Learning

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
    private var loadJob: kotlinx.coroutines.Job? = null
    val state = mutableState.asStateFlow()

    init {
        load(reset = true)
        learningAction(MemoryAction.ReviewLearning, preferencesOnly = true)
    }

    fun onAction(action: MemoryAction) {
        if (state.value.busy) return
        when (action) {
            is MemoryAction.Learning -> learningAction(action)
            is MemoryAction.SetQuery -> mutableState.update { it.copy(query = action.value) }
            MemoryAction.Search,
            MemoryAction.Refresh,
            MemoryAction.LoadMore,
            -> reload(action)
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
        if (!state.value.canManageLearning) return
        mutableState.update { it.copy(learningBusy = true, learningError = null) }
        viewModelScope.launch {
            runCatching {
                if (action is MemoryAction.Organize) {
                    organize(action.projectId)
                    return@runCatching
                }
                refreshPreferences(action)
                if (preferencesOnly || mutableState.value.historyOff) {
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

    private suspend fun refreshRecall(action: MemoryAction) {
        try {
            val recall =
                if (action is MemoryAction.SetRecall) {
                    repository.setRecallPreference(action.enabled)
                } else {
                    repository.recallPreference()
                }
            mutableState.update {
                val updated = it.copy(recall = recall, recallError = null)
                if (updated.historyOff) updated.copy(learned = emptyList(), learnedCursor = null, organizeStatus = null) else updated
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutableState.update { it.copy(recallError = "Could not confirm the conversation history setting.") }
        }
    }

    private suspend fun refreshPreferences(action: MemoryAction) {
        if (action is MemoryAction.SetRecall || action is MemoryAction.ReviewLearning) {
            refreshRecall(action)
        }
        if (action is MemoryAction.ChangeLearned) repository.changeLearned(action.id, action.content, action.pinned, action.state)
        if (action is MemoryAction.ForgetLearned) repository.forgetLearned(action.id)
        val fresh = if (action is MemoryAction.SetChatDefault) repository.setChatDefault(action.fresh) else repository.chatDefault()
        val pref = if (action is MemoryAction.SetLearning) repository.setLearning(action.enabled) else repository.learningPreference()
        if (action is MemoryAction.ReviewLearning || action is MemoryAction.SetLearning) {
            refreshProjectNames()
        }
        mutableState.update { it.copy(freshDefault = fresh, learning = pref) }
    }

    private suspend fun refreshProjectNames() {
        // Existing memories keep their project scope when background learning is off.
        try {
            val rows = listProjects()
            mutableState.update { it.copy(organizeProjects = rows) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutableState.update { it.copy(learningError = "Could not load projects.") }
        }
    }

    private suspend fun refreshLearnedPage(older: Boolean) {
        val page = repository.learnedMemories(if (older) mutableState.value.learnedCursor else null)
        val items = if (older) (mutableState.value.learned + page.memories).distinctBy { it.id } else page.memories
        mutableState.update { it.copy(learned = items, learnedCursor = page.nextCursor, learningBusy = false) }
    }

    private fun edit(action: MemoryAction) {
        mutableState.update { state ->
            when (action) {
                is MemoryAction.Edit -> state.copy(editing = action.memory, editText = action.memory.content, error = null)
                is MemoryAction.SetEditText -> state.copy(editText = action.value, error = null)
                MemoryAction.CloseEdit -> state.copy(editing = null, editText = "", error = null)
                else -> state
            }
        }
    }

    private fun reload(action: MemoryAction) {
        if (action == MemoryAction.LoadMore) return load(reset = false)
        val current = state.value
        val submit = action == MemoryAction.Search || current.error != null
        if (submit && current.queryTooLong) return
        load(reset = true, query = if (submit) current.query.trim() else current.appliedQuery)
    }

    private fun load(
        reset: Boolean,
        query: String = state.value.appliedQuery,
    ) {
        val current = state.value
        if (!reset && (current.nextCursor == null || current.loading)) return
        val cursor = if (reset) null else current.nextCursor
        loadJob?.cancel()
        mutableState.update { it.copy(loading = true, error = null) }
        loadJob =
            viewModelScope.launch {
                val result = runCatching { repository.memories(query.takeIf(String::isNotBlank), cursor) }
                ensureActive()
                result
                    .onSuccess { page ->
                        mutableState.update { previous ->
                            previous.copy(
                                items = if (reset) page.items else (previous.items + page.items).distinctBy(MemoryEntry::id),
                                appliedQuery = query,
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
        if (state.editTooLong) return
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
        if (state.value.learningBusy) return
        mutate {
            repository.clear()
            mutableState.update {
                it.copy(
                    items = emptyList(),
                    total = 0,
                    nextCursor = null,
                    learned = emptyList(),
                    learnedCursor = null,
                    organizeStatus = null,
                )
            }
        }
    }

    private fun mutate(block: suspend () -> Unit) {
        mutableState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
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
