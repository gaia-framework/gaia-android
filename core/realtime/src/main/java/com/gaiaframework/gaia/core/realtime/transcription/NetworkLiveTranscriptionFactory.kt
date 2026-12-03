package com.gaiaframework.gaia.core.realtime.transcription

import com.gaiaframework.gaia.core.domain.features.LiveTranscriptionConnection
import com.gaiaframework.gaia.core.domain.features.LiveTranscriptionFactory
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.network.di.AuthenticatedHttpClient
import com.gaiaframework.gaia.core.realtime.SocketAuthorizationFactory
import com.gaiaframework.gaia.core.realtime.newOkHttpWebSocketUrlBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject

class NetworkLiveTranscriptionFactory
    @Inject
    constructor(
        private val configuration: EnvironmentConfiguration,
        private val authorization: SocketAuthorizationFactory,
        @AuthenticatedHttpClient private val client: OkHttpClient,
        private val json: Json,
    ) : LiveTranscriptionFactory {
        override suspend fun connect(scope: CoroutineScope): LiveTranscriptionConnection {
            val token = checkNotNull(authorization.sessions.accessToken()) { "Sign in to transcribe audio." }
            val url =
                configuration.apiBaseUrl
                    .toHttpUrl()
                    .newOkHttpWebSocketUrlBuilder()
                    .addPathSegments("realtime/transcriptions")
                    .addQueryParameter("authRenewal", "1")
                    .build()
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .build()
            val connection = TranscriptionSocket(scope, authorization, json)
            connection.attach(client.newWebSocket(request, connection))
            var ready = false
            try {
                withTimeout(20_000) { connection.opened.await() }
                ready = true
                return connection
            } finally {
                if (!ready) connection.close()
            }
        }
    }
