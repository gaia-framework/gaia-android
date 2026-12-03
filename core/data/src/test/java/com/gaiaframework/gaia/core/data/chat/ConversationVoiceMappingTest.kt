package com.gaiaframework.gaia.core.data.chat

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationVoiceMappingTest {
    @Test
    fun durableVoiceProvenanceSurvivesHistoryReloadWithoutReplacingArtifacts() {
        val json =
            Json.parseToJsonElement(
                """
                [{"id":"message","role":"assistant","conversationId":"conversation",
                  "voice":{"sessionId":"session","kind":"task_result","taskId":"task","contextRevision":8},
                  "content":[{"type":"text","text":"Result"},{"type":"audio","mediaId":"media"}]}]
                """.trimIndent(),
            )
        val message = ConversationJsonMapper.messages(json).single()

        assertEquals("task_result", message.voice?.kind)
        assertEquals("task", message.voice?.taskId)
        assertEquals(8L, message.voice?.contextRevision)
        assertEquals("media", message.content.last().mediaId)
    }

    @Test
    fun malformedVoiceMetadataCannotInventSpeechOrDiscardOrdinaryMessages() {
        for (voice in listOf("null", "{}", "{\"sessionId\":\"s\",\"kind\":\"unknown\"}")) {
            val message =
                ConversationJsonMapper
                    .messages(
                        Json.parseToJsonElement(
                            """[{"id":"message","role":"user","content":"Original text","voice":$voice}]""",
                        ),
                    ).single()
            assertNull(message.voice)
            assertEquals("Original text", message.content.single().text)
        }
    }
}
