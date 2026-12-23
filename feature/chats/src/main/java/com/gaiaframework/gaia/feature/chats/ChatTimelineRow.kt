package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.MessageWebSources
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunContentReconciliation

internal data class ChatTimelineRow(
    val key: String,
    val message: ConversationMessage,
)

internal fun ChatsUiState.persistedRows(): List<ChatTimelineRow> =
    messages.map {
        ChatTimelineRow(
            presentationAliases[it.id] ?: it.id,
            it.copy(content = it.content.fold(emptyList(), RunContentReconciliation::upsert)),
        )
    }

internal fun ChatsUiState.timeline(rows: List<ChatTimelineRow> = persistedRows()): List<ChatTimelineRow> {
    // Keep a running turn in memory for the live tail, never beside unrelated history.
    val result =
        when {
            !window.atLatest -> reconcileToolOwners(rows.filterNot { it.message.id == pendingTriggerId && it.message.sequence == null })
            hasStreamedMessage() -> streamedRows(rows)
            else -> reconcileToolOwners(rows)
        }
    if (result.none { it.message.conversationSources.isNotEmpty() }) return result
    // A source can become Fresh or disappear on another device. Recheck both
    // saved pages and stream results, including those arriving after a refresh.
    val available = conversations.mapNotNullTo(hashSetOf()) { chat -> chat.id.takeIf { chat.fresh == false } }
    return result.map { row ->
        val sources = row.message.conversationSources
        val eligible = sources.filter { fresh == false && it.conversationId in available }
        if (eligible.size == sources.size) row else row.copy(message = row.message.copy(conversationSources = eligible))
    }
}

private fun ChatsUiState.streamedRows(rows: List<ChatTimelineRow>): List<ChatTimelineRow> {
    val runId = presentationRunId ?: activeRunId
    val streamKey = "run:${runId ?: "recovery"}"
    val matchingId = matchingResult(messages)?.id
    val resultIndex = rows.indexOfFirst { it.message.id == matchingId }
    val content =
        if (resultIndex <
            0
        ) {
            streamedContent
        } else {
            streamedContent.fold(rows[resultIndex].message.content, RunContentReconciliation::upsert)
        }
    val message =
        if (resultIndex < 0) {
            ConversationMessage(
                resultMessageId ?: streamKey,
                null,
                "assistant",
                null,
                content,
                null,
                selectedConversationId.orEmpty(),
                runId = runId,
                webSources = streamedWebSources,
                conversationSources = streamedSources,
            )
        } else {
            val saved = rows[resultIndex].message
            saved.withStreamedContent(content, streamedWebSources).copy(
                conversationSources = streamedSources.ifEmpty { saved.conversationSources },
            )
        }

    return reconcileToolOwners(
        if (resultIndex <
            0
        ) {
            rows + ChatTimelineRow(streamKey, message)
        } else {
            rows.toMutableList().apply { set(resultIndex, ChatTimelineRow(streamKey, message)) }
        },
    )
}

private fun ChatsUiState.hasStreamedMessage(): Boolean = streamedContent.isNotEmpty() || hasStreamedSources()

private fun ChatsUiState.hasStreamedSources(): Boolean = streamedWebSources != null || streamedSources.isNotEmpty()

internal fun ChatsUiState.retainStreamedResult(): ChatsUiState {
    val id = resultMessageId ?: return this
    val conversationId = selectedConversationId ?: return this
    val sources = streamedWebSources
    if (!hasStreamedSources()) return this
    val index = messages.indexOfFirst { it.id == id && it.conversationId == conversationId }
    val existing = messages.getOrNull(index)
    val message = existing ?: ConversationMessage(id, null, "assistant", null, emptyList(), null, conversationId)
    val result =
        message.withStreamedContent(canonicalResultContent(existing?.content, streamedContent), sources).copy(
            conversationSources = streamedSources.ifEmpty { message.conversationSources },
        )
    val retained = messages.toMutableList()

    if (index < 0) retained.add(result) else retained[index] = result

    val aliases = presentationRunId?.let { presentationAliases + (id to "run:$it") } ?: presentationAliases

    return copy(messages = retained, presentationAliases = aliases)
}

private fun ConversationMessage.withStreamedContent(
    value: List<RunContent>,
    sources: MessageWebSources?,
): ConversationMessage = copy(content = value, webSources = sources ?: webSources)

internal fun ChatsUiState.withSavedMessages(values: List<ConversationMessage>): ChatsUiState {
    val history = retainingHistorySources(values)
    val result = matchingResult(values)

    if (result == null || isSending || pendingApproval != null) return copy(messages = history, isLoadingMessages = false)

    val aliases = presentationRunId?.let { presentationAliases + (result.id to "run:$it") } ?: presentationAliases
    val stableResult =
        result.copy(
            content = canonicalResultContent(result.content, streamedContent),
            webSources = sourcesFor(result),
        )

    return copy(
        messages =
            history.map {
                if (it.id ==
                    result.id
                ) {
                    stableResult
                } else {
                    it
                }
            },
        presentationAliases = aliases,
        resultMessageId = result.id,
        streamedContent = emptyList(),
        streamedWebSources = null,
        streamedSources = emptyList(),
        reasoning = "",
        isLoadingMessages = false,
    )
}

private fun canonicalResultContent(
    canonical: List<RunContent>?,
    streamed: List<RunContent>,
): List<RunContent> = canonical?.fold(streamed.filter { it.type == "tool_invocation" }, RunContentReconciliation::upsert) ?: streamed

private fun ChatsUiState.retainingHistorySources(values: List<ConversationMessage>): List<ConversationMessage> {
    val previous = messages.associateBy { it.conversationId to it.id }

    return values.map { value ->
        value.copy(webSources = value.webSources ?: previous[value.conversationId to value.id]?.webSources)
    }
}

private fun ChatsUiState.sourcesFor(result: ConversationMessage): MessageWebSources? =
    result.webSources ?: streamedWebSources
        ?: messages.firstOrNull { it.id == result.id && it.conversationId == result.conversationId }?.webSources

private fun ChatsUiState.matchingResult(values: List<ConversationMessage>): ConversationMessage? {
    resultMessageId?.let { id -> return values.firstOrNull { it.id == id } }
    val identities = streamedContent.mapNotNull { it.resultIdentity() }.toSet()
    if (identities.isEmpty()) return null
    // Never guess from text, position, delivery URL, or an identity with multiple owners.
    return values
        .filter { message ->
            message.role == "assistant" && message.content.any { it.resultIdentity() in identities }
        }.singleOrNull()
}

private fun RunContent.resultIdentity(): String? =
    when (type) {
        "tool_invocation" -> toolInvocationId?.takeIf(String::isNotBlank)?.let { "tool:$it" }
        "image" -> mediaId?.takeIf(String::isNotBlank)?.let { "image:$it" }
        else -> null
    }
