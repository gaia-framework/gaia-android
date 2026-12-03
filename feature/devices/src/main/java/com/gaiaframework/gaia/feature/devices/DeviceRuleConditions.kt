package com.gaiaframework.gaia.feature.devices

import com.gaiaframework.gaia.core.model.DeviceRuleCondition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalTime
import java.time.ZoneId

internal fun DeviceRuleEditor.ruleCondition(): DeviceRuleCondition? {
    if (conditionOperator.isBlank()) return null
    val previous = originalCondition
    return if (previous != null && matchesCondition(previous)) previous else mappedCondition()
}

private fun DeviceRuleEditor.mappedCondition(): DeviceRuleCondition {
    if (conditionOperator !in SUPPORTED_RULE_CONDITIONS) {
        return requireNotNull(originalCondition) { "This condition is unsupported and cannot be created here." }
    }
    if (conditionOperator == "time_window") return timeCondition()
    require(conditionPath.trim().length in 1..200) { "Condition path is required and must fit within 200 characters." }
    val value =
        if (conditionOperator == "payload_equals") {
            equalityValue()
        } else {
            JsonPrimitive(requireNotNull(conditionValue.toDoubleOrNull()?.takeIf(Double::isFinite)) { "Numeric conditions need a number." })
        }
    return DeviceRuleCondition(
        conditionOperator,
        conditionPath.trim(),
        value,
        original = originalCondition?.original.takeIf { originalCondition?.operator == conditionOperator },
    )
}

private fun DeviceRuleEditor.equalityValue() =
    when (conditionValueKind) {
        "text" -> JsonPrimitive(conditionValue)
        "boolean" -> JsonPrimitive(requireNotNull(conditionValue.toBooleanStrictOrNull()) { "Choose true or false." })
        "number" -> JsonPrimitive(requireNotNull(conditionValue.toDoubleOrNull()?.takeIf(Double::isFinite)) { "Enter a finite number." })
        else -> runCatching { Json.parseToJsonElement(conditionValue) }.getOrElse { error("Enter a valid JSON value.") }
    }

private fun DeviceRuleEditor.timeCondition(): DeviceRuleCondition {
    val start = startTime.trim()
    val end = endTime.trim()
    require(TIME.matches(start) && TIME.matches(end)) { "Use 24-hour times in HH:mm format." }
    require(
        runCatching {
            LocalTime.parse(start)
            LocalTime.parse(end)
        }.isSuccess,
    ) { "Enter valid start and end times." }
    val zone = timezone.trim().takeIf(String::isNotEmpty)
    require(zone == null || runCatching { ZoneId.of(zone) }.isSuccess) { "Choose a valid time zone." }
    return DeviceRuleCondition(
        "time_window",
        timezone = zone,
        start = start,
        end = end,
        original = originalCondition?.original.takeIf { originalCondition?.operator == "time_window" },
    )
}

private val TIME = Regex("[0-9]{2}:[0-9]{2}")

private fun DeviceRuleEditor.matchesCondition(value: DeviceRuleCondition): Boolean =
    conditionOperator == value.operator &&
        conditionPath == value.path.orEmpty() &&
        conditionValue == value.editorValue() &&
        conditionValueKind == value.valueKind() &&
        timezone == value.timezone.orEmpty() &&
        startTime == (value.start ?: "08:00") &&
        endTime == (value.end ?: "18:00")
