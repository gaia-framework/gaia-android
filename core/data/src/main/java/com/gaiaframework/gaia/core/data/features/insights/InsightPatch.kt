package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightTimeZones
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

internal fun InsightPreferences.patch(previous: InsightPreferences): JsonObject {
    require(revision == previous.revision)
    if (timeZone != previous.timeZone && InsightTimeZones.resolve(timeZone) == null) throw InsightFailure(InsightIssue.Rejected)
    val before = previous.values()
    val changes = values().filter { (key, value) -> key == "revision" || value != before[key] }
    // Never send an optional switch that was absent on this server.
    val supported = changes.filterKeys { key -> key !in switches || key in before }
    return JsonObject(if (previous.respectAvailability == null && previous.focusUntil == null) supported - "focusUntil" else supported)
}

private val switches = setOf("clarifyDates", "shadow", "respectAvailability", "reflectOnFeedback", "reliability")

private fun InsightPreferences.values() =
    buildJsonObject {
        put("revision", revision)
        put("enabled", enabled)
        put("paused", paused)
        put("level", level)
        put("categories", JsonArray(categories.map(::JsonPrimitive)))
        put("sources", JsonArray(sources.map(::JsonPrimitive)))
        put("timeZone", timeZone)
        put("quietStart", quietStart)
        put("quietEnd", quietEnd)
        put("dailyLimit", dailyLimit)
        put("briefingTime", briefingTime?.let(::JsonPrimitive) ?: JsonNull)
        put("voice", voice)
        put("personalize", personalize)
        put("model", model)
        put("investigate", investigate)
        put("toast", toast)
        put("push", push)
        semantic?.let { put("semantic", it) }
        dailyModelLimit?.let { put("dailyModelLimit", it) }
        optionalSettings().forEach { (key, value) -> put(key, value) }
    }

private fun InsightPreferences.optionalSettings() =
    buildJsonObject {
        clarifyDates?.let { put("clarifyDates", it) }
        shadow?.let { put("shadow", it) }
        respectAvailability?.let { put("respectAvailability", it) }
        reflectOnFeedback?.let { put("reflectOnFeedback", it) }
        put("focusUntil", focusUntil?.let(::JsonPrimitive) ?: JsonNull)
        reliability?.let { put("reliability", Json.encodeToJsonElement(it.toDto())) }
    }
