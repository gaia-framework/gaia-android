package com.gaiaframework.gaia.core.realtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject
import okhttp3.WebSocket

/** Close and submit share a lock so a tap cannot transfer to a replacement connection. */
internal class TrackingChannel(
    private val state: MutableStateFlow<VoiceSessionState>,
) {
    private var socket: WebSocket? = null
    private var session: RealtimeTracking? = null

    @Synchronized
    fun open(
        connection: WebSocket,
        config: VoiceSessionConfiguration,
    ) {
        close()
        val conversation = config.conversationId?.takeIf(String::isNotBlank) ?: return
        if (config.mode == VoiceSessionMode.Translation || config.runtime == "live") return
        if (config.toolNames?.contains("control_tracking") == false) return
        socket = connection
        session =
            RealtimeTracking(conversation, connection::send) { review ->
                state.update { it.copy(trackingReview = review) }
            }
    }

    @Synchronized
    fun receive(
        connection: WebSocket,
        frame: JsonObject,
    ) {
        if (connection === socket) session?.receive(frame)
    }

    @Synchronized
    fun decide(
        requestId: String,
        approve: Boolean,
    ) {
        if (state.value.connection == VoiceConnectionState.ACTIVE) session?.decide(requestId, approve)
    }

    @Synchronized
    fun close() {
        socket = null
        session = null
        state.update { it.copy(trackingReview = null) }
    }
}
