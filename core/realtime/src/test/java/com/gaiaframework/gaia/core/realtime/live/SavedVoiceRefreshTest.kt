package com.gaiaframework.gaia.core.realtime.live

import com.gaiaframework.gaia.core.domain.voice.SavedVoiceCall
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceRecording
import com.gaiaframework.gaia.core.model.VoiceSessionSnapshot
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.VoiceTaskAssociation
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

class SavedVoiceRefreshTest {
    private val refresh = SavedVoiceRefresh()
    private val closed = VoiceSessionSnapshot("s", "c", "closed", 1, 1, emptyList(), emptyList(), recordingStatus = "off")
    private val recording = VoiceRecording("clip", "s", 1, 0, "assistant", "available", 0.0, 800.0, "media", "estimated", "voice")
    private val failedRead = Result.failure<SavedVoiceCall?>(IOException())

    @Test
    fun pollReadsAgainWhenCallEndsDuringARequestThenStopsOnceSettled() =
        runTest {
            var active = true
            var reads = 0
            refresh.poll(current = { true }, active = { active }) {
                reads++
                active = false
                when (reads) {
                    1 -> saved(closed)
                    2 -> saved(closed.copy(recordingStatus = "finalizing"))
                    else -> saved(closed.copy(recordingStatus = "available"), recording)
                }
            }
            assertEquals(3, reads)
        }

    @Test
    fun activeAndReconnectingCallsDoNotConsumeThePostHangupBudget() {
        repeat(60) {
            assertTrue(refresh.shouldContinue(true, failedRead))
            assertTrue(refresh.shouldContinue(true, saved(closed)))
        }
        assertTrue(refresh.shouldContinue(false, saved(closed.copy(status = "closing"))))
        assertFalse(refresh.shouldContinue(false, saved(closed)))
        assertFalse(SavedVoiceRefresh().shouldContinue(false, saved(closed.copy(status = "failed"))))
    }

    @Test
    fun waitsForSessionAndSegmentFinalizationAndPendingTaskLinks() {
        assertTrue(refresh.shouldContinue(false, saved(closed.copy(recordingStatus = "active"))))
        assertTrue(refresh.shouldContinue(false, saved(closed.copy(recordingStatus = "finalizing"))))
        assertTrue(refresh.shouldContinue(false, saved(closed, recording.copy(status = "finalizing"))))
        val awaiting = VoiceTaskAssociation("task", null, "claimed")
        assertTrue(refresh.shouldContinue(false, saved(closed.copy(tasks = listOf(awaiting)))))
        val dispatched = awaiting.copy(runId = "run", status = "dispatched")
        assertFalse(refresh.shouldContinue(false, saved(closed.copy(tasks = listOf(dispatched)), recording)))
    }

    @Test
    fun finalReadPublishesRecordingStatusCaptionsAndRunIdsWithoutChangingLiveConsent() {
        val projection = LiveVoiceProjection(Json)
        val line = VoiceCaption("last", "message", "assistant", "Goodbye", 1, 0, 1)
        val task = VoiceTaskAssociation("task", "run", "dispatched")
        val session = closed.copy(recordingStatus = "available", captions = listOf(line), tasks = listOf(task))
        val result = saved(session, recording)
        val after = projection.restore(result.getOrThrow(), VoiceSessionState())
        assertEquals("available", after.recordingStatus)
        assertEquals(listOf(recording), after.recordings)
        assertEquals(listOf(line), after.captions)
        assertEquals(listOf("run"), after.taskRunIds)
        assertFalse(refresh.shouldContinue(false, result))
        val active = VoiceSessionState(connection = VoiceConnectionState.ACTIVE, recordingStatus = "active", recordingActive = true)
        val restored = projection.restore(result.getOrThrow(), active)
        assertEquals("active", restored.recordingStatus)
        assertTrue(restored.recordingActive)
    }

    @Test
    fun postHangupAccessRejectionStopsImmediatelyAndTransientFailuresAreBounded() {
        for (code in listOf(401, 403, 404, 410)) {
            val rejected = HttpException(Response.error<Unit>(code, "".toResponseBody()))
            assertFalse(SavedVoiceRefresh().shouldContinue(false, Result.failure(rejected)))
        }
        assertTrue(refresh.shouldContinue(false, failedRead))
        assertTrue(refresh.shouldContinue(false, failedRead))
        assertTrue(refresh.shouldContinue(false, saved(closed.copy(status = "closing"))))
        assertTrue(refresh.shouldContinue(false, failedRead))
        assertTrue(refresh.shouldContinue(false, failedRead))
        assertFalse(refresh.shouldContinue(false, failedRead))
    }

    @Test
    fun olderServersGetAGracePeriodAndStalledFinalizationCannotPollForever() {
        val legacy = saved(closed.copy(recordingStatus = null))
        repeat(2) { assertTrue(refresh.shouldContinue(false, legacy)) }
        assertFalse(refresh.shouldContinue(false, legacy))
        val stalled = SavedVoiceRefresh()
        val pending = saved(closed.copy(recordingStatus = "finalizing"))
        repeat(29) { assertTrue(stalled.shouldContinue(false, pending)) }
        assertFalse(stalled.shouldContinue(false, pending))
    }

    private fun saved(
        snapshot: VoiceSessionSnapshot,
        vararg clips: VoiceRecording,
    ) = Result.success(SavedVoiceCall(snapshot, clips.toList()))
}
