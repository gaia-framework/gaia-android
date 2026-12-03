package com.gaiaframework.gaia.feature.integrations

import com.gaiaframework.gaia.core.model.McpEndpoint
import com.gaiaframework.gaia.core.model.McpEndpointInput
import java.net.URI

internal data class McpEndpointDraft(
    val endpoint: McpEndpoint?,
    val origins: List<String>,
    val origin: String = origins.firstOrNull().orEmpty(),
    val address: String = endpoint?.url ?: if (origins.isEmpty()) "" else "/",
    val label: String = endpoint?.label.orEmpty(),
    val tools: String = endpoint?.tools?.joinToString(", ").orEmpty(),
    val token: String = "",
) {
    val chooseOrigin get() = endpoint == null && origins.isNotEmpty()
    val title get() = if (endpoint == null) "Add remote server" else "Edit remote server"
    val input: McpEndpointInput get() =
        McpEndpointInput(
            label.trim(),
            if (chooseOrigin) origin + address else address,
            tools.split(',').map(String::trim).distinct(),
            token.ifEmpty { null },
        )
    val canSave: Boolean get() = input.valid() && (!chooseOrigin || address.startsWith("/") && !address.startsWith("//"))

    override fun toString() = "McpEndpointDraft(redacted)"
}

private val TOOL_NAME = Regex("[a-zA-Z0-9_.-]{1,128}")

private fun McpEndpointInput.valid(): Boolean =
    label.length in 1..60 &&
        validUrl(url) &&
        tools.size in 1..32 &&
        tools.all { TOOL_NAME.matches(it) } &&
        token.orEmpty().all { it.code in 33..126 }

private fun validUrl(value: String): Boolean {
    val uri = runCatching { URI(value) }.getOrNull() ?: return false
    return value.length <= 2048 &&
        uri.scheme == "https" &&
        uri.host != null &&
        uri.userInfo == null &&
        uri.rawQuery == null &&
        uri.rawFragment == null
}
