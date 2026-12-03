package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.DeviceRuleDraft
import com.gaiaframework.gaia.core.network.dto.DeviceEventRuleDto
import com.gaiaframework.gaia.core.network.dto.DeviceRuleConditionDto
import com.gaiaframework.gaia.core.network.dto.DeviceRuleEffectDto
import com.gaiaframework.gaia.core.network.dto.DeviceRuleEffectTargetDto
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkConnectedDeviceRepositoryRuleMappingTest {
    @Test
    fun `rule mapping round trips every supported server effect field`() {
        val payload = buildJsonObject { put("quality", "high") }
        val source =
            DeviceEventRuleDto(
                id = "rule-1",
                name = "Capture after hours",
                enabled = true,
                deviceId = "device-1",
                eventType = "camera.motion",
                condition =
                    DeviceRuleConditionDto(
                        operator = "time_window",
                        timezone = "America/New_York",
                        start = "08:00",
                        end = "18:00",
                    ),
                cooldownSeconds = 30,
                failureBackoffSeconds = 60,
                hourlyAttemptLimit = 12,
                effects =
                    listOf(
                        DeviceRuleEffectDto(
                            id = "notify-1",
                            type = "notify",
                            delaySeconds = 5,
                            label = "Notify owner",
                            delivery = "notification_only",
                            title = "Motion",
                        ),
                        DeviceRuleEffectDto(
                            id = "action-1",
                            type = "invoke_device_action",
                            target = DeviceRuleEffectTargetDto("device", "device-2"),
                            action = "camera.capture",
                            payload = payload,
                            requiredPermission = "write",
                            timeoutMs = 5_000,
                        ),
                    ),
            )

        val model = source.toModel()
        val encoded =
            DeviceRuleDraft(
                name = model.name,
                enabled = false,
                deviceId = model.deviceId,
                eventType = model.eventType,
                condition = model.condition,
                cooldownSeconds = model.cooldownSeconds,
                failureBackoffSeconds = model.failureBackoffSeconds,
                hourlyAttemptLimit = model.hourlyAttemptLimit,
                effects = model.effects,
            ).toDto()

        assertEquals(false, encoded.enabled)
        assertEquals("time_window", encoded.condition?.operator)
        assertEquals("America/New_York", encoded.condition?.timezone)
        assertEquals(source.effects, encoded.effects)
    }
}
