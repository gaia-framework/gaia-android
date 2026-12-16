package com.gaiaframework.gaia.core.realtime

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.network.di.AuthenticatedHttpClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.random.Random

typealias VoiceConnectionState = com.gaiaframework.gaia.core.model.VoiceConnectionState
typealias VoiceSessionState = com.gaiaframework.gaia.core.model.VoiceSessionState

@Singleton
class RealtimeVoiceEngine
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @AuthenticatedHttpClient private val client: OkHttpClient,
        private val configuration: EnvironmentConfiguration,
        private val json: Json,
        private val translationExporter: TranslationAudioExporter,
        private val authorizationFactory: SocketAuthorizationFactory,
    ) {
        private val sessions = authorizationFactory.sessions
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val mutableState = MutableStateFlow(VoiceSessionState())
        private val audio =
            RealtimeAudioController(
                context = context,
                scope = scope,
                onInterruptionChanged = { interrupted ->
                    val connection = if (interrupted) VoiceConnectionState.INTERRUPTED else VoiceConnectionState.ACTIVE
                    mutableState.update { it.copy(connection = connection) }
                },
                onLevelsChanged = { input, output ->
                    mutableState.update { current ->
                        current.copy(
                            inputLevel = input.takeUnless { it < 0f } ?: current.inputLevel,
                            outputLevel = output.takeUnless { it < 0f } ?: current.outputLevel,
                        )
                    }
                },
            )
        private val translationAudio = ZeroingPcmBuffer(MAX_TRANSLATION_AUDIO_BYTES)
        private var requested = VoiceSessionConfiguration("openai", VoiceSessionMode.Call)

        @Volatile private var socket: WebSocket? = null

        internal val tracking = TrackingChannel(mutableState)
        private var authorization: SocketAuthorization? = null
        private var durationJob: Job? = null
        private var reconnectJob: Job? = null

        @Volatile private var generation = 0L
        private var reconnectAttempt = 0
        private val eventHandlers: Map<RealtimeVoiceProtocol, (JsonObject) -> Unit> by lazy {
            mapOf(
                RealtimeVoiceProtocol.Configured to { socket?.let(::activateAudio) },
                RealtimeVoiceProtocol.Audio to { payload ->
                    payload.audioDelta()?.let(::handleOutputAudio)
                },
                RealtimeVoiceProtocol.CallTranscriptDelta to { appendCallTranscript(it.string("delta")) },
                RealtimeVoiceProtocol.SourceTranscriptDelta to { appendSource(it.string("delta")) },
                RealtimeVoiceProtocol.SourceTranscriptDone to { completeSource(it.string("transcript")) },
                RealtimeVoiceProtocol.TranslationDelta to { appendTranslation(it.string("delta")) },
                RealtimeVoiceProtocol.TranslationDone to { completeTranslation(it.string("transcript")) },
                RealtimeVoiceProtocol.PlaybackContinuation to { acknowledgeAfterPlayback(it.string("continuationId")) },
                RealtimeVoiceProtocol.Error to { fail(it.errorMessage()) },
            )
        }

        val state = mutableState.asStateFlow()

        suspend fun start(sessionConfiguration: VoiceSessionConfiguration) {
            if (!context.hasMicrophonePermission()) {
                mutableState.value = VoiceSessionState(VoiceConnectionState.FAILED, error = "Microphone permission is required.")
                return
            }
            generation += 1
            reconnectAttempt = 0
            requested = sessionConfiguration
            translationAudio.clear()
            releaseTransport(closeSocket = true)
            mutableState.value =
                VoiceSessionState(
                    connection = VoiceConnectionState.CONNECTING,
                    mode = requested.mode,
                    conversationId = requested.conversationId,
                )
            connect(generation)
        }

        var muted: Boolean
            get() = mutableState.value.muted
            set(value) {
                mutableState.update { it.copy(muted = value) }
            }

        fun stop() {
            generation += 1
            releaseTransport(closeSocket = true)
            mutableState.value = VoiceSessionState()
            translationAudio.clear()
        }

        suspend fun exportTranslationAudio(): MediaExport = translationExporter.export(translationAudio.snapshot())

        private suspend fun connect(expectedGeneration: Long) {
            if (expectedGeneration != generation) return
            tracking.close()
            mutableState.update { it.copy(connection = VoiceConnectionState.CONNECTING, error = null, trackingReview = null) }

            val token = sessions.accessToken()
            if (expectedGeneration != generation) return

            if (token == null) {
                mutableState.value = VoiceSessionState(VoiceConnectionState.FAILED, error = "Sign in to use realtime voice.")
                return
            }

            val base = configuration.apiBaseUrl.toHttpUrl()
            val route = if (requested.mode == VoiceSessionMode.Translation) "realtime/translations" else "realtime"
            val urlBuilder = base.newOkHttpWebSocketUrlBuilder().addPathSegments(route)
            urlBuilder.addQueryParameter("platform", requested.provider)
            urlBuilder.addQueryParameter("authRenewal", "1")
            requested.conversationId?.takeIf(String::isNotBlank)?.let { urlBuilder.addQueryParameter("conversationId", it) }
            val request =
                Request
                    .Builder()
                    .url(urlBuilder.build())
                    .header("Authorization", "Bearer $token")
                    .build()
            socket = client.newWebSocket(request, listener(expectedGeneration))
        }

        private fun listener(expectedGeneration: Long): WebSocketListener =
            object : WebSocketListener() {
                override fun onOpen(
                    webSocket: WebSocket,
                    response: Response,
                ) {
                    if (expectedGeneration != generation || webSocket !== socket) {
                        webSocket.cancel()
                        return
                    }
                    authorization?.dispose()
                    authorization =
                        authorizationFactory.create(scope, webSocket) {
                            scope.launch { if (expectedGeneration == generation) stop() }
                        }
                    reconnectAttempt = 0
                    tracking.open(webSocket, requested)
                    webSocket.send(requested.configureEnvelope())
                }

                override fun onMessage(
                    webSocket: WebSocket,
                    bytes: ByteString,
                ) {
                    if (expectedGeneration == generation && webSocket === socket) handleOutputAudio(bytes.toByteArray())
                }

                override fun onMessage(
                    webSocket: WebSocket,
                    text: String,
                ) {
                    if (expectedGeneration != generation || webSocket !== socket) return
                    if (authorization?.consume(text) == true) return

                    val payload = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
                    tracking.receive(webSocket, payload)
                    eventHandlers[realtimeVoiceEventKind(payload.string("type"))]?.invoke(payload)
                }

                override fun onClosed(
                    webSocket: WebSocket,
                    code: Int,
                    reason: String,
                ) {
                    if (expectedGeneration != generation || webSocket !== socket) return
                    tracking.close()
                    if (code != NORMAL_CLOSE_CODE) scheduleReconnect(expectedGeneration)
                }

                override fun onFailure(
                    webSocket: WebSocket,
                    error: Throwable,
                    response: Response?,
                ) {
                    if (expectedGeneration != generation || webSocket !== socket) return
                    tracking.close()
                    mutableState.update { it.copy(connection = VoiceConnectionState.INTERRUPTED) }
                    audio.stop()
                    scheduleReconnect(expectedGeneration)
                }
            }

        private fun handleOutputAudio(bytes: ByteArray) {
            if (requested.mode == VoiceSessionMode.Translation) {
                translationAudio.append(bytes)
                if (!mutableState.value.hasTranslationAudio) {
                    mutableState.value = mutableState.value.copy(hasTranslationAudio = true)
                }
            }

            if (requested.playTranslatedAudio || requested.mode != VoiceSessionMode.Translation) audio.play(bytes)
        }

        private fun activateAudio(webSocket: WebSocket) {
            if (!audio.active && !audio.start(webSocket) { mutableState.value.muted }) {
                fail("Another app currently owns audio focus.")
                return
            }
            mutableState.update { it.copy(connection = VoiceConnectionState.ACTIVE) }
            startDurationCounter()
        }

        private fun appendCallTranscript(delta: String?) {
            if (delta.isNullOrEmpty()) return
            mutableState.update { it.copy(transcript = it.transcript + delta) }
        }

        private fun appendSource(delta: String?) {
            if (delta.isNullOrEmpty()) return
            mutableState.value = mutableState.value.copy(sourceTranscript = mutableState.value.sourceTranscript + delta)
        }

        private fun appendTranslation(delta: String?) {
            if (delta.isNullOrEmpty()) return
            mutableState.value = mutableState.value.copy(translatedTranscript = mutableState.value.translatedTranscript + delta)
        }

        private fun completeSource(transcript: String?) {
            if (transcript.isNullOrBlank()) return
            mutableState.value = mutableState.value.copy(sourceTranscript = appendSegment(mutableState.value.sourceTranscript, transcript))
        }

        private fun completeTranslation(transcript: String?) {
            if (transcript.isNullOrBlank()) return
            mutableState.value =
                mutableState.value.copy(
                    translatedTranscript = appendSegment(mutableState.value.translatedTranscript, transcript),
                )
        }

        private fun fail(message: String) {
            tracking.close()
            mutableState.value = mutableState.value.copy(connection = VoiceConnectionState.FAILED, error = message.take(300))
            audio.stop()
        }

        private fun acknowledgeAfterPlayback(continuationId: String?) {
            if (continuationId.isNullOrBlank()) return
            val connection = socket ?: return
            scope.launch {
                delay(audio.remainingPlaybackDelay())
                if (connection !== socket) return@launch
                connection.send(
                    buildJsonObject {
                        put("type", "realtime.response.continuation.playback_completed")
                        put("continuationId", continuationId)
                    }.toString(),
                )
            }
        }

        private fun scheduleReconnect(expectedGeneration: Long) {
            if (reconnectJob?.isActive == true) return
            reconnectJob =
                scope.launch {
                    reconnectAttempt += 1
                    val ceiling = min(MAX_RECONNECT_DELAY_MS, BASE_RECONNECT_DELAY_MS shl min(reconnectAttempt - 1, 5))
                    delay(ceiling + Random.nextLong(0, RECONNECT_JITTER_MS))

                    if (expectedGeneration == generation) connect(expectedGeneration)
                }
        }

        private fun startDurationCounter() {
            if (durationJob?.isActive == true) return
            durationJob =
                scope.launch {
                    while (isActive) {
                        delay(MILLIS_PER_SECOND)
                        mutableState.update { it.copy(durationSeconds = it.durationSeconds + 1) }
                    }
                }
        }

        private fun releaseTransport(closeSocket: Boolean) {
            authorization?.dispose()
            authorization = null
            reconnectJob?.cancel()
            reconnectJob = null
            durationJob?.cancel()
            durationJob = null
            audio.stop()
            if (closeSocket) socket?.close(NORMAL_CLOSE_CODE, "Session ended")
            socket = null
            tracking.close()
        }

        private companion object {
            const val MILLIS_PER_SECOND = 1_000L
            const val BASE_RECONNECT_DELAY_MS = 500L
            const val MAX_RECONNECT_DELAY_MS = 30_000L
            const val RECONNECT_JITTER_MS = 500L
            const val NORMAL_CLOSE_CODE = 1000
            const val MAX_TRANSLATION_AUDIO_BYTES = 24_000 * 2 * 5 * 60
        }
    }

