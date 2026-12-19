package com.gaiaframework.gaia.core.realtime.live

import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.model.VoiceVideoFrame
import com.gaiaframework.gaia.core.network.voice.LiveVoiceProtocol
import kotlinx.serialization.json.Json
import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveVideoSenderTest {
    private class Socket : WebSocket {
        var queued = 0L
        val commands = mutableListOf<String>()

        override fun request(): Request = error("No HTTP request")

        override fun queueSize() = queued

        override fun send(text: String): Boolean = commands.add(text)

        override fun send(bytes: ByteString) = error("No binary frame")

        override fun close(
            code: Int,
            reason: String?,
        ) = true

        override fun cancel() = Unit
    }

    @Test
    fun cameraFramesRequireTheCurrentLiveConnectionAndNeverWaitBehindAudio() {
        val protocol = LiveVoiceProtocol(Json)
        protocol.configure("model", "conversation", null, null)
        protocol.accept(
            """
            {"version":1,"type":"voice.session.ready","sessionId":"call","conversationId":"conversation",
             "epoch":1,"generation":1,"sequence":1,"payload":{"model":{"id":"model","runtime":"live",
             "protocolVersion":1,"websocketRoute":"/live","capabilities":{"continuousVideo":true},
             "audio":{"encoding":"pcm16le","sampleRate":24000,"channels":1}}}}
            """.trimIndent(),
        )
        val socket = Socket()
        var active: Long? = null
        val frame = VoiceControlAction.VideoFrame(42, VoiceVideoFrame.Jpeg(byteArrayOf(-1, -40, -1, -32, -1, -39)))
        var time = 0L
        val sender = LiveVideoSender(Any(), { active }, { socket }, protocol::video) { time }
        sender.offer(frame)
        active = 43
        sender.offer(frame)
        active = 42
        socket.queued = 1
        sender.offer(frame)
        assertEquals(0, socket.commands.size)

        socket.queued = 0
        sender.offer(frame)
        time = 999L
        sender.offer(frame)
        assertEquals(1, socket.commands.size)
        time = 1000L
        sender.offer(frame)
        assertEquals(2, socket.commands.size)
    }

    @Test
    fun aMissedOrCongestedFrameRequiresAKeyFrameToResume() {
        val socket = Socket()
        val sender = LiveVideoSender(Any(), { 42L }, { socket }, { (it as VoiceVideoFrame.H264).sequence.toString() })

        fun send(
            sequence: Int,
            key: Boolean = false,
        ) {
            sender.offer(VoiceControlAction.VideoFrame(42, VoiceVideoFrame.H264(byteArrayOf(), 10L, sequence, key)))
        }

        send(0)
        send(1, key = true)
        send(2)
        send(4)
        send(5)
        send(6, key = true)
        socket.queued = 3000
        send(7)
        socket.queued = 0
        send(8)
        send(9, key = true)
        send(10)
        assertEquals(listOf("1", "2", "6", "9", "10"), socket.commands)
    }
}
