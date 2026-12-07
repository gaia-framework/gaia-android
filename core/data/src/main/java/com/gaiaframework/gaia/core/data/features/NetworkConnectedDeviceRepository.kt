package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.ConnectedDeviceRepository
import com.gaiaframework.gaia.core.domain.features.DeviceCommandQuery
import com.gaiaframework.gaia.core.domain.features.DeviceEventQuery
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.model.DeviceAuditEntry
import com.gaiaframework.gaia.core.model.DeviceCommand
import com.gaiaframework.gaia.core.model.DeviceConnection
import com.gaiaframework.gaia.core.model.DeviceEnrollment
import com.gaiaframework.gaia.core.model.DeviceEvent
import com.gaiaframework.gaia.core.model.DeviceEventRule
import com.gaiaframework.gaia.core.model.DeviceRuleDraft
import com.gaiaframework.gaia.core.model.RotatedDeviceCredential
import com.gaiaframework.gaia.core.network.ConnectedDeviceApi
import com.gaiaframework.gaia.core.network.dto.ConnectedDeviceDto
import com.gaiaframework.gaia.core.network.dto.DeviceAuditDto
import com.gaiaframework.gaia.core.network.dto.DeviceCommandDto
import com.gaiaframework.gaia.core.network.dto.DeviceConnectionDto
import com.gaiaframework.gaia.core.network.dto.DeviceEnrollmentDto
import com.gaiaframework.gaia.core.network.dto.DeviceEventDto
import com.gaiaframework.gaia.core.network.dto.DeviceHealthDto
import com.gaiaframework.gaia.core.network.dto.EmptyBodyDto
import kotlinx.serialization.json.JsonElement
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkConnectedDeviceRepository
    @Inject
    constructor(
        private val api: ConnectedDeviceApi,
    ) : ConnectedDeviceRepository {
        override suspend fun devices(): List<ConnectedDevice> = api.devices().devices.map(::mapDevice)

        override suspend fun device(id: String): ConnectedDevice = mapDevice(api.device(id))

        override suspend fun enrollments(
            status: String?,
            limit: Int,
            offset: Int,
        ): List<DeviceEnrollment> = api.deviceEnrollments(status, limit, offset).enrollments.map(::mapEnrollment)

        override suspend fun events(query: DeviceEventQuery): List<DeviceEvent> =
            api
                .deviceEvents(
                    deviceQuery(
                        "deviceId" to query.deviceId,
                        "eventType" to query.eventType,
                        "severity" to query.severity,
                        "hasMedia" to query.hasMedia,
                        "limit" to query.limit,
                        "offset" to query.offset,
                    ),
                ).events
                .map(::mapEvent)

        override suspend fun commands(query: DeviceCommandQuery): List<DeviceCommand> =
            api
                .deviceCommands(
                    deviceQuery(
                        "deviceId" to query.deviceId,
                        "status" to query.status,
                        "action" to query.action,
                        "runtimeKind" to query.runtimeKind,
                        "limit" to query.limit,
                        "offset" to query.offset,
                    ),
                ).commands
                .map(::mapCommand)

        override suspend fun eventRules(
            deviceId: String?,
            eventType: String?,
            enabled: Boolean?,
            limit: Int,
            offset: Int,
        ): List<DeviceEventRule> = api.eventRules(deviceId, eventType, enabled, limit, offset).rules.map { it.toModel() }

        override suspend fun saveEventRule(
            id: String?,
            draft: DeviceRuleDraft,
        ): DeviceEventRule {
            val body = draft.toDto()
            val response = id?.let { api.updateEventRule(it, body) } ?: api.createEventRule(body)
            return response.rule.toModel()
        }

        override suspend fun deleteEventRule(id: String) = api.deleteEventRule(id)

        override suspend fun revokeEnrollment(id: String): DeviceEnrollment =
            mapEnrollment(api.revokeEnrollment(id, EmptyBodyDto()).enrollment)

        override suspend fun connections(id: String): List<DeviceConnection> = api.deviceConnections(id).connections.map(::mapConnection)

        override suspend fun audit(id: String): List<DeviceAuditEntry> = api.deviceAudit(id).audit.map(::mapAudit)

        override suspend fun disconnect(id: String) = api.disconnectDevice(id, EmptyBodyDto())

        override suspend fun rotateCredential(id: String): RotatedDeviceCredential {
            val value = api.rotateDeviceCredential(id, EmptyBodyDto())
            return RotatedDeviceCredential(
                deviceId = value.deviceId,
                runtimeKind = null,
                keyPrefix = value.keyPrefix,
                deviceKey = value.deviceKey,
            )
        }

        override suspend fun revoke(id: String) = api.revokeDevice(id, EmptyBodyDto())

        override suspend fun delete(id: String) = api.deleteDevice(id)
    }

