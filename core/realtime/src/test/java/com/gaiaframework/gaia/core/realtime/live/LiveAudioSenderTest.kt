package com.gaiaframework.gaia.core.realtime.live

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveAudioSenderTest {
    private class Socket(
        var queued: Long = 0,
    ) : WebSocket {
        val frames = mutableListOf<ByteString>()
        var accepted = true

        override fun request(): Request = error("Not needed")

        override fun queueSize() = queued

        override fun send(text: String) = error("Not an audio frame")

        override fun send(bytes: ByteString): Boolean {
            if (accepted) frames.add(bytes)
            return accepted
        }

        override fun close(
            code: Int,
            reason: String?,
        ) = true

        override fun cancel() = Unit
    }

    private var current = Socket()
    private var active = true
    private var encoded = 0

    private fun sender(now: () -> Long) =
        LiveAudioSender(
            writeGate = Any(),
            active = { active },
            socket = { current },
            encode = {
                encoded++
                it.toByteString()
            },
            nowMs = now,
        )

    @Test
    fun healthyAndClosedSocketsAreImmediate() =
        runTest {
            val sender = sender { error("Normal writes must not poll") }
            assertTrue(sender.send(byteArrayOf(1, 2)))
            current.accepted = false
            assertFalse(sender.send(byteArrayOf(3, 4)))
            assertEquals(1, current.frames.size)
            assertEquals(0L, testScheduler.currentTime)
        }

    @Test
    fun transientBackpressureDoesNotDuplicateOrReorderFrames() =
        runTest {
            current.queued = 6118
            val sender = sender { testScheduler.currentTime }
            val sending = async { sender.send(byteArrayOf(1, 2)) }
            delay(35)
            assertEquals(0, encoded)
            current.queued = 0
            assertTrue(sending.await())
            assertTrue(sender.send(byteArrayOf(3, 4)))
            assertEquals(2, encoded)
            assertEquals(listOf(byteArrayOf(1, 2).toByteString(), byteArrayOf(3, 4).toByteString()), current.frames)
        }

    @Test
    fun sustainedBackpressureIsBoundedAndDoesNotAdvanceSequence() =
        runTest {
            current.queued = 4833
            assertFalse(sender { testScheduler.currentTime }.send(ByteArray(1920)))
            assertEquals(80L, testScheduler.currentTime)
            assertEquals(0, encoded)
        }

    @Test
    fun lateWakeCannotSendExpiredFrameEvenWhenWriterDrained() =
        runTest {
            current.queued = 6118
            var now = 0L
            val sender = sender { now }
            val pending = async { sender.send(byteArrayOf(7, 11)) }
            delay(5)
            current.queued = 0
            now = 200
            assertTrue(pending.await())
            assertEquals(0, encoded)
            assertTrue(current.frames.isEmpty())
            assertTrue(sender.send(byteArrayOf(12, 13)))
            assertEquals(byteArrayOf(12, 13).toByteString(), current.frames.single())
        }

    @Test
    fun muteDuringWaitSilencesCapturedFrameEvenIfImmediatelyUnmuted() =
        runTest {
            current.queued = 6118
            val sender = sender { testScheduler.currentTime }
            val pending = async { sender.send(byteArrayOf(7, 11)) }
            delay(20)
            sender.markMuted()
            current.queued = 0
            assertTrue(pending.await())
            assertEquals(ByteArray(2).toByteString(), current.frames.single())
        }

    @Test
    fun pendingFramesCannotSurviveCancellationStopOrSocketReplacement() =
        runTest {
            val sender = sender { testScheduler.currentTime }
            current.queued = 6118
            val cancelled = async { sender.send(ByteArray(1920)) }
            delay(15)
            cancelled.cancel()
            cancelled.join()
            val stopped = async { sender.send(ByteArray(1920)) }
            delay(15)
            active = false
            assertTrue(stopped.await())
            active = true
            val replaced = async { sender.send(ByteArray(1920)) }
            delay(15)
            current = Socket()
            assertTrue(replaced.await())
            assertEquals(0, encoded)
            assertTrue(current.frames.isEmpty())
        }
}
