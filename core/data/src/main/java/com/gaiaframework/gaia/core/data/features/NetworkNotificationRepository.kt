package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.notifications.CodeAlert
import com.gaiaframework.gaia.core.model.NotificationChannelPreference
import com.gaiaframework.gaia.core.model.NotificationItem
import com.gaiaframework.gaia.core.model.NotificationPreferences
import com.gaiaframework.gaia.core.network.NotificationApi
import com.gaiaframework.gaia.core.network.dto.EmptyBodyDto
import com.gaiaframework.gaia.core.network.dto.NotificationActionDto
import com.gaiaframework.gaia.core.network.dto.NotificationChannelPreferenceDto
import com.gaiaframework.gaia.core.network.dto.NotificationDto
import com.gaiaframework.gaia.core.network.dto.NotificationPreferencesDto
import com.gaiaframework.gaia.core.network.dto.UpdateNotificationPreferencesDto
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkNotificationRepository
    @Inject
    constructor(
        private val api: NotificationApi,
    ) : NotificationRepository {
        override suspend fun notifications(archived: Boolean): List<NotificationItem> =
            api
                .notifications(archived)
                .notifications
                .map(::mapNotification)
                .filter { it.archived == archived }

        override suspend fun setRead(
            id: String,
            read: Boolean,
        ) = api.notificationAction(id, if (read) "read" else "unread", EmptyBodyDto())

        override suspend fun archive(id: String) = api.notificationAction(id, "archive", EmptyBodyDto())

        override suspend fun delete(id: String) = api.deleteNotification(id)

        override suspend fun markAllRead() {
            api.markAllNotificationsRead(EmptyBodyDto())
        }

        override suspend fun preferences(): NotificationPreferences = mapPreferences(api.notificationPreferences())

        override suspend fun updatePreferences(preferences: NotificationPreferences): NotificationPreferences {
            val categories = preferences.categories.mapValues { (_, value) -> value.toDto() }
            return mapPreferences(api.updateNotificationPreferences(UpdateNotificationPreferencesDto(categories)))
        }

        private fun mapPreferences(value: NotificationPreferencesDto): NotificationPreferences =
            NotificationPreferences(value.categories.mapValues { (_, preference) -> preference.toModel() })

        private fun mapNotification(value: NotificationDto): NotificationItem =
            NotificationItem(
                id = value.id,
                title = value.title,
                preview = value.preview,
                body = value.body,
                read = value.read,
                archived = value.archived,
                priority = value.priority,
                createdAt = value.createdAt,
                href =
                    if (CodeAlert.accepts(value.type)) {
                        CodeAlert.action(value.action?.type, value.action?.href)
                    } else {
                        value.action?.let(::notificationRoute)?.takeUnless { CodeAlert.session(it) != null }
                    },
            )

        private fun notificationRoute(action: NotificationActionDto): String? {
            val targetId = action.targetId?.safeIdentifier()
            return when (action.type) {
                "open_conversation" -> action.chatRoute(targetId)
                "open_activity", "open_insight" -> privateItemPath(action.type, targetId)
                "open_watcher" -> action.watcherRoute(targetId)
                "open_workflow_run" -> targetId?.let { "workflow-executions/$it" }
                "open_settings" -> "settings"
                else -> null
            } ?: action.href?.conversationRoute()
        }

        private fun privateItemPath(
            action: String,
            id: String?,
        ): String {
            val route = if (action == "open_activity") "activity" else "insights"
            return id?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,160}")) }?.let { "$route/$it" } ?: route
        }

        private fun NotificationActionDto.chatRoute(id: String?): String? {
            if (id == null) return null
            val query =
                listOf("runId" to data?.runId, "approvalRequestId" to data?.approvalRequestId)
                    .mapNotNull { (name, value) -> value?.safeIdentifier()?.let { "$name=$it" } }
                    .joinToString("&")
            return "chat/$id${query.takeIf(String::isNotEmpty)?.let { "?$it" }.orEmpty()}"
        }

        private fun NotificationActionDto.watcherRoute(targetId: String?): String {
            val id = targetId ?: href?.substringAfter("/watchers?watcher=", "")?.safeIdentifier()
            return id?.let { "watchers?watcher=$it" } ?: "watchers"
        }

        private fun String.conversationRoute(): String {
            val marker = "/conversations/"
            val route = substringAfter(marker, missingDelimiterValue = "")
            return if (route.isNotEmpty()) "chat/$route" else trimStart('/')
        }

        private fun String.safeIdentifier(): String? = takeIf { it.matches(Regex("[A-Za-z0-9._:-]{1,160}")) }
    }

private fun NotificationChannelPreference.toDto() = NotificationChannelPreferenceDto(toast, push)

private fun NotificationChannelPreferenceDto.toModel() = NotificationChannelPreference(toast, push)
