package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.model.Watcher
import com.gaiaframework.gaia.core.model.watcherText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId

data class WatcherSettings(
    val behavior: String = "condition",
    val baseline: Boolean = false,
    val run: Boolean = false,
    val conversation: String = "",
    val lookups: String = "",
    val actions: String = "",
    val model: String = "",
    val cooldown: String = "0",
    val comparison: String = "",
    val cron: String = "",
    val zone: String = ZoneId.systemDefault().id,
) {
    companion object {
        fun from(item: Watcher) =
            WatcherSettings(
                item.matchBehavior,
                item.firstCheck == "baseline",
                item.onMatch == "run",
                item.conversationId.orEmpty(),
                item.lookupTools.joinToString(", "),
                item.actionTools.joinToString(", "),
                item.model.orEmpty(),
                (item.cooldownSeconds ?: 0).toString(),
                item.comparison?.toString().orEmpty(),
                item.schedule?.watcherText("recurrenceRule").orEmpty(),
                item.schedule?.watcherText("timezone") ?: ZoneId.systemDefault().id,
            )
    }

    fun patch(
        previous: WatcherSettings?,
        creating: Boolean,
    ) = buildJsonObject {
        val before = previous ?: WatcherSettings()
        matchFields(before)
        runFields(before, creating)
        calendarFields(before)
        comparisonField(before)
    }

    private fun JsonObjectBuilder.matchFields(before: WatcherSettings) {
        if (behavior != before.behavior) put("matchBehavior", behavior)
        if (baseline != before.baseline || behavior != before.behavior) put("firstCheck", if (baseline) "baseline" else "evaluate")
        if (cooldown != before.cooldown) {
            val seconds = cooldown.toIntOrNull()
            require(seconds != null && seconds >= 0) { "Enter a non-negative cooldown in seconds." }
            put("cooldownSeconds", seconds)
        }
    }

    private fun JsonObjectBuilder.runFields(
        before: WatcherSettings,
        creating: Boolean,
    ) {
        if (run != before.run) put("onMatch", if (run) "run" else "notify")
        if (creating && conversation.isNotBlank()) put("conversationId", conversation.trim())
        if (model.trim() != before.model) {
            require(model.isNotBlank()) { "Enter a model ID to replace the existing override." }
            put("model", model.trim())
        }
        functionFields(before)
    }

    private fun JsonObjectBuilder.functionFields(before: WatcherSettings) {
        if (lookups != before.lookups) put("lookupTools", names(lookups))
        val selected = if (run) names(actions) else JsonArray(emptyList())
        if (selected != names(before.actions)) put("actionTools", selected)
    }

    private fun JsonObjectBuilder.calendarFields(before: WatcherSettings) {
        if (cron.isNotBlank() && (cron != before.cron || zone != before.zone)) {
            put(
                "schedule",
                buildJsonObject {
                    put("recurrenceRule", cron.trim())
                    put("timezone", zone.trim())
                },
            )
        }
    }

    private fun JsonObjectBuilder.comparisonField(before: WatcherSettings) {
        if (comparison != before.comparison) {
            val value = if (comparison.isBlank()) JsonNull else Json.parseToJsonElement(comparison)
            require(value == JsonNull || value is JsonObject) { "Enter a comparison object." }
            put("comparison", value)
        }
    }

    private fun names(value: String) =
        JsonArray(
            value
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .map(::JsonPrimitive),
        )
}
