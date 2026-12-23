package com.gaiaframework.gaia.core.realtime.live

import com.gaiaframework.gaia.core.domain.voice.VoiceCallContext
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.VoiceClipUpdate
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceInputImage
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.VoiceRecoveryCause
import com.gaiaframework.gaia.core.model.VoiceRecoveryDiagnostic
import com.gaiaframework.gaia.core.model.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.network.di.AuthenticatedHttpClient
import com.gaiaframework.gaia.core.network.voice.LiveVoiceConfigureOptions
import com.gaiaframework.gaia.core.network.voice.LiveVoiceEnvelope
import com.gaiaframework.gaia.core.network.voice.LiveVoiceEvent
import com.gaiaframework.gaia.core.network.voice.LiveVoiceProtocol
import com.gaiaframework.gaia.core.realtime.SocketAuthorization
import com.gaiaframework.gaia.core.realtime.SocketAuthorizationFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.util.Base64
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GaiaLiveVoiceEngine
    @Inject
    constructor(
        private val mediaFactory: LiveVoiceMediaFactory,
        @param:AuthenticatedHttpClient private val http: OkHttpClient,
        private val environment: EnvironmentConfiguration,
        private val json: Json,
        private val contextLoader: VoiceCallContext,
        private val authorizationFactory: SocketAuthorizationFactory,
    ) {
        constructor(
            audioFactory: LiveVoiceAudioFactory,
            http: OkHttpClient,
            environment: EnvironmentConfiguration,
            json: Json,
            contextLoader: VoiceCallContext,
            authorizationFactory: SocketAuthorizationFactory,
        ) : this(LiveVoiceMediaFactory(audioFactory, null), http, environment, json, contextLoader, authorizationFactory)

        private val auth = authorizationFactory.sessions
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val mutableState = MutableStateFlow(VoiceSessionState())
        val state = mutableState.asStateFlow()
        private val mutableClipUpdates = MutableSharedFlow<VoiceClipUpdate>(extraBufferCapacity = 16)
        val clipUpdates: Flow<VoiceClipUpdate> = mutableClipUpdates
        private val writeGate = Any()
        private var socket: WebSocket? = null
        private var authorization: SocketAuthorization? = null
        private var protocol = LiveVoiceProtocol(json)
        private val projection = LiveVoiceProjection(json)
        private var selected: VoiceModel? = null
        private var requested: VoiceSessionConfiguration? = null
        private var conversationId: String? = null

        @Volatile private var connection = 0L

        @Volatile private var call = 0L

        @Volatile private var wanted = false
        private var retries = 0
        private var authRefreshes = 0
        private var readyAt = 0L
        private var websocketFallback = false
        private val room =
            LiveVoiceRoomController(mediaFactory.rooms, scope, writeGate) { ready ->
                if (wanted) {
                    mutableState.update {
                        it.copy(
                            connection = if (ready) VoiceConnectionState.ACTIVE else VoiceConnectionState.INTERRUPTED,
                            outputLevel = if (ready) it.outputLevel else 0f,
                            captionPreviews = if (ready) it.captionPreviews else emptyList(),
                        )
                    }
                }
            }
        private val pendingCommands = mutableMapOf<String, CompletableDeferred<Unit>>()
        private var reconnect: Job? = null
        private val startup = LiveVoiceStartupDeadline(scope)
        private var reporting: Job? = null
        private var readModels: Job? = null
        private var callStarted = 0L
        internal val videoSender =
            LiveVideoSender(
                writeGate = writeGate,
                activeConnection = {
                    state.value.videoConnection.takeIf {
                        wanted && it == connection && state.value.connection == VoiceConnectionState.ACTIVE
                    }
                },
                socket = { socket },
                encode = { protocol.video(it) },
            )
        private val audioSender =
            LiveAudioSender(
                writeGate = writeGate,
                active = { wanted && protocol.mediaGeneration == 0 && state.value.connection == VoiceConnectionState.ACTIVE },
                socket = { socket },
                encode = { bytes ->
                    if (state.value.muted) bytes.fill(0)
                    protocol.audio(bytes).toByteString()
                },
            )
        private val audio =
            mediaFactory.pcm.create(scope, audioSender::send, ::fail) { input, output ->
                mutableState.update {
                    it.copy(
                        inputLevel = input.takeUnless { level -> level < 0 } ?: it.inputLevel,
                        outputLevel = output.takeUnless { level -> level < 0 } ?: it.outputLevel,
                    )
                }
            }

        private val playback = LivePlaybackAdmission(writeGate, audio::tryPlay, ::fail, { audio.position().queuedSamples })

        init {
            scope.launch {
                auth.state.collect {
                    if (it ==
                        AuthSessionState.SignedOut
                    ) {
                        synchronized(writeGate) {
                            call++
                            end()
                            readModels?.cancel()
                            mutableState.value =
                                VoiceSessionState()
                        }
                    }
                }
            }
        }

        suspend fun start(configuration: VoiceSessionConfiguration) {
            val expectedCall =
                synchronized(writeGate) {
                    end()
                    wanted = true
                    retries = 0
                    authRefreshes = 0
                    websocketFallback = false
                    requested = configuration
                    readModels?.cancel()
                    mutableState.value =
                        VoiceSessionState(
                            connection = VoiceConnectionState.CONNECTING,
                            mode = configuration.mode,
                            live = true,
                            conversationId = configuration.conversationId,
                        )
                    ++call
                }
            runCatching {
                val prepared = contextLoader.prepare(configuration)
                synchronized(writeGate) {
                    if (expectedCall != call || !wanted) return
                    selected = prepared.model
                    requested = configuration.copy(toolNames = prepared.toolNames, supportsAgentTeams = prepared.agentTeams)
                    conversationId = prepared.conversationId
                    mutableState.update {
                        it.copy(conversationId = prepared.conversationId, textContext = prepared.model.textContext)
                    }
                    callStarted = System.nanoTime()
                }
                connect(expectedCall, null)
            }.onFailure { error ->

                if (error is CancellationException) throw error
                synchronized(writeGate) {
                    if (expectedCall ==
                        call
                    ) {
                        fail("Live voice could not start. Check model access and conversation permissions.")
                    }
                }
            }
        }

        private suspend fun connect(
            expectedCall: Long,
            recoverSessionId: String?,
        ) {
            if (!wanted || expectedCall != call) return

            val accessToken =
                auth.accessToken() ?: run {
                    synchronized(writeGate) {
                        if (current(expectedCall, connection)) fail("Sign in to use voice.")
                    }

                    return
                }
            synchronized(writeGate) {
                if (!wanted || expectedCall != call) return

                val expectedConnection = ++connection
                protocol = LiveVoiceProtocol(json)
                room.stop()
                playback.reset()
                mutableState.update {
                    it.copy(
                        connection = VoiceConnectionState.CONNECTING,
                        captionPreviews = emptyList(),
                        recordingActive = false,
                        recordingStatus = "off",
                    )
                }

                val endpoint =
                    environment.apiBaseUrl
                        .toHttpUrl()
                        .newBuilder()
                        .encodedPath(selected!!.websocketRoute)
                        .query(null)
                        .addQueryParameter("authRenewal", "1")
                        .build()
                val request =
                    Request
                        .Builder()
                        .url(endpoint)
                        .header("Authorization", "Bearer $accessToken")
                        .build()
                socket = http.newWebSocket(request, listener(expectedCall, expectedConnection, recoverSessionId, accessToken))
                startup.start(
                    stillConnecting = { expectedConnection == connection && state.value.connection == VoiceConnectionState.CONNECTING },
                    expired = { recover(expectedCall, expectedConnection, VoiceRecoveryDiagnostic(VoiceRecoveryCause.STARTUP_TIMEOUT)) },
                )
            }
        }

        private fun listener(
            expectedCall: Long,
            expectedConnection: Long,
            recoverSessionId: String?,
            accessToken: String,
        ) = object : WebSocketListener() {
            override fun onOpen(
                webSocket: WebSocket,
                response: Response,
            ) {
                synchronized(writeGate) {
                    if (!current(expectedCall, expectedConnection)) {
                        webSocket.cancel()
                        return
                    }
                    authorization?.dispose()
                    authorization =
                        authorizationFactory.create(scope, webSocket) {
                            scope.launch {
                                synchronized(writeGate) {
                                    if (current(expectedCall, expectedConnection)) {
                                        call++
                                        end()
                                        readModels?.cancel()
                                        mutableState.value = VoiceSessionState()
                                    }
                                }
                            }
                        }
                    webSocket.send(
                        protocol.configure(
                            selected!!.id,
                            conversationId!!,
                            requested?.voice ?: selected!!.defaultVoice,
                            recoverSessionId,
                            LiveVoiceConfigureOptions(
                                requested?.toolNames.takeIf { recoverSessionId == null },
                                requested?.voiceInstructions.takeIf { recoverSessionId == null },
                                if (mediaFactory.rooms == null || websocketFallback) listOf("websocket") else listOf("webrtc", "websocket"),
                                supportsSubagents = requested?.supportsSubagents == true,
                                supportsAgentTeams = requested?.supportsAgentTeams == true,
                                delegationMode = selected?.resolveDelegationMode(requested?.delegationMode),
                            ),
                        ),
                    )
                }
            }

            override fun onMessage(
                webSocket: WebSocket,
                text: String,
            ) {
                if (!current(expectedCall, expectedConnection, allowClosing = true)) return

                val envelope = LiveVoiceEnvelope.decode(json, text)
                val pending =
                    synchronized(writeGate) {
                        if (!current(expectedCall, expectedConnection, allowClosing = true)) return
                        if (authorization?.consume(envelope.root) == true) return
                        runCatching {
                            val event = protocol.accept(envelope) ?: return
                            if (event.type == "voice.audio.delta" && wanted) {
                                playback.receiveAudio(event.payload, state.value.outputMuted)
                            } else {
                                handle(event)
                                null
                            }
                        }.onFailure { error ->
                            fail(error.message ?: "Invalid Live event.")
                        }.getOrNull()
                    }

                // OkHttp serializes this callback on its reader thread. Backpressure only that
                // reader, outside both locks, so no unbounded packet queue or reordering is possible.
                if (pending != null) runBlocking { playback.await(pending) }
            }

            override fun onMessage(
                webSocket: WebSocket,
                bytes: ByteString,
            ) {
                if (current(expectedCall, expectedConnection)) fail("Unexpected binary Live output.")
            }

            override fun onClosing(
                webSocket: WebSocket,
                code: Int,
                reason: String,
            ) {
                try {
                    synchronized(writeGate) {
                        if (current(expectedCall, expectedConnection)) {
                            clearPlayback(stop = true)
                            room.stop()
                            reporting?.cancel()
                            startup.cancel()
                            mutableState.update {
                                it.copy(
                                    connection = VoiceConnectionState.INTERRUPTED,
                                    captionPreviews = emptyList(),
                                    interruptedCaptionId = null,
                                    recoveryDiagnostic = VoiceRecoveryDiagnostic(VoiceRecoveryCause.WEBSOCKET_CLOSED, closeCode = code),
                                    error = "Restoring voice from GAIA context…",
                                )
                            }
                        }
                    }
                } finally {
                    // Acknowledge even a replaced socket, without changing its successor's call state.
                    acknowledgeVoiceSocketClose(webSocket, code)
                }
            }

            override fun onClosed(
                webSocket: WebSocket,
                code: Int,
                reason: String,
            ) {
                if (current(expectedCall, expectedConnection)) {
                    recover(
                        expectedCall,
                        expectedConnection,
                        VoiceRecoveryDiagnostic(VoiceRecoveryCause.WEBSOCKET_CLOSED, closeCode = code),
                    )
                }
            }

            override fun onFailure(
                webSocket: WebSocket,
                t: Throwable,
                response: Response?,
            ) {
                synchronized(writeGate) {
                    if (!current(expectedCall, expectedConnection)) return
                    if (response?.code == 401 && authRefreshes++ == 0) {
                        startup.cancel()
                        scope.launch {
                            val renewed = runCatching { auth.refreshAfterUnauthorized(accessToken) }.getOrNull()
                            synchronized(writeGate) {
                                if (!current(expectedCall, expectedConnection)) return@launch
                                if (renewed ==
                                    null
                                ) {
                                    fail("Voice authorization expired. Sign in again.")
                                } else {
                                    recover(
                                        expectedCall,
                                        expectedConnection,
                                        VoiceRecoveryDiagnostic(VoiceRecoveryCause.AUTHORIZATION_REFRESH),
                                    )
                                }
                            }
                        }

                        return
                    }

                    if (response?.code == 401 || response?.code == 403) {
                        fail("Voice authorization is no longer valid. Sign in again.")
                        return
                    }
                    recover(
                        expectedCall,
                        expectedConnection,
                        VoiceRecoveryDiagnostic(VoiceRecoveryCause.WEBSOCKET_FAILED, httpStatus = response?.code),
                    )
                }
            }
        }

        private val eventHandlers: Map<String, (LiveVoiceEvent) -> Unit> by lazy {
            mapOf(
                "voice.command.accepted" to { pendingCommands.remove(it.commandId)?.complete(Unit) },
                "voice.session.media" to { event ->
                    clearPlayback(stop = true)
                    val expectedCall = call
                    val expectedConnection = connection
                    val mediaGeneration = protocol.mediaGeneration
                    mutableState.update {
                        it.copy(
                            sessionId = event.sessionId,
                            connection = VoiceConnectionState.CONNECTING,
                            captionPreviews = emptyList(),
                            outputLevel = 0f,
                        )
                    }
                    room.controls(state.value.muted, state.value.outputMuted)
                    room.prepare(
                        event.payload,
                        current = { current(expectedCall, expectedConnection) && protocol.mediaGeneration == mediaGeneration },
                        acknowledge = {
                            check(
                                socket?.send(
                                    protocol.command(
                                        "voice.media.ready",
                                        buildJsonObject {
                                            put("mediaGeneration", mediaGeneration)
                                        },
                                    ),
                                ) == true,
                            )
                        },
                        failed = {
                            recover(expectedCall, expectedConnection, VoiceRecoveryDiagnostic(VoiceRecoveryCause.MEDIA_DISCONNECTED))
                        },
                    )
                },
                "voice.session.media.state" to { event ->
                    if (event.payload["mediaGeneration"]
                            ?.jsonPrimitive
                            ?.content
                            ?.toIntOrNull() == protocol.mediaGeneration
                    ) {
                        room.workerReady = event.payload.string("state") == "connected"
                        room.refresh()
                        if (event.payload.string("state") == "disconnected") {
                            recover(call, connection, VoiceRecoveryDiagnostic(VoiceRecoveryCause.MEDIA_DISCONNECTED))
                        }
                    }
                },
                "voice.session.ready" to

                    fun(event: LiveVoiceEvent) {
                        val payload = event.payload

                        if (!wanted) return
                        startup.cancel()
                        readyAt = System.nanoTime()

                        require(payload["model"]?.jsonObject?.string("id") == selected?.id) { "Unexpected effective voice model." }

                        val muted = state.value.muted
                        room.providerReady = true

                        if (!room.connected) {
                            audio.start()
                            audio.setMuted(muted)
                        }
                        mutableState.update {
                            projection.ready(
                                payload,
                                it.copy(
                                    connection = VoiceConnectionState.ACTIVE,
                                    sessionId = event.sessionId,
                                    restoredContext = payload.boolean("restoredContext"),
                                    textContext = selected?.textContext == true,
                                    videoConnection = connection.takeIf { selected?.continuousVideo == true },
                                    videoStreamFps = selected?.videoStreamFps,
                                    error = null,
                                ),
                            )
                        }

                        if (room.connected) room.refresh()
                        startReporting(call, connection)
                        startReadModels(call)
                    },
                "voice.playback.clear" to { event ->
                    clearPlayback()
                    mutableState.update { projection.apply(event, it) }
                },
                "voice.error" to

                    fun(event: LiveVoiceEvent) {
                        val payload = event.payload
                        pendingCommands.remove(event.commandId)?.completeExceptionally(IllegalStateException("Voice input was rejected."))

                        if (!wanted) return
                        if (payload.string("code") == "voice_session_owned" && wanted) {
                            recover(call, connection, VoiceRecoveryDiagnostic(VoiceRecoveryCause.OWNERSHIP_CHANGED))
                        } else if (payload.boolean("fatal")) {
                            fail(payload.string("message") ?: "Voice failed.")
                        } else {
                            mutableState.update { it.copy(error = payload.string("message") ?: "Voice command was rejected.") }
                        }
                    },
                "voice.session.closed" to { event ->
                    if (wanted && event.payload.string("state") == "disconnected") {
                        recover(call, connection, VoiceRecoveryDiagnostic(VoiceRecoveryCause.SESSION_DISCONNECTED))
                    } else {
                        end()
                    }
                },
            )
        }

        private fun clearPlayback(stop: Boolean = false) {
            playback.clear()
            if (stop) audio.stop() else audio.clearPlayback()
        }

        private fun handle(event: LiveVoiceEvent) {
            if (!wanted && event.type in activeCallEvents) return
            event.clipUpdate()?.let(mutableClipUpdates::tryEmit)

            val handler = eventHandlers[event.type]

            if (handler == null) mutableState.update { projection.apply(event, it) } else handler(event)
        }

        fun setMuted(muted: Boolean): Unit =
            synchronized(writeGate) {
                if (muted) audioSender.markMuted()
                audio.setMuted(muted)
                room.controls(muted, state.value.outputMuted)
                mutableState.update { it.copy(muted = muted) }
                send("voice.microphone.mute", buildJsonObject { put("muted", muted) })
            }

        fun setOutputMuted(muted: Boolean): Unit =
            synchronized(writeGate) {
                mutableState.update { it.copy(outputMuted = muted, outputLevel = if (muted) 0f else it.outputLevel) }
                if (muted) clearPlayback()
                room.controls(state.value.muted, muted)
                send(
                    "voice.output.control",
                    buildJsonObject {
                        put("muted", muted)
                        put("clear", true)
                    },
                )
            }

        fun setRecording(enabled: Boolean) = send("voice.recording.set", buildJsonObject { put("enabled", enabled) })

        suspend fun sendText(
            text: String,
            images: List<VoiceInputImage> = emptyList(),
            mediaIds: List<String> = emptyList(),
        ) {
            require(images.size + mediaIds.size <= 4) { "Attach up to four images." }

            val id = UUID.randomUUID().toString()
            val accepted = CompletableDeferred<Unit>()
            val expected =
                synchronized(writeGate) {
                    check(
                        wanted && state.value.connection == VoiceConnectionState.ACTIVE && pendingCommands.isEmpty(),
                    ) { "Voice input is not ready." }
                    check(state.value.textContext) { "This voice model accepts speech instead of typed input." }
                    validateInput(text, images, mediaIds)
                    pendingCommands[id] = accepted
                    mutableState.update { it.copy(pendingText = true) }
                    Triple(call, connection, state.value.sessionId ?: error("Voice input is not ready."))
                }
            try {
                runCatching {
                    val uploaded =
                        withTimeout(45_000) {
                            contextLoader.uploadImages(expected.third, images) {
                                check(current(expected.first, expected.second)) { "Voice connection changed during image upload." }
                            }
                        }
                    synchronized(writeGate) {
                        check(current(expected.first, expected.second)) { "Voice connection changed before input was sent." }

                        val command =
                            protocol.command(
                                "voice.input.text",
                                buildJsonObject {
                                    put("text", text)
                                    putJsonArray("imageMediaIds") { (mediaIds + uploaded).forEach { add(it) } }
                                },
                                id,
                            )
                        check(socket?.send(command) == true) { "Voice input could not be sent." }
                    }
                    withTimeout(10_000) { accepted.await() }

                    if (current(expected.first, expected.second)) {
                        mutableState.update { it.copy(acceptedText = text, acceptedTextRevision = it.acceptedTextRevision + 1) }
                    }
                }.onFailure { error ->

                    if (current(expected.first, expected.second)) {
                        mutableState.update {
                            it.copy(
                                error = "Typed input was not confirmed. Check GAIA's conversation before sending it again.",
                            )
                        }
                    }
                    throw error
                }
            } finally {
                synchronized(writeGate) {
                    pendingCommands.remove(id)
                    if (current(expected.first, expected.second)) mutableState.update { it.copy(pendingText = false) }
                }
            }
        }

        fun end(): Unit =
            synchronized(writeGate) {
                wanted = false
                authorization?.dispose()
                authorization = null
                reconnect?.cancel()
                reconnect = null
                startup.cancel()
                reporting?.cancel()
                audio.setMuted(true)
                clearPlayback(stop = true)
                room.stop()
                pendingCommands.values.forEach { it.completeExceptionally(IllegalStateException("Call ended before input confirmation.")) }
                pendingCommands.clear()
                val ending = socket

                if (ending != null && protocol.sessionId != null) {
                    reportPlayback()
                    runCatching { ending.send(protocol.command("voice.session.close")) }
                    scope.launch {
                        delay(3_500)
                        ending.close(1000, "Voice ended")
                        delay(500)
                        ending.cancel()
                    }
                } else {
                    ending?.cancel()
                }
                socket = null
                mutableState.update {
                    it.copy(
                        connection = VoiceConnectionState.IDLE,
                        captionPreviews = emptyList(),
                        interruptedCaptionId = null,
                        videoConnection = null,
                        videoStreamFps = null,
                        recordingActive = false,
                        muted = true,
                        pendingText = false,
                    )
                }
            }

        private fun send(
            type: String,
            payload: JsonObject,
        ): Boolean =
            synchronized(writeGate) {
                if (protocol.sessionId == null || state.value.connection != VoiceConnectionState.ACTIVE) return@synchronized false
                socket?.send(protocol.command(type, payload)) == true
            }

        private fun reportPlayback() {
            synchronized(writeGate) {
                if (playback.receivedSequence < 0) return

                val position = audio.position()
                if (position.firstPlayoutMs != null && state.value.firstPcmPlayoutMs == null) {
                    mutableState.update { it.copy(firstPcmQueued = true, firstPcmPlayoutMs = position.firstPlayoutMs) }
                } else if (!state.value.firstPcmQueued && position.queuedSamples > 0) {
                    mutableState.update { it.copy(firstPcmQueued = true) }
                }
                send(
                    "voice.playback.report",
                    buildJsonObject {
                        put("receivedSequence", playback.receivedSequence)
                        put("playedSamples", position.playedSamples)
                        put("queuedSamples", position.queuedSamples)
                        put("discardedSamples", position.discardedSamples + playback.discardedSamples)
                    },
                )
            }
        }

        private fun startReporting(
            expectedCall: Long,
            expectedConnection: Long,
        ) {
            reporting?.cancel()
            reporting =
                scope.launch {
                    while (isActive && current(expectedCall, expectedConnection)) {
                        delay(250)
                        if (room.connected) {
                            val before = state.value
                            val report = room.report()
                            synchronized(writeGate) {
                                if (current(expectedCall, expectedConnection) && room.connected) {
                                    mutableState.update { it.withRoomPlayback(before, report) }
                                    if (report != null) send("voice.media.report", report.payload)
                                }
                            }
                        } else {
                            reportPlayback()
                        }
                        mutableState.update { it.copy(durationSeconds = (System.nanoTime() - callStarted) / 1_000_000_000) }
                    }
                }
        }

        private fun startReadModels(expectedCall: Long) {
            if (readModels?.isActive == true) return
            readModels =
                scope.launch {
                    SavedVoiceRefresh().poll(current = { call == expectedCall }, active = { wanted }) {
                        val id = state.value.sessionId ?: return@poll Result.success(null)
                        val expectedProtocol = protocol
                        runCatching {
                            val saved = contextLoader.saved(id)
                            require(saved.snapshot.conversationId == state.value.conversationId) {
                                "Saved voice state belongs to a different conversation."
                            }
                            mutableState.update {
                                if (matchesReadModel(call, expectedCall, protocol, expectedProtocol, saved.snapshot) &&
                                    it.sessionId == id
                                ) {
                                    projection.restore(saved, it)
                                } else {
                                    it
                                }
                            }
                            saved.takeIf {
                                matchesReadModel(call, expectedCall, protocol, expectedProtocol, it.snapshot) && state.value.sessionId == id
                            }
                        }.onFailure { error ->
                            if (error is CancellationException) throw error
                            mutableState.update {
                                if (matchesReadModelSource(call, expectedCall, protocol, expectedProtocol) && it.sessionId == id) {
                                    projection.refreshFailed(it)
                                } else {
                                    it
                                }
                            }
                        }
                    }
                }
        }

        private fun recover(
            expectedCall: Long,
            expectedConnection: Long,
            diagnostic: VoiceRecoveryDiagnostic,
        ): Unit =
            synchronized(writeGate) {
                if (!current(expectedCall, expectedConnection) || reconnect?.isActive == true) return
                if (allowsWebsocketRecovery(selected, diagnostic)) websocketFallback = true
                authorization?.dispose()
                authorization = null
                clearPlayback(stop = true)
                room.stop()
                reporting?.cancel()
                startup.cancel()
                socket?.cancel()
                socket = null
                pendingCommands.values.forEach {
                    it.completeExceptionally(
                        IllegalStateException("Connection replaced before input confirmation."),
                    )
                }
                pendingCommands.clear()
                connection++
                // A brief successful handshake cannot reset an endlessly flapping connection's retry budget.

                if (readyAt > 0 && System.nanoTime() - readyAt >= 60_000_000_000) retries = 0
                readyAt = 0
                mutableState.update {
                    it.copy(
                        connection = VoiceConnectionState.INTERRUPTED,
                        captionPreviews = emptyList(),
                        videoConnection = null,
                        videoStreamFps = null,
                        recoveryDiagnostic = diagnostic,
                        pendingText = false,
                        error = "Restoring voice from GAIA context…",
                        recordingActive = false,
                    )
                }

                if (++retries > 4) {
                    fail("Voice recovery could not complete. Start a new call; accepted tasks remain in GAIA.")
                    return
                }
                reconnect =
                    scope.launch {
                        delay(listOf(500L, 1_500L, 5_000L, 25_000L)[retries - 1])
                        reconnect = null
                        runCatching {
                            connect(expectedCall, state.value.sessionId)
                        }.onFailure { error ->
                            if (error !is CancellationException) fail("Voice recovery failed.")
                        }
                    }
            }

        private fun fail(message: String): Unit =
            synchronized(writeGate) {
                end()
                mutableState.update { it.copy(connection = VoiceConnectionState.FAILED, error = message.take(300)) }
            }

        private fun current(
            expectedCall: Long,
            expectedConnection: Long,
            allowClosing: Boolean = false,
        ): Boolean = expectedCall == call && expectedConnection == connection && (wanted || allowClosing)
    }