private class ZeroingPcmBuffer(
    private val maximumSize: Int,
) {
    private var data = ByteArray(INITIAL_CAPACITY.coerceAtMost(maximumSize))
    private var size = 0

    @Synchronized
    fun append(value: ByteArray) {
        if (size >= maximumSize || value.isEmpty()) return

        val count = min(value.size, maximumSize - size)
        ensureCapacity(size + count)
        value.copyInto(data, size, 0, count)
        size += count
    }

    @Synchronized
    fun snapshot(): ByteArray = data.copyOf(size)

    @Synchronized
    fun clear() {
        data.fill(0)
        data = ByteArray(INITIAL_CAPACITY.coerceAtMost(maximumSize))
        size = 0
    }

    private fun ensureCapacity(required: Int) {
        if (required <= data.size) return

        val replacement = ByteArray(maxOf(required, min(maximumSize, data.size * 2)))
        data.copyInto(replacement, endIndex = size)
        data.fill(0)
        data = replacement
    }

    private companion object {
        const val INITIAL_CAPACITY = 64 * 1_024
    }
}

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.audioDelta(): ByteArray? =
    string("delta")?.let { encoded -> runCatching { Base64.getDecoder().decode(encoded) }.getOrNull() }

private fun appendSegment(
    current: String,
    segment: String,
): String = if (current.isBlank()) segment else "$current\n$segment"

private fun JsonObject.errorMessage(): String = string("message") ?: string("data") ?: "Realtime voice failed."

private fun Context.hasMicrophonePermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
