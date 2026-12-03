package com.gaiaframework.gaia

import android.content.Context
import android.media.AudioFormat
import android.os.SystemClock
import com.gaiaframework.gaia.core.realtime.live.LiveKitVoiceAudioFactory
import io.livekit.android.AudioOptions
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.audio.AudioBufferCallback
import io.livekit.android.events.ParticipantEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.track.LocalAudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Bounded decoded-output evidence for disposable provider fixtures only; no audio-thread I/O. */
internal object NativeVoiceRtcAudioProbe {
    val resultActivity = NativeVoiceResultAudioActivity()
    val resultGeneration =
        java.util.concurrent.atomic
            .AtomicLong()
    private val gate = Any()
    private var callbackScope: CoroutineScope? = null
    private val output = ByteArray(12_000_000)
    private var count = 0
    private var rate = 0
    private var channels = 0
    private var unsupported = false
    private var truncated = false
    private var destination: File? = null
    private var callbacks = 0L
    private var firstCallbackNs = 0L
    private var lastCallbackNs = 0L
    private var maxCallbackGapNs = 0L
    private var gapsOver50Ms = 0L
    private var gapsOver100Ms = 0L
    private var syntheticInput: NativeVoiceSpokenInterruption? = null

    fun factory(
        context: Context,
        spoken: NativeVoiceSpokenInterruption? = null,
        observeRoom: ((io.livekit.android.room.Room) -> Unit)? = null,
    ): LiveKitVoiceAudioFactory {
        callbackScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        callbackScope = scope
        synchronized(gate) {
            // Retire callbacks before reusing the shared probe for a new fixture.
            resultGeneration.incrementAndGet()
            syntheticInput = spoken
            count = 0
            rate = 0
            channels = 0
            unsupported = false
            truncated = false
            destination = context.cacheDir.resolve("native-rtc-output")
            callbacks = 0L
            firstCallbackNs = 0L
            lastCallbackNs = 0L
            maxCallbackGapNs = 0L
            gapsOver50Ms = 0L
            gapsOver100Ms = 0L
        }

        return LiveKitVoiceAudioFactory(context) { current, audio ->
            val generation = synchronized(gate) { resultGeneration.incrementAndGet() }
            LiveKit
                .create(
                    current,
                    overrides =
                        LiveKitOverrides(
                            audioOptions =
                                AudioOptions(
                                    audioOutputType = audio.audioOutputType,
                                    audioHandler = audio.audioHandler,
                                    audioDeviceModule = audio.audioDeviceModule,
                                    disableCommunicationModeWorkaround = audio.disableCommunicationModeWorkaround,
                                    audioProcessorOptions = audio.audioProcessorOptions,
                                    disableAudioPrewarming = audio.disableAudioPrewarming,
                                    javaAudioDeviceModuleCustomizer = { builder ->
                                        audio.javaAudioDeviceModuleCustomizer?.invoke(builder)
                                        if (spoken?.syntheticDspBypass == true) {
                                            builder.setUseHardwareAcousticEchoCanceler(false)
                                            builder.setUseHardwareNoiseSuppressor(false)
                                        }

                                        if (spoken?.captureSyntheticRtc == true) {
                                            val callback =
                                                NativeVoiceSyntheticCaptureCallback(spoken) {
                                                    generation ==
                                                        resultGeneration.get()
                                                }
                                            builder.setAudioBufferCallback {
                                                buffer,
                                                format,
                                                channelCount,
                                                sampleRate,
                                                bytesRead,
                                                captureTimeNs,
                                                ->
                                                callback.onBuffer(buffer, format, channelCount, sampleRate, bytesRead, captureTimeNs)
                                            }
                                            spoken.callbackInstalled()
                                        }

                                        builder.setPlaybackSamplesReadyCallback { samples ->
                                            observeCurrentRtcOutput(gate, generation, resultGeneration) {
                                                if (samples.audioFormat == AudioFormat.ENCODING_PCM_16BIT) {
                                                    resultActivity.observe(
                                                        samples.data,
                                                        samples.sampleRate,
                                                        samples.channelCount,
                                                        SystemClock.elapsedRealtime(),
                                                    )
                                                } else {
                                                    resultActivity.invalidate()
                                                }
                                                capture(samples.audioFormat, samples.sampleRate, samples.channelCount, samples.data)
                                                spoken?.observeOutput(samples.data, samples.sampleRate, samples.channelCount)
                                            }
                                        }
                                    },
                                ),
                        ),
                ).also { room ->
                    observeRoom?.invoke(room)
                    room.localParticipant.audioTrackCaptureDefaults =
                        syntheticCaptureOptions(
                            room.localParticipant.audioTrackCaptureDefaults,
                            spoken?.syntheticDspBypass == true,
                        )
                    if (spoken != null) {
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            room.localParticipant.events.collect { event ->
                                if (event is ParticipantEvent.LocalTrackPublished) {
                                    val local = event.publication.track as? LocalAudioTrack

                                    if (local != null && spoken.captureSyntheticRtc) {
                                        observeSyntheticTrack(scope, room, local, spoken, generation)
                                    } else {
                                        (event.publication.track as? LocalAudioTrack)?.setAudioBufferCallback(
                                            object : AudioBufferCallback {
                                                override fun onBuffer(
                                                    buffer: ByteBuffer,
                                                    audioFormat: Int,
                                                    channelCount: Int,
                                                    sampleRate: Int,
                                                    bytesRead: Int,
                                                    captureTimeNs: Long,
                                                ): Long {
                                                    check(audioFormat == AudioFormat.ENCODING_PCM_16BIT)

                                                    if (generation == resultGeneration.get()) {
                                                        spoken.captureRtc(buffer, bytesRead, sampleRate, channelCount)
                                                    } else {
                                                        val retired = buffer.duplicate()

                                                        for (index in 0 until bytesRead) retired.put(index, 0)
                                                    }

                                                    return captureTimeNs
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
        }
    }

    private fun observeSyntheticTrack(
        scope: CoroutineScope,
        room: Room,
        track: LocalAudioTrack,
        spoken: NativeVoiceSpokenInterruption,
        generation: Long,
    ) {
        val options = track.options
        spoken.syntheticInputState.publishedCaptureOptions =
            NativeVoiceCaptureOptionFlags(
                options.echoCancellation,
                options.noiseSuppression,
                options.autoGainControl,
                options.highPassFilter,
                options.typingNoiseDetection,
            )
        scope.launch {
            while (isActive && generation == resultGeneration.get()) {
                val started = SystemClock.elapsedRealtime()
                val enabled = runCatching { track.enabled }.getOrNull()
                spoken.syntheticInputState.latestTrack =
                    NativeVoiceTrackInputFlags(
                        enabled,
                        room.state.name,
                        started,
                        SystemClock.elapsedRealtime(),
                    )
                delay(20)
            }
        }
        scope.launch {
            while (isActive && generation == resultGeneration.get()) {
                val report = runCatching { withTimeoutOrNull(750) { track.getRTCStats() } }.getOrNull()
                val rows =
                    report
                        ?.statsMap
                        ?.values
                        .orEmpty()
                        .mapNotNull { syntheticMicrophoneRtpEvidence(it.type, it.members) }
                spoken.syntheticInputState.recordRtp(SystemClock.elapsedRealtime(), rows)
                delay(1_000)
            }
        }
    }

    private fun capture(
        format: Int,
        sampleRate: Int,
        channelCount: Int,
        bytes: ByteArray,
    ) = synchronized(gate) {
        if (format != AudioFormat.ENCODING_PCM_16BIT || channelCount !in 1..2 || sampleRate <= 0 || bytes.size % (channelCount * 2) != 0) {
            unsupported = true
            return@synchronized
        }

        val now = SystemClock.elapsedRealtimeNanos()

        if (callbacks == 0L) {
            firstCallbackNs = now
        } else {
            val gap = now - lastCallbackNs
            maxCallbackGapNs = maxOf(maxCallbackGapNs, gap)

            if (gap > 50_000_000L) gapsOver50Ms++
            if (gap > 100_000_000L) gapsOver100Ms++
        }
        lastCallbackNs = now
        callbacks++

        if (rate == 0) {
            rate = sampleRate
            channels = channelCount
        }

        if (rate != sampleRate || channels != channelCount) {
            unsupported = true
            return@synchronized
        }

        if (count + bytes.size > output.size) {
            truncated = true
            return@synchronized
        }
        bytes.copyInto(output, count)
        count += bytes.size
    }

    fun save() =
        synchronized(gate) {
            resultGeneration.incrementAndGet()
            callbackScope?.cancel()
            callbackScope = null
            val file = destination ?: return@synchronized
            syntheticInput?.saveSyntheticCapture(checkNotNull(file.parentFile).resolve("native-rtc-synthetic-input"))
            syntheticInput = null

            if (rate > 0 && channels > 0 && count > 0) {
                val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                header.put("RIFF".toByteArray()).putInt(36 + count).put("WAVEfmt ".toByteArray())
                header
                    .putInt(16)
                    .putShort(1)
                    .putShort(channels.toShort())
                    .putInt(rate)
                    .putInt(rate * channels * 2)
                header
                    .putShort((channels * 2).toShort())
                    .putShort(16)
                    .put("data".toByteArray())
                    .putInt(count)
                File("${file.path}.wav").outputStream().use {
                    it.write(header.array())
                    it.write(output, 0, count)
                }
            }
            File("${file.path}.json").writeText(
                JSONObject()
                    .put("sampleRate", rate)
                    .put("channels", channels)
                    .put("bytes", count)
                    .put("truncated", truncated)
                    .put("unsupportedFormat", unsupported)
                    .put("provenance", "sdk_decoded_playback_callback")
                    .put("callbacks", callbacks)
                    .put("callbackSpanMs", (lastCallbackNs - firstCallbackNs) / 1_000_000.0)
                    .put("maxCallbackGapMs", maxCallbackGapNs / 1_000_000.0)
                    .put("gapsOver50Ms", gapsOver50Ms)
                    .put("gapsOver100Ms", gapsOver100Ms)
                    .put("timingBoundary", "SDK callbacks follow blocking AudioTrack writes; intervals do not prove audibility")
                    .toString(),
            )
            output.fill(0)
            destination = null
        }
}
