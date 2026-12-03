package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.McpConnections
import com.gaiaframework.gaia.core.model.McpEndpointInput

interface McpRepository {
    suspend fun list(): McpConnections

    suspend fun save(input: McpEndpointInput)

    suspend fun remove(id: String)

    suspend fun disconnect(id: String)

    suspend fun connect(
        id: String,
        launch: (String) -> Unit,
    )

    fun acceptCallback(value: String)
}
