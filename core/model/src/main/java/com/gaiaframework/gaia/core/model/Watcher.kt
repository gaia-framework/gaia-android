package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class Watcher(
    val id: String,
    val name: String,
    val instruction: String,
    val status: String,
    val observe: JsonObject,
    val schedule: JsonObject?,
    val repeat: String,
    val lastError: String?,
    val nextCheckAt: String?,
    val matchBehavior: String = "condition",
    val firstCheck: String = "evaluate",
    val onMatch: String = "notify",
    val conversationId: String? = null,
    val comparison: JsonObject? = null,
    val cooldownSeconds: Int? = null,
    val lookupTools: List<String> = emptyList(),
    val actionTools: List<String> = emptyList(),
    val model: String? = null,
    val projectId: String? = null,
    val engine: String? = null,
) {
    val kind get() = observe.watcherText("kind")
    val source get() =
        listOfNotNull(
            observe.watcherText("function") ?: observe.watcherText("eventType"),
            observe.watcherText("streamKey"),
        ).joinToString(" · ")
}

fun JsonObject.watcherText(key: String): String? = (get(key) as? JsonPrimitive)?.content

data class WatcherCheck(
    val id: String,
    val scheduledAt: String,
    val outcome: String,
    val summary: String?,
    val delivery: String?,
    val gapStartedAt: String?,
    val gapEndedAt: String?,
)
