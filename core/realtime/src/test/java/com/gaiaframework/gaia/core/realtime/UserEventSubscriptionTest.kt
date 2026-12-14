package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.model.UserEventCursor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class UserEventSubscriptionTest {
    private val protocol = UserEventProtocol(Json)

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
