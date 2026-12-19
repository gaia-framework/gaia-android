package com.gaiaframework.gaia.core.realtime.live

import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.model.VoiceVideoFrame
import okhttp3.WebSocket

/** Audio takes priority over a missed camera frame. Never wait under the call lock. */
internal class LiveVideoSender(
    private val writeGate: Any,
    private val activeConnection: () -> Long?,
    private val socket: () -> WebSocket?,
    private val encode: (VoiceVideoFrame) -> String,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var lastSentMs: Long? = null
    private var nextSequence: Int? = null

    fun offer(frame: VoiceControlAction.VideoFrame) {
        synchronized(writeGate) {
            val current = socket() ?: return
            if (frame.connection != activeConnection()) return
            when (val video = frame.frame) {
                is VoiceVideoFrame.Jpeg -> {
                    val now = nowMs()
                    if (current.queueSize() > 0 || lastSentMs?.let { now - it < 1_000 } == true) return
                    if (current.send(encode(video))) lastSentMs = now
                }
                is VoiceVideoFrame.H264 -> sendStream(current, video)
            }
        }
    }

    private fun sendStream(
        current: WebSocket,
        video: VoiceVideoFrame.H264,
    ) {
        // Tolerate a pending audio packet. After any missed frame wait for the next IDR.
        val decodable = video.keyFrame || video.sequence == nextSequence
        nextSequence = null
        if (decodable && current.queueSize() <= 2048 && current.send(encode(video))) {
            nextSequence = (video.sequence + 1) and Int.MAX_VALUE
        }
    }
}
