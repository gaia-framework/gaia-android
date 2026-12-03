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
    data class SetQuery(val value: String) : MemoryAction
    data object Search : MemoryAction
    data object Refresh : MemoryAction
    data object LoadMore : MemoryAction
    data class Edit(val memory: MemoryEntry) : MemoryAction
    data class SetEditText(val value: String) : MemoryAction
    data object SaveEdit : MemoryAction
    data object CloseEdit : MemoryAction
    data class Delete(val id: String) : MemoryAction
    data object ClearAll : MemoryAction
}

@HiltViewModel
class MemoryViewModel @Inject constructor(
    private val repository: MemoryRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow(MemoryUiState())
    val state = mutableState.asStateFlow()

    init {
        load(reset = true)
    }

    fun onAction(action: MemoryAction) {
        when (action) {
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
