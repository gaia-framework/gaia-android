package com.gaiaframework.gaia.core.realtime.live

import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import okhttp3.WebSocket

/** Audio takes priority over a missed camera frame. Never wait under the call lock. */
internal class LiveVideoSender(
    private val writeGate: Any,
    private val activeConnection: () -> Long?,
    private val socket: () -> WebSocket?,
    private val encode: (ByteArray) -> String,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var lastSentMs: Long? = null

    fun offer(frame: VoiceControlAction.VideoFrame) {
        synchronized(writeGate) {
            val current = socket() ?: return
            if (frame.connection != activeConnection() || current.queueSize() > 0) return

            val now = nowMs()
            if (lastSentMs?.let { now - it < 1_000 } == true) return

            if (current.send(encode(frame.jpeg))) lastSentMs = now
        }
    }
}
