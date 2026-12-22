package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.chat.AnswerRepository
import com.gaiaframework.gaia.core.model.AnswerKey
import com.gaiaframework.gaia.core.model.AnswerSelections
import com.gaiaframework.gaia.core.model.PendingReview
import com.gaiaframework.gaia.core.model.PendingReviews
import com.gaiaframework.gaia.core.network.AnswerApi
import com.gaiaframework.gaia.core.network.dto.AnswerSelectionsDto
import retrofit2.HttpException
import javax.inject.Inject

class NetworkAnswerRepository
    @Inject
    constructor(
        private val api: AnswerApi,
    ) : AnswerRepository {
        override suspend fun load(key: AnswerKey): AnswerSelections =
            api.loadSelections(key.conversationId, key.messageId, key.invocationId).checked()

        override suspend fun save(
            key: AnswerKey,
            selections: AnswerSelections,
        ): AnswerSelections? =
            try {
                val body = AnswerSelectionsDto(selections.revision, selections.values)
                api.saveSelections(key.conversationId, key.messageId, key.invocationId, body).checked()
            } catch (error: HttpException) {
                if (error.code() != 409) throw error
                null
            }

        override suspend fun approvals(cursor: String?): PendingReviews {
            val page = api.activeReviews(cursor)
            val reviews =
                page.items.mapNotNull {
                    val chat = it.conversationId?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val run = it.sourceId?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    if (it.source != "run" || it.status != "waiting_for_approval") return@mapNotNull null
                    PendingReview(chat, run, it.title)
                }
            return PendingReviews(reviews, page.nextCursor, page.partial.isNotEmpty())
        }

        private fun AnswerSelectionsDto.checked(): AnswerSelections {
            require(revision >= 0 && values.size <= 48)
            require(values.all { (key, value) -> key.length <= 40 && value.length <= 180 })
            return AnswerSelections(revision, values)
        }
    }
