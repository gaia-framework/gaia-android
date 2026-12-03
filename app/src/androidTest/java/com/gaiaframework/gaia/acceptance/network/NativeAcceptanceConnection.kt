package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.auth.OAuthGateway
import com.gaiaframework.gaia.core.domain.auth.SecureSessionStore
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.OAuthTokenSet
import com.gaiaframework.gaia.core.model.StoredPendingAuthorization
import com.gaiaframework.gaia.core.model.StoredRefreshCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.URI
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Disposable normal-auth transport shared by native acceptance, never installed into app DI. */
internal class NativeAcceptanceConnection private constructor(
    val configuration: EnvironmentConfiguration,
    val sessions: SessionManager,
    val client: OkHttpClient,
    val bare: OkHttpClient,
    val json: Json,
    val retrofit: Retrofit,
    val socketStarts: java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>,
) {
    fun close() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
        bare.dispatcher.cancelAll()
        bare.connectionPool.evictAll()
    }

    companion object {
        suspend fun create(bridge: String): NativeAcceptanceConnection {
            require(
                URI(bridge).host == "127.0.0.1" && URI(bridge).port > 0,
            ) { "Only the explicitly reversed disposable loopback fixture is permitted" }
            val socketStarts = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
            val bare =
                OkHttpClient
                    .Builder()
                    .freshHttpExchanges()
                    .retryOnConnectionFailure(false)
                    .callTimeout(20, TimeUnit.SECONDS)
                    .build()

            suspend fun session(): JSONObject =
                withContext(Dispatchers.IO) {
                    bare.newCall(Request.Builder().url("$bridge/session").build()).execute().use { response ->
                        check(response.isSuccessful) { "Disposable fixture unavailable" }
                        JSONObject(response.body.string())
                    }
                }
            val initial = session()
            val base = initial.getString("apiBaseUrl")

            require(URI(base).host == "127.0.0.1" && URI(base).port != 3001) { "Never use the canonical account backend" }

            val configuration =
                EnvironmentConfiguration(
                    "isolated-acceptance",
                    base,
                    base,
                    initial.optString("clientId", "gaia-winui"),
                    initial.optString("redirectUri", "http://127.0.0.1:49152/callback"),
                    "",
                    "",
                )
            val json =
                Json {
                    ignoreUnknownKeys = true
                    explicitNulls = false
                    encodeDefaults = false
                }
            val realGateway =
                if (initial.has("refreshToken")) {
                    com.gaiaframework.gaia.core.network.auth.NetworkOAuthGateway(
                        Retrofit
                            .Builder()
                            .baseUrl(base)
                            .client(bare)
                            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                            .build()
                            .create(com.gaiaframework.gaia.core.network.auth.OAuthApi::class.java),
                    )
                } else {
                    null
                }
            val sessions =
                SessionManager(
                    configuration,
                    realGateway ?: object : OAuthGateway {
                        override suspend fun exchangeAuthorizationCode(
                            code: String,
                            redirectUri: String,
                            codeVerifier: String,
                            clientId: String,
                        ): OAuthTokenSet = error("No account authentication UI in native acceptance")

                        override suspend fun refresh(
                            refreshToken: String,
                            clientId: String,
                        ): OAuthTokenSet {
                            val value = session()

                            return OAuthTokenSet(
                                value.getString("accessToken"),
                                "memory-only",
                                Instant.parse(value.getString("expiresAt")).epochSecond,
                                Instant.now().epochSecond + 3600,
                                "disposable",
                                null,
                                "openid",
                                "Bearer",
                            )
                        }

                        override suspend fun revoke(
                            refreshToken: String,
                            clientId: String,
                        ): Unit = error("No retained session may be revoked")
                    },
                    object : SecureSessionStore {
                        private var credential: StoredRefreshCredential? =
                            StoredRefreshCredential(
                                initial.optString("refreshToken", "memory-only"),
                                Instant.now().epochSecond + 3600,
                            )

                        override suspend fun readRefreshCredential() = credential

                        override suspend fun writeRefreshCredential(credential: StoredRefreshCredential) {
                            this.credential = credential
                        }

                        override suspend fun clearRefreshCredential() {
                            credential = null
                        }

                        override suspend fun readPendingAuthorization(): StoredPendingAuthorization? = null

                        override suspend fun writePendingAuthorization(authorization: StoredPendingAuthorization): Unit =
                            error("No account identity input")

                        override suspend fun clearPendingAuthorization() = Unit
                    },
                )
            sessions.restore()
            val client =
                OkHttpClient
                    .Builder()
                    .freshHttpExchanges()
                    .retryOnConnectionFailure(false)
                    .readTimeout(60, TimeUnit.SECONDS)
                    .addInterceptor { chain ->
                        val path = chain.request().url.encodedPath

                        if (path == "/live" || path == "/session") {
                            socketStarts
                                .computeIfAbsent(path) {
                                    java.util.concurrent.atomic
                                        .AtomicInteger()
                                }.incrementAndGet()
                        }

                        val token = runBlocking { sessions.accessToken() }
                        chain.proceed(
                            chain
                                .request()
                                .newBuilder()
                                .header("Authorization", "Bearer $token")
                                .build(),
                        )
                    }.build()
            val retrofit =
                Retrofit
                    .Builder()
                    .baseUrl(
                        base,
                    ).client(client)
                    .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                    .build()
            return NativeAcceptanceConnection(configuration, sessions, client, bare, json, retrofit, socketStarts)
        }
    }
}

/** Keep no-retry fixture reads/writes fresh without changing WebSocket upgrade headers. */
private fun OkHttpClient.Builder.freshHttpExchanges(): OkHttpClient.Builder =
    addInterceptor { chain ->
        val current = chain.request()
        val request =
            if (current.header("Upgrade")?.equals("websocket", ignoreCase = true) == true) {
                current
            } else {
                current.newBuilder().header("Connection", "close").build()
            }
        chain.proceed(request)
    }
