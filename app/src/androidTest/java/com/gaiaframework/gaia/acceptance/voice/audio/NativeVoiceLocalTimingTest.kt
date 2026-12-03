package com.gaiaframework.gaia

import android.os.Bundle
import android.os.Debug
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.realtime.live.AndroidLiveVoiceAudioFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import kotlin.math.PI
import kotlin.math.sin

/** Provider-free, paced local output baseline. Timing and completion do not certify audibility. */
@RunWith(AndroidJUnit4::class)
class NativeVoiceLocalTimingTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun pacedOutputRetainsPlaybackAndPositionTiming() =
        runBlocking {
            compose.setContent { Text("GAIA provider-free local output timing") }

            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val failures = Collections.synchronizedList(mutableListOf<String>())
            val play = NativeVoiceCallTiming()
            val position = NativeVoiceCallTiming()
            grantAcceptanceMicrophone()
            val audio =
                AndroidLiveVoiceAudioFactory(instrumentation.targetContext)
                    .create(scope, { true }, failures::add) { _, _ -> }
            var expected = 0L

            try {
                audio.setMuted(true)
                audio.start()
                repeat(200) { frame ->
                    val bytes = ByteBuffer.allocate(1_920).order(ByteOrder.LITTLE_ENDIAN)
                    repeat(960) { sample ->
                        bytes.putShort((sin(2 * PI * 440 * (frame * 960 + sample) / 24_000) * 3_000).toInt().toShort())
                    }

                    val started = System.nanoTime()
                    val cpu = Debug.threadCpuTimeNanos()
                    audio.play(bytes.array())
                    play.record(System.nanoTime() - started, Debug.threadCpuTimeNanos() - cpu)
                    expected += 960
                    val query = System.nanoTime()
                    val queryCpu = Debug.threadCpuTimeNanos()
                    audio.position()
                    position.record(System.nanoTime() - query, Debug.threadCpuTimeNanos() - queryCpu)
                    delay(40)
                }
                withTimeout(5_000) { while (audio.position().playedSamples < expected) delay(20) }

                assertTrue(failures.isEmpty())
                assertEquals(0L, audio.position().discardedSamples)
                instrumentation.sendStatus(
                    0,
                    Bundle().apply {
                        putString("stream", "LOCAL_AUDIO_TIMING expected=$expected;play=${play.summary()};position=${position.summary()}\n")
                    },
                )
            } finally {
                audio.stop()
                scope.cancel()
            }
        }
}
