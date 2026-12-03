package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ChildRunMessageIdentityTest {
    @Test
    fun `only unambiguous canonical child result and partial messages receive missing Run identity`() {
        val run = Run("run", "child", RunStatus.RUNNING, resultMessageId = "saved")
        val recovery = RunRecovery(run, 1, emptyList(), null, partialMessageId = "partial")
        val messages =
            listOf(
                message("saved"),
                message("partial", conversationId = null),
                message("unknown"),
                message("saved", runId = "explicit-other"),
                message("partial", conversationId = "other"),
                message("ambiguous"),
                message("foreign"),
            )
        val runs =
            listOf(
                run,
                run.copy(id = "a", resultMessageId = "ambiguous"),
                run.copy(id = "b", resultMessageId = "ambiguous"),
                run.copy(id = "foreign-run", conversationId = "other", resultMessageId = "foreign"),
            )
        assertEquals(
            listOf("run", "run", null, "explicit-other", null, null, null),
            messages.withChildRunIdentities("child", runs, recovery).map { it.runId },
        )
    }

    private fun message(
        id: String,
        conversationId: String? = "child",
        runId: String? = null,
    ) = ConversationMessage(id, 1, "assistant", null, emptyList(), null, conversationId, runId = runId)
}
