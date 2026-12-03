package com.gaiaframework.gaia

import android.content.Intent
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.realtime.live.AndroidLiveVoiceAudioFactory
import com.gaiaframework.gaia.core.realtime.live.LiveVoiceAudio
import com.gaiaframework.gaia.core.ui.AudioPreviewPlayer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/** Local-only comparison of the same tone or bounded speech through live PCM and saved replay. */
@RunWith(AndroidJUnit4::class)
class NativeVoicePlaybackQualityTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun blockingCaptureLeavesTheMainCallOwnerResponsive() =
        runBlocking {
            compose.setContent { Text("GAIA muted microphone: main dispatcher responsiveness") }

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val captures = AtomicLong()
            val nonzero = AtomicLong()
            val failures = Collections.synchronizedList(mutableListOf<String>())
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            grantAcceptanceMicrophone()
            val audio =
                AndroidLiveVoiceAudioFactory(context).create(scope, { bytes ->
                    captures.incrementAndGet()
                    nonzero.addAndGet(bytes.count { it != 0.toByte() }.toLong())
                    bytes.fill(0)
                    true
                }, failures::add) { _, _ -> }
            try {
                withContext(Dispatchers.Main.immediate) {
                    audio.setMuted(true)
                    audio.start()
                }
                withTimeout(3_000) {
                    while (captures.get() < 3) delay(20)
                    withContext(Dispatchers.Main.immediate) { audio.position() }
                }

                assertTrue(captures.get() >= 3)
                assertEquals(0L, nonzero.get())
            } finally {
                withContext(Dispatchers.Main.immediate) { audio.stop() }
                scope.cancel()
            }

            assertTrue(failures.isEmpty())
        }

    @Test
    fun underrunDiagnosticSeparatesSubmissionDeviceDrainAndEofWithoutInventingMissingCounts() {
        assertEquals("source_submission", playbackDiagnosticStage(100, 80, 40, 144_000))
        assertEquals("pending_final_device_write", playbackDiagnosticStage(144_000, 143_520, 140_000, 144_000))
        assertEquals("device_drain", playbackDiagnosticStage(144_000, 144_000, 143_999, 144_000))
        assertEquals("eof_all_played", playbackDiagnosticStage(144_000, 144_000, 144_000, 144_000))
        assertEquals("unavailable", playbackDiagnosticStage(144_000, null, null, 144_000))
        assertNull(underrunEventDelta(null, 3))
        assertNull(underrunEventDelta(3, null))
        assertNull(underrunEventDelta(3, 1))
        assertNull(underrunEventDelta(-1, 3))
        assertEquals("unavailable", playbackDiagnosticStage(144_000, -1, 144_000, 144_000))
        assertEquals(2, underrunEventDelta(1, 3))
        assertEquals(0, underrunEventDelta(3, 3))
    }

    /** Local platform output, with no microphone, provider, packet pacing or application queue. */
    @Test
    fun comparePlatformSampleRates() =
        runBlocking {
            assumeTrue(InstrumentationRegistry.getArguments().getString("nativeAudioPlatform") == "true")
            compose.setContent { Text("GAIA local platform audio: 24 kHz, then 48 kHz") }

            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val context = instrumentation.targetContext

            for (rate in listOf(24_000, 48_000)) {
                val samples = rate * 6
                val pcm = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
                repeat(samples) { index ->
                    val envelope = min(1.0, min(index, samples - 1 - index) / (rate / 50.0))
                    pcm.putShort((sin(2 * PI * 440 * index / rate) * 3_000 * envelope).toInt().toShort())
                }

                val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                header.put("RIFF".toByteArray()).putInt(36 + pcm.capacity()).put("WAVEfmt ".toByteArray())
                header
                    .putInt(16)
                    .putShort(1)
                    .putShort(1)
                    .putInt(rate)
                    .putInt(rate * 2)
                header
                    .putShort(2)
                    .putShort(16)
                    .put("data".toByteArray())
                    .putInt(pcm.capacity())
                val wave = context.cacheDir.resolve("native-platform-$rate.wav")
                wave.outputStream().use {
                    it.write(header.array())
                    it.write(pcm.array())
                }

                val completed = CompletableDeferred<Unit>()
                val player = AudioPreviewPlayer(onCompleted = { completed.complete(Unit) })

                try {
                    instrumentation.sendStatus(0, Bundle().apply { putString("stream", "AUDIO_PLATFORM rate=$rate\n") })
                    instrumentation.runOnMainSync { player.toggle(wave.absolutePath) }
                    withTimeout(10_000) { completed.await() }
                    assertNull(player.error)
                } finally {
                    instrumentation.runOnMainSync { player.dispose() }
                    wave.delete()
                    pcm.array().fill(0)
                }
                delay(1_000)
            }
        }

    @Test
    fun compareLiveOutputAndReplay() =
        runBlocking {
            assumeTrue(InstrumentationRegistry.getArguments().getString("nativeAudioQuality") == "true")
            compose.setContent { Text("GAIA local audio comparison: live PCM, then saved replay") }

            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val context = instrumentation.targetContext
            val rate = 24_000
            val samples = rate * 6
            val pcm = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
            repeat(samples) { index ->
                val envelope = min(1.0, min(index, samples - 1 - index) / 480.0)
                pcm.putShort((sin(2 * PI * 440 * index / rate) * 3_000 * envelope).toInt().toShort())
            }

            val speechFixture = context.cacheDir.resolve("native-audio-quality-input.wav")
            val useSpeech = InstrumentationRegistry.getArguments().getString("nativeAudioQualitySpeech") == "true"
            val liveOnly = InstrumentationRegistry.getArguments().getString("nativeAudioQualityLiveOnly") == "true"

            require(!liveOnly || useSpeech) { "Independent-player comparison requires speech, not a generated tone." }

            val independentPlayer = InstrumentationRegistry.getArguments().getString("nativeAudioQualityIndependentPlayer") == "true"

            require(!independentPlayer || liveOnly) { "Independent-player comparison requires the single speech excerpt." }

            val playbackDiagnostics = InstrumentationRegistry.getArguments().getString("nativeAudioQualityPlaybackDiagnostics") == "true"

            require(!playbackDiagnostics || (liveOnly && useSpeech)) { "Playback diagnostics require the single local speech excerpt." }

            val diagnosticFile = context.cacheDir.resolve("native-audio-quality-playback-diagnostics.json")

            require(
                !playbackDiagnostics || !diagnosticFile.exists(),
            ) { "An earlier playback diagnostic must be retained before another run." }

            val bytes =
                if (useSpeech) {
                    val input = speechFixture.readBytes()

                    require(input.size == 44 + samples * 2) { "Expected exactly six seconds of normalized speech PCM." }

                    val format = ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN)

                    require(String(input, 0, 4) == "RIFF" && String(input, 8, 4) == "WAVE" && String(input, 36, 4) == "data")
                    require(format.getShort(20).toInt() == 1 && format.getShort(22).toInt() == 1)
                    require(format.getInt(24) == rate && format.getShort(34).toInt() == 16)

                    val decoded = ByteBuffer.wrap(input, 44, input.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    var peak = 0

                    while (decoded.hasRemaining()) peak = maxOf(peak, abs(decoded.get().toInt()))

                    require(peak >= 128) { "Speech fixture contains no audible signal." }
                    input.copyOfRange(44, input.size)
                } else {
                    pcm.array()
                }
            val wave = context.cacheDir.resolve("native-audio-quality.wav")
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray()).putInt(36 + bytes.size).put("WAVEfmt ".toByteArray())
            header
                .putInt(16)
                .putShort(1)
                .putShort(1)
                .putInt(rate)
                .putInt(rate * 2)
            header
                .putShort(2)
                .putShort(16)
                .put("data".toByteArray())
                .putInt(bytes.size)
            wave.outputStream().use {
                it.write(header.array())
                it.write(bytes)
            }

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            var failure: String? = null
            val live = AndroidLiveVoiceAudioFactory(context).create(scope, { true }, { failure = it }, { _, _ -> })
            val playbackProbe = if (playbackDiagnostics) LocalPlaybackUnderrunProbe(live, scope, samples) else null
            val replayDone = CompletableDeferred<Unit>()
            val replay = AudioPreviewPlayer(onCompleted = { replayDone.complete(Unit) })

            fun stage(name: String) = instrumentation.sendStatus(0, Bundle().apply { putString("stream", "AUDIO_QUALITY $name\n") })

            try {
                stage("live_pcm_start")
                live.setMuted(true)
                live.start()
                playbackProbe?.start()
                val started = System.nanoTime()
                var offset = 0

                while (offset < bytes.size) {
                    val end = min(offset + 960, bytes.size)
                    live.play(bytes.copyOfRange(offset, end))
                    offset = end
                    playbackProbe?.submittedFrames?.set(offset / 2L)
                    val wait = offset / 48L - (System.nanoTime() - started) / 1_000_000
                    delay(wait.coerceAtLeast(1))
                }
                playbackProbe?.record("all_source_submitted")
                withTimeout(5_000) { while (live.position().playedSamples < samples) delay(20) }
                playbackProbe?.record("all_played_before_stop")

                assertEquals(0L, live.position().discardedSamples)
                assertNull(failure)
                playbackProbe?.stopRequested?.set(true)
                playbackProbe?.record("immediately_before_stop")
                live.stop()
                playbackProbe?.record("after_stop")
                playbackProbe?.save(diagnosticFile)

                if (playbackProbe != null) stage("playback_diagnostics_saved_events_not_frames")
                if (!liveOnly) {
                    delay(1_000)
                    stage("saved_replay_start")
                    instrumentation.runOnMainSync { replay.toggle(wave.absolutePath) }
                    withTimeout(10_000) { replayDone.await() }
                    assertNull(replay.error)
                }

                if (independentPlayer) {
                    delay(1_000)
                    val shared = context.cacheDir.resolve("media_exports/native-local-comparison.wav")

                    require(!shared.exists()) { "An earlier comparison file must be reconciled first." }
                    shared.parentFile?.mkdirs()
                    wave.copyTo(shared)

                    var grantedUri: Uri? = null

                    try {
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", shared)
                        grantedUri = uri
                        stage("independent_youtube_music_start")
                        instrumentation.runOnMainSync {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW)
                                    .setClassName(
                                        "com.google.android.apps.youtube.music",
                                        "com.google.android.apps.youtube.music.audiopreview.AudioPreviewPlayerActivity",
                                    ).setDataAndType(uri, "audio/wav")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
                            )
                        }
                        delay(8_000)
                    } finally {
                        grantedUri?.let { context.revokeUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                        shared.delete()
                    }
                }
                stage("complete_physical_quality_requires_listening")
            } finally {
                playbackProbe?.stopRequested?.set(true)
                live.stop()
                playbackProbe?.save(diagnosticFile)
                scope.cancel()
                instrumentation.runOnMainSync { replay.dispose() }
                wave.delete()

                if (useSpeech) speechFixture.delete()
                bytes.fill(0)
            }
        }
}

