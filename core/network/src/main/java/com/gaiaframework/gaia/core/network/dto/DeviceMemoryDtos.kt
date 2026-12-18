package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class DeviceHealthDto(
    val status: String? = null,
    val lastSeenAt: String? = null,
    val lastHeartbeatAt: String? = null,
    val activeConnectionCount: Int = 0,
    val reconnectCount: Int = 0,
    val lastIssue: String? = null,
)

@Serializable
data class ConnectedDeviceDto(
    val id: String,
    val label: String? = null,
    val deviceName: String? = null,
    val name: String? = null,
    val displayName: String? = null,
    val hostname: String? = null,
    val status: String? = null,
    val connectionStatus: String? = null,
    val health: DeviceHealthDto? = null,
    val healthSummary: DeviceHealthDto? = null,
    val healthStatus: String? = null,
    val supportedActions: List<String> = emptyList(),
    val capabilities: List<String> = emptyList(),
    val lastSeenAt: String? = null,
    val updatedAt: String? = null,
    val platform: String? = null,
    val runtimeKind: String? = null,
    val transport: String? = null,
    val trusted: Boolean = false,
    val revokedAt: String? = null,
    val clientVersion: String? = null,
    val workingDirectory: String? = null,
    val supportedEvents: List<String> = emptyList(),
    val eventDescriptors: List<DeviceEventDescriptorDto> = emptyList(),
    val actionDescriptors: List<DeviceActionDescriptorDto> = emptyList(),
    val actionAvailability: List<DeviceActionAvailabilityDto> = emptyList(),
    val realtimeMediaSources: List<CameraSourceDto> = emptyList(),
    val latestConnection: DeviceCapabilitySnapshotDto? = null,
    val systemInfo: DeviceCapabilitySnapshotDto? = null,
)

@Serializable
data class DeviceEventDescriptorDto(
    val event: String,
    val label: String? = null,
)

@Serializable
data class ConnectedDeviceListDto(
    val devices: List<ConnectedDeviceDto> = emptyList(),
)

@Serializable
data class DeviceEnrollmentDto(
    val id: String,
    val label: String? = null,
    val deviceName: String? = null,
    val name: String? = null,
    val status: String,
    val runtimeKind: String? = null,
    val expiresAt: String? = null,
    val createdAt: String? = null,
)

@Serializable
data class DeviceEnrollmentListDto(
    val enrollments: List<DeviceEnrollmentDto> = emptyList(),
)

@Serializable
data class DeviceEnrollmentEnvelopeDto(
    val enrollment: DeviceEnrollmentDto,
)

@Serializable
data class DeviceConnectionDto(
    val id: String,
    val deviceId: String,
    val status: String,
    val runtimeKind: String? = null,
    val label: String? = null,
    val connectedAt: String? = null,
    val lastHeartbeatAt: String? = null,
    val workingDirectory: String? = null,
    val allowedRoots: List<String> = emptyList(),
)

@Serializable
data class DeviceConnectionListDto(
    val connections: List<DeviceConnectionDto> = emptyList(),
)

@Serializable
data class DeviceAuditDto(
    val id: String,
    val action: String,
    val status: String,
    val permissionCategory: String? = null,
    val target: String? = null,
    val requestedAt: String? = null,
    val completedAt: String? = null,
    val errorMessage: String? = null,
    val error: String? = null,
)

@Serializable
data class DeviceAuditListDto(
    val audit: List<DeviceAuditDto> = emptyList(),
)

@Serializable
data class DeviceEventDto(
    val id: String,
    val deviceId: String,
    val eventType: String,
    val severity: String? = null,
    val payload: JsonElement? = null,
    val occurredAt: String? = null,
    val receivedAt: String? = null,
)

@Serializable
data class DeviceEventListDto(
    val events: List<DeviceEventDto> = emptyList(),
)

@Serializable
data class DeviceCommandDto(
    val id: String,
    val deviceId: String,
    val label: String? = null,
    val kind: String? = null,
    val action: String,
    val status: String,
    val runtimeKind: String? = null,
    val attemptCount: Int = 0,
    val createdAt: String? = null,
    val requestedAt: String? = null,
    val completedAt: String? = null,
    val errorSummary: String? = null,
    val error: String? = null,
)

@Serializable
data class DeviceCommandListDto(
    val commands: List<DeviceCommandDto> = emptyList(),
)

@Serializable
data class DeviceRuleConditionDto(
    val operator: String,
    val path: String? = null,
    val value: JsonElement? = null,
    val timezone: String? = null,
    val start: String? = null,
    val end: String? = null,
    @Transient val original: JsonObject? = null,
)