private val activeCallEvents =
    setOf(
        "voice.session.ready",
        "voice.session.media",
        "voice.session.media.state",
        "voice.audio.delta",
        "voice.caption.preview",
    )

private fun LiveVoiceEvent.clipUpdate(): VoiceClipUpdate? {
    if (type != "conversation.entry.added" && type != "conversation.entry.updated") return null
    val session = sessionId ?: return null
    val entry = payload["entry"] as? JsonObject ?: return null

    return entry.string("id")?.takeIf { "voiceClip" in entry }?.let { VoiceClipUpdate(session, it) }
}

private fun LivePlaybackAdmission.receiveAudio(
    payload: JsonObject,
    muted: Boolean,
): LivePlaybackAdmission.Pending? {
    val sequence = (payload["audioSequence"] as? JsonPrimitive)?.longOrNull ?: error("Missing audio sequence.")
    if (sequence <= receivedSequence) return null
    val pcm = Base64.getDecoder().decode(payload.string("audio") ?: error("Missing PCM."))
    return receive(sequence, pcm, muted)
}

internal fun matchesReadModelSource(
    currentCall: Long,
    expectedCall: Long,
    currentProtocol: LiveVoiceProtocol,
    expectedProtocol: LiveVoiceProtocol,
): Boolean = currentCall == expectedCall && currentProtocol === expectedProtocol

