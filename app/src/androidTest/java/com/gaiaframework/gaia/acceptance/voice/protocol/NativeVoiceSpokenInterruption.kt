package com.gaiaframework.gaia

import android.os.SystemClock
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Synthetic microphone speech starts only after measured non-silent assistant output. */
internal class NativeVoiceSpokenInterruption(
    private var pcm: ByteArray,
    val captureSyntheticRtc: Boolean = false,
    val syntheticDspBypass: Boolean = false,
) {
    private var armed = false
    private var outputSamples = 0.0
    private var rtcSourcePosition = 0.0
    private var rtcCaptureCallbacks = 0L
    private var outputCallbacks = 0L
    private var offset = pcm.size
    private val clockAnchorElapsedMs = SystemClock.elapsedRealtime()
    private val clockAnchorUnixMs = System.currentTimeMillis()
    private var rtcFirstRate = 0
    private var rtcFirstChannels = 0
    private var rtcLastRate = 0
    private var rtcLastChannels = 0
    private var rtcMaxBytesRead = 0
    private var rtcFormatChanged = false
    private var callbackInstalledAtMs = 0L
    private var firstRtcCallbackAtMs = 0L
    private var armedAtMs = 0L
    private var syntheticCapture = NativeVoiceSyntheticRtcCapture()

    @Volatile var syntheticInputState = NativeVoiceSyntheticInputState()
        private set

    @Volatile var modelInputFlags: (() -> NativeVoiceModelInputFlags)? = null

    @Volatile var lastSpeechOutputAtMs = 0L
        private set

    @Volatile var injectedAtMs = 0L
        private set

    init {
        require(pcm.size in 1..480_000 && pcm.size % 2 == 0)
        require(!syntheticDspBypass || captureSyntheticRtc)
    }

    @Synchronized
    fun diagnostics(): String =
        "armed=$armed; outputCallbacks=$outputCallbacks; voicedSamples=$outputSamples; rtcCaptureCallbacks=$rtcCaptureCallbacks; injectedAtMs=$injectedAtMs; remainingBytes=${pcm.size - offset}"

    /** Numeric fixture evidence only; contains no captured audio, captions or credentials. */
    @Synchronized
    fun diagnosticSnapshot(): JSONObject =
        JSONObject()
            .put("sourceSampleRate", 24_000)
            .put("sourceChannels", 1)
            .put("sourceSamples", pcm.size / 2)
            .put("remainingSourceBytes", pcm.size - offset)
            .put("clockAnchorElapsedMs", clockAnchorElapsedMs)
            .put("clockAnchorUnixMs", clockAnchorUnixMs)
            .put("injectedAtElapsedMs", injectedAtMs)
            .put("lastSpeechOutputAtElapsedMs", lastSpeechOutputAtMs)
            .put("rtcCaptureCallbacks", rtcCaptureCallbacks)
            .put("outputCallbacks", outputCallbacks)
            .put("rtcFirstRate", rtcFirstRate)
            .put("rtcFirstChannels", rtcFirstChannels)
            .put("rtcLastRate", rtcLastRate)
            .put("rtcLastChannels", rtcLastChannels)
            .put("rtcMaxBytesRead", rtcMaxBytesRead)
            .put("rtcFormatChanged", rtcFormatChanged)
            .put("callbackInstalledAtElapsedMs", callbackInstalledAtMs)
            .put("firstRtcCallbackAtElapsedMs", firstRtcCallbackAtMs)
            .put("armedAtElapsedMs", armedAtMs)

    @Synchronized
    fun callbackInstalled() {
        callbackInstalledAtMs = SystemClock.elapsedRealtime()
    }

    @Synchronized
    fun arm() {
        check(!armed && offset == pcm.size)
        armed = true
        armedAtMs = SystemClock.elapsedRealtime()
        outputSamples = 0.0
        rtcSourcePosition = 0.0
        syntheticCapture = NativeVoiceSyntheticRtcCapture()
        syntheticInputState =
            NativeVoiceSyntheticInputState().also {
                it.latestTrack = syntheticInputState.latestTrack
                it.publishedCaptureOptions = syntheticInputState.publishedCaptureOptions
            }
        injectedAtMs = 0
    }

    /** Queue one complete synthetic microphone turn without resetting the WebSocket connection. */
    @Synchronized
    fun startSocketTurn(speech: ByteArray) {
        check(!captureSyntheticRtc && !armed && offset == pcm.size)
        require(speech.size in 2..2_000_000 && speech.size % 2 == 0)
        pcm = speech
        offset = 0
        injectedAtMs = 0
    }

    @Synchronized
    fun startUserTurn() {
        check(captureSyntheticRtc)
        arm()
        armed = false
        offset = 0
    }

    @Synchronized
    fun observeOutput(
        bytes: ByteArray,
        sampleRate: Int = 24_000,
        channelCount: Int = 1,
    ) {
        require(sampleRate > 0 && channelCount in 1..2 && bytes.size % (channelCount * 2) == 0)
        outputCallbacks++

        var speechSamples = 0

        for (index in 0 until bytes.size - 1 step 2) {
            val value = ((bytes[index].toInt() and 255) or (bytes[index + 1].toInt() shl 8)).toShort().toInt()

            if (abs(value) > 512) speechSamples++
        }

        if (speechSamples > 0) lastSpeechOutputAtMs = SystemClock.elapsedRealtime()
        if (!armed) return
        outputSamples += speechSamples * 24_000.0 / (sampleRate * channelCount)
        if (outputSamples >= 4_800) {
            armed = false
            offset = 0
        }
    }

    /** Test-only injection at the official SDK's native capture callback; production capture is unchanged. */
    @Synchronized
    fun captureRtc(
        buffer: ByteBuffer,
        bytesRead: Int,
        sampleRate: Int,
        channelCount: Int,
    ) {
        require(sampleRate > 0 && channelCount in 1..2 && bytesRead % (channelCount * 2) == 0 && bytesRead <= buffer.capacity())
        rtcCaptureCallbacks++

        if (firstRtcCallbackAtMs == 0L) firstRtcCallbackAtMs = SystemClock.elapsedRealtime()
        if (rtcFirstRate == 0) {
            rtcFirstRate = sampleRate
            rtcFirstChannels = channelCount
        } else if (rtcFirstRate != sampleRate || rtcFirstChannels != channelCount) {
            rtcFormatChanged = true
        }
        rtcLastRate = sampleRate
        rtcLastChannels = channelCount
        rtcMaxBytesRead = maxOf(rtcMaxBytesRead, bytesRead)

        val sourceWasActive = offset < pcm.size
        val target = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)

        for (frame in 0 until bytesRead / (channelCount * 2)) {
            var sample: Short = 0

            if (offset < pcm.size) {
                if (injectedAtMs == 0L) injectedAtMs = SystemClock.elapsedRealtime()

                val source = rtcSourcePosition.toInt()
                val next = minOf(source + 1, pcm.size / 2 - 1)

                fun value(index: Int): Int = ((pcm[index * 2].toInt() and 255) or (pcm[index * 2 + 1].toInt() shl 8)).toShort().toInt()
                sample = (value(source) + (value(next) - value(source)) * (rtcSourcePosition - source)).toInt().toShort()
                rtcSourcePosition += 24_000.0 / sampleRate
                offset = minOf(rtcSourcePosition.toInt() * 2, pcm.size)
            }

            for (channel in 0 until channelCount) target.putShort((frame * channelCount + channel) * 2, sample)
        }

        if (captureSyntheticRtc) {
            val now = SystemClock.elapsedRealtime()
            val admitted = syntheticCapture.observe(buffer, bytesRead, sampleRate, channelCount, sourceWasActive, offset < pcm.size, now)

            if (admitted > 0) syntheticInputState.record(now, modelInputFlags?.invoke(), admitted)
        }
    }

    @Synchronized
    fun syntheticCaptureSnapshot(): NativeVoiceSyntheticRtcSnapshot = syntheticCapture.snapshot()

    @Synchronized
    fun saveSyntheticCapture(destination: java.io.File) {
        if (captureSyntheticRtc) {
            syntheticCapture.save(destination)
            java.io.File("${destination.path}-timing.json").writeText(diagnosticSnapshot().toString())
            java.io.File("${destination.path}-state.json").writeText(syntheticInputState.snapshot(syntheticDspBypass).toString())
        }
    }

    @Synchronized
    fun cancel() {
        armed = false
        offset = pcm.size
        injectedAtMs = 0
        syntheticCapture.cancel()
    }

    @Synchronized
    fun capture(chunk: ByteArray) {
        if (offset >= pcm.size) return
        if (injectedAtMs == 0L) injectedAtMs = SystemClock.elapsedRealtime()

        val end = minOf(offset + chunk.size, pcm.size)
        pcm.copyInto(chunk, 0, offset, end)
        offset = end
    }
}
