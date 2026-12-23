package com.gaiaframework.gaia

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.realtime.live.LivePlaybackPosition
import com.gaiaframework.gaia.core.realtime.live.LiveVoiceAudio
import com.gaiaframework.gaia.core.realtime.live.LiveVoiceAudioFactory
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Silent fake-device regression for the provider acceptance fixture, not production capture. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class NativeVoiceSyntheticInputTest {
    @Test
    fun captureAdvancesOnlyWithTheControlledClock() {
        val rig = Rig()

        try {
            rig.audio.start()
            rig.frame()
            assertArrayEquals(ByteArray(1_920) { 1 }, rig.captured.single())

            repeat(3) { rig.runCurrent() }
            assertEquals(1, rig.captured.size)

            rig.frame()
            assertEquals(2, rig.captured.size)
            assertArrayEquals(ByteArray(1_920) { 2 }, rig.captured.last())
            assertTrue(rig.failures.isEmpty())
        } finally {
            rig.close()
        }
    }

    @Test
    fun captureRestartConsumesSpeechOnceUntilExplicitFreshCall() {
        val rig = Rig()

        try {
            repeat(3) { frame ->
                rig.audio.start()
                rig.frame()
                rig.audio.stop()
                assertArrayEquals(ByteArray(1_920) { (frame + 1).toByte() }, rig.captured.last())
            }
            rig.audio.start()
            rig.frame()
            rig.audio.stop()

            assertArrayEquals(ByteArray(1_920), rig.captured.last())
            rig.factory.beginLogicalCall()
            rig.audio.start()
            rig.frame()
            rig.audio.stop()
            assertArrayEquals(ByteArray(1_920) { 1 }, rig.captured.last())
            assertTrue(rig.failures.isEmpty())
        } finally {
            rig.close()
        }
    }

    @Test
    fun mutedFrameCannotReappearAfterCaptureRecovery() {
        val rig = Rig()

        try {
            rig.audio.setMuted(true)
            rig.audio.start()
            rig.frame()
            rig.audio.stop()
            assertArrayEquals(ByteArray(1_920), rig.captured.last())
            rig.audio.setMuted(false)
            rig.audio.start()
            rig.frame()
            rig.audio.stop()
            assertArrayEquals(ByteArray(1_920) { 2 }, rig.captured.last())
            assertTrue(rig.failures.isEmpty())
        } finally {
            rig.close()
        }
    }

    @Test
    fun rejectedSyntheticCaptureAbortsUntilExplicitFreshCall() {
        val rig = Rig()

        try {
            rig.accept = false
            rig.audio.start()
            rig.frame()
            assertEquals(1, rig.failures.size)
            assertTrue(rig.failures.single() is IllegalStateException)

            var restartRejected = false

            try {
                rig.audio.start()
            } catch (_: IllegalStateException) {
                restartRejected = true
            }

            assertTrue("Recovery cannot reuse a failed synthetic utterance", restartRejected)
            assertEquals(1, rig.captured.size)
            rig.audio.stop()
            rig.accept = true
            rig.factory.beginLogicalCall()
            rig.audio.start()
            rig.frame()
            rig.audio.stop()
            assertArrayEquals(ByteArray(1_920) { 1 }, rig.captured.last())
        } finally {
            rig.close()
        }
    }

    @Test
    fun strictPacingFailureReachesOwnerForOrderlyClose() {
        val rig = Rig(reportFailureToTest = true)
        try {
            rig.audio.start()
            rig.frame()
            rig.extraDelay = 250L
            rig.scheduler.advanceTimeBy(80)
            rig.runCurrent()
            assertTrue(rig.failures.isEmpty())
            val failure = runCatching { rig.factory.checkCapture() }.exceptionOrNull()
            assertTrue(failure is IllegalStateException && failure.message.orEmpty().contains("pacing"))
            assertTrue(runCatching { rig.audio.start() }.isFailure)
            rig.audio.stop()
        } finally {
            rig.close()
        }
    }

    private class Rig(
        reportFailureToTest: Boolean = false,
    ) {
        var extraDelay = 0L
        val captured = mutableListOf<ByteArray>()
        val failures = mutableListOf<Throwable>()
        var accept = true
        val scheduler = TestCoroutineScheduler()
        private val dispatcher = StandardTestDispatcher(scheduler)
        private val scope =
            CoroutineScope(
                SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, error -> failures.add(error) },
            )
        val factory =
            NativeVoiceAcceptanceAudio(
                InstrumentationRegistry.getInstrumentation().targetContext,
                ByteArray(5_760) { (it / 1_920 + 1).toByte() },
                deviceFactory =
                    object : LiveVoiceAudioFactory {
                        override fun create(
                            scope: CoroutineScope,
                            onCapture: suspend (ByteArray) -> Boolean,
                            onFailure: (String) -> Unit,
                            onLevels: (Float, Float) -> Unit,
                        ): LiveVoiceAudio =
                            object : LiveVoiceAudio {
                                override fun start() = Unit

                                override fun stop() = Unit

                                override fun setMuted(muted: Boolean) = Unit

                                override fun tryPlay(bytes: ByteArray) = true

                                override fun position() = LivePlaybackPosition(0, 0, 0)

                                override fun clearPlayback() = Unit
                            }
                    },
                captureClockNanos = { (scheduler.currentTime + extraDelay) * 1_000_000 },
                reportFailureToTest = reportFailureToTest,
                captureDispatcher = dispatcher,
            )
        val audio =
            factory.create(
                scope,
                {
                    captured.add(it.copyOf())
                    accept
                },
                {},
                { _, _ -> },
            )

        fun frame() {
            val before = captured.size

            repeat(20) {
                scheduler.runCurrent()
                if (captured.size > before) return
                scheduler.advanceTimeBy(40)
            }
            error("Capture did not produce a frame")
        }

        fun runCurrent() {
            scheduler.runCurrent()
        }

        fun close() {
            audio.stop()
            scope.cancel()
            scheduler.runCurrent()
        }
    }
}
