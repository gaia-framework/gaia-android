package com.gaiaframework.gaia.core.model.computers

data class ComputerResources(
    val workspaceCpuMillis: Long,
    val workspaceMemoryBytes: Long,
    val workspaceStorageGiB: Int? = null,
    val vmSize: String? = null,
    val vcpus: Int? = null,
    val memoryGiB: Double? = null,
    val diskSizeGiB: Int? = null,
    val diskSku: String? = null,
)

data class Computer(
    val id: String,
    val name: String,
    val status: String,
    val profileId: String,
    val location: String?,
    val resources: ComputerResources?,
    val offerId: String?,
    val executionAvailability: String?,
    val capacityLimit: String?,
    val provider: String? = null,
    val profileRevision: String? = null,
    val revision: Long? = null,
    val assignmentGeneration: Long? = null,
    val updatedAt: String? = null,
    val executionUnavailableReason: String? = null,
) {
    val displayState: String
        get() = when {
            executionUnavailableReason == "revoked" -> "revoked"
            status == "ready" && executionUnavailableReason == "offline" -> "offline"
            status == "ready" && executionAvailability == "recovery_required" -> "recovery_required"
            else -> status
        }

    val canCancelStart: Boolean
        get() = status == "starting" && capacityLimit == "provisioned_computers"

    val selectable: Boolean
        get() = displayState == "ready" || (location != null && displayState in setOf("stopped", "starting"))
}

data class ComputerOffer(
    val id: String,
    val name: String,
    val location: String?,
    val costEstimate: String?,
    val resources: ComputerResources?,
)

data class ComputerInventory(
    val computers: List<Computer>,
    val nextCursor: String?,
    val defaultComputerId: String?,
    val conversationComputerId: String?,
    val offers: List<ComputerOffer>,
    val pools: List<ComputerOffer>,
    val executionProfiles: List<String> = emptyList(),
)

data class ComputerWorkspace(
    val id: String,
    val conversationId: String?,
    val status: String,
    val durable: Boolean,
    val gui: Boolean?,
    val storageProvisioned: Boolean?,
    val recoveryReason: String?,
    val waitingForCapacitySince: String?,
    val createdAt: String? = null,
    val finishedAt: String? = null,
) {
    val canOpenDesktop: Boolean get() = durable && status == "running" && gui != false
    val canContinue: Boolean get() = conversationId != null && durable && status == "retained" && recoveryReason == null
}

data class ComputerWorkspacePage(
    val workspaces: List<ComputerWorkspace>,
    val nextCursor: String?,
)
