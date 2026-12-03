package com.gaiaframework.gaia

import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Only buffers fully overwritten by the synthetic fixture may enter this bounded recorder. */
internal class NativeVoiceSyntheticRtcCapture(
    private val maximumBytes: Int = 2_000_000,
    private val tailMilliseconds: Int = 2_000,
) {
    private val bytes = ByteArray(maximumBytes)
    private var count = 0
    private var rate = 0
    private var channels = 0
    private var tailFrames = 0
    private var stopped = false
    private var invalidFormat = false
    private var truncated = false
    private var callbacks = 0L
    private var firstAtMs = 0L
    private var lastAtMs = 0L

    init {
        require(maximumBytes in 4..2_000_000 && maximumBytes % 2 == 0)
        require(tailMilliseconds in 0..2_000)
    }

    @Synchronized
    fun observe(
        generated: ByteBuffer,
        bytesRead: Int,
        sampleRate: Int,
        channelCount: Int,
        sourceWasActive: Boolean,
        sourceRemains: Boolean,
        elapsedMs: Long,
    ): Int {
        if (stopped || (!sourceWasActive && count == 0)) return 0
        if (!admitFormat(bytesRead, sampleRate, channelCount)) return 0

        val frames = bytesRead / (channels * 2)
        val admittedFrames = if (sourceWasActive) frames else minOf(frames, tailFrames)
        val admittedBytes = admittedFrames * channels * 2

        if (count + admittedBytes > maximumBytes) {
            truncated = true
            stopped = true
            return 0
        }
        generated.duplicate().apply { position(0) }.get(bytes, count, admittedBytes)
        count += admittedBytes

        if (admittedBytes > 0) {
            callbacks++
            if (firstAtMs == 0L) firstAtMs = elapsedMs
            lastAtMs = elapsedMs
        }

        if (sourceWasActive && !sourceRemains) tailFrames = rate * tailMilliseconds / 1_000
        if (!sourceWasActive) tailFrames -= admittedFrames
        if (!sourceRemains && tailFrames == 0) stopped = true
        return admittedBytes
    }

    private fun admitFormat(
        bytesRead: Int,
        sampleRate: Int,
        channelCount: Int,
    ): Boolean {
        if (sampleRate !in 8_000..192_000 || channelCount !in 1..2 || bytesRead <= 0 || bytesRead % (channelCount * 2) != 0) {
            invalidFormat = true
            stopped = true
            return false
        }

        if (rate == 0) {
            rate = sampleRate
            channels = channelCount
        }

        if (rate != sampleRate || channels != channelCount) {
            invalidFormat = true
            stopped = true
        }

        return !stopped
    }

    @Synchronized
    fun cancel() {
        stopped = true
    }

    @Synchronized
    fun snapshot(): NativeVoiceSyntheticRtcSnapshot =
        NativeVoiceSyntheticRtcSnapshot(
            bytes.copyOf(count),
            JSONObject()
                .put("sampleRate", rate)
                .put("channels", channels)
                .put("bytes", count)
                .put("callbacks", callbacks)
                .put("firstAtElapsedMs", firstAtMs)
                .put("lastAtElapsedMs", lastAtMs)
                .put("maximumBytes", maximumBytes)
                .put("tailMilliseconds", tailMilliseconds)
                .put("invalidFormat", invalidFormat)
                .put("truncated", truncated)
                .put("stopped", stopped)
                .put("provenance", "synthetic_overwritten_native_preencoder_buffer"),
        )

    /** Called after transport disposal on the fixture's IO path, never on an audio callback. */
    fun save(destination: File) {
        val snapshot = snapshot()

        if (snapshot.pcm.isNotEmpty()) {
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            val metadata = snapshot.metadata
            val sampleRate = metadata.getInt("sampleRate")
            val channelCount = metadata.getInt("channels")
            header.put("RIFF".toByteArray()).putInt(36 + snapshot.pcm.size).put("WAVEfmt ".toByteArray())
            header
                .putInt(16)
                .putShort(1)
                .putShort(channelCount.toShort())
                .putInt(sampleRate)
            header.putInt(sampleRate * channelCount * 2).putShort((channelCount * 2).toShort()).putShort(16)
            header.put("data".toByteArray()).putInt(snapshot.pcm.size)
            File("${destination.path}.wav").outputStream().use {
                it.write(header.array())
                it.write(snapshot.pcm)
            }
        }
        File("${destination.path}.json").writeText(snapshot.metadata.toString())
    }
}

internal data class NativeVoiceSyntheticRtcSnapshot(
    val pcm: ByteArray,
    val metadata: JSONObject,
)
