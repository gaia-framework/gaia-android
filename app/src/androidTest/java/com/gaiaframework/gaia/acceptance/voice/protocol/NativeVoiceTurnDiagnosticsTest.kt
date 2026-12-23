package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.network.voice.VoiceAudioFrame
import okio.ByteString.Companion.toByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

class NativeVoiceTurnDiagnosticsTest {
    @Test fun summarySeparatesAcceptedSpeechSilenceAndRejection() {
        val turn = NativeVoiceTurnDiagnostics(1000)
        val silent = VoiceAudioFrame.encode(13, 0, 0.0, ByteArray(8)).toByteString()
        val speech = VoiceAudioFrame.encode(14, 4, 40.0, "synthetic!".encodeToByteArray()).toByteString()
        turn.observe(silent, 0, true, 1040)
        turn.observe(speech, 400, true, 1080)
        turn.observe(speech, 1200, false, 1160)
        val report = turn.snapshot(1190)
        assertEquals(2, report.getInt("socketAcceptedFrames"))
        assertEquals(1, report.getInt("socketRejectedFrames"))
        assertEquals(1, report.getInt("socketNonzeroFrames"))
        assertEquals(80L, report.getLong("firstNonzeroMs"))
        assertEquals(80L, report.getLong("lastNonzeroMs"))
        assertEquals(80L, report.getLong("maxSendGapMs"))
        assertEquals(30L, report.getLong("sinceSendMs"))
        assertEquals(1200L, report.getLong("peakQueuedBytes"))
        assertFalse(report.toString().contains("synthetic"))
    }

    @Test fun diagnosticUploadCannotHideAnAssertion() {
        val original = AssertionError("simulated timeout")
        var attempts = 0
        val failure =
            runCatching {
                withVoiceDiagnostics({
                    attempts++
                    error("unavailable bridge")
                }) {
                    throw original
                }
            }.exceptionOrNull()
        assertSame(original, failure)
        assertEquals(1, attempts)
    }

    @Test fun healthyRunDoesNotPublishFailure() {
        var uploaded = false
        assertEquals(42, withVoiceDiagnostics({ uploaded = true }) { 42 })
        assertFalse(uploaded)
    }
}
