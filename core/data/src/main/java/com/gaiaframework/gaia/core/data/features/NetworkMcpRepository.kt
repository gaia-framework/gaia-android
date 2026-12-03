package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.McpRepository
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.McpAccount
import com.gaiaframework.gaia.core.model.McpConnections
import com.gaiaframework.gaia.core.model.McpEndpoint
import com.gaiaframework.gaia.core.model.McpEndpointInput
import com.gaiaframework.gaia.core.network.McpApi
import com.gaiaframework.gaia.core.network.McpCompleteDto
import com.gaiaframework.gaia.core.network.McpSaveDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkMcpRepository
    @Inject
    constructor(
        private val api: McpApi,
        private val configuration: EnvironmentConfiguration,
    ) : McpRepository {
        private class Pending(
            val state: String,
            val result: CompletableDeferred<McpCompleteDto?> = CompletableDeferred(),
        )

        private val pending = AtomicReference<Pending?>(null)

        override suspend fun list(): McpConnections {
            val endpoints = api.endpoints()
            return McpConnections(
                endpoints.mode,
                endpoints.origins,
                endpoints.servers.map { McpEndpoint(it.id, it.label, it.url, it.tools) },
                api.accounts().servers.map { McpAccount(it.id, it.connected) },
            )
        }

        override suspend fun save(input: McpEndpointInput) = api.save(McpSaveDto(input.label, input.url, input.tools, input.token))

        override suspend fun remove(id: String) = api.remove(id)

        override suspend fun disconnect(id: String) = api.disconnect(id)

        override suspend fun connect(
            id: String,
            launch: (String) -> Unit,
        ) {
            val start = api.start(id)
            val url = URI(start.authorizationUrl)
            check(url.scheme == "https" && url.host != null && url.userInfo == null && url.fragment == null)
            val parameters = url.parameters()
            check(parameters["redirect_uri"] == configuration.integrationCallbackUrl && parameters["state"] == start.state) {
                "This service needs an Android callback."
            }
            val attempt = Pending(start.state)
            check(pending.compareAndSet(null, attempt))
            try {
                launch(start.authorizationUrl)
                val response = withTimeoutOrNull(600_000L) { attempt.result.await() }
                checkNotNull(response) { "Authorization was cancelled or expired." }
                api.complete(id, response)
            } finally {
                pending.compareAndSet(attempt, null)
            }
        }

        override fun acceptCallback(value: String) {
            val attempt = pending.get() ?: return
            val fields = callbackFields(value, configuration.integrationCallbackUrl) ?: return
            if (fields["state"] != attempt.state) return
            attempt.result.complete(fields.response(attempt.state))
        }
    }

private fun callbackFields(
    value: String,
    expected: String,
): Map<String, String>? =
    runCatching { URI(value).takeIf { value.substringBefore('?') == expected && it.fragment == null }?.parameters() }.getOrNull()

private fun Map<String, String>.response(state: String): McpCompleteDto? {
    val code = get("code")
    val issuer = get("iss")
    return if ("error" !in this && !code.isNullOrBlank() && !issuer.isNullOrBlank()) McpCompleteDto(state, code, issuer) else null
}

private fun URI.parameters(): Map<String, String> {
    val fields = mutableMapOf<String, String>()
    rawQuery.orEmpty().split('&').forEach {
        val name = URLDecoder.decode(it.substringBefore('='), "UTF-8")
        val value = URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
        require(fields.put(name, value) == null)
    }
    return fields
}
