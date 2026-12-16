package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class MediaResolutionDto(
    val width: Int,
    val height: Int,
)

@Serializable
data class MediaDto(
    val id: String,
    val type: String,
    val mimeType: String,
    val fileName: String,
    val signedUrl: String,
    val signedUrlExpiresAt: String,
    val duration: Double? = null,
    val resolution: MediaResolutionDto? = null,
    val fileSize: Long,
    val origin: String,
    val listedAt: String? = null,
    val status: String,
    val createdAt: String,
    val updatedAt: String,
    val prompt: String? = null,
    val generationModel: String? = null,
    val metadata: JsonElement? = null,
)

@Serializable
data class MediaListDto(
    val items: List<MediaDto> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
data class NotificationActionDataDto(
    val runId: String? = null,
    val approvalRequestId: String? = null,
)

@Serializable
data class NotificationActionDto(
    val type: String,
    val targetId: String? = null,
    val href: String? = null,
    val label: String? = null,
    val data: NotificationActionDataDto? = null,
)

@Serializable
data class NotificationDto(
    val id: String,
    val type: String,
    val title: String,
    val preview: String,
    val body: String? = null,
    val read: Boolean,
    val archived: Boolean,
    val priority: String,
    val action: NotificationActionDto? = null,
    val createdAt: String,
)

@Serializable
data class NotificationListDto(
    val notifications: List<NotificationDto> = emptyList(),
    val unreadCount: Int = 0,
)

@Serializable
data class NotificationChannelPreferenceDto(
    val toast: Boolean,
    val push: Boolean,
)

@Serializable
data class NotificationPreferencesDto(
    val categories: Map<String, NotificationChannelPreferenceDto> = emptyMap(),
)

@Serializable
data class UpdateNotificationPreferencesDto(
    val categories: Map<String, NotificationChannelPreferenceDto>,
)

@Serializable
data class NotificationMutationDto(
    val updatedCount: Int? = null,
    val unreadCount: Int? = null,
)

@Serializable
class EmptyBodyDto

@Serializable
data class RegisterPushEndpointDto(
    val provider: String,
    val deviceType: String,
    val deviceId: String,
    val address: String,
    val subscription: Map<String, String>,
    val metadata: Map<String, String> = emptyMap(),
)

@Serializable
data class UnregisterPushEndpointDto(
    val provider: String,
    val deviceId: String,
)

@Serializable
data class PushEndpointDto(
    val id: String? = null,
    val provider: String? = null,
    val deviceType: String? = null,
    val deviceId: String? = null,
    val status: String? = null,
)
