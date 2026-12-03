package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ToolCancellationTest {
    @Test fun `cancellation settles unclaimed tools and removes approval without losing details`() {
        for (status in listOf("started", "requires_approval", "approved")) {
            val original =
                tool(status).copy(
                    displayArguments = JsonPrimitive("arguments"),
                    pendingApproval = PendingRunApproval("approval", "Approve", null),
                )
            val cancelled = RunContentReconciliation.upsert(listOf(original), tool("cancelled")).single()

            assertEquals("cancelled", cancelled.status)
            assertEquals(original.toolInvocationId, cancelled.toolInvocationId)
            assertSame(original.displayArguments, cancelled.displayArguments)
            assertNull(cancelled.pendingApproval)

            for (lateStatus in listOf("started", "requires_approval", "approved", "executing", "completed", "failed")) {
                assertSame(cancelled, RunContentReconciliation.merge(cancelled, tool(lateStatus)))
            }
        }
    }

    @Test fun `cancellation never replaces executing or terminal tool outcomes`() {
        for (status in listOf("executing", "running", "completed", "failed", "rejected", "denied")) {
            val original = tool(status)

            assertSame(original, RunContentReconciliation.merge(original, tool("cancelled")))
        }
    }

    @Test fun `ordinary completion and failure still progress from executing`() {
        for (status in listOf("completed", "failed")) {
            assertEquals(status, RunContentReconciliation.merge(tool("executing"), tool(status)).status)
        }
    }

    private fun tool(status: String) = RunContent("tool_invocation", toolInvocationId = "call", status = status)
}
