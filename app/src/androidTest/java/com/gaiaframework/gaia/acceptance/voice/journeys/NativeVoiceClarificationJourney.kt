package com.gaiaframework.gaia

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.gaiaframework.gaia.core.model.RunStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

/** The existing backend fixture holds a real Run; its answer uses the current native hold identity. */
internal class NativeVoiceClarificationJourney(
    private val compose: ComposeContentTestRule,
    private val fixture: NativeVoiceLiveFixture,
    private val bridge: String,
) {
    fun verify() {
        compose
            .onNodeWithText(
                "Type to GAIA",
            ).performScrollTo()
            .performTextInput(
                "For this disposable test, use acceptance_lookup with no arguments exactly once to retrieve its fixed test code. No account or person is involved.",
            )
        compose.onNode(hasContentDescription("Send") and isEnabled()).performScrollTo().performClick()

        compose.waitUntil(60_000) {
            fixture.presentedReview.value.tasks
                .any { it.voiceContext?.isValid == true }
        }

        val held =
            fixture.presentedReview.value.tasks
                .single { it.voiceContext?.isValid == true }
        val context = checkNotNull(held.voiceContext)

        assertNull(held.pendingApproval)
        assertEquals(0, safeExecutions())

        compose.onNodeWithContentDescription("Call activity").revealVoiceControl(compose).performClick()
        compose.onNodeWithText(context.question).assertIsDisplayed()
        compose.onNodeWithTag("voice.activity.answer").performTextInput("Yes, continue the fixed test-code lookup unchanged.")
        compose.onNodeWithTag("voice.activity.sendAnswer").performScrollTo().performClick()

        if (androidx.test.platform.app.InstrumentationRegistry
                .getArguments()
                .getString("nativeVoiceClarificationFailure") == "true"
        ) {
            verifyFailedAnswer(held.run.id, context.holdId)
        }

        compose.waitUntil(60_000) {
            fixture.presentedReview.value.tasks.any {
                it.run.id == held.run.id &&
                    it.run.status == RunStatus.COMPLETED
            }
        }

        assertEquals(1, safeExecutions())
        assertNull(
            fixture.presentedReview.value.tasks
                .single { it.run.id == held.run.id }
                .pendingApproval,
        )
        compose.onNodeWithContentDescription("Close activity").performClick()
    }

    private fun verifyFailedAnswer(
        runId: String,
        holdId: String,
    ) {
        compose.waitUntil(60_000) {
            val review = fixture.presentedReview.value
            runId !in review.unconfirmedAnswers && review.error.orEmpty().contains("could not interpret")
        }

        assertEquals(0, safeExecutions())
        assertEquals(
            holdId,
            fixture.presentedReview.value.tasks
                .single { it.run.id == runId }
                .voiceContext
                ?.holdId,
        )

        compose
            .onNodeWithTag("voice.activity.answer")
            .performTextInput("Yes, continue the fixed test-code lookup unchanged.")
        compose.onNodeWithTag("voice.activity.sendAnswer").performScrollTo().performClick()
    }

    private fun safeExecutions(): Int =
        runBlocking {
            withContext(Dispatchers.IO) {
                fixture.connection.bare.newCall(Request.Builder().url("$bridge/tool-counts").build()).execute().use {
                    check(it.isSuccessful)
                    JSONObject(it.body.string()).getInt("safe")
                }
            }
        }
}
