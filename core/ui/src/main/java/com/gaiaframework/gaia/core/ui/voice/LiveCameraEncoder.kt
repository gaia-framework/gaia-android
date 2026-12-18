package com.gaiaframework.gaia.core.ui.voice

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import androidx.camera.core.ImageProxy
import com.gaiaframework.gaia.core.model.VoiceVideoFrame
import java.nio.ByteBuffer

/** Single-worker, non-blocking AVC encoder. Preview surfaces never pass through this codec. */
internal class LiveCameraEncoder(
    private val width: Int,
    private val height: Int,
    targetFps: Int,
) : AutoCloseable {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    val fps: Int
    private val info = MediaCodec.BufferInfo()
    private var headers = byteArrayOf()
    private var sequence = 0
    private var waitingForKey = true
    private var lastOutputUs = 0L
    private var nextSyncUs = 0L

    init {
        var started = false
        try {
            require(width % 2 == 0 && height % 2 == 0 && maxOf(width, height) <= 1280 && minOf(width, height) <= 720)
            val caps = codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
            val rates = checkNotNull(caps.videoCapabilities).getSupportedFrameRatesFor(width, height)
            // AVC level 3.1 allows 108,000 macroblocks per second.
            val blocks = ((width + 15) / 16) * ((height + 15) / 16)
            fps = minOf(targetFps, rates.upper.toInt(), 108_000 / blocks)
            require(fps in 1..60)
            codec.configure(format(), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            started = true
        } finally {
            if (!started) codec.release()
        }
    }

    private fun format(): MediaFormat =
        MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(
                MediaFormat.KEY_BIT_RATE,
                when {
                    fps > 30 -> 1_200_000
                    fps > 15 -> 800_000
                    else -> 480_000
                },
            )
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_PROFILE, CodecProfileLevel.AVCProfileBaseline)
            setInteger(MediaFormat.KEY_LEVEL, CodecProfileLevel.AVCLevel31)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            setInteger(MediaFormat.KEY_LATENCY, 0)
            if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        }

    fun encode(
        image: ImageProxy,
        nowUs: Long,
    ): VoiceVideoFrame.H264? {
        require(image.width == width && image.height == height)
        if (lastOutputUs == 0L) {
            lastOutputUs = nowUs
            nextSyncUs = nowUs + 1_000_000L
        }
        val input = codec.dequeueInputBuffer(0)
        if (input >= 0) {
            if (nowUs >= nextSyncUs) {
                codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
                nextSyncUs = nowUs + 1_000_000L
            }
            val destination = checkNotNull(codec.getInputImage(input))
            image.copyYuvTo(destination)
            codec.queueInputBuffer(input, 0, width * height * 3 / 2, nowUs, 0)
        }
        return drain(nowUs)
    }

    private fun drain(nowUs: Long): VoiceVideoFrame.H264? {
        // Some devices keep emitting unusable or oversized frames instead of reporting an error.
        check(nowUs - lastOutputUs < 3_000_000L)
        while (true) {
            val index = codec.dequeueOutputBuffer(info, 0)
            when (index) {
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> headers = codec.outputFormat.avcHeaders()
                MediaCodec.INFO_TRY_AGAIN_LATER -> return null
            }
            if (index < 0) continue
            try {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val frame = accessUnit(checkNotNull(codec.getOutputBuffer(index)))
                    if (frame != null) lastOutputUs = nowUs
                    return frame
                }
            } finally {
                codec.releaseOutputBuffer(index, false)
            }
        }
    }

    private fun accessUnit(buffer: ByteBuffer): VoiceVideoFrame.H264? {
        val number = sequence
        sequence = (sequence + 1) and Int.MAX_VALUE
        // Some older encoders mark intra pictures as sync frames even when they don't reset the decoder.
        val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0 && buffer.containsIdr()
        if (waitingForKey && !key) return null
        val headerBytes = if (key) headers.size else 0
        if (info.size + headerBytes > 131_072) {
            waitingForKey = true
            return null
        }
        val bytes = ByteArray(info.size + headerBytes)
        if (key) headers.copyInto(bytes)
        buffer.get(bytes, headerBytes, info.size)
        require(bytes.nalOffset(headerBytes) < bytes.size)
        waitingForKey = false
        return VoiceVideoFrame.H264(bytes, info.presentationTimeUs / 1_000, number, key)
    }

    override fun close() {
        codec.release()
    }
}

private fun ByteBuffer.containsIdr(): Boolean {
    for (i in position() until limit() - 3) {
        val start = get(i).toInt() == 0 && get(i + 1).toInt() == 0 && get(i + 2).toInt() == 1
        if (start && get(i + 3).toInt() and 31 == 5) return true
    }
    return false
}

private fun MediaFormat.avcHeaders(): ByteArray {
    fun read(key: String): ByteArray {
        val buffer = checkNotNull(getByteBuffer(key)).duplicate()
        return ByteArray(buffer.remaining()).also { buffer.get(it) }
    }

    val sps = read("csd-0")
    val pps = read("csd-1")
    val offset = sps.nalOffset(0)
    require(sps[offset].toInt() and 31 == 7 && pps[pps.nalOffset(0)].toInt() and 31 == 8)
    require(sps[offset + 1].toInt() == 66 && sps[offset + 3].toInt() and 255 <= 31)
    return sps + pps
}

private fun ByteArray.nalOffset(start: Int): Int {
    require(this[start].toInt() == 0 && this[start + 1].toInt() == 0)
    val marker = if (this[start + 2].toInt() == 0) start + 3 else start + 2
    require(this[marker].toInt() == 1)
    return marker + 1
}

/** CameraX and MediaCodec may use different row padding and interleaved or planar chroma. */
private fun ImageProxy.copyYuvTo(destination: Image) {
    for (index in 0..2) {
        val source = planes[index]
        val target = destination.planes[index]
        val from = source.buffer.duplicate()
        val to = target.buffer.duplicate()
        val columns = if (index == 0) width else width / 2
        val rows = if (index == 0) height else height / 2
        val sourceBase = from.position()
        val targetBase = to.position()
        repeat(rows) { row ->
            val input = sourceBase + row * source.rowStride
            val output = targetBase + row * target.rowStride
            if (source.pixelStride == 1 && target.pixelStride == 1) {
                from.limit(input + columns)
                from.position(input)
                to.position(output)
                to.put(from)
            } else {
                repeat(columns) { x ->
                    to.put(output + x * target.pixelStride, from[input + x * source.pixelStride])
                }
            }
        }
    }
}
