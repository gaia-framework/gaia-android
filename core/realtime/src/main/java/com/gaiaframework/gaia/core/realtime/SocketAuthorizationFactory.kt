package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.network.auth.WebSocketRenewalApi
import com.gaiaframework.gaia.core.network.auth.WebSocketRenewalClient
import com.gaiaframework.gaia.core.network.auth.WebSocketRenewalRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.WebSocket
import javax.inject.Inject

class SocketAuthorizationFactory
    @Inject
    constructor(
        val sessions: SessionManager,
        private val api: WebSocketRenewalApi,
        private val json: Json,
    ) {
        fun create(
            scope: CoroutineScope,
            socket: WebSocket,
            sessionChanged: () -> Unit,
        ): SocketAuthorization {
            val renewal =
                WebSocketRenewalClient(
                    scope,
                    json,
                    exchange = { api.exchange(WebSocketRenewalRequest(it)) },
                    send = socket::send,
                    failed = { socket.close(4001, "Authorization unavailable") },
                )
            val initial = (sessions.state.value as? AuthSessionState.SignedIn)?.authorizationSessionId
            val observer =
                scope.launch {
                    sessions.state.collect { state ->
                        when {
                            state is AuthSessionState.SignedIn && state.authorizationSessionId == initial ->
                                renewal.credentialsRefreshed(
                                    state.accessTokenExpiresAtEpochSeconds.coerceAtMost(Long.MAX_VALUE / 1000) * 1000,
                                )
                            state is AuthSessionState.SignedIn || state is AuthSessionState.SignedOut -> {
                                renewal.dispose()
                                socket.close(4001, "Authentication session changed")
                                sessionChanged()
                            }
                        }
                    }
                }
            return SocketAuthorization(renewal, observer)
        }
    }

class SocketAuthorization internal constructor(
    private val renewal: WebSocketRenewalClient,
    private val observer: Job,
) {
    val negotiated: Boolean get() = renewal.negotiated

    fun consume(text: String): Boolean = renewal.consume(text)

    fun consume(event: JsonObject?): Boolean = renewal.consume(event)

    fun dispose() {
        observer.cancel()
        renewal.dispose()
    }
}
