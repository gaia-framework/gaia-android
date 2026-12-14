package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.model.UserEventCursor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightEventTest {
    private val protocol = UserEventProtocol(Json)

    @Test fun aFreshInstallSendsNumericCursorsForEveryFamily() {
        val request = Json.parseToJsonElement(protocol.subscribe(UserEventCursor())).jsonObject
        assertEquals(
            Json.parseToJsonElement("""{"conversation":0,"notification":0,"insight":0}"""),
            request.getValue("payload").jsonObject.getValue("cursors"),
        )
    }

    @Test fun subscribesToInvalidationsAndResumesAtTheSessionCursor() {
        val cursor = UserEventCursor(conversation = 3, notification = 7)
        listOf(0L, 12L).forEach { sequence ->
            val frame = if (sequence == 0L) protocol.subscribe(cursor) else protocol.subscribe(cursor, sequence)
            val payload =
                Json
                    .parseToJsonElement(frame)
                    .jsonObject
                    .getValue("payload")
                    .jsonObject
            assertEquals(
                Json.parseToJsonElement("""{"conversation":3,"notification":7,"insight":$sequence}"""),
                payload.getValue("cursors"),
            )
        }
    }

    @Test fun decodesReplayedWithdrawalsWithoutPrivateText() {
        val frame = """
            {"type":"user_events.event","payload":{"replayed":true,"event":{
            "sequence":4,"type":"insight.changed","family":"insight","payload":{"reason":"withdrawal"}}}}
        """
        val event = (protocol.decode(frame) as UserEventProtocolMessage.Event).value
        assertTrue(event.replayed)
        assertEquals("insight", event.family)
        assertEquals("insight.changed", event.type)
        assertEquals(setOf("reason"), event.payload.keys)
    }
}