private fun mapDevice(value: ConnectedDeviceDto): ConnectedDevice {
    val health = value.health ?: value.healthSummary
    return ConnectedDevice(
        id = value.id,
        name = value.resolvedName(),
        status = value.resolvedStatus(),
        health = health?.status ?: value.healthStatus,
        capabilities = value.supportedActions.ifEmpty { value.capabilities },
        lastSeenAt = value.resolvedLastSeen(health),
        platform = value.platform,
        runtimeKind = value.runtimeKind,
        transport = value.transport,
        trusted = value.trusted,
        revokedAt = value.revokedAt,
        clientVersion = value.clientVersion,
        workingDirectory = value.workingDirectory,
        supportedEvents = value.latestConnection?.supportedEvents ?: value.supportedEvents,
        eventLabels = (value.latestConnection?.eventDescriptors ?: value.eventDescriptors).associate { it.event to (it.label ?: it.event) },
        activeConnectionCount = health?.activeConnectionCount ?: 0,
        reconnectCount = health?.reconnectCount ?: 0,
        lastIssue = health?.lastIssue,
        supportedActions = value.actionNames(),
        actionDescriptors = value.actionModels(),
        actionAvailability = value.actionAvailabilityModels(),
        realtimeMediaSources = value.cameraSources(),
    )
}

private fun ConnectedDeviceDto.resolvedName(): String =
    listOfNotNull(label, deviceName, name, displayName, hostname).firstOrNull() ?: "Connected device"

private fun ConnectedDeviceDto.resolvedStatus(): String = status ?: connectionStatus ?: "unknown"

private fun ConnectedDeviceDto.resolvedLastSeen(health: DeviceHealthDto?): String? =
    health?.lastSeenAt ?: health?.lastHeartbeatAt ?: lastSeenAt ?: updatedAt

private fun mapEnrollment(value: DeviceEnrollmentDto) =
    DeviceEnrollment(
        id = value.id,
        label = value.label ?: value.deviceName ?: value.name ?: "Device enrollment",
        status = value.status,
        runtimeKind = value.runtimeKind,
        expiresAt = value.expiresAt,
        createdAt = value.createdAt,
    )

private fun mapConnection(value: DeviceConnectionDto) =
    DeviceConnection(
        id = value.id,
        deviceId = value.deviceId,
        status = value.status,
        runtimeKind = value.runtimeKind,
        label = value.label,
        connectedAt = value.connectedAt,
        lastHeartbeatAt = value.lastHeartbeatAt,
        workingDirectory = value.workingDirectory,
        allowedRoots = value.allowedRoots,
    )

private fun mapAudit(value: DeviceAuditDto) =
    DeviceAuditEntry(
        id = value.id,
        action = value.action,
        status = value.status,
        permissionCategory = value.permissionCategory,
        target = value.target,
        requestedAt = value.requestedAt,
        completedAt = value.completedAt,
        errorMessage = value.errorMessage ?: value.error,
    )

private fun mapEvent(value: DeviceEventDto) =
    DeviceEvent(
        id = value.id,
        deviceId = value.deviceId,
        eventType = value.eventType,
        severity = value.severity,
        payloadSummary = value.payload.summary(),
        occurredAt = value.occurredAt,
        receivedAt = value.receivedAt,
    )

private fun mapCommand(value: DeviceCommandDto) =
    DeviceCommand(
        id = value.id,
        deviceId = value.deviceId,
        label = value.label ?: value.kind ?: "Device command",
        action = value.action,
        status = value.status,
        runtimeKind = value.runtimeKind,
        attemptCount = value.attemptCount,
        createdAt = value.createdAt ?: value.requestedAt,
        completedAt = value.completedAt,
        errorSummary = value.errorSummary ?: value.error,
    )

private fun JsonElement?.summary(): String = this?.toString()?.take(MAX_PAYLOAD_SUMMARY_LENGTH).orEmpty()

private const val MAX_PAYLOAD_SUMMARY_LENGTH = 400
