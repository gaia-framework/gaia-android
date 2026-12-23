package com.gaiaframework.gaia

import android.content.Context
import android.os.Debug
import android.os.Trace
import com.gaiaframework.gaia.core.realtime.live.AndroidLiveVoiceAudioFactory
import com.gaiaframework.gaia.core.realtime.live.LivePlaybackPosition
import com.gaiaframework.gaia.core.realtime.live.LiveVoiceAudio
import com.gaiaframework.gaia.core.realtime.live.LiveVoiceAudioFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** Real AudioRecord (locally muted) and AudioTrack; only upstream speech is deterministic synthetic PCM. */
internal class NativeVoiceAcceptanceAudio(
    context: Context,
    private val pcm: ByteArray,
    private val socketDiagnostic: () -> String = { "not observed" },
    private val spokenInterruption: NativeVoiceSpokenInterruption? = null,
    private val deviceFactory: LiveVoiceAudioFactory = AndroidLiveVoiceAudioFactory(context),
    private val captureClockNanos: () -> Long = System::nanoTime,
    private val captureDispatcher: CoroutineDispatcher? = null,
    private val reportFailureToTest: Boolean = false,
) : LiveVoiceAudioFactory {
    @Volatile private var captureFailure: Throwable? = null

    fun checkCapture() {
        captureFailure?.let { throw it }
    }

    private var inputOffset = 0
    private var inputFailed = false

    /** Only a fresh logical call may deliberately reuse the speech fixture. */
    @Synchronized
    fun beginLogicalCall() {
        inputOffset = 0
        inputFailed = false
        captureFailure = null
    }

    @Synchronized
    private fun nextSyntheticChunk(muted: Boolean): ByteArray {
        check(!inputFailed) { "Synthetic input failed; begin a new logical call before reusing this fixture" }

        val chunk = ByteArray(1_920)

        if (!muted && inputOffset < pcm.size) {
            pcm.copyInto(chunk, 0, inputOffset, minOf(inputOffset + chunk.size, pcm.size))
        }
        inputOffset = minOf(pcm.size, inputOffset + chunk.size)

        return chunk
    }

    val resultActivity = NativeVoiceResultAudioActivity()
    val resultGeneration = AtomicLong()
    val playbackClears = AtomicLong()
    val mutedCaptureBytes = AtomicLong()
    val nonzeroCaptureBytes = AtomicLong()
    val outputBytes = AtomicLong()
    val maxQueuedSamples = AtomicLong()
    private val firstOutputNs = AtomicLong()
    private val burstSamples = AtomicLong()
    private val arrivalTimes = LongArray(64)
    private val arrivalSamples = IntArray(64)
    private var arrivalIndex = 0
    private val playTiming = NativeVoiceCallTiming()
    private val positionTiming = NativeVoiceCallTiming()

    fun socketTiming(): String = socketDiagnostic()

    fun playbackDiagnostic(): String {
        val first = firstOutputNs.get()
        val elapsed = if (first == 0L) 0L else (System.nanoTime() - first) / 1_000_000

        return "outputBytes=${outputBytes.get()},played=${lastPosition.playedSamples}," +
            "queued=${lastPosition.queuedSamples},discarded=${lastPosition.discardedSamples}," +
            "maxQueued=${maxQueuedSamples.get()},max100msSamples=${burstSamples.get()},outputElapsedMs=$elapsed;play=${playTiming.summary()};position=${positionTiming.summary()};${socketDiagnostic()}"
    }

    private fun observeArrival(bytes: Int) {
        val now = System.nanoTime()
        firstOutputNs.compareAndSet(0, now)
        arrivalTimes[arrivalIndex] = now
        arrivalSamples[arrivalIndex] = bytes / 2
        arrivalIndex = (arrivalIndex + 1) % arrivalTimes.size
        var window = 0L

        for (index in arrivalTimes.indices) {
            if (arrivalTimes[index] >= now - 100_000_000) window += arrivalSamples[index]
        }
        burstSamples.updateAndGet { prior -> maxOf(prior, window) }
    }

    @Volatile var lastPosition = LivePlaybackPosition(0, 0, 0)

    @Volatile var inputStarted = 0L

    private fun CoroutineScope.launchCapture(block: suspend CoroutineScope.() -> Unit): Job {
        captureDispatcher?.let { return launch(it, block = block) }

        // Do not compete with socket IO or playback for a shared dispatcher while pacing test audio.
        val timer =
            Executors
                .newSingleThreadScheduledExecutor { runnable ->
                    Thread(runnable, "GAIA synthetic capture")
                }.asCoroutineDispatcher()

        return launch(timer, block = block).also { it.invokeOnCompletion { timer.close() } }
    }

    private suspend fun awaitFrame(pacing: NativeVoiceSyntheticCapturePacing) {
        val now = captureClockNanos()
        if (captureDispatcher != null || !pacing.needsClockCorrection()) {
            delay(pacing.delayBeforeCaptureMs(now))
            return
        }

        // Coarse emulator timers can oversleep every frame. Wake early only while recovering,
        // then yield on the dedicated thread until the full interval has elapsed.
        delay((pacing.delayBeforeCaptureMs(now) - EARLY_WAKE_MS).coerceAtLeast(0))
        while (pacing.delayBeforeCaptureMs(captureClockNanos()) > 0) {
            currentCoroutineContext().ensureActive()
            Thread.yield()
        }
        currentCoroutineContext().ensureActive()
    }

    override fun create(
        scope: CoroutineScope,
        onCapture: suspend (ByteArray) -> Boolean,
        onFailure: (String) -> Unit,
        onLevels: (Float, Float) -> Unit,
    ): LiveVoiceAudio {
        val native =
            deviceFactory.create(scope, { bytes ->
                mutedCaptureBytes.addAndGet(bytes.size.toLong())
                nonzeroCaptureBytes.addAndGet(bytes.count { it != 0.toByte() }.toLong())
                bytes.fill(0)
                true
            }, onFailure, onLevels)
        return object : LiveVoiceAudio {
            private var capture: Job? = null

            @Volatile private var muted = false

            override fun start() {
                synchronized(this@NativeVoiceAcceptanceAudio) {
                    check(!inputFailed) { "Synthetic input failed; begin a new logical call before restarting capture" }
                }
                stop()
                native.setMuted(true)
                native.start()
                resultGeneration.incrementAndGet()
                inputStarted = captureClockNanos()
                capture =
                    scope.launchCapture {
                        try {
                            val pacing = NativeVoiceSyntheticCapturePacing(inputStarted)

                            while (isActive) {
                                awaitFrame(pacing)
                                val chunk =
                                    if (spokenInterruption == null) {
                                        nextSyntheticChunk(muted)
                                    } else {
                                        ByteArray(1_920).also { if (!muted) spokenInterruption.capture(it) }
                                    }
                                pacing.captureStarted(captureClockNanos())
                                check(onCapture(chunk)) { "Synthetic input was rejected; ${pacing.summary()};${socketDiagnostic()}" }
                                pacing.captureCompleted(captureClockNanos())
                            }
                        } catch (error: Throwable) {
                            if (error is CancellationException) throw error
                            synchronized(this@NativeVoiceAcceptanceAudio) { inputFailed = true }
                            if (!reportFailureToTest) throw error
                            // The fixture owner rethrows on the test thread so its finally block can close the call.
                            captureFailure = error
                        }
                    }
            }

            override fun setMuted(muted: Boolean) {
                this.muted = muted
            }

            override fun tryPlay(bytes: ByteArray): Boolean {
                // The device owns and zeroes accepted buffers. Measure each frame exactly once.
                val probe = bytes.copyOf()
                val started = System.nanoTime()
                val cpu = Debug.threadCpuTimeNanos()
                Trace.beginSection("GAIA native play")

                try {
                    if (!native.tryPlay(bytes)) return false
                    resultActivity.observe(probe, 24_000, 1, android.os.SystemClock.elapsedRealtime())
                    outputBytes.addAndGet(probe.size.toLong())
                    observeArrival(probe.size)
                    spokenInterruption?.observeOutput(probe)
                    return true
                } finally {
                    probe.fill(0)
                    Trace.endSection()
                    playTiming.record(System.nanoTime() - started, Debug.threadCpuTimeNanos() - cpu)
                    position()
                }
            }

            override fun position(): LivePlaybackPosition {
                val started = System.nanoTime()
                val cpu = Debug.threadCpuTimeNanos()
                Trace.beginSection("GAIA native position")

                return try {
                    native.position().also {
                        lastPosition = it
                        maxQueuedSamples.updateAndGet { prior -> maxOf(prior, it.queuedSamples) }
                    }
                } finally {
                    Trace.endSection()
                    positionTiming.record(System.nanoTime() - started, Debug.threadCpuTimeNanos() - cpu)
                }
            }

            override fun clearPlayback() {
                playbackClears.incrementAndGet()
                native.clearPlayback()
                position()
            }

            override fun stop() {
                spokenInterruption?.cancel()
                capture?.cancel()
                capture = null
                native.stop()
                position()
            }
        }
    }

    private companion object {
        // Hypervisor timers can round a short sleep up by a full 15.6ms tick.
        const val EARLY_WAKE_MS = 16L
    }
}
