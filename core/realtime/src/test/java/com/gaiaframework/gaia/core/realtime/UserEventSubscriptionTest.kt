package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.model.UserEventCursor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class UserEventSubscriptionTest {
    private val protocol = UserEventProtocol(Json)

    @Test fun aHeartbeatDoesNotCountAsAnInteraction() {
        val snapshot = PresenceSnapshot("device", "session", "foreground", null, null, 1L)

        fun interaction(current: PresenceSnapshot): kotlinx.serialization.json.JsonElement? {
            val message = Json.parseToJsonElement(protocol.presence("presence.heartbeat", current)).jsonObject
            return message.getValue("payload").jsonObject["lastInteractionAt"]
        }

        assertEquals(JsonNull, interaction(snapshot))
        val time = "2026-01-02T03:04:05Z"
        assertEquals(JsonPrimitive(time), interaction(snapshot.copy(lastInteractionAt = time, sequence = 2L)))
    }

    private fun cursors(cursor: UserEventCursor): JsonObject {
        val message = Json.parseToJsonElement(protocol.subscribe(cursor)).jsonObject
        val payload = message.getValue("payload").jsonObject
        return payload.getValue("cursors").jsonObject
    }

    @Test fun missingFamilyCursorsUseTheServersNumericDefault() {
        val initial = cursors(UserEventCursor())
        assertEquals(JsonPrimitive(0L), initial["conversation"])
        assertEquals(JsonPrimitive(0L), initial["notification"])
        val partial = cursors(UserEventCursor(conversation = 43L))
        assertEquals(JsonPrimitive(43L), partial["conversation"])
        assertEquals(JsonPrimitive(0L), partial["notification"])
    }
}
