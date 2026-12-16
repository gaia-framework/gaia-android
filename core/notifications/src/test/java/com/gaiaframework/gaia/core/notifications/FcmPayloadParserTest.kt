package com.gaiaframework.gaia.core.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FcmPayloadParserTest {
    @Test fun assignmentUpdatesAreIndependentOfConversationAndAlwaysPrivate() {
        val data =
            mapOf(
                "schemaVersion" to "1",
                "type" to "activity.updated",
                "notificationId" to "notice",
                "category" to "insights",
                "title" to "Private",
                "preview" to "Evidence",
                "conversationId" to "other",
                "url" to "/activity/assignment",
            )
        val parsed = FcmPayloadParser.parse(data, null, "Fallback", "Private fallback")
        assertEquals(
            FcmNotificationPayload("notice", "activity.updated", "GAIA", "Review your activity", "/activity/assignment", null),
            parsed,
        )
        assertNull(FcmPayloadParser.parse(data - "notificationId", "other", null, null))
        for (url in listOf("/activity", "/activity/x/approve", "/activity/x?q=1", "/activity/x%2Fy", "https://other.test/activity/x")) {
            assertNull(FcmPayloadParser.parse(data + ("url" to url), null, null, null))
        }
    }

    @Test fun insightPushNeverIncludesEvidenceOrConversationTargets() {
        val payload =
            FcmPayloadParser.parse(
                mapOf("type" to "insight.available", "notificationId" to "n", "title" to "Private", "url" to "/conversations/c"),
                null,
                null,
                "Private body",
            )
        assertEquals("GAIA", payload?.title)
        assertEquals("A new insight is ready to review.", payload?.preview)
        assertEquals(null, payload?.url)
        assertEquals(null, payload?.conversationId)
    }

    @Test fun `table delimiters are removed before preview truncation`() {
        val body = "| Name | Value |\n| --- | --- |\n| Result | **" + "a".repeat(600) + "** |"
        val payload = FcmPayloadParser.parse(mapOf("notificationId" to "table", "preview" to body), null, null, null)
        val prefix = "Name · Value\nResult · "
        assertEquals(prefix + "a".repeat(512 - prefix.length), payload?.preview)
    }

    @Test fun `visible markdown is projected once before truncation with line breaks retained`() {
        val payload =
            FcmPayloadParser.parse(
                mapOf("notificationId" to "markdown", "preview" to "**42**\n\nNext line.\nLiteral \\*\\*42\\*\\*"),
                null,
                null,
                null,
            )
        assertEquals("42\n\nNext line.\nLiteral **42**", payload?.preview)
        val long =
            FcmPayloadParser.parse(
                mapOf("notificationId" to "long", "preview" to "**" + "a".repeat(600) + "**"),
                null,
                null,
                null,
            )
        assertEquals("a".repeat(512), long?.preview)
    }

    @Test
    fun `parses current data-only payload and sanitizes visible text`() {
        val payload =
            FcmPayloadParser.parse(
                data =
                    mapOf(
                        "schemaVersion" to "1",
                        "notificationId" to "notification-1",
                        "type" to "conversation_response",
                        "title" to "GAIA\u0000 reply",
                        "preview" to "Ready   now",
                        "url" to "/conversations/conversation-1",
                        "conversationId" to "conversation-1",
                    ),
                fallbackMessageId = null,
                fallbackTitle = null,
                fallbackBody = null,
            )

        requireNotNull(payload)
        assertEquals("notification-1", payload.id)
        assertEquals("GAIA reply", payload.title)
        assertEquals("Ready now", payload.preview)
        assertEquals("conversation-1", payload.conversationId)
    }

    @Test
    fun `accepts safe legacy fields but rejects unknown versions and invalid identity`() {
        val legacy =
            FcmPayloadParser.parse(
                data = mapOf("notificationId" to "legacy-1", "body" to "Legacy update"),
                fallbackMessageId = null,
                fallbackTitle = null,
                fallbackBody = null,
            )

        assertEquals("Legacy update", legacy?.preview)
        assertNull(FcmPayloadParser.parse(mapOf("schemaVersion" to "2", "notificationId" to "id"), null, null, null))
        assertNull(FcmPayloadParser.parse(mapOf("schemaVersion" to "1", "notificationId" to "bad/id"), null, null, null))
    }
}
