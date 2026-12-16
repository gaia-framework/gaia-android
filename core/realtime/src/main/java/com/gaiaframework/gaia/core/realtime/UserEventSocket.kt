package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.features.UserEventCursorStore
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.UserEventCursor
import com.gaiaframework.gaia.core.network.di.AuthenticatedHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.random.Random

@Singleton
class UserEventSocket
    @Inject
    constructor(
        private val configuration: EnvironmentConfiguration,
        private val sessions: SessionManager,
        private val cursorStore: UserEventCursorStore,
        private val json: Json,
        private val authorizationFactory: SocketAuthorizationFactory,
        @AuthenticatedHttpClient private val client: OkHttpClient,
    ) : UserEventRepository {
        private val protocol = UserEventProtocol(json)
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val mutableEvents = MutableSharedFlow<UserEvent>(extraBufferCapacity = EVENT_BUFFER)
        private val mutableConnected = MutableStateFlow(false)
        private val deviceId = UUID.randomUUID().toString().lowercase()
        private val socketSessionId = UUID.randomUUID().toString().lowercase()
        private var socket: WebSocket? = null
        private var authorization: SocketAuthorization? = null
        private var ownerSessionId: String? = null
        private var heartbeatJob: Job? = null
        private var reconnectJob: Job? = null
        private var started = false
        private var ownerGeneration = 0L
        private var insightCursor = AtomicLong()
        private var reconnectAttempt = 0
        private var activeConversationId: String? = null
        private var appState = "foreground"
        private var presenceSequence = 0L

        @Volatile private var lastInteraction: Instant? = null

        override val events: Flow<UserEvent> = mutableEvents.asSharedFlow()
        override val connected: Flow<Boolean> = mutableConnected.asStateFlow()

        fun start() {
            if (started) return
            started = true
            scope.launch {
                sessions.state.collectLatest { state ->
                    if (state is AuthSessionState.SignedIn) {
                        if (ownerSessionId != state.authorizationSessionId || authorization?.negotiated != true) {
                            if (ownerSessionId != state.authorizationSessionId) lastInteraction = null
                            ownerSessionId = state.authorizationSessionId
                            ownerGeneration++
                            insightCursor = AtomicLong()
                            connect(ownerGeneration)
                        }
                    } else {
                        ownerSessionId = null
                        lastInteraction = null
                        ownerGeneration += 1
                        disconnect()
                    }
                }
            }
        }

        // A heartbeat reports liveness only. Only actual input advances this timestamp.
        fun userInteracted() {
            if (sessions.state.value is AuthSessionState.SignedIn) lastInteraction = Instant.now()
        }

        fun updateActiveConversation(conversationId: String?) {
            activeConversationId = conversationId
            sendPresence("presence.update")
        }

        fun updateAppState(state: String) {
            appState = state
            sendPresence("presence.update")
        }

        private suspend fun connect(generation: Long) {
            disconnect()
            val token = sessions.accessToken() ?: return

            if (generation != ownerGeneration) return

            val request =
                Request
                    .Builder()
                    .url(sessionUrl())
                    .header("Authorization", "Bearer $token")
                    .build()
            socket = client.newWebSocket(request, Listener(generation))
        }

        private fun disconnect() {
            authorization?.dispose()
            authorization = null
            reconnectJob?.cancel()
            reconnectJob = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            socket?.close(NORMAL_CLOSURE, "Session changed")
            socket = null
            mutableConnected.value = false
        }

        private fun handleMessage(
            generation: Long,
            webSocket: WebSocket,
            text: String,
        ) {
            if (!owns(generation, webSocket)) return
            if (authorization?.consume(text) == true) return
            when (val message = protocol.decode(text)) {
                UserEventProtocolMessage.Connected -> handleConnected(generation, webSocket)
                is UserEventProtocolMessage.Event -> handleUserEvent(message.value, generation, webSocket)
                is UserEventProtocolMessage.Replay -> handleReplay(message.cursor)
                null -> Unit
            }
        }

        private fun handleConnected(
            generation: Long,
            webSocket: WebSocket,
        ) {
            mutableConnected.value = true
            reconnectAttempt = 0
            scope.launch {
                val cursor = cursorStore.read()

                if (!owns(generation, webSocket)) return@launch
                webSocket.send(protocol.subscribe(cursor, insightCursor.get()))
                sendPresence("presence.hello")
                startHeartbeat(generation, webSocket)
            }
        }

        private fun handleUserEvent(
            event: UserEvent,
            generation: Long,
            webSocket: WebSocket,
        ) {
            val cursor = insightCursor
            scope.launch {
                if (!owns(generation, webSocket)) return@launch
                if (event.family == "insight") {
                    cursor.accumulateAndGet(event.sequence, ::maxOf)
                } else {
                    advanceCursor(event.family, event.sequence)
                }
                if (owns(generation, webSocket)) mutableEvents.emit(event)
            }
        }

        private fun handleReplay(incoming: UserEventCursor) {
            scope.launch {
                val current = cursorStore.read()
                cursorStore.update(
                    UserEventCursor(
                        conversation = maxCursor(current.conversation, incoming.conversation),
                        notification = maxCursor(current.notification, incoming.notification),
                    ),
                )
            }
        }

        private suspend fun advanceCursor(
            family: String,
            sequence: Long,
        ) {
            val current = cursorStore.read()
            val next =
                when (family) {
                    "conversation" -> current.copy(conversation = maxCursor(current.conversation, sequence))
                    "notification" -> current.copy(notification = maxCursor(current.notification, sequence))
                    else -> current
                }
            if (next != current) cursorStore.update(next)
        }

        private fun startHeartbeat(
            generation: Long,
            webSocket: WebSocket,
        ) {
            heartbeatJob?.cancel()
            heartbeatJob =
                scope.launch {
                    while (owns(generation, webSocket)) {
                        delay(HEARTBEAT_INTERVAL_MS)
                        if (appState != "background") sendPresence("presence.heartbeat")
                    }
                }
        }

        private fun sendPresence(type: String) {
            val webSocket = socket ?: return
            presenceSequence += 1
            webSocket.send(
                protocol.presence(
                    type,
                    PresenceSnapshot(
                        deviceId = deviceId,
                        sessionId = socketSessionId,
                        appState = appState,
                        activeConversationId = activeConversationId,
                        lastInteractionAt = lastInteraction?.toString(),
                        sequence = presenceSequence,
                    ),
                ),
            )
        }

        private fun scheduleReconnect(
            generation: Long,
            refresh: Boolean,
        ) {
            if (generation != ownerGeneration || reconnectJob?.isActive == true) return
            mutableConnected.value = false
            heartbeatJob?.cancel()
            heartbeatJob = null
            reconnectJob =
                scope.launch {
                    if (refresh) sessions.accessToken(forceRefresh = true)

                    val exponential = min(MAX_RECONNECT_MS, BASE_RECONNECT_MS shl reconnectAttempt.coerceAtMost(5))
                    reconnectAttempt += 1
                    delay(exponential + Random.nextLong(0, RECONNECT_JITTER_MS))

                    if (generation == ownerGeneration) connect(generation)
                }
        }

        private fun sessionUrl(): HttpUrl {
            val base = configuration.apiBaseUrl.toHttpUrl()

            return base
                .newOkHttpWebSocketUrlBuilder()
                .addPathSegment("session")
                .addQueryParameter("platform", "android")
                .addQueryParameter("authRenewal", "1")
                .build()
        }

        private fun owns(
            generation: Long,
            webSocket: WebSocket,
        ): Boolean = generation == ownerGeneration && socket === webSocket

        private inner class Listener(
            private val generation: Long,
        ) : WebSocketListener() {
            override fun onOpen(
                webSocket: WebSocket,
                response: Response,
            ) {
                if (!owns(generation, webSocket)) {
                    webSocket.cancel()
                    return
                }
                authorization?.dispose()
                authorization = authorizationFactory.create(scope, webSocket) {}
            }

            override fun onMessage(
                webSocket: WebSocket,
                text: String,
            ) {
                handleMessage(generation, webSocket, text)
            }

            override fun onClosing(
                webSocket: WebSocket,
                code: Int,
                reason: String,
            ) {
                webSocket.close(code, reason)
            }

            override fun onClosed(
                webSocket: WebSocket,
                code: Int,
                reason: String,
            ) {
                if (owns(generation, webSocket)) scheduleReconnect(generation, refresh = false)
            }

            override fun onFailure(
                webSocket: WebSocket,
                t: Throwable,
                response: Response?,
            ) {
                if (owns(generation, webSocket)) scheduleReconnect(generation, refresh = response?.code == 401)
            }
        }

        private fun maxCursor(
            current: Long?,
            incoming: Long?,
        ): Long? = listOfNotNull(current, incoming).maxOrNull()

        private companion object {
            const val EVENT_BUFFER = 64
            const val NORMAL_CLOSURE = 1000
            const val HEARTBEAT_INTERVAL_MS = 12_000L
            const val BASE_RECONNECT_MS = 1_000L
            const val MAX_RECONNECT_MS = 30_000L
            const val RECONNECT_JITTER_MS = 750L
        }
    }
