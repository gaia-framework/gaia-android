package com.gaiaframework.gaia

import android.os.SystemClock
import okio.ByteString
import org.json.JSONObject

/** Test-only counters for a single synthetic utterance. Never retain frame data. */
internal class NativeVoiceTurnDiagnostics(
    val startedMs: Long = SystemClock.elapsedRealtime(),
) {
    private var frames = 0
    private var rejected = 0
    private var active = 0
    private var firstActiveMs = -1L
    private var lastActiveMs = -1L
    private var lastMs = startedMs
    private var maxGapMs = 0L
    private var peakQueue = 0L

    @Synchronized
    fun observe(
        bytes: ByteString,
        queued: Long,
        accepted: Boolean,
        nowMs: Long = SystemClock.elapsedRealtime(),
    ) {
        maxGapMs = maxOf(maxGapMs, nowMs - lastMs)
        lastMs = nowMs
        peakQueue = maxOf(peakQueue, queued)
        if (!accepted) {
            rejected++
            return
        }
        frames++
        // VoiceAudioFrame v1 encodes its header length in little-endian bytes 6 and 7.
        if (bytes.size < 8 || bytes[4].toInt() != 1) return
        val offset = (bytes[6].toInt() and 255) or ((bytes[7].toInt() and 255) shl 8)
        if (offset < 8 || (offset until bytes.size).none { bytes[it].toInt() != 0 }) return
        if (active++ == 0) firstActiveMs = nowMs - startedMs
        lastActiveMs = nowMs - startedMs
    }

    @Synchronized
    fun snapshot(nowMs: Long = SystemClock.elapsedRealtime()): JSONObject =
        JSONObject()
            .put("elapsedMs", nowMs - startedMs)
            .put("socketAcceptedFrames", frames)
            .put("socketRejectedFrames", rejected)
            .put("socketNonzeroFrames", active)
            .put("firstNonzeroMs", firstActiveMs)
            .put("lastNonzeroMs", lastActiveMs)
            .put("maxSendGapMs", maxGapMs)
            .put("sinceSendMs", nowMs - lastMs)
            .put("peakQueuedBytes", peakQueue)
}

/** Diagnostic capture is best effort. Never let a failed upload replace the test failure. */
internal fun <T> withVoiceDiagnostics(
    onFailure: () -> Unit,
    verify: () -> T,
): T =
    try {
        verify()
    } catch (original: Throwable) {
        runCatching(onFailure)
        throw original
    }
