package com.gaiaframework.gaia.feature.devices

import com.gaiaframework.gaia.core.model.DeviceActionDescriptor
import com.gaiaframework.gaia.core.model.DeviceActionParameter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.math.abs
import kotlin.math.round

internal fun DeviceRuleEffectEditor.actionPayload(descriptor: DeviceActionDescriptor?): JsonElement {
    require(payload.length <= 65_536) { "The action payload is too large." }
    val parsed = runCatching { Json.parseToJsonElement(payload) }.getOrElse { error("Enter valid JSON for the action payload.") }
    val parameters = descriptor?.parameters.orEmpty()
    if (parameters.isEmpty()) return parsed
    require(parsed is JsonObject) { "This device action requires an object payload." }
    val result = parsed.toMutableMap()
    parameters.forEach { parameter ->
        val edited = parameterEdits[parameter.name]
        if (edited != null) {
            val value = parameter.parseValue(edited)
            if (value == null) result.remove(parameter.name) else result[parameter.name] = value
        } else if (parameter.name !in result &&
            parameter.defaultValue != null
        ) {
            result[parameter.name] = requireNotNull(parameter.defaultValue)
        }
        parameter.validateValue(result[parameter.name])
    }
    return JsonObject(result)
}

private fun DeviceActionParameter.parseValue(raw: String): JsonElement? {
    if (raw.isBlank() && type != "string") return null
    return when (type) {
        "string" -> JsonPrimitive(raw)
        "boolean" -> JsonPrimitive(requireNotNull(raw.toBooleanStrictOrNull()) { "$label needs true or false." })
        "number" -> JsonPrimitive(requireNotNull(raw.toDoubleOrNull()?.takeIf(Double::isFinite)) { "$label needs a finite number." })
        "integer" -> JsonPrimitive(requireNotNull(raw.toLongOrNull()) { "$label needs a whole number." })
        "enum" -> runCatching { Json.parseToJsonElement(raw) }.getOrElse { error("Choose a value for $label.") }
        else -> error("This parameter type cannot be edited here.")
    }
}

private fun DeviceActionParameter.validateValue(value: JsonElement?) {
    require(!required || value != null && value != JsonNull) { "$label is required." }
    if (value == null || value == JsonNull) return
    when (type) {
        "string" -> require((value as? JsonPrimitive)?.isString == true) { "$label needs text." }
        "boolean" -> validateBoolean(value)
        "enum" -> require(options.any { it.value == value }) { "Choose an available value for $label." }
        "number", "integer" -> validateNumber(value)
    }
}

private fun DeviceActionParameter.validateNumber(value: JsonElement) {
    val primitive = value as? JsonPrimitive
    val number = primitive?.doubleOrNull
    require(primitive?.isString == false && number != null && number.isFinite()) { "$label needs a finite number." }
    if (type == "integer") validateInteger(requireNotNull(primitive), number)
    require(min == null || number >= requireNotNull(min)) { "$label is below the device's minimum." }
    require(max == null || number <= requireNotNull(max)) { "$label exceeds the device's maximum." }
    val increment = step
    if (increment != null && increment > 0) {
        val count = (number - (min ?: 0.0)) / increment
        require(abs(count - round(count)) < 0.000001) { "$label does not match the device's allowed step." }
    }
}

private fun DeviceActionParameter.validateInteger(
    primitive: JsonPrimitive,
    number: Double,
) {
    require(primitive.longOrNull != null && abs(number) <= 9_007_199_254_740_991.0) { "$label needs a supported whole number." }
}

private fun DeviceActionParameter.validateBoolean(value: JsonElement) {
    require(value is JsonPrimitive && !value.isString && value.booleanOrNull != null) { "$label needs true or false." }
}
