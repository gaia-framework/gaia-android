package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.ScheduledTaskRepository
import com.gaiaframework.gaia.core.model.ScheduledTask
import com.gaiaframework.gaia.core.model.ScheduledTaskDraft
import com.gaiaframework.gaia.core.model.ScheduledTaskExecution
import com.gaiaframework.gaia.core.network.ScheduledTaskApi
import com.gaiaframework.gaia.core.network.ScheduledTaskDto
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject

class NetworkScheduledTaskRepository
    @Inject
    constructor(
        private val api: ScheduledTaskApi,
    ) : ScheduledTaskRepository {
        override suspend fun tasks(): List<ScheduledTask> = api.tasks().map(::mapTask)

        override suspend fun save(
            original: ScheduledTask?,
            draft: ScheduledTaskDraft,
        ): ScheduledTask {
            draft.validate()
            if (original == null) return mapTask(api.create(createBody(draft)))

            val latest = mapTask(api.task(original.id))
            check(latest.editable) { "This task is no longer editable. Reopen Tasks." }
            val body = taskUpdate(original, latest, draft)
            return if (body.isEmpty()) latest else mapTask(api.update(original.id, body))
        }

        override suspend fun pause(id: String) = api.pause(id)

        override suspend fun resume(id: String): ScheduledTask = mapTask(api.resume(id))

        override suspend fun cancel(id: String) = api.cancel(id)

        override suspend fun delete(id: String) = api.delete(id)

        override suspend fun executions(id: String): List<ScheduledTaskExecution> =
            api.executions(id).map {
                ScheduledTaskExecution(it.id, it.status, it.startedAt, it.errorMessage ?: it.skipReason)
            }

        private fun mapTask(dto: ScheduledTaskDto): ScheduledTask =
            ScheduledTask(
                dto.id,
                dto.status,
                dto.executionMode,
                dto.schedule.timezone,
                dto.schedule.dueAt,
                dto.schedule.recurrenceRule,
                dto.nextTriggerAt,
                dto.targetConversationId ?: dto.originConversationId,
                dto.conversationRoutingPolicy,
                dto.payload,
                dto.lastErrorMessage,
            )
    }

internal fun taskSchedule(draft: ScheduledTaskDraft): JsonObject =
    buildJsonObject {
        put("timezone", draft.timezone)
        val recurrence = draft.recurrence()
        if (recurrence == null) put("localDateTime", draft.localTime.toString()) else put("recurrenceRule", recurrence)
    }

private fun taskContent(text: String): JsonArray =
    JsonArray(
        listOf(
            buildJsonObject {
                put("type", "text")
                put("text", text.trim())
            },
        ),
    )

internal fun createBody(draft: ScheduledTaskDraft): JsonObject =
    buildJsonObject {
        put("executionMode", if (draft.ai) "run" else "message")
        put("conversationRoutingPolicy", if (draft.existingConversation) "reply_to_origin" else "dedicated_conversation")
        if (draft.existingConversation) put("conversationId", draft.conversationId)
        put("deliveryChannels", JsonArray(listOf(JsonPrimitive("conversation"))))
        put("schedule", taskSchedule(draft))
        put(
            "payload",
            buildJsonObject {
                put("kind", if (draft.ai) "run" else "message")
                put("content", taskContent(draft.text))
                if (draft.ai && draft.model.isNotBlank()) put("model", draft.model)
            },
        )
    }

internal fun taskUpdate(
    original: ScheduledTask,
    latest: ScheduledTask,
    draft: ScheduledTaskDraft,
): JsonObject {
    val before = ScheduledTaskDraft.from(original)
    val current = ScheduledTaskDraft.from(latest)
    val schedule = taskSchedule(draft)
    if (schedule != taskSchedule(before)) {
        check(original.dueAt == latest.dueAt && original.recurrenceRule == latest.recurrenceRule && original.timezone == latest.timezone) {
            "The task's schedule changed elsewhere. Close and reopen Edit before saving."
        }
    }
    checkConflict("text", before.text, current.text, draft.text)
    checkConflict("model", before.model, current.model, draft.model)

    return buildJsonObject {
        if (schedule != taskSchedule(before)) put("schedule", schedule)
        if (draft.text != before.text || draft.model != before.model) {
            val payload = latest.payload.toMutableMap()
            if (draft.text != before.text) payload["content"] = taskContent(draft.text)
            updateModel(payload, before.model, draft.model)
            put("payload", JsonObject(payload))
        }
    }
}

private fun updateModel(
    payload: MutableMap<String, kotlinx.serialization.json.JsonElement>,
    before: String,
    edited: String,
) {
    if (edited == before) return

    if (edited.isBlank()) payload.remove("model") else payload["model"] = JsonPrimitive(edited)
}

private fun checkConflict(
    field: String,
    before: Any,
    current: Any,
    edited: Any,
) {
    check(edited == before || current == before || current == edited) {
        "The task's $field changed elsewhere. Close and reopen Edit before saving."
    }
}
