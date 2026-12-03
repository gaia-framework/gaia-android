package com.gaiaframework.gaia.feature.devices

import com.gaiaframework.gaia.core.model.DeviceEventRule
import com.gaiaframework.gaia.core.model.DeviceRuleCondition
import com.gaiaframework.gaia.core.model.DeviceRuleEffect
import com.gaiaframework.gaia.core.model.DeviceRuleEffectTarget
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DeviceRuleEditorTest {
    @Test
    fun `run ai rules enforce minimum safety limits and dedicated delivery`() {
        val draft =
            DeviceRuleEditor(
                eventType = "camera.motion",
                effects = listOf(DeviceRuleEffectEditor(type = "run_ai", instructions = "Describe the detected motion.")),
                cooldownSeconds = "0",
                failureBackoffSeconds = "5",
                hourlyAttemptLimit = "200",
            ).toDraft()

        assertEquals(30, draft.cooldownSeconds)
        assertEquals(60, draft.failureBackoffSeconds)
        assertEquals(200, draft.hourlyAttemptLimit)
        assertEquals("dedicated_conversation", draft.effects.single().delivery)
    }

    @Test
    fun `run ai rule requires instructions`() {
        val editor = DeviceRuleEditor(eventType = "camera.motion", effects = listOf(DeviceRuleEffectEditor(type = "run_ai")))

        val error = assertThrows(IllegalArgumentException::class.java) { editor.toDraft() }

        assertEquals("GAIA rules need instructions of up to 8000 characters.", error.message)
    }

    @Test
    fun `numeric condition requires numeric value`() {
        val editor =
            DeviceRuleEditor(
                eventType = "sensor.temperature",
                conditionOperator = "number_greater_than",
                conditionPath = "reading.value",
                conditionValue = "warm",
            )

        val error = assertThrows(IllegalArgumentException::class.java) { editor.toDraft() }

        assertEquals("Numeric conditions need a number.", error.message)
    }

    @Test
    fun `unsupported condition is rejected instead of rewritten`() {
        val editor = DeviceRuleEditor(eventType = "door.opened", conditionOperator = "future_condition")

        assertThrows(IllegalArgumentException::class.java) { editor.toDraft() }
    }

    @Test
    fun `toggle draft preserves multi-step conditions and device-action payloads`() {
        val condition = DeviceRuleCondition(operator = "time_window", timezone = "America/New_York", start = "08:00", end = "18:00")
        val effects =
            listOf(
                DeviceRuleEffect(id = "notify-1", type = "notify", delivery = "notification_only", delaySeconds = 5),
                DeviceRuleEffect(
                    id = "action-1",
                    type = "invoke_device_action",
                    target = DeviceRuleEffectTarget("device", "device-2"),
                    action = "camera.capture",
                    payload = buildJsonObject { put("quality", "high") },
                    requiredPermission = "write",
                    timeoutMs = 5_000,
                ),
            )
        val rule =
            DeviceEventRule(
                id = "rule-1",
                name = "Capture after hours",
                enabled = true,
                deviceId = "device-1",
                eventType = "camera.motion",
                condition = condition,
                cooldownSeconds = 30,
                failureBackoffSeconds = 60,
                hourlyAttemptLimit = 12,
                effects = effects,
                lastTriggeredAt = null,
                attemptCount = 0,
                failureCount = 0,
            )

        val draft = rule.toDraft(enabled = false)

        assertEquals(false, draft.enabled)
        assertEquals(condition, draft.condition)
        assertEquals(effects, draft.effects)
    }

    @Test
    fun `multi-step editor keeps action ordering and stable identities`() {
        val first = DeviceRuleEffectEditor(key = "first", type = "notify")
        val second = DeviceRuleEffectEditor(key = "second", type = "post_message")
        val editor = DeviceRuleEditor(eventType = "camera.motion", effects = listOf(second, first))
        val draft = editor.toDraft()
        assertEquals(listOf("second", "first"), draft.effects.map { it.id })
        assertEquals(listOf("post_message", "notify"), draft.effects.map { it.type })
    }
}
