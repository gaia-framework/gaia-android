package com.gaiaframework.gaia.core.realtime.transcription

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import com.gaiaframework.gaia.core.model.TranscriptionAudio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.nio.ByteBuffer

/** Decode without playback or a disk cache, then pace PCM to the live transcription clock. */
internal class AudioFileReplay(
    private val audio: TranscriptionAudio,
) {
    fun frames(): Flow<ByteArray> =
        flow {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            val normalizer = TranscriptionPcmNormalizer()
            val clock = ReplayClock()
            try {
                extractor.setDataSource(MemoryAudioSource(audio.bytes()))
                val format = selectAudio(extractor)
                val mime = checkNotNull(format.getString(MediaFormat.KEY_MIME))
                if (mime == "audio/raw") {
                    normalizer.configure(format)
                    rawPcm(extractor, normalizer, clock) { emit(it) }
                } else {
                    format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    codec = MediaCodec.createDecoderByType(mime)
                    codec.configure(format, null, null, 0)
                    codec.start()
                    decode(DecodeInput(codec, extractor, normalizer, clock)) { emit(it) }
                }
                emitFrames(normalizer.finish(), clock) { emit(it) }
            } finally {
                runCatching { codec?.stop() }
                codec?.release()
                extractor.release()
                normalizer.close()
            }
        }.flowOn(Dispatchers.IO)

    private fun selectAudio(extractor: MediaExtractor): MediaFormat {
        val track =
            (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
        checkNotNull(track) { "No supported audio track was found." }
        extractor.selectTrack(track)
        return extractor.getTrackFormat(track)
    }

    private suspend fun rawPcm(
        extractor: MediaExtractor,
        normalizer: TranscriptionPcmNormalizer,
        clock: ReplayClock,
        emit: suspend (ByteArray) -> Unit,
    ) {
        val buffer = ByteBuffer.allocateDirect(65_536)
        while (true) {
            currentCoroutineContext().ensureActive()
            buffer.clear()
            val count = extractor.readSampleData(buffer, 0)
            if (count < 0) break
            buffer.position(0).limit(count)
            emitFrames(normalizer.process(buffer), clock, emit)
            extractor.advance()
        }
    }

    private suspend fun decode(
        input: DecodeInput,
        emit: suspend (ByteArray) -> Unit,
    ) {
        var exhausted = false
        var finished = false
        var progressAt = SystemClock.elapsedRealtime()
        val info = MediaCodec.BufferInfo()
        while (!finished) {
            currentCoroutineContext().ensureActive()
            if (!exhausted) exhausted = feed(input.codec, input.extractor)
            val index = input.codec.dequeueOutputBuffer(info, DEQUEUE_US)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> input.normalizer.configure(input.codec.outputFormat)
                index >= 0 -> {
                    val buffer = checkNotNull(input.codec.getOutputBuffer(index))
                    buffer.position(info.offset).limit(info.offset + info.size)
                    emitFrames(input.normalizer.process(buffer), input.clock, emit)
                    input.codec.releaseOutputBuffer(index, false)
                    finished = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (info.size > 0 || finished) progressAt = SystemClock.elapsedRealtime()
                }
            }
            check(SystemClock.elapsedRealtime() - progressAt < STALL_MS) { "Audio decoding stopped making progress." }
        }
    }

    private suspend fun emitFrames(
        frames: List<ByteArray>,
        clock: ReplayClock,
        emit: suspend (ByteArray) -> Unit,
    ) {
        frames.forEach { bytes ->
            clock.pace(bytes)
            emit(bytes)
        }
    }

    private fun feed(
        codec: MediaCodec,
        extractor: MediaExtractor,
    ): Boolean {
        val index = codec.dequeueInputBuffer(DEQUEUE_US)
        if (index < 0) return false
        val count = extractor.readSampleData(checkNotNull(codec.getInputBuffer(index)), 0)
        if (count < 0) {
            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            return true
        }
        codec.queueInputBuffer(index, 0, count, extractor.sampleTime, 0)
        extractor.advance()
        return false
    }

    private data class DecodeInput(
        val codec: MediaCodec,
        val extractor: MediaExtractor,
        val normalizer: TranscriptionPcmNormalizer,
        val clock: ReplayClock,
    )

    private companion object {
        const val DEQUEUE_US = 10_000L
        const val STALL_MS = 15_000L
    }
}

private class ReplayClock {
    private var started = 0L
    private var sent = 0L

    suspend fun pace(bytes: ByteArray) {
        if (sent == 0L) started = SystemClock.elapsedRealtime()
        sent += bytes.size
        check(sent <= MAX_REPLAY_BYTES) { "Live replay is limited to 30 minutes." }
        delay((started + sent * 1_000 / PCM_BYTES_PER_SECOND - SystemClock.elapsedRealtime()).coerceAtLeast(0))
    }

    private companion object {
        const val PCM_BYTES_PER_SECOND = 48_000L
        const val MAX_REPLAY_BYTES = PCM_BYTES_PER_SECOND * 30 * 60
    }
}

internal class MemoryAudioSource(
    private val bytes: ByteArray,
) : MediaDataSource() {
    override fun getSize(): Long = bytes.size.toLong()

    override fun close() = Unit

    override fun readAt(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        size: Int,
    ): Int {
        if (position >= bytes.size || position < 0) return -1
        val count = minOf(size, bytes.size - position.toInt())
        bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        return count
    }
}
