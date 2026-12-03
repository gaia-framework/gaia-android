package com.gaiaframework.gaia.core.data.computers

import com.gaiaframework.gaia.core.domain.computers.ComputerOperation
import com.gaiaframework.gaia.core.domain.computers.ComputerRepository
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.computers.Computer
import com.gaiaframework.gaia.core.model.computers.ComputerInventory
import com.gaiaframework.gaia.core.model.computers.ComputerOffer
import com.gaiaframework.gaia.core.model.computers.ComputerResources
import com.gaiaframework.gaia.core.model.computers.ComputerWorkspace
import com.gaiaframework.gaia.core.model.computers.ComputerWorkspacePage
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.dto.ComputerCreateDto
import com.gaiaframework.gaia.core.network.dto.ComputerDto
import com.gaiaframework.gaia.core.network.dto.ComputerOperationDto
import com.gaiaframework.gaia.core.network.dto.ComputerResourcesDto
import com.gaiaframework.gaia.core.network.mappedApiCall
import javax.inject.Inject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class NetworkComputerRepository @Inject constructor(
    private val api: GaiaApi,
    private val journal: ComputerOperationJournal,
) : ComputerRepository {
    override suspend fun list(conversationId: String?, cursor: String?): ComputerInventory {
        val page = api.computers(conversationId, cursor)
        val offers = page.personalProfiles?.map { ComputerOffer(it.id, it.name, it.location, it.costEstimate, it.resources?.model()) }
            ?: listOfNotNull(page.personalProfile?.let { ComputerOffer(it.id, "My Computer", it.location, null, null) })

        return ComputerInventory(
            page.computers.map(ComputerDto::model), page.nextCursor, page.defaultComputerId, page.conversationComputerId,
            offers, page.workspacePools.map { ComputerOffer(it.id, it.id, null, null, it.resources.model()) },
            executionProfiles = page.executionProfiles ?: page.workspacePools.map { it.id },
        )
    }

    override suspend fun inspect(id: String) = api.computer(id).model()

    override suspend fun create(name: String, profileId: String?) = api.createComputer(ComputerCreateDto(name, profileId)).model()

    override suspend fun setPreference(computerId: String?, conversationId: String?) {
        api.setComputerPreference(
            buildJsonObject {
                if (computerId == null) put("computerId", JsonNull) else put("computerId", computerId)
                if (conversationId != null) put("conversationId", conversationId)
            },
        )
    }

    override suspend fun workspaces(id: String, cursor: String?): ComputerWorkspacePage {
        val page = api.computerWorkspaces(id, cursor)
        return ComputerWorkspacePage(
            page.workspaces.map {
                ComputerWorkspace(it.id, it.conversationId, it.status, it.durable, it.gui,
                    it.storageProvisioned, it.recoveryReason, it.waitingForCapacitySince, it.createdAt, it.finishedAt)
            },
            page.nextCursor,
        )
    }

    override suspend fun pendingOperation(): ComputerOperation? = journal.pending()

    override suspend fun beginOperation(operation: ComputerOperation) {
        journal.prepare(operation, retry = false)
    }

    override suspend fun sendPending(operation: ComputerOperation) {
        val scope = journal.prepare(operation, retry = true)
        try {
            journal.requireCurrent(scope)
            sendOperation(operation)
        } catch (error: GaiaServiceException) {
            if (error.statusCode == 409 && error.errorCode == "computer_has_workspaces") journal.finish(scope, operation)
            throw error
        }
        journal.finish(scope, operation)
    }

    private suspend fun sendOperation(operation: ComputerOperation) {
        val (id, action, operationId) = operation
        val receipt = mappedApiCall { api.operateComputer(id, ComputerOperationDto(action, operationId)) }
        val confirmed = if (action == "delete") receipt == JsonNull else (receipt as? JsonObject)?.get("id") == JsonPrimitive(id)
        check(confirmed) { "The server did not confirm this Computer operation." }
    }
}

private fun ComputerDto.model() = Computer(
    id, name, status, placement.profileId, hosted?.location, resources?.model(), defaultProfileId,
    executionAvailability, hostedCapacityLimit,
    executionUnavailableReason = executionUnavailableReason,
    provider = placement.provider,
    profileRevision = placement.profileRevision,
    revision = revision,
    assignmentGeneration = assignmentGeneration,
    updatedAt = updatedAt,
)

private fun ComputerResourcesDto.model() = ComputerResources(
    workspaceCpuMillis, workspaceMemoryBytes, workspaceStorageGiB, vmSize, hardware?.vcpus,
    hardware?.memoryGiB, dataDisk?.sizeGiB, dataDisk?.sku,
)
