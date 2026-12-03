package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeVoiceSubagentApprovalTest {
    private val pending =
        Subagent(
            "child",
            "parent",
            "root",
            "child-chat",
            "open",
            1,
            currentRunId = "run",
            latestRunId = "run",
            currentRunStatus = "running",
            latestRunStatus = "running",
            currentRunStatusDetail = "waiting_for_approval",
        )
    private val completed = pending.copy(id = "other", currentRunId = null, latestRunStatus = "completed")
    private val payload =
        """
        [{"toolName":"approval_required_calculator","approvalCategory":"approval_demo",
        "displayArguments":{"value":{"left":19,"right":7,"operation":"multiply"},"redactions":[],"collapsed":[]},
        "requestedPayloadPreview":{"left":19,"right":7,"operation":"multiply"}}]
        """.trimIndent()

    private fun recovery(value: String = payload) =
        RunRecovery(
            Run("run", "child-chat", RunStatus.RUNNING),
            1,
            emptyList(),
            PendingRunApproval("approval", "Multiply", Json.parseToJsonElement(value)),
            "waiting_for_approval",
        )

    @Test fun pendingChildIsReviewedBeforeCompletedSiblingsCanFinishTheJourney() {
        val workers = listOf(completed, pending)
        assertFalse(NativeVoiceSubagentApproval.complete(workers))
        assertEquals(pending, NativeVoiceSubagentApproval.pending(workers))
        assertEquals("approval", NativeVoiceSubagentApproval.validate(pending, recovery()))
        val settled = listOf(completed, pending.copy(currentRunId = null, latestRunStatus = "completed"))
        assertTrue(NativeVoiceSubagentApproval.complete(settled))
        assertEquals(null, NativeVoiceSubagentApproval.pending(settled))
    }

    @Test fun onlyBothExplicitlyRequestedArithmeticPairsArePermitted() {
        assertEquals("approval", NativeVoiceSubagentApproval.validate(pending, recovery()))
        assertEquals(
            "approval",
            NativeVoiceSubagentApproval.validate(
                pending,
                recovery(payload.replace("\"left\":19", "\"left\":17").replace("\"right\":7", "\"right\":23")),
            ),
        )
        assertTrue(runCatching { NativeVoiceSubagentApproval.validate(pending, recovery(payload.replace("19", "20"))) }.isFailure)
    }

    @Test fun unexpectedToolsArgumentsHiddenFieldsAndPreviewDifferencesFailClosed() {
        for (changed in listOf(
            payload.replace("approval_required_calculator", "terminal"),
            payload.replace("approval_demo", "other"),
            payload.replace("multiply", "divide"),
            payload.replace("\"redactions\":[]", "\"redactions\":[\"left\"]"),
            payload.replace("\"collapsed\":[]", "\"collapsed\":[\"right\"]"),
            payload.replace("\"left\":19", "\"left\":\"19\""),
            payload.replace("\"operation\":\"multiply\"", "\"operation\":\"multiply\",\"extra\":true"),
            payload.replace("\"requestedPayloadPreview\":{\"left\":19", "\"requestedPayloadPreview\":{\"left\":20"),
            "[]",
            payload.dropLast(1) + "," + payload.drop(1),
        )) {
            assertTrue(runCatching { NativeVoiceSubagentApproval.validate(pending, recovery(changed)) }.isFailure)
        }
    }

    @Test fun changedOrTerminalChildCannotAuthorizeAnotherRunOrConversation() {
        assertTrue(runCatching { NativeVoiceSubagentApproval.validate(pending.copy(currentRunId = "different"), recovery()) }.isFailure)
        assertTrue(runCatching { NativeVoiceSubagentApproval.validate(pending.copy(conversationId = "different"), recovery()) }.isFailure)
        assertTrue(runCatching { NativeVoiceSubagentApproval.validate(completed, recovery()) }.isFailure)
        assertTrue(
            runCatching {
                NativeVoiceSubagentApproval.validate(pending, recovery().copy(run = recovery().run.copy(status = RunStatus.COMPLETED)))
            }.isFailure,
        )
        assertTrue(runCatching { NativeVoiceSubagentApproval.pending(listOf(pending.copy(latestRunStatus = "failed"))) }.isFailure)
    }

    @Test fun endRequiresTheExactAcceptedParentToRemainActive() {
        NativeVoiceSubagentApproval.requireActiveParent(Run("parent", "chat", RunStatus.WAITING_FOR_SUBAGENTS), "chat")
        for (status in listOf(RunStatus.COMPLETED, RunStatus.CANCELLED, RunStatus.FAILED, RunStatus.UNKNOWN)) {
            assertTrue(runCatching { NativeVoiceSubagentApproval.requireActiveParent(Run("parent", "chat", status), "chat") }.isFailure)
        }
        assertTrue(
            runCatching {
                NativeVoiceSubagentApproval.requireActiveParent(Run("parent", "other", RunStatus.RUNNING), "chat")
            }.isFailure,
        )
    }
}
