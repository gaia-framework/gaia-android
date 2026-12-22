package com.gaiaframework.gaia.core.realtime.live

/** Read under the existing playback gate. Keep no audio, only the first nonzero sample's absolute offset. */
internal class FirstPcmPlayout(
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var started: Long? = null
    private var target: Long? = null
    private var duration: Long? = null

    fun queued(
        bytes: ByteArray,
        preceding: Long,
    ) {
        if (duration != null || target != null) return
        if (started == null) started = now()
        val index = bytes.indexOfFirst { it != 0.toByte() }
        if (index >= 0) target = preceding + index / 2 + 1
    }

    fun clearPending() {
        target = null
        started = null
    }

    /** This is time to first observed playback, including the device polling interval. */
    fun observe(played: Long): Long? {
        val start = started ?: return duration
        val threshold = target ?: return duration
        if (played >= threshold) {
            duration = (now() - start).coerceAtLeast(0)
            clearPending()
        }
        return duration
    }
}
