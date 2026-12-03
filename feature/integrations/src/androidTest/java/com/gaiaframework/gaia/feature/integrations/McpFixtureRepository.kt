package com.gaiaframework.gaia.feature.integrations

import com.gaiaframework.gaia.core.domain.features.McpRepository
import com.gaiaframework.gaia.core.model.McpAccount
import com.gaiaframework.gaia.core.model.McpConnections
import com.gaiaframework.gaia.core.model.McpEndpoint
import com.gaiaframework.gaia.core.model.McpEndpointInput
import kotlinx.coroutines.awaitCancellation

internal class McpFixtureRepository : McpRepository {
    var saved: McpEndpointInput? = null
    var launches = 0
    private var removed = false
    private var failRead = false

    override suspend fun list(): McpConnections {
        if (failRead) {
            failRead = false
            error("Fixture read failure")
        }
        val endpoint = McpEndpoint("id", "Learn", "https://learn.microsoft.com/api/mcp", listOf("search"))
        return McpConnections(
            "approved-origins",
            listOf("https://example.org", "https://learn.microsoft.com"),
            if (removed) emptyList() else listOf(endpoint),
            listOf(McpAccount("profiles", false)),
        )
    }

    override suspend fun remove(id: String) {
        removed = true
        failRead = true
    }

    override suspend fun connect(
        id: String,
        launch: (String) -> Unit,
    ) {
        launches++
        launch("gaia-test-no-browser:/consent")
        awaitCancellation()
    }

    override suspend fun save(input: McpEndpointInput) {
        saved = input
    }

    override suspend fun disconnect(id: String) = error("Unexpected disconnect")

    override fun acceptCallback(value: String) = Unit
}
