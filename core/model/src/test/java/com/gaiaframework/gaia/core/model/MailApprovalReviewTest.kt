package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MailApprovalReviewTest {
    @Test fun `malformed envelopes never silently discard gated calls`() {
        val malformed =
            listOf(
                null,
                JsonNull,
                JsonPrimitive("preview"),
                JsonArray(emptyList()),
                JsonObject(emptyMap()),
                Json.parseToJsonElement("""{"gatedToolCalls":{"toolName":"gmail_send"}}"""),
                Json.parseToJsonElement("""{"gatedToolCalls":[null]}"""),
                Json.parseToJsonElement("""{"gatedToolCalls":[]}"""),
                Json.parseToJsonElement("""[{"toolName":"calculator"},null]"""),
                Json.parseToJsonElement("""[{"toolName":""}]"""),
                Json.parseToJsonElement("""[{"toolName":42}]"""),
                Json.parseToJsonElement("""[{"toolName":" gmail_send "}]"""),
                Json.parseToJsonElement("""{"gatedToolCalls":[{"toolName":"outlook_send\n"}]}"""),
                Json.parseToJsonElement("""{"toolName":"gmail_send","gatedToolCalls":[{"toolName":"calculator"}]}"""),
            )
        malformed.forEach { payload ->
            val approval = PendingRunApproval("approval", "Review", payload)
            assertTrue(approval.envelopePreviewErrors.isNotEmpty())
            assertTrue(approval.approvalPreviewErrors.single().contains("malformed"))
        }
        val generic = Json.parseToJsonElement("""{"toolName":"calculator"}""")
        assertTrue(PendingRunApproval("approval", "Review", generic).approvalPreviewErrors.isEmpty())
    }

    private val complete =
        Json.parseToJsonElement(
            """{"providerAccountId":"a","senderAccount":{"providerAccountId":"a","email":"owner@example.test"},
        "to":["recipient@example.test"],"cc":[],"bcc":[],"subject":"Synthetic","body":"Synthetic",
        "attachments":[],"digest":"${"a".repeat(64)}"}""",
        ) as JsonObject

    @Test fun `both mail providers require complete frozen sender recipients content and attachment metadata`() {
        for (tool in listOf("gmail_send", "outlook_send")) {
            assertNull(mailApprovalPreviewError(tool, complete))
            val invalid =
                listOf(null, JsonNull, JsonPrimitive("not a preview")) +
                    complete.keys.map { JsonObject(complete - it) } +
                    listOf(
                        JsonObject(complete + ("to" to JsonArray(emptyList()))),
                        JsonObject(
                            complete + (
                                "senderAccount" to
                                    Json.parseToJsonElement(
                                        """{"providerAccountId":"another","email":"owner@example.test"}""",
                                    )
                            ),
                        ),
                        JsonObject(
                            complete + (
                                "attachments" to
                                    Json.parseToJsonElement(
                                        """[{"downloadId":"file","name":"file.txt","mimeType":"text/plain","sha256":"hash","size":"42"}]""",
                                    )
                            ),
                        ),
                    )
            invalid.forEach { assertNotNull(mailApprovalPreviewError(tool, it)) }
        }
        assertNull(mailApprovalPreviewError("calculator", null))
    }

    @Test fun `mail digests must be complete lowercase SHA256 hex values`() {
        for (tool in listOf("gmail_send", "outlook_send")) {
            for (digest in listOf("frozen-digest", "a".repeat(63), "A".repeat(64), "g".repeat(64), "a".repeat(65))) {
                assertNotNull(mailApprovalPreviewError(tool, JsonObject(complete + ("digest" to JsonPrimitive(digest)))))
            }
            assertNull(mailApprovalPreviewError(tool, complete))
        }
    }

    @Test fun `mail preview guards support canonical array wrapped and single call shapes`() {
        for (tool in listOf("gmail_send", "outlook_send")) {
            val call = JsonObject(mapOf("toolName" to JsonPrimitive(tool), "requestedPayloadPreview" to complete))
            val incomplete = JsonObject(call - "requestedPayloadPreview")
            for (payload in listOf(call, JsonArray(listOf(call)), JsonObject(mapOf("gatedToolCalls" to JsonArray(listOf(call)))))) {
                assertTrue(PendingRunApproval("approval", "Review", payload).approvalPreviewErrors.isEmpty())
            }
            val approval = PendingRunApproval("approval", "Review", JsonArray(listOf(incomplete)))
            assertEquals(1, approval.mailPreviewErrors.size)
            assertTrue(approval.approvalPreviewErrors.single().contains("frozen email preview"))
        }
    }
}
