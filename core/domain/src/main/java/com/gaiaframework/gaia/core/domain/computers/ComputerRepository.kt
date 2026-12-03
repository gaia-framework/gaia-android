package com.gaiaframework.gaia.core.domain.computers

import com.gaiaframework.gaia.core.model.computers.Computer
import com.gaiaframework.gaia.core.model.computers.ComputerInventory
import com.gaiaframework.gaia.core.model.computers.ComputerWorkspacePage

data class ComputerOperation(val computerId: String, val action: String, val id: String)

interface ComputerRepository {
    suspend fun list(conversationId: String? = null, cursor: String? = null): ComputerInventory

    suspend fun inspect(id: String): Computer

    suspend fun create(name: String, profileId: String?): Computer

    suspend fun setPreference(computerId: String?, conversationId: String? = null)

    suspend fun workspaces(id: String, cursor: String? = null): ComputerWorkspacePage

    suspend fun pendingOperation(): ComputerOperation?

    suspend fun beginOperation(operation: ComputerOperation)

    suspend fun sendPending(operation: ComputerOperation)
}
