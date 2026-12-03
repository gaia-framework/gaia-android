package com.gaiaframework.gaia.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.model.ConversationSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val recent: List<ConversationSummary> = emptyList(),
    val unreadCount: Int = 0,
    val connected: Boolean = false,
    val loading: Boolean = true,
)

@HiltViewModel
class HomeViewModel
    @Inject
    constructor(
        private val conversations: ConversationRepository,
        private val notifications: NotificationRepository,
        private val userEvents: UserEventRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(HomeUiState())
        val state = mutableState.asStateFlow()

        init {
            load()
            viewModelScope.launch {
                userEvents.connected.collectLatest { connected ->
                    mutableState.update { it.copy(connected = connected) }
                }
            }
            viewModelScope.launch {
                userEvents.events
                    .filter { it.family == "conversation" || it.family == "notification" }
                    .collect { load() }
            }
        }

        fun refresh() {
            if (mutableState.value.loading) return
            mutableState.update { it.copy(loading = true) }
            load()
        }

        private fun load() {
            viewModelScope.launch {
                val recent = async { runCatching { conversations.conversations() }.getOrDefault(emptyList()) }
                val notices = async { runCatching { notifications.notifications() }.getOrDefault(emptyList()) }
                val recentItems = recent.await().take(3)
                val unreadCount = notices.await().count { !it.read }
                mutableState.update {
                    it.copy(
                        recent = recentItems,
                        unreadCount = unreadCount,
                        loading = false,
                    )
                }
            }
        }
    }