/** Test-only app-field access; all Android framework reads use public AudioTrack getters. */
private class LocalPlaybackUnderrunProbe(
    live: LiveVoiceAudio,
    private val scope: CoroutineScope,
    private val totalFrames: Int,
) {
    val submittedFrames = AtomicLong()
    val stopRequested = AtomicBoolean()
    private val saved = AtomicBoolean()
    private val rows = Collections.synchronizedList(mutableListOf<JSONObject>())
    private var sampler: Job? = null

    @Volatile private var periodicLimitReached = false
    private val playback = runCatching { ownField(live.javaClass, "playback").get(live) }.getOrNull()
    private val fields =
        runCatching {
            val owner = checkNotNull(playback)
            listOf("gate", "player", "written", "generation").associateWith { ownField(owner.javaClass, it) }
        }.getOrNull()

    fun start() {
        record("after_start_before_submit")
        sampler =
            scope.launch(Dispatchers.IO) {
                repeat(600) {
                    delay(20)
                    record("periodic")
                }
                periodicLimitReached = true
            }
    }

    fun record(marker: String) {
        val started = SystemClock.elapsedRealtimeNanos()
        val cpuStarted = Debug.threadCpuTimeNanos()
        val row =
            JSONObject()
                .put("marker", marker)
                .put("readStartedAtElapsedNs", started)
                .put("submittedFrames", submittedFrames.get())
                .put("stopRequested", stopRequested.get())

        for (field in listOf(
            "audioTrackUnderrunEvents",
            "devicePlayedFrames",
            "deviceWrittenFrames",
            "writtenFramesAtReadStart",
            "sampleRate",
            "bufferSizeInFrames",
            "playState",
            "trackIdentity",
            "generation",
        )) {
            row.put(field, JSONObject.NULL)
        }

        val result =
            runCatching {
                val owner = checkNotNull(playback)
                val available = checkNotNull(fields)
                val gate = checkNotNull(available.getValue("gate").get(owner))
                val state =
                    synchronized(gate) {
                        Triple(
                            available.getValue("player").get(owner) as? AudioTrack,
                            available.getValue("written").getLong(owner),
                            available.getValue("generation").getLong(owner),
                        )
                    }

                val track = state.first

                if (track == null) {
                    row.put("available", false).put("unavailableReason", "player_unavailable")
                } else {
                    // Never hold the application's write gate around native/framework getters.
                    val events = track.underrunCount
                    val played = track.playbackHeadPosition.toLong() and 0xffff_ffffL
                    val rate = track.sampleRate
                    val frames = track.bufferSizeInFrames
                    val playState = track.playState

                    require(events >= 0 && state.second >= 0 && rate > 0 && frames > 0)

                    val writtenAtCompletion =
                        synchronized(gate) {
                            if (available.getValue("player").get(owner) === track &&
                                available.getValue("generation").getLong(owner) == state.third
                            ) {
                                available.getValue("written").getLong(owner)
                            } else {
                                null
                            }
                        }

                    if (writtenAtCompletion != null) {
                        row
                            .put("available", true)
                            .put("audioTrackUnderrunEvents", events)
                            .put(
                                "devicePlayedFrames",
                                played,
                            ).put("deviceWrittenFrames", writtenAtCompletion)
                            .put("writtenFramesAtReadStart", state.second)
                            .put("sampleRate", rate)
                            .put("bufferSizeInFrames", frames)
                            .put("playState", playState)
                            .put("trackIdentity", System.identityHashCode(track))
                            .put("generation", state.third)
                    } else {
                        row.put("available", false).put("unavailableReason", "player_retired_during_read")
                    }
                }
            }

        if (result.isFailure) row.put("available", false).put("unavailableReason", "app_field_or_public_getter_unavailable")

        val written = if (row.optBoolean("available")) row.getLong("deviceWrittenFrames") else null
        val played = if (row.optBoolean("available")) row.getLong("devicePlayedFrames") else null
        row
            .put("progressStage", playbackDiagnosticStage(row.getLong("submittedFrames"), written, played, totalFrames))
            .put("readCompletedAtElapsedNs", SystemClock.elapsedRealtimeNanos())
            .put("readThreadCpuNs", Debug.threadCpuTimeNanos() - cpuStarted)
        rows.add(row)
    }

    suspend fun save(destination: java.io.File) {
        if (!saved.compareAndSet(false, true)) return
        sampler?.cancelAndJoin()

        val observations = synchronized(rows) { rows.toList().sortedBy { it.getLong("readStartedAtElapsedNs") } }
        var previous: JSONObject? = null

        for (row in observations) {
            val before = previous
            val sameTrack =
                before?.optBoolean("available") == true &&
                    row.optBoolean("available") &&
                    before.optInt("trackIdentity") == row.optInt("trackIdentity") &&
                    before.optLong("generation") == row.optLong("generation")
            val delta =
                if (sameTrack) {
                    underrunEventDelta(
                        before?.getInt("audioTrackUnderrunEvents"),
                        row.getInt("audioTrackUnderrunEvents"),
                    )
                } else {
                    null
                }
            row
                .put("underrunEventDelta", delta ?: JSONObject.NULL)
                .put("deltaMayCrossProgressBoundary", before?.optString("progressStage") != row.optString("progressStage"))
            previous = row
        }

        val report =
            JSONObject()
                .put("observations", JSONArray(observations))
                .put("totalSourceFrames", totalFrames)
                .put("periodicIntervalMs", 20)
                .put("maximumPeriodicSamples", 600)
                .put("periodicLimitReached", periodicLimitReached)
                .put("availableSamples", observations.count { it.optBoolean("available") })
                .put(
                    "maximumReadWallUs",
                    observations.maxOfOrNull { (it.getLong("readCompletedAtElapsedNs") - it.getLong("readStartedAtElapsedNs")) / 1_000 }
                        ?: JSONObject.NULL,
                ).put(
                    "totalReadWallUs",
                    observations.sumOf {
                        (it.getLong("readCompletedAtElapsedNs") - it.getLong("readStartedAtElapsedNs")) /
                            1_000
                    },
                ).put("maximumReadThreadCpuUs", observations.maxOfOrNull { it.getLong("readThreadCpuNs") / 1_000 } ?: JSONObject.NULL)
                .put("totalReadThreadCpuUs", observations.sumOf { it.getLong("readThreadCpuNs") / 1_000 })
                .put("underrunUnit", "AudioTrack_underrun_EVENTS_not_AudioFlinger_FRAMES")
                .put("appTrackGainDb", JSONObject.NULL)
                .put("appTrackGainDbAvailability", "not_exposed_by_public_AudioTrack")
                .put("audioFlingerUnderrunFrames", JSONObject.NULL)
                .put(
                    "boundary",
                    "Sampled public AudioTrack counters; timing intervals can cross progress boundaries. No PCM, mic, URL, gain or buffer change. Observer workload differs from baseline and cannot establish audibility.",
                )
        withContext(Dispatchers.IO) { destination.writeText(report.toString(), Charsets.UTF_8) }
    }

    private fun ownField(
        owner: Class<*>,
        name: String,
    ) = owner.getDeclaredField(name).apply { isAccessible = true }
}

private fun playbackDiagnosticStage(
    submitted: Long,
    written: Long?,
    played: Long?,
    total: Int,
): String =
    when {
        written == null || played == null || written < 0 || played < 0 || submitted < 0 || total <= 0 -> "unavailable"
        submitted < total -> "source_submission"
        written < total -> "pending_final_device_write"
        played < total -> "device_drain"
        else -> "eof_all_played"
    }

private fun underrunEventDelta(
    previous: Int?,
    current: Int?,
): Int? = if (previous == null || current == null || previous < 0 || current < previous) null else current - previous