private fun matchesReadModel(
    currentCall: Long,
    expectedCall: Long,
    currentProtocol: LiveVoiceProtocol,
    expectedProtocol: LiveVoiceProtocol,
    snapshot: com.gaiaframework.gaia.core.model.VoiceSessionSnapshot,
): Boolean {
    if (!matchesReadModelSource(currentCall, expectedCall, currentProtocol, expectedProtocol)) return false
    return snapshot.epoch == expectedProtocol.epoch && snapshot.generation == expectedProtocol.generation
}

private fun validateInput(
    text: String,
    images: List<VoiceInputImage>,
    mediaIds: List<String>,
) {
    require(text.isNotBlank() || images.isNotEmpty() || mediaIds.isNotEmpty())
    require(text.toByteArray(Charsets.UTF_8).size <= 12_000)
}

private fun allowsWebsocketRecovery(
    model: VoiceModel?,
    diagnostic: VoiceRecoveryDiagnostic,
): Boolean =
    diagnostic.cause == VoiceRecoveryCause.MEDIA_DISCONNECTED &&
        model?.appTransports?.websocketFallbackEnabled == true &&
        "websocket" in model.appTransports?.supported.orEmpty()

/** Empty peer closes use the protocol's internal 1005 sentinel, which cannot be sent on the wire. */
internal fun acknowledgeVoiceSocketClose(
    socket: WebSocket,
    code: Int,
): Boolean = socket.close(if (code == 1005) 1000 else code, null)
