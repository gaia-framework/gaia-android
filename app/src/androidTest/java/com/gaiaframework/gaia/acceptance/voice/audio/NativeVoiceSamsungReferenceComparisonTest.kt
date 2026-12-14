@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.gaiaframework.gaia

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.realtime.live.AndroidLiveVoiceAudioFactory
import com.gaiaframework.gaia.core.realtime.live.LiveAudioPlayback
import com.gaiaframework.gaia.core.realtime.live.LiveKitVoiceAudio
import com.gaiaframework.gaia.core.ui.AudioPreviewPlayer
import io.livekit.android.room.Room
import io.livekit.android.room.track.LocalAudioTrack
import io.livekit.android.room.track.RemoteAudioTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** One fixed source, three manually released sounds. No account/provider session is created. */
@RunWith(AndroidJUnit4::class)
class NativeVoiceSamsungReferenceComparisonTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun compareCloudPcmAndMedia() =
        runBlocking {
            val args = InstrumentationRegistry.getArguments()
            assumeTrue(args.getString("nativeSamsungReference") == "true")
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val wave = context.cacheDir.resolve("native-samsung-reference-input.wav")

            check(!context.cacheDir.resolve("native-samsung-reference-phases.json").exists()) { "Retain prior phase receipt first" }

            val pcm = NativeReferencePolicy.requireSource(wave.readBytes())
            val bridge = ReferenceBridge(NativeReferencePolicy.requireBridge(checkNotNull(args.getString("nativeSamsungReferenceBridge"))))

            compose.setContent { Text("GAIA reference comparison: each sound waits for separate human readiness") }

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

            try {
                withTimeout(720_000) {
                    cloud(context, scope, bridge)
                    bridge.awaitPhase("local-pcm")
                    stage("local_pcm_start")
                    localPcm(context, scope, pcm)
                    bridge.post("/done/local-pcm")
                    bridge.awaitPhase("media")
                    stage("media_start")
                    media(context, wave)
                    bridge.post("/done/media")
                    stage("complete_listening_required")
                }
            } finally {
                withContext(NonCancellable) { bridge.abort() }
                bridge.close()
                scope.cancel()
                pcm.fill(0)
                wave.delete()
            }
        }

    @Test
    fun compareLocalPcmAndMedia() =
        runBlocking {
            val args = InstrumentationRegistry.getArguments()
            assumeTrue(args.getString("nativeSamsungLocalReference") == "true")
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val wave = context.cacheDir.resolve("native-samsung-reference-input.wav")

            check(!context.cacheDir.resolve("native-samsung-reference-phases.json").exists())

            val pcm = NativeReferencePolicy.requireSource(wave.readBytes())
            val bridge = ReferenceBridge(NativeReferencePolicy.requireBridge(checkNotNull(args.getString("nativeSamsungReferenceBridge"))))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

            compose.setContent { Text("GAIA local reference: separate readiness before each sound") }

            try {
                withTimeout(720_000) {
                    bridge.awaitPhase("local-pcm")
                    stage("local_pcm_start")
                    speakerPcm(context, scope, pcm)
                    bridge.post("/done/local-pcm")
                    bridge.awaitPhase("media")
                    stage("media_start")
                    media(context, wave)
                    bridge.post("/done/media")
                    stage("complete_listening_required")
                }
            } finally {
                withContext(NonCancellable) { bridge.abort() }
                bridge.close()
                scope.cancel()
                pcm.fill(0)
                wave.delete()
            }
        }

    /** Two retained waveforms through the same production player; no capture factory or room. */
    @Test
    fun compareRetainedCloudDecodedAndOriginalPcm() =
        runBlocking {
            val args = InstrumentationRegistry.getArguments()
            assumeTrue(args.getString("nativeSamsungDecodedReference") == "true")
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val phasesFile = context.cacheDir.resolve("native-samsung-decoded-reference-phases.json")

            check(!phasesFile.exists()) { "Preserve the prior paired-phase receipt first" }

            val files =
                listOf("original", "decoded").associateWith { phase ->
                    context.cacheDir.resolve("native-samsung-$phase-input.wav")
                }
            val sources = files.mapValues { (phase, file) -> NativeReferencePolicy.requirePairedSource(file.readBytes(), phase) }
            val bridge = ReferenceBridge(NativeReferencePolicy.requireBridge(checkNotNull(args.getString("nativeSamsungReferenceBridge"))))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

            compose.setContent { Text("Retained reference: each local sound waits for separate Ready") }

            try {
                withTimeout(720_000) {
                    for (phase in listOf("original", "decoded")) {
                        val released = bridge.awaitPhase(phase)

                        check(released.getString("sourceSha256") == NativeReferencePolicy.pairedHash(phase))
                        stage("paired_${phase}_start")
                        pairedSpeakerPcm(context, scope, sources.getValue(phase), phase, phasesFile)
                        bridge.post("/done/$phase")
                    }
                    stage("paired_complete_listening_required")
                }
            } finally {
                withContext(NonCancellable) { bridge.abort() }
                bridge.close()
                scope.cancel()
                sources.values.forEach { it.fill(0) }
                files.values.forEach { it.delete() }
            }
        }

    /** One retained decoded excerpt, with its own readiness and receipt; never replays original. */
    @Test
    fun playRetainedCloudDecodedPcm() =
        runBlocking {
            val args = InstrumentationRegistry.getArguments()
            assumeTrue(args.getString("nativeSamsungDecodedOnly") == "true")
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val wave = context.cacheDir.resolve("native-samsung-decoded-only-input.wav")
            val phasesFile = context.cacheDir.resolve("native-samsung-decoded-only-phases.json")

            check(!phasesFile.exists()) { "Preserve the prior decoded-only receipt first" }

            val pcm = NativeReferencePolicy.requirePairedSource(wave.readBytes(), "decoded")
            val bridge = ReferenceBridge(NativeReferencePolicy.requireBridge(checkNotNull(args.getString("nativeSamsungReferenceBridge"))))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

            compose.setContent { Text("Retained Cloud decoded excerpt: waiting for fresh Ready") }

            try {
                val released = withTimeout(1_800_000) { bridge.awaitPhase("decoded") }

                check(released.getString("sourceSha256") == NativeReferencePolicy.pairedHash("decoded"))
                stage("decoded_only_start")
                pairedSpeakerPcm(context, scope, pcm, "decoded", phasesFile)
                bridge.post("/done/decoded")
                stage("decoded_only_complete_listening_required")
            } finally {
                withContext(NonCancellable) { bridge.abort() }
                bridge.close()
                scope.cancel()
                pcm.fill(0)
                wave.delete()
            }
        }

    private suspend fun pairedSpeakerPcm(
        context: Context,
        scope: CoroutineScope,
        pcm: ByteArray,
        phase: String,
        receipt: File,
    ) {
        check(Build.VERSION.SDK_INT >= 31)

        val manager = context.getSystemService(AudioManager::class.java)
        val previousDevice = manager.communicationDevice
        val previousMode = manager.mode
        val speaker = manager.availableCommunicationDevices.single { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        val failure = AtomicReference<String?>()
        val focus =
            AudioFocusRequest
                .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build())
                .setOnAudioFocusChangeListener { if (it < 0) failure.set("Paired playback lost focus") }
                .build()
        var ownsFocus = false
        // Direct use of the actual production PCM player avoids constructing any microphone.
        val player = LiveAudioPlayback(scope, failure::set) { }

        try {
            check(manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            ownsFocus = true
            manager.mode = AudioManager.MODE_IN_COMMUNICATION
            check(manager.setCommunicationDevice(speaker))
            withTimeout(2_000) {
                while (manager.communicationDevice?.type != android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) delay(20)
            }
            requirePairedRoute(manager)
            withTimeout(12_000) {
                player.start()
                val started = System.nanoTime()
                var offset = 0

                while (offset < pcm.size) {
                    check(failure.get() == null)
                    requirePairedRoute(manager)

                    val end = minOf(offset + 960, pcm.size)
                    check(player.tryPlay(pcm.copyOfRange(offset, end)))
                    offset = end
                    delay((offset / 48L - (System.nanoTime() - started) / 1_000_000).coerceAtLeast(1))
                }

                while (player.position().playedSamples < 144_000) {
                    check(failure.get() == null)
                    requirePairedRoute(manager)
                    delay(20)
                }
            }

            assertEquals(0L, player.position().discardedSamples)
            assertNull(failure.get())

            val rows = if (receipt.exists()) JSONArray(receipt.readText()) else JSONArray()
            rows.put(
                JSONObject()
                    .put("phase", phase)
                    .put("sourceSha256", NativeReferencePolicy.pairedHash(phase))
                    .put("rate", 24_000)
                    .put("sourceFrames", 144_000)
                    .put("playedFrames", player.position().playedSamples)
                    .put("discardedFrames", player.position().discardedSamples)
                    .put("mode", manager.mode)
                    .put("communicationDeviceType", manager.communicationDevice?.type)
                    .put("callVolume", manager.getStreamVolume(AudioManager.STREAM_VOICE_CALL))
                    .put("mediaVolume", manager.getStreamVolume(AudioManager.STREAM_MUSIC))
                    .put("boundary", "Production PCM player counter, not hardware capture or human verdict"),
            )
            receipt.writeText(rows.toString())
        } finally {
            try {
                player.clear()
            } finally {
                try {
                    if (previousDevice ==
                        null
                    ) {
                        manager.clearCommunicationDevice()
                    } else {
                        check(manager.setCommunicationDevice(previousDevice))
                    }
                } finally {
                    try {
                        manager.mode = previousMode
                    } finally {
                        if (ownsFocus) manager.abandonAudioFocusRequest(focus)
                    }
                }
            }
        }
    }

    private fun requirePairedRoute(manager: AudioManager) {
        check(manager.mode == AudioManager.MODE_IN_COMMUNICATION)
        check(manager.communicationDevice?.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        check(manager.getStreamVolume(AudioManager.STREAM_VOICE_CALL) == 7)
        check(manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 15)
    }

    private suspend fun speakerPcm(
        context: Context,
        scope: CoroutineScope,
        pcm: ByteArray,
    ) {
        check(Build.VERSION.SDK_INT >= 31)

        val manager = context.getSystemService(AudioManager::class.java)
        val previous = manager.communicationDevice
        val speaker = manager.availableCommunicationDevices.single { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }

        try {
            check(manager.setCommunicationDevice(speaker))
            withTimeout(2_000) {
                while (manager.communicationDevice?.type != android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) delay(20)
            }
            localPcm(context, scope, pcm)
        } finally {
            if (previous == null) manager.clearCommunicationDevice() else check(manager.setCommunicationDevice(previous))
        }
    }

    private suspend fun cloud(
        context: Context,
        scope: CoroutineScope,
        bridge: ReferenceBridge,
    ) {
        check(!context.cacheDir.resolve("native-rtc-output.wav").exists()) { "Retain prior decoded reference first" }
        check(!context.cacheDir.resolve("native-samsung-reference-rtc.json").exists()) { "Retain prior RTC metadata first" }
        check(!context.cacheDir.resolve("native-rtc-output.json").exists()) { "Retain prior decoded metadata first" }

        val admission = bridge.awaitPhase("cloud")
        val grant = admission.getJSONObject("grant")

        require(admission.getString("sourceSha256") == NativeReferencePolicy.SOURCE_SHA)
        NativeReferencePolicy.requireGrant(
            grant.getString("url"),
            grant.getString("room"),
            grant.getString("identity"),
            grant.getString("assistantIdentity"),
            grant.getInt("mediaGeneration"),
            grant.getString("assistantTrack") to grant.getString("microphoneTrack"),
        )

        val failure = AtomicBoolean(false)
        val room = AtomicReference<Room?>()
        val rtc = NativeVoiceRtcAudioProbe.factory(context, observeRoom = { room.set(it) }).create(scope, {}, { failure.set(true) })
        val monitor =
            scope.launch {
                while (true) {
                    room.get()?.localParticipant?.trackPublications?.values?.forEach { publication ->
                        val track = publication.track as? LocalAudioTrack

                        if (runCatching { NativeReferencePolicy.requireMuted(track?.enabled ?: false) }.isFailure) {
                            track?.enabled = false
                            failure.set(true)
                            rtc.stop()
                        }
                    }
                    delay(20)
                }
            }
        try {
            rtc.controls(false, true, true)
            rtc.connect(Json.parseToJsonElement(admission.toString()).jsonObject)
            check(!failure.get()) { "Muted reference admission failed" }
            requirePreparedMicrophone(checkNotNull(room.get()), grant.getString("microphoneTrack"))
            rtc.controls(true, true, false)
            recordLevels(context, "cloud", 48_000)
            bridge.post("/cloud/ready", JSONObject().put("room", grant.getString("room")).put("identity", grant.getString("identity")))
            stage("cloud_reference_start")
            awaitCloud(rtc, failure, bridge)
            recordRtc(context, checkNotNull(room.get()), rtc)
            requirePreparedMicrophone(checkNotNull(room.get()), grant.getString("microphoneTrack"))
            monitor.cancelAndJoin()
            check(!failure.get())
            rtc.controls(false, true, true)
            rtc.stop()
            NativeVoiceRtcAudioProbe.save()
            verifyDecoded(context)
            bridge.post("/cloud/done")
            stage("cloud_complete_room_retired_sdk_callback_not_hardware_capture")
        } finally {
            withContext(NonCancellable) {
                monitor.cancelAndJoin()
                rtc.controls(false, true, true)
                rtc.stop()
                NativeVoiceRtcAudioProbe.save()
            }
        }
    }

    private fun requirePreparedMicrophone(
        room: Room,
        expectedName: String,
    ) {
        val publication =
            room.localParticipant.trackPublications.values
                .single { it.track is LocalAudioTrack }
        check(publication.name == expectedName) { "Reference microphone identity differs" }
        NativeReferencePolicy.requireMuted((publication.track as LocalAudioTrack).enabled)
    }

    private suspend fun awaitCloud(
        rtc: LiveKitVoiceAudio,
        failure: AtomicBoolean,
        bridge: ReferenceBridge,
    ) = withTimeout(30_000) {
        while (true) {
            check(!failure.get()) { "Reference privacy or RTC failure" }
            check(rtc.playback() != null) { "Admitted reference receiver lost" }

            if (bridge.get("/cloud/complete").optBoolean("complete")) break
            delay(100)
        }

        check(!failure.get())
    }

    private suspend fun recordRtc(
        context: Context,
        room: Room,
        rtc: LiveKitVoiceAudio,
    ) {
        val value = JSONObject(checkNotNull(rtc.playback()).toString())
        val codecs = JSONArray()
        room.remoteParticipants.values.forEach { participant ->
            participant.trackPublications.values.forEach { publication ->
                val track = publication.track as? RemoteAudioTrack
                track?.getRTCStats()?.statsMap?.values?.filter { it.type == "codec" }?.forEach { stat ->
                    val codec = JSONObject()
                    listOf("mimeType", "clockRate", "channels", "payloadType").forEach { name ->
                        stat.members[name]?.let { codec.put(name, it) }
                    }
                    codecs.put(codec)
                }
            }
        }
        value.put("codecs", codecs).put("boundary", "SDK receiver counters and codec metadata; not measured encoder bitrate or audibility")
        context.cacheDir.resolve("native-samsung-reference-rtc.json").writeText(value.toString())
    }

    private fun verifyDecoded(context: Context) {
        val report = JSONObject(context.cacheDir.resolve("native-rtc-output.json").readText())

        check(!report.getBoolean("truncated") && !report.getBoolean("unsupportedFormat"))
        check(report.getInt("sampleRate") == 48_000 && report.getInt("channels") == 1)

        val decoded = context.cacheDir.resolve("native-rtc-output.wav").readBytes()
        val samples =
            java.nio.ByteBuffer
                .wrap(decoded, 44, decoded.size - 44)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .asShortBuffer()
        var peak = 0

        while (samples.hasRemaining()) peak = maxOf(peak, kotlin.math.abs(samples.get().toInt()))
        decoded.fill(0)

        check(peak >= 128) { "Only readiness silence observed; reference alignment still required" }
        check(report.getInt("bytes") >= 6 * 48_000 * 2) { "Decoded callback span shorter than source; alignment still required" }
    }

    private suspend fun localPcm(
        context: Context,
        scope: CoroutineScope,
        pcm: ByteArray,
    ) {
        var failure: String? = null
        val live = AndroidLiveVoiceAudioFactory(context).create(scope, { true }, { failure = it }, { _, _ -> })

        try {
            live.setMuted(true)
            live.start()
            recordLevels(context, "local-pcm", 24_000)
            val started = System.nanoTime()
            var offset = 0

            while (offset < pcm.size) {
                val end = minOf(offset + 960, pcm.size)
                live.play(pcm.copyOfRange(offset, end))
                offset = end
                delay((offset / 48L - (System.nanoTime() - started) / 1_000_000).coerceAtLeast(1))
            }
            withTimeout(5_000) { while (live.position().playedSamples < 144_000) delay(20) }

            assertEquals(0L, live.position().discardedSamples)
            assertNull(failure)
        } finally {
            live.stop()
        }
    }

    private suspend fun media(
        context: Context,
        wave: File,
    ) {
        val done = CompletableDeferred<Unit>()
        val player = AudioPreviewPlayer(onCompleted = { done.complete(Unit) })
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        try {
            instrumentation.runOnMainSync { player.toggle(wave.absolutePath) }
            recordLevels(context, "media", 24_000)
            withTimeout(10_000) { done.await() }
            assertNull(player.error)
        } finally {
            instrumentation.runOnMainSync { player.dispose() }
        }
    }

    private fun recordLevels(
        context: Context,
        phase: String,
        rate: Int,
    ) {
        val manager = context.getSystemService(AudioManager::class.java)
        val file = context.cacheDir.resolve("native-samsung-reference-phases.json")
        val rows = if (file.exists()) JSONArray(file.readText()) else JSONArray()
        val row =
            JSONObject()
                .put("phase", phase)
                .put("elapsedRealtimeMs", SystemClock.elapsedRealtime())
                .put("sourceSha256", NativeReferencePolicy.SOURCE_SHA)
                .put("rate", rate)
                .put("mode", manager.mode)
        listOf("call" to AudioManager.STREAM_VOICE_CALL, "media" to AudioManager.STREAM_MUSIC).forEach { (name, stream) ->
            val level = manager.getStreamVolume(stream)
            row.put("${name}Volume", level).put("${name}MaxVolume", manager.getStreamMaxVolume(stream))

            if (Build.VERSION.SDK_INT >= 28) {
                val db = manager.getStreamVolumeDb(stream, level, android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
                row.put("${name}PlatformSpeakerGainDb", if (db.isFinite()) db else JSONObject.NULL)
            }
        }

        if (Build.VERSION.SDK_INT >= 31) row.put("communicationDeviceType", manager.communicationDevice?.type ?: JSONObject.NULL)
        rows.put(row)
        file.writeText(rows.toString())
    }

    private fun stage(value: String) =
        InstrumentationRegistry.getInstrumentation().sendStatus(
            0,
            Bundle().apply { putString("stream", "SAMSUNG_REFERENCE $value\n") },
        )
}

private class ReferenceBridge(
    private val origin: String,
) {
    private val client =
        OkHttpClient
            .Builder()
            .retryOnConnectionFailure(false)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()

    suspend fun awaitPhase(phase: String): JSONObject {
        while (true) {
            val value = get("/phase/$phase")

            if (value.optBoolean("released")) return value
            delay(250)
        }
    }

    suspend fun get(path: String): JSONObject = exchange(Request.Builder().url(origin + path).build())

    suspend fun post(
        path: String,
        value: JSONObject = JSONObject(),
    ): JSONObject =
        exchange(
            Request
                .Builder()
                .url(origin + path)
                .post(value.toString().toRequestBody("application/json".toMediaType()))
                .build(),
        )

    private suspend fun exchange(request: Request): JSONObject =
        withContext(Dispatchers.IO) {
            client.newCall(request.newBuilder().header("Connection", "close").build()).execute().use {
                check(it.isSuccessful) { "Private reference bridge rejected phase" }
                JSONObject(it.body.string())
            }
        }

    suspend fun abort() {
        runCatching { post("/abort") }
    }

    fun close() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
    }
}
