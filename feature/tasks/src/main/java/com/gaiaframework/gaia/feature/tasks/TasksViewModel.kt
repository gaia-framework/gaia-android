package com.gaiaframework.gaia.feature.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.features.ScheduledTaskRepository
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.ScheduledTask
import com.gaiaframework.gaia.core.model.ScheduledTaskDraft
import com.gaiaframework.gaia.core.model.ScheduledTaskExecution
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class TaskFilter(
    val label: String,
) {
    UPCOMING("Upcoming"),
    PAUSED("Paused"),
    HISTORY("History"),
    ALL("All"),
    ;

    fun matches(status: String): Boolean =
        when (this) {
            UPCOMING -> status == "active"
            PAUSED -> status == "paused"
            HISTORY -> status in setOf("completed", "cancelled", "failed")
            ALL -> true
        }
}

data class TasksUiState(
    val tasks: List<ScheduledTask> = emptyList(),
    val conversations: List<ConversationSummary> = emptyList(),
    val filter: TaskFilter = TaskFilter.UPCOMING,
    val search: String = "",
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
    val loadError: String? = null,
    val original: ScheduledTask? = null,
    val draft: ScheduledTaskDraft? = null,
    val selected: ScheduledTask? = null,
    val executions: List<ScheduledTaskExecution> = emptyList(),
    val historyLoading: Boolean = false,
    val historyError: String? = null,
) {
    val visible: List<ScheduledTask> get() = tasks.filter { filter.matches(it.status) && it.text.contains(search, true) }
}

enum class TaskOperation { PAUSE, RESUME, CANCEL, DELETE }

sealed interface TasksAction {
    data object Refresh : TasksAction

    data object Save : TasksAction

    data object Close : TasksAction

    data class Filter(
        val value: TaskFilter,
    ) : TasksAction

    data class Search(
        val value: String,
    ) : TasksAction

    data class Edit(
        val task: ScheduledTask? = null,
    ) : TasksAction

    data class Draft(
        val value: ScheduledTaskDraft,
    ) : TasksAction

    data class Details(
        val task: ScheduledTask,
    ) : TasksAction

    data class Operate(
        val task: ScheduledTask,
        val operation: TaskOperation,
    ) : TasksAction
}

@HiltViewModel
class TasksViewModel
    @Inject
    constructor(
        private val repository: ScheduledTaskRepository,
        private val conversations: ConversationRepository,
    ) : ViewModel() {
        private val mutable = MutableStateFlow(TasksUiState())
        val state = mutable.asStateFlow()
        private var refreshJob: Job? = null
        private var historyJob: Job? = null
        private var conversationsJob: Job? = null

        fun onAction(action: TasksAction) {
            when (action) {
                TasksAction.Refresh -> refresh()
                TasksAction.Save -> save()
                TasksAction.Close -> close()
                else -> editAction(action)
            }
        }

        private fun editAction(action: TasksAction) {
            when (action) {
                is TasksAction.Filter -> filter(action.value)
                is TasksAction.Search -> search(action.value)
                is TasksAction.Edit -> edit(action.task)
                is TasksAction.Draft -> draft(action.value)
                is TasksAction.Details -> details(action.task)
                is TasksAction.Operate -> operate(action.task, action.operation)
                else -> Unit
            }
        }

        fun refresh() {
            if (state.value.busy || refreshJob?.isActive == true) return
            refreshJob =
                viewModelScope.launch {
                    try {
                        val tasks = repository.tasks()
                        mutable.update {
                            it.copy(
                                tasks = tasks,
                                selected = tasks.firstOrNull { task -> task.id == it.selected?.id },
                                loading = false,
                                loadError = null,
                            )
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        mutable.update { it.copy(loading = false, loadError = "Couldn't load tasks. Try refreshing.") }
                    }
                }
        }

        fun filter(value: TaskFilter) {
            mutable.update { it.copy(filter = value) }
        }

        fun search(value: String) {
            mutable.update { it.copy(search = value) }
        }

        fun draft(value: ScheduledTaskDraft) {
            if (!state.value.busy) mutable.update { it.copy(draft = value) }
        }

        fun edit(task: ScheduledTask? = null) {
            if (state.value.busy) return

            conversationsJob?.cancel()
            mutable.update {
                it.copy(
                    original = task,
                    draft = task?.let(ScheduledTaskDraft::from) ?: ScheduledTaskDraft(),
                    selected = null,
                    error = null,
                )
            }
            conversationsJob =
                viewModelScope.launch {
                    try {
                        val items = conversations.conversations()
                        mutable.update { it.copy(conversations = items) }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        mutable.update { it.copy(error = "Couldn't load conversations. You can still use a new task conversation.") }
                    }
                }
        }

        fun close() {
            if (state.value.busy) return
            historyJob?.cancel()
            conversationsJob?.cancel()
            mutable.update { it.copy(draft = null, original = null, selected = null, error = null) }
        }

        fun save() {
            val draft = state.value.draft ?: return
            val original = state.value.original
            mutate {
                val saved = repository.save(original, draft)
                mutable.update { it.withTask(saved).copy(draft = null, original = null) }
            }
        }

        fun operate(
            task: ScheduledTask,
            operation: TaskOperation,
        ) = mutate {
            val updated =
                when (operation) {
                    TaskOperation.PAUSE -> {
                        repository.pause(task.id)
                        task.copy(status = "paused")
                    }
                    TaskOperation.RESUME -> repository.resume(task.id)
                    TaskOperation.CANCEL -> {
                        repository.cancel(task.id)
                        task.copy(status = "cancelled")
                    }
                    TaskOperation.DELETE -> {
                        repository.delete(task.id)
                        null
                    }
                }
            mutable.update {
                val changed = updated?.let(it::withTask) ?: it.copy(tasks = it.tasks.filterNot { item -> item.id == task.id })
                changed.copy(selected = null)
            }
        }

        private fun mutate(block: suspend () -> Unit) {
            if (state.value.busy) return
            refreshJob?.cancel()
            mutable.update { it.copy(busy = true, error = null) }
            viewModelScope.launch {
                var succeeded = false
                try {
                    block()
                    succeeded = true
                } catch (error: CancellationException) {
                    throw error
                } catch (error: IllegalArgumentException) {
                    mutable.update { it.copy(error = error.message) }
                } catch (error: IllegalStateException) {
                    mutable.update { it.copy(error = error.message) }
                } catch (_: Exception) {
                    mutable.update { it.copy(error = "Couldn't save the change. Refresh Tasks before trying again.") }
                } finally {
                    mutable.update { it.copy(busy = false) }
                }
                if (succeeded) refresh()
            }
        }

        override fun onCleared() {
            mutable.value = TasksUiState()
        }

        fun details(task: ScheduledTask) {
            historyJob?.cancel()
            mutable.update {
                it.copy(
                    selected = task,
                    executions = if (it.selected?.id == task.id) it.executions else emptyList(),
                    historyLoading = true,
                    historyError = null,
                )
            }
            historyJob =
                viewModelScope.launch {
                    try {
                        val history = repository.executions(task.id)
                        mutable.update { it.copy(executions = history, historyLoading = false) }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        mutable.update { it.copy(historyLoading = false, historyError = "Couldn't load history. Try refreshing.") }
                    }
                }
        }
    }

private fun TasksUiState.withTask(task: ScheduledTask): TasksUiState =
    copy(tasks = if (tasks.any { it.id == task.id }) tasks.map { if (it.id == task.id) task else it } else tasks + task)
