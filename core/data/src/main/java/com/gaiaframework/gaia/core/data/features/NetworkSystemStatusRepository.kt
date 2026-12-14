package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.SystemStatusRepository
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.SystemAvailability
import com.gaiaframework.gaia.core.model.SystemStatus
import com.gaiaframework.gaia.core.network.di.OAuthHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.TimeSource

@Singleton
class NetworkSystemStatusRepository
    @Inject
    constructor(
        configuration: EnvironmentConfiguration,
        @OAuthHttpClient private val client: OkHttpClient,
        private val json: Json,
    ) : SystemStatusRepository {
        private val origin = configuration.apiBaseUrl.toHttpUrl()

        override suspend fun check(): SystemStatus =
            withContext(Dispatchers.IO) {
                val started = TimeSource.Monotonic.markNow()
                val result = probe("/health/ready", legacy = false) ?: requireNotNull(probe("/health", legacy = true))
                SystemStatus(
                    availability = result.availability,
                    httpStatus = result.code,
                    version = result.version,
                    latencyMillis = started.elapsedNow().inWholeMilliseconds,
                    checkedAtEpochMillis = Instant.now().toEpochMilli(),
                )
            }

        private fun probe(
            path: String,
            legacy: Boolean,
        ): Probe? {
            val url =
                origin
                    .newBuilder()
                    .encodedPath(path)
                    .query(null)
                    .build()
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("Accept", if (legacy) "*/*" else "application/json")
                    .header("Cache-Control", "no-cache")
                    .build()
            return client.newCall(request).execute().use { response ->
                when {
                    !legacy && response.useLegacyProbe() -> null
                    response.code == 503 -> Probe(SystemAvailability.NOT_READY, response.code)
                    response.code != 200 -> Probe(SystemAvailability.UNVERIFIED, response.code)
                    legacy -> processHealth(response)
                    else -> readiness(response)
                }
            }
        }

        private fun Response.useLegacyProbe() = code in setOf(404, 405, 501) || (code == 200 && !isJson())

        private fun readiness(response: Response): Probe {
            val state = decode<Readiness>(response.smallBody())
            val availability =
                when {
                    state == null -> SystemAvailability.UNVERIFIED
                    state.ready &&
                        state.initialized &&
                        !state.draining &&
                        state.dependencies.values.all { it == "ready" } -> SystemAvailability.READY
                    else -> SystemAvailability.NOT_READY
                }
            return Probe(availability, response.code, state?.let { response.version(it.version) })
        }

        // Older servers may expose only the process probe. That cannot establish dependency readiness.
        private fun processHealth(response: Response): Probe {
            val body = response.smallBody()
            val status = if (response.isJson()) decode<ProcessHealth>(body) else null
            val valid = body == "OK" || status?.status?.lowercase() in setOf("healthy", "ok", "up")
            return if (valid) {
                Probe(SystemAvailability.REACHABLE, response.code, response.version(status?.version))
            } else {
                Probe(SystemAvailability.UNVERIFIED, response.code)
            }
        }

        private fun Response.smallBody(): String {
            val source = body.source()
            if (source.request(MAX_BYTES + 1)) return ""
            return source.readUtf8().trim()
        }

        private fun Response.isJson() = body.contentType()?.subtype == "json"

        private fun Response.version(value: String?) =
            listOfNotNull(header("x-gaia-version"), header("x-api-version"), value).firstOrNull(VERSION::matches)

        private inline fun <reified T> decode(body: String): T? =
            try {
                json.decodeFromString<T>(body)
            } catch (_: SerializationException) {
                null
            }

        private data class Probe(
            val availability: SystemAvailability,
            val code: Int,
            val version: String? = null,
        )

        @Serializable
        private data class Readiness(
            val ready: Boolean,
            val initialized: Boolean,
            val draining: Boolean,
            val dependencies: Map<String, String>,
            val version: String? = null,
        )

        @Serializable
        private data class ProcessHealth(
            val status: String,
            val version: String? = null,
        )

        private companion object {
            const val MAX_BYTES = 16_384L
            val VERSION = Regex("v?[0-9][0-9A-Za-z.+-]{0,63}")
        }
    }
