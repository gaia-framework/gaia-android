package com.gaiaframework.gaia.core.realtime.live

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.gaiaframework.gaia.core.realtime.pcm16Level
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Bounded nonblocking device consumer. Short replies start on the timer without a response-done event. */
internal class LiveAudioPlayback(
    private val scope: CoroutineScope,
    private val onFailure: (String) -> Unit,
    private val realtime: Boolean = false,
    private val onLevel: (Float) -> Unit,
) {
    private val gate = Any()
    private var player: AudioTrack? = null
    private var outputJob: Job? = null
    private var startupJob: Job? = null
    private val capacity = if (realtime) 512 else 32
    private var queue = Channel<ByteArray>(capacity)

    @Volatile private var generation = 0L
    private var received = 0L
    private var written = 0L
    private var playedBeforeClear = 0L
    private var discarded = 0L
    private var recovery = LiveUnderrunRecovery()
    private var playout = FirstPcmPlayout()

    fun start(): Unit =
        synchronized(gate) {
            clear()
            playout = FirstPcmPlayout()
            received = 0
            written = 0
            playedBeforeClear = 0
            discarded = 0
            createPlayer()
        }

    private fun hasQueueSpace(
        queued: Long,
        samples: Int,
    ): Boolean = if (realtime) queued + samples <= 30L * RATE else fitsPlaybackQueue(queued, samples)

    fun tryPlay(bytes: ByteArray): Boolean =
        synchronized(gate) {
            require(bytes.isNotEmpty() && bytes.size % 2 == 0)
            val samples = bytes.size / 2
            val before = position()
            // Realtime may deliver an entire response faster than speech. Keep a finite,
            // interruptible buffer without delaying socket control messages behind device writes.
            val fits = hasQueueSpace(before.queuedSamples, samples)
            val next = recovery.copy()
            if (!realtime && next.canSkipDither(before, bytes, System.nanoTime() / 1_000_000)) {
                bytes.fill(0)
                discarded += samples
            } else {
                if (!fits) return@synchronized false
                if (player == null) createPlayer()
                if (!queue.trySend(bytes).isSuccess) return@synchronized false
                playout.queued(bytes, received - discarded)
            }
            recovery = next
            received += samples
            true
        }

    fun position(): LivePlaybackPosition =
        synchronized(gate) {
            val device = player?.runCatching { playbackHeadPosition.toLong() and 0xffff_ffffL }?.getOrDefault(0) ?: 0
            val played = playedBeforeClear + minOf(written, device)
            LivePlaybackPosition(played, (received - played - discarded).coerceAtLeast(0), discarded, playout.observe(played))
        }

    fun clear(): Unit =
        synchronized(gate) {
            val before = position()
            playedBeforeClear = before.playedSamples
            playout.clearPending()
            discarded += before.queuedSamples
            recovery = LiveUnderrunRecovery()
            generation++
            outputJob?.cancel()
            outputJob = null
            startupJob?.cancel()
            startupJob = null
            queue.close()

            while (true) {
                val queued = queue.tryReceive().getOrNull() ?: break
                queued.fill(0)
            }
            queue = Channel(capacity)
            player?.runCatching {
                pause()
                flush()
                stop()
            }
            player?.release()
            player = null
            written = 0
        }

    private fun createPlayer() {
        val minimum = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)

        check(minimum > 0) { "PCM24 playback is unavailable." }

        val track =
            AudioTrack
                .Builder()
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                ).setAudioFormat(
                    AudioFormat
                        .Builder()
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build(),
                ).setBufferSizeInBytes(maxOf(minimum, 7_680))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        player = track
        check(track.state == AudioTrack.STATE_INITIALIZED) { "Voice output initialization failed." }
        consume(track, generation, queue)
    }

    private fun consume(
        track: AudioTrack,
        expected: Long,
        input: Channel<ByteArray>,
    ) {
        outputJob =
            scope.launch(Dispatchers.Default) {
                runCatching {
                    for (chunk in input) {
                        try {
                            if (!realtime) startTimer(track, expected)
                            writeChunk(track, chunk, expected)
                            if (expected == generation) onLevel(pcm16Level(chunk, chunk.size))
                        } finally {
                            chunk.fill(0)
                        }
                    }
                }.onFailure { failure(it, expected) }
            }
    }

    private fun startTimer(
        track: AudioTrack,
        expected: Long,
    ): Unit =
        synchronized(gate) {
            if (expected != generation || startupJob != null) return
            startupJob =
                scope.launch(Dispatchers.Default) {
                    delay(150)
                    runCatching { synchronized(gate) { if (expected == generation && player === track) track.play() } }
                        .onFailure { failure(it, expected) }
                }
        }

    private suspend fun writeChunk(
        track: AudioTrack,
        chunk: ByteArray,
        expected: Long,
    ) {
        var offset = 0
        var lastWrite = System.nanoTime()

        while (expected == generation && offset < chunk.size) {
            val count = write(track, chunk, offset, expected)

            if (expected != generation) break

            check(count >= 0) { "Voice output device failed." }

            if (count == 0) {
                check(System.nanoTime() - lastWrite < 1_000_000_000) { "Voice playback stalled." }
                delay(2)
            } else {
                lastWrite = System.nanoTime()
                offset += count
            }
        }
    }

    private fun write(
        track: AudioTrack,
        bytes: ByteArray,
        offset: Int,
        expected: Long,
    ): Int =
        synchronized(gate) {
            if (expected != generation || player !== track) return@synchronized 0

            val count = track.write(bytes, offset, bytes.size - offset, AudioTrack.WRITE_NON_BLOCKING)

            if (count > 0) written += count / 2
            if ((realtime || written >= STARTUP_SAMPLES) && track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
            count
        }

    private fun failure(
        error: Throwable,
        expected: Long,
    ) {
        if (error is CancellationException) throw error
        if (expected == generation) onFailure("Voice playback failed.")
    }
}

internal const val RATE = 24_000
internal const val STARTUP_SAMPLES = 3_600

internal fun fitsPlaybackQueue(
    queuedSamples: Long,
    samples: Int,
): Boolean {
    require(samples in 1..RATE) { LIVE_PLAYBACK_RETRY }
    return queuedSamples <= RATE - samples
}
