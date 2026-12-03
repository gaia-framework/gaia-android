package com.gaiaframework.gaia

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.util.zip.ZipInputStream

/** Uses the native replay/export controls and real repositories after call termination. */
internal class NativeVoiceRtcReplayJourney(
    private val compose: ComposeContentTestRule,
    private val fixture: NativeVoiceLiveFixture,
    private val picker: NativeVoiceImagePickerFixture,
) {
    private fun waitForReplay() {
        compose.waitUntil(10_000) {
            val review = fixture.presentedReview.value
            review.playbackUrl != null || review.error != null
        }

        assertEquals("Recording URL preparation failed", null, fixture.presentedReview.value.error)
        assertTrue("Recording URL must be prepared", fixture.presentedReview.value.playbackUrl != null)
    }

    fun verify(sessionId: String): Int {
        val model = fixture.viewModel
        val saved =
            runBlocking {
                withTimeout(20_000) {
                    var snapshot = fixture.voices.session(sessionId)

                    while (snapshot.status != "closed") {
                        delay(250)
                        snapshot = fixture.voices.session(sessionId)
                    }
                    snapshot
                }
            }
        val history = runBlocking { fixture.voices.sessions(saved.conversationId) }

        assertTrue(history.sessions.any { it.sessionId == sessionId })

        val recordings = runBlocking { fixture.voices.recordings(sessionId) }
        val fullCalls = recordings.filter { it.kind == "full_call" && it.mediaId != null }

        assertTrue(fullCalls.isNotEmpty())
        assertTrue(fullCalls.all { it.status in setOf("available", "partial") })

        compose.onNodeWithText("Play all full call").performScrollTo().performClick()
        waitForReplay()

        val recordedDuration = fullCalls.sumOf { it.endMs - it.startMs }

        check(recordedDuration.isFinite() && recordedDuration in 0.0..270_000.0) {
            "Playlist exceeds the bounded interaction fixture budget."
        }

        val replayDeadline = (recordedDuration.toLong() + 30_000L).coerceIn(90_000L, 300_000L)

        compose.waitUntil(replayDeadline) {
            !fixture.presentedReview.value.playbackActive && fixture.presentedReview.value.playbackUrl == null
        }

        assertEquals(null, fixture.presentedReview.value.error)
        assertEquals("Late provider shutdown warnings must not become call errors", null, model.sessionState.value.error)
        // Replay once more to verify cancellation independently of natural completion.

        compose.onNodeWithText("Play all full call").performScrollTo().performClick()
        waitForReplay()
        compose.onNodeWithText("Stop playback", useUnmergedTree = true).performScrollTo().performClick()

        compose.waitUntil(5_000) { fixture.presentedReview.value.playbackUrl == null }

        compose.onNodeWithText("Export full call").performScrollTo().performClick()

        compose.waitUntil(20_000) { picker.exportFile.length() > 44 && !fixture.presentedReview.value.exporting }

        assertEquals(null, fixture.presentedReview.value.error)

        var audioFiles = 0
        ZipInputStream(picker.exportFile.inputStream()).use { zip ->
            val buffer = ByteArray(65_536)

            while (true) {
                val entry = zip.nextEntry ?: break

                if (entry.name.startsWith("audio/")) audioFiles++
                while (zip.read(buffer) >= 0) { /* Validate each entry CRC without buffering the archive. */ }
                zip.closeEntry()
            }
        }

        assertEquals(fullCalls.size, audioFiles)

        return audioFiles
    }
}
