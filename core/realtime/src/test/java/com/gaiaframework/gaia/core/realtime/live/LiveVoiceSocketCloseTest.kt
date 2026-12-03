package com.gaiaframework.gaia.core.realtime.live

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@Suppress("DEPRECATION")
class LiveVoiceSocketCloseTest {
    @Test
    fun peerCloseNeedsAcknowledgmentBeforeCompletedCallback() {
        val server = MockWebServer()
        val closing = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val peerClosed = CountDownLatch(1)
        val receivedCode = AtomicInteger()
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        webSocket.close(1009, "disposable fixture reason")
                    }

                    override fun onClosed(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        peerClosed.countDown()
                    }
                },
            ),
        )
        server.start()
        val client = OkHttpClient()
        val socket =
            client.newWebSocket(
                Request.Builder().url(server.url("/live")).build(),
                object : WebSocketListener() {
                    override fun onClosing(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        receivedCode.set(code)
                        closing.countDown()
                    }

                    override fun onClosed(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        assertEquals(1009, code)
                        closed.countDown()
                    }
                },
            )
        try {
            assertTrue(closing.await(3, TimeUnit.SECONDS))
            assertFalse("A received close is not yet a completed handshake", closed.await(200, TimeUnit.MILLISECONDS))
            assertTrue(acknowledgeVoiceSocketClose(socket, receivedCode.get()))
            assertTrue(closed.await(3, TimeUnit.SECONDS))
            assertTrue(peerClosed.await(3, TimeUnit.SECONDS))
            assertFalse("Closed transports cannot enqueue further audio", socket.send("not an audio frame"))
        } finally {
            socket.cancel()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
            server.close()
        }
    }

    @Test
    fun emptyPeerStatusUsesLegalReplyWithoutEchoingReason() {
        val server = MockWebServer()
        val opened = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val peerCode = AtomicInteger()
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onClosing(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        peerCode.set(code)
                        assertEquals("", reason)
                        webSocket.close(code, null)
                    }
                },
            ),
        )
        server.start()
        val client = OkHttpClient()
        val socket =
            client.newWebSocket(
                Request.Builder().url(server.url("/live")).build(),
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        opened.countDown()
                    }

                    override fun onClosed(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        closed.countDown()
                    }
                },
            )
        try {
            assertTrue(opened.await(3, TimeUnit.SECONDS))
            assertTrue(acknowledgeVoiceSocketClose(socket, 1005))
            assertTrue(closed.await(3, TimeUnit.SECONDS))
            assertEquals(1000, peerCode.get())
        } finally {
            socket.cancel()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
            server.close()
        }
    }
}
