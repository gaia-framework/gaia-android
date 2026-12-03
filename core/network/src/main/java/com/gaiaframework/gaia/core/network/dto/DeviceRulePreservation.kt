package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** Preserve fields a newer server understands while allowing explicit removal of known optional fields. */
internal object DeviceRuleEffectsSerializer : KSerializer<List<DeviceRuleEffectDto>> {
    override val descriptor: SerialDescriptor = ListSerializer(DeviceRuleEffectDto.serializer()).descriptor

    override fun deserialize(decoder: Decoder): List<DeviceRuleEffectDto> {
        val input = decoder as JsonDecoder
        return input.decodeJsonElement().jsonArray.map { raw ->
            input.json.decodeFromJsonElement(DeviceRuleEffectDto.serializer(), raw).copy(
                original = raw.jsonObject,
                payload = raw.jsonObject["payload"],
            )
        }
    }

    override fun serialize(
        encoder: Encoder,
        value: List<DeviceRuleEffectDto>,
    ) {
        val output = encoder as JsonEncoder
        val json = preservationJson(output.json)
        output.encodeJsonElement(
            JsonArray(
                value.map { effect ->
                    val original = effect.original
                    if (effect.type !in KNOWN_EFFECT_TYPES && original != null) {
                        original
                    } else {
                        val allFields = json.encodeToJsonElement(DeviceRuleEffectDto.serializer(), effect).jsonObject
                        val known = JsonObject(allFields.filterKeys { it in effectFields(effect.type) })
                        val unchangedType = original?.get("type") == known["type"]
                        mergeRuleFields(
                            original.takeIf { unchangedType },
                            known,
                            setOfNotNull("payload".takeIf { effect.payload == JsonNull }),
                        )
                    }
                },
            ),
        )
    }
}

internal object DeviceRuleConditionSerializer : KSerializer<DeviceRuleConditionDto?> {
    override val descriptor = DeviceRuleConditionDto.serializer().nullable.descriptor

    override fun deserialize(decoder: Decoder): DeviceRuleConditionDto? {
        val input = decoder as JsonDecoder
        val raw = input.decodeJsonElement()
        if (raw == JsonNull) return null
        return input.json.decodeFromJsonElement(DeviceRuleConditionDto.serializer(), raw).copy(
            original = raw.jsonObject,
            value = raw.jsonObject["value"],
        )
    }

    override fun serialize(
        encoder: Encoder,
        value: DeviceRuleConditionDto?,
    ) {
        val output = encoder as JsonEncoder
        if (value == null) {
            output.encodeJsonElement(JsonNull)
            return
        }
        val original = value.original
        val result =
            if (value.operator !in KNOWN_CONDITIONS && original != null) {
                original
            } else {
                mergeRuleFields(
                    original.takeIf { it?.get("operator") == JsonPrimitive(value.operator) },
                    conditionFields(value, output.json),
                    setOfNotNull("value".takeIf { value.value == JsonNull }),
                )
            }
        output.encodeJsonElement(result)
    }
}

private fun preservationJson(base: Json) =
    Json(base) {
        encodeDefaults = true
        explicitNulls = true
    }

private fun mergeRuleFields(
    original: JsonObject?,
    known: JsonObject,
    literalNulls: Set<String> = emptySet(),
): JsonObject {
    val merged = original.orEmpty().toMutableMap()
    known.forEach { (key, value) ->
        when (value) {
            JsonNull -> if (key in literalNulls) merged[key] = JsonNull else merged.remove(key)
            is JsonObject -> merged[key] = if (key == "payload") value else mergeRuleFields(merged[key] as? JsonObject, value)
            else -> merged[key] = value
        }
    }
    return JsonObject(merged)
}

private val KNOWN_EFFECT_TYPES = setOf("notify", "post_message", "run_ai", "invoke_device_action", "realtime_media")
private val KNOWN_CONDITIONS = setOf("payload_equals", "number_greater_than", "number_less_than", "time_window")

private val COMMON_EFFECT_FIELDS = setOf("id", "type", "enabled", "required", "delaySeconds", "label")
private val CONTENT_FIELDS = setOf("delivery", "title", "message")

private fun effectFields(type: String): Set<String> =
    COMMON_EFFECT_FIELDS +
        when (type) {
            "notify" -> CONTENT_FIELDS
            "post_message" -> CONTENT_FIELDS + setOf("notify", "includeEventMedia")
            "run_ai" -> CONTENT_FIELDS + setOf("instructions", "notifyOnCompletion", "includeEventMedia")
            "invoke_device_action" -> setOf("target", "action", "payload", "requiredPermission", "timeoutMs")
            "realtime_media" ->
                setOf(
                    "target",
                    "operation",
                    "sourceId",
                    "profileId",
                    "maximumSeconds",
                    "prompt",
                    "frameCount",
                    "retainEvidence",
                )
            else -> emptySet()
        }

private fun conditionFields(
    value: DeviceRuleConditionDto,
    json: Json,
): JsonObject {
    val fields =
        if (value.operator == "time_window") {
            setOf("operator", "timezone", "start", "end")
        } else {
            setOf("operator", "path", "value")
        }
    return JsonObject(
        preservationJson(json).encodeToJsonElement(DeviceRuleConditionDto.serializer(), value).jsonObject.filterKeys {
            it in
                fields
        },
    )
}
