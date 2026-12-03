package com.gaiaframework.gaia.feature.notifications

import com.gaiaframework.gaia.core.model.NotificationItem
import com.gaiaframework.gaia.core.model.NotificationPreferences

data class NotificationsUiState(
    val items: List<NotificationItem> = emptyList(),
    val archived: Boolean = false,
    val selecting: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val preferences: NotificationPreferences? = null,
    val preferencesOpen: Boolean = false,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
    val feedback: NotificationFeedback? = null,
)

sealed interface NotificationsAction {
    data class ShowArchive(
        val archived: Boolean,
    ) : NotificationsAction

    data object Refresh : NotificationsAction

    data object StartSelection : NotificationsAction

    data class FeedbackShown(
        val id: Long,
    ) : NotificationsAction

    data object MarkAllRead : NotificationsAction

    data class SetRead(
        val id: String,
        val read: Boolean,
    ) : NotificationsAction

    data class ToggleSelected(
        val id: String,
    ) : NotificationsAction

    data object ClearSelection : NotificationsAction

    data object ArchiveSelected : NotificationsAction

    data object DeleteSelected : NotificationsAction

    data object OpenPreferences : NotificationsAction

    data object ClosePreferences : NotificationsAction

    data class TogglePreference(
        val category: String,
        val channel: String,
    ) : NotificationsAction

    data object SavePreferences : NotificationsAction
}

enum class NotificationResult { READ, UNREAD, ALL_READ, ARCHIVED, DELETED, PREFERENCES_SAVED, FAILED }

data class NotificationFeedback(
    val id: Long,
    val result: NotificationResult,
)
