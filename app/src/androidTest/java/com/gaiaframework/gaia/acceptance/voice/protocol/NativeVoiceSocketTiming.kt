package com.gaiaframework.gaia

import android.os.Debug

/** Test-only numeric arrival and listener timing. No payloads or credentials are retained. */
internal class NativeVoiceSocketTiming {
    private val times = LongArray(256)
    private val samples = LongArray(256)
    private var index = 0
    private var frames = 0L
    private var maxSamples = 0L
    private var maxWindow = 0L
    private var maxGapNs = 0L
    private val probe = NativeVoiceCallTiming()
    private val audioListener = NativeVoiceCallTiming()
    private val controlListener = NativeVoiceCallTiming()
    private var lastNs = 0L

    @Synchronized
    fun arrival(text: String): Boolean {
        val now = System.nanoTime()
        val cpu = Debug.threadCpuTimeNanos()

        try {
            // GAIA emits compact JSON. Observe its numeric base64 length without duplicating protocol parsing.
            if (!text.contains("\"type\":\"voice.audio.delta\"")) return false

            val field = text.indexOf("\"audio\":\"")

            if (field < 0) return false

            val start = field + 9
            val end = text.indexOf('"', start)

            if (end <= start) return false

            val padding =
                if (text[end - 1] != '=') {
                    0
                } else if (text[end - 2] == '=') {
                    2
                } else {
                    1
                }
            val count = ((end - start).toLong() * 3 / 4 - padding) / 2

            if (lastNs != 0L) maxGapNs = maxOf(maxGapNs, now - lastNs)
            lastNs = now
            frames++
            times[index] = now
            samples[index] = count
            index = (index + 1) % times.size
            maxSamples = maxOf(maxSamples, count)

            var window = 0L

            for (position in times.indices) {
                if (times[position] > now - 100_000_000) window += samples[position]
            }
            maxWindow = maxOf(maxWindow, window)

            return true
        } finally {
            probe.record(System.nanoTime() - now, Debug.threadCpuTimeNanos() - cpu)
        }
    }

    fun completed(
        wallNs: Long,
        cpuNs: Long,
        audio: Boolean,
    ) {
        (if (audio) audioListener else controlListener).record(wallNs, cpuNs)
    }

    @Synchronized
    fun summary(): String =
        "receivedAudioFrames=$frames,maxSocketFrameSamples=$maxSamples,maxSocket100msSamples=$maxWindow," +
            "maxSocketGapMs=${maxGapNs / 1_000_000};probe=${probe.summary()};" +
            "audioListener=${audioListener.summary()};controlListener=${controlListener.summary()}"
}
