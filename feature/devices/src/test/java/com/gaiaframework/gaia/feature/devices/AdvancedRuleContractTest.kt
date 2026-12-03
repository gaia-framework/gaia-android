package com.gaiaframework.gaia.feature.devices

import com.gaiaframework.gaia.core.model.CameraProfile
import com.gaiaframework.gaia.core.model.CameraSource
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.model.DeviceActionDescriptor
import com.gaiaframework.gaia.core.model.DeviceActionParameter
import com.gaiaframework.gaia.core.model.DeviceEventRule
import com.gaiaframework.gaia.core.model.DeviceRuleCondition
import com.gaiaframework.gaia.core.model.DeviceRuleEffect
import com.gaiaframework.gaia.core.model.DeviceRuleEffectTarget
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedRuleContractTest {
    private val device =
        ConnectedDevice(
            "target",
            "Fixture",
            "online",
            null,
            emptyList(),
            null,
            supportedEvents = listOf("camera.motion"),
            supportedActions = listOf("light.set"),
            actionDescriptors =
                listOf(
                    DeviceActionDescriptor(
                        "light.set",
                        "Set light",
                        "actuator",
                        listOf(
                            DeviceActionParameter("brightness", "Brightness", "integer", true, min = 0.0, max = 100.0, step = 5.0),
                        ),
                    ),
                ),
            realtimeMediaSources =
                listOf(
                    CameraSource(
                        "camera",
                        "Fixture",
                        listOf("video"),
                        listOf(CameraProfile("720p", "video", "h264")),
                        listOf("whip"),
                    ),
                ),
        )

    @Test fun `typed device parameters preserve unmapped fields and enforce device ranges and steps`() {
        val original =
            DeviceRuleEffect(
                id = "action",
                type = "invoke_device_action",
                action = "light.set",
                target = DeviceRuleEffectTarget("event_device"),
                payload = Json.parseToJsonElement("""{"brightness":50,"vendor":{"keep":true}}"""),
            )
        val editor = rule(listOf(original)).toEditor()
        val effect = editor.effects.single().copy(parameterEdits = mapOf("brightness" to "75"))
        val draft = editor.copy(effects = listOf(effect)).toDraft(listOf(device))
        val payload =
            draft.effects
                .single()
                .payload
                ?.jsonObject
        assertEquals(JsonPrimitive(75), payload?.get("brightness"))
        assertEquals(original.payload?.jsonObject?.get("vendor"), payload?.get("vendor"))
        assertThrows(IllegalArgumentException::class.java) {
            editor.copy(effects = listOf(effect.copy(parameterEdits = mapOf("brightness" to "73")))).toDraft(listOf(device))
        }
    }

    @Test fun `camera effects keep operation ordering target and bounded analysis settings`() {
        val actions =
            listOf("start_stream", "start_recording", "analyze_stream").mapIndexed { index, operation ->
                DeviceRuleEffectEditor(
                    key = "camera-$index",
                    type = "realtime_media",
                    operation = operation,
                    sourceId = "camera",
                    profileId = "720p",
                    maximumSeconds = "60",
                    prompt = "Describe the view",
                    frameCount = "3",
                )
            }
        val editor = DeviceRuleEditor(deviceId = device.id, eventType = "camera.motion", effects = actions)
        val draft = editor.toDraft(listOf(device))
        assertEquals(listOf("start_stream", "start_recording", "analyze_stream"), draft.effects.map { it.operation })
        assertEquals(listOf(null, null, "Describe the view"), draft.effects.map { it.prompt })
        assertEquals(3, draft.effects.last().frameCount)
        assertEquals(
            "event_device",
            draft.effects
                .last()
                .target
                ?.kind,
        )
        assertThrows(IllegalArgumentException::class.java) {
            editor.copy(effects = listOf(actions.last().copy(frameCount = "6"))).toDraft(listOf(device))
        }
    }

    @Test fun `future conditions and effect settings survive unrelated rule edits exactly`() {
        val future =
            DeviceRuleEffect(
                type = "future_effect",
                original =
                    Json
                        .parseToJsonElement(
                            """{"type":"future_effect","futureField":{"value":42}}""",
                        ).jsonObject,
            )
        val condition =
            DeviceRuleCondition(
                "future_condition",
                original =
                    Json
                        .parseToJsonElement(
                            """{"operator":"future_condition","futureField":true}""",
                        ).jsonObject,
            )
        val original = rule(listOf(future)).copy(condition = condition)
        val draft = original.toEditor().copy(name = "Renamed rule").toDraft()
        assertEquals(listOf(future), draft.effects)
        assertEquals(condition, draft.condition)
    }

    @Test fun `time windows and equality values retain their actual JSON types`() {
        val window = DeviceRuleCondition("time_window", timezone = "America/New_York", start = "08:00", end = "18:00")
        assertEquals(
            window,
            rule()
                .copy(condition = window)
                .toEditor()
                .toDraft()
                .condition,
        )
        listOf(JsonPrimitive("42"), JsonPrimitive(false), JsonPrimitive(42), JsonNull).forEach { value ->
            val condition = DeviceRuleCondition("payload_equals", "reading", value)
            assertEquals(
                value,
                rule()
                    .copy(condition = condition)
                    .toEditor()
                    .toDraft()
                    .condition
                    ?.value,
            )
        }
    }

    @Test fun `event-device actions require a common advertised contract`() {
        val editor = DeviceRuleEditor(eventType = "camera.motion", deviceId = "")
        val form = DeviceRuleEffectEditor(type = "invoke_device_action")
        val other = device.copy(id = "other", supportedActions = listOf("other.action"), actionDescriptors = emptyList())
        assertTrue(RuleEffectCapabilities(editor, listOf(device, other)).actions(form).isEmpty())
    }

    private fun rule(effects: List<DeviceRuleEffect> = listOf(DeviceRuleEffect(type = "notify"))) =
        DeviceEventRule(
            "rule",
            "Fixture rule",
            true,
            device.id,
            "camera.motion",
            null,
            300,
            60,
            12,
            effects,
            null,
            0,
            0,
        )
}
