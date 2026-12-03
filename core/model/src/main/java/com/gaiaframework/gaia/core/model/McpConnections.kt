package com.gaiaframework.gaia.core.model

data class McpEndpoint(
    val id: String,
    val label: String,
    val url: String,
    val tools: List<String>,
)

data class McpAccount(
    val id: String,
    val connected: Boolean,
)

data class McpConnections(
    val mode: String,
    val origins: List<String>,
    val endpoints: List<McpEndpoint>,
    val accounts: List<McpAccount>,
)

data class McpEndpointInput(
    val label: String,
    val url: String,
    val tools: List<String>,
    val token: String?,
) {
    override fun toString(): String = "McpEndpointInput(redacted)"
}
