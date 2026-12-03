package com.gaiaframework.gaia

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.gaiaframework.gaia.core.domain.voice.needsVoiceClarification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** Real pending approval plus controlled repository hold; an answer is never consent. */
internal class NativeVoiceConcurrentHoldJourney(
    private val compose: ComposeContentTestRule,
    private val fixture: NativeVoiceLiveFixture,
    private val bridge: String,
) {
    fun verify(runId: String): JSONObject {
        compose.waitUntil(45_000) {
            fixture.presentedReview.value.tasks.any {
                it.run.id == runId && it.pendingApproval != null && it.needsVoiceClarification()
            }
        }

        val before =
            fixture.presentedReview.value.tasks
                .single { it.run.id == runId }
        val context = checkNotNull(before.voiceContext)
        val approval = checkNotNull(before.pendingApproval)

        assertEquals(0, approvedExecutions())

        compose.onNodeWithContentDescription("Call activity").revealVoiceControl(compose).performClick()
        compose.onNodeWithText(context.question).assertIsDisplayed()
        compose.onNodeWithText("Approve").assertIsNotEnabled()
        compose.onNodeWithText("Reject").assertIsEnabled()
        compose.onNodeWithText("Cancel task").assertIsEnabled()
        compose
            .onNodeWithTag("voice.activity.answer")
            .performTextInput("Yes, continue the fixed test-code lookup unchanged.")
        compose.onNodeWithTag("voice.activity.sendAnswer").performScrollTo().performClick()

        compose.waitUntil(60_000) {
            val review = fixture.presentedReview.value
            review.tasks.any { it.run.id == runId && !it.needsVoiceClarification() } &&
                runId !in review.unconfirmedAnswers &&
                runId !in review.submitting
        }

        val after =
            fixture.presentedReview.value.tasks
                .single { it.run.id == runId }
        assertTrue("Question answer must preserve exact pending approval", after.pendingApproval == approval)
        assertTrue("Question answer must observe a newer recovery sequence", after.latestSequence > before.latestSequence)
        assertEquals(0, approvedExecutions())

        compose.onNodeWithText("Approve").assertIsEnabled()
        compose.onNodeWithContentDescription("Close activity").performClick()

        return JSONObject()
            .put("fixtureInjectedHold", true)
            .put("runId", runId)
            .put("holdId", context.holdId)
            .put("approvalRequestId", approval.approvalRequestId)
            .put("answerAcknowledged", true)
            .put("sameApprovalPreserved", true)
            .put("approvalBlockedWhileHeld", true)
            .put("executionsBeforeAnswer", 0)
            .put("executionsAfterAnswerBeforeApproval", 0)
            .put("beforeSequence", before.latestSequence)
            .put("afterSequence", after.latestSequence)
    }

    private fun approvedExecutions(): Int =
        runBlocking {
            withContext(Dispatchers.IO) {
                fixture.connection.bare.newCall(Request.Builder().url("$bridge/tool-counts").build()).execute().use {
                    check(it.isSuccessful)
                    JSONObject(it.body.string()).getInt("approved")
                }
            }
        }
}
