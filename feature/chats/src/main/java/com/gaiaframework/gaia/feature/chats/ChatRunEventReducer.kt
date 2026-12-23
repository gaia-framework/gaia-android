package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationSource
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunContentReconciliation
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.model.RunExecutionPause
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

internal object ChatRunEventReducer {
    fun alreadyReceived(
        state: ChatsUiState,
        event: RunEvent,
    ): Boolean = event.sequence?.let { it <= (state.lastSequence ?: -1) } ?: false

    fun reduce(
        state: ChatsUiState,
        event: RunEvent,
    ): ChatsUiState {
        if (alreadyReceived(state, event)) return state
        val payload = event.payload as? JsonObject
        val sequenced =
            state
                .copy(
                    lastSequence = event.sequence ?: state.lastSequence,
                    runReconnecting = false,
                ).withRunEventMetadata(event.name, payload)
        return when {
            event.name.startsWith("message.") -> reduceMessage(sequenced, event.name, payload)
            event.name.startsWith("approval.") -> reduceApproval(sequenced, event, payload)
            else -> reduceRun(sequenced, event.name, payload)
        }
    }

    private fun reduceMessage(
        state: ChatsUiState,
        name: String,
        payload: JsonObject?,
    ): ChatsUiState =
        when (name) {
            "message.delta" -> state.withDelta("text", payload)
            "message.intermediate.delta" -> state.withDelta("intermediate_text", payload)
            "message.intermediate.completed" -> state.withCompletedIntermediate(payload)
            "message.reasoning_text.delta" -> state.copy(reasoning = state.reasoning + payload.string("delta").orEmpty())
            "message.reasoning_text.done" -> state.withReasoningDone(payload)
            "message.tool_invocation.updated" -> state.withToolInvocation(payload)
            "message.completed" -> state.withCompletedMessage(payload)
            else -> state
        }

    private fun reduceApproval(
        state: ChatsUiState,
        event: RunEvent,
        payload: JsonObject?,
    ): ChatsUiState =
        when (event.name) {
            "approval.required" -> state.withApproval(event, payload)
            "approval.rejected" -> state.copy(pendingApproval = null, isSending = false)
            else -> state
        }

    private fun reduceRun(
        state: ChatsUiState,
        name: String,
        payload: JsonObject?,
    ): ChatsUiState =
        when (name) {
            "run.completed", "run.cancelled" ->
                state.withCompletedMessage(payload).copy(isSending = false, activeRunId = null, executionPause = null)
            "run.failed", "error" -> state.withCompletedMessage(payload).withFailure(payload)
            "run.waiting_for_budget" -> state.copy(isSending = false, executionPause = RunExecutionPause.BUDGET)
            "run.recovery_required" -> state.copy(isSending = false, executionPause = RunExecutionPause.RECOVERY)
            else -> state
        }

    private fun ChatsUiState.withDelta(
        type: String,
        payload: JsonObject?,
    ): ChatsUiState {
        val delta = payload.string("delta").orEmpty()
        if (delta.isEmpty()) return this
        val id = payload.string("contentItemId")
        return copy(streamedContent = appendDelta(streamedContent, type, id, delta))
    }

    private fun ChatsUiState.withCompletedIntermediate(payload: JsonObject?): ChatsUiState {
        val items = contentFromMessage(payload?.get("message"))
        return if (items.isEmpty()) this else copy(streamedContent = merge(streamedContent, items))
    }

    private fun ChatsUiState.withReasoningDone(payload: JsonObject?): ChatsUiState {
        val text = payload.string("text")?.trim().orEmpty()
        if (text.isEmpty()) return this
        val item = RunContent(type = "reasoning_text", text = text, contentItemId = payload.string("contentItemId"))
        return copy(streamedContent = upsert(streamedContent, item), reasoning = "")
    }

    private fun ChatsUiState.withToolInvocation(payload: JsonObject?): ChatsUiState {
        val item = contentItem(payload?.get("toolInvocation")) ?: return this
        return copy(streamedContent = upsert(streamedContent, item))
    }

