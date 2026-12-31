package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolApprovalTest {
    private val task =
        """{"id":"demo","title":"Title","repository":"Repo","branch":"main","host":"lab","model":"m",
            "state":"running","version":4,"updatedAt":"now"}"""
    private val pending =
        task.dropLast(1) +
            ""","approval":{"id":"a","summary":"Check helper","createdAt":"now",
            "tools":[{"name":"code_workspace","summary":"Test behavior","detail":"npm test"}]}}"""
    private val access = CodeCapabilities(enabled = true, version = 1, toolApprovals = true)

    @Test fun decisionSendsOnlyTheCurrentApprovalIdAndExactDecision() =
        runTest {
            val client =
                CodeClient { path, body ->
                    if (body == null) {
                        CodeReply(200, pending)
                    } else {
                        assertEquals("code/sessions/demo/approval", path)
                        val expected = Json.parseToJsonElement("""{"approvalId":"a","decision":"approve"}""")
                        assertEquals(expected, Json.parseToJsonElement(body))
                        CodeReply(200, task)
                    }
                }
            val session = client.detail("demo")
            val request = requireNotNull(session.approval)
            val update = client.decide(session, access, request, ToolDecision.APPROVE)
            assertNull(update.approval)
        }

    @Test fun staleChangedAndUnavailableRequestsNeverSendADecision() =
        runTest {
            val client =
                CodeClient { _, body ->
                    assertNull(body)
                    CodeReply(200, pending)
                }
            val session = client.detail("demo")
            val request = requireNotNull(session.approval)

            suspend fun invalid(
                task: CodeSession = session,
                capabilities: CodeCapabilities = access,
                proposal: ToolApproval = request,
            ) {
                val result = runCatching { client.decide(task, capabilities, proposal, ToolDecision.APPROVE) }
                assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            }

            invalid(session.copy(state = "stopped"))
            invalid(capabilities = access.copy(toolApprovals = false))
            invalid(proposal = request.copy(id = "replaced"))
            invalid(proposal = request.copy(summary = "Changed details"))
            val empty = request.copy(tools = emptyList())
            invalid(session.copy(approval = empty), proposal = empty)
        }
}
