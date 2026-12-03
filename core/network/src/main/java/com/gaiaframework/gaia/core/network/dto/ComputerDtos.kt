package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class ComputerResourcesDto(
    val workspaceCpuMillis: Long,
    val workspaceMemoryBytes: Long,
    val workspaceStorageGiB: Int? = null,
    val vmSize: String? = null,
    val hardware: ComputerHardwareDto? = null,
    val dataDisk: ComputerDiskDto? = null,
)

@Serializable
data class ComputerHardwareDto(val vcpus: Int, val memoryGiB: Double)

@Serializable
data class ComputerDiskDto(val sizeGiB: Int, val sku: String)

@Serializable
data class ComputerPlacementDto(
    val profileId: String,
    val profileRevision: String? = null,
    val provider: String? = null,
)

@Serializable
data class HostedComputerDto(val location: String)

@Serializable
data class ComputerDto(
    val id: String,
    val name: String,
    val status: String,
    val placement: ComputerPlacementDto,
    val hosted: HostedComputerDto? = null,
    val resources: ComputerResourcesDto? = null,
    val defaultProfileId: String? = null,
    val executionAvailability: String? = null,
    val executionUnavailableReason: String? = null,
    val hostedCapacityLimit: String? = null,
    val revision: Long? = null,
    val assignmentGeneration: Long? = null,
    val updatedAt: String? = null,
)

@Serializable
data class ComputerOfferDto(
    val id: String,
    val name: String,
    val location: String,
    val costEstimate: String? = null,
    val resources: ComputerResourcesDto? = null,
)

@Serializable
data class LegacyComputerOfferDto(val id: String, val location: String)

@Serializable
data class ComputerPoolDto(val id: String, val resources: ComputerResourcesDto)

@Serializable
data class ComputerInventoryDto(
    val computers: List<ComputerDto>,
    val nextCursor: String? = null,
    val defaultComputerId: String? = null,
    val conversationComputerId: String? = null,
    val personalProfiles: List<ComputerOfferDto>? = null,
    val personalProfile: LegacyComputerOfferDto? = null,
    val workspacePools: List<ComputerPoolDto> = emptyList(),
    val executionProfiles: List<String>? = null,
)

@Serializable
data class ComputerWorkspaceDto(
    val id: String,
    val conversationId: String? = null,
    val status: String,
    val durable: Boolean = false,
    val gui: Boolean? = null,
    val storageProvisioned: Boolean? = null,
    val recoveryReason: String? = null,
    val waitingForCapacitySince: String? = null,
    val createdAt: String? = null,
    val finishedAt: String? = null,
)

@Serializable
data class ComputerWorkspacePageDto(
    val workspaces: List<ComputerWorkspaceDto>,
    val nextCursor: String? = null,
)

@Serializable
data class ComputerCreateDto(val name: String, val profileId: String? = null)

@Serializable
data class ComputerOperationDto(val action: String, val operationId: String)
