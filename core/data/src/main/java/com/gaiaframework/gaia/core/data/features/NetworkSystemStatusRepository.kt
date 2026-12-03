package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.SystemStatusRepository
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.SystemStatus
import com.gaiaframework.gaia.core.network.di.OAuthHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.TimeSource

@Singleton
class NetworkSystemStatusRepository @Inject constructor(
    configuration: EnvironmentConfiguration,
    @OAuthHttpClient private val client: OkHttpClient,
    private val json: Json,
) : SystemStatusRepository {
    private val healthUrl =
        configuration.apiBaseUrl
            .toHttpUrl()
            .newBuilder()
            .encodedPath("/health")
            .query(null)
            .build()

    override suspend fun check(): SystemStatus =
        withContext(Dispatchers.IO) {
            val started = TimeSource.Monotonic.markNow()
            client.newCall(Request.Builder().url(healthUrl).get().build()).execute().use { response ->
                val body = response.body.string().take(MAX_BODY_LENGTH)
                val payload = body.toJsonObjectOrNull()
                SystemStatus(
                    reachable = response.isSuccessful,
                    httpStatus = response.code,
                    version =
                        response.header("x-gaia-version")
                            ?: response.header("x-api-version")
                            ?: payload?.text("version", "apiVersion", "buildVersion"),
                    detail = payload?.text("status", "message", "service") ?: body.takeIf(String::isNotBlank),
                    latencyMillis = started.elapsedNow().inWholeMilliseconds,
                    checkedAtEpochMillis = Instant.now().toEpochMilli(),
                )
            }
        }

    private fun String.toJsonObjectOrNull(): JsonObject? =
        runCatching { json.parseToJsonElement(this).jsonObject }.getOrNull()

    private fun JsonObject.text(vararg names: String): String? =
        names.firstNotNullOfOrNull { name -> get(name)?.jsonPrimitive?.contentOrNull }

    private companion object {
        const val MAX_BODY_LENGTH = 512
    }
}
