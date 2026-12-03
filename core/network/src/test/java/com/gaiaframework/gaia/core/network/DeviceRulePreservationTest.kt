package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.SaveDeviceEventRuleDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DeviceRulePreservationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun `future effects and conditions round trip unchanged while known effects remain editable`() {
        val input =
            fixture(
                """{"operator":"future_condition","future":{"a":1}}""",
                """[{"type":"future_effect","future":{"a":2}},{"type":"notify","title":"Before","futureFlag":true}]""",
            )
        val parsed = json.decodeFromString<SaveDeviceEventRuleDto>(input)
        val changed = parsed.copy(effects = parsed.effects.map { if (it.type == "notify") it.copy(title = "After") else it })
        val encoded = json.parseToJsonElement(json.encodeToString(changed)).jsonObject
        val original = json.parseToJsonElement(input).jsonObject
        assertEquals(original["condition"], encoded["condition"])
        assertEquals(original.getValue("effects").jsonArray.first(), encoded.getValue("effects").jsonArray.first())
        val effect =
            encoded
                .getValue("effects")
                .jsonArray
                .last()
                .jsonObject
        assertEquals(JsonPrimitive("After"), effect["title"])
        assertEquals(JsonPrimitive(true), effect["futureFlag"])
    }

    @Test fun `explicit payload edits and removed delay are not restored from the original`() {
        val input =
            fixture(
                "null",
                """[{"type":"invoke_device_action","action":"set","delaySeconds":4,
            "target":{"kind":"device","deviceId":"old","futureFlag":true},"payload":{"removeMe":1}}]""",
            )
        val parsed = json.decodeFromString<SaveDeviceEventRuleDto>(input)
        val original = parsed.effects.single()
        val changed =
            original.copy(
                delaySeconds = null,
                target = original.target?.copy(kind = "event_device", deviceId = null),
                payload = JsonObject(emptyMap()),
            )
        val encoded =
            json
                .parseToJsonElement(json.encodeToString(parsed.copy(effects = listOf(changed))))
                .jsonObject
                .getValue("effects")
                .jsonArray
                .single()
                .jsonObject
        assertFalse(encoded.containsKey("delaySeconds"))
        assertEquals(JsonObject(emptyMap()), encoded["payload"])
        val target = encoded.getValue("target").jsonObject
        assertFalse(target.containsKey("deviceId"))
        assertEquals(JsonPrimitive(true), target["futureFlag"])
    }

    @Test fun `literal null condition values and action payloads remain explicit nulls`() {
        val input =
            fixture(
                """{"operator":"payload_equals","path":"reading","value":null}""",
                """[{"type":"invoke_device_action","action":"set","payload":null}]""",
            )
        val parsed = json.decodeFromString<SaveDeviceEventRuleDto>(input)
        val encoded = json.parseToJsonElement(json.encodeToString(parsed)).jsonObject
        assertEquals(JsonNull, encoded.getValue("condition").jsonObject["value"])
        assertEquals(
            JsonNull,
            encoded
                .getValue("effects")
                .jsonArray
                .single()
                .jsonObject["payload"],
        )
    }

    private fun fixture(
        condition: String,
        effects: String,
    ) = """{
        "name":"Fixture","enabled":true,"eventType":"camera.motion","condition":$condition,
        "cooldownSeconds":30,"failureBackoffSeconds":60,"hourlyAttemptLimit":12,"effects":$effects
    }"""
}
