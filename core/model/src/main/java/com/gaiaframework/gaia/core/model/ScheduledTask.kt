package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ScheduledTask(
    val id: String,
    val status: String,
    val executionMode: String,
    val timezone: String,
    val dueAt: String?,
    val recurrenceRule: String?,
    val nextTriggerAt: String,
    val conversationId: String?,
    val routingPolicy: String,
    val payload: JsonObject,
    val lastError: String?,
) {
    val text: String
        get() =
            payload["content"]?.jsonArray.orEmpty().joinToString("\n\n") {
                it.jsonObject["text"]
                    ?.jsonPrimitive
                    ?.content
                    .orEmpty()
            }

    val model: String
        get() = payload["model"]?.jsonPrimitive?.content.orEmpty()

    val editable: Boolean get() = status in setOf("active", "paused", "failed")
}

data class ScheduledTaskExecution(
    val id: String,
    val status: String,
    val startedAt: String,
    val error: String?,
)

enum class TaskRepeat(
    val label: String,
) {
    ONCE("Once"),
    DAILY("Every day"),
    WEEKDAYS("Weekdays"),
    WEEKLY("Every week"),
    CUSTOM("Custom cron"),
}

data class ScheduledTaskDraft(
    val text: String = "",
    val ai: Boolean = false,
    val model: String = "",
    val localTime: LocalDateTime =
        LocalDateTime
            .now()
            .plusHours(1)
            .withSecond(0)
            .withNano(0),
    val timezone: String = ZoneId.systemDefault().id,
    val repeat: TaskRepeat = TaskRepeat.ONCE,
    val cron: String = "",
    val existingConversation: Boolean = false,
    val conversationId: String = "",
) {
    fun validate() {
        require(text.isNotBlank()) { "Enter a reminder or instructions." }
        require(timezone in ZoneId.getAvailableZoneIds()) { "Choose a valid timezone, such as America/New_York." }
        require(!existingConversation || conversationId.isNotBlank()) { "Choose an existing conversation." }
        require(repeat != TaskRepeat.CUSTOM || cron.isNotBlank()) { "Enter a cron expression." }
    }

    fun recurrence(): String? {
        val prefix = "0 ${localTime.minute} ${localTime.hour} * *"
        return when (repeat) {
            TaskRepeat.ONCE -> null
            TaskRepeat.DAILY -> "$prefix *"
            TaskRepeat.WEEKDAYS -> "$prefix 1-5"
            TaskRepeat.WEEKLY -> "$prefix ${localTime.dayOfWeek.value % 7}"
            TaskRepeat.CUSTOM -> cron.trim()
        }
    }

    companion object {
        fun from(task: ScheduledTask): ScheduledTaskDraft =
            ScheduledTaskDraft(
                text = task.text,
                ai = task.executionMode == "run",
                model = task.model,
                timezone = task.timezone,
                localTime =
                    task.dueAt?.let { Instant.parse(it).atZone(ZoneId.of(task.timezone)).toLocalDateTime() }
                        ?: LocalDateTime.now(ZoneId.of(task.timezone)).withSecond(0).withNano(0),
                repeat = if (task.recurrenceRule == null) TaskRepeat.ONCE else TaskRepeat.CUSTOM,
                cron = task.recurrenceRule.orEmpty(),
                existingConversation = task.routingPolicy == "reply_to_origin",
                conversationId = task.conversationId.orEmpty(),
            )
    }
}

fun scheduledTaskTime(
    value: String,
    timezone: String,
): String =
    runCatching {
        Instant.parse(value).atZone(ZoneId.of(timezone)).format(DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm"))
    }.getOrDefault(value)
