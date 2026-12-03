package com.gaiaframework.gaia

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.model.RunStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals

/** Paid, disposable native interaction checks. No tools are executed by the fixture itself. */
internal class NativeVoiceInteractionJourney(
    private val compose: ComposeContentTestRule,
    private val fixture: NativeVoiceLiveFixture,
    private val bridge: String,
) {
    fun verify() {
        submit("First task: use acceptance_approved_lookup exactly once to read its code. Request approval and wait for the approval UI.")
        wait { activeApprovals().size == 1 }

        val first = activeApprovals().single()
        val approval = checkNotNull(first.pendingApproval).approvalRequestId

        assertEquals(0, counts().getInt("approved"))

        val safeSpeech = NativeVoiceResultSpeechJourney(compose, fixture)

        submit(
            "Start a separate independent task now: use acceptance_lookup exactly once to read its code. Keep the first acceptance_approved_lookup task waiting for approval.",
        )
        wait { tasks().any { it.run.id != first.run.id && it.run.status == RunStatus.COMPLETED } }

        val safe = tasks().single { it.run.id != first.run.id && it.run.status == RunStatus.COMPLETED }

        assertEquals(approval, tasks().single { it.run.id == first.run.id }.pendingApproval?.approvalRequestId)
        assertEquals(1, counts().getInt("safe"))
        safeSpeech.await(safe.run.id)
        openActivity()
        // A sole active task is selected automatically even when completed tasks remain.

        compose.onNodeWithText("Cancel task").performScrollTo().performClick()

        wait { tasks().single { it.run.id == first.run.id }.run.status == RunStatus.CANCELLED }
        closeActivity()

        compose.runOnIdle { fixture.reviewAction(VoiceReviewAction.Approve(first.run.id, approval)) }
        runBlocking { delay(1_000) }

        assertEquals(0, counts().getInt("approved"))
        assertEquals(RunStatus.COMPLETED, tasks().single { it.run.id == safe.run.id }.run.status)

        val before = tasks().map { it.run.id }.toSet()

        submit(
            "New independent task: use acceptance_calculator to multiply 37 by 12 exactly once. Ask for the necessary approval and wait.",
        )
        wait { activeApprovals().count { it.run.id !in before } == 1 }

        val original = activeApprovals().single { it.run.id !in before }
        val oldApproval = checkNotNull(original.pendingApproval).approvalRequestId

        assertCalculation(checkNotNull(original.pendingApproval).payload, 12.0)

        submit(
            "Correction to the pending calculator task: multiply 37 by 14 instead of 37 by 12. Do not execute the old calculation or reuse its approval. Ask for fresh approval for 37 by 14 and wait.",
        )
        wait {
            activeApprovals().singleOrNull()?.let {
                it.pendingApproval?.approvalRequestId != oldApproval && it.run.id != first.run.id
            } == true
        }

        val corrected = activeApprovals().single()
        val fresh = checkNotNull(corrected.pendingApproval)

        assertNotEquals(oldApproval, fresh.approvalRequestId)
        // Inspect the displayed operation's structured arguments, not the model's spoken readback.
        assertCalculation(fresh.payload, 14.0)

        compose.runOnIdle { fixture.reviewAction(VoiceReviewAction.Approve(original.run.id, oldApproval)) }
        runBlocking { delay(1_000) }

        assertEquals(0, counts().getInt("approved"))
        assertEquals(fresh.approvalRequestId, tasks().single { it.run.id == corrected.run.id }.pendingApproval?.approvalRequestId)
        openActivity()

        val calculationSpeech = NativeVoiceResultSpeechJourney(compose, fixture)

        compose.onNodeWithText("Approve").performScrollTo().performClick()

        wait { tasks().single { it.run.id == corrected.run.id }.run.status == RunStatus.COMPLETED }
        closeActivity()
        calculationSpeech.await(corrected.run.id)

        assertEquals(1, counts().getInt("approved"))
        assertEquals(1, counts().getInt("safe"))
        assertEquals(RunStatus.COMPLETED, tasks().single { it.run.id == safe.run.id }.run.status)
    }

    private fun assertCalculation(
        payload: kotlinx.serialization.json.JsonElement?,
        right: Double,
    ) {
        val calls = org.json.JSONArray(checkNotNull(payload).toString())

        assertEquals(1, calls.length())

        val call = calls.getJSONObject(0)

        assertEquals("acceptance_calculator", call.getString("toolName"))

        val arguments = call.getJSONObject("displayArguments").getJSONObject("value")

        assertEquals(2, arguments.length())
        assertEquals(37.0, arguments.getDouble("left"), 0.0)
        assertEquals(right, arguments.getDouble("right"), 0.0)
    }

    private fun tasks() = fixture.presentedReview.value.tasks

    private fun activeApprovals() =
        tasks().filter {
            it.run.status !in setOf(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED) && it.pendingApproval != null
        }

    private fun counts(): JSONObject =
        runBlocking {
            withContext(Dispatchers.IO) {
                fixture.connection.bare.newCall(Request.Builder().url("$bridge/tool-counts").build()).execute().use {
                    check(it.isSuccessful)
                    JSONObject(it.body.string())
                }
            }
        }

    private fun submit(text: String) {
        compose.onNodeWithText("Type to GAIA").performScrollTo().performTextInput(text)
        compose.onNode(hasContentDescription("Send") and isEnabled()).performScrollTo().performClick()

        wait {
            fixture.viewModel.sessionState.value.typedInputs
                .any { it.text == text }
        }
    }

    private fun openActivity() = compose.onNodeWithContentDescription("Call activity").revealVoiceControl(compose).performClick()

    private fun closeActivity() {
        compose.onNodeWithContentDescription("Close activity").performClick()
        // Wait for sheet dismissal and focus restoration before touching the pinned controls.

        compose.waitUntil(5_000) { compose.onNodeWithText("End call").isDisplayed() }
    }

    private fun wait(predicate: () -> Boolean) = compose.waitUntil(60_000, predicate)
}