@Serializable
data class DeviceRuleEffectDto(
    val id: String? = null,
    val type: String,
    val enabled: Boolean = true,
    val required: Boolean = true,
    val delaySeconds: Int? = null,
    val label: String? = null,
    val delivery: String? = null,
    val title: String? = null,
    val message: String? = null,
    val instructions: String? = null,
    val notify: Boolean? = null,
    val notifyOnCompletion: Boolean? = null,
    val includeEventMedia: Boolean? = null,
    val target: DeviceRuleEffectTargetDto? = null,
    val action: String? = null,
    val payload: JsonElement? = null,
    val requiredPermission: String? = null,
    val timeoutMs: Int? = null,
    val operation: String? = null,
    val sourceId: String? = null,
    val profileId: String? = null,
    val maximumSeconds: Int? = null,
    val prompt: String? = null,
    val frameCount: Int? = null,
    val retainEvidence: Boolean? = null,
    @Transient val original: JsonObject? = null,
)

@Serializable
data class DeviceRuleEffectTargetDto(
    val kind: String,
    val deviceId: String? = null,
)

@Serializable
data class DeviceEventRuleDto(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val deviceId: String? = null,
    val eventType: String,
    @Serializable(with = DeviceRuleConditionSerializer::class)
    val condition: DeviceRuleConditionDto? = null,
    val cooldownSeconds: Int,
    val failureBackoffSeconds: Int,
    val hourlyAttemptLimit: Int,
    @Serializable(with = DeviceRuleEffectsSerializer::class)
    val effects: List<DeviceRuleEffectDto> = emptyList(),
    val lastTriggeredAt: String? = null,
    val attemptCount: Int = 0,
    val triggerCount: Int = 0,
)

@Serializable
data class DeviceEventRuleListDto(
    val rules: List<DeviceEventRuleDto> = emptyList(),
)

@Serializable
data class DeviceEventRuleEnvelopeDto(
    val rule: DeviceEventRuleDto,
)

@Serializable
data class SaveDeviceEventRuleDto(
    val name: String? = null,
    val enabled: Boolean,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault
    val deviceId: String? = null,
    val eventType: String,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault
    @Serializable(with = DeviceRuleConditionSerializer::class)
    val condition: DeviceRuleConditionDto? = null,
    val cooldownSeconds: Int,
    val failureBackoffSeconds: Int,
    val hourlyAttemptLimit: Int,
    @Serializable(with = DeviceRuleEffectsSerializer::class)
    val effects: List<DeviceRuleEffectDto>,
)

@Serializable
data class RotatedDeviceCredentialDto(
    val deviceId: String,
    val keyPrefix: String? = null,
    val deviceKey: String,
)

@Serializable
data class MemoryDto(
    val id: String,
    val content: String,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val projectId: String? = null,
)

@Serializable
data class MemoryPageDto(
    val memories: List<MemoryDto> = emptyList(),
    val total: Int = 0,
    val nextCursor: String? = null,
)

@Serializable
data class MemoryEnvelopeDto(
    val memory: MemoryDto,
)

@Serializable
data class UpdateMemoryDto(
    val memory: String,
)

@Serializable
data class ClearMemoriesDto(
    val deletedCount: Int? = null,
    val message: String? = null,
)

@Serializable
data class LearnedMemoryDto(
    val id: String,
    val kind: String,
    val state: String,
    val quote: String,
    val verification: String,
    val conversationId: String,
    val messageId: String,
    val projectId: String?,
    val observedAt: Long,
    val pinned: Boolean,
    val basis: String,
    val supersededAt: Long? = null,
    val actions: List<LearnedActionDto> = emptyList(),
    val support: List<MemorySupportDto> = emptyList(),
)

@Serializable
data class LearnedActionDto(
    val kind: String,
    val resourceId: String,
    val status: String,
    val deliveryStatus: String? = null,
    val executionReceipt: MemoryExecutionDto? = null,
    val deliveryReceipt: MemoryExecutionDto? = null,
)

@Serializable
data class LearnedChangeDto(
    val content: String? = null,
    val pinned: Boolean? = null,
    val state: String? = null,
)

@Serializable
data class LearnedChangeReceiptDto(
    val id: String,
)

@Serializable
data class LearnedMemoryPageDto(
    val memories: List<LearnedMemoryDto>,
    val nextCursor: String? = null,
)

@Serializable
data class FreshChatDto(
    val fresh: Boolean,
    val workUpdatesSupported: Boolean? = null,
)

@Serializable
data class MemoryLearningPreferenceDto(
    val enabled: Boolean,
    val available: Boolean,
)

@Serializable
data class SetMemoryLearningDto(
    val enabled: Boolean,
)

@Serializable
data class ConversationRecallPreferenceDto(
    val enabled: Boolean,
    val available: Boolean,
)

@Serializable
data class SetConversationRecallDto(
    val enabled: Boolean,
)

@Serializable
data class MemoryExecutionDto(
    val id: String,
    val status: String,
    val at: String,
)

@Serializable
data class MemorySupportDto(
    val messageId: String,
    val conversationId: String,
    val role: String,
    val quote: String,
    val observedAt: Long? = null,
)

@kotlinx.serialization.Serializable
data class OrganizeMemoryReceiptDto(
    val queued: Int,
)
