package com.gaiaframework.gaia

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.gaiaframework.gaia.core.domain.voice.needsVoiceClarification
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.feature.voice.VoiceAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals

/** Real rendered approval decisions; the host verifies the harmless tool's exact execution count. */
internal class NativeVoiceApprovalJourney(
    private val compose: ComposeContentTestRule,
    private val fixture: NativeVoiceLiveFixture,
) {
    private var firstRun = ""
    private var secondRun = ""
    private var secondApproval = ""
    private var earlierTasks = 0
    private var bridge = ""

    var interactionMatrix: Boolean = false
        private set

    var clarificationRunResumed: Boolean = false
        private set

    var recoveredPendingApproval: Boolean = false
        private set

    var concurrentHoldEvidence: JSONObject? = null
        private set

    val expectedTasks: Int get() = earlierTasks + 2

    fun prepare(bridge: String) {
        this.bridge = bridge
        val id =
            runBlocking {
                withContext(Dispatchers.IO) {
                    fixture.connection.bare
                        .newCall(Request.Builder().url("$bridge/approval-conversation").build())
                        .execute()
                        .use {
                            check(it.isSuccessful)
                            JSONObject(it.body.string()).getString("conversationId")
                        }
                }
            }

        compose.runOnIdle { fixture.viewModel.onAction(VoiceAction.ConversationChanged(id)) }
    }

    fun approveThenLeavePending() {
        if (androidx.test.platform.app.InstrumentationRegistry
                .getArguments()
                .getString("nativeVoiceClarification") == "true"
        ) {
            NativeVoiceClarificationJourney(compose, fixture, bridge).verify()
            earlierTasks = fixture.presentedReview.value.tasks.size
            clarificationRunResumed = true
        }

        if (androidx.test.platform.app.InstrumentationRegistry
                .getArguments()
                .getString("nativeVoiceInteractions") == "true"
        ) {
            NativeVoiceInteractionJourney(compose, fixture, bridge).verify()
            earlierTasks = fixture.presentedReview.value.tasks.size
            interactionMatrix = true
        }

        val existing =
            fixture.presentedReview.value.tasks
                .map { it.run.id }
                .toSet()

        submit("Use acceptance_approved_lookup once to read the approval verification code. Request the necessary approval.")
        wait {
            fixture.presentedReview.value.tasks
                .any { it.pendingApproval != null }
        }
        firstRun =
            fixture.presentedReview.value.tasks
                .single { it.pendingApproval != null && it.run.id !in existing }
                .run.id

        if (!recoveredPendingApproval &&
            androidx.test.platform.app.InstrumentationRegistry
                .getArguments()
                .getString("nativeVoiceRecovery") == "true"
        ) {
            NativeVoiceRecoveryJourney(compose, fixture, bridge).verify()
            recoveredPendingApproval = true
        }

        if (androidx.test.platform.app.InstrumentationRegistry
                .getArguments()
                .getString("nativeVoiceConcurrentApprovalHold") == "true"
        ) {
            concurrentHoldEvidence = NativeVoiceConcurrentHoldJourney(compose, fixture, bridge).verify(firstRun)
        }

        compose.onNodeWithContentDescription("Call activity").revealVoiceControl(compose).performClick()

        assertEquals(1, compose.onAllNodesWithText("Approve").fetchSemanticsNodes().size)

        val resultSpeech = NativeVoiceResultSpeechJourney(compose, fixture)

        compose.onNodeWithText("Approve").performScrollTo().performClick()

        wait {
            fixture.presentedReview.value.tasks
                .any { it.run.id == firstRun && it.run.status == RunStatus.COMPLETED }
        }

        compose.onNodeWithContentDescription("Close activity").performClick()

        resultSpeech.await(firstRun)
        submit("Start a separate new request: use acceptance_approved_lookup one more time. Ask for fresh approval for this new action.")
        wait {
            fixture.presentedReview.value.tasks
                .any { it.run.id != firstRun && it.pendingApproval != null }
        }

        val task =
            fixture.presentedReview.value.tasks
                .single { it.run.id != firstRun && it.pendingApproval != null }

        secondRun = task.run.id
        secondApproval = checkNotNull(task.pendingApproval).approvalRequestId
    }

    fun rejectAfterEnd() {
        val pending =
            fixture.presentedReview.value.tasks
                .single { it.run.id == secondRun }
        assertEquals(secondApproval, pending.pendingApproval?.approvalRequestId)

        compose.onNodeWithContentDescription("Call activity").revealVoiceControl(compose).performClick()

        assertEquals(1, compose.onAllNodesWithText("Reject").fetchSemanticsNodes().size)

        compose.onNodeWithText("Reject").performScrollTo().performClick()

        wait {
            fixture.presentedReview.value.tasks.any {
                it.run.id == secondRun &&
                    it.pendingApproval == null &&
                    (it.run.status in setOf(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED) || it.needsVoiceClarification()) &&
                    it.partialContent.any { content ->
                        content.type == "tool_invocation" &&
                            content.functionName == "acceptance_approved_lookup" &&
                            content.status == "rejected"
                    }
            }
        }

        compose.onNodeWithContentDescription("Close activity").performClick()

        assertEquals(expectedTasks, fixture.presentedReview.value.tasks.size)
        assertEquals(
            RunStatus.COMPLETED,
            fixture.presentedReview.value.tasks
                .single { it.run.id == firstRun }
                .run.status,
        )
    }

    private fun submit(text: String) {
        // A receiver can briefly lose readiness between the call assertion and this input.
        // Use the same enabled control as a person; do not submit around its privacy gate.
        compose.waitUntil(25_000) {
            compose.onAllNodes(hasText("Type to GAIA") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNodeWithText("Type to GAIA").performScrollTo().performTextInput(text)
        compose.onNode(hasContentDescription("Send") and isEnabled()).performScrollTo().performClick()
    }

    private fun wait(predicate: () -> Boolean) = compose.waitUntil(45_000, predicate)
}
