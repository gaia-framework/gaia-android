package com.gaiaframework.gaia.core.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.ui.voice.VoiceRecordingPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class VoiceRecordingFailureTest {
    @Test
    fun missingRecordingReportsFailureWithoutCompletingThePlaylist() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val failed = CountDownLatch(1)
        val failures = AtomicInteger()
        val completions = AtomicInteger()
        var player: VoiceRecordingPlayer? = null

        try {
            instrumentation.runOnMainSync {
                val current = VoiceRecordingPlayer(context)
                player = current
                val missing = context.cacheDir.resolve("missing-${UUID.randomUUID()}.wav")
                current.toggle(
                    missing.toURI().toString(),
                    onCompleted = { completions.incrementAndGet() },
                    onFailed = {
                        failures.incrementAndGet()
                        failed.countDown()
                    },
                )
            }

            assertTrue("A native source failure must be reported", failed.await(10, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                val current = checkNotNull(player)

                assertFalse(current.preparing)
                assertFalse(current.playing)
                assertNotNull(current.error)
            }

            assertEquals(1, failures.get())
            assertEquals(0, completions.get())
        } finally {
            instrumentation.runOnMainSync { player?.dispose() }
        }
    }
}