    private fun ChatsUiState.withCompletedMessage(payload: JsonObject?): ChatsUiState {
        val content = contentFromMessage(payload?.get("message"))
        val message = payload?.get("message") as? JsonObject
        val incomingId = message.string("id", "messageId") ?: payload.string("resultMessageId")
        val sources = ChatWebSourceReconciliation.complete(streamedWebSources, resultMessageId, incomingId, message?.get("webSources"))
        val completedId = incomingId ?: resultMessageId
        val references =
            if (message?.containsKey("conversationSources") == true || completedId != resultMessageId) {
                ConversationSource.fromJson(message?.get("conversationSources"))
            } else {
                streamedSources
            }
        val retained =
            streamedContent.filter {
                it.type == "tool_invocation" ||
                    it.type == "intermediate_text" ||
                    it.type == "reasoning_text"
            }

        return if (content.isEmpty()) {
            copy(streamedWebSources = sources, streamedSources = references, resultMessageId = completedId)
        } else {
            copy(
                streamedContent = merge(retained, content),
                streamedWebSources = sources,
                streamedSources = references,
                reasoning = "",
                resultMessageId = completedId,
            )
        }
    }

    private fun ChatsUiState.withApproval(
        event: RunEvent,
        payload: JsonObject?,
    ): ChatsUiState =
        copy(
            pendingApproval =
                PendingRunApproval(
                    approvalRequestId = payload.string("approvalRequestId").orEmpty(),
                    summary = payload.string("summary") ?: "GAIA needs approval to continue.",
                    payload = event.payload,
                ),
            isSending = false,
        )

    private fun ChatsUiState.withFailure(payload: JsonObject?): ChatsUiState =
        copy(
            isSending = false,
            activeRunId = null,
            executionPause = null,
            errorMessage = payload.string("errorMessage", "message") ?: "The GAIA run failed.",
        )

    private fun appendDelta(
        content: List<RunContent>,
        type: String,
        contentItemId: String?,
        delta: String,
    ): List<RunContent> {
        val index =
            content.indexOfLast { item ->
                item.type == type && (contentItemId == null || item.contentItemId == contentItemId)
            }
        if (index < 0) return content + RunContent(type, text = delta, contentItemId = contentItemId)
        return content.toMutableList().apply {
            val prior = get(index)
            set(index, prior.copy(text = prior.text.orEmpty() + delta))
        }
    }

    private fun merge(
        existing: List<RunContent>,
        incoming: List<RunContent>,
    ): List<RunContent> = incoming.fold(existing, ::upsert)

    private fun upsert(
        content: List<RunContent>,
        item: RunContent,
    ): List<RunContent> = RunContentReconciliation.upsert(content, item)

    private fun contentFromMessage(element: JsonElement?): List<RunContent> {
        val message = element as? JsonObject ?: return emptyList()
        val content = message["content"]
        return when (content) {
            is JsonArray -> content.mapNotNull(::contentItem)
            is JsonObject -> listOfNotNull(contentItem(content))
            is JsonPrimitive -> content.contentOrNull?.let { listOf(RunContent("text", text = it)) }.orEmpty()
            else -> emptyList()
        }
    }

    private fun contentItem(element: JsonElement?): RunContent? {
        val value = element as? JsonObject ?: return null
        return RunContent(
            type = value.string("type") ?: return null,
            text = value.string("text"),
            url = value.string("url", "path", "blobKey"),
            contentItemId = value.string("contentItemId"),
            mediaId = value.string("mediaId"),
            fileName = value.string("fileName"),
            mimeType = value.string("mimeType"),
            fileSize = value.long("fileSize"),
            urlExpiresAt = value.string("urlExpiresAt"),
            toolInvocationId = value.string("toolInvocationId"),
            toolId = value.string("toolId"),
            functionName = value.string("functionName"),
            status = value.string("status"),
            displayArguments = value["displayArguments"],
            displayResult = value["displayResult"],
            pendingApproval =
                (value["pendingApproval"] as? JsonObject)?.let { approval ->
                    approval.string("approvalRequestId")?.takeIf(String::isNotBlank)?.let { id ->
                        PendingRunApproval(id, approval.string("summary") ?: "GAIA needs approval to continue.", approval)
                    }
                },
        )
    }
}

private fun JsonObject?.string(vararg keys: String): String? =
    this?.let { value -> keys.firstNotNullOfOrNull { key -> (value[key] as? JsonPrimitive)?.contentOrNull } }

private fun JsonObject.long(key: String): Long? {
    val value = get(key) as? JsonPrimitive ?: return null
    return value.longOrNull ?: value.contentOrNull?.toLongOrNull()
}
