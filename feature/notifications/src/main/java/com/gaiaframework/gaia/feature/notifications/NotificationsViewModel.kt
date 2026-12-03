package com.gaiaframework.gaia.feature.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.gaiaframework.gaia.core.model.NotificationChannelPreference
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class NotificationsViewModel
    @Inject
    constructor(
        private val repository: NotificationRepository,
        userEvents: UserEventRepository,
        private val pushRegistration: PushRegistrationCoordinator,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(NotificationsUiState())
        val state = mutableState.asStateFlow()
        private var loadJob: Job? = null
        private var loadGeneration = 0L
        private var feedbackId = 0L
        private var refreshPending = false

        init {
            load(false)
            viewModelScope.launch {
                userEvents.events.filter { it.family == "notification" }.collect {
                    if (mutableState.value.busy) refreshPending = true else load(mutableState.value.archived)
                }
            }
        }

        fun onAction(action: NotificationsAction) {
            if (action is NotificationsAction.FeedbackShown) {
                mutableState.update { if (it.feedback?.id == action.id) it.copy(feedback = null) else it }
                return
            }
            if (mutableState.value.busy) return
            when (action) {
                is NotificationsAction.ShowArchive -> load(action.archived)
                NotificationsAction.Refresh,
                NotificationsAction.MarkAllRead,
                is NotificationsAction.SetRead,
                -> handleReadAndRefresh(action)
                NotificationsAction.StartSelection,
                is NotificationsAction.ToggleSelected,
                NotificationsAction.ClearSelection,
                NotificationsAction.ArchiveSelected,
                NotificationsAction.DeleteSelected,
                -> handleSelection(action)
                else -> handlePreferences(action)
            }
        }

        private fun handleReadAndRefresh(action: NotificationsAction) {
            when (action) {
                NotificationsAction.Refresh -> if (!mutableState.value.loading) load(mutableState.value.archived)
                NotificationsAction.MarkAllRead -> markAllRead()
                is NotificationsAction.SetRead -> setRead(action)
                else -> error("Unexpected notification read action")
            }
        }

        private fun markAllRead() =
            mutate(NotificationResult.ALL_READ) {
                repository.markAllRead()
                mutableState.update { it.copy(items = it.items.map { item -> item.copy(read = true) }) }
            }

        private fun setRead(action: NotificationsAction.SetRead) {
            if (mutableState.value.items.none { it.id == action.id && it.read != action.read }) return
            mutate(if (action.read) NotificationResult.READ else NotificationResult.UNREAD) {
                repository.setRead(action.id, action.read)
                mutableState.update { state ->
                    state.copy(items = state.items.map { if (it.id == action.id) it.copy(read = action.read) else it })
                }
            }
        }

        private fun handleSelection(action: NotificationsAction) {
            when (action) {
                NotificationsAction.StartSelection -> mutableState.update { it.copy(selecting = true) }
                is NotificationsAction.ToggleSelected ->
                    mutableState.update {
                        if (it.items.none { item -> item.id == action.id }) {
                            it
                        } else {
                            val ids = if (action.id in it.selectedIds) it.selectedIds - action.id else it.selectedIds + action.id
                            it.copy(selecting = true, selectedIds = ids)
                        }
                    }
                NotificationsAction.ClearSelection -> mutableState.update { it.copy(selecting = false, selectedIds = emptySet()) }
                NotificationsAction.ArchiveSelected -> mutateSelected(NotificationResult.ARCHIVED, repository::archive)
                NotificationsAction.DeleteSelected -> mutateSelected(NotificationResult.DELETED, repository::delete)
                else -> error("Unexpected notification selection action")
            }
        }

        private fun load(archived: Boolean) {
            val generation = ++loadGeneration
            loadJob?.cancel()
            mutableState.update {
                if (it.archived == archived) {
                    it.copy(loading = true, error = null)
                } else {
                    it.copy(
                        items = emptyList(),
                        archived = archived,
                        selecting = false,
                        selectedIds = emptySet(),
                        loading = true,
                        error = null,
                    )
                }
            }
            loadJob =
                viewModelScope.launch {
                    runCatching { repository.notifications(archived) }
                        .onSuccess { items ->
                            if (generation == loadGeneration) {
                                val validIds = items.map { it.id }.toSet()
                                mutableState.update {
                                    it.copy(items = items, selectedIds = it.selectedIds.intersect(validIds), loading = false)
                                }
                            }
                        }.onFailure { error ->
                            if (error is CancellationException) throw error
                            if (generation == loadGeneration) {
                                mutableState.update {
                                    it.copy(loading = false, error = "Unable to refresh notifications. Please try again.")
                                }
                            }
                        }
                }
        }

        private fun beginMutation(): Boolean {
            if (mutableState.value.busy || mutableState.value.loading) return false
            // Claim the operation before launching, so consecutive taps cannot enqueue duplicates.
            mutableState.update { it.copy(busy = true) }
            return true
        }

        private fun mutate(
            result: NotificationResult,
            block: suspend () -> Unit,
        ) {
            if (!beginMutation()) return
            viewModelScope.launch {
                runCatching { block() }
                    .onSuccess { publishFeedback(result) }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        publishFeedback(NotificationResult.FAILED)
                    }
                // Reconcile even after a partial bulk failure; never silently retry a write.
                finishBusy(refresh = true)
            }
        }

        private fun finishBusy(refresh: Boolean = false) {
            mutableState.update { it.copy(busy = false) }
            if (refresh || refreshPending) {
                refreshPending = false
                load(mutableState.value.archived)
            }
        }

        private fun mutateSelected(
            result: NotificationResult,
            block: suspend (String) -> Unit,
        ) {
            val ids = mutableState.value.selectedIds
            if (ids.isEmpty()) return
            mutate(result) {
                ids.forEach { id ->
                    block(id)
                    mutableState.update { it.copy(items = it.items.filterNot { item -> item.id == id }, selectedIds = it.selectedIds - id) }
                }
                mutableState.update { it.copy(selecting = false) }
            }
        }

        private fun publishFeedback(result: NotificationResult) {
            val feedback = NotificationFeedback(++feedbackId, result)
            mutableState.update { it.copy(feedback = feedback) }
        }

        private fun handlePreferences(action: NotificationsAction) {
            when (action) {
                NotificationsAction.OpenPreferences -> openPreferences()
                NotificationsAction.ClosePreferences -> mutableState.update { it.copy(preferencesOpen = false) }
                is NotificationsAction.TogglePreference -> togglePreference(action)
                NotificationsAction.SavePreferences -> savePreferences()
                else -> error("Unexpected notification preferences action")
            }
        }

        private fun openPreferences() {
            if (!beginMutation()) return
            viewModelScope.launch {
                runCatching { repository.preferences() }
                    .onSuccess { preferences ->
                        mutableState.update { it.copy(preferences = preferences, preferencesOpen = true) }
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        publishFeedback(NotificationResult.FAILED)
                    }
                finishBusy()
            }
        }

        private fun togglePreference(action: NotificationsAction.TogglePreference) {
            mutableState.update { state ->
                val preferences = state.preferences ?: return@update state
                val current = preferences.categories[action.category] ?: NotificationChannelPreference(false, false)
                val updated =
                    when (action.channel) {
                        "toast" -> current.copy(toast = !current.toast)
                        "push" -> current.copy(push = !current.push)
                        else -> current
                    }
                state.copy(preferences = preferences.copy(categories = preferences.categories + (action.category to updated)))
            }
        }

        private fun savePreferences() {
            val preferences = mutableState.value.preferences ?: return
            if (!beginMutation()) return
            viewModelScope.launch {
                runCatching { repository.updatePreferences(preferences) }
                    .onSuccess { saved ->
                        mutableState.update { it.copy(preferences = saved, preferencesOpen = false) }
                        publishFeedback(NotificationResult.PREFERENCES_SAVED)
                        runCatching { pushRegistration.sync() }.onFailure { if (it is CancellationException) throw it }
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        publishFeedback(NotificationResult.FAILED)
                    }
                finishBusy()
            }
        }
    }
