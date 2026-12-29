package com.gaiaframework.gaia.core.domain.chat

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSource
import com.gaiaframework.gaia.core.model.SourcePreview
import kotlinx.coroutines.CancellationException

data class PageRequest(
    val before: String? = null,
    val after: String? = null,
    val around: String? = null,
    val origin: String? = null,
    val answer: String? = null,
    val limit: Int = 50,
) {
    init {
        require(listOfNotNull(before, after, around).size <= 1 && limit in 1..100)
        require((origin == null && answer == null) || (around != null && origin != null && answer != null))
    }
}

data class MessagePage(
    val messages: List<ConversationMessage>,
    val older: String? = null,
    val newer: String? = null,
    val latest: Long? = null,
    val atLatest: Boolean = true,
)

class StalePage : IllegalStateException()

class HistoryUnavailable : IllegalStateException()

fun interface ConversationHistory {
    suspend fun page(
        id: String,
        request: PageRequest,
    ): MessagePage
}

/** A deep link can open before the list has advertised the server's capabilities. */
suspend fun ConversationRepository.transcript(
    id: String,
    request: PageRequest,
    supported: Boolean? = null,
): MessagePage {
    if (this is ConversationHistory && (supported ?: (conversation(id).messagePagingSupported == true))) {
        return page(id, request)
    }
    return MessagePage(messages(id))
}

suspend fun ConversationRepository.preview(
    source: ConversationSource,
    origin: String,
    answer: String,
): SourcePreview {
    val message =
        try {
            val request = PageRequest(around = source.messageId, origin = origin, answer = answer, limit = 1)
            (this as? ConversationHistory)?.page(source.conversationId, request)?.messages?.singleOrNull {
                it.id == source.messageId && it.conversationId == source.conversationId
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    return SourcePreview(source, loading = false, message = message)
}
