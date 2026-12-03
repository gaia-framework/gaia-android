package com.gaiaframework.gaia

import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkTranscriptionRepository
import com.gaiaframework.gaia.core.domain.features.TranscriptTurns
import com.gaiaframework.gaia.core.model.TranscriptionAudio
import com.gaiaframework.gaia.core.model.TranscriptionOptions
import com.gaiaframework.gaia.core.network.TranscriptionApi
import com.gaiaframework.gaia.core.network.auth.WebSocketRenewalApi
import com.gaiaframework.gaia.core.realtime.SocketAuthorizationFactory
import com.gaiaframework.gaia.core.realtime.transcription.NetworkLiveTranscriptionFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Provider calls with an explicit short synthetic fixture. Never opens microphone or speakers. */
class TranscriptionLiveAcceptanceTest {
    @Before fun optIn() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("gaiaTranscriptionLive") == "true")
    }

    @Test fun fileAndStreamingFileReturnTheSyntheticSentence() =
        runBlocking {
            SignedInDevelopmentFixture().use { fixture ->
                fixture.awaitSignIn()
                val repository = repository(fixture)
                val capabilities = repository.capabilities()
                val model = capabilities.models.first { it.id == capabilities.fileDefault }
                val audio = TranscriptionAudio("synthetic.wav", "audio/wav", payload("wav"), 5.1)
                for (stream in listOf(false, true).filter { if (it) "file-stream" in model.modes else "file" in model.modes }) {
                    val result = withTimeout(120_000) { repository.transcribe(audio, TranscriptionOptions(model.id), stream).last() }
                    assertSentence(result.text)
                }
            }
        }

    @Test fun pacedLivePcmFinalizesWithoutMicrophoneCapture() =
        runBlocking {
            SignedInDevelopmentFixture().use { fixture ->
                fixture.awaitSignIn()
                val capabilities = repository(fixture).capabilities()
                val model = capabilities.models.first { it.id == capabilities.liveDefault }
                val authorization =
                    SocketAuthorizationFactory(fixture.sessions, fixture.retrofit.create(WebSocketRenewalApi::class.java), fixture.json)
                val factory = NetworkLiveTranscriptionFactory(fixture.configuration, authorization, fixture.client, fixture.json)
                coroutineScope {
                    val socket = factory.connect(this)
                    val configured = CompletableDeferred<Unit>()
                    val stopped = CompletableDeferred<Boolean>()
                    val turns = TranscriptTurns()
                    val reader =
                        launch {
                            socket.events.collect { event ->
                                check(event.type != "transcription.failure") { "The provider rejected live transcription." }
                                turns.accept(event)
                                if (event.type == "transcription.configured") configured.complete(Unit)
                                if (event.type == "transcription.stopped") stopped.complete(event.complete == true)
                            }
                        }
                    try {
                        socket.configure(TranscriptionOptions(model.id))
                        withTimeout(30_000) { configured.await() }
                        val pcm = payload("pcm")
                        var offset = 0
                        while (offset < pcm.size) {
                            val end = minOf(offset + capabilities.limits.maxFrameBytes.coerceAtMost(4_800) / 2 * 2, pcm.size)
                            socket.audio(pcm.copyOfRange(offset, end))
                            delay((end - offset) * 1_000L / 48_000)
                            offset = end
                        }
                        socket.finalizeInput()
                        assertTrue(withTimeout(120_000) { stopped.await() })
                        assertFalse(turns.provisional)
                        assertSentence(turns.result().text)
                    } finally {
                        socket.close()
                        reader.cancel()
                    }
                }
            }
        }

    private fun repository(fixture: SignedInDevelopmentFixture) =
        NetworkTranscriptionRepository(
            fixture.retrofit.create(TranscriptionApi::class.java),
            fixture.client,
            fixture.configuration,
            fixture.json,
        )

    private fun payload(extension: String): ByteArray {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.getExternalFilesDir(null), "parity-validation.$extension")
        require(file.length() in 1..1_000_000) { "Supply the documented five-second synthetic fixture." }
        return file.readBytes()
    }

    private fun assertSentence(text: String) {
        assertTrue("Expected the synthetic arithmetic sentence.", text.contains("sixty", true) || "63" in text)
    }
}
