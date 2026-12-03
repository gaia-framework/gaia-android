package com.gaiaframework.gaia.core.data.mapping

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

internal fun JsonObject.string(vararg keys: String): String? =
    keys.firstNotNullOfOrNull { key -> (this[key] as? JsonPrimitive)?.contentOrNull }

internal fun JsonObject.boolean(vararg keys: String): Boolean? =
    keys.firstNotNullOfOrNull { key -> (this[key] as? JsonPrimitive)?.booleanOrNull }

internal fun JsonObject.objects(vararg keys: String): List<JsonObject> =
    keys.firstNotNullOfOrNull { key -> (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject } }.orEmpty()

internal fun JsonObject.strings(vararg keys: String): List<String> =
    keys.firstNotNullOfOrNull { key ->
        (this[key] as? JsonArray)?.mapNotNull { value ->
            (value as? JsonPrimitive)?.contentOrNull ?: (value as? JsonObject)?.string("name", "id")
        }
    }.orEmpty()

internal fun JsonObject.unwrapped(vararg keys: String): JsonObject =
    keys.firstNotNullOfOrNull { key -> this[key] as? JsonObject } ?: this

internal fun jsonObject(vararg values: Pair<String, JsonElement?>): JsonObject =
    JsonObject(values.mapNotNull { (key, value) -> value?.let { key to it } }.toMap())

internal fun jsonString(value: String?): JsonPrimitive? = value?.let(::JsonPrimitive)

internal fun jsonStrings(values: List<String>): JsonArray = JsonArray(values.map(::JsonPrimitive))

