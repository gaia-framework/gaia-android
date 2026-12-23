package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSource
import com.gaiaframework.gaia.core.model.MessageVoice
import com.gaiaframework.gaia.core.model.MessageWebSources
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.network.dto.MessageVoiceDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.longOrNull

internal object ConversationJsonMapper {
    private val voiceJson = Json { ignoreUnknownKeys = true }

    fun messages(element: JsonElement): List<ConversationMessage> = messageArray(element).mapNotNull(::message)

    private fun messageArray(element: JsonElement): JsonArray =
        when (element) {
            is JsonArray -> element
            is JsonObject -> element["messages"] as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }

    private fun message(element: JsonElement): ConversationMessage? {
        val value = element as? JsonObject ?: return null

        return ConversationMessage(
            id = value.string("id") ?: return null,
            sequence = value.long("sequence"),
            role = value.string("role") ?: "assistant",
            name = value.string("name"),
            content = content(value["content"]) + legacyImages(value["images"]),
            timestamp = value.string("timestamp"),
            conversationId = value.string("conversationId"),
            runId = value.string("runId"),
            webSources = MessageWebSources.fromJson(value["webSources"]),
            conversationSources = ConversationSource.fromJson(value["conversationSources"]),
            voice =
                voice(value["voice"])?.let { metadata ->
                    val source = (value["realtime"] as? JsonObject)?.get("source") as? JsonObject
                    metadata.copy(entryId = source?.string("entryId").takeIf { source?.string("sessionId") == metadata.sessionId })
                },
        )
    }

    private fun voice(element: JsonElement?): MessageVoice? =
        runCatching {
            val value = element?.let { voiceJson.decodeFromJsonElement<MessageVoiceDto>(it) } ?: return null

            if (value.sessionId.isBlank() || value.kind !in setOf("spoken", "task_result")) return null
            MessageVoice(value.sessionId, value.kind, value.taskId, value.contextRevision)
        }.getOrNull()

    private fun content(element: JsonElement?): List<RunContent> =
        when (element) {
            is JsonPrimitive -> element.contentOrNull?.let { listOf(RunContent("text", text = it)) }.orEmpty()
            is JsonArray -> element.mapNotNull(::contentItem)
            is JsonObject -> listOfNotNull(contentItem(element))
            else -> emptyList()
        }

    private fun contentItem(element: JsonElement): RunContent? {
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
            editMaskMediaId = (value["editSelection"] as? JsonObject)?.string("maskMediaId"),
            toolInvocationId = value.string("toolInvocationId"),
            toolId = value.string("toolId"),
            functionName = value.string("functionName"),
            status = value.string("status"),
            displayArguments = value["displayArguments"],
            displayResult = value["displayResult"],
            pendingApproval = approval(value["pendingApproval"]),
        )
    }

    private fun legacyImages(element: JsonElement?): List<RunContent> =
        (element as? JsonArray).orEmpty().mapNotNull { image ->
            val value = image as? JsonObject ?: return@mapNotNull null
            val url = value.string("path", "url", "data") ?: return@mapNotNull null
            RunContent(type = "image", url = url)
        }

    private fun approval(element: JsonElement?): PendingRunApproval? {
        val value = element as? JsonObject ?: return null

        return PendingRunApproval(
            approvalRequestId = value.string("approvalRequestId").orEmpty(),
            summary = value.string("summary") ?: "GAIA needs approval to continue.",
            payload = value,
        )
    }

    private fun JsonObject.string(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key -> (get(key) as? JsonPrimitive)?.contentOrNull }

    private fun JsonObject.long(key: String): Long? {
        val value = get(key) as? JsonPrimitive ?: return null

        return value.longOrNull ?: value.contentOrNull?.toLongOrNull()
    }
}
