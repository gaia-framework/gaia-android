package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.MemoryRepository
import com.gaiaframework.gaia.core.model.ConversationRecallPreference
import com.gaiaframework.gaia.core.model.MemoryEntry
import com.gaiaframework.gaia.core.model.MemoryEvidence
import com.gaiaframework.gaia.core.model.MemoryPage
import com.gaiaframework.gaia.core.network.MemoryApi
import com.gaiaframework.gaia.core.network.dto.MemoryDto
import com.gaiaframework.gaia.core.network.dto.SetConversationRecallDto
import com.gaiaframework.gaia.core.network.dto.UpdateMemoryDto
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkMemoryRepository
    @Inject
    constructor(
        private val api: MemoryApi,
    ) : MemoryRepository {
        override suspend fun recallPreference() = api.recallPreference().let { ConversationRecallPreference(it.enabled, it.available) }

        override suspend fun setRecallPreference(enabled: Boolean) =
            api.setRecallPreference(SetConversationRecallDto(enabled)).let { ConversationRecallPreference(it.enabled, it.available) }

        override suspend fun organize(projectId: String?) =
            api
                .organize(
                    buildJsonObject {
                        put(
                            "projectId",
                            projectId?.let(::JsonPrimitive) ?: JsonNull,
                        )
                    },
                ).queued

        override suspend fun chatDefault() = api.chatDefault().fresh

        override suspend fun setChatDefault(fresh: Boolean) =
            api
                .setChatDefault(
                    com.gaiaframework.gaia.core.network.dto
                        .FreshChatDto(fresh),
                ).fresh

        override suspend fun learningPreference() =
            api.learningPreference().let {
                com.gaiaframework.gaia.core.model
                    .MemoryLearningPreference(it.enabled, it.available)
            }

        override suspend fun setLearning(enabled: Boolean) =
            api
                .setLearning(
                    com.gaiaframework.gaia.core.network.dto
                        .SetMemoryLearningDto(enabled),
                ).let {
                    com.gaiaframework.gaia.core.model
                        .MemoryLearningPreference(it.enabled, it.available)
                }

        override suspend fun learnedMemories(cursor: String?): com.gaiaframework.gaia.core.model.LearnedMemoryPage {
            val page = api.learnedMemories(cursor)
            return com.gaiaframework.gaia.core.model.LearnedMemoryPage(
                page.memories.map {
                    com.gaiaframework.gaia.core.model.LearnedMemory(
                        it.id,
                        it.kind,
                        it.state,
                        it.quote,
                        it.verification,
                        it.conversationId,
                        it.messageId,
                        it.projectId,
                        it.observedAt,
                        it.pinned,
                        it.basis,
                        it.supersededAt,
                        it.actions.joinToString { action ->
                            listOfNotNull(
                                action.kind,
                                action.status,
                                action.deliveryStatus,
                                action.deliveryReceipt?.at,
                                action.executionReceipt?.status,
                                action.executionReceipt?.at,
                            ).joinToString(" · ")
                        },
                        it.support.map { link ->
                            MemoryEvidence(link.role, link.quote, link.conversationId, link.messageId, link.observedAt)
                        },
                    )
                },
                page.nextCursor,
            )
        }

        override suspend fun changeLearned(
            id: String,
            content: String?,
            pinned: Boolean?,
            state: String?,
        ) {
            api.changeLearned(
                id,
                com.gaiaframework.gaia.core.network.dto
                    .LearnedChangeDto(content, pinned, state),
            )
        }

        override suspend fun forgetLearned(id: String) = api.forgetLearned(id)

        override suspend fun memories(
            query: String?,
            cursor: String?,
        ): MemoryPage {
            val response = api.memories(query, cursor = cursor)
            return MemoryPage(
                items = response.memories.map(::mapMemory),
                total = response.total,
                nextCursor = response.nextCursor,
            )
        }

        override suspend fun update(
            id: String,
            content: String,
        ): MemoryEntry = mapMemory(api.updateMemory(id, UpdateMemoryDto(content)).memory)

        override suspend fun delete(id: String) = api.deleteMemory(id)

        override suspend fun clear() {
            api.clearMemories()
        }

        private fun mapMemory(value: MemoryDto): MemoryEntry =
            MemoryEntry(
                id = value.id,
                content = value.content,
                summary = null,
                updatedAt = value.updatedAt ?: value.createdAt,
                projectId = value.projectId,
            )
    }
